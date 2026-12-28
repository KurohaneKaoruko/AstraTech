package org.astratech.content.electrochemistry.engineering;

import net.minecraft.world.item.ItemStack;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;

/** Blends separated oxide minerals to the existing lining calibration, keeping both actual tails. */
public final class MineralLiningProcess {
    public static final long QUARTZ_MICROGRAMS = 525 * EngineeringComponentMaterials.KG;
    public static final long ALUMINA_MICROGRAMS = 102 * EngineeringComponentMaterials.KG;

    private MineralLiningProcess() { }

    public static boolean alumina(MaterialLedger ledger) {
        return pure(ledger, MaterialCatalog.ALUMINIUM_OXIDE);
    }

    private static boolean pure(MaterialLedger ledger, MaterialIdentity identity) {
        return !ledger.amountsMicrograms().isEmpty() && ledger.amountsMicrograms().keySet().stream()
                .allMatch(lot -> lot.identity().equals(identity));
    }

    public static boolean acceptsQuartz(ItemStack stack) {
        return split(stack, MaterialCatalog.QUARTZ, QUARTZ_MICROGRAMS) != null;
    }

    public static boolean acceptsAlumina(ItemStack stack) {
        return split(stack, MaterialCatalog.ALUMINIUM_OXIDE, ALUMINA_MICROGRAMS) != null;
    }

    private static Dose split(ItemStack stack, MaterialIdentity identity, long mass) {
        if (stack == null || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return null;
        try {
            var source = ImpurityMaterials.contents(stack).orElse(null);
            if (source == null || !pure(source, identity) || source.totalMicrograms() < mass) return null;
            var actual = source.partition(mass);
            var target = EngineeringComponentMaterials.ledger(identity, mass);
            if (!actual.portion().elementalComposition().equals(target.elementalComposition())) return null;
            return new Dose(source, actual.remainder());
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }

    public static Charge prepare(ItemStack quartz, ItemStack alumina) {
        var silica = split(quartz, MaterialCatalog.QUARTZ, QUARTZ_MICROGRAMS);
        var oxide = split(alumina, MaterialCatalog.ALUMINIUM_OXIDE, ALUMINA_MICROGRAMS);
        return silica == null || oxide == null ? null : new Charge(silica, oxide);
    }

    public record Dose(MaterialLedger source, MaterialLedger remainder) { }
    public record Charge(Dose quartz, Dose alumina) { }
}
