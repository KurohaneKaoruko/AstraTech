package org.astratech.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Objects;
import net.minecraft.network.FriendlyByteBuf;
import org.astratech.platform.forge.codec.StreamCodec;

/** Stack component retaining canonical identity and the exact composition of this material lot. */
public record StandardMatterComponent(MaterialLot lot) {
    public static final Codec<StandardMatterComponent> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            MaterialLot.CODEC.fieldOf("lot").forGetter(StandardMatterComponent::lot)
    ).apply(instance, StandardMatterComponent::new));
    public static final StreamCodec<FriendlyByteBuf, StandardMatterComponent> STREAM_CODEC =
            MaterialLot.STREAM_CODEC.map(StandardMatterComponent::new, StandardMatterComponent::lot);

    public StandardMatterComponent {
        Objects.requireNonNull(lot, "lot");
    }

    public MaterialIdentity identity() {
        return lot.identity();
    }
}
