package org.astratech.platform.forge.registry;

import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.MissingMappingsEvent;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** Preserves old sample IDs by remapping retired vanilla-metal duplicates to their canonical items. */
@EventBusSubscriber(modid = "astratech", bus = EventBusSubscriber.Bus.MOD)
public final class LegacyRegistryAliases {
    private static final Map<ResourceLocation, Item> ITEM_ALIASES = Map.of(
            new ResourceLocation("astratech", "iron_sample"), Items.IRON_INGOT,
            new ResourceLocation("astratech", "copper_sample"), Items.COPPER_INGOT,
            new ResourceLocation("astratech", "gold_sample"), Items.GOLD_INGOT);

    private LegacyRegistryAliases() {
    }

    /** Registry aliases also cover stacks read without an old world's missing-mapping snapshot. */
    @SubscribeEvent
    public static void registerAliases(RegisterEvent event) {
        if (!Registries.ITEM.equals(event.getRegistryKey())) return;
        if (!(event.getForgeRegistry() instanceof ForgeRegistry<?> registry)) {
            throw new IllegalStateException("Item aliases require the Forge item registry");
        }
        ITEM_ALIASES.forEach((legacy, item) -> registry.addAlias(legacy, BuiltInRegistries.ITEM.getKey(item)));
    }

    public static void missingMappings(MissingMappingsEvent event) {
        if (!Registries.ITEM.equals(event.getKey())) return;
        for (MissingMappingsEvent.Mapping<Item> mapping : event.getAllMappings(Registries.ITEM)) {
            Item replacement = ITEM_ALIASES.get(mapping.getKey());
            if (replacement != null) mapping.remap(replacement);
        }
    }
}
