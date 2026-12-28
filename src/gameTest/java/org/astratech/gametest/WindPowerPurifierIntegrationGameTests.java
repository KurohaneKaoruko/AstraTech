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
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterBatchTankBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.content.windpower.WindPowerContent;
import org.astratech.content.windpower.WindTurbineBlock;
import org.astratech.content.windpower.WindTurbineBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** Proves rain-funded wind work reaches an actual FE consumer through the real generator. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WindPowerPurifierIntegrationGameTests {
    private static final BlockPos SPRING = new BlockPos(2, 2, 10);
    private static final BlockPos TANK = new BlockPos(3, 2, 10);
    private static final BlockPos TURBINE = new BlockPos(2, 2, 2);
    private static final BlockPos PURIFIER = TURBINE.east(3);

    private WindPowerPurifierIntegrationGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 900)
    public static void rainFundedWindRunsOneFiniteSpringBatchThroughTheGenerator(GameTestHelper helper) {
        helper.getLevel().setWeatherParameters(0, 1_200, true, false);
        helper.getLevel().setRainLevel(1.0F);

        MineralSpringBlockEntity spring = spring(helper);
        WaterBatchTankBlockEntity tank = tank(helper);
        helper.assertTrue(tank.pullFromSpring(spring, false)
                        && spring.remainingMillibuckets() == 63_000 && tank.storedMillibuckets() == 1_000,
                "The finite spring transfers one actual bounded water batch into its tank");
        ItemStack packet = items(helper, TANK).extractItem(1, 1, false);
        NaturalWaterBatch batch = WaterBatchPackets.require(packet);
        helper.assertTrue(WaterBatchPackets.valid(packet) && tank.storedMillibuckets() == 0,
                "The purifier receives the real provenance-bearing water packet after the tank debits it once");

        helper.setBlock(TURBINE.below(), WindPowerContent.WIND_TURBINE_BEARING.get());
        helper.setBlock(TURBINE, WindPowerContent.WIND_TURBINE.get().defaultBlockState()
                .setValue(WindTurbineBlock.FACING, Direction.EAST));
        WindTurbineBlockEntity turbine = org.astratech.gametest.TestStackData.getBlockEntity(helper, TURBINE);
        nativeMachine(helper, TURBINE.east(), NativePowerContent.NATIVE_SHAFT.get());
        NativePowerBlockEntity generator = nativeMachine(helper, TURBINE.east(2),
                NativePowerContent.MECHANICAL_GENERATOR.get());

        helper.setBlock(PURIFIER.below(), Blocks.STONE);
        helper.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        WaterPurificationBlockEntity purifier = org.astratech.gametest.TestStackData.getBlockEntity(helper, PURIFIER);
        helper.assertTrue(purifier != null && items(helper, PURIFIER)
                        .insertItem(WaterPurificationBlockEntity.INPUT, packet, false).isEmpty(),
                "The actual purifier accepts the exact spring batch before the turbine starts supplying power");
        IEnergyStorage feeder = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(PURIFIER), Direction.WEST);
        helper.assertTrue(feeder != null && !feeder.canExtract() && feeder.getEnergyStored() == 0,
                "The generator connects to the purifier's receive-only energy capability");
        BlockPos absoluteTurbine = helper.absolutePos(TURBINE);
        BlockPos rotor = absoluteTurbine.above(2);
        StringBuilder obstructions = new StringBuilder();
        for (int dy = 1; dy <= 3; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos cell = absoluteTurbine.offset(dx, dy, dz);
                    if (!helper.getLevel().getBlockState(cell).isAir()) {
                        obstructions.append(cell).append('=').append(helper.getBlockState(TURBINE.offset(dx, dy, dz))).append(';');
                    }
                }
            }
        }
        int surface = helper.getLevel().getHeight(Heightmap.Types.WORLD_SURFACE, rotor.getX(), rotor.getZ());
        helper.assertTrue(turbine.environment() == WindTurbineBlockEntity.Environment.OPEN,
                "The turbine sees real rain and clear sky above its rotor; observed " + turbine.environment()
                        + ", surface=" + surface + ", rotorY=" + rotor.getY() + ", obstructions=" + obstructions);
        helper.assertTrue(turbine.hasShaftBearing(),
                "The turbine has its dedicated bearing and aligned native shaft; shaft state "
                        + helper.getBlockState(TURBINE.east()) + ", block entity "
                        + org.astratech.gametest.TestStackData.getBlockEntity(helper, TURBINE.east()));

        long setupTick = helper.getLevel().getGameTime();
        long[] lastObserved = {Long.MIN_VALUE};
        int[] emissions = {0};
        Runnable observe = () -> {
            long outputTick = save(helper, turbine).getCompound("WindTurbine").getLong("LastOutputTick");
            if (outputTick != Long.MIN_VALUE && outputTick != lastObserved[0]) {
                emissions[0]++;
                lastObserved[0] = outputTick;
            }
        };

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(helper.getLevel().getGameTime() > setupTick,
                        "Observe only after the real wind source, generator, and electrical consumer are connected"))
                .thenExecuteFor(820, observe)
                .thenExecute(() -> {
                    observe.run();
                    MaterialLedger input = batch.inputLedger();
                    MaterialLedger output = outputs(purifier);
                    int purifierFE = purifier.energyStorage().getEnergyStored();
                    int generatorFE = generator.storedEnergy();
                    int generatorWork = generator.storedWork();
                    int accountedFE = 400 + purifierFE + generatorFE
                            + generatorWork * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
                    int emittedFE = emissions[0] * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
                    String evidence = "emissions=" + emissions[0] + ", emittedFE=" + emittedFE
                            + ", purifierFE=" + purifierFE + ", generatorFE=" + generatorFE
                            + ", generatorWork=" + generatorWork + ", accountedFE=" + accountedFE;
                    helper.assertTrue(purifier.inputMillibuckets() == 0 && purifier.progress() == 0
                                    && !purifier.itemHandler().getStackInSlot(WaterPurificationBlockEntity.DISTILLATE).isEmpty(),
                            "The real generator supplies enough wind-paid FE to finish exactly one purifier batch: " + evidence);
                    helper.assertTrue(output.totalMicrograms() == input.totalMicrograms()
                                    && output.elementalComposition().equals(input.elementalComposition()),
                            "The actual distillate and all residual products conserve the spring batch ledger");
                    helper.assertTrue(emissions[0] >= 34 && emissions[0] <= 42
                                    && accountedFE == emittedFE,
                            "The live turbine rate bounds generation and every emitted FE is consumed or recoverable: " + evidence);
                    helper.assertTrue(turbine.getBlockState().getValue(WindTurbineBlock.ROTATION) == emissions[0] % 4,
                            "Every accepted generator pulse advances the turbine's synchronized rotor state");
                    helper.succeed();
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

    private static NativePowerBlockEntity nativeMachine(GameTestHelper helper, BlockPos pos, Block block) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static MaterialLedger outputs(WaterPurificationBlockEntity purifier) {
        MaterialLedger ledger = MaterialLedger.EMPTY;
        for (int slot = WaterPurificationBlockEntity.DISTILLATE;
             slot <= WaterPurificationBlockEntity.RESIDUAL; slot++) {
            ItemStack stack = purifier.itemHandler().getStackInSlot(slot);
            if (!stack.isEmpty()) ledger = ledger.plus(ImpurityMaterials.requireContents(stack).times(stack.getCount()));
        }
        return ledger;
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity entity) {
        return entity.saveWithFullMetadata();
    }
}
