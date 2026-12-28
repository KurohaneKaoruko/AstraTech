package org.astratech.content.mineralprocessing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.chemistry.ChemistryContent;

/**
 * Hand-built 5x5x3 jaw crusher on a 5x5 cobblestone bed. Local depth zero is the front/controller row and
 * depth four is the rear row; right is clockwise from the controller's outward facing.
 *
 * <p>Layer 0, back to front: {@code FFFFF / F...F / FJ.JF / F.S.F / FfCcF}.
 * Layer 1: {@code FFFFF / FF.FF / F.D.F / F...F / F...F}.
 * Layer 2: {@code ..... / .FhF. / ..... / ..... / .....}.
 * F=frame, J=jaws, S=screen, f/c=fine/coarse chutes, C=controller, D=drive, h=hopper.
 * Every dot in these 5x5 layers is required to remain air, so the inspected pattern has no wildcards.
 */
public final class JawCrusherStructure {
    private static final Component FOUNDATION = Component.translatable(
            "message.astratech.mineral_processing.part.foundation");
    private static final Component FRAME = Component.translatable(
            "message.astratech.mineral_processing.part.frame");
    private static final Component LEFT_JAW = Component.translatable(
            "message.astratech.mineral_processing.part.left_jaw");
    private static final Component RIGHT_JAW = Component.translatable(
            "message.astratech.mineral_processing.part.right_jaw");
    private static final Component SCREEN = Component.translatable(
            "message.astratech.mineral_processing.part.screen");
    private static final Component FINE_CHUTE = Component.translatable(
            "message.astratech.mineral_processing.part.fine_chute");
    private static final Component COARSE_CHUTE = Component.translatable(
            "message.astratech.mineral_processing.part.coarse_chute");
    private static final Component DRIVE = Component.translatable(
            "message.astratech.mineral_processing.part.drive");
    private static final Component FEED_HOPPER = Component.translatable(
            "message.astratech.mineral_processing.part.feed_hopper");
    private static final Component CONTROLLER = Component.translatable("block.astratech.hand_jaw_crusher");

    private static final Map<Part, LocalPosition> COMPONENT_POSITIONS = componentPositions();

    private JawCrusherStructure() {
    }

    public enum Part {
        CONTROLLER,
        LEFT_JAW,
        RIGHT_JAW,
        SIZING_SCREEN,
        FINE_CHUTE,
        COARSE_CHUTE,
        DRIVE,
        FEED_HOPPER
    }

    /** Controller-local block coordinate: right, up, then depth behind the front-facing controller. */
    public record LocalPosition(int right, int up, int depth) {
        public BlockPos resolve(BlockPos controller, Direction facing) {
            if (controller == null || facing == null || !facing.getAxis().isHorizontal()) {
                throw new IllegalArgumentException("A crusher position needs a controller and horizontal facing");
            }
            return controller.relative(facing.getClockWise(), right).above(up)
                    .relative(facing.getOpposite(), depth);
        }
    }

    public static ProcessingStructure.Inspection inspect(Level level, BlockPos controller, Direction facing) {
        if (facing == null || !facing.getAxis().isHorizontal()) {
            return ProcessingStructure.inspect(level, controller, facing, List.of());
        }
        return ProcessingStructure.inspect(level, controller, facing, pattern(facing));
    }

    /** Immutable absolute positions for the named, non-repeated machine components. */
    public static Map<Part, BlockPos> componentPositions(BlockPos controller, Direction facing) {
        EnumMap<Part, BlockPos> result = new EnumMap<>(Part.class);
        COMPONENT_POSITIONS.forEach((part, position) -> result.put(part, position.resolve(controller, facing)));
        return Collections.unmodifiableMap(result);
    }

    private static List<ProcessingStructure.Requirement> pattern(Direction facing) {
        List<ProcessingStructure.Requirement> requirements = new ArrayList<>(100);

        // Foundation, y=-1: exactly 25 cobblestone blocks.
        for (int depth = 4; depth >= 0; depth--) {
            for (int right = -2; right <= 2; right++) {
                requirements.add(new ProcessingStructure.Requirement(new ProcessingStructure.Offset(right, -1, depth),
                        state -> state.is(Blocks.COBBLESTONE) || state.is(ChemistryContent.CARBONATED_LIME_MORTAR.get()),
                        FOUNDATION));
            }
        }

        // Layers 0-2: inspect every cell in the 5x5 volume, including each declared open cell.
        for (int up = 0; up <= 2; up++) {
            for (int depth = 4; depth >= 0; depth--) {
                for (int right = -2; right <= 2; right++) {
                    requirements.add(requirementAt(right, up, depth, facing));
                }
            }
        }
        return List.copyOf(requirements);
    }

