package org.astratech.integration.power;

import java.util.Objects;
import net.minecraftforge.energy.IEnergyStorage;

/**
 * Restricts the per-call FE transfer rate of a delegated NeoForge energy
 * storage. Its stored amount and capacity remain those of the delegate.
 * Simulation is passed through unchanged, so this adapter itself never writes
 * during a simulated transfer.
 */
public final class LimitedEnergyStorage implements IEnergyStorage {
    private final IEnergyStorage delegate;
    private final int maxReceivePerCall;
    private final int maxExtractPerCall;

    public LimitedEnergyStorage(IEnergyStorage delegate, int maxReceivePerCall, int maxExtractPerCall) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        if (maxReceivePerCall < 0 || maxExtractPerCall < 0) {
            throw new IllegalArgumentException("FE transfer limits cannot be negative");
        }
        this.maxReceivePerCall = maxReceivePerCall;
        this.maxExtractPerCall = maxExtractPerCall;
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        if (maxReceive <= 0 || maxReceivePerCall == 0 || !delegate.canReceive()) {
            return 0;
        }
        int request = Math.min(maxReceive, maxReceivePerCall);
        return clampResult(delegate.receiveEnergy(request, simulate), request);
    }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        if (maxExtract <= 0 || maxExtractPerCall == 0 || !delegate.canExtract()) {
            return 0;
        }
        int request = Math.min(maxExtract, maxExtractPerCall);
        return clampResult(delegate.extractEnergy(request, simulate), request);
    }

    @Override
    public int getEnergyStored() {
        return Math.max(0, delegate.getEnergyStored());
    }

    @Override
    public int getMaxEnergyStored() {
        return Math.max(0, delegate.getMaxEnergyStored());
    }

    @Override
    public boolean canExtract() {
        return maxExtractPerCall > 0 && delegate.canExtract();
    }

    @Override
    public boolean canReceive() {
        return maxReceivePerCall > 0 && delegate.canReceive();
    }

    private static int clampResult(int result, int request) {
        return Math.max(0, Math.min(result, request));
    }
}
