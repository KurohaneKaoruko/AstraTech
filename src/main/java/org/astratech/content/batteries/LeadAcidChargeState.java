package org.astratech.content.batteries;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Reversible active chemistry, source receipts and paid charging state for one flooded lead-acid cell. */
public final class LeadAcidChargeState {
    public static final long CHEMICAL_CAPACITY_FE = 320_000L;
    public static final long RESERVE_FE = 32_000L;
    public static final long CAPACITY_FE = CHEMICAL_CAPACITY_FE - RESERVE_FE;
    public static final long ELECTRODE_SULFATE_MASS = LeadAcidMaterials.ELECTRODE_SULFATE_MASS;
    public static final long INITIAL_ACID_MASS = LeadAcidMaterials.RESERVE_ACID_MASS;
    public static final long INITIAL_WATER_MASS = LeadAcidMaterials.DISCHARGED_WATER_MASS;
    public static final long ACTIVE_MASS = LeadAcidMaterials.ACTIVE_MASS;
    private static final int VERSION = 1;
    private static final Set<String> SAVE_KEYS = Set.of("Version", "Formed", "ChemicalFe", "PendingFe",
            "ChargePhase", "InputFe", "OutputFe", "HeatFe", "Sources", "Phases");
    private static final Set<String> SOURCE_KEYS = Set.of("Negative", "Positive", "Electrolyte");

    public enum Phase {
        NEGATIVE_LEAD, NEGATIVE_SULFATE, POSITIVE_DIOXIDE, POSITIVE_SULFATE, ACID, WATER;

        public MaterialIdentity identity() {
            return switch (this) {
                case NEGATIVE_LEAD -> LeadAcidMaterials.LEAD;
                case NEGATIVE_SULFATE, POSITIVE_SULFATE -> LeadAcidMaterials.LEAD_SULFATE;
                case POSITIVE_DIOXIDE -> LeadAcidMaterials.LEAD_DIOXIDE;
                case ACID -> LeadAcidMaterials.SULFURIC_ACID;
                case WATER -> LeadAcidMaterials.WATER;
            };
        }
    }

    /** Material ledgers and their maps are immutable. Historical source receipts are held separately. */
    public record Snapshot(boolean formed, long chemicalFe, long pendingFe, int chargePhase,
                           long inputFe, long outputFe, long heatFe, Map<Phase, MaterialLedger> materials) {
        public Snapshot {
            Objects.requireNonNull(materials, "Missing phase map");
            if (!materials.keySet().equals(Set.of(Phase.values())) || materials.values().stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("All six material phases are required");
            }
            var copy = new EnumMap<Phase, MaterialLedger>(Phase.class);
            copy.putAll(materials);
            materials = Collections.unmodifiableMap(copy);
        }

        public long storedFe() { return formed ? Math.subtractExact(chemicalFe, RESERVE_FE) : 0; }
        public MaterialLedger phase(Phase phase) { return materials.get(Objects.requireNonNull(phase)); }
    }

    /** Invalid payloads remain available to the owner for opaque quarantine and later recovery. */
    public record LoadResult(LeadAcidChargeState state, String failure, Tag rejected) {
        public LoadResult {
            if ((state != null) == (failure != null)) throw new IllegalArgumentException("Expected either state or failure");
            rejected = rejected == null ? null : rejected.copy();
        }
        public boolean valid() { return state != null; }
        @Override public Tag rejected() { return rejected == null ? null : rejected.copy(); }
    }

    private record Sources(MaterialLedger negative, MaterialLedger positive, MaterialLedger electrolyte) {
        private Sources {
            Objects.requireNonNull(negative); Objects.requireNonNull(positive); Objects.requireNonNull(electrolyte);
        }
        MaterialLedger all() { return negative.plus(positive).plus(electrolyte); }
    }
    private record Proposal(Snapshot next, long transferred) { }
    private final Sources sources;
    private volatile Snapshot current;
    private boolean busy;

    private LeadAcidChargeState(Sources sources, Snapshot snapshot) {
        this.sources = sources;
        validate(sources, snapshot);
        current = snapshot;
    }

