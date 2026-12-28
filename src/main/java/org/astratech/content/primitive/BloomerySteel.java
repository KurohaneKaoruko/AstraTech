package org.astratech.content.primitive;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.steel.SteelProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

/** Single workpiece plans. The hearth has already burnt the heating fraction of one charcoal charge. */
final class BloomerySteel {
    private BloomerySteel() { }

    record Plan(ItemStack product, MaterialLedger ironTail, MaterialLedger carbon, MaterialLedger gas, MaterialLedger ash) {
        Plan { product = product.copy(); }
        @Override public ItemStack product() { return product.copy(); }
    }

    static Plan carburize(ItemStack iron, ItemStack carbon, ItemStack flue, ItemStack ash) {
        if (iron.getCount() != 1 || !iron.is(Items.IRON_INGOT) || !MaterialProfiles.isUnmodifiedFeed(iron)
                || !HearthBronze.paid(carbon, flue, ash)) return null;

        // Limit diffusion to the carbon in one standard ingot. The remaining iron stays unalloyed.
        var target = SteelForgingProcess.unitLedger().elementalComposition().elements();
        var feed = MaterialStackPacking.readCanonicalStack(iron);
        var pack = HearthCopper.read(carbon);
        var cut = pack.partition(target.get("carbon"));
        var reaction = SteelProcess.prepare(iron, ImpurityMaterials.create(cut.portion()));
        if (reaction == null || reaction.mode() != SteelProcess.Mode.CARBURIZING) return null;
        var products = reaction.products();
        if (products.size() != 2 || products.get(0).getCount() != 1 || !SteelForgingProcess.accepts(products.get(0))) return null;
        var tail = HearthCopper.read(products.get(1));
        if (!tail.equals(feed.partition(target.get("iron")).remainder())) return null;
        var result = new Plan(products.get(0), tail, cut.remainder(), HearthCopper.read(flue), HearthCopper.read(ash));
        var output = MaterialStackPacking.readCanonicalStack(result.product()).plus(tail).plus(result.carbon());
        return feed.plus(pack).elementalComposition().equals(output.elementalComposition()) ? result : null;
    }

    static Plan forge(ItemStack steel, ItemStack carbon, ItemStack flue, ItemStack ash) {
        if (steel.getCount() != 1 || !HearthBronze.paid(carbon, flue, ash)) return null;
        var forming = SteelForgingProcess.prepare(steel);
        if (forming == null) return null;
        var products = forming.products();
        if (products.size() != 1 || products.get(0).getCount() != 1 || !SteelForgingProcess.isProduct(products.get(0))
                || !MaterialStackPacking.readCanonicalStack(steel).equals(MaterialStackPacking.readCanonicalStack(products.get(0)))) return null;
        return new Plan(products.get(0), MaterialLedger.EMPTY, HearthCopper.read(carbon), HearthCopper.read(flue), HearthCopper.read(ash));
    }
}
