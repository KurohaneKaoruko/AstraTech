package org.astratech.content.windpower;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * A bounded server-session ledger prevents replacement or pre-output NBT replay from
 * refreshing a position's twenty-tick pulse. No discovery, ticking or chunk access.
 * The BE's persisted timestamp separately preserves ordinary save/restart cooldown.
 */
final class WindTurbineOutputBudget {
    private static final Map<Level, Window> WINDOWS = new WeakHashMap<>();

    private WindTurbineOutputBudget() { }

    static boolean available(Level level, BlockPos pos) {
        Window window = WINDOWS.get(level);
        if (window == null) return true;
        long now = level.getGameTime();
        if (now < window.latestCommitTick) return false;
        for (Bucket bucket : window.buckets) {
            if (bucket.tick != Long.MIN_VALUE
                    && (bucket.tick > now || now - bucket.tick < WindTurbineBlockEntity.PULSE_INTERVAL_TICKS)
                    && bucket.positions.contains(pos)) return false;
        }
        return true;
    }

    static void commit(Level level, BlockPos pos) {
        long now = level.getGameTime();
        Window window = WINDOWS.computeIfAbsent(level, ignored -> new Window());
        window.latestCommitTick = now;
        Bucket bucket = window.buckets[(int) Math.floorMod(now,
                (long) WindTurbineBlockEntity.PULSE_INTERVAL_TICKS)];
        if (bucket.tick != now) {
            bucket.positions.clear();
            bucket.tick = now;
        }
        bucket.positions.add(pos.immutable());
    }

    private static final class Window {
        long latestCommitTick = Long.MIN_VALUE;
        final Bucket[] buckets = new Bucket[WindTurbineBlockEntity.PULSE_INTERVAL_TICKS];

        Window() {
            for (int index = 0; index < buckets.length; index++) buckets[index] = new Bucket();
        }
    }

    private static final class Bucket {
        long tick = Long.MIN_VALUE;
        final Set<BlockPos> positions = new HashSet<>();
    }
}
