package org.astratech.integration.power;

/**
 * Explicit game calibration between FE, machine work units and an external
 * mechanical stress unit. {@code powerPerWork} is FE per work unit; the work
 * and stress units are not implicitly treated as FE or as each other.
 */
public record WorkConversion(long powerPerWork, long stressPerWork, long maxWorkPerExchange) {
    public WorkConversion {
        if (powerPerWork <= 0 || stressPerWork <= 0 || maxWorkPerExchange <= 0) {
            throw new IllegalArgumentException("Conversion rates and work limit must be positive");
        }
        try {
            Math.multiplyExact(powerPerWork, maxWorkPerExchange);
            Math.multiplyExact(stressPerWork, maxWorkPerExchange);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("Conversion range exceeds a long", overflow);
        }
    }

    public long powerForWork(long work) {
        requireWork(work);
        return Math.multiplyExact(work, powerPerWork);
    }

    public long stressForWork(long work) {
        requireWork(work);
        return Math.multiplyExact(work, stressPerWork);
    }

    public long workFromPower(long power) {
        if (power < 0) {
            throw new IllegalArgumentException("Power cannot be negative");
        }
        return Math.min(maxWorkPerExchange, power / powerPerWork);
    }

    public long workFromStress(long stress) {
        if (stress < 0) {
            throw new IllegalArgumentException("Stress cannot be negative");
        }
        return Math.min(maxWorkPerExchange, stress / stressPerWork);
    }

    private static void requireWork(long work) {
        if (work < 0) {
            throw new IllegalArgumentException("Work cannot be negative");
        }
    }
}
