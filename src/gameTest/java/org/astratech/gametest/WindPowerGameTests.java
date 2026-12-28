package org.astratech.gametest;

import java.util.List;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.windpower.WindPowerContent;
import org.astratech.content.windpower.WindTurbineBlock;
import org.astratech.content.windpower.WindTurbineBlockEntity;
import org.astratech.material.MassShapedRecipe;
import org.astratech.material.MassShapelessRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Live source/network checks for the low-rate weather and clearance limited turbine. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WindPowerGameTests {
    private static final BlockPos TURBINE_POS = new BlockPos(2, 2, 2);
    private static final Direction OUTPUT = Direction.EAST;
    private WindPowerGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void openRainExposedTurbineMovesOneWorkThroughRealShaftAndGenerator(GameTestHelper helper) {
        rainy(helper);
        Fixture fixture = fixture(helper, true);
        helper.assertTrue(fixture.turbine().environment() == WindTurbineBlockEntity.Environment.OPEN
                        && fixture.turbine().availableWork() == WindTurbineBlockEntity.WORK_PER_PULSE,
                "An actually rainy, sky-exposed rotor with a real bearing creates one funded work pulse");
        fixture.turbine().commitWorkOutput(-1);
        fixture.turbine().commitWorkOutput(Integer.MAX_VALUE);
        helper.assertTrue(fixture.turbine().availableWork() == 1,
                "Invalid negative and oversized commit amounts cannot corrupt or multiply the funded pulse");
        var preview = NativePowerNetwork.offer(fixture.turbine(), 1, true);
        helper.assertTrue(preview.accepted() == 1 && fixture.generator().storedWork() == 0,
                "The native network preview sees the real live work without reserving it");
        var result = NativePowerNetwork.offer(fixture.turbine(), 1, false);
        helper.assertTrue(result.accepted() == 1 && result.status() == NativePowerNetwork.Status.READY
                        && fixture.generator().storedWork() == 1,
                "One funded work unit reaches the actual generator only through the calibrated native shaft");
        var exhausted = NativePowerNetwork.offer(fixture.turbine(), Integer.MAX_VALUE, false);
        helper.assertTrue(exhausted.accepted() == 0 && fixture.turbine().availableWork() == 0,
                "Repeated requests cannot exceed the one-work-per-twenty-tick turbine budget");
        NativePowerBlockEntity.serverTick(helper.getLevel(), fixture.generator().getBlockPos(),
                fixture.generator().getBlockState(), fixture.generator());
        helper.assertTrue(fixture.buffer().storedEnergy() == NativePowerBlockEntity.GENERATOR_FE_PER_WORK,
                "The receiving generator converts accepted mechanical work through its ordinary FE output");
        helper.runAfterDelay(WindTurbineBlockEntity.PULSE_INTERVAL_TICKS + 1, () -> {
            helper.assertTrue(fixture.buffer().storedEnergy() == 2 * NativePowerBlockEntity.GENERATOR_FE_PER_WORK
                            && fixture.generator().storedWork() == 0,
                    "The next pulse arrives only after the full twenty-tick rate limit and converts exactly once");
            helper.setBlock(TURBINE_POS.relative(OUTPUT), Blocks.AIR);
        });
        helper.runAfterDelay(2L * WindTurbineBlockEntity.PULSE_INTERVAL_TICKS + 2, () -> {
            helper.assertTrue(!fixture.turbine().hasShaftBearing() && fixture.turbine().availableWork() == 0
                            && fixture.buffer().storedEnergy() == 2 * NativePowerBlockEntity.GENERATOR_FE_PER_WORK
                            && fixture.generator().storedWork() == 0,
                    "Breaking the actual shaft bearing prevents later work pulses and leaves the downstream energy unchanged");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void calmWeatherBlockedRotorAndMissingBearingAllStopTheSource(GameTestHelper helper) {
        rainy(helper);
        Fixture fixture = fixture(helper, false);
        helper.assertTrue(fixture.turbine().environment() == WindTurbineBlockEntity.Environment.OPEN
                        && fixture.turbine().availableWork() == 0,
                "A turbine directly connected to a generator has no free bearing or work output");
        helper.setBlock(TURBINE_POS.relative(OUTPUT), NativePowerContent.NATIVE_SHAFT.get()
                .defaultBlockState().setValue(NativePowerBlock.FACING, OUTPUT));
        helper.assertTrue(fixture.turbine().availableWork() == 1,
                "Installing the actual aligned native shaft satisfies the bearing condition");
        helper.setBlock(TURBINE_POS.relative(OUTPUT), NativePowerContent.NATIVE_SHAFT.get()
                .defaultBlockState().setValue(NativePowerBlock.FACING, OUTPUT.getOpposite()));
        helper.assertTrue(!fixture.turbine().hasShaftBearing() && fixture.turbine().availableWork() == 0,
                "A real shaft pointing back toward the turbine does not satisfy its output bearing");
        helper.setBlock(TURBINE_POS.relative(OUTPUT), NativePowerContent.NATIVE_SHAFT.get()
                .defaultBlockState().setValue(NativePowerBlock.FACING, OUTPUT));
        helper.setBlock(TURBINE_POS.below(), Blocks.AIR);
        helper.assertTrue(!fixture.turbine().hasShaftBearing() && fixture.turbine().availableWork() == 0,
                "Removing the real calibrated turbine bearing stops the source even with an aligned shaft");
        helper.setBlock(TURBINE_POS.below(), WindPowerContent.WIND_TURBINE_BEARING.get());
        BlockPos rotorObstruction = TURBINE_POS.above(2).south();
        helper.setBlock(rotorObstruction, Blocks.STONE);
        helper.assertTrue(fixture.turbine().environment() == WindTurbineBlockEntity.Environment.BLOCKED
                        && fixture.turbine().availableWork() == 0,
                "A solid object in the swept rotor volume stops work before any network offer");
        helper.setBlock(rotorObstruction, Blocks.AIR);
        helper.getLevel().setWeatherParameters(1200, 0, false, false);
        helper.getLevel().setRainLevel(0.0F);
        helper.assertTrue(fixture.turbine().environment() == WindTurbineBlockEntity.Environment.CALM
                        && fixture.turbine().availableWork() == 0,
                "The turbine stops when the real world weather returns to calm");
        helper.getLevel().setWeatherParameters(0, 1200, true, false);
        helper.getLevel().setRainLevel(1.0F);
        BlockPos roofPos = TURBINE_POS.above(4);
        BlockPos rotor = fixture.turbine().getBlockPos().above(2);
        for (Block roof : List.of(Blocks.STONE, Blocks.GLASS)) {
            helper.setBlock(roofPos, roof);
            helper.assertBlockPresent(roof, roofPos);
            helper.assertTrue(helper.getLevel().getHeight(Heightmap.Types.WORLD_SURFACE,
                            rotor.getX(), rotor.getZ()) > rotor.getY(),
                    "The real roof immediately occupies the rotor centre's sky column");
            helper.assertTrue(fixture.turbine().environment() == WindTurbineBlockEntity.Environment.BLOCKED
                            && fixture.turbine().availableWork() == 0,
                    "A solid or transparent roof stops output immediately without waiting for propagated sky light");
            helper.setBlock(roofPos, Blocks.AIR);
            helper.assertTrue(fixture.turbine().environment() == WindTurbineBlockEntity.Environment.OPEN
                            && fixture.turbine().availableWork() == 1,
                    "Removing the actual roof restores the same unspent pulse immediately");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void emptyHandInteractionExplainsTurbineBlockersWithoutSpendingWork(GameTestHelper helper) {
        helper.getLevel().setWeatherParameters(1200, 0, false, false);
        helper.getLevel().setRainLevel(0.0F);
        helper.setBlock(TURBINE_POS, WindPowerContent.WIND_TURBINE.get().defaultBlockState()
                .setValue(WindTurbineBlock.FACING, OUTPUT));
        WindTurbineBlockEntity turbine = org.astratech.gametest.TestStackData.getBlockEntity(helper, TURBINE_POS);
        BlockPos shaftPos = TURBINE_POS.relative(OUTPUT);
        BlockPos generatorPos = shaftPos.relative(OUTPUT);
        Player player = helper.makeMockPlayer();
        BlockHitResult hit = new BlockHitResult(TURBINE_POS.getCenter(), Direction.UP, TURBINE_POS, false);

        helper.assertTrue(diagnosisKey(turbine).equals("message.astratech.wind_turbine.bearing"),
                "The empty turbine reports its missing calibrated bearing first");
        helper.setBlock(TURBINE_POS.below(), WindPowerContent.WIND_TURBINE_BEARING.get());
        helper.assertTrue(diagnosisKey(turbine).equals("message.astratech.wind_turbine.shaft"),
                "A fitted bearing reports the missing output shaft");
        helper.setBlock(shaftPos, NativePowerContent.NATIVE_SHAFT.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, OUTPUT.getOpposite()));
        helper.assertTrue(diagnosisKey(turbine).equals("message.astratech.wind_turbine.align"),
                "A reversed shaft reports its alignment requirement");
        helper.setBlock(shaftPos, NativePowerContent.NATIVE_SHAFT.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, OUTPUT));
        helper.setBlock(generatorPos, NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, OUTPUT));
        BlockPos bufferPos = generatorPos.relative(OUTPUT);
        helper.setBlock(bufferPos, NativePowerContent.POWER_BUFFER.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, OUTPUT));
        NativePowerBlockEntity generator = org.astratech.gametest.TestStackData.getBlockEntity(helper, generatorPos);
        helper.assertTrue(diagnosisKey(turbine).equals("message.astratech.wind_turbine.rain"),
                "A complete drive line reports the actual weather requirement");

        rainy(helper);
        helper.assertTrue(diagnosisKey(turbine).equals("message.astratech.wind_turbine.ready"),
                "A live simulated network walk reports readiness only when the generator can accept work");
        helper.assertTrue(turbine.getBlockState().use(helper.getLevel(), player,
                        InteractionHand.MAIN_HAND, hit).consumesAction()
                        && turbine.availableWork() == WindTurbineBlockEntity.WORK_PER_PULSE
                        && generator.storedWork() == 0
                        && turbine.getBlockState().getValue(WindTurbineBlock.ROTATION) == 0,
                "The actual empty-hand check does not debit work, fill the generator or animate the rotor");

        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE));
        helper.assertTrue(turbine.getBlockState().use(helper.getLevel(), player,
                        InteractionHand.MAIN_HAND, hit) == InteractionResult.PASS,
                "Holding an item leaves ordinary block placement available");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void refusedTransfersAndRepeatedTicksCannotSpendOrDuplicateThePulse(GameTestHelper helper) {
        rainy(helper);
        Fixture fixture = fixture(helper, true);
        BlockPos bufferPos = TURBINE_POS.relative(OUTPUT, 3);
        helper.setBlock(bufferPos, Blocks.AIR);
        int rotation = fixture.turbine().getBlockState().getValue(WindTurbineBlock.ROTATION);
        CompoundTag beforeRefusal = save(helper, fixture.turbine()).getCompound("WindTurbine");
        for (int attempt = 0; attempt < 8; attempt++) {
            helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), Integer.MAX_VALUE, attempt % 2 == 0)
                            .accepted() == 0 && fixture.turbine().availableWork() == 1,
                    "A real generator without downstream demand cannot spend the source pulse");
        }
        helper.assertTrue(save(helper, fixture.turbine()).getCompound("WindTurbine").equals(beforeRefusal)
                        && fixture.turbine().getBlockState().getValue(WindTurbineBlock.ROTATION) == rotation,
                "Refused previews and transfers leave the persisted pulse clocks and rotor motion unchanged");
        helper.setBlock(bufferPos, NativePowerContent.POWER_BUFFER.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, OUTPUT.getOpposite()));
        helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), 1, false).accepted() == 0
                        && fixture.turbine().availableWork() == 1,
                "A buffer facing its output into the generator cannot create demand or consume the pulse");
        helper.setBlock(bufferPos, NativePowerContent.POWER_BUFFER.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, OUTPUT));
        for (int attempt = 0; attempt < 8; attempt++) {
            helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), 1, true).accepted() == 1
                            && fixture.turbine().availableWork() == 1 && fixture.generator().storedWork() == 0,
                    "Repeated previews of a live receiving buffer reserve no work");
        }
        helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), Integer.MAX_VALUE, false).accepted() == 1,
                "Restoring demand permits exactly one current pulse rather than accumulated refused attempts");
        for (int attempt = 0; attempt < 8; attempt++) {
            WindTurbineBlockEntity.serverTick(helper.getLevel(), fixture.turbine().getBlockPos(),
                    fixture.turbine().getBlockState(), fixture.turbine());
            helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), 1, false).accepted() == 0,
                    "Duplicate source ticks and network calls share the spent cooldown");
        }
        helper.assertTrue(fixture.generator().storedWork() == 1
                        && fixture.turbine().getBlockState().getValue(WindTurbineBlock.ROTATION) == (rotation + 1) % 4,
                "Only the accepted pulse reaches the generator and moves the turbine once");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void downstreamEnergyCallbackCannotReenterTheSameSource(GameTestHelper helper) {
        rainy(helper);
        Fixture fixture = fixture(helper, true);
        BlockPos sinkPos = fixture.buffer().getBlockPos();
        List<NativePowerNetwork.Result> nested = new ArrayList<>();
        List<Integer> nestedReceives = new ArrayList<>();
        boolean[] insideCallback = {false};
        boolean[] changeWeather = {false};
        IEnergyStorage sink = new IEnergyStorage() {
            @Override
            public int receiveEnergy(int maximum, boolean simulate) {
                if (!insideCallback[0]) {
                    insideCallback[0] = true;
                    try {
                        nested.add(NativePowerNetwork.offer(fixture.turbine(), 1, false));
                        nestedReceives.add(fixture.generator().receiveWork(1, OUTPUT.getOpposite(), false));
                        if (changeWeather[0]) {
                            helper.getLevel().setWeatherParameters(1200, 0, false, false);
                            helper.getLevel().setRainLevel(0.0F);
                        }
                    } finally {
                        insideCallback[0] = false;
                    }
                }
                return Math.min(Math.max(0, maximum), 1024);
            }

            @Override public int extractEnergy(int maximum, boolean simulate) { return 0; }
            @Override public int getEnergyStored() { return 0; }
            @Override public int getMaxEnergyStored() { return 1024; }
            @Override public boolean canExtract() { return false; }
            @Override public boolean canReceive() { return true; }
        };
        TestStackData.setEnergyCapability(helper.getLevel(), sinkPos, sink);
        try {
            helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), 1, true).accepted() == 1
                            && !nested.isEmpty() && nested.stream().allMatch(result -> result.accepted() == 0)
                            && !nestedReceives.isEmpty() && nestedReceives.stream().allMatch(accepted -> accepted == 0)
                            && fixture.generator().storedWork() == 0 && fixture.turbine().availableWork() == 1,
                    "A real FE preview callback cannot commit a nested source offer or direct generator receive");
            nested.clear();
            nestedReceives.clear();
            changeWeather[0] = true;
            helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), 1, false).accepted() == 1
                            && !nested.isEmpty() && nested.stream().allMatch(result -> result.accepted() == 0)
                            && !nestedReceives.isEmpty() && nestedReceives.stream().allMatch(accepted -> accepted == 0)
                            && fixture.generator().storedWork() == 1 && fixture.turbine().availableWork() == 0,
                    "A real FE execution callback cannot duplicate work through the source or direct receiver reentry");
            rainy(helper);
            helper.assertTrue(fixture.turbine().availableWork() == 0
                            && NativePowerNetwork.offer(fixture.turbine(), 1, false).accepted() == 0
                            && fixture.generator().storedWork() == 1,
                    "A callback changing the weather cannot cancel the accepted pulse's cooldown or replay it after rain returns");
        } finally {
            helper.getLevel().setBlock(sinkPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void realRemovalAndReplacementInvalidateRetainedSourceReferences(GameTestHelper helper) {
        rainy(helper);
        Fixture fixture = fixture(helper, true);
        WindTurbineBlockEntity retained = fixture.turbine();
        helper.setBlock(TURBINE_POS, Blocks.AIR);
        retained.clearRemoved();
        retained.commitWorkOutput(1);
        helper.assertTrue(!retained.operational() && retained.availableWork() == 0
                        && NativePowerNetwork.offer(retained, 1, false).accepted() == 0
                        && fixture.generator().storedWork() == 0,
                "Breaking the real block disposes retained source references even if removed flags are reset");
        helper.setBlock(TURBINE_POS, WindPowerContent.WIND_TURBINE.get().defaultBlockState()
                .setValue(WindTurbineBlock.FACING, OUTPUT));
        WindTurbineBlockEntity replacement = org.astratech.gametest.TestStackData.getBlockEntity(helper, TURBINE_POS);
        helper.assertTrue(replacement != retained && replacement.operational()
                        && NativePowerNetwork.offer(retained, 1, false).accepted() == 0
                        && fixture.generator().storedWork() == 0,
                "A newly placed turbine does not revive the disposed previous source at its position");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void replacementAndPreEmissionNbtReplayShareThePositionCooldown(GameTestHelper helper) {
        rainy(helper);
        Fixture fixture = fixture(helper, true);
        CompoundTag beforeEmission = save(helper, fixture.turbine());
        helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), 1, false).accepted() == 1
                        && fixture.generator().storedWork() == 1,
                "One real emission pays the twenty-tick world-position output budget");
        helper.setBlock(TURBINE_POS, Blocks.AIR);
        helper.setBlock(TURBINE_POS, WindPowerContent.WIND_TURBINE.get().defaultBlockState()
                .setValue(WindTurbineBlock.FACING, OUTPUT));
        WindTurbineBlockEntity replacement = org.astratech.gametest.TestStackData.getBlockEntity(helper, TURBINE_POS);
        helper.assertTrue(replacement.operational() && replacement.availableWork() == 0
                        && NativePowerNetwork.offer(replacement, 1, false).accepted() == 0,
                "A genuine same-position break and placement cannot refresh the already-paid pulse");
        for (int replay = 0; replay < 8; replay++) {
            replacement = restore(helper, replacement, beforeEmission);
            helper.assertTrue(replacement.operational() && replacement.availableWork() == 0
                            && NativePowerNetwork.offer(replacement, 1, false).accepted() == 0
                            && fixture.generator().storedWork() == 1,
                    "Repeated genuine loads of pre-emission NBT cannot replay the position's committed pulse");
        }
        WindTurbineBlockEntity replayed = replacement;
        helper.setBlock(TURBINE_POS.relative(OUTPUT), Blocks.AIR);
        helper.runAfterDelay(WindTurbineBlockEntity.PULSE_INTERVAL_TICKS - 1, () -> {
            helper.setBlock(TURBINE_POS.relative(OUTPUT), NativePowerContent.NATIVE_SHAFT.get()
                    .defaultBlockState().setValue(NativePowerBlock.FACING, OUTPUT));
            helper.assertTrue(replayed.availableWork() == 0
                            && NativePowerNetwork.offer(replayed, 1, false).accepted() == 0,
                    "A replacement remains blocked through tick nineteen rather than merely the original emission tick");
            helper.setBlock(TURBINE_POS.relative(OUTPUT), Blocks.AIR);
        });
        helper.runAfterDelay(WindTurbineBlockEntity.PULSE_INTERVAL_TICKS, () -> {
            helper.setBlock(TURBINE_POS.relative(OUTPUT), NativePowerContent.NATIVE_SHAFT.get()
                    .defaultBlockState().setValue(NativePowerBlock.FACING, OUTPUT));
            helper.assertTrue(replayed.availableWork() == 1
                            && NativePowerNetwork.offer(replayed, Integer.MAX_VALUE, false).accepted() == 1,
                    "Exactly one current pulse becomes available after the full twenty-tick position window");
            int totalFE = fixture.buffer().storedEnergy() + fixture.generator().storedEnergy()
                    + fixture.generator().storedWork() * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
            helper.assertTrue(totalFE == 2 * NativePowerBlockEntity.GENERATOR_FE_PER_WORK
                            && NativePowerNetwork.offer(replayed, 1, false).accepted() == 0,
                    "All replacement and NBT attempts yield only two paid pulses across the two legitimate windows");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void rotorMustFitInsideTheWorldBuildHeight(GameTestHelper helper) {
        rainy(helper);
        var level = helper.getLevel();
        BlockPos testPos = helper.absolutePos(TURBINE_POS);
        BlockPos pos = new BlockPos(testPos.getX(), level.getMaxBuildHeight() - 1, testPos.getZ());
        level.setBlock(pos.below(), WindPowerContent.WIND_TURBINE_BEARING.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(pos, WindPowerContent.WIND_TURBINE.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        try {
            WindTurbineBlockEntity turbine = (WindTurbineBlockEntity) level.getBlockEntity(pos);
            helper.assertTrue(turbine.environment() == WindTurbineBlockEntity.Environment.BLOCKED
                            && turbine.availableWork() == 0,
                    "Air returned beyond world build height is not usable physical rotor clearance");
        } finally {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void savedPulseCannotBeDuplicatedAndMalformedFutureDataFailsClosed(GameTestHelper helper) {
        rainy(helper);
        Fixture fixture = fixture(helper, true);
        helper.assertTrue(NativePowerNetwork.offer(fixture.turbine(), 1, false).accepted() == 1,
                "The initial real network transfer consumes the turbine pulse");
        CompoundTag afterTransfer = save(helper, fixture.turbine());
        WindTurbineBlockEntity restored = restore(helper, fixture.turbine(), afterTransfer);
        fixture.turbine().clearRemoved();
        helper.assertTrue(!fixture.turbine().operational()
                        && NativePowerNetwork.offer(fixture.turbine(), 1, false).accepted() == 0,
                "A retained pre-load reference cannot produce after a same-position block entity replacement");
        helper.assertTrue(restored.operational() && restored.availableWork() == 0
                        && NativePowerNetwork.offer(restored, 1, false).accepted() == 0
                        && fixture.generator().storedWork() == 1,
                "A genuine save/load preserves the spent pulse and cannot duplicate accepted generator work");

        CompoundTag future = afterTransfer.copy();
        long futureTick = helper.getLevel().getGameTime() + 100;
        future.getCompound("WindTurbine").putLong("LastOutputTick", futureTick);
        future.getCompound("WindTurbine").putLong("LastServerTick", futureTick);
        WindTurbineBlockEntity invalid = restore(helper, restored, future);
        helper.assertTrue(invalid.hasInvalidSavedData() && !invalid.operational()
                        && invalid.availableWork() == 0
                        && NativePowerNetwork.offer(invalid, 1, false).status() == NativePowerNetwork.Status.INVALID_DATA,
                "Future-dated serialized clocks quarantine the complete source and fail closed in the real network");
        CompoundTag quarantined = save(helper, invalid);
        helper.assertTrue(quarantined.getCompound("WindTurbineQuarantine").equals(future),
                "The original future-dated payload is preserved without normalization");

        CompoundTag unknownVersion = afterTransfer.copy();
        unknownVersion.getCompound("WindTurbine").putInt("Version", 999);
        unknownVersion.getCompound("WindTurbine").putString("FutureField", "preserve exactly");
        WindTurbineBlockEntity unknown = restore(helper, invalid, unknownVersion);
        helper.assertTrue(unknown.hasInvalidSavedData() && !unknown.operational()
                        && save(helper, unknown).getCompound("WindTurbineQuarantine").equals(unknownVersion),
                "Unknown versions and extra payload remain quarantined and cannot energize a route");

        List<CompoundTag> malformed = new ArrayList<>();
        CompoundTag wrongType = afterTransfer.copy();
        wrongType.getCompound("WindTurbine").putInt("LastOutputTick", 0);
        malformed.add(wrongType);
        CompoundTag negative = afterTransfer.copy();
        negative.getCompound("WindTurbine").putLong("LastOutputTick", -1);
        malformed.add(negative);
        CompoundTag missing = afterTransfer.copy();
        missing.getCompound("WindTurbine").remove("LastServerTick");
        malformed.add(missing);
        CompoundTag direction = afterTransfer.copy();
        direction.getCompound("WindTurbine").putString("Facing", "west");
        malformed.add(direction);
        WindTurbineBlockEntity current = unknown;
        for (CompoundTag raw : malformed) {
            current = restore(helper, current, raw);
            helper.assertTrue(current.hasInvalidSavedData() && !current.operational() && current.availableWork() == 0
                            && save(helper, current).getCompound("WindTurbineQuarantine").equals(raw),
                    "Wrong NBT types, invalid clocks, missing fields and mismatched direction fail closed while preserving raw input");
            current = restore(helper, current, save(helper, current));
            helper.assertTrue(current.hasInvalidSavedData()
                            && save(helper, current).getCompound("WindTurbineQuarantine").equals(raw),
                    "A second save/load keeps the same original bad payload without nesting or auto-repair");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void unloadedRotorCellStopsWithoutLoadingItsChunk(GameTestHelper helper) {
        rainy(helper);
        BlockPos template = helper.absolutePos(TURBINE_POS);
        BlockPos sourcePos = new BlockPos(1_200_015, template.getY(), 1_200_008);
        BlockPos unloadedCell = sourcePos.east();
        var level = helper.getLevel();
        level.getChunkAt(sourcePos);
        level.setBlock(sourcePos, WindPowerContent.WIND_TURBINE.get().defaultBlockState()
                .setValue(WindTurbineBlock.FACING, OUTPUT), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        try {
            helper.assertTrue(level.hasChunkAt(sourcePos) && !level.hasChunkAt(unloadedCell),
                    "The isolated turbine is loaded while its neighboring rotor cell remains unloaded");
            WindTurbineBlockEntity turbine = (WindTurbineBlockEntity) level.getBlockEntity(sourcePos);
            int loadedChunks = level.getChunkSource().getLoadedChunksCount();
            for (int attempt = 0; attempt < 8; attempt++) {
                helper.assertTrue(turbine.environment() == WindTurbineBlockEntity.Environment.UNLOADED
                                && NativePowerNetwork.offer(turbine, 1, attempt % 2 == 0).accepted() == 0,
                        "Preview and execution stop at the first missing swept-volume chunk");
            }
            helper.assertTrue(!level.hasChunkAt(unloadedCell)
                            && level.getChunkSource().getLoadedChunksCount() == loadedChunks,
                    "Repeated source checks create no neighbor chunk, ticket or forced load");
        } finally {
            level.setBlock(sourcePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedAssemblyConsumesOnlyTheAlreadyCalibratedBom(GameTestHelper helper) {
        assertAssembly(helper, "wind_turbine", "IRIPRPI I");
        assertAssembly(helper, "wind_turbine_bearing", "IPIPRPIPI");
        if (!org.astratech.content.documentation.GuideBooks.hasPatchouli()) {
            helper.assertTrue(helper.getLevel().getRecipeManager().byKey(id("wind_power_notes")).isEmpty(),
                    "The Patchouli-only wind booklet recipe must be absent when Patchouli is not installed");
            helper.succeed();
            return;
        }
        var notes = helper.getLevel().getRecipeManager().byKey(id("wind_power_notes")).orElseThrow();
        List<ItemStack> inputs = List.of(new ItemStack(Items.PAPER), new ItemStack(Items.PAPER),
                new ItemStack(Items.PAPER), new ItemStack(Items.CLAY_BALL));
        CraftingInput input = CraftingInput.of(2, 2, inputs);
        helper.assertTrue(notes instanceof MassShapelessRecipe,
                "The independent booklet uses the audited shapeless recipe serializer");
        MassShapelessRecipe bookletRecipe = (MassShapelessRecipe) notes;
        helper.assertTrue(bookletRecipe.matches(input, helper.getLevel()),
                "The independent wind booklet uses its own three-paper and clay recipe");
        ItemStack booklet = bookletRecipe.assemble(input, helper.getLevel().registryAccess());
        MaterialComposition sum = MaterialComposition.ZERO;
        for (ItemStack stack : inputs) sum = sum.plus(MaterialProfiles.require(stack));
        var pages = TestStackData.writtenBookPages(booklet);
        helper.assertTrue(org.astratech.content.documentation.GuideBooks.isCurrentReader(booklet) && booklet.getCount() == 1
                        && MaterialProfiles.require(booklet).equals(sum) && pages.size() == 10,
                "The real loaded ten-page wind booklet preserves the exact calibrated paper and clay mass");
        helper.succeed();
    }

    private static String diagnosisKey(WindTurbineBlockEntity turbine) {
        Component diagnosis = turbine.diagnosis();
        return diagnosis.getContents() instanceof TranslatableContents translated ? translated.getKey() : "";
    }

    private static void assertAssembly(GameTestHelper helper, String machine, String pattern) {
        var recipe = helper.getLevel().getRecipeManager().byKey(id(machine)).orElseThrow();
        helper.assertTrue(recipe instanceof MassShapedRecipe, "The actual loaded turbine recipe audits every material ledger");
        List<ItemStack> ingredients = new ArrayList<>();
        for (char symbol : pattern.toCharArray()) {
            ingredients.add(switch (symbol) {
                case 'I' -> new ItemStack(Items.IRON_INGOT);
                case 'R' -> new ItemStack(BuiltInRegistries.ITEM.get(id("copper_rod")));
                case 'P' -> new ItemStack(BuiltInRegistries.ITEM.get(id("copper_plate")));
                default -> ItemStack.EMPTY;
            });
        }
        CraftingInput input = CraftingInput.of(3, 3, ingredients);
        MaterialComposition sum = MaterialComposition.ZERO;
        for (ItemStack stack : ingredients) {
            if (!stack.isEmpty()) sum = sum.plus(MaterialProfiles.require(stack));
        }
        MassShapedRecipe assembly = (MassShapedRecipe) recipe;
        helper.assertTrue(assembly.matches(input, helper.getLevel()),
                "Existing calibrated iron ingots, copper plates and copper rods match the real assembly: " + machine);
        ItemStack result = assembly.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(BuiltInRegistries.ITEM.get(id(machine))) && result.getCount() == 1
                        && !result.hasTag() && MaterialProfiles.require(result).equals(sum),
                "The body has exactly its consumed calibrated construction profile without inferred vanilla adapters: " + machine);
    }

    /** Outdoor tests request skyAccess; this fixture never clears real overhead blocks to make a test pass. */
    private static Fixture fixture(GameTestHelper helper, boolean withShaft) {
        helper.setBlock(TURBINE_POS.below(), WindPowerContent.WIND_TURBINE_BEARING.get());
        helper.setBlock(TURBINE_POS, WindPowerContent.WIND_TURBINE.get().defaultBlockState()
                .setValue(WindTurbineBlock.FACING, OUTPUT));
        WindTurbineBlockEntity turbine = org.astratech.gametest.TestStackData.getBlockEntity(helper, TURBINE_POS);
        BlockPos shaftPos = TURBINE_POS.relative(OUTPUT);
        if (withShaft) {
            helper.setBlock(shaftPos, NativePowerContent.NATIVE_SHAFT.get().defaultBlockState()
                    .setValue(NativePowerBlock.FACING, OUTPUT));
        }
        NativePowerBlockEntity shaft = withShaft ? org.astratech.gametest.TestStackData.getBlockEntity(helper, shaftPos) : null;
        BlockPos generatorPos = withShaft ? shaftPos.relative(OUTPUT) : shaftPos;
        helper.setBlock(generatorPos, NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, OUTPUT));
        NativePowerBlockEntity generator = org.astratech.gametest.TestStackData.getBlockEntity(helper, generatorPos);
        BlockPos bufferPos = generatorPos.relative(OUTPUT);
        helper.setBlock(bufferPos, NativePowerContent.POWER_BUFFER.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, OUTPUT));
        NativePowerBlockEntity buffer = org.astratech.gametest.TestStackData.getBlockEntity(helper, bufferPos);
        boolean ready = turbine.environment() == WindTurbineBlockEntity.Environment.OPEN
                && turbine.hasShaftBearing() == withShaft && turbine.availableWork() == (withShaft ? 1 : 0);
        helper.assertTrue(ready, ready ? "" :
                "The outdoor fixture needs a real open sky, rainy weather and its expected initial pulse; "
                        + environmentDiagnostic(helper, turbine));
        return new Fixture(turbine, shaft, generator, buffer);
    }

    /** Failure-only context distinguishes test barriers, genuine roofs and stale heightmap data. */
    private static String environmentDiagnostic(GameTestHelper helper, WindTurbineBlockEntity turbine) {
        var level = helper.getLevel();
        BlockPos source = turbine.getBlockPos();
        BlockPos rotor = source.above(2);
        int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, rotor.getX(), rotor.getZ());
        BlockPos surfaceTop = new BlockPos(rotor.getX(), surfaceY - 1, rotor.getZ());
        String firstColumnBlocker = "none";
        for (int y = rotor.getY() + 1; y < level.getMaxBuildHeight(); y++) {
            BlockPos cell = new BlockPos(rotor.getX(), y, rotor.getZ());
            if (!level.hasChunkAt(cell)) {
                firstColumnBlocker = "unloaded at " + cell;
                break;
            }
            if (!level.getBlockState(cell).isAir()) {
                firstColumnBlocker = level.getBlockState(cell) + " at " + cell
                        + " (relative " + helper.relativePos(cell) + ")";
                break;
            }
        }
        String firstRotorBlocker = "none";
        rotorSearch:
        for (int dy = 1; dy <= 3; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos cell = source.offset(dx, dy, dz);
                    if (level.isOutsideBuildHeight(cell) || !level.hasChunkAt(cell)
                            || !level.getBlockState(cell).isAir()) {
                        firstRotorBlocker = cell + (level.isOutsideBuildHeight(cell) ? " outside build height"
                                : !level.hasChunkAt(cell) ? " unloaded" : " " + level.getBlockState(cell));
                        break rotorSearch;
                    }
                }
            }
        }
        return "source=" + source + ", relative=" + helper.relativePos(source)
                + ", envelopeTop=" + helper.absolutePos(new BlockPos(0, 24, 0)).getY() + ", environment=" + turbine.environment()
                + ", rain=" + level.isRaining() + ", skylight=" + level.dimensionType().hasSkyLight()
                + ", ceiling=" + level.dimensionType().hasCeiling() + ", facing=" + turbine.facing()
                + ", bearing=" + turbine.hasShaftBearing() + ", available=" + turbine.availableWork()
                + ", rotorY=" + rotor.getY() + ", surfaceY=" + surfaceY
                + ", surfaceTop=" + level.getBlockState(surfaceTop) + " at " + surfaceTop
                + ", firstColumnBlocker=" + firstColumnBlocker + ", firstRotorBlocker=" + firstRotorBlocker;
    }

    private static void rainy(GameTestHelper helper) {
        helper.getLevel().setWeatherParameters(0, 1200, true, false);
        helper.getLevel().setRainLevel(1.0F);
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity entity) {
        return entity.saveWithFullMetadata();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }

    private static WindTurbineBlockEntity restore(GameTestHelper helper, WindTurbineBlockEntity old, CompoundTag saved) {
        BlockEntity loaded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(loaded instanceof WindTurbineBlockEntity, "The real registered turbine entity deserializes");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        return (WindTurbineBlockEntity) loaded;
    }

    private record Fixture(WindTurbineBlockEntity turbine, NativePowerBlockEntity shaft,
                           NativePowerBlockEntity generator, NativePowerBlockEntity buffer) { }

}
