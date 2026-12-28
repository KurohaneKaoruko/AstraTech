package org.astratech.platform.forge.registry;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.MissingMappingsEvent;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryManager;
import org.astratech.AstraTech;

/** Old save references are readers only. The registries contain one object under its current name. */
public final class LegacyRegistryAliases {
    private static final String OLD = "infinitetech";
    private static final Map<String, String> INGOTS = Map.of("iron_sample", "iron_ingot",
            "copper_sample", "copper_ingot", "gold_sample", "gold_ingot");

    private LegacyRegistryAliases() { }

    /** Run at LOWEST after the deferred registry entries have been installed. */
    public static void registerAliases(RegisterEvent event) {
        if (!(event.getForgeRegistry() instanceof ForgeRegistry<?> registry)) return;
        for (ResourceLocation id : registry.getKeys()) {
            if (!AstraTech.MOD_ID.equals(id.getNamespace())) continue;
            ResourceLocation legacy = new ResourceLocation(OLD, id.getPath());
            if (!registry.containsKey(legacy)) registry.addAlias(legacy, id);
        }
        if (!event.getRegistryKey().equals(Registries.ITEM)) return;
        INGOTS.forEach((sample, ingot) -> {
            var vanilla = new ResourceLocation("minecraft", ingot);
            registry.addAlias(new ResourceLocation(OLD, sample), vanilla);
            registry.addAlias(new ResourceLocation(AstraTech.MOD_ID, sample), vanilla);
        });
    }

    public static void missingMappings(MissingMappingsEvent event) {
        remap(event, event.getRegistry());
    }

    private static <T> void remap(MissingMappingsEvent event, IForgeRegistry<T> staging) {
        IForgeRegistry<T> live = RegistryManager.ACTIVE.getRegistry(staging.getRegistryKey());
        if (live == null) return;
        for (var mapping : event.getAllMappings(staging.getRegistryKey())) {
            ResourceLocation key = mapping.getKey();
            boolean old = OLD.equals(key.getNamespace());
            if (!old && !AstraTech.MOD_ID.equals(key.getNamespace())) continue;
            ResourceLocation target;
            if (event.getKey().equals(Registries.ITEM) && INGOTS.containsKey(key.getPath())) {
                target = new ResourceLocation("minecraft", INGOTS.get(key.getPath()));
            } else if (old) {
                target = new ResourceLocation(AstraTech.MOD_ID, key.getPath());
            } else continue;
            // getValue() by itself can silently yield a registry's default (air).
            if (live.getKeys().contains(target)) mapping.remap(live.getValue(target));
        }
    }
}
