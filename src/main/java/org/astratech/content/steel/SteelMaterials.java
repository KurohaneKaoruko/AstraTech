package org.astratech.content.steel;

import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.astratech.AstraTech;
import org.astratech.content.geology.GeologyOreSourceBatch;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Exact early iron-source, reduced-iron and plain-carbon steel lots. */
public final class SteelMaterials {
    /** A cubic-metre game batch at 3,770 kg/m³, modeled as 60 wt% hematite and 40 wt% quartz gangue. */
    public static final long HEMATITE_ORE_MICROGRAMS = 3_770_000_000_000L;
    public static final long HEMATITE_PER_ORE_MICROGRAMS = 2_262_000_000_000L;
    public static final long QUARTZ_GANGUE_PER_ORE_MICROGRAMS = 1_508_000_000_000L;
    /** One hot-worked billet: 17.608 kg Fe + 142 g C (0.8 wt% C). */
    public static final long STEEL_INGOT_MICROGRAMS = 17_750_000_000L;
    public static final long CARBON_PER_INGOT = STEEL_INGOT_MICROGRAMS / 125;
    public static final long IRON_PER_INGOT = STEEL_INGOT_MICROGRAMS - CARBON_PER_INGOT;

    public static final MaterialIdentity IRON_ORE = mixture("hematite_ore", "run_of_mine");
    public static final MaterialIdentity SPONGE_IRON = mixture("sponge_iron", "reduced");
    public static final MaterialIdentity PLAIN_CARBON_STEEL = mixture("plain_carbon_steel", "c_0_8wt");
    public static final MaterialIdentity IRON_TAILINGS = mixture("hematite_reduction_tailings", "process");

    private static final MaterialIdentity IRON = MaterialDefinitions.pureElement("iron");
    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");
    private static MaterialLot oreLot;
    private static GeologyOreSourceBatch source;
    private static boolean registered;

    private SteelMaterials() { }

    public static synchronized void registerProfiles() {
        if (registered) return;
        MaterialDefinitions.bootstrap();
        MaterialDefinitions.registerFixedMixture(IRON_ORE, MaterialLedger.of(Map.of(
                MaterialLot.fixed(MaterialCatalog.IRON_OXIDE), HEMATITE_PER_ORE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.QUARTZ), QUARTZ_GANGUE_PER_ORE_MICROGRAMS)));
        MaterialDefinitions.registerFixedMixture(SPONGE_IRON, MaterialLedger.of(MaterialLot.fixed(IRON), 1L));
        MaterialDefinitions.registerFixedMixture(PLAIN_CARBON_STEEL, MaterialLedger.of(Map.of(
                MaterialLot.fixed(IRON), 124L, MaterialLot.fixed(CARBON), 1L)));
        MaterialDefinitions.registerMixture(IRON_TAILINGS);
        oreLot = MaterialDefinitions.defaultLot(IRON_ORE).orElseThrow();
        source = new GeologyOreSourceBatch(id("hematite_ore"), id("hematite_ore"), oreLot,
                HEMATITE_ORE_MICROGRAMS, MaterialCatalog.IRON_OXIDE, HEMATITE_PER_ORE_MICROGRAMS,
                MaterialCatalog.QUARTZ, QUARTZ_GANGUE_PER_ORE_MICROGRAMS,
                Optional.of(new GeologyOreSourceBatch.WorldgenSource(id("hematite_granite_contact_vein"),
                        id("hematite_granite_contact_vein"), id("hematite_biomes"), id("hematite_hosts"),
                        id("hematite_contacts"), -48, 48, 24)));
        MaterialProfiles.registerIdentity("astratech:hematite_ore", oreLot, HEMATITE_ORE_MICROGRAMS);
        MaterialProfiles.registerIdentity("astratech:steel_ingot",
                MaterialDefinitions.defaultLot(PLAIN_CARBON_STEEL).orElseThrow(), STEEL_INGOT_MICROGRAMS);
        MaterialProfiles.registerItem("astratech:steel_retort", new org.astratech.material.MaterialComposition(Map.of(
                "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 6, "aluminium", 432_000_000_000L,
                "silicon", 2_716_000_000_000L, "oxygen", 3_488_000_000_000L)));
        registered = true;
    }

    public static GeologyOreSourceBatch source() {
        registerProfiles();
        return source;
    }

    public static MaterialLot oreLot() {
        registerProfiles();
        return oreLot;
    }

    public static MaterialLot steelLot() {
        registerProfiles();
        return MaterialDefinitions.defaultLot(PLAIN_CARBON_STEEL).orElseThrow();
    }

    public static MaterialLot reducedIronLot() {
        registerProfiles();
        return MaterialDefinitions.defaultLot(SPONGE_IRON).orElseThrow();
    }

    private static MaterialIdentity mixture(String path, String grade) {
        return new MaterialIdentity(id(path), MaterialKind.MIXTURE, grade);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, path);
    }
}
