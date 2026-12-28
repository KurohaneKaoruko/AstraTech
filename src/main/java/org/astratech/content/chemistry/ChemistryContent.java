package org.astratech.content.chemistry;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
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
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.registry.MaterialBlocks;

/** Independent first-stage registration boundary; the mod entrypoint calls ChemistryContent.register(bus). */
public final class ChemistryContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    private static final ResourceLocation MAIN_TAB =
            ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main");

    public static final DeferredBlock<CalciteLimeKilnBlock> CALCITE_LIME_KILN = BLOCKS.register(
            "calcite_lime_kiln", () -> new CalciteLimeKilnBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.STONE).strength(3.5F, 6.0F).sound(SoundType.STONE).noOcclusion()));
    public static final DeferredBlock<Block> LIME_KILN_GAS_HOOD = BLOCKS.register("lime_kiln_gas_hood",
            () -> new LimeKilnGasHoodBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(2.0F, 6.0F).sound(SoundType.STONE).noOcclusion()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CalciteLimeKilnBlockEntity>>
            CALCITE_LIME_KILN_ENTITY = BLOCK_ENTITIES.register("calcite_lime_kiln",
            () -> BlockEntityType.Builder.of(CalciteLimeKilnBlockEntity::new, CALCITE_LIME_KILN.get()).build(null));
    public static final DeferredBlock<Block> CARBONATED_LIME_MORTAR = BLOCKS.registerSimpleBlock(
            "carbonated_lime_mortar", BlockBehaviour.Properties.of().mapColor(MapColor.QUARTZ)
                    .strength(2.0F, 6.0F).sound(SoundType.STONE));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LimeVesselBlockEntity>>
            LIME_VESSEL_ENTITY = BLOCK_ENTITIES.register("lime_vessel",
            () -> BlockEntityType.Builder.of(LimeVesselBlockEntity::new, MaterialBlocks.CHEMICAL_VESSEL.get()).build(null));

    static {
        ITEMS.registerSimpleBlockItem(CALCITE_LIME_KILN);
        ITEMS.registerSimpleBlockItem(LIME_KILN_GAS_HOOD);
        ITEMS.registerSimpleBlockItem(CARBONATED_LIME_MORTAR);
    }

    private ChemistryContent() {
    }

    public static void register(IEventBus bus) {
        // These are structural item profiles only. Reaction products remain core material_gram/kilogram stacks.
        MaterialComposition stoneBlock = new MaterialComposition(Map.of(
                "silicon", 1_232_000_000_000L, "oxygen", 1_408_000_000_000L));
        MaterialProfiles.registerItem("astratech:calcite_lime_kiln", stoneBlock);
        MaterialProfiles.registerItem("astratech:lime_kiln_gas_hood", stoneBlock);
        MaterialProfiles.registerItem("astratech:chemical_vessel", new MaterialComposition(Map.of(
                "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS / 2 * 5, "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 2)));
        var mortarLot = MaterialDefinitions.defaultLot(MaterialCatalog.CARBONATED_LIME_MORTAR).orElseThrow();
        MaterialProfiles.registerItem("astratech:carbonated_lime_mortar",
                MaterialDefinitions.composition(mortarLot, 2_800_000_000_000L));
        MaterialProfiles.registerIdentity("astratech:carbonated_lime_mortar", mortarLot);

        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(ChemistryContent::registerCapabilities);
        bus.addListener(ChemistryContent::addCreativeContents);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, CALCITE_LIME_KILN_ENTITY,
                (entity, side) -> entity.automationInventory());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, LIME_VESSEL_ENTITY,
                (entity, side) -> entity.automationInventory());
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(MAIN_TAB)) {
            event.accept(CALCITE_LIME_KILN.get());
            event.accept(LIME_KILN_GAS_HOOD.get());
            event.accept(CARBONATED_LIME_MORTAR.get());
        }
    }
}
