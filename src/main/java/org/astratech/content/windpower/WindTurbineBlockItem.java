package org.astratech.content.windpower;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/** Fallback text keeps the isolated module usable before shared translations are integrated. */
public final class WindTurbineBlockItem extends BlockItem {
    public WindTurbineBlockItem(Block block) {
        super(block, new Item.Properties());
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatableWithFallback("block.astratech.wind_turbine", "Wind Turbine");
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatableWithFallback("tooltip.astratech.wind_turbine.environment",
                "Rainy world weather, open sky, and a 3 x 3 x 3 air space directly above are required."));
        tooltip.add(Component.translatableWithFallback("tooltip.astratech.wind_turbine.output",
                "Place on a turbine bearing and connect an aligned native shaft: 1 work per 20 ticks."));
        tooltip.add(Component.translatableWithFallback("tooltip.astratech.wind_turbine.model",
                "Rainy weather is the current wind model; rain is not a material input."));
    }
}
