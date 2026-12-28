package org.astratech.material;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** The old registry keys stay readable inside unopened inventories and paid machines. */
public class LegacyCarrierItem extends Item {
    public LegacyCarrierItem(Properties properties) { super(properties); }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        ItemStack replacement = MaterialForms.rehouse(held);
        return replacement == held ? InteractionResultHolder.pass(held)
                : InteractionResultHolder.sidedSuccess(replacement, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context, List<Component> tooltip, TooltipFlag flag) {
        if (MaterialForms.rehouse(stack) != stack) tooltip.add(Component.translatable("tooltip.astratech.rehouse"));
    }
}
