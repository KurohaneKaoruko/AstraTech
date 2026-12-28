package org.astratech.content.standardization;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;

/** Sample-only settings. The furnace reads one physical item and accepts just one root lot per inlet. */
enum MineralDose implements ScaleSetting {
    SILICON("magnesium_oxide", "vacuum", "silicon"),
    MAGNESIUM_OXIDE("magnesium_oxide", "vacuum", "magnesium_oxide"),
    RUTILE("rutile", "magnesium", "rutile"),
    MAGNESIUM("rutile", "magnesium", "magnesium");

    private final MaterialIdentity phase;
    private final long mass;

    MineralDose(String feed, String method, String ingredient) {
        phase = MineralDeposits.phase(ingredient);
        var routes = MineralProcesses.reactions().stream()
                .filter(r -> r.feed().equals(feed) && r.method().equals(method) && r.inputs().containsKey(ingredient)).toList();
        if (routes.size() != 1) throw new IllegalStateException("Expected one furnace assay for " + ingredient);
        mass = routes.get(0).inputs().get(ingredient);
    }

    @Override public Component label() {
        return Component.translatable("message.astratech.scale." + phase.materialId().getPath(), MeteringProgram.mass(mass));
    }

    @Override public MeteringProgram step(boolean reverse) {
        return reverse ? MeteringProgram.CHARCOAL_40 : MeteringProgram.ABSORBER;
    }

    @Override public List<ItemStack> returnFeed(ItemStack feed) { return List.of(feed); }

    static MineralDose fromSample(ItemStack held) {
        if (held.isEmpty() || held.getCount() > held.getMaxStackSize()) return null;
        try {
            var sample = read(held.copyWithCount(1));
            var id = sample.amountsMicrograms().keySet().iterator().next().identity();
            for (var dose : values()) if (dose.phase.equals(id)) return dose;
        } catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) {
            return null;
        }
        return null;
    }

    /** Read one intact carrier, including any saved rounding vector. Never peel a seal or a foreign payload. */
    private static MaterialLedger read(ItemStack unit) {
        if (unit.isEmpty() || unit.getCount() != 1 || MaterialStackData.hasCustomData(unit)) {
            throw new IllegalArgumentException("Expected one plain furnace feed");
        }
        boolean standard = StandardMaterials.isStandardItem(unit.getItem());
        MaterialLedger actual = standard ? MaterialStackPacking.readCanonicalStack(unit) : ImpurityMaterials.requireContents(unit);
        if (actual.amountsMicrograms().size() != 1) throw new IllegalArgumentException("A furnace inlet needs one lot");
        var lot = actual.amountsMicrograms().keySet().iterator().next();
        var children = lot.constituents().amountsMicrograms().keySet();
        if (lot.identity().kind() == MaterialKind.ELEMENT) {
            if (!children.isEmpty()) throw new IllegalArgumentException("The mineral furnace requires pure elements");
        } else if (standard || lot.identity().kind() != MaterialKind.COMPOUND || children.stream().anyMatch(
                child -> child.identity().kind() != MaterialKind.ELEMENT || !child.constituents().amountsMicrograms().isEmpty())) {
            throw new IllegalArgumentException("Expected an ordinary mineral phase");
        }
        // A codec may ignore additional fields. Require lossless round-trip even inside the typed payload.
        // Older unbound carriers have the same typed tag, sometimes without the optional particle count.
        ItemStack encoded;
        if (standard) {
            encoded = StandardMaterials.isGramItem(unit.getItem()) ? StandardMaterials.gram(lot) : StandardMaterials.kilogram(lot);
            if (!MaterialStackData.has(unit, MaterialComponents.STANDARD_PARTICLE_COUNT)) {
                MaterialStackData.remove(encoded, MaterialComponents.STANDARD_PARTICLE_COUNT);
            }
        } else {
            encoded = ImpurityMaterials.create(actual);
            if (!unit.is(encoded.getItem())) throw new IllegalArgumentException("Legacy wrapper must retain its container");
        }
        if (unit.getTag() == null || !unit.getTag().equals(encoded.getTag())) throw new IllegalArgumentException("Noncanonical material tag");
        return actual;
    }

    @Override public MaterialLedger source(ItemStack unit) {
        var actual = read(unit);
        if (!actual.amountsMicrograms().keySet().iterator().next().identity().equals(phase)) {
            throw new IllegalArgumentException("Different furnace feed");
        }
        return actual;
    }

    @Override public ItemStack accumulate(ItemStack feed, ItemStack offered) {
        if (offered.isEmpty() || offered.getCount() > offered.getMaxStackSize()) return ItemStack.EMPTY;
        try {
            ItemStack unit = offered.copyWithCount(1);
            var added = source(unit);
            if (!feed.isEmpty()) {
                var stored = source(feed);
                if (stored.totalMicrograms() >= mass || !stored.amountsMicrograms().keySet().equals(added.amountsMicrograms().keySet())) {
                    return ItemStack.EMPTY;
                }
                added = stored.plus(added);
                unit = ImpurityMaterials.create(added);
            }
            return added.totalMicrograms() < mass || prepare(unit) != null ? unit : ItemStack.EMPTY;
        } catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) {
            return ItemStack.EMPTY;
        }
    }

    @Override public MeteringProgram.Cut prepare(ItemStack feed) {
        if (feed.isEmpty()) return null;
        try {
            var input = source(feed);
            long left = input.totalMicrograms() - mass;
            if (left < 0) return null;
            var lot = input.amountsMicrograms().keySet().iterator().next();
            // Keep the actual key for whole multiples. Otherwise partition both complementary vectors together.
            var split = mass % lot.basisMicrograms() == 0
                    ? new MaterialLedger.Partition(MaterialLedger.of(lot, mass), left == 0 ? MaterialLedger.EMPTY : MaterialLedger.of(lot, left))
                    : input.partition(mass);
            ItemStack dose = ImpurityMaterials.create(split.portion());
            ItemStack tail = left == 0 ? ItemStack.EMPTY : ImpurityMaterials.create(split.remainder());
            if (!validOutput(dose, 1) || !tail.isEmpty() && !source(tail).equals(split.remainder())
                    || !input.elementalComposition().equals(split.portion().elementalComposition().plus(split.remainder().elementalComposition()))) return null;
            return new MeteringProgram.Cut(tail, dose, ItemStack.EMPTY);
        } catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) {
            return null;
        }
    }

    @Override public boolean validOutput(ItemStack stack, int slot) {
        if (slot != 1 || !ImpurityMaterials.isImpurity(stack.getItem())) return false;
        var actual = source(stack);
        return actual.totalMicrograms() == mass && actual.elementalComposition().equals(MaterialDefinitions.composition(phase, mass));
    }
}
