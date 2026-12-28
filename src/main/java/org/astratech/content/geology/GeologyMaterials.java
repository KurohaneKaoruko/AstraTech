package org.astratech.content.geology;

import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Explicit vanilla calcite calibration and fixed mineral-plus-gangue lots for quartz and halite ores. */
public final class GeologyMaterials {
    public static final long MICROGRAMS_PER_KILOGRAM = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;
    public static final int RUN_OF_MINE_GRADE_BASIS_POINTS = 8_000;
    public static final int GANGUE_GRADE_BASIS_POINTS = 2_000;

    /** Reviewed game calibration: one vanilla calcite block is 1 m³ of pure canonical CaCO3. */
    public static final long VANILLA_CALCITE_DENSITY_KG_PER_CUBIC_METRE = 2_710L;
    public static final long VANILLA_CALCITE_ITEM_MICROGRAMS =
            microgramsForKilograms(VANILLA_CALCITE_DENSITY_KG_PER_CUBIC_METRE);

    /** One placed block is calibrated as 1 m³ at the named game density. */
    public static final long QUARTZ_ORE_DENSITY_KG_PER_CUBIC_METRE = 2_650L;
    public static final long HALITE_ORE_DENSITY_KG_PER_CUBIC_METRE = 2_160L;

    public static final long QUARTZ_ORE_ITEM_MICROGRAMS = microgramsForKilograms(QUARTZ_ORE_DENSITY_KG_PER_CUBIC_METRE);
    public static final long QUARTZ_PER_ORE_MICROGRAMS = gradeMass(QUARTZ_ORE_ITEM_MICROGRAMS, RUN_OF_MINE_GRADE_BASIS_POINTS);
    public static final long QUARTZ_GANGUE_PER_ORE_MICROGRAMS = gradeMass(QUARTZ_ORE_ITEM_MICROGRAMS, GANGUE_GRADE_BASIS_POINTS);

    public static final long HALITE_ORE_ITEM_MICROGRAMS = microgramsForKilograms(HALITE_ORE_DENSITY_KG_PER_CUBIC_METRE);
    public static final long HALITE_PER_ORE_MICROGRAMS = gradeMass(HALITE_ORE_ITEM_MICROGRAMS, RUN_OF_MINE_GRADE_BASIS_POINTS);
    public static final long HALITE_GANGUE_PER_ORE_MICROGRAMS = gradeMass(HALITE_ORE_ITEM_MICROGRAMS, GANGUE_GRADE_BASIS_POINTS);

    public static final MaterialIdentity QUARTZ = MaterialCatalog.QUARTZ;
    public static final MaterialIdentity CALCITE = MaterialCatalog.CALCITE;
    public static final MaterialIdentity HALITE = MaterialCatalog.HALITE;
    public static final MaterialIdentity GYPSUM = MaterialCatalog.GYPSUM;
    public static final MaterialIdentity CALCITE_CONCENTRATE = MaterialCatalog.CALCITE_CONCENTRATE;
    public static final MaterialIdentity CALCITE_TAILINGS = MaterialCatalog.CALCITE_TAILINGS;
    public static final MaterialIdentity QUARTZ_ORE =
            MaterialDefinitions.identityFor("quartz_ore", MaterialKind.MIXTURE, "run_of_mine");
    public static final MaterialIdentity HALITE_ORE =
            MaterialDefinitions.identityFor("halite_ore", MaterialKind.MIXTURE, "run_of_mine");

    private static boolean registered;
    private static MaterialLot quartzOreLot;
    private static MaterialLot haliteOreLot;
    private static GeologyOreSourceBatch quartzOreSourceBatch;
    private static GeologyOreSourceBatch haliteOreSourceBatch;

    private GeologyMaterials() {
    }

    /**
     * Registers item contents before deferred ore BlockItems are constructed.
     * Vanilla calcite is pure CaCO3; quartz and halite ores retain 80 wt% mineral + 20 wt% gangue per 1 m³.
     * Densities in kg/m³ convert to µg using 1 kg = 1,000,000,000 µg.
     */
    public static synchronized void registerProfiles() {
        if (registered) {
            return;
        }

        MaterialProfiles.registerIdentity("minecraft:calcite", MaterialLot.fixed(MaterialCatalog.CALCIUM_CARBONATE),
                VANILLA_CALCITE_ITEM_MICROGRAMS);
        quartzOreSourceBatch = registerSourceBatch("quartz_ore", QUARTZ_ORE, QUARTZ,
                QUARTZ_PER_ORE_MICROGRAMS, CALCITE, QUARTZ_GANGUE_PER_ORE_MICROGRAMS,
                worldgen("quartz_granite_contact_vein", "quartz_biomes", "quartz_hosts", "quartz_contacts",
                        -32, 64, 24));
        haliteOreSourceBatch = registerSourceBatch("halite_ore", HALITE_ORE, HALITE,
                HALITE_PER_ORE_MICROGRAMS, GYPSUM, HALITE_GANGUE_PER_ORE_MICROGRAMS,
                worldgen("halite_evaporite_lens", "halite_biomes", "halite_hosts", "halite_contacts",
                        16, 48, 16));
        quartzOreLot = quartzOreSourceBatch.oreLot();
        haliteOreLot = haliteOreSourceBatch.oreLot();
        registered = true;
    }

