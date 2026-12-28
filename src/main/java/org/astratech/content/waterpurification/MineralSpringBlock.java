package org.astratech.content.waterpurification;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import org.astratech.platform.forge.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class MineralSpringBlock extends WaterMachineBlock {
    public static final MapCodec<MineralSpringBlock> CODEC = simpleCodec(MineralSpringBlock::new);

    public MineralSpringBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MineralSpringBlockEntity(pos, state);
    }
}
