package org.astratech.content.batteries;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.astratech.content.ceramics.CeramicsContent;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingStructure.Requirement;

/** Open iron frame, an insulating support and an observation cover around the installed cell. */
public final class BatteryRackStructure {
    private BatteryRackStructure() { }

    public static List<Requirement> requirements() {
        var parts = new ArrayList<Requirement>();
        for (int x : new int[] {-1, 1}) for (int y = 0; y <= 1; y++) for (int z = 0; z <= 1; z++) {
            parts.add(Requirement.block(x, y, z, Blocks.IRON_BARS, Blocks.IRON_BARS.getName()));
        }
        var support = CeramicsContent.MULLITE_BRICKS.get();
        parts.add(Requirement.block(0, 0, 1, support, support.getName()));
        parts.add(Requirement.block(0, 1, 1, Blocks.GLASS, Blocks.GLASS.getName()));
        parts.add(Requirement.air(0, 1, 0));
        return List.copyOf(parts);
    }

    public static ProcessingStructure.Inspection inspect(Level level, BlockPos pos, Direction facing) {
        return ProcessingStructure.inspect(level, pos, facing, requirements());
    }
}
