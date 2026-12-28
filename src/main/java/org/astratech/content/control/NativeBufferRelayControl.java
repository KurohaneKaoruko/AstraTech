package org.astratech.content.control;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Game redstone interlock for the existing FE buffer, without a new sensor or material item.
 * Only the selected mode persists. Live output permission always restarts OPEN after load.
 */
public final class NativeBufferRelayControl {
    public static final int SWITCH_ON = 8;
    public static final int SWITCH_OFF = 4;
    public static final int DEBOUNCE_TICKS = 2;
    private boolean enabled;
    private RelayControlContract.Controller controller;
    private long lastTick = Long.MIN_VALUE;

    public boolean enabled() {
        return enabled;
    }

    public boolean closed() {
        return controller != null && controller.state() == RelayControlContract.State.CLOSED;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        resetLiveState();
    }

    public void resetLiveState() {
        controller = new RelayControlContract.Controller(new RelayControlContract.Thresholds(
                SWITCH_ON, SWITCH_OFF, DEBOUNCE_TICKS));
        lastTick = Long.MIN_VALUE;
    }

    /** Samples at most once per tick. An unavailable neighborhood fails OPEN immediately. */
    public void sample(long tick, int signal, boolean neighborhoodLoaded) {
        if (!enabled || tick <= lastTick) return;
        if (lastTick != Long.MIN_VALUE && tick - lastTick > 1) resetLiveState();
        lastTick = tick;
        if (!neighborhoodLoaded || signal < 0 || signal > 15) {
            resetLiveState();
            lastTick = tick;
            return;
        }
        if (controller == null) resetLiveState();
        controller.accept(RelayControlContract.Measurement.valid(tick, signal));
    }

    /** Stale live permission cannot survive a missed tick, removal, or clock rollback. */
    public boolean allowsOutput(long tick) {
        return !enabled || closed() && tick >= lastTick && tick - lastTick <= 1;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        tag.putBoolean("Enabled", enabled);
        return tag;
    }

    /** Missing data is the legacy, unrestricted buffer mode. Malformed data is rejected. */
    public boolean load(CompoundTag tag) {
        setEnabled(false);
        if (tag == null) return true;
        if (!tag.contains("Version", Tag.TAG_INT) || tag.getInt("Version") != 1
                || !tag.contains("Enabled", Tag.TAG_BYTE)
                || tag.getByte("Enabled") < 0 || tag.getByte("Enabled") > 1) return false;
        setEnabled(tag.getBoolean("Enabled"));
        return true;
    }

    /** Vanilla comparator convention: zero empty, 1..14 partly full, 15 full. */
    public static int comparatorSignal(int stored, int capacity) {
        if (capacity <= 0 || stored <= 0) return 0;
        return (int) (14L * Math.min(stored, capacity) / capacity) + 1;
    }
}
