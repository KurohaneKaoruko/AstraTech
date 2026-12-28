package org.astratech.content.waterpurification;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import org.astratech.platform.forge.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class WaterBatchTankBlock extends WaterMachineBlock {
    public static final MapCodec<WaterBatchTankBlock> CODEC = simpleCodec(WaterBatchTankBlock::new);

    public WaterBatchTankBlock(Properties properties) { super(properties); }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WaterBatchTankBlockEntity(pos, state);
    }
}
