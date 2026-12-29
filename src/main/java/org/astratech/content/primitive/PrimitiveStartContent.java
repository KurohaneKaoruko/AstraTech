package org.astratech.content.primitive;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.astratech.platform.forge.registry.DeferredBlock;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;

/** Opening-only behavior is gated; stable registrations and the industrial modules are never switched off. */
public final class PrimitiveStartContent {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("astratech");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "astratech");
    public static final DeferredBlock<PotteryHearthBlock> HEARTH = BLOCKS.register("pottery_hearth", PotteryHearthBlock::new);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PotteryHearthEntity>> HEARTH_ENTITY =
            ENTITIES.register("pottery_hearth", () -> BlockEntityType.Builder.of(PotteryHearthEntity::new, HEARTH.get()).build(null));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> HEARTH_ITEM = ITEMS.register("pottery_hearth",
            () -> new net.minecraft.world.item.BlockItem(HEARTH.get(), new Item.Properties()));
    public static final DeferredItem<PrimitiveResourceItem> CLAY_RETORT = ITEMS.register("clay_retort",
            () -> new PrimitiveResourceItem(new Item.Properties().stacksTo(1), "tooltip.astratech.clay_retort"));
    public static final DeferredItem<PrimitiveResourceItem> CLAY_TUYERE = ITEMS.register("clay_tuyere",
            () -> new PrimitiveResourceItem(new Item.Properties().stacksTo(1), "tooltip.astratech.clay_tuyere"));
    public static final DeferredItem<MiningHammerItem> STONE_HAMMER = ITEMS.register("stone_mining_hammer",
            () -> new MiningHammerItem(MiningHammerItem.Head.STONE));
    public static final DeferredItem<MiningHammerItem> COPPER_HAMMER = ITEMS.register("copper_mining_hammer",
            () -> new MiningHammerItem(MiningHammerItem.Head.COPPER));
    public static final DeferredItem<MiningHammerItem> BRONZE_PICK = ITEMS.register("bronze_mining_pick",
            () -> new MiningHammerItem(MiningHammerItem.Head.BRONZE));
    public static final DeferredBlock<BloomeryBlock> BLOOMERY = BLOCKS.register("clay_bloomery", BloomeryBlock::new);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BloomeryEntity>> BLOOMERY_ENTITY =
            ENTITIES.register("clay_bloomery", () -> BlockEntityType.Builder.of(BloomeryEntity::new, BLOOMERY.get()).build(null));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> BLOOMERY_ITEM = ITEMS.register("clay_bloomery",
            () -> new net.minecraft.world.item.BlockItem(BLOOMERY.get(), new Item.Properties()));
    public static final DeferredItem<PrimitiveResourceItem> FORGE_HAMMER = ITEMS.register("iron_forging_hammer",
            () -> new PrimitiveResourceItem(new Item.Properties().durability(384), "tooltip.astratech.iron_forging_hammer"));
    public static final DeferredBlock<WorkshopActuatorBlock> SHAFT_BELLOWS = BLOCKS.register("shaft_bellows", () -> new WorkshopActuatorBlock(false));
    public static final DeferredBlock<WorkshopActuatorBlock> HELVE_HAMMER = BLOCKS.register("helve_hammer", () -> new WorkshopActuatorBlock(true));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WorkshopActuatorEntity>> ACTUATOR_ENTITY =
            ENTITIES.register("workshop_actuator", () -> BlockEntityType.Builder.of(WorkshopActuatorEntity::new,
                    SHAFT_BELLOWS.get(), HELVE_HAMMER.get()).build(null));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> SHAFT_BELLOWS_ITEM = ITEMS.register("shaft_bellows",
            () -> new net.minecraft.world.item.BlockItem(SHAFT_BELLOWS.get(), new Item.Properties()));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> HELVE_HAMMER_ITEM = ITEMS.register("helve_hammer",
            () -> new net.minecraft.world.item.BlockItem(HELVE_HAMMER.get(), new Item.Properties()));
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, "astratech");
    public static final DeferredItem<FireDrillItem> FIRE_DRILL = ITEMS.register("fire_drill",
            () -> new FireDrillItem(new Item.Properties().durability(32)));
    public static final DeferredItem<KnappingCoreItem> KNAPPING_CORE = ITEMS.register("knapping_core",
            () -> new KnappingCoreItem(new Item.Properties()));
    public static final DeferredItem<PrimitiveResourceItem> STONE_CUTTING_EDGE = ITEMS.register("stone_cutting_edge",
            () -> new PrimitiveResourceItem(new Item.Properties(), "tooltip.astratech.stone_cutting_edge"));
    public static final DeferredItem<PrimitiveResourceItem> STONE_FLAKES = ITEMS.register("stone_flakes",
            () -> new PrimitiveResourceItem(new Item.Properties(), "tooltip.astratech.stone_flakes"));
    public static final DeferredItem<PrimitiveResourceItem> PLANT_FIBRE = ITEMS.register("plant_fibre",
            () -> new PrimitiveResourceItem(new Item.Properties(), "tooltip.astratech.plant_fibre"));
    public static final DeferredItem<PrimitiveResourceItem> PLANT_CORD = ITEMS.register("plant_cord",
            () -> new PrimitiveResourceItem(new Item.Properties(), "tooltip.astratech.plant_cord"));
    public static final DeferredItem<AxeItem> HAFTED_STONE_AXE = ITEMS.register("hafted_stone_axe",
            () -> new AxeItem(Tiers.STONE, 6.0F, -3.2F, new Item.Properties().durability(96)));
    public static final DeferredHolder<RecipeSerializer<?>, PrimitiveCraftingRecipe.Serializer> CRAFTING =
            SERIALIZERS.register("primitive_shaped", PrimitiveCraftingRecipe.Serializer::new);

    private PrimitiveStartContent() { }

    public static void register(IEventBus bus) {
        PrimitiveStartConfig.register();
        PrimitiveStartNetwork.register();
        CampfireRecovery.register(bus);
        bus.addListener(PrimitiveStartConfig::onLoading);
        bus.addListener(PrimitiveStartConfig::onUnloading);
        bus.addListener(PrimitiveStartContent::creativeContents);
        // Exact inherited structural BOMs, not new real-world gram weights or refining identities.
        var stick = MaterialProfiles.require(new ItemStack(Items.STICK));
        var log = MaterialProfiles.require(new ItemStack(Items.OAK_LOG));
        MaterialProfiles.registerItem("astratech:fire_drill", stick.times(2));
        MaterialProfiles.registerItem("minecraft:campfire", log.times(3).plus(stick.times(3)));
        PrimitiveStoneMaterials.register();
        HearthMaterials.register();
        // Inherit actual assembly profiles. These machines have no refining identity.
        var ingot = MaterialProfiles.require(new ItemStack(Items.IRON_INGOT));
        var planks = MaterialProfiles.require(new ItemStack(Items.OAK_PLANKS));
        var cord = new org.astratech.material.MaterialComposition(java.util.Map.of(
                "carbon", 21_600_000L, "hydrogen", 3_000_000L, "oxygen", 24_000_000L));
        var rod = org.astratech.content.tinbronze.TinBronzeMaterials.bronze(
                org.astratech.content.tinbronze.TinBronzeMaterials.BRONZE_ROD_MICROGRAMS).elementalComposition();
        MaterialProfiles.registerItem("astratech:shaft_bellows", planks.times(4).plus(ingot).plus(rod).plus(cord.times(2)));
        MaterialProfiles.registerItem("astratech:helve_hammer", log.times(4).plus(ingot.times(2)).plus(rod.times(2)).plus(cord));
        BLOCKS.register(bus);
        ENTITIES.register(bus);
        ITEMS.register(bus);
        SERIALIZERS.register(bus);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveStartRecipes::onAboutToStart);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveStartRecipes::onStarting);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveStartRecipes::onStopped);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveStartRecipes::onReload);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveStartNetwork::onLogin);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveStartContent::onLogin);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, PrimitiveStartContent::onPlaced);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, PrimitiveGathering::onGather);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveGathering::onBreakSpeed);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveGathering::onBreak);
        MinecraftForge.EVENT_BUS.addListener(PrimitiveGathering::onLeftClick);
    }

    public static void onPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.world.entity.player.Player player)
                || player.level().isClientSide || !PrimitiveStartConfig.appliesTo(player)) return;
        var state = event.getLevel().getBlockState(event.getPos());
        if (!state.is(Blocks.CAMPFIRE) || !event.getPlacedBlock().is(Blocks.CAMPFIRE)
                || event.getBlockSnapshot().getReplacedBlock().is(Blocks.CAMPFIRE)) return;
        if (state.getValue(CampfireBlock.LIT)) {
            event.getLevel().setBlock(event.getPos(), state.setValue(CampfireBlock.LIT, false), 3);
        }
        CampfireRecovery.mark(event, player);
    }

    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        Player player = event.getEntity();
        if (player.level().isClientSide || !PrimitiveStartConfig.appliesTo(player)) return;
        var data = player.getPersistentData();
        String key = "astratech:primitive_start_tip_seen";
        if (data.getBoolean(key)) return;
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.astratech.primitive.start_hint",
                net.minecraft.network.chat.Component.keybind("key.astratech.open_technology_guide"),
                net.minecraft.network.chat.Component.translatable("gui.astratech.technology.inventory_button")), false);
        data.putBoolean(key, true);
    }

    private static void creativeContents(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath("astratech", "main"))) return;
        for (var item : new Item[]{KNAPPING_CORE.get(), STONE_CUTTING_EDGE.get(), STONE_FLAKES.get(),
                PLANT_FIBRE.get(), PLANT_CORD.get(), HAFTED_STONE_AXE.get(), FIRE_DRILL.get(),
                HEARTH_ITEM.get(), CLAY_RETORT.get(), CLAY_TUYERE.get(), STONE_HAMMER.get(), COPPER_HAMMER.get(), BRONZE_PICK.get(),
                BLOOMERY_ITEM.get(), FORGE_HAMMER.get(), SHAFT_BELLOWS_ITEM.get(), HELVE_HAMMER_ITEM.get()}) event.accept(item);
    }
}
