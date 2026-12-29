package org.astratech.content.electricgrid;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.block.BaseEntityBlock;
import org.astratech.platform.forge.block.ItemInteractionResult;

public final class EnergyLinkBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    private static final MapCodec<EnergyLinkBlock> CODEC = simpleCodec(EnergyLinkBlock::new);
    private EnergyLinkBlock(Properties properties) { super(properties); }
    public EnergyLinkBlock() {
        this(Properties.of().strength(1.5F, 4).sound(SoundType.STONE).noOcclusion().pushReaction(PushReaction.BLOCK));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite());
    }
    @Override public BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override public BlockState mirror(BlockState state, Mirror mirror) { return rotate(state, mirror.getRotation(state.getValue(FACING))); }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public VoxelShape getShape(BlockState state, BlockGetter context, BlockPos pos, CollisionContext collision) {
        return Block.box(2, 2, 2, 14, 14, 14);
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new EnergyLinkEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level world, BlockState state, BlockEntityType<T> type) {
        return world.isClientSide ? null : createTickerHelper(type, ElectricGridContent.ENTITY.get(), EnergyLinkEntity::tick);
    }
    private void interact(ItemStack held, Level world, BlockPos pos, Player player, BlockHitResult hit) {
        if (world.isClientSide || !(world.getBlockEntity(pos) instanceof EnergyLinkEntity entity)) return;
        if (held.is(Items.STICK) && MaterialProfiles.isUnmodifiedFeed(held)) entity.turn(hit.getDirection());
        entity.show(player);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack held, BlockState state, Level world, BlockPos pos, Player player,
                                                       InteractionHand hand, BlockHitResult hit) {
        if (held.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!held.is(Items.STICK)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        interact(held, world, pos, player, hit); return ItemInteractionResult.sidedSuccess(world.isClientSide);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level world, BlockPos pos, Player player, BlockHitResult hit) {
        interact(ItemStack.EMPTY, world, pos, player, hit); return InteractionResult.sidedSuccess(world.isClientSide);
    }
    @Override public void onRemove(BlockState state, Level world, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && world.getBlockEntity(pos) instanceof EnergyLinkEntity entity) entity.recover();
        super.onRemove(state, world, pos, next, moving);
    }
    @Override public void appendHoverText(ItemStack stack, BlockGetter context, List<Component> lines, TooltipFlag flags) {
        lines.add(Component.translatable(getDescriptionId() + ".help"));
        lines.add(Component.translatable("tooltip.astratech.grid.capacity", EnergyLinkEntity.CAPACITY, EnergyLinkEntity.RATE));
        lines.add(Component.translatable("tooltip.astratech.grid.loss"));
        lines.add(Component.translatable("tooltip.astratech.grid.turn"));
    }
}
