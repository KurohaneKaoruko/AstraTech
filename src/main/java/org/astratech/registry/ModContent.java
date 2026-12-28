package org.astratech.registry;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.kiln.KilnBlock;
import org.astratech.content.kiln.KilnBlockEntity;
import org.astratech.content.kiln.KilnRecipe;
import org.astratech.material.LegacyCarrierItem;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.StandardMaterialItem;
import org.astratech.material.StandardMaterials;

public final class ModContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    private static final DeferredRegister<RecipeType<?>> RECIPE_TYPES =
            DeferredRegister.create(Registries.RECIPE_TYPE, AstraTech.MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, AstraTech.MOD_ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, AstraTech.MOD_ID);
    public static final DeferredItem<Item> LINING_MIX = ITEMS.registerSimpleItem("lining_mix");
    public static final DeferredItem<Item> FIRED_LINING = ITEMS.registerSimpleItem("fired_lining");
    public static final DeferredItem<Item> COPPER_SLAG = ITEMS.registerSimpleItem("copper_slag");
    public static final DeferredItem<StandardMaterialItem> MATERIAL_GRAM = ITEMS.register("material_gram",
            () -> new StandardMaterialItem(StandardMaterials.GRAM_MICROGRAMS, new Item.Properties().stacksTo(64)));
    public static final DeferredItem<StandardMaterialItem> MATERIAL_KILOGRAM = ITEMS.register("material_kilogram",
            () -> new StandardMaterialItem(StandardMaterials.KILOGRAM_MICROGRAMS, new Item.Properties().stacksTo(64)));
    public static final DeferredItem<Item> IMPURITY = ITEMS.register("impurity", () -> new LegacyCarrierItem(new Item.Properties().stacksTo(1)));
    public static final DeferredBlock<Block> KILN_BRICKS = BLOCKS.registerSimpleBlock("kiln_bricks",
            BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_ORANGE).strength(2.0F, 6.0F));
    public static final DeferredBlock<KilnBlock> REDUCTION_KILN = BLOCKS.register("reduction_kiln",
            () -> new KilnBlock(BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_ORANGE)
                    .strength(3.5F).lightLevel(state -> state.getValue(KilnBlock.LIT) ? 10 : 0)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<KilnBlockEntity>> KILN_ENTITY =
            BLOCK_ENTITIES.register("reduction_kiln",
                    () -> BlockEntityType.Builder.of(KilnBlockEntity::new, REDUCTION_KILN.get()).build(null));
    public static final DeferredHolder<RecipeType<?>, RecipeType<KilnRecipe>> KILN_RECIPE =
            RECIPE_TYPES.register("kiln_reduction", () -> new RecipeType<>() {
                @Override
                public String toString() {
                    return "astratech:kiln_reduction";
                }
            });
    public static final DeferredHolder<RecipeSerializer<?>, KilnRecipe.Serializer> KILN_SERIALIZER =
            RECIPE_SERIALIZERS.register("kiln_reduction", KilnRecipe.Serializer::new);

    static {
        ITEMS.registerSimpleBlockItem(KILN_BRICKS);
        ITEMS.registerSimpleBlockItem(REDUCTION_KILN);
        TABS.register("main", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.astratech"))
                .icon(() -> {
                    // Only this transient stack selects the tab art. No collectible emblem or search entry.
                    var icon = FIRED_LINING.toStack();
                    icon.getOrCreateTag().putBoolean("AstraTechTab", true);
                    return icon;
                })
                .displayItems((parameters, output) -> {
                    org.astratech.material.MaterialDisplay.addBatches(output);
                    output.accept(LINING_MIX);
                    output.accept(FIRED_LINING);
                    output.accept(COPPER_SLAG);
                    output.accept(KILN_BRICKS);
                    output.accept(REDUCTION_KILN);
                    addElementMaterials(output);
                }).build());
    }

    private ModContent() {
    }

    private static void addElementMaterials(CreativeModeTab.Output output) {
        for (Element element : ElementCatalog.all()) {
            if (!element.phase().hasMeasuredBulkPhase()) continue;
            var identity = MaterialDefinitions.pureElement(element.materialId());
            output.accept(StandardMaterials.gram(identity));
            output.accept(StandardMaterials.kilogram(identity));
        }
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        RECIPE_TYPES.register(bus);
        RECIPE_SERIALIZERS.register(bus);
        TABS.register(bus);
        bus.addListener(ModContent::registerCapabilities);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, KILN_ENTITY,
                (entity, side) -> entity.automationInventory());
    }
}
