package org.astratech.content.chemistry;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.astratech.content.processing.WorkshopShapes;

final class LimeKilnGasHoodBlock extends org.astratech.platform.forge.block.Block {
    LimeKilnGasHoodBlock(Properties properties) {
        super(properties);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return WorkshopShapes.LIME_KILN_GAS_HOOD;
    }
}
