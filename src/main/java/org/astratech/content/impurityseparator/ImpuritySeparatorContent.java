package org.astratech.content.impurityseparator;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;

/** Registration boundary for the manual lot-preserving impurity sifter. */
public final class ImpuritySeparatorContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);

    public static final DeferredBlock<ImpuritySeparatorBlock> IMPURITY_SEPARATOR = BLOCKS.register(
            "impurity_separator", () -> new ImpuritySeparatorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD).strength(2.5F).sound(SoundType.WOOD).noOcclusion()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ImpuritySeparatorBlockEntity>> IMPURITY_SEPARATOR_ENTITY =
            BLOCK_ENTITIES.register("impurity_separator", () -> BlockEntityType.Builder
                    .of(ImpuritySeparatorBlockEntity::new, IMPURITY_SEPARATOR.get()).build(null));

    static {
        ITEMS.registerSimpleBlockItem(IMPURITY_SEPARATOR);
    }

    private ImpuritySeparatorContent() {
    }

    public static void register(IEventBus bus) {
        MaterialProfiles.registerItem("astratech:impurity_separator", new MaterialComposition(Map.of(
                "aluminium", 216_000_000_000L, "silicon", 980_000_000_000L, "oxygen", 1_312_000_000_000L)));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(ImpuritySeparatorContent::registerCapabilities);
        bus.addListener(ImpuritySeparatorContent::addCreativeContents);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, IMPURITY_SEPARATOR_ENTITY,
                (entity, side) -> entity.automationInventory());
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            event.accept(IMPURITY_SEPARATOR.get());
        }
    }
}
