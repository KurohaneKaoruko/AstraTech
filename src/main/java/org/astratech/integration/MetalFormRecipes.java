package org.astratech.integration;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.astratech.AstraTech;

/** Metal form changes always use heat. This rule is independent of the primitive-start switch. */
@EventBusSubscriber(modid = AstraTech.MOD_ID)
public final class MetalFormRecipes {
    public static final Set<ResourceLocation> DISABLED = List.of(
            "minecraft:copper_block", "minecraft:copper_ingot",
            "minecraft:iron_block", "minecraft:iron_ingot_from_iron_block",
            "minecraft:gold_block", "minecraft:gold_ingot_from_gold_block",
            "minecraft:iron_ingot_from_nuggets", "minecraft:iron_nugget",
            "minecraft:gold_ingot_from_nuggets", "minecraft:gold_nugget",
            "astratech:forming/iron_plate_ingot_recovery", "astratech:forming/iron_rod_ingot_recovery",
            "astratech:forming/iron_wire_ingot_recovery", "astratech:forming/gold_plate_ingot_recovery",
            "astratech:forming/gold_rod_ingot_recovery", "astratech:forming/gold_wire_ingot_recovery")
            .stream().map(ResourceLocation::new).collect(Collectors.toUnmodifiableSet());

    private MetalFormRecipes() { }

    @SubscribeEvent public static void starting(ServerStartingEvent event) { apply(event.getServer().getRecipeManager()); }

    @SubscribeEvent public static void reload(AddReloadListenerEvent event) {
        RecipeManager manager = event.getServerResources().getRecipeManager();
        event.addListener((ResourceManagerReloadListener) resources -> apply(manager));
    }

    public static void apply(RecipeManager manager) {
        manager.replaceRecipes(manager.getRecipes().stream().filter(recipe -> !DISABLED.contains(recipe.getId())).toList());
    }
}
