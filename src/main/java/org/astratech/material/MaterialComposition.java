package org.astratech.material;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import io.netty.handler.codec.DecoderException;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.minecraft.network.FriendlyByteBuf;
import org.astratech.platform.forge.codec.StreamCodec;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;

/** Exact elemental contents in integer micrograms; independent of item and component registries. */
public record MaterialComposition(Map<String, Long> elements) {
    public static final int MAX_ELEMENTS = ElementCatalog.ELEMENT_COUNT;
    private static final int MAX_ELEMENT_ID_LENGTH = 16;
    private static final Set<String> ELEMENT_IDS = ElementCatalog.all().stream()
            .map(Element::materialId).collect(Collectors.toUnmodifiableSet());

    public static final MaterialComposition ZERO = new MaterialComposition(Map.of());

    // Codec.LONG accepts Number.longValue(), which can truncate fractions or wrap oversized JSON numbers.
    // Read the exact decimal representation instead, so malformed data cannot manufacture a valid mass.
    private static final Codec<Long> MICROGRAMS_CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<Long, T>> decode(DynamicOps<T> ops, T input) {
            return ops.getNumberValue(input).flatMap(MaterialComposition::decodeMicrograms)
                    .map(value -> Pair.of(value, ops.empty()));
        }

        @Override
        public <T> DataResult<T> encode(Long input, DynamicOps<T> ops, T prefix) {
            if (input == null || input <= 0) {
                return DataResult.error(() -> "Element mass must be a positive integer number of micrograms");
            }
            return ops.mergeToPrimitive(prefix, ops.createLong(input));
        }
    };

    /** A direct element-ID to microgram map, e.g. {"copper":900000000}. Empty is a ledger accumulator. */
    public static final Codec<MaterialComposition> CODEC = Codec.unboundedMap(Codec.STRING, MICROGRAMS_CODEC)
            .flatXmap(MaterialComposition::decodeElements, composition -> DataResult.success(composition.elements()));

    /** Bounded before allocating/reading entries; no registry IDs or registry initialization required. */
    public static final StreamCodec<FriendlyByteBuf, MaterialComposition> STREAM_CODEC =
            StreamCodec.of(MaterialComposition::writeNetwork, MaterialComposition::readNetwork);

    public MaterialComposition {
        if (elements == null || elements.size() > MAX_ELEMENTS) {
            throw new IllegalArgumentException("A composition must contain at most 118 elements");
        }
        TreeMap<String, Long> sorted = new TreeMap<>();
        long total = 0;
        for (Map.Entry<String, Long> entry : elements.entrySet()) {
            String id = entry.getKey();
            Long mass = entry.getValue();
            if (id == null || !ELEMENT_IDS.contains(id)) {
                throw new IllegalArgumentException("Unknown elemental material ID: " + id);
            }
            if (mass == null || mass <= 0) {
                throw new IllegalArgumentException("Element mass must be positive: " + id + "=" + mass);
            }
            total = Math.addExact(total, mass);
            sorted.put(id, mass);
        }
        elements = Collections.unmodifiableMap(sorted);
    }

    public long totalMicrograms() {
        long total = 0;
        for (long mass : elements.values()) {
            total = Math.addExact(total, mass);
        }
        return total;
    }

    public MaterialComposition plus(MaterialComposition other) {
        TreeMap<String, Long> sum = new TreeMap<>(elements);
        other.elements.forEach((id, mass) -> sum.merge(id, mass, Math::addExact));
        return new MaterialComposition(sum);
    }

    public MaterialComposition times(long multiplier) {
        if (multiplier < 0) {
            throw new IllegalArgumentException("A mass multiplier cannot be negative: " + multiplier);
        }
        if (multiplier == 0 || elements.isEmpty()) {
            return ZERO;
        }
        TreeMap<String, Long> product = new TreeMap<>();
        elements.forEach((id, mass) -> product.put(id, Math.multiplyExact(mass, multiplier)));
        return new MaterialComposition(product);
    }

    /** Subtraction for durable ledgers; an absent or insufficient element is an error. */
    public MaterialComposition minus(MaterialComposition other) {
        TreeMap<String, Long> difference = new TreeMap<>(elements);
        other.elements.forEach((id, mass) -> {
            long remaining = Math.subtractExact(difference.getOrDefault(id, 0L), mass);
            if (remaining < 0) {
                throw new IllegalArgumentException("Insufficient " + id + " in mass ledger");
            }
            if (remaining == 0) {
                difference.remove(id);
            } else {
                difference.put(id, remaining);
            }
        });
        return new MaterialComposition(difference);
    }

    private static DataResult<Long> decodeMicrograms(Number number) {
        try {
            long value = new BigDecimal(number.toString()).longValueExact();
            return value > 0 ? DataResult.success(value)
                    : DataResult.error(() -> "Element mass must be positive: " + number);
        } catch (NumberFormatException | ArithmeticException exception) {
            return DataResult.error(() -> "Element mass is not an exact positive long: " + number);
        }
    }

    private static DataResult<MaterialComposition> decodeElements(Map<String, Long> elements) {
        try {
            return DataResult.success(new MaterialComposition(elements));
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return DataResult.error(() -> "Invalid material composition: " + exception.getMessage());
        }
    }

    private static MaterialComposition readNetwork(FriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        if (size < 0 || size > MAX_ELEMENTS) {
            throw new DecoderException("Element count outside 0..118: " + size);
        }
        TreeMap<String, Long> elements = new TreeMap<>();
        for (int index = 0; index < size; index++) {
            String id = buffer.readUtf(MAX_ELEMENT_ID_LENGTH);
            long mass = buffer.readVarLong();
            if (!ELEMENT_IDS.contains(id) || mass <= 0 || elements.putIfAbsent(id, mass) != null) {
                throw new DecoderException("Invalid, duplicate or nonpositive element entry: " + id);
            }
        }
        try {
            return new MaterialComposition(elements);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            throw new DecoderException("Invalid material composition", exception);
        }
    }

    private static void writeNetwork(FriendlyByteBuf buffer, MaterialComposition composition) {
        buffer.writeVarInt(composition.elements.size());
        composition.elements.forEach((id, mass) -> {
            buffer.writeUtf(id, MAX_ELEMENT_ID_LENGTH);
            buffer.writeVarLong(mass);
        });
    }
}
