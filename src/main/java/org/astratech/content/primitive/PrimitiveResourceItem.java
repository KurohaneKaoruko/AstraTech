package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Player-facing primitive feedstock and worked-stone pieces. */
public final class PrimitiveResourceItem extends Item {
    private final String tooltipKey;

    public PrimitiveResourceItem(Properties properties, String tooltipKey) {
        super(properties);
        this.tooltipKey = tooltipKey;
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable(tooltipKey));
    }
}
