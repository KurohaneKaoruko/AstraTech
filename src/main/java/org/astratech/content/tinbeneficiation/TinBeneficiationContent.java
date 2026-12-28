package org.astratech.content.tinbeneficiation;

import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.content.geology.GeologyOreBlockItem;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

public final class TinBeneficiationContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES =
            DeferredRegister.create(Registries.FEATURE, AstraTech.MOD_ID);
    public static final DeferredHolder<Feature<?>, CassiteriteRiverFeature> RIVER_PLACER =
            FEATURES.register("cassiterite_river_placer", CassiteriteRiverFeature::new);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    private static final ResourceKey<CreativeModeTab> MAIN_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"));
    public static final DeferredBlock<Block> CASSITERITE_ORE = BLOCKS.registerSimpleBlock("cassiterite_ore",
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(3.0F, 3.0F).requiresCorrectToolForDrops());
    public static final DeferredItem<GeologyOreBlockItem> CASSITERITE_ORE_ITEM = ITEMS.register("cassiterite_ore",
            () -> new GeologyOreBlockItem(CASSITERITE_ORE.get(), TinBeneficiationMaterials.source()));
    public static final DeferredBlock<Block> CASSITERITE_GRAVEL = BLOCKS.registerSimpleBlock("cassiterite_gravel",
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(1.35F, 2.0F)
                    .sound(SoundType.GRAVEL).requiresCorrectToolForDrops());
    public static final DeferredItem<GeologyOreBlockItem> CASSITERITE_GRAVEL_ITEM = ITEMS.register("cassiterite_gravel",
            () -> new GeologyOreBlockItem(CASSITERITE_GRAVEL.get(), CassiteritePlacer.source()));
    public static final DeferredBlock<GravitySeparationBenchBlock> BENCH = BLOCKS.register("gravity_separation_bench",
            () -> new GravitySeparationBenchBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.0F, 6.0F).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GravitySeparationBenchBlockEntity>> ENTITY =
            ENTITIES.register("gravity_separation_bench",
                    () -> BlockEntityType.Builder.of(GravitySeparationBenchBlockEntity::new, BENCH.get()).build(null));

    private TinBeneficiationContent() { }

    public static void register(IEventBus bus) {
        TinBeneficiationMaterials.registerProfiles();
        CassiteritePlacer.registerProfiles();
        // 2 iron plates + 2 copper rods + 1 iron ingot; this is structural composition, not a refining lot.
        MaterialProfiles.registerItem(TinBeneficiationMaterials.id("gravity_separation_bench").toString(),
                new MaterialComposition(Map.of("iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 2, "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 2)));
        ITEMS.registerSimpleBlockItem(BENCH);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        FEATURES.register(bus);
        bus.addListener(TinBeneficiationContent::capabilities);
        bus.addListener(TinBeneficiationContent::creative);
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items());
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(MAIN_TAB)) {
            event.accept(CASSITERITE_ORE_ITEM.get());
            event.accept(CASSITERITE_GRAVEL_ITEM.get());
            event.accept(BENCH.get());
        }
    }
}
