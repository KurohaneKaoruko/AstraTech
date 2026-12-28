package org.astratech.material;

import net.minecraft.resources.ResourceLocation;

/** Canonical early-material identities. Mineral/common-name aliases point to the same identity, never new IDs. */
public final class MaterialCatalog {
    public static final MaterialIdentity WATER = compound("water");
    /** Alias for the H2O identity; phase and purity conditions are not modeled by MaterialIdentity yet. */
    public static final MaterialIdentity PURE_WATER = WATER;
    public static final MaterialIdentity SILICON_DIOXIDE = compound("silicon_dioxide");
    public static final MaterialIdentity QUARTZ = SILICON_DIOXIDE;
    public static final MaterialIdentity CALCIUM_CARBONATE = compound("calcium_carbonate");
    public static final MaterialIdentity CALCITE = CALCIUM_CARBONATE;
    public static final MaterialIdentity SODIUM_CHLORIDE = compound("sodium_chloride");
    public static final MaterialIdentity HALITE = SODIUM_CHLORIDE;
    public static final MaterialIdentity COPPER_OXIDE = compound("copper_oxide");
    /** The existing iron-oxide profile is specifically Fe2O3, in a hematite-like formula basis. */
    public static final MaterialIdentity IRON_OXIDE = compound("iron_oxide");
    public static final MaterialIdentity ALUMINIUM_OXIDE = compound("aluminium_oxide");
    public static final MaterialIdentity CALCIUM_SULFATE = compound("calcium_sulfate");
    public static final MaterialIdentity GYPSUM = compound("gypsum");
    public static final MaterialIdentity GYPSUM_HEMIHYDRATE = compound("gypsum_hemihydrate");
    public static final MaterialIdentity CARBON_DIOXIDE = compound("carbon_dioxide");
    public static final MaterialIdentity CALCIUM_OXIDE = compound("calcium_oxide");
    public static final MaterialIdentity CALCIUM_HYDROXIDE = compound("calcium_hydroxide");
    public static final MaterialIdentity CARBONATED_LIME_MORTAR = mixture("carbonated_lime_mortar", "process");
    /** Concentrate identity is the existing pure compound; recovery grade belongs in the process batch amount. */
    public static final MaterialIdentity CALCITE_CONCENTRATE = CALCIUM_CARBONATE;
    /** Result of 90% calcite recovery: 10% of the feed calcite remains with all quartz gangue. */
    public static final MaterialIdentity CALCITE_TAILINGS =
            mixture("calcite_tailings", "table_tailings");

    /** Preserved later-catalog compounds; early progression does not imply access to them. */
    public static final MaterialIdentity MALACHITE = compound("malachite", "pure");
    public static final MaterialIdentity CASSITERITE = compound("cassiterite", "pure");
    /** Idealized natural uraninite endmember; isotope composition is intentionally unspecified. */
    public static final MaterialIdentity URANIUM_DIOXIDE = compound("uranium_dioxide", "standard");

    public static final MaterialIdentity NATURAL_WATER = mixture("natural_water", "natural");
    public static final MaterialIdentity RAW_COPPER_MIX = mixture("raw_copper_mix", "process");
    public static final MaterialIdentity CHARCOAL_MIX = mixture("charcoal_mix", "process");
    public static final MaterialIdentity COPPER_SLAG = mixture("copper_slag", "process");
    public static final MaterialIdentity LINING_MIX = mixture("lining_mix", "process");
    public static final MaterialIdentity FIRED_LINING = mixture("fired_lining", "process");
    public static final MaterialIdentity QUARTZ_ORE = mixture("quartz_ore", "run_of_mine");
    public static final MaterialIdentity CALCITE_ORE = mixture("calcite_ore", "run_of_mine");
    public static final MaterialIdentity HALITE_ORE = mixture("halite_ore", "run_of_mine");

    private MaterialCatalog() {
    }

    private static MaterialIdentity compound(String path) {
        return compound(path, "standard");
    }

    private static MaterialIdentity compound(String path, String grade) {
        return new MaterialIdentity(ResourceLocation.fromNamespaceAndPath("astratech", path),
                MaterialKind.COMPOUND, grade);
    }

    private static MaterialIdentity mixture(String path, String grade) {
        return new MaterialIdentity(ResourceLocation.fromNamespaceAndPath("astratech", path),
                MaterialKind.MIXTURE, grade);
    }
}
