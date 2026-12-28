package org.astratech.material;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/** A common wood proxy keeps recipes using interchangeable overworld planks on the same elemental basis. */
public final class VanillaTimberAdapters {
    private static final long HALF_PLANK_MICROGRAMS = 87_500_000_000L;
    private static final String BASIS = "Common overworld timber gameplay proxy: 625 kg dry wood plus 75 kg water "
            + "per log, inherited from oak; species densities, bark and hardware are not modeled. ";
    private static final List<VanillaMaterialAdapters.Profile> PROFILES = buildProfiles();

    private VanillaTimberAdapters() {
    }

    public static List<VanillaMaterialAdapters.Profile> profiles() {
        return PROFILES;
    }

    /** Adds item-only timber estimates without granting refining permission. */
    public static void registerCoreDefaults() {
        for (VanillaMaterialAdapters.Profile profile : PROFILES) {
            MaterialProfiles.registerItem(profile.itemId().toString(), profile.composition());
        }
    }

    private static List<VanillaMaterialAdapters.Profile> buildProfiles() {
        List<VanillaMaterialAdapters.Profile> profiles = new ArrayList<>();
        for (String species : List.of("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry")) {
            // Oak log/plank feedstocks remain in the core manifest.
            if (!species.equals("oak")) {
                add(profiles, species + "_log", 8, "One log crafts four planks.");
                add(profiles, "stripped_" + species + "_log", 8, "Stripping preserves the modeled wood body.");
                add(profiles, species + "_planks", 2, "One quarter of a log ledger per plank.");
            }
        }
        add(profiles, "stick", 1, "Two planks craft four sticks; the bamboo route is outside this proxy.");
        return List.copyOf(profiles);
    }

    private static void add(List<VanillaMaterialAdapters.Profile> profiles, String path, long halfPlanks, String route) {
        MaterialComposition composition = new MaterialComposition(Map.of(
                "carbon", Math.multiplyExact(39_062_500_000L, halfPlanks),
                "hydrogen", Math.multiplyExact(5_729_166_667L, halfPlanks),
                "oxygen", Math.multiplyExact(42_708_333_333L, halfPlanks)));
        profiles.add(new VanillaMaterialAdapters.Profile(ResourceLocation.withDefaultNamespace(path), composition,
                Math.multiplyExact(HALF_PLANK_MICROGRAMS, halfPlanks), BASIS + route));
    }
}
