package org.astratech.content.silicon;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.registry.MaterialBlocks;

/** 3x3x3 shell: 24 hot-face blocks, one front controller, one gas hood and one clear reaction chamber. */
public final class SiliconFurnaceStructure {
    private SiliconFurnaceStructure() { }

    public static ProcessingStructure.Inspection inspect(Level level, BlockPos controller, Direction front) {
        return ProcessingStructure.inspect(level, controller, front, pattern());
    }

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
