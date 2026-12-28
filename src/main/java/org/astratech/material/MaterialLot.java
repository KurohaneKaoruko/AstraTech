package org.astratech.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.network.FriendlyByteBuf;
import org.astratech.platform.forge.codec.StreamCodec;

/** A material identity with optional, exact per-batch constituents for compound or mixed lots. */
public record MaterialLot(MaterialIdentity identity, MaterialLedger constituents) {
    public static final Codec<MaterialLot> CODEC = org.astratech.platform.forge.codec.Codecs.lazy(() -> RecordCodecBuilder.create(instance -> instance.group(
            MaterialIdentity.CODEC.fieldOf("identity").forGetter(MaterialLot::identity),
            MaterialLedger.CODEC.optionalFieldOf("constituents", MaterialLedger.EMPTY).forGetter(MaterialLot::constituents)
    ).apply(instance, MaterialLot::new)));
    public static final StreamCodec<FriendlyByteBuf, MaterialLot> STREAM_CODEC = StreamCodec.of(
            (buffer, lot) -> {
                MaterialIdentity.STREAM_CODEC.encode(buffer, lot.identity());
                MaterialLedger.STREAM_CODEC.encode(buffer, lot.constituents());
            },
            buffer -> new MaterialLot(MaterialIdentity.STREAM_CODEC.decode(buffer), MaterialLedger.STREAM_CODEC.decode(buffer)));

    public MaterialLot {
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(constituents, "constituents");
        if (!MaterialDefinitions.contains(identity)) {
            throw new IllegalArgumentException("Unknown material identity: " + identity.key());
        }
        if (identity.kind() == MaterialKind.MIXTURE && constituents.amountsMicrograms().isEmpty()) {
            throw new IllegalArgumentException("A mixture lot must carry its exact constituent ledger: " + identity.key());
        }
        if (!MaterialDefinitions.validConstituents(identity, constituents)) {
            throw new IllegalArgumentException("Lot constituents do not match the registered identity/formula: " + identity.key());
        }
    }

    public static MaterialLot fixed(MaterialIdentity identity) {
        return new MaterialLot(identity, MaterialLedger.EMPTY);
    }

    public static MaterialLot mixture(MaterialIdentity identity, MaterialLedger constituents) {
        return new MaterialLot(identity, constituents);
    }

    public long basisMicrograms() {
        return MaterialDefinitions.basisMicrograms(this);
    }

    /** Exact, stable key used for deterministic ledger ordering and diagnostics. */
    public String stableKey() {
        StringBuilder key = new StringBuilder(identity.key()).append('{');
        TreeMap<String, Long> sorted = new TreeMap<>();
        constituents.amountsMicrograms().forEach((lot, amount) -> sorted.put(lot.stableKey(), amount));
        sorted.forEach((child, amount) -> key.append(child).append('=').append(amount).append(';'));
        return key.append('}').toString();
    }

    public MaterialLot scaleTo(long targetBasisMicrograms) {
        if (targetBasisMicrograms <= 0) {
            throw new IllegalArgumentException("Lot basis must be positive");
        }
        if (constituents.amountsMicrograms().isEmpty()) {
            if (!MaterialDefinitions.validAmount(this, targetBasisMicrograms)) {
                throw new IllegalArgumentException("Fixed material amount is not representable: " + identity.key());
            }
            return this;
        }
        long basis = constituents.totalMicrograms();
        if (targetBasisMicrograms % basis == 0) {
            return new MaterialLot(identity, constituents.times(targetBasisMicrograms / basis));
        }
        if (basis % targetBasisMicrograms == 0) {
            return new MaterialLot(identity, constituents.divideExact(basis / targetBasisMicrograms));
        }
        throw new IllegalArgumentException("Cannot scale lot exactly from " + basis + " to " + targetBasisMicrograms);
    }
}
