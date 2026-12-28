package org.astratech.content.waterpurification;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.astratech.platform.forge.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** A real standalone evaporator/condenser; the large train remains a separate future structure. */
public final class WaterPurificationBlock extends WaterMachineBlock {
    public static final MapCodec<WaterPurificationBlock> CODEC = simpleCodec(WaterPurificationBlock::new);

    public WaterPurificationBlock(Properties properties) { super(properties); }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WaterPurificationBlockEntity(pos, state);
    }
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, WaterPurificationContent.PURIFIER_ENTITY.get(),
                WaterPurificationBlockEntity::serverTick);
    }
}
