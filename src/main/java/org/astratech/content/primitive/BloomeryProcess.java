package org.astratech.content.primitive;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.geology.ores.MineralImports;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Non-mutating plans for a hand-sorted hearth charge, a charcoal heat and hot consolidation. */
final class BloomeryProcess {
    static final int CHARCOAL = 3;
    static final MaterialLedger AIR = HearthCopper.AIR.times(CHARCOAL);
    static final MaterialLedger REDUCTANT = HearthCopper.REDUCTANT.times(CHARCOAL);
    static final MaterialLedger FLUE = HearthCopper.FLUE.times(CHARCOAL);
    static final MaterialLedger ASH = HearthCopper.ASH.times(CHARCOAL);

    private static final MaterialLedger WHOLE = SteelMaterials.source().childLedger(1);
    private static final MaterialLedger TENTH = WHOLE.divideExact(10);
    private static final MaterialLedger FRACTIONS = TENTH.times(10);
    private static final long OXIDE = SteelMaterials.HEMATITE_PER_ORE_MICROGRAMS * 4 / 5;
    private static final long QUARTZ = 120 * MaterialProfiles.MICROGRAMS_PER_KILOGRAM;
    private static final MaterialLedger SORTED = separate(WHOLE, 1).concentrate();
    private static final MaterialLot FORMULA = MaterialLot.fixed(MaterialCatalog.IRON_OXIDE);
    private static final MaterialLedger REACTING = MaterialLedger.of(FORMULA,
            Math.multiplyExact(FORMULA.basisMicrograms(), SteelProcess.MAX_REDUCTION_MOLES));
    private static final MaterialLedger SPONGE = MaterialLedger.of(SteelMaterials.reducedIronLot(),
            REACTING.elementalComposition().elements().get("iron"));

    // Progress is encoded in the actual mass still trapped in the bloom. Earlier blows expel more slag.
    private static final int[] EXPELLED = {0, 6, 11, 15, 18, 19, 20};
    static final int BLOWS = EXPELLED.length - 1;
    private static final int UNITS = EXPELLED[BLOWS];
    private static final MaterialLedger SLAG_UNIT = tailings(inclusions(SORTED).divideExact(UNITS));

    record Load(int pieces, MaterialLedger broken) { }
    record Sorted(MaterialLedger concentrate, MaterialLedger rejects) { }
    record Heat(MaterialLedger bloom, MaterialLedger carbon, MaterialLedger gas) { }
    record Strike(MaterialLedger bloom, MaterialLedger slag, ItemStack ingot) { }
    record Consolidation(MaterialLedger remainder, ItemStack ingot) { }

    private BloomeryProcess() { }

