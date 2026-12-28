package org.astratech.content.tinbronze;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.registry.MaterialBlocks;
import org.astratech.content.kiln.KilnStructure;

/** 3x3x3 shell: 24 hot-face blocks, one front controller, one gas hood and one clear reaction chamber. */
public final class MetallurgicalRetortStructure {
    private MetallurgicalRetortStructure() { }

    public static ProcessingStructure.Inspection inspect(Level level, BlockPos controller, Direction front) {
        return ProcessingStructure.inspect(level, controller, front, pattern());
    }

    public static List<ProcessingStructure.Requirement> pattern() {
        List<ProcessingStructure.Requirement> pattern = new ArrayList<>();
        for (int y = -1; y <= 1; y++) {
            for (int depth = 0; depth <= 2; depth++) {
                for (int right = -1; right <= 1; right++) {
                    if (y == 0 && right == 0 && depth == 0) {
                        pattern.add(ProcessingStructure.Requirement.block(right, y, depth, TinBronzeContent.METALLURGICAL_RETORT.get(),
                                Component.translatable("block.astratech.metallurgical_retort")));
                    } else if (right == 0 && depth == 1 && y == 0) {
                        pattern.add(ProcessingStructure.Requirement.air(right, y, depth));
                    } else if (right == 0 && depth == 1 && y == 1) {
                        pattern.add(ProcessingStructure.Requirement.block(right, y, depth, ChemistryContent.LIME_KILN_GAS_HOOD.get(),
                                Component.translatable("block.astratech.lime_kiln_gas_hood")));
                    } else {
                        // Existing explicitly approved kiln lining tag is the early survival bootstrap.
                        // Generic steel alternatives must additionally satisfy the actual 1400/1000 rating.
                        pattern.add(new ProcessingStructure.Requirement(new ProcessingStructure.Offset(right, y, depth),
                                state -> state.is(KilnStructure.LININGS)
                                        || state.is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get())
                                        && org.astratech.content.structure.StructuralMaterialRatings.supports(state, 1_400, 1_000),
                                Component.translatable("block.astratech.kiln_bricks")));
                    }
                }
            }
        }
        return List.copyOf(pattern);
    }
}
