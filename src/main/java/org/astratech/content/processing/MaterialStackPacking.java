package org.astratech.content.processing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;

/** Reads explicit material profiles and packs canonical ledgers without changing sampled lots. */
public final class MaterialStackPacking {
    private MaterialStackPacking() {
    }

    /** Compatibility view used by existing machines. */
    public record Packing(List<ItemStack> stacks, MaterialLedger remainder) {
        public Packing {
            stacks = stacks.stream().map(ItemStack::copy).toList();
        }

        @Override
        public List<ItemStack> stacks() {
            return stacks.stream().map(ItemStack::copy).toList();
        }
    }

    public enum PackingStatus {
        /** Every output unit reuses its source lot exactly. */
        PACKED,
        /** At least one non-element, indivisible or oversized lot was retained in an exact ledger packet. */
        PRESERVED_AS_LEDGER_PACKET,
        INVALID_LEDGER
    }

    /**
     * Complete, immutable packing preview.  The source is retained so callers can verify that
     * returned stacks plus the exact microgram remainder reconstruct the original ledger.
     */
    public record PackingPlan(List<ItemStack> stacks, MaterialLedger remainder, MaterialLedger source,
                              PackingStatus status, String detail) {
        public PackingPlan {
            stacks = stacks.stream().map(ItemStack::copy).toList();
            if (remainder == null || source == null || status == null || detail == null) {
                throw new IllegalArgumentException("A packing plan needs ledgers, a status and a detail");
            }
        }

        @Override
        public List<ItemStack> stacks() {
            return stacks.stream().map(ItemStack::copy).toList();
        }

        public boolean ready() {
            return status != PackingStatus.INVALID_LEDGER;
        }

        /**
         * Reassembles an actual result set only if every stack and tail ledger still exactly
         * match the source lots.  Equality includes sampled sub-lots, not only elemental totals.
         */
        public MaterialLedger reassemble(List<ItemStack> outputStacks, MaterialLedger tail) {
            if (!ready() || outputStacks == null || tail == null) {
                throw new IllegalArgumentException("Cannot reassemble an invalid packing plan");
            }
            MaterialLedger assembled = tail;
            for (ItemStack stack : outputStacks) {
                assembled = assembled.plus(readCanonicalStack(stack));
            }
            if (!assembled.equals(source)) {
                throw new IllegalArgumentException("Packed outputs and tail do not reconstruct the exact source lots");
            }
            return assembled;
        }

        public MaterialLedger reassemble() {
            return reassemble(stacks, remainder);
        }

        /**
         * Returns a physical output list that carries the exact tail as an impurity ledger packet.
         * Use this when the tail must participate in the same inventory preflight and commit as
         * the standard material stacks and other coproducts.
         */
        public List<ItemStack> outputsIncludingRemainderPacket() {
            if (!ready()) {
                throw new IllegalArgumentException("Cannot materialize outputs from an invalid packing plan");
            }
            List<ItemStack> outputs = new ArrayList<>(stacks());
            if (!remainder.amountsMicrograms().isEmpty()) {
                outputs.add(ImpurityMaterials.create(remainder));
            }
            reassemble(outputs, MaterialLedger.EMPTY);
            return List.copyOf(outputs);
        }
    }

