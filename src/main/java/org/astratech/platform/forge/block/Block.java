package org.astratech.platform.forge.block;

import com.mojang.serialization.MapCodec;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.BlockHitResult;

/** Shared adapter for block hooks added after the Forge 1.20.1 API line. */
public class Block extends net.minecraft.world.level.block.Block {
    public Block(Properties properties) {
        super(properties);
    }

    protected MapCodec<? extends Block> codec() {
        return MapCodec.unit(null);
    }

    protected static <T extends Block> MapCodec<T> simpleCodec(
            Function<BlockBehaviour.Properties, T> ignoredFactory) {
        return MapCodec.unit(null);
    }

    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                               Player player, InteractionHand hand, BlockHitResult hit) {
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) return useWithoutItem(state, level, pos, player, hit);
        ItemInteractionResult result = useItemOn(held, state, level, pos, player, hand, hit);
        if (result.invokesEmptyHandBehavior()) return useWithoutItem(state, level, pos, player, hit);
        return result.result();
    }
}
