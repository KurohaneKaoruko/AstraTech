package org.astratech.material;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.astratech.registry.ModContent;

/** Element-only gram/kilogram creation and exact queries, including legacy non-element payloads. */
public final class StandardMaterials {
    public static final long GRAM_MICROGRAMS = 1_000_000L;
    public static final long KILOGRAM_MICROGRAMS = 1_000_000_000L;
    public static final int MAX_PACKED_UNITS = 1_000_000;
    public static final ResourceLocation GRAM_ITEM_ID = ResourceLocation.parse("astratech:material_gram");
    public static final ResourceLocation KILOGRAM_ITEM_ID = ResourceLocation.parse("astratech:material_kilogram");

    private StandardMaterials() {
    }

    public static Optional<MaterialIdentity> identity(ItemStack stack) {
        return lot(stack).map(MaterialLot::identity);
    }

    public static Optional<MaterialLot> lot(ItemStack stack) {
        if (stack.isEmpty() || !isStandardItem(stack.getItem())
                || MaterialStackData.has(stack, MaterialComponents.CONTAINED_MATERIAL)
                || MaterialStackData.has(stack, MaterialComponents.COMPOSITION)
                || MaterialStackData.has(stack, MaterialComponents.IMPURITY_CONTENTS)) {
            return Optional.empty();
        }
        StandardMatterComponent component = MaterialStackData.get(stack, MaterialComponents.STANDARD_MATTER);
        if (component == null) {
            return Optional.empty();
        }
        MaterialLot lot = component.lot();
        MaterialIdentity bound = ((StandardMaterialItem) stack.getItem()).identity();
        if (bound != null && !bound.equals(lot.identity())) return Optional.empty();
        // Saved compound and mixture units remain readable; kind restrictions apply only to new production.
        return MaterialDefinitions.validAmount(lot, unitMass(stack.getItem())) ? Optional.of(lot) : Optional.empty();
    }

