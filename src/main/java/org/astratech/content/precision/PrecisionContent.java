package org.astratech.content.precision;

import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.material.AssemblyProfiles;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;

/** A mounted substrate is a workpiece with a reusable fixture. It never has a bulk refining identity. */
public final class PrecisionContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("astratech");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "astratech");
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, "astratech");
    public static final DeferredBlock<PrecisionMachineBlock> CRYSTAL_PULLER = BLOCKS.register("crystal_puller",
            () -> new PrecisionMachineBlock(properties(), PrecisionStation.CRYSTAL));
    public static final DeferredBlock<PrecisionMachineBlock> CONTACT_ALIGNER = BLOCKS.register("contact_aligner",
            () -> new PrecisionMachineBlock(properties(), PrecisionStation.ALIGNER));
    public static final DeferredBlock<PhotoRelayBlock> PHOTO_RELAY = BLOCKS.register("photo_relay", () -> new PhotoRelayBlock(properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PrecisionMachineEntity>> ENTITY = ENTITIES.register(
            "precision_machine", () -> BlockEntityType.Builder.of(PrecisionMachineEntity::new, CRYSTAL_PULLER.get(), CONTACT_ALIGNER.get(),
                    org.astratech.content.orbital.OrbitalContent.ORBITAL_WORKBENCH.get(),
                    org.astratech.content.orbital.OrbitalContent.LAUNCH_CONTROLLER.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PhotoRelayEntity>> RELAY_ENTITY = ENTITIES.register(
            "photo_relay", () -> BlockEntityType.Builder.of(PhotoRelayEntity::new, PHOTO_RELAY.get()).build(null));
    public static final DeferredHolder<MenuType<?>, MenuType<PrecisionMenu>> MENU = MENUS.register("precision_machine",
            () -> IForgeMenuType.create(PrecisionMenu::new));
    public static final DeferredItem<Item> EMPTY_CARRIER = item("empty_carrier");
    public static final DeferredItem<Item> LOADED_CARRIER = item("loaded_carrier");
    public static final DeferredItem<Item> CONTACT_MASK = item("contact_mask");
    public static final DeferredItem<Item> PHOTO_ARRAY = item("photo_array");

    private PrecisionContent() { }
    private static BlockBehaviour.Properties properties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.5F, 7).sound(SoundType.METAL)
                .noOcclusion().pushReaction(PushReaction.BLOCK);
    }
    private static DeferredItem<Item> item(String id) {
        return ITEMS.register(id, () -> new Item(new Item.Properties().stacksTo(1)) {
            @Override public void appendHoverText(ItemStack stack, Level context, List<Component> lines, TooltipFlag flags) {
                lines.add(Component.translatable("tooltip.astratech." + id));
            }
        });
    }

    public static void register(IEventBus bus) {
        AssemblyProfiles.register("crystal_puller", "forged_steel_frame", "glass_cooler", "forged_steel_frame",
                "copper_wire", "silica_glass_blank", "copper_wire", "iron_wire", "minecraft:diamond", "iron_wire");
        AssemblyProfiles.register("contact_aligner", "baked_carbon_anode", "silica_glass_blank", "baked_carbon_anode",
                "copper_wire", "glass_cooler", "copper_wire", "forged_steel_frame", "gold_wire", "forged_steel_frame");
        AssemblyProfiles.register("photo_relay", "silica_glass_blank", "gold_wire", "copper_wire", "iron_plate", "copper_wire");
        MaterialComposition carrier = AssemblyProfiles.parts("iron_rod", "fired_ceramic_diaphragm", "iron_rod");
        MaterialProfiles.registerItem("astratech:empty_carrier", carrier);
        MaterialProfiles.registerItem("astratech:loaded_carrier", carrier.plus(new MaterialComposition(Map.of("silicon", 20_000_000L))));
        OpticsProcess.registerProfiles();
        ITEMS.registerSimpleBlockItem(CRYSTAL_PULLER);
        ITEMS.registerSimpleBlockItem(CONTACT_ALIGNER);
        ITEMS.registerSimpleBlockItem(PHOTO_RELAY);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        bus.addListener(PrecisionContent::registerPorts);
        bus.addListener(PrecisionContent::creative);
    }

    private static void registerPorts(RegisterCapabilitiesEvent event) {
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, ENTITY, (entity, side) -> entity.energyStorage());
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, PrecisionMachineEntity::items);
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().location().toString().equals("astratech:main")) return;
        event.accept(CRYSTAL_PULLER.get());
        event.accept(EMPTY_CARRIER.get());
        event.accept(CrystalProcess.exampleCarrier());
        event.accept(CONTACT_ALIGNER.get());
        event.accept(OpticsProcess.exampleMask());
        event.accept(OpticsProcess.exampleArray());
        event.accept(PHOTO_RELAY.get());
    }
}
