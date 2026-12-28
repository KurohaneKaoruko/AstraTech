package org.astratech.content.processing;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Generated with the visible cuboids by workshop_models.py. Only rotated once, at class load. */
public final class WorkshopShapes {
    private WorkshopShapes() { }

    public static final class Horizontal {
        private final VoxelShape north, east, south, west;

        private Horizontal(VoxelShape first, VoxelShape... rest) {
            north = Shapes.or(first, rest);
            east = turn(north);
            south = turn(east);
            west = turn(south);
        }

        private static VoxelShape turn(VoxelShape source) {
            VoxelShape[] result = {Shapes.empty()};
            source.forAllBoxes((x, y, z, r, h, b) -> result[0] = Shapes.or(result[0], Shapes.box(1 - b, y, x, 1 - z, h, r)));
            return result[0];
        }

        public VoxelShape facing(Direction front) {
            return switch (front) {
                case EAST -> east;
                case SOUTH -> south;
                case WEST -> west;
                default -> north;
            };
        }
    }

    public static final VoxelShape CRUSHER_DRIVE = Shapes.or(
            Block.box(0, 0, 1, 16, 2, 15),
            Block.box(0, 2, 5, 16, 3, 14),
            Block.box(1, 3, 5, 4, 5, 14),
            Block.box(1, 5, 6, 4, 12, 13),
            Block.box(1, 12, 5, 4, 13, 14),
            Block.box(2, 13, 8, 3, 14, 11),
            Block.box(12, 3, 5, 15, 5, 14),
            Block.box(12, 5, 6, 15, 12, 13),
            Block.box(12, 12, 5, 15, 13, 14),
            Block.box(13, 13, 8, 14, 14, 11),
            Block.box(0, 7, 8, 1, 10, 11),
            Block.box(15, 7, 8, 16, 10, 11),
            Block.box(4, 7, 7, 6, 11, 12),
            Block.box(10, 7, 7, 12, 11, 12),
            Block.box(6, 6, 7, 10, 11, 12),
            Block.box(6, 5, 12, 10, 9, 14),
            Block.box(7, 8, 5, 9, 10, 7),
            Block.box(5, 3, 3, 11, 5, 5),
            Block.box(5, 13, 3, 11, 15, 5),
            Block.box(2, 6, 3, 4, 12, 5),
            Block.box(12, 6, 3, 14, 12, 5),
            Block.box(3, 4, 3, 5, 6, 5),
            Block.box(3, 12, 3, 5, 14, 5),
            Block.box(11, 4, 3, 13, 6, 5),
            Block.box(11, 12, 3, 13, 14, 5),
            Block.box(7, 5, 3, 9, 7, 5),
            Block.box(7, 11, 3, 9, 13, 5),
            Block.box(4, 8, 3, 6, 10, 5),
            Block.box(10, 8, 3, 12, 10, 5),
            Block.box(6, 7, 2, 10, 11, 5),
            Block.box(7, 8, 1, 13, 10, 2),
            Block.box(11, 8, 0, 13, 10, 1));

    public static final Horizontal HAND_JAW_CRUSHER = new Horizontal(
            Block.box(0, 0, 0, 16, 3, 16),
            Block.box(2, 3, 6, 14, 13, 15),
            Block.box(1, 3, 4, 3, 12, 6),
            Block.box(13, 3, 4, 15, 12, 6),
            Block.box(1, 13, 5, 15, 15, 15),
            Block.box(6, 15, 8, 10, 16, 12),
            Block.box(5, 5, 4, 11, 11, 6),
            Block.box(7, 7, 3, 9, 9, 4),
            Block.box(2, 7, 2, 10, 9, 3),
            Block.box(2, 7, 0, 4, 9, 2),
            Block.box(6, 6, 15, 10, 10, 16));

