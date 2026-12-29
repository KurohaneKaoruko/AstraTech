package org.astratech.content.electricgrid;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.material.AssemblyProfiles;
import org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities;
import org.astratech.platform.forge.registry.*;

/** Passive porcelain-supported conductors share the existing materials tab and Forge energy API. */
public final class ElectricGridContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("astratech");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "astratech");
    public static final DeferredBlock<EnergyLinkBlock> CONDUIT = BLOCKS.register("porcelain_copper_conduit", EnergyLinkBlock::new);
    public static final DeferredBlock<EnergyLinkBlock> JUNCTION = BLOCKS.register("porcelain_junction", EnergyLinkBlock::new);
    public static final DeferredBlock<EnergyLinkBlock> ALUMINIUM_CONDUIT = BLOCKS.register("porcelain_aluminium_conduit", EnergyLinkBlock::new);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EnergyLinkEntity>> ENTITY = ENTITIES.register(
            "porcelain_energy_link", () -> BlockEntityType.Builder.of(EnergyLinkEntity::new, CONDUIT.get(), JUNCTION.get(), ALUMINIUM_CONDUIT.get()).build(null));
    private ElectricGridContent() { }
    public static void register(IEventBus bus) {
        AssemblyProfiles.register("porcelain_copper_conduit", "porcelain_insulator", "copper_wire");
        AssemblyProfiles.register("porcelain_aluminium_conduit", "porcelain_insulator", "aluminium_wire");
        AssemblyProfiles.register("porcelain_junction", "porcelain_insulator", "porcelain_insulator", "porcelain_insulator",
                "copper_wire", "copper_wire", "copper_wire");
        ITEMS.registerSimpleBlockItem(CONDUIT); ITEMS.registerSimpleBlockItem(JUNCTION); ITEMS.registerSimpleBlockItem(ALUMINIUM_CONDUIT);
        BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus);
        bus.addListener(ElectricGridContent::capabilities); bus.addListener(ElectricGridContent::creative);
    }
    private static void capabilities(RegisterCapabilitiesEvent event) {
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, ENTITY, EnergyLinkEntity::port);
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().location().toString().equals("astratech:main")) return;
        event.accept(CONDUIT.get()); event.accept(JUNCTION.get());
        event.accept(ALUMINIUM_CONDUIT.get());
    }
}
