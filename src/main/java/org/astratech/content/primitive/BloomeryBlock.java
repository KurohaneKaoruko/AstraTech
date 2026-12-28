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

public final class BloomeryBlock extends BaseEntityBlock {
    static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 15);
    private static final VoxelShape SHAPE = net.minecraft.world.phys.shapes.Shapes.or(
            box(0, 0, 0, 16, 2, 16), box(0, 2, 3, 12, 15, 15), box(11, 2, 0, 16, 6.5, 5));

    BloomeryBlock() {
        super(Properties.of().mapColor(MapColor.STONE).strength(1.6F).sound(SoundType.STONE).noOcclusion()
                .lightLevel(state -> switch (state.getValue(STAGE)) {
                    case 5, 12 -> 12;
                    case 6, 7, 8, 14 -> 7;
                    default -> 0;
                }));
        registerDefaultState(stateDefinition.any().setValue(STAGE, 0));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(STAGE); }
    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new BloomeryEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, PrimitiveStartContent.BLOOMERY_ENTITY.get(),
                (world, pos, current, bloomery) -> bloomery.tick());
    }

    @Override public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                            InteractionHand hand, BlockHitResult hit) {
        if (player.isSpectator() || hand != InteractionHand.MAIN_HAND || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, hit.getDirection(), player.getMainHandItem())) return InteractionResult.PASS;
        if (!PrimitiveStartConfig.enabled() && !player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof BloomeryEntity bloomery)) return InteractionResult.PASS;
        return bloomery.interact(player) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && !level.isClientSide && level.getBlockEntity(pos) instanceof BloomeryEntity bloomery) {
            for (var stack : bloomery.drain()) popResource(level, pos, stack);
        }
        super.onRemove(state, level, pos, next, moving);
    }

    @Override public void appendHoverText(ItemStack stack, BlockGetter level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.astratech.clay_bloomery"));
        lines.add(Component.translatable("tooltip.astratech.clay_bloomery.shape"));
    }
}
