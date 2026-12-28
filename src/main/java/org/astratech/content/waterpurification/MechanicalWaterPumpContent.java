package org.astratech.content.waterpurification;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Registration boundary; the coordinator calls register after native-power construction profiles. */
public final class MechanicalWaterPumpContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);

    public static final DeferredBlock<MechanicalWaterPumpBlock> PUMP = BLOCKS.register("mechanical_water_pump",
            () -> new MechanicalWaterPumpBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(3.5F, 6.0F).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MechanicalWaterPumpBlockEntity>> ENTITY =
            ENTITIES.register("mechanical_water_pump", () -> BlockEntityType.Builder.of(
                    MechanicalWaterPumpBlockEntity::new, PUMP.get()).build(null));
    public static final DeferredItem<BlockItem> PUMP_ITEM = ITEMS.register("mechanical_water_pump",
            () -> new BlockItem(PUMP.get(), new Item.Properties()));

    // 2 iron plates + 2 copper plates + 1 copper rod + 1 native shaft.
    // native_shaft itself is 2 iron ingots + 3 copper rods; this is a structural BOM, not a process lot.
    public static final MaterialComposition PUMP_BOM = new MaterialComposition(Map.of(
            "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 3,
            "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS * 2));
    private static boolean registered;

    private MechanicalWaterPumpContent() { }

    public static synchronized void register(IEventBus bus) {
        if (registered) return;
        MaterialProfiles.registerItem("astratech:mechanical_water_pump", PUMP_BOM);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(MechanicalWaterPumpContent::creative);
        registered = true;
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            event.accept(PUMP_ITEM.get());
        }
    }
}
