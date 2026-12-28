package org.astratech.content.chemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.registry.ModContent;

/**
 * Player-built first-stage lime kiln: a 3 by 3 footprint, four blocks high, with two side fireboxes and a capped
 * gas hood. The controller sits in the middle of the front wall at the firebox level and defines local orientation.
 * Later automation may use the controller's inventory interface, but construction and this full structure check stay
 * the early-game player's responsibility; an integrated machine must not stand in for these blocks.
 */
public final class CalciteLimeKilnStructure {
    private static final Component COBBLESTONE = Component.literal("cobblestone");
    private static final Component REFRACTORY = Component.literal("kiln bricks");
    private static final Component LIT_OR_UNLIT_CAMPFIRE = Component.literal("campfire");
    private static final Component CAPTURE_HOOD = Component.literal("lime kiln gas hood");

    private CalciteLimeKilnStructure() {
    }

    public static ProcessingStructure.Inspection inspect(Level level, BlockPos controller, Direction front) {
        return ProcessingStructure.inspect(level, controller, front, requirements());
    }

    public static boolean hasHeat(Level level, BlockPos controller, Direction front) {
        return isLitCampfire(level, cell(controller, front, 1, 0, 1))
                && isLitCampfire(level, cell(controller, front, -1, 0, 1));
    }

    /** Feed and canonical product stacks use the front controller inventory. */
    public static BlockPos feedPort(BlockPos controller, Direction front) {
        return controller;
    }

    public static BlockPos solidDrawPort(BlockPos controller, Direction front) {
        return controller;
    }

    /** Centre of the upper gas hood. The hood is a flue endpoint, not an inventory or a source of captured gas. */
    public static BlockPos carbonDioxideHood(BlockPos controller, Direction front) {
        return cell(controller, front, 0, 2, 1);
    }

    private static List<ProcessingStructure.Requirement> requirements() {
        List<ProcessingStructure.Requirement> result = new ArrayList<>(35);

        // Layer 0: cobblestone foundation.
        for (int depth = 0; depth <= 2; depth++) {
            for (int right = -1; right <= 1; right++) {
                result.add(block(right, -1, depth, Blocks.COBBLESTONE, COBBLESTONE));
            }
        }

        // Layer 1: firebox. The controller replaces the south-centre stone; two campfires heat the shaft.
        for (int right = -1; right <= 1; right++) {
            result.add(block(right, 0, 2, Blocks.COBBLESTONE, COBBLESTONE));
        }
        result.add(block(1, 0, 1, Blocks.CAMPFIRE, LIT_OR_UNLIT_CAMPFIRE));
        result.add(ProcessingStructure.Requirement.air(0, 0, 1));
        result.add(block(-1, 0, 1, Blocks.CAMPFIRE, LIT_OR_UNLIT_CAMPFIRE));
        result.add(block(1, 0, 0, Blocks.COBBLESTONE, COBBLESTONE));
        result.add(block(-1, 0, 0, Blocks.COBBLESTONE, COBBLESTONE));

        // Layer 2: refractory calcining shaft with a clear central gas path.
        for (int right = -1; right <= 1; right++) {
            result.add(block(right, 1, 2, ModContent.KILN_BRICKS.get(), REFRACTORY));
            result.add(block(right, 1, 0, ModContent.KILN_BRICKS.get(), REFRACTORY));
        }
        result.add(block(1, 1, 1, ModContent.KILN_BRICKS.get(), REFRACTORY));
        result.add(ProcessingStructure.Requirement.air(0, 1, 1));
        result.add(block(-1, 1, 1, ModContent.KILN_BRICKS.get(), REFRACTORY));

        // Layer 3: stone cap, leaving only the gas hood at the top of the flue.
        for (int right = -1; right <= 1; right++) {
            result.add(block(right, 2, 2, Blocks.COBBLESTONE, COBBLESTONE));
            result.add(block(right, 2, 0, Blocks.COBBLESTONE, COBBLESTONE));
        }
        result.add(block(1, 2, 1, Blocks.COBBLESTONE, COBBLESTONE));
        result.add(new ProcessingStructure.Requirement(new ProcessingStructure.Offset(0, 2, 1),
                state -> state.is(ChemistryContent.LIME_KILN_GAS_HOOD.get()), CAPTURE_HOOD));
        result.add(block(-1, 2, 1, Blocks.COBBLESTONE, COBBLESTONE));
        return List.copyOf(result);
    }

    private static ProcessingStructure.Requirement block(int right, int up, int depth,
                                                          net.minecraft.world.level.block.Block block,
                                                          Component expected) {
        return ProcessingStructure.Requirement.block(right, up, depth, block, expected);
    }

    private static BlockPos cell(BlockPos controller, Direction front, int right, int up, int depth) {
        return controller.relative(front.getClockWise(), right).above(up).relative(front.getOpposite(), depth);
    }

    private static boolean isLitCampfire(Level level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        return state.is(Blocks.CAMPFIRE) && state.getValue(CampfireBlock.LIT);
    }
}
