package org.astratech.content.uraniumfuel;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.Block;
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
import org.astratech.content.geology.GeologyOreBlockItem;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Natural source and dedicated manual concentration table, registered through the module entrypoint. */
public final class UraniumFuelContent {
    private static final String MOD_ID = "astratech";
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    private static final ResourceKey<CreativeModeTab> MAIN_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath(MOD_ID, "main"));

    public static final DeferredBlock<Block> URANINITE_ORE = BLOCKS.registerSimpleBlock("uraninite_ore",
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(4.0F, 5.0F)
                    .requiresCorrectToolForDrops());
    public static final DeferredItem<GeologyOreBlockItem> URANINITE_ORE_ITEM = ITEMS.register("uraninite_ore",
            () -> new GeologyOreBlockItem(URANINITE_ORE.get(), UraniumFuelMaterials.source()));
    public static final DeferredBlock<UraniumSeparationBenchBlock> SEPARATION_BENCH = BLOCKS.register(
            "uranium_separation_bench", () -> new UraniumSeparationBenchBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL).strength(3.0F, 6.0F).sound(SoundType.METAL)
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<UraniumSeparationBenchBlockEntity>>
            SEPARATION_BENCH_ENTITY = BLOCK_ENTITIES.register("uranium_separation_bench",
                    () -> BlockEntityType.Builder.of(UraniumSeparationBenchBlockEntity::new, SEPARATION_BENCH.get())
                            .build(null));

    private UraniumFuelContent() { }

    public static void register(IEventBus bus) {
        UraniumFuelMaterials.registerProfiles();
        // Same explicit structural BOM as the reviewed tin table: 2 iron plates + 2 copper rods + 1 iron ingot.
        MaterialProfiles.registerItem(id("uranium_separation_bench").toString(), new MaterialComposition(Map.of(
                "iron", Math.multiplyExact(2L, MaterialProfiles.IRON_INGOT_MICROGRAMS),
                "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 2)));
        BLOCKS.register(bus);
        ITEMS.registerSimpleBlockItem(SEPARATION_BENCH);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(UraniumFuelContent::registerCapabilities);
        bus.addListener(UraniumFuelContent::addCreativeContents);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, SEPARATION_BENCH_ENTITY,
                (entity, side) -> entity.items());
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(MAIN_TAB)) {
            event.accept(URANINITE_ORE_ITEM.get());
            event.accept(SEPARATION_BENCH.get());
        }
    }
}
