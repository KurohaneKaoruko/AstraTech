package org.astratech.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.handler.codec.DecoderException;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.network.FriendlyByteBuf;
import org.astratech.platform.forge.codec.StreamCodec;

/** Exact material identity and lot quantities in micrograms. Element vectors are derived only when requested. */
public record MaterialLedger(Map<MaterialLot, Long> amountsMicrograms) {
    public static final Codec<MaterialLedger> CODEC = org.astratech.platform.forge.codec.Codecs.lazy(() -> {
        Codec<Entry> entryCodec = RecordCodecBuilder.<Entry>create(instance -> instance.group(
                MaterialLot.CODEC.fieldOf("lot").forGetter(Entry::lot),
                Codec.LONG.fieldOf("amount_micrograms").forGetter(Entry::amountMicrograms)
        ).apply(instance, Entry::new));
        return entryCodec.listOf().flatXmap(MaterialLedger::decodeEntries,
                ledger -> DataResult.success(ledger.encodeEntries()));
    });
    public static final StreamCodec<FriendlyByteBuf, MaterialLedger> STREAM_CODEC = StreamCodec.of(
            MaterialLedger::writeNetwork, MaterialLedger::readNetwork);
    public static final MaterialLedger EMPTY = new MaterialLedger(Map.of());

    public MaterialLedger {
        if (amountsMicrograms == null || amountsMicrograms.size() > MaterialDefinitions.MAX_LEDGER_ENTRIES) {
            throw new IllegalArgumentException("Material ledger has too many lots");
        }
        TreeMap<MaterialLot, Long> sorted = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
        long total = 0;
        for (Map.Entry<MaterialLot, Long> entry : amountsMicrograms.entrySet()) {
            MaterialLot lot = entry.getKey();
            Long amount = entry.getValue();
            if (lot == null || amount == null || amount <= 0) {
                throw new IllegalArgumentException("Unknown lot or invalid microgram quantity: "
                        + (lot == null ? "null" : lot.identity().key()) + " / " + amount);
            }
            MaterialLot exactLot = MaterialDefinitions.canonicalLedgerLot(lot, amount);
            total = Math.addExact(total, amount);
            sorted.merge(exactLot, amount, Math::addExact);
        }
        if (sorted.size() > MaterialDefinitions.MAX_LEDGER_ENTRIES) {
            throw new IllegalArgumentException("Canonicalized material ledger has too many lots");
        }
        amountsMicrograms = Collections.unmodifiableMap(new LinkedHashMap<>(sorted));
    }

    public static MaterialLedger of(Map<MaterialLot, Long> amountsMicrograms) {
        return new MaterialLedger(amountsMicrograms);
    }

    public static MaterialLedger of(MaterialLot lot, long amountMicrograms) {
        return new MaterialLedger(Map.of(lot, amountMicrograms));
    }

    /**
     * Partitions this exact ledger without changing its source. The returned ledgers
     * preserve every identity and sum back to this ledger's elemental contents.
     */
    public Partition partition(long portionMicrograms) {
        long total = totalMicrograms();
        if (portionMicrograms < 0 || portionMicrograms > total) {
            throw new IllegalArgumentException("Partition amount must be within 0.." + total);
        }
        if (portionMicrograms == 0) {
            return new Partition(EMPTY, this);
        }
        if (portionMicrograms == total) {
            return new Partition(this, EMPTY);
        }

        record Allocation(MaterialLot lot, long original, long portion, java.math.BigInteger remainder) { }
        java.math.BigInteger target = java.math.BigInteger.valueOf(portionMicrograms);
        java.math.BigInteger denominator = java.math.BigInteger.valueOf(total);
        List<Allocation> allocations = new java.util.ArrayList<>(amountsMicrograms.size());
        long assigned = 0;
        for (Map.Entry<MaterialLot, Long> entry : amountsMicrograms.entrySet()) {
            java.math.BigInteger[] division = target.multiply(java.math.BigInteger.valueOf(entry.getValue()))
                    .divideAndRemainder(denominator);
            long portion = division[0].longValueExact();
            allocations.add(new Allocation(entry.getKey(), entry.getValue(), portion, division[1]));
            assigned = Math.addExact(assigned, portion);
        }
        long remainingMicrograms = Math.subtractExact(portionMicrograms, assigned);
        allocations.sort(java.util.Comparator.comparing(Allocation::remainder).reversed()
                .thenComparing(allocation -> allocation.lot().stableKey()));
        if (remainingMicrograms > allocations.size()) {
            throw new IllegalStateException("Ledger partition exceeded its source entries");
        }

        Map<MaterialLot, Long> taken = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
        Map<MaterialLot, Long> remainder = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
        for (int index = 0; index < allocations.size(); index++) {
            Allocation allocation = allocations.get(index);
            long amount = allocation.portion() + (index < remainingMicrograms ? 1L : 0L);
            if (amount == 0) {
                remainder.put(allocation.lot(), allocation.original());
            } else if (amount == allocation.original()) {
                taken.put(allocation.lot(), allocation.original());
            } else {
                MaterialDefinitions.LotPartition split = MaterialDefinitions.partitionLot(
                        allocation.lot(), allocation.original(), amount);
                taken.merge(split.portion(), amount, Math::addExact);
                remainder.merge(split.remainder(), allocation.original() - amount, Math::addExact);
            }
        }
        MaterialLedger takenLedger = new MaterialLedger(taken);
        MaterialLedger remainderLedger = new MaterialLedger(remainder);
        if (Math.addExact(takenLedger.totalMicrograms(), remainderLedger.totalMicrograms()) != total) {
            throw new IllegalStateException("Ledger partition did not preserve total mass");
        }
        return new Partition(takenLedger, remainderLedger);
    }

