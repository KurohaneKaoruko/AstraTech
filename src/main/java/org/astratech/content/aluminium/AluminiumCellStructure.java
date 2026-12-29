package org.astratech.content.aluminium;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.content.ceramics.CeramicsContent;
import org.astratech.content.electricgrid.ElectricGridContent;
import org.astratech.content.electricgrid.EnergyLinkBlock;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingStructure.Requirement;

/** A five-wide, three-deep pot with carbon cathodes, a refractory perimeter and a collection hood. */
public final class AluminiumCellStructure {
    private AluminiumCellStructure() { }
    public static List<Requirement> requirements(Direction facing) {
        var parts = new ArrayList<Requirement>();
        Block brick = CeramicsContent.MULLITE_BRICKS.get();
        for (int x = -2; x <= 2; x++) for (int z = 0; z <= 2; z++) {
            Block bottom = z == 1 && Math.abs(x) < 2 ? AluminiumContent.CATHODE_LINING.get() : brick;
            parts.add(Requirement.block(x, -1, z, bottom, bottom.getName()));
            if (z == 0 && x == 0) continue;
            if (z == 0 && Math.abs(x) == 1) {
                Direction output = x < 0 ? facing.getClockWise() : facing.getCounterClockWise();
                parts.add(new Requirement(new ProcessingStructure.Offset(x, 0, z),
                        state -> state.is(ElectricGridContent.CONDUIT.get()) && state.getValue(EnergyLinkBlock.FACING) == output,
                        Component.translatable("message.astratech.aluminium.copper_input")));
                continue;
            }
            parts.add(z == 1 && Math.abs(x) < 2 ? Requirement.air(x, 0, z) : Requirement.block(x, 0, z, brick, brick.getName()));
        }
        parts.add(Requirement.block(0, 1, 1, AluminiumContent.HOOD.get(), AluminiumContent.HOOD.get().getName()));
        parts.add(Requirement.air(0, 2, 1));
        return List.copyOf(parts);
    }
    public static ProcessingStructure.Inspection inspect(Level level, BlockPos pos, Direction facing) {
        return ProcessingStructure.inspect(level, pos, facing, requirements(facing));
    }
}
