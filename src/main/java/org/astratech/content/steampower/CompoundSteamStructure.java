package org.astratech.content.steampower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.ElectrochemistryConnections;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Sealed two-lift flue, a supported manifold on either side, and two independent air-cooled returns. */
public final class CompoundSteamStructure {
    public enum Condition { READY, UNLOADED, LINING, HOOD, BASE, MANIFOLD, FILTER, VENT, SHARED, STOPPED }

    private CompoundSteamStructure() { }

    /** Query only loaded cells, including the two-block neighborhood read by vanilla redstone. */
    public static Condition inspect(Level level, BlockPos engine, Direction facing) {
        if (level.isOutsideBuildHeight(engine.below()) || level.isOutsideBuildHeight(engine.above(4))) return Condition.UNLOADED;
        for (int side = -3; side <= 3; side++) {
            for (int front = -2; front <= 2; front++) {
                if (!level.hasChunkAt(engine.relative(facing.getClockWise(), side).relative(facing, front))) return Condition.UNLOADED;
            }
        }
        for (int rise = 1; rise <= 2; rise++) {
            BlockPos center = engine.above(rise);
            if (!level.getBlockState(center).isAir()) return Condition.LINING;
            for (Direction d : Direction.Plane.HORIZONTAL)
                if (!level.getBlockState(center.relative(d)).is(ModContent.KILN_BRICKS.get())) return Condition.LINING;
        }
        if (!level.getBlockState(engine.above(3)).is(ChemistryContent.LIME_KILN_GAS_HOOD.get())) return Condition.HOOD;
        if (!level.getBlockState(engine.above(4)).isAir()) return Condition.VENT;
        for (Direction d : new Direction[]{facing.getClockWise(), facing.getCounterClockWise()}) {
            BlockPos pipe = engine.relative(d), filter = pipe.relative(d);
            if (!level.getBlockState(pipe.below()).is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get())) return Condition.BASE;
            if (!level.getBlockState(pipe).is(MaterialBlocks.CHEMICAL_MANIFOLD.get())) return Condition.MANIFOLD;
            if (!level.getBlockState(filter).is(MaterialBlocks.FILTER_HOUSING.get())) return Condition.FILTER;
            if (!level.getBlockState(filter.above()).isAir()) return Condition.VENT;
            if (!independent(level, pipe, d.getOpposite(), d)
                    || !independent(level, filter, d.getOpposite(), null)) return Condition.SHARED;
        }
        return level.hasNeighborSignal(engine) ? Condition.STOPPED : Condition.READY;
    }

    private static boolean independent(Level level, BlockPos position, Direction previous, Direction next) {
        var part = level.getBlockState(position);
        if (ElectrochemistryConnections.connects(part, Direction.DOWN, level.getBlockState(position.below()))) return false;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (d == previous || d == next) continue;
            var neighbor = level.getBlockState(position.relative(d));
            if (ElectrochemistryConnections.connects(part, d, neighbor)) return false;
        }
        return true;
    }
}
