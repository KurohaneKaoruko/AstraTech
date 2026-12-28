package org.astratech.content.precision;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.registry.MaterialBlocks;

/** The two benches share a filtered rinse line. Work orders only run on a matching foundation. */
public enum PrecisionStation {
    CRYSTAL("crystal_puller", MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK),
    ALIGNER("contact_aligner", MaterialBlocks.STEEL_STRUCTURE_BLOCK);

    public final String name;
    private final Supplier<Block> base;
    PrecisionStation(String name, Supplier<Block> base) { this.name = name; this.base = base; }
    public boolean accepts(int slot, ItemStack stack) {
        return this == CRYSTAL ? CrystalProcess.accepts(slot, stack) : OpticsProcess.accepts(slot, stack);
    }
    public PrecisionPlan prepare(List<ItemStack> inputs) {
        return this == CRYSTAL ? CrystalProcess.prepare(inputs) : OpticsProcess.prepare(inputs);
    }
    public enum Fault { READY, BASE, HEADROOM, FILTER, VENT, UNLOADED, BRANCH, TOO_LONG }
    public Fault inspect(Level level, BlockPos pos, Direction facing) {
        if (!level.hasChunkAt(pos)) return Fault.UNLOADED;
        if (!level.getBlockState(pos.below()).is(base.get())) return Fault.BASE;
        if (level.isOutsideBuildHeight(pos.above()) || !level.getBlockState(pos.above()).isAir()) return Fault.HEADROOM;
        BlockPos next = pos.relative(facing.getOpposite());
        Set<BlockPos> visited = new HashSet<>();
        visited.add(pos);
        for (int length = 0; length <= 3; length++) {
            if (!level.hasChunkAt(next)) return Fault.UNLOADED;
            var state = level.getBlockState(next);
            if (state.is(MaterialBlocks.FILTER_HOUSING.get()))
                return level.getBlockState(next.above()).isAir() ? Fault.READY : Fault.VENT;
            if (!state.is(MaterialBlocks.CHEMICAL_MANIFOLD.get())) return Fault.FILTER;
            if (length == 3) return Fault.TOO_LONG;
            visited.add(next);
            BlockPos found = null;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos p = next.relative(d);
                if (visited.contains(p)) continue;
                if (!level.hasChunkAt(p)) return Fault.UNLOADED;
                var neighbor = level.getBlockState(p);
                if (neighbor.is(MaterialBlocks.FILTER_HOUSING.get()) || neighbor.is(MaterialBlocks.CHEMICAL_MANIFOLD.get())) {
                    if (found != null) return Fault.BRANCH;
                    found = p;
                }
            }
            if (found == null) return Fault.FILTER;
            next = found;
        }
        return Fault.TOO_LONG;
    }
}
