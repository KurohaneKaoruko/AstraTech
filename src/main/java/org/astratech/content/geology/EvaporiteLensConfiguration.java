package org.astratech.content.geology;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Objects;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

/** Bounded game-scale geometry for a buried package of separate evaporite lenses. */
public record EvaporiteLensConfiguration(BlockState oreState, ResourceLocation hostTag,
                                         ResourceLocation contactTag, int radiusX, int radiusZ,
                                         int layers, int thickness, int layerGap, int drift,
                                         int cover) implements FeatureConfiguration {
    public static final Codec<EvaporiteLensConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockState.CODEC.fieldOf("ore_state").forGetter(EvaporiteLensConfiguration::oreState),
            ResourceLocation.CODEC.fieldOf("host_tag").forGetter(EvaporiteLensConfiguration::hostTag),
            ResourceLocation.CODEC.fieldOf("contact_tag").forGetter(EvaporiteLensConfiguration::contactTag),
            Codec.intRange(2, 6).fieldOf("radius_x").forGetter(EvaporiteLensConfiguration::radiusX),
            Codec.intRange(2, 6).fieldOf("radius_z").forGetter(EvaporiteLensConfiguration::radiusZ),
            Codec.intRange(2, 4).fieldOf("layers").forGetter(EvaporiteLensConfiguration::layers),
            Codec.intRange(1, 2).fieldOf("thickness").forGetter(EvaporiteLensConfiguration::thickness),
            Codec.intRange(1, 3).fieldOf("layer_gap").forGetter(EvaporiteLensConfiguration::layerGap),
            Codec.intRange(0, 1).fieldOf("drift").forGetter(EvaporiteLensConfiguration::drift),
            Codec.intRange(1, 3).fieldOf("cover").forGetter(EvaporiteLensConfiguration::cover)
    ).apply(instance, EvaporiteLensConfiguration::new));

    public EvaporiteLensConfiguration {
        Objects.requireNonNull(oreState, "oreState");
        Objects.requireNonNull(hostTag, "hostTag");
        Objects.requireNonNull(contactTag, "contactTag");
        requireRange(radiusX, 2, 6, "radius_x");
        requireRange(radiusZ, 2, 6, "radius_z");
        requireRange(layers, 2, 4, "layers");
        requireRange(thickness, 1, 2, "thickness");
        requireRange(layerGap, 1, 3, "layer_gap");
        requireRange(drift, 0, 1, "drift");
        requireRange(cover, 1, 3, "cover");
        if (oreState.isAir() || !oreState.canOcclude() || !oreState.getFluidState().isEmpty()
                || oreState.hasBlockEntity() || oreState.is(Blocks.BEDROCK)) {
            throw new IllegalArgumentException("An evaporite lens must place a solid, non-block-entity ore state");
        }
    }

    /** Extra drift allowance leaves layerGap complete host horizons between the global ore bands. */
    public int layerSpacing() {
        return thickness + layerGap + 2 * drift;
    }

    public int minimumYOffset() {
        return -drift - cover;
    }

    public int maximumYOffset() {
        return (layers - 1) * layerSpacing() + thickness - 1 + drift + cover;
    }

    public TagKey<Block> hostTagKey() {
        return TagKey.create(Registries.BLOCK, hostTag);
    }

    public TagKey<Block> contactTagKey() {
        return TagKey.create(Registries.BLOCK, contactTag);
    }

    private static void requireRange(int value, int minimum, int maximum, String name) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException("Out-of-range evaporite " + name + ": " + value);
        }
    }
}
