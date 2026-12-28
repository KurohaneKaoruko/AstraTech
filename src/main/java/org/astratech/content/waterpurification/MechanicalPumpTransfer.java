package org.astratech.content.waterpurification;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/** A pump's fixed, local two-endpoint transaction. No fluid is stored on the pump. */
public final class MechanicalPumpTransfer {
    private static final ThreadLocal<Transfer> ACTIVE = new ThreadLocal<>();

    private MechanicalPumpTransfer() { }

    /**
     * Preflights or atomically moves one head portion from below the live pump to its front tank or purifier.
     * Both complete candidate inventories are calculated before any live debit/credit. The guard remains held
     * during dirty notifications, so neither real nor simulated recursive pump calls can enter a second transfer.
     */
    public static boolean transfer(MechanicalWaterPumpBlockEntity pump, boolean simulate) {
        if (pump == null || ACTIVE.get() != null) return false;
        Transfer transaction = new Transfer();
        transaction.pump = pump;
        ACTIVE.set(transaction);
        try {
            if (!(pump.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return false;
            BlockPos pumpPos = pump.getBlockPos();
            Direction facing = pump.facing();
            if (facing == null || facing.getAxis().isVertical()) return false;
            BlockPos sourcePos = pumpPos.below(), destinationPos = pumpPos.relative(facing);
            // hasChunkAt always precedes getBlockEntity, including for the installed pump itself.
            if (!level.hasChunkAt(pumpPos) || !level.hasChunkAt(sourcePos) || !level.hasChunkAt(destinationPos)
                    || level.getBlockEntity(pumpPos) != pump || !pump.operational()
                    || !simulate && !pump.committingTransfer()) return false;
            var sourceEntity = level.getBlockEntity(sourcePos);
            var destinationEntity = level.getBlockEntity(destinationPos);
            if (!(sourceEntity instanceof WaterMachineBlockEntity source)
                    || !(source instanceof MineralSpringBlockEntity || source instanceof WaterBatchTankBlockEntity)
                    || !(destinationEntity instanceof WaterMachineBlockEntity destination)
                    || !(destination instanceof WaterBatchTankBlockEntity || destination instanceof WaterPurificationBlockEntity)) {
                return false;
            }
            if (source == destination || source.getLevel() != level || destination.getLevel() != level
                    || !sourcePos.equals(source.getBlockPos()) || !destinationPos.equals(destination.getBlockPos())
                    || !source.available() || !destination.available()) return false;
            transaction.source = source;
            transaction.destination = destination;
            transaction.endpointsAuthorized = true;
            boolean transferred;
            try {
                if (source instanceof WaterBatchTankBlockEntity tank) {
                    transferred = tank.sendPumpTransfer(destination, simulate);
                } else {
                    MineralSpringBlockEntity spring = (MineralSpringBlockEntity) source;
                    NaturalWaterProfiles.Split split = spring.previewPumpDraw();
                    transferred = split != null && deliver(spring, destination, split.portion(), simulate);
                    if (transferred && !simulate) spring.commitPumpDraw(split);
                }
            } catch (IllegalArgumentException | ArithmeticException invalidBatch) {
                return false;
            } finally {
                // Endpoint mutation methods cannot be reused by callbacks from the following notifications.
                transaction.endpointsAuthorized = false;
            }
            if (!transferred || simulate) return transferred;
            // Complete all three owners before any callback can save a paid pump with already-moved water.
            transaction.completionAuthorized = true;
            try { pump.completeTransfer(); }
            finally { transaction.completionAuthorized = false; }
            source.beginUpdate();
            destination.beginUpdate();
            try {
                source.setChanged();
                destination.setChanged();
            } finally {
                try { source.endUpdate(); }
                finally { destination.endUpdate(); }
            }
            return true;
        } finally {
            ACTIVE.remove();
        }
    }

    static boolean deliver(WaterMachineBlockEntity source, WaterMachineBlockEntity destination,
                           NaturalWaterBatch portion, boolean simulate) {
        if (portion == null || portion.inputMillibuckets() > MechanicalWaterPumpBlockEntity.MAX_TRANSFER_MILLIBUCKETS
                || !authorizes(source, destination)) return false;
        return destination instanceof WaterBatchTankBlockEntity tank
                ? tank.receivePumpTransfer(source, portion, simulate)
                : ((WaterPurificationBlockEntity) destination).receivePumpTransfer(source, portion, simulate);
    }

    /** Package-local authority exists only inside the callback-free candidate/commit section above. */
    static boolean authorizes(WaterMachineBlockEntity source, WaterMachineBlockEntity destination) {
        Transfer current = ACTIVE.get();
        return current != null && current.endpointsAuthorized && current.source == source && current.destination == destination;
    }

    static boolean authorizesSpring(MineralSpringBlockEntity source) {
        Transfer current = ACTIVE.get();
        return current != null && current.endpointsAuthorized && current.source == source && current.destination != null;
    }

    static boolean authorizesCompletion(MechanicalWaterPumpBlockEntity pump) {
        Transfer current = ACTIVE.get();
        return current != null && current.completionAuthorized && current.pump == pump;
    }

    private static final class Transfer {
        private MechanicalWaterPumpBlockEntity pump;
        private WaterMachineBlockEntity source;
        private WaterMachineBlockEntity destination;
        private boolean endpointsAuthorized;
        private boolean completionAuthorized;
    }
}