    /** The three arguments are retained as supplied. Invalid inputs throw without consuming their matter. */
    public static LeadAcidChargeState discharged(MaterialLedger negative, MaterialLedger positive, MaterialLedger electrolyte) {
        Sources sources = new Sources(negative, positive, electrolyte);
        validateSources(sources);
        var phases = emptyPhases();
        phases.put(Phase.NEGATIVE_SULFATE, negative);
        phases.put(Phase.POSITIVE_SULFATE, positive);
        phases.put(Phase.ACID, select(electrolyte, LeadAcidMaterials.SULFURIC_ACID));
        phases.put(Phase.WATER, select(electrolyte, LeadAcidMaterials.WATER));
        return new LeadAcidChargeState(sources, new Snapshot(false, 0, 0, 0, 0, 0, 0, phases));
    }

    public Snapshot snapshot() { return current; }
    public long chemicalFe() { return current.chemicalFe(); }
    public long storedFe() { return current.storedFe(); }
    public boolean formed() { return current.formed(); }
    public MaterialLedger phase(Phase phase) { return current.phase(phase); }
    public MaterialLedger activeMaterial() { return total(current.materials()); }
    public LeadAcidChargeState copy() { return new LeadAcidChargeState(sources, current); }

    public int receiveEnergy(int maximum, boolean simulate) { return Math.toIntExact(receiveEnergy((long) maximum, simulate)); }
    public int extractEnergy(int maximum, boolean simulate) { return Math.toIntExact(extractEnergy((long) maximum, simulate)); }

    /** A pure quote or atomic payment. The owner supplies per-tick and side-specific budgets. */
    public synchronized long receiveEnergy(long maximum, boolean simulate) {
        if (busy || maximum <= 0) return 0;
        if (simulate) return quoteReceive(current, maximum).transferred();
        busy = true;
        try {
            Proposal proposal = quoteReceive(current, maximum);
            if (proposal.transferred() > 0) current = proposal.next();
            return proposal.transferred();
        } finally { busy = false; }
    }

    /** Formation is irreversible. Usable discharge preserves the paid ten-percent chemical reserve. */
    public synchronized long extractEnergy(long maximum, boolean simulate) {
        if (busy || maximum <= 0) return 0;
        if (simulate) return quoteExtract(current, maximum).transferred();
        busy = true;
        try {
            Proposal proposal = quoteExtract(current, maximum);
            if (proposal.transferred() > 0) current = proposal.next();
            return proposal.transferred();
        } finally { busy = false; }
    }

    private Proposal quoteReceive(Snapshot before, long maximum) {
        long space = Math.subtractExact(CHEMICAL_CAPACITY_FE, before.chemicalFe());
        if (space == 0) return new Proposal(before, 0);
        long required = Math.subtractExact(cost(before.chargePhase(), space), before.pendingFe());
        long accepted = Math.min(Math.min(maximum, required), Math.subtractExact(Long.MAX_VALUE, before.inputFe()));
        if (accepted <= 0) return new Proposal(before, 0);
        try {
            long paid = Math.addExact(before.pendingFe(), accepted);
            long low = 0, high = space;
            while (low < high) {
                long middle = low + (high - low + 1) / 2;
                if (cost(before.chargePhase(), middle) <= paid) low = middle; else high = middle - 1;
            }
            long steps = low, used = cost(before.chargePhase(), steps);
            long chemical = Math.addExact(before.chemicalFe(), steps);
            Map<Phase, MaterialLedger> phases = steps == 0 ? before.materials() : react(before.materials(), steps, true);
            Snapshot after = new Snapshot(before.formed() || chemical == CHEMICAL_CAPACITY_FE, chemical,
                    Math.subtractExact(paid, used), (int) ((before.chargePhase() + steps) % 4),
                    Math.addExact(before.inputFe(), accepted), before.outputFe(),
                    Math.addExact(before.heatFe(), Math.subtractExact(used, steps)), phases);
            validate(sources, after);
            conserved(before, after);
            return new Proposal(after, accepted);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return new Proposal(before, 0);
        }
    }

