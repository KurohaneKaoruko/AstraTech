package org.astratech.content.electrochemistry;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity.Result;
import org.astratech.registry.MaterialBlocks;

/** An existing carbonator head feeds a horizontal contact run and a terminal mist separator. */
public final class SteamFlueContactStructure {
    private static final int MAX_CONTACTS = 3;

    private SteamFlueContactStructure() { }

    /** Called after the controller, lining and manifold immediately above it have been verified. */
    public static Result fault(Level level, BlockPos head) {
        if (!level.hasChunkAt(head)) return Result.UNLOADED_LINE;
        if (level.isOutsideBuildHeight(head) || !level.getBlockState(head).is(MaterialBlocks.CHEMICAL_MANIFOLD.get())) {
            return Result.NEEDS_MANIFOLD;
        }
        BlockPos previous = null;
        BlockPos pos = head;
        for (int distance = 0; distance <= MAX_CONTACTS + 1; distance++) {
            // head shares the loaded controller chunk. All successors are checked before following them.
            BlockState part = level.getBlockState(pos);
            if (distance > 0 && ElectrochemistryConnections.connects(part, Direction.DOWN, level.getBlockState(pos.below()))) {
                return Result.SHARED_PART;
            }
            BlockPos next = null;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos adjacent = pos.relative(side);
                if (adjacent.equals(previous)) continue;
                if (!level.hasChunkAt(adjacent)) return Result.UNLOADED_LINE;
                BlockState neighbor = level.getBlockState(adjacent);
                if (!ElectrochemistryConnections.connects(part, side, neighbor)) continue;
                if (neighbor.getBlock() instanceof ElectrochemistryMachineBlock) return Result.SHARED_PART;
                if (next != null || adjacent.equals(head)) return Result.JOINED_LINES;
                next = adjacent;
            }
            if (part.is(MaterialBlocks.FILTER_HOUSING.get())) {
                if (distance < 2) return Result.NEEDS_CONTACT;
                if (next != null) return Result.JOINED_LINES;
                BlockPos clearance = pos.above();
                return !level.isOutsideBuildHeight(clearance) && level.getBlockState(clearance).isAir()
                        ? null : Result.BLOCKED_DEMISTER;
            }
            if (distance > MAX_CONTACTS) return Result.CONTACT_TOO_LONG;
            if (next == null) return distance == 0 ? Result.NEEDS_CONTACT : Result.NEEDS_DEMISTER;
            previous = pos;
            pos = next;
        }
        return Result.CONTACT_TOO_LONG;
    }
}
