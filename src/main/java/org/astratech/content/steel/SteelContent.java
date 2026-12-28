package org.astratech.content.steel;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.content.geology.GeologyOreBlockItem;

/** Independent iron and carbon-steel production module. */
public final class SteelContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);

    public static final DeferredBlock<net.minecraft.world.level.block.Block> HEMATITE_ORE = BLOCKS.registerSimpleBlock(
            "hematite_ore", BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(3.0F).requiresCorrectToolForDrops());
    public static final DeferredItem<GeologyOreBlockItem> HEMATITE_ORE_ITEM = ITEMS.register("hematite_ore",
            () -> new GeologyOreBlockItem(HEMATITE_ORE.get(), SteelMaterials.source()));
    public static final DeferredBlock<SteelRetortBlock> STEEL_RETORT = BLOCKS.register("steel_retort",
            () -> new SteelRetortBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0F, 8.0F).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SteelRetortBlockEntity>> ENTITY =
            ENTITIES.register("steel_retort", () -> BlockEntityType.Builder.of(
                    SteelRetortBlockEntity::new, STEEL_RETORT.get()).build(null));
    public static final DeferredItem<Item> STEEL_INGOT = ITEMS.registerSimpleItem("steel_ingot");

    private SteelContent() { }

    public static void register(IEventBus bus) {
        SteelMaterials.registerProfiles();
        ITEMS.registerSimpleBlockItem(STEEL_RETORT);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(SteelContent::capabilities);
        bus.addListener(SteelContent::creative);
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, ENTITY, (entity, side) -> entity.energyStorage());
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                AstraTech.MOD_ID, "main"))) {
            event.accept(HEMATITE_ORE_ITEM.get());
            event.accept(STEEL_RETORT.get());
            event.accept(STEEL_INGOT.get());
        }
    }
}