    private Proposal quoteExtract(Snapshot before, long maximum) {
        long steps = Math.min(maximum, before.storedFe());
        if (steps <= 0) return new Proposal(before, 0);
        try {
            Snapshot after = new Snapshot(true, Math.subtractExact(before.chemicalFe(), steps), before.pendingFe(),
                    before.chargePhase(), before.inputFe(), Math.addExact(before.outputFe(), steps), before.heatFe(),
                    react(before.materials(), steps, false));
            validate(sources, after);
            conserved(before, after);
            return new Proposal(after, steps);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return new Proposal(before, 0);
        }
    }

    private static long cost(int phase, long steps) {
        if (steps == 0) return 0;
        long firstOverhead = (4 - phase) % 4;
        long heat = steps <= firstOverhead ? 0 : 1 + (steps - 1 - firstOverhead) / 4;
        return Math.addExact(steps, heat);
    }

    private static Map<Phase, MaterialLedger> react(Map<Phase, MaterialLedger> before, long steps, boolean charge) {
        var after = new EnumMap<Phase, MaterialLedger>(Phase.class);
        after.putAll(before);
        if (charge) {
            take(after, Phase.NEGATIVE_SULFATE, steps); take(after, Phase.POSITIVE_SULFATE, steps);
            after.put(Phase.WATER, takeWater(after.get(Phase.WATER), Math.multiplyExact(225, steps)));
            add(after, Phase.NEGATIVE_LEAD, steps); add(after, Phase.POSITIVE_DIOXIDE, steps); add(after, Phase.ACID, steps);
        } else {
            take(after, Phase.NEGATIVE_LEAD, steps); take(after, Phase.POSITIVE_DIOXIDE, steps); take(after, Phase.ACID, steps);
            add(after, Phase.NEGATIVE_SULFATE, steps); add(after, Phase.POSITIVE_SULFATE, steps); add(after, Phase.WATER, steps);
        }
        return after;
    }

    private static void add(Map<Phase, MaterialLedger> phases, Phase phase, long steps) {
        MaterialComposition unit = unit(phase);
        MaterialLot product = phase.identity().kind() == MaterialKind.ELEMENT ? MaterialLot.fixed(phase.identity())
                : new MaterialLot(phase.identity(), elements(unit));
        phases.put(phase, phases.get(phase).plus(MaterialLedger.of(product, Math.multiplyExact(unit.totalMicrograms(), steps))));
    }

    /** Split only actual source roots. A reused lot keeps its exact basis whenever it remains representable. */
    private static void take(Map<Phase, MaterialLedger> phases, Phase phase, long steps) {
        MaterialLedger source = phases.get(phase);
        long left = Math.multiplyExact(unit(phase).totalMicrograms(), steps);
        boolean alignedRoots = source.amountsMicrograms().entrySet().stream().allMatch(entry -> {
            long unitMass = unit(phase).totalMicrograms();
            return entry.getValue() % unitMass == 0
                    && actual(entry.getKey(), entry.getValue()).equals(unit(phase).times(entry.getValue() / unitMass));
        });
        if (!alignedRoots) {
            // Recombined actual samples can balance as one physical phase while their individual
            // roots have complementary rounding. React only the exact aggregate, retaining the
            // original source receipts and constructing the remainder from actual matter.
            long remainder = Math.subtractExact(source.totalMicrograms(), left);
            MaterialComposition rest = source.elementalComposition().minus(unit(phase).times(steps));
            phases.put(phase, remainder == 0 ? MaterialLedger.EMPTY : MaterialLedger.of(
                    new MaterialLot(phase.identity(), elements(rest)), remainder));
            return;
        }
        var kept = new LinkedHashMap<MaterialLot, Long>();
        for (var entry : source.amountsMicrograms().entrySet()) {
            long taken = Math.min(left, entry.getValue());
            long remainder = Math.subtractExact(entry.getValue(), taken);
            if (remainder > 0) {
                MaterialComposition rest = actual(entry.getKey(), entry.getValue())
                        .minus(unit(phase).times(taken / unit(phase).totalMicrograms()));
                keep(kept, remainderLot(entry.getKey(), remainder, rest), remainder);
            }
            left = Math.subtractExact(left, taken);
        }
        if (left != 0) throw new IllegalArgumentException("Insufficient actual phase " + phase);
        phases.put(phase, new MaterialLedger(kept));
    }

