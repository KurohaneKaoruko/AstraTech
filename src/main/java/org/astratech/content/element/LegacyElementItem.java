package org.astratech.content.element;

import java.util.List;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;

/** Non-creative compatibility item that lets older saved element stacks be recovered as standard units. */
public final class LegacyElementItem extends Item {
    private final Element element;

    public LegacyElementItem(Element element, Properties properties) {
        super(properties);
        this.element = Objects.requireNonNull(element);
        if (element.form() == ElementForm.INGOT_UNIT) {
            throw new IllegalArgumentException("Vanilla ingot identities must resolve to vanilla items");
        }
    }

    public Element element() {
        return element;
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.astratech.element.legacy_recovery")
                .withStyle(ChatFormatting.YELLOW));
        tooltip.add(Component.translatable("tooltip.astratech.element.legacy_identity",
                Component.translatable("element.astratech." + element.materialId()), element.symbol())
                .withStyle(ChatFormatting.GRAY));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (level.isClientSide || held.isEmpty()) {
            return InteractionResultHolder.sidedSuccess(held, level.isClientSide);
        }
        List<ItemStack> recovered = recoverOne();
        if (recovered.isEmpty()) {
            return InteractionResultHolder.fail(held);
        }
        held.shrink(1);
        for (ItemStack stack : recovered) {
            if (!player.getInventory().add(stack) && !stack.isEmpty()) {
                player.drop(stack, false);
            }
        }
        return InteractionResultHolder.sidedSuccess(held, false);
    }

    /** Exact replacement standard units for one item stack entry from a pre-migration save. */
    public List<ItemStack> recoverOne() {
        MaterialIdentity identity = MaterialDefinitions.pureElement(element.materialId());
        long mass = element.form() == ElementForm.GENERAL_SILICON
                ? MaterialProfiles.SILICON_UNIT_MICROGRAMS : StandardMaterials.GRAM_MICROGRAMS;
        MaterialLedger ledger = MaterialLedger.of(MaterialDefinitions.defaultLot(identity).orElseThrow(), mass);
        var plan = MaterialStackPacking.prepareWholeStandardUnits(ledger);
        if (!plan.ready() || !plan.remainder().amountsMicrograms().isEmpty()) {
            throw new IllegalStateException("Legacy element contents cannot be represented as exact standard units");
        }
        return plan.stacks();
    }
}
