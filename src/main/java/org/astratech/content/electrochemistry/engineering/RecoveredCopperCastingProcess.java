package org.astratech.content.electrochemistry.engineering;

import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import net.minecraft.world.item.ItemStack;

/** A form change for explicitly separated copper, using the existing vanilla ingot calibration. */
public final class RecoveredCopperCastingProcess {
    public static final MaterialIdentity COPPER = MaterialDefinitions.pureElement("copper");
    public static final long CHARGE_MICROGRAMS = MaterialProfiles.COPPER_INGOT_MICROGRAMS;

    private RecoveredCopperCastingProcess() { }

    public static boolean copper(MaterialLedger ledger) {
        return !ledger.amountsMicrograms().isEmpty() && ledger.amountsMicrograms().keySet().stream()
                .allMatch(lot -> lot.identity().equals(COPPER));
    }

    public static Charge prepare(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() != 1) return null;
        try {
            var source = ImpurityMaterials.contents(stack).orElse(null);
            if (source == null || !copper(source) || source.totalMicrograms() < CHARGE_MICROGRAMS) return null;
            var cut = source.partition(CHARGE_MICROGRAMS);
            if (!cut.portion().elementalComposition().equals(EngineeringComponentMaterials.ledger(COPPER, CHARGE_MICROGRAMS)
                    .elementalComposition())) return null;
            return new Charge(source, cut.remainder());
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }

    public record Charge(MaterialLedger source, MaterialLedger remainder) { }
}
