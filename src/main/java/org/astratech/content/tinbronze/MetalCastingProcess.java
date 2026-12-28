package org.astratech.content.tinbronze;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Reheat calibrated metal in the retort and cast its selected bed. Every heel keeps its lot. */
public final class MetalCastingProcess {
    private MetalCastingProcess() { }

    public static String metal(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return null;
        try {
            var ledger = MaterialStackPacking.readCanonicalStack(stack);
            if (ledger.amountsMicrograms().size() != 1) return null;
            if (ImpurityMaterials.isImpurity(stack.getItem()) && (stack.getCount() != 1
                    || !stack.save(new CompoundTag()).equals(ImpurityMaterials.create(ledger).save(new CompoundTag())))) return null;
            for (String metal : List.of("copper", "iron", "gold")) {
                if (ledger.amountsMicrograms().containsKey(MaterialLot.fixed(MaterialDefinitions.pureElement(metal)))) return metal;
            }
        } catch (IllegalArgumentException | ArithmeticException invalid) { }
        return null;
    }

    public static ItemStack combine(ItemStack held, ItemStack incoming) {
        String element = metal(incoming);
        if (element == null || !held.isEmpty() && !element.equals(metal(held))) return ItemStack.EMPTY;
        try {
            var contents = MaterialStackPacking.readCanonicalStack(incoming);
            if (!held.isEmpty()) contents = contents.plus(MaterialStackPacking.readCanonicalStack(held));
            return ImpurityMaterials.create(contents);
        } catch (IllegalArgumentException | ArithmeticException invalid) { return ItemStack.EMPTY; }
    }

    public static TinBronzeProcess.Plan prepare(ItemStack feed, ItemStack reagent, int form) {
        String element = metal(feed);
        if (element == null || !reagent.isEmpty() || form < 0 || form > 2 || form == 1 && element.equals("copper")) return null;
        String suffix = switch (form) { case 1 -> "nugget"; case 2 -> "block"; default -> "ingot"; };
        var item = BuiltInRegistries.ITEM.getOptional(new ResourceLocation("minecraft", element + "_" + suffix)).orElseThrow();
        long unit = MaterialProfiles.require(new ItemStack(item)).totalMicrograms();
        MaterialLedger source = MaterialStackPacking.readCanonicalStack(feed);
        int count = (int) Math.min(item.getMaxStackSize(), source.totalMicrograms() / unit);
        if (count == 0) return null;
        var lot = source.amountsMicrograms().keySet().iterator().next();
        long left = source.totalMicrograms() - Math.multiplyExact(unit, count);
        List<ItemStack> outputs = new ArrayList<>();
        outputs.add(new ItemStack(item, count));
        if (left > 0) outputs.add(ImpurityMaterials.create(MaterialLedger.of(lot, left)));
        var definition = new MaterialProcessDefinition(new ResourceLocation("astratech", element + "_" + suffix + "_thermal_casting"),
                source, outputs.stream().map(MaterialStackPacking::readCanonicalStack).toList(),
                MaterialProcessAudit.Rule.IDENTITY_PRESERVING, TinBronzeProcess.DURATION);
        CompoundTag snapshot = new CompoundTag();
        snapshot.put("Feed", feed.save(new CompoundTag()));
        snapshot.putInt("CastingForm", form);
        return new TinBronzeProcess.Plan(definition, List.of(definition),
                List.of(new MaterialProcessRuntime.SlotInput(0, feed, feed.getCount())), outputs,
                snapshot, count, TinBronzeProcess.Mode.METAL_CASTING);
    }
}
