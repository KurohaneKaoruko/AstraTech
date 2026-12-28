package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.uraniumfuel.UraniumBeneficiationProcess;
import org.astratech.content.uraniumfuel.UraniumFuelContent;
import org.astratech.content.uraniumfuel.UraniumFuelMaterials;
import org.astratech.content.uraniumfuel.UraniumSeparationBenchBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class UraniumProcessingRouteGameTests {
    private static final BlockPos CONTROLLER = new BlockPos(3, 2, 6);
    private static final BlockPos BENCH = new BlockPos(6, 1, 6);
    private static final String[][] LAYERS = {
            {"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
            {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"},
            {".....", ".FhF.", ".....", ".....", "....."}
    };

    private UraniumProcessingRouteGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 85)
    public static void minedUraniumPassesThroughDocumentedCrusherAndGravityBench(GameTestHelper helper) {
        BlockPos source = new BlockPos(6, 1, 1);
        helper.setBlock(source, UraniumFuelContent.URANINITE_ORE.get());
        Player player = helper.makeMockPlayer();
        List<ItemStack> drops = Block.getDrops(helper.getBlockState(source), helper.getLevel(),
                helper.absolutePos(source), null, player, new ItemStack(Items.IRON_PICKAXE));
        helper.assertTrue(drops.size() == 1 && drops.get(0).getCount() == 1
                        && drops.get(0).is(UraniumFuelContent.URANINITE_ORE_ITEM.get()),
                "The real source loot must yield exactly one calibrated uranium ore batch");
        JawCrusherBlockEntity crusher = buildCrusher(helper);
        helper.assertTrue(crusher.structureInspection().formed(),
                "The booklet's complete crusher layout must form around its controller");
        player.setItemInHand(InteractionHand.MAIN_HAND, drops.get(0).copy());
        player.setItemInHand(InteractionHand.OFF_HAND, FormingTools.FORMING_CRANK.toStack());
        crusher.insertFromPlayer(player, player.getMainHandItem());
        helper.assertTrue(player.getMainHandItem().isEmpty(), "Player insertion must transfer the actual mined feed");
        for (int use = 0; use < 24; use++) crusher.stroke(player);
        helper.assertTrue(crusher.progress() == 48
                        && crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT).getCount() == 1
                        && crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.OUTPUT_START).isEmpty(),
                "Twenty-four real crank uses reach 48 work while preserving the uncommitted ore");
        crusher.stroke(player);
        helper.assertTrue(crusher.progress() == 0
                        && crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT).isEmpty()
                        && ItemStack.matches(crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.OUTPUT_START),
                                UraniumFuelMaterials.crushedPacket()),
                "The twenty-fifth crank use must commit the exact complete crushed packet");
        crusher.collect(player);
        helper.assertTrue(ItemStack.matches(player.getMainHandItem(), UraniumFuelMaterials.crushedPacket()),
                "Collecting must transfer the actual crushed batch into the player's empty hand");
        helper.setBlock(BENCH, UraniumFuelContent.SEPARATION_BENCH.get());
        UraniumSeparationBenchBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH);
        BlockPos absolute = helper.absolutePos(BENCH);
        player.setPos(absolute.getX() + 0.5, absolute.getY() + 1, absolute.getZ() + 0.5);
        bench.interact(player, player.getMainHandItem());
        helper.assertTrue(player.getMainHandItem().isEmpty(),
                "The same collected packet must move into the separation bench");
        bench.stroke(player);
        for (int stroke = 1; stroke < UraniumBeneficiationProcess.STROKES; stroke++) {
            int expected = stroke + 1;
            helper.runAfterDelay(stroke * UraniumSeparationBenchBlockEntity.STROKE_INTERVAL, () -> {
                bench.stroke(player);
                if (expected != UraniumBeneficiationProcess.STROKES) return;
                ItemStack concentrate = bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.CONCENTRATE);
                ItemStack tailings = bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.TAILINGS);
                helper.assertTrue(bench.items().getStackInSlot(UraniumSeparationBenchBlockEntity.INPUT).isEmpty()
                                && ItemStack.matches(concentrate, UraniumFuelMaterials.concentratePacket())
                                && ItemStack.matches(tailings, UraniumFuelMaterials.tailingsPacket()),
                        "The complete route must emit exactly its registered concentrate and complete tailings");
                MaterialProcessAudit.requireConserved(UraniumFuelMaterials.sourceLedger(), List.of(
                                ImpurityMaterials.requireContents(concentrate), ImpurityMaterials.requireContents(tailings)),
                        MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
                helper.succeed();
            });
        }
    }

    @GameTest(template = "empty")
    public static void uraniumBookletHasUniqueRecipeAndPreservesItsConstructionMass(GameTestHelper helper) {
        var manager = helper.getLevel().getRecipeManager();
        ResourceLocation bookletId = UraniumFuelMaterials.id("uranium_processing_notes");
        if (!org.astratech.content.documentation.GuideBooks.hasPatchouli()) {
            helper.assertTrue(manager.byKey(bookletId).isEmpty(),
                    "The Patchouli-only uranium booklet recipe must be absent when Patchouli is not installed");
            helper.succeed();
            return;
        }
        ItemStack paper = new ItemStack(Items.PAPER);
        ItemStack clay = new ItemStack(Items.CLAY_BALL);
        CraftingInput input = CraftingInput.of(3, 2,
                List.of(paper, paper.copy(), paper.copy(), paper.copy(), clay, ItemStack.EMPTY));
        var found = manager.getRecipeFor(RecipeType.CRAFTING, input, helper.getLevel()).orElseThrow();
        helper.assertTrue(found.getId().equals(bookletId),
                "Four paper and one clay ball must select the independent uranium booklet");
        ItemStack book = found.assemble(input, helper.getLevel().registryAccess());
        var contents = TestStackData.writtenBookPages(book);
        helper.assertTrue(org.astratech.content.documentation.GuideBooks.isCurrentReader(book) && book.getCount() == 1
                        && contents.size() == 20
                        && MaterialProfiles.require(book).equals(MaterialProfiles.require(paper).times(4)
                                .plus(MaterialProfiles.require(clay))),
                "The twenty-page booklet must preserve every input's exact integer material content");
        helper.succeed();
    }

    private static JawCrusherBlockEntity buildCrusher(GameTestHelper helper) {
        for (int depth = 0; depth < 5; depth++) {
            for (int right = -2; right <= 2; right++) {
                helper.setBlock(local(right, -1, depth), Blocks.COBBLESTONE);
            }
        }
        for (int up = 0; up < LAYERS.length; up++) {
            for (int row = 0; row < 5; row++) {
                for (int column = 0; column < 5; column++) {
                    int right = column - 2;
                    helper.setBlock(local(right, up, 4 - row), stateFor(LAYERS[up][row].charAt(column), right));
                }
            }
        }
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, CONTROLLER);
    }

    private static BlockPos local(int right, int up, int depth) {
        return CONTROLLER.relative(Direction.WEST, right).above(up).relative(Direction.NORTH, depth);
    }

    private static BlockState stateFor(char part, int right) {
        return switch (part) {
            case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get().defaultBlockState();
            case 'J' -> MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState()
                    .setValue(CrusherJawBlock.FACING, right < 0 ? Direction.WEST : Direction.EAST);
            case 'S' -> MineralProcessingContent.SIZING_SCREEN.get().defaultBlockState();
            case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
            case 'h' -> MineralProcessingContent.FEED_HOPPER.get().defaultBlockState();
            case 'f' -> MineralProcessingContent.FINE_CHUTE.get().defaultBlockState();
            case 'c' -> MineralProcessingContent.COARSE_CHUTE.get().defaultBlockState();
            case 'C' -> MineralProcessingContent.HAND_JAW_CRUSHER.get().defaultBlockState()
                    .setValue(JawCrusherBlock.FACING, Direction.SOUTH);
            case '.' -> Blocks.AIR.defaultBlockState();
            default -> throw new IllegalArgumentException("Unknown booklet crusher part: " + part);
        };
    }
}
