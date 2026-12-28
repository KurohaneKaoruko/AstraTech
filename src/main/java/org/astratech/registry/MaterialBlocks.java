package org.astratech.registry;

import org.astratech.content.electrochemistry.ChemicalConnectionBlock;

import java.util.Set;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.platform.forge.registry.DeferredBlock;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.AstraTech;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlock;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.standardization.PortioningHeadBlock;
import org.astratech.content.standardization.ProcessScaleBlock;
import org.astratech.content.structure.StructuralMaterialRatings;
import org.astratech.content.structure.StructuralMaterialTier;
import org.astratech.material.MaterialProfiles;

/**
 * First-round shared structure and process-interface blocks.
 *
 * <p>Machine modules own their inventories, capabilities and structure checks. The
 * existing future structures below remain explicitly classified as unprofiled prototypes until
 * their BOMs are approved; the three generic structural blocks have explicit profiles on the item
 * side and are not treated as refining identities. Structural ratings are registered separately
 * against exact block registry keys once the blocks have been declared.</p>
 */
public final class MaterialBlocks {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(AstraTech.MOD_ID);

    // Shared structural materials.
    public static final DeferredBlock<Block> MACHINE_FRAME = BLOCKS.registerSimpleBlock("machine_frame",
            metalStructure(MapColor.COLOR_GRAY, 3.0F));
    public static final DeferredBlock<Block> REFRACTORY_BRICKS = BLOCKS.registerSimpleBlock("refractory_bricks",
            stoneStructure(MapColor.TERRACOTTA_ORANGE, 3.0F));
    public static final DeferredBlock<Block> REINFORCED_GLASS = BLOCKS.registerSimpleBlock("reinforced_glass",
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(2.0F, 6.0F)
                    .sound(SoundType.GLASS).noOcclusion());
    public static final DeferredBlock<Block> MAINTENANCE_HATCH = BLOCKS.registerSimpleBlock("maintenance_hatch",
            metalStructure(MapColor.COLOR_GRAY, 2.5F));

    // Generic structural materials. Their material profiles are registered with the matching
    // block items in MaterialItems; no material identity is created by these block declarations.
    public static final DeferredBlock<Block> STONE_STRUCTURE_BLOCK = BLOCKS.registerSimpleBlock(
            "stone_structure_block", stoneStructure(MapColor.STONE, 3.0F));
    public static final DeferredBlock<Block> STEEL_STRUCTURE_BLOCK = BLOCKS.registerSimpleBlock(
            "steel_structure_block", metalStructure(MapColor.COLOR_GRAY, 4.0F));
    public static final DeferredBlock<Block> HIGH_STRENGTH_STRUCTURE_BLOCK = BLOCKS.registerSimpleBlock(
            "high_strength_structure_block", stoneStructure(MapColor.TERRACOTTA_ORANGE, 5.0F));
    public static final DeferredBlock<Block> FUSION_CONTAINMENT_BLOCK = BLOCKS.registerSimpleBlock(
            "fusion_containment_block", metalStructure(MapColor.COLOR_BLACK, 6.0F));

