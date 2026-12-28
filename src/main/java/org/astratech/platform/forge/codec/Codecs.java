package org.astratech.platform.forge.codec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.Encoder;
import com.mojang.datafixers.util.Pair;
import java.util.Objects;
import java.util.function.Supplier;

/** Lazy Codec bridge for mutually recursive records on DFU 6.0.8. */
public final class Codecs {
    private Codecs() {
    }

    public static <T> Codec<T> lazy(Supplier<? extends Codec<T>> supplier) {
        Objects.requireNonNull(supplier, "supplier");
        Encoder<T> encoder = new Encoder<>() {
            @Override
            public <U> DataResult<U> encode(T value, DynamicOps<U> ops, U prefix) {
                return supplier.get().encode(value, ops, prefix);
            }
        };
        Decoder<T> decoder = new Decoder<>() {
            @Override
            public <U> DataResult<Pair<T, U>> decode(DynamicOps<U> ops, U input) {
                return supplier.get().decode(ops, input);
            }
        };
        return Codec.of(encoder, decoder, "lazy codec");
    }
}
