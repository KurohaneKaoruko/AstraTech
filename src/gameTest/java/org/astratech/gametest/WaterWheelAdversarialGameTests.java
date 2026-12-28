package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.waterpower.WaterPowerContent;
import org.astratech.content.waterpower.WaterWheelBlock;
import org.astratech.content.waterpower.WaterWheelBlockEntity;
import org.astratech.content.waterpower.WaterWheelFlow;

/** Adversarial live-BE checks; the normal suite separately proves naturally settled fluid ticks. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WaterWheelAdversarialGameTests {
    private static final BlockPos HUB = new BlockPos(3, 3, 3);
    private static final Direction AXIS = Direction.EAST;
    private static final Direction UPSTREAM = AXIS.getCounterClockWise();
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private WaterWheelAdversarialGameTests() { }

    @GameTest(template = "empty")
    public static void missingHeadFallingWaterAndOutflowNeverFundActualWork(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        rejectGeometry(helper, fixture, "missing supply", WaterWheelFlow.Status.NO_HEAD,
                () -> set(helper, cell(2, 2, 0), Blocks.AIR.defaultBlockState()));
        rejectGeometry(helper, fixture, "source in head channel", WaterWheelFlow.Status.NO_HEAD,
                () -> water(helper, 1, 2, 0));
        for (int y = -1; y <= 1; y++) {
            int height = y;
            rejectGeometry(helper, fixture, "missing falling cell " + y, WaterWheelFlow.Status.NO_FALLING_WATER,
                    () -> set(helper, cell(1, height, 0), Blocks.AIR.defaultBlockState()));
            rejectGeometry(helper, fixture, "horizontal instead of falling cell " + y,
                    WaterWheelFlow.Status.NO_FALLING_WATER, () -> water(helper, 1, height, 1));
        }
        rejectGeometry(helper, fixture, "missing outflow", WaterWheelFlow.Status.NO_OUTFLOW,
                () -> set(helper, cell(2, -1, 0), Blocks.AIR.defaultBlockState()));
        rejectGeometry(helper, fixture, "source in outflow", WaterWheelFlow.Status.NO_OUTFLOW,
                () -> water(helper, 2, -1, 0));
        rejectGeometry(helper, fixture, "unsupported outflow", WaterWheelFlow.Status.NO_OUTFLOW,
                () -> set(helper, cell(2, -2, 0), Blocks.AIR.defaultBlockState()));
        rejectGeometry(helper, fixture, "insufficient free-surface head", WaterWheelFlow.Status.NO_HEAD,
                () -> water(helper, 1, 2, 7));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void stationaryAndSidewaysWaterCannotMasqueradeAsDirectedFlow(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        rejectGeometry(helper, fixture, "stationary head", WaterWheelFlow.Status.NO_HEAD,
                () -> water(helper, 0, 2, 0));
        rejectGeometry(helper, fixture, "stationary tail", WaterWheelFlow.Status.NO_OUTFLOW,
                () -> water(helper, 3, -1, 0));
        rejectGeometry(helper, fixture, "head mostly flows along the axle", WaterWheelFlow.Status.NO_HEAD,
                () -> set(helper, cell(1, 2, 1), waterState(7)));
        rejectGeometry(helper, fixture, "tail mostly flows along the axle", WaterWheelFlow.Status.NO_OUTFLOW,
                () -> set(helper, cell(2, -1, 1), waterState(7)));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void everyWheelClearanceCellRejectsSolidSourcesWaterloggingAndLava(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        List<BlockState> obstructions = List.of(Blocks.STONE.defaultBlockState(), waterState(0),
                Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true),
                Blocks.LAVA.defaultBlockState(), Blocks.SEAGRASS.defaultBlockState());
        for (int u = -1; u <= 1; u++) {
            for (int y = -1; y <= 1; y++) {
                if (u == 0 && y == 0) continue;
                BlockPos blocked = cell(u, y, 0);
                for (BlockState obstruction : obstructions) {
                    rejectGeometry(helper, fixture, "clearance " + u + "," + y + " occupied by " + obstruction,
                            WaterWheelFlow.Status.BLOCKED_WHEEL, () -> set(helper, blocked, obstruction));
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedEnvelopesAndFutureClocksRemainRawAcrossTwoReloads(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        WaterWheelBlockEntity current = fixture.wheel();
        CompoundTag clean = save(helper, current);
        CompoundTag shaftBefore = save(helper, fixture.shaft());
        CompoundTag generatorBefore = save(helper, fixture.generator());
        CompoundTag consumerBefore = save(helper, fixture.consumer());
        List<CompoundTag> invalid = new ArrayList<>();
        invalid.add(changed(clean, data -> data.putInt("Version", 999)));
        invalid.add(changed(clean, data -> data.putString("Facing", "west")));
        invalid.add(changed(clean, data -> data.remove("LastAttemptTick")));
        invalid.add(changed(clean, data -> data.putInt("LastAttemptTick", 0)));
        invalid.add(changed(clean, data -> data.putLong("LastOutputTick", -1L)));
        invalid.add(changed(clean, data -> {
            data.putLong("LastAttemptTick", 0L);
            data.putLong("LastOutputTick", 1L);
        }));
        long future = helper.getLevel().getGameTime() + 1_000L;
        invalid.add(changed(clean, data -> data.putLong("LastAttemptTick", future)));
        invalid.add(changed(clean, data -> data.putLong("LastServerTick", future)));
        invalid.add(changed(clean, data -> {
            data.putLong("LastAttemptTick", future);
            data.putLong("LastOutputTick", future);
        }));
        CompoundTag wrongEnvelope = clean.copy();
        wrongEnvelope.putString("WaterWheel", "preserve a wrong envelope type");
        invalid.add(wrongEnvelope);
        CompoundTag wrongQuarantine = clean.copy();
        wrongQuarantine.putString("WaterWheelQuarantine", "preserve a wrong quarantine type");
        invalid.add(wrongQuarantine);
        for (CompoundTag raw : invalid) {
            current = restore(helper, current, raw, WaterWheelBlockEntity.class);
            helper.assertTrue(current.hasInvalidSavedData() && !current.operational()
                            && current.availableWork() == 0 && current.remainingWorkOutput() == 0,
                    "Bad types, versions, chronology, facing and future world clocks all fail closed");
            CompoundTag beforePreview = save(helper, current);
            for (int attempt = 0; attempt < 4; attempt++) {
                var result = NativePowerNetwork.offer(current, Integer.MAX_VALUE, attempt % 2 == 0);
                helper.assertTrue(result.accepted() == 0 && result.status() == NativePowerNetwork.Status.INVALID_DATA,
                        "Both public execution and preview reject quarantined or future-dated live sources");
                current.commitWorkOutput(1);
                tick(helper, current);
            }
            CompoundTag quarantined = save(helper, current);
            helper.assertTrue(quarantined.equals(beforePreview)
                            && quarantined.getCompound("WaterWheelQuarantine").equals(raw),
                    "Queries, commits and ticks preserve the complete original malformed envelope verbatim");
            current = restore(helper, current, quarantined, WaterWheelBlockEntity.class);
            helper.assertTrue(current.hasInvalidSavedData()
                            && save(helper, current).getCompound("WaterWheelQuarantine").equals(raw),
                    "A second reload preserves the original envelope without nesting or silently repairing it");
        }
        helper.assertTrue(save(helper, fixture.shaft()).equals(shaftBefore)
                        && save(helper, fixture.generator()).equals(generatorBefore)
                        && save(helper, fixture.consumer()).equals(consumerBefore),
                "Every malformed-source attempt leaves the actual shaft, generator and forming consumer untouched");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void retainedSourcesCannotEmitAfterReloadRemovalOrReplacement(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        WaterWheelBlockEntity original = fixture.wheel();
        WaterWheelBlockEntity current = restore(helper, original, save(helper, original), WaterWheelBlockEntity.class);
        // A stale reference must fail the world-identity check even if a caller clears its removed flag.
        original.clearRemoved();
        assertStale(helper, original, fixture, "same-position NBT replacement");
        helper.assertTrue(NativePowerNetwork.offer(current, 1, false).accepted() == 1,
                "The attached replacement can fund exactly one actual generator work unit");
        tick(helper, fixture.generator());
        helper.assertTrue(fixture.consumer().energyStorage().getEnergyStored() == 12,
                "The real generator delivered exactly 12FE to the real forming consumer");
        WaterWheelBlockEntity reloaded = restore(helper, current, save(helper, current), WaterWheelBlockEntity.class);
        current.clearRemoved();
        assertStale(helper, current, fixture, "reload after an actual emission");
        helper.assertTrue(NativePowerNetwork.offer(reloaded, Integer.MAX_VALUE, false).accepted() == 0,
                "Reloading after a successful emission cannot refresh the same-tick source allowance");
        BlockPos absoluteHub = reloaded.getBlockPos();
        helper.getLevel().destroyBlock(absoluteHub, true);
        reloaded.clearRemoved();
        assertStale(helper, reloaded, fixture, "actual block destruction");
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(absoluteHub).inflate(0.75));
        helper.assertTrue(drops.size() == 1
                        && drops.get(0).getItem().is(WaterPowerContent.WATER_WHEEL.get().asItem())
                        && drops.get(0).getItem().getCount() == 1 && TestStackData.isPlain(drops.get(0).getItem()),
                "Destruction drops one ordinary structural body and no copied water, FE, work or machine data");
        WaterWheelBlockEntity replacement = placeWheel(helper);
        helper.assertTrue(replacement.operational(), "The new structural body is a different live source");
        assertStale(helper, reloaded, fixture, "a newly placed wheel at the same position");
        helper.assertTrue(fixture.consumer().energyStorage().getEnergyStored() == 12,
                "Retained references and same-tick reloads never add a second 12FE payment");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void preEmissionNbtReplayAndFreshEntitiesCannotRefreshThePositionBudget(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        WaterWheelBlockEntity current = fixture.wheel();
        CompoundTag unspent = save(helper, current);
        CompoundTag shaftBefore = save(helper, fixture.shaft());
        CompoundTag generatorBefore = save(helper, fixture.generator());
        CompoundTag consumerBefore = save(helper, fixture.consumer());
        for (int preview = 0; preview < 6; preview++) {
            helper.assertTrue(NativePowerNetwork.offer(current, Integer.MAX_VALUE, true).accepted() == 1,
                    "Repeated previews expose the same unreserved position allowance");
        }
        helper.assertTrue(save(helper, current).equals(unspent) && save(helper, fixture.shaft()).equals(shaftBefore)
                        && save(helper, fixture.generator()).equals(generatorBefore) && save(helper, fixture.consumer()).equals(consumerBefore),
                "Preview leaves every real machine payload unchanged before the first successful payment");
        helper.assertTrue(NativePowerNetwork.offer(current, Integer.MAX_VALUE, false).accepted() == 1,
                "The first live source spends this world position's single current opportunity");
        tick(helper, fixture.generator());
        helper.assertTrue(fixture.consumer().energyStorage().getEnergyStored() == 12,
                "The first payment has really reached the forming consumer as 12FE");
        for (int replay = 0; replay < 3; replay++) {
            WaterWheelBlockEntity previous = current;
            current = restore(helper, previous, unspent.copy(), WaterWheelBlockEntity.class);
            previous.clearRemoved();
            assertStale(helper, previous, fixture, "pre-emission envelope replay " + replay);
            CompoundTag beforePreview = save(helper, current);
            helper.assertTrue(NativePowerNetwork.offer(current, Integer.MAX_VALUE, true).accepted() == 0
                            && NativePowerNetwork.offer(current, Integer.MAX_VALUE, false).accepted() == 0
                            && save(helper, current).equals(beforePreview),
                    "Replaying an older unspent envelope cannot reset the live world's consumed position budget");
            tick(helper, fixture.generator());
        }
        for (int replacement = 0; replacement < 3; replacement++) {
            WaterWheelBlockEntity previous = current;
            WaterWheelBlockEntity fresh = new WaterWheelBlockEntity(previous.getBlockPos(), previous.getBlockState());
            helper.getLevel().removeBlockEntity(previous.getBlockPos());
            helper.getLevel().setBlockEntity(fresh);
            current = fresh;
            helper.assertTrue(current.operational() && current.flowStatus() == WaterWheelFlow.Status.READY,
                    "A newly constructed attached BE has valid current water and an actual receiver");
            CompoundTag beforePreview = save(helper, current);
            helper.assertTrue(NativePowerNetwork.offer(current, Integer.MAX_VALUE, true).accepted() == 0
                            && NativePowerNetwork.offer(current, Integer.MAX_VALUE, false).accepted() == 0
                            && save(helper, current).equals(beforePreview),
                    "Fresh BE fields at the same world position cannot mint another allowance in this tick");
            tick(helper, fixture.generator());
        }
        helper.assertTrue(fixture.consumer().energyStorage().getEnergyStored() == 12
                        && fixture.generator().storedWork() == 0 && fixture.generator().storedEnergy() == 0,
                "Repeated pre-emission replays and brand-new attached entities produce exactly one total 12FE payment");
        WaterWheelBlockEntity dormant = current;
        dormant.discardPower();
        Fixture[] resumedFixture = {null};
        helper.runAfterDelay(WaterWheelBlockEntity.WORK_INTERVAL - 1L, () -> {
            controlledWatercourse(helper);
            WaterWheelBlockEntity early = new WaterWheelBlockEntity(dormant.getBlockPos(), dormant.getBlockState());
            helper.getLevel().removeBlockEntity(dormant.getBlockPos());
            helper.getLevel().setBlockEntity(early);
            helper.assertTrue(early.flowStatus() == WaterWheelFlow.Status.READY
                            && NativePowerNetwork.offer(early, 1, true).accepted() == 0
                            && NativePowerNetwork.offer(early, 1, false).accepted() == 0
                            && fixture.consumer().energyStorage().getEnergyStored() == 12,
                    "A fresh entity at T+3 still shares the position's four-tick payment window");
            early.discardPower();
        });
        helper.runAfterDelay(WaterWheelBlockEntity.WORK_INTERVAL, () -> {
            controlledWatercourse(helper);
            WaterWheelBlockEntity previous = org.astratech.gametest.TestStackData.getBlockEntity(helper, HUB);
            WaterWheelBlockEntity ready = new WaterWheelBlockEntity(previous.getBlockPos(), previous.getBlockState());
            helper.getLevel().removeBlockEntity(previous.getBlockPos());
            helper.getLevel().setBlockEntity(ready);
            helper.assertTrue(ready.flowStatus() == WaterWheelFlow.Status.READY
                            && NativePowerNetwork.offer(ready, Integer.MAX_VALUE, true).accepted() == 1
                            && NativePowerNetwork.offer(ready, Integer.MAX_VALUE, false).accepted() == 1
                            && NativePowerNetwork.offer(ready, Integer.MAX_VALUE, false).accepted() == 0,
                    "At T+4 a fresh entity receives exactly one new opportunity, without permanent lockout or a burst");
            Fixture resumed = new Fixture(ready, fixture.shaft(), fixture.generator(), fixture.consumer());
            resumedFixture[0] = resumed;
            assertRouteEnergy(helper, resumed, 24, false,
                    "The second accepted payment is present before requesting another generator tick");
            tick(helper, fixture.generator());
            assertRouteEnergy(helper, resumed, 24, false,
                    "A manual generator tick cannot lose or duplicate either accepted payment");
            ready.discardPower();
        });
        // Register ahead of time: adding a callback while GameTestInfo iterates callbacks can corrupt
        // its fastutil iterator. The extra tick also lets the real generator ticker run naturally.
        helper.runAfterDelay(WaterWheelBlockEntity.WORK_INTERVAL + 2L, () -> {
            helper.assertTrue(resumedFixture[0] != null, "The four-tick source window was reached before energy verification");
            assertRouteEnergy(helper, resumedFixture[0], 24, true,
                    "The next natural generator tick delivers both 12FE payments to the real forming consumer");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void wrongAxleAndFullFormingConsumerDiscardMissedOpportunities(GameTestHelper helper) {
        Fixture fixture = fixture(helper);
        CompoundTag sourceBefore = save(helper, fixture.wheel());
        set(helper, HUB.east(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.WEST));
        helper.assertTrue(NativePowerNetwork.offer(fixture.wheel(), 64, false).status()
                        == NativePowerNetwork.Status.WRONG_DIRECTION
                        && save(helper, fixture.wheel()).equals(sourceBefore),
                "An actual reversed shaft rejects the source without rotating or reserving work");
        NativePowerBlockEntity shaft = placeNative(helper, HUB.east(), NativePowerContent.NATIVE_SHAFT.get());
        CompoundTag emptyConsumer = save(helper, fixture.consumer());
        CompoundTag full = emptyConsumer.copy();
        full.putLong("StoredFE", FormingBlockEntity.FE_CAPACITY);
        FormingBlockEntity consumer = restore(helper, fixture.consumer(), full, FormingBlockEntity.class);
        CompoundTag fullBefore = save(helper, consumer);
        CompoundTag shaftBefore = save(helper, shaft);
        CompoundTag generatorBefore = save(helper, fixture.generator());
        BlockState wheelState = fixture.wheel().getBlockState();
        BlockState shaftState = shaft.getBlockState();
        BlockState generatorState = fixture.generator().getBlockState();
        for (int attempt = 0; attempt < 6; attempt++) {
            var result = NativePowerNetwork.offer(fixture.wheel(), Integer.MAX_VALUE, attempt % 2 == 0);
            helper.assertTrue(result.accepted() == 0 && result.status() == NativePowerNetwork.Status.OUTPUT_FULL,
                    "The actual full forming energy storage refuses both preview and execution");
        }
        helper.assertTrue(save(helper, fixture.wheel()).equals(sourceBefore) && save(helper, shaft).equals(shaftBefore)
                        && save(helper, fixture.generator()).equals(generatorBefore) && save(helper, consumer).equals(fullBefore)
                        && fixture.wheel().getBlockState().equals(wheelState) && shaft.getBlockState().equals(shaftState)
                        && fixture.generator().getBlockState().equals(generatorState),
                "Rejected offers preserve all four real machine payloads and motion states");
        tick(helper, fixture.wheel());
        CompoundTag missedOpportunity = save(helper, fixture.wheel());
        FormingBlockEntity restoredConsumer = restore(helper, consumer, emptyConsumer, FormingBlockEntity.class);
        helper.assertTrue(NativePowerNetwork.offer(fixture.wheel(), 64, false).accepted() == 0
                        && fixture.wheel().getBlockState().getValue(WaterWheelBlock.ROTATION) == 0,
                "A failed scheduled attempt is discarded and cannot be retried as paid motion in the same tick");
        // Hold the source stopped while the actual world advances; restored data retains the missed attempt.
        fixture.wheel().discardPower();
        Fixture[] resumedFixture = {null};
        helper.runAfterDelay(WaterWheelBlockEntity.WORK_INTERVAL * 5L, () -> {
            controlledWatercourse(helper);
            WaterWheelBlockEntity resumed = restore(helper, fixture.wheel(), missedOpportunity, WaterWheelBlockEntity.class);
            helper.assertTrue(resumed.flowStatus() == WaterWheelFlow.Status.READY,
                    "The current water geometry is valid again before resuming");
            helper.assertTrue(NativePowerNetwork.offer(resumed, Integer.MAX_VALUE, false).accepted() == 1
                            && NativePowerNetwork.offer(resumed, Integer.MAX_VALUE, false).accepted() == 0,
                    "Twenty missed ticks resume with one current opportunity and no accumulated work burst");
            Fixture live = new Fixture(resumed, shaft, fixture.generator(), restoredConsumer);
            resumedFixture[0] = live;
            assertRouteEnergy(helper, live, 12, false,
                    "Resuming after twenty missed ticks creates exactly one accepted payment");
            tick(helper, fixture.generator());
            assertRouteEnergy(helper, live, 12, false,
                    "The same-tick generator guard preserves the exact payment while conversion is pending");
            resumed.discardPower();
        });
        helper.runAfterDelay(WaterWheelBlockEntity.WORK_INTERVAL * 5L + 2L, () -> {
            helper.assertTrue(resumedFixture[0] != null, "The resumed source was verified before checking conversion");
            assertRouteEnergy(helper, resumedFixture[0], 12, true,
                    "The next natural tick delivers exactly 12FE and drains all generator work/FE reserves");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void unloadedFlowHaloStopsBeforeReadingOrLoadingTheNeighbor(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos hub = new BlockPos(1_200_015, helper.absolutePos(HUB).getY(), 1_200_008);
        BlockPos unloaded = hub.east();
        // Only the test fixture explicitly acquires its source chunk. Production must not acquire the halo.
        level.getChunkAt(hub);
        level.setBlock(hub, WaterPowerContent.WATER_WHEEL.get().defaultBlockState()
                .setValue(WaterWheelBlock.FACING, AXIS), FLAGS);
        try {
            WaterWheelBlockEntity wheel = (WaterWheelBlockEntity) level.getBlockEntity(hub);
            helper.assertTrue(wheel != null && wheel.operational() && !level.hasChunkAt(unloaded),
                    "The source is live at the edge of the sole explicitly loaded fixture chunk");
            int loaded = level.getChunkSource().getLoadedChunksCount();
            CompoundTag before = save(helper, wheel);
            for (int attempt = 0; attempt < 8; attempt++) {
                helper.assertTrue(wheel.flowStatus() == WaterWheelFlow.Status.UNLOADED && wheel.availableWork() == 0,
                        "An unloaded getFlow halo is detected before inspecting even an otherwise incomplete watercourse");
                helper.assertTrue(NativePowerNetwork.offer(wheel, Integer.MAX_VALUE, attempt % 2 == 0).accepted() == 0,
                        "Public simulation and execution cannot bypass the source's loaded-only water check");
            }
            helper.assertTrue(save(helper, wheel).equals(before) && !level.hasChunkAt(unloaded)
                            && level.getChunkSource().getLoadedChunksCount() == loaded,
                    "Repeated flow previews and offers neither mutate source data nor load a neighboring chunk");
        } finally {
            level.setBlock(hub, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        helper.succeed();
    }

    private static Fixture fixture(GameTestHelper helper) {
        controlledWatercourse(helper);
        WaterWheelBlockEntity wheel = placeWheel(helper);
        NativePowerBlockEntity shaft = placeNative(helper, HUB.east(), NativePowerContent.NATIVE_SHAFT.get());
        NativePowerBlockEntity generator = placeNative(helper, HUB.east(2), NativePowerContent.MECHANICAL_GENERATOR.get());
        set(helper, HUB.east(3), FormingContent.MANUAL_FORMING_PRESS.get().defaultBlockState());
        FormingBlockEntity consumer = org.astratech.gametest.TestStackData.getBlockEntity(helper, HUB.east(3));
        helper.assertTrue(wheel.flowStatus() == WaterWheelFlow.Status.READY
                        && NativePowerNetwork.offer(wheel, 1, true).accepted() == 1,
                "The controlled states first prove a valid head, directed flow and actual accepting shaft/generator/press route");
        return new Fixture(wheel, shaft, generator, consumer);
    }

    private static void rejectGeometry(GameTestHelper helper, Fixture fixture, String name,
                                       WaterWheelFlow.Status expected, Runnable change) {
        controlledWatercourse(helper);
        helper.assertTrue(fixture.wheel().flowStatus() == WaterWheelFlow.Status.READY
                        && NativePowerNetwork.offer(fixture.wheel(), 1, true).accepted() == 1,
                "Each geometry counterexample starts from a proven valid live route: " + name);
        CompoundTag wheelBefore = save(helper, fixture.wheel());
        CompoundTag shaftBefore = save(helper, fixture.shaft());
        CompoundTag generatorBefore = save(helper, fixture.generator());
        CompoundTag consumerBefore = save(helper, fixture.consumer());
        BlockState wheelState = fixture.wheel().getBlockState();
        BlockState shaftState = fixture.shaft().getBlockState();
        BlockState generatorState = fixture.generator().getBlockState();
        change.run();
        helper.assertTrue(fixture.wheel().flowStatus() == expected && fixture.wheel().availableWork() == 0,
                "Reject the actual fluid/clearance counterexample: " + name);
        helper.assertTrue(NativePowerNetwork.offer(fixture.wheel(), 64, true).accepted() == 0
                        && NativePowerNetwork.offer(fixture.wheel(), 64, false).accepted() == 0,
                "Neither public offer mode can fund work from invalid geometry: " + name);
        helper.assertTrue(save(helper, fixture.wheel()).equals(wheelBefore) && save(helper, fixture.shaft()).equals(shaftBefore)
                        && save(helper, fixture.generator()).equals(generatorBefore) && save(helper, fixture.consumer()).equals(consumerBefore)
                        && fixture.wheel().getBlockState().equals(wheelState) && fixture.shaft().getBlockState().equals(shaftState)
                        && fixture.generator().getBlockState().equals(generatorState),
                "Rejection leaves source motion and all actual downstream accounts unchanged: " + name);
    }

    private static void assertStale(GameTestHelper helper, WaterWheelBlockEntity stale, Fixture fixture, String reason) {
        CompoundTag generatorBefore = save(helper, fixture.generator());
        CompoundTag consumerBefore = save(helper, fixture.consumer());
        helper.assertTrue(!stale.operational() && stale.availableWork() == 0 && stale.remainingWorkOutput() == 0,
                "Retained source is no longer the live world BE after " + reason);
        stale.commitWorkOutput(1);
        tick(helper, stale);
        for (boolean simulate : List.of(true, false)) {
            var result = NativePowerNetwork.offer(stale, 64, simulate);
            helper.assertTrue(result.accepted() == 0 && result.status() == NativePowerNetwork.Status.INVALID_DATA,
                    "An old source reference cannot bypass identity validation after " + reason);
        }
        helper.assertTrue(save(helper, fixture.generator()).equals(generatorBefore)
                        && save(helper, fixture.consumer()).equals(consumerBefore),
                "The real receiver and consumer obtain no work or FE through a retained source after " + reason);
    }

    private static CompoundTag changed(CompoundTag clean, Consumer<CompoundTag> mutation) {
        CompoundTag copy = clean.copy();
        mutation.accept(copy.getCompound("WaterWheel"));
        copy.putString("UnknownRootField", "preserve unknown root data verbatim");
        return copy;
    }

    private static void controlledWatercourse(GameTestHelper helper) {
        // Synchronous adversarial fixture only: no claim that these direct LEVEL placements naturally persist.
        // H/O have equal 7/9 free surfaces, exactly three blocks apart. J and L each drive their adjacent flow.
        for (int a = -1; a <= 1; a++) {
            for (int u = -2; u <= 3; u++) {
                for (int y = -3; y <= 3; y++) {
                    if (u == 0 && y == 0) continue; // Preserve the existing hub and its adjacent real shaft.
                    set(helper, cell(u, y, a), Blocks.AIR.defaultBlockState());
                }
            }
        }
        water(helper, 2, 2, 0);
        water(helper, 1, 2, 1);
        for (int y = -1; y <= 1; y++) water(helper, 1, y, 8);
        water(helper, 2, -1, 1);
        set(helper, cell(2, -2, 0), Blocks.STONE.defaultBlockState());
    }

    private static WaterWheelBlockEntity placeWheel(GameTestHelper helper) {
        set(helper, HUB, WaterPowerContent.WATER_WHEEL.get().defaultBlockState().setValue(WaterWheelBlock.FACING, AXIS));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, HUB);
    }

    private static NativePowerBlockEntity placeNative(GameTestHelper helper, BlockPos pos, Block block) {
        set(helper, pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, AXIS));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static void water(GameTestHelper helper, int u, int y, int level) {
        set(helper, cell(u, y, 0), waterState(level));
    }

    private static BlockState waterState(int level) {
        return Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
    }

    private static BlockPos cell(int u, int y, int a) {
        return HUB.relative(UPSTREAM, u).above(y).relative(AXIS, a);
    }

    private static void set(GameTestHelper helper, BlockPos relative, BlockState state) {
        helper.getLevel().setBlock(helper.absolutePos(relative), state, FLAGS);
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity machine) {
        return machine.saveWithFullMetadata();
    }

    private static void assertRouteEnergy(GameTestHelper helper, Fixture fixture, int expectedFe,
                                          boolean converted, String reason) {
        int pressFe = fixture.consumer().energyStorage().getEnergyStored();
        int generatorFe = fixture.generator().storedEnergy();
        int generatorWork = fixture.generator().storedWork();
        int accountedFe = pressFe + generatorFe + generatorWork * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
        boolean idleConsumer = fixture.consumer().progress() == 0
                && fixture.consumer().automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                && fixture.consumer().automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty();
        String actual = "; tick=" + helper.getLevel().getGameTime() + ", expectedFE=" + expectedFe
                + ", accountedFE=" + accountedFe + ", pressFE=" + pressFe + ", generatorFE=" + generatorFe
                + ", generatorWork=" + generatorWork + ", shaftFE=" + fixture.shaft().storedEnergy()
                + ", shaftWork=" + fixture.shaft().storedWork() + ", pressProgress=" + fixture.consumer().progress()
                + ", pressInventory=" + save(helper, fixture.consumer()).getCompound("Inventory")
                + ", generator=" + save(helper, fixture.generator()).getCompound("NativePower")
                + ", wheel=" + save(helper, fixture.wheel()).getCompound("WaterWheel");
        helper.assertTrue(idleConsumer && accountedFe == expectedFe
                        && fixture.shaft().storedWork() == 0 && fixture.shaft().storedEnergy() == 0
                        && (!converted || pressFe == expectedFe && generatorFe == 0 && generatorWork == 0),
                reason + actual);
    }

    private static <T extends BlockEntity> T restore(GameTestHelper helper, T old, CompoundTag saved, Class<T> type) {
        BlockEntity loaded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(type.isInstance(loaded), "The registered live BE type decodes its actual saved payload");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        return type.cast(loaded);
    }

    private static void tick(GameTestHelper helper, WaterWheelBlockEntity wheel) {
        WaterWheelBlockEntity.serverTick(helper.getLevel(), wheel.getBlockPos(), wheel.getBlockState(), wheel);
    }

    private static void tick(GameTestHelper helper, NativePowerBlockEntity machine) {
        NativePowerBlockEntity.serverTick(helper.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
    }

    private record Fixture(WaterWheelBlockEntity wheel, NativePowerBlockEntity shaft,
                           NativePowerBlockEntity generator, FormingBlockEntity consumer) { }
}
