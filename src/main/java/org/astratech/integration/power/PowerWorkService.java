package org.astratech.integration.power;

import java.util.Objects;

/**
 * Default implementation of the internal FE/work contract. Conversion rates
 * passed to this service explicitly define how many FE one machine work unit
 * costs and how much external stress represents that work.
 *
 * <p>The service is intentionally independent of block entities. A machine
 * owns one instance, calls it from its existing validated work entry point and
 * persists {@link #snapshot()} alongside its own state.</p>
 */
public final class PowerWorkService implements PowerWorkPort {
    private final PowerBudget budget;
    private final WorkConversion conversion;

    public PowerWorkService(PowerBudget budget, WorkConversion conversion) {
        this.budget = Objects.requireNonNull(budget, "budget");
        this.conversion = Objects.requireNonNull(conversion, "conversion");
    }

    public PowerWorkService(long capacity, WorkConversion conversion) {
        this(new PowerBudget(capacity), conversion);
    }

    @Override
    public WorkConversion conversion() {
        return conversion;
    }

    @Override
    public synchronized long availablePower() {
        return budget.stored();
    }

    @Override
    public synchronized long availableWork() {
        return conversion.workFromPower(budget.stored());
    }

    @Override
    public synchronized long capacity() {
        return budget.capacity();
    }

    @Override
    public synchronized long remainingPowerCapacity() {
        return budget.remainingCapacity();
    }

    @Override
    public synchronized long receivePower(long amount) {
        requireNonNegative(amount, "FE amount");
        return budget.insert(amount);
    }

    @Override
    public synchronized long extractPower(long amount) {
        requireNonNegative(amount, "FE amount");
        return budget.extract(amount);
    }

    @Override
    public synchronized PowerWorkTransfer consumePowerForWork(long requestedWork) {
        requireNonNegative(requestedWork, "Requested work");
        long work = Math.min(requestedWork, conversion.workFromPower(budget.stored()));
        if (work == 0) {
            return PowerWorkTransfer.none(PowerWorkTransfer.Direction.POWER_TO_WORK);
        }

        long power = conversion.powerForWork(work);
        if (!budget.consume(power)) {
            // The budget is synchronized as well; this is defensive if the
            // implementation changes or a custom budget is introduced later.
            return PowerWorkTransfer.none(PowerWorkTransfer.Direction.POWER_TO_WORK);
        }
        return new PowerWorkTransfer(PowerWorkTransfer.Direction.POWER_TO_WORK, work, power,
                conversion.stressForWork(work), 0);
    }

    @Override
    public synchronized PowerWorkTransfer acceptStress(long offeredStress) {
        requireNonNegative(offeredStress, "Offered stress");
        if (offeredStress == 0) {
            return PowerWorkTransfer.none(PowerWorkTransfer.Direction.STRESS_TO_POWER);
        }

        long workByStress = conversion.workFromStress(offeredStress);
        long workByCapacity = conversion.workFromPower(budget.remainingCapacity());
        long work = Math.min(workByStress, workByCapacity);
        if (work == 0) {
            return new PowerWorkTransfer(PowerWorkTransfer.Direction.STRESS_TO_POWER, 0, 0, 0,
                    offeredStress);
        }

        long acceptedStress = conversion.stressForWork(work);
        long power = conversion.powerForWork(work);
        long acceptedPower = budget.insert(power);
        if (acceptedPower != power) {
            // This cannot occur with the capacity calculation above, but do
            // not claim more converted stress than was actually stored.
            long storedWork = acceptedPower / conversion.powerPerWork();
            acceptedPower = conversion.powerForWork(storedWork);
            acceptedStress = conversion.stressForWork(storedWork);
            work = storedWork;
        }
        return new PowerWorkTransfer(PowerWorkTransfer.Direction.STRESS_TO_POWER, work, acceptedPower,
                acceptedStress, offeredStress - acceptedStress);
    }

    public synchronized PowerBudget.Snapshot snapshot() {
        return budget.snapshot();
    }

    public synchronized void restore(PowerBudget.Snapshot snapshot) {
        budget.restore(snapshot);
    }

    public PowerBudget budget() {
        return budget;
    }

    private static void requireNonNegative(long amount, String name) {
        if (amount < 0) {
            throw new IllegalArgumentException(name + " cannot be negative");
        }
    }
}
