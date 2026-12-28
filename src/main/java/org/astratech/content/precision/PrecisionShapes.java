package org.astratech.content.precision;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** One shape per machine and facing. Working lamps change only the textures. */
public final class PrecisionShapes {
    private PrecisionShapes() { }

    private record Box(int x, int y, int z, int x2, int y2, int z2) {
        Box clockwise() { return new Box(16 - z2, y, x, 16 - z, y2, x2); }
        VoxelShape shape() { return Shapes.box(x / 16d, y / 16d, z / 16d, x2 / 16d, y2 / 16d, z2 / 16d); }
    }

    // Coordinates are copied from the north-facing block models, in sixteenths of a block.
    private static final Map<Direction, VoxelShape> CRYSTAL = facings(
            new Box(0, 0, 0, 16, 4, 16), // instrument base
            new Box(3, 4, 3, 13, 6, 13), // pedestal chuck
            new Box(3, 13, 3, 13, 15, 13), // spindle collar
            new Box(5, 15, 5, 11, 16, 11), // axial feedthrough
            new Box(5, 6, 4, 11, 13, 12), // quartz sight tube
            new Box(11, 6, 5, 12, 13, 11), // left port cheek
            new Box(4, 6, 5, 5, 13, 11), // right port cheek
            new Box(4, 7, 3, 12, 8, 4), // front induction loop
            new Box(4, 7, 12, 12, 8, 13), // back induction loop
            new Box(12, 7, 4, 13, 8, 12), // intake coil guard
            new Box(11, 7, 4, 12, 8, 5), // intake coil link 4
            new Box(11, 7, 11, 12, 8, 12), // intake coil link 11
            new Box(3, 7, 4, 4, 8, 12), // return coil guard
            new Box(4, 7, 4, 5, 8, 5), // return coil link 4
            new Box(4, 7, 11, 5, 8, 12), // return coil link 11
            new Box(13, 4, 7, 15, 6, 10), // J pipe socket
            new Box(13, 6, 7, 15, 11, 9), // water riser
            new Box(12, 11, 7, 15, 13, 9), // water elbow
            new Box(1, 4, 7, 3, 6, 10), // guide foot
            new Box(1, 6, 7, 3, 13, 9), // lead screw
            new Box(1, 13, 6, 3, 15, 10), // drive head
            new Box(5, 4, 13, 11, 13, 15)); // rear junction
    private static final Map<Direction, VoxelShape> ALIGNER = facings(
            new Box(0, 0, 0, 16, 4, 16), // instrument base
            new Box(3, 4, 12, 13, 15, 15), // upright enamel casting
            new Box(2, 13, 2, 14, 15, 12), // cantilever
            new Box(5, 15, 4, 11, 16, 10), // lamp cap
            new Box(3, 10, 2, 13, 13, 12), // amber shield
            new Box(5, 9, 4, 11, 10, 10), // condenser
            new Box(2, 4, 2, 14, 5, 11), // alignment rails
            new Box(4, 5, 3, 12, 6, 11), // vacuum stage
            new Box(12, 5, 6, 14, 7, 8), // X slide
            new Box(14, 5, 5, 15, 8, 9), // X micrometer
            new Box(3, 4, 0, 6, 7, 2), // Y micrometer
            new Box(2, 5, 6, 4, 7, 8), // mask lift
            new Box(1, 5, 5, 2, 8, 9)); // fine focus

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

    public static VoxelShape shape(boolean crystal, Direction facing) {
        var table = crystal ? CRYSTAL : ALIGNER;
        return table.getOrDefault(facing, table.get(Direction.NORTH));
    }
}
