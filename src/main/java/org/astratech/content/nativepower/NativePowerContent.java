package org.astratech.content.nativepower;

import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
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

/** Independent registration boundary; call register after MaterialSystem from the mod constructor. */
public final class NativePowerContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);

    public static final DeferredBlock<NativePowerBlock> HAND_DRIVE = machine("hand_drive");
    public static final DeferredBlock<NativePowerBlock> NATIVE_SHAFT = machine("native_shaft");
    public static final DeferredBlock<NativePowerBlock> BRONZE_NATIVE_SHAFT = machine("bronze_native_shaft");
    public static final DeferredBlock<NativePowerBlock> ELECTRIC_MOTOR = machine("electric_motor");
    public static final DeferredBlock<NativePowerBlock> MECHANICAL_GENERATOR = machine("mechanical_generator");
    public static final DeferredBlock<NativePowerBlock> POWER_BUFFER = machine("power_buffer");
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NativePowerBlockEntity>> MACHINE_ENTITY =
            ENTITIES.register("native_power", () -> BlockEntityType.Builder.of(NativePowerBlockEntity::new,
                    HAND_DRIVE.get(), NATIVE_SHAFT.get(), BRONZE_NATIVE_SHAFT.get(), ELECTRIC_MOTOR.get(),
                    MECHANICAL_GENERATOR.get(), POWER_BUFFER.get()).build(null));
    private static boolean registered;

    private NativePowerContent() {
    }

    private static DeferredBlock<NativePowerBlock> machine(String id) {
        DeferredBlock<NativePowerBlock> block = BLOCKS.register(id, () -> new NativePowerBlock(
                BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0F, 6.0F)
                        .sound(SoundType.METAL).noOcclusion().requiresCorrectToolForDrops()));
        ITEMS.register(id, () -> new NativePowerBlockItem(block.get()));
        return block;
    }

    public static synchronized void register(IEventBus bus) {
        if (registered) {
            return;
        }
        registerConstructionProfiles();
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(NativePowerContent::registerCapabilities);
        bus.addListener(NativePowerContent::addCreativeContents);
        registered = true;
    }

    public static List<DeferredBlock<NativePowerBlock>> blocks() {
        return List.of(HAND_DRIVE, NATIVE_SHAFT, BRONZE_NATIVE_SHAFT, ELECTRIC_MOTOR, MECHANICAL_GENERATOR, POWER_BUFFER);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, MACHINE_ENTITY,
                NativePowerBlockEntity::energyStorage);
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            blocks().forEach(block -> event.accept(block.get()));
        }
    }

    private static void registerConstructionProfiles() {
        MaterialComposition iron = new MaterialComposition(Map.of("iron", MaterialProfiles.IRON_INGOT_MICROGRAMS));
        MaterialComposition plate = new MaterialComposition(Map.of("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 2));
        MaterialComposition rod = new MaterialComposition(Map.of("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4));
        MaterialComposition wire = new MaterialComposition(Map.of("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 8));
        // The already calibrated kiln_bricks = four lining units (MaterialProfiles), without resolving holders early.
        MaterialComposition bricks = new MaterialComposition(Map.of("aluminium", 54_000_000_000L,
                "silicon", 245_000_000_000L, "oxygen", 328_000_000_000L)).times(4);
        MaterialProfiles.registerItem("astratech:hand_drive", iron.times(2).plus(plate.times(2))
                .plus(rod.times(2)).plus(wire));
        MaterialProfiles.registerItem("astratech:native_shaft", iron.times(2).plus(rod.times(3)));
        // A structural assembly, deliberately not an alloy/refining identity: 2 iron ingots + 3 CuSn10 rods.
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":bronze_native_shaft", new MaterialComposition(Map.of(
                "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 2,
                "copper", org.astratech.content.tinbronze.TinBronzeMaterials.BRONZE_ROD_MICROGRAMS / 10 * 27,
                "tin", org.astratech.content.tinbronze.TinBronzeMaterials.BRONZE_ROD_MICROGRAMS / 10 * 3)));
        MaterialProfiles.registerItem("astratech:electric_motor", iron.times(2).plus(plate.times(2))
                .plus(rod.times(2)).plus(wire).plus(bricks.times(2)));
        MaterialProfiles.registerItem("astratech:mechanical_generator", iron.times(2).plus(plate.times(2))
                .plus(wire.times(3)).plus(bricks.times(2)));
        MaterialProfiles.registerItem("astratech:power_buffer", iron.plus(plate.times(4))
                .plus(wire.times(3)).plus(bricks));
    }
}
