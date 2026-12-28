package org.astratech.gametest;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.registries.RegisterEvent;

/** Test-only foreign namespaces: they have no production item mappings or Java adapters. */
@EventBusSubscriber(modid = "astratech", bus = EventBusSubscriber.Bus.MOD)
public final class CommonMineralFeedFixtures {
    @SubscribeEvent public static void register(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.ITEM)) return;
        for (String name : new String[]{"tag_test_a:ore", "tag_test_b:ore", "tag_test_a:rich",
                "tag_test_a:conflict", "tag_test_a:untagged_malachite", "tag_test_a:iron_powder"}) {
            event.register(Registries.ITEM, ResourceLocation.parse(name), () -> new Item(new Item.Properties()));
        }
    }
}
