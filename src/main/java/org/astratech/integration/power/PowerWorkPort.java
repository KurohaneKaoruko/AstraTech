package org.astratech.integration.power;

/**
 * Core boundary for a machine's power/work behavior.
 *
 * <p>A machine may use {@link #consumePowerForWork(long)} in its normal
 * operation. An optional external mechanical integration may call
 * {@link #acceptStress(long)} to convert outside stress into the same internal
 * FE budget. Every power quantity exposed here is measured in NeoForge FE;
 * work units and external stress units remain separately calibrated. This
 * interface contains no capability, registry, or mod API types.</p>
 */
public interface PowerWorkPort {
    WorkConversion conversion();

    long capacity();

    long availablePower();

    long remainingPowerCapacity();

    long availableWork();

    /** Adds FE to the internal budget and returns the FE accepted. */
    long receivePower(long amount);

    /** Removes raw FE without converting it to machine work. */
    long extractPower(long amount);

    /** Converts available internal power into machine work. */
    PowerWorkTransfer consumePowerForWork(long requestedWork);

    /** Converts external stress into power stored in the internal budget. */
    PowerWorkTransfer acceptStress(long offeredStress);
}
