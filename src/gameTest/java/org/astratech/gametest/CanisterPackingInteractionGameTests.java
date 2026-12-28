package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.standardization.StandardizationBlock;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialItems;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CanisterPackingInteractionGameTests {
    private static final BlockPos BENCH = new BlockPos(4, 2, 3);
    private static final int SHELL_SLOT = StandardizationBlockEntity.SHELL_SLOT;
    private static final long GRAM = StandardMaterials.GRAM_MICROGRAMS;

    private CanisterPackingInteractionGameTests() { }

    @GameTest(template = "empty")
    public static void emptyHandWaitsAndSneakingRecoversIdleShellOnlyOnce(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        try (var players = new GameTestPlayers(helper)) {
            ServerPlayer player = nearby(helper, players);
            insertByHand(helper, player, shell());
            assertBench(helper, inventory, shell());
            emptyClick(helper, player, false);
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.WAITING_FOR_UNITS
                            && inventory.extractItem(SHELL_SLOT, 1, false).isEmpty(),
                    "Normal use waits for material and does not expose the shell as automation output");
            assertBench(helper, inventory, shell());
            assertCanisters(helper, player);
            emptyClick(helper, player, true);
            assertBench(helper, inventory, ItemStack.EMPTY);
            assertCanisters(helper, player, shell());
            emptyClick(helper, player, true);
            assertCanisters(helper, player, shell());
            assertBench(helper, inventory, ItemStack.EMPTY);
            assertDrops(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void ordinaryNinthSlotFeedIsNotReclaimedAndItsOutputIsCollectedOnce(GameTestHelper helper) {
        place(helper);
        IItemHandler inventory = capability(helper);
        ItemStack unit = StandardMaterials.gram(sampledCopper());
        helper.assertTrue(inventory.insertItem(SHELL_SLOT, unit.copy(), false).isEmpty(), "Load ordinary ninth-slot feed");
        try (var players = new GameTestPlayers(helper)) {
            ServerPlayer player = nearby(helper, players);
            emptyClick(helper, player, true);
            assertBench(helper, inventory, unit);
            helper.assertTrue(player.getInventory().countItem(unit.getItem()) == 0, "Collection cannot withdraw unprocessed feed");
            emptyClick(helper, player, false);
            insertByHand(helper, player, shell());
            emptyClick(helper, player, true);
            assertBench(helper, inventory, shell());
            assertCanisters(helper, player);
            helper.assertTrue(player.getInventory().items.stream().anyMatch(stack -> ItemStack.matches(unit, stack)),
                    "Collect the original sampled gram before touching the new shell");
            emptyClick(helper, player, true);
            emptyClick(helper, player, true);
            helper.assertTrue(player.getInventory().countItem(unit.getItem()) == 1, "Repeated collection cannot repeat the gram");
            assertCanisters(helper, player, shell());
            assertBench(helper, inventory, ItemStack.EMPTY);
            assertDrops(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void packedProductPrecedesNextShellOnConsecutivePlayerClicks(GameTestHelper helper) {
        place(helper);
        IItemHandler inventory = capability(helper);
        try (var players = new GameTestPlayers(helper)) {
            ServerPlayer player = nearby(helper, players);
            ItemStack product = packAndQueueShell(helper, player, inventory);
            emptyClick(helper, player, true);
            assertCanisters(helper, player, product);
            assertBench(helper, inventory, shell());
            emptyClick(helper, player, true);
            assertCanisters(helper, player, product, shell());
            assertBench(helper, inventory, ItemStack.EMPTY);
            emptyClick(helper, player, true);
            assertCanisters(helper, player, product, shell());
            assertBench(helper, inventory, ItemStack.EMPTY);
            assertDrops(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fullInventoryDropsProductThenIdleShellExactlyOnce(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        try (var players = new GameTestPlayers(helper)) {
            ServerPlayer player = nearby(helper, players);
            ItemStack product = packAndQueueShell(helper, player, inventory);
            ItemStack filler = new ItemStack(Items.COBBLESTONE, 64);
            for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
                player.getInventory().setItem(slot, filler.copy());
            }
            player.setShiftKeyDown(true);
            machine.collectOutputs(player);
            assertDrops(helper, product);
            assertBench(helper, inventory, shell());
            machine.collectOutputs(player);
            assertDrops(helper, product, shell());
            assertBench(helper, inventory, ItemStack.EMPTY);
            machine.collectOutputs(player);
            assertDrops(helper, product, shell());
            assertCanisters(helper, player);
            helper.assertTrue(player.getInventory().items.stream().allMatch(stack -> ItemStack.matches(stack, filler)),
                    "Neither collection nor retry may overwrite an occupied inventory slot");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void reloadRevokesOldPlayerAndAutomationAccessToIdleShell(GameTestHelper helper) {
        StandardizationBlockEntity original = place(helper);
        IItemHandler old = capability(helper);
        try (var players = new GameTestPlayers(helper)) {
            ServerPlayer player = nearby(helper, players);
            insertByHand(helper, player, shell());
            var registries = helper.getLevel().registryAccess();
            var saved = original.saveWithFullMetadata();
            BlockPos position = original.getBlockPos();
            var restored = BlockEntity.loadStatic(position, original.getBlockState(), saved);
            helper.assertTrue(restored instanceof StandardizationBlockEntity, "Reload the saved standardization bench");
            helper.getLevel().removeBlockEntity(position);
            helper.getLevel().setBlockEntity(restored);
            IItemHandler live = capability(helper);
            player.setShiftKeyDown(true);
            original.collectOutputs(player);
            assertRevoked(helper, original, old);
            assertCanisters(helper, player);
            assertBench(helper, live, shell());
            emptyClick(helper, player, true);
            assertCanisters(helper, player, shell());
            original.collectOutputs(player);
            emptyClick(helper, player, true);
            assertCanisters(helper, player, shell());
            assertBench(helper, live, ItemStack.EMPTY);
            assertDrops(helper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void survivalDismantlingDropsBodyProductFeedAndNextShellOnce(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        try (var players = new GameTestPlayers(helper)) {
            ServerPlayer player = nearby(helper, players);
            ItemStack product = packAndQueueShell(helper, player, inventory);
            ItemStack pending = StandardMaterials.gram(sampledCopper()).copyWithCount(19);
            insertByHand(helper, player, pending);
            ItemStack body = new ItemStack(StandardizationContent.STANDARDIZATION_MACHINE.get());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            helper.assertTrue(player.gameMode.destroyBlock(machine.getBlockPos())
                            && helper.getLevel().getBlockState(machine.getBlockPos()).isAir(),
                    "A survival player breaks the actual bench");
            assertDrops(helper, body, product, pending, shell());
            assertRevoked(helper, machine, inventory);
            machine.collectOutputs(player);
            machine.dropContents();
            assertCanisters(helper, player);
            assertDrops(helper, body, product, pending, shell());
        }
        helper.succeed();
    }

    private static StandardizationBlockEntity place(GameTestHelper helper) {
        helper.setBlock(BENCH, StandardizationContent.STANDARDIZATION_MACHINE.get().defaultBlockState()
                .setValue(StandardizationBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH);
    }

    private static IItemHandler capability(GameTestHelper helper) {
        var inventory = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(BENCH), Direction.UP);
        helper.assertTrue(inventory != null && inventory.getSlots() == 45, "The placed bench exposes its real item handler");
        return inventory;
    }

    private static ServerPlayer nearby(GameTestHelper helper, GameTestPlayers players) {
        ServerPlayer player = players.create();
        player.setPos(helper.absolutePos(BENCH.south()).getCenter());
        assertCanisters(helper, player);
        assertDrops(helper);
        return player;
    }

    private static void click(GameTestHelper helper, ServerPlayer player, boolean sneaking) {
        player.setShiftKeyDown(sneaking);
        BlockPos position = helper.absolutePos(BENCH);
        var hit = new BlockHitResult(position.getCenter(), Direction.SOUTH, position, false);
        helper.assertTrue(player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(),
                InteractionHand.MAIN_HAND, hit).consumesAction(), "The server handles the player's bench interaction");
    }

    private static void emptyClick(GameTestHelper helper, ServerPlayer player, boolean sneaking) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot).isEmpty()) {
                player.getInventory().selected = slot;
                break;
            }
        }
        helper.assertTrue(player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty(),
                "Select an empty slot without deleting earlier rewards");
        click(helper, player, sneaking);
    }

    private static void insertByHand(GameTestHelper helper, ServerPlayer player, ItemStack stack) {
        helper.assertTrue(player.getMainHandItem().isEmpty(), "Do not overwrite a previous reward");
        player.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
        click(helper, player, false);
        helper.assertTrue(player.getMainHandItem().isEmpty(), "The survival player transfers the complete stack: " + stack);
    }

    private static ItemStack shell() {
        return MaterialItems.MATERIAL_CANISTER.toStack();
    }

    private static MaterialLot sampledCopper() {
        var identity = MaterialDefinitions.pureElement("copper");
        return new MaterialLot(identity, MaterialLedger.of(MaterialLot.fixed(identity), GRAM));
    }

    private static ItemStack packAndQueueShell(GameTestHelper helper, ServerPlayer player, IItemHandler inventory) {
        MaterialLot copper = sampledCopper();
        insertByHand(helper, player, shell());
        insertByHand(helper, player, StandardMaterials.kilogram(copper).copyWithCount(2));
        insertByHand(helper, player, StandardMaterials.gram(copper).copyWithCount(37));
        emptyClick(helper, player, false);
        MaterialLedger expected = MaterialLedger.of(copper, 2 * StandardMaterials.KILOGRAM_MICROGRAMS + 37 * GRAM);
        ItemStack product = ItemStack.EMPTY;
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            helper.assertTrue(product.isEmpty() && MaterialCanisterItem.contents(stack).filter(expected::equals).isPresent(),
                    "Manual packing must produce only the single exact sampled canister");
            product = stack.copy();
        }
        helper.assertTrue(!product.isEmpty(), "A filled canister is waiting in the output area");
        insertByHand(helper, player, shell());
        helper.assertTrue(ItemStack.matches(shell(), inventory.getStackInSlot(SHELL_SLOT)), "Queue a second default shell");
        assertCanisters(helper, player);
        assertDrops(helper);
        return product;
    }

    private static void assertBench(GameTestHelper helper, IItemHandler inventory, ItemStack ninth) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(ItemStack.matches(slot == SHELL_SLOT ? ninth : ItemStack.EMPTY, inventory.getStackInSlot(slot)),
                    "Unexpected bench contents at slot " + slot);
        }
    }

    private static void assertRevoked(GameTestHelper helper, StandardizationBlockEntity machine, IItemHandler old) {
        ItemStack feed = StandardMaterials.gram(sampledCopper());
        helper.assertTrue(!machine.operational() && !old.isItemValid(SHELL_SLOT, shell())
                        && old.getStackInSlot(SHELL_SLOT).isEmpty() && old.extractItem(SHELL_SLOT, 1, false).isEmpty()
                        && ItemStack.matches(shell(), old.insertItem(SHELL_SLOT, shell(), false))
                        && ItemStack.matches(feed, old.insertItem(0, feed.copy(), false))
                        && machine.receiveWork(1, Direction.WEST, false) == 0,
                "Retained references cannot read, insert, recover or process a second copy");
    }

    private static void assertCanisters(GameTestHelper helper, ServerPlayer player, ItemStack... expected) {
        List<ItemStack> actual = new ArrayList<>();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(MaterialItems.MATERIAL_CANISTER.get())) actual.add(stack);
        }
        assertExact(helper, "Player canisters", actual, expected);
    }

    private static void assertDrops(GameTestHelper helper, ItemStack... expected) {
        var area = new AABB(helper.absolutePos(BENCH)).inflate(2);
        var drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        assertExact(helper, "World drops", drops.stream().map(ItemEntity::getItem).toList(), expected);
    }

    private static void assertExact(GameTestHelper helper, String source, List<ItemStack> actual, ItemStack... expected) {
        List<ItemStack> remaining = new ArrayList<>(actual);
        for (ItemStack stack : expected) {
            var match = remaining.stream().filter(candidate -> ItemStack.matches(candidate, stack)).findFirst();
            helper.assertTrue(match.isPresent(), source + " missing exact stack " + stack + ", found " + actual);
            remaining.remove(match.orElseThrow());
        }
        helper.assertTrue(remaining.isEmpty(), source + " contain unexpected or duplicate stacks: " + remaining);
    }
}