    public long totalMicrograms() {
        long total = 0;
        for (long amount : amountsMicrograms.values()) {
            total = Math.addExact(total, amount);
        }
        return total;
    }

    public MaterialComposition elementalComposition() {
        return elementalComposition(0);
    }

    MaterialComposition elementalComposition(int depth) {
        if (depth > MaterialDefinitions.MAX_LOT_DEPTH) {
            throw new IllegalArgumentException("Material lot nesting exceeds " + MaterialDefinitions.MAX_LOT_DEPTH);
        }
        MaterialComposition composition = MaterialComposition.ZERO;
        for (Map.Entry<MaterialLot, Long> entry : amountsMicrograms.entrySet()) {
            composition = composition.plus(MaterialDefinitions.composition(entry.getKey(), entry.getValue(), depth));
        }
        return composition;
    }

    public MaterialLedger plus(MaterialLedger other) {
        TreeMap<MaterialLot, Long> sum = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
        sum.putAll(amountsMicrograms);
        other.amountsMicrograms.forEach((lot, amount) -> sum.merge(lot, amount, Math::addExact));
        return new MaterialLedger(sum);
    }

    public MaterialLedger times(long multiplier) {
        if (multiplier < 0) {
            throw new IllegalArgumentException("A material multiplier cannot be negative: " + multiplier);
        }
        if (multiplier == 0 || amountsMicrograms.isEmpty()) {
            return EMPTY;
        }
        TreeMap<MaterialLot, Long> product = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
        amountsMicrograms.forEach((lot, amount) -> product.put(lot, Math.multiplyExact(amount, multiplier)));
        return new MaterialLedger(product);
    }

    public MaterialLedger divideExact(long divisor) {
        if (divisor <= 0) {
            throw new IllegalArgumentException("A material divisor must be positive");
        }
        TreeMap<MaterialLot, Long> quotient = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
        amountsMicrograms.forEach((lot, amount) -> {
            if (amount % divisor != 0) {
                throw new IllegalArgumentException("Cannot divide lot amount exactly: " + lot.stableKey());
            }
            quotient.put(lot, amount / divisor);
        });
        return new MaterialLedger(quotient);
    }

    private static DataResult<MaterialLedger> decodeEntries(java.util.List<Entry> entries) {
        try {
            if (entries.size() > MaterialDefinitions.MAX_LEDGER_ENTRIES) {
                return DataResult.error(() -> "Material ledger has too many lots");
            }
            TreeMap<MaterialLot, Long> values = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
            for (Entry entry : entries) {
                if (values.putIfAbsent(entry.lot(), entry.amountMicrograms()) != null) {
                    return DataResult.error(() -> "Duplicate material lot: " + entry.lot().stableKey());
                }
            }
            return DataResult.success(new MaterialLedger(values));
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return DataResult.error(() -> "Invalid material ledger: " + exception.getMessage());
        }
    }

    private java.util.List<Entry> encodeEntries() {
        return amountsMicrograms.entrySet().stream().map(entry -> new Entry(entry.getKey(), entry.getValue())).toList();
    }

    private static MaterialLedger readNetwork(FriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        if (size < 0 || size > MaterialDefinitions.MAX_LEDGER_ENTRIES) {
            throw new DecoderException("Material ledger entry count outside 0.."
                    + MaterialDefinitions.MAX_LEDGER_ENTRIES + ": " + size);
        }
        TreeMap<MaterialLot, Long> lots = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
        for (int index = 0; index < size; index++) {
            MaterialLot lot = MaterialLot.STREAM_CODEC.decode(buffer);
            long amount = buffer.readVarLong();
            if (amount <= 0 || lots.putIfAbsent(lot, amount) != null) {
                throw new DecoderException("Duplicate or nonpositive material lot: " + lot.stableKey());
            }
        }
        try {
            return new MaterialLedger(lots);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            throw new DecoderException("Invalid material ledger", exception);
        }
    }

    private static void writeNetwork(FriendlyByteBuf buffer, MaterialLedger ledger) {
        buffer.writeVarInt(ledger.amountsMicrograms.size());
        ledger.amountsMicrograms.forEach((lot, amount) -> {
            MaterialLot.STREAM_CODEC.encode(buffer, lot);
            buffer.writeVarLong(amount);
        });
    }

    private record Entry(MaterialLot lot, long amountMicrograms) {
    }

    public record Partition(MaterialLedger portion, MaterialLedger remainder) {
        public Partition {
            if (portion == null || remainder == null) {
                throw new IllegalArgumentException("Ledger partition cannot contain null sides");
            }
        }
    }
}
