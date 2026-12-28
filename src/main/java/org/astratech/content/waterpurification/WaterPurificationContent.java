package org.astratech.content.waterpurification;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.registry.MaterialBlocks;

/** Parent's only new water hookup: WaterPurificationContent.register(modEventBus), after shared material registries. */
public final class WaterPurificationContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES =
            DeferredRegister.create(Registries.FEATURE, AstraTech.MOD_ID);

    // Geological source has no item form or recipe: breaking recovers the remaining matter, never a fresh spring.
    public static final DeferredBlock<MineralSpringBlock> MINERAL_SPRING = BLOCKS.register("mineral_spring",
            () -> new MineralSpringBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .strength(3.0F, 6.0F).sound(SoundType.STONE).pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MineralSpringBlockEntity>> MINERAL_SPRING_ENTITY =
            ENTITIES.register("mineral_spring", () -> BlockEntityType.Builder.of(MineralSpringBlockEntity::new,
                    MINERAL_SPRING.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WaterBatchTankBlockEntity>> WATER_TANK_ENTITY =
            ENTITIES.register("water_batch_tank", () -> BlockEntityType.Builder.of(WaterBatchTankBlockEntity::new,
                    MaterialBlocks.FLUID_TANK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WaterPurificationBlockEntity>> PURIFIER_ENTITY =
            ENTITIES.register("water_purification_controller", () -> BlockEntityType.Builder.of(WaterPurificationBlockEntity::new,
                    MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get()).build(null));
    public static final DeferredHolder<Feature<?>, MineralSpringFeature> MINERAL_SPRING_FEATURE =
            FEATURES.register("mineral_spring", MineralSpringFeature::new);

    private WaterPurificationContent() {
    }

    public static void register(IEventBus bus) {
        WaterMachineBoms.registerProfiles();
        BLOCKS.register(bus);
        ENTITIES.register(bus);
        FEATURES.register(bus);
        bus.addListener(WaterPurificationContent::capabilities);
        MinecraftForge.EVENT_BUS.addListener(WaterBatchReadout::tooltip);
        // NaturalWaterFluids remains deliberately unregistered: ordinary fluid transfer does not carry this contract.
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, MINERAL_SPRING_ENTITY,
                (source, side) -> source.itemHandler());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, WATER_TANK_ENTITY,
                (tank, side) -> tank.itemHandler());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, PURIFIER_ENTITY,
                (purifier, side) -> purifier.itemHandler());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, PURIFIER_ENTITY,
                (purifier, side) -> purifier.energyStorage());
    }
}
