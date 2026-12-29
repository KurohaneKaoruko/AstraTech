package org.astratech.content.aluminium;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;

/** Metered aluminium rod casting followed by a mass-preserving four-wire drawing pass. */
public final class AluminiumWireProcess {
    private AluminiumWireProcess() { }

    public static Charge cast(ItemStack feed) {
        try {
            if (feed == null || feed.isEmpty() || feed.getCount() != 1) return null;
            var source = ImpurityMaterials.contents(feed).orElse(MaterialLedger.EMPTY);
            if (source.totalMicrograms() < AluminiumProcess.WIRE_ROD_MASS
                    || source.amountsMicrograms().isEmpty()
                    || source.amountsMicrograms().keySet().stream().anyMatch(lot ->
                            lot.identity().kind() != MaterialKind.ELEMENT
                                    || !lot.identity().equals(AluminiumProcess.ALUMINIUM))
                    || !ItemStack.matches(feed, ImpurityMaterials.create(source))) return null;
            var cut = source.partition(AluminiumProcess.WIRE_ROD_MASS);
            var products = new ArrayList<ItemStack>();
            products.add(new ItemStack(AluminiumContent.WIRE_ROD.get()));
            if (!cut.remainder().amountsMicrograms().isEmpty()) {
                products.add(ImpurityMaterials.create(cut.remainder()));
            }
            return new Charge(source, products);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }

    /** A draw pass consumes exactly one ordinary rod from the input stack. */
    public static Charge draw(ItemStack rod) {
        try {
            if (rod == null || rod.isEmpty() || rod.getCount() > rod.getMaxStackSize() || rod.hasTag()
                    || !rod.is(AluminiumContent.WIRE_ROD.get())) return null;
            var source = AluminiumProcess.read(rod.copyWithCount(1));
            if (source.totalMicrograms() != AluminiumProcess.WIRE_ROD_MASS
                    || source.amountsMicrograms().isEmpty()
                    || source.amountsMicrograms().keySet().stream().anyMatch(lot ->
                            lot.identity().kind() != MaterialKind.ELEMENT
                                    || !lot.identity().equals(AluminiumProcess.ALUMINIUM))) return null;
            return new Charge(source, List.of(new ItemStack(AluminiumContent.WIRE.get(), 4)));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }

    public record Charge(MaterialLedger source, List<ItemStack> products) {
        public Charge {
            products = products.stream().map(ItemStack::copy).toList();
            MaterialProcessAudit.requireConserved(source, products.stream().map(AluminiumProcess::read).toList(),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
    }
}