    private static ProcessingStructure.Requirement requirementAt(int right, int up, int depth, Direction facing) {
        if (up == 0) {
            if (depth == 0) {
                if (right == 0) {
                    return block(right, up, depth, MineralProcessingContent.HAND_JAW_CRUSHER.get(), CONTROLLER);
                }
                if (right == -1) {
                    return block(right, up, depth, MineralProcessingContent.FINE_CHUTE.get(), FINE_CHUTE);
                }
                if (right == 1) {
                    return block(right, up, depth, MineralProcessingContent.COARSE_CHUTE.get(), COARSE_CHUTE);
                }
                return frame(right, up, depth);
            }
            if (depth == 1) {
                if (right == 0) {
                    return block(right, up, depth, MineralProcessingContent.SIZING_SCREEN.get(), SCREEN);
                }
                return isSide(right) ? frame(right, up, depth) : air(right, up, depth);
            }
            if (depth == 2) {
                if (right == -1) {
                    return directionalJaw(right, up, depth, facing.getClockWise(), LEFT_JAW);
                }
                if (right == 1) {
                    return directionalJaw(right, up, depth, facing.getCounterClockWise(), RIGHT_JAW);
                }
                return isSide(right) ? frame(right, up, depth) : air(right, up, depth);
            }
            if (depth == 3) {
                return isSide(right) ? frame(right, up, depth) : air(right, up, depth);
            }
            return frame(right, up, depth);
        }

        if (up == 1) {
            if (depth == 4) {
                return frame(right, up, depth);
            }
            if (depth == 3) {
                return Math.abs(right) == 1 || isSide(right) ? frame(right, up, depth) : air(right, up, depth);
            }
            if (depth == 2 && right == 0) {
                return block(right, up, depth, MineralProcessingContent.CRUSHER_DRIVE.get(), DRIVE);
            }
            return isSide(right) ? frame(right, up, depth) : air(right, up, depth);
        }

        if (depth == 3 && right == 0) {
            return block(right, up, depth, MineralProcessingContent.FEED_HOPPER.get(), FEED_HOPPER);
        }
        if (depth == 3 && Math.abs(right) == 1) {
            return frame(right, up, depth);
        }
        return air(right, up, depth);
    }

    private static boolean isSide(int right) {
        return Math.abs(right) == 2;
    }

    private static ProcessingStructure.Requirement frame(int right, int up, int depth) {
        return block(right, up, depth, MineralProcessingContent.CRUSHER_FRAME.get(), FRAME);
    }

    private static ProcessingStructure.Requirement block(int right, int up, int depth,
                                                           net.minecraft.world.level.block.Block block,
                                                           Component expected) {
        return ProcessingStructure.Requirement.block(right, up, depth, block, expected);
    }

    private static ProcessingStructure.Requirement air(int right, int up, int depth) {
        return new ProcessingStructure.Requirement(new ProcessingStructure.Offset(right, up, depth),
                net.minecraft.world.level.block.state.BlockState::isAir,
                Component.translatable("message.astratech.processing.structure.expected_air"));
    }

    private static ProcessingStructure.Requirement directionalJaw(int right, int up, int depth,
                                                                    Direction expectedFacing, Component expected) {
        DirectionProperty facingProperty = CrusherJawBlock.FACING;
        return new ProcessingStructure.Requirement(new ProcessingStructure.Offset(right, up, depth),
                state -> state.is(MineralProcessingContent.CRUSHER_JAW.get())
                        && state.getValue(facingProperty) == expectedFacing, expected);
    }

    private static Map<Part, LocalPosition> componentPositions() {
        EnumMap<Part, LocalPosition> positions = new EnumMap<>(Part.class);
        positions.put(Part.CONTROLLER, new LocalPosition(0, 0, 0));
        positions.put(Part.LEFT_JAW, new LocalPosition(-1, 0, 2));
        positions.put(Part.RIGHT_JAW, new LocalPosition(1, 0, 2));
        positions.put(Part.SIZING_SCREEN, new LocalPosition(0, 0, 1));
        positions.put(Part.FINE_CHUTE, new LocalPosition(-1, 0, 0));
        positions.put(Part.COARSE_CHUTE, new LocalPosition(1, 0, 0));
        positions.put(Part.DRIVE, new LocalPosition(0, 1, 2));
        positions.put(Part.FEED_HOPPER, new LocalPosition(0, 2, 3));
        return Collections.unmodifiableMap(positions);
    }
}
