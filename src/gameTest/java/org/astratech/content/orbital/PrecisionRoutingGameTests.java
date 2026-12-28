package org.astratech.content.orbital;

import io.netty.buffer.Unpooled;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.precision.PrecisionMachineBlock;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.precision.PrecisionMachineEntity.Outlet;
import org.astratech.content.precision.PrecisionMachineEntity.Status;
import org.astratech.content.precision.PrecisionMenu;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.registry.MaterialBlocks;

/** Mirror the actual menu data and slot events into a detached menu with no block entity reference. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrecisionRoutingGameTests {
    private static final BlockPos P = new BlockPos(3, 2, 3);
    private static final String KEY = "precision.astratech.";
    private static final int OUT = PrecisionMachineEntity.OUTPUT;
    private PrecisionRoutingGameTests() { }

    private static void cycle(Player player, PrecisionMachineEntity pad) {
        var pos = pad.getBlockPos();
        player.setPos(pos.getCenter().add(0, 0, -2.5));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.HOPPER));
        pad.getBlockState().use(player.level(), player, InteractionHand.MAIN_HAND,
                new BlockHitResult(pos.getCenter(), Direction.NORTH, pos, false));
    }
    private static PrecisionMenu mirror(Player player, PrecisionMachineEntity pad, PrecisionMenu server) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeBlockPos(pad.getBlockPos()).writeByte(pad.station().ordinal());
            var view = new PrecisionMenu(8, player.getInventory(), buf);
            server.addSlotListener(new ContainerListener() {
                @Override public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack item) {
                    if (slot < PrecisionMenu.END) view.getSlot(slot).set(item.copy());
                }
                @Override public void dataChanged(AbstractContainerMenu menu, int slot, int value) {
                    view.setData(slot, (short) value);
                }
            });
            return view;
        } finally { buf.release(); }
    }
    private static void check(GameTestHelper h, PrecisionMenu view, Outlet expected, boolean blocked) {
        h.assertTrue(view.status() == Status.COLLECT && view.outlet() == expected && view.outletBlocked() == blocked
                && view.locked() && view.statusLabel().equals(Component.translatable(KEY + "automation.outlet."
                + expected.name().toLowerCase(Locale.ROOT))), "Expected " + expected + ", got " + view.status() + "/" + view.outlet());
    }
    private static ItemStack gas(String id, int grams) {
        return ImpurityMaterials.create(MineralDeposits.amount(id, grams * 1_000_000L));
    }

    @GameTest(template = "empty", batch = "precision_automation", timeoutTicks = 330)
    public static void trialMenuReportsActualOutletAndClearsAfterDispatch(GameTestHelper h) {
        for (var tile : BlockPos.betweenClosed(P.offset(-1, -1, -1), P.offset(1, -1, 1)))
            h.setBlock(tile, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        for (int y = 0; y < 3; ++y) h.setBlock(P.south().above(y), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
        h.setBlock(P, OrbitalContent.LAUNCH_CONTROLLER.get().defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
        PrecisionMachineEntity pad = TestStackData.getBlockEntity(h, P);
        var player = h.makeMockPlayer();
        var manual = new PrecisionMenu(7, player.getInventory(), pad);
        h.assertTrue(!manual.automatic() && manual.statusLabel().equals(Component.translatable(KEY + "status.input"))
                && manual.inputLabel(0).equals(Component.translatable(KEY + "feed.launch_controller.0")), "Original manual hints");
        cycle(player, pad);
        var server = new PrecisionMenu(8, player.getInventory(), pad);
        var view = mirror(player, pad, server);
        var selected = Component.translatable(KEY + "automation.selected", Component.translatable(KEY + "program.ground_test"));
        h.assertTrue(view.automatic() && view.programLabel().equals(selected)
                && view.inputLabel(2).equals(Component.translatable(KEY + "automation.feed.ground_test.2"))
                && view.statusLabel().equals(Component.translatable(KEY + "automation.feed")), "Selected trial before loading");
        var cooler = new ItemStack(EngineeringComponentContent.GLASS_COOLER.get());
        h.assertTrue(pad.items().insertItem(0, cooler.copy(), false).isEmpty()
                && pad.items().insertItem(1, gas("hydrogen", 12), false).isEmpty()
                && pad.items().insertItem(2, gas("oxygen", 97), false).isEmpty(), "Trial charge");
        pad.processTick();
        server.broadcastChanges();
        h.assertTrue(view.programLabel().equals(selected) && view.status() == Status.POWER && view.paid() == 0
                && view.statusLabel().equals(Component.translatable(KEY + "status.power")), "Unpowered job retains its label");
        int[] due = {0}, energy = {6_400 - pad.energyStorage().receiveEnergy(512, false)};
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First funded tick"))
                .thenExecuteFor(257, () -> {
                    long now = h.getLevel().getGameTime(), elapsed = now - start;
                    if (energy[0] > 0) energy[0] -= pad.energyStorage().receiveEnergy(energy[0], false);
                    server.broadcastChanges();
                    h.assertTrue(view.programLabel().equals(selected), "Keep active job visible throughout the batch");
                    if (elapsed <= 200) {
                        h.assertTrue(view.status() == Status.RUNNING && view.paid() == 32 * elapsed && view.locked()
                                && view.statusLabel().equals(Component.translatable(KEY + "status.running")), "Paid progress " + elapsed);
                        return;
                    }
                    if (elapsed == 201) {
                        check(h, view, Outlet.PENDING, false);
                        h.assertTrue(energy[0] == 0 && view.energy() == 0, "Exact trial bill");
                        return;
                    }
                    if ((now & 7L) != 0) return;
                    switch (++due[0]) {
                        case 1 -> {
                            check(h, view, Outlet.REUSED, false);
                            h.assertTrue(ItemStack.matches(view.getSlot(0).getItem(), cooler), "Cooler returned first");
                        }
                        case 2 -> {
                            check(h, view, Outlet.NO_HOPPER, true);
                            h.setBlock(P.north(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.SOUTH));
                        }
                        case 3 -> {
                            check(h, view, Outlet.REVERSED, true);
                            h.setBlock(P.north(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
                            h.setBlock(P.north().west(), Blocks.REDSTONE_BLOCK);
                        }
                        case 4 -> {
                            check(h, view, Outlet.LOCKED, true);
                            HopperBlockEntity hopper = TestStackData.getBlockEntity(h, P.north());
                            for (int i = 0; i < hopper.getContainerSize(); ++i) hopper.setItem(i, new ItemStack(Items.STONE, 64));
                            h.setBlock(P.north().west(), Blocks.AIR);
                        }
                        case 5 -> {
                            check(h, view, Outlet.FULL, true);
                            h.assertTrue(view.getSlot(OUT).hasItem() && view.getSlot(OUT + 1).hasItem(), "Blocked outputs retained");
                            HopperBlockEntity hopper = TestStackData.getBlockEntity(h, P.north());
                            hopper.setItem(0, ItemStack.EMPTY);
                            hopper.setItem(1, ItemStack.EMPTY);
                        }
                        case 6 -> {
                            check(h, view, Outlet.SENT, false);
                            h.assertTrue(!view.getSlot(OUT).hasItem() && view.getSlot(OUT + 1).hasItem(), "Only one move on recovery");
                        }
                        case 7 -> {
                            HopperBlockEntity hopper = TestStackData.getBlockEntity(h, P.north());
                            h.assertTrue(view.status() == Status.INPUT && !view.locked() && !view.outletBlocked()
                                    && view.outlet() == Outlet.PENDING && !view.getSlot(OUT + 1).hasItem()
                                    && ImpurityMaterials.requireContents(hopper.getItem(0)).totalMicrograms() == 108_000_000L
                                    && ItemStack.matches(hopper.getItem(1), gas("oxygen", 1)), "Water and exact remainder, no stale warning");
                        }
                        default -> throw new AssertionError("Unexpected transfer pass");
                    }
                }).thenExecute(() -> {
                    cycle(player, pad);
                    var stopped = new PrecisionMenu(9, player.getInventory(), pad);
                    h.assertTrue(due[0] == 7 && !stopped.automatic() && !server.stillValid(player)
                            && stopped.programLabel().equals(Component.translatable(KEY + "program.idle")), "Manual menu restored");
                    System.out.println("PRECISION_ROUTING_UI_PASS FE=6400 outlets=7");
                }).thenSucceed();
    }
}
