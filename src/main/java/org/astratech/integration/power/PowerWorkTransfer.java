package org.astratech.integration.power;

/** Immutable result of one conversion attempt; {@code power} is measured in FE. */
public record PowerWorkTransfer(Direction direction, long work, long power, long stress, long remainder) {
    public PowerWorkTransfer {
        if (direction == null || work < 0 || power < 0 || stress < 0 || remainder < 0) {
            throw new IllegalArgumentException("A power/work transfer cannot contain negative values");
        }
    }

    public static PowerWorkTransfer none(Direction direction) {
        return new PowerWorkTransfer(direction, 0, 0, 0, 0);
    }

    public enum Direction {
        POWER_TO_WORK,
        STRESS_TO_POWER,
        NONE
    }
}
