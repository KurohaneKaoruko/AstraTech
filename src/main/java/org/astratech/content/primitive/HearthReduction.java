package org.astratech.content.primitive;

import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.engineering.RecoveredCopperCastingProcess;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** A bounded aliquot of the actual cuprite lot, using the existing reduction contract. */
final class HearthReduction {
    private static final long QUANTUM = 144_000_000L, COPPER = 128_000_000L;
    record Charge(ItemStack hot, ItemStack cold) { }
    record Heat(MaterialLedger copper, MaterialLedger carbon, MaterialLedger gas) { }
    private HearthReduction() { }

    static Charge prepare(ItemStack input) {
        var feed = HearthCopper.read(input);
        var lot = MaterialLot.fixed(MineralDeposits.phase("cuprite"));
        if (feed.amountsMicrograms().size() != 1 || !feed.amountsMicrograms().containsKey(lot)
                || !ItemStack.matches(input, ImpurityMaterials.create(feed))) return null;
        long units = Math.min(1_000, feed.totalMicrograms() / QUANTUM);
        if (units * COPPER < RecoveredCopperCastingProcess.CHARGE_MICROGRAMS) return null;
        var hot = MaterialLedger.of(lot, units * QUANTUM);
        long left = feed.totalMicrograms() - hot.totalMicrograms();
        var cold = left == 0 ? MaterialLedger.EMPTY : MaterialLedger.of(lot, left);
        if (!hot.plus(cold).equals(feed)) throw new IllegalStateException("Cuprite charge lost its lot");
        return new Charge(ImpurityMaterials.create(hot), cold.equals(MaterialLedger.EMPTY) ? ItemStack.EMPTY : ImpurityMaterials.create(cold));
    }

    static boolean cold(ItemStack input) {
        if (input.isEmpty()) return true;
        var feed = HearthCopper.read(input);
        return feed.amountsMicrograms().size() == 1 && feed.amountsMicrograms().containsKey(MaterialLot.fixed(MineralDeposits.phase("cuprite")))
                && ItemStack.matches(input, ImpurityMaterials.create(feed));
    }

    static Heat heat(ItemStack original) {
        var charge = prepare(original);
        if (charge == null || !charge.cold().isEmpty() || !ItemStack.matches(original, charge.hot())) return null;
        var plan = MineralProcesses.react(original, ImpurityMaterials.create(HearthCopper.REDUCTANT));
        if (plan == null || !plan.method().equals("reduce")) return null;
        MaterialLedger copper = MaterialLedger.EMPTY, carbon = MaterialLedger.EMPTY, gas = HearthCopper.FLUE;
        for (var product : plan.definition().outputs()) {
            if (RecoveredCopperCastingProcess.copper(product)) copper = copper.plus(product);
            else if (product.amountsMicrograms().keySet().stream().allMatch(l -> l.identity().equals(MineralDeposits.phase("carbon")))) carbon = carbon.plus(product);
            else if (product.amountsMicrograms().keySet().stream().allMatch(l -> l.identity().equals(MineralDeposits.phase("carbon_monoxide")))) gas = gas.plus(product);
            else return null;
        }
        return new Heat(copper, carbon, gas);
    }

    static boolean settled(ItemStack original, ItemStack copper, ItemStack carbon, ItemStack gas, ItemStack ash) {
        var heat = heat(original);
        return heat != null && heat.equals(new Heat(HearthCopper.read(copper), HearthCopper.read(carbon), HearthCopper.read(gas)))
                && HearthCopper.read(ash).equals(HearthCopper.ASH);
    }
}