    /**
     * Previews a whole-gram packing without sampling or rewriting any MaterialLot. An element lot is
     * emitted as standard gram items only when one gram and the sub-gram tail are both valid
     * with the exact same lot key. Otherwise the complete lot is carried by an impurity ledger
     * packet. Non-element lots always become complete packets, including sub-gram batches.
     */
    public static PackingPlan prepareWholeGrams(MaterialLedger material) {
        if (material == null) {
            return invalidPlan(MaterialLedger.EMPTY, "Material ledger cannot be null");
        }
        try {
            List<ItemStack> stacks = new ArrayList<>();
            TreeMap<MaterialLot, Long> remainder = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
            MaterialLedger packetContents = MaterialLedger.EMPTY;
            boolean preservedAsPacket = false;
            long packedUnits = 0;

            for (Map.Entry<MaterialLot, Long> entry : material.amountsMicrograms().entrySet()) {
                MaterialLot lot = entry.getKey();
                long amount = entry.getValue();
                if (lot.identity().kind() != MaterialKind.ELEMENT) {
                    packetContents = packetContents.plus(MaterialLedger.of(lot, amount));
                    preservedAsPacket = true;
                    continue;
                }
                long wholeGrams = amount / StandardMaterials.GRAM_MICROGRAMS;
                long fractional = amount % StandardMaterials.GRAM_MICROGRAMS;

                if (wholeGrams == 0) {
                    remainder.put(lot, amount);
                    continue;
                }

                if (wholeGrams > StandardMaterials.MAX_PACKED_UNITS
                        || !canKeepExactLot(lot, wholeGrams, fractional)) {
                    packetContents = packetContents.plus(MaterialLedger.of(lot, amount));
                    preservedAsPacket = true;
                    continue;
                }

                packedUnits = Math.addExact(packedUnits, wholeGrams);
                if (packedUnits > StandardMaterials.MAX_PACKED_UNITS) {
                    throw new IllegalArgumentException("Exact material packing exceeds "
                            + StandardMaterials.MAX_PACKED_UNITS + " gram units");
                }
                ItemStack gram = StandardMaterials.gram(lot);
                int maxStackSize = gram.getMaxStackSize();
                long remaining = wholeGrams;
                while (remaining > 0) {
                    int count = (int) Math.min(remaining, maxStackSize);
                    ItemStack stack = gram.copyWithCount(count);
                    stacks.add(stack);
                    remaining -= count;
                }
                if (fractional > 0) {
                    remainder.put(lot, fractional);
                }
            }

            if (!packetContents.amountsMicrograms().isEmpty()) {
                stacks.add(ImpurityMaterials.create(packetContents));
            }
            MaterialLedger tail = remainder.isEmpty() ? MaterialLedger.EMPTY : MaterialLedger.of(remainder);
            PackingStatus status = preservedAsPacket
                    ? PackingStatus.PRESERVED_AS_LEDGER_PACKET : PackingStatus.PACKED;
            PackingPlan plan = new PackingPlan(stacks, tail, material, status,
                    preservedAsPacket ? "Non-element or indivisible lots were preserved in exact ledger packets"
                            : "All packed units retain their exact source lot keys");
            plan.reassemble();
            return plan;
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return invalidPlan(material, "Invalid or unrepresentable material ledger: " + invalid.getMessage());
        }
    }

    /**
     * Previews kilogram-first element packing without changing any source lot key. Each standard unit
     * must be a whole multiple of the lot's stored basis. Any remaining whole grams are packed under
     * the same rule; indivisible lots and batches exceeding the shared unit limit stay in an exact
     * ledger packet. Only element sub-gram tails remain in the returned ledger. Non-element batches
     * always become complete packets. The complete result is reassembled before it is returned.
     *
     * <p>This is the standardization path; mineral-processing recipes retain the separate
     * whole-gram packing contract in {@link #prepareWholeGrams(MaterialLedger)}.</p>
     */
    public static PackingPlan prepareWholeStandardUnits(MaterialLedger material) {
        if (material == null) {
            return invalidPlan(MaterialLedger.EMPTY, "Material ledger cannot be null");
        }
        try {
            List<ItemStack> stacks = new ArrayList<>();
            TreeMap<MaterialLot, Long> remainder = new TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
            MaterialLedger packetContents = MaterialLedger.EMPTY;
            long packedUnits = 0;

            for (Map.Entry<MaterialLot, Long> entry : material.amountsMicrograms().entrySet()) {
                MaterialLot lot = entry.getKey();
                long amount = entry.getValue();
                if (lot.identity().kind() != MaterialKind.ELEMENT) {
                    packetContents = packetContents.plus(MaterialLedger.of(lot, amount));
                    continue;
                }
                // Divisibility keeps the original key; rescaling sampled constituents would create another lot.
                long basis = lot.basisMicrograms();
                long kilograms = StandardMaterials.KILOGRAM_MICROGRAMS % basis == 0
                        ? amount / StandardMaterials.KILOGRAM_MICROGRAMS : 0;
                long afterKilograms = amount - Math.multiplyExact(kilograms, StandardMaterials.KILOGRAM_MICROGRAMS);
                long grams = StandardMaterials.GRAM_MICROGRAMS % basis == 0
                        ? afterKilograms / StandardMaterials.GRAM_MICROGRAMS : 0;
                long units = Math.addExact(kilograms, grams);

                if (units > StandardMaterials.MAX_PACKED_UNITS - packedUnits) {
                    packetContents = packetContents.plus(MaterialLedger.of(lot, amount));
                    continue;
                }

                if (kilograms > 0) {
                    addUnitStacks(stacks, StandardMaterials.kilogram(lot), kilograms);
                }
                if (grams > 0) {
                    addUnitStacks(stacks, StandardMaterials.gram(lot), grams);
                }
                packedUnits = Math.addExact(packedUnits, units);
                long unpacked = afterKilograms - Math.multiplyExact(grams, StandardMaterials.GRAM_MICROGRAMS);
                if (unpacked > 0) {
                    MaterialLedger tail = MaterialLedger.of(lot, unpacked);
                    if (!containsExactLot(tail, lot)) {
                        throw new IllegalArgumentException("Standard unit tail changed its source lot key");
                    }
                    if (unpacked < StandardMaterials.GRAM_MICROGRAMS) {
                        remainder.put(lot, unpacked);
                    } else {
                        packetContents = packetContents.plus(tail);
                    }
                }
            }

            boolean preservedAsPacket = !packetContents.amountsMicrograms().isEmpty();
            if (preservedAsPacket) {
                stacks.add(ImpurityMaterials.create(packetContents));
            }
            MaterialLedger tail = remainder.isEmpty() ? MaterialLedger.EMPTY : MaterialLedger.of(remainder);
            PackingPlan plan = new PackingPlan(stacks, tail, material,
                    preservedAsPacket ? PackingStatus.PRESERVED_AS_LEDGER_PACKET : PackingStatus.PACKED,
                    preservedAsPacket ? "Non-element, indivisible or oversized lots were preserved in exact ledger packets"
                            : "All packed kilogram and gram units retain their exact source lot keys");
            plan.reassemble();
            return plan;
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return invalidPlan(material, "Invalid or unrepresentable material ledger: " + invalid.getMessage());
        }
    }

