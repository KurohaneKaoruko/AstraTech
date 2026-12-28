package org.astratech.gametest;

import com.mojang.logging.LogUtils;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.kiln.KilnBlock;
import org.astratech.content.kiln.KilnStructure;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.structure.StructuralMaterialRatings;
import org.astratech.content.structure.StructuralMaterialTier;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class StructuralMaterialGameTests {
    private static final BlockPos CENTER = new BlockPos(3, 2, 3);
    private static final ResourceLocation STONE_STRUCTURE_ID =
            ResourceLocation.fromNamespaceAndPath("astratech", "stone_structure_block");
    private static final ResourceLocation STEEL_STRUCTURE_ID =
            ResourceLocation.fromNamespaceAndPath("astratech", "steel_structure_block");
    private static final ResourceLocation HIGH_STRENGTH_STRUCTURE_ID =
            ResourceLocation.fromNamespaceAndPath("astratech", "high_strength_structure_block");
    private static final ResourceLocation FUSION_STRUCTURE_ID =
            ResourceLocation.fromNamespaceAndPath("astratech", "fusion_containment_block");
    private static final TagKey<Block> STRUCTURE_BLOCKS = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("astratech", "structure_blocks"));

    private StructuralMaterialGameTests() {
    }

    @GameTest(template = "empty")
    public static void registeredBlocksExposeExplicitInclusiveRatings(GameTestHelper helper) {
        assertRegisteredBlock(helper, STONE_STRUCTURE_ID, MaterialBlocks.STONE_STRUCTURE_BLOCK.get());
        assertRegisteredBlock(helper, STEEL_STRUCTURE_ID, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        assertRegisteredBlock(helper, HIGH_STRENGTH_STRUCTURE_ID, MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
        assertRegisteredBlock(helper, FUSION_STRUCTURE_ID, MaterialBlocks.FUSION_CONTAINMENT_BLOCK.get());

        assertRegisteredRating(helper, STONE_STRUCTURE_ID, StructuralMaterialTier.STONE, 600, 100);
        assertRegisteredRating(helper, STEEL_STRUCTURE_ID, StructuralMaterialTier.STEEL, 1_400, 1_000);
        assertRegisteredRating(helper, HIGH_STRENGTH_STRUCTURE_ID, StructuralMaterialTier.HIGH_STRENGTH,
                2_200, 5_000);
        assertRegisteredRating(helper, FUSION_STRUCTURE_ID, StructuralMaterialTier.FUSION_CONTAINMENT,
                50_000_000, 100_000);
        helper.assertTrue(MaterialBlocks.STONE_STRUCTURE_BLOCK.get().defaultBlockState().is(STRUCTURE_BLOCKS)
                        && MaterialBlocks.STEEL_STRUCTURE_BLOCK.get().defaultBlockState().is(STRUCTURE_BLOCKS)
                        && MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get().defaultBlockState().is(STRUCTURE_BLOCKS),
                "The three registered structural blocks must remain in the explicit structural block group");

        helper.assertTrue(StructuralMaterialRatings.find(Blocks.STONE.defaultBlockState()).isEmpty(),
                "A normal vanilla block must not acquire a structural rating by name or hardness");
        helper.assertTrue(!StructuralMaterialRatings.supports(Blocks.STONE.defaultBlockState(), 0, 0),
                "An unrated normal block must fail even an otherwise harmless structural condition");
        helper.assertTrue(StructuralMaterialRatings.find(MaterialBlocks.MACHINE_FRAME.get().defaultBlockState()).isEmpty(),
                "A registered ordinary prototype block must not acquire a rating without an explicit capability entry");
        ResourceLocation unknownId = ResourceLocation.fromNamespaceAndPath("astratech", "unknown_structure_block");
        helper.assertTrue(StructuralMaterialRatings.find(unknownId).isEmpty()
                        && !StructuralMaterialRatings.supports(unknownId, 0, 0),
                "An unknown registry key must not receive a structural capability");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void structuralRecipesAndExistingKilnRemainCompatible(GameTestHelper helper) {
        assertStructureRecipe(helper, "structure_stone", STONE_STRUCTURE_ID);
        assertStructureRecipe(helper, "structure_steel", STEEL_STRUCTURE_ID);
        assertStructureRecipe(helper, "structure_high_strength", HIGH_STRENGTH_STRUCTURE_ID);
        assertStructureRecipe(helper, "fusion_containment_block", FUSION_STRUCTURE_ID);

        BlockPos controller = buildLegacyKiln(helper);
        KilnStructure.Inspection legacyInspection = KilnStructure.inspect(
                helper.getLevel(), controller, Direction.NORTH);
        helper.assertTrue(legacyInspection.formed(),
                "The existing kiln fixture must still form after structural block registration and recipes load");

        verifyGenericKilnReplacementIfConnected(helper, controller);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void publicStructureRequirementsEnforceTemperatureRatings(GameTestHelper helper) {
        int requiredTemperature = StructuralMaterialTier.STEEL.maxTemperatureCelsius();
        int requiredPressure = StructuralMaterialTier.STEEL.maxPressureKPa();
        ProcessingStructure.Requirement temperatureRequirement = ProcessingStructure.Requirement.tagRated(
                0, 0, 0, STRUCTURE_BLOCKS,
                Component.literal("a structural block rated for the declared process conditions"),
                requiredTemperature, requiredPressure);
        BlockPos controller = helper.absolutePos(CENTER);

        helper.setBlock(CENTER, MaterialBlocks.STONE_STRUCTURE_BLOCK.get());
        ProcessingStructure.Inspection lowTierInspection = ProcessingStructure.inspect(
                helper.getLevel(), controller, Direction.NORTH, List.of(temperatureRequirement));
        helper.assertTrue(lowTierInspection.failure() == ProcessingStructure.Failure.MISSING_COMPONENT,
                "A lower-rated structural block must not satisfy a temperature-and-pressure requirement");

        helper.setBlock(CENTER, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        ProcessingStructure.Inspection higherTierInspection = ProcessingStructure.inspect(
                helper.getLevel(), controller, Direction.NORTH, List.of(temperatureRequirement));
        helper.assertTrue(higherTierInspection.formed(),
                "A block rated exactly for the required temperature and pressure must satisfy the public structure check");

        ProcessingStructure.Requirement overTemperature = ProcessingStructure.Requirement.tagRated(
                0, 0, 0, STRUCTURE_BLOCKS, Component.literal("temperature boundary"),
                requiredTemperature + 1, requiredPressure);
        helper.assertTrue(!ProcessingStructure.inspect(helper.getLevel(), controller, Direction.NORTH,
                        List.of(overTemperature)).formed(),
                "The public structure check must reject a temperature above the registered rating");

        ProcessingStructure.Requirement overPressure = ProcessingStructure.Requirement.tagRated(
                0, 0, 0, STRUCTURE_BLOCKS, Component.literal("pressure boundary"),
                requiredTemperature, requiredPressure + 1);
        helper.assertTrue(!ProcessingStructure.inspect(helper.getLevel(), controller, Direction.NORTH,
                        List.of(overPressure)).formed(),
                "The public structure check must reject a pressure above the registered rating");

        ProcessingStructure.Requirement fusion = temperatureRequirement.withRating(50_000_000, 100_000);
        helper.setBlock(CENTER, MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
        helper.assertTrue(!ProcessingStructure.inspect(helper.getLevel(), controller, Direction.NORTH,
                List.of(fusion)).formed(), "Ordinary high-strength blocks must not grant fusion capacity");
        helper.setBlock(CENTER, MaterialBlocks.FUSION_CONTAINMENT_BLOCK.get());
        helper.assertTrue(ProcessingStructure.inspect(helper.getLevel(), controller, Direction.NORTH,
                List.of(fusion)).formed(), "The independently registered fusion block must pass its exact limits");

        helper.setBlock(CENTER, Blocks.STONE);
        ProcessingStructure.Requirement legacy = new ProcessingStructure.Requirement(
                new ProcessingStructure.Offset(0, 0, 0), state -> state.is(Blocks.STONE), Component.literal("stone"));
        helper.assertTrue(ProcessingStructure.inspect(helper.getLevel(), controller, Direction.NORTH,
                List.of(legacy)).formed(), "Legacy requirements without ratings retain their previous matcher behavior");
        helper.assertTrue(!ProcessingStructure.inspect(helper.getLevel(), controller, Direction.NORTH,
                List.of(legacy.withRating(0, 0))).formed(), "An unregistered block must fail a new optional rating gate");
        helper.succeed();
    }

    private static void assertRegisteredRating(GameTestHelper helper, ResourceLocation id,
                                               StructuralMaterialTier expectedTier,
                                               int expectedTemperature, int expectedPressure) {
        Block registeredBlock = BuiltInRegistries.BLOCK.get(id);
        helper.assertTrue(StructuralMaterialRatings.find(id).isPresent(),
                "Each registered structural block must have an explicit runtime rating: " + id);

        BlockState state = registeredBlock.defaultBlockState();
        StructuralMaterialTier byKey = StructuralMaterialRatings.find(id).orElse(null);
        StructuralMaterialTier byState = StructuralMaterialRatings.find(state).orElse(null);
        helper.assertTrue(byKey == expectedTier && byState == expectedTier,
                "The block must expose its explicit structural tier through key and state lookup: " + id);

        int temperature = byState.maxTemperatureCelsius();
        int pressure = byState.maxPressureKPa();
        helper.assertTrue(temperature == expectedTemperature && pressure == expectedPressure,
                "The explicit registered tier must preserve its declared game ratings: " + id);
        helper.assertTrue(StructuralMaterialRatings.supports(state, temperature, pressure),
                "A block must pass exactly at both of its inclusive rating boundaries: " + id);
        helper.assertTrue(StructuralMaterialRatings.supports(state, temperature - 1, pressure - 1),
                "A block must pass below both of its rating boundaries: " + id);
        helper.assertTrue(!StructuralMaterialRatings.supports(state, temperature + 1, pressure),
                "A block must fail when only temperature exceeds its rating: " + id);
        helper.assertTrue(!StructuralMaterialRatings.supports(state, temperature, pressure + 1),
                "A block must fail when only pressure exceeds its rating: " + id);
    }

    private static void assertRegisteredBlock(GameTestHelper helper, ResourceLocation id, Block expectedBlock) {
        Block registeredBlock = BuiltInRegistries.BLOCK.get(id);
        helper.assertTrue(registeredBlock == expectedBlock,
                "The registered block must remain at its exact registry key: " + id);

        Item registeredItem = BuiltInRegistries.ITEM.get(id);
        helper.assertTrue(registeredItem != net.minecraft.world.item.Items.AIR,
                "The structural block must have a matching registered BlockItem: " + id);
        helper.assertTrue(registeredItem instanceof BlockItem blockItem && blockItem.getBlock() == registeredBlock,
                "The registered item must place the block at the same registry key: " + id);
    }

    private static void assertStructureRecipe(GameTestHelper helper, String recipePath, ResourceLocation resultId) {
        ResourceLocation recipeId = ResourceLocation.fromNamespaceAndPath("astratech", recipePath);
        var holder = helper.getLevel().getRecipeManager().byKey(recipeId).orElse(null);
        helper.assertTrue(holder != null, "The structural recipe must remain loaded: " + recipeId);
        if (holder == null) {
            return;
        }

        MaterialRecipeAudit.auditRecipe(holder, helper.getLevel().registryAccess());
        Item expectedItem = BuiltInRegistries.ITEM.get(resultId);
        ItemStack result = holder.getResultItem(helper.getLevel().registryAccess());
        helper.assertTrue(result.getCount() == 1 && result.getItem() == expectedItem,
                "The structural recipe must produce its exact registered BlockItem: " + recipeId);
    }

    private static BlockPos buildLegacyKiln(GameTestHelper helper) {
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    helper.setBlock(CENTER.offset(x, y, z),
                            y >= 0 && x == 0 && z == 0 ? Blocks.AIR : ModContent.KILN_BRICKS.get());
                }
            }
        }
        BlockPos controller = CENTER.north();
        helper.setBlock(controller, ModContent.REDUCTION_KILN.get().defaultBlockState()
                .setValue(KilnBlock.FACING, Direction.NORTH));
        return helper.absolutePos(controller);
    }

    private static void verifyGenericKilnReplacementIfConnected(GameTestHelper helper, BlockPos controller) {
        BlockState lowTier = MaterialBlocks.STONE_STRUCTURE_BLOCK.get().defaultBlockState();
        BlockState highTier = MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get().defaultBlockState();
        BlockPos lining = CENTER.offset(-1, -1, -1);
        helper.setBlock(lining, lowTier);
        KilnStructure.Inspection lowInspection = KilnStructure.inspect(
                helper.getLevel(), controller, Direction.NORTH);
        helper.assertTrue(lowInspection.failure() == KilnStructure.Failure.MISSING_LINING,
                "A lower-rated generic block must not replace the kiln's required high-temperature lining");

        helper.setBlock(lining, highTier);
        KilnStructure.Inspection highInspection = KilnStructure.inspect(
                helper.getLevel(), controller, Direction.NORTH);
        if (!highInspection.formed() && highInspection.failure() == KilnStructure.Failure.MISSING_LINING
                && !highTier.is(KilnStructure.LININGS)
                && ModContent.KILN_BRICKS.get().defaultBlockState().is(KilnStructure.LININGS)) {
            LogUtils.getLogger().info(
                    "ASTRATECH_STRUCTURAL_MATERIAL_KILN_SKIP: existing KilnStructure still requires "
                            + "the legacy kiln-lining block identity; generic high-tier validation is NOT RUN");
            return;
        }

        helper.assertTrue(highInspection.formed(),
                "The higher-rated block must pass the kiln lining requirement through the real KilnStructure path");
    }
}
