package org.astratech.content.stockroom;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.event.GrindstoneEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;

/** A reversible inventory arrangement. No new chemistry or processing permissions. */
public final class StockroomContent {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, "astratech");
    public static final DeferredItem<PacketBundleItem> PACKET_BUNDLE = ITEMS.register("packet_bundle", PacketBundleItem::new);
    public static final DeferredHolder<RecipeSerializer<?>, SimpleCraftingRecipeSerializer<PacketBundleRecipe>> RECIPE =
            SERIALIZERS.register("packet_bundle", () -> new SimpleCraftingRecipeSerializer<>(PacketBundleRecipe::new));

    private StockroomContent() { }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        SERIALIZERS.register(bus);
        MinecraftForge.EVENT_BUS.addListener(StockroomContent::onAnvil);
        MinecraftForge.EVENT_BUS.addListener(StockroomContent::onGrindstone);
    }

    private static void onAnvil(AnvilUpdateEvent event) {
        if (!(event.getLeft().getItem() instanceof PacketBundleItem)
                && !(event.getRight().getItem() instanceof PacketBundleItem)) return;
        // Forge 47 exits on cancellation without clearing a previous rename result.
        if (event.getPlayer() != null && event.getPlayer().containerMenu instanceof AnvilMenu menu
                && menu.getSlot(0).getItem() == event.getLeft() && menu.getSlot(1).getItem() == event.getRight()) {
            menu.getSlot(2).set(ItemStack.EMPTY);
            menu.setMaximumCost(0);
        }
        event.setCanceled(true);
    }

    private static void onGrindstone(GrindstoneEvent.OnPlaceItem event) {
        if (event.getTopItem().getItem() instanceof PacketBundleItem
                || event.getBottomItem().getItem() instanceof PacketBundleItem) event.setCanceled(true);
    }
}