    /** Exact 9-µg H2O slices leave each source's actual rounding in its complementary water remainder. */
    private static MaterialLedger takeWater(MaterialLedger water, long wanted) {
        if (wanted % 9 != 0) throw new IllegalArgumentException("Water reaction must contain complete integer H2O slices");
        long left = wanted;
        var kept = new LinkedHashMap<MaterialLot, Long>();
        for (var entry : water.amountsMicrograms().entrySet()) {
            MaterialComposition original = actual(entry.getKey(), entry.getValue());
            long units = Math.min(left / 9, Math.min(entry.getValue() / 9,
                    Math.min(original.elements().getOrDefault("hydrogen", 0L), original.elements().getOrDefault("oxygen", 0L) / 8)));
            long taken = Math.multiplyExact(9, units), remainder = Math.subtractExact(entry.getValue(), taken);
            if (remainder > 0) {
                MaterialComposition rest = original.minus(new MaterialComposition(units == 0 ? Map.of()
                        : Map.of("hydrogen", units, "oxygen", Math.multiplyExact(8, units))));
                keep(kept, remainderLot(entry.getKey(), remainder, rest), remainder);
            }
            left = Math.subtractExact(left, taken);
        }
        if (left != 0) throw new IllegalArgumentException("Insufficient representable actual water");
        return new MaterialLedger(kept);
    }

    private static MaterialLot remainderLot(MaterialLot original, long mass, MaterialComposition actualRemainder) {
        if (mass % original.basisMicrograms() == 0
                && actual(original, mass).equals(actualRemainder)) return original;
        return new MaterialLot(original.identity(), elements(actualRemainder));
    }

    private static void keep(Map<MaterialLot, Long> target, MaterialLot lot, long mass) {
        target.merge(lot, mass, Math::addExact);
    }

    private static MaterialComposition actual(MaterialLot lot, long mass) {
        return MaterialLedger.of(lot, mass).elementalComposition();
    }

    private static MaterialLedger elements(MaterialComposition composition) {
        var values = new LinkedHashMap<MaterialLot, Long>();
        composition.elements().forEach((element, mass) -> values.put(MaterialLot.fixed(MaterialDefinitions.pureElement(element)), mass));
        return new MaterialLedger(values);
    }

    private static MaterialComposition unit(Phase phase) {
        return switch (phase) {
            case NEGATIVE_LEAD -> new MaterialComposition(Map.of("lead", 1_294L));
            case POSITIVE_DIOXIDE -> new MaterialComposition(Map.of("lead", 1_294L, "oxygen", 200L));
            case NEGATIVE_SULFATE, POSITIVE_SULFATE -> new MaterialComposition(Map.of("lead", 1_294L, "sulfur", 200L, "oxygen", 400L));
            case ACID -> new MaterialComposition(Map.of("hydrogen", 25L, "sulfur", 400L, "oxygen", 800L));
            case WATER -> new MaterialComposition(Map.of("hydrogen", 25L, "oxygen", 200L));
        };
    }

    private static void validateSources(Sources sources) {
        requirePhase(sources.negative(), Phase.NEGATIVE_SULFATE, ELECTRODE_SULFATE_MASS);
        requirePhase(sources.positive(), Phase.POSITIVE_SULFATE, ELECTRODE_SULFATE_MASS);
        MaterialLedger acid = select(sources.electrolyte(), LeadAcidMaterials.SULFURIC_ACID);
        MaterialLedger water = select(sources.electrolyte(), LeadAcidMaterials.WATER);
        if (!acid.plus(water).equals(sources.electrolyte())) throw new IllegalArgumentException("Unexpected electrolyte phase");
        requirePhase(acid, Phase.ACID, INITIAL_ACID_MASS);
        requirePhase(water, Phase.WATER, INITIAL_WATER_MASS);
        if (sources.all().totalMicrograms() != ACTIVE_MASS) throw new IllegalArgumentException("Initial active mass does not close");
    }

