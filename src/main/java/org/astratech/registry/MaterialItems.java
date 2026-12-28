package org.astratech.registry;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import org.astratech.content.steel.SteelMaterials;

/** Item side of the first-round shared structure registry. */
public final class MaterialItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(AstraTech.MOD_ID);
    private static final ResourceKey<CreativeModeTab> MAIN_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "main"));

    /*
     * Explicit structural-only ledgers obtained from the matching recipes, never refining identities:
     * stone = four cobblestone; steel = eight forged plain-carbon steel frames; high-strength = eight kiln
     * bricks + iron ingot; fusion containment = four high-strength + four steel + copper ingot.
     */
    private static final MaterialComposition STONE_STRUCTURE_PROFILE = new MaterialComposition(Map.of(
            "silicon", 4_928_000_000_000L,
            "oxygen", 5_632_000_000_000L));
    private static final MaterialComposition STEEL_STRUCTURE_PROFILE = new MaterialComposition(Map.of(
            "iron", SteelMaterials.IRON_PER_INGOT * 8,
            "carbon", SteelMaterials.CARBON_PER_INGOT * 8));
    private static final MaterialComposition HIGH_STRENGTH_STRUCTURE_PROFILE = new MaterialComposition(Map.of(
            "aluminium", 1_728_000_000_000L,
            "silicon", 7_840_000_000_000L,
            "oxygen", 10_496_000_000_000L,
            "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS));
    private static final MaterialComposition FUSION_CONTAINMENT_PROFILE = HIGH_STRENGTH_STRUCTURE_PROFILE.times(4)
            .plus(STEEL_STRUCTURE_PROFILE.times(4))
            .plus(new MaterialComposition(Map.of("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS)));

    public static final DeferredItem<Item> MATERIAL_CANISTER = ITEMS.register("material_canister",
            () -> new MaterialCanisterItem(new Item.Properties().stacksTo(1)));

    static {
        ITEMS.registerSimpleBlockItem(MaterialBlocks.MACHINE_FRAME);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.REFRACTORY_BRICKS);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.REINFORCED_GLASS);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.MAINTENANCE_HATCH);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.SOLID_INPUT_HATCH);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.SOLID_OUTPUT_HATCH);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.FLUID_INPUT_HATCH);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.FLUID_OUTPUT_HATCH);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.FLUID_TANK);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.GAS_TANK);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.FLUID_PIPE);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.GAS_PIPE);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.CHEMICAL_MANIFOLD);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.CHEMICAL_VESSEL);
        statefulMachineItem(MaterialBlocks.CONDENSER);
        statefulMachineItem(MaterialBlocks.CHEMICAL_COLLECTOR);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.FILTER_HOUSING);
        statefulMachineItem(MaterialBlocks.PROCESS_SCALE);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.PORTIONING_UNIT);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.RESIDUE_SORTING_BENCH);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.WATER_PURIFICATION_CONTROLLER);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.MALACHITE_CALCINER_CONTROLLER);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.MATERIAL_PORTIONER);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.STONE_STRUCTURE_BLOCK);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.STEEL_STRUCTURE_BLOCK);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK);
        ITEMS.registerSimpleBlockItem(MaterialBlocks.FUSION_CONTAINMENT_BLOCK);
    }

    private static void statefulMachineItem(DeferredBlock<? extends Block> block) {
        ITEMS.register(block.getId().getPath(), () -> new BlockItem(block.get(), new Item.Properties()) {
            @Override
            public int getMaxStackSize(ItemStack stack) {
                return BlockItem.getBlockEntityData(stack) == null ? super.getMaxStackSize(stack) : 1;
            }
        });
    }

    private MaterialItems() {
    }

    /** Registration manifest entry for the parent mod constructor. */
    public static void register(IEventBus bus) {
        // The approved empty shell is one iron nugget by the standard-material design contract.
        // This is a fixed mass profile only; no MaterialIdentity allowlist entry is created.
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":material_canister",
                new MaterialComposition(Map.of("iron", MaterialProfiles.IRON_NUGGET_MICROGRAMS)));
        // Structural profiles intentionally use registerItem only. In particular, steel does not
        // receive a trusted MaterialIdentity or refining allowlist entry.
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":stone_structure_block",
                STONE_STRUCTURE_PROFILE);
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":steel_structure_block",
                STEEL_STRUCTURE_PROFILE);
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":high_strength_structure_block",
                HIGH_STRENGTH_STRUCTURE_PROFILE);
        // Fusion containment has its own profile-only item entry. It deliberately does not reuse
        // the ordinary block's structural rating or create a canonical fusion material identity.
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":fusion_containment_block",
                FUSION_CONTAINMENT_PROFILE);
        ITEMS.register(bus);
        bus.addListener(MaterialItems::buildCreativeTab);
    }

    private static void buildCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().equals(MAIN_TAB)) {
            return;
        }
        event.accept(MATERIAL_CANISTER.get());
        event.accept(MaterialBlocks.MACHINE_FRAME.get());
        event.accept(MaterialBlocks.REFRACTORY_BRICKS.get());
        event.accept(MaterialBlocks.REINFORCED_GLASS.get());
        event.accept(MaterialBlocks.MAINTENANCE_HATCH.get());
        event.accept(MaterialBlocks.SOLID_INPUT_HATCH.get());
        event.accept(MaterialBlocks.SOLID_OUTPUT_HATCH.get());
        event.accept(MaterialBlocks.FLUID_INPUT_HATCH.get());
        event.accept(MaterialBlocks.FLUID_OUTPUT_HATCH.get());
        event.accept(MaterialBlocks.FLUID_TANK.get());
        event.accept(MaterialBlocks.GAS_TANK.get());
        event.accept(MaterialBlocks.FLUID_PIPE.get());
        event.accept(MaterialBlocks.GAS_PIPE.get());
        event.accept(MaterialBlocks.CHEMICAL_MANIFOLD.get());
        event.accept(MaterialBlocks.CHEMICAL_VESSEL.get());
        event.accept(MaterialBlocks.CONDENSER.get());
        event.accept(MaterialBlocks.CHEMICAL_COLLECTOR.get());
        event.accept(MaterialBlocks.FILTER_HOUSING.get());
        event.accept(MaterialBlocks.PROCESS_SCALE.get());
        event.accept(MaterialBlocks.PORTIONING_UNIT.get());
        event.accept(MaterialBlocks.RESIDUE_SORTING_BENCH.get());
        event.accept(MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        event.accept(MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get());
        event.accept(MaterialBlocks.MATERIAL_PORTIONER.get());
        event.accept(MaterialBlocks.STONE_STRUCTURE_BLOCK.get());
        event.accept(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        event.accept(MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
        event.accept(MaterialBlocks.FUSION_CONTAINMENT_BLOCK.get());
    }
}
