package org.astratech.content.primitive;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;

/** Finite collection: a source block is removed before any reward; no permanent per-position harvest flag. */
public final class PrimitiveGathering {
    private PrimitiveGathering() { }

    public static void onGather(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (!PrimitiveStartConfig.appliesTo(player) || event.getHand() != InteractionHand.MAIN_HAND
                || event.isCanceled() || event.getUseBlock() == Event.Result.DENY || event.getUseItem() == Event.Result.DENY
                || !player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()) return;
        var level = event.getLevel();
        var pos = event.getPos();
        ItemStack reward = reward(level.getBlockState(pos));
        if (reward.isEmpty() || !level.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, event.getFace(), ItemStack.EMPTY)) return;
        event.setUseBlock(Event.Result.DENY);
        event.setUseItem(Event.Result.DENY);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
        if (level.isClientSide) return;
        if (net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos,
                level.getBlockState(pos), player))) return;
        if (!level.removeBlock(pos, false)) return;
        give(player, reward);
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.astratech.primitive.gathered", reward.getCount(), reward.getHoverName()), true);
        player.causeFoodExhaustion(0.05F);
    }

    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        if (blocked(event.getEntity(), event.getState())) event.setNewSpeed(0);
    }

    public static void onBreak(BlockEvent.BreakEvent event) {
        if (blocked(event.getPlayer(), event.getState())) event.setCanceled(true);
    }

    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (!blocked(event.getEntity(), event.getLevel().getBlockState(event.getPos()))) return;
        event.setCanceled(true);
        if (!event.getLevel().isClientSide) {
            event.getEntity().displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.astratech.primitive.needs_axe",
                    net.minecraft.network.chat.Component.keybind("key.astratech.open_technology_guide")), true);
        }
    }

    private static boolean blocked(Player player, BlockState state) {
        return PrimitiveStartConfig.appliesTo(player) && state.is(BlockTags.LOGS)
                && !player.getMainHandItem().canPerformAction(ToolActions.AXE_DIG);
    }

    private static ItemStack reward(BlockState state) {
        if (state.is(Blocks.GRAVEL)) return new ItemStack(PrimitiveStartContent.KNAPPING_CORE.get(), 4);
        if (state.is(Blocks.GRASS) || state.is(Blocks.FERN) || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.LARGE_FERN)) return new ItemStack(PrimitiveStartContent.PLANT_FIBRE.get(), 2);
        if (state.is(BlockTags.LEAVES)) return new ItemStack(Items.STICK);
        return ItemStack.EMPTY;
    }

    public static void give(Player player, ItemStack stack) {
        if (!player.addItem(stack)) player.drop(stack, false);
    }
}
