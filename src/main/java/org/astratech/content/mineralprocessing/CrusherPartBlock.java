package org.astratech.content.mineralprocessing;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.astratech.content.processing.WorkshopShapes;

/** Non-directional parts of the hand jaw crusher. */
public final class CrusherPartBlock extends org.astratech.platform.forge.block.Block {
    public CrusherPartBlock(Properties properties) {
        super(properties);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (state.is(MineralProcessingContent.SIZING_SCREEN.get())) return WorkshopShapes.SIZING_SCREEN;
        if (state.is(MineralProcessingContent.FEED_HOPPER.get())) return WorkshopShapes.FEED_HOPPER;
        if (state.is(MineralProcessingContent.CRUSHER_DRIVE.get())) return WorkshopShapes.CRUSHER_DRIVE;
        if (state.is(MineralProcessingContent.FINE_CHUTE.get())) return WorkshopShapes.FINE_CHUTE;
        return WorkshopShapes.COARSE_CHUTE;
    }
}
