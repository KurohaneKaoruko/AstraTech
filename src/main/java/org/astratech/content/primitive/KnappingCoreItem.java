package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.astratech.material.MaterialProfiles;

/** A second core is the hammerstone; the clicked solid rock supports the working core. */
public final class KnappingCoreItem extends Item {
    private static final String STROKES = "AstraTechKnappingStrokes";
    private static final int REQUIRED_STROKES = 4;

    public KnappingCoreItem(Properties properties) { super(properties); }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var stack = context.getItemInHand();
        if (!PrimitiveStartConfig.enabled() || player == null || player.isSpectator()
                || context.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || !validCore(stack) || !player.getOffhandItem().is(this)
                || !MaterialProfiles.isUnmodifiedFeed(player.getOffhandItem())
                || !context.getLevel().getBlockState(context.getClickedPos()).is(BlockTags.BASE_STONE_OVERWORLD)
                || !context.getLevel().mayInteract(player, context.getClickedPos())
                || !player.mayUseItemAt(context.getClickedPos(), context.getClickedFace(), stack)) return InteractionResult.PASS;
        if (player.getCooldowns().isOnCooldown(this)) return InteractionResult.FAIL;
        if (context.getLevel().isClientSide) return InteractionResult.SUCCESS;
        int strokes = stack.hasTag() ? stack.getTag().getInt(STROKES) : 0;
        strokes++;
        player.getCooldowns().addCooldown(this, 8);
        context.getLevel().playSound(null, context.getClickedPos(), SoundEvents.STONE_HIT, SoundSource.PLAYERS, 0.7F, 1.1F);
        if (strokes < REQUIRED_STROKES) {
            stack.getOrCreateTag().putInt(STROKES, strokes);
            player.displayClientMessage(Component.translatable("message.astratech.primitive.knapping", strokes, REQUIRED_STROKES), true);
            return InteractionResult.CONSUME;
        }
        stack.removeTagKey(STROKES);
        if (!player.isCreative()) stack.shrink(1);
        PrimitiveGathering.give(player, new ItemStack(PrimitiveStartContent.STONE_CUTTING_EDGE.get()));
        PrimitiveGathering.give(player, new ItemStack(PrimitiveStartContent.STONE_FLAKES.get()));
        player.causeFoodExhaustion(0.1F);
        return InteractionResult.CONSUME;
    }

    private static boolean validCore(ItemStack stack) {
        if (!stack.hasTag()) return true;
        var tag = stack.getTag();
        return tag.size() == 1 && tag.contains(STROKES, net.minecraft.nbt.Tag.TAG_INT)
                && tag.getInt(STROKES) > 0 && tag.getInt(STROKES) < REQUIRED_STROKES;
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.astratech.knapping_core"));
    }
}
