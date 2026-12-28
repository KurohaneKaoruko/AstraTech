package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class PotteryHearthBlock extends BaseEntityBlock {
    static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 41);
    private static final VoxelShape BASE = box(0, 0, 0, 16, 4, 16);
    private static final VoxelShape LOADED = box(0, 0, 0, 16, 13, 16);

    PotteryHearthBlock() {
        super(Properties.of().mapColor(MapColor.STONE).strength(1.1F).sound(SoundType.STONE).noOcclusion());
        registerDefaultState(stateDefinition.any().setValue(STAGE, 0));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(STAGE); }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return state.getValue(STAGE) == 0 ? BASE : LOADED;
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new PotteryHearthEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, PrimitiveStartContent.HEARTH_ENTITY.get(),
                (world, pos, current, hearth) -> hearth.tick());
    }

    @Override public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                            InteractionHand hand, BlockHitResult hit) {
        if (player.isSpectator() || hand != InteractionHand.MAIN_HAND || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, hit.getDirection(), player.getMainHandItem())) return InteractionResult.PASS;
        if (!PrimitiveStartConfig.enabled() && !player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof PotteryHearthEntity hearth)) return InteractionResult.PASS;
        return hearth.interact(player) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && !level.isClientSide && level.getBlockEntity(pos) instanceof PotteryHearthEntity hearth) {
            for (var stack : hearth.drain()) popResource(level, pos, stack);
        }
        super.onRemove(state, level, pos, next, moving);
    }

    @Override public void appendHoverText(ItemStack stack, BlockGetter level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.astratech.pottery_hearth"));
        lines.add(Component.translatable("tooltip.astratech.pottery_hearth.shape"));
    }
}
