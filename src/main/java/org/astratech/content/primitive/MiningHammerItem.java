package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** A pointed mining end and a broad crushing face. */
public final class MiningHammerItem extends PickaxeItem {
    enum Head { STONE, COPPER, BRONZE }
    private final Head head;

    MiningHammerItem(Head head) {
        super(head == Head.BRONZE ? Tiers.IRON : Tiers.STONE, 1, -3.0F,
                new Item.Properties().durability(switch (head) { case STONE -> 64; case COPPER -> 192; case BRONZE -> 320; }));
        this.head = head;
    }

    int strokes() { return head == Head.STONE ? 1 : 3; }

    @Override public InteractionResult useOn(UseOnContext context) {
        return OutcropSurvey.use(context, this);
    }

    @Override public boolean isValidRepairItem(ItemStack tool, ItemStack ingredient) {
        return switch (head) {
            case STONE -> ingredient.is(PrimitiveStartContent.KNAPPING_CORE.get());
            case COPPER -> ingredient.is(net.minecraft.world.item.Items.COPPER_INGOT);
            case BRONZE -> ingredient.is(org.astratech.content.tinbronze.TinBronzeContent.BRONZE_ROD.get());
        };
    }

    @Override public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.astratech." + switch (head) {
            case STONE -> "stone_mining_hammer";
            case COPPER -> "copper_mining_hammer";
            case BRONZE -> "bronze_mining_pick";
        }));
        if (PrimitiveStartConfig.enabled()) lines.add(Component.translatable("tooltip.astratech.outcrop"));
    }
}
