package org.astratech.content.uraniumfuel;

import java.util.Optional;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.geology.GeologyOreSourceBatch;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.ImpurityMaterials;

/** Fixed natural source, crushed batch, and physical concentration lots; no isotope-specific material exists. */
public final class UraniumFuelMaterials {
    /** One ore block models one cubic metre at a deliberately declared 3,000 kg/m³ game calibration. */
    public static final long ORE_MICROGRAMS = 3_000_000_000_000L;
    /** Source assay is 1 wt% ideal UO2 and 99 wt% quartz gangue for this single gameplay vein. */
    public static final long URANIUM_DIOXIDE_MICROGRAMS = 30_000_000_000L;
    public static final long QUARTZ_GANGUE_MICROGRAMS = 2_970_000_000_000L;
    /** Gravity concentration recovery for the declared game batch; unrecovered UO2 remains in tailings. */
    public static final long CONCENTRATE_URANIUM_DIOXIDE_MICROGRAMS = 27_000_000_000L;
    public static final long TAILINGS_URANIUM_DIOXIDE_MICROGRAMS = 3_000_000_000L;
    public static final long TAILINGS_QUARTZ_MICROGRAMS = QUARTZ_GANGUE_MICROGRAMS;
    public static final long TAILINGS_MICROGRAMS = Math.addExact(
            TAILINGS_URANIUM_DIOXIDE_MICROGRAMS, TAILINGS_QUARTZ_MICROGRAMS);

    public static final MaterialIdentity ORE = identity("uraninite_ore", "run_of_mine");
    public static final MaterialIdentity CRUSHED_ORE = identity("crushed_uraninite_ore", "crushed");
    public static final MaterialIdentity CONCENTRATE = identity("uranium_dioxide_concentrate", "gravity_concentrate");
    public static final MaterialIdentity TAILINGS = identity("uraninite_tailings", "gravity_tailings");

    private static GeologyOreSourceBatch source;
    private static MaterialLot crushedLot;
    private static MaterialLot concentrateLot;
    private static MaterialLot tailingsLot;

    private UraniumFuelMaterials() { }

    public static synchronized void registerProfiles() {
        if (source != null) return;
        MaterialDefinitions.bootstrap();
        MaterialDefinitions.registerCompound(MaterialCatalog.URANIUM_DIOXIDE, 270_028_910L,
                new MaterialComposition(Map.of("uranium", 238_028_910L, "oxygen", 32_000_000L)));
        MaterialLedger uraniumMineral = MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.URANIUM_DIOXIDE),
                URANIUM_DIOXIDE_MICROGRAMS);
        MaterialLedger quartz = MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.QUARTZ), QUARTZ_GANGUE_MICROGRAMS);
        MaterialLedger constituents = uraniumMineral.plus(quartz);
        // Partition the actual source UO2 lot once. Independently re-apportioning two rounded compound lots
        // could move a microgram between U and O and would fail the element conservation contract.
        MaterialLedger.Partition recovered = uraniumMineral.partition(CONCENTRATE_URANIUM_DIOXIDE_MICROGRAMS);
        MaterialDefinitions.registerFixedMixture(ORE, constituents);
        MaterialDefinitions.registerFixedMixture(CRUSHED_ORE, constituents);
        MaterialDefinitions.registerFixedMixture(CONCENTRATE, recovered.portion());
        MaterialDefinitions.registerFixedMixture(TAILINGS, recovered.remainder().plus(quartz));
        MaterialLot oreLot = MaterialDefinitions.defaultLot(ORE).orElseThrow();
        crushedLot = MaterialDefinitions.defaultLot(CRUSHED_ORE).orElseThrow();
        concentrateLot = MaterialDefinitions.defaultLot(CONCENTRATE).orElseThrow();
        tailingsLot = MaterialDefinitions.defaultLot(TAILINGS).orElseThrow();
        MaterialProfiles.registerIdentity(id("uraninite_ore").toString(), oreLot, ORE_MICROGRAMS);

        ResourceLocation feature = id("uraninite_granite_contact_vein");
        source = new GeologyOreSourceBatch(id("uraninite_ore"), id("uraninite_ore"), oreLot,
                ORE_MICROGRAMS, MaterialCatalog.URANIUM_DIOXIDE, URANIUM_DIOXIDE_MICROGRAMS,
                MaterialCatalog.QUARTZ, QUARTZ_GANGUE_MICROGRAMS,
                Optional.of(new GeologyOreSourceBatch.WorldgenSource(feature, feature,
                        id("uraninite_biomes"), id("uraninite_hosts"), id("uraninite_contacts"),
                        -32, 32, 64)));
    }

    public static synchronized GeologyOreSourceBatch source() {
        registerProfiles();
        return source;
    }

    public static synchronized MaterialLedger crushedLedger() {
        registerProfiles();
        return MaterialLedger.of(crushedLot, ORE_MICROGRAMS);
    }

    public static synchronized MaterialLedger concentrateLedger() {
        registerProfiles();
        return MaterialLedger.of(concentrateLot, CONCENTRATE_URANIUM_DIOXIDE_MICROGRAMS);
    }

    public static synchronized MaterialLedger tailingsLedger() {
        registerProfiles();
        return MaterialLedger.of(tailingsLot, TAILINGS_MICROGRAMS);
    }

    public static MaterialLedger sourceLedger() {
        return source().materialLedger(1);
    }

    public static MaterialLedger constituents(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof org.astratech.content.geology.GeologyOreBlockItem ore)
                || !ore.sourceBatch().equals(source())) {
            throw new IllegalArgumentException("Expected the registered uraninite ore stack");
        }
        return ore.constituents(stack);
    }

    public static ItemStack crushedPacket() {
        return ImpurityMaterials.create(crushedLedger());
    }

    public static ItemStack concentratePacket() {
        return ImpurityMaterials.create(concentrateLedger());
    }

    public static ItemStack tailingsPacket() {
        return ImpurityMaterials.create(tailingsLedger());
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }

    private static MaterialIdentity identity(String path, String grade) {
        return new MaterialIdentity(id(path), MaterialKind.MIXTURE, grade);
    }
}
