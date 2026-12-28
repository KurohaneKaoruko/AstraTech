package org.astratech.content.waterpower;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * A short server-session payment window closes replacement/old-NBT replay at the same position.
 * Four tick buckets only; no source discovery, tick listener, world scan or chunk access.
 * Ordinary save/restart continuity additionally lives in the BE's persistent emission timestamp.
 */
final class WaterWheelOutputBudget {
    private static final Map<Level, Window> WINDOWS = new WeakHashMap<>();

    private WaterWheelOutputBudget() { }

    static boolean available(Level level, BlockPos pos) {
        Window window = WINDOWS.get(level);
        if (window == null) return true;
        long now = level.getGameTime();
        if (now < window.latestCommitTick) return false;
        for (Bucket bucket : window.buckets) {
            if (bucket.tick != Long.MIN_VALUE && (bucket.tick > now || now - bucket.tick < WaterWheelBlockEntity.WORK_INTERVAL)
                    && bucket.positions.contains(pos)) return false;
        }
        return true;
    }

    static void commit(Level level, BlockPos pos) {
        long now = level.getGameTime();
        Window window = WINDOWS.computeIfAbsent(level, ignored -> new Window());
        window.latestCommitTick = now;
        Bucket bucket = window.buckets[(int) Math.floorMod(now, (long) WaterWheelBlockEntity.WORK_INTERVAL)];
        if (bucket.tick != now) {
            bucket.positions.clear();
            bucket.tick = now;
        }
        bucket.positions.add(pos.immutable());
    }

    private static final class Window {
        long latestCommitTick = Long.MIN_VALUE;
        final Bucket[] buckets = {new Bucket(), new Bucket(), new Bucket(), new Bucket()};
    }

    private static final class Bucket {
        long tick = Long.MIN_VALUE;
        final Set<BlockPos> positions = new HashSet<>();
    }
}
