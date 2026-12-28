package org.astratech.content.tinbeneficiation;

import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.AstraTech;
import org.astratech.content.geology.GeologyOreSourceBatch;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Reviewed finite 10 wt% SnO2 source. Masses are game batch calibrations, not measured rock densities. */
public final class TinBeneficiationMaterials {
    public static final long ORE_MICROGRAMS = 3_014_200_000_000L;
    public static final long CASSITERITE_MICROGRAMS = 301_420_000_000L;
    public static final long QUARTZ_MICROGRAMS = 2_712_780_000_000L;
    public static final long CONCENTRATE_MICROGRAMS = 271_278_000_000L;
    public static final long LOST_CASSITERITE_MICROGRAMS = 30_142_000_000L;
    public static final long TAILINGS_MICROGRAMS = 2_742_922_000_000L;
    public static final MaterialIdentity ORE = identity("cassiterite_ore", "run_of_mine");
    public static final MaterialIdentity CRUSHED = identity("crushed_cassiterite_ore", "crushed");
    public static final MaterialIdentity TAILINGS = identity("cassiterite_tailings", "gravity_tailings");
    private static GeologyOreSourceBatch source;
    private static MaterialLot crushed;
    private static MaterialLot tailings;

    private TinBeneficiationMaterials() { }

    public static synchronized void registerProfiles() {
        if (source != null) return;
        MaterialDefinitions.bootstrap();
        MaterialLedger children = MaterialLedger.of(Map.of(
                MaterialLot.fixed(MaterialCatalog.CASSITERITE), CASSITERITE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.QUARTZ), QUARTZ_MICROGRAMS));
        MaterialDefinitions.registerFixedMixture(ORE, children);
        MaterialDefinitions.registerFixedMixture(CRUSHED, children);
        MaterialDefinitions.registerFixedMixture(TAILINGS, MaterialLedger.of(Map.of(
                MaterialLot.fixed(MaterialCatalog.CASSITERITE), LOST_CASSITERITE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.QUARTZ), QUARTZ_MICROGRAMS)));
        MaterialLot ore = MaterialDefinitions.defaultLot(ORE).orElseThrow();
        crushed = MaterialDefinitions.defaultLot(CRUSHED).orElseThrow();
        tailings = MaterialDefinitions.defaultLot(TAILINGS).orElseThrow();
        MaterialProfiles.registerIdentity(id("cassiterite_ore").toString(), ore, ORE_MICROGRAMS);
        ResourceLocation feature = id("cassiterite_granite_contact_vein");
        source = new GeologyOreSourceBatch(id("cassiterite_ore"), id("cassiterite_ore"), ore,
                ORE_MICROGRAMS, MaterialCatalog.CASSITERITE, CASSITERITE_MICROGRAMS,
                MaterialCatalog.QUARTZ, QUARTZ_MICROGRAMS,
                Optional.of(new GeologyOreSourceBatch.WorldgenSource(feature, feature,
                        id("cassiterite_biomes"), id("cassiterite_hosts"), id("cassiterite_contacts"), -16, 64, 32)));
    }

    public static GeologyOreSourceBatch source() { registerProfiles(); return source; }
    public static MaterialLot crushedLot() { registerProfiles(); return crushed; }
    public static MaterialLot tailingsLot() { registerProfiles(); return tailings; }
    public static MaterialLedger crushedLedger() { return MaterialLedger.of(crushedLot(), ORE_MICROGRAMS); }
    public static MaterialLedger concentrateLedger() {
        return MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.CASSITERITE), CONCENTRATE_MICROGRAMS);
    }
    public static MaterialLedger tailingsLedger() { return MaterialLedger.of(tailingsLot(), TAILINGS_MICROGRAMS); }
    public static ItemStack crushedPacket() { return ImpurityMaterials.create(crushedLedger()); }
    public static ItemStack concentratePacket() { return ImpurityMaterials.create(concentrateLedger()); }
    public static ItemStack tailingsPacket() { return ImpurityMaterials.create(tailingsLedger()); }

    private static MaterialIdentity identity(String path, String grade) {
        return new MaterialIdentity(id(path), MaterialKind.MIXTURE, grade);
    }
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, path);
    }
}
