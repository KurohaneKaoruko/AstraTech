package org.astratech.content.silicon;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingStructure.Inspection;
import org.astratech.content.processing.SealedFurnaceChamber;
import org.astratech.registry.MaterialBlocks;

/** A single connected, one-block-high reaction space with a continuous refractory envelope. */
public final class SiliconFurnaceStructure {
    private static final SealedFurnaceChamber CHAMBER = new SealedFurnaceChamber(
            () -> SiliconContent.FURNACE.get(), SealedFurnaceChamber.Port.SIDE,
            () -> MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get(),
            Optional.of(new ProcessingStructure.RatingRequirement(2_000, 100)));

    private SiliconFurnaceStructure() { }

    public static Inspection inspect(Level level, BlockPos controller, Direction front) {
        return CHAMBER.inspect(level, controller, front);
    }

    /** Minimal construction example for existing callers. Runtime inspection discovers the actual chamber. */
    public static List<ProcessingStructure.Requirement> pattern() {
        List<ProcessingStructure.Requirement> pattern = new ArrayList<>();
        for (int y = -1; y <= 1; y++) {
            for (int depth = 0; depth <= 2; depth++) {
                for (int right = -1; right <= 1; right++) {
                    if (y == 0 && right == 0 && depth == 0) {
                        pattern.add(ProcessingStructure.Requirement.block(right, y, depth, SiliconContent.FURNACE.get(),
                                Component.translatable("block.astratech.silicon_reduction_furnace")));
                    } else if (right == 0 && depth == 1 && y == 0) {
                        pattern.add(ProcessingStructure.Requirement.air(right, y, depth));
                    } else if (right == 0 && depth == 1 && y == 1) {
                        pattern.add(ProcessingStructure.Requirement.block(right, y, depth, ChemistryContent.LIME_KILN_GAS_HOOD.get(),
                                Component.translatable("block.astratech.lime_kiln_gas_hood")));
                    } else {
                        pattern.add(ProcessingStructure.Requirement.blockRated(right, y, depth,
                                MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get(),
                                Component.translatable("block.astratech.high_strength_structure_block"), 2_000, 100));
                    }
                }
            }
        }
        return List.copyOf(pattern);
    }
}
