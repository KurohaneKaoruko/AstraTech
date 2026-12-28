package org.astratech.content.electrochemistry;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity.Result;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.registry.MaterialBlocks;

/** Stateless, same-level runs. The controller owns the complete batch, including both wet gases. */
public final class ElectrochemistryConnections {
    private static final int MAX_PARTS = 3; // Up to three manifolds, or two manifolds followed by a filter.

    public enum Status {
        READY(null),
        NEEDS_SIDE_FILTER(Result.NEEDS_SIDE_FILTER), NEEDS_GAS_LINES(Result.NEEDS_GAS_LINES),
        BLOCKED_VENT(Result.BLOCKED_VENT), SHARED_PART(Result.SHARED_PART),
        JOINED_LINES(Result.JOINED_LINES), LINE_TOO_LONG(Result.LINE_TOO_LONG),
        UNLOADED_LINE(Result.UNLOADED_LINE);

        private final Result fault;
        Status(Result fault) { this.fault = fault; }
        public Result fault() { return fault; }
        static boolean wasFault(Result result) {
            for (Status status : values()) if (status.fault == result) return true;
            return false;
        }
    }

    private ElectrochemistryConnections() { }

    /** Shared by rendered fittings and the server check. Never trust cached connection properties. */
    public static boolean connects(BlockState part, Direction side, BlockState neighbor) {
        boolean pipe = part.is(MaterialBlocks.CHEMICAL_MANIFOLD.get());
        if (!pipe && !part.is(MaterialBlocks.FILTER_HOUSING.get())) return false;
        if (neighbor.getBlock() instanceof org.astratech.content.steampower.SteamEngineBlock)
            return pipe && side.getAxis().isHorizontal()
                    && side.getAxis() != neighbor.getValue(org.astratech.content.steampower.SteamEngineBlock.FACING).getAxis();
        if (neighbor.getBlock() instanceof org.astratech.content.precision.PrecisionMachineBlock bench)
            return bench.station.usesFilter() && side == neighbor.getValue(org.astratech.content.precision.PrecisionMachineBlock.FACING);
        if (neighbor.getBlock() instanceof ElectrochemistryMachineBlock machine) {
            return switch (machine.stage()) {
                case PREPARE_BRINE -> side.getAxis().isHorizontal();
                case ELECTROLYZE -> pipe && side.getAxis().isHorizontal();
                case PRECIPITATE_CALCITE -> !pipe && side == Direction.DOWN;
                case ACID_DIGEST_CALCITE, ABSORB_CARBON_DIOXIDE, CONCENTRATE_BRINE -> pipe && side == Direction.DOWN;
                case SYNTHESIZE_AND_ABSORB -> false;
            };
        }
        return side.getAxis().isHorizontal() && (neighbor.is(MaterialBlocks.CHEMICAL_MANIFOLD.get())
                || pipe && neighbor.is(MaterialBlocks.FILTER_HOUSING.get()));
    }

    /** No chunk requests, reservations or writes. A missing neighbor cannot prove a line is independent. */
    public static Status inspect(Level level, BlockPos origin, Stage stage) {
        if (stage != Stage.PREPARE_BRINE && stage != Stage.ELECTROLYZE) return Status.READY;
        if (level.isOutsideBuildHeight(origin) || !level.hasChunkAt(origin)) return Status.UNLOADED_LINE;
        boolean gas = stage == Stage.ELECTROLYZE;
        Status missing = gas ? Status.NEEDS_GAS_LINES : Status.NEEDS_SIDE_FILTER;
        BlockState controller = level.getBlockState(origin);
        if (!(controller.getBlock() instanceof ElectrochemistryMachineBlock machine) || machine.stage() != stage) return missing;
        int required = gas ? 2 : 1;
        int found = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos start = origin.relative(side);
            if (!level.hasChunkAt(start)) return Status.UNLOADED_LINE;
            BlockState part = level.getBlockState(start);
            if (!connects(part, side.getOpposite(), controller)) continue;
            if (++found > required) return Status.JOINED_LINES;
            Status line = trace(level, origin, start, part, gas);
            if (line != Status.READY) return line;
        }
        return found == required ? Status.READY : missing;
    }

    /** A valid path has one predecessor and at most one successor at every fitting. A loop
     *  must either rejoin the controller or introduce a fork, so no graph or owner cache is needed. */
    private static Status trace(Level level, BlockPos origin, BlockPos pos, BlockState part, boolean gas) {
        BlockPos previous = origin;
        for (int length = 1; length <= MAX_PARTS; length++) {
            // Same chunk as pos. An existing column keeps sole use of its head, even when idle.
            BlockPos below = pos.below();
            if (!level.isOutsideBuildHeight(below) && connects(part, Direction.DOWN, level.getBlockState(below))) {
                return Status.SHARED_PART;
            }
            BlockPos next = null;
            BlockState successor = null;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos adjacent = pos.relative(side);
                if (adjacent.equals(previous)) continue;
                if (!level.hasChunkAt(adjacent)) return Status.UNLOADED_LINE;
                BlockState neighbor = level.getBlockState(adjacent);
                if (!connects(part, side, neighbor)) continue;
                if (adjacent.equals(origin)) return Status.JOINED_LINES;
                if (neighbor.getBlock() instanceof ElectrochemistryMachineBlock) return Status.SHARED_PART;
                if (neighbor.getBlock() instanceof org.astratech.content.steampower.SteamEngineBlock) {
                    // A socket on an old, single-cylinder engine did not reserve the neighboring line.
                    if (level.getBlockEntity(adjacent) instanceof org.astratech.content.steampower.SteamEngineBlockEntity engine
                            && engine.compoundEnabled()) return Status.SHARED_PART;
                    continue;
                }
                if (next != null) return Status.JOINED_LINES;
                next = adjacent;
                successor = neighbor;
            }
            if (part.is(MaterialBlocks.FILTER_HOUSING.get())) {
                return gas || next != null ? Status.JOINED_LINES : Status.READY;
            }
            if (next == null) {
                if (!gas) return length < MAX_PARTS ? Status.NEEDS_SIDE_FILTER : Status.LINE_TOO_LONG;
                BlockPos outlet = pos.above();
                return !level.isOutsideBuildHeight(outlet) && level.getBlockState(outlet).isAir()
                        ? Status.READY : Status.BLOCKED_VENT;
            }
            previous = pos;
            pos = next;
            part = successor;
        }
        return Status.LINE_TOO_LONG;
    }
}
