package org.astratech.content.electrochemistry.engineering;

import net.minecraft.world.item.ItemStack;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;

/** Melts an exact mineral charge into the existing glass blank without discarding sampled tails. */
public final class QuartzGlassProcess {
    public static final long CHARGE_MICROGRAMS = EngineeringComponentMaterials.COOLER.totalMicrograms();

    private QuartzGlassProcess() { }

    public static boolean quartz(MaterialLedger ledger) {
        return !ledger.amountsMicrograms().isEmpty() && ledger.amountsMicrograms().keySet().stream()
                .allMatch(lot -> lot.identity().equals(MaterialCatalog.QUARTZ));
    }

    /** Only mineral packets are feed; a finished cooler or a structural vanilla item is not ore. */
    public static Charge prepare(ItemStack feed) {
        if (feed == null || feed.isEmpty() || feed.getCount() > feed.getMaxStackSize()) return null;
        try {
            MaterialLedger source = ImpurityMaterials.contents(feed).orElse(null);
            if (source == null || !quartz(source) || source.totalMicrograms() < CHARGE_MICROGRAMS) return null;
            MaterialLedger.Partition split = source.partition(CHARGE_MICROGRAMS);
            // A sampled rounding tail must never be silently replaced by the fixed glass profile.
            if (!split.portion().elementalComposition().equals(EngineeringComponentMaterials.COOLER)) return null;
            return new Charge(source, split.remainder());
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }

    public record Charge(MaterialLedger source, MaterialLedger remainder) { }
}
