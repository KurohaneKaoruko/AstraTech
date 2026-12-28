package org.astratech.content.steampower;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingStructure.Requirement;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** The actuator faces the shaft. The heated boiler and open-air condenser extend behind it. */
public final class SteamEngineStructure {
    private SteamEngineStructure() { }

    public static List<Requirement> requirements() {
        return List.of(
                Requirement.block(0, -1, 1, ModContent.KILN_BRICKS.get(), Component.translatable("block.astratech.kiln_bricks")),
                Requirement.block(0, -1, 2, ModContent.KILN_BRICKS.get(), Component.translatable("block.astratech.kiln_bricks")),
                Requirement.block(0, 0, 1, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get(), Component.translatable("block.astratech.steel_structure_block")),
                Requirement.block(0, 1, 1, ModContent.KILN_BRICKS.get(), Component.translatable("block.astratech.kiln_bricks")),
                Requirement.block(0, 0, 2, Blocks.CAULDRON, Component.translatable("block.minecraft.cauldron")),
                Requirement.air(0, 1, 2));
    }

    public static ProcessingStructure.Inspection inspect(Level level, BlockPos controller, Direction facing) {
        return ProcessingStructure.inspect(level, controller, facing, requirements());
    }
}
