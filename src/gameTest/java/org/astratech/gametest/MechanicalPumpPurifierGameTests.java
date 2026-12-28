package org.astratech.gametest;

import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.waterpurification.MechanicalPumpTransfer;
import org.astratech.content.waterpurification.MechanicalWaterPumpBlock;
import org.astratech.content.waterpurification.MechanicalWaterPumpBlockEntity;
import org.astratech.content.waterpurification.MechanicalWaterPumpContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.NaturalWaterTank;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterBatchTankBlockEntity;
import org.astratech.content.waterpurification.WaterMachineBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.content.waterpurification.WaterPurificationMaterials;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MechanicalPumpPurifierGameTests {
    private static final BlockPos HAND = new BlockPos(1, 2, 3);
    private static final BlockPos SHAFT = HAND.east();
    private static final BlockPos PUMP = SHAFT.east();
    private static final BlockPos INTAKE = PUMP.below();
    private static final BlockPos PURIFIER = PUMP.east();

    private MechanicalPumpPurifierGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void finiteSpringDirectFeedPaysForPumpingAndDistillationSeparately(GameTestHelper helper) {
        Rig rig = install(helper);
        MineralSpringBlockEntity spring = spring(helper, INTAKE);
        NaturalWaterBatch reserve = spring.drain(Integer.MAX_VALUE, true);
        NaturalWaterProfiles.Split expected = NaturalWaterProfiles.split(reserve, 1_000);
        BlockPos adjacent = PURIFIER.east();
        helper.setBlock(adjacent.below(), Blocks.STONE);
        helper.setBlock(adjacent, Blocks.COMPARATOR);
        BlockPos pos = helper.absolutePos(adjacent);
        var observer = new ComparatorBlockEntity(pos, helper.getLevel().getBlockState(pos)) {
            boolean observed;
            boolean settled;
            boolean rejected;

            @Override public int getOutputSignal() {
                if (!observed && rig.purifier.inputMillibuckets() > 0) {
                    observed = true;
                    settled = rig.pump.progress() == 0 && expected.remainder().equals(spring.drain(Integer.MAX_VALUE, true))
                            && rig.purifier.inputLedger().equals(expected.portion().inputLedger());
                    rig.pump.processTick();
                    rejected = !MechanicalPumpTransfer.transfer(rig.pump, true)
                            && !MechanicalPumpTransfer.transfer(rig.pump, false)
                            && rig.pump.receiveWork(1, Direction.WEST, false) == 0;
                }
                return super.getOutputSignal();
            }
        };
        helper.getLevel().setBlockEntity(observer);
        payStroke(helper, rig, () -> helper.runAfterDelay(3, () -> {
            helper.assertTrue(observer.observed && observer.settled && observer.rejected
                            && MechanicalPumpTransfer.transfer(rig.pump, true),
                    "A real comparator callback sees the complete commit and cannot reenter a valid pump preview");
            helper.assertTrue(expected.remainder().equals(spring.drain(Integer.MAX_VALUE, true))
                            && expected.portion().equals(feed(rig.purifier)) && rig.purifier.progress() == 0
                            && rig.purifier.inputLedger().equals(expected.portion().inputLedger()),
                    "The finite source delivers one exact supported portion with no free purifier work");
            powerOneBatch(helper, rig.purifier);
            helper.runAfterDelay(84, () -> {
                helper.assertTrue(rig.purifier.inputMillibuckets() == 0 && rig.purifier.progress() == 0
                                && rig.purifier.energyStorage().getEnergyStored() == 0
                                && expected.remainder().equals(spring.drain(Integer.MAX_VALUE, true)),
                        "The purifier spends exactly 400 FE; neither processing nor callback reentrancy pumps again");
                checkProducts(helper, rig.purifier, expected.portion());
                helper.succeed();
            });
        }));
    }

    @GameTest(template = "empty", timeoutTicks = 165)
    public static void paidTankStrokeWaitsThroughFullInletAndReloadUntilPurification(GameTestHelper helper) {
        Rig rig = install(helper);
        WaterBatchTankBlockEntity tank = tank(helper);
        MineralSpringBlockEntity spring = spring(helper, INTAKE.south());
        NaturalWaterBatch reserve = spring.drain(Integer.MAX_VALUE, true);
        helper.assertTrue(tank.pullFromSpring(spring, false), "The intake tank actually draws one local spring portion");
        NaturalWaterBatch portion = tank.batches().get(0);
        insert(helper, rig.purifier, spring.drain(15_000, false));
        for (int action = 0; action < 5; action++) {
            helper.runAfterDelay(1L + action * NativePowerBlockEntity.HAND_INTERVAL, () -> crank(helper, rig.hand));
        }
        helper.runAfterDelay(34, () -> waitForProgress(helper, rig.pump, 19, 15, () -> {
            helper.assertTrue(tank.batches().equals(List.of(portion)) && rig.purifier.inputMillibuckets() == 15_000
                            && rig.hand.storedWork() == 1,
                    "Nineteen actual one-unit transfers retain both the last source work and the tank's head batch");
            helper.setBlock(SHAFT, Blocks.AIR);
            helper.runAfterDelay(1, () -> {
                helper.setBlock(SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get().defaultBlockState()
                        .setValue(NativePowerBlock.FACING, Direction.EAST));
                helper.assertTrue(NativePowerNetwork.offer(rig.hand, 1, false).accepted() == 1
                                && rig.pump.progress() == 20 && rig.hand.storedWork() == 0,
                        "The aligned real shaft debit settles exactly the final paid pump unit");
                helper.setBlock(SHAFT, Blocks.AIR);
                insert(helper, rig.purifier, spring.drain(1_000, false));
                MaterialLedger full = rig.purifier.inputLedger();
                helper.runAfterDelay(3, () -> {
                rig.pump.processTick();
                helper.assertTrue(rig.pump.progress() == 20 && rig.pump.lastCommitTick() > rig.pump.lastWorkTick()
                                && tank.batches().equals(List.of(portion)) && full.equals(rig.purifier.inputLedger())
                                && rig.purifier.inputMillibuckets() == NaturalWaterTank.CAPACITY_MB,
                        "A blocked commit spends neither the paid stroke nor even one mB of the source");
                MechanicalWaterPumpBlockEntity restored = reload(helper, rig.pump);
                WaterPurificationBlockEntity restoredPurifier = reload(helper, rig.purifier);
                Rig restoredRig = new Rig(rig.hand, rig.shaft, restored, restoredPurifier);
                List<CompoundTag> blocked = snapshots(helper, restored, tank, restoredPurifier);
                restored.processTick();
                rig.pump.processTick();
                helper.assertTrue(!MechanicalPumpTransfer.transfer(restored, true)
                                && blocked.equals(snapshots(helper, restored, tank, restoredPurifier)),
                        "A same-tick reload retains the blocked attempt clock, full input and paid progress");
                powerOneBatch(helper, restoredPurifier);
                helper.runAfterDelay(85, () -> {
                    restored.processTick();
                    restored.processTick();
                    helper.assertTrue(restoredRig.pump.progress() == 0 && restoredRig.hand.storedWork() == 0
                                    && tank.batches().isEmpty() && restoredPurifier.progress() == 0
                                    && restoredPurifier.energyStorage().getEnergyStored() == 0
                                    && restoredPurifier.inputMillibuckets() == NaturalWaterTank.CAPACITY_MB
                                    && restoredPurifier.inputLedger().equals(full) && portion.equals(feed(restoredPurifier))
                                    && NaturalWaterProfiles.split(reserve, 17_000).remainder().equals(spring.drain(Integer.MAX_VALUE, true)),
                            "One real purification frees exactly one portion; the paid pump refills once without a shaft");
                    checkProducts(helper, restoredPurifier, portion);
                    helper.succeed();
                });
            });
            });
        }));
    }

    @GameTest(template = "empty", timeoutTicks = 85)
    public static void shortTankHeadMovesOnceWithoutBorrowingFromNextSample(GameTestHelper helper) {
        Rig rig = install(helper);
        WaterBatchTankBlockEntity tank = tank(helper);
        MineralSpringBlockEntity spring = spring(helper, INTAKE.south());
        NaturalWaterBatch head = spring.drain(731, false);
        NaturalWaterBatch next = differentSample(head);
        helper.assertTrue(tank.itemHandler().insertItem(0, WaterBatchPackets.create(head), false).isEmpty()
                        && tank.itemHandler().insertItem(0, WaterBatchPackets.create(next), false).isEmpty(),
                "Two distinct supported samples occupy separate source batches");
        payStroke(helper, rig, () -> helper.runAfterDelay(3, () -> {
            WaterPurificationBlockEntity restored = reload(helper, rig.purifier);
            helper.assertTrue(head.equals(feed(restored)) && restored.inputLedger().equals(head.inputLedger())
                            && tank.batches().equals(List.of(next)) && rig.pump.progress() == 0
                            && !MechanicalPumpTransfer.transfer(rig.pump, true),
                    "A short 731 mB head survives reloading unchanged; incompatible next water stays in the tank");
            helper.succeed();
        }));
    }

    @GameTest(template = "empty")
    public static void directFeedPreviewsAndRetainedReferencesCannotSpendWorkOrWater(GameTestHelper helper) {
        Rig rig = install(helper);
        MineralSpringBlockEntity spring = spring(helper, INTAKE);
        crank(helper, rig.hand);
        var oldItems = rig.purifier.itemHandler();
        var oldPower = rig.purifier.energyStorage();
        var status = rig.purifier.status();
        List<CompoundTag> before = snapshots(helper, rig.hand, rig.shaft, rig.pump, spring, rig.purifier);
        for (int repeat = 0; repeat < 8; repeat++) {
            helper.assertTrue(MechanicalPumpTransfer.transfer(rig.pump, true)
                            && NativePowerNetwork.offer(rig.hand, 4, true).accepted() == 1
                            && !MechanicalPumpTransfer.transfer(rig.pump, false),
                    "Simulation is repeatable, but no public call can commit an unpaid stroke");
        }
        helper.assertTrue(before.equals(snapshots(helper, rig.hand, rig.shaft, rig.pump, spring, rig.purifier))
                        && rig.purifier.status() == status,
                "Previews preserve the spring, pump clocks, visible status, feed and all shaft budgets");
        ItemStack packet = spring.itemHandler().extractItem(0, 1, false);
        WaterPurificationBlockEntity restored = reload(helper, rig.purifier);
        helper.assertTrue(ItemStack.matches(oldItems.insertItem(0, packet, false), packet)
                        && oldPower.receiveEnergy(200, false) == 0 && restored.inputMillibuckets() == 0
                        && MechanicalPumpTransfer.transfer(rig.pump, true),
                "A replaced purifier's retained capabilities cannot write to either instance");
        helper.setBlock(PURIFIER, Blocks.STONE);
        assertBlocked(helper, rig, spring, restored);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void insufficientSpaceAndPinnedInputRejectEvenMatchingSpringWater(GameTestHelper helper) {
        Rig rig = install(helper);
        MineralSpringBlockEntity spring = spring(helper, INTAKE);
        crank(helper, rig.hand);
        insert(helper, rig.purifier, spring.drain(15_001, false));
        assertBlocked(helper, rig, spring, rig.purifier);
        insert(helper, rig.purifier, spring.drain(999, false));
        assertBlocked(helper, rig, spring, rig.purifier);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unfinishedShortBatchCannotBeResizedByDirectFeed(GameTestHelper helper) {
        Rig rig = install(helper);
        MineralSpringBlockEntity spring = spring(helper, INTAKE);
        NaturalWaterBatch small = spring.drain(37, false);
        insert(helper, rig.purifier, small);
        crank(helper, rig.hand);
        helper.assertTrue(MechanicalPumpTransfer.transfer(rig.pump, true)
                        && rig.purifier.energyStorage().receiveEnergy(20, false) == 20,
                "An idle compatible feed has capacity for the full stroke");
        WaterPurificationBlockEntity.serverTick(helper.getLevel(), rig.purifier.getBlockPos(),
                rig.purifier.getBlockState(), rig.purifier);
        helper.assertTrue(rig.purifier.progress() == 1 && small.equals(feed(rig.purifier)),
                "The first real powered work unit pins exactly 37 mB");
        assertBlocked(helper, rig, spring, rig.purifier);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unsupportedSourcesIncompatibleSamplesAndCorruptFeedPreserveDriveReserve(GameTestHelper helper) {
        Rig rig = install(helper);
        crank(helper, rig.hand);
        helper.setBlock(INTAKE, Blocks.WATER);
        assertBlocked(helper, rig, rig.purifier);
        MineralSpringBlockEntity spring = spring(helper, INTAKE);
        NaturalWaterBatch other = differentSample(spring.drain(1_000, true));
        insert(helper, rig.purifier, other);
        assertBlocked(helper, rig, spring, rig.purifier);
        CompoundTag saved = save(helper, rig.purifier);
        saved.getCompound("WaterState").getList("Input", Tag.TAG_COMPOUND).getCompound(0)
                .putInt("source_profile_version", Integer.MAX_VALUE);
        rig.purifier.loadCustomOnly(saved, helper.getLevel().registryAccess());
        helper.assertTrue(rig.purifier.quarantined() && saved.get("WaterState").equals(save(helper, rig.purifier).get("WaterState")),
                "An unknown source version remains opaque instead of silently becoming an empty inlet");
        assertBlocked(helper, rig, spring, rig.purifier);
        helper.succeed();
    }

    private static Rig install(GameTestHelper helper) {
        helper.setBlock(HAND, NativePowerContent.HAND_DRIVE.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST));
        helper.setBlock(SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST));
        helper.setBlock(PUMP, MechanicalWaterPumpContent.PUMP.get().defaultBlockState()
                .setValue(MechanicalWaterPumpBlock.FACING, Direction.EAST));
        helper.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        return new Rig(org.astratech.gametest.TestStackData.getBlockEntity(helper, HAND), org.astratech.gametest.TestStackData.getBlockEntity(helper, SHAFT),
                org.astratech.gametest.TestStackData.getBlockEntity(helper, PUMP), org.astratech.gametest.TestStackData.getBlockEntity(helper, PURIFIER));
    }

    private static void payStroke(GameTestHelper helper, Rig rig, Runnable afterPayment) {
        for (int action = 0; action < 5; action++) {
            helper.runAfterDelay(1L + action * NativePowerBlockEntity.HAND_INTERVAL,
                    () -> crank(helper, rig.hand));
        }
        helper.runAfterDelay(45, afterPayment);
    }

    private static void waitForProgress(GameTestHelper helper, MechanicalWaterPumpBlockEntity pump, int expected,
                                        int attempts, Runnable action) {
        helper.runAfterDelay(1, () -> {
            if (pump.progress() == expected) action.run();
            else {
                helper.assertTrue(attempts > 0 && pump.progress() < expected,
                        "Real paid hand-drive units reach the requested pump progress without skipping");
                waitForProgress(helper, pump, expected, attempts - 1, action);
            }
        });
    }

    private static int crankAndOffer(GameTestHelper helper, Rig rig, int maximum) {
        crank(helper, rig.hand);
        return NativePowerNetwork.offer(rig.hand, maximum, false).accepted();
    }

    private static void crank(GameTestHelper helper, NativePowerBlockEntity hand) {
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            BlockPos pos = hand.getBlockPos();
            player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            helper.assertTrue(hand.crank(player), "An actual nearby survival player performs one legal hand crank");
        }
    }

    private static MineralSpringBlockEntity spring(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, WaterPurificationContent.MINERAL_SPRING.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static WaterBatchTankBlockEntity tank(GameTestHelper helper) {
        helper.setBlock(INTAKE, MaterialBlocks.FLUID_TANK.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, INTAKE);
    }

    private static void insert(GameTestHelper helper, WaterPurificationBlockEntity purifier, NaturalWaterBatch batch) {
        ItemStack packet = WaterBatchPackets.create(batch);
        helper.assertTrue(purifier.itemHandler().insertItem(WaterPurificationBlockEntity.INPUT, packet, false).isEmpty(),
                "One actual provenance-bearing source batch enters the existing purifier feed");
    }

    private static void powerOneBatch(GameTestHelper helper, WaterPurificationBlockEntity purifier) {
        var energy = purifier.energyStorage();
        helper.assertTrue(energy.receiveEnergy(400, true) == 200 && energy.getEnergyStored() == 0
                        && energy.receiveEnergy(200, false) == 200 && energy.receiveEnergy(200, false) == 200
                        && energy.getEnergyStored() == 400,
                "Two legal receive-only FE transactions fund exactly 400 real purifier work");
    }

    private static void assertBlocked(GameTestHelper helper, Rig rig, WaterMachineBlockEntity... endpoints) {
        BlockEntity[] observed = new BlockEntity[3 + endpoints.length];
        observed[0] = rig.hand;
        observed[1] = rig.shaft;
        observed[2] = rig.pump;
        System.arraycopy(endpoints, 0, observed, 3, endpoints.length);
        List<CompoundTag> before = snapshots(helper, observed);
        helper.assertTrue(!MechanicalPumpTransfer.transfer(rig.pump, true)
                        && NativePowerNetwork.offer(rig.hand, 4, false).accepted() == 0
                        && rig.hand.storedWork() == 4 && rig.pump.progress() == 0
                        && before.equals(snapshots(helper, observed)),
                "An invalid, incompatible or capacity-blocked endpoint rejects real work with both water and drive unchanged");
    }

    private static NaturalWaterBatch feed(WaterPurificationBlockEntity purifier) {
        ItemStack packet = purifier.itemHandler().getStackInSlot(WaterPurificationBlockEntity.INPUT);
        return packet.isEmpty() ? null : WaterBatchPackets.require(packet);
    }

    private static NaturalWaterBatch differentSample(NaturalWaterBatch batch) {
        for (int variant = 0; variant < 3; variant++) {
            NaturalWaterBatch candidate = NaturalWaterProfiles.sampleVariant(variant, batch.inputMillibuckets());
            if (!candidate.inputMapping().equals(batch.inputMapping())) return candidate;
        }
        throw new IllegalArgumentException("No distinct supported source profile");
    }

    private static void checkProducts(GameTestHelper helper, WaterPurificationBlockEntity purifier,
                                      NaturalWaterBatch expected) {
        NaturalWaterBatch.DistillationPlan plan = expected.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
        assertProduct(helper, purifier, WaterPurificationBlockEntity.DISTILLATE,
                WaterPurificationMaterials.WATER, plan.pureWater());
        assertIdentity(helper, purifier, WaterPurificationBlockEntity.SALT, WaterPurificationMaterials.HALITE);
        assertIdentity(helper, purifier, WaterPurificationBlockEntity.CAKE, WaterPurificationMaterials.CALCITE);
        assertIdentity(helper, purifier, WaterPurificationBlockEntity.RESIDUAL, WaterPurificationMaterials.WATER);
        MaterialLedger actual = MaterialLedger.EMPTY;
        for (int slot = WaterPurificationBlockEntity.DISTILLATE; slot <= WaterPurificationBlockEntity.RESIDUAL; slot++) {
            ItemStack packet = purifier.itemHandler().getStackInSlot(slot);
            if (!packet.isEmpty()) actual = actual.plus(ImpurityMaterials.requireContents(packet).times(packet.getCount()));
        }
        assertLedger(helper, expected.inputLedger(), actual);
        helper.assertTrue(!purifier.itemHandler().extractItem(WaterPurificationBlockEntity.DISTILLATE, 1, true).isEmpty()
                        && purifier.itemHandler().extractItem(WaterPurificationBlockEntity.DISTILLATE, 1, false).getCount() == 1
                        && purifier.itemHandler().extractItem(WaterPurificationBlockEntity.DISTILLATE, 1, false).isEmpty(),
                "The actual net-water output can be previewed, collected once and never copied by repeated extraction");
    }

    private static void assertProduct(GameTestHelper helper, WaterPurificationBlockEntity purifier, int slot,
                                      org.astratech.material.MaterialIdentity identity, MaterialLedger expected) {
        ItemStack packet = purifier.itemHandler().getStackInSlot(slot);
        helper.assertTrue(!packet.isEmpty() && ImpurityMaterials.requireContents(packet).equals(expected)
                        && ImpurityMaterials.requireContents(packet).amountsMicrograms().keySet().stream()
                            .allMatch(lot -> lot.identity().equals(identity)),
                "The real purifier output retains its exact mass ledger and compound identity at slot " + slot);
    }

    private static void assertIdentity(GameTestHelper helper, WaterPurificationBlockEntity purifier, int slot,
                                       org.astratech.material.MaterialIdentity identity) {
        ItemStack packet = purifier.itemHandler().getStackInSlot(slot);
        helper.assertTrue(!packet.isEmpty() && ImpurityMaterials.requireContents(packet).amountsMicrograms().keySet()
                        .stream().allMatch(lot -> lot.identity().equals(identity)),
                "The established salt, carbonate or water residual remains a real output in slot " + slot);
    }

    private static void assertLedger(GameTestHelper helper, MaterialLedger expected, MaterialLedger actual) {
        helper.assertTrue(expected.elementalComposition().equals(actual.elementalComposition())
                        && expected.totalMicrograms() == actual.totalMicrograms(),
                "All actual batch and product lots conserve their elemental micrograms and total mass");
    }

    private static List<CompoundTag> snapshots(GameTestHelper helper, BlockEntity... entities) {
        return Arrays.stream(entities).map(entity -> save(helper, entity)).toList();
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> T reload(GameTestHelper helper, T original) {
        BlockEntity restored = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(),
                save(helper, original));
        helper.assertTrue(restored != null && restored.getClass().equals(original.getClass()),
                "The actual registered machine type restores its persisted water/work transaction");
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        return (T) restored;
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity entity) {
        return entity.saveWithFullMetadata();
    }

    private record Rig(NativePowerBlockEntity hand, NativePowerBlockEntity shaft,
                       MechanicalWaterPumpBlockEntity pump, WaterPurificationBlockEntity purifier) { }
}
