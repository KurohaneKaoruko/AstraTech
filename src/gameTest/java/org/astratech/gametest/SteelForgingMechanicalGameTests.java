package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingBlock;
import org.astratech.content.steel.SteelForgingBlockEntity;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.waterpower.WaterWheelBlockEntity;
import org.astratech.content.waterpower.WaterWheelFlow;
import org.astratech.content.windpower.WindPowerContent;
import org.astratech.content.windpower.WindTurbineBlock;
import org.astratech.content.windpower.WindTurbineBlockEntity;

/** Real placed consumers: shaft work replaces forming work, never the separately paid heating. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteelForgingMechanicalGameTests {
    private static final BlockPos SOURCE = new BlockPos(1, 2, 3);
    private static final BlockPos SHAFT = SOURCE.east();
    private static final BlockPos FURNACE = SOURCE.east(2);
    private static final int HEAT = SteelForgingBlockEntity.HEATING_FE_PER_TICK;

    private SteelForgingMechanicalGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 835)
    public static void oneHundredRealHandCranksAndPaidHeatingForgeOneExactSteelComponent(GameTestHelper helper) {
        NativePowerBlockEntity hand = nativeMachine(helper, SOURCE, NativePowerContent.HAND_DRIVE.get());
        nativeMachine(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get());
        SteelForgingBlockEntity furnace = furnace(helper, FURNACE);
        charge(helper, furnace, HEAT * SteelForgingProcess.DURATION);
        Player player = player(helper, hand);
        for (int crank = 0; crank < 100; crank++) {
            helper.runAfterDelay(1L + crank * NativePowerBlockEntity.HAND_INTERVAL,
                    () -> helper.assertTrue(hand.crank(player), "Each four-work reserve is funded by one actual player action"));
        }
        helper.runAfterDelay(815, () -> {
            assertCompleted(helper, furnace, 1, 0);
            helper.assertTrue(hand.storedWork() == 0,
                    "Exactly 400 delivered shaft work units accompany 4800 heating FE, with no residual hand reserve");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 35)
    public static void mechanicalWorkCannotHeatSteelAndColdOrBlockedFurnacesDoNotDebitTheSource(GameTestHelper helper) {
        NativePowerBlockEntity hand = nativeMachine(helper, SOURCE, NativePowerContent.HAND_DRIVE.get());
        NativePowerBlockEntity shaft = nativeMachine(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get());
        SteelForgingBlockEntity furnace = furnace(helper, FURNACE);
        helper.assertTrue(hand.crank(player(helper, hand)), "The test owns four real hand-produced work units");
        List<CompoundTag> cold = List.of(save(helper, hand), save(helper, shaft), save(helper, furnace));
        for (int preview = 0; preview < 10; preview++) {
            helper.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 0,
                    "No shaft work is accepted without the separate heating FE budget");
        }
        helper.assertTrue(cold.equals(List.of(save(helper, hand), save(helper, shaft), save(helper, furnace))),
                "Network simulation does not reserve work, power, clocks, material or motion");
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(furnace.progress() == 0 && furnace.energyStorage().getEnergyStored() == 0 && hand.storedWork() == 4,
                    "A live turning source cannot supply free furnace heat");
            charge(helper, furnace, HEAT * 4);
            CompoundTag blocked = save(helper, furnace);
            putOutput(helper, blocked, 64);
            furnace.loadCustomOnly(blocked, helper.getLevel().registryAccess());
            helper.runAfterDelay(5, () -> {
                helper.assertTrue(furnace.progress() == 0 && furnace.energyStorage().getEnergyStored() == HEAT * 4
                                && hand.storedWork() == 4,
                        "Full output holds both the real hand reserve and all heating FE");
                furnace.items().extractItem(SteelForgingBlockEntity.OUTPUT, 1, false);
                helper.runAfterDelay(7, () -> {
                    helper.assertTrue(furnace.progress() == 4 && furnace.energyStorage().getEnergyStored() == 0
                                    && hand.storedWork() == 0 && furnace.items().getStackInSlot(0).getCount() == 1
                                    && furnace.items().getStackInSlot(1).getCount() == 63,
                            "Clearing one output space accepts exactly four independently heated forming steps");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 435)
    public static void savedTickCannotReplayWorkAndMixedFeCompletionPaysOnlyTheRemainingSteps(GameTestHelper helper) {
        NativePowerBlockEntity hand = nativeMachine(helper, SOURCE, NativePowerContent.HAND_DRIVE.get());
        nativeMachine(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get());
        SteelForgingBlockEntity original = furnace(helper, FURNACE);
        charge(helper, original, HEAT * 4);
        helper.assertTrue(hand.crank(player(helper, hand)), "An actual crank buys the finite shaft reserve");
        List<CompoundTag> previews = List.of(save(helper, original), save(helper, hand));
        for (int attempt = 0; attempt < 10; attempt++) {
            helper.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 1,
                    "The real furnace requests at most one heated forming step per tick");
        }
        helper.assertTrue(previews.equals(List.of(save(helper, original), save(helper, hand))),
                "Repeated positive previews preserve both complete saved states");
        helper.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 1
                        && original.progress() == 1 && original.energyStorage().getEnergyStored() == HEAT * 3
                        && hand.storedWork() == 3,
                "One accepted step atomically spends one work unit and only twelve heating FE");
        SteelForgingBlockEntity restored = reload(helper, original);
        for (int attempt = 0; attempt < 12; attempt++) {
            original.processTick();
            restored.processTick();
            helper.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0,
                    "Reload and repeated calls in the same paid tick cannot replay the work allowance");
        }
        helper.assertTrue(restored.progress() == 1 && hand.storedWork() == 3
                        && restored.energyStorage().getEnergyStored() == HEAT * 3,
                "Only the installed saved furnace owns its exact paid progress");
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(restored.progress() == 4 && hand.storedWork() == 0
                            && restored.energyStorage().getEnergyStored() == 0,
                    "The remaining three real shaft units advance on three distinct later ticks");
            helper.setBlock(SHAFT, Blocks.AIR);
            charge(helper, restored, (SteelForgingProcess.DURATION - 4) * SteelForgingProcess.FE_PER_TICK);
            helper.runAfterDelay(405, () -> {
                assertCompleted(helper, restored, 1, 0);
                helper.assertTrue(original.energyStorage().receiveEnergy(512, false) == 0
                                && original.items().getStackInSlot(0).isEmpty(),
                        "A stale pre-reload furnace reference cannot regain the live paid batch");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 45)
    public static void aPaidMechanicalBatchCommitsAfterDriveRemovalWithoutAnyAdditionalFeOrWork(GameTestHelper helper) {
        NativePowerBlockEntity hand = nativeMachine(helper, SOURCE, NativePowerContent.HAND_DRIVE.get());
        nativeMachine(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get());
        SteelForgingBlockEntity furnace = furnace(helper, FURNACE);
        charge(helper, furnace, HEAT);
        helper.assertTrue(hand.crank(player(helper, hand)), "A real source funds the final mechanical work step");
        // Reuse a canonical saved batch fingerprint, then represent 399 already-paid steps.
        helper.assertTrue(NativePowerNetwork.offer(hand, 1, false).accepted() == 1, "The canonical first paid step establishes the saved recipe");
        CompoundTag saved = save(helper, furnace);
        saved.getCompound(SteelForgingBlockEntity.STATE_KEY).getCompound("Batch").putInt("Progress", 399);
        furnace.loadCustomOnly(saved, helper.getLevel().registryAccess());
        charge(helper, furnace, HEAT);
        helper.runAfterDelay(1, () -> {
            // The normal world tick may already have accepted the last work step.
            NativePowerNetwork.offer(hand, 1, false);
            helper.assertTrue(furnace.progress() == 400 && furnace.energyStorage().getEnergyStored() == 0
                            && hand.storedWork() == 2,
                    "Only the final unpaid step consumes one work unit and its twelve heating FE");
            CompoundTag paid = save(helper, furnace);
            putOutput(helper, paid, 64);
            furnace.loadCustomOnly(paid, helper.getLevel().registryAccess());
            helper.setBlock(SHAFT, Blocks.AIR);
            helper.runAfterDelay(5, () -> {
                helper.assertTrue(furnace.progress() == 400 && furnace.energyStorage().getEnergyStored() == 0
                                && hand.storedWork() == 2,
                        "A loaded paid batch holds all work through output backpressure after drive removal");
                furnace.items().extractItem(1, 1, false);
                helper.runAfterDelay(3, () -> { assertCompleted(helper, furnace, 64, 0); helper.succeed(); });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 435)
    public static void looseAndReversedShaftsLeaveTheOriginalFullyElectricPathAvailable(GameTestHelper helper) {
        nativeMachine(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get());
        SteelForgingBlockEntity furnace = furnace(helper, FURNACE);
        helper.assertTrue(!furnace.hasMechanicalDrive(), "A loose shaft without any actual source does not select mechanical mode");
        NativePowerBlockEntity hand = nativeMachine(helper, SOURCE, NativePowerContent.HAND_DRIVE.get());
        helper.assertTrue(furnace.hasMechanicalDrive(), "A real aligned source selects mechanical forming even before a crank");
        helper.setBlock(SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.WEST));
        helper.assertTrue(!furnace.hasMechanicalDrive(), "A reversed real shaft cannot claim the electric furnace input");
        helper.assertTrue(hand.crank(player(helper, hand)), "The wrongly connected source has real work that must be retained");
        charge(helper, furnace, SteelForgingProcess.BATCH_FE);
        helper.runAfterDelay(410, () -> {
            assertCompleted(helper, furnace, 1, 0);
            helper.assertTrue(hand.storedWork() == 4, "A wrong-direction source cannot pay or lose any furnace work");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 550)
    public static void aRealWaterfallWheelFormsSteelThroughBronzeShaftWhileFePaysAllHeating(GameTestHelper helper) {
        BlockPos hub = new BlockPos(5, 4, 6);
        WaterWheelBlockEntity wheel = WaterWheelGameTests.hydraulicFixture(helper, hub, Direction.EAST);
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(wheel.flowStatus() == WaterWheelFlow.Status.READY,
                    "The source observes a stabilized real vanilla waterfall");
            nativeMachine(helper, hub.east(), NativePowerContent.BRONZE_NATIVE_SHAFT.get());
            SteelForgingBlockEntity furnace = furnace(helper, hub.east(2));
            charge(helper, furnace, SteelForgingProcess.BATCH_FE);
            helper.runAfterDelay(72, () -> {
                helper.setBlock(hub.east(), Blocks.AIR);
                int waterSteps = furnace.progress();
                helper.assertTrue(waterSteps >= 15 && waterSteps <= 19
                                && furnace.energyStorage().getEnergyStored() == SteelForgingProcess.BATCH_FE - waterSteps * HEAT,
                        "The wheel advances only at its real one-work-per-four-tick rate and never supplies free heat");
                helper.runAfterDelay(405, () -> {
                    assertCompleted(helper, furnace, 1, waterSteps * SteelForgingBlockEntity.ELECTRIC_FORMING_FE_PER_TICK);
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 475)
    public static void aRealWindBearingFormsSteelAtItsLivePulseRateAndPersistsPaidWork(GameTestHelper helper) {
        helper.getLevel().setWeatherParameters(0, 1200, true, false);
        helper.getLevel().setRainLevel(1.0F);
        helper.setBlock(SOURCE.below(), WindPowerContent.WIND_TURBINE_BEARING.get());
        helper.setBlock(SOURCE, WindPowerContent.WIND_TURBINE.get().defaultBlockState()
                .setValue(WindTurbineBlock.FACING, Direction.EAST));
        WindTurbineBlockEntity turbine = org.astratech.gametest.TestStackData.getBlockEntity(helper, SOURCE);
        nativeMachine(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get());
        SteelForgingBlockEntity original = furnace(helper, FURNACE);
        charge(helper, original, SteelForgingProcess.BATCH_FE);
        helper.assertTrue(turbine.availableWork() == 1, "A rain-exposed rotor and actual bearing fund one real wind pulse");
        helper.assertTrue(NativePowerNetwork.offer(turbine, 1, false).accepted() == 1,
                "The native network delivers the first wind pulse to the actual furnace consumer");
        SteelForgingBlockEntity restored = reload(helper, original);
        helper.assertTrue(restored.progress() == 1 && restored.energyStorage().getEnergyStored() == SteelForgingProcess.BATCH_FE - HEAT
                        && NativePowerNetwork.offer(turbine, 1, false).accepted() == 0,
                "Reload preserves both the paid heated forming step and the source's consumed pulse budget");
        helper.runAfterDelay(45, () -> {
            helper.setBlock(SHAFT, Blocks.AIR);
            int windSteps = restored.progress();
            helper.assertTrue(windSteps >= 1 && windSteps <= 3
                            && restored.energyStorage().getEnergyStored() == SteelForgingProcess.BATCH_FE - windSteps * HEAT,
                    "Live weather and twenty-tick pulse limits bound all wind-funded forming steps");
            helper.runAfterDelay(405, () -> {
                assertCompleted(helper, restored, 1, windSteps * SteelForgingBlockEntity.ELECTRIC_FORMING_FE_PER_TICK);
                helper.succeed();
            });
        });
    }

    private static NativePowerBlockEntity nativeMachine(GameTestHelper helper, BlockPos pos, Block block) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static SteelForgingBlockEntity furnace(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, SteelForgingContent.FURNACE.get().defaultBlockState().setValue(SteelForgingBlock.FACING, Direction.EAST));
        SteelForgingBlockEntity furnace = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        helper.assertTrue(furnace.items().insertItem(0, new ItemStack(SteelContent.STEEL_INGOT.get()), false).isEmpty(),
                "The actual forging input receives one canonical calibrated steel ingot");
        return furnace;
    }

    private static Player player(GameTestHelper helper, BlockEntity source) {
        Player player = helper.makeMockPlayer();
        player.setPos(source.getBlockPos().getX() + 0.5, source.getBlockPos().getY() + 0.5, source.getBlockPos().getZ() + 0.5);
        return player;
    }

    private static void charge(GameTestHelper helper, SteelForgingBlockEntity furnace, int amount) {
        for (int remaining = amount; remaining > 0;) {
            int accepted = furnace.energyStorage().receiveEnergy(remaining, false);
            helper.assertTrue(accepted > 0, "Every requested heating/electric work FE unit enters through the real bounded capability");
            remaining -= accepted;
        }
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity machine) {
        return machine.saveWithFullMetadata();
    }

    private static SteelForgingBlockEntity reload(GameTestHelper helper, SteelForgingBlockEntity original) {
        BlockEntity restored = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), save(helper, original));
        helper.assertTrue(restored instanceof SteelForgingBlockEntity, "The real registered furnace type deserializes");
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        return (SteelForgingBlockEntity) restored;
    }

    private static void putOutput(GameTestHelper helper, CompoundTag saved, int count) {
        CompoundTag output = (CompoundTag) new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get(), count)
                .save(new CompoundTag());
        output.putInt("Slot", 1);
        saved.getCompound(SteelForgingBlockEntity.STATE_KEY).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(output);
    }

    private static void assertCompleted(GameTestHelper helper, SteelForgingBlockEntity furnace, int count, int remainingFe) {
        ItemStack product = furnace.items().getStackInSlot(1);
        helper.assertTrue(furnace.progress() == 0 && furnace.items().getStackInSlot(0).isEmpty()
                        && product.getCount() == count && furnace.energyStorage().getEnergyStored() == remainingFe
                        && SteelForgingProcess.isProduct(product)
                        && MaterialStackPacking.readCanonicalStack(product).equals(SteelForgingProcess.unitLedger().times(count)),
                "One atomic completion preserves every original steel lot and exact microgram while accounting for all paid work");
    }
}
