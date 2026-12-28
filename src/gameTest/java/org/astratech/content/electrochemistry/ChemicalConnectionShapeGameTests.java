package org.astratech.content.electrochemistry;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryConnections.Status;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.registry.MaterialBlocks;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.DOWN;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class ChemicalConnectionShapeGameTests {
    private static final BlockPos P = new BlockPos(2, 2, 2);

    private static BlockState state(GameTestHelper h, BlockPos pos) {
        return h.getLevel().getBlockState(h.absolutePos(pos));
    }

    private static void place(GameTestHelper h, ServerPlayer player, BlockPos pos, Block block) {
        h.setBlock(pos.below(), Blocks.STONE);
        BlockPos support = h.absolutePos(pos.below());
        player.setPos(support.getCenter().add(0, 1, -2));
        var stack = new ItemStack(block);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
        h.assertTrue(!player.getAbilities().instabuild && ((BlockItem) stack.getItem()).place(
                new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit)).consumesAction() && stack.isEmpty()
                && state(h, pos).is(block), "Failed ordinary survival placement " + block);
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void legacyHeadRepairsItsVerticalSocketWhenFirstSidePipeIsFitted(GameTestHelper h) {
        var level = h.getLevel();
        for (boolean filter : new boolean[] { false, true }) {
            var body = ElectrochemistryMachineContent.block(filter ? Stage.PRECIPITATE_CALCITE : Stage.ABSORB_CARBON_DIOXIDE);
            h.setBlock(P.below(), body);
            var head = filter ? MaterialBlocks.FILTER_HOUSING.get() : MaterialBlocks.CHEMICAL_MANIFOLD.get();
            // Simulate the old property-free block after load, before any neighbour update.
            level.setBlock(h.absolutePos(P), head.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            check(h, P, 0);
            h.setBlock(P.east(), MaterialBlocks.CHEMICAL_MANIFOLD.get());
            check(h, P, 18);
            h.setBlock(P.east(), Blocks.AIR);
            check(h, P, 16);
            h.setBlock(P.below(), Blocks.AIR);
            check(h, P, 0);
            h.setBlock(P, Blocks.AIR);
        }
        h.succeed();
    }

    private static int mask(BlockState s) {
        return (s.getValue(NORTH) ? 1 : 0) | (s.getValue(EAST) ? 2 : 0) | (s.getValue(SOUTH) ? 4 : 0)
                | (s.getValue(WEST) ? 8 : 0) | (s.getValue(DOWN) ? 16 : 0);
    }

    private static void check(GameTestHelper h, BlockPos pos, int expected) {
        var s = state(h, pos);
        h.assertTrue(mask(s) == expected && !s.hasBlockEntity() && !s.canOcclude(), "Joint state " + s + " expected " + expected);
        var shape = s.getShape(h.getLevel(), h.absolutePos(pos));
        var bounds = shape.bounds();
        boolean filter = s.is(MaterialBlocks.FILTER_HOUSING.get());
        double top = filter ? 15 : Integer.bitCount(expected) == 1 && expected != 16 ? 16 : 13;
        h.assertTrue(bounds.minY == 0 && bounds.maxY * 16 == top && (bounds.minZ == 0) == ((expected & 1) != 0)
                && (bounds.maxX == 1) == ((expected & 2) != 0) && (bounds.maxZ == 1) == ((expected & 4) != 0)
                && (bounds.minX == 0) == ((expected & 8) != 0), "Joint outline mismatch " + s + " " + bounds);
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void placedFittingsFollowElbowsRemovalAndIndependentGasOutlets(GameTestHelper h) {
        Block manifold = MaterialBlocks.CHEMICAL_MANIFOLD.get();
        Block filter = MaterialBlocks.FILTER_HOUSING.get();
        h.setBlock(P.west(), ElectrochemistryMachineContent.block(Stage.PREPARE_BRINE));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            place(h, player, P, manifold);
            check(h, P, 8);
            place(h, player, P.south(), filter);
            check(h, P, 12);
            check(h, P.south(), 1);
            h.assertTrue(ElectrochemistryConnections.inspect(h.getLevel(), h.absolutePos(P.west()), Stage.PREPARE_BRINE)
                    == Status.READY, "Elbow does not feed its filter");
            h.setBlock(P.south().east(), filter);
            check(h, P.south(), 1);
            h.setBlock(P.south().east(), Blocks.AIR);
            h.setBlock(P.south(), Blocks.AIR);
            check(h, P, 8);
            h.setBlock(P.west(), Blocks.AIR);
            check(h, P, 0);
            h.setBlock(P.west(), ElectrochemistryMachineContent.block(Stage.ELECTROLYZE));
            check(h, P, 8);
            place(h, player, P.west().south(), manifold);
            check(h, P.west().south(), 1);
            h.assertTrue(ElectrochemistryConnections.inspect(h.getLevel(), h.absolutePos(P.west()), Stage.ELECTROLYZE)
                    == Status.READY, "Two independent gas vents must serve the cell");
            h.setBlock(P.above(), Blocks.STONE);
            check(h, P, 8);
            h.assertTrue(ElectrochemistryConnections.inspect(h.getLevel(), h.absolutePos(P.west()), Stage.ELECTROLYZE)
                    == Status.BLOCKED_VENT, "Obstructing an outlet must not fake a closed horizontal connection");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void towerHeadsKeepVerticalRegisterAcrossRotationAndMirror(GameTestHelper h) {
        for (Block block : new Block[]{MaterialBlocks.CHEMICAL_MANIFOLD.get(), MaterialBlocks.FILTER_HOUSING.get()}) {
            boolean filter = block == MaterialBlocks.FILTER_HOUSING.get();
            h.assertTrue(mask(block.defaultBlockState()) == 0 && block.getStateDefinition().getPossibleStates().size() == 32,
                    "Old property-free heads require an unconnected default");
            h.setBlock(P, block);
            for (Stage stage : Stage.values()) {
                h.setBlock(P.below(), ElectrochemistryMachineContent.block(stage));
                boolean lower = filter ? stage == Stage.PRECIPITATE_CALCITE : stage == Stage.ACID_DIGEST_CALCITE
                        || stage == Stage.ABSORB_CARBON_DIOXIDE || stage == Stage.CONCENTRATE_BRINE;
                check(h, P, lower ? 16 : 0);
                h.setBlock(P.below(), Blocks.AIR);
                check(h, P, 0);
                h.setBlock(P.east(), ElectrochemistryMachineContent.block(stage));
                check(h, P, stage == Stage.PREPARE_BRINE || !filter && stage == Stage.ELECTROLYZE ? 2 : 0);
                h.setBlock(P.east(), Blocks.AIR);
            }
            h.setBlock(P.below(), ElectrochemistryMachineContent.block(filter ? Stage.PRECIPITATE_CALCITE : Stage.CONCENTRATE_BRINE));
            h.setBlock(P.north(), MaterialBlocks.CHEMICAL_MANIFOLD.get());
            h.setBlock(P.east(), MaterialBlocks.CHEMICAL_MANIFOLD.get());
            check(h, P, 19);
            var s = state(h, P);
            h.assertTrue(mask(s.rotate(Rotation.CLOCKWISE_90)) == 22 && mask(s.rotate(Rotation.COUNTERCLOCKWISE_90)) == 25
                    && mask(s.rotate(Rotation.CLOCKWISE_180)) == 28 && mask(s.mirror(Mirror.LEFT_RIGHT)) == 22
                    && mask(s.mirror(Mirror.FRONT_BACK)) == 25, "Joint transforms must preserve the lower register " + s);
            h.setBlock(P.north(), Blocks.AIR);
            h.setBlock(P.east(), Blocks.AIR);
            h.setBlock(P.below(), Blocks.AIR);
            h.setBlock(P, Blocks.AIR);
        }
        h.succeed();
    }
}
