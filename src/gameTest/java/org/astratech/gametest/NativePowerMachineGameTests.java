package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.material.MassShapedRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Real placed BEs, registered capabilities, loaded recipes and world ticks. No mirrored machine runtime. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class NativePowerMachineGameTests {
    private static final BlockPos SOURCE = new BlockPos(1, 2, 3);
    private static final BlockPos SHAFT = SOURCE.east();
    private static final BlockPos GENERATOR = SOURCE.east(2);
    private static final BlockPos LOAD = SOURCE.east(3);

    private NativePowerMachineGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 110)
    public static void handDrivePowersActualCopperPlateBatch(GameTestHelper helper) {
        NativePowerBlockEntity hand = place(helper, SOURCE, NativePowerContent.HAND_DRIVE.get());
        place(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get());
        NativePowerBlockEntity generator = place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get());
        FormingBlockEntity press = press(helper);
        Player first = playerAt(helper, hand);
        Player second = playerAt(helper, hand);
        for (int action = 0; action < 9; action++) {
            helper.runAfterDelay(1L + action * NativePowerBlockEntity.HAND_INTERVAL, () -> {
                helper.assertTrue(hand.crank(first), "The independent source accepts one actual player action after cooldown");
                helper.assertTrue(!hand.crank(second), "A second player cannot multiply the shared hand-drive budget");
            });
        }
        helper.runAfterDelay(95, () -> {
            assertPlateProduct(helper, press);
            helper.assertTrue(hand.storedWork() == 0 && generator.storedWork() == 0 && generator.storedEnergy() == 0,
                    "All 36 hand-produced mechanical units have been delivered exactly once");
            helper.assertTrue(press.energyStorage().getEnergyStored() == 32,
                    "432 generated FE pays the real 400 FE plate batch and leaves exactly 32 FE");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 110)
    public static void motorShaftGeneratorPowersExistingFormingThroughFeCapability(GameTestHelper helper) {
        NativePowerBlockEntity motor = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get());
        place(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get());
        NativePowerBlockEntity generator = place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get());
        FormingBlockEntity press = press(helper);
        IEnergyStorage input = capability(helper, SOURCE, Direction.WEST);
        helper.assertTrue(input.receiveEnergy(256, false) == 256, "The registered motor input stores real FE");
        helper.runAfterDelay(1, () -> helper.assertTrue(input.receiveEnergy(256, false) == 256,
                "A later tick has its own shared FE receive allowance"));
        helper.runAfterDelay(2, () -> helper.assertTrue(input.receiveEnergy(168, false) == 168,
                "The complete end-to-end fixture supplies exactly 680 FE"));
        helper.runAfterDelay(95, () -> {
            assertPlateProduct(helper, press);
            helper.assertTrue(motor.storedEnergy() == 0 && generator.storedWork() == 0,
                    "680 FE bought 34 delivered mechanical units without leaving hidden work");
            helper.assertTrue(press.energyStorage().getEnergyStored() == 8,
                    "The lossy 408 FE output completes the actual 400 FE batch and leaves eight FE");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void simulationAndRepeatedProducersShareOneRealTickBudget(GameTestHelper helper) {
        NativePowerBlockEntity motor = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get());
        NativePowerBlockEntity shaft = place(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get());
        NativePowerBlockEntity generator = place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get());
        NativePowerBlockEntity buffer = place(helper, LOAD, NativePowerContent.POWER_BUFFER.get());
        IEnergyStorage input = capability(helper, SOURCE, Direction.WEST);
        helper.assertTrue(input.receiveEnergy(256, false) == 256, "The real motor has a finite funded reserve");
        List<NativePowerBlockEntity> machines = List.of(motor, shaft, generator, buffer);
        List<CompoundTag> snapshots = machines.stream().map(machine -> save(helper, machine)).toList();
        List<BlockState> states = machines.stream().map(BlockEntity::getBlockState).toList();
        for (int attempt = 0; attempt < 8; attempt++) {
            helper.assertTrue(NativePowerNetwork.offer(motor, 4, true).accepted() == 4,
                    "Repeated previews report the same unreserved four-unit route");
            helper.assertTrue(generator.receiveWork(4, Direction.WEST, true) == 4,
                    "Direct receiver simulation does not consume the shared acceptance budget");
            helper.assertTrue(capability(helper, LOAD, Direction.WEST).receiveEnergy(256, true) == 256,
                    "FE simulation does not reserve buffer space");
        }
        for (int index = 0; index < machines.size(); index++) {
            helper.assertTrue(snapshots.get(index).equals(save(helper, machines.get(index)))
                            && states.get(index).equals(machines.get(index).getBlockState()),
                    "Simulation preserves every saved field and visible rotation on machine " + index);
        }
        helper.assertTrue(NativePowerNetwork.offer(motor, 4, false).accepted() == 4,
                "Execution commits the four units that were actually funded and accepted");
        helper.assertTrue(motor.storedEnergy() == 176 && generator.storedWork() == 4,
                "One actual transfer consumes exactly 80 motor FE and stores exactly four work units");
        helper.assertTrue(NativePowerNetwork.offer(motor, 4, false).accepted() == 0
                        && generator.receiveWork(4, Direction.WEST, false) == 0,
                "Repeated producers cannot multiply source, shaft or receiver throughput in one tick");
        tick(helper, generator);
        tick(helper, generator);
        tick(helper, motor);
        helper.assertTrue(buffer.storedEnergy() == 48 && generator.storedWork() == 0 && motor.storedEnergy() == 176,
                "Repeated real ticker calls cannot double conversion or bypass the consumed route allowance");
        helper.assertTrue(capability(helper, SOURCE, Direction.EAST) == null
                        && capability(helper, LOAD, Direction.EAST).receiveEnergy(1, false) == 0
                        && capability(helper, LOAD, Direction.WEST).extractEnergy(1, false) == 0,
                "Motor and buffer front/back electrical ports enforce their real direction");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void fullElectricalOutputAndBrokenShaftPreservePaidBuffers(GameTestHelper helper) {
        NativePowerBlockEntity motor = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get());
        place(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get());
        NativePowerBlockEntity generator = place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get());
        NativePowerBlockEntity buffer = place(helper, LOAD, NativePowerContent.POWER_BUFFER.get());
        helper.assertTrue(capability(helper, SOURCE, Direction.WEST).receiveEnergy(80, false) == 80,
                "A real 80 FE reserve funds this stalled-line fixture");
        helper.assertTrue(NativePowerNetwork.offer(motor, 2, false).accepted() == 2,
                "Two actual mechanical units are paid for before the sink becomes full");
        NativePowerBlockEntity restoredGenerator = restore(helper, generator, save(helper, generator));
        helper.assertTrue(restoredGenerator.storedWork() == 2,
                "Saving and reloading the real generator preserves exactly the already paid mechanical reserve");
        CompoundTag full = save(helper, buffer);
        full.getCompound("NativePower").putInt("StoredFE", 16_000);
        NativePowerBlockEntity fullBuffer = restore(helper, buffer, full);
        tick(helper, restoredGenerator);
        helper.assertTrue(restoredGenerator.storedWork() == 2 && fullBuffer.storedEnergy() == 16_000,
                "A now-full FE sink is simulated before any buffered generator work can be debited");
        helper.assertTrue(NativePowerNetwork.offer(motor, 2, false).accepted() == 0 && motor.storedEnergy() == 40,
                "A full sink creates no demand and charges no more motor FE");
        helper.setBlock(SHAFT, Blocks.AIR);
        helper.assertTrue(NativePowerNetwork.offer(motor, 2, false).status() == NativePowerNetwork.Status.NO_TARGET
                        && motor.storedEnergy() == 40,
                "Breaking the loaded shaft stops the source before spending FE");
        helper.setBlock(LOAD, Blocks.AIR);
        NativePowerBlockEntity emptyBuffer = place(helper, LOAD, NativePowerContent.POWER_BUFFER.get());
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(restoredGenerator.storedWork() == 0 && emptyBuffer.storedEnergy() == 24,
                    "The two previously paid units resume once, without the missing shaft producing more work");
            helper.assertTrue(motor.storedEnergy() == 40, "A broken route remains paused over real world ticks");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 30)
    public static void fullExistingProductSlotDoesNotDebitGeneratedFe(GameTestHelper helper) {
        NativePowerBlockEntity hand = place(helper, SOURCE, NativePowerContent.HAND_DRIVE.get());
        place(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get());
        place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get());
        FormingBlockEntity press = press(helper);
        Player operator = playerAt(helper, press);
        FormingMenu menu = (FormingMenu) press.createMenu(2, operator.getInventory(), operator);
        operator.containerMenu = menu;
        menu.getSlot(FormingBlockEntity.OUTPUT).set(new ItemStack(BuiltInRegistries.ITEM.get(id("copper_plate")), 64));
        helper.assertTrue(hand.crank(playerAt(helper, hand)), "An actual hand action supplies finite work to the blocked press line");
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(press.progress() == 0 && press.energyStorage().getEnergyStored() == 48
                            && press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).getCount() == 1
                            && press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).getCount() == 64,
                    "The real full product slot retains the ingot, output and every delivered FE without advancing work");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 45)
    public static void returningGeneratedFeThroughRealCapabilitiesAlwaysLosesEnergy(GameTestHelper helper) {
        NativePowerBlockEntity motor = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get());
        place(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get());
        NativePowerBlockEntity generator = place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get());
        NativePowerBlockEntity buffer = place(helper, LOAD, NativePowerContent.POWER_BUFFER.get(), Direction.NORTH);
        IEnergyStorage input = capability(helper, SOURCE, Direction.WEST);
        IEnergyStorage returned = capability(helper, LOAD, Direction.NORTH);
        helper.assertTrue(input.receiveEnergy(200, false) == 200, "Only the initial 200 FE is supplied externally");
        int[] previous = {200};
        for (int step = 1; step <= 24; step++) {
            helper.runAfterDelay(step, () -> {
                // This is the return wire only. All work conversion runs in the real production BE tickers.
                int amount = input.receiveEnergy(returned.extractEnergy(256, true), true);
                int extracted = returned.extractEnergy(amount, false);
                helper.assertTrue(input.receiveEnergy(extracted, false) == extracted,
                        "The return wire transfers actual extracted FE, without creating credit from simulation");
                int total = motor.storedEnergy() + buffer.storedEnergy() + generator.storedEnergy()
                        + generator.storedWork() * NativePowerBlockEntity.GENERATOR_FE_PER_WORK;
                helper.assertTrue(total <= previous[0], "Every real loop step preserves or reduces total recoverable FE");
                previous[0] = total;
            });
        }
        helper.runAfterDelay(27, () -> {
            helper.assertTrue(generator.storedWork() == 0 && motor.storedEnergy() < 20 && previous[0] == 16,
                    "The closed loop exhausts its funded work and settles at 16 FE after losing 184 FE");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 45)
    public static void saveRestoresSharedHandCooldownAndFeReceiveAllowance(GameTestHelper helper) {
        NativePowerBlockEntity hand = place(helper, SOURCE, NativePowerContent.HAND_DRIVE.get());
        Player first = playerAt(helper, hand);
        Player second = playerAt(helper, hand);
        BlockHitResult hit = new BlockHitResult(hand.getBlockPos().getCenter(), Direction.EAST, hand.getBlockPos(), false);
        helper.assertTrue(hand.getBlockState().use(helper.getLevel(), first,
                        InteractionHand.MAIN_HAND, hit).consumesAction()
                        && hand.storedWork() == 4 && !hand.crank(second),
                "The real block interaction creates work while players share one source reserve and cooldown");
        first.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_BLOCK));
        helper.assertTrue(hand.getBlockState().use(helper.getLevel(), first,
                        InteractionHand.MAIN_HAND, hit) == InteractionResult.PASS,
                "A held construction block can still be placed against a machine without spending a hand action");
        first.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        NativePowerBlockEntity restored = restore(helper, hand, save(helper, hand));
        helper.assertTrue(restored.storedWork() == 4 && restored.facing() == Direction.EAST
                        && restored.getBlockState().getValue(NativePowerBlock.ROTATION) == 1
                        && !restored.crank(second),
                "A real save restores work, facing, rotation and the same-tick cross-player cooldown");
        NativePowerBlockEntity motor = place(helper, LOAD, NativePowerContent.ELECTRIC_MOTOR.get());
        helper.assertTrue(capability(helper, LOAD, Direction.WEST).receiveEnergy(256, false) == 256,
                "The motor consumes its actual tick receive allowance before the save");
        NativePowerBlockEntity loadedMotor = restore(helper, motor, save(helper, motor));
        helper.assertTrue(loadedMotor.storedEnergy() == 256
                        && capability(helper, LOAD, Direction.WEST).receiveEnergy(1, false) == 0,
                "Reload in the same tick cannot replenish an already consumed FE receive budget");
        helper.runAfterDelay(NativePowerBlockEntity.HAND_INTERVAL, () -> {
            helper.assertTrue(restored.crank(second) && restored.storedWork() == 8,
                    "The restored source resumes normally after its original shared cooldown");
        });
        helper.runAfterDelay(2L * NativePowerBlockEntity.HAND_INTERVAL, () -> {
            helper.assertTrue(restored.crank(first) && restored.storedWork() == 12,
                    "A disconnected source stores only the finite work supplied by actual interactions");
        });
        helper.runAfterDelay(3L * NativePowerBlockEntity.HAND_INTERVAL, () -> {
            helper.assertTrue(restored.crank(second) && restored.storedWork() == 16,
                    "Four accepted actions fill the real sixteen-unit hand reserve");
        });
        helper.runAfterDelay(4L * NativePowerBlockEntity.HAND_INTERVAL, () -> {
            helper.assertTrue(!restored.crank(first) && restored.storedWork() == 16,
                    "Even after cooldown, a full disconnected source cannot manufacture additional work");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void malformedAndFutureDataRemainsRawAndCannotOperate(GameTestHelper helper) {
        NativePowerBlockEntity original = place(helper, SOURCE, NativePowerContent.POWER_BUFFER.get());
        CompoundTag clean = save(helper, original);
        List<CompoundTag> malformed = new ArrayList<>();
        CompoundTag future = clean.copy();
        future.getCompound("NativePower").putInt("Version", 999);
        future.getCompound("NativePower").putString("FuturePayload", "preserve-me-verbatim");
        malformed.add(future);
        CompoundTag negative = clean.copy();
        negative.getCompound("NativePower").putInt("StoredFE", -1);
        malformed.add(negative);
        CompoundTag wrongType = clean.copy();
        wrongType.getCompound("NativePower").putLong("StoredFE", 16_000L);
        malformed.add(wrongType);
        CompoundTag wrongFacing = clean.copy();
        wrongFacing.getCompound("NativePower").putString("Facing", "west");
        malformed.add(wrongFacing);
        NativePowerBlockEntity current = original;
        for (CompoundTag invalid : malformed) {
            current = restore(helper, current, invalid);
            helper.assertTrue(current.hasInvalidSavedData() && current.storedEnergy() == 0
                            && capability(helper, SOURCE, null).receiveEnergy(256, false) == 0
                            && capability(helper, SOURCE, null).extractEnergy(256, false) == 0,
                    "Unknown versions, invalid values and wrong types/facing fail closed on the real capability");
            tick(helper, current);
            CompoundTag saved = save(helper, current);
            helper.assertTrue(saved.getCompound("NativePowerQuarantine").equals(invalid),
                    "The entire original malformed envelope is preserved without normalization");
            current = restore(helper, current, saved);
            helper.assertTrue(current.hasInvalidSavedData()
                            && save(helper, current).getCompound("NativePowerQuarantine").equals(invalid),
                    "A second save keeps the original raw payload without nesting or silently repairing it");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void breakingChargedBodyDropsOneEmptyBodyAndClosesOldCapability(GameTestHelper helper) {
        NativePowerBlockEntity buffer = place(helper, SOURCE, NativePowerContent.POWER_BUFFER.get());
        IEnergyStorage retained = capability(helper, SOURCE, null);
        helper.assertTrue(retained.receiveEnergy(128, false) == 128, "The body really stores FE before dismantling");
        helper.getLevel().destroyBlock(buffer.getBlockPos(), true);
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                new AABB(buffer.getBlockPos()).inflate(0.75));
        int bodies = drops.stream().map(ItemEntity::getItem).filter(stack -> stack.is(NativePowerContent.POWER_BUFFER.get().asItem()))
                .mapToInt(ItemStack::getCount).sum();
        helper.assertTrue(bodies == 1 && drops.stream().allMatch(drop -> TestStackData.isPlain(drop.getItem())),
                "Actual block loot contains one ordinary empty body and no copied machine data/inventory");
        helper.assertTrue(retained.getEnergyStored() == 0 && retained.extractEnergy(128, false) == 0
                        && retained.receiveEnergy(128, false) == 0,
                "Dismantling discards stored FE and closes every retained reference to the old capability");
        NativePowerBlockEntity replacement = place(helper, SOURCE, NativePowerContent.POWER_BUFFER.get());
        helper.assertTrue(replacement.storedEnergy() == 0 && replacement.storedWork() == 0,
                "Placing a replacement never restores dismantled energy or work");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void loadedBoundaryStopsWithoutRequestingNeighborChunk(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos source = new BlockPos(1_000_015, helper.absolutePos(SOURCE).getY(), 1_000_008);
        BlockPos unloaded = source.east();
        // Load only the isolated source fixture; the production network must never request the adjacent chunk.
        level.getChunkAt(source);
        BlockState state = NativePowerContent.ELECTRIC_MOTOR.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST);
        level.setBlock(source, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        try {
            helper.assertTrue(!level.hasChunkAt(unloaded), "The actual output neighbor begins unloaded");
            NativePowerBlockEntity motor = (NativePowerBlockEntity) level.getBlockEntity(source);
            helper.assertTrue(motor.energyStorage(Direction.WEST).receiveEnergy(80, false) == 80,
                    "The isolated source is a funded real block entity");
            int chunks = level.getChunkSource().getLoadedChunksCount();
            for (int attempt = 0; attempt < 8; attempt++) {
                var result = NativePowerNetwork.offer(motor, 4, attempt % 2 == 0);
                helper.assertTrue(result.status() == NativePowerNetwork.Status.UNLOADED && result.accepted() == 0,
                        "Both simulation and execution stop at the first unloaded output cell");
            }
            helper.assertTrue(motor.storedEnergy() == 80 && !level.hasChunkAt(unloaded)
                            && level.getChunkSource().getLoadedChunksCount() == chunks,
                    "The loaded-only probe spends no FE and creates no chunk load or ticket");
        } finally {
            level.setBlock(source, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sixteenthShaftIsAllowedAndSeventeenthOrReversedShaftStops(GameTestHelper helper) {
        List<BlockPos> fixture = new ArrayList<>();
        try {
            NativePowerBlockEntity motor = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get(), Direction.UP);
            fixture.add(SOURCE);
            for (int step = 1; step <= 16; step++) {
                BlockPos pos = SOURCE.above(step);
                fixture.add(pos);
                place(helper, pos, NativePowerContent.NATIVE_SHAFT.get(), Direction.UP);
            }
            fixture.add(SOURCE.above(17));
            fixture.add(SOURCE.above(18));
            fixture.add(SOURCE.above(19));
            place(helper, SOURCE.above(17), NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.UP);
            place(helper, SOURCE.above(18), NativePowerContent.POWER_BUFFER.get(), Direction.UP);
            helper.assertTrue(capability(helper, SOURCE, Direction.DOWN).receiveEnergy(80, false) == 80,
                    "A real vertical source funds the maximum-length route");
            var allowed = NativePowerNetwork.offer(motor, 4, true);
            helper.assertTrue(allowed.accepted() == 4 && allowed.visited() == 17,
                    "Exactly sixteen aligned loaded shafts can reach the seventeenth-cell generator");
            place(helper, SOURCE.above(17), NativePowerContent.NATIVE_SHAFT.get(), Direction.UP);
            place(helper, SOURCE.above(18), NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.UP);
            place(helper, SOURCE.above(19), NativePowerContent.POWER_BUFFER.get(), Direction.UP);
            var bounded = NativePowerNetwork.offer(motor, 4, false);
            helper.assertTrue(bounded.accepted() == 0 && bounded.status() == NativePowerNetwork.Status.TOO_LONG
                            && bounded.visited() == 17 && motor.storedEnergy() == 80,
                    "The seventeenth shaft stops the bounded production walk before spending FE");
            place(helper, SOURCE.above(), NativePowerContent.NATIVE_SHAFT.get(), Direction.DOWN);
            helper.assertTrue(NativePowerNetwork.offer(motor, 4, false).status() == NativePowerNetwork.Status.WRONG_DIRECTION
                            && motor.storedEnergy() == 80,
                    "Reversed shafts cannot transmit backwards or turn a directed path into a loop");
        } finally {
            fixture.forEach(pos -> helper.setBlock(pos, Blocks.AIR));
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void allFiveLoadedAssemblyRecipesMatchTheirActualCalibratedInputs(GameTestHelper helper) {
        String[] ids = {"hand_drive", "native_shaft", "electric_motor", "mechanical_generator", "power_buffer"};
        String[][] patterns = {{"P R", "IRI", "P W"}, {" R ", "IRI", " R "},
                {"PWP", "RIR", "BIB"}, {"PWP", "WIW", "BIB"}, {"PWP", "WBW", "PIP"}};
        for (int index = 0; index < ids.length; index++) {
            var recipe = helper.getLevel().getRecipeManager().byKey(id(ids[index])).orElseThrow();
            helper.assertTrue(recipe instanceof MassShapedRecipe, "Each new body has an actual loaded mass_shaped assembly");
            MassShapedRecipe shaped = (MassShapedRecipe) recipe;
            List<ItemStack> stacks = new ArrayList<>();
            MaterialComposition sum = MaterialComposition.ZERO;
            for (String row : patterns[index]) {
                for (char symbol : row.toCharArray()) {
                    ItemStack stack = ingredient(symbol);
                    stacks.add(stack);
                    if (!stack.isEmpty()) {
                        sum = sum.plus(MaterialProfiles.require(stack));
                    }
                }
            }
            CraftingInput input = CraftingInput.of(3, 3, stacks);
            helper.assertTrue(shaped.matches(input, helper.getLevel()), "Actual calibrated BOM matches loaded recipe " + ids[index]);
            ItemStack result = shaped.assemble(input, helper.getLevel().registryAccess());
            helper.assertTrue(result.is(BuiltInRegistries.ITEM.get(id(ids[index]))) && result.getCount() == 1
                            && MaterialProfiles.require(result).equals(sum),
                    "The dynamic registered body profile is exactly the sum of consumed BOM inputs: " + ids[index]);
        }
        helper.succeed();
    }

    private static ItemStack ingredient(char symbol) {
        return switch (symbol) {
            case 'I' -> new ItemStack(Items.IRON_INGOT);
            case 'P' -> new ItemStack(BuiltInRegistries.ITEM.get(id("copper_plate")));
            case 'R' -> new ItemStack(BuiltInRegistries.ITEM.get(id("copper_rod")));
            case 'W' -> new ItemStack(BuiltInRegistries.ITEM.get(id("copper_wire")));
            case 'B' -> new ItemStack(BuiltInRegistries.ITEM.get(id("kiln_bricks")));
            default -> ItemStack.EMPTY;
        };
    }

    private static NativePowerBlockEntity place(GameTestHelper helper, BlockPos pos, Block block) {
        return place(helper, pos, block, Direction.EAST);
    }

    private static NativePowerBlockEntity place(GameTestHelper helper, BlockPos pos, Block block, Direction facing) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, facing));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static FormingBlockEntity press(GameTestHelper helper) {
        helper.setBlock(LOAD, FormingContent.MANUAL_FORMING_PRESS.get());
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, LOAD);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT,
                        new ItemStack(Items.COPPER_INGOT), false).isEmpty(),
                "The existing production press receives one actual calibrated copper ingot");
        Player player = playerAt(helper, press);
        FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        for (int index = 0; index < menu.recipes().size(); index++) {
            if (menu.recipes().get(index).id().equals(id("forming/copper_plate"))) {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index),
                        "The existing server menu selects the actual loaded plate recipe");
                return press;
            }
        }
        throw new IllegalStateException("Missing actual copper plate forming recipe");
    }

    private static void assertPlateProduct(GameTestHelper helper, FormingBlockEntity press) {
        ItemStack output = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
        helper.assertTrue(press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                        && output.is(BuiltInRegistries.ITEM.get(id("copper_plate"))) && output.getCount() == 2
                        && !output.hasTag() && press.progress() == 0,
                "The actual process consumes one ingot and commits exactly two unmodified copper plates");
    }

    private static Player playerAt(GameTestHelper helper, BlockEntity machine) {
        Player player = helper.makeMockPlayer();
        player.setPos(machine.getBlockPos().getX() + 0.5, machine.getBlockPos().getY() + 1.0,
                machine.getBlockPos().getZ() + 0.5);
        return player;
    }

    private static IEnergyStorage capability(GameTestHelper helper, BlockPos pos, Direction side) {
        return org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), side);
    }

    private static CompoundTag save(GameTestHelper helper, NativePowerBlockEntity machine) {
        return machine.saveWithFullMetadata();
    }

    private static NativePowerBlockEntity restore(GameTestHelper helper, NativePowerBlockEntity old, CompoundTag saved) {
        BlockEntity loaded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(loaded instanceof NativePowerBlockEntity, "The registered real BE type deserializes");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        return (NativePowerBlockEntity) loaded;
    }

    private static void tick(GameTestHelper helper, NativePowerBlockEntity machine) {
        NativePowerBlockEntity.serverTick(helper.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
