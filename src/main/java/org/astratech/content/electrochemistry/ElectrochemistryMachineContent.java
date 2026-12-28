package org.astratech.content.electrochemistry;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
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
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.registry.MaterialBlocks;

/** Fixed stages, including the existing collector and condenser registry entries. */
public final class ElectrochemistryMachineContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    public static final DeferredBlock<ElectrochemistryMachineBlock> BRINE_PREPARATION_STATION =
            block("brine_preparation_station", Stage.PREPARE_BRINE);
    public static final DeferredBlock<ElectrochemistryMachineBlock> DIAPHRAGM_ELECTROLYZER =
            block("diaphragm_electrolyzer", Stage.ELECTROLYZE);
    public static final DeferredBlock<ElectrochemistryMachineBlock> HYDROGEN_CHLORINE_ABSORBER =
            block("hydrogen_chlorine_absorber", Stage.SYNTHESIZE_AND_ABSORB);
    public static final DeferredBlock<ElectrochemistryMachineBlock> CALCITE_ACID_REACTOR =
            block("calcite_acid_reactor", Stage.ACID_DIGEST_CALCITE);
    public static final DeferredBlock<ElectrochemistryMachineBlock> CELL_LIQUOR_CARBONATOR =
            block("cell_liquor_carbonator", Stage.ABSORB_CARBON_DIOXIDE);
    public static final DeferredItem<BlockItem> BRINE_PREPARATION_STATION_ITEM = item("brine_preparation_station", BRINE_PREPARATION_STATION);
    public static final DeferredItem<BlockItem> DIAPHRAGM_ELECTROLYZER_ITEM = item("diaphragm_electrolyzer", DIAPHRAGM_ELECTROLYZER);
    public static final DeferredItem<BlockItem> HYDROGEN_CHLORINE_ABSORBER_ITEM = item("hydrogen_chlorine_absorber", HYDROGEN_CHLORINE_ABSORBER);
    public static final DeferredItem<BlockItem> CALCITE_ACID_REACTOR_ITEM = item("calcite_acid_reactor", CALCITE_ACID_REACTOR);
    public static final DeferredItem<BlockItem> CELL_LIQUOR_CARBONATOR_ITEM = item("cell_liquor_carbonator", CELL_LIQUOR_CARBONATOR);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ElectrochemistryMachineBlockEntity>> ENTITY =
            ENTITIES.register("electrochemistry_machine", () -> BlockEntityType.Builder.of(
                    ElectrochemistryMachineBlockEntity::new, BRINE_PREPARATION_STATION.get(), DIAPHRAGM_ELECTROLYZER.get(),
                    HYDROGEN_CHLORINE_ABSORBER.get(), CALCITE_ACID_REACTOR.get(), CELL_LIQUOR_CARBONATOR.get(),
                    MaterialBlocks.CHEMICAL_COLLECTOR.get(), MaterialBlocks.CONDENSER.get()).build(null));

    private ElectrochemistryMachineContent() { }
    private static DeferredBlock<ElectrochemistryMachineBlock> block(String id, Stage stage) {
        return BLOCKS.register(id, () -> {
            BlockBehaviour.Properties properties = BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(4.0F, 8.0F).sound(SoundType.STONE).pushReaction(PushReaction.BLOCK);
            if (stage == Stage.PREPARE_BRINE || stage == Stage.ELECTROLYZE
                    || stage == Stage.ABSORB_CARBON_DIOXIDE) properties.noOcclusion();
            return new ElectrochemistryMachineBlock(stage, properties);
        });
    }
    private static DeferredItem<BlockItem> item(String id, DeferredBlock<ElectrochemistryMachineBlock> block) {
        return ITEMS.register(id, () -> new BlockItem(block.get(), new Item.Properties().stacksTo(1)));
    }
    public static ElectrochemistryMachineBlock block(Stage stage) {
        return switch (stage) {
            case PREPARE_BRINE -> BRINE_PREPARATION_STATION.get();
            case ELECTROLYZE -> DIAPHRAGM_ELECTROLYZER.get();
            case SYNTHESIZE_AND_ABSORB -> HYDROGEN_CHLORINE_ABSORBER.get();
            case ACID_DIGEST_CALCITE -> CALCITE_ACID_REACTOR.get();
            case ABSORB_CARBON_DIOXIDE -> CELL_LIQUOR_CARBONATOR.get();
            case PRECIPITATE_CALCITE -> (ElectrochemistryMachineBlock) MaterialBlocks.CHEMICAL_COLLECTOR.get();
            case CONCENTRATE_BRINE -> (ElectrochemistryMachineBlock) MaterialBlocks.CONDENSER.get();
        };
    }
    public static Item item(Stage stage) { return block(stage).asItem(); }
    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(ElectrochemistryMachineContent::capabilities);
        bus.addListener(ElectrochemistryMachineContent::creative);
    }
    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items(side));
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, ENTITY, (entity, side) -> entity.energyStorage());
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            for (Stage stage : Stage.values()) if (!stage.recovery()) event.accept(block(stage));
        }
    }
}
