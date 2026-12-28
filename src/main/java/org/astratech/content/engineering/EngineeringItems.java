package org.astratech.content.engineering;

import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Independent forming parts; register once from the mod constructor. */
public final class EngineeringItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final ResourceKey<CreativeModeTab> MAIN_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"));

    public static final DeferredItem<Item> COPPER_PLATE = metalPart("copper_plate", "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 2);
    public static final DeferredItem<Item> COPPER_ROD = metalPart("copper_rod", "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4);
    public static final DeferredItem<Item> COPPER_WIRE = metalPart("copper_wire", "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 8);
    public static final DeferredItem<Item> IRON_PLATE = metalPart(
            "iron_plate", "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS / 2);
    public static final DeferredItem<Item> IRON_ROD = metalPart(
            "iron_rod", "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS / 4);
    public static final DeferredItem<Item> IRON_WIRE = metalPart(
            "iron_wire", "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS / 8);
    public static final DeferredItem<Item> GOLD_PLATE = metalPart(
            "gold_plate", "gold", MaterialProfiles.GOLD_INGOT_MICROGRAMS / 2);
    public static final DeferredItem<Item> GOLD_ROD = metalPart(
            "gold_rod", "gold", MaterialProfiles.GOLD_INGOT_MICROGRAMS / 4);
    public static final DeferredItem<Item> GOLD_WIRE = metalPart(
            "gold_wire", "gold", MaterialProfiles.GOLD_INGOT_MICROGRAMS / 8);

    private EngineeringItems() {
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener(EngineeringItems::buildCreativeTab);
    }

    public static List<DeferredItem<Item>> all() {
        return List.of(COPPER_PLATE, COPPER_ROD, COPPER_WIRE,
                IRON_PLATE, IRON_ROD, IRON_WIRE, GOLD_PLATE, GOLD_ROD, GOLD_WIRE);
    }

    private static DeferredItem<Item> metalPart(String id, String element, long micrograms) {
        // Declare by ID before registry events; never resolve a DeferredItem here.
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":" + id,
                new MaterialComposition(Map.of(element, micrograms)));
        return ITEMS.registerSimpleItem(id);
    }

    private static void buildCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(MAIN_TAB)) {
            all().forEach(item -> event.accept(item.get()));
        }
    }
}