    public static final Horizontal CRUSHER_JAW = new Horizontal(
            Block.box(0, 0, 6, 16, 16, 16),
            Block.box(0, 0, 3, 16, 16, 6),
            Block.box(0, 0, 0, 16, 2, 3),
            Block.box(0, 14, 0, 16, 16, 3),
            Block.box(0, 2, 1, 2, 14, 3),
            Block.box(14, 2, 1, 16, 14, 3),
            Block.box(2, 2, 1, 5, 5, 3),
            Block.box(2, 3, 0, 5, 5, 1),
            Block.box(3, 6, 1, 6, 9, 3),
            Block.box(3, 7, 0, 6, 9, 1),
            Block.box(2, 10, 1, 5, 13, 3),
            Block.box(2, 11, 0, 5, 13, 1),
            Block.box(7, 2, 1, 10, 5, 3),
            Block.box(7, 3, 0, 10, 5, 1),
            Block.box(6, 6, 1, 9, 9, 3),
            Block.box(6, 7, 0, 9, 9, 1),
            Block.box(7, 10, 1, 10, 13, 3),
            Block.box(7, 11, 0, 10, 13, 1),
            Block.box(10, 2, 1, 13, 5, 3),
            Block.box(10, 3, 0, 13, 5, 1),
            Block.box(11, 6, 1, 14, 9, 3),
            Block.box(11, 7, 0, 14, 9, 1),
            Block.box(10, 10, 1, 13, 13, 3),
            Block.box(10, 11, 0, 13, 13, 1));

    public static final VoxelShape FINE_CHUTE = Shapes.or(
            Block.box(4, 0, 4, 12, 3, 12),
            Block.box(3, 3, 3, 13, 4, 13),
            Block.box(2, 4, 2, 14, 6, 14),
            Block.box(2, 6, 2, 14, 12, 3),
            Block.box(2, 6, 13, 14, 12, 14),
            Block.box(2, 6, 3, 3, 12, 13),
            Block.box(13, 6, 3, 14, 12, 13),
            Block.box(1, 12, 1, 15, 14, 3),
            Block.box(1, 12, 13, 15, 14, 15),
            Block.box(1, 12, 3, 3, 14, 13),
            Block.box(13, 12, 3, 15, 14, 13),
            Block.box(2, 6, 1, 4, 12, 2),
            Block.box(2, 6, 14, 4, 12, 15),
            Block.box(12, 6, 1, 14, 12, 2),
            Block.box(12, 6, 14, 14, 12, 15),
            Block.box(4, 11, 3, 5, 13, 13),
            Block.box(7, 11, 3, 8, 13, 13),
            Block.box(10, 11, 3, 11, 13, 13),
            Block.box(3, 10, 3, 13, 11, 13));

    public static final VoxelShape COARSE_CHUTE = Shapes.or(
            Block.box(4, 0, 4, 12, 3, 12),
            Block.box(3, 3, 3, 13, 4, 13),
            Block.box(2, 4, 2, 14, 6, 14),
            Block.box(2, 6, 2, 14, 10, 3),
            Block.box(2, 6, 13, 14, 10, 14),
            Block.box(2, 6, 3, 3, 10, 13),
            Block.box(13, 6, 3, 14, 10, 13),
            Block.box(1, 10, 1, 15, 12, 3),
            Block.box(1, 10, 13, 15, 12, 15),
            Block.box(1, 10, 3, 3, 12, 13),
            Block.box(13, 10, 3, 15, 12, 13),
            Block.box(2, 6, 1, 4, 10, 2),
            Block.box(2, 6, 14, 4, 10, 15),
            Block.box(12, 6, 1, 14, 10, 2),
            Block.box(12, 6, 14, 14, 10, 15),
            Block.box(7, 9, 3, 9, 11, 13),
            Block.box(3, 12, 2, 6, 13, 14),
            Block.box(10, 12, 2, 13, 13, 14));

