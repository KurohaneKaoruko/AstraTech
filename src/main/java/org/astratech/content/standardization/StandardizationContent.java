package org.astratech.content.standardization;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.registry.MaterialBlocks;

/** Registration boundary for the compact identity-preserving gram/kilogram packing machine. */
public final class StandardizationContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);

    public static final DeferredBlock<StandardizationBlock> STANDARDIZATION_MACHINE = BLOCKS.register(
            "standardization_machine", () -> new StandardizationBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY).strength(3.0F, 6.0F).sound(SoundType.COPPER).noOcclusion()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<StandardizationBlockEntity>> STANDARDIZATION_ENTITY =
            BLOCK_ENTITIES.register("standardization_machine", () -> BlockEntityType.Builder
                    .of(StandardizationBlockEntity::new, STANDARDIZATION_MACHINE.get()).build(null));
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ProcessScaleEntity>> PROCESS_SCALE_ENTITY =
            BLOCK_ENTITIES.register("process_scale", () -> BlockEntityType.Builder
                    .of(ProcessScaleEntity::new, MaterialBlocks.PROCESS_SCALE.get()).build(null));

    static {
        ITEMS.registerSimpleBlockItem(STANDARDIZATION_MACHINE);
    }

    private StandardizationContent() {
    }

    public static void register(IEventBus bus) {
        long iron = MaterialProfiles.IRON_INGOT_MICROGRAMS;
        long copper = MaterialProfiles.COPPER_INGOT_MICROGRAMS;
        // Three iron plates, an iron rod, two copper wires and one copper plate.
        MaterialProfiles.registerItem("astratech:process_scale", new MaterialComposition(Map.of(
                "iron", iron / 4 * 7, "copper", copper / 4 * 3)));
        // Precision core, two iron plates, two copper rods, a wire and the calibrated silica glass blank.
        MaterialProfiles.registerItem("astratech:portioning_unit", new MaterialComposition(Map.of(
                "iron", iron * 2, "copper", copper / 8 * 17, "silicon", 756_000_000_000L, "oxygen", 864_000_000_000L)));
        MaterialProfiles.registerItem("astratech:standardization_machine", new MaterialComposition(Map.of(
                "aluminium", 216_000_000_000L, "silicon", 980_000_000_000L, "oxygen", 1_312_000_000_000L)));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(StandardizationContent::registerCapabilities);
        bus.addListener(StandardizationContent::addCreativeContents);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, PROCESS_SCALE_ENTITY, ProcessScaleEntity::items);
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, STANDARDIZATION_ENTITY,
                (entity, side) -> entity.automationInventory());
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            event.accept(STANDARDIZATION_MACHINE.get());
        }
    }
}
