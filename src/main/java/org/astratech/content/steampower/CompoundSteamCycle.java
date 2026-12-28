package org.astratech.content.steampower;

import net.minecraft.nbt.CompoundTag;

/**
 * One closed 7.2 g parcel, indexed by remaining accepted strokes. No interstage buffer can
 * start another stroke or be offered as a separate energy source. All thermal values are mJ.
 * Saturation envelope: NISTIR 5078, table 2, 0.200 / 0.050 / 0.010 MPa absolute.
 * The existing game's 2,620 kJ/kg rise from 20 C splits into 418 sensible + 2,202 latent.
 * 160 kJ/kg per expansion includes feed-pump and air extraction work. Wet exhaust stays in
 * the engine until the independent condensate commit; only the shaft part goes to a load.
 */
record CompoundSteamCycle(boolean enabled, boolean previousReturn, long switched, long charges,
                          long high, long low, long lostHigh, long lostLow, long warmSince) {
    static final int STAGE = 8, STROKES = 2 * STAGE, RATE = 4, WARM_TICKS = 40;
    static final long COLD = Long.MIN_VALUE;
    static final long SENSIBLE = 3_009_600L;
    static final long LATENT = 15_854_400L;
    static final long STEAM = SENSIBLE + LATENT;
    static final long AUXILIARIES = 4_000L;
    static final long DROP = SteamEngineProcess.SHAFT_PER_WORK_MJ + AUXILIARIES;
    static final long RETAINED = 1_000_000L;
    static final long INTERSTAGE = STEAM - STAGE * DROP;
    static final long CONDENSER = INTERSTAGE - STAGE * DROP;

    static {
        if (STEAM != SteamEngineProcess.WORK_PER_CHARGE * SteamEngineProcess.STEAM_HEAT_PER_WORK_MJ
                || STAGE * DROP != 1_152_000L || CONDENSER != 16_560_000L
                || RETAINED >= SteamEngineProcess.BOILER_REJECT_PER_WORK_MJ * SteamEngineProcess.WORK_PER_CHARGE)
            throw new IllegalStateException("Incompatible steam calibration");
    }

    static CompoundSteamCycle open(boolean automatic, long now) {
        return new CompoundSteamCycle(true, automatic, now, 0, 0, 0, 0, 0, COLD);
    }

    CompoundSteamCycle switchMode(boolean automatic, long now) {
        return new CompoundSteamCycle(!enabled, !enabled && automatic, now, charges, high, low, lostHigh, lostLow, COLD);
    }

    CompoundSteamCycle fire(long now) {
        return new CompoundSteamCycle(true, previousReturn, switched, Math.incrementExact(charges),
                high, low, lostHigh, lostLow, now);
    }

    CompoundSteamCycle expand(int before, int accepted) {
        if (accepted < 1 || accepted > allowance(before)) throw new IllegalArgumentException("Unsafe expansion");
        return new CompoundSteamCycle(true, previousReturn, switched, charges,
                Math.addExact(high, before > STAGE ? accepted : 0), Math.addExact(low, before <= STAGE ? accepted : 0),
                lostHigh, lostLow, warmSince);
    }

    CompoundSteamCycle settle(int remaining, long keepWarm) {
        return new CompoundSteamCycle(enabled, previousReturn, switched, charges, high, low,
                Math.addExact(lostHigh, Math.max(0, remaining - STAGE)),
                Math.addExact(lostLow, Math.min(STAGE, remaining)), keepWarm);
    }

    /** One tick may finish a stage but may never take work from the following pressure band. */
    static int allowance(int remaining) {
        return Math.min(RATE, remaining > STAGE ? remaining - STAGE : remaining);
    }

    static long vaporHeat(int remaining) { return CONDENSER + DROP * remaining; }
    long shellHeat() { return warmSince == COLD ? 0 : RETAINED; }
    boolean warm(long now) { return warmSince != COLD && now >= warmSince && now - warmSince < WARM_TICKS; }
    static int pressure(int remaining) { return remaining > STAGE ? 200 : remaining > 0 ? 50 : 10; }

    CompoundTag save(boolean wet, int remaining) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        tag.putBoolean("Enabled", enabled);
        tag.putBoolean("PreviousReturn", previousReturn);
        tag.putLong("Switched", switched);
        tag.putLong("Charges", charges);
        tag.putLong("High", high);
        tag.putLong("Low", low);
        tag.putLong("LostHigh", lostHigh);
        tag.putLong("LostLow", lostLow);
        tag.putLong("WarmSince", warmSince);
        tag.putLong("Retained", shellHeat());
        tag.putLong("VaporHeat", enabled && wet ? vaporHeat(remaining) : 0);
        tag.putInt("PressureKPa", enabled && wet ? pressure(remaining) : 0);
        return tag;
    }

    static CompoundSteamCycle read(CompoundTag tag) {
        return new CompoundSteamCycle(tag.getBoolean("Enabled"), tag.getBoolean("PreviousReturn"),
                tag.getLong("Switched"), tag.getLong("Charges"), tag.getLong("High"), tag.getLong("Low"),
                tag.getLong("LostHigh"), tag.getLong("LostLow"), tag.getLong("WarmSince"));
    }

    /** Each stage has its own paid, spent, forfeited and outstanding count, even after a downgrade. */
    long validate(long paid, long accepted, int remaining, boolean wet, int progress,
                  long born, long lastTick, long lastOutput, long lastValve, boolean auto) {
        int live = enabled && wet ? remaining : 0;
        int activeHigh = Math.max(0, live - STAGE), activeLow = Math.min(live, STAGE);
        long perStage = Math.multiplyExact(charges, STAGE);
        long legacy = Math.subtractExact(paid, charges);
        long legacyWork = Math.subtractExact(accepted, Math.addExact(high, low));
        boolean inFlight = enabled && wet;
        if (switched < 0 || switched > lastTick || switched > lastValve || charges < 0 || charges > paid
                || high < 0 || low < 0 || lostLow < 0 || lostHigh < 0 || low > high || legacyWork < 0
                || !enabled && previousReturn || enabled && (!auto || switched != lastValve)
                || Math.addExact(Math.addExact(high, lostHigh), activeHigh) != perStage
                || Math.addExact(Math.addExact(low, lostLow), activeLow) != perStage
                || Math.addExact(legacyWork, enabled ? 0 : remaining) > Math.multiplyExact(legacy, SteamEngineProcess.WORK_PER_CHARGE)
                || wet && (born < switched || (enabled ? charges : legacy) < 1)
                || inFlight && (warmSince != born || remaining < STROKES && lastOutput <= born)
                || inFlight && remaining == STROKES && lastOutput >= born
                || warmSince != COLD && (!enabled || warmSince < switched || warmSince > lastTick || charges == 0 || progress != 0)
                || !wet && warmSince != COLD && (lastOutput < switched || warmSince <= lastOutput))
            throw new IllegalArgumentException("Unfunded expansion or invalid pressure state");
        long completedHigh = high - (inFlight ? STAGE - activeHigh : 0);
        long completedLow = low - (inFlight ? STAGE - activeLow : 0);
        if (completedHigh < 0 || completedLow < 0 || completedLow > completedHigh / STAGE * STAGE)
            throw new IllegalArgumentException("Low stage bypassed the first expansion");
        return Math.addExact(shellHeat(), inFlight ? vaporHeat(live) : 0);
    }
}
