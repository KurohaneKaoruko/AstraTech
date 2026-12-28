package org.astratech.gametest;

import java.util.List;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.JawCrusherStructure;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.uraniumfuel.UraniumFuelContent;
import org.astratech.content.uraniumfuel.UraniumFuelMaterials;
import org.astratech.material.MaterialLedger;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class JawCrusherModuleGameTests {
    private static final ResourceLocation QUARTZ_RECIPE = id("quartz_ore_jaw_crushing");
    private static final ResourceLocation HALITE_RECIPE = id("halite_ore_jaw_crushing");
    private static final ResourceLocation MASS_CONSERVATION = id("mass_conservation");
    private static final BlockPos SOUTH_CONTROLLER = new BlockPos(3, 2, 6);

    private static final String[][] LAYERS = {
            {"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
            {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"},
            {".....", ".FhF.", ".....", ".....", "....."}
    };

    private JawCrusherModuleGameTests() {
    }

    @GameTest(template = "empty")
    public static void carbonatedLimeMortarFormsTheCompleteCrusherFoundation(GameTestHelper helper) {
        JawCrusherBlockEntity crusher = buildCrusher(helper, SOUTH_CONTROLLER, Direction.SOUTH);
        for (int depth = 0; depth < 5; depth++) {
            for (int right = -2; right <= 2; right++) {
                helper.setBlock(local(SOUTH_CONTROLLER, Direction.SOUTH, right, -1, depth),
                        org.astratech.content.chemistry.ChemistryContent.CARBONATED_LIME_MORTAR.get());
            }
        }
        helper.assertTrue(crusher.structureInspection().formed(),
                "All 25 foundation cells may use the actual cured lime mortar product");
        BlockPos base = local(SOUTH_CONTROLLER, Direction.SOUTH, 0, -1, 2);
        helper.setBlock(base, Blocks.SAND);
        helper.assertTrue(!crusher.structureInspection().formed(),
                "Loose sand cannot replace a bonded foundation cell");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void documentedCrusherFormsAndDiagnosticsRejectBadPartsAndOccupiedAir(GameTestHelper helper) {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            clearCrusherFootprint(helper);
            BlockPos controller = controllerFor(facing);
            JawCrusherBlockEntity crusher = buildCrusher(helper, controller, facing);
            BlockPos absoluteController = helper.absolutePos(controller);

            ProcessingStructure.Inspection formed = JawCrusherStructure.inspect(
                    helper.getLevel(), absoluteController, facing);
            helper.assertTrue(formed.formed() && formed.failure() == ProcessingStructure.Failure.FORMED,
                    "The documented 5x5x3 crusher must form facing " + facing);
            helper.assertTrue(crusher.structureInspection().formed()
                            && crusher.status() == JawCrusherBlockEntity.JawCrusherStatus.WAITING_FOR_FEED,
                    "The live controller must report its complete empty crusher facing " + facing);

            BlockPos leftJaw = local(controller, facing, -1, 0, 2);
            Direction wrongJawFacing = facing.getClockWise().getClockWise();
            helper.setBlock(leftJaw, MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState()
                    .setValue(CrusherJawBlock.FACING, wrongJawFacing));
            assertMissing(helper, crusher, absoluteController, facing, leftJaw,
                    "An outward-facing jaw plate must be rejected");
            helper.setBlock(leftJaw, stateFor('J', facing, -1));

            BlockPos hopper = local(controller, facing, 0, 2, 3);
            helper.setBlock(hopper, Blocks.AIR);
            assertMissing(helper, crusher, absoluteController, facing, hopper,
                    "A missing feed hopper must be rejected");
            helper.setBlock(hopper, MineralProcessingContent.FEED_HOPPER.get());

            BlockPos requiredAir = local(controller, facing, 0, 0, 2);
            helper.setBlock(requiredAir, Blocks.STONE);
            assertMissing(helper, crusher, absoluteController, facing, requiredAir,
                    "A block occupying a documented air cell must be rejected");
            helper.setBlock(requiredAir, Blocks.AIR);
            helper.assertTrue(JawCrusherStructure.inspect(helper.getLevel(), absoluteController, facing).formed(),
                    "Removing the obstruction must restore the crusher facing " + facing);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void calibratedGeologyOresUseTheirOwnLinkedProcesses(GameTestHelper helper) {
        JawCrusherBlockEntity crusher = buildCrusher(helper, SOUTH_CONTROLLER, Direction.SOUTH);
        ItemStack quartzOre = GeologyContent.QUARTZ_ORE_ITEM.toStack();
        ItemStack haliteOre = GeologyContent.HALITE_ORE_ITEM.toStack();
        ItemStack uraniniteOre = UraniumFuelContent.URANINITE_ORE_ITEM.toStack();

        var recipes = MineralProcessingContent.recipes();
        ResourceLocation uraniniteRecipe = UraniumFuelMaterials.id("uraninite_ore_jaw_crushing");
        var lodes = org.astratech.content.geology.ores.MineralDeposits.deposits();
        helper.assertTrue(recipes.size() == 4 + lodes.size()
                        + org.astratech.content.geology.NaturalFeedstockProcessing.feedstocks().size() && lodes.stream().allMatch(rock ->
                        MineralProcessingContent.findRecipe(rock.stack()).orElseThrow().id().equals(id(rock.block() + "_jaw_crushing")))
                        && !recipes.containsKey(id("calcite_gravity_beneficiation"))
                        && recipes.containsKey(QUARTZ_RECIPE) && recipes.containsKey(HALITE_RECIPE)
                        && recipes.containsKey(id("cassiterite_ore_jaw_crushing"))
                        && recipes.containsKey(uraniniteRecipe),
                "The calibrated geology routes remain distinct after duplicate calcite processing is removed");
        helper.assertTrue(MineralProcessingContent.findRecipe(quartzOre).orElseThrow().id().equals(QUARTZ_RECIPE)
                        && MineralProcessingContent.findRecipe(haliteOre).orElseThrow().id().equals(HALITE_RECIPE)
                        && MineralProcessingContent.findRecipe(uraniniteOre).orElseThrow().id().equals(uraniniteRecipe),
                "Each calibrated geology ore must resolve to its own process");
        helper.assertTrue(MineralProcessingContent.findRecipe(new ItemStack(Items.CALCITE)).isEmpty(),
                "Pure vanilla calcite must use the lime kiln directly without an unnecessary beneficiation step");

        for (ItemStack ore : List.of(quartzOre, haliteOre, uraniniteOre)) {
            helper.assertTrue(crusher.acceptsInput(ore),
                    "An explicitly calibrated geology item may enter the crusher: " + ore);
            helper.assertTrue(crusher.automationInventory().insertItem(JawCrusherBlockEntity.INPUT,
                            ore.copy(), false).isEmpty(),
                    "The explicitly calibrated geology item must be accepted by the input handler");
            helper.assertTrue(crusher.status() == JawCrusherBlockEntity.JawCrusherStatus.READY
                            && crusher.progress() == 0,
                    "A linked geology ore must report ready without advancing until worked: " + ore);
            crusher.menuInventory().setStackInSlot(JawCrusherBlockEntity.INPUT, ItemStack.EMPTY);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void realOffhandCrankPausesAtomicallyWhenTheSecondProductCannotFit(GameTestHelper helper) {
        JawCrusherBlockEntity crusher = buildCrusher(helper, SOUTH_CONTROLLER, Direction.SOUTH);
        ItemStack feed = GeologyContent.QUARTZ_ORE_ITEM.toStack();
        MaterialLedger inputLedger = MaterialStackPacking.readCanonicalStack(feed);
        MineralProcessingRecipe recipe = MineralProcessingContent.findRecipe(feed).orElseThrow();
        List<ItemStack> expectedProducts = recipe.products();
        helper.assertTrue(expectedProducts.size() == 2 && recipe.definition().durationTicks()
                        == JawCrusherBlockEntity.STROKES_PER_BATCH,
                "The linked quartz batch must declare its two complete mineral/gangue products and crusher stroke duration");

        Advancement completion = helper.getLevel().getServer().getAdvancements().getAdvancement(MASS_CONSERVATION);
        helper.assertTrue(completion != null && completion.getCriteria().containsKey("completed"),
                "The material-conservation completion criterion must be loaded");

        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            player.setPos(helper.absolutePos(SOUTH_CONTROLLER).getX() + 0.5,
                    helper.absolutePos(SOUTH_CONTROLLER).getY() + 0.5,
                    helper.absolutePos(SOUTH_CONTROLLER).getZ() + 1.5);
            helper.assertTrue(!player.getAdvancements().getOrStartProgress(completion).isDone(),
                    "A new test player must not start with the completed refining criterion");

            player.setItemSlot(EquipmentSlot.OFFHAND, FormingTools.FORMING_CRANK.toStack());
            helper.assertTrue(FormingTools.strokeMultiplier(player.getOffhandItem()) == 2,
                    "The real server player's exact forming crank must provide two strokes per interaction");
            player.getInventory().setItem(0, feed.copy());
            BlockPos controller = crusher.getBlockPos();
            var hit = new BlockHitResult(controller.getCenter(), Direction.SOUTH, controller, false);
            Runnable click = () -> helper.assertTrue(player.gameMode.useItemOn(player, helper.getLevel(),
                    player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction(),
                    "The placed controller must handle the main-hand click with the crank in the other hand");
            click.run();
            helper.assertTrue(player.getMainHandItem().isEmpty()
                            && ItemStack.matches(feed, crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT)),
                    "Player insertion must move the calibrated quartz feed into the crusher");

            for (int interaction = 0; interaction < 23; interaction++) {
                click.run();
            }
            helper.assertTrue(crusher.progress() == 46
                            && ItemStack.matches(feed, crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT)),
                    "Twenty-three crank interactions must preserve the feed at 46 of 48 strokes");

            ItemStack blocker = new ItemStack(Items.COBBLESTONE, 64);
            for (int slot = JawCrusherBlockEntity.OUTPUT_START + 1;
                 slot < JawCrusherBlockEntity.INVENTORY_SLOTS; slot++) {
                crusher.menuInventory().setStackInSlot(slot, blocker.copy());
            }
            click.run();
            helper.assertTrue(crusher.status() == JawCrusherBlockEntity.JawCrusherStatus.OUTPUT_BLOCKED
                            && crusher.progress() == 46,
                    "When only one product slot is free, the blocked second product must hold progress at 46");
            helper.assertTrue(ItemStack.matches(feed,
                            crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT))
                            && crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.OUTPUT_START).isEmpty(),
                    "A failed complete-output preflight must not consume feed or partially write products");
            for (int slot = JawCrusherBlockEntity.OUTPUT_START + 1;
                 slot < JawCrusherBlockEntity.INVENTORY_SLOTS; slot++) {
                helper.assertTrue(ItemStack.matches(blocker, crusher.menuInventory().getStackInSlot(slot)),
                        "The failed product preflight must leave blocked output slot " + slot + " unchanged");
            }

            crusher.menuInventory().setStackInSlot(JawCrusherBlockEntity.OUTPUT_START + 1, ItemStack.EMPTY);
            click.run();
            helper.assertTrue(crusher.progress() == JawCrusherBlockEntity.STROKES_PER_BATCH
                            && ItemStack.matches(feed,
                            crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT)),
                    "Restoring the second output slot must resume the saved batch and finish its required strokes");
            click.run();
            helper.assertTrue(crusher.progress() == 0
                            && crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT).isEmpty(),
                    "The following crank interaction must atomically commit products and consume the reserved feed");
            MaterialLedger actualOutput = MaterialLedger.EMPTY;
            for (int index = 0; index < expectedProducts.size(); index++) {
                ItemStack output = crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.OUTPUT_START + index);
                helper.assertTrue(!output.isEmpty(), "Committed recipe product " + index + " must be present");
                actualOutput = actualOutput.plus(MaterialStackPacking.readCanonicalStack(output));
                helper.assertTrue(ItemStack.matches(expectedProducts.get(index), output),
                        "The committed product stack must match registered recipe output " + index);
            }
            MaterialLedger declaredOutput = recipe.definition().outputs().stream()
                    .reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
            helper.assertTrue(declaredOutput.elementalComposition().equals(inputLedger.elementalComposition())
                            && actualOutput.elementalComposition().equals(inputLedger.elementalComposition()),
                    "The explicit quartz separation must conserve every elemental amount across its identity-changing products");
            helper.assertTrue(player.getAdvancements().getOrStartProgress(completion).isDone(),
                    "Only the completed machine batch may award the material-conservation criterion");
            helper.assertTrue(FormingTools.strokeMultiplier(player.getOffhandItem()) == 2,
                    "Using the crusher must leave the real player's forming crank reusable");
        }
        helper.succeed();
    }

    static JawCrusherBlockEntity buildCrusher(GameTestHelper helper, BlockPos controller, Direction facing) {
        for (int depth = 0; depth < 5; depth++) {
            for (int right = -2; right <= 2; right++) {
                helper.setBlock(local(controller, facing, right, -1, depth), Blocks.COBBLESTONE);
            }
        }
        for (int up = 0; up < LAYERS.length; up++) {
            for (int row = 0; row < LAYERS[up].length; row++) {
                int depth = 4 - row;
                for (int column = 0; column < LAYERS[up][row].length(); column++) {
                    int right = column - 2;
                    helper.setBlock(local(controller, facing, right, up, depth),
                            stateFor(LAYERS[up][row].charAt(column), facing, right));
                }
            }
        }
        JawCrusherBlockEntity crusher = org.astratech.gametest.TestStackData.getBlockEntity(helper, controller);
        helper.assertTrue(crusher != null, "The documented controller must create its block entity");
        return crusher;
    }

    private static BlockState stateFor(char part, Direction facing, int right) {
        return switch (part) {
            case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get().defaultBlockState();
            case 'J' -> MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState()
                    .setValue(CrusherJawBlock.FACING,
                            right < 0 ? facing.getClockWise() : facing.getCounterClockWise());
            case 'S' -> MineralProcessingContent.SIZING_SCREEN.get().defaultBlockState();
            case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
            case 'h' -> MineralProcessingContent.FEED_HOPPER.get().defaultBlockState();
            case 'f' -> MineralProcessingContent.FINE_CHUTE.get().defaultBlockState();
            case 'c' -> MineralProcessingContent.COARSE_CHUTE.get().defaultBlockState();
            case 'C' -> MineralProcessingContent.HAND_JAW_CRUSHER.get().defaultBlockState()
                    .setValue(JawCrusherBlock.FACING, facing);
            case '.' -> Blocks.AIR.defaultBlockState();
            default -> throw new IllegalArgumentException("Unknown crusher fixture character: " + part);
        };
    }

    private static void assertMissing(GameTestHelper helper, JawCrusherBlockEntity crusher,
                                      BlockPos absoluteController, Direction facing, BlockPos expectedRelative,
                                      String message) {
        BlockPos expectedWorld = helper.absolutePos(expectedRelative);
        ProcessingStructure.Inspection inspection = JawCrusherStructure.inspect(
                helper.getLevel(), absoluteController, facing);
        helper.assertTrue(!inspection.formed()
                        && inspection.failure() == ProcessingStructure.Failure.MISSING_COMPONENT
                        && inspection.position().equals(expectedWorld),
                message + " at " + expectedWorld + "; got " + inspection.failure() + " at " + inspection.position());
        ProcessingStructure.Inspection controllerInspection = crusher.structureInspection();
        helper.assertTrue(!controllerInspection.formed()
                        && controllerInspection.position().equals(expectedWorld)
                        && crusher.status() == JawCrusherBlockEntity.JawCrusherStatus.INCOMPLETE_STRUCTURE,
                "The live controller must expose the same structural diagnostic");
    }

    private static void clearCrusherFootprint(GameTestHelper helper) {
        for (int x = 1; x <= 6; x++) {
            for (int y = 1; y <= 4; y++) {
                for (int z = 1; z <= 6; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
    }

    private static BlockPos controllerFor(Direction facing) {
        return switch (facing) {
            case NORTH -> new BlockPos(3, 2, 2);
            case SOUTH -> SOUTH_CONTROLLER;
            case EAST -> new BlockPos(6, 2, 3);
            case WEST -> new BlockPos(2, 2, 3);
            default -> throw new IllegalArgumentException("Crusher facing must be horizontal: " + facing);
        };
    }

    private static BlockPos local(BlockPos controller, Direction facing, int right, int up, int depth) {
        return controller.relative(facing.getClockWise(), right).above(up)
                .relative(facing.getOpposite(), depth);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
