package org.astratech.content.electrochemistry.solar;

import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** A water-checked ceramic vessel and two iron plates; the open tray has no energy capability. */
public final class SolarCrystallizationContent {
    private static final String MOD_ID = "astratech";
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);

    public static final DeferredBlock<SolarCrystallizationBlock> TRAY = BLOCKS.register("solar_crystallization_tray",
            () -> new SolarCrystallizationBlock(BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_WHITE)
                    .strength(3.0F, 6.0F).sound(SoundType.STONE).noOcclusion()
                    .requiresCorrectToolForDrops().pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SolarCrystallizationBlockEntity>> ENTITY =
            ENTITIES.register("solar_crystallization_tray", () -> BlockEntityType.Builder.of(
                    SolarCrystallizationBlockEntity::new, TRAY.get()).build(null));
    public static final DeferredItem<BlockItem> TRAY_ITEM = ITEMS.register("solar_crystallization_tray",
            () -> new BlockItem(TRAY.get(), new Item.Properties().stacksTo(1)) {
                @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context,
                                                      List<Component> tooltip, TooltipFlag flag) {
                    for (String key : List.of("feed", "solar", "outputs", "use", "model")) {
                        tooltip.add(Component.translatable("tooltip.astratech.solar_crystallization." + key));
                    }
                }
            });
    public static final MaterialComposition TRAY_BOM = EngineeringComponentMaterials.VESSEL.plus(
            new MaterialComposition(Map.of("iron", MaterialProfiles.IRON_INGOT_MICROGRAMS)));
    private static boolean registered;

    private SolarCrystallizationContent() { }
    public static synchronized void register(IEventBus bus) {
        if (registered) return;
        MaterialProfiles.registerItem(MOD_ID + ":solar_crystallization_tray", TRAY_BOM);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(SolarCrystallizationContent::capabilities);
        bus.addListener(SolarCrystallizationContent::creative);
        registered = true;
    }
    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (tray, side) -> tray.items());
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(MOD_ID, "main"))) event.accept(TRAY_ITEM.get());
    }
}
