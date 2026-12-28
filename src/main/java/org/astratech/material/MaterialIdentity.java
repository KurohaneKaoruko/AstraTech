package org.astratech.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Objects;
import net.minecraft.network.FriendlyByteBuf;
import org.astratech.platform.forge.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/** Stable material identity and grade. It does not carry a quantity or an elemental composition. */
public record MaterialIdentity(ResourceLocation materialId, MaterialKind kind, String grade) {
    public static final int MAX_GRADE_LENGTH = 32;

    public static final Codec<MaterialIdentity> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("material_id").forGetter(MaterialIdentity::materialId),
            MaterialKind.CODEC.fieldOf("kind").forGetter(MaterialIdentity::kind),
            Codec.STRING.fieldOf("grade").forGetter(MaterialIdentity::grade)
    ).apply(instance, MaterialIdentity::new));

    public static final StreamCodec<FriendlyByteBuf, MaterialIdentity> STREAM_CODEC = StreamCodec.of(
            (buffer, identity) -> {
                buffer.writeResourceLocation(identity.materialId());
                buffer.writeEnum(identity.kind());
                buffer.writeUtf(identity.grade(), MAX_GRADE_LENGTH);
            },
            buffer -> new MaterialIdentity(buffer.readResourceLocation(), buffer.readEnum(MaterialKind.class),
                    buffer.readUtf(MAX_GRADE_LENGTH)));

    public MaterialIdentity {
        Objects.requireNonNull(materialId, "materialId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(grade, "grade");
        if (grade.isEmpty() || grade.length() > MAX_GRADE_LENGTH || !grade.matches("[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("Invalid material grade: " + grade);
        }
    }

    /** A compact, unambiguous key for codecs that store identities in a map. */
    public String key() {
        return kind.name().toLowerCase(java.util.Locale.ROOT) + "|" + materialId + "#" + grade;
    }

    public static DataResult<MaterialIdentity> parseKey(String key) {
        int kindSeparator = key == null ? -1 : key.indexOf('|');
        int separator = key == null ? -1 : key.lastIndexOf('#');
        if (kindSeparator <= 0 || separator <= kindSeparator + 1 || separator == key.length() - 1) {
            return DataResult.error(() -> "Expected material identity key <kind>|<namespace:path>#<grade>: " + key);
        }
        try {
            MaterialKind kind = MaterialKind.valueOf(key.substring(0, kindSeparator).toUpperCase(java.util.Locale.ROOT));
            return DataResult.success(new MaterialIdentity(ResourceLocation.parse(key.substring(kindSeparator + 1, separator)),
                    kind, key.substring(separator + 1)));
        } catch (IllegalArgumentException exception) {
            return DataResult.error(() -> "Invalid material identity key " + key + ": " + exception.getMessage());
        }
    }
}
