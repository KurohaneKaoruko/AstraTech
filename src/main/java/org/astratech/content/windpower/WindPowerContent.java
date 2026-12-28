package org.astratech.content.windpower;

import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Independent registration boundary for the bounded native-wind mechanical source. */
public final class WindPowerContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);

    public static final DeferredBlock<WindTurbineBlock> WIND_TURBINE = BLOCKS.register("wind_turbine",
            () -> new WindTurbineBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.5F, 6.0F).sound(SoundType.METAL).noOcclusion()));
    public static final DeferredBlock<Block> WIND_TURBINE_BEARING = BLOCKS.register("wind_turbine_bearing",
            () -> new Block(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.5F, 6.0F).sound(SoundType.METAL)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WindTurbineBlockEntity>> WIND_TURBINE_ENTITY =
            ENTITIES.register("wind_turbine", () -> BlockEntityType.Builder
                    .of(WindTurbineBlockEntity::new, WIND_TURBINE.get()).build(null));

    static {
        ITEMS.register("wind_turbine", () -> new WindTurbineBlockItem(WIND_TURBINE.get()));
        ITEMS.register("wind_turbine_bearing", () -> new BlockItem(WIND_TURBINE_BEARING.get(), new Item.Properties()));
    }

    private static boolean registered;

    private WindPowerContent() { }

    public static synchronized void register(IEventBus modBus) {
        if (registered) return;
        registerConstructionProfile();
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        ENTITIES.register(modBus);
        modBus.addListener(WindPowerContent::addCreativeContents);
        registered = true;
    }

    public static List<DeferredBlock<? extends Block>> blocks() {
        return List.of(WIND_TURBINE, WIND_TURBINE_BEARING);
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            blocks().forEach(block -> event.accept(block.get()));
        }
    }

    private static void registerConstructionProfile() {
        MaterialComposition iron = new MaterialComposition(Map.of("iron", MaterialProfiles.IRON_INGOT_MICROGRAMS));
        MaterialComposition plate = new MaterialComposition(Map.of("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 2));
        MaterialComposition rod = new MaterialComposition(Map.of("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4));
        // The recipe consumes four iron ingots, two calibrated copper plates and two calibrated copper rods.
        MaterialProfiles.registerItem("astratech:wind_turbine", iron.times(4).plus(plate.times(2)).plus(rod.times(2)));
        // Four iron ingots + four copper plates + one copper rod, all existing calibrated inputs.
        MaterialProfiles.registerItem("astratech:wind_turbine_bearing", iron.times(4).plus(plate.times(4)).plus(rod));
    }
}
