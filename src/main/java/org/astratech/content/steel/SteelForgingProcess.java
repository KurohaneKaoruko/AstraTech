package org.astratech.content.steel;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.MaterialLedger;

/** Closed heating and pressure forming, with exactly the existing steel lot on both sides. */
public final class SteelForgingProcess {
    public static final int DURATION = 400;
    public static final int FE_PER_TICK = 16;
    public static final int BATCH_FE = DURATION * FE_PER_TICK;

    private SteelForgingProcess() { }

    public static MaterialLedger unitLedger() {
        return MaterialLedger.of(SteelMaterials.steelLot(), SteelMaterials.STEEL_INGOT_MICROGRAMS);
    }

    /** Item identity, ordinary components and the full calibrated lot must all agree. */
    public static boolean accepts(ItemStack stack) { return canonical(stack, true); }
    public static boolean isProduct(ItemStack stack) { return canonical(stack, false); }

    private static boolean canonical(ItemStack stack, boolean input) {
        if (stack == null || stack.isEmpty() || stack.getCount() < 1 || stack.getCount() > stack.getMaxStackSize()
                || !!stack.hasTag()
                || !stack.is(input ? SteelContent.STEEL_INGOT.get() : SteelForgingContent.FORGED_STEEL_FRAME.get())) {
            return false;
        }
        try {
            return MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1)).equals(unitLedger());
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    public static Plan prepare(ItemStack feed) {
        if (!accepts(feed)) return null;
        ItemStack product = new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get());
        MaterialProcessDefinition definition = new MaterialProcessDefinition(SteelMaterials.id("steel_hot_forging"),
                unitLedger(), List.of(MaterialStackPacking.readCanonicalStack(product)),
                MaterialProcessAudit.Rule.IDENTITY_PRESERVING, DURATION);
        CompoundTag snapshot = new CompoundTag();
        snapshot.putString("Feed", "astratech:steel_ingot");
        snapshot.putLong("UnitMicrograms", SteelMaterials.STEEL_INGOT_MICROGRAMS);
        snapshot.putString("Lot", SteelMaterials.steelLot().stableKey());
        return new Plan(definition, List.of(new MaterialProcessRuntime.SlotInput(0, feed, 1)),
                List.of(product), snapshot);
    }

    public record Plan(MaterialProcessDefinition definition, List<MaterialProcessRuntime.SlotInput> inputs,
                       List<ItemStack> products, CompoundTag snapshot) {
        public Plan {
            inputs = List.copyOf(inputs);
            products = products.stream().map(ItemStack::copy).toList();
            snapshot = snapshot.copy();
        }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
        @Override public CompoundTag snapshot() { return snapshot.copy(); }
    }
}
