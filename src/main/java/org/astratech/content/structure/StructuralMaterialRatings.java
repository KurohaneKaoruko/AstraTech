package org.astratech.content.structure;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Explicit ratings for registered building-block keys.
 *
 * <p>This is a capability lookup, not a block register. Content registration code should register
 * each exact block key after declaring its block. No block name, namespace convention, or tag is
 * inspected; an absent key is unknown and returns {@link Optional#empty()}.</p>
 */
public final class StructuralMaterialRatings {
    private static final Map<ResourceLocation, StructuralMaterialTier> RATINGS = new ConcurrentHashMap<>();

    private StructuralMaterialRatings() {
    }

    /**
     * Associates an exact block registry key with a tier.
     *
     * <p>Repeated registration of the same key and tier is harmless. Reassigning a key to a
     * different tier is rejected to keep structure checks deterministic.</p>
     */
    public static void register(ResourceLocation blockRegistryKey, StructuralMaterialTier tier) {
        if (blockRegistryKey == null || tier == null) {
            throw new NullPointerException("blockRegistryKey and tier are required");
        }
        StructuralMaterialTier previous = RATINGS.putIfAbsent(blockRegistryKey, tier);
        if (previous != null && previous != tier) {
            throw new IllegalStateException("Structural rating already registered for " + blockRegistryKey);
        }
    }

    /** Registers an exact textual registry key such as {@code astratech:stone_structure}. */
    public static void register(String blockRegistryKey, StructuralMaterialTier tier) {
        register(parseKey(blockRegistryKey), tier);
    }

    /** Returns the explicit tier for a registry key, or empty when that key has no rating. */
    public static Optional<StructuralMaterialTier> find(ResourceLocation blockRegistryKey) {
        return blockRegistryKey == null
                ? Optional.empty()
                : Optional.ofNullable(RATINGS.get(blockRegistryKey));
    }

    /** Returns the explicit tier for a textual registry key, or empty for invalid/unknown keys. */
    public static Optional<StructuralMaterialTier> find(String blockRegistryKey) {
        if (blockRegistryKey == null) {
            return Optional.empty();
        }
        try {
            return find(ResourceLocation.parse(blockRegistryKey));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /**
     * Returns the explicit tier for a block state, or empty when the block is unregistered or
     * the state belongs to a block absent from the built-in block registry.
     */
    public static Optional<StructuralMaterialTier> find(BlockState state) {
        if (state == null) {
            return Optional.empty();
        }
        return BuiltInRegistries.BLOCK.getResourceKey(state.getBlock())
                .flatMap(key -> find(key.location()));
    }

    /** Checks a registry key's tier against the supplied inclusive game conditions. */
    public static boolean supports(ResourceLocation blockRegistryKey,
                                   double temperatureCelsius, double pressureKPa) {
        return find(blockRegistryKey).map(tier -> tier.supports(temperatureCelsius, pressureKPa)).orElse(false);
    }

    /** Checks a textual registry key's tier against the supplied inclusive game conditions. */
    public static boolean supports(String blockRegistryKey, double temperatureCelsius, double pressureKPa) {
        return find(blockRegistryKey).map(tier -> tier.supports(temperatureCelsius, pressureKPa)).orElse(false);
    }

    /** Checks a block state's explicit tier against the supplied inclusive game conditions. */
    public static boolean supports(BlockState state, double temperatureCelsius, double pressureKPa) {
        return find(state).map(tier -> tier.supports(temperatureCelsius, pressureKPa)).orElse(false);
    }

    private static ResourceLocation parseKey(String blockRegistryKey) {
        if (blockRegistryKey == null) {
            throw new NullPointerException("blockRegistryKey is required");
        }
        return ResourceLocation.parse(blockRegistryKey);
    }
}
