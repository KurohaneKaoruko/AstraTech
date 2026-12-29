package org.astratech.content.primitive;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Only the next casting charge is heated. The remainder stays in its original cold lot. */
final class HearthRemelt {
    static final int HEAT = 240, COOL = 100;
    enum Metal { NONE, COPPER, TIN, BRONZE, RECOVER, CUPRITE }
    record Charge(Metal metal, ItemStack hot, ItemStack cold) { }

    private HearthRemelt() { }

    static Metal metal(ItemStack packet) {
        var actual = HearthCopper.read(packet);
        if (actual.amountsMicrograms().size() != 1) return Metal.NONE;
        var lot = actual.amountsMicrograms().keySet().iterator().next();
        if (lot.equals(MaterialLot.fixed(TinBronzeMaterials.COPPER))) return Metal.COPPER;
        if (lot.equals(MaterialLot.fixed(TinBronzeMaterials.TIN))) return Metal.TIN;
        return TinBronzeMaterials.isBronze(actual) ? Metal.BRONZE : Metal.NONE;
    }

    static Charge prepare(ItemStack packet) {
        var metal = metal(packet);
        long unit = unit(metal);
        var actual = HearthCopper.read(packet);
        if (unit == 0 || actual.totalMicrograms() < unit) return null;
        long count = Math.min(actual.totalMicrograms() / unit, metal == Metal.BRONZE ? 4 : 1);
        // Every accepted lot has an exact unit basis. Retain that actual lot on both sides,
        // including the alloy's nested constituents, instead of creating a fresh alloy batch.
        var lot = actual.amountsMicrograms().keySet().iterator().next();
        long amount = Math.multiplyExact(unit, count);
        var portion = MaterialLedger.of(lot, amount);
        long remaining = actual.totalMicrograms() - amount;
        var cold = remaining == 0 ? MaterialLedger.EMPTY : MaterialLedger.of(lot, remaining);
        var hot = ImpurityMaterials.create(portion);
        if (cast(metal, hot) == null || !portion.plus(cold).equals(actual)) return null;
        return new Charge(metal, hot, packet(cold));
    }

    static ItemStack cast(Metal metal, ItemStack hot) {
        if (metal(hot) != metal || unit(metal) == 0) return null;
        var actual = HearthCopper.read(hot);
        long count = actual.totalMicrograms() / unit(metal);
        if (count < 1 || count > (metal == Metal.BRONZE ? 4 : 1)
                || actual.totalMicrograms() != count * unit(metal)) return null;
        var product = switch (metal) {
            case COPPER -> new ItemStack(Items.COPPER_INGOT);
            case TIN -> new ItemStack(TinBronzeContent.TIN_INGOT.get());
            case BRONZE -> new ItemStack(TinBronzeContent.BRONZE_ROD_BLANK.get(), (int) count);
            default -> ItemStack.EMPTY;
        };
        return MaterialStackPacking.readCanonicalStack(product).equals(actual) ? product : null;
    }

    static boolean cold(Metal metal, ItemStack cold) {
        return cold.isEmpty() || metal(cold) == metal;
    }

    private static long unit(Metal metal) {
        return switch (metal) {
            case COPPER -> MaterialProfiles.COPPER_INGOT_MICROGRAMS;
            case TIN -> TinBronzeMaterials.TIN_INGOT_MICROGRAMS;
            case BRONZE -> TinBronzeMaterials.BRONZE_ROD_MICROGRAMS;
            default -> 0;
        };
    }

    private static ItemStack packet(MaterialLedger ledger) {
        return ledger.totalMicrograms() == 0 ? ItemStack.EMPTY : ImpurityMaterials.create(ledger);
    }
}