    private static void validate(Sources sources, Snapshot state) {
        long chemical = state.chemicalFe();
        if (chemical < 0 || chemical > CHEMICAL_CAPACITY_FE || state.inputFe() < 0 || state.outputFe() < 0 || state.heatFe() < 0
                || state.pendingFe() < 0 || state.pendingFe() > 1 || state.chargePhase() < 0 || state.chargePhase() > 3
                || state.pendingFe() != 0 && (state.chargePhase() != 0 || chemical == CHEMICAL_CAPACITY_FE)) {
            throw new IllegalArgumentException("Invalid charge or energy counter range");
        }
        long completed = Math.addExact(state.outputFe(), chemical);
        long expectedHeat = Math.addExact(completed / 4, completed % 4 == 0 ? 0 : 1);
        long accounted = Math.addExact(Math.addExact(completed, state.pendingFe()), state.heatFe());
        if (state.chargePhase() != completed % 4 || state.heatFe() != expectedHeat || accounted != state.inputFe()
                || state.formed() && (chemical < RESERVE_FE || completed < CHEMICAL_CAPACITY_FE)
                || !state.formed() && (state.outputFe() != 0 || chemical == CHEMICAL_CAPACITY_FE)) {
            throw new IllegalArgumentException("Saved energy history or formation does not match charging chemistry");
        }
        long sulfate = Math.multiplyExact(1_894, Math.subtractExact(CHEMICAL_CAPACITY_FE, chemical));
        requirePhase(state.phase(Phase.NEGATIVE_LEAD), Phase.NEGATIVE_LEAD, Math.multiplyExact(1_294, chemical));
        requirePhase(state.phase(Phase.POSITIVE_DIOXIDE), Phase.POSITIVE_DIOXIDE, Math.multiplyExact(1_494, chemical));
        requirePhase(state.phase(Phase.NEGATIVE_SULFATE), Phase.NEGATIVE_SULFATE, sulfate);
        requirePhase(state.phase(Phase.POSITIVE_SULFATE), Phase.POSITIVE_SULFATE, sulfate);
        requirePhase(state.phase(Phase.ACID), Phase.ACID, Math.addExact(INITIAL_ACID_MASS, Math.multiplyExact(1_225, chemical)));
        requirePhase(state.phase(Phase.WATER), Phase.WATER, Math.subtractExact(INITIAL_WATER_MASS, Math.multiplyExact(225, chemical)));
        MaterialLedger material = total(state.materials());
        if (material.totalMicrograms() != ACTIVE_MASS || !material.elementalComposition().equals(sources.all().elementalComposition())) {
            throw new IllegalArgumentException("Actual active phases no longer close against the original source ledgers");
        }
    }

    private static void requirePhase(MaterialLedger ledger, Phase phase, long expectedMass) {
        if (ledger.totalMicrograms() != expectedMass) throw new IllegalArgumentException("Incorrect phase mass " + phase);
        if (phase != Phase.WATER) {
            long unitMass = unit(phase).totalMicrograms();
            if (expectedMass % unitMass != 0
                    || !ledger.elementalComposition().equals(unit(phase).times(expectedMass / unitMass))) {
                throw new IllegalArgumentException("Phase aggregate is not an exact supported reaction batch in " + phase);
            }
        }
        for (var entry : ledger.amountsMicrograms().entrySet()) {
            MaterialLot lot = entry.getKey();
            if (!lot.identity().equals(phase.identity())) {
                throw new IllegalArgumentException("Incorrect source identity in " + phase);
            }
            MaterialComposition composition = actual(lot, entry.getValue());
            if (phase == Phase.WATER) {
                if (!Set.of("hydrogen", "oxygen").containsAll(composition.elements().keySet()))
                    throw new IllegalArgumentException("Water carries a foreign element");
            }
        }
    }

    private static void conserved(Snapshot before, Snapshot after) {
        MaterialLedger first = total(before.materials()), second = total(after.materials());
        if (first.totalMicrograms() != second.totalMicrograms() || !first.elementalComposition().equals(second.elementalComposition())) {
            throw new IllegalArgumentException("Charge transfer does not conserve actual material");
        }
    }

    private static EnumMap<Phase, MaterialLedger> emptyPhases() {
        var phases = new EnumMap<Phase, MaterialLedger>(Phase.class);
        for (Phase phase : Phase.values()) phases.put(phase, MaterialLedger.EMPTY);
        return phases;
    }

    private static MaterialLedger select(MaterialLedger ledger, MaterialIdentity identity) {
        var selected = new LinkedHashMap<MaterialLot, Long>();
        ledger.amountsMicrograms().forEach((lot, mass) -> { if (lot.identity().equals(identity)) selected.put(lot, mass); });
        return new MaterialLedger(selected);
    }

