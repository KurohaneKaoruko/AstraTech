package org.astratech.content.steel;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialStackData;

/** Reconstructs the exact Alpha.30 receipt before carrying paid work to the smaller mould. */
final class LegacySteelBatches {
    private static final long INGOT = 875_000_000_000L;
    private LegacySteelBatches() { }

    private record Contract(MaterialProcessDefinition definition, CompoundTag snapshot) {
        boolean matches(CompoundTag saved) {
            return saved.getString("Recipe").equals(definition.id().toString())
                    && saved.getInt("Duration") == definition.durationTicks()
                    && saved.getCompound("Definition").equals(definition.fingerprint())
                    && saved.getCompound("InputSnapshot").equals(snapshot);
        }
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger steel(long amount) { return MaterialLedger.of(SteelMaterials.steelLot(), amount); }

    private static List<MaterialLedger> cast(MaterialLedger source) {
        long count = Math.min(64, source.totalMicrograms() / INGOT);
        List<MaterialLedger> outputs = new ArrayList<>();
        if (count > 0) outputs.add(steel(count * INGOT));
        long heel = source.totalMicrograms() - count * INGOT;
        if (heel > 0) outputs.add(steel(heel));
        return outputs;
    }

    private static Contract contract(ItemStack feed, ItemStack carbon, SteelProcess.Mode mode,
                                     MaterialLedger input, List<MaterialLedger> outputs) {
        var id = mode == SteelProcess.Mode.RECASTING ? SteelProcess.RECAST : SteelMaterials.id("sponge_iron_carburization");
        var rule = mode == SteelProcess.Mode.RECASTING ? MaterialProcessAudit.Rule.IDENTITY_PRESERVING
                : MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION;
        var definition = new MaterialProcessDefinition(id, input, outputs, rule, SteelProcess.DURATION);
        var snapshot = new CompoundTag();
        snapshot.putString("Feed", "1 " + BuiltInRegistries.ITEM.getKey(feed.getItem()) + MaterialStackData.describe(feed));
        if (mode != SteelProcess.Mode.RECASTING) snapshot.putString("Carbon", "1 "
                + BuiltInRegistries.ITEM.getKey(carbon.getItem()) + MaterialStackData.describe(carbon));
        snapshot.putString("Mode", mode.name());
        snapshot.putString("Definition", definition.fingerprint().toString());
        return new Contract(definition, snapshot);
    }

    private static Contract single(ItemStack feed, ItemStack carbon, SteelProcess.Plan current) {
        if (current.mode() == SteelProcess.Mode.REDUCTION) return null;
        var products = current.products();
        MaterialLedger alloy = MaterialLedger.EMPTY;
        List<MaterialLedger> other = new ArrayList<>();
        for (var product : products) {
            var ledger = read(product);
            if (ledger.amountsMicrograms().size() == 1 && ledger.amountsMicrograms().containsKey(SteelMaterials.steelLot())) {
                alloy = alloy.plus(ledger);
            } else other.add(ledger);
        }
        if (current.mode() == SteelProcess.Mode.RECASTING && alloy.totalMicrograms() < INGOT) return null;
        List<MaterialLedger> oldOutputs = new ArrayList<>(cast(alloy));
        oldOutputs.addAll(other);
        return contract(feed.copyWithCount(1), carbon.isEmpty() ? carbon : carbon.copyWithCount(1),
                current.mode(), current.definition().input(), oldOutputs);
    }

    private static Contract campaign(ItemStackHandler inventory) {
        var ore = inventory.getStackInSlot(0);
        var charcoal = inventory.getStackInSlot(1);
        if (ore.getCount() < 7 || charcoal.getCount() < 7
                || !SteelCampaign.accepts(0, ore) || !SteelCampaign.accepts(1, charcoal)) return null;
        // Previously finished legacy ingots need a separate inventory conversion. Never relabel their mass.
        for (int slot = 2; slot < inventory.getSlots(); slot++) if (!inventory.getStackInSlot(slot).isEmpty()) return null;
        var reduction = SteelProcess.prepare(ore.copyWithCount(1), charcoal.copyWithCount(1));
        var reduced = reduction.products();
        var current = SteelProcess.prepare(reduced.get(0), reduced.get(3));
        var carburizing = single(reduced.get(0), reduced.get(3), current);
        if (carburizing == null || carburizing.definition.outputs().get(0).totalMicrograms() != INGOT) return null;
        var snapshot = new CompoundTag();
        snapshot.putInt("Charges", 7);
        snapshot.putInt("StepFE", 64);
        snapshot.put("Reduction", reduction.snapshot());
        snapshot.put("Carburizing", carburizing.snapshot);
        long heel = 0;
        int casts = 0, ingots = 7;
        long portion = carburizing.definition.outputs().get(1).totalMicrograms();
        for (int i = 0; i < 7; i++) {
            heel += portion;
            if (heel >= INGOT) {
                var charge = ImpurityMaterials.create(steel(heel));
                var recast = contract(charge, ItemStack.EMPTY, SteelProcess.Mode.RECASTING, steel(heel), cast(steel(heel)));
                snapshot.put("Recast" + (++casts), recast.snapshot);
                ingots += (int) (heel / INGOT);
                heel %= INGOT;
            }
        }
        if (casts != 2 || ingots != 9 || heel != 28_225_806_000L) return null;
        var input = read(ore.copyWithCount(7)).plus(read(charcoal.copyWithCount(7)));
        var outputs = List.of(steel(ingots * INGOT), read(reduced.get(1)).times(7), read(reduced.get(2)).times(7),
                steel(heel), carburizing.definition.outputs().get(2).times(7), carburizing.definition.outputs().get(3).times(7));
        return new Contract(new MaterialProcessDefinition(SteelCampaign.ID, input, outputs,
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, 1600), snapshot);
    }

    static CompoundTag migrate(CompoundTag saved, ItemStackHandler inventory, boolean campaign) {
        if (saved.isEmpty()) return saved;
        Contract legacy;
        MaterialProcessDefinition definition = null;
        CompoundTag snapshot;
        if (campaign) {
            var current = SteelCampaign.prepare(inventory);
            if (current == null || current.matches(saved)) return saved;
            legacy = campaign(inventory);
            snapshot = current.snapshot();
        } else {
            var current = SteelProcess.prepare(inventory.getStackInSlot(0), inventory.getStackInSlot(1));
            if (current == null) return saved;
            legacy = single(inventory.getStackInSlot(0), inventory.getStackInSlot(1), current);
            definition = current.definition();
            snapshot = current.snapshot();
        }
        if (legacy == null || !legacy.matches(saved)) return saved;
        var converted = saved.copy();
        if (campaign) {
            var current = SteelCampaign.prepare(inventory);
            converted.put("Definition", current.definition());
            converted.putInt("Duration", SteelCampaign.DURATION);
        } else {
            converted.put("Definition", definition.fingerprint());
            converted.putInt("Duration", definition.durationTicks());
        }
        converted.put("InputSnapshot", snapshot);
        return converted;
    }
}
