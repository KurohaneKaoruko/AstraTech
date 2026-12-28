package org.astratech.content.orbital;

import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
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
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.content.precision.PrecisionMachineBlock;
import org.astratech.content.precision.PrecisionStation;
import org.astratech.material.AssemblyProfiles;
import org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;

/** Stations use the precision controller's paid inventory and the world's shared downlink budget. */
public final class OrbitalContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("astratech");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "astratech");
    public static final DeferredBlock<PrecisionMachineBlock> ORBITAL_WORKBENCH = BLOCKS.register("orbital_workbench",
            () -> new PrecisionMachineBlock(properties(), PrecisionStation.ASSEMBLY));
    public static final DeferredBlock<PrecisionMachineBlock> LAUNCH_CONTROLLER = BLOCKS.register("launch_controller",
            () -> new PrecisionMachineBlock(properties(), PrecisionStation.LAUNCH));
    public static final DeferredBlock<RectennaBlock> RECTENNA = BLOCKS.register("rectenna", () -> new RectennaBlock(properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RectennaEntity>> RECTENNA_ENTITY = ENTITIES.register(
            "rectenna", () -> BlockEntityType.Builder.of(RectennaEntity::new, RECTENNA.get()).build(null));
    public static final DeferredItem<Item> COLLECTOR_DISH = payload("collector_dish");
    public static final DeferredItem<Item> COLLECTOR_SATELLITE = payload("collector_satellite");

    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, "astratech");
    public static final DeferredHolder<MenuType<?>, MenuType<OrbitalMenu>> MENU = MENUS.register("orbital_dispatch",
            () -> IForgeMenuType.create(OrbitalMenu::new));

    private OrbitalContent() { }
    private static BlockBehaviour.Properties properties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.5F, 7).sound(SoundType.METAL)
                .noOcclusion().pushReaction(PushReaction.BLOCK);
    }
    private static DeferredItem<Item> payload(String id) {
        return ITEMS.register(id, () -> new Item(new Item.Properties().stacksTo(1)) {
            @Override public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
                lines.add(Component.translatable("tooltip.astratech." + id));
            }
        });
    }
    public static void register(IEventBus bus) {
        AssemblyProfiles.register("orbital_workbench", "forged_steel_frame", "iron_rod", "forged_steel_frame",
                "copper_wire", "glass_cooler", "copper_wire", "iron_plate", "gold_wire", "iron_plate");
        AssemblyProfiles.register("launch_controller", "iron_rod", "silica_glass_blank", "iron_rod",
                "copper_wire", "gold_wire", "copper_wire", "forged_steel_frame", "glass_cooler", "forged_steel_frame");
        AssemblyProfiles.register("rectenna", "copper_wire", "gold_wire", "copper_wire",
                "iron_rod", "copper_wire", "iron_rod", "iron_plate", "silica_glass_blank", "iron_plate");
        OrbitalFabrication.registerProfiles();
        ITEMS.registerSimpleBlockItem(ORBITAL_WORKBENCH);
        ITEMS.registerSimpleBlockItem(LAUNCH_CONTROLLER);
        ITEMS.register("rectenna", () -> new BlockItem(RECTENNA.get(), new Item.Properties()) {
            @Override public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
                super.appendHoverText(stack, level, lines, flag);
                lines.add(Component.translatable("tooltip.astratech.rectenna"));
                lines.add(Component.translatable("tooltip.astratech.rectenna.energy"));
            }
        });
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        bus.addListener(OrbitalContent::ports);
        bus.addListener(OrbitalContent::creative);
    }
    private static void ports(RegisterCapabilitiesEvent event) {
        ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, RECTENNA_ENTITY, RectennaEntity::energyStorage);
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().location().toString().equals("astratech:main")) return;
        event.accept(ORBITAL_WORKBENCH.get());
        event.accept(OrbitalFabrication.exampleDish());
        event.accept(OrbitalFabrication.exampleSatellite());
        event.accept(LAUNCH_CONTROLLER.get());
        event.accept(RECTENNA.get());
    }
}
