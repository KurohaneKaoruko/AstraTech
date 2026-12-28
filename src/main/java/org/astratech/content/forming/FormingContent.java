package org.astratech.content.forming;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** A separate registration boundary so early machines do not depend on the kiln registry. */
public final class FormingContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    private static final DeferredRegister<RecipeType<?>> RECIPE_TYPES =
            DeferredRegister.create(Registries.RECIPE_TYPE, AstraTech.MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, AstraTech.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, AstraTech.MOD_ID);

    public static final DeferredBlock<FormingBlock> MANUAL_FORMING_PRESS = BLOCKS.register("manual_forming_press",
            () -> new FormingBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE)
                    .strength(3.5F, 6.0F).sound(SoundType.COPPER).noOcclusion()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FormingBlockEntity>> FORMING_ENTITY =
            BLOCK_ENTITIES.register("manual_forming_press",
                    () -> BlockEntityType.Builder.of(FormingBlockEntity::new, MANUAL_FORMING_PRESS.get()).build(null));
    public static final DeferredHolder<RecipeType<?>, RecipeType<FormingRecipe>> FORMING_RECIPE =
            RECIPE_TYPES.register("manual_forming", () -> new RecipeType<>() {
                @Override
                public String toString() {
                    return "astratech:manual_forming";
                }
            });
    public static final DeferredHolder<RecipeSerializer<?>, FormingRecipe.Serializer> FORMING_SERIALIZER =
            RECIPE_SERIALIZERS.register("manual_forming", FormingRecipe.Serializer::new);
    public static final DeferredHolder<MenuType<?>, MenuType<FormingMenu>> FORMING_MENU =
            MENUS.register("manual_forming", () -> net.minecraftforge.common.extensions.IForgeMenuType.create(
                    (id, inventory, extra) -> new FormingMenu(id, inventory)));

    static {
        ITEMS.registerSimpleBlockItem(MANUAL_FORMING_PRESS);
    }

    private FormingContent() {
    }

    public static void register(IEventBus bus) {
        // Item IDs are available now; resolving deferred item holders here would be too early.
        MaterialProfiles.registerItem("astratech:manual_forming_press", new MaterialComposition(Map.of(
                "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS * 2, "aluminium", 648_000_000_000L,
                "silicon", 2_940_000_000_000L, "oxygen", 3_936_000_000_000L,
                "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 4)));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        RECIPE_TYPES.register(bus);
        RECIPE_SERIALIZERS.register(bus);
        MENUS.register(bus);
        bus.addListener(FormingContent::registerCapabilities);
        bus.addListener(FormingContent::addCreativeContents);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, FORMING_ENTITY,
                (entity, side) -> entity.automationInventory());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, FORMING_ENTITY,
                (entity, side) -> entity.energyStorage());
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            event.accept(MANUAL_FORMING_PRESS.get());
        }
    }
}
