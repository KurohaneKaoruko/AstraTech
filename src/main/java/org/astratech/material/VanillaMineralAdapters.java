package org.astratech.material;

import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/** Explicit mineral item contents; the caller registers these structural profiles without refining identities. */
public final class VanillaMineralAdapters {
    private static final MaterialComposition STONE = new MaterialComposition(Map.of(
            "silicon", 1_232_000_000_000L, "oxygen", 1_408_000_000_000L));
    private static final MaterialComposition DIAMOND_BLOCK = new MaterialComposition(Map.of("carbon", 108_000_000L));

    /**
     * Stone reuses MaterialProfiles' existing cobblestone Si/O gameplay approximation, not a universal
     * geological analysis. The diamond block retains nine of the existing 12,000,000 microgram diamond
     * units. These constants avoid resolving item registries during MaterialProfiles' core bootstrap.
     */
    private static final List<VanillaMaterialAdapters.Profile> PROFILES = List.of(
            profile("stone", STONE, "One cobblestone smelts to one stone; the existing Si/O structural ledger is retained"),
            profile("smooth_stone", STONE, "One stone smelts to one smooth stone; the structural body ledger is retained"),
            profile("diamond_block", DIAMOND_BLOCK, "Nine calibrated elemental-carbon diamond items craft one block and unpack to nine")
    );

    private VanillaMineralAdapters() {
    }

    /** Immutable manifest for the coordinating core registration and completeness/conservation tests. */
    public static List<VanillaMaterialAdapters.Profile> profiles() {
        return PROFILES;
    }

    /** Registers structural contents without assigning a material identity or refining permission. */
    public static void registerCoreDefaults() {
        for (VanillaMaterialAdapters.Profile profile : PROFILES) {
            MaterialProfiles.registerItem(profile.itemId().toString(), profile.composition());
        }
    }

    private static VanillaMaterialAdapters.Profile profile(String path, MaterialComposition composition, String basis) {
        return new VanillaMaterialAdapters.Profile(ResourceLocation.fromNamespaceAndPath("minecraft", path),
                composition, composition.totalMicrograms(), basis);
    }
}
