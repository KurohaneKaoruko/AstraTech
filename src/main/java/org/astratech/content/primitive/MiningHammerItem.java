package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** A pointed mining end and a broad crushing face. Both stay in the stone harvest tier. */
public final class MiningHammerItem extends PickaxeItem {
    private final boolean copper;

    MiningHammerItem(boolean copper) {
        super(Tiers.STONE, 1, -3.0F, new Item.Properties().durability(copper ? 192 : 64));
        this.copper = copper;
    }

    int strokes() { return copper ? 3 : 1; }

    @Override public boolean isValidRepairItem(ItemStack tool, ItemStack ingredient) {
        return copper ? ingredient.is(net.minecraft.world.item.Items.COPPER_INGOT) : ingredient.is(PrimitiveStartContent.KNAPPING_CORE.get());
    }

    @Override public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable(copper ? "tooltip.astratech.copper_mining_hammer" : "tooltip.astratech.stone_mining_hammer"));
    }
}
