package org.astratech.content.waterpurification;


import org.astratech.material.MaterialStackData;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialIdentity;

/** Player-visible readings use the persisted lot; opening a tooltip never samples a source. */
public final class WaterBatchReadout {
    private WaterBatchReadout() {
    }

    public static Component sample(NaturalWaterBatch batch) {
        return Component.translatable("message.astratech.water.sample", batch.sourceProfile().toString(),
                batch.sourceProfileVersion(), batch.inputMapping().densityKilogramsPerCubicMeter().toPlainString(),
                mass(batch, WaterPurificationMaterials.HALITE) / batch.inputMillibuckets(),
                mass(batch, WaterPurificationMaterials.CALCITE) / batch.inputMillibuckets());
    }

    private static long mass(NaturalWaterBatch batch, MaterialIdentity identity) {
        return batch.sourceLot().constituents().amountsMicrograms().entrySet().stream()
                .filter(entry -> entry.getKey().identity().equals(identity)).mapToLong(entry -> entry.getValue()).sum();
    }

    public static void tooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || !ImpurityMaterials.isImpurity(stack.getItem()) || !MaterialStackData.hasCustomData(stack)) return;
        if (!WaterBatchPackets.valid(stack)) {
            var data = MaterialStackData.customData(stack);
            if (data.contains("WaterPacketVersion") || data.contains("NaturalWaterBatch") || data.contains("QuarantinedMineralSpring")) {
                event.getToolTip().add(Component.translatable("message.astratech.water.quarantined"));
            }
            return;
        }
        NaturalWaterBatch batch = WaterBatchPackets.require(stack.copyWithCount(1));
        // The generic tooltip intentionally cannot strip the provenance sidecar; this water reader validates both copies.
        event.getToolTip().removeIf(line -> line.getContents() instanceof TranslatableContents contents
                && contents.getKey().equals("tooltip.astratech.mass.unknown"));
        event.getToolTip().add(sample(batch));
        event.getToolTip().add(Component.translatable("tooltip.astratech.water.packet", batch.inputMillibuckets(),
                batch.inputLedger().totalMicrograms(), stack.getCount()));
        event.getToolTip().add(Component.translatable("tooltip.astratech.water.constituents",
                mass(batch, WaterPurificationMaterials.WATER), mass(batch, WaterPurificationMaterials.HALITE),
                mass(batch, WaterPurificationMaterials.CALCITE)));
        event.getToolTip().add(Component.translatable("tooltip.astratech.water.reference"));
    }
}
