package org.astratech.content.chemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Two actual reactions; all selected packets and every unreacted microgram enter one transaction. */
public final class LimeVesselProcess {
    public static final int SLAKING_TICKS = 200;
    public static final int CURING_TICKS = 600;

    private LimeVesselProcess() { }

    public static boolean accepts(int slot, ItemStack stack) {
        if (stack.isEmpty()) return false;
        try {
            MaterialLedger ledger = MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1));
            return switch (slot) {
                case 0 -> pure(ledger, MaterialCatalog.CALCIUM_OXIDE)
                        || pure(ledger, MaterialCatalog.CALCIUM_HYDROXIDE);
                case 1 -> pure(ledger, MaterialCatalog.WATER) || pure(ledger, MaterialCatalog.CARBON_DIOXIDE);
                case 2 -> pure(ledger, MaterialCatalog.SILICON_DIOXIDE);
                default -> false;
            };
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    public static Plan prepare(List<ItemStack> feeds) {
        if (feeds.size() != 3) throw new IllegalArgumentException("Three feed slots required");
        if (!accepts(0, feeds.get(0)) || !accepts(1, feeds.get(1))) return null;
        MaterialLedger solid = unit(feeds.get(0));
        MaterialLedger reagent = unit(feeds.get(1));
        List<MaterialProcessRuntime.SlotInput> inputs = new ArrayList<>();
        inputs.add(new MaterialProcessRuntime.SlotInput(0, feeds.get(0), 1));
        inputs.add(new MaterialProcessRuntime.SlotInput(1, feeds.get(1), 1));
        List<ItemStack> products = new ArrayList<>();
        MaterialLedger consumed = solid.plus(reagent);
        String process;
        int duration;
        if (pure(solid, MaterialCatalog.CALCIUM_OXIDE) && pure(reagent, MaterialCatalog.WATER)
                && feeds.get(2).isEmpty()) {
            // CaO + H2O -> Ca(OH)2. Exothermic; no fuel or invented FE output.
            long moles = Math.min(solid.totalMicrograms() / 56_000_000L,
                    reagent.totalMicrograms() / 18_000_000L);
            if (moles == 0) return null;
            products.add(ImpurityMaterials.create(ledger(MaterialCatalog.CALCIUM_HYDROXIDE,
                    Math.multiplyExact(moles, 74_000_000L))));
            remainder(products, solid, Math.multiplyExact(moles, 56_000_000L));
            remainder(products, reagent, Math.multiplyExact(moles, 18_000_000L));
            process = "lime_slaking";
            duration = SLAKING_TICKS;
        } else if (pure(solid, MaterialCatalog.CALCIUM_HYDROXIDE)
                && pure(reagent, MaterialCatalog.CARBON_DIOXIDE) && accepts(2, feeds.get(2))) {
            // Accelerated carbonation of a moulded lime/quartz mortar. Time is compressed for gameplay.
            // 740 kg Ca(OH)2 + 440 kg CO2 + 1800 kg SiO2 -> 2800 kg mortar + 180 kg H2O.
            MaterialLedger quartz = unit(feeds.get(2));
            if (solid.totalMicrograms() < 740_000_000_000L || reagent.totalMicrograms() < 440_000_000_000L
                    || quartz.totalMicrograms() < 1_800_000_000_000L) return null;
            inputs.add(new MaterialProcessRuntime.SlotInput(2, feeds.get(2), 1));
            consumed = consumed.plus(quartz);
            products.add(new ItemStack(ChemistryContent.CARBONATED_LIME_MORTAR.get()));
            products.add(ImpurityMaterials.create(ledger(MaterialCatalog.WATER, 180_000_000_000L)));
            remainder(products, solid, 740_000_000_000L);
            remainder(products, reagent, 440_000_000_000L);
            remainder(products, quartz, 1_800_000_000_000L);
            process = "lime_mortar_carbonation";
            duration = CURING_TICKS;
        } else return null;

        List<MaterialLedger> outputs = products.stream().map(MaterialStackPacking::readCanonicalStack).toList();
        MaterialProcessDefinition definition = new MaterialProcessDefinition(
                ResourceLocation.fromNamespaceAndPath("astratech", process), consumed, outputs,
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, duration);
        CompoundTag snapshot = new CompoundTag();
        for (var input : inputs) {
            // Ignore replenishment above the one item reserved; item identity and all components remain pinned.
            snapshot.putString("Slot" + input.slot(), input.expected().copyWithCount(1).toString()
                    + input.expected().getTag());
        }
        return new Plan(definition, List.copyOf(inputs), List.copyOf(products), snapshot);
    }

    public static MaterialLedger ledger(MaterialIdentity identity, long amount) {
        return MaterialLedger.of(MaterialLot.fixed(identity), amount);
    }

    private static MaterialLedger unit(ItemStack stack) {
        return MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1));
    }

    private static boolean pure(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().size() == 1
                && ledger.amountsMicrograms().keySet().iterator().next().identity().equals(identity);
    }

    private static void remainder(List<ItemStack> products, MaterialLedger original, long reacted) {
        MaterialLedger tail = original.partition(reacted).remainder();
        if (!tail.amountsMicrograms().isEmpty()) products.add(ImpurityMaterials.create(tail));
    }

    public record Plan(MaterialProcessDefinition definition, List<MaterialProcessRuntime.SlotInput> inputs,
                       List<ItemStack> products, CompoundTag snapshot) { }
}
