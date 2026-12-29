package org.astratech.content.ceramics;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.kiln.KilnStructure;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingStructure.Requirement;

public final class CeramicWorkshopStructure {
    private CeramicWorkshopStructure() { }
    public static List<Requirement> parts(boolean heated) {
        var parts = new ArrayList<Requirement>();
        if (!heated) {
            parts.add(part(-1, 0, 0, MineralProcessingContent.FINE_CHUTE.get()));
            parts.add(part(1, 0, 0, MineralProcessingContent.COARSE_CHUTE.get()));
            parts.add(part(0, 1, 0, MineralProcessingContent.SIZING_SCREEN.get()));
            parts.add(part(0, 0, 1, Blocks.BARREL));
            parts.add(part(-1, 0, 1, Blocks.BARREL));
            parts.add(part(1, 0, 1, Blocks.BARREL));
            for (int x = -1; x <= 1; x++) for (int z = 0; z <= 1; z++)
                parts.add(new Requirement(new ProcessingStructure.Offset(x, -1, z),
                        state -> state.is(Blocks.COBBLESTONE) || state.is(Blocks.STONE),
                        Component.translatable("block.minecraft.cobblestone")));
            // The back is occupied by a settling barrel. Shaft work enters through the open front.
            return List.copyOf(parts);
        }
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) for (int z = 0; z <= 2; z++) {
            if (x == 0 && y == 0 && z == 0) continue;
            if (x == 0 && z == 1 && y >= 0) {
                parts.add(y == 0 ? Requirement.air(x, y, z) : part(x, y, z, ChemistryContent.LIME_KILN_GAS_HOOD.get()));
            } else parts.add(Requirement.tag(x, y, z, KilnStructure.LININGS,
                    Component.translatable("block.astratech.kiln_bricks")));
        }
        return List.copyOf(parts);
    }
    private static Requirement part(int x, int y, int z, Block block) {
        return Requirement.block(x, y, z, block, block.getName());
    }
    public static ProcessingStructure.Inspection inspect(Level level, BlockPos pos, Direction front, boolean heated) {
        return ProcessingStructure.inspect(level, pos, front, parts(heated));
    }
}
