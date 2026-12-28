package org.astratech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.waterpower.WaterWheelBlock;
import org.astratech.content.waterpower.WaterWheelBlockEntity;
import org.astratech.content.waterpower.WaterWheelFlow;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterBatchTankBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** A finite spring batch is purified using only power paid by a live water wheel and generator. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WaterPowerPurifierIntegrationGameTests {
    private static final BlockPos SPRING = new BlockPos(2, 2, 2);
    private static final BlockPos TANK = new BlockPos(3, 2, 2);
    private static final BlockPos HUB = new BlockPos(5, 4, 6);
    private static final BlockPos PURIFIER = HUB.east(3);

    private WaterPowerPurifierIntegrationGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void finiteSpringBatchRunsOnWaterWheelPowerAndConservesItsLedger(GameTestHelper helper) {
        MineralSpringBlockEntity spring = spring(helper);
        WaterBatchTankBlockEntity tank = tank(helper);
        helper.assertTrue(tank.pullFromSpring(spring, false)
                        && spring.remainingMillibuckets() == 63_000 && tank.storedMillibuckets() == 1_000,
                "One actual tank transfer moves exactly one bounded batch out of the finite spring reserve");
        ItemStack packet = items(helper, TANK).extractItem(1, 1, false);
        NaturalWaterBatch batch = WaterBatchPackets.require(packet);
        helper.assertTrue(WaterBatchPackets.valid(packet) && tank.storedMillibuckets() == 0,
                "The tank emits the real provenance-bearing natural-water packet and debits its stored batch once");

        WaterWheelBlockEntity wheel = WaterWheelGameTests.hydraulicFixture(helper, HUB, Direction.EAST);
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(wheel.flowStatus() == WaterWheelFlow.Status.READY
                            && wheel.getBlockState().getValue(WaterWheelBlock.ROTATION) == 0,
                    "The real vanilla waterfall stabilizes without earning unloaded or unrequested work");
            nativeMachine(helper, HUB.east(), NativePowerContent.NATIVE_SHAFT.get());
            NativePowerBlockEntity generator = nativeMachine(helper, HUB.east(2), NativePowerContent.MECHANICAL_GENERATOR.get());
            helper.setBlock(PURIFIER.below(), Blocks.STONE);
            helper.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            WaterPurificationBlockEntity purifier = org.astratech.gametest.TestStackData.getBlockEntity(helper, PURIFIER);
            helper.assertTrue(purifier != null && items(helper, PURIFIER).insertItem(WaterPurificationBlockEntity.INPUT,
                            packet, false).isEmpty(),
                    "The actual spring sample enters the registered purifier unchanged");
            IEnergyStorage feeder = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(PURIFIER), Direction.WEST);
            helper.assertTrue(feeder != null && !feeder.canExtract() && feeder.getEnergyStored() == 0,
                    "The real purifier presents its receive-only FE capability to the generator output face");

            long setupTick = helper.getLevel().getGameTime();
            long[] lastObserved = {Long.MIN_VALUE};
            int[] emissions = {0};
            int[] samples = {0};
            long[] lastSampleTick = {Long.MIN_VALUE};
            long[] maxSampleGap = {0};
            Runnable observe = () -> {
                long now = helper.getLevel().getGameTime();
                if (lastSampleTick[0] != Long.MIN_VALUE) {
                    maxSampleGap[0] = Math.max(maxSampleGap[0], now - lastSampleTick[0]);
                }
                lastSampleTick[0] = now;
                samples[0]++;
                long outputTick = save(helper, wheel).getCompound("WaterWheel").getLong("LastOutputTick");
                if (outputTick != Long.MIN_VALUE && outputTick != lastObserved[0]) {
                    emissions[0]++;
                    lastObserved[0] = outputTick;
                }
            };
            helper.startSequence()
                    .thenWaitUntil(() -> helper.assertTrue(helper.getLevel().getGameTime() > setupTick,
                            "Observe only after the physical shaft and FE consumer have joined the running source"))
                    .thenExecuteFor(190, observe)
                    .thenExecute(() -> {
                        observe.run();
                        MaterialLedger input = batch.inputLedger();
                        MaterialLedger output = outputs(purifier);
                        int purifierFE = purifier.energyStorage().getEnergyStored();
                        int generatorFE = generator.storedEnergy();
                        int generatorWork = generator.storedWork();
                        int recoverableFE = 400 + purifierFE + generatorFE
                                + generatorWork * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
                        int emittedFE = emissions[0] * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
                        String evidence = "samples=" + samples[0] + ", maxSampleGap=" + maxSampleGap[0]
                                + ", emissions=" + emissions[0] + ", emittedFE=" + emittedFE
                                + ", purifierFE=" + purifierFE + ", generatorFE=" + generatorFE
                                + ", generatorWork=" + generatorWork + ", recoverableFE=" + recoverableFE;
                        helper.assertTrue(samples[0] == 191 && maxSampleGap[0] == 1,
                                "The live machine network is sampled on every adjacent logical tick: " + evidence);
                        helper.assertTrue(spring.remainingMillibuckets() == 63_000 && tank.storedMillibuckets() == 0
                                        && purifier.inputMillibuckets() == 0 && purifier.progress() == 0
                                        && !items(helper, PURIFIER).getStackInSlot(WaterPurificationBlockEntity.DISTILLATE).isEmpty(),
                                "One finite spring batch completes in the powered purifier without a second source debit: " + evidence);
                        helper.assertTrue(output.totalMicrograms() == input.totalMicrograms()
                                        && output.elementalComposition().equals(input.elementalComposition()),
                                "Distillate, salt, cake and residual output conserve every element and microgram: " + evidence);
                        helper.assertTrue(emissions[0] >= 34 && emissions[0] <= 49 && wheel.flowStatus() == WaterWheelFlow.Status.READY,
                                "A stable waterfall supplies the actual 400-FE batch through its shaft and generator: " + evidence);
                        helper.assertTrue(recoverableFE == emittedFE,
                                "Every wheel-paid work unit is accounted for as consumed batch energy or recoverable FE/work: " + evidence);
                    }).thenSucceed();
        });
    }

    private static MineralSpringBlockEntity spring(GameTestHelper helper) {
        helper.setBlock(SPRING.below(), Blocks.STONE);
        helper.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, SPRING);
    }

    private static WaterBatchTankBlockEntity tank(GameTestHelper helper) {
        helper.setBlock(TANK.below(), Blocks.STONE);
        helper.setBlock(TANK, MaterialBlocks.FLUID_TANK.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, TANK);
    }

    private static IItemHandler items(GameTestHelper helper, BlockPos pos) {
        IItemHandler handler = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), Direction.UP);
        helper.assertTrue(handler != null, "Real registered item capability exists at " + pos);
        return handler;
    }

    private static NativePowerBlockEntity nativeMachine(GameTestHelper helper, BlockPos pos,
                                                         Block block) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static MaterialLedger outputs(WaterPurificationBlockEntity purifier) {
        MaterialLedger ledger = MaterialLedger.EMPTY;
        for (int slot = WaterPurificationBlockEntity.DISTILLATE; slot <= WaterPurificationBlockEntity.RESIDUAL; slot++) {
            ItemStack stack = purifier.itemHandler().getStackInSlot(slot);
            if (!stack.isEmpty()) ledger = ledger.plus(ImpurityMaterials.requireContents(stack).times(stack.getCount()));
        }
        return ledger;
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity entity) {
        return entity.saveWithFullMetadata();
    }
}
