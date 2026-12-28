package org.astratech.content.waterpower;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

public final class WaterWheelBlockItem extends BlockItem {
    public WaterWheelBlockItem(Block block) { super(block, new Item.Properties()); }
    @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.astratech.water_wheel"));
        tooltip.add(Component.translatable("tooltip.astratech.water_wheel.direction"));
    }
}
