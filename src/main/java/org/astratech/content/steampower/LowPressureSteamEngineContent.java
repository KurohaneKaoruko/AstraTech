package org.astratech.content.steampower;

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
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Combined low-pressure boiler, engine and closed water condenser. */
public final class LowPressureSteamEngineContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);

    public static final DeferredBlock<SteamEngineBlock> ENGINE = BLOCKS.register("low_pressure_steam_engine",
            () -> new SteamEngineBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0F, 8.0F).sound(SoundType.METAL).noOcclusion()
                    .requiresCorrectToolForDrops().pushReaction(PushReaction.BLOCK)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SteamEngineBlockEntity>> ENTITY =
            ENTITIES.register("low_pressure_steam_engine", () -> BlockEntityType.Builder.of(
                    SteamEngineBlockEntity::new, ENGINE.get()).build(null));
    public static final DeferredItem<BlockItem> ENGINE_ITEM = ITEMS.register("low_pressure_steam_engine",
            () -> new BlockItem(ENGINE.get(), new Item.Properties()) {
                @Override public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context,
                                                      List<Component> tooltip, TooltipFlag flag) {
                    tooltip.add(Component.translatable("tooltip.astratech.steam_engine.feed"));
                    tooltip.add(Component.translatable("tooltip.astratech.steam_engine.outputs"));
                    tooltip.add(Component.translatable("tooltip.astratech.steam_engine.use"));
                    tooltip.add(Component.translatable("tooltip.astratech.steam_engine.collect"));
                }
            });

    // Two forged steel frames, two iron plates, two copper plates, two kiln bricks and one native shaft.
    // Structural assembly only: it grants no alloy, purity or refining identity to the machine.
    public static final MaterialComposition ENGINE_BOM = new MaterialComposition(Map.of(
            "iron", 4_355_000_000_000L, "carbon", 14_000_000_000L,
            "copper", 1_764_000_000_000L, "aluminium", 432_000_000_000L,
            "silicon", 1_960_000_000_000L, "oxygen", 2_624_000_000_000L));
    private static boolean registered;

    private LowPressureSteamEngineContent() { }

    public static synchronized void register(IEventBus bus) {
        if (registered) return;
        MaterialProfiles.registerItem("astratech:low_pressure_steam_engine", ENGINE_BOM);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(LowPressureSteamEngineContent::capabilities);
        bus.addListener(LowPressureSteamEngineContent::creative);
        registered = true;
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, ENTITY, (entity, side) -> entity.items());
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            event.accept(ENGINE_ITEM.get());
        }
    }
}