    // Solid and fluid/gas interfaces shared by future multiblocks.
    public static final DeferredBlock<Block> SOLID_INPUT_HATCH = BLOCKS.registerSimpleBlock("solid_input_hatch",
            metalStructure(MapColor.COLOR_GRAY, 2.5F));
    public static final DeferredBlock<Block> SOLID_OUTPUT_HATCH = BLOCKS.registerSimpleBlock("solid_output_hatch",
            metalStructure(MapColor.COLOR_GRAY, 2.5F));
    public static final DeferredBlock<Block> FLUID_INPUT_HATCH = BLOCKS.registerSimpleBlock("fluid_input_hatch",
            metalStructure(MapColor.COLOR_LIGHT_BLUE, 2.5F));
    public static final DeferredBlock<Block> FLUID_OUTPUT_HATCH = BLOCKS.registerSimpleBlock("fluid_output_hatch",
            metalStructure(MapColor.COLOR_LIGHT_BLUE, 2.5F));
    public static final DeferredBlock<Block> FLUID_TANK = BLOCKS.register("fluid_tank",
            () -> new org.astratech.content.waterpurification.WaterBatchTankBlock(
                    metalStructure(MapColor.COLOR_LIGHT_BLUE, 2.5F)
                            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<Block> GAS_TANK = BLOCKS.registerSimpleBlock("gas_tank",
            metalStructure(MapColor.COLOR_GRAY, 2.5F));
    public static final DeferredBlock<Block> FLUID_PIPE = BLOCKS.registerSimpleBlock("fluid_pipe",
            pipeStructure(MapColor.COLOR_LIGHT_BLUE));
    public static final DeferredBlock<Block> GAS_PIPE = BLOCKS.registerSimpleBlock("gas_pipe",
            pipeStructure(MapColor.COLOR_GRAY));

    // Chemical and metrology stations and their structure parts.
    public static final DeferredBlock<Block> CHEMICAL_MANIFOLD = BLOCKS.register("chemical_manifold",
            () -> new ChemicalConnectionBlock(pipeStructure(MapColor.COLOR_GRAY), false));
    public static final DeferredBlock<Block> CHEMICAL_VESSEL = BLOCKS.register("chemical_vessel",
            () -> new org.astratech.content.chemistry.LimeVesselBlock(
                    metalStructure(MapColor.COLOR_GRAY, 3.0F)
                            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<Block> CONDENSER = BLOCKS.register("condenser",
            () -> new ElectrochemistryMachineBlock(Stage.CONCENTRATE_BRINE, metalStructure(MapColor.COLOR_LIGHT_BLUE, 2.5F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<Block> CHEMICAL_COLLECTOR = BLOCKS.register("chemical_collector",
            () -> new ElectrochemistryMachineBlock(Stage.PRECIPITATE_CALCITE, metalStructure(MapColor.COLOR_GRAY, 2.5F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<Block> FILTER_HOUSING = BLOCKS.register("filter_housing",
            () -> new ChemicalConnectionBlock(metalStructure(MapColor.COLOR_GRAY, 2.5F), true));
    public static final DeferredBlock<Block> PROCESS_SCALE = BLOCKS.register("process_scale",
            () -> new ProcessScaleBlock(metalStructure(MapColor.COLOR_GRAY, 2.0F).noOcclusion()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<Block> PORTIONING_UNIT = BLOCKS.register("portioning_unit",
            () -> new PortioningHeadBlock(metalStructure(MapColor.COLOR_GRAY, 3.0F).noOcclusion()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<Block> RESIDUE_SORTING_BENCH = BLOCKS.register("residue_sorting_bench",
            () -> new org.astratech.content.geology.ores.MineralPlantBlock(metalStructure(MapColor.COLOR_GRAY, 3.0F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));

    // Controllers reserved for the agreed first-round future multiblock contracts.
    // Existing controllers (reduction_kiln, hand_jaw_crusher, calcite_lime_kiln,
    // standardization_machine, impurity_separator and manual_forming_press) remain owned by
    // their current content modules and are intentionally not re-registered here.
    public static final DeferredBlock<Block> WATER_PURIFICATION_CONTROLLER = BLOCKS.register(
            "water_purification_controller", () -> new org.astratech.content.waterpurification.WaterPurificationBlock(
                    metalStructure(MapColor.COLOR_LIGHT_BLUE, 3.5F)
                            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<Block> MALACHITE_CALCINER_CONTROLLER = BLOCKS.register(
            "malachite_calciner_controller", () -> new org.astratech.content.geology.ores.MineralPlantBlock(
                    stoneStructure(MapColor.TERRACOTTA_ORANGE, 3.5F)
                            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<Block> MATERIAL_PORTIONER = BLOCKS.registerSimpleBlock(
            "material_portioner", metalStructure(MapColor.COLOR_GRAY, 3.5F));

    static {
        Set.of("machine_frame", "refractory_bricks", "reinforced_glass", "maintenance_hatch",
                "solid_input_hatch", "solid_output_hatch", "fluid_input_hatch", "fluid_output_hatch",
                "gas_tank", "fluid_pipe", "gas_pipe", "material_portioner")
                .forEach(path -> MaterialProfiles.registerUnprofiledPrototype(AstraTech.MOD_ID + ":" + path));

        // Ratings are exact capability registrations; no block name, tag, or similar tier is inferred.
        StructuralMaterialRatings.register(AstraTech.MOD_ID + ":stone_structure_block",
                StructuralMaterialTier.STONE);
        StructuralMaterialRatings.register(AstraTech.MOD_ID + ":steel_structure_block",
                StructuralMaterialTier.STEEL);
        StructuralMaterialRatings.register(AstraTech.MOD_ID + ":high_strength_structure_block",
                StructuralMaterialTier.HIGH_STRENGTH);
        StructuralMaterialRatings.register(AstraTech.MOD_ID + ":fusion_containment_block",
                StructuralMaterialTier.FUSION_CONTAINMENT);
    }

    private MaterialBlocks() {
    }

    /** Registration manifest entry for the parent mod constructor. */
    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    private static BlockBehaviour.Properties metalStructure(MapColor color, float strength) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(strength, 6.0F).sound(SoundType.COPPER);
    }

    private static BlockBehaviour.Properties stoneStructure(MapColor color, float strength) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(strength, 6.0F).sound(SoundType.STONE);
    }

    private static BlockBehaviour.Properties pipeStructure(MapColor color) {
        return metalStructure(color, 2.0F).noOcclusion();
    }
}