    /** Returns exact elemental composition for the complete stack, without recalculating it from count. */
    public static Optional<MaterialComposition> composition(ItemStack stack) {
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        try {
            return MaterialProfiles.find(stack).map(unit -> unit.times(stack.getCount()));
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    public static MaterialComposition requireComposition(ItemStack stack) {
        return composition(stack).orElseThrow(() -> new IllegalArgumentException(
                "Unknown or invalid elemental composition for " + (stack.isEmpty()
                        ? "empty stack" : BuiltInRegistries.ITEM.getKey(stack.getItem()) + " " + stack.getTag())));
    }

    public static MaterialIdentity requireIdentity(ItemStack stack) {
        return identity(stack).orElseThrow(() -> new IllegalArgumentException(
                "Unknown or invalid standard material identity for " + (stack.isEmpty()
                        ? "empty stack" : BuiltInRegistries.ITEM.getKey(stack.getItem()) + " " + stack.getTag())));
    }

    public static MaterialLot requireLot(ItemStack stack) {
        return lot(stack).orElseThrow(() -> new IllegalArgumentException(
                "Unknown or invalid standard material lot for " + (stack.isEmpty()
                        ? "empty stack" : BuiltInRegistries.ITEM.getKey(stack.getItem()) + " " + stack.getTag())));
    }

    public static ItemStack gram(MaterialIdentity identity) {
        requireElement(identity);
        return unit(ModContent.MATERIAL_GRAM.get(), MaterialDefinitions.standardUnitLot(identity, GRAM_MICROGRAMS));
    }

    public static ItemStack kilogram(MaterialIdentity identity) {
        requireElement(identity);
        return unit(ModContent.MATERIAL_KILOGRAM.get(), MaterialDefinitions.standardUnitLot(identity, KILOGRAM_MICROGRAMS));
    }

    /** Creates a one-unit element stack only when the supplied lot itself exactly represents that unit. */
    public static ItemStack gram(MaterialLot lot) {
        return exactUnit(ModContent.MATERIAL_GRAM.get(), lot, GRAM_MICROGRAMS);
    }

    public static ItemStack kilogram(MaterialLot lot) {
        return exactUnit(ModContent.MATERIAL_KILOGRAM.get(), lot, KILOGRAM_MICROGRAMS);
    }

    /**
     * Splits an element batch into standard units, or preserves a non-element batch in one exact ledger packet.
     * Every output retains its complete lot ledger; unrepresentable quantities or excessive output counts are
     * rejected before a partial result is returned.
     */
    public static List<ItemStack> pack(MaterialLot lot, long amountMicrograms) {
        if (lot == null || amountMicrograms <= 0) {
            throw new IllegalArgumentException("Batch must have a known identity and positive mass");
        }
        if (lot.identity().kind() != MaterialKind.ELEMENT) {
            // Keep any already valid source key. Ledger validation retains the existing rescale rejection rules.
            return List.of(ImpurityMaterials.create(MaterialLedger.of(lot, amountMicrograms)));
        }
        MaterialLot exactBatch = MaterialDefinitions.rescaleLot(lot, amountMicrograms);
        if (amountMicrograms % GRAM_MICROGRAMS != 0) {
            // Standard material units are whole grams. The impurity ledger carries a subgram remainder exactly.
            return List.of(ImpurityMaterials.create(MaterialLedger.of(exactBatch, amountMicrograms)));
        }
        lot = exactBatch;

        long kilograms = amountMicrograms / KILOGRAM_MICROGRAMS;
        long remainder = amountMicrograms % KILOGRAM_MICROGRAMS;
        if (lot.identity().kind() == MaterialKind.ELEMENT && lot.constituents().amountsMicrograms().isEmpty()) {
            List<ItemStack> pure = new ArrayList<>(stacksForFixedLot(
                    ModContent.MATERIAL_KILOGRAM.get(), lot, kilograms));
            pure.addAll(stacksForFixedLot(ModContent.MATERIAL_GRAM.get(), lot, remainder / GRAM_MICROGRAMS));
            return List.copyOf(pure);
        }

        if (remainder == 0 && kilograms <= MAX_PACKED_UNITS) {
            return packEqualUnits(lot, amountMicrograms, KILOGRAM_MICROGRAMS, kilograms);
        }
        long grams = amountMicrograms / GRAM_MICROGRAMS;
        if (grams > MAX_PACKED_UNITS) {
            throw new IllegalArgumentException("Exact mixed-size packing exceeds " + MAX_PACKED_UNITS
                    + " units; split the machine batch and retry");
        }
        List<MaterialLot> gramLots = partitionLots(lot, amountMicrograms, GRAM_MICROGRAMS, grams);
        if (grams < 1_000) {
            return stacksForLots(ModContent.MATERIAL_GRAM.get(), gramLots);
        }
        return combineGramRowsIntoKilograms(lot.identity(), gramLots);
    }

    public static boolean isStandardItem(Item item) {
        return isGramItem(item) || isKilogramItem(item);
    }

    public static boolean isGramItem(Item item) {
        return item instanceof StandardMaterialItem unit && unit.unitMassMicrograms() == GRAM_MICROGRAMS;
    }

    public static boolean isKilogramItem(Item item) {
        return item instanceof StandardMaterialItem unit && unit.unitMassMicrograms() == KILOGRAM_MICROGRAMS;
    }

    static Optional<MaterialComposition> unitComposition(ItemStack stack) {
        Optional<MaterialLot> lot = lot(stack);
        if (lot.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(MaterialDefinitions.composition(lot.orElseThrow(), unitMass(stack.getItem())));
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    static long unitMass(Item item) {
        if (isGramItem(item)) {
            return GRAM_MICROGRAMS;
        }
        if (isKilogramItem(item)) {
            return KILOGRAM_MICROGRAMS;
        }
        throw new IllegalArgumentException("Not a standard material item: " + BuiltInRegistries.ITEM.getKey(item));
    }

    private static ItemStack exactUnit(Item item, MaterialLot lot, long unitMass) {
        requireElement(lot == null ? null : lot.identity());
        if (!MaterialDefinitions.validAmount(lot, unitMass)) {
            throw new IllegalArgumentException("Lot does not exactly represent " + unitMass
                    + " micrograms: " + lot.stableKey());
        }
        return unit(item, lot);
    }

    private static ItemStack unit(Item item, MaterialLot lot) {
        requireElement(lot.identity());
        ItemStack stack = new ItemStack(MaterialForms.unit(lot.identity(), isKilogramItem(item)));
        MaterialStackData.set(stack, MaterialComponents.STANDARD_MATTER, new StandardMatterComponent(lot));
        MaterialDefinitions.standardUnitParticleCount(lot.identity(), unitMass(item)).ifPresent(particleCount ->
                MaterialStackData.set(stack, MaterialComponents.STANDARD_PARTICLE_COUNT,
                        new MaterialParticleCountComponent(particleCount)));
        return stack;
    }

    private static void requireElement(MaterialIdentity identity) {
        if (identity == null || identity.kind() != MaterialKind.ELEMENT) {
            throw new IllegalArgumentException("Standard gram/kilogram units require an ELEMENT identity, got "
                    + (identity == null ? "null" : identity.key()));
        }
    }

    private static List<ItemStack> stacksForFixedLot(Item item, MaterialLot lot, long count) {
        if (count <= 0) {
            return List.of();
        }
        int maxSize = item.getMaxStackSize();
        long stackCount = (count + maxSize - 1) / maxSize;
        if (stackCount > MAX_PACKED_UNITS) {
            throw new IllegalArgumentException("Standard pack would require too many output stacks: " + stackCount);
        }
        List<ItemStack> result = new ArrayList<>((int) stackCount);
        while (count > 0) {
            int size = (int) Math.min(count, maxSize);
            ItemStack stack = unit(item, lot);
            stack.setCount(size);
            result.add(stack);
            count -= size;
        }
        return List.copyOf(result);
    }

    private static List<ItemStack> packEqualUnits(MaterialLot batchLot, long amount, long unitMass, long unitCount) {
        Item item = unitMass == KILOGRAM_MICROGRAMS
                ? ModContent.MATERIAL_KILOGRAM.get() : ModContent.MATERIAL_GRAM.get();
        return stacksForLots(item, partitionLots(batchLot, amount, unitMass, unitCount));
    }

    private static List<MaterialLot> partitionLots(MaterialLot batchLot, long amount, long unitMass, long unitCount) {
        if (unitCount <= 0 || unitCount > MAX_PACKED_UNITS || Math.multiplyExact(unitCount, unitMass) != amount) {
            throw new IllegalArgumentException("Invalid standard unit count: " + unitCount);
        }
        MaterialLedger source = batchContents(batchLot, amount);
        if (source.amountsMicrograms().isEmpty()) {
            throw new IllegalArgumentException("A material batch needs explicit contents for exact repacking: "
                    + batchLot.identity().key());
        }
        List<MaterialLedger> rows = distribute(source, unitMass, (int) unitCount);
        List<MaterialLot> lots = new ArrayList<>(rows.size());
        for (MaterialLedger row : rows) {
            MaterialLot packaged = new MaterialLot(batchLot.identity(), row);
            if (!MaterialDefinitions.validAmount(packaged, unitMass)) {
                throw new IllegalArgumentException("Packed lot failed exact unit validation: " + packaged.stableKey());
            }
            lots.add(packaged);
        }
        return List.copyOf(lots);
    }

    private static MaterialLedger batchContents(MaterialLot lot, long amount) {
        if (!lot.constituents().amountsMicrograms().isEmpty()) {
            long basis = lot.constituents().totalMicrograms();
            if (amount % basis != 0) {
                throw new IllegalArgumentException("Batch amount is not a multiple of its complete lot basis");
            }
            return lot.constituents().times(amount / basis);
        }
        if (lot.identity().kind() == MaterialKind.ELEMENT) {
            return MaterialLedger.EMPTY;
        }
        MaterialComposition formula = MaterialDefinitions.composition(lot.identity(), amount);
        Map<MaterialLot, Long> elementalLots = new HashMap<>();
        formula.elements().forEach((element, mass) -> elementalLots.put(
                MaterialLot.fixed(MaterialDefinitions.pureElement(element)), mass));
        return new MaterialLedger(elementalLots);
    }

    private static List<MaterialLedger> distribute(MaterialLedger source, long unitMass, int unitCount) {
        List<MaterialLedger> result = new ArrayList<>(unitCount);
        MaterialLedger remaining = source;
        for (int index = 0; index < unitCount; index++) {
            MaterialLedger row;
            if (index + 1 == unitCount) {
                row = remaining;
            } else {
                MaterialLedger.Partition partition = remaining.partition(unitMass);
                row = partition.portion();
                remaining = partition.remainder();
            }
            if (row.totalMicrograms() != unitMass) {
                throw new IllegalArgumentException("Exact partition left a unit remainder: "
                        + (unitMass - row.totalMicrograms()) + " micrograms");
            }
            result.add(row);
        }
        return List.copyOf(result);
    }

    private static List<ItemStack> combineGramRowsIntoKilograms(MaterialIdentity identity, List<MaterialLot> grams) {
        List<MaterialLot> kilograms = new ArrayList<>();
        int gramIndex = 0;
        while (grams.size() - gramIndex >= 1_000) {
            MaterialLedger constituents = MaterialLedger.EMPTY;
            boolean hasConstituents = false;
            for (int index = 0; index < 1_000; index++) {
                MaterialLedger unitContents = grams.get(gramIndex++).constituents();
                if (!unitContents.amountsMicrograms().isEmpty()) {
                    constituents = constituents.plus(unitContents);
                    hasConstituents = true;
                }
            }
            kilograms.add(hasConstituents ? new MaterialLot(identity, constituents) : MaterialLot.fixed(identity));
        }
        List<ItemStack> result = new ArrayList<>(stacksForLots(ModContent.MATERIAL_KILOGRAM.get(), kilograms));
        if (gramIndex < grams.size()) {
            result.addAll(stacksForLots(ModContent.MATERIAL_GRAM.get(), grams.subList(gramIndex, grams.size())));
        }
        return List.copyOf(result);
    }

    private static List<ItemStack> stacksForLots(Item item, List<MaterialLot> lots) {
        Map<MaterialLot, Long> counts = new java.util.TreeMap<>(Comparator.comparing(MaterialLot::stableKey));
        lots.forEach(lot -> counts.merge(lot, 1L, Math::addExact));
        List<ItemStack> result = new ArrayList<>();
        int maxSize = item.getMaxStackSize();
        counts.forEach((lot, count) -> {
            while (count > 0) {
                int size = (int) Math.min(count, maxSize);
                ItemStack stack = unit(item, lot);
                stack.setCount(size);
                result.add(stack);
                count -= size;
            }
        });
        if (result.size() > MAX_PACKED_UNITS) {
            throw new IllegalArgumentException("Material packing produced too many distinct stacks: " + result.size());
        }
        return List.copyOf(result);
    }
}
