package org.astratech.integration.power;

import java.util.Objects;
import net.minecraftforge.energy.IEnergyStorage;

/** Adapts an internal FE/work port to NeoForge's standard int-based FE interface. */
public final class PowerEnergyStorage implements IEnergyStorage {
    private final PowerWorkPort port;

    public PowerEnergyStorage(PowerWorkPort port) {
        this.port = Objects.requireNonNull(port, "port");
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        if (maxReceive <= 0) {
            return 0;
        }
        long accepted = Math.min((long) maxReceive, Math.max(0L, port.remainingPowerCapacity()));
        if (simulate) {
            return (int) accepted;
        }
        return boundedResult(port.receivePower(accepted), accepted);
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        if (maxExtract <= 0) {
            return 0;
        }
        long extracted = Math.min((long) maxExtract, Math.max(0L, port.availablePower()));
        if (simulate) {
            return (int) extracted;
        }
        return boundedResult(port.extractPower(extracted), extracted);
    }

    @Override
    public int getEnergyStored() {
        return boundedInt(port.availablePower());
    }

    @Override
    public int getMaxEnergyStored() {
        return boundedInt(port.capacity());
    }

    @Override
    public boolean canExtract() {
        return port.availablePower() > 0;
    }

    @Override
    public boolean canReceive() {
        return port.remainingPowerCapacity() > 0;
    }

    private static int boundedResult(long amount, long requested) {
        return (int) Math.min((long) Integer.MAX_VALUE, Math.max(0L, Math.min(amount, requested)));
    }

    private static int boundedInt(long amount) {
        return (int) Math.min((long) Integer.MAX_VALUE, Math.max(0L, amount));
    }
}
