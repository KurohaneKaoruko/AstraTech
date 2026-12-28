package org.astratech.content.primitive;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Sustained friction ignition. The target is always re-read from the user's current line of sight. */
public final class FireDrillItem extends Item {
    public static final int IGNITION_TICKS = 100;
    private final Map<Player, Attempt> attempts = new WeakHashMap<>();

    public FireDrillItem(Properties properties) { super(properties); }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (!PrimitiveStartConfig.enabled() || player == null || player.isSpectator()) return InteractionResult.PASS;
        if (!context.getLevel().getBlockState(context.getClickedPos()).is(Blocks.CAMPFIRE)
                || !canIgnite(context.getLevel(), context.getClickedPos())
                || !player.mayUseItemAt(context.getClickedPos(), context.getClickedFace(), context.getItemInHand())) {
            return InteractionResult.PASS;
        }
        if (!context.getLevel().isClientSide) {
            attempts.put(player, new Attempt(context.getClickedPos().immutable(), context.getLevel().dimension(),
                    context.getLevel().getGameTime()));
        }
        player.startUsingItem(context.getHand());
        return InteractionResult.CONSUME;
    }

    @Override
    // The first item-use update can run in the click's own tick; retain 100 full elapsed server ticks.
    public int getUseDuration(ItemStack stack) { return IGNITION_TICKS + 1; }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.BRUSH; }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
        if (!(entity instanceof Player player) || level.isClientSide) return;
        if (!PrimitiveStartConfig.enabled() || target(player, stack) == null) {
            attempts.remove(player);
            player.stopUsingItem();
            return;
        }
        if (remaining > 0 && remaining % 20 == 0) {
            showProgress(player, IGNITION_TICKS - remaining);
        }
    }

    private static void showProgress(Player player, int elapsedTicks) {
        player.displayClientMessage(Component.translatable("message.astratech.fire_drill.progress",
                elapsedTicks / 20, IGNITION_TICKS / 20), true);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!(level instanceof ServerLevel server) || !(entity instanceof Player player)
                || !PrimitiveStartConfig.enabled() || player.getTicksUsingItem() < IGNITION_TICKS) return stack;
        BlockPos pos = target(player, stack);
        Attempt attempt = attempts.remove(player);
        if (attempt == null || server.getGameTime() - attempt.started() < IGNITION_TICKS) return stack;
        if (pos == null) return stack;
        if (server.setBlock(pos, server.getBlockState(pos).setValue(CampfireBlock.LIT, true), 3)) {
            // Normal use ticks end at remaining == 1. Only a successful ignition earns the last second.
            showProgress(player, IGNITION_TICKS);
            server.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.6F, 1.2F);
            server.gameEvent(player, GameEvent.BLOCK_CHANGE, pos);
            player.causeFoodExhaustion(0.5F);
            stack.hurtAndBreak(1, player, owner -> owner.broadcastBreakEvent(owner.getUsedItemHand()));
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remaining) {
        if (!level.isClientSide && entity instanceof Player player) attempts.remove(player);
    }

    public static boolean canIgnite(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.is(Blocks.CAMPFIRE) && !state.getValue(CampfireBlock.LIT)
                && !state.getValue(CampfireBlock.WATERLOGGED) && !level.isRainingAt(pos.above());
    }

    private BlockPos target(Player player, ItemStack stack) {
        if (player.isSpectator() || !player.isUsingItem() || player.getUseItem() != stack) return null;
        Attempt attempt = attempts.get(player);
        if (attempt == null || !player.level().dimension().equals(attempt.dimension())) return null;
        HitResult hit = player.pick(4.5, 0, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK
                || !block.getBlockPos().equals(attempt.pos()) || !player.level().mayInteract(player, block.getBlockPos())
                || !canIgnite(player.level(), block.getBlockPos())
                || !player.mayUseItemAt(block.getBlockPos(), block.getDirection(), stack)) return null;
        return block.getBlockPos();
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.astratech.fire_drill"));
    }

    private record Attempt(BlockPos pos, net.minecraft.resources.ResourceKey<Level> dimension, long started) { }
}
