package org.astratech.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerSynchronizer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.tinbronze.MetallurgicalRetortBlock;
import org.astratech.content.tinbronze.MetallurgicalRetortBlockEntity;
import org.astratech.content.tinbronze.MetallurgicalRetortMenu;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeMenus;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MetallurgicalRetortMenuGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 2);
    private MetallurgicalRetortMenuGameTests() { }

    @GameTest(template = "empty")
    public static void ordinaryClicksAndPartialShiftTransfersCannotDuplicateMetal(GameTestHelper helper) {
        MetallurgicalRetortBlockEntity furnace = build(helper);
        FakePlayer player = player(helper, furnace);
        MetallurgicalRetortMenu menu = (MetallurgicalRetortMenu) furnace.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        furnace.items().insertItem(0, new ItemStack(Items.COPPER_INGOT, 62), false);
        player.getInventory().setItem(9, new ItemStack(Items.COPPER_INGOT, 3));
        player.getInventory().setItem(10, TinBronzeContent.TIN_INGOT.toStack());
        menu.clicked(8, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(9, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(furnace.items().getStackInSlot(0).getCount() == 64
                        && player.getInventory().getItem(9).getCount() == 1
                        && furnace.items().getStackInSlot(1).is(TinBronzeContent.TIN_INGOT.get()),
                "Shift transfer moves only the two copper units that fit and routes tin to its actual reagent slot");
        menu.clicked(0, 1, ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().getCount() == 32 && furnace.items().getStackInSlot(0).getCount() == 32,
                "Secondary pickup withdraws exactly half the copper through the guarded copy view");
        for (int slot = 2; slot < 8; slot++) {
            menu.clicked(slot, 0, ClickType.PICKUP, player);
            helper.assertTrue(menu.getCarried().getCount() == 32 && furnace.items().getStackInSlot(slot).isEmpty(),
                    "A cursor cannot insert copper into product slot " + slot);
        }
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().isEmpty() && furnace.items().getStackInSlot(0).getCount() == 64,
                "Returning the half stack conserves all copper");
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(1, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(player.getInventory().countItem(Items.COPPER_INGOT) == 65
                        && player.getInventory().countItem(TinBronzeContent.TIN_INGOT.get()) == 1,
                "Input withdrawal through real menu clicks neither loses nor duplicates either metal");
        player.setPos(furnace.getBlockPos().getX() + 9.0, furnace.getBlockPos().getY(), furnace.getBlockPos().getZ());
        menu.clicked(8, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(!menu.stillValid(player) && furnace.items().getStackInSlot(0).isEmpty(),
                "Distant menu clicks cannot reinsert feed");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void nativeMenuPacketsCarryExactFeAndStructureFaultCoordinates(GameTestHelper helper) {
        MetallurgicalRetortBlockEntity furnace = build(helper);
        furnace.items().insertItem(0, new ItemStack(Items.COPPER_INGOT), false);
        furnace.items().insertItem(1, TinBronzeContent.TIN_INGOT.toStack(), false);
        furnace.energyStorage().receiveEnergy(512, false);
        furnace.processTick();
        FakePlayer player = player(helper, furnace);
        MetallurgicalRetortMenu server = (MetallurgicalRetortMenu) furnace.createMenu(1, player.getInventory(), player);
        FriendlyByteBuf extra = new FriendlyByteBuf(Unpooled.buffer());
        MetallurgicalRetortMenu remote;
        try {
            extra.writeBlockPos(furnace.getBlockPos());
            remote = TinBronzeMenus.METALLURGICAL_RETORT.get().create(1, player.getInventory(), extra);
        } finally { extra.release(); }
        server.setSynchronizer(new Wire(remote));
        helper.assertTrue(remote.progressTicks() == 1 && remote.energyStored() == 496 && remote.energyCapacity() == 32000
                        && remote.inspection().formed() && remote.getSlot(1).getItem().is(TinBronzeContent.TIN_INGOT.get()),
                "Normal menu packets synchronize the real paid alloying tick, energy and tin slot");
        BlockPos blocked = POS.south();
        helper.setBlock(blocked, Blocks.STONE);
        server.broadcastChanges();
        helper.assertTrue(!remote.inspection().formed() && remote.inspection().position().equals(helper.absolutePos(blocked)),
                "Structure failure packets identify the actual blocked reaction cell");
        Wire wire = new Wire(remote);
        for (int[] value : new int[][]{{10, -30_000_001}, {12, -64}, {14, 29_000_033}}) {
            wire.sendDataChange(server, value[0], value[1] & 65535);
            wire.sendDataChange(server, value[0] + 1, value[1] >>> 16);
        }
        helper.assertTrue(remote.inspection().position().equals(new BlockPos(-30_000_001, -64, 29_000_033)),
                "The actual signed-short codec preserves full world coordinates");
        helper.succeed();
    }

    private static MetallurgicalRetortBlockEntity build(GameTestHelper helper) {
        for (int up = -1; up <= 1; up++) for (int depth = 0; depth <= 2; depth++) for (int right = -1; right <= 1; right++) {
            if (up == 0 && depth == 0 && right == 0) continue;
            helper.setBlock(POS.offset(right, up, depth), up == 0 && right == 0 && depth == 1 ? Blocks.AIR
                    : up == 1 && right == 0 && depth == 1 ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : ModContent.KILN_BRICKS.get());
        }
        helper.setBlock(POS, TinBronzeContent.METALLURGICAL_RETORT.get().defaultBlockState().setValue(MetallurgicalRetortBlock.FACING, Direction.NORTH));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
    }

    private static FakePlayer player(GameTestHelper helper, MetallurgicalRetortBlockEntity furnace) {
        FakePlayer player = new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "retort-menu-test"));
        var pos = furnace.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() - 1.5);
        return player;
    }

    private record Wire(MetallurgicalRetortMenu remote) implements ContainerSynchronizer {
        @Override public void sendInitialData(AbstractContainerMenu menu, NonNullList<ItemStack> stacks, ItemStack carried, int[] data) {
            remote.initializeContents(menu.getStateId(), stacks.stream().map(ItemStack::copy).toList(), carried.copy());
            for (int index = 0; index < data.length; index++) sendDataChange(menu, index, data[index]);
        }
        @Override public void sendSlotChange(AbstractContainerMenu menu, int slot, ItemStack stack) { remote.setItem(slot, menu.getStateId(), stack.copy()); }
        @Override public void sendCarriedChange(AbstractContainerMenu menu, ItemStack stack) { remote.setCarried(stack.copy()); }
        @Override public void sendDataChange(AbstractContainerMenu menu, int index, int value) {
            FriendlyByteBuf wire = new FriendlyByteBuf(Unpooled.buffer());
            try {
                new ClientboundContainerSetDataPacket(menu.containerId, index, value).write(wire);
                var packet = new ClientboundContainerSetDataPacket(wire);
                remote.setData(packet.getId(), packet.getValue());
            } finally { wire.release(); }
        }
    }
}
