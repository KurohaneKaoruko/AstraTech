package org.astratech.material;

import java.util.List;

/**
 * Stable, code-facing view of the material catalog used by the first geology and
 * chemistry routes. Aliases in this class intentionally point at the same
 * {@link MaterialIdentity}; they never register a second identity.
 */
public final class MaterialManifest {
    public static final long QUARTZ_ORE_ITEM_MICROGRAMS = 2_650_000_000_000L;
    public static final long QUARTZ_PER_ORE_MICROGRAMS = 2_120_000_000_000L;
    public static final long QUARTZ_GANGUE_PER_ORE_MICROGRAMS = 530_000_000_000L;
    public static final long CALCITE_ORE_ITEM_MICROGRAMS = 2_710_000_000_000L;
    public static final long CALCITE_PER_ORE_MICROGRAMS = 2_168_000_000_000L;
    public static final long CALCITE_GANGUE_PER_ORE_MICROGRAMS = 542_000_000_000L;
    public static final long HALITE_ORE_ITEM_MICROGRAMS = 2_160_000_000_000L;
    public static final long HALITE_PER_ORE_MICROGRAMS = 1_728_000_000_000L;
    public static final long HALITE_GANGUE_PER_ORE_MICROGRAMS = 432_000_000_000L;

    public static final long RAW_COPPER_MIX_MICROGRAMS = 1_350_000_000_000L;
    public static final long RAW_COPPER_OXIDE_MICROGRAMS = 1_260_000_000_000L;
    public static final long RAW_COPPER_QUARTZ_MICROGRAMS = 90_000_000_000L;
    public static final long CHARCOAL_MIX_MICROGRAMS = 408_000_000_000L;
    public static final long CHARCOAL_CARBON_MICROGRAMS = 378_000_000_000L;
    public static final long CHARCOAL_SILICA_MICROGRAMS = 30_000_000_000L;

    public static final MaterialIdentity WATER = MaterialCatalog.WATER;
    public static final MaterialIdentity PURE_WATER = MaterialCatalog.PURE_WATER;
    public static final MaterialIdentity SODIUM_CHLORIDE = MaterialCatalog.SODIUM_CHLORIDE;
    public static final MaterialIdentity SILICON_DIOXIDE = MaterialCatalog.SILICON_DIOXIDE;
    public static final MaterialIdentity CALCIUM_CARBONATE = MaterialCatalog.CALCIUM_CARBONATE;
    public static final MaterialIdentity COPPER_OXIDE = MaterialCatalog.COPPER_OXIDE;
    public static final MaterialIdentity IRON_OXIDE = MaterialCatalog.IRON_OXIDE;
    public static final MaterialIdentity ALUMINIUM_OXIDE = MaterialCatalog.ALUMINIUM_OXIDE;
    public static final MaterialIdentity CALCIUM_SULFATE = MaterialCatalog.CALCIUM_SULFATE;
    public static final MaterialIdentity CARBON_DIOXIDE = MaterialCatalog.CARBON_DIOXIDE;
    public static final MaterialIdentity CALCITE_CONCENTRATE = MaterialCatalog.CALCITE_CONCENTRATE;
    public static final MaterialIdentity QUARTZ = MaterialCatalog.QUARTZ;
    public static final MaterialIdentity CALCITE = MaterialCatalog.CALCITE;
    public static final MaterialIdentity HALITE = MaterialCatalog.HALITE;
    public static final MaterialIdentity CALCIUM_OXIDE = MaterialCatalog.CALCIUM_OXIDE;
    public static final MaterialIdentity GYPSUM = MaterialCatalog.GYPSUM;
    public static final MaterialIdentity GYPSUM_HEMIHYDRATE = MaterialCatalog.GYPSUM_HEMIHYDRATE;
    public static final MaterialIdentity MALACHITE = MaterialCatalog.MALACHITE;
    public static final MaterialIdentity CASSITERITE = MaterialCatalog.CASSITERITE;

    public static final MaterialIdentity NATURAL_WATER = MaterialCatalog.NATURAL_WATER;
    public static final MaterialIdentity RAW_COPPER_MIX = MaterialCatalog.RAW_COPPER_MIX;
    public static final MaterialIdentity CHARCOAL_MIX = MaterialCatalog.CHARCOAL_MIX;
    public static final MaterialIdentity COPPER_SLAG = MaterialCatalog.COPPER_SLAG;
    public static final MaterialIdentity CALCITE_TAILINGS = MaterialCatalog.CALCITE_TAILINGS;
    public static final MaterialIdentity LINING_MIX = MaterialCatalog.LINING_MIX;
    public static final MaterialIdentity FIRED_LINING = MaterialCatalog.FIRED_LINING;
    public static final MaterialIdentity QUARTZ_ORE = MaterialCatalog.QUARTZ_ORE;
    public static final MaterialIdentity CALCITE_ORE = MaterialCatalog.CALCITE_ORE;
    public static final MaterialIdentity HALITE_ORE = MaterialCatalog.HALITE_ORE;

    private MaterialManifest() {
    }

    /** Returns the definitions currently registered by core, in deterministic key order. */
    public static List<MaterialDefinition> definitions() {
        return MaterialDefinitions.all().stream()
                .map(MaterialDefinitions::definition)
                .flatMap(java.util.Optional::stream)
                .toList();
    }

    /** True when both names are aliases of the same canonical identity. */
    public static boolean sameIdentity(MaterialIdentity first, MaterialIdentity second) {
        return first != null && first.equals(second);
    }
}
