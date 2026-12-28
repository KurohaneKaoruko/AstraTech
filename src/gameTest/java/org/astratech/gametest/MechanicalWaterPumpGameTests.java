package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.MaterialStackData;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.waterpurification.MechanicalWaterPumpBlock;
import org.astratech.content.waterpurification.MechanicalPumpTransfer;
import org.astratech.content.waterpurification.MechanicalWaterPumpBlockEntity;
import org.astratech.content.waterpurification.MechanicalWaterPumpContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.NaturalWaterTank;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterBatchTankBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.material.MassShapedRecipe;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.registry.MaterialBlocks;

/** Independent acceptance tests: real source work, actual endpoints, and unchanged exact water lots. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MechanicalWaterPumpGameTests {
    private static final BlockPos HAND = new BlockPos(1, 2, 3);
    private static final BlockPos SHAFT = HAND.east();
    private static final BlockPos PUMP = HAND.east(2);
    private static final BlockPos INTAKE = PUMP.below();
    private static final BlockPos OUTLET = PUMP.east();

    private MechanicalWaterPumpGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void fiveActualHandCranksThroughBronzeShaftMoveOnlyTheExactHeadBatch(GameTestHelper helper) {
        NativePowerBlockEntity hand = drive(helper, true);
        MechanicalWaterPumpBlockEntity pump = pump(helper);
        WaterBatchTankBlockEntity source = tank(helper, INTAKE);
        WaterBatchTankBlockEntity destination = tank(helper, OUTLET);
        NaturalWaterBatch head = NaturalWaterProfiles.sampleVariant(0, 17);
        NaturalWaterBatch next = NaturalWaterProfiles.sampleVariant(2, 500);
        insert(helper, source, head);
        insert(helper, source, next);
        MaterialLedger before = source.storedLedger();
        fundedPulse(helper, hand, () -> {
            helper.assertTrue(pump.progress() == 0 && hand.storedWork() == 0
                            && source.batches().equals(List.of(next)) && destination.batches().equals(List.of(head)),
                    "Twenty real hand-produced work units move one 17 mB head, without combining the next sample");
            assertLedger(helper, before, source.storedLedger().plus(destination.storedLedger()));
            helper.assertTrue(pump.itemHandler().getSlots() == 0,
                    "The pump never acquires a hidden water packet or intermediate water inventory");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void repeatedPreviewsAndSameTickReloadCannotDuplicatePaidWorkOrMoveWater(GameTestHelper helper) {
        NativePowerBlockEntity hand = drive(helper, false);
        NativePowerBlockEntity shaft = org.astratech.gametest.TestStackData.getBlockEntity(helper, SHAFT);
        MechanicalWaterPumpBlockEntity original = pump(helper);
        WaterBatchTankBlockEntity source = tank(helper, INTAKE);
        WaterBatchTankBlockEntity destination = tank(helper, OUTLET);
        insert(helper, source, NaturalWaterProfiles.sampleVariant(1, 1_000));
        crank(helper, hand);
        List<CompoundTag> before = snapshots(helper, hand, shaft, original, source, destination);
        helper.assertTrue(!MechanicalPumpTransfer.transfer(original, false)
                        && before.equals(snapshots(helper, hand, shaft, original, source, destination)),
                "The public endpoint helper cannot transfer water outside the pump's fully paid deferred commit");
        for (int repeat = 0; repeat < 12; repeat++) {
            helper.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 1
                            && original.receiveWork(4, Direction.WEST, true) == 1,
                    "Every network and receiver preview sees one payable step, not a reservation");
        }
        helper.assertTrue(before.equals(snapshots(helper, hand, shaft, original, source, destination)),
                "Simulation preserves exact inventories, clocks, body state, source work and shaft motion");
        helper.assertTrue(original.receiveWork(1, Direction.EAST, false) == 0
                        && NativePowerNetwork.offer(hand, 4, false).accepted() == 1
                        && hand.storedWork() == 3 && original.progress() == 1,
                "Only the aligned rear network consumes one unit from the actual source");
        List<CompoundTag> partiallyPaid = snapshots(helper, hand, shaft, original, source, destination);
        helper.assertTrue(!MechanicalPumpTransfer.transfer(original, false)
                        && partiallyPaid.equals(snapshots(helper, hand, shaft, original, source, destination)),
                "A partially funded receiver cannot use the public helper to bypass its remaining nineteen work units");
        NativePowerBlockEntity restoredHand = reload(helper, hand);
        reload(helper, shaft);
        MechanicalWaterPumpBlockEntity restored = reload(helper, original);
        helper.assertTrue(NativePowerNetwork.offer(restoredHand, 4, false).accepted() == 0
                        && restored.receiveWork(1, Direction.WEST, false) == 0 && restoredHand.storedWork() == 3,
                "Reloading all paid participants in the same tick cannot repeat the work debit or credit");
        restored.processTick();
        restored.processTick();
        helper.assertTrue(restored.progress() == 1 && source.storedMillibuckets() == 1_000
                        && destination.storedMillibuckets() == 0 && original.receiveWork(1, Direction.WEST, false) == 0,
                "One paid step cannot move water; a detached old receiver cannot consume work");
        BlockPos remotePos = restored.getBlockPos().offset(1_048_576, 0, -1_048_576);
        int loadedBefore = helper.getLevel().getChunkSource().getLoadedChunksCount();
        MechanicalWaterPumpBlockEntity remote = new MechanicalWaterPumpBlockEntity(remotePos, restored.getBlockState());
        remote.setLevel(helper.getLevel());
        helper.assertTrue(!helper.getLevel().hasChunkAt(remotePos) && !remote.operational()
                        && remote.receiveWork(1, Direction.WEST, false) == 0,
                "An unloaded unattached receiver reference cannot load an endpoint or acquire paid work");
        remote.processTick();
        helper.assertTrue(!helper.getLevel().hasChunkAt(remotePos)
                        && loadedBefore == helper.getLevel().getChunkSource().getLoadedChunksCount(),
                "Rejecting remote references leaves the actual loaded chunk inventory unchanged");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 25)
    public static void noDriveAndReversedCopperShaftNeverPump(GameTestHelper helper) {
        MechanicalWaterPumpBlockEntity pump = pump(helper);
        WaterBatchTankBlockEntity source = tank(helper, INTAKE);
        WaterBatchTankBlockEntity destination = tank(helper, OUTLET);
        insert(helper, source, NaturalWaterProfiles.sampleVariant(0, 1_000));
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(pump.progress() == 0 && destination.storedMillibuckets() == 0,
                    "A real water-filled installation does not pump without a mechanical source");
            NativePowerBlockEntity hand = drive(helper, false);
            helper.setBlock(SHAFT, NativePowerContent.NATIVE_SHAFT.get().defaultBlockState()
                    .setValue(NativePowerBlock.FACING, Direction.WEST));
            crank(helper, hand);
            helper.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0,
                    "A reversed actual copper shaft cannot deliver the paid source reserve");
            helper.runAfterDelay(5, () -> {
                helper.assertTrue(hand.storedWork() == 4 && pump.progress() == 0
                                && source.storedMillibuckets() == 1_000 && destination.storedMillibuckets() == 0,
                        "Wrong direction retains all source work and all water at the original endpoint");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 25)
    public static void emptySourceFullDestinationAndStaleEndpointsNeverChargeUnpaidWork(GameTestHelper helper) {
        NativePowerBlockEntity hand = drive(helper, false);
        MechanicalWaterPumpBlockEntity pump = pump(helper);
        WaterBatchTankBlockEntity source = tank(helper, INTAKE);
        WaterBatchTankBlockEntity destination = tank(helper, OUTLET);
        crank(helper, hand);
        helper.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0 && hand.storedWork() == 4,
                "An empty actual source fails preflight before any source work debit");
        insert(helper, source, NaturalWaterProfiles.sampleVariant(1, 1_000));
        insert(helper, destination, NaturalWaterProfiles.sampleVariant(2, NaturalWaterTank.CAPACITY_MB));
        List<CompoundTag> before = snapshots(helper, hand, pump, source, destination);
        helper.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 0
                        && NativePowerNetwork.offer(hand, 4, false).accepted() == 0
                        && before.equals(snapshots(helper, hand, pump, source, destination)),
                "A full destination cannot partially debit work or either water endpoint");
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(pump.progress() == 0 && hand.storedWork() == 4,
                    "Repeated real world ticks preserve the unpaid reserve through backpressure");
            helper.getLevel().removeBlockEntity(source.getBlockPos());
            helper.assertTrue(NativePowerNetwork.offer(hand, 1, false).accepted() == 0
                            && source.itemHandler().extractItem(1, 1, false).isEmpty() && hand.storedWork() == 4,
                    "A detached intake reference cannot supply old water or charge a new step");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 130)
    public static void fullyPaidBlockedPulsePersistsAndCommitsOnceAfterDriveRemoval(GameTestHelper helper) {
        NativePowerBlockEntity hand = drive(helper, true);
        MechanicalWaterPumpBlockEntity pump = pump(helper);
        WaterBatchTankBlockEntity source = tank(helper, INTAKE);
        WaterBatchTankBlockEntity destination = tank(helper, OUTLET);
        NaturalWaterBatch batch = NaturalWaterProfiles.sampleVariant(1, 1_000);
        insert(helper, source, batch);
        for (int action = 0; action < 5; action++) {
            helper.runAfterDelay(1L + action * NativePowerBlockEntity.HAND_INTERVAL, () -> crank(helper, hand));
        }
        helper.runAfterDelay(34, () -> waitForProgress(helper, pump, 19, 15, () -> {
            helper.setBlock(SHAFT, Blocks.AIR);
            helper.assertTrue(hand.storedWork() == 1, "Nineteen genuine steps leave one of twenty funded work units");
            helper.runAfterDelay(1, () -> {
                nativeMachine(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get());
                helper.assertTrue(NativePowerNetwork.offer(hand, 1, false).accepted() == 1
                                && pump.progress() == 20 && hand.storedWork() == 0,
                        "The last real network debit pays step twenty but does not yet move water");
                helper.setBlock(SHAFT, Blocks.AIR);
                insert(helper, destination, NaturalWaterProfiles.sampleVariant(2, NaturalWaterTank.CAPACITY_MB));
                helper.assertTrue(source.storedMillibuckets() == 1_000,
                        "Even a fully paid pulse leaves water at its original endpoint until the next tick commit");
                helper.runAfterDelay(3, () -> {
                    helper.assertTrue(pump.progress() == 20 && source.batches().equals(List.of(batch)),
                            "A paid pulse retains all paid work when its destination becomes full");
                    pump.processTick();
                    MechanicalWaterPumpBlockEntity restored = reload(helper, pump);
                    CompoundTag before = save(helper, restored);
                    restored.processTick();
                    restored.processTick();
                    helper.assertTrue(save(helper, restored).equals(before) && restored.progress() == 20,
                            "Same-tick reload cannot replay a blocked commit attempt or clear paid progress");
                    while (!destination.itemHandler().extractItem(1, 1, false).isEmpty()) { }
                    helper.runAfterDelay(3, () -> {
                        helper.assertTrue(restored.progress() == 0 && source.storedMillibuckets() == 0
                                        && destination.batches().equals(List.of(batch)) && hand.storedWork() == 0,
                                "Clearing backpressure commits once without a source, shaft, new work or FE");
                        MechanicalWaterPumpBlockEntity committed = reload(helper, restored);
                        committed.processTick();
                        committed.processTick();
                        helper.assertTrue(committed.progress() == 0 && destination.batches().equals(List.of(batch)),
                                "Reloading the committed timestamp cannot credit the same water twice");
                        helper.succeed();
                    });
                });
            });
        }));
    }

    @GameTest(template = "empty")
    public static void dismantledSingleBodyRetainsPaidWorkWhileWaterStaysOnlyInEndpoints(GameTestHelper helper) {
        NativePowerBlockEntity hand = drive(helper, false);
        MechanicalWaterPumpBlockEntity pump = pump(helper);
        WaterBatchTankBlockEntity source = tank(helper, INTAKE);
        WaterBatchTankBlockEntity destination = tank(helper, OUTLET);
        NaturalWaterBatch batch = NaturalWaterProfiles.sampleVariant(0, 1_000);
        insert(helper, source, batch);
        crank(helper, hand);
        helper.assertTrue(NativePowerNetwork.offer(hand, 1, false).accepted() == 1, "One actual network step is already paid");
        MaterialLedger water = source.storedLedger().plus(destination.storedLedger());
        AABB area = new AABB(pump.getBlockPos()).inflate(0.7);
        helper.assertTrue(Block.getDrops(pump.getBlockState(), helper.getLevel(), pump.getBlockPos(), pump).isEmpty(),
                "Ordinary loot cannot add a second body to water-machine recovery");
        helper.assertTrue(helper.getLevel().destroyBlock(pump.getBlockPos(), true), "The real destruction path removes the pump");
        pump.recoverOnRemoval();
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(MechanicalWaterPumpContent.PUMP_ITEM.get())
                        && drops.get(0).getItem().getCount() == 1,
                "Destruction and repeated recovery produce exactly one physical pump body");
        ItemStack body = drops.get(0).getItem().copy();
        drops.get(0).discard();
        helper.assertTrue(TestStackData.hasBlockEntityData(body)
                        && TestStackData.blockEntityData(body).getCompound("WaterState").getInt("Progress") == 1,
                "The recovered body owns the already paid progress, never a copied water inventory");
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            BlockPos support = helper.absolutePos(INTAKE);
            player.setPos(support.getX() - 2, support.getY() + 1.1, support.getZ() + 0.5);
            player.setYRot(-90);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit))
                            .consumesAction() && body.isEmpty(),
                    "Actual survival BlockItem placement consumes the single recovered body");
        }
        MechanicalWaterPumpBlockEntity placed = org.astratech.gametest.TestStackData.getBlockEntity(helper, PUMP);
        helper.assertTrue(placed.progress() == 1 && pump.receiveWork(1, Direction.WEST, false) == 0
                        && source.batches().equals(List.of(batch)) && destination.storedMillibuckets() == 0,
                "Reassembly retains paid progress and invalidates the old receiver while all water remains at the endpoints");
        assertLedger(helper, water, source.storedLedger().plus(destination.storedLedger()));
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void actualFiniteSpringExhaustionPreservesEverySaltCarbonateAndWaterLot(GameTestHelper helper) {
        NativePowerBlockEntity hand = drive(helper, true);
        MechanicalWaterPumpBlockEntity pump = pump(helper);
        helper.setBlock(INTAKE, WaterPurificationContent.MINERAL_SPRING.get());
        MineralSpringBlockEntity spring = org.astratech.gametest.TestStackData.getBlockEntity(helper, INTAKE);
        WaterBatchTankBlockEntity destination = tank(helper, OUTLET);
        NaturalWaterBatch pinned = NaturalWaterProfiles.sampleVariant(2, 731);
        CompoundTag save = save(helper, spring);
        save.getCompound("WaterState").putBoolean("Sampled", true);
        save.getCompound("WaterState").put("Reserve", NaturalWaterBatch.CODEC.encodeStart(NbtOps.INSTANCE, pinned).result().orElseThrow());
        spring.loadCustomOnly(save, helper.getLevel().registryAccess());
        helper.assertTrue(spring.remainingMillibuckets() == 731 && spring.drain(1_000, true).equals(pinned),
                "The actual finite source owns the explicitly pinned supported sample before extraction");
        fundedPulse(helper, hand, () -> {
            helper.assertTrue(spring.remainingMillibuckets() == 0 && destination.batches().equals(List.of(pinned))
                            && pump.progress() == 0 && hand.storedWork() == 0,
                    "A full paid pulse transfers only the remaining 731 mB without creating a new source sample");
            assertLedger(helper, pinned.sourceLot().constituents(), destination.batches().get(0).sourceLot().constituents());
            MineralSpringBlockEntity restored = reload(helper, spring);
            helper.assertTrue(restored.remainingMillibuckets() == 0 && restored.drain(1_000, false) == null,
                    "Reloading an exhausted real spring cannot replenish its geological reserve");
            crank(helper, hand);
            helper.assertTrue(NativePowerNetwork.offer(hand, 1, false).accepted() == 0
                            && hand.storedWork() == 4 && destination.storedMillibuckets() == 731,
                    "Exhausted source preflight retains the next actual hand reserve without manufacturing water");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void malformedAndInitiallyDetachedFutureClocksRemainOpaqueAndCannotPump(GameTestHelper helper) {
        MechanicalWaterPumpBlockEntity original = pump(helper);
        WaterBatchTankBlockEntity source = tank(helper, INTAKE);
        WaterBatchTankBlockEntity destination = tank(helper, OUTLET);
        insert(helper, source, NaturalWaterProfiles.sampleVariant(1, 1_000));
        MaterialLedger originalWater = source.storedLedger();
        CompoundTag future = save(helper, original);
        CompoundTag raw = future.getCompound("WaterState");
        raw.putInt("Progress", 1);
        raw.putLong("LastWorkTick", helper.getLevel().getGameTime() + 1_000_000L);
        raw.putLong("LastCommitTick", Long.MIN_VALUE);
        BlockEntity decoded = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), future);
        helper.assertTrue(decoded instanceof MechanicalWaterPumpBlockEntity && decoded.getLevel() == null,
                "The future-clock counterexample follows the actual loadStatic path before a level exists");
        MechanicalWaterPumpBlockEntity loaded = (MechanicalWaterPumpBlockEntity) decoded;
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        loaded.onLoad();
        loaded.processTick();
        helper.assertTrue(loaded.quarantined() && !loaded.operational()
                        && loaded.receiveWork(1, Direction.WEST, false) == 0
                        && save(helper, loaded).get("WaterState").equals(raw),
                "Attaching the real future-clock BE quarantines the complete original payload without accepting work");
        CompoundTag malformed = save(helper, loaded);
        CompoundTag malformedRaw = malformed.getCompound("WaterState");
        malformedRaw.putString("Progress", "not_paid_work");
        malformedRaw.putString("UnknownField", "retain_me");
        loaded.loadCustomOnly(malformed, helper.getLevel().registryAccess());
        loaded.processTick();
        helper.assertTrue(loaded.quarantined() && save(helper, loaded).get("WaterState").equals(malformedRaw)
                        && source.storedLedger().equals(originalWater) && destination.storedMillibuckets() == 0,
                "Wrong typed and unknown fields stay opaque while all actual water remains in its source");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedMassShapedAssemblyMatchesRealInputsAndRejectsAlteredMass(GameTestHelper helper) {
        var raw = helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse("astratech:mechanical_water_pump"))
                .orElseThrow();
        helper.assertTrue(raw instanceof MassShapedRecipe, "The survival pump uses the loaded exact-mass assembly serializer");
        MassShapedRecipe recipe = (MassShapedRecipe) raw;
        ItemStack iron = EngineeringItems.IRON_PLATE.toStack();
        ItemStack plate = EngineeringItems.COPPER_PLATE.toStack();
        ItemStack shaft = NativePowerContent.NATIVE_SHAFT.toStack();
        ItemStack rod = EngineeringItems.COPPER_ROD.toStack();
        List<ItemStack> ingredients = List.of(iron, plate, iron, ItemStack.EMPTY, shaft, ItemStack.EMPTY,
                plate, rod, ItemStack.EMPTY).stream().map(ItemStack::copy).toList();
        CraftingInput input = CraftingInput.of(3, 3, ingredients);
        helper.assertTrue(recipe.matches(input, helper.getLevel()), "IPI / _S_ / PR_ matches the actual sourced mechanical parts");
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        MaterialComposition expected = new MaterialComposition(Map.of("iron", 2_619_000_000_000L, "copper", 2_016_000_000_000L));
        MaterialComposition consumed = MaterialComposition.ZERO;
        for (ItemStack part : ingredients) if (!part.isEmpty()) consumed = consumed.plus(MaterialProfiles.require(part));
        helper.assertTrue(result.is(MechanicalWaterPumpContent.PUMP_ITEM.get()) && result.getCount() == 1
                        && expected.equals(consumed) && expected.equals(MaterialProfiles.require(result))
                        && !MaterialProfiles.isRefiningAllowed(result),
                "One assembled physical pump retains the exact sum of sourced parts without granting a refining identity");
        MaterialRecipeAudit.auditRecipe(recipe, helper.getLevel().registryAccess());
        List<ItemStack> altered = new ArrayList<>(ingredients.stream().map(ItemStack::copy).toList());
        MaterialStackData.set(altered.get(0), MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("iron", 1L)));
        CraftingInput invalid = CraftingInput.of(3, 3, altered);
        helper.assertTrue(!recipe.matches(invalid, helper.getLevel()) && recipe.assemble(invalid, helper.getLevel().registryAccess()).isEmpty(),
                "Matching only item IDs cannot bypass an altered material profile");
        helper.succeed();
    }

    private static MechanicalWaterPumpBlockEntity pump(GameTestHelper helper) {
        helper.setBlock(PUMP, MechanicalWaterPumpContent.PUMP.get().defaultBlockState()
                .setValue(MechanicalWaterPumpBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, PUMP);
    }

    private static WaterBatchTankBlockEntity tank(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, MaterialBlocks.FLUID_TANK.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static NativePowerBlockEntity drive(GameTestHelper helper, boolean bronze) {
        NativePowerBlockEntity hand = nativeMachine(helper, HAND, NativePowerContent.HAND_DRIVE.get());
        nativeMachine(helper, SHAFT, bronze ? NativePowerContent.BRONZE_NATIVE_SHAFT.get() : NativePowerContent.NATIVE_SHAFT.get());
        return hand;
    }

    private static NativePowerBlockEntity nativeMachine(GameTestHelper helper, BlockPos pos, Block block) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static void insert(GameTestHelper helper, WaterBatchTankBlockEntity tank, NaturalWaterBatch batch) {
        ItemStack packet = WaterBatchPackets.create(batch);
        helper.assertTrue(packet.getCount() == 1 && tank.itemHandler().insertItem(0, packet, false).isEmpty(),
                "One valid provenance packet enters the actual endpoint without an illegal stacked packet fixture");
    }

    private static void crank(GameTestHelper helper, NativePowerBlockEntity hand) {
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            BlockPos pos = hand.getBlockPos();
            player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            helper.assertTrue(hand.crank(player), "A real nearby survival player funds four work units with one legal crank");
        }
    }

    private static void fundedPulse(GameTestHelper helper, NativePowerBlockEntity hand, Runnable complete) {
        for (int action = 0; action < 5; action++) {
            helper.runAfterDelay(1L + action * NativePowerBlockEntity.HAND_INTERVAL, () -> crank(helper, hand));
        }
        helper.runAfterDelay(45, complete);
    }

    private static void waitForProgress(GameTestHelper helper, MechanicalWaterPumpBlockEntity pump, int expected,
                                        int attempts, Runnable action) {
        helper.runAfterDelay(1, () -> {
            if (pump.progress() == expected) action.run();
            else {
                helper.assertTrue(attempts > 0 && pump.progress() < expected,
                        "The genuinely paid source must reach the requested progress without skipping or duplicating a step");
                waitForProgress(helper, pump, expected, attempts - 1, action);
            }
        });
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity entity) {
        return entity.saveWithFullMetadata();
    }

    private static List<CompoundTag> snapshots(GameTestHelper helper, BlockEntity... entities) {
        return java.util.Arrays.stream(entities).map(entity -> save(helper, entity)).toList();
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> T reload(GameTestHelper helper, T old) {
        BlockEntity loaded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), save(helper, old));
        helper.assertTrue(loaded != null && loaded.getClass().equals(old.getClass()), "The actual registered BE type restores");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        return (T) loaded;
    }

    private static void assertLedger(GameTestHelper helper, MaterialLedger expected, MaterialLedger actual) {
        helper.assertTrue(expected.equals(actual) && expected.elementalComposition().equals(actual.elementalComposition())
                        && expected.totalMicrograms() == actual.totalMicrograms(),
                "Every exact constituent lot, elemental microgram and total mass is conserved across real endpoints");
    }
}
