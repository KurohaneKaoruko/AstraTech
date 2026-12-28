package org.astratech.content.silicon;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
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
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialProfiles;
import org.astratech.AstraTech;

public final class SiliconContent {
    public static final ResourceLocation PROCESS_ID = ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID,
            "silica_carbothermic_reduction");
    public static final MaterialIdentity CARBON_MONOXIDE = new MaterialIdentity(
            ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "carbon_monoxide"), MaterialKind.COMPOUND,
            "standard");
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    public static final DeferredBlock<SiliconFurnaceBlock> FURNACE = BLOCKS.register("silicon_reduction_furnace",
            () -> new SiliconFurnaceBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0F, 8.0F).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SiliconFurnaceBlockEntity>> ENTITY =
            ENTITIES.register("silicon_reduction_furnace",
                    () -> BlockEntityType.Builder.of(SiliconFurnaceBlockEntity::new, FURNACE.get()).build(null));

    private SiliconContent() { }

    public static void register(IEventBus bus) {
        // Initialize core formula identities before any source packet is decoded.
        MaterialDefinitions.bootstrap();
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":silicon_reduction_furnace", new MaterialComposition(Map.of(
                "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 4, "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 8, "aluminium", 216_000_000_000L,
                "silicon", 980_000_000_000L, "oxygen", 1_312_000_000_000L)));
        ITEMS.registerSimpleBlockItem(FURNACE);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        SiliconMenus.register(bus);
        bus.addListener(SiliconContent::capabilities);
        bus.addListener(SiliconContent::creative);
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, ENTITY, (entity, side) -> entity.energyStorage());
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            event.accept(FURNACE.get());
        }
    }
}
