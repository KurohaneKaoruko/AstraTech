package org.astratech.content.waterpower;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.SoundType;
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

/** Dedicated module boundary. The hub has no FE capability, refining identity or material storage. */
public final class WaterPowerContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    public static final DeferredBlock<WaterWheelBlock> WATER_WHEEL = BLOCKS.register("water_wheel", () -> new WaterWheelBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(3.0F).sound(SoundType.WOOD).noOcclusion()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WaterWheelBlockEntity>> WATER_WHEEL_ENTITY =
            ENTITIES.register("water_wheel", () -> BlockEntityType.Builder.of(WaterWheelBlockEntity::new, WATER_WHEEL.get()).build(null));
    private static boolean registered;

    static { ITEMS.register("water_wheel", () -> new WaterWheelBlockItem(WATER_WHEEL.get())); }

    private WaterPowerContent() { }

    public static synchronized void register(IEventBus bus) {
        if (registered) return;
        // 6 exact oak planks + 2 iron ingots + native_shaft (2 iron + 3 copper rods).
        // Preserve the oak proxy's integer H/O amounts, without formula re-rounding.
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":water_wheel", new MaterialComposition(Map.of(
                "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 4, "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4 * 3, "carbon", 468_750_000_000L,
                "hydrogen", 68_750_000_004L, "oxygen", 512_499_999_996L)));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(WaterPowerContent::addCreativeContents);
        registered = true;
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) event.accept(WATER_WHEEL.get());
    }
}
