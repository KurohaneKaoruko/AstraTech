package org.astratech.content.nativepower;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** A directed, straight, loaded-only walk. No discovery cache, recursion, tickets or branching. */
public final class NativePowerNetwork {
    public static final int MAX_SHAFTS = 16;
    private static final Set<MechanicalWorkSource> ACTIVE_OFFERS =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    public enum Status {
        READY, NO_WORK, NO_FE, NEEDS_HAND, NO_TARGET, WRONG_DIRECTION, UNLOADED, TOO_LONG,
        CYCLE, OUTPUT_FULL, THROUGHPUT, WAITING_WORK, INVALID_DATA, STOPPED
    }

    public record Result(int accepted, Status status, int visited) {
    }

    private NativePowerNetwork() {
    }

    /** Simulation reads the same live budgets as execution and never reserves or changes anything. */
    public static Result offer(NativePowerBlockEntity source, int maximum, boolean simulate) {
        if (source == null || !source.operational() || !source.kind().isMechanicalSource()) {
            return new Result(0, Status.INVALID_DATA, 0);
        }
        return offer((MechanicalWorkSource) source, maximum, simulate);
    }

    /** Independent sources use the same shaft/receiver limits and commit only accepted work. */
    public static Result offer(MechanicalWorkSource source, int maximum, boolean simulate) {
        return dispatch(source, maximum, simulate, false);
    }

    /** A cold governor may ask whether its first stroke has a real load. This path cannot transfer work. */
    public static Result generatorDemand(MechanicalWorkSource source, int maximum) {
        if (source == null || !source.generatorOnly()) return new Result(0, Status.INVALID_DATA, 0);
        return dispatch(source, maximum, true, true);
    }

    private static Result dispatch(MechanicalWorkSource source, int maximum, boolean simulate, boolean demand) {
        if (source == null) return new Result(0, Status.INVALID_DATA, 0);
        // Downstream capability callbacks can reenter even during simulation, before source debit.
        if (!ACTIVE_OFFERS.add(source)) return new Result(0, Status.THROUGHPUT, 0);
        try {
            return offerAvailable(source, maximum, simulate, demand);
        } finally {
            ACTIVE_OFFERS.remove(source);
        }
    }

    private static Result offerAvailable(MechanicalWorkSource source, int maximum, boolean simulate, boolean demand) {
        if (source == null || !source.operational() || source.mechanicalLevel() == null || source.mechanicalLevel().isClientSide) {
            return new Result(0, Status.INVALID_DATA, 0);
        }
        boolean staged = source.generatorOnly();
        long lease = source.offerGeneration();
        int available = demand ? NativePowerBlockEntity.WORK_PER_TICK : source.availableWork();
        int request = Math.min(Math.max(0, maximum), demand ? available : Math.min(available, source.remainingWorkOutput()));
        if (request == 0) {
            return new Result(0, available == 0 ? Status.NO_WORK : Status.THROUGHPUT, 0);
        }
        Level level = source.mechanicalLevel();
        Direction direction = source.facing();
        BlockPos cursor = source.mechanicalPosition();
        Set<BlockPos> visited = new HashSet<>();
        visited.add(cursor);
        List<NativePowerBlockEntity> shafts = new ArrayList<>();
        for (int step = 0; step <= MAX_SHAFTS; step++) {
            cursor = cursor.relative(direction);
            if (!visited.add(cursor)) {
                return new Result(0, Status.CYCLE, step + 1);
            }
            if (!level.hasChunkAt(cursor)) {
                return new Result(0, Status.UNLOADED, step + 1);
            }
            BlockEntity endpoint = level.getBlockEntity(cursor);
            if (!(endpoint instanceof NativePowerBlockEntity target)) {
                if (staged || !(endpoint instanceof MechanicalWorkReceiver receiver)) {
                    return new Result(0, Status.NO_TARGET, step + 1);
                }
                if (receiver.mechanicalLevel() != level || !receiver.mechanicalPosition().equals(cursor) || !receiver.operational()) {
                    return new Result(0, Status.INVALID_DATA, step + 1);
                }
                if (receiver.facing() != direction) return new Result(0, Status.WRONG_DIRECTION, step + 1);
                int accepted = receiver.receiveWork(request, direction.getOpposite(), simulate);
                if (accepted > 0 && !simulate) {
                    source.commitWorkOutput(accepted);
                    shafts.forEach(shaft -> shaft.commitWorkOutput(accepted));
                }
                return new Result(accepted, accepted > 0 ? Status.READY : Status.WAITING_WORK, step + 1);
            }
            if (!target.operational()) {
                return new Result(0, Status.INVALID_DATA, step + 1);
            }
            if (target.facing() != direction) {
                return new Result(0, Status.WRONG_DIRECTION, step + 1);
            }
            if (target.kind() == NativePowerKind.SHAFT) {
                if (step == MAX_SHAFTS) {
                    return new Result(0, Status.TOO_LONG, step + 1);
                }
                request = Math.min(request, target.remainingWorkOutput());
                if (request == 0) {
                    return new Result(0, Status.THROUGHPUT, step + 1);
                }
                shafts.add(target);
                continue;
            }
            if (target.kind() != NativePowerKind.GENERATOR) {
                return new Result(0, Status.NO_TARGET, step + 1);
            }
            int offered = request;
            int accepted = target.receiveOfferedWork(request, direction.getOpposite(), simulate,
                    () -> stillPayable(source, level, direction, shafts, offered)
                            && source.generatorOnly() == staged && source.offerGeneration() == lease
                            && (demand || source.payableAfterPreview(lease, offered)), staged);
            if (accepted > 0 && !simulate) {
                source.commitWorkOutput(accepted);
                shafts.forEach(shaft -> shaft.commitWorkOutput(accepted));
                target.finishWorkReceive();
            }
            Status status = accepted > 0 ? Status.READY : target.outputStatus();
            return new Result(accepted, status, step + 1);
        }
        return new Result(0, Status.TOO_LONG, MAX_SHAFTS + 1);
    }

    /** Revalidate fixed, already loaded endpoints after the generator's external capability preview. */
    private static boolean stillPayable(MechanicalWorkSource source, Level level, Direction direction,
                                       List<NativePowerBlockEntity> shafts, int offered) {
        if (!source.operational() || source.mechanicalLevel() != level || source.facing() != direction
                || !level.hasChunkAt(source.mechanicalPosition()) || level.getBlockEntity(source.mechanicalPosition()) != source) return false;
        // Work/environment was qualified when this offer began. In-flight callbacks changing weather or
        // condensate space cannot cancel that pulse's debit. ACTIVE_OFFERS prevents another source offer.
        for (NativePowerBlockEntity shaft : shafts) {
            if (!shaft.operational() || shaft.getLevel() != level || shaft.facing() != direction
                    || !level.hasChunkAt(shaft.getBlockPos()) || level.getBlockEntity(shaft.getBlockPos()) != shaft
                    || shaft.remainingWorkOutput() < offered) return false;
        }
        return true;
    }
}
