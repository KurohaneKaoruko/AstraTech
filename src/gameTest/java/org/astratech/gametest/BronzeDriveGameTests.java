package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.AstraTech;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.forming.FormingRecipe;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MassShapedRecipe;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

/** Placed production machines, ordinary recipe matching and real player work; no duplicate network runtime. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BronzeDriveGameTests {
    private static final BlockPos SOURCE = new BlockPos(1, 2, 3);
    private static final BlockPos SHAFT = SOURCE.east();
    private static final BlockPos GENERATOR = SOURCE.east(2);
    private static final BlockPos LOAD = SOURCE.east(3);
    private static final MaterialComposition ROD_MASS = new MaterialComposition(Map.of(
            "copper", 226_800_000_000L, "tin", 25_200_000_000L));
    private static final MaterialComposition SHAFT_MASS = new MaterialComposition(Map.of(
            "iron", 1_746_000_000_000L, "copper", 680_400_000_000L, "tin", 75_600_000_000L));

    private BronzeDriveGameTests() { }

    @GameTest(template = "empty")
    public static void actualAssemblyHasExactThreeRodBomAndRejectsCopperOrChangedComposition(GameTestHelper helper) {
        var loaded = helper.getLevel().getRecipeManager().byKey(id("bronze_native_shaft")).orElseThrow();
        helper.assertTrue(loaded instanceof MassShapedRecipe, "The bronze shaft has a loaded mass_shaped recipe");
        MassShapedRecipe recipe = (MassShapedRecipe) loaded;
        recipe.audit(helper.getLevel().registryAccess());
        List<ItemStack> stacks = shaftGrid();
        CraftingInput input = CraftingInput.of(3, 3, stacks);
        helper.assertTrue(recipe.matches(input, helper.getLevel()), "Two iron ingots and three formed bronze rods match");
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(NativePowerContent.BRONZE_NATIVE_SHAFT.get().asItem()) && result.getCount() == 1
                        && !result.hasTag() && MaterialProfiles.require(result).equals(SHAFT_MASS)
                        && SHAFT_MASS.totalMicrograms() == 2_502_000_000_000L,
                "The actual result is exactly Fe1746kg + Cu680.4kg + Sn75.6kg, independently of the recipe's own arithmetic");
        helper.assertTrue(!MaterialProfiles.isRefiningAllowed(result) && MaterialProfiles.refiningLedger(result).isEmpty(),
                "The assembled iron/bronze structure must not become a homogeneous refinable three-metal material");
        ItemStack changed = new ItemStack(TinBronzeContent.BRONZE_ROD.get());
        MaterialStackData.set(changed, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("copper", 252_000_000_000L)));
        stacks.set(1, changed);
        CraftingInput altered = CraftingInput.of(3, 3, stacks);
        helper.assertTrue(!recipe.matches(altered, helper.getLevel())
                        && recipe.assemble(altered, helper.getLevel().registryAccess()).isEmpty(),
                "A component override cannot erase the tin share at matching or assembly time");
        stacks.set(1, new ItemStack(BuiltInRegistries.ITEM.get(id("copper_rod"))));
        helper.assertTrue(!recipe.matches(CraftingInput.of(3, 3, stacks), helper.getLevel()),
                "A copper rod cannot be substituted into the separately identified bronze shaft recipe");
        ItemStack old = NativePowerContent.NATIVE_SHAFT.toStack();
        helper.assertTrue(MaterialProfiles.require(old).equals(new MaterialComposition(Map.of(
                        "iron", 1_746_000_000_000L, "copper", 756_000_000_000L))),
                "The original copper shaft keeps its own Fe/Cu profile without inheriting the bronze composition");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedFormingRequiresARealBlankAndPreservesTheAlloyIdentity(GameTestHelper helper) {
        FormingRecipe recipe = (FormingRecipe) helper.getLevel().getRecipeManager()
                .byKey(id("forming/bronze_rod")).orElseThrow();
        recipe.audit(helper.getLevel().registryAccess());
        ItemStack blank = new ItemStack(TinBronzeContent.BRONZE_ROD_BLANK.get());
        SingleRecipeInput input = new SingleRecipeInput(blank);
        helper.assertTrue(recipe.matches(input, helper.getLevel()) && recipe.strokes() == 10 && recipe.inputCount() == 1,
                "The approved cast blank takes ten real forming strokes per rod, matching the copper-rod operation count");
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(TinBronzeContent.BRONZE_ROD.get()) && result.getCount() == 1
                        && MaterialProfiles.require(blank).equals(ROD_MASS) && MaterialProfiles.require(result).equals(ROD_MASS)
                        && MaterialStackPacking.readCanonicalStack(blank).equals(MaterialStackPacking.readCanonicalStack(result))
                        && MaterialProfiles.identity(result).orElseThrow().equals(TinBronzeMaterials.BRONZE),
                "Cold shaping keeps each 252kg CuSn10 lot and its alloy identity intact");
        ItemStack named = blank.copy();
        TestStackData.setCustomName(named, Component.literal("Keep this marked blank"));
        ItemStack altered = blank.copy();
        MaterialStackData.set(altered, MaterialComponents.COMPOSITION, ROD_MASS);
        ItemStack packet = ImpurityMaterials.create(MaterialStackPacking.readCanonicalStack(blank));
        for (ItemStack rejected : List.of(named, altered, packet, new ItemStack(TinBronzeContent.TIN_INGOT.get()),
                new ItemStack(BuiltInRegistries.ITEM.get(id("tin_sample"))))) {
            helper.assertTrue(!recipe.matches(new SingleRecipeInput(rejected), helper.getLevel())
                            && recipe.assemble(new SingleRecipeInput(rejected), helper.getLevel().registryAccess()).isEmpty(),
                    "Forming may not strip arbitrary components, cast a packet, or treat an industrial/reference tin form as bronze blank");
        }
        FormingBlockEntity press = press(helper, LOAD, blank, "bronze_rod");
        Player operator = operator(helper, press);
        ((FormingMenu) operator.containerMenu).getSlot(FormingBlockEntity.INPUT).set(ItemStack.EMPTY);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, blank, true).isEmpty()
                        && !press.automationInventory().insertItem(FormingBlockEntity.INPUT, named, true).isEmpty(),
                "The real press insertion view rejects a component-marked cast blank as well");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 65)
    public static void tenActualManualStrokesCommitOneCastBlankWithoutAColdAlloyShortcut(GameTestHelper helper) {
        ItemStack blank = new ItemStack(TinBronzeContent.BRONZE_ROD_BLANK.get());
        MaterialLedger before = MaterialStackPacking.readCanonicalStack(blank);
        FormingBlockEntity press = press(helper, LOAD, blank, "bronze_rod");
        Player player = operator(helper, press);
        for (int stroke = 0; stroke < 10; stroke++) {
            int expected = stroke + 1;
            helper.runAfterDelay(1L + stroke * 4L, () -> {
                FormingMenu menu = (FormingMenu) player.containerMenu;
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "Real blank accepts stroke " + expected);
                helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "Repeated same-tick work cannot skip forming");
                if (expected < 10) helper.assertTrue(press.progress() == expected
                                && press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty()
                                && press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).getCount() == 1,
                        "Before the tenth action the whole reserved blank remains in the real press");
            });
        }
        helper.runAfterDelay(45, () -> {
            ItemStack product = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
            helper.assertTrue(product.is(TinBronzeContent.BRONZE_ROD.get()) && product.getCount() == 1
                            && press.progress() == 0 && press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                            && MaterialStackPacking.readCanonicalStack(product).equals(before)
                            && press.energyStorage().getEnergyStored() == 0,
                    "Ten actual player actions commit exactly one previously alloyed/cast lot with no free metal and no FE input");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 115)
    public static void mixedCopperAndBronzeLinePowersTheActualCopperPlateProcess(GameTestHelper helper) {
        NativePowerBlockEntity hand = place(helper, SOURCE, NativePowerContent.HAND_DRIVE.get(), Direction.EAST);
        place(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get(), Direction.EAST);
        place(helper, SOURCE.east(2), NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
        NativePowerBlockEntity generator = place(helper, SOURCE.east(3), NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.EAST);
        FormingBlockEntity press = press(helper, SOURCE.east(4), new ItemStack(Items.COPPER_INGOT), "copper_plate");
        Player first = playerAt(helper, hand);
        Player second = playerAt(helper, hand);
        for (int action = 0; action < 9; action++) {
            helper.runAfterDelay(1L + action * 8L, () -> {
                helper.assertTrue(hand.crank(first) && !hand.crank(second),
                        "A real player action supplies four work; a second player shares the hand-drive cooldown");
            });
        }
        helper.runAfterDelay(100, () -> {
            ItemStack plates = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
            helper.assertTrue(plates.is(BuiltInRegistries.ITEM.get(id("copper_plate"))) && plates.getCount() == 2
                            && press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                            && hand.storedWork() == 0 && generator.storedWork() == 0 && generator.storedEnergy() == 0
                            && press.energyStorage().getEnergyStored() == 32,
                    "36 hand work crosses both shaft materials and generates 432FE: the real 400FE plate batch leaves exactly 32FE");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void allSixDirectionsTransferAndRotateWithoutCreatingShaftStorage(GameTestHelper helper) {
        BlockPos origin = new BlockPos(3, 3, 3);
        for (Direction direction : Direction.values()) {
            List<BlockPos> fixture = new ArrayList<>();
            try {
                for (int step = 0; step <= 3; step++) fixture.add(origin.relative(direction, step));
                NativePowerBlockEntity motor = place(helper, fixture.get(0), NativePowerContent.ELECTRIC_MOTOR.get(), direction);
                NativePowerBlockEntity shaft = place(helper, fixture.get(1), NativePowerContent.BRONZE_NATIVE_SHAFT.get(), direction);
                NativePowerBlockEntity generator = place(helper, fixture.get(2), NativePowerContent.MECHANICAL_GENERATOR.get(), direction);
                NativePowerBlockEntity buffer = place(helper, fixture.get(3), NativePowerContent.POWER_BUFFER.get(), direction);
                helper.assertTrue(motor.energyStorage(direction.getOpposite()).receiveEnergy(80, false) == 80,
                        "The actual motor is funded for exactly four work in " + direction);
                CompoundTag before = save(helper, shaft);
                helper.assertTrue(NativePowerNetwork.offer(motor, 4, true).accepted() == 4
                                && save(helper, shaft).equals(before), "Preview does not rotate or reserve the bronze shaft");
                helper.assertTrue(NativePowerNetwork.offer(motor, 4, false).accepted() == 4,
                        "The placed bronze block actually transmits in " + direction);
                tick(helper, generator);
                helper.assertTrue(buffer.storedEnergy() == 48 && motor.storedEnergy() == 0
                                && shaft.storedEnergy() == 0 && shaft.storedWork() == 0
                                && shaft.getBlockState().getValue(NativePowerBlock.ROTATION) == 1,
                        "80 motor FE becomes four work then 48 FE, with one visible shaft motion and no shaft energy/work reserve");
                for (Direction side : Direction.values()) helper.assertTrue(org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, shaft.getBlockPos(), side) == null,
                        "The bronze shaft exposes no FE capability on " + side);
                helper.assertTrue(org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, shaft.getBlockPos(), null) == null,
                        "Unsided capability queries cannot create a hidden shaft FE storage");
                AABB shape = shaft.getBlockState().getShape(helper.getLevel(), shaft.getBlockPos()).bounds();
                AABB expected = switch (direction.getAxis()) {
                    case X -> new AABB(0, 3.0 / 16, 3.0 / 16, 1, 13.0 / 16, 13.0 / 16);
                    case Y -> new AABB(3.0 / 16, 0, 3.0 / 16, 13.0 / 16, 1, 13.0 / 16);
                    case Z -> new AABB(3.0 / 16, 3.0 / 16, 0, 13.0 / 16, 13.0 / 16, 1);
                };
                helper.assertTrue(shape.equals(expected), "The bronze shaft retains the original directed axle collision shape");
            } finally { fixture.forEach(pos -> helper.setBlock(pos, Blocks.AIR)); }
        }
        BlockState turned = NativePowerContent.BRONZE_NATIVE_SHAFT.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.NORTH).rotate(Rotation.CLOCKWISE_90);
        helper.assertTrue(turned.getValue(NativePowerBlock.FACING) == Direction.EAST,
                "Vanilla structure rotation turns the new shaft facing normally");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theBronzeShaftSharesFourWorkBudgetEvenWhenItsProducerAndReceiverAreReplaced(GameTestHelper helper) {
        NativePowerBlockEntity motor = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get(), Direction.EAST);
        NativePowerBlockEntity shaft = place(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get(), Direction.EAST);
        NativePowerBlockEntity generator = place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.EAST);
        NativePowerBlockEntity sink = place(helper, LOAD, NativePowerContent.POWER_BUFFER.get(), Direction.EAST);
        motor.energyStorage(Direction.WEST).receiveEnergy(160, false);
        for (int preview = 0; preview < 5; preview++) helper.assertTrue(NativePowerNetwork.offer(motor, 64, true).accepted() == 4,
                "A repeated preview never reserves a share or exposes more than four work");
        helper.assertTrue(NativePowerNetwork.offer(motor, 64, false).accepted() == 4 && motor.storedEnergy() == 80,
                "Execution pays exactly 80FE for one four-work tick");
        tick(helper, generator);
        tick(helper, generator);
        helper.assertTrue(sink.storedEnergy() == 48 && NativePowerNetwork.offer(motor, 64, false).accepted() == 0,
                "Repeated conversion and producer calls cannot multiply this tick's accepted work");
        helper.setBlock(SOURCE, Blocks.AIR);
        helper.setBlock(GENERATOR, Blocks.AIR);
        NativePowerBlockEntity replacement = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get(), Direction.EAST);
        place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.EAST);
        replacement.energyStorage(Direction.WEST).receiveEnergy(80, false);
        var blocked = NativePowerNetwork.offer(replacement, 4, false);
        helper.assertTrue(blocked.accepted() == 0 && blocked.status() == NativePowerNetwork.Status.THROUGHPUT
                        && blocked.visited() == 1 && replacement.storedEnergy() == 80 && shaft.storedEnergy() == 0,
                "Replacing both endpoints cannot reset the surviving bronze shaft's four-work allowance in the same world tick");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void reversalDisconnectionNonShaftAndFullOutputDoNotSpendTheSource(GameTestHelper helper) {
        NativePowerBlockEntity motor = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get(), Direction.EAST);
        place(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get(), Direction.WEST);
        place(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.EAST);
        NativePowerBlockEntity buffer = place(helper, LOAD, NativePowerContent.POWER_BUFFER.get(), Direction.EAST);
        motor.energyStorage(Direction.WEST).receiveEnergy(80, false);
        helper.assertTrue(NativePowerNetwork.offer(motor, 4, false).status() == NativePowerNetwork.Status.WRONG_DIRECTION,
                "A reversed bronze shaft is not an undirected or backwards connector");
        helper.setBlock(SHAFT, Blocks.AIR);
        helper.assertTrue(NativePowerNetwork.offer(motor, 4, false).status() == NativePowerNetwork.Status.NO_TARGET,
                "Breaking the shaft interrupts the actual route");
        place(helper, SHAFT, NativePowerContent.HAND_DRIVE.get(), Direction.EAST);
        helper.assertTrue(NativePowerNetwork.offer(motor, 4, false).status() == NativePowerNetwork.Status.NO_TARGET,
                "A different registered native-power block cannot masquerade as an intermediate shaft");
        place(helper, SHAFT, NativePowerContent.BRONZE_NATIVE_SHAFT.get(), Direction.EAST);
        CompoundTag full = save(helper, buffer);
        full.getCompound("NativePower").putInt("StoredFE", 16_000);
        restore(helper, buffer, full);
        var blocked = NativePowerNetwork.offer(motor, 4, false);
        helper.assertTrue(blocked.accepted() == 0 && blocked.status() == NativePowerNetwork.Status.OUTPUT_FULL
                        && motor.storedEnergy() == 80,
                "Every refusal including the full electrical consumer leaves all 80 paid motor FE intact");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sixteenMixedShaftsReachTheConsumerButASeventeenthBronzeShaftStops(GameTestHelper helper) {
        List<BlockPos> fixture = new ArrayList<>();
        try {
            NativePowerBlockEntity motor = place(helper, SOURCE, NativePowerContent.ELECTRIC_MOTOR.get(), Direction.UP);
            fixture.add(SOURCE);
            for (int step = 1; step <= 16; step++) {
                BlockPos pos = SOURCE.above(step);
                fixture.add(pos);
                place(helper, pos, step % 2 == 1 ? NativePowerContent.BRONZE_NATIVE_SHAFT.get()
                        : NativePowerContent.NATIVE_SHAFT.get(), Direction.UP);
            }
            for (int step = 17; step <= 19; step++) fixture.add(SOURCE.above(step));
            place(helper, SOURCE.above(17), NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.UP);
            place(helper, SOURCE.above(18), NativePowerContent.POWER_BUFFER.get(), Direction.UP);
            motor.energyStorage(Direction.DOWN).receiveEnergy(80, false);
            var accepted = NativePowerNetwork.offer(motor, 4, true);
            helper.assertTrue(accepted.accepted() == 4 && accepted.visited() == 17,
                    "Exactly sixteen actual mixed-material shafts can reach a generator in cell seventeen");
            place(helper, SOURCE.above(17), NativePowerContent.BRONZE_NATIVE_SHAFT.get(), Direction.UP);
            place(helper, SOURCE.above(18), NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.UP);
            place(helper, SOURCE.above(19), NativePowerContent.POWER_BUFFER.get(), Direction.UP);
            var blocked = NativePowerNetwork.offer(motor, 4, false);
            helper.assertTrue(blocked.accepted() == 0 && blocked.visited() == 17
                            && blocked.status() == NativePowerNetwork.Status.TOO_LONG && motor.storedEnergy() == 80,
                    "A seventeenth bronze shaft receives no distance bonus and stops before consuming source FE");
        } finally { fixture.forEach(pos -> helper.setBlock(pos, Blocks.AIR)); }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void aLoadedBronzeShaftDoesNotRequestTheNextUnloadedChunk(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos source = new BlockPos(1_100_014, helper.absolutePos(SOURCE).getY(), 1_100_008);
        BlockPos shaftPos = source.east();
        BlockPos unloaded = source.east(2);
        level.getChunkAt(source);
        BlockState motorState = NativePowerContent.ELECTRIC_MOTOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST);
        BlockState shaftState = NativePowerContent.BRONZE_NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST);
        level.setBlock(source, motorState, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        level.setBlock(shaftPos, shaftState, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        try {
            helper.assertTrue(!level.hasChunkAt(unloaded), "The fixture explicitly loads only the source and bronze-shaft chunk");
            NativePowerBlockEntity motor = (NativePowerBlockEntity) level.getBlockEntity(source);
            motor.energyStorage(Direction.WEST).receiveEnergy(80, false);
            int loadedChunks = level.getChunkSource().getLoadedChunksCount();
            for (int attempt = 0; attempt < 8; attempt++) {
                var result = NativePowerNetwork.offer(motor, 4, attempt % 2 == 0);
                helper.assertTrue(result.accepted() == 0 && result.visited() == 2
                                && result.status() == NativePowerNetwork.Status.UNLOADED,
                        "Both execution and simulation stop after the loaded bronze shaft at the unloaded next cell");
            }
            helper.assertTrue(motor.storedEnergy() == 80 && !level.hasChunkAt(unloaded)
                            && level.getChunkSource().getLoadedChunksCount() == loadedChunks,
                    "The bounded walk neither spends source FE nor requests a neighbor chunk or ticket");
        } finally {
            level.setBlock(source, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            level.setBlock(shaftPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void ordinaryPlacementRotationSaveAndRemovalKeepTheExactStructuralBody(GameTestHelper helper) {
        BlockPos target = helper.absolutePos(SHAFT);
        BlockPos support = target.below();
        helper.getLevel().setBlock(support, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        ItemStack body = NativePowerContent.BRONZE_NATIVE_SHAFT.toStack();
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            player.setPos(target.getX() + 0.5, target.getY() + 0.2, target.getZ() - 2.5);
            player.setYRot(0.0F);
            player.setXRot(0.0F);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player,
                            InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                    "A normal survival BlockItem placement consumes one real bronze shaft body");
        }
        NativePowerBlockEntity shaft = org.astratech.gametest.TestStackData.getBlockEntity(helper, SHAFT);
        helper.assertTrue(shaft.facing() == Direction.NORTH && shaft.storedEnergy() == 0 && shaft.storedWork() == 0,
                "The new block's real placement facing follows the ordinary nearest-look direction contract");
        BlockState rotated = shaft.getBlockState().rotate(Rotation.CLOCKWISE_90);
        helper.getLevel().setBlock(target, rotated, Block.UPDATE_ALL);
        NativePowerBlockEntity current = org.astratech.gametest.TestStackData.getBlockEntity(helper, SHAFT);
        NativePowerBlockEntity restored = restore(helper, current, save(helper, current));
        helper.assertTrue(restored.facing() == Direction.EAST && !restored.hasInvalidSavedData()
                        && MaterialProfiles.require(NativePowerContent.BRONZE_NATIVE_SHAFT.toStack()).equals(SHAFT_MASS),
                "The registered BE restores the rotated shaft without quarantining its existing SHAFT save kind");
        helper.getLevel().destroyBlock(target, true);
        restored.discardStoredPower();
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(target).inflate(0.75));
        helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(NativePowerContent.BRONZE_NATIVE_SHAFT.get().asItem())
                        && drops.get(0).getItem().getCount() == 1 && TestStackData.isPlain(drops.get(0).getItem())
                        && MaterialProfiles.require(drops.get(0).getItem()).equals(SHAFT_MASS),
                "Normal removal drops exactly one unchanged structural body with no copied energy, work or material inventory");
        helper.succeed();
    }

    private static List<ItemStack> shaftGrid() {
        return new ArrayList<>(List.of(ItemStack.EMPTY, new ItemStack(TinBronzeContent.BRONZE_ROD.get()), ItemStack.EMPTY,
                new ItemStack(Items.IRON_INGOT), new ItemStack(TinBronzeContent.BRONZE_ROD.get()), new ItemStack(Items.IRON_INGOT),
                ItemStack.EMPTY, new ItemStack(TinBronzeContent.BRONZE_ROD.get()), ItemStack.EMPTY));
    }

    private static NativePowerBlockEntity place(GameTestHelper helper, BlockPos pos, Block block, Direction facing) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, facing));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static FormingBlockEntity press(GameTestHelper helper, BlockPos pos, ItemStack input, String recipe) {
        helper.setBlock(pos, FormingContent.MANUAL_FORMING_PRESS.get());
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, input.copy(), false).isEmpty(),
                "The real press must accept the calibrated feed");
        Player player = operator(helper, press);
        FormingMenu menu = (FormingMenu) player.containerMenu;
        for (int index = 0; index < menu.recipes().size(); index++) {
            if (menu.recipes().get(index).id().equals(id("forming/" + recipe))) {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index),
                        "The server menu selects the actual loaded " + recipe + " recipe");
                return press;
            }
        }
        throw new IllegalStateException("Missing forming recipe " + recipe);
    }

    private static Player operator(GameTestHelper helper, FormingBlockEntity press) {
        Player player = playerAt(helper, press);
        player.containerMenu = press.createMenu(1, player.getInventory(), player);
        return player;
    }

    private static Player playerAt(GameTestHelper helper, BlockEntity machine) {
        Player player = helper.makeMockPlayer();
        player.setPos(machine.getBlockPos().getX() + 0.5, machine.getBlockPos().getY() + 1.0, machine.getBlockPos().getZ() + 0.5);
        return player;
    }

    private static CompoundTag save(GameTestHelper helper, NativePowerBlockEntity machine) {
        return machine.saveWithFullMetadata();
    }

    private static NativePowerBlockEntity restore(GameTestHelper helper, NativePowerBlockEntity old, CompoundTag saved) {
        BlockEntity loaded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(loaded instanceof NativePowerBlockEntity, "The real native-power BE decodes its saved payload");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        return (NativePowerBlockEntity) loaded;
    }

    private static void tick(GameTestHelper helper, NativePowerBlockEntity machine) {
        NativePowerBlockEntity.serverTick(helper.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, path);
    }
}
