package org.astratech.content.geology;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Objects;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;

/** Data-driven constraints for a narrow mineralized vein along a real host/contact boundary. */
public record ContactVeinConfiguration(BlockState oreState, ResourceLocation hostTag,
                                       ResourceLocation contactTag, int searchRadius,
                                       int minYOffset, int maxYOffset, int length,
                                       int thickness, int drift) implements FeatureConfiguration {
    public static final Codec<ContactVeinConfiguration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockState.CODEC.fieldOf("ore_state").forGetter(ContactVeinConfiguration::oreState),
            ResourceLocation.CODEC.fieldOf("host_tag").forGetter(ContactVeinConfiguration::hostTag),
            ResourceLocation.CODEC.fieldOf("contact_tag").forGetter(ContactVeinConfiguration::contactTag),
            Codec.intRange(1, 8).fieldOf("search_radius").forGetter(ContactVeinConfiguration::searchRadius),
            Codec.intRange(-64, 64).fieldOf("min_y_offset").forGetter(ContactVeinConfiguration::minYOffset),
            Codec.intRange(-64, 64).fieldOf("max_y_offset").forGetter(ContactVeinConfiguration::maxYOffset),
            Codec.intRange(4, 48).fieldOf("length").forGetter(ContactVeinConfiguration::length),
            Codec.intRange(0, 2).fieldOf("thickness").forGetter(ContactVeinConfiguration::thickness),
            Codec.intRange(0, 2).fieldOf("drift").forGetter(ContactVeinConfiguration::drift)
    ).apply(instance, ContactVeinConfiguration::new));

    public ContactVeinConfiguration {
        Objects.requireNonNull(oreState, "oreState");
        Objects.requireNonNull(hostTag, "hostTag");
        Objects.requireNonNull(contactTag, "contactTag");
        if (minYOffset > maxYOffset || maxYOffset - minYOffset > 64) {
            throw new IllegalArgumentException("Invalid contact-vein vertical search interval");
        }
        if (oreState.isAir()) {
            throw new IllegalArgumentException("A contact vein must place a non-air ore state");
        }
    }

    public TagKey<Block> hostTagKey() {
        return TagKey.create(Registries.BLOCK, hostTag);
    }

    public TagKey<Block> contactTagKey() {
        return TagKey.create(Registries.BLOCK, contactTag);
    }
}