    /** Convenience API for callers that only need the validated kilogram/gram stacks and exact tail. */
    public static Packing packWholeStandardUnits(MaterialLedger material) {
        PackingPlan plan = prepareWholeStandardUnits(material);
        if (!plan.ready()) {
            throw new IllegalArgumentException(plan.detail());
        }
        return new Packing(plan.stacks(), plan.remainder());
    }

    /** Legacy convenience API.  Use {@link #prepareWholeGrams(MaterialLedger)} to inspect status and reassemble. */
    public static Packing packWholeGrams(MaterialLedger material) {
        PackingPlan plan = prepareWholeGrams(material);
        if (!plan.ready()) {
            throw new IllegalArgumentException(plan.detail());
        }
        return new Packing(plan.stacks(), plan.remainder());
    }

    /** Reads only supported canonical payloads; unrelated component patches cannot be discarded by repacking. */
    public static MaterialLedger readCanonicalStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            throw new IllegalArgumentException("Expected a nonempty calibrated material stack");
        }
        var impurity = ImpurityMaterials.contents(stack);
        if (impurity.isPresent()) {
            return impurity.orElseThrow().times(stack.getCount());
        }
        boolean standardUnit = StandardMaterials.isStandardItem(stack.getItem());
        for (String key : stack.getTag() == null ? java.util.Set.<String>of() : stack.getTag().getAllKeys()) {
            boolean matterPayload = key.equals(MaterialComponents.STANDARD_MATTER.name());
            boolean optionalParticles = standardUnit && key.equals(MaterialComponents.STANDARD_PARTICLE_COUNT.name());
            if (!matterPayload && !optionalParticles && !MaterialProfiles.isUnmodifiedFeed(stack)) {
                throw new IllegalArgumentException("Input has unsupported canonical conversion components: " + stack);
            }
        }
        if (!MaterialProfiles.isRefiningAllowed(stack)) {
            throw new IllegalArgumentException("Input has no explicit refining allowlist/profile: " + stack);
        }
        MaterialLot lot = MaterialProfiles.lot(stack).orElseThrow(() ->
                new IllegalArgumentException("Calibrated input has no canonical material lot: " + stack));
        long unitMass = MaterialProfiles.find(stack).orElseThrow(() ->
                new IllegalArgumentException("Calibrated input has no exact composition: " + stack)).totalMicrograms();
        MaterialLedger.of(lot, unitMass);
        return MaterialLedger.of(lot, Math.multiplyExact(unitMass, stack.getCount()));
    }

    private static void addUnitStacks(List<ItemStack> stacks, ItemStack unit, long units) {
        int maxStackSize = unit.getMaxStackSize();
        while (units > 0) {
            int count = (int) Math.min(units, maxStackSize);
            stacks.add(unit.copyWithCount(count));
            units -= count;
        }
    }

    private static boolean canKeepExactLot(MaterialLot lot, long wholeGrams, long fractionalMicrograms) {
        try {
            StandardMaterials.gram(lot);
            if (!containsExactLot(MaterialLedger.of(lot, Math.multiplyExact(
                    wholeGrams, StandardMaterials.GRAM_MICROGRAMS)), lot)) {
                return false;
            }
            return fractionalMicrograms == 0
                    || containsExactLot(MaterialLedger.of(lot, fractionalMicrograms), lot);
        } catch (IllegalArgumentException | ArithmeticException invalidSplit) {
            return false;
        }
    }

    private static boolean containsExactLot(MaterialLedger ledger, MaterialLot lot) {
        return ledger.amountsMicrograms().size() == 1 && ledger.amountsMicrograms().containsKey(lot);
    }

    private static PackingPlan invalidPlan(MaterialLedger source, String detail) {
        return new PackingPlan(List.of(), MaterialLedger.EMPTY, source, PackingStatus.INVALID_LEDGER, detail);
    }
}
