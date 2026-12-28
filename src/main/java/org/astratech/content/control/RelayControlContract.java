package org.astratech.content.control;

import java.util.Objects;

/** Integer signal logic used by the existing FE buffer redstone interlock. No material or sensor is inferred. */
public final class RelayControlContract {
    private RelayControlContract() { }

    /** Integer process sample; values are unitless by contract and must be assigned by the caller. */
    public record Measurement(long tick, long value, boolean valid) {
        public Measurement {
            if (tick < 0) {
                throw new IllegalArgumentException("Measurement tick cannot be negative");
            }
        }

        public static Measurement valid(long tick, long value) {
            return new Measurement(tick, value, true);
        }

        public static Measurement invalid(long tick) {
            return new Measurement(tick, 0L, false);
        }
    }

    /**
     * Integer hysteresis thresholds for a relay. The OFF-to-ON threshold must stay above the
     * ON-to-OFF threshold, which gives a dead band instead of an oscillating comparator. The debounce
     * count requires consecutive game ticks; skipped or invalid ticks cannot accelerate actuation.
     */
    public record Thresholds(long switchOnAt, long switchOffAt, int debounceTicks) {
        public Thresholds {
            if (switchOnAt <= switchOffAt) {
                throw new IllegalArgumentException("Relay thresholds need a positive hysteresis band");
            }
            if (debounceTicks <= 0) {
                throw new IllegalArgumentException("Relay debounce must be positive");
            }
        }
    }

    public enum State {
        OPEN,
        CLOSED
    }

    /** Result of accepting one sample. */
    public record Evaluation(State state, boolean accepted, boolean transitioned, String reason) {
        public Evaluation {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * Deterministic, server-safe relay state machine. Stale or invalid samples never advance the
     * debounce counter. Values inside the dead band cancel a pending transition.
     */
    public static final class Controller {
        private final Thresholds thresholds;
        private State state = State.OPEN;
        private long lastTick = -1L;
        private State pending;
        private int pendingTicks;

        public Controller(Thresholds thresholds) {
            this.thresholds = Objects.requireNonNull(thresholds, "thresholds");
        }

        public Thresholds thresholds() {
            return thresholds;
        }

        public State state() {
            return state;
        }

        public long lastTick() {
            return lastTick;
        }

        public Evaluation accept(Measurement measurement) {
            Objects.requireNonNull(measurement, "measurement");
            if (measurement.tick() <= lastTick) {
                return new Evaluation(state, false, false, "stale_measurement");
            }
            boolean consecutiveTick = lastTick < 0L || measurement.tick() == lastTick + 1L;
            lastTick = measurement.tick();
            if (!measurement.valid()) {
                pending = null;
                pendingTicks = 0;
                return new Evaluation(state, false, false, "invalid_measurement");
            }

            State target = targetFor(measurement.value());
            if (target == null) {
                pending = null;
                pendingTicks = 0;
                return new Evaluation(state, true, false, "within_hysteresis_band");
            }
            if (target == pending && consecutiveTick) {
                pendingTicks++;
            } else {
                pending = target;
                pendingTicks = 1;
            }
            if (pendingTicks < thresholds.debounceTicks()) {
                return new Evaluation(state, true, false, "debouncing");
            }
            state = target;
            pending = null;
            pendingTicks = 0;
            return new Evaluation(state, true, true, "transitioned");
        }

        private State targetFor(long value) {
            if (state == State.OPEN && value >= thresholds.switchOnAt()) {
                return State.CLOSED;
            }
            if (state == State.CLOSED && value <= thresholds.switchOffAt()) {
                return State.OPEN;
            }
            return null;
        }
    }
}
