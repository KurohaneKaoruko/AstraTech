package org.astratech.content.steel;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.kiln.KilnStructure;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.structure.StructuralMaterialRatings;
import org.astratech.registry.MaterialBlocks;

/** Early 3x3x3 retort shell with a refractory hot face, gas hood and clear reaction chamber. */
public final class SteelRetortStructure {
    private SteelRetortStructure() { }

    public static ProcessingStructure.Inspection inspect(Level level, BlockPos controller, Direction front) {
        return ProcessingStructure.inspect(level, controller, front, pattern());
    }

    public static List<ProcessingStructure.Requirement> pattern() {
        List<ProcessingStructure.Requirement> pattern = new ArrayList<>();
        for (int y = -1; y <= 1; y++) {
            for (int depth = 0; depth <= 2; depth++) {
                for (int right = -1; right <= 1; right++) {
                    if (y == 0 && right == 0 && depth == 0) {
                        pattern.add(ProcessingStructure.Requirement.block(right, y, depth,
                                SteelContent.STEEL_RETORT.get(), Component.translatable("block.astratech.steel_retort")));
                    } else if (right == 0 && depth == 1 && y == 0) {
                        pattern.add(ProcessingStructure.Requirement.air(right, y, depth));
                    } else if (right == 0 && depth == 1 && y == 1) {
                        pattern.add(ProcessingStructure.Requirement.block(right, y, depth,
                                ChemistryContent.LIME_KILN_GAS_HOOD.get(),
                                Component.translatable("block.astratech.lime_kiln_gas_hood")));
                    } else {
                        pattern.add(new ProcessingStructure.Requirement(new ProcessingStructure.Offset(right, y, depth),
                                state -> state.is(KilnStructure.LININGS)
                                        || state.is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get())
                                        && StructuralMaterialRatings.supports(state, 1_400, 1_000),
                                Component.translatable("block.astratech.kiln_bricks")));
                    }
                }
            }
        }
        return List.copyOf(pattern);
    }
}
