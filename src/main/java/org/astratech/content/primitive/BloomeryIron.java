package org.astratech.content.primitive;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Draw small iron billets under a paid heat. Unworked stock stays cold in its original lot. */
final class BloomeryIron {
    private static final long UNIT = MaterialProfiles.IRON_NUGGET_MICROGRAMS;
    record Charge(ItemStack hot, ItemStack cold) { }

    private BloomeryIron() { }

    static MaterialLedger read(ItemStack stack) {
        if (stack.getCount() != 1) return MaterialLedger.EMPTY;
        if (stack.is(Items.IRON_INGOT) && MaterialProfiles.isUnmodifiedFeed(stack)) {
            return MaterialProfiles.refiningLedger(stack).orElse(MaterialLedger.EMPTY);
        }
        var actual = HearthCopper.read(stack);
        if (actual.amountsMicrograms().size() != 1
                || !ItemStack.matches(stack, ImpurityMaterials.create(actual))) return MaterialLedger.EMPTY;
        var lot = actual.amountsMicrograms().keySet().iterator().next();
        return lot.equals(MaterialLot.fixed(MaterialDefinitions.pureElement("iron")))
                || lot.equals(SteelMaterials.reducedIronLot()) ? actual : MaterialLedger.EMPTY;
    }

    static Charge prepare(ItemStack stock) {
        var actual = read(stock);
        long count = Math.min(64, actual.totalMicrograms() / UNIT);
        if (count < 1) return null;
        var lot = actual.amountsMicrograms().keySet().iterator().next();
        var hot = MaterialLedger.of(lot, count * UNIT);
        long left = actual.totalMicrograms() - hot.totalMicrograms();
        var cold = left == 0 ? MaterialLedger.EMPTY : MaterialLedger.of(lot, left);
        if (!hot.plus(cold).equals(actual)) throw new IllegalStateException("Iron charge changed its lot");
        return new Charge(ImpurityMaterials.create(hot), packet(cold));
    }

    static ItemStack product(ItemStack hot, ItemStack cold) {
        var batch = read(hot);
        long count = batch.totalMicrograms() / UNIT;
        if (hot.is(Items.IRON_INGOT) || count < 1 || count > 64 || batch.totalMicrograms() != count * UNIT) return null;
        if (!cold.isEmpty()) {
            var rest = read(cold);
            if (cold.is(Items.IRON_INGOT) || rest.equals(MaterialLedger.EMPTY)
                    || !rest.amountsMicrograms().keySet().equals(batch.amountsMicrograms().keySet())) return null;
        }
        var product = new ItemStack(Items.IRON_NUGGET, (int) count);
        return batch.elementalComposition().equals(MaterialProfiles.require(product).times(count)) ? product : null;
    }

    private static ItemStack packet(MaterialLedger ledger) {
        return ledger.equals(MaterialLedger.EMPTY) ? ItemStack.EMPTY : ImpurityMaterials.create(ledger);
    }
}