    static Load load(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize() || !MaterialProfiles.isUnmodifiedFeed(stack)
                || MineralImports.ambiguousItems().contains(stack.getItem())) return null;
        var source = MaterialProfiles.refiningLedger(stack.copyWithCount(1)).orElse(MaterialLedger.EMPTY);
        if (source.equals(SteelMaterials.source().materialLedger(1))) {
            return new Load(1, source.amountsMicrograms().keySet().iterator().next().constituents());
        }
        var recipe = MineralImports.recipe(stack).orElse(null);
        if (recipe == null || !source.equals(recipe.definition().input()) || recipe.definition().outputs().size() != 2) return null;
        var outputs = recipe.definition().outputs();
        var minerals = outputs.get(0).plus(outputs.get(1));
        if (!balanced(source, minerals)) return null;
        if (minerals.equals(WHOLE)) return new Load(1, minerals);
        return minerals.equals(TENTH) && stack.getMaxStackSize() >= 10 ? new Load(10, minerals.times(10)) : null;
    }

    static boolean broken(ItemStack stack) {
        var feed = HearthCopper.read(stack);
        return feed.equals(WHOLE) || feed.equals(FRACTIONS);
    }

    static Sorted sort(ItemStack stack) {
        var feed = HearthCopper.read(stack);
        if (feed.equals(WHOLE)) return separate(feed, 1);
        if (feed.equals(FRACTIONS)) return separate(feed.divideExact(10), 10);
        return null;
    }

    // Split each assayed piece before pooling. Ten independently rounded quartz lots can differ by
    // several micrograms of silicon from one whole rock. All such differences stay in the rejects.
    private static Sorted separate(MaterialLedger unit, int pieces) {
        var oxide = phase(unit, MaterialCatalog.IRON_OXIDE).partition(OXIDE / pieces);
        var quartz = phase(unit, MaterialCatalog.QUARTZ).partition(QUARTZ / pieces);
        var sorted = pool(oxide.portion(), pieces).plus(pool(quartz.portion(), pieces));
        var rejects = tailings(oxide.remainder().plus(quartz.remainder()).times(pieces));
        return balanced(unit.times(pieces), sorted.plus(rejects)) ? new Sorted(sorted, rejects) : null;
    }

    private static MaterialLedger pool(MaterialLedger portion, int pieces) {
        long mass = Math.multiplyExact(portion.totalMicrograms(), pieces);
        var lot = portion.amountsMicrograms().keySet().iterator().next();
        return MaterialLedger.of(lot.scaleTo(mass), mass);
    }

    static boolean concentrate(ItemStack stack) { return HearthCopper.read(stack).equals(SORTED); }

    static boolean fuel(ItemStack stack) {
        return stack.getCount() >= CHARCOAL && stack.getCount() <= stack.getMaxStackSize() && HearthCopper.fuel(stack)
                && MaterialProfiles.require(stack).times(CHARCOAL).plus(AIR.elementalComposition())
                .equals(REDUCTANT.plus(FLUE).plus(ASH).elementalComposition());
    }

    static boolean paid(ItemStack carbon, ItemStack gas, ItemStack ash) {
        return HearthCopper.read(carbon).equals(REDUCTANT) && HearthCopper.read(gas).equals(FLUE)
                && HearthCopper.read(ash).equals(ASH);
    }

    private static MaterialLedger inclusions(MaterialLedger concentrate) {
        var oxide = phase(concentrate, MaterialCatalog.IRON_OXIDE).partition(REACTING.totalMicrograms());
        // SteelProcess accepts whole formula units. Verify the actual split before feeding that reaction.
        if (!balanced(oxide.portion(), REACTING)) throw new IllegalStateException("Invalid hematite cut");
        return oxide.remainder().plus(phase(concentrate, MaterialCatalog.QUARTZ));
    }

    static Heat reduce(ItemStack input, ItemStack carbon, ItemStack gas, ItemStack ash) {
        if (!concentrate(input) || !paid(carbon, gas, ash)) return null;
        var feed = HearthCopper.read(input);
        var trapped = inclusions(feed);
        var slag = tailings(trapped.divideExact(UNITS)).times(UNITS);
        if (!balanced(trapped, slag)) return null;
        var reaction = SteelProcess.prepare(ImpurityMaterials.create(REACTING), carbon);
        if (reaction == null || reaction.mode() != SteelProcess.Mode.REDUCTION
                || reaction.extent() != SteelProcess.MAX_REDUCTION_MOLES) return null;
        var products = reaction.definition().outputs();
        if (products.size() != 3 || !products.get(0).equals(SPONGE)
                || !products.get(1).equals(phase(products.get(1), SiliconContent.CARBON_MONOXIDE))
                || !products.get(2).equals(phase(products.get(2), MaterialDefinitions.pureElement("carbon")))) return null;
        var bloom = products.get(0).plus(slag);
        var exhaust = HearthCopper.read(gas).plus(products.get(1));
        var excess = products.get(2);
        return balanced(feed.plus(REDUCTANT).plus(FLUE), bloom.plus(excess).plus(exhaust))
                ? new Heat(bloom, excess, exhaust) : null;
    }

    static int worked(ItemStack bloom) {
        var batch = HearthCopper.read(bloom);
        for (int blows = 0; blows < BLOWS; blows++) {
            if (batch.equals(SPONGE.plus(SLAG_UNIT.times(UNITS - EXPELLED[blows])))) return blows;
        }
        return -1;
    }

    static boolean validBloom(ItemStack bloom, ItemStack slag, int blows) {
        return blows >= 0 && blows < BLOWS && worked(bloom) == blows
                && (blows == 0 ? slag.isEmpty() : HearthCopper.read(slag).equals(SLAG_UNIT.times(EXPELLED[blows])));
    }

    static Strike forge(ItemStack bloom, ItemStack slag, ItemStack carbon, ItemStack gas, ItemStack ash, int blows) {
        if (!HearthCopper.read(ash).equals(ASH)) return null;
        var expected = reduce(ImpurityMaterials.create(SORTED), ImpurityMaterials.create(REDUCTANT),
                ImpurityMaterials.create(FLUE), ash);
        return expected != null && expected.carbon().equals(HearthCopper.read(carbon))
                && expected.gas().equals(HearthCopper.read(gas)) ? hammer(bloom, slag, blows) : null;
    }

    // The calling hearth checks heat payment separately when reheating a recovered bloom.
    static Strike hammer(ItemStack bloom, ItemStack slag, int blows) {
        if (!validBloom(bloom, slag, blows)) return null;
        var batch = HearthCopper.read(bloom);
        var discharged = HearthCopper.read(slag);
        var iron = phase(batch, SteelMaterials.SPONGE_IRON);
        var unit = phase(batch, SteelMaterials.IRON_TAILINGS).divideExact(UNITS - EXPELLED[blows]);
        var expelled = discharged.plus(unit.times(EXPELLED[blows + 1] - EXPELLED[blows]));
        var metal = iron.plus(unit.times(UNITS - EXPELLED[blows + 1]));
        var ingot = ItemStack.EMPTY;
        if (blows + 1 == BLOWS) {
            ingot = new ItemStack(Items.IRON_INGOT);
            // The sponge lot has a one-microgram basis. Keep the original lot on the reusable heel.
            metal = MaterialLedger.of(iron.amountsMicrograms().keySet().iterator().next(),
                    iron.totalMicrograms() - MaterialProfiles.IRON_INGOT_MICROGRAMS);
        }
        var output = metal.plus(expelled).elementalComposition();
        if (!ingot.isEmpty()) output = output.plus(MaterialProfiles.require(ingot));
        return batch.plus(discharged).elementalComposition().equals(output) ? new Strike(metal, expelled, ingot) : null;
    }

    /** A slag-free, assayed sponge batch still needs a paid heat before it can become bar stock. */
    static boolean sponge(ItemStack stack) {
        var batch = HearthCopper.read(stack);
        return batch.amountsMicrograms().size() == 1
                && batch.amountsMicrograms().containsKey(SteelMaterials.reducedIronLot())
                && batch.totalMicrograms() >= MaterialProfiles.IRON_INGOT_MICROGRAMS;
    }

    // Heat and hammer work are owned by the block entity. Planning never changes the actual batch.
    static Consolidation consolidate(ItemStack stack) {
        if (!sponge(stack)) return null;
        var batch = HearthCopper.read(stack);
        var lot = batch.amountsMicrograms().keySet().iterator().next();
        long remaining = batch.totalMicrograms() - MaterialProfiles.IRON_INGOT_MICROGRAMS;
        var remainder = remaining == 0 ? MaterialLedger.EMPTY : MaterialLedger.of(lot, remaining);
        var ingot = new ItemStack(Items.IRON_INGOT);
        return batch.elementalComposition().equals(remainder.elementalComposition().plus(MaterialProfiles.require(ingot)))
                ? new Consolidation(remainder, ingot) : null;
    }

    private static MaterialLedger phase(MaterialLedger ledger, MaterialIdentity identity) {
        for (var entry : ledger.amountsMicrograms().entrySet()) {
            if (entry.getKey().identity().equals(identity)) return MaterialLedger.of(entry.getKey(), entry.getValue());
        }
        return MaterialLedger.EMPTY;
    }

    private static MaterialLedger tailings(MaterialLedger contents) {
        return MaterialLedger.of(MaterialLot.mixture(SteelMaterials.IRON_TAILINGS, contents), contents.totalMicrograms());
    }

    private static boolean balanced(MaterialLedger before, MaterialLedger after) {
        return before.totalMicrograms() == after.totalMicrograms() && before.elementalComposition().equals(after.elementalComposition());
    }
}
