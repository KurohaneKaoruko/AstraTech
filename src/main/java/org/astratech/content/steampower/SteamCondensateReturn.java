package org.astratech.content.steampower;

import java.util.HashMap;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;

/** A manual return moves the engine's one finished charge without spending heat or changing either slot. */
final class SteamCondensateReturn {
    private SteamCondensateReturn() { }

    /** Take a complete previously returned dose before proportionally splitting every measured lot again. */
    static MaterialLedger.Partition draw(MaterialLedger water) {
        long dose = SteamEngineProcess.WATER_PER_CHARGE;
        if (water.amountsMicrograms().size() > 1) {
            for (var entry : water.amountsMicrograms().entrySet()) {
                var lot = entry.getKey();
                if (entry.getValue() < dose || lot.basisMicrograms() != dose) continue;
                var portion = MaterialLedger.of(lot, dose);
                if (!SteamEngineProcess.validateCharge(portion, SteamEngineProcess.WORK_PER_CHARGE)) continue;
                var remaining = new HashMap<>(water.amountsMicrograms());
                if (entry.getValue() == dose) remaining.remove(lot);
                else remaining.put(lot, entry.getValue() - dose);
                return new MaterialLedger.Partition(portion, MaterialLedger.of(remaining));
            }
        }
        return water.partition(dose);
    }

    static ItemStack prepare(ItemStack feedWater, ItemStack condensate) {
        if (feedWater == null || condensate == null || feedWater == condensate || condensate.isEmpty()) return ItemStack.EMPTY;
        try {
            var returned = read(condensate);
            if (!SteamEngineProcess.validateCharge(returned, SteamEngineProcess.WORK_PER_CHARGE)) return ItemStack.EMPTY;
            if (feedWater.isEmpty()) return feedWater.hasTag() ? ItemStack.EMPTY : condensate.copy();
            var feed = read(feedWater);
            var merged = feed.plus(returned);
            if (!merged.elementalComposition().equals(feed.elementalComposition().plus(returned.elementalComposition()))) {
                return ItemStack.EMPTY;
            }
            return ImpurityMaterials.create(merged);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            // A bad dose, excessive number of lots or mass overflow must leave both inventories recoverable.
            return ItemStack.EMPTY;
        }
    }

    private static MaterialLedger read(ItemStack stack) {
        var water = SteamEngineProcess.readSteamWater(stack);
        // A codec may ignore extra fields inside a lot. Refuse a lossy rewrite even for a legacy carrier.
        if (!ImpurityMaterials.create(water).getTag().equals(stack.getTag())) {
            throw new IllegalArgumentException("Noncanonical water batch");
        }
        for (var lot : water.amountsMicrograms().keySet()) {
            if (lot.constituents().amountsMicrograms().keySet().stream()
                    .anyMatch(child -> child.identity().kind() != MaterialKind.ELEMENT)) {
                throw new IllegalArgumentException("Water lot contains a foreign material");
            }
        }
        return water;
    }
}
