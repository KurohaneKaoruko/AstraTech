package org.astratech.content.electrochemistry.engineering;

import java.util.List;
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
import org.astratech.content.electrochemistry.ControlledAbsorptionContent;
import org.astratech.content.electrochemistry.WetElectrolysisContent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;

/** Fabrication components used by the survival electrochemistry stations. */
public final class EngineeringComponentContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("astratech");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "astratech");
    public static final DeferredBlock<ComponentWorkstationBlock> COMPONENT_WORKSTATION = BLOCKS.register("component_workstation",
            () -> new ComponentWorkstationBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4, 8).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ComponentWorkstationBlockEntity>> ENTITY =
            ENTITIES.register("component_workstation", () -> BlockEntityType.Builder.of(ComponentWorkstationBlockEntity::new, COMPONENT_WORKSTATION.get()).build(null));
    public static final DeferredItem<Item> SUGAR_BINDER = item("electrode_sugar_binder");
    public static final DeferredItem<Item> GREEN_CARBON = item("electrode_green_compact");
    public static final DeferredItem<Item> BAKED_CARBON_ANODE = item("baked_carbon_anode");
    public static final DeferredItem<Item> IRON_CATHODE = item("iron_cathode");
    public static final DeferredItem<Item> GREEN_DIAPHRAGM = item("green_ceramic_diaphragm");
    public static final DeferredItem<Item> GREEN_GAS_PATH = item("green_ceramic_gas_path");
    public static final DeferredItem<Item> GREEN_VESSEL = item("green_ceramic_vessel");
    public static final DeferredItem<Item> FIRED_DIAPHRAGM = item("fired_ceramic_diaphragm");
    public static final DeferredItem<Item> FIRED_GAS_PATH = item("fired_ceramic_gas_path");
    public static final DeferredItem<Item> FIRED_VESSEL = item("fired_ceramic_vessel");
    public static final DeferredItem<Item> CERAMIC_DIAPHRAGM = item("ceramic_diaphragm");
    public static final DeferredItem<Item> CERAMIC_GAS_PATH = item("ceramic_gas_path");
    public static final DeferredItem<Item> CERAMIC_VESSEL = item("ceramic_vessel_prototype");
    public static final DeferredItem<Item> GLASS_BLANK = item("silica_glass_blank");
    public static final DeferredItem<Item> FORMED_COOLER = item("formed_glass_cooler");
    public static final DeferredItem<Item> GLASS_COOLER = item("glass_cooler");
    private static boolean registered;

    private EngineeringComponentContent() { }
    private static DeferredItem<Item> item(String id) {
        return ITEMS.registerSimpleItem(id);
    }
    public static synchronized void register(IEventBus bus) {
        if (registered) return;
        EngineeringComponentMaterials.register();
        ITEMS.registerSimpleBlockItem(COMPONENT_WORKSTATION);
        BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus);
        bus.addListener(EngineeringComponentContent::capabilities);
        bus.addListener(EngineeringComponentContent::creative);
        registered = true;
    }
    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, ENTITY, (entity, side) -> entity.energyStorage());
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(EngineeringComponentMaterials.id("main"))) {
            event.accept(COMPONENT_WORKSTATION.get());
            for (DeferredItem<Item> item : List.of(SUGAR_BINDER, GREEN_CARBON, BAKED_CARBON_ANODE, IRON_CATHODE,
                    GREEN_DIAPHRAGM, GREEN_GAS_PATH, GREEN_VESSEL, FIRED_DIAPHRAGM, FIRED_GAS_PATH, FIRED_VESSEL,
                    CERAMIC_DIAPHRAGM, CERAMIC_GAS_PATH, CERAMIC_VESSEL, GLASS_BLANK, FORMED_COOLER, GLASS_COOLER,
                    WetElectrolysisContent.CELL_CORE, ControlledAbsorptionContent.ABSORBER_CORE)) event.accept(item.get());
        }
    }
}
