package org.astratech.content.standardization;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import org.astratech.platform.forge.block.ItemInteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class PortioningHeadBlock extends org.astratech.platform.forge.block.Block {
    private static final VoxelShape SHAPE = Shapes.or(box(1, 0, 1, 15, 2, 15), box(5, 2, 5, 11, 5, 11),
            box(3, 5, 3, 13, 12, 13), box(1, 12, 1, 15, 14, 15), box(0, 14, 0, 16, 16, 16),
            box(1, 2, 1, 3, 12, 3), box(1, 2, 13, 3, 12, 15), box(13, 2, 1, 15, 12, 3), box(13, 2, 13, 15, 12, 15));

    public PortioningHeadBlock(Properties properties) { super(properties); }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return SHAPE; }
    @Override protected ItemInteractionResult useItemOn(ItemStack held, BlockState state, Level world, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        if (held.getItem() instanceof BlockItem) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (!world.isClientSide) {
            if (world.getBlockEntity(pos.below()) instanceof ProcessScaleEntity scale) scale.select(player, held);
            else player.displayClientMessage(Component.translatable("tooltip.astratech.scale.head"), true);
        }
        return ItemInteractionResult.sidedSuccess(world.isClientSide);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level world, BlockPos pos, Player player, BlockHitResult hit) {
        if (!world.isClientSide) {
            if (world.getBlockEntity(pos.below()) instanceof ProcessScaleEntity scale) scale.select(player);
            else player.displayClientMessage(Component.translatable("tooltip.astratech.scale.head"), true);
        }
        return InteractionResult.sidedSuccess(world.isClientSide);
    }

    @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.BlockGetter context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.astratech.scale.head"));
        tooltip.add(Component.translatable("tooltip.astratech.scale.reverse"));
        tooltip.add(Component.translatable("tooltip.astratech.scale.sample"));
        tooltip.add(Component.translatable("tooltip.astratech.scale.shaft"));
        tooltip.add(Component.translatable("tooltip.astratech.scale.outlets"));
    }
}
