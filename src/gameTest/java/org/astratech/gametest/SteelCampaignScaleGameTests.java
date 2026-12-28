package org.astratech.gametest;

import static org.astratech.gametest.SteelCampaignGameTests.*;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.steel.SteelForgingBlockEntity;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.steel.SteelProcess;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.material.MaterialLedger;

/** Dedicated long test. One physical retort and one forge, no injected intermediates or saved progress.
 * The externally metered power supply and finite inputs are fixtures. This covers only the 81 extra frames. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SteelCampaignScaleGameTests {
    private static final BlockPos FORGE = new BlockPos(5, 2, 3);
    private static final int TIMEOUT = 44_000;
    private static final int FORGE_HEAT = 6400;
    private static final int FINAL_TICK = 7 * (1600 + 1) - 1 + 8 + 81 * (400 + 1);

    @GameTest(template = "empty", batch = "steel_campaign_scale", timeoutTicks = TIMEOUT)
    public static void fullFirstLaunchSteelBudgetWithTwoHotForgeLoads(GameTestHelper h) {
        new Line(h).begin();
    }

    private static final class Line {
        final GameTestHelper h;
        final MaterialLedger input = read(ore(63)).plus(read(fuel(63)));
        final List<ItemStack> retained = new ArrayList<>();
        SteelRetortBlockEntity retort;
        SteelForgingBlockEntity furnace;
        IEnergyStorage supplyForge;
        IItemHandler forging;
        int retortFE, forgeFE, retortWork, forgeWork, campaigns, loads, sent, blocked, collected, forged;
        long clock, previous;
        boolean done;

        Line(GameTestHelper h) { this.h = h; }
        void begin() {
            retort = start(h, 63);
            h.setBlock(FORGE.below(), Blocks.STONE);
            h.setBlock(FORGE.north().below(), Blocks.STONE);
            h.setBlock(FORGE, SteelForgingContent.FURNACE.get().defaultBlockState());
            furnace = TestStackData.getBlockEntity(h, FORGE);
            supplyForge = furnace.getCapability(ForgeCapabilities.ENERGY, Direction.EAST).orElseThrow(IllegalStateException::new);
            forging = furnace.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP).orElseThrow(IllegalStateException::new);
            h.assertTrue(input.totalMicrograms() == 263_214_000_000_000L && !furnace.hasMechanicalDrive(),
                    "63 ore, 63 charcoal and an electrically heated forge");
            retortFE += supply(h, power(retort), 512);
            clock = h.getTick();
            previous = clock - 1;
            tick();
            h.startSequence().thenIdle(1).thenExecuteFor(TIMEOUT - 1, this::tick);
        }
        void tick() {
            if (done) return;
            long t = h.getTick() - clock;
            h.assertTrue(h.getTick() == previous + 1 && t <= FINAL_TICK, "Uninterrupted server ticks at " + t);
            previous = h.getTick();
            // Close this world tick regardless of block-entity order. Duplicates must not buy a second step.
            retort.processTick();
            retort.processTick();
            furnace.processTick();
            furnace.processTick();
            var items = port(retort);
            int used = 63 - items.getStackInSlot(0).getCount();
            h.assertTrue(used % 7 == 0 && used == 63 - items.getStackInSlot(1).getCount()
                            && used / 7 >= campaigns && used / 7 <= campaigns + 1,
                    "Matching ore and fuel charges leave only at atomic commits");
            int work = used / 7 * COST + retort.progress() * 64;
            h.assertTrue((work == retortWork || work - retortWork == 64) && work + power(retort).getEnergyStored() == retortFE,
                    "Exactly one or zero paid reduction steps in a tick");
            retortWork = work;
            if (used / 7 > campaigns) {
                ++campaigns;
                int here = campaigns - sent / 9;
                h.assertTrue(t == campaigns * 1601L - 1 + (campaigns > 7 ? 8 : 0) && retort.progress() == 0,
                        "Each campaign uses 1600 paid steps and one atomic commit");
                expectProducts(h, retort, here);
                System.out.println("STEEL_SCALE_BATCH n=" + campaigns + " tick=" + t + " ore_used=" + used
                        + " ingots=" + here * 9 + " paid_FE=" + retortWork);
                if (campaigns == 9) {
                    retort = reload(h, retort);
                    expectProducts(h, retort, 2);
                }
            } else if (campaigns == 7 && sent == 0) {
                h.assertTrue(retort.progress() == 0 && retort.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                                && items.getStackInSlot(2).getCount() == 63 && retortWork == COST * 7,
                        "A real 63-ingot stack blocks the next nine without eating its charge");
                if (++blocked == 8) {
                    retort = reload(h, retort);
                    transfer(7, t);
                }
            }
            int output = forging.getStackInSlot(1).getCount() + collected;
            h.assertTrue(output >= forged && output <= forged + 1 && forging.getStackInSlot(0).getCount() + output == sent,
                    "Queued physical ingots and collected frames reconcile");
            work = output * FORGE_HEAT + furnace.progress() * 16;
            h.assertTrue((work == forgeWork || work - forgeWork == 16) && work + supplyForge.getEnergyStored() == forgeFE,
                    "At most one paid forge step in each world tick");
            forgeWork = work;
            if (forged != output) {
                forged = output;
                h.assertTrue(t == 7 * 1601L - 1 + 8 + 401L * forged && furnace.progress() == 0,
                        "One additional physical frame after each 400 paid steps and one commit");
                if (forged % 9 == 0) System.out.println("STEEL_SCALE_FORGE frames=" + forged + " tick=" + t + " paid_FE=" + forgeWork);
                if (forged == 63 || forged == 81) {
                    collectForge();
                    if (forged == 63) transfer(2, t);
                    else { balance(t); return; }
                }
            }
            if (retortFE < 9 * COST && power(retort).getEnergyStored() < 512 && !(campaigns == 7 && sent == 0)) {
                retortFE += supply(h, power(retort), Math.min(512, 9 * COST - retortFE));
            }
            if (forgeFE < sent * FORGE_HEAT && supplyForge.getEnergyStored() < 512) {
                forgeFE += supply(h, supplyForge, Math.min(512, sent * FORGE_HEAT - forgeFE));
            }
        }

        void forgeClick(ServerPlayer p) {
            var pos = furnace.getBlockPos();
            p.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() - 0.5);
            p.setYRot(0);
            var hit = new BlockHitResult(pos.getCenter().add(0, 0, -0.5), Direction.NORTH, pos, false);
            h.assertTrue(p.gameMode.useItemOn(p, h.getLevel(), p.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                    .consumesAction(), "Normal survival interaction with the hot forge");
        }
        void transfer(int batches, long t) {
            var products = expectProducts(h, retort, batches);
            h.assertTrue(forging.getStackInSlot(0).isEmpty() && forging.getStackInSlot(1).isEmpty()
                            && supplyForge.getEnergyStored() == 0, "Real empty forge before handoff");
            try (var players = new GameTestPlayers(h)) {
                var p = players.create();
                faceHood(h, p);
                var inv = p.getInventory();
                h.assertTrue(inv.isEmpty(), "Start the transfer empty-handed");
                load(h, p, ItemStack.EMPTY);
                for (int i = 1; i < products.size(); i++) {
                    int slot = inv.findSlotMatchingItem(products.get(i));
                    h.assertTrue(slot >= 0, "Real byproduct in survival inventory");
                    ItemStack packet = inv.removeItemNoUpdate(slot);
                    h.assertTrue(ItemStack.matches(packet, products.get(i)), "Original packet leaves the retort");
                    retained.add(packet);
                }
                int hotbar = inv.findSlotMatchingItem(products.get(0));
                h.assertTrue(hotbar >= 0 && hotbar < 9, "Fresh ingots are in the survival hotbar");
                inv.selected = hotbar;
                h.assertTrue(ItemStack.matches(p.getMainHandItem(), ingots(batches * 9)), "Unchanged bulk steel stack in hand");
                forgeClick(p);
                h.assertTrue(inv.isEmpty() && ItemStack.matches(forging.getStackInSlot(0), ingots(batches * 9)),
                        "The received ingots move directly through the player to the same forge");
            }
            for (int i = 2; i < 8; i++) h.assertTrue(port(retort).getStackInSlot(i).isEmpty(), "No duplicate retort products");
            // Close the intake tick before transferring any FE, independent of ticker order.
            furnace.processTick();
            sent += batches * 9;
            ++loads;
            System.out.println("STEEL_SCALE_TRANSFER load=" + loads + " tick=" + t + " ingots=" + batches * 9
                    + " packets=5 blocked=" + blocked);
        }
        void collectForge() {
            int count = forged - collected;
            try (var players = new GameTestPlayers(h)) {
                var p = players.create();
                h.assertTrue(p.getInventory().isEmpty(), "Collect with an empty inventory");
                forgeClick(p);
                int slot = p.getInventory().findSlotMatchingItem(new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get()));
                h.assertTrue(slot >= 0, "Real forged product reaches the player");
                var frames = p.getInventory().removeItemNoUpdate(slot);
                h.assertTrue(SteelForgingProcess.isProduct(frames) && frames.getCount() == count
                                && read(frames).equals(metal(INGOT * count)) && p.getInventory().isEmpty(),
                        "Every collected frame retains its exact steel lot");
                collected += count;
                retained.add(frames);
            }
        }
        void balance(long t) {
            h.assertTrue(t == FINAL_TICK && retortFE == 921_600 && forgeFE == 518_400 && retortWork == retortFE
                            && forgeWork == forgeFE && loads == 2 && collected == 81 && campaigns == 9 && blocked == 8
                            && retained.size() == 12 && retort.progress() == 0 && furnace.progress() == 0
                            && power(retort).getEnergyStored() == 0 && supplyForge.getEnergyStored() == 0,
                    "No free work, hidden FE surplus or extra material transfers");
            for (int i = 0; i < 8; i++) h.assertTrue(port(retort).getStackInSlot(i).isEmpty(), "Retort fully accounted");
            for (int i = 0; i < 2; i++) h.assertTrue(forging.getStackInSlot(i).isEmpty(), "Forge fully accounted");
            var total = MaterialLedger.EMPTY;
            for (var stack : retained) total = total.plus(read(stack));
            var reduced = SteelProcess.prepare(ore(1), fuel(1)).products();
            var carburized = SteelProcess.prepare(reduced.get(0), reduced.get(3)).products();
            var expected = metal(81 * INGOT + 9 * OFFCUT).plus(read(reduced.get(1)).times(63))
                    .plus(read(reduced.get(2)).times(63)).plus(read(carburized.get(2)).times(63))
                    .plus(read(carburized.get(3)).times(63));
            h.assertTrue(input.totalMicrograms() == total.totalMicrograms() && total.equals(expected)
                            && input.elementalComposition().equals(total.elementalComposition()),
                    "All 81 frames, both steel tails and eight gas and residue packets balance the actual input");
            done = true;
            System.out.println("STEEL_SCALE_PASS ore=63 charcoal=63 batches=9 casts=18 ingots=81 frames=81 loads=2"
                    + " retained=12 blocked=8 retort_FE=" + retortFE + " forge_FE=" + forgeFE + " total_FE=" + (retortFE + forgeFE)
                    + " steel_tail_ug=254032254000 iron_tail_ug=4032 carbon_tail_ug=564967741968"
                    + " total_ug=" + total.totalMicrograms() + " ticks=" + t);
            h.succeed();
        }
    }
}
