package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.StandardMaterials;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class StandardizationRemainderRecoveryGameTests {
    private static final BlockPos BENCH = new BlockPos(2, 2, 2);

    private StandardizationRemainderRecoveryGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void valid125MicrogramRemainderSurvivesRepeatedSavesAndCombinesWithLaterFeed(GameTestHelper helper) {
        StandardizationBlockEntity original = buildBench(helper);
        MaterialLot lot = copperLot();
        MaterialLedger firstFeed = MaterialLedger.of(lot, 1_001_000_125L);
        MaterialLedger tail = MaterialLedger.of(lot, 125L);
        MaterialLedger topUp = MaterialLedger.of(lot, 999_875L);
        insert(helper, original.automationInventory(), 0, ImpurityMaterials.create(firstFeed));
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            original.operate(operator(helper, players, original));
            helper.assertTrue(original.status() == StandardizationBlockEntity.Status.READY
                            && original.automationInventory().getStackInSlot(0).isEmpty(),
                    "The real first operation must consume the packet while retaining its exact 125 microgram tail");
        }
        MaterialLedger firstOutputs = drainOutputs(helper, original.automationInventory());
        helper.assertTrue(firstOutputs.equals(MaterialLedger.of(lot, 1_001_000_000L)),
                "The physical kilogram and gram outputs must exclude all 125 retained micrograms");

        Tag expectedTail = encode(helper, tail);
        StandardizationBlockEntity restored = roundTrip(helper, original, expectedTail, 3);
        helper.assertTrue(readSavedRemainder(helper, restored).equals(tail),
                "Repeated real block-entity loads must preserve the exact legal lot and microgram quantity");
        insert(helper, restored.automationInventory(), 0, ImpurityMaterials.create(topUp));
        helper.runAfterDelay(4, () -> {
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                restored.operate(operator(helper, players, restored));
                helper.assertTrue(restored.status() == StandardizationBlockEntity.Status.READY
                                && restored.automationInventory().getStackInSlot(0).isEmpty(),
                        "The restored tail and later feed must produce one whole gram through a real player operation");
                MaterialLedger laterOutputs = drainOutputs(helper, restored.automationInventory());
                helper.assertTrue(laterOutputs.equals(MaterialLedger.of(lot, 1_000_000L))
                                && firstOutputs.plus(laterOutputs).equals(firstFeed.plus(topUp))
                                && readSavedRemainder(helper, restored).equals(MaterialLedger.EMPTY),
                        "Every source microgram must be recovered once, with no hidden balance after the top-up");
            }
        });
        helper.runAfterDelay(8, () -> {
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                restored.operate(operator(helper, players, restored));
                helper.assertTrue(restored.status() == StandardizationBlockEntity.Status.IDLE,
                        "A later operation must not recover a second copy of the spent tail");
                assertOutputsEmpty(helper, restored.automationInventory());
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void legacySaveWithoutRemainderStillPacksOneRealIngot(GameTestHelper helper) {
        StandardizationBlockEntity original = buildBench(helper);
        ItemStack feed = new ItemStack(Items.IRON_INGOT, 2);
        ItemStack otherFeed = StandardMaterials.gram(copperLot()).copyWithCount(7);
        insert(helper, original.automationInventory(), 0, feed);
        insert(helper, original.automationInventory(), StandardizationBlockEntity.INPUT_SLOTS - 1, otherFeed);
        CompoundTag legacy = original.saveWithFullMetadata();
        legacy.remove("Remainder");
        StandardizationBlockEntity restored = reload(helper, original, legacy);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            restored.operate(operator(helper, players, restored));
            IItemHandler inventory = restored.automationInventory();
            helper.assertTrue(restored.status() == StandardizationBlockEntity.Status.READY
                            && ItemStack.matches(feed.copyWithCount(1), inventory.getStackInSlot(0))
                            && ItemStack.matches(otherFeed,
                                    inventory.getStackInSlot(StandardizationBlockEntity.INPUT_SLOTS - 1)),
                    "An absent legacy remainder field must permit packing exactly one ingot without touching later feed");
            long kilograms = 0;
            for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < inventory.getSlots(); slot++) {
                ItemStack stack = inventory.getStackInSlot(slot);
                if (!stack.isEmpty()) {
                    helper.assertTrue(StandardMaterials.isKilogramItem(stack.getItem()),
                            "A legacy iron ingot must still use kilogram-first output packing");
                    kilograms = Math.addExact(kilograms, stack.getCount());
                }
            }
            helper.assertTrue(kilograms == 873L
                            && drainOutputs(helper, inventory).equals(MaterialStackPacking.readCanonicalStack(feed.copyWithCount(1)))
                            && readSavedRemainder(helper, restored).equals(MaterialLedger.EMPTY),
                    "Automation must recover exactly the original ingot as 873 kilograms with no invented remainder");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void nonListRemainderIsCopiedAndPreservedAcrossRejectedOperationsAndRepeatedSaves(GameTestHelper helper) {
        StandardizationBlockEntity original = benchWithOccupiedInputsAndOutputs(helper);
        CompoundTag invalid = opaqueRemainder();
        Tag expected = invalid.copy();
        CompoundTag saved = original.saveWithFullMetadata();
        saved.put("Remainder", invalid);
        StandardizationBlockEntity restored = reload(helper, original, saved);

        invalid.putString("marker", "changed after load");
        assertSavedRemainder(helper, restored, expected);
        CompoundTag exported = restored.saveWithFullMetadata();
        exported.getCompound("Remainder").putString("marker", "changed after save");
        assertSavedRemainder(helper, restored, expected);

        assertRejectedAcrossReloads(helper, restored, expected);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void mixedValidAndInvalidRemainderEntriesStayQuarantinedWithoutPartialPacking(GameTestHelper helper) {
        StandardizationBlockEntity original = benchWithOccupiedInputsAndOutputs(helper);
        ListTag invalid = mixedRemainder(helper);
        var decoded = MaterialLedger.CODEC.parse(
                TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE), invalid);
        helper.assertTrue(decoded.error().isPresent()
                        && decoded.resultOrPartial(message -> { }).isPresent(),
                "The fixture must expose a codec error with a partial valid ledger that the machine must reject");

        CompoundTag saved = original.saveWithFullMetadata();
        saved.put("Remainder", invalid.copy());
        StandardizationBlockEntity restored = reload(helper, original, saved);
        assertRejectedAcrossReloads(helper, restored, invalid);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void reloadingInvalidRemainderDoesNotDropPreviouslyLoadedMaterial(GameTestHelper helper) {
        StandardizationBlockEntity machine = buildBench(helper);
        MaterialLedger feed = MaterialLedger.of(copperLot(), 1_000_125L);
        insert(helper, machine.automationInventory(), 0, ImpurityMaterials.create(feed));
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            machine.operate(operator(helper, players, machine));
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                            && readSavedRemainder(helper, machine).equals(MaterialLedger.of(copperLot(), 125L)),
                    "The existing live instance must first hold a genuine 125 microgram remainder");
        }
        insert(helper, machine.automationInventory(), 0, StandardMaterials.gram(copperLot()).copyWithCount(3));
        List<ItemStack> before = snapshot(machine.automationInventory());
        MaterialLedger inventoryContents = ledger(before);
        CompoundTag invalid = opaqueRemainder();
        CompoundTag saved = machine.saveWithFullMetadata();
        saved.put("Remainder", invalid.copy());
        machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            assertRejectedWithoutChanges(helper, machine, operator(helper, players, machine), before, invalid);
        }

        AABB dropArea = new AABB(machine.getBlockPos()).inflate(1);
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea).isEmpty(),
                "The drop check must start without unrelated world items");
        machine.dropContents();
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea);
        ItemEntity carrier = assertMachineAndInventoryDrops(helper, drops, before);
        assertQuarantinedCarrier(helper, machine, carrier.getItem(), invalid);
        helper.assertTrue(ledger(drops.stream().filter(drop -> drop != carrier).map(ItemEntity::getItem).toList())
                        .equals(inventoryContents),
                "Dropping known inventory must not materialize the old 125 micrograms after an invalid load");
        for (int slot = 0; slot < machine.automationInventory().getSlots(); slot++) {
            helper.assertTrue(machine.automationInventory().getStackInSlot(slot).isEmpty(),
                    "The known inventory must drop exactly once: slot " + slot);
        }
        assertSavedRemainder(helper, machine, invalid);
        machine.dropContents();
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea).size() == drops.size(),
                "Repeating the drop callback must not create ghost material or a second machine body");
        assertSavedRemainder(helper, machine, invalid);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void quarantinedRemainderSurvivesDestroyBlockAndRealItemPlacementWithoutDuplicateDrops(GameTestHelper helper) {
        assertQuarantinedBreakAndPlacement(helper, opaqueRemainder(), false);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void partialRemainderSurvivesPlayerBreakAndRealItemPlacementWithoutDuplicateDrops(GameTestHelper helper) {
        assertQuarantinedBreakAndPlacement(helper, mixedRemainder(helper), true);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void legal125MicrogramRemainderStillDropsOneNormalMachineAndOneExactPacket(GameTestHelper helper) {
        StandardizationBlockEntity machine = buildBench(helper);
        MaterialLedger tail = MaterialLedger.of(copperLot(), 125L);
        insert(helper, machine.automationInventory(), 0,
                ImpurityMaterials.create(MaterialLedger.of(copperLot(), 1_000_125L)));
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            machine.operate(operator(helper, players, machine));
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                            && readSavedRemainder(helper, machine).equals(tail),
                    "The legal dismantling check must first create a real 125 microgram machine remainder");
        }
        List<ItemStack> expected = new ArrayList<>(snapshot(machine.automationInventory()));
        expected.add(ImpurityMaterials.create(tail));
        AABB dropArea = new AABB(machine.getBlockPos()).inflate(1);
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea).isEmpty(),
                "The legal dismantling check must start without unrelated world items");
        helper.assertTrue(helper.getLevel().destroyBlock(machine.getBlockPos(), true),
                "The legal machine must be removed by the real destroyBlock path");
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea);
        ItemEntity body = assertMachineAndInventoryDrops(helper, drops, expected);
        helper.assertTrue(!TestStackData.hasBlockEntityData(body.getItem())
                        && readSavedRemainder(helper, machine).equals(MaterialLedger.EMPTY),
                "A legal remainder must keep the existing normal machine loot and exact standalone packet behavior");
        machine.dropContents();
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea).size() == drops.size(),
                "A second legal drop callback must not duplicate inventory, the remainder packet or the machine");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void repeatedLoadsCanReplaceQuarantineWithValidOrMissingRemainder(GameTestHelper helper) {
        StandardizationBlockEntity machine = buildBench(helper);
        MaterialLot lot = copperLot();
        CompoundTag saved = machine.saveWithFullMetadata();
        saved.put("Remainder", opaqueRemainder());
        machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
        helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.INVALID_MATERIAL,
                "An invalid payload must quarantine an existing instance immediately");

        saved.put("Remainder", encode(helper, MaterialLedger.of(lot, 125L)));
        machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
        insert(helper, machine.automationInventory(), 0, ImpurityMaterials.create(MaterialLedger.of(lot, 999_875L)));
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = operator(helper, players, machine);
            machine.operate(player);
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                            && drainOutputs(helper, machine.automationInventory()).equals(MaterialLedger.of(lot, 1_000_000L))
                            && readSavedRemainder(helper, machine).equals(MaterialLedger.EMPTY),
                    "Loading a valid payload must clear quarantine and allow the exact restored tail to be packed");

            saved.put("Remainder", encode(helper, MaterialLedger.of(lot, 125L)));
            machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
            saved.put("Remainder", opaqueRemainder());
            machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
            saved.remove("Remainder");
            machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
            insert(helper, machine.automationInventory(), 0, StandardMaterials.gram(lot));
            machine.operate(player);
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                            && drainOutputs(helper, machine.automationInventory()).equals(MaterialLedger.of(lot, 1_000_000L))
                            && readSavedRemainder(helper, machine).equals(MaterialLedger.EMPTY),
                    "Loading a legacy save on the same instance must clear both quarantine and all previous material");
        }
        helper.succeed();
    }

    private static StandardizationBlockEntity buildBench(GameTestHelper helper) {
        helper.setBlock(BENCH.north(2).below(), Blocks.STONE);
        helper.setBlock(BENCH.below(), Blocks.STONE);
        helper.setBlock(BENCH, StandardizationContent.STANDARDIZATION_MACHINE.get());
        StandardizationBlockEntity machine = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH);
        helper.assertTrue(machine != null && machine.automationInventory().getSlots()
                        == StandardizationBlockEntity.INPUT_SLOTS + StandardizationBlockEntity.OUTPUT_SLOTS,
                "The test must use the live standardization block entity and its complete automation inventory");
        return machine;
    }

    private static void assertQuarantinedBreakAndPlacement(GameTestHelper helper, Tag invalid, boolean playerBreak) {
        StandardizationBlockEntity original = benchWithOccupiedInputsAndOutputs(helper);
        CompoundTag saved = original.saveWithFullMetadata();
        saved.put("Remainder", invalid.copy());
        StandardizationBlockEntity machine = reload(helper, original, saved);
        AABB dropArea = new AABB(machine.getBlockPos()).inflate(1);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = operator(helper, players, machine);
            for (int cycle = 0; cycle < 2; cycle++) {
                List<ItemStack> before = snapshot(machine.automationInventory());
                helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea).isEmpty(),
                        "Each dismantling cycle must start without unrelated world items");
                helper.assertTrue(Block.getDrops(machine.getBlockState(), helper.getLevel(), machine.getBlockPos(), machine)
                                .isEmpty(),
                        "A loot query must suppress the default empty machine body while leaving recovery to removal");
                assertSnapshot(helper, machine.automationInventory(), before);
                assertSavedRemainder(helper, machine, invalid);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
                boolean removed = playerBreak ? player.gameMode.destroyBlock(machine.getBlockPos())
                        : helper.getLevel().destroyBlock(machine.getBlockPos(), true);
                helper.assertTrue(removed && helper.getLevel().getBlockState(machine.getBlockPos()).isAir(),
                        "The real " + (playerBreak ? "player" : "level") + " destruction path must remove the machine");
                List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea);
                ItemEntity carrier = assertMachineAndInventoryDrops(helper, drops, before);
                assertQuarantinedCarrier(helper, machine, carrier.getItem(), invalid);
                machine.dropContents();
                List<ItemEntity> afterRetry = helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea);
                helper.assertTrue(afterRetry.size() == drops.size(),
                        "Repeated removal callbacks must not drop a second machine or repeat any slot");
                assertMachineAndInventoryDrops(helper, afterRetry, before);

                var ops = TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE);
                ItemStack carried = ItemStack.CODEC.parse(ops,
                        ItemStack.CODEC.encodeStart(ops, carrier.getItem()).result().orElseThrow()).result().orElseThrow();
                helper.assertTrue(ItemStack.matches(carried, carrier.getItem()),
                        "The real recovery item must retain every NBT component through item serialization");
                for (ItemEntity drop : drops) {
                    drop.discard();
                }
                BlockPos support = machine.getBlockPos().below();
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0.0, 0.5, 0.0),
                        Direction.UP, support, false);
                player.setItemInHand(InteractionHand.MAIN_HAND, carried);
                helper.assertTrue(carried.getItem() instanceof BlockItem,
                        "Unknown data must travel in the actual machine BlockItem");
                BlockItem item = (BlockItem) carried.getItem();
                helper.assertTrue(item.place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, carried, hit))
                                .consumesAction() && carried.isEmpty(),
                        "Normal survival item placement must consume the one recovered machine body");
                machine = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH);
                helper.assertTrue(machine != null && machine.status() == StandardizationBlockEntity.Status.INVALID_MATERIAL,
                        "Real BlockItem placement must restore the unresolved payload in quarantine");
                assertSavedRemainder(helper, machine, invalid);
                assertInventoryEmpty(helper, machine.automationInventory());
                machine = roundTrip(helper, machine, invalid, 2);
                insert(helper, machine.automationInventory(), 0, new ItemStack(Items.IRON_INGOT, 2));
                assertRejectedWithoutChanges(helper, machine, player, snapshot(machine.automationInventory()), invalid);
            }
        }
    }

    private static ItemEntity assertMachineAndInventoryDrops(GameTestHelper helper, List<ItemEntity> drops,
                                                             List<ItemStack> expected) {
        List<ItemEntity> bodies = drops.stream().filter(drop ->
                drop.getItem().is(StandardizationContent.STANDARDIZATION_MACHINE.get().asItem())).toList();
        helper.assertTrue(bodies.size() == 1 && bodies.get(0).getItem().getCount() == 1,
                "Dismantling must return exactly one original machine body, including both custom and ordinary loot");
        ItemEntity body = bodies.get(0);
        List<ItemStack> contents = new ArrayList<>(drops.stream().filter(drop -> drop != body)
                .map(ItemEntity::getItem).toList());
        for (int slot = 0; slot < expected.size(); slot++) {
            ItemStack stack = expected.get(slot);
            if (stack.isEmpty()) {
                continue;
            }
            int match = -1;
            for (int index = 0; index < contents.size(); index++) {
                if (ItemStack.matches(stack, contents.get(index))) {
                    match = index;
                    break;
                }
            }
            helper.assertTrue(match >= 0, "Each original slot must drop its exact item, count and components once: " + slot);
            contents.remove(match);
        }
        helper.assertTrue(contents.isEmpty(), "Dismantling must not fabricate additional material or duplicate any slot");
        return body;
    }

    private static void assertQuarantinedCarrier(GameTestHelper helper, StandardizationBlockEntity original,
                                                 ItemStack carrier, Tag expected) {
        CompoundTag data = TestStackData.blockEntityData(carrier);
        helper.assertTrue(TestStackData.hasBlockEntityData(carrier) && expected.equals(data.get("Remainder")),
                "The one real machine item must preserve the complete original raw remainder tag");
        BlockEntity loaded = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), data.copy());
        helper.assertTrue(loaded instanceof StandardizationBlockEntity,
                "The item payload must be loadable by the actual standardization block entity");
        StandardizationBlockEntity restored = (StandardizationBlockEntity) loaded;
        helper.assertTrue(restored.status() == StandardizationBlockEntity.Status.INVALID_MATERIAL,
                "Loading the machine item must retain quarantine instead of treating unknown payload as material");
        assertSavedRemainder(helper, restored, expected);
        IItemHandler inventory = restored.automationInventory();
        helper.assertTrue(!inventory.isItemValid(0, carrier)
                        && ItemStack.matches(carrier, inventory.insertItem(0, carrier.copy(), false)),
                "The recovery machine item must be rejected as feed instead of becoming refinable unknown material");
        assertInventoryEmpty(helper, restored.automationInventory());
    }

    private static StandardizationBlockEntity benchWithOccupiedInputsAndOutputs(GameTestHelper helper) {
        StandardizationBlockEntity machine = buildBench(helper);
        IItemHandler inventory = machine.automationInventory();
        for (int slot = 0; slot < StandardizationBlockEntity.INPUT_SLOTS; slot++) {
            insert(helper, inventory, slot, StandardMaterials.gram(copperLot()).copyWithCount(slot + 2));
        }
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            machine.operate(operator(helper, players, machine));
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                            && !inventory.getStackInSlot(StandardizationBlockEntity.INPUT_SLOTS).isEmpty(),
                    "The rejection fixture must retain real inputs, real products and a current successful-operation cooldown");
        }
        return machine;
    }

    private static ServerPlayer operator(GameTestHelper helper, GameTestPlayers players, StandardizationBlockEntity machine) {
        ServerPlayer player = players.create();
        BlockPos pos = machine.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() - 1.5);
        player.getInventory().setItem(0, new ItemStack(Items.COPPER_INGOT, 2));
        helper.assertTrue(player.serverLevel() == helper.getLevel() && player.isAlive() && !player.isSpectator(),
                "Each operation must come from a live nearby real server player");
        return player;
    }

    private static StandardizationBlockEntity reload(GameTestHelper helper, StandardizationBlockEntity original,
                                                     CompoundTag saved) {
        BlockEntity loaded = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
        helper.assertTrue(loaded instanceof StandardizationBlockEntity,
                "The real full-metadata save must load as a standardization block entity");
        StandardizationBlockEntity restored = (StandardizationBlockEntity) loaded;
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        helper.assertTrue(restored.getLevel() == helper.getLevel()
                        && helper.getLevel().getBlockEntity(original.getBlockPos()) == restored,
                "The loaded block entity must replace the live instance before player or automation access");
        return restored;
    }

    private static StandardizationBlockEntity roundTrip(GameTestHelper helper, StandardizationBlockEntity machine,
                                                        Tag expected, int cycles) {
        List<ItemStack> before = snapshot(machine.automationInventory());
        for (int cycle = 0; cycle < cycles; cycle++) {
            CompoundTag saved = machine.saveWithFullMetadata();
            helper.assertTrue(expected.equals(saved.get("Remainder")),
                    "Saving must preserve the exact remainder tag before reload " + cycle);
            machine = reload(helper, machine, saved);
            assertSnapshot(helper, machine.automationInventory(), before);
            assertSavedRemainder(helper, machine, expected);
        }
        return machine;
    }

    private static void assertRejectedAcrossReloads(GameTestHelper helper, StandardizationBlockEntity machine, Tag expected) {
        List<ItemStack> before = snapshot(machine.automationInventory());
        long lastOperation = machine.saveWithFullMetadata().getLong("LastOperation");
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = operator(helper, players, machine);
            for (int cycle = 0; cycle < 3; cycle++) {
                assertRejectedWithoutChanges(helper, machine, player, before, expected);
                CompoundTag saved = machine.saveWithFullMetadata();
                helper.assertTrue(saved.getLong("LastOperation") == lastOperation,
                        "A quarantined attempt must not advance the last successful operation time");
                machine = reload(helper, machine, saved);
                assertSnapshot(helper, machine.automationInventory(), before);
                assertSavedRemainder(helper, machine, expected);
            }
            assertRejectedWithoutChanges(helper, machine, player, before, expected);
        }
    }

    private static void assertRejectedWithoutChanges(GameTestHelper helper, StandardizationBlockEntity machine,
                                                     ServerPlayer player, List<ItemStack> before, Tag expected) {
        List<ItemStack> playerBefore = snapshot(player.getInventory());
        machine.operate(player);
        helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.INVALID_MATERIAL,
                "Quarantined data must reject the real operation even during the successful-operation cooldown");
        assertSnapshot(helper, machine.automationInventory(), before);
        for (int slot = 0; slot < playerBefore.size(); slot++) {
            helper.assertTrue(ItemStack.matches(playerBefore.get(slot), player.getInventory().getItem(slot)),
                    "A rejected operation must not alter player inventory slot " + slot);
        }
        assertSavedRemainder(helper, machine, expected);
    }

    private static void assertSavedRemainder(GameTestHelper helper, StandardizationBlockEntity machine, Tag expected) {
        helper.assertTrue(expected.equals(machine.saveWithFullMetadata().get("Remainder")),
                "Saving must retain the complete original remainder tag with exactly the same values and NBT types");
    }

    private static MaterialLedger readSavedRemainder(GameTestHelper helper, StandardizationBlockEntity machine) {
        return MaterialLedger.CODEC.parse(TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE),
                machine.saveWithFullMetadata().get("Remainder")).result().orElseThrow();
    }

    private static MaterialLot copperLot() {
        return MaterialLot.fixed(MaterialDefinitions.pureElement("copper"));
    }

    private static Tag encode(GameTestHelper helper, MaterialLedger ledger) {
        return MaterialLedger.CODEC.encodeStart(
                TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE), ledger).result().orElseThrow();
    }

    private static CompoundTag opaqueRemainder() {
        CompoundTag invalid = new CompoundTag();
        invalid.putString("marker", "opaque remainder, not a ledger list");
        invalid.putLong("amount_micrograms", 125L);
        invalid.putIntArray("unknown_integer_payload", new int[] { Integer.MIN_VALUE, 0, Integer.MAX_VALUE });
        CompoundTag nested = new CompoundTag();
        nested.putByte("version", (byte) 7);
        nested.putLongArray("unknown_long_payload", new long[] { Long.MIN_VALUE, Long.MAX_VALUE });
        invalid.put("nested", nested);
        return invalid;
    }

    private static ListTag mixedRemainder(GameTestHelper helper) {
        Tag encoded = encode(helper, MaterialLedger.of(copperLot(), 2_000_125L));
        helper.assertTrue(encoded instanceof ListTag, "The invalid-list fixture must start with a real encoded ledger");
        ListTag invalid = (ListTag) encoded.copy();
        CompoundTag brokenEntry = invalid.getCompound(0).copy();
        brokenEntry.putString("amount_micrograms", "invalid quantity");
        brokenEntry.putString("unrecognized_payload", "must survive beside the valid entry");
        invalid.add(brokenEntry);
        return invalid;
    }

    private static void insert(GameTestHelper helper, IItemHandler inventory, int slot, ItemStack stack) {
        helper.assertTrue(inventory.isItemValid(slot, stack) && inventory.insertItem(slot, stack.copy(), false).isEmpty(),
                "The actual automation handler must accept the complete known input stack");
    }

    private static List<ItemStack> snapshot(IItemHandler inventory) {
        List<ItemStack> stacks = new ArrayList<>(inventory.getSlots());
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            stacks.add(inventory.getStackInSlot(slot).copy());
        }
        return List.copyOf(stacks);
    }

    private static List<ItemStack> snapshot(Container inventory) {
        List<ItemStack> stacks = new ArrayList<>(inventory.getContainerSize());
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            stacks.add(inventory.getItem(slot).copy());
        }
        return List.copyOf(stacks);
    }

    private static void assertSnapshot(GameTestHelper helper, IItemHandler inventory, List<ItemStack> before) {
        helper.assertTrue(inventory.getSlots() == before.size(), "Reloading must preserve the full inventory size");
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(ItemStack.matches(before.get(slot), inventory.getStackInSlot(slot)),
                    "A reload or rejected operation must preserve every input and output exactly: slot " + slot);
        }
    }

    private static MaterialLedger ledger(List<ItemStack> stacks) {
        MaterialLedger result = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                result = result.plus(MaterialStackPacking.readCanonicalStack(stack));
            }
        }
        return result;
    }

    private static MaterialLedger drainOutputs(GameTestHelper helper, IItemHandler inventory) {
        List<ItemStack> collected = new ArrayList<>();
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < inventory.getSlots(); slot++) {
            collected.add(inventory.extractItem(slot, 64, false));
        }
        assertOutputsEmpty(helper, inventory);
        return ledger(collected);
    }

    private static void assertOutputsEmpty(GameTestHelper helper, IItemHandler inventory) {
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(), "Output slot " + slot + " must be empty");
        }
    }

    private static void assertInventoryEmpty(GameTestHelper helper, IItemHandler inventory) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(),
                    "The recovered machine must not carry a second copy of separately dropped slot " + slot);
        }
    }
}
