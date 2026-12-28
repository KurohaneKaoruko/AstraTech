package org.astratech.content.primitive;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.geology.ores.MineralImports;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.content.tinbronze.TinBronzeProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

/** Reuses the ore assay, the SnO2 reaction and the CuSn10 casting contract. Heat comes from the hearth. */
final class HearthBronze {
    private HearthBronze() { }

    // Short charcoal heat: 1500 of the concentrate's 1800 mol react. Keep the rest as oxide.
    private static final long REACTED = 1_500L * 150_710_000L;
    record Heat(MaterialLedger liquid, MaterialLedger gas, MaterialLedger carbon, MaterialLedger oxide) { }
    record Casting(ItemStack product, ItemStack heel) { }

    static boolean ore(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize() || !MaterialProfiles.isUnmodifiedFeed(stack)
                || MineralImports.ambiguousItems().contains(stack.getItem())) return false;
        var plan = MineralProcessingContent.findRecipe(stack).orElse(null);
        if (plan == null || plan.definition().outputs().size() != 1) return false;
        var crushed = plan.definition().outputs().get(0);
        return crushed.equals(TinBeneficiationMaterials.crushedLedger())
                && plan.definition().input().elementalComposition().equals(crushed.elementalComposition());
    }

    static boolean concentrate(ItemStack stack) {
        return HearthCopper.read(stack).equals(TinBeneficiationMaterials.concentrateLedger());
    }

    static boolean copper(ItemStack stack) {
        return stack.is(Items.COPPER_INGOT) && MaterialProfiles.isUnmodifiedFeed(stack)
                && stack.getCount() <= stack.getMaxStackSize();
    }

    static boolean tin(ItemStack stack) {
        return stack.is(TinBronzeContent.TIN_INGOT.get()) && MaterialProfiles.isUnmodifiedFeed(stack)
                && stack.getCount() <= stack.getMaxStackSize();
    }

    static boolean blank(ItemStack stack) {
        return stack.is(TinBronzeContent.BRONZE_ROD_BLANK.get()) && MaterialProfiles.isUnmodifiedFeed(stack)
                && stack.getCount() <= stack.getMaxStackSize();
    }

    static boolean paid(ItemStack carbon, ItemStack gas, ItemStack ash) {
        return HearthCopper.read(carbon).equals(HearthCopper.REDUCTANT) && HearthCopper.read(gas).equals(HearthCopper.FLUE)
                && HearthCopper.read(ash).equals(HearthCopper.ASH);
    }

    static Heat reduce(ItemStack input, ItemStack carbon, ItemStack gas, ItemStack ash) {
        if (!concentrate(input) || !paid(carbon, gas, ash)) return null;
        var split = HearthCopper.read(input).partition(REACTED);
        var plan = TinBronzeProcess.prepare(ImpurityMaterials.create(split.portion()), carbon);
        if (plan == null || plan.mode() != TinBronzeProcess.Mode.REDUCTION || plan.moles() != 1_500) return null;
        var liquid = MaterialLedger.EMPTY;
        var flue = HearthCopper.read(gas);
        var surplus = MaterialLedger.EMPTY;
        for (var batch : plan.definition().outputs()) {
            if (batch.amountsMicrograms().size() != 1) return null;
            var identity = batch.amountsMicrograms().keySet().iterator().next().identity();
            if (identity.equals(TinBronzeMaterials.TIN)) liquid = liquid.plus(batch);
            else if (identity.equals(SiliconContent.CARBON_MONOXIDE)) flue = flue.plus(batch);
            else if (identity.equals(MaterialDefinitions.pureElement("carbon"))) surplus = surplus.plus(batch);
            else return null;
        }
        if (liquid.totalMicrograms() < TinBronzeMaterials.TIN_INGOT_MICROGRAMS || surplus.totalMicrograms() == 0
                || !HearthCopper.read(input).plus(HearthCopper.read(carbon)).plus(HearthCopper.read(gas)).elementalComposition()
                .equals(liquid.plus(flue).plus(surplus).plus(split.remainder()).elementalComposition())) return null;
        return new Heat(liquid, flue, surplus, split.remainder());
    }

    static MaterialLedger alloy(ItemStack cu, ItemStack sn) {
        if (!copper(cu) || !tin(sn) || cu.getCount() != 1 || sn.getCount() != 1) return MaterialLedger.EMPTY;
        var plan = TinBronzeProcess.prepare(cu, sn);
        if (plan == null || plan.mode() != TinBronzeProcess.Mode.ALLOYING_CASTING) return MaterialLedger.EMPTY;
        var products = plan.stages().get(0).outputs();
        if (products.size() != 1 || !TinBronzeMaterials.isBronze(products.get(0))) return MaterialLedger.EMPTY;
        return products.get(0);
    }

    static Casting cast(boolean bronze, ItemStack liquid, ItemStack carbon, ItemStack gas, ItemStack ash, ItemStack oxide) {
        var metal = HearthCopper.read(liquid);
        if (bronze) {
            if (!paid(carbon, gas, ash) || !oxide.isEmpty() || !TinBronzeMaterials.isBronze(metal)
                    || metal.totalMicrograms() != MaterialProfiles.COPPER_INGOT_MICROGRAMS + TinBronzeMaterials.TIN_INGOT_MICROGRAMS) return null;
            var plan = TinBronzeProcess.prepare(liquid, ItemStack.EMPTY);
            if (plan == null || plan.mode() != TinBronzeProcess.Mode.CASTING) return null;
            var products = plan.products();
            return products.size() == 2 ? new Casting(products.get(0), products.get(1)) : null;
        }
        if (!HearthCopper.read(ash).equals(HearthCopper.ASH)) return null;
        var expected = reduce(TinBeneficiationMaterials.concentratePacket(), ImpurityMaterials.create(HearthCopper.REDUCTANT),
                ImpurityMaterials.create(HearthCopper.FLUE), ash);
        if (!new Heat(metal, HearthCopper.read(gas), HearthCopper.read(carbon), HearthCopper.read(oxide)).equals(expected)) return null;
        var cut = metal.partition(TinBronzeMaterials.TIN_INGOT_MICROGRAMS);
        var ingot = new ItemStack(TinBronzeContent.TIN_INGOT.get());
        if (!MaterialStackPacking.readCanonicalStack(ingot).equals(cut.portion())) return null;
        return new Casting(ingot, ImpurityMaterials.create(cut.remainder()));
    }
}
