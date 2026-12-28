package org.astratech.content.orbital;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** One shape per machine and facing. Working lamps change only the textures. */
public final class OrbitalShapes {
    private OrbitalShapes() { }

    private record Box(int x, int y, int z, int x2, int y2, int z2) {
        Box clockwise() { return new Box(16 - z2, y, x, 16 - z, y2, x2); }
        VoxelShape shape() { return Shapes.box(x / 16d, y / 16d, z / 16d, x2 / 16d, y2 / 16d, z2 / 16d); }
    }

    // Coordinates are copied from the north-facing block models, in sixteenths of a block.
    private static final Map<Direction, VoxelShape> WORKBENCH = facings(
            new Box(0, 0, 0, 16, 4, 16), // instrument footing
            new Box(13, 4, 4, 16, 6, 12), // left buttress
            new Box(13, 6, 5, 16, 13, 7), // left forward post
            new Box(13, 6, 9, 16, 13, 11), // left rear post
            new Box(13, 8, 7, 16, 10, 9), // left tie
            new Box(13, 13, 5, 16, 15, 11), // left crosshead
            new Box(0, 4, 4, 3, 6, 12), // right buttress
            new Box(0, 6, 5, 3, 13, 7), // right forward post
            new Box(0, 6, 9, 3, 13, 11), // right rear post
            new Box(0, 8, 7, 3, 10, 9), // right tie
            new Box(0, 13, 5, 3, 15, 11), // right crosshead
            new Box(14, 10, 7, 16, 13, 9), // winding drum
            new Box(3, 13, 6, 13, 15, 10), // overhead rail
            new Box(5, 15, 5, 11, 16, 11), // traveller
            new Box(5, 12, 5, 11, 15, 6), // lift motor
            new Box(5, 12, 10, 11, 15, 11), // counterweight
            new Box(7, 10, 7, 9, 13, 9), // spindle
            new Box(5, 9, 7, 11, 10, 9), // grapple head
            new Box(10, 8, 7, 11, 9, 9), // left jaw
            new Box(5, 8, 7, 6, 9, 9), // right jaw
            new Box(3, 4, 3, 13, 5, 13), // bearing race
            new Box(4, 5, 4, 12, 6, 12), // hinge cradle
            new Box(9, 6, 4, 12, 8, 12), // port mirror stack
            new Box(4, 6, 4, 7, 8, 12), // starboard mirror stack
            new Box(7, 6, 6, 9, 7, 10)); // locking pin
    private static final Map<Direction, VoxelShape> LAUNCHER = facings(
            new Box(1, 0, 1, 15, 3, 15), // instrument footing
            new Box(3, 3, 4, 13, 12, 12), // instrument enclosure
            new Box(4, 7, 3, 12, 12, 4), // trajectory dial
            new Box(4, 4, 2, 12, 7, 4), // launch controls
            new Box(6, 5, 1, 8, 6, 2), // arming lever
            new Box(13, 3, 5, 15, 5, 11), // left pedestal
            new Box(13, 5, 6, 15, 14, 10), // left release slide
            new Box(13, 14, 6, 15, 15, 10), // left latch
            new Box(1, 3, 5, 3, 5, 11), // right pedestal
            new Box(1, 5, 6, 3, 14, 10), // right release slide
            new Box(1, 14, 6, 3, 15, 10), // right latch
            new Box(5, 3, 12, 11, 8, 14), // rear terminal block
            new Box(3, 12, 3, 13, 14, 13), // upper lock ring
            new Box(5, 14, 5, 11, 15, 11), // launch shoe
            new Box(6, 15, 6, 10, 16, 10)); // lift pad
    private static final Map<Direction, VoxelShape> RECEIVER = facings(
            new Box(2, 0, 2, 14, 3, 14), // instrument footing
            new Box(5, 1, 14, 11, 4, 16), // output pair
            new Box(4, 3, 4, 12, 6, 12), // azimuth motor
            new Box(6, 4, 12, 10, 6, 14), // axis joint
            new Box(12, 3, 6, 14, 7, 10), // east pivot
            new Box(14, 4, 7, 15, 6, 9), // east spindle
            new Box(2, 3, 6, 4, 7, 10), // west pivot
            new Box(1, 4, 7, 2, 6, 9), // west spindle
            new Box(4, 6, 4, 12, 8, 12), // receiver well
            new Box(4, 7, 2, 12, 9, 4), // north grid
            new Box(4, 7, 12, 12, 9, 14), // south grid
            new Box(12, 7, 2, 14, 9, 14), // east grid
            new Box(2, 7, 2, 4, 9, 14), // west grid
            new Box(4, 8, 0, 12, 10, 2), // north lip
            new Box(4, 8, 14, 12, 10, 16), // south lip
            new Box(14, 8, 4, 16, 10, 12), // east lip
            new Box(0, 8, 4, 2, 10, 12), // west lip
            new Box(13, 9, 7, 14, 12, 9), // east copper upright
            new Box(10, 11, 7, 13, 12, 9), // east feeder
            new Box(10, 12, 7, 11, 15, 9), // east high brace
            new Box(2, 9, 7, 3, 12, 9), // west copper upright
            new Box(3, 11, 7, 6, 12, 9), // west feeder
            new Box(5, 12, 7, 6, 15, 9), // west high brace
            new Box(6, 13, 6, 10, 15, 10), // feed horn
            new Box(7, 15, 7, 9, 16, 9)); // feed cap

    private static Map<Direction, VoxelShape> facings(Box... pieces) {
        var result = new EnumMap<Direction, VoxelShape>(Direction.class);
        Direction side = Direction.NORTH;
        for (int turn = 0; turn < 4; turn++) {
            VoxelShape shape = Shapes.empty();
            for (int i = 0; i < pieces.length; i++) {
                shape = Shapes.joinUnoptimized(shape, pieces[i].shape(), BooleanOp.OR);
                pieces[i] = pieces[i].clockwise();
            }
            result.put(side, shape.optimize());
            side = side.getClockWise();
        }
        return result;
    }

    public static VoxelShape shape(int type, Direction facing) {
        var table = switch (type) {
            case 0 -> WORKBENCH;
            case 1 -> LAUNCHER;
            case 2 -> RECEIVER;
            default -> throw new IllegalArgumentException("Unknown orbital station: " + type);
        };
        return table.getOrDefault(facing, table.get(Direction.NORTH));
    }
}
