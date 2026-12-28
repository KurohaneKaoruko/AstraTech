package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelProcess;
import org.astratech.content.steel.SteelRetortBlock;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.ModContent;

/** Ordinary costs are pinned independently of the campaign implementation. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SteelCampaignGameTests {
    static final String BATCH = "steel_campaign";
    static final String KEY = "SteelState";
    static final BlockPos FRONT = new BlockPos(3, 2, 3);
    static final BlockPos HOOD = FRONT.south().above();
    static final int COST = 115_200;
    static final long PER_ORE = 4_178_000_000_000L;
    static final long INGOT = 17_750_000_000L;
    static final long OFFCUT = 4_475_806_000L;

    private SteelCampaignGameTests() { }

    static ItemStack ore(int count) { return new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get(), count); }
    static ItemStack fuel(int count) { return new ItemStack(Items.CHARCOAL, count); }
    static ItemStack ingots(int count) { return new ItemStack(SteelContent.STEEL_INGOT.get(), count); }
    static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    static MaterialLedger metal(long mass) { return MaterialLedger.of(SteelMaterials.steelLot(), mass); }
    static IItemHandler port(SteelRetortBlockEntity r) {
        return r.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH).orElseThrow(IllegalStateException::new);
    }
    static IEnergyStorage power(SteelRetortBlockEntity r) {
        return r.getCapability(ForgeCapabilities.ENERGY, Direction.NORTH).orElseThrow(IllegalStateException::new);
    }
    static CompoundTag state(SteelRetortBlockEntity r) { return r.saveWithFullMetadata().getCompound(KEY); }

    static SteelRetortBlockEntity build(GameTestHelper h) {
        for (int y = -1; y <= 1; y++) for (int z = 0; z < 3; z++) for (int x = -1; x <= 1; x++) {
            var cell = FRONT.offset(x, y, z);
            if (cell.equals(FRONT)) continue;
            var block = cell.equals(HOOD) ? ChemistryContent.LIME_KILN_GAS_HOOD.get()
                    : cell.equals(HOOD.below()) ? Blocks.AIR : ModContent.KILN_BRICKS.get();
            h.setBlock(cell, block.defaultBlockState());
        }
        h.setBlock(FRONT, SteelContent.STEEL_RETORT.get().defaultBlockState().setValue(SteelRetortBlock.FACING, Direction.NORTH));
        SteelRetortBlockEntity r = TestStackData.getBlockEntity(h, FRONT);
        h.assertTrue(!r.campaignMode() && r.inspection().formed() && state(r).getInt("Version") == 1,
                "Unmodified retorts default to the original single heat");
        return r;
    }

    static void faceHood(GameTestHelper h, ServerPlayer p) {
        BlockPos pos = h.absolutePos(HOOD);
        p.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() - 0.5);
        p.setYRot(0);
        p.setXRot(62);
    }
    static BlockHitResult top(GameTestHelper h) {
        BlockPos pos = h.absolutePos(HOOD);
        return new BlockHitResult(pos.getCenter().add(0, 0.5, 0), Direction.UP, pos, false);
    }
    static void load(GameTestHelper h, ServerPlayer p, ItemStack stack) {
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        h.assertTrue(p.gameMode.useItemOn(p, h.getLevel(), stack, InteractionHand.MAIN_HAND, top(h)).consumesAction(),
                "Use the real top of the complete retort");
    }
    static void toggle(GameTestHelper h, ServerPlayer p, SteelRetortBlockEntity r, boolean expected) {
        var string = new ItemStack(Items.STRING);
        load(h, p, string);
        h.assertTrue(r.campaignMode() == expected && ItemStack.matches(string, new ItemStack(Items.STRING)),
                "String operates the selector without being consumed");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }
    static SteelRetortBlockEntity start(GameTestHelper h, int quantity) {
        var r = build(h);
        // The north face is occupied throughout the test. All hand operations use the hood above.
        h.setBlock(FRONT.north(), Blocks.STONE);
        try (GameTestPlayers players = new GameTestPlayers(h)) {
            var p = players.create();
            faceHood(h, p);
            toggle(h, p, r, true);
            ItemStack input = ore(quantity), charcoal = fuel(quantity);
            load(h, p, input);
            load(h, p, charcoal);
            h.assertTrue(input.isEmpty() && charcoal.isEmpty() && ItemStack.matches(port(r).getStackInSlot(0), ore(quantity))
                    && ItemStack.matches(port(r).getStackInSlot(1), fuel(quantity)), "Both full charges leave the player's hands");
        }
        return r;
    }
    static int supply(GameTestHelper h, IEnergyStorage power, int amount) {
        int remaining = amount;
        while (remaining > 0) {
            int before = power.getEnergyStored();
            int accepted = Math.min(remaining, 512);
            h.assertTrue(power.receiveEnergy(remaining, true) == accepted && power.getEnergyStored() == before
                            && power.receiveEnergy(remaining, false) == accepted && power.getEnergyStored() == before + accepted,
                    "Only the real FE transfer pays the furnace");
            remaining -= accepted;
        }
        return amount;
    }
    static void stale(GameTestHelper h, IItemHandler old, IEnergyStorage oldPower) {
        h.assertTrue(!oldPower.canReceive() && oldPower.receiveEnergy(64, false) == 0 && oldPower.getEnergyStored() == 0
                        && old.getStackInSlot(0).isEmpty() && !old.insertItem(0, ore(7), false).isEmpty()
                        && old.extractItem(2, 64, false).isEmpty(), "Retired item and energy handles stay inert");
    }
    static SteelRetortBlockEntity reload(GameTestHelper h, SteelRetortBlockEntity old) {
        old.processTick();
        var oldI = port(old);
        var oldE = power(old);
        var saved = old.saveWithFullMetadata();
        var next = (SteelRetortBlockEntity) BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved.copy());
        h.getLevel().removeBlockEntity(old.getBlockPos());
        h.getLevel().setBlockEntity(next);
        next.processTick();
        h.assertTrue(!next.quarantined() && next.campaignMode() && state(next).equals(saved.getCompound(KEY)),
                "Physical reload preserves the complete state and world tick");
        stale(h, oldI, oldE);
        return next;
    }
    static List<ItemStack> expectProducts(GameTestHelper h, SteelRetortBlockEntity r, int batches) {
        var items = port(r);
        List<ItemStack> out = new ArrayList<>();
        var all = MaterialLedger.EMPTY;
        int ingotCount = 0;
        for (int slot = 2; slot < SteelRetortBlockEntity.SLOTS; slot++) {
            ItemStack preview = items.extractItem(slot, 64, true);
            h.assertTrue(!preview.isEmpty() && preview.getCount() <= preview.getMaxStackSize()
                            && ItemStack.matches(preview, items.getStackInSlot(slot)), "Exact physical output preview at " + slot);
            if (preview.is(SteelContent.STEEL_INGOT.get())) ingotCount += preview.getCount();
            all = all.plus(read(preview));
            out.add(preview);
        }
        int units = batches * 7;
        var input = read(ore(units)).plus(read(fuel(units)));
        var reduced = SteelProcess.prepare(ore(1), fuel(1)).products();
        var carburized = SteelProcess.prepare(reduced.get(0), reduced.get(3)).products();
        var expected = List.of(metal(INGOT * 445 * batches), read(reduced.get(1)).times(units),
                read(reduced.get(2)).times(units), metal(OFFCUT * batches),
                read(carburized.get(2)).times(units), read(carburized.get(3)).times(units));
        h.assertTrue(ingotCount == 445 * batches, "All calibrated ingots occupy legal output stacks");
        for (int i = 1; i < 6; i++) {
            var stack = items.getStackInSlot(2 + i);
            h.assertTrue(ItemStack.matches(stack, ImpurityMaterials.create(expected.get(i))) && read(stack).equals(expected.get(i)),
                    "Every coproduct retains the actual single-heat lot at output " + i);
        }
        h.assertTrue(input.totalMicrograms() == units * PER_ORE && all.totalMicrograms() == input.totalMicrograms()
                        && all.elementalComposition().equals(input.elementalComposition())
                        && expected.get(1).totalMicrograms() == units * 840_000_000_000L
                        && expected.get(2).totalMicrograms() == units * 2_200_000_000_000L
                        && expected.get(4).totalMicrograms() == units * 64L
                        && expected.get(5).totalMicrograms() == units * 8_967_741_936L,
                "All carbon monoxide, ash, gangue, unreacted oxide, iron, carbon and alloy are retained");
        return out;
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 80)
    public static void hoodIsScopedAndShortChargesWaitWithoutPayment(GameTestHelper h) {
        var r = build(h);
        var first = port(r);
        var firstE = power(r);
        var players = new GameTestPlayers(h);
        try {
            var p = players.create();
            faceHood(h, p);
            var pos = h.absolutePos(HOOD);
            var hood = h.getLevel().getBlockState(pos);
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STRING));
            h.assertTrue(!hood.use(h.getLevel(), p, InteractionHand.OFF_HAND, top(h)).consumesAction(), "Pass offhand to vanilla");
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            h.assertTrue(!hood.use(h.getLevel(), p, InteractionHand.MAIN_HAND, top(h)).consumesAction(), "Unrelated held items pass");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STRING));
            var side = new BlockHitResult(pos.getCenter(), Direction.NORTH, pos, false);
            h.assertTrue(!hood.use(h.getLevel(), p, InteractionHand.MAIN_HAND, side).consumesAction(), "Non-top hit passes");
            p.setGameMode(GameType.ADVENTURE);
            h.assertTrue(!hood.use(h.getLevel(), p, InteractionHand.MAIN_HAND, top(h)).consumesAction(), "Respect build permissions");
            p.setGameMode(GameType.SURVIVAL);
            h.setBlock(FRONT.east(), Blocks.AIR);
            h.assertTrue(!hood.use(h.getLevel(), p, InteractionHand.MAIN_HAND, top(h)).consumesAction()
                    && !r.campaignMode(), "No forwarding on an incomplete shell");
            h.setBlock(FRONT.east(), ModContent.KILN_BRICKS.get());
            toggle(h, p, r, true);
            stale(h, first, firstE);
            var items = port(r);
            for (ItemStack rejected : List.of(ore(65), ore(1).setHoverName(Component.literal("named ore")),
                    new ItemStack(Items.IRON_INGOT), new ItemStack(Items.RAW_IRON), new ItemStack(Items.COAL),
                    fuel(2).setHoverName(Component.literal("named charcoal")), ImpurityMaterials.create(metal(INGOT)))) {
                for (int slot = 0; slot < 2; slot++) {
                    CompoundTag before = state(r);
                    h.assertTrue(!items.isItemValid(slot, rejected)
                                    && ItemStack.matches(items.insertItem(slot, rejected, true), rejected)
                                    && ItemStack.matches(items.insertItem(slot, rejected, false), rejected)
                                    && state(r).equals(before), "Reject unrelated, extra-tagged and oversized feed");
                }
            }
            var six = ore(6);
            h.assertTrue(items.insertItem(0, six, true).isEmpty() && items.getStackInSlot(0).isEmpty()
                            && items.insertItem(0, six, false).isEmpty() && items.insertItem(1, fuel(7), false).isEmpty(),
                    "Stack admission simulation");
            six.setCount(7);
            toggle(h, p, r, true);
            supply(h, power(r), 512);
            h.runAfterDelay(6, () -> {
                try (players) {
                    h.assertTrue(r.progress() == 0 && power(r).getEnergyStored() == 512 && state(r).getInt("CampaignPaidFE") == 0
                                    && items.getStackInSlot(0).getCount() == 6 && items.extractItem(0, 64, false).isEmpty(),
                            "Six ore cannot start a heat and the sender cannot mutate an inserted stack");
                    p.setShiftKeyDown(true);
                    load(h, p, ItemStack.EMPTY);
                    h.assertTrue(p.getInventory().countItem(ore(1).getItem()) == 6 && p.getInventory().countItem(Items.CHARCOAL) == 7,
                            "Sneak-empty retrieves both exact inputs");
                    p.setShiftKeyDown(false);
                    p.getInventory().selected = 4;
                    toggle(h, p, r, false);
                    h.assertTrue(state(r).getInt("Version") == 1 && !state(r).contains("CampaignPaidFE")
                                    && port(r).isItemValid(0, new ItemStack(Items.IRON_INGOT)) && power(r).getEnergyStored() == 512,
                            "Returning to ordinary mode preserves stored energy and all single-heat options");
                }
                System.out.println("STEEL_CAMPAIGN_PORT_PASS ore=6 charcoal=7 paid=0 retained_FE=512 invalid=7 returned=true");
                h.succeed();
            });
        } catch (RuntimeException | Error failure) { players.close(); throw failure; }
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 2000)
    public static void sevenChargesRetainAllProductsAfterLowPowerAndShellRepair(GameTestHelper h) {
        var first = start(h, 7);
        supply(h, power(first), 63);
        first.processTick();
        h.runAfterDelay(3, () -> {
            first.processTick();
            h.assertTrue(first.progress() == 0 && first.result() == MaterialProcessRuntime.Result.NEEDS_HEAT
                    && power(first).getEnergyStored() == 63, "Low power remains buffered");
            supply(h, power(first), 1);
        });
        h.runAfterDelay(8, () -> {
            first.processTick();
            h.assertTrue(first.progress() == 1 && power(first).getEnergyStored() == 0
                            && state(first).getInt("CampaignPaidFE") == 64, "The next FE funds just one work step");
            h.setBlock(FRONT.east(), Blocks.AIR);
            supply(h, power(first), 32_000);
        });
        h.runAfterDelay(16, () -> {
            first.processTick();
            h.assertTrue(first.progress() == 1 && power(first).getEnergyStored() == 32_000
                            && first.result() == MaterialProcessRuntime.Result.NEEDS_STRUCTURE,
                    "Paid work waits with the furnace lining removed");
            h.setBlock(FRONT.east(), ModContent.KILN_BRICKS.get());
        });
        h.runAfterDelay(525, () -> {
            h.assertTrue(first.progress() == 501 && power(first).getEnergyStored() == 0, "Exactly 500 further steps");
            supply(h, power(first), 32_000);
        });
        h.runAfterDelay(875, () -> {
            var r = reload(h, first);
            h.assertTrue(r.progress() > 700 && r.progress() < 1001 && state(r).getInt("CampaignPaidFE") == r.progress() * 64
                            && power(r).getEnergyStored() + r.progress() * 64 == 64_064, "Mid-carburization charge paid once");
            h.runAfterDelay(160, () -> {
                h.assertTrue(r.progress() == 1001 && power(r).getEnergyStored() == 0, "Exact outage on the restored retort");
                supply(h, power(r), 32_000);
            });
            h.runAfterDelay(670, () -> {
                h.assertTrue(r.progress() == 1501 && power(r).getEnergyStored() == 0 && port(r).getStackInSlot(2).isEmpty(),
                        "No outputs escape midway through the last recast");
                supply(h, power(r), 19136);
            });
            h.runAfterDelay(980, () -> {
                expectProducts(h, r, 1);
                h.assertTrue(r.progress() == 0 && power(r).getEnergyStored() == 0
                                && port(r).getStackInSlot(0).isEmpty() && port(r).getStackInSlot(1).isEmpty()
                                && state(r).getInt("CampaignPaidFE") == 0 && state(r).getCompound("Batch").isEmpty(),
                        "18 fully paid single-heat equivalents, all six outputs and no open work");
                System.out.println("STEEL_CAMPAIGN_HEAT_PASS ore=7 charcoal=7 steps=1800 FE=115200 ingots=445 packets=5"
                        + " steel_tail_ug=4475806000 iron_tail_ug=448 total_ug=29246000000000");
                h.succeed();
            });
        });
    }

    private static void putSlot(CompoundTag save, int slot, ItemStack item) {
        var entry = TestStackData.save(item);
        entry.putInt("Slot", slot);
        save.getCompound(KEY).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(entry);
    }
    private static void restore(GameTestHelper h, SteelRetortBlockEntity r, CompoundTag save) {
        var old = port(r);
        var fe = power(r);
        r.loadCustomOnly(save.copy(), h.getLevel().registryAccess());
        h.assertTrue(!r.quarantined() && r.campaignMode() && state(r).equals(save.getCompound(KEY)),
                "Restore exact paid tag, including all stored outputs");
        stale(h, old, fe);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1860)
    public static void fullOutputHoldsTheActualLastPaymentWithoutRebilling(GameTestHelper h) {
        var r = start(h, 7);
        supply(h, power(r), 32_000);
        class Paid {
            int sent = 32_000;
            int blocked;
            void tick() {
                r.processTick();
                r.processTick();
                int paid = blocked == 7 && r.progress() == 0 ? COST : r.progress() * 64;
                h.assertTrue(paid + power(r).getEnergyStored() == sent, "Every spent FE belongs to this charge");
                if (blocked == 0) {
                    if (sent < COST && power(r).getEnergyStored() < 512) {
                        sent += supply(h, power(r), Math.min(512, COST - sent));
                    }
                    if (r.progress() != 1800) return;
                    h.assertTrue(sent == COST && power(r).getEnergyStored() == 0 && state(r).getInt("CampaignPaidFE") == COST,
                            "Every one of the 1800 steps was paid by the real FE capability");
                    var full = r.saveWithFullMetadata();
                    putSlot(full, 2, ingots(1));
                    restore(h, r, full);
                    blocked = 1;
                    return;
                }
                if (blocked <= 6) {
                    h.assertTrue(r.progress() == 1800 && r.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                                    && power(r).getEnergyStored() == 0 && state(r).getInt("CampaignPaidFE") == COST
                                    && port(r).getStackInSlot(2).getCount() == 1 && port(r).getStackInSlot(3).isEmpty()
                                    && port(r).getStackInSlot(0).getCount() == 7 && port(r).getStackInSlot(1).getCount() == 7,
                            "A 64-ingot output needs its whole reserved stack");
                    if (++blocked == 7) {
                        h.assertTrue(ItemStack.matches(port(r).extractItem(2, 1, false), ingots(1)), "Free the reserved stack");
                    }
                    return;
                }
                h.assertTrue(port(r).getStackInSlot(2).getCount() == 64 && r.progress() == 0 && power(r).getEnergyStored() == 0, "One unpaid commit tick only");
                expectProducts(h, r, 1);
                System.out.println("STEEL_CAMPAIGN_BLOCK_PASS occupied=1 released=1 blocked_ticks=6 paid_FE=115200 final=64 extra_FE=0");
                h.succeed();
            }
        }
        var proof = new Paid();
        h.startSequence().thenIdle(1).thenExecuteFor(1855, proof::tick);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 90)
    public static void dismantledControllerRetainsPaymentAndSupersedesOldPorts(GameTestHelper h) {
        var r = start(h, 7);
        h.setBlock(FRONT.north(), Blocks.AIR);
        supply(h, power(r), 139);
        h.runAfterDelay(6, () -> {
            r.processTick();
            h.assertTrue(r.progress() == 2 && power(r).getEnergyStored() == 11, "Pay two steps before removal");
            var old = port(r);
            var fe = power(r);
            r.onChunkUnloaded();
            stale(h, old, fe);
            r.onLoad();
            stale(h, old, fe);
            old = port(r);
            fe = power(r);
            var saved = state(r);
            var pos = r.getBlockPos();
            h.getLevel().destroyBlock(pos, true);
            r.recoverOnRemoval();
            stale(h, old, fe);
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(0.9));
            h.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(SteelContent.STEEL_RETORT.get().asItem()),
                    "Only one loaded retort, no loose feed");
            var body = drops.get(0).getItem().copy();
            drops.get(0).discard();
            h.assertTrue(TestStackData.blockEntityData(body).getCompound(KEY).equals(saved), "One exact saved body");
            try (var players = new GameTestPlayers(h)) {
                var p = players.create();
                p.setPos(pos.getX() + .5, pos.getY(), pos.getZ() - 2.5);
                p.setYRot(0);
                p.setItemInHand(InteractionHand.MAIN_HAND, body);
                var support = pos.below();
                var hit = new BlockHitResult(support.getCenter().add(0, .5, 0), Direction.UP, support, false);
                h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(p, InteractionHand.MAIN_HAND, body, hit))
                        .consumesAction() && body.isEmpty(), "Consume the one body on normal placement");
            }
            SteelRetortBlockEntity next = TestStackData.getBlockEntity(h, FRONT);
            next.processTick();
            h.assertTrue(next != r && next.campaignMode() && !next.quarantined() && state(next).equals(saved)
                    && next.inspection().formed(), "Same-tick replacement preserves both payments and all charge");
            supply(h, power(next), 53);
            h.runAfterDelay(4, () -> {
                h.assertTrue(next.progress() == 3 && state(next).getInt("CampaignPaidFE") == 192 && power(next).getEnergyStored() == 0,
                        "Only the unpaid step spent the 11 + 53 FE");
                System.out.println("STEEL_CAMPAIGN_RECOVERY_PASS bodies=1 retained_FE=11 paid_before=128 paid_after=192 ports=stale");
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    public static void tamperedReceiptsAndForeignLotsCannotStealACharge(GameTestHelper h) {
        var r = start(h, 7);
        supply(h, power(r), 512);
        r.processTick();
        h.assertTrue(r.progress() == 1, "Start from a real paid batch");
        var valid = r.saveWithFullMetadata();
        for (String what : List.of("cost", "missing", "downgrade", "time", "clock", "future", "mode", "recipe", "progress",
                "duration", "lot", "unknown", "short", "foreign", "carrier")) {
            var corrupted = valid.copy();
            var source = corrupted.getCompound(KEY);
            var paid = source.getCompound("Batch");
            var entries = source.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
            switch (what) {
                case "cost" -> source.putInt("CampaignPaidFE", 63);
                case "missing" -> source.remove("CampaignPaidFE");
                case "downgrade" -> { source.remove("CampaignPaidFE"); source.putInt("Version", 1); }
                case "time" -> source.remove("LastProcessTick");
                case "clock" -> source.putLong("LastProcessTick", Long.MIN_VALUE);
                case "future" -> source.putLong("LastProcessTick", h.getLevel().getGameTime() + 1);
                case "mode" -> paid.getCompound("InputSnapshot").putInt("StepFE", 16);
                case "recipe" -> paid.putString("Recipe", "astratech:hematite_carbothermic_reduction");
                case "progress" -> paid.putInt("Progress", 1599);
                case "duration" -> paid.putInt("Duration", 400);
                case "lot" -> paid.getCompound("Definition").putString("Input", "foreign");
                case "unknown" -> entries.getCompound(0).putInt("extra", 10);
                case "short" -> entries.getCompound(0).putByte("Count", (byte) 6);
                case "foreign" -> entries.getCompound(1).putString("id", "minecraft:coal");
                case "carrier" -> putSlot(corrupted, 7, ImpurityMaterials.create(metal(125)));
            }
            var before = source.copy();
            r.loadCustomOnly(corrupted, h.getLevel().registryAccess());
            r.processTick();
            h.assertTrue(r.quarantined() && r.progress() == 0 && state(r).equals(before) && source.equals(before)
                    && power(r).receiveEnergy(64, false) == 0 && port(r).getStackInSlot(0).isEmpty(),
                    "Retain all malformed data in quarantine after " + what);
        }
        var alternate = MaterialLot.mixture(SteelMaterials.IRON_TAILINGS, metal(125));
        var foreign = ImpurityMaterials.create(MaterialLedger.of(alternate, 125));
        var overflow = ImpurityMaterials.create(MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("carbon")),
                Long.MAX_VALUE));
        var blocked = valid.copy();
        putSlot(blocked, 4, foreign);
        putSlot(blocked, 7, overflow);
        restore(h, r, blocked);
        h.runAfterDelay(4, () -> {
            r.processTick();
            h.assertTrue(r.progress() == 1 && power(r).getEnergyStored() == 448
                            && r.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                            && ItemStack.matches(port(r).extractItem(4, 1, false), foreign),
                    "Different tailings with the same identity cannot be relabeled or merged");
            h.runAfterDelay(4, () -> {
                r.processTick();
                h.assertTrue(r.progress() == 1 && power(r).getEnergyStored() == 448
                                && r.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                                && ItemStack.matches(port(r).extractItem(7, 1, false), overflow),
                        "An overflowing carbon merge blocks without consuming work or deleting the original");
                h.runAfterDelay(12, () -> {
                    h.assertTrue(r.progress() == 8 && state(r).getInt("CampaignPaidFE") == 512 && power(r).getEnergyStored() == 0,
                            "Free space restores only the remaining seven steps");
                    System.out.println("STEEL_CAMPAIGN_GUARD_PASS tamper=15 foreign=1 overflow=1 recovered_FE=512");
                    h.succeed();
                });
            });
        });
    }
}