    private static MaterialLedger total(Map<Phase, MaterialLedger> phases) {
        MaterialLedger total = MaterialLedger.EMPTY;
        for (Phase phase : Phase.values()) total = total.plus(phases.get(phase));
        return total;
    }

    public CompoundTag save() {
        Snapshot state = current;
        CompoundTag saved = new CompoundTag();
        saved.putInt("Version", VERSION); saved.putBoolean("Formed", state.formed());
        saved.putLong("ChemicalFe", state.chemicalFe()); saved.putLong("PendingFe", state.pendingFe());
        saved.putInt("ChargePhase", state.chargePhase()); saved.putLong("InputFe", state.inputFe());
        saved.putLong("OutputFe", state.outputFe()); saved.putLong("HeatFe", state.heatFe());
        CompoundTag origin = new CompoundTag();
        origin.put("Negative", encode(sources.negative())); origin.put("Positive", encode(sources.positive()));
        origin.put("Electrolyte", encode(sources.electrolyte())); saved.put("Sources", origin);
        CompoundTag phases = new CompoundTag();
        for (Phase phase : Phase.values()) phases.put(phase.name(), encode(state.phase(phase)));
        saved.put("Phases", phases);
        return saved;
    }

    public static LoadResult load(Tag raw) {
        try {
            if (!(raw instanceof CompoundTag saved) || !saved.getAllKeys().equals(SAVE_KEYS)
                    || !saved.contains("Version", Tag.TAG_INT) || saved.getInt("Version") != VERSION
                    || !saved.contains("Formed", Tag.TAG_BYTE) || saved.getByte("Formed") < 0 || saved.getByte("Formed") > 1
                    || !saved.contains("ChargePhase", Tag.TAG_INT) || !saved.contains("Sources", Tag.TAG_COMPOUND)
                    || !saved.contains("Phases", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Unknown or malformed charge-state schema");
            }
            for (String counter : Set.of("ChemicalFe", "PendingFe", "InputFe", "OutputFe", "HeatFe"))
                if (!saved.contains(counter, Tag.TAG_LONG)) throw new IllegalArgumentException("Counter must be an exact long " + counter);
            CompoundTag origin = saved.getCompound("Sources");
            if (!origin.getAllKeys().equals(SOURCE_KEYS)) throw new IllegalArgumentException("Unknown source receipt field");
            Sources sources = new Sources(decode(origin.get("Negative")), decode(origin.get("Positive")), decode(origin.get("Electrolyte")));
            validateSources(sources);
            CompoundTag phaseData = saved.getCompound("Phases");
            var expected = new java.util.HashSet<String>();
            for (Phase phase : Phase.values()) expected.add(phase.name());
            if (!phaseData.getAllKeys().equals(expected)) throw new IllegalArgumentException("Unknown or missing material phase");
            var phases = emptyPhases();
            for (Phase phase : Phase.values()) phases.put(phase, decode(phaseData.get(phase.name())));
            Snapshot snapshot = new Snapshot(saved.getBoolean("Formed"), saved.getLong("ChemicalFe"),
                    saved.getLong("PendingFe"), saved.getInt("ChargePhase"), saved.getLong("InputFe"),
                    saved.getLong("OutputFe"), saved.getLong("HeatFe"), phases);
            LeadAcidChargeState result = new LeadAcidChargeState(sources, snapshot);
            if (!result.save().equals(saved)) throw new IllegalArgumentException("Noncanonical charge-state data");
            return new LoadResult(result, null, null);
        } catch (RuntimeException invalid) {
            return new LoadResult(null, invalid.getClass().getSimpleName() + " / " + String.valueOf(invalid.getMessage()), raw);
        }
    }

    private static Tag encode(MaterialLedger ledger) {
        return MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, ledger).result().orElseThrow();
    }

    private static MaterialLedger decode(Tag raw) {
        if (raw == null) throw new IllegalArgumentException("Missing material ledger");
        MaterialLedger ledger = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, raw).result().orElseThrow();
        if (!encode(ledger).equals(raw)) throw new IllegalArgumentException("Unknown or noncanonical material ledger data");
        return ledger;
    }
}
