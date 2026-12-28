package org.astratech.content.electrochemistry.solar;

import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;

/** Dimension-local, nonextractable destination for the actual source water evaporated by solar trays. */
public final class SolarEvaporationLedger extends SavedData {
    public static final String DATA_NAME = "astratech_solar_evaporation";
    private static final int VERSION = 1;
    private static final Set<String> FIELDS = Set.of("Version", "Model", "EmittedWater",
            "AbsorbedHeatMilliJoules", "CompletedBatches");
    private State state = new State(MaterialLedger.EMPTY, 0L, 0L);
    private CompoundTag quarantinedRaw;

    public SolarEvaporationLedger() { }

    public static SolarEvaporationLedger get(ServerLevel level) {
        return org.astratech.platform.forge.registry.LegacyPayloads.ledger(level, SolarEvaporationLedger::load, SolarEvaporationLedger::new,
                DATA_NAME);
    }

    public synchronized MaterialLedger emittedWater() { return state.water(); }
    public synchronized long absorbedHeatMilliJoules() { return state.heat(); }
    public synchronized long completedBatches() { return state.batches(); }
    public synchronized boolean quarantined() { return quarantinedRaw != null; }

    /** Validates the entire final addition before the machine pays any heat or relinquishes its held water. */
    public synchronized PreparedEmission prepare(MaterialLedger actualWater, long heatMilliJoules) {
        if (quarantinedRaw != null) throw new IllegalStateException("Quarantined solar emission ledger");
        requireWater(actualWater);
        if (actualWater.totalMicrograms() != SolarCrystallizationProcess.EMITTED_WATER_MICROGRAMS
                || heatMilliJoules != SolarCrystallizationProcess.HEAT_MILLIJOULES) {
            throw new IllegalArgumentException("Solar emission must be one complete approved batch");
        }
        State next = new State(state.water().plus(actualWater), Math.addExact(state.heat(), heatMilliJoules),
                Math.incrementExact(state.batches()));
        validate(next);
        return new PreparedEmission(this, state, next);
    }

    /** A receipt is immutable, one use, and becomes stale after any other successful ledger commit. */
    public static final class PreparedEmission {
        private final SolarEvaporationLedger owner;
        private final State expected;
        private final State next;

        private PreparedEmission(SolarEvaporationLedger owner, State expected, State next) {
            this.owner = owner;
            this.expected = expected;
            this.next = next;
        }

        public boolean ready() {
            synchronized (owner) {
                return owner.quarantinedRaw == null && owner.state == expected;
            }
        }

        /** No serialization, arithmetic or external callbacks occur after the owner-state preflight. */
        public void commit() {
            synchronized (owner) {
                if (!ready()) throw new IllegalStateException("Solar emission receipt is stale");
                owner.state = next;
                owner.setDirty();
            }
        }
    }

    public static SolarEvaporationLedger load(CompoundTag tag) {
        SolarEvaporationLedger ledger = new SolarEvaporationLedger();
        try {
            if (!tag.getAllKeys().equals(FIELDS) || !tag.contains("Version", Tag.TAG_INT)
                    || tag.getInt("Version") != VERSION || !tag.contains("Model", Tag.TAG_STRING)
                    || !tag.getString("Model").equals(SolarCrystallizationProcess.MODEL)
                    || !tag.contains("EmittedWater", Tag.TAG_LIST)
                    || !tag.contains("AbsorbedHeatMilliJoules", Tag.TAG_LONG)
                    || !tag.contains("CompletedBatches", Tag.TAG_LONG)) {
                throw new IllegalArgumentException("Unknown solar evaporation ledger schema");
            }
            MaterialLedger water = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, tag.get("EmittedWater")).result().orElseThrow();
            if (!MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, water).result().orElseThrow().equals(tag.get("EmittedWater"))) {
                throw new IllegalArgumentException("Noncanonical or unknown actual water data");
            }
            State restored = new State(water, tag.getLong("AbsorbedHeatMilliJoules"), tag.getLong("CompletedBatches"));
            validate(restored);
            ledger.state = restored;
        } catch (RuntimeException exception) {
            // Preserve the complete opaque body, without attempting to rebuild, drop or reinterpret any part.
            ledger.quarantinedRaw = tag.copy();
        }
        return ledger;
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag) {
        if (quarantinedRaw != null) return quarantinedRaw.copy();
        tag.putInt("Version", VERSION);
        tag.putString("Model", SolarCrystallizationProcess.MODEL);
        tag.put("EmittedWater", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, state.water()).result().orElseThrow());
        tag.putLong("AbsorbedHeatMilliJoules", state.heat());
        tag.putLong("CompletedBatches", state.batches());
        return tag;
    }

    private static void requireWater(MaterialLedger water) {
        if (water == null || water.amountsMicrograms().keySet().stream()
                .anyMatch(lot -> !lot.identity().equals(MaterialCatalog.WATER))) {
            throw new IllegalArgumentException("Solar emission contains something other than actual water");
        }
        // Validate nested actual composition before accepting or persisting a prepared state.
        water.elementalComposition();
    }

    private static void validate(State state) {
        requireWater(state.water());
        if (state.batches() < 0 || state.heat() < 0
                || state.water().totalMicrograms() != Math.multiplyExact(state.batches(),
                SolarCrystallizationProcess.EMITTED_WATER_MICROGRAMS)
                || state.heat() != Math.multiplyExact(state.batches(), SolarCrystallizationProcess.HEAT_MILLIJOULES)) {
            throw new IllegalArgumentException("Inconsistent solar emission totals");
        }
    }

    private record State(MaterialLedger water, long heat, long batches) { }
}
