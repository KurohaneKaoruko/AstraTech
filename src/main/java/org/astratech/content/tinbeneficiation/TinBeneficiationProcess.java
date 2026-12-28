package org.astratech.content.tinbeneficiation;

import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.material.ImpurityMaterials;

/** Dry hand vibration/density stratification abstraction: 90% cassiterite recovery, all quartz to tailings. */
public final class TinBeneficiationProcess {
    public static final int STROKES = 16;

    private TinBeneficiationProcess() { }

    /** Only one canonical reviewed crushed batch per packet; neither run-of-mine nor arbitrary mixtures qualify. */
    public static boolean accepts(ItemStack stack) {
        return stack != null && !stack.isEmpty() && ImpurityMaterials.contents(stack)
                .filter(TinBeneficiationMaterials.crushedLedger()::equals).isPresent()
                && ItemStack.isSameItemSameTags(org.astratech.material.MaterialForms.rehouse(stack), TinBeneficiationMaterials.crushedPacket());
    }

    public static MaterialProcessDefinition definition() {
        return new MaterialProcessDefinition(TinBeneficiationMaterials.id("cassiterite_gravity_concentration"),
                TinBeneficiationMaterials.crushedLedger(),
                List.of(TinBeneficiationMaterials.concentrateLedger(), TinBeneficiationMaterials.tailingsLedger()),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, STROKES);
    }

    public static List<ItemStack> products() {
        definition(); // Audit the complete two-output contract before exposing either product.
        return List.of(TinBeneficiationMaterials.concentratePacket(), TinBeneficiationMaterials.tailingsPacket());
    }
}
