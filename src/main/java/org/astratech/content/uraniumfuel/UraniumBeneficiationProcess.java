package org.astratech.content.uraniumfuel;

import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.material.ImpurityMaterials;

/** Dry size classification and density separation; the complete assay is conserved across two outputs. */
public final class UraniumBeneficiationProcess {
    public static final int STROKES = 16;
    private UraniumBeneficiationProcess() { }

    public static boolean accepts(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && ImpurityMaterials.contents(stack).filter(UraniumFuelMaterials.crushedLedger()::equals).isPresent()
                && ItemStack.isSameItemSameTags(org.astratech.material.MaterialForms.rehouse(stack), UraniumFuelMaterials.crushedPacket());
    }

    public static MaterialProcessDefinition definition() {
        return new MaterialProcessDefinition(UraniumFuelMaterials.id("uraninite_gravity_concentration"),
                UraniumFuelMaterials.crushedLedger(),
                List.of(UraniumFuelMaterials.concentrateLedger(), UraniumFuelMaterials.tailingsLedger()),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, STROKES);
    }

    public static List<ItemStack> products() {
        definition();
        return List.of(UraniumFuelMaterials.concentratePacket(), UraniumFuelMaterials.tailingsPacket());
    }
}