    public static synchronized MaterialLot quartzOreLot() {
        ensureRegistered();
        return quartzOreLot;
    }

    public static synchronized MaterialLot haliteOreLot() {
        ensureRegistered();
        return haliteOreLot;
    }

    public static synchronized GeologyOreSourceBatch quartzOreSourceBatch() {
        ensureRegistered();
        return quartzOreSourceBatch;
    }

    public static synchronized GeologyOreSourceBatch haliteOreSourceBatch() {
        ensureRegistered();
        return haliteOreSourceBatch;
    }

    /** Existing canonical pure CaCO3 lot; vanilla calcite uses the same compound identity. */
    public static MaterialLot calciteConcentrateLot() {
        return MaterialDefinitions.defaultLot(CALCITE_CONCENTRATE).orElseThrow();
    }

    /** Core-registered historical tailings lot retained for reading exact material payloads. */
    public static MaterialLot calciteTailingsLot() {
        return MaterialDefinitions.defaultLot(CALCITE_TAILINGS).orElseThrow();
    }

    /** Outer, stack-count-scaled run-of-mine identity lot. */
    public static Optional<MaterialLedger> ledger(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof GeologyOreBlockItem oreItem)) {
            return Optional.empty();
        }
        return Optional.of(oreItem.materialLedger(stack));
    }

    /** Child mineral and gangue lots, scaled to the entire stack for processing. */
    public static Optional<MaterialLedger> constituents(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof GeologyOreBlockItem oreItem)) {
            return Optional.empty();
        }
        return Optional.of(oreItem.constituents(stack));
    }

    private static void ensureRegistered() {
        if (!registered) {
            registerProfiles();
        }
    }

    private static GeologyOreSourceBatch registerSourceBatch(String path, MaterialIdentity oreIdentity,
                                                              MaterialIdentity targetMineral, long targetMass,
                                                              MaterialIdentity gangue, long gangueMass,
                                                              Optional<GeologyOreSourceBatch.WorldgenSource> worldgen) {
        long itemMass = Math.addExact(targetMass, gangueMass);
        MaterialLedger constituents = MaterialLedger.of(Map.of(
                MaterialLot.fixed(targetMineral), targetMass,
                MaterialLot.fixed(gangue), gangueMass));
        MaterialDefinitions.registerFixedMixture(oreIdentity, constituents);
        MaterialLot oreLot = MaterialDefinitions.defaultLot(oreIdentity).orElseThrow();
        String itemId = "astratech:" + path;
        MaterialProfiles.registerIdentity(itemId, oreLot, itemMass);
        return new GeologyOreSourceBatch(ResourceLocation.fromNamespaceAndPath("astratech", path),
                ResourceLocation.fromNamespaceAndPath("astratech", path), oreLot, itemMass,
                targetMineral, targetMass, gangue, gangueMass, worldgen);
    }

    private static Optional<GeologyOreSourceBatch.WorldgenSource> worldgen(String featurePath, String biomeTag,
                                                                            String hostTag, String contactTag,
                                                                            int minY, int maxY, int rarity) {
        ResourceLocation featureId = ResourceLocation.fromNamespaceAndPath("astratech", featurePath);
        return Optional.of(new GeologyOreSourceBatch.WorldgenSource(featureId, featureId,
                ResourceLocation.fromNamespaceAndPath("astratech", biomeTag),
                ResourceLocation.fromNamespaceAndPath("astratech", hostTag),
                ResourceLocation.fromNamespaceAndPath("astratech", contactTag), minY, maxY, rarity));
    }

    private static long microgramsForKilograms(long kilograms) {
        return Math.multiplyExact(kilograms, MICROGRAMS_PER_KILOGRAM);
    }

    private static long gradeMass(long totalMicrograms, int gradeBasisPoints) {
        long numerator = Math.multiplyExact(totalMicrograms, gradeBasisPoints);
        if (numerator % 10_000L != 0) {
            throw new IllegalArgumentException("Ore mass does not represent the declared grade exactly");
        }
        return numerator / 10_000L;
    }
}
