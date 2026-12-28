package org.astratech.content.nativepower;

import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

public final class NativePowerBlockItem extends BlockItem {
    public NativePowerBlockItem(Block block) {
        super(block, new Item.Properties());
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.astratech.native_power."
                + BuiltInRegistries.BLOCK.getKey(getBlock()).getPath()));
        if (getBlock() == NativePowerContent.MECHANICAL_GENERATOR.get()) {
            tooltip.add(Component.translatable("tooltip.astratech.native_power.generation"));
            tooltip.add(Component.translatable("tooltip.astratech.native_power.meter"));
        }
        tooltip.add(Component.translatable("tooltip.astratech.native_power.direction"));
    }
}
