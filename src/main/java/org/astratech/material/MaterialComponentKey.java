package org.astratech.material;

import com.mojang.serialization.Codec;
import java.util.Objects;

/** A namespaced, persistent material value stored in a Forge 1.20.1 stack tag. */
public final class MaterialComponentKey<T> {
    private final String name;
    private final Codec<T> codec;

    MaterialComponentKey(String name, Codec<T> codec) {
        this.name = Objects.requireNonNull(name, "name");
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    public MaterialComponentKey<T> get() {
        return this;
    }

    public String name() {
        return name;
    }

    Codec<T> codec() {
        return codec;
    }
}
