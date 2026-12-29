package org.astratech.content.batteries;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LeadAcidChargeGameTests {
    private static final long CHEMICAL = LeadAcidChargeState.CHEMICAL_CAPACITY_FE;
    private static final long RESERVE = LeadAcidChargeState.RESERVE_FE;
    private static final long USABLE = LeadAcidChargeState.CAPACITY_FE;
    private static final long SULFATE = LeadAcidChargeState.ELECTRODE_SULFATE_MASS;
    private static final long ACID = LeadAcidChargeState.INITIAL_ACID_MASS;
    private static final long WATER = LeadAcidChargeState.INITIAL_WATER_MASS;

    private static MaterialLedger amount(MaterialIdentity identity, long mass) {
        return LeadAcidMaterials.amount(identity, mass);
    }
    private static MaterialLedger sulfate() { return amount(LeadAcidMaterials.LEAD_SULFATE, SULFATE); }
    private static MaterialLedger acid() { return amount(LeadAcidMaterials.SULFURIC_ACID, ACID); }
    private static MaterialLedger water() { return amount(LeadAcidMaterials.WATER, WATER); }
    private static LeadAcidChargeState fresh() {
        return LeadAcidChargeState.discharged(sulfate(), sulfate(), acid().plus(water()));
    }
    private static MaterialLedger elements(Map<String, Long> masses) {
        var actual = new LinkedHashMap<MaterialLot, Long>();
        masses.forEach((element, mass) -> actual.put(MaterialLot.fixed(MaterialDefinitions.pureElement(element)), mass));
        return new MaterialLedger(actual);
    }
    private static Tag encode(MaterialLedger ledger) {
        return MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, ledger).result().orElseThrow();
    }
    private static void unchanged(GameTestHelper h, LeadAcidChargeState state, CompoundTag before, String message) {
        h.assertTrue(state.save().equals(before), message);
    }
    private static void closes(GameTestHelper h, LeadAcidChargeState state, MaterialComposition original) {
        var snapshot = state.snapshot();
        h.assertTrue(state.activeMaterial().totalMicrograms() == LeadAcidChargeState.ACTIVE_MASS,
                "Actual active mass stays in the six phases");
        h.assertTrue(state.activeMaterial().elementalComposition().equals(original),
                "Every actual element remains conserved");
        h.assertTrue(snapshot.inputFe() == Math.addExact(Math.addExact(snapshot.outputFe(), snapshot.chemicalFe()),
                Math.addExact(snapshot.pendingFe(), snapshot.heatFe())), "Paid FE closes against chemical FE, output, pending and heat");
    }
    private static LeadAcidChargeState reload(GameTestHelper h, LeadAcidChargeState state) {
        var saved = state.save();
        var result = LeadAcidChargeState.load(saved);
        h.assertTrue(result.valid() && result.state() != null && result.failure() == null && result.rejected() == null,
                "Canonical actual charge state reloads successfully");
        h.assertTrue(result.state().save().equals(saved), "Reload retains exact lots, receipts and paid progress");
        return result.state();
    }
    private static void rejects(GameTestHelper h, Runnable call, String message) {
        boolean rejected = false;
        try { call.run(); } catch (IllegalArgumentException | ArithmeticException expected) { rejected = true; }
        h.assertTrue(rejected, message);
    }
    private static void rejectsTag(GameTestHelper h, Tag raw, String message) {
        Tag exact = raw == null ? null : raw.copy();
        var result = LeadAcidChargeState.load(raw);
        h.assertTrue(!result.valid() && result.state() == null && result.failure() != null, message);
        h.assertTrue(exact == null ? result.rejected() == null : exact.equals(result.rejected()),
                "Invalid payload remains available for exact quarantine");
        if (raw instanceof CompoundTag compound) {
            compound.putString("MutationAfterReject", "caller");
            h.assertTrue(exact.equals(result.rejected()), "Quarantine does not alias caller NBT");
            var returned = (CompoundTag) result.rejected();
            returned.putString("MutationAfterRead", "caller");
            h.assertTrue(exact.equals(result.rejected()), "Reading quarantine returns a defensive copy");
        }
    }
    private static void rejectsMutation(GameTestHelper h, CompoundTag good, Consumer<CompoundTag> mutate, String message) {
        var bad = good.copy();
        mutate.accept(bad);
        rejectsTag(h, bad, message);
    }
    private static void sameChemistry(GameTestHelper h, LeadAcidChargeState a, LeadAcidChargeState b) {
        var first = a.snapshot();
        var second = b.snapshot();
        h.assertTrue(first.formed() == second.formed() && first.chemicalFe() == second.chemicalFe()
                && first.pendingFe() == second.pendingFe() && first.chargePhase() == second.chargePhase()
                && first.inputFe() == second.inputFe() && first.outputFe() == second.outputFe()
                && first.heatFe() == second.heatFe(), "Transfer slicing preserves the same paid energy and formation state");
        for (var phase : LeadAcidChargeState.Phase.values()) {
            h.assertTrue(a.phase(phase).totalMicrograms() == b.phase(phase).totalMicrograms()
                    && a.phase(phase).elementalComposition().equals(b.phase(phase).elementalComposition()),
                    "Transfer slicing preserves actual phase chemistry for " + phase);
        }
        h.assertTrue(a.save().getCompound("Sources").equals(b.save().getCompound("Sources")),
                "Transfer slicing never replaces historical source receipts");
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void firstFormationConsumes400000FeAndConservesActualMatter(GameTestHelper h) {
        var state = fresh();
        var original = state.activeMaterial().elementalComposition();
        var initial = state.save();
        h.assertTrue(!state.formed() && state.storedFe() == 0 && state.chemicalFe() == 0,
                "An immersed cell starts unformed with no paid charge");
        h.assertTrue(state.extractEnergy(Long.MAX_VALUE, false) == 0, "Unformed plates cannot deliver energy");
        unchanged(h, state, initial, "Rejected initial discharge leaves all material unchanged");
        h.assertTrue(state.receiveEnergy(399_999L, false) == 399_999L, "Partial formation accepts its exact payment");
        h.assertTrue(state.chemicalFe() == 319_999L && !state.formed() && state.storedFe() == 0,
                "Almost complete formation still has no usable discharge");
        h.assertTrue(state.extractEnergy(1, false) == 0, "Formation cannot be bypassed by extracting one FE");
        state = reload(h, state);
        h.assertTrue(state.receiveEnergy(1, false) == 1 && state.formed(), "The final paid chemical step finishes formation");
        h.assertTrue(state.chemicalFe() == CHEMICAL && state.storedFe() == USABLE
                && state.snapshot().inputFe() == 400_000L && state.snapshot().heatFe() == 80_000L
                && state.snapshot().pendingFe() == 0 && state.snapshot().outputFe() == 0,
                "Formation is exactly 400000 input = 320000 chemical + 80000 heat");
        h.assertTrue(state.phase(LeadAcidChargeState.Phase.NEGATIVE_LEAD).totalMicrograms() == 414_080_000L
                && state.phase(LeadAcidChargeState.Phase.POSITIVE_DIOXIDE).totalMicrograms() == 478_080_000L
                && state.phase(LeadAcidChargeState.Phase.ACID).totalMicrograms() == 588_000_000L
                && state.phase(LeadAcidChargeState.Phase.WATER).totalMicrograms() == 1_176_000_000L,
                "Full formation has the balanced lead, dioxide, acid and water masses");
        h.assertTrue(state.phase(LeadAcidChargeState.Phase.NEGATIVE_SULFATE).equals(MaterialLedger.EMPTY)
                && state.phase(LeadAcidChargeState.Phase.POSITIVE_SULFATE).equals(MaterialLedger.EMPTY),
                "Full formation converts both actual sulfate electrodes");
        h.assertTrue(state.save().getCompound("Sources").equals(initial.getCompound("Sources")),
                "Original feed lots are retained as historical receipts");
        closes(h, state, original);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void usableCycleDelivers288000FePreservesReserveAndRechargesFor360000(GameTestHelper h) {
        var state = fresh();
        var original = state.activeMaterial().elementalComposition();
        h.assertTrue(state.receiveEnergy(Long.MAX_VALUE, false) == 400_000L, "A huge offer accepts only full formation cost");
        var full = state.save();
        h.assertTrue(state.receiveEnergy(Long.MAX_VALUE, false) == 0, "Full chemistry refuses additional charge");
        unchanged(h, state, full, "Full-cell rejection does not consume matter or add FE");
        h.assertTrue(state.extractEnergy(Long.MAX_VALUE, false) == USABLE && state.storedFe() == 0
                && state.chemicalFe() == RESERVE && state.formed(), "Usable discharge retains the formed ten-percent chemical reserve");
        var depleted = state.save();
        h.assertTrue(state.extractEnergy(1, false) == 0, "The chemical reserve cannot be extracted");
        unchanged(h, state, depleted, "Reserve rejection changes no phases or counters");
        state = reload(h, state);
        h.assertTrue(state.receiveEnergy(Long.MAX_VALUE, false) == 360_000L && state.storedFe() == USABLE,
                "A normal complete recharge costs 360000 FE");
        h.assertTrue(state.snapshot().inputFe() == 760_000L && state.snapshot().outputFe() == 288_000L
                && state.snapshot().heatFe() == 152_000L, "A full normal cycle adds exactly 72000 FE heat");
        h.assertTrue(state.extractEnergy(Integer.MAX_VALUE, false) == USABLE, "The int API obeys usable capacity");
        closes(h, state, original);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void singleFePaymentsSimulationAndCopiesKeepIndependentPaidState(GameTestHelper h) {
        var state = fresh();
        h.assertTrue(state.receiveEnergy(1, false) == 1 && state.chemicalFe() == 0
                && state.snapshot().pendingFe() == 1 && state.snapshot().heatFe() == 0,
                "The first FE remains pending until the two-FE chemical step is paid");
        var pending = state.save();
        h.assertTrue(state.receiveEnergy(1, true) == 1 && state.extractEnergy(Long.MAX_VALUE, true) == 0,
                "Simulation quotes payment without enabling discharge");
        unchanged(h, state, pending, "Quotes preserve pending FE and exact material lots");
        var copy = state.copy();
        h.assertTrue(copy != state && copy.save().equals(pending), "A copy begins with the identical immutable paid snapshot");
        h.assertTrue(copy.receiveEnergy(1, false) == 1 && copy.chemicalFe() == 1 && copy.snapshot().heatFe() == 1,
                "The copied pending payment completes exactly one chemical step");
        unchanged(h, state, pending, "Committing a copy cannot mutate its source");
        state = reload(h, state);
        for (int index = 0; index < 127; index++) {
            var before = state.save();
            h.assertTrue(state.receiveEnergy(1, true) == 1, "One-FE simulation remains payable");
            unchanged(h, state, before, "Repeated one-FE quotes do not commit chemistry");
            h.assertTrue(state.receiveEnergy(1, false) == 1, "One-FE payments are retained across cost phases");
            if (index % 17 == 0) state = reload(h, state);
        }
        var bulk = fresh();
        h.assertTrue(bulk.receiveEnergy(128, false) == 128, "The equivalent bulk payment is accepted");
        sameChemistry(h, state, bulk);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void randomSlicingAndReloadPreserveQuotesAndChemistry(GameTestHelper h) {
        var state = fresh();
        var original = state.activeMaterial().elementalComposition();
        var control = fresh();
        state.receiveEnergy(400_000L, false);
        control.receiveEnergy(400_000L, false);
        var random = new Random(0x1EADAC1DL);
        for (int iteration = 0; iteration < 128; iteration++) {
            boolean charging = random.nextBoolean();
            long offered = 1 + random.nextInt(20_000);
            var before = state.save();
            long quoted = charging ? state.receiveEnergy(offered, true) : state.extractEnergy(offered, true);
            unchanged(h, state, before, "Random quotes preserve the exact serialized cell");
            long accepted = charging ? state.receiveEnergy(offered, false) : state.extractEnergy(offered, false);
            h.assertTrue(accepted == quoted && accepted >= 0 && accepted <= offered,
                    "A stable cell commits precisely its quote");
            long remaining = accepted;
            while (remaining > 0) {
                long slice = Math.min(remaining, 1 + random.nextInt(8_000));
                long paid = charging ? control.receiveEnergy(slice, false) : control.extractEnergy(slice, false);
                h.assertTrue(paid == slice, "Equivalent control slices accept the already quoted budget");
                remaining -= paid;
            }
            sameChemistry(h, state, control);
            closes(h, state, original);
            if (iteration % 13 == 0) state = reload(h, state);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void actualNondefaultWaterLotsSurviveFormationCyclingAndReload(GameTestHelper h) {
        var customLot = new MaterialLot(LeadAcidMaterials.WATER,
                elements(Map.of("hydrogen", 138_666_666L, "oxygen", 1_109_333_334L)));
        var actualWater = MaterialLedger.of(customLot, WATER);
        h.assertTrue(!actualWater.elementalComposition().equals(water().elementalComposition()),
                "The fixture carries a real legal nondefault water rounding");
        var electrolyte = acid().plus(actualWater);
        var state = LeadAcidChargeState.discharged(sulfate(), sulfate(), electrolyte);
        var original = state.activeMaterial().elementalComposition();
        var receipt = encode(electrolyte);
        h.assertTrue(state.phase(LeadAcidChargeState.Phase.WATER).equals(actualWater), "Initialization retains actual water roots");
        h.assertTrue(state.receiveEnergy(400_000L, false) == 400_000L, "Nondefault water supports full balanced formation");
        closes(h, state, original);
        h.assertTrue(state.phase(LeadAcidChargeState.Phase.WATER).elementalComposition()
                .equals(new MaterialComposition(Map.of("hydrogen", 130_666_666L, "oxygen", 1_045_333_334L))),
                "Consumed water leaves the exact original complementary elemental remainder");
        state = reload(h, state);
        h.assertTrue(state.extractEnergy(USABLE, false) == USABLE && state.receiveEnergy(360_000L, false) == 360_000L,
                "Actual rounded water remains usable through a complete normal cycle");
        closes(h, state, original);
        state = reload(h, state);
        h.assertTrue(state.save().getCompound("Sources").get("Electrolyte").equals(receipt),
                "Source receipts preserve the real electrolyte instead of a default replacement");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void surplusAndWrongIdentityFeedsAreRejectedWithoutReplacingSources(GameTestHelper h) {
        var sulfate = sulfate();
        var electrolyte = acid().plus(water());
        var actual = encode(sulfate);
        var actualElectrolyte = encode(electrolyte);
        rejects(h, () -> LeadAcidChargeState.discharged(amount(LeadAcidMaterials.LEAD_SULFATE, SULFATE + 1_894L),
                sulfate, electrolyte), "Surplus electrode material cannot disappear into a fixed cell");
        rejects(h, () -> LeadAcidChargeState.discharged(sulfate, sulfate,
                electrolyte.plus(amount(MaterialDefinitions.pureElement("iron"), 1))), "Foreign electrolyte material remains rejected");
        rejects(h, () -> LeadAcidChargeState.discharged(amount(LeadAcidMaterials.LEAD, SULFATE),
                sulfate, electrolyte), "Lead metal cannot masquerade as initial sulfate");
        h.assertTrue(encode(sulfate).equals(actual) && encode(electrolyte).equals(actualElectrolyte),
                "Rejected initialization cannot mutate caller-owned immutable source ledgers");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void complementarySourceRootsAndNestedWaterRetainActualReceiptsThroughCycling(GameTestHelper h) {
        var sulfateSplit = sulfate().partition(1);
        var actualSulfate = sulfateSplit.portion().plus(sulfateSplit.remainder());
        var acidSplit = acid().partition(1);
        var actualAcid = acidSplit.portion().plus(acidSplit.remainder());
        var nestedWater = MaterialLedger.of(new MaterialLot(LeadAcidMaterials.WATER, water()), WATER);
        var state = LeadAcidChargeState.discharged(actualSulfate, actualSulfate, actualAcid.plus(nestedWater));
        var original = state.activeMaterial().elementalComposition();
        var sources = state.save().getCompound("Sources").copy();
        h.assertTrue(state.phase(LeadAcidChargeState.Phase.NEGATIVE_SULFATE).equals(actualSulfate)
                && state.phase(LeadAcidChargeState.Phase.ACID).equals(actualAcid)
                && state.phase(LeadAcidChargeState.Phase.WATER).equals(nestedWater),
                "Initialization retains the real complementary and nested source lots");
        h.assertTrue(state.receiveEnergy(400_000L, false) == 400_000L && state.formed(),
                "Complete exact aggregates support formation despite complementary per-root rounding");
        closes(h, state, original);
        state = reload(h, state);
        h.assertTrue(state.extractEnergy(USABLE, false) == USABLE && state.receiveEnergy(360_000L, false) == 360_000L,
                "Recombined source phases remain reversible through a complete normal cycle");
        closes(h, state, original);
        h.assertTrue(state.save().getCompound("Sources").equals(sources),
                "Reacting actual aggregates never replaces the exact original source receipts");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void malformedNoncanonicalAndSurplusNbtRemainQuarantined(GameTestHelper h) {
        var state = fresh();
        state.receiveEnergy(1, false);
        var good = state.save();
        state = reload(h, state);
        h.assertTrue(state.snapshot().pendingFe() == 1 && state.receiveEnergy(1, false) == 1 && state.chemicalFe() == 1,
                "Pending payment survives a canonical save and reload");
        rejectsTag(h, null, "Missing NBT does not fabricate a discharged usable state");
        rejectsTag(h, StringTag.valueOf("malformed"), "A noncompound root is rejected");
        rejectsMutation(h, good, tag -> tag.remove("PendingFe"), "Missing paid progress is rejected");
        rejectsMutation(h, good, tag -> tag.putInt("ChemicalFe", 0), "Counter types cannot be coerced from int to long");
        rejectsMutation(h, good, tag -> tag.putByte("Formed", (byte) 2), "Only canonical boolean bytes are accepted");
        rejectsMutation(h, good, tag -> tag.putInt("Version", 2), "Unknown state versions are rejected");
        rejectsMutation(h, good, tag -> tag.putLong("Unknown", 1), "Surplus state keys are rejected");
        rejectsMutation(h, good, tag -> tag.putLong("PendingFe", 2), "A two-FE pending balance is impossible");
        rejectsMutation(h, good, tag -> tag.putBoolean("Formed", true), "Formation cannot be forged before full chemical charge");
        rejectsMutation(h, good, tag -> tag.putLong("InputFe", 2), "Extra paid energy without chemistry or heat is rejected");
        rejectsMutation(h, good, tag -> tag.putInt("ChargePhase", 1), "Pending payment has to match its real cost phase");
        rejectsMutation(h, good, tag -> tag.getCompound("Phases").remove("WATER"), "Missing phase material is rejected");
        rejectsMutation(h, good, tag -> tag.getCompound("Phases").putString("EXTRA", "surplus"), "Surplus material phases are rejected");
        rejectsMutation(h, good, tag -> tag.getCompound("Sources").putString("EXTRA", "surplus"), "Surplus source receipts are rejected");
        rejectsMutation(h, good, tag -> {
            var entries = (ListTag) tag.getCompound("Sources").get("Negative");
            entries.getCompound(0).putLong("amount_micrograms", SULFATE + 1_894L);
        }, "A source ledger with surplus mass cannot reload");
        rejectsMutation(h, good, tag -> {
            var entries = (ListTag) tag.getCompound("Phases").get("NEGATIVE_SULFATE");
            entries.getCompound(0).put("amount_micrograms", IntTag.valueOf((int) SULFATE));
        }, "Noncanonical numeric ledger encodings are rejected");
        rejectsMutation(h, good, tag -> {
            var entries = (ListTag) tag.getCompound("Phases").get("NEGATIVE_SULFATE");
            entries.getCompound(0).putString("IgnoredByCodec", "surplus");
        }, "Codec-ignored surplus ledger fields cannot survive canonical validation");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_charge")
    public static void negativeCapacityAndLongCounterLimitsFailWithoutOverflowOrFreeEnergy(GameTestHelper h) {
        var state = fresh();
        var empty = state.save();
        h.assertTrue(state.receiveEnergy(-1, false) == 0 && state.receiveEnergy(Long.MIN_VALUE, false) == 0
                && state.extractEnergy(-1, false) == 0 && state.extractEnergy(Long.MIN_VALUE, false) == 0
                && state.receiveEnergy(0, false) == 0 && state.extractEnergy(0, false) == 0,
                "Nonpositive budgets do not transfer charge");
        unchanged(h, state, empty, "Rejected budgets do not alter any material or counters");
        h.assertTrue(state.receiveEnergy(Integer.MAX_VALUE, false) == 400_000, "The int API clamps to the exact formation cost");
        var maximumHistory = state.save();
        long completed = Math.multiplyExact(Long.MAX_VALUE / 5, 4);
        long heat = completed / 4;
        maximumHistory.putLong("OutputFe", Math.subtractExact(completed, CHEMICAL));
        maximumHistory.putLong("InputFe", Math.addExact(completed, heat));
        maximumHistory.putLong("HeatFe", heat);
        var loaded = LeadAcidChargeState.load(maximumHistory);
        h.assertTrue(loaded.valid(), "A huge mathematically valid paid history still loads canonically");
        state = loaded.state();
        h.assertTrue(state.extractEnergy(1, false) == 1 && state.receiveEnergy(Long.MAX_VALUE, false) == 2,
                "The last two representable input FE pay their actual chemical step");
        h.assertTrue(state.snapshot().inputFe() == Long.MAX_VALUE && state.chemicalFe() == CHEMICAL,
                "Energy history reaches the exact signed-long bound without wrapping");
        h.assertTrue(state.extractEnergy(1, false) == 1, "Previously paid charge remains usable at the input counter bound");
        var exhaustedCounter = state.save();
        h.assertTrue(state.receiveEnergy(Long.MAX_VALUE, true) == 0 && state.receiveEnergy(Long.MAX_VALUE, false) == 0,
                "Further input is refused when its paid history cannot be represented");
        unchanged(h, state, exhaustedCounter, "Overflow refusal keeps exact matter and paid progress");
        state = reload(h, state);
        h.assertTrue(state.storedFe() == USABLE - 1, "Reload does not reset the bounded energy history");
        rejectsMutation(h, maximumHistory, tag -> tag.putLong("OutputFe", Long.MAX_VALUE),
                "Overflowing completed chemistry history is quarantined");
        rejectsMutation(h, maximumHistory, tag -> tag.putLong("HeatFe", Long.MAX_VALUE),
                "Overflowing heat accounting is quarantined");
        rejectsMutation(h, maximumHistory, tag -> tag.putLong("ChemicalFe", CHEMICAL + 1),
                "Chemical capacity cannot be increased by malformed NBT");
        rejectsMutation(h, maximumHistory, tag -> tag.putLong("ChemicalFe", -1),
                "Negative chemical charge cannot be reloaded");
        h.succeed();
    }
}
