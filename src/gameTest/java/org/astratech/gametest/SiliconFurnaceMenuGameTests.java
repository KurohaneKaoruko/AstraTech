package org.astratech.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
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
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.AstraTech;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.silicon.SiliconFurnaceMenu;
import org.astratech.content.silicon.SiliconMenus;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SiliconFurnaceMenuGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 2);
    private SiliconFurnaceMenuGameTests() { }

    @GameTest(template = "empty")
    public static void realClicksAndPartialShiftTransfersRespectEverySlot(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper);
        FakePlayer player = player(helper, furnace);
        ItemStack quartz = quartz();
        furnace.items().insertItem(1, new ItemStack(Items.CHARCOAL, 62), false);
        seedOutput(helper, furnace, 2, siliconKilogram());
        seedOutput(helper, furnace, 3, ImpurityMaterials.create(SiliconReductionProcess.ledger(
                SiliconContent.CARBON_MONOXIDE, 56_000_000L)));
        SiliconFurnaceMenu menu = open(player, furnace);
        player.getInventory().setItem(9, quartz);
        player.getInventory().setItem(10, new ItemStack(Items.CHARCOAL, 2));
        menu.setCarried(new ItemStack(Items.CHARCOAL));
        MaterialLedger before = stored(player, furnace, menu);
        menu.clicked(1, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().isEmpty() && furnace.items().getStackInSlot(1).getCount() == 63,
                "Normal PICKUP must write a merged stack through the guarded copy-returning inventory view");
        menu.clicked(SiliconFurnaceMenu.PLAYER_START, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(SiliconFurnaceMenu.PLAYER_START + 1, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(furnace.items().getStackInSlot(0).getCount() == 1
                        && furnace.items().getStackInSlot(1).getCount() == 64
                        && player.getInventory().getItem(10).getCount() == 1,
                "Shift-click must route exact quartz and only the single charcoal item that fits");
        menu.clicked(1, 1, ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().getCount() == 32 && furnace.items().getStackInSlot(1).getCount() == 32,
                "Secondary PICKUP must withdraw only half the existing reductant stack");
        menu.clicked(1, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().isEmpty() && furnace.items().getStackInSlot(1).getCount() == 64,
                "Returning a partial pickup must merge through the guarded setter without creating or losing charcoal");
        menu.clicked(0, 0, ClickType.PICKUP, player);
        helper.assertTrue(TestStackData.sameItemSameData(menu.getCarried(), quartz),
                "The normal player slot must return the exact quartz packet");
        for (int slot = 2; slot < 8; slot++) {
            ItemStack existing = menu.getSlot(slot).getItem().copy();
            menu.clicked(slot, 0, ClickType.PICKUP, player);
            helper.assertTrue(ItemStack.matches(menu.getSlot(slot).getItem(), existing)
                            && TestStackData.sameItemSameData(menu.getCarried(), quartz),
                    "Every output must reject cursor placement and swaps, slot=" + slot);
        }
        menu.clicked(SiliconFurnaceMenu.PLAYER_START, 0, ClickType.PICKUP, player);
        player.getInventory().setItem(0, player.getInventory().removeItemNoUpdate(9));
        menu.clicked(2, 0, ClickType.SWAP, player);
        helper.assertTrue(player.getInventory().getItem(0).getCount() == 1
                        && menu.getSlot(2).getItem().is(siliconKilogram().getItem()),
                "A hotbar SWAP cannot replace a real silicon product with the player's quartz packet");
        menu.clicked(0, 0, ClickType.SWAP, player);
        helper.assertTrue(player.getInventory().getItem(0).isEmpty() && menu.getSlot(0).hasItem(),
                "A legal hotbar SWAP into the empty feed slot must write the guarded view once");
        menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
        for (int slot = 1; slot < 8; slot++) menu.clicked(slot, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(player.getInventory().countItem(Items.CHARCOAL) == 65
                        && player.getInventory().countItem(siliconKilogram().getItem()) == 1
                        && stored(player, furnace, menu).equals(before),
                "Taking feed and both output forms back through real menu clicks must conserve all exact ledgers");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 70)
    public static void withdrawingActiveFeedCancelsImmediatelyAndPreservesTheReservedBatch(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper);
        FakePlayer player = player(helper, furnace);
        SiliconFurnaceMenu menu = open(player, furnace);
        furnace.items().insertItem(0, quartz(), false);
        furnace.items().insertItem(1, new ItemStack(Items.CHARCOAL), false);
        charge(furnace);
        MaterialLedger before = stored(player, furnace, menu);
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(furnace.progress() > 0 && furnace.energyStorage().getEnergyStored() < 32_000,
                    "The world ticker must have spent real FE on the reserved feed before recovery");
            menu.clicked(0, 0, ClickType.PICKUP, player);
            helper.assertTrue(furnace.progress() == 0 && !menu.getCarried().isEmpty(),
                    "Normal cursor extraction of active feed must cancel progress immediately");
            menu.clicked(SiliconFurnaceMenu.PLAYER_START, 0, ClickType.PICKUP, player);
            menu.clicked(1, 0, ClickType.QUICK_MOVE, player);
            helper.assertTrue(stored(player, furnace, menu).equals(before)
                            && player.getInventory().countItem(Items.CHARCOAL) == 1,
                    "Both reserved input lots must return intact without generating any output");
        });
        helper.runAfterDelay(55, () -> {
            helper.assertTrue(furnace.progress() == 0 && stored(player, furnace, menu).equals(before),
                    "Cancelled menu work must not resume after the input has left the furnace");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void distantAndReplacedControllersCannotKeepUsingAnOldMenu(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper);
        FakePlayer player = player(helper, furnace);
        SiliconFurnaceMenu menu = open(player, furnace);
        furnace.items().insertItem(0, quartz(), false);
        player.getInventory().setItem(9, new ItemStack(Items.CHARCOAL, 2));
        BlockPos absolute = furnace.getBlockPos();
        player.setPos(absolute.getX() + 8.5, absolute.getY() + 0.5, absolute.getZ() + 0.5);
        helper.assertTrue(menu.stillValid(player), "Exactly eight blocks from the center must remain valid");
        player.setPos(absolute.getX() + 8.51, absolute.getY() + 0.5, absolute.getZ() + 0.5);
        helper.assertTrue(!menu.stillValid(player), "Beyond eight blocks the menu must be invalid");
        menu.clicked(0, 0, ClickType.PICKUP, player);
        menu.clicked(SiliconFurnaceMenu.PLAYER_START, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(menu.getCarried().isEmpty() && player.getInventory().getItem(9).getCount() == 2
                        && furnace.items().getStackInSlot(0).getCount() == 1,
                "Invalid cursor and shift clicks may not move either player's or machine's stack");
        player.setPos(absolute.getX() + 0.5, absolute.getY() + 0.5, absolute.getZ() - 1.5);
        helper.setBlock(POS, Blocks.AIR);
        helper.setBlock(POS, SiliconContent.FURNACE.get().defaultBlockState().setValue(SiliconFurnaceBlock.FACING, Direction.NORTH));
        helper.assertTrue(!menu.stillValid(player), "A same-type replacement must not revive the old BE menu");
        menu.clicked(SiliconFurnaceMenu.PLAYER_START, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(menu.quickMoveStack(player, 0).isEmpty() && player.getInventory().getItem(9).getCount() == 2,
                "Both native and direct shift-click paths must reject the replaced BE");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void nativePacketsSynchronizeEnergyProgressProductsAndExactStructureFault(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper);
        furnace.items().insertItem(0, quartz(), false);
        furnace.items().insertItem(1, new ItemStack(Items.CHARCOAL), false);
        charge(furnace);
        furnace.processTick();
        FakePlayer player = player(helper, furnace);
        SiliconFurnaceMenu server = open(player, furnace);
        SiliconFurnaceMenu remote = networkMenu(helper, player(helper, furnace), furnace.getBlockPos());
        server.setSynchronizer(new PacketSynchronizer(remote));
        helper.assertTrue(remote.progressTicks() == furnace.progress() && remote.progressTicks() > 0
                        && remote.siliconGrams() == 280_000 && remote.remainingCost() == 12_768
                        && remote.energyStored() == furnace.energyStorage().getEnergyStored()
                        && remote.energyCapacity() == 32_000 && remote.result() == MaterialProcessRuntime.Result.PROGRESSED
                        && !remote.quarantined() && remote.inspection().formed()
                        && ItemStack.matches(remote.getSlot(0).getItem(), furnace.items().getStackInSlot(0)),
                "Initial native packets must carry slots, progress, exact FE reserve, capacity and live work status");
        BlockPos fault = POS.south();
        helper.setBlock(fault, Blocks.COBBLESTONE);
        server.broadcastChanges();
        helper.assertTrue(remote.inspection().failure() == ProcessingStructure.Failure.MISSING_COMPONENT
                        && remote.inspection().position().equals(helper.absolutePos(fault))
                        && remote.inspection().expected().equals(Component.translatable(
                                "message.astratech.processing.structure.expected_air")),
                "A blocked chamber must synchronize its exact world coordinates and expected clear-air requirement");
        helper.setBlock(fault, Blocks.AIR);
        seedOutput(helper, furnace, 2, siliconKilogram());
        server.broadcastChanges();
        helper.assertTrue(remote.inspection().formed() && remote.getSlot(2).getItem().is(siliconKilogram().getItem()),
                "Incremental packets must synchronize repaired structure and newly visible product slots");
        PacketSynchronizer wire = new PacketSynchronizer(remote);
        for (int[] value : new int[][]{{10, -30_000_001}, {12, -64}, {14, 29_000_033}}) {
            wire.sendDataChange(server, value[0], value[1] & 0xFFFF);
            wire.sendDataChange(server, value[0] + 1, value[1] >>> 16);
        }
        helper.assertTrue(remote.inspection().position().equals(new BlockPos(-30_000_001, -64, 29_000_033)),
                "Signed-short packet halves must preserve negative height and both distant world-border coordinates");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void quarantinedStateRemainsVisibleButRejectsMenuMutation(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper);
        furnace.items().insertItem(0, quartz(), false);
        CompoundTag saved = furnace.saveWithoutMetadata(helper.getLevel().registryAccess());
        saved.getCompound("SiliconState").putInt("Version", -1);
        furnace.loadCustomOnly(saved, helper.getLevel().registryAccess());
        FakePlayer player = player(helper, furnace);
        SiliconFurnaceMenu menu = open(player, furnace);
        SiliconFurnaceMenu remote = networkMenu(helper, player(helper, furnace), furnace.getBlockPos());
        menu.setSynchronizer(new PacketSynchronizer(remote));
        helper.assertTrue(menu.stillValid(player) && remote.quarantined(),
                "The preserved invalid saved-state diagnosis must remain visible through the normal menu");
        menu.setCarried(new ItemStack(Items.CHARCOAL));
        menu.clicked(1, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().is(Items.CHARCOAL) && furnace.items().getStackInSlot(1).isEmpty()
                        && furnace.saveWithoutMetadata(helper.getLevel().registryAccess()).equals(saved),
                "A quarantined menu must reject feed placement and preserve the original saved state verbatim");
        helper.succeed();
    }

    private static SiliconFurnaceBlockEntity build(GameTestHelper helper) {
        for (int up = -1; up <= 1; up++) for (int depth = 0; depth <= 2; depth++) for (int right = -1; right <= 1; right++) {
            BlockPos cell = POS.offset(right, up, depth);
            if (up == 0 && right == 0 && depth == 0) continue;
            helper.setBlock(cell, up == 0 && right == 0 && depth == 1 ? Blocks.AIR
                    : up == 1 && right == 0 && depth == 1 ? ChemistryContent.LIME_KILN_GAS_HOOD.get()
                    : MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
        }
        helper.setBlock(POS, SiliconContent.FURNACE.get().defaultBlockState().setValue(SiliconFurnaceBlock.FACING, Direction.NORTH));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
    }

    private static FakePlayer player(GameTestHelper helper, SiliconFurnaceBlockEntity furnace) {
        FakePlayer player = new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "silicon-menu-test"));
        BlockPos pos = furnace.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() - 1.5);
        return player;
    }

    private static SiliconFurnaceMenu open(FakePlayer player, SiliconFurnaceBlockEntity furnace) {
        SiliconFurnaceMenu menu = (SiliconFurnaceMenu) furnace.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        return menu;
    }

    private static SiliconFurnaceMenu networkMenu(GameTestHelper helper, FakePlayer player, BlockPos pos) {
        FriendlyByteBuf extraData = new FriendlyByteBuf(Unpooled.buffer());
        try {
            extraData.writeBlockPos(pos);
            return SiliconMenus.SILICON_FURNACE.get().create(1, player.getInventory(), extraData);
        } finally { extraData.release(); }
    }

    private static ItemStack siliconKilogram() {
        return org.astratech.material.StandardMaterials.kilogram(
                org.astratech.material.MaterialDefinitions.pureElement("silicon"));
    }

    private static ItemStack quartz() {
        return ImpurityMaterials.create(SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 600_000_000_000L));
    }

    private static void charge(SiliconFurnaceBlockEntity furnace) {
        while (furnace.energyStorage().getEnergyStored() < SiliconFurnaceBlockEntity.CAPACITY) {
            furnace.energyStorage().receiveEnergy(SiliconFurnaceBlockEntity.MAX_RECEIVE, false);
        }
    }

    private static void seedOutput(GameTestHelper helper, SiliconFurnaceBlockEntity furnace, int slot, ItemStack output) {
        ItemStackHandler inventory = new ItemStackHandler(SiliconFurnaceMenu.MACHINE_SLOTS);
        for (int index = 0; index < inventory.getSlots(); index++) inventory.setStackInSlot(index, furnace.items().getStackInSlot(index));
        inventory.setStackInSlot(slot, output);
        CompoundTag saved = furnace.saveWithoutMetadata(helper.getLevel().registryAccess());
        saved.getCompound("SiliconState").put("Inventory", inventory.serializeNBT());
        furnace.loadCustomOnly(saved, helper.getLevel().registryAccess());
    }

    private static MaterialLedger stored(FakePlayer player, SiliconFurnaceBlockEntity furnace, SiliconFurnaceMenu menu) {
        MaterialLedger ledger = material(menu.getCarried());
        for (int index = 0; index < player.getInventory().getContainerSize(); index++) ledger = ledger.plus(material(player.getInventory().getItem(index)));
        for (int index = 0; index < SiliconFurnaceMenu.MACHINE_SLOTS; index++) ledger = ledger.plus(material(furnace.items().getStackInSlot(index)));
        return ledger;
    }

    private static MaterialLedger material(ItemStack stack) {
        return stack.isEmpty() ? MaterialLedger.EMPTY : MaterialStackPacking.readCanonicalStack(stack);
    }

    /** Exercise the real signed-short wire codec without loading client-only classes. */
    private record PacketSynchronizer(SiliconFurnaceMenu remote) implements ContainerSynchronizer {
        @Override public void sendInitialData(AbstractContainerMenu menu, NonNullList<ItemStack> stacks, ItemStack carried, int[] data) {
            remote.initializeContents(menu.getStateId(), stacks.stream().map(ItemStack::copy).toList(), carried.copy());
            for (int index = 0; index < data.length; index++) sendDataChange(menu, index, data[index]);
        }
        @Override public void sendSlotChange(AbstractContainerMenu menu, int index, ItemStack stack) {
            remote.setItem(index, menu.getStateId(), stack.copy());
        }
        @Override public void sendCarriedChange(AbstractContainerMenu menu, ItemStack stack) { remote.setCarried(stack.copy()); }
        @Override public void sendDataChange(AbstractContainerMenu menu, int index, int value) {
            FriendlyByteBuf wire = new FriendlyByteBuf(Unpooled.buffer());
            try {
                new ClientboundContainerSetDataPacket(menu.containerId, index, value).write(wire);
                ClientboundContainerSetDataPacket packet = new ClientboundContainerSetDataPacket(wire);
                remote.setData(packet.getId(), packet.getValue());
            } finally { wire.release(); }
        }
    }
}
