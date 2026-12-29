package org.astratech.content.ceramics;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import org.astratech.platform.forge.block.BaseEntityBlock;
import org.astratech.platform.forge.block.ItemInteractionResult;

public final class CeramicWorkshopBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final MapCodec<CeramicWorkshopBlock> CODEC = simpleCodec(CeramicWorkshopBlock::new);
    private CeramicWorkshopBlock(Properties properties) { super(properties); }
    public CeramicWorkshopBlock() { this(Properties.of().strength(2.5F, 6).sound(SoundType.STONE).noOcclusion().pushReaction(PushReaction.BLOCK)); }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override public BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override public BlockState mirror(BlockState state, Mirror mirror) { return rotate(state, mirror.getRotation(state.getValue(FACING))); }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new CeramicWorkshopEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level world, BlockState state, BlockEntityType<T> type) {
        return world.isClientSide ? null : createTickerHelper(type, CeramicsContent.ENTITY.get(), CeramicWorkshopEntity::tick);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack held, BlockState state, Level world, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (held.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!world.isClientSide && world.getBlockEntity(pos) instanceof CeramicWorkshopEntity entity) entity.interact(player, held);
        return ItemInteractionResult.sidedSuccess(world.isClientSide);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level world, BlockPos pos, Player player, BlockHitResult hit) {
        if (!world.isClientSide && world.getBlockEntity(pos) instanceof CeramicWorkshopEntity entity) entity.interact(player, ItemStack.EMPTY);
        return InteractionResult.sidedSuccess(world.isClientSide);
    }
    @Override public void onRemove(BlockState state, Level world, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && world.getBlockEntity(pos) instanceof CeramicWorkshopEntity entity) entity.recoverOnRemoval();
        super.onRemove(state, world, pos, next, moving);
    }
    @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.BlockGetter context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable(getDescriptionId() + ".help"));
        lines.add(Component.translatable("tooltip.astratech.ceramics.structure"));
        lines.add(Component.translatable("tooltip.astratech.ceramics."
                + (this == CeramicsContent.KILN.get() ? "kiln" : "washer") + ".structure"));
        lines.add(Component.translatable("tooltip.astratech.ceramics.controls"));
    }
}
