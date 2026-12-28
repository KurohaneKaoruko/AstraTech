package org.astratech.integration.power;

/**
 * A small, thread-safe buffer for NeoForge Forge Energy (FE), owned by a
 * machine or another game-side component. Every capacity, stored amount, and
 * transfer amount in this class is measured in FE; machine work units are
 * separate and require an explicit {@link WorkConversion}.
 */
public final class PowerBudget {
    private final long capacity;
    private long stored;

    public PowerBudget(long capacity) {
        this(capacity, 0);
    }

    public PowerBudget(long capacity, long stored) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("FE capacity must be positive");
        }
        if (stored < 0 || stored > capacity) {
            throw new IllegalArgumentException("Stored FE must be within capacity");
        }
        this.capacity = capacity;
        this.stored = stored;
    }

    public synchronized long capacity() {
        return capacity;
    }

    public synchronized long stored() {
        return stored;
    }

    public synchronized long remainingCapacity() {
        return capacity - stored;
    }

    /** Adds as much as fits and returns the amount accepted. */
    public synchronized long insert(long amount) {
        requireNonNegative(amount, "FE amount");
        long accepted = Math.min(amount, capacity - stored);
        stored += accepted;
        return accepted;
    }

    /** Removes as much as is available and returns the amount removed. */
    public synchronized long extract(long amount) {
        requireNonNegative(amount, "FE amount");
        long removed = Math.min(amount, stored);
        stored -= removed;
        return removed;
    }

    /** Removes the complete amount or leaves the buffer unchanged. */
    public synchronized boolean consume(long amount) {
        requireNonNegative(amount, "FE amount");
        if (amount > stored) {
            return false;
        }
        stored -= amount;
        return true;
    }

    public synchronized boolean isEmpty() {
        return stored == 0;
    }

    public synchronized boolean isFull() {
        return stored == capacity;
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(capacity, stored);
    }

    /** Restores only a snapshot belonging to this budget's capacity. */
    public synchronized void restore(Snapshot snapshot) {
        if (snapshot == null || snapshot.capacity() != capacity
                || snapshot.stored() < 0 || snapshot.stored() > capacity) {
            throw new IllegalArgumentException("Snapshot does not belong to this power budget");
        }
        stored = snapshot.stored();
    }

    private static void requireNonNegative(long amount, String name) {
        if (amount < 0) {
            throw new IllegalArgumentException(name + " cannot be negative");
        }
    }

    public record Snapshot(long capacity, long stored) {
    }
}
