package org.astratech.content.aluminium;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.material.AssemblyProfiles;
import org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities;
import org.astratech.platform.forge.registry.*;

/** A carbon-lined pot, its replaceable structural parts and the resulting conductor forms. */
public final class AluminiumContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("astratech");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "astratech");
    public static final DeferredBlock<AluminiumCellBlock> CELL = BLOCKS.register("aluminium_electrolysis_controller", AluminiumCellBlock::new);
    public static final DeferredBlock<Block> CATHODE_LINING = BLOCKS.register("carbon_cathode_lining", () -> new Block(parts()));
    public static final DeferredBlock<Block> HOOD = BLOCKS.register("aluminium_cell_hood", () -> new Block(parts().noOcclusion()));
    public static final DeferredItem<Item> WIRE_ROD = ITEMS.registerSimpleItem("aluminium_wire_rod");
    public static final DeferredItem<Item> WIRE = ITEMS.registerSimpleItem("aluminium_wire");
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AluminiumCellEntity>> CELL_ENTITY = ENTITIES.register(
            "aluminium_electrolysis_cell", () -> BlockEntityType.Builder.of(AluminiumCellEntity::new, CELL.get()).build(null));
    private AluminiumContent() { }
    private static BlockBehaviour.Properties parts() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(4, 8).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK);
    }
    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
    public static void register(IEventBus bus) {
        AluminiumProcess.register();
        AssemblyProfiles.register("aluminium_electrolysis_controller", "iron_plate", "iron_plate",
                "copper_wire", "copper_wire", "copper_wire", "copper_wire",
                "porcelain_insulator", "porcelain_insulator", "porcelain_insulator");
        AssemblyProfiles.register("carbon_cathode_lining", "baked_carbon_anode", "baked_carbon_anode",
                "baked_carbon_anode", "baked_carbon_anode", "iron_plate");
        AssemblyProfiles.register("aluminium_cell_hood", "mullite_firebrick", "mullite_firebrick",
                "mullite_firebrick", "mullite_firebrick", "iron_plate");
        ITEMS.registerSimpleBlockItem(CELL); ITEMS.registerSimpleBlockItem(CATHODE_LINING); ITEMS.registerSimpleBlockItem(HOOD);
        BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus);
        bus.addListener(AluminiumContent::capabilities); bus.addListener(AluminiumContent::creative);
    }
    private static void capabilities(RegisterCapabilitiesEvent event) {
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, CELL_ENTITY, (entity, side) -> entity.items());
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, CELL_ENTITY, (entity, side) -> entity.power());
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().location().equals(id("main"))) return;
        event.accept(CELL.get()); event.accept(CATHODE_LINING.get()); event.accept(HOOD.get());
        event.accept(WIRE_ROD.get()); event.accept(WIRE.get());
    }
}