    public static final VoxelShape FEED_HOPPER = Shapes.or(
            Block.box(5, 0, 5, 11, 4, 11),
            Block.box(4, 4, 4, 12, 5, 12),
            Block.box(3, 5, 3, 13, 8, 13),
            Block.box(2, 8, 2, 14, 11, 4),
            Block.box(2, 8, 12, 14, 11, 14),
            Block.box(2, 8, 4, 4, 11, 12),
            Block.box(12, 8, 4, 14, 11, 12),
            Block.box(1, 11, 1, 15, 14, 3),
            Block.box(1, 11, 13, 15, 14, 15),
            Block.box(1, 11, 3, 3, 14, 13),
            Block.box(13, 11, 3, 15, 14, 13),
            Block.box(0, 14, 0, 16, 16, 2),
            Block.box(0, 14, 14, 16, 16, 16),
            Block.box(0, 14, 2, 2, 16, 14),
            Block.box(14, 14, 2, 16, 16, 14),
            Block.box(2, 11, 0, 4, 14, 1),
            Block.box(0, 11, 2, 1, 14, 4),
            Block.box(2, 11, 15, 4, 14, 16),
            Block.box(15, 11, 2, 16, 14, 4),
            Block.box(12, 11, 0, 14, 14, 1),
            Block.box(0, 11, 12, 1, 14, 14),
            Block.box(12, 11, 15, 14, 14, 16),
            Block.box(15, 11, 12, 16, 14, 14),
            Block.box(5, 13, 3, 6, 15, 13),
            Block.box(10, 13, 3, 11, 15, 13));

    public static final VoxelShape SIZING_SCREEN = Shapes.or(
            Block.box(1, 5, 1, 15, 6, 15),
            Block.box(0, 5, 0, 16, 8, 1),
            Block.box(0, 5, 15, 16, 8, 16),
            Block.box(0, 5, 1, 1, 8, 15),
            Block.box(15, 5, 1, 16, 8, 15),
            Block.box(0, 8, 0, 16, 9, 1),
            Block.box(0, 8, 15, 16, 9, 16),
            Block.box(0, 8, 1, 1, 9, 15),
            Block.box(15, 8, 1, 16, 9, 15),
            Block.box(0, 0, 0, 3, 3, 3),
            Block.box(0, 3, 0, 3, 5, 3),
            Block.box(0, 0, 13, 3, 3, 16),
            Block.box(0, 3, 13, 3, 5, 16),
            Block.box(13, 0, 0, 16, 3, 3),
            Block.box(13, 3, 0, 16, 5, 3),
            Block.box(13, 0, 13, 16, 3, 16),
            Block.box(13, 3, 13, 16, 5, 16));

    public static final Horizontal MANUAL_FORMING_PRESS = new Horizontal(
            Block.box(1, 0, 1, 15, 3, 15),
            Block.box(5, 3, 4, 11, 5, 10),
            Block.box(3, 5, 2, 13, 6, 11),
            Block.box(2, 3, 10, 5, 4, 11),
            Block.box(11, 3, 10, 14, 4, 11),
            Block.box(3, 6, 9, 6, 7, 11),
            Block.box(4, 7, 10, 5, 8, 11),
            Block.box(10, 6, 9, 13, 7, 11),
            Block.box(11, 7, 10, 12, 8, 11),
            Block.box(2, 3, 11, 4, 5, 15),
            Block.box(12, 3, 11, 14, 5, 15),
            Block.box(4, 3, 11, 12, 13, 15),
            Block.box(5, 5, 15, 11, 11, 16),
            Block.box(4, 13, 3, 12, 15, 15),
            Block.box(3, 10, 11, 4, 15, 14),
            Block.box(12, 10, 11, 13, 15, 14),
            Block.box(2, 12, 11, 3, 14, 13),
            Block.box(13, 12, 11, 14, 14, 13),
            Block.box(4, 12, 3, 12, 13, 11),
            Block.box(6, 15, 6, 10, 16, 10),
            Block.box(6, 10, 5, 10, 12, 9),
            Block.box(5, 9, 4, 11, 10, 10),
            Block.box(5, 8, 4, 11, 9, 10),
            Block.box(7, 13, 2, 9, 15, 3),
            Block.box(4, 13, 1, 12, 15, 2),
            Block.box(7, 13, 0, 9, 15, 1),
            Block.box(1, 13, 0, 4, 15, 3),
            Block.box(12, 13, 0, 15, 15, 3));

