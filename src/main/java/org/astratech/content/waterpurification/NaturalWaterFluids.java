package org.astratech.content.waterpurification;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fluids.ForgeFlowingFluid;
import net.minecraftforge.fluids.FluidType;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import org.astratech.AstraTech;

/** Reserved fluid declarations; registration remains closed until the fluid payload bridge exists. */
public final class NaturalWaterFluids {
    private static final DeferredRegister<FluidType> TYPES =
            DeferredRegister.create(ForgeRegistries.Keys.FLUID_TYPES, AstraTech.MOD_ID);
    private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, AstraTech.MOD_ID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);

    public static final DeferredHolder<FluidType, FluidType> NATURAL_WATER_TYPE = TYPES.register("natural_water",
            () -> new FluidType(FluidType.Properties.create().density(1_000).viscosity(1_000)
                    .canConvertToSource(false).descriptionId("fluid_type.astratech.natural_water")));
    public static final DeferredHolder<FluidType, FluidType> PURE_WATER_TYPE = TYPES.register("pure_water",
            () -> new FluidType(FluidType.Properties.create().density(998).viscosity(1_000)
                    .canConvertToSource(false).descriptionId("fluid_type.astratech.pure_water")));

    public static final DeferredHolder<Fluid, ForgeFlowingFluid.Source> NATURAL_WATER_STILL =
            FLUIDS.register("natural_water", () -> new ForgeFlowingFluid.Source(naturalProperties()));
    public static final DeferredHolder<Fluid, ForgeFlowingFluid.Flowing> NATURAL_WATER_FLOWING =
            FLUIDS.register("flowing_natural_water", () -> new ForgeFlowingFluid.Flowing(naturalProperties()));
    public static final DeferredBlock<LiquidBlock> NATURAL_WATER_BLOCK = BLOCKS.register("natural_water",
            () -> new LiquidBlock(NATURAL_WATER_STILL.get(), BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE)
                    .replaceable().noCollission().strength(100.0F)));

    public static final DeferredHolder<Fluid, ForgeFlowingFluid.Source> PURE_WATER_STILL =
            FLUIDS.register("pure_water", () -> new ForgeFlowingFluid.Source(pureProperties()));
    public static final DeferredHolder<Fluid, ForgeFlowingFluid.Flowing> PURE_WATER_FLOWING =
            FLUIDS.register("flowing_pure_water", () -> new ForgeFlowingFluid.Flowing(pureProperties()));
    public static final DeferredBlock<LiquidBlock> PURE_WATER_BLOCK = BLOCKS.register("pure_water",
            () -> new LiquidBlock(PURE_WATER_STILL.get(), BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE)
                    .replaceable().noCollission().strength(100.0F)));

    private static boolean registered;

    private NaturalWaterFluids() {
    }

    /**
     * Fluid registration is deliberately disabled: a validated batch value alone cannot make ordinary
     * NeoForge fluid stacks preserve per-batch composition across transfer and persistence.
     */
    public static synchronized boolean registerIfCalibrated(IEventBus bus) {
        if (registered) {
            return true;
        }
        return false;
    }

    public static boolean enabled() {
        return registered;
    }

    public static boolean isNaturalWater(Fluid fluid) {
        return registered && fluid == NATURAL_WATER_STILL.get();
    }

    public static boolean isPureWater(Fluid fluid) {
        return registered && fluid == PURE_WATER_STILL.get();
    }

    private static ForgeFlowingFluid.Properties naturalProperties() {
        return new ForgeFlowingFluid.Properties(() -> NATURAL_WATER_TYPE.get(), NATURAL_WATER_STILL,
                NATURAL_WATER_FLOWING).block(NATURAL_WATER_BLOCK).tickRate(10).slopeFindDistance(4)
                .levelDecreasePerBlock(1);
    }

    private static ForgeFlowingFluid.Properties pureProperties() {
        return new ForgeFlowingFluid.Properties(() -> PURE_WATER_TYPE.get(), PURE_WATER_STILL,
                PURE_WATER_FLOWING).block(PURE_WATER_BLOCK).tickRate(10).slopeFindDistance(4)
                .levelDecreasePerBlock(1);
    }
}
