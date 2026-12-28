package org.astratech.content.waterpurification;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.MassDisplay;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialStackData;

/** Read the sealed sample, never resample the water source on hover. */
public final class WaterBatchReadout {
    public enum Result { OTHER, VALID, QUARANTINED }

    private WaterBatchReadout() { }

    public static Component sample(NaturalWaterBatch batch) {
        return Component.translatable("message.astratech.water.sample",
                batch.inputMapping().densityKilogramsPerCubicMeter().toPlainString(),
                MassDisplay.exact(mass(batch, WaterPurificationMaterials.HALITE) / batch.inputMillibuckets()),
                MassDisplay.exact(mass(batch, WaterPurificationMaterials.CALCITE) / batch.inputMillibuckets()));
    }

    private static long mass(NaturalWaterBatch batch, MaterialIdentity identity) {
        return batch.sourceLot().constituents().amountsMicrograms().entrySet().stream()
                .filter(entry -> entry.getKey().identity().equals(identity)).mapToLong(entry -> entry.getValue()).sum();
    }

    public static Result append(ItemStack stack, List<Component> lines, boolean detailed) {
        var data = MaterialStackData.customData(stack);
        if (!data.contains("WaterPacketVersion") && !data.contains("NaturalWaterBatch")
                && !data.contains("QuarantinedMineralSpring")) return Result.OTHER;
        NaturalWaterBatch batch;
        try {
            batch = WaterBatchPackets.require(stack.copyWithCount(1));
        } catch (RuntimeException invalid) {
            lines.add(Component.translatable("message.astratech.water.quarantined").withStyle(ChatFormatting.RED));
            return Result.QUARANTINED;
        }
        lines.add(Component.translatable("tooltip.astratech.water.packet", batch.inputMillibuckets(),
                MassDisplay.format(batch.inputLedger().totalMicrograms(), detailed)).withStyle(ChatFormatting.AQUA));
        if (detailed) {
            lines.add(Component.translatable("tooltip.astratech.water.reference",
                    batch.inputMapping().densityKilogramsPerCubicMeter().toPlainString()).withStyle(ChatFormatting.GRAY));
            constituent(lines, "H₂O", mass(batch, WaterPurificationMaterials.WATER));
            constituent(lines, "NaCl", mass(batch, WaterPurificationMaterials.HALITE));
            constituent(lines, "CaCO₃", mass(batch, WaterPurificationMaterials.CALCITE));
            if (stack.getCount() > 1) {
                lines.add(Component.translatable("tooltip.astratech.mass.total", MassDisplay.exact(
                        Math.multiplyExact(batch.inputLedger().totalMicrograms(), stack.getCount()))));
            }
        }
        return Result.VALID;
    }

    private static void constituent(List<Component> lines, String formula, long mass) {
        lines.add(Component.translatable("tooltip.astratech.water.constituents", formula, MassDisplay.exact(mass))
                .withStyle(ChatFormatting.GRAY));
    }
}
