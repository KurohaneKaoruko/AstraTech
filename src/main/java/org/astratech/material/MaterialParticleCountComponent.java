package org.astratech.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.netty.handler.codec.DecoderException;
import java.math.BigInteger;
import java.util.Objects;
import net.minecraft.network.FriendlyByteBuf;
import org.astratech.platform.forge.codec.StreamCodec;

/** Integer particle count represented by one standard gram or kilogram item. */
public record MaterialParticleCountComponent(ParticleCount particleCount) {
    private static final int MAX_DECIMAL_LENGTH = 39;

    private static final Codec<ParticleCount> PARTICLE_COUNT_CODEC = Codec.STRING.comapFlatMap(
            MaterialParticleCountComponent::decodeParticleCount,
            count -> count.toBigInteger().toString());

    public static final Codec<MaterialParticleCountComponent> CODEC = PARTICLE_COUNT_CODEC.xmap(
            MaterialParticleCountComponent::new, MaterialParticleCountComponent::particleCount);

    public static final StreamCodec<FriendlyByteBuf, MaterialParticleCountComponent> STREAM_CODEC = StreamCodec.of(
            (buffer, component) -> buffer.writeUtf(component.particleCount().toBigInteger().toString(), MAX_DECIMAL_LENGTH),
            buffer -> {
                try {
                    return new MaterialParticleCountComponent(parseParticleCount(buffer.readUtf(MAX_DECIMAL_LENGTH)));
                } catch (IllegalArgumentException exception) {
                    throw new DecoderException("Invalid standard material particle count", exception);
                }
            });

    public MaterialParticleCountComponent {
        Objects.requireNonNull(particleCount, "particleCount");
        if (particleCount.isZero()
                || particleCount.toBigInteger().bitLength() > MaterialDefinitions.MAX_STANDARD_PARTICLE_COUNT_BITS) {
            throw new IllegalArgumentException("Standard material particle count is outside its supported bound");
        }
    }

    private static DataResult<ParticleCount> decodeParticleCount(String encoded) {
        try {
            return DataResult.success(parseParticleCount(encoded));
        } catch (IllegalArgumentException exception) {
            return DataResult.error(() -> "Invalid standard material particle count: " + exception.getMessage());
        }
    }

    private static ParticleCount parseParticleCount(String encoded) {
        if (encoded == null || encoded.isEmpty() || encoded.length() > MAX_DECIMAL_LENGTH
                || encoded.charAt(0) == '0') {
            throw new IllegalArgumentException("Expected a bounded positive canonical integer");
        }
        for (int index = 0; index < encoded.length(); index++) {
            if (encoded.charAt(index) < '0' || encoded.charAt(index) > '9') {
                throw new IllegalArgumentException("Expected decimal digits only");
            }
        }
        BigInteger value = new BigInteger(encoded);
        if (value.bitLength() > MaterialDefinitions.MAX_STANDARD_PARTICLE_COUNT_BITS) {
            throw new IllegalArgumentException("Particle count exceeds the supported bound");
        }
        return ParticleCount.ofParticles(value);
    }
}
