package org.astratech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.kiln.KilnBlock;
import org.astratech.content.kiln.KilnStructure;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class KilnStructureDiagnosticsGameTests {
    private static final BlockPos CENTER = new BlockPos(3, 2, 3);
    private static final String[][] LAYERS = {
            {"BBB", "BBB", "BBB"},
            {"BBB", "B.B", "BBB"},
            {"BBB", "B.B", "BBB"}
    };

    private KilnStructureDiagnosticsGameTests() {
    }

    @GameTest(template = "empty")
    public static void completeKilnFormsInEveryHorizontalDirection(GameTestHelper helper) {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockPos controller = build(helper, facing);
            KilnStructure.Inspection inspection = KilnStructure.inspect(helper.getLevel(), controller, facing);
            helper.assertTrue(inspection.formed() && inspection.failure() == KilnStructure.Failure.FORMED,
                    "The three-layer fixture must form facing " + facing);
            helper.assertTrue(inspection.position().equals(controller), "A formed inspection identifies its controller");
            helper.assertTrue(KilnStructure.isFormed(helper.getLevel(), controller, facing),
                    "Existing callers must see the same formed result");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void firstLiningErrorHasWorldCoordinatesInEveryDirection(GameTestHelper helper) {
        BlockPos firstFloorHole = CENTER.offset(-1, -1, -1);
        BlockPos secondFloorHole = CENTER.offset(1, -1, 1);
        BlockPos roofHole = CENTER.offset(-1, 1, -1);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockPos controller = build(helper, facing);
            helper.setBlock(roofHole, Blocks.AIR);
            helper.setBlock(secondFloorHole, Blocks.AIR);
            helper.setBlock(firstFloorHole, Blocks.AIR);
            assertFailure(helper, controller, facing, KilnStructure.Failure.MISSING_LINING, firstFloorHole);
            helper.setBlock(firstFloorHole, ModContent.KILN_BRICKS.get());
            assertFailure(helper, controller, facing, KilnStructure.Failure.MISSING_LINING, secondFloorHole);
            helper.setBlock(secondFloorHole, ModContent.KILN_BRICKS.get());
            assertFailure(helper, controller, facing, KilnStructure.Failure.MISSING_LINING, roofHole);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void chamberAndTopFlueHaveDistinctFailuresInEveryDirection(GameTestHelper helper) {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockPos controller = build(helper, facing);
            helper.setBlock(CENTER, Blocks.STONE);
            helper.setBlock(CENTER.above(), ModContent.KILN_BRICKS.get());
            assertFailure(helper, controller, facing, KilnStructure.Failure.BLOCKED_CHAMBER, CENTER);
            helper.setBlock(CENTER, Blocks.AIR);
            assertFailure(helper, controller, facing, KilnStructure.Failure.BLOCKED_FLUE, CENTER.above());
            helper.setBlock(CENTER.above(), Blocks.AIR);
            helper.assertTrue(KilnStructure.isFormed(helper.getLevel(), controller, facing),
                    "Clearing both distinct air cells must restore the kiln facing " + facing);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aSecondControllerCannotReplaceLining(GameTestHelper helper) {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockPos controller = build(helper, facing);
            BlockPos extraController = CENTER.relative(facing.getOpposite());
            helper.setBlock(extraController, ModContent.REDUCTION_KILN.get().defaultBlockState()
                    .setValue(KilnBlock.FACING, facing.getOpposite()));
            assertFailure(helper, controller, facing, KilnStructure.Failure.MISSING_LINING, extraController);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void inspectingUnloadedCellsDoesNotLoadChunks(GameTestHelper helper) {
        var level = helper.getLevel();
        var chunks = level.getChunkSource();
        BlockPos center = new BlockPos(1_000_008, helper.absolutePos(CENTER).getY(), 1_000_008);
        // Other fixtures may load this region. Query only; never load or unload a chunk
        // to establish the probe. Each candidate keeps the whole kiln inside one chunk.
        for (int attempt = 0; attempt < 128 && level.hasChunkAt(center.offset(-1, -1, -1)); attempt++) {
            center = center.offset(16, 0, 0);
        }
        BlockPos firstCell = center.offset(-1, -1, -1);
        helper.assertTrue(!level.hasChunkAt(firstCell), "The remote probe must start in an unloaded chunk");
        int loadedBefore = chunks.getLoadedChunksCount();
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockPos controller = center.relative(facing);
            KilnStructure.Inspection inspection = KilnStructure.inspect(level, controller, facing);
            helper.assertTrue(!inspection.formed() && inspection.failure() == KilnStructure.Failure.UNLOADED,
                    "Unknown cells must report unloaded, rather than missing lining");
            helper.assertTrue(inspection.position().equals(firstCell), "Unloaded diagnostic must identify its first world cell");
            helper.assertTrue(!KilnStructure.isFormed(level, controller, facing), "The compatibility method must also stop at unloaded cells");
        }
        helper.assertTrue(!level.hasChunkAt(firstCell), "Inspection must leave the remote chunk unloaded");
        helper.assertTrue(chunks.getLoadedChunksCount() == loadedBefore, "Inspection must not synchronously load neighboring chunks");
        helper.succeed();
    }

    private static BlockPos build(GameTestHelper helper, Direction facing) {
        for (int layer = 0; layer < LAYERS.length; layer++) {
            for (int row = 0; row < 3; row++) {
                for (int column = 0; column < 3; column++) {
                    helper.setBlock(CENTER.offset(column - 1, layer - 1, row - 1),
                            LAYERS[layer][row].charAt(column) == 'B' ? ModContent.KILN_BRICKS.get() : Blocks.AIR);
                }
            }
        }
        BlockPos controller = CENTER.relative(facing);
        helper.setBlock(controller, ModContent.REDUCTION_KILN.get().defaultBlockState().setValue(KilnBlock.FACING, facing));
        return helper.absolutePos(controller);
    }

    private static void assertFailure(GameTestHelper helper, BlockPos controller, Direction facing,
                                      KilnStructure.Failure expected, BlockPos relativeFailure) {
        KilnStructure.Inspection inspection = KilnStructure.inspect(helper.getLevel(), controller, facing);
        BlockPos worldFailure = helper.absolutePos(relativeFailure);
        helper.assertTrue(!inspection.formed() && inspection.failure() == expected,
                "Expected " + expected + " facing " + facing + ", got " + inspection.failure());
        helper.assertTrue(inspection.position().equals(worldFailure),
                "Diagnostic must report world coordinates " + worldFailure + ", got " + inspection.position());
        helper.assertTrue(!KilnStructure.isFormed(helper.getLevel(), controller, facing),
                "The compatibility method must reject the same broken structure");
        helper.assertTrue(inspection.message().getContents() instanceof TranslatableContents,
                "Player guidance must remain translatable on the client");
        Object[] coordinates = ((TranslatableContents) inspection.message().getContents()).getArgs();
        helper.assertTrue(coordinates.length == 3 && coordinates[0].equals(worldFailure.getX())
                        && coordinates[1].equals(worldFailure.getY()) && coordinates[2].equals(worldFailure.getZ()),
                "The player message must include the same exact world X, Y and Z");
    }
}
