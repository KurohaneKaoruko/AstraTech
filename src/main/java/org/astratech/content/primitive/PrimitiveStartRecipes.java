package org.astratech.content.primitive;

import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

/** Initial recipes precede SERVER config loading. Filter only after that world has chosen its rule. */
public final class PrimitiveStartRecipes {
    private PrimitiveStartRecipes() { }

    public static void onAboutToStart(ServerAboutToStartEvent event) { PrimitiveStartConfig.beginServer(); }

    public static void onStarting(ServerStartingEvent event) { apply(event.getServer().getRecipeManager()); }

    public static void onStopped(ServerStoppedEvent event) { PrimitiveStartConfig.endServer(); }

    public static void onReload(AddReloadListenerEvent event) {
        RecipeManager manager = event.getServerResources().getRecipeManager();
        event.addListener((ResourceManagerReloadListener) resources -> {
            if (PrimitiveStartConfig.serverActive()) apply(manager);
        });
    }

    /** No namespace sweep or stale snapshot restoration: datapack/other-mod recipe objects stay intact. */
    public static void apply(RecipeManager manager) {
        boolean enabled = PrimitiveStartConfig.enabled();
        ResourceLocation vanillaCampfire = ResourceLocation.withDefaultNamespace("campfire");
        manager.replaceRecipes(manager.getRecipes().stream().filter(recipe -> {
            if (recipe instanceof PrimitiveCraftingRecipe) return enabled;
            return !enabled || !recipe.getId().equals(vanillaCampfire);
        }).toList());
    }
}
