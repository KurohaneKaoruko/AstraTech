package org.astratech.integration.power;

import java.util.Objects;

/**
 * Optional adapter helper. It only moves scalar stress values across the
 * neutral boundary and therefore remains loadable when the external mod is
 * absent.
 */
public final class PowerWorkBridge {
    private PowerWorkBridge() {
    }

    /**
     * Pulls stress from an external source and stores the accepted equivalent
     * power in the target. Unaccepted stress is returned to the source.
     */
    public static PowerWorkTransfer drive(PowerWorkPort target, MechanicalStressSource source,
                                          long maximumStress) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(source, "source");
        if (maximumStress < 0) {
            throw new IllegalArgumentException("Maximum stress cannot be negative");
        }
        if (maximumStress == 0) {
            return PowerWorkTransfer.none(PowerWorkTransfer.Direction.STRESS_TO_POWER);
        }

        long extracted = source.extractStress(maximumStress);
        if (extracted < 0 || extracted > maximumStress) {
            throw new IllegalStateException("Stress source returned an invalid amount");
        }
        PowerWorkTransfer transfer = target.acceptStress(extracted);
        if (transfer.remainder() > 0) {
            source.returnStress(transfer.remainder());
        }
        return transfer;
    }
}