    public static final Horizontal STANDARDIZATION_MACHINE = new Horizontal(
            Block.box(1, 0, 1, 15, 3, 15),
            Block.box(3, 3, 9, 13, 11, 15),
            Block.box(5, 5, 15, 11, 11, 16),
            Block.box(3, 3, 3, 7, 5, 8),
            Block.box(1, 5, 1, 9, 6, 9),
            Block.box(1, 6, 1, 9, 7, 2),
            Block.box(1, 6, 8, 9, 7, 9),
            Block.box(1, 6, 2, 2, 7, 8),
            Block.box(8, 6, 2, 9, 7, 8),
            Block.box(10, 3, 4, 14, 8, 9),
            Block.box(11, 4, 2, 13, 6, 4),
            Block.box(8, 8, 2, 16, 16, 5),
            Block.box(3, 11, 6, 13, 13, 14),
            Block.box(4, 9, 6, 7, 11, 9),
            Block.box(3, 13, 5, 13, 14, 15),
            Block.box(3, 14, 5, 13, 16, 6),
            Block.box(3, 14, 14, 13, 16, 15),
            Block.box(3, 14, 6, 4, 16, 14),
            Block.box(12, 14, 6, 13, 16, 14));

    public static final Horizontal IMPURITY_SEPARATOR = new Horizontal(
            Block.box(1, 0, 1, 15, 2, 15),
            Block.box(1, 2, 3, 15, 7, 15),
            Block.box(1, 2, 1, 8, 7, 3),
            Block.box(3, 4, 0, 6, 5, 1),
            Block.box(8, 2, 1, 15, 7, 3),
            Block.box(10, 4, 0, 13, 5, 1),
            Block.box(1, 7, 3, 4, 11, 6),
            Block.box(1, 7, 12, 4, 11, 15),
            Block.box(12, 7, 3, 15, 11, 6),
            Block.box(12, 7, 12, 15, 11, 15),
            Block.box(4, 7, 4, 12, 8, 12),
            Block.box(1, 11, 1, 15, 12, 15),
            Block.box(0, 11, 0, 16, 14, 1),
            Block.box(0, 11, 15, 16, 14, 16),
            Block.box(0, 11, 1, 1, 14, 15),
            Block.box(15, 11, 1, 16, 14, 15),
            Block.box(0, 14, 0, 16, 15, 1),
            Block.box(0, 14, 15, 16, 15, 16),
            Block.box(0, 14, 1, 1, 15, 15),
            Block.box(15, 14, 1, 16, 15, 15),
            Block.box(0, 15, 0, 3, 16, 3),
            Block.box(0, 15, 13, 3, 16, 16),
            Block.box(13, 15, 0, 16, 16, 3),
            Block.box(13, 15, 13, 16, 16, 16),
            Block.box(11, 8, 1, 14, 11, 3));

    public static final Horizontal CALCITE_LIME_KILN = new Horizontal(
            Block.box(0, 0, 3, 16, 16, 16),
            Block.box(0, 0, 2, 16, 16, 3),
            Block.box(2, 2, 1, 14, 14, 2),
            Block.box(11, 3, 0, 14, 5, 1),
            Block.box(11, 11, 0, 14, 13, 1),
            Block.box(2, 5, 0, 4, 10, 1));

    public static final VoxelShape LIME_KILN_GAS_HOOD = Shapes.or(
            Block.box(0, 0, 0, 16, 3, 16),
            Block.box(2, 3, 2, 14, 6, 14),
            Block.box(4, 6, 4, 12, 11, 12),
            Block.box(4, 11, 4, 6, 14, 6),
            Block.box(4, 11, 10, 6, 14, 12),
            Block.box(10, 11, 4, 12, 14, 6),
            Block.box(10, 11, 10, 12, 14, 12),
            Block.box(2, 14, 2, 14, 16, 14));
}
