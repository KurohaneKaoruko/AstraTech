package org.astratech.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

/** Chemical/material category; identity kind is independent from its elemental mass vector. */
public enum MaterialKind {
    ELEMENT,
    COMPOUND,
    MIXTURE;

    public static final Codec<MaterialKind> CODEC = Codec.STRING.comapFlatMap(value -> {
        try {
            return DataResult.success(valueOf(value.toUpperCase(java.util.Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            return DataResult.error(() -> "Unknown material kind: " + value);
        }
    }, kind -> kind.name().toLowerCase(java.util.Locale.ROOT));
}
