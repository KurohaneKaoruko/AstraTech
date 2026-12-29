package org.astratech.content.ceramics;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.material.AssemblyProfiles;
import org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities;
import org.astratech.platform.forge.registry.*;

public final class CeramicsContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("astratech");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "astratech");
    public static final DeferredBlock<CeramicWorkshopBlock> WASHER = BLOCKS.register("mineral_washing_trough", CeramicWorkshopBlock::new);
    public static final DeferredBlock<CeramicWorkshopBlock> KILN = BLOCKS.register("ceramic_kiln", CeramicWorkshopBlock::new);
    public static final DeferredBlock<Block> MULLITE_BRICKS = BLOCKS.register("mullite_bricks",
            () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_WHITE).strength(3.0F, 6).sound(SoundType.STONE)));
    public static final DeferredItem<Item> FIREBRICK = ITEMS.register("mullite_firebrick", () -> new Item(new Item.Properties()));
    public static final DeferredItem<Item> PORCELAIN_INSULATOR = ITEMS.register("porcelain_insulator", () -> new Item(new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CeramicWorkshopEntity>> ENTITY = ENTITIES.register(
            "ceramic_workshop", () -> BlockEntityType.Builder.of(CeramicWorkshopEntity::new, WASHER.get(), KILN.get()).build(null));
    private CeramicsContent() { }
    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
    public static void register(IEventBus bus) {
        AssemblyProfiles.register("mineral_washing_trough", "minecraft:oak_planks", "minecraft:oak_planks",
                "minecraft:oak_planks", "minecraft:oak_planks", "iron_plate", "bronze_rod", "minecraft:gravel");
        AssemblyProfiles.register("ceramic_kiln", "fired_lining", "fired_lining", "fired_lining", "minecraft:gravel");
        ITEMS.registerSimpleBlockItem(WASHER); ITEMS.registerSimpleBlockItem(KILN); ITEMS.registerSimpleBlockItem(MULLITE_BRICKS);
        BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus);
        bus.addListener(CeramicsContent::capabilities); bus.addListener(CeramicsContent::creative);
    }
    private static void capabilities(RegisterCapabilitiesEvent event) {
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items());
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().location().equals(id("main"))) return;
        for (var block : new Block[] {WASHER.get(), KILN.get(), MULLITE_BRICKS.get()}) event.accept(block);
        event.accept(FIREBRICK.get()); event.accept(PORCELAIN_INSULATOR.get());
    }
}
