package org.astratech.content.steel;

import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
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
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Standalone registration boundary; the coordinator wires register(bus) into the shared entry point. */
public final class SteelForgingContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);

    public static final DeferredBlock<SteelForgingBlock> FURNACE = BLOCKS.register("steel_forging_furnace",
            () -> new SteelForgingBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0F, 8.0F).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SteelForgingBlockEntity>> ENTITY =
            ENTITIES.register("steel_forging_furnace", () -> BlockEntityType.Builder.of(
                    SteelForgingBlockEntity::new, FURNACE.get()).build(null));
    public static final DeferredItem<BlockItem> FURNACE_ITEM = ITEMS.register("steel_forging_furnace",
            () -> new BlockItem(FURNACE.get(), new Item.Properties()) {
                @Override public Component getName(ItemStack stack) {
                    return Component.translatableWithFallback("block.astratech.steel_forging_furnace", "Steel Hot Forging Furnace");
                }
            });
    public static final DeferredItem<Item> FORGED_STEEL_FRAME = ITEMS.register("forged_steel_frame",
            () -> new Item(new Item.Properties()) {
                @Override public Component getName(ItemStack stack) {
                    return Component.translatableWithFallback("item.astratech.forged_steel_frame", "Forged Steel Frame Component");
                }
                @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context,
                                                      List<Component> tooltip, TooltipFlag flag) {
                    tooltip.add(Component.translatableWithFallback("tooltip.astratech.forged_steel_frame.mass",
                            "875 kg: 868 kg Fe + 7 kg C; the original 0.8 wt% carbon-steel lot."));
                    tooltip.add(Component.translatableWithFallback("tooltip.astratech.forged_steel_frame.use",
                            "Eight components assemble one 7000 kg steel structure block."));
                }
            });

    // Four existing half-ingot iron plates, two eighth-ingot copper wires, three calibrated kiln bricks.
    public static final MaterialComposition FURNACE_BOM = new MaterialComposition(Map.of(
            "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS / 2)).times(4)
            .plus(new MaterialComposition(Map.of("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 8)).times(2))
            .plus(new MaterialComposition(Map.of("aluminium", 216_000_000_000L,
                    "silicon", 980_000_000_000L, "oxygen", 1_312_000_000_000L)).times(3));
    private static boolean registered;

    private SteelForgingContent() { }

    public static synchronized void register(IEventBus bus) {
        if (registered) return;
        SteelMaterials.registerProfiles();
        MaterialProfiles.registerIdentity("astratech:forged_steel_frame", SteelMaterials.steelLot(),
                SteelMaterials.STEEL_INGOT_MICROGRAMS);
        // A machine BOM is a structural composition, not a new refining identity or steel grade.
        MaterialProfiles.registerItem("astratech:steel_forging_furnace", FURNACE_BOM);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(SteelForgingContent::capabilities);
        bus.addListener(SteelForgingContent::creative);
        registered = true;
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, ENTITY, (entity, side) -> entity.energyStorage());
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(SteelMaterials.id("main"))) {
            event.accept(FURNACE_ITEM.get());
            event.accept(FORGED_STEEL_FRAME.get());
        }
    }
}
