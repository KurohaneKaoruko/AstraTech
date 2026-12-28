package org.astratech.content.precision;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.astratech.platform.forge.block.BaseEntityBlock;

public final class PhotoRelayBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty INSTALLED = BooleanProperty.create("installed");
    public static final IntegerProperty POWER = BlockStateProperties.POWER;
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 8, 16);

    PhotoRelayBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(INSTALLED, false).setValue(POWER, 0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, INSTALLED, POWER);
    }
    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return SHAPE; }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override public BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override public BlockState mirror(BlockState state, Mirror mirror) { return rotate(state, mirror.getRotation(state.getValue(FACING))); }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new PhotoRelayEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, PrecisionContent.RELAY_ENTITY.get(), (world, pos, block, be) -> {
            if ((world.getGameTime() + pos.asLong()) % 4 == 0) be.sample();
        });
    }
    @Override public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (player.isSpectator()) return InteractionResult.PASS;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PhotoRelayEntity be && player.isAlive()
                && player.level() == level && player.distanceToSqr(pos.getCenter()) <= 64) {
            ItemStack held = player.getItemInHand(hand);
            if (held.isEmpty() && player.isShiftKeyDown()) {
                ItemStack result = be.eject();
                if (!result.isEmpty() && !player.addItem(result) && !result.isEmpty()) player.drop(result, false);
            } else if (!held.isEmpty()) {
                if (!be.install(player.getAbilities().instabuild ? held.copy() : held))
                    player.displayClientMessage(Component.translatable("precision.astratech.relay.insert"), true);
            } else {
                be.sample();
                player.displayClientMessage(be.array().isEmpty() ? Component.translatable("precision.astratech.relay.empty")
                        : Component.translatable("precision.astratech.relay.power", be.getBlockState().getValue(POWER)), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override public boolean isSignalSource(BlockState state) { return true; }
    @Override public int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        // Minecraft queries from the neighbour toward this relay. Only the rear contact is live.
        return state.getValue(INSTALLED) && side == state.getValue(FACING) ? state.getValue(POWER) : 0;
    }
    @Override public int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return getSignal(state, level, pos, side);
    }
    @Override public boolean canConnectRedstone(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return side == state.getValue(FACING).getOpposite();
    }
    @Override public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) { return List.of(); }
    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!state.is(next.getBlock()) && level.getBlockEntity(pos) instanceof PhotoRelayEntity be) be.release();
        super.onRemove(state, level, pos, next, moving);
    }
    @Override public void appendHoverText(ItemStack stack, BlockGetter context, List<Component> lines, TooltipFlag flags) {
        lines.add(Component.translatable("tooltip.astratech.photo_relay"));
        lines.add(Component.translatable("tooltip.astratech.photo_relay.eject"));
    }
}
