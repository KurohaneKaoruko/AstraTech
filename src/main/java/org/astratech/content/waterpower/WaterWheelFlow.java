package org.astratech.content.waterpower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/** A bounded overshot-water fixture, not a biome/rainfall or infinite-water production claim. */
public final class WaterWheelFlow {
    public enum Status { READY, UNLOADED, BLOCKED_WHEEL, NO_HEAD, NO_FALLING_WATER, NO_OUTFLOW }

    private WaterWheelFlow() { }

    public static Status inspect(Level level, BlockPos hub, Direction axis) {
        if (level == null) return Status.UNLOADED;
        if (axis.getAxis().isVertical()) return Status.BLOCKED_WHEEL;
        Direction upstream = axis.getCounterClockWise();
        // FluidState.getFlow reads horizontal neighbours and their below/above states.
        // Preflight the entire halo before any block/fluid read; never acquire a chunk ticket.
        BlockPos first = hub.relative(axis, -1).relative(upstream, -2);
        BlockPos last = hub.relative(axis).relative(upstream, 3);
        int minX = Math.min(first.getX(), last.getX()), maxX = Math.max(first.getX(), last.getX());
        int minZ = Math.min(first.getZ(), last.getZ()), maxZ = Math.max(first.getZ(), last.getZ());
        if (level.isOutsideBuildHeight(hub.below(3)) || level.isOutsideBuildHeight(hub.above(3))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(minX, hub.getY(), minZ))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(maxX, hub.getY(), maxZ))) return Status.UNLOADED;
        for (int x = Math.floorDiv(minX, 16); x <= Math.floorDiv(maxX, 16); x++) {
            for (int z = Math.floorDiv(minZ, 16); z <= Math.floorDiv(maxZ, 16); z++) {
                if (!level.hasChunkAt(new BlockPos(x * 16, hub.getY(), z * 16))) return Status.UNLOADED;
            }
        }
        Status rim = rim(level, hub, upstream);
        if (rim != Status.READY) return rim;
        BlockPos head = hub.relative(upstream).above(2);
        BlockPos supply = hub.relative(upstream, 2).above(2);
        BlockPos tail = hub.relative(upstream, 2).below();
        if (!openWater(level, supply, true) || !horizontalWater(level, head)
                || !flowAlong(level, head, upstream.getOpposite())) return Status.NO_HEAD;
        for (int y = -1; y <= 1; y++) {
            BlockPos pos = hub.relative(upstream).offset(0, y, 0);
            if (!openWater(level, pos, false) || !level.getFluidState(pos).getValue(FlowingFluid.FALLING)) {
                return Status.NO_FALLING_WATER;
            }
        }
        if (!horizontalWater(level, tail) || !flowAlong(level, tail, upstream)
                || !level.getBlockState(tail.below()).isFaceSturdy(level, tail.below(), Direction.UP)) {
            return Status.NO_OUTFLOW;
        }
        double headHeight = head.getY() + level.getFluidState(head).getOwnHeight();
        double tailHeight = tail.getY() + level.getFluidState(tail).getOwnHeight();
        return headHeight - tailHeight + 1.0e-6 >= 3.0 ? Status.READY : Status.NO_HEAD;
    }

    /** A dry wheel can freewheel on the line. A fouled wheel cannot pass torque. */
    static Status rim(Level level, BlockPos hub, Direction upstream) {
        for (int u = -1; u <= 1; u++) {
            for (int y = -1; y <= 1; y++) {
                if (u == 0 && y == 0) continue;
                BlockPos pos = hub.relative(upstream, u).offset(0, y, 0);
                if (!level.hasChunkAt(pos)) return Status.UNLOADED;
                BlockState state = level.getBlockState(pos);
                if (!(state.isAir() || openWater(level, pos, false)) || state.hasBlockEntity()) {
                    return Status.BLOCKED_WHEEL;
                }
            }
        }
        return Status.READY;
    }

    private static boolean openWater(Level level, BlockPos pos, boolean source) {
        BlockState state = level.getBlockState(pos);
        FluidState fluid = state.getFluidState();
        return state.is(Blocks.WATER) && !state.hasBlockEntity() && fluid.is(FluidTags.WATER)
                && fluid.isSource() == source;
    }

    private static boolean horizontalWater(Level level, BlockPos pos) {
        return openWater(level, pos, false) && !level.getFluidState(pos).getValue(FlowingFluid.FALLING);
    }

    private static boolean flowAlong(Level level, BlockPos pos, Direction direction) {
        Vec3 flow = level.getFluidState(pos).getFlow(level, pos);
        double along = flow.x * direction.getStepX() + flow.z * direction.getStepZ();
        double across = flow.x * direction.getStepZ() - flow.z * direction.getStepX();
        return along > 1.0e-6 && Math.abs(across) <= along * 0.5;
    }
}
