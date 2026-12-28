package org.astratech.content.precision;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.content.orbital.LaunchProcess;
import org.astratech.content.orbital.OrbitalFabrication;
import org.astratech.content.orbital.OrbitalLedger;
import org.astratech.registry.MaterialBlocks;

/** The optical benches use filtered rinse lines. A pad needs a supported mast and open sky instead. */
public enum PrecisionStation {
    CRYSTAL("crystal_puller", MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK, 3),
    ALIGNER("contact_aligner", MaterialBlocks.STEEL_STRUCTURE_BLOCK, 6),
    ASSEMBLY("orbital_workbench", MaterialBlocks.STEEL_STRUCTURE_BLOCK, 6),
    LAUNCH("launch_controller", MaterialBlocks.STEEL_STRUCTURE_BLOCK, 3);

    public final String name;
    public final int inputs;
    private final Supplier<Block> base;
    PrecisionStation(String name, Supplier<Block> base, int inputs) {
        this.name = name;
        this.base = base;
        this.inputs = inputs;
    }
    public boolean usesFilter() { return this != LAUNCH; }
    public boolean accepts(int slot, ItemStack stack) {
        if (slot < 0 || slot >= inputs) return false;
        return switch (this) {
            case CRYSTAL -> CrystalProcess.accepts(slot, stack);
            case ALIGNER -> OpticsProcess.accepts(slot, stack);
            case ASSEMBLY -> OrbitalFabrication.accepts(slot, stack);
            case LAUNCH -> LaunchProcess.accepts(slot, stack);
        };
    }
    public PrecisionPlan prepare(List<ItemStack> inputs) {
        return switch (this) {
            case CRYSTAL -> CrystalProcess.prepare(inputs);
            case ALIGNER -> OpticsProcess.prepare(inputs);
            case ASSEMBLY -> OrbitalFabrication.prepare(inputs);
            case LAUNCH -> LaunchProcess.prepare(inputs);
        };
    }
    public enum Fault { READY, BASE, HEADROOM, FILTER, VENT, UNLOADED, BRANCH, TOO_LONG, OVERWORLD, PAD_UNLOADED, TOWER, SKY }
    public Fault inspect(Level level, BlockPos pos, Direction facing) {
        if (this == LAUNCH) return inspectPad(level, pos, facing);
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

    private Fault inspectPad(Level level, BlockPos pos, Direction facing) {
        if (!(level instanceof ServerLevel server) || !OrbitalLedger.supported(server)) return Fault.OVERWORLD;
        if (level.isOutsideBuildHeight(pos.below())) return Fault.BASE;
        for (int x = -1; x <= 1; ++x) for (int z = -1; z <= 1; ++z) {
            BlockPos tile = pos.offset(x, -1, z);
            if (!level.hasChunkAt(tile)) return Fault.PAD_UNLOADED;
            if (!level.getBlockState(tile).is(base.get())) return Fault.BASE;
        }
        BlockPos rear = pos.relative(facing.getOpposite());
        for (int i = 0; i < 3; ++i) {
            BlockPos mast = rear.above(i);
            if (level.isOutsideBuildHeight(mast)
                    || !level.getBlockState(mast).is(MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get())) return Fault.TOWER;
        }
        return OrbitalLedger.openSky(server, pos) ? Fault.READY : Fault.SKY;
    }
}
