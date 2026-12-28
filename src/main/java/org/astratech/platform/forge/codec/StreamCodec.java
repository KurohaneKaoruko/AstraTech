package org.astratech.platform.forge.codec;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.network.FriendlyByteBuf;

/** Small FriendlyByteBuf codec contract used by shared packet payloads on Forge 1.20.1. */
public interface StreamCodec<B extends FriendlyByteBuf, T> {
    T decode(B buffer);

    void encode(B buffer, T value);

    default <R> StreamCodec<B, R> map(Function<? super T, ? extends R> decode,
                                      Function<? super R, ? extends T> encode) {
        Objects.requireNonNull(decode, "decode");
        Objects.requireNonNull(encode, "encode");
        return of((buffer, value) -> this.encode(buffer, encode.apply(value)),
                buffer -> decode.apply(this.decode(buffer)));
    }

    static <B extends FriendlyByteBuf, T> StreamCodec<B, T> of(
            BiConsumer<B, T> encoder, Function<B, T> decoder) {
        return new StreamCodec<>() {
            @Override
            public T decode(B buffer) {
                return decoder.apply(buffer);
            }

            @Override
            public void encode(B buffer, T value) {
                encoder.accept(buffer, value);
            }
        };
    }
}
