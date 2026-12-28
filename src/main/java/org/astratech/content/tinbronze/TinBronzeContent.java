package org.astratech.content.tinbronze;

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

/** Independent tin/bronze thermal module. The coordinator calls register once after material registration. */
public final class TinBronzeContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    public static final DeferredBlock<MetallurgicalRetortBlock> METALLURGICAL_RETORT = BLOCKS.register("metallurgical_retort",
            () -> new MetallurgicalRetortBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0F, 8.0F).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MetallurgicalRetortBlockEntity>> ENTITY =
            ENTITIES.register("metallurgical_retort",
                    () -> BlockEntityType.Builder.of(MetallurgicalRetortBlockEntity::new, METALLURGICAL_RETORT.get()).build(null));
    public static final DeferredItem<Item> TIN_INGOT = ITEMS.registerSimpleItem("tin_ingot");
    public static final DeferredItem<Item> BRONZE_ROD_BLANK = ITEMS.registerSimpleItem("bronze_rod_blank");
    public static final DeferredItem<Item> BRONZE_ROD = ITEMS.registerSimpleItem("bronze_rod");

    private TinBronzeContent() { }

    public static void register(IEventBus bus) {
        TinBronzeMaterials.registerProfiles();
        ITEMS.registerSimpleBlockItem(METALLURGICAL_RETORT);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        TinBronzeMenus.register(bus);
        bus.addListener(TinBronzeContent::capabilities);
        bus.addListener(TinBronzeContent::creative);
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, ENTITY, (entity, side) -> entity.energyStorage());
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().getNamespace().equals(AstraTech.MOD_ID)
                && event.getTabKey().location().getPath().equals("main")) {
            event.accept(METALLURGICAL_RETORT.get());
            event.accept(TIN_INGOT.get());
            event.accept(BRONZE_ROD_BLANK.get());
            event.accept(BRONZE_ROD.get());
        }
    }
}
