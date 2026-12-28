package org.astratech.content.engineering;

import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Independent reusable forming tools; register once from the mod constructor. */
public final class FormingTools {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final ResourceKey<CreativeModeTab> MAIN_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"));

    public static final MaterialComposition CRANK_COMPOSITION = new MaterialComposition(Map.of(
            "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS,
            "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 2));
    public static final DeferredItem<Item> FORMING_CRANK = createCrank();

    private FormingTools() {
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener(FormingTools::buildCreativeTab);
    }

    /** Checks actual per-item contents without consuming, damaging or changing the stack. */
    public static int strokeMultiplier(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(FORMING_CRANK.get())) {
            return 1;
        }
        return MaterialProfiles.find(stack).filter(CRANK_COMPOSITION::equals).isPresent() ? 2 : 1;
    }

    private static DeferredItem<Item> createCrank() {
        // Declare the profile before registry events, without resolving an item holder.
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":forming_crank", CRANK_COMPOSITION);
        return ITEMS.register("forming_crank", FormingCrankItem::new);
    }

    private static void buildCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(MAIN_TAB)) {
            event.accept(FORMING_CRANK.get());
        }
    }

    private static final class FormingCrankItem extends Item {
        private FormingCrankItem() {
            super(new Item.Properties().stacksTo(1));
        }

        @Override
        public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context, List<Component> tooltip, TooltipFlag flag) {
            tooltip.add(Component.translatable("tooltip.astratech.forming.crank.offhand").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.astratech.forming.crank.reusable").withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
