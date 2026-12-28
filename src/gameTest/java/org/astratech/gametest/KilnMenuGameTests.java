package org.astratech.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Map;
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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerSynchronizer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.kiln.KilnBlock;
import org.astratech.content.kiln.KilnBlockEntity;
import org.astratech.content.kiln.KilnMenu;
import org.astratech.content.kiln.KilnMenus;
import org.astratech.content.kiln.KilnStructure;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class KilnMenuGameTests {
    private static final BlockPos CENTER = new BlockPos(3, 2, 3);
    private static final BlockPos CONTROLLER = CENTER.north();

    private KilnMenuGameTests() {
    }

    @GameTest(template = "empty")
    public static void realClicksRespectMachineSlotRestrictions(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper);
        FakePlayer player = player(helper, kiln);
        KilnMenu menu = open(player, kiln);
        MaterialComposition expected = material(new ItemStack(Items.RAW_COPPER, 4))
                .plus(material(new ItemStack(Items.CHARCOAL)));

        menu.setCarried(new ItemStack(Items.RAW_COPPER, 4));
        for (int slot : new int[]{KilnBlockEntity.REDUCTANT, KilnBlockEntity.OUTPUT, KilnBlockEntity.RESIDUE}) {
            menu.clicked(slot, 0, ClickType.PICKUP, player);
            helper.assertTrue(menu.getSlot(slot).getItem().isEmpty() && menu.getCarried().getCount() == 4,
                    "Rejected placement must leave copper on the cursor, slot=" + slot);
        }
        menu.clicked(KilnBlockEntity.INPUT, 0, ClickType.PICKUP, player);
        assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 4);
        helper.assertTrue(menu.getCarried().isEmpty(), "Feed placement must use the cursor stack once");

        menu.setCarried(new ItemStack(Items.CHARCOAL));
        menu.clicked(KilnBlockEntity.INPUT, 0, ClickType.PICKUP, player);
        helper.assertTrue(menu.getCarried().is(Items.CHARCOAL), "Charcoal cannot replace feed");
        menu.clicked(KilnBlockEntity.REDUCTANT, 0, ClickType.PICKUP, player);
        assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 1);

        menu.clicked(KilnBlockEntity.INPUT, 0, ClickType.PICKUP, player);
        menu.clicked(KilnMenu.HOTBAR_START, 0, ClickType.PICKUP, player);
        menu.clicked(KilnBlockEntity.OUTPUT, 0, ClickType.SWAP, player);
        menu.clicked(KilnBlockEntity.RESIDUE, 0, ClickType.SWAP, player);
        helper.assertTrue(player.getInventory().getItem(0).getCount() == 4,
                "Hotbar swaps must not bypass output insertion restrictions");
        helper.assertTrue(menu.getSlot(KilnBlockEntity.OUTPUT).getItem().isEmpty()
                        && menu.getSlot(KilnBlockEntity.RESIDUE).getItem().isEmpty(),
                "Both product slots must remain empty after rejected swaps");
        helper.assertTrue(storedMass(player, kiln, menu).equals(expected),
                "Accepted and rejected click paths must conserve each element");
        menu.clicked(KilnBlockEntity.REDUCTANT, 0, ClickType.PICKUP, player);
        menu.removed(player);
        helper.assertTrue(menu.getCarried().isEmpty() && player.getInventory().countItem(Items.CHARCOAL) == 1
                        && storedMass(player, kiln, menu).equals(expected),
                "Closing with recovered feed on the cursor must return it once through the native menu lifecycle");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 500)
    public static void recoveringActiveFeedCancelsWithoutBurningMaterials(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper);
        FakePlayer player = player(helper, kiln);
        KilnMenu menu = open(player, kiln);
        feed(kiln, 4, 1);
        MaterialComposition before = storedMass(player, kiln, menu);
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(kiln.progress() > 0, "The real batch must be running before recovering feed");
            helper.assertTrue(kiln.automationInventory().extractItem(KilnBlockEntity.INPUT, 64, false).isEmpty()
                            && kiln.automationInventory().extractItem(KilnBlockEntity.REDUCTANT, 64, false).isEmpty(),
                    "Automation must still be unable to extract either input");
            menu.clicked(KilnBlockEntity.INPUT, 0, ClickType.PICKUP, player);
            helper.assertTrue(menu.getCarried().is(Items.RAW_COPPER) && menu.getCarried().getCount() == 4,
                    "The player must recover the full feed through a normal cursor click");
            helper.assertTrue(kiln.progress() == 0, "Manual feed recovery must immediately cancel progress");
            menu.clicked(KilnMenu.PLAYER_START, 0, ClickType.PICKUP, player);
            menu.clicked(KilnBlockEntity.REDUCTANT, 0, ClickType.QUICK_MOVE, player);
            helper.assertTrue(player.getInventory().countItem(Items.CHARCOAL) == 1,
                    "The same player view must permit shift-clicking the reductant back");
            helper.assertTrue(storedMass(player, kiln, menu).equals(before),
                    "Cancelling a running batch must neither consume nor duplicate any element");
        });
        helper.runAfterDelay(450, () -> {
            helper.assertTrue(storedMass(player, kiln, menu).equals(before),
                    "Recovered materials must remain conserved beyond the original completion time");
            helper.assertTrue(kiln.automationInventory().getStackInSlot(KilnBlockEntity.OUTPUT).isEmpty()
                            && kiln.automationInventory().getStackInSlot(KilnBlockEntity.RESIDUE).isEmpty(),
                    "A cancelled menu batch must not later produce free copper or residue");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void shiftClickRoutesPartialStacksAndRecoversProducts(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper);
        FakePlayer player = player(helper, kiln);
        KilnMenu menu = open(player, kiln);
        feed(kiln, 60, 63);
        ItemStackHandler inventory = (ItemStackHandler) kiln.automationInventory();
        inventory.setStackInSlot(KilnBlockEntity.OUTPUT, new ItemStack(Items.COPPER_INGOT, 3));
        inventory.setStackInSlot(KilnBlockEntity.RESIDUE, ModContent.COPPER_SLAG.toStack());
        player.getInventory().setItem(9, new ItemStack(Items.RAW_COPPER, 8));
        player.getInventory().setItem(10, new ItemStack(Items.CHARCOAL, 2));
        player.getInventory().setItem(11, new ItemStack(Items.COPPER_INGOT, 3));
        MaterialComposition before = storedMass(player, kiln, menu);

        menu.clicked(KilnMenu.PLAYER_START, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(KilnMenu.PLAYER_START + 1, 0, ClickType.QUICK_MOVE, player);
        assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 64);
        assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 64);
        helper.assertTrue(player.getInventory().getItem(9).getCount() == 4
                        && player.getInventory().getItem(10).getCount() == 1,
                "Only available machine capacity may leave the player's source stacks");

        menu.clicked(KilnBlockEntity.OUTPUT, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(KilnBlockEntity.RESIDUE, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(KilnMenu.PLAYER_START + 2, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(player.getInventory().getItem(11).isEmpty()
                        && player.getInventory().countItem(Items.COPPER_INGOT) == 6,
                "Unrelated items must move between main inventory and hotbar without entering a machine output");
        menu.clicked(KilnBlockEntity.INPUT, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(KilnBlockEntity.REDUCTANT, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(player.getInventory().countItem(Items.RAW_COPPER) == 68
                        && player.getInventory().countItem(Items.CHARCOAL) == 65
                        && player.getInventory().countItem(ModContent.COPPER_SLAG.get()) == 1,
                "Both inputs and both products must be recoverable without losing partial stacks");
        helper.assertTrue(storedMass(player, kiln, menu).equals(before),
                "Every element must survive the complete sequence of partial and reverse transfers");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fullInventoryAndDifferentComponentsCannotLoseProducts(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper);
        FakePlayer player = player(helper, kiln);
        KilnMenu menu = open(player, kiln);
        ItemStackHandler inventory = (ItemStackHandler) kiln.automationInventory();
        inventory.setStackInSlot(KilnBlockEntity.OUTPUT, new ItemStack(Items.COPPER_INGOT, 4));
        inventory.setStackInSlot(KilnBlockEntity.RESIDUE, ModContent.COPPER_SLAG.toStack());
        for (int slot = 0; slot < 36; slot++) {
            player.getInventory().setItem(slot, new ItemStack(Items.CHARCOAL, 64));
        }
        MaterialComposition fullMass = storedMass(player, kiln, menu);
        menu.clicked(KilnBlockEntity.OUTPUT, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(KilnBlockEntity.RESIDUE, 0, ClickType.QUICK_MOVE, player);
        assertStack(helper, kiln, KilnBlockEntity.OUTPUT, Items.COPPER_INGOT, 4);
        assertStack(helper, kiln, KilnBlockEntity.RESIDUE, ModContent.COPPER_SLAG.get(), 1);
        helper.assertTrue(storedMass(player, kiln, menu).equals(fullMass),
                "A full player inventory must leave both product stacks and every element in place");

        ItemStack namedCopper = new ItemStack(Items.COPPER_INGOT, 63);
        TestStackData.setCustomName(namedCopper, Component.literal("Reserved copper"));
        player.getInventory().setItem(0, namedCopper);
        MaterialComposition namedMass = storedMass(player, kiln, menu);
        menu.clicked(KilnBlockEntity.OUTPUT, 0, ClickType.QUICK_MOVE, player);
        assertStack(helper, kiln, KilnBlockEntity.OUTPUT, Items.COPPER_INGOT, 4);
        helper.assertTrue(player.getInventory().getItem(0).getCount() == 63
                        && storedMass(player, kiln, menu).equals(namedMass),
                "Equal item IDs with different components must not merge, even with apparent stack capacity");

        player.getInventory().setItem(0, new ItemStack(Items.COPPER_INGOT, 63));
        MaterialComposition partialMass = storedMass(player, kiln, menu);
        menu.clicked(KilnBlockEntity.OUTPUT, 0, ClickType.QUICK_MOVE, player);
        assertStack(helper, kiln, KilnBlockEntity.OUTPUT, Items.COPPER_INGOT, 3);
        helper.assertTrue(player.getInventory().getItem(0).getCount() == 64
                        && storedMass(player, kiln, menu).equals(partialMass),
                "A partial product merge may move exactly the one available item and must retain the remainder");
        menu.removed(player);
        helper.assertTrue(storedMass(player, kiln, menu).equals(partialMass),
                "Closing the blocked menu must not clear or drop its shared machine inventory");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void distanceAndControllerReplacementCannotDuplicateInventory(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper);
        FakePlayer player = player(helper, kiln);
        KilnMenu menu = open(player, kiln);
        feed(kiln, 4, 1);
        ItemStackHandler inventory = (ItemStackHandler) kiln.automationInventory();
        inventory.setStackInSlot(KilnBlockEntity.OUTPUT, new ItemStack(Items.COPPER_INGOT, 4));
        inventory.setStackInSlot(KilnBlockEntity.RESIDUE, ModContent.COPPER_SLAG.toStack());
        player.getInventory().setItem(9, new ItemStack(Items.RAW_COPPER, 2));
        MaterialComposition before = storedMass(player, kiln, menu);
        BlockPos pos = kiln.getBlockPos();

        player.setPos(pos.getX() + 8.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        helper.assertTrue(menu.stillValid(player), "Exactly eight blocks from the controller center must remain valid");
        player.setPos(pos.getX() + 8.51, pos.getY() + 0.5, pos.getZ() + 0.5);
        helper.assertTrue(!menu.stillValid(player), "The menu must reject distances greater than eight blocks");
        menu.clicked(KilnBlockEntity.INPUT, 0, ClickType.PICKUP, player);
        menu.clicked(KilnMenu.PLAYER_START, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(menu.getCarried().isEmpty() && storedMass(player, kiln, menu).equals(before),
                "Invalid normal clicks and shift-clicks must not transfer inventory");
        assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 4);

        player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 2.5);
        helper.setBlock(CONTROLLER, Blocks.AIR);
        helper.assertTrue(!menu.stillValid(player), "Removing the controller must invalidate its open menu");
        menu.clicked(KilnBlockEntity.OUTPUT, 0, ClickType.QUICK_MOVE, player);
        menu.clicked(KilnMenu.PLAYER_START, 0, ClickType.QUICK_MOVE, player);
        kiln.dropContents();
        helper.setBlock(CONTROLLER, ModContent.REDUCTION_KILN.get().defaultBlockState()
                .setValue(KilnBlock.FACING, Direction.NORTH));
        KilnBlockEntity replacement = org.astratech.gametest.TestStackData.getBlockEntity(helper, CONTROLLER);
        helper.assertTrue(!menu.stillValid(player), "A new controller of the same block type must not revive a stale menu");
        menu.clicked(KilnMenu.PLAYER_START, 0, ClickType.QUICK_MOVE, player);
        helper.assertTrue(menu.quickMoveStack(player, KilnBlockEntity.OUTPUT).isEmpty(),
                "Direct quick-move entry must also reject the stale controller");
        menu.removed(player);

        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1));
        helper.assertTrue(droppedCount(drops, Items.RAW_COPPER) == 4
                        && droppedCount(drops, Items.CHARCOAL) == 1
                        && droppedCount(drops, Items.COPPER_INGOT) == 4
                        && droppedCount(drops, ModContent.COPPER_SLAG.get()) == 1,
                "Breaking the controller must drop each machine stack exactly once");
        MaterialComposition after = storedMass(player, replacement, menu);
        for (ItemEntity drop : drops) {
            after = after.plus(material(drop.getItem()));
        }
        helper.assertTrue(after.equals(before), "Drops, the new controller and the player must retain every element");
        helper.assertTrue(player.getInventory().getItem(9).getCount() == 2,
                "A stale menu must never insert player items into an orphaned machine inventory");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void nativeDataPacketsPreserveLargeProgressAndLiveStatus(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper);
        feed(kiln, 4, 1);
        CompoundTag saved = kiln.saveWithoutMetadata(helper.getLevel().registryAccess());
        saved.putString("ActiveRecipe", "astratech:copper_reduction");
        saved.putInt("Progress", 70000);
        kiln.loadCustomOnly(saved, helper.getLevel().registryAccess());
        FakePlayer player = player(helper, kiln);
        KilnMenu server = open(player, kiln);
        KilnMenu remote = networkMenu(helper, player(helper, kiln), kiln.getBlockPos());
        server.setSynchronizer(new PacketSynchronizer(remote));
        helper.assertTrue(remote.progressTicks() == 70000 && remote.durationTicks() == 400,
                "Initial native short packets must retain progress above 65535 and the loaded recipe duration");
        helper.assertTrue(remote.status() == KilnBlockEntity.Status.RUNNING,
                "The client status must be populated by the server's initial menu synchronization");

        saved.putInt("Progress", 60000);
        kiln.loadCustomOnly(saved, helper.getLevel().registryAccess());
        server.broadcastChanges();
        helper.assertTrue(remote.progressTicks() == 60000,
                "Incremental native packets must reconstruct low halves transmitted as negative signed shorts");
        server.clicked(KilnBlockEntity.INPUT, 0, ClickType.PICKUP, player);
        server.broadcastChanges();
        helper.assertTrue(remote.progressTicks() == 0 && remote.status() == KilnBlockEntity.Status.MISSING_INPUT
                        && remote.getSlot(KilnBlockEntity.INPUT).getItem().isEmpty(),
                "Feed recovery must synchronize the slot, cancelled progress and missing-feed status together");
        server.clicked(KilnBlockEntity.INPUT, 0, ClickType.PICKUP, player);
        server.broadcastChanges();
        helper.assertTrue(remote.status() == KilnBlockEntity.Status.READY,
                "Returning a full batch must synchronize ready status before the next work tick");
        server.clicked(KilnBlockEntity.REDUCTANT, 0, ClickType.PICKUP, player);
        server.broadcastChanges();
        helper.assertTrue(remote.status() == KilnBlockEntity.Status.MISSING_REDUCTANT,
                "Recovering only the fuel must synchronize a distinct missing-reductant state");
        server.clicked(KilnBlockEntity.REDUCTANT, 0, ClickType.PICKUP, player);
        ((ItemStackHandler) kiln.automationInventory()).setStackInSlot(KilnBlockEntity.RESIDUE,
                ModContent.COPPER_SLAG.toStack(64));
        server.broadcastChanges();
        helper.assertTrue(remote.status() == KilnBlockEntity.Status.OUTPUT_FULL,
                "A full residue slot must synchronize the output-blocked state");
        BlockPos fault = CENTER.offset(1, -1, 1);
        helper.setBlock(fault, Blocks.AIR);
        server.broadcastChanges();
        helper.assertTrue(remote.status() == KilnBlockEntity.Status.INCOMPLETE
                        && remote.inspection().failure() == KilnStructure.Failure.MISSING_LINING
                        && remote.inspection().position().equals(helper.absolutePos(fault)),
                "Structural damage must synchronize B's exact failure and full world position");
        helper.succeed();
    }

    private static KilnBlockEntity build(GameTestHelper helper) {
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    helper.setBlock(CENTER.offset(x, y, z), y >= 0 && x == 0 && z == 0
                            ? Blocks.AIR : ModContent.KILN_BRICKS.get());
                }
            }
        }
        helper.setBlock(CONTROLLER, ModContent.REDUCTION_KILN.get().defaultBlockState()
                .setValue(KilnBlock.FACING, Direction.NORTH));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, CONTROLLER);
    }

    private static FakePlayer player(GameTestHelper helper, KilnBlockEntity kiln) {
        FakePlayer player = new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "kiln-menu-test"));
        BlockPos pos = kiln.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 2.5);
        return player;
    }

    private static KilnMenu open(FakePlayer player, KilnBlockEntity kiln) {
        KilnMenu menu = (KilnMenu) kiln.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        return menu;
    }

    private static KilnMenu networkMenu(GameTestHelper helper, FakePlayer player, BlockPos pos) {
        FriendlyByteBuf extraData = new FriendlyByteBuf(Unpooled.buffer());
        try {
            extraData.writeBlockPos(pos);
            return KilnMenus.REDUCTION_KILN.get().create(1, player.getInventory(), extraData);
        } finally {
            extraData.release();
        }
    }

    private static void feed(KilnBlockEntity kiln, int copper, int charcoal) {
        kiln.automationInventory().insertItem(KilnBlockEntity.INPUT, new ItemStack(Items.RAW_COPPER, copper), false);
        kiln.automationInventory().insertItem(KilnBlockEntity.REDUCTANT, new ItemStack(Items.CHARCOAL, charcoal), false);
    }

    private static MaterialComposition storedMass(FakePlayer player, KilnBlockEntity kiln, KilnMenu menu) {
        MaterialComposition total = material(menu.getCarried());
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            total = total.plus(material(player.getInventory().getItem(slot)));
        }
        for (int slot = 0; slot < KilnMenu.MACHINE_SLOTS; slot++) {
            total = total.plus(material(kiln.automationInventory().getStackInSlot(slot)));
        }
        return total;
    }

    private static MaterialComposition material(ItemStack stack) {
        return stack.isEmpty() ? new MaterialComposition(Map.of())
                : MaterialProfiles.find(stack).orElseThrow().times(stack.getCount());
    }

    private static int droppedCount(List<ItemEntity> drops, Item item) {
        return drops.stream().map(ItemEntity::getItem).filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static void assertStack(GameTestHelper helper, KilnBlockEntity kiln, int slot, Item item, int count) {
        ItemStack actual = kiln.automationInventory().getStackInSlot(slot);
        helper.assertTrue(actual.is(item) && actual.getCount() == count, "Unexpected stack in machine slot " + slot);
    }

    /** Exercise the real signed-short codec used by the menu protocol, without loading any client classes. */
    private record PacketSynchronizer(KilnMenu remote) implements ContainerSynchronizer {
        @Override
        public void sendInitialData(AbstractContainerMenu menu, NonNullList<ItemStack> stacks, ItemStack carried, int[] data) {
            remote.initializeContents(menu.getStateId(), stacks.stream().map(ItemStack::copy).toList(), carried.copy());
            for (int index = 0; index < data.length; index++) {
                sendDataChange(menu, index, data[index]);
            }
        }

        @Override
        public void sendSlotChange(AbstractContainerMenu menu, int index, ItemStack stack) {
            remote.setItem(index, menu.getStateId(), stack.copy());
        }

        @Override
        public void sendCarriedChange(AbstractContainerMenu menu, ItemStack stack) {
            remote.setCarried(stack.copy());
        }

        @Override
        public void sendDataChange(AbstractContainerMenu menu, int index, int value) {
            FriendlyByteBuf wire = new FriendlyByteBuf(Unpooled.buffer());
            try {
                new ClientboundContainerSetDataPacket(menu.containerId, index, value).write(wire);
                ClientboundContainerSetDataPacket packet = new ClientboundContainerSetDataPacket(wire);
                remote.setData(packet.getId(), packet.getValue());
            } finally {
                wire.release();
            }
        }
    }
}
