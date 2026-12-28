package org.astratech.material;

import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/** Basic vanilla feedstocks only; manufactured goods are outside this adapter. */
public final class VanillaMaterialAdapters {
    private static final long QUARTZ_ITEM_MICROGRAMS = 662_500_000_000L;
    private static final long OAK_HALF_PLANK_MICROGRAMS = 87_500_000_000L;
    private static final long CLAY_BALL_MICROGRAMS = 444_000_000_000L;
    private static final long CLAY_BLOCK_MICROGRAMS = 4 * CLAY_BALL_MICROGRAMS;
    private static final long SUCROSE_FORMULA_UNIT_MICROGRAMS = 342_000_000L;
    private static final long SILICA_SAND_SILICON_MICROGRAMS = 756_000_000_000L;
    private static final long SILICA_SAND_OXYGEN_MICROGRAMS = 864_000_000_000L;

    /**
     * Item mass is a gameplay calibration. A four-item quartz block and amethyst block use the project's
     * 2650 kg/m3 crystal-density reference; the oak block calibration is 625 kg dry wood plus 75 kg water;
     * sucrose uses C12H22O11; diamond uses one carbon mole; ice assumes a 1 m3 block at 917 kg/m3. Clay-derived
     * goods reuse the existing dry Al2Si2O7 gameplay approximation. Glass is explicitly only a gameplay
     * silica-glass approximation copied from the project's sand ledger, not a general glass composition.
     * Only explicitly calibrated vanilla materials participate in the mass ledger.
     */
    private static final List<Profile> PROFILES = buildProfiles();

    private VanillaMaterialAdapters() {
    }

    private static List<Profile> buildProfiles() {
        return List.of(
            profile("minecraft:quartz", quartzItems(1), QUARTZ_ITEM_MICROGRAMS,
                    "One quarter of the 2650 kg quartz-block calibration"),
            profile("minecraft:quartz_block", quartzItems(4), 4 * QUARTZ_ITEM_MICROGRAMS,
                    "Four quartz items per storage block"),
            profile("minecraft:amethyst_shard", quartzItems(1), QUARTZ_ITEM_MICROGRAMS,
                    "Crystalline SiO2 host proxy; trace constituents omitted"),
            profile("minecraft:amethyst_block", quartzItems(4), 4 * QUARTZ_ITEM_MICROGRAMS,
                    "Four modeled amethyst shards per block"),
            profile("minecraft:sugar", new MaterialComposition(Map.of(
                    "carbon", 144_000_000L, "hydrogen", 22_000_000L, "oxygen", 176_000_000L)),
                    SUCROSE_FORMULA_UNIT_MICROGRAMS,
                    "C12H22O11 formula-mole gameplay basis; item size is not physically measured"),
            profile("minecraft:diamond", new MaterialComposition(Map.of("carbon", 12_000_000L)),
                    12_000_000L, "One carbon mole gameplay basis; trace impurities omitted"),
            profile("minecraft:ice", new MaterialComposition(Map.of(
                    "hydrogen", 101_888_888_889L, "oxygen", 815_111_111_111L)), 917_000_000_000L,
                    "One cubic metre at rounded 917 kg/m3; the integer microgram split closes exactly"),
            profile("minecraft:brick", clayUnits(1), CLAY_BALL_MICROGRAMS,
                    "One clay ball fired to one brick; dry Al2Si2O7 gameplay proxy"),
            profile("minecraft:bricks", clayUnits(4), CLAY_BLOCK_MICROGRAMS,
                    "Four brick items; building feedstock"),
            profile("minecraft:terracotta", clayUnits(4), CLAY_BLOCK_MICROGRAMS,
                    "Dry clay block body retained through firing"),
            profile("minecraft:oak_log", oakHalfPlankUnits(8), 8 * OAK_HALF_PLANK_MICROGRAMS,
                    "625 kg dry wood plus 75 kg water per log"),
            profile("minecraft:stripped_oak_log", oakHalfPlankUnits(8), 8 * OAK_HALF_PLANK_MICROGRAMS,
                    "Bark loss omitted from the timber body model"),
            profile("minecraft:oak_planks", oakHalfPlankUnits(2), 2 * OAK_HALF_PLANK_MICROGRAMS,
                    "Four planks per log"),
            profile("minecraft:glass", silicaSand(1), 1_620_000_000_000L,
                    "One sand smelts to one glass; gameplay silica-glass proxy"),
            profile("minecraft:sandstone", silicaSand(4), 6_480_000_000_000L,
                    "Four sand units; natural cementing phases omitted"),
            profile("minecraft:red_sandstone", silicaSand(4), 6_480_000_000_000L,
                    "Four red sand units; inherited SiO2 sand proxy"));
    }

