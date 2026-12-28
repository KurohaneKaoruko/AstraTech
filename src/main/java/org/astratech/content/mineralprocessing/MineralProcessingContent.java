package org.astratech.content.mineralprocessing;

import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Round-one mineral-processing registry. Specific feed and product identities are supplied by core/geology. */
public final class MineralProcessingContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, AstraTech.MOD_ID);
    private static final Map<ResourceLocation, MineralProcessingRecipe> RECIPES = new TreeMap<>();
    private static boolean registered;

    public static final DeferredBlock<CrusherFrameBlock> CRUSHER_FRAME = BLOCKS.register("crusher_frame",
            () -> new CrusherFrameBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(2.5F, 6.0F).sound(SoundType.STONE)));
    public static final DeferredBlock<CrusherJawBlock> CRUSHER_JAW = BLOCKS.register("crusher_jaw",
            () -> new CrusherJawBlock(BlockBehaviour.Properties.of().mapColor(MapColor.DEEPSLATE)
                    .strength(4.0F, 9.0F).sound(SoundType.DEEPSLATE).noOcclusion()));
    public static final DeferredBlock<CrusherPartBlock> SIZING_SCREEN = BLOCKS.register("sizing_screen",
            () -> part(MapColor.WOOD, SoundType.WOOD));
    public static final DeferredBlock<CrusherPartBlock> CRUSHER_DRIVE = BLOCKS.register("crusher_drive",
            () -> part(MapColor.WOOD, SoundType.WOOD));
    public static final DeferredBlock<CrusherPartBlock> FEED_HOPPER = BLOCKS.register("feed_hopper",
            () -> part(MapColor.WOOD, SoundType.WOOD));
    public static final DeferredBlock<CrusherPartBlock> FINE_CHUTE = BLOCKS.register("fine_chute",
            () -> part(MapColor.WOOD, SoundType.WOOD));
    public static final DeferredBlock<CrusherPartBlock> COARSE_CHUTE = BLOCKS.register("coarse_chute",
            () -> part(MapColor.WOOD, SoundType.WOOD));

    public static final DeferredBlock<JawCrusherBlock> HAND_JAW_CRUSHER = BLOCKS.register("hand_jaw_crusher",
            () -> new JawCrusherBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(3.5F, 6.0F).sound(SoundType.STONE).noOcclusion()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<JawCrusherBlockEntity>> HAND_JAW_CRUSHER_ENTITY =
            BLOCK_ENTITIES.register("hand_jaw_crusher", () -> BlockEntityType.Builder
                    .of(JawCrusherBlockEntity::new, HAND_JAW_CRUSHER.get()).build(null));

    private MineralProcessingContent() {
    }

    /** Call once after MaterialSystem and before registry events are posted. Parent wires this from the mod entrypoint. */
    public static synchronized void register(IEventBus bus) {
        if (registered) {
            return;
        }
        registerStructuralProfiles();
        BLOCKS.register(bus);
        ITEMS.registerSimpleBlockItem(CRUSHER_FRAME);
        ITEMS.registerSimpleBlockItem(CRUSHER_JAW);
        ITEMS.registerSimpleBlockItem(SIZING_SCREEN);
        ITEMS.registerSimpleBlockItem(CRUSHER_DRIVE);
        ITEMS.registerSimpleBlockItem(FEED_HOPPER);
        ITEMS.registerSimpleBlockItem(FINE_CHUTE);
        ITEMS.registerSimpleBlockItem(COARSE_CHUTE);
        ITEMS.registerSimpleBlockItem(HAND_JAW_CRUSHER);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        bus.addListener(MineralProcessingContent::registerCapabilities);
        bus.addListener(MineralProcessingContent::addCreativeContents);
        registered = true;
    }

    /**
     * Recipe-linking hook for later geology/chemistry integration. Callers must supply explicit core lots and
     * canonical product stacks; this registry intentionally defines no mineral yield or recovery grade.
     */
    public static synchronized void registerRecipe(MineralProcessingRecipe recipe) {
        if (recipe == null) {
            throw new IllegalArgumentException("A mineral-processing recipe cannot be null");
        }
        MineralProcessingRecipe previous = RECIPES.get(recipe.id());
        if (previous == recipe) {
            return;
        }
        if (previous != null) {
            throw new IllegalStateException("Duplicate mineral-processing recipe: " + recipe.id());
        }
        for (MineralProcessingRecipe registeredRecipe : RECIPES.values()) {
            if (registeredRecipe.matches(recipe.feedExample()) || recipe.matches(registeredRecipe.feedExample())) {
                throw new IllegalStateException("Ambiguous mineral-processing feed lot for recipes "
                        + registeredRecipe.id() + " and " + recipe.id());
            }
        }
        RECIPES.put(recipe.id(), recipe);
    }

    public static synchronized Optional<MineralProcessingRecipe> findRecipe(net.minecraft.world.item.ItemStack feed) {
        var imported = org.astratech.content.geology.ores.MineralImports.recipe(feed);
        if (imported.isPresent()) return imported;
        return RECIPES.values().stream().filter(recipe -> recipe.matches(feed)).findFirst();
    }

    public static synchronized Map<ResourceLocation, MineralProcessingRecipe> recipes() {
        return Map.copyOf(RECIPES);
    }

    private static CrusherPartBlock part(MapColor color, SoundType sound) {
        return new CrusherPartBlock(BlockBehaviour.Properties.of().mapColor(color).strength(2.0F, 4.0F)
                .sound(sound).noOcclusion());
    }

    private static void registerStructuralProfiles() {
        // Construction profiles have no MaterialIdentity and cannot enter refining. Frame/jaw estimates stay fixed.
        MaterialComposition stoneFrame = new MaterialComposition(Map.of(
                "silicon", 1_232_000_000_000L, "oxygen", 1_408_000_000_000L));
        MaterialComposition stoneJaw = new MaterialComposition(Map.of(
                "silicon", 616_000_000_000L, "oxygen", 704_000_000_000L));

        // Calibrated inputs mirror EngineeringItems and forming_crank without resolving deferred item holders.
        MaterialComposition ironIngot = new MaterialComposition(Map.of(
                "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS));
        MaterialComposition ironNugget = new MaterialComposition(Map.of(
                "iron", MaterialProfiles.IRON_NUGGET_MICROGRAMS));
        MaterialComposition copperPlate = new MaterialComposition(Map.of(
                "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 2));
        MaterialComposition copperRod = new MaterialComposition(Map.of(
                "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4));
        MaterialComposition copperWire = new MaterialComposition(Map.of(
                "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 8));
        MaterialComposition formingCrank = copperPlate.plus(copperRod).plus(copperWire.times(2))
                .plus(ironIngot.times(2));

        // New gameplay assembly BOMs, not measurements or composition inferred from names/textures.
        // Each mass_shaped assembly yields one part; see dev/docs/design/crusher-construction-bom.md.
        MaterialComposition screen = copperRod.times(2).plus(copperWire.times(4)).plus(ironNugget.times(2));
        MaterialComposition drive = formingCrank.plus(stoneJaw).plus(ironIngot.times(2));
        MaterialComposition feed = copperPlate.times(3).plus(stoneFrame).plus(ironNugget.times(2));
        MaterialComposition fineChute = copperPlate.times(2).plus(copperRod).plus(ironNugget);
        MaterialComposition coarseChute = copperPlate.times(3).plus(copperRod).plus(ironNugget.times(2));
        MaterialComposition controller = stoneFrame.plus(stoneJaw).plus(ironIngot.times(2)).plus(copperPlate);
        MaterialProfiles.registerItem("astratech:crusher_frame", stoneFrame);
        MaterialProfiles.registerItem("astratech:crusher_jaw", stoneJaw);
        MaterialProfiles.registerItem("astratech:sizing_screen", screen);
        MaterialProfiles.registerItem("astratech:crusher_drive", drive);
        MaterialProfiles.registerItem("astratech:feed_hopper", feed);
        MaterialProfiles.registerItem("astratech:fine_chute", fineChute);
        MaterialProfiles.registerItem("astratech:coarse_chute", coarseChute);
        MaterialProfiles.registerItem("astratech:hand_jaw_crusher", controller);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ITEM_HANDLER, HAND_JAW_CRUSHER_ENTITY,
                (entity, side) -> entity.automationInventory());
        org.astratech.platform.forge.capability.ForgeBlockEntityCapabilities.register(ForgeCapabilities.ENERGY, HAND_JAW_CRUSHER_ENTITY,
                (entity, side) -> entity.energyStorage());
    }

    private static void addCreativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().location().equals(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"))) {
            event.accept(HAND_JAW_CRUSHER.get());
            event.accept(CRUSHER_FRAME.get());
            event.accept(CRUSHER_JAW.get());
            event.accept(SIZING_SCREEN.get());
            event.accept(CRUSHER_DRIVE.get());
            event.accept(FEED_HOPPER.get());
            event.accept(FINE_CHUTE.get());
            event.accept(COARSE_CHUTE.get());
        }
    }
}
