package org.astratech.content.waterpurification;

import net.minecraft.resources.ResourceLocation;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;

/** Canonical material identities used by the water-processing core contracts. */
public final class WaterPurificationMaterials {
    public static final MaterialIdentity WATER = identity("water", MaterialKind.COMPOUND, "standard");
    public static final MaterialIdentity HALITE = identity("sodium_chloride", MaterialKind.COMPOUND, "standard");
    public static final MaterialIdentity CALCITE = identity("calcium_carbonate", MaterialKind.COMPOUND, "standard");
    public static final MaterialIdentity NATURAL_WATER = identity("natural_water", MaterialKind.MIXTURE, "natural");

    private WaterPurificationMaterials() {
    }

    private static MaterialIdentity identity(String path, MaterialKind kind, String grade) {
        return new MaterialIdentity(ResourceLocation.fromNamespaceAndPath("astratech", path), kind, grade);
    }
}
