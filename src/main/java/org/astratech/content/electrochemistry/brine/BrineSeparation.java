package org.astratech.content.electrochemistry.brine;


import org.astratech.material.MaterialStackData;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Plan;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/**
 * Explicit ideal binary dissolution/filter model: NaCl enters the model brine and all gypsum enters dry cake.
 * Real gypsum solubility, cake entrainment, trace impurities and industrial brine qualification are not modeled.
 * This approximation is never evidence that filtering real halite produces electrolyzer-grade brine.
 */
public final class BrineSeparation {
    public static final long SALT_MICROGRAMS = 234_000L;
    public static final long GYPSUM_MICROGRAMS = 58_500L;
    public static final long WATER_MICROGRAMS = 666_000L;
    public static final String MODEL = "ideal_binary_dissolution_filter_v1";

    private BrineSeparation() { }

    /** Old pure NaCl remains compatible; uncrushed ore, elements and unnamed mixtures do not bypass preparation. */
    public static boolean acceptsSaltFeed(ItemStack stack) {
        try {
            MaterialLedger whole = readAqueousOrSolid(stack);
            if (whole.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(MaterialCatalog.SODIUM_CHLORIDE))) return true;
            crushedContents(whole);
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static boolean isCrushedHalite(ItemStack stack) {
        try { crushedContents(readAqueousOrSolid(stack)); return true; }
        catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    /** Each output item is one named, fixed-mass dry cake carrying its actual source gypsum sublots. */
    public static boolean isFilterCake(ItemStack stack) {
        try {
            if (stack == null || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return false;
            MaterialLedger contents = ElectrochemistryProcess.solutionContents(readAqueousOrSolid(stack.copyWithCount(1)),
                    BrineSeparationMaterials.FILTER_CAKE);
            BrineSeparationMaterials.requireGypsum(contents);
            return contents.totalMicrograms() == GYPSUM_MICROGRAMS;
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    /** Full actual input stacks are reserved by the caller's ordinary two-feed/two-product atomic transaction. */
    public static Plan prepare(ItemStack crushed, ItemStack water) {
        MaterialLedger source = crushedContents(readAqueousOrSolid(crushed));
        MaterialLedger waterSource = readAqueousOrSolid(water);
        if (waterSource.amountsMicrograms().keySet().stream().anyMatch(lot -> !lot.identity().equals(MaterialCatalog.WATER))) {
            throw new IllegalArgumentException("Dissolution requires the actual pure-water identity");
        }
        MaterialLedger.Partition salt = only(source, MaterialCatalog.SODIUM_CHLORIDE).partition(SALT_MICROGRAMS);
        MaterialLedger.Partition gypsum = only(source, MaterialCatalog.GYPSUM).partition(GYPSUM_MICROGRAMS);
        MaterialLedger.Partition waterDose = waterSource.partition(WATER_MICROGRAMS);
        requireApprovedDose(salt.portion(), MaterialCatalog.SODIUM_CHLORIDE, SALT_MICROGRAMS);
        requireApprovedDose(waterDose.portion(), MaterialCatalog.WATER, WATER_MICROGRAMS);
        MaterialLedger actualBrine = salt.portion().plus(waterDose.portion());
        ItemStack brine = ImpurityMaterials.create(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE, actualBrine));
        ItemStack cake = ImpurityMaterials.create(BrineSeparationMaterials.filterCake(gypsum.portion()));
        MaterialLedger dryTail = salt.remainder().plus(gypsum.remainder());
        ItemStack retainedDry = dryTail.amountsMicrograms().isEmpty() ? ItemStack.EMPTY
                : ImpurityMaterials.create(BrineSeparationMaterials.crushedHalite(dryTail));
        ItemStack retainedWater = waterDose.remainder().amountsMicrograms().isEmpty() ? ItemStack.EMPTY
                : ImpurityMaterials.create(waterDose.remainder());
        // Product wrappers do not permit rebuilding a child compound from its default profile.
        MaterialProcessAudit.requireConserved(actualBrine, List.of(ElectrochemistryProcess.solutionContents(
                ElectrochemistryProcess.read(brine), ElectrochemistryMaterials.PREPARED_BRINE)), MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        MaterialProcessAudit.requireConserved(gypsum.portion(), List.of(ElectrochemistryProcess.solutionContents(
                ElectrochemistryProcess.read(cake), BrineSeparationMaterials.FILTER_CAKE)), MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        return ElectrochemistryProcess.checkedBrineSeparation(List.of(crushed, water), List.of(brine, cake),
                List.of(retainedDry, retainedWater));
    }

    private static void requireApprovedDose(MaterialLedger actual, MaterialIdentity identity, long mass) {
        if (!actual.elementalComposition().equals(ElectrochemistryMaterials.compoundLedger(identity, mass).elementalComposition())) {
            throw new IllegalArgumentException("Actual source sublot cannot supply the approved integer brine dose");
        }
    }

    private static MaterialLedger readAqueousOrSolid(ItemStack stack) {
        if (stack == null || stack.isEmpty() || MaterialStackData.hasCustomData(stack)) {
            throw new IllegalArgumentException("Expected an ordinary exact solid or aqueous ledger packet");
        }
        MaterialLedger whole = ElectrochemistryProcess.read(stack);
        if (whole.amountsMicrograms().isEmpty()) throw new IllegalArgumentException("Empty material feed");
        return whole;
    }

    private static MaterialLedger crushedContents(MaterialLedger outer) {
        MaterialLedger contents = ElectrochemistryProcess.solutionContents(outer, BrineSeparationMaterials.CRUSHED_HALITE);
        BrineSeparationMaterials.requireCrushedContents(contents);
        return contents;
    }

    private static MaterialLedger only(MaterialLedger source, MaterialIdentity identity) {
        Map<MaterialLot, Long> selected = new TreeMap<>(java.util.Comparator.comparing(MaterialLot::stableKey));
        source.amountsMicrograms().forEach((lot, mass) -> { if (lot.identity().equals(identity)) selected.put(lot, mass); });
        return MaterialLedger.of(selected);
    }
}
