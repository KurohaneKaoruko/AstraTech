package org.astratech.content.nativepower;

/** Game work units are independent of FE, Create stress and physical units. */
public enum NativePowerKind {
    HAND_DRIVE("hand_drive", 0, 16),
    SHAFT("native_shaft", 0, 0),
    MOTOR("electric_motor", 8_000, 0),
    GENERATOR("mechanical_generator", 12, 32),
    BUFFER("power_buffer", 16_000, 0);

    private final String id;
    private final int energyCapacity;
    private final int workCapacity;

    NativePowerKind(String id, int energyCapacity, int workCapacity) {
        this.id = id;
        this.energyCapacity = energyCapacity;
        this.workCapacity = workCapacity;
    }

    public String id() {
        return id;
    }

    public int energyCapacity() {
        return energyCapacity;
    }

    public int workCapacity() {
        return workCapacity;
    }

    public boolean isMechanicalSource() {
        return this == HAND_DRIVE || this == MOTOR;
    }
}