    /** Called by MaterialProfiles' core static bootstrap before any mod constructor or deferred registration. */
    static void registerCoreDefaults() {
        for (Profile profile : PROFILES) {
            MaterialProfiles.registerItem(profile.itemId().toString(), profile.composition());
        }
    }

    /** The explicit adapter manifest used by completeness and conservation tests. */
    public static List<Profile> profiles() {
        return PROFILES;
    }

    private static MaterialComposition quartzItems(long count) {
        return new MaterialComposition(Map.of(
                "silicon", Math.multiplyExact(309_166_666_667L, count),
                "oxygen", Math.multiplyExact(353_333_333_333L, count)));
    }

    private static MaterialComposition silicaSand(long units) {
        return silicaSandFraction(units, 1);
    }

    private static MaterialComposition silicaSandFraction(long numerator, long denominator) {
        long siliconNumerator = Math.multiplyExact(SILICA_SAND_SILICON_MICROGRAMS, numerator);
        long oxygenNumerator = Math.multiplyExact(SILICA_SAND_OXYGEN_MICROGRAMS, numerator);
        if (denominator <= 0 || siliconNumerator % denominator != 0 || oxygenNumerator % denominator != 0) {
            throw new IllegalArgumentException("Silica-glass gameplay ledger must divide exactly in micrograms");
        }
        return new MaterialComposition(Map.of(
                "silicon", siliconNumerator / denominator,
                "oxygen", oxygenNumerator / denominator));
    }

    private static MaterialComposition clayUnits(long units) {
        return new MaterialComposition(Map.of(
                "aluminium", Math.multiplyExact(108_000_000_000L, units),
                "silicon", Math.multiplyExact(112_000_000_000L, units),
                "oxygen", Math.multiplyExact(224_000_000_000L, units)));
    }

    private static MaterialComposition oakHalfPlankUnits(long units) {
        return new MaterialComposition(Map.of(
                "carbon", Math.multiplyExact(39_062_500_000L, units),
                "hydrogen", Math.multiplyExact(5_729_166_667L, units),
                "oxygen", Math.multiplyExact(42_708_333_333L, units)));
    }

    private static Profile profile(String itemId, MaterialComposition composition, long massMicrograms, String basis) {
        if (composition.totalMicrograms() != massMicrograms || basis.isBlank()) {
            throw new IllegalArgumentException("Invalid vanilla item material profile: " + itemId);
        }
        return new Profile(ResourceLocation.parse(itemId), composition, massMicrograms, basis);
    }

    public record Profile(ResourceLocation itemId, MaterialComposition composition,
                          long massMicrograms, String basis) {
        public Profile {
            if (itemId == null || composition == null || massMicrograms <= 0 || basis == null || basis.isBlank()) {
                throw new IllegalArgumentException("Invalid vanilla item material profile");
            }
            if (!itemId.getNamespace().equals("minecraft") || composition.totalMicrograms() != massMicrograms) {
                throw new IllegalArgumentException("Vanilla item profile must be namespaced and mass-closed: " + itemId);
            }
        }
    }
}
