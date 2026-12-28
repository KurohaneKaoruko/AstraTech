package org.astratech.content.geology;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;

/** Natural geology content and static feature types. Dynamic worldgen data is supplied by resources. */
public final class GeologyContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES =
            DeferredRegister.create(Registries.FEATURE, AstraTech.MOD_ID);
    private static final ResourceKey<CreativeModeTab> MAIN_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"));

    public static final DeferredBlock<Block> QUARTZ_ORE = BLOCKS.registerSimpleBlock("quartz_ore",
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(3.0F).requiresCorrectToolForDrops());
    public static final DeferredBlock<Block> HALITE_ORE = BLOCKS.registerSimpleBlock("halite_ore",
            BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(1.5F).requiresCorrectToolForDrops());

    public static final DeferredItem<GeologyOreBlockItem> QUARTZ_ORE_ITEM = ITEMS.register("quartz_ore",
            () -> new GeologyOreBlockItem(QUARTZ_ORE.get(), GeologyMaterials.quartzOreSourceBatch()));
    public static final DeferredItem<GeologyOreBlockItem> HALITE_ORE_ITEM = ITEMS.register("halite_ore",
            () -> new GeologyOreBlockItem(HALITE_ORE.get(), GeologyMaterials.haliteOreSourceBatch()));

    public static final DeferredHolder<Feature<?>, GeologicalContactVeinFeature> CONTACT_VEIN_FEATURE =
            FEATURES.register("contact_vein", GeologicalContactVeinFeature::new);
    public static final DeferredHolder<Feature<?>, EvaporiteLensFeature> EVAPORITE_LENS_FEATURE =
            FEATURES.register("evaporite_lens", EvaporiteLensFeature::new);

    private GeologyContent() {
    }

    /** Call once from the mod constructor after MaterialSystem.register(bus). */
    public static void register(IEventBus bus) {
        GeologyMaterials.registerProfiles();
        org.astratech.content.geology.ores.MineralDeposits.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        FEATURES.register(bus);
        bus.addListener(GeologyContent::buildCreativeTab);
    }

    private static void buildCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(MAIN_TAB)) {
            event.accept(QUARTZ_ORE_ITEM.get());
            event.accept(HALITE_ORE_ITEM.get());
        }
    }
}
