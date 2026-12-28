package org.astratech.gametest;


import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.kiln.KilnRecipe;
import org.astratech.material.MassShapelessRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MaterialRecipeAuditRegressionGameTests {
    private static final String[] ROUND_ONE_RECIPES = {
            "round1_crusher_frame_from_cobblestone",
            "round1_crusher_jaws_from_frame",
            "round1_crusher_frame_from_jaws",
            "round1_calcite_lime_kiln_from_cobblestone",
            "round1_lime_kiln_gas_hood_from_cobblestone",
            "round1_standardization_machine_from_kiln_brick",
            "round1_impurity_separator_from_kiln_brick"
    };

    private MaterialRecipeAuditRegressionGameTests() {
    }

    @GameTest(template = "empty")
    public static void unprofiledPrototypesAreExplicitAndRecipeFree(GameTestHelper helper) {
        var manager = helper.getLevel().getRecipeManager();
        Set<ResourceLocation> prototypes = MaterialProfiles.unprofiledPrototypes();
        Set<ResourceLocation> expectedPrototypes = Set.of(
                ResourceLocation.parse("astratech:machine_frame"),
                ResourceLocation.parse("astratech:refractory_bricks"),
                ResourceLocation.parse("astratech:reinforced_glass"),
                ResourceLocation.parse("astratech:maintenance_hatch"),
                ResourceLocation.parse("astratech:solid_input_hatch"),
                ResourceLocation.parse("astratech:solid_output_hatch"),
                ResourceLocation.parse("astratech:fluid_input_hatch"),
                ResourceLocation.parse("astratech:fluid_output_hatch"),
                ResourceLocation.parse("astratech:gas_tank"),
                ResourceLocation.parse("astratech:fluid_pipe"),
                ResourceLocation.parse("astratech:gas_pipe"),
                ResourceLocation.parse("astratech:material_portioner"));
        helper.assertTrue(prototypes.equals(expectedPrototypes),
                "Only the explicitly named unfinished structures may be profile-free prototypes");
        for (String path : java.util.List.of("residue_sorting_bench", "malachite_calciner_controller")) {
            var id = ResourceLocation.parse("astratech:" + path);
            var stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
            var recipe = manager.byKey(id).orElseThrow();
            helper.assertTrue(recipe.getResultItem(helper.getLevel().registryAccess()).is(stack.getItem())
                    && MaterialProfiles.find(stack).isPresent() && !MaterialProfiles.isRefiningAllowed(stack),
                    "Operational ore plants have an audited structural recipe: " + path);
        }

        for (ResourceLocation id : prototypes) {
            Item item = BuiltInRegistries.ITEM.get(id);
            ItemStack prototype = new ItemStack(item);
            helper.assertTrue(MaterialProfiles.purpose(prototype) == MaterialProfiles.ProfilePurpose.UNPROFILED_PROTOTYPE,
                    "Prototype must have an explicit unprofiled classification: " + id);
            helper.assertTrue(MaterialProfiles.find(prototype).isEmpty() && !MaterialProfiles.isRefiningAllowed(prototype),
                    "Prototype must not receive a guessed composition or refining identity: " + id);
            helper.assertTrue(rejects(() -> MaterialProfiles.registerItem(id.toString(),
                            new MaterialComposition(Map.of("iron", 1L)))),
                    "An unprofiled prototype must not acquire a late material profile: " + id);
            for (var holder : manager.getRecipes().stream()
                    .filter(recipe -> recipe.getId().getNamespace().equals("astratech")).toList()) {
                helper.assertTrue(holder.getIngredients().stream().noneMatch(ingredient -> ingredient.test(prototype)),
                        "A loaded recipe must not consume prototype " + id + ": " + holder.getId());
                ItemStack result = holder.getResultItem(helper.getLevel().registryAccess());
                helper.assertTrue(result.isEmpty() || !result.is(item),
                        "A loaded recipe must not produce prototype " + id + ": " + holder.getId());
                if (holder instanceof KilnRecipe kiln) {
                    helper.assertTrue(kiln.byproduct().isEmpty() || !kiln.byproduct().is(item),
                            "A loaded kiln recipe must not produce prototype " + id + ": " + holder.getId());
                }
            }
        }

        helper.assertTrue(MaterialRecipeAudit.auditAll(manager, helper.getLevel().registryAccess()) > 0,
                "The complete recipe audit must accept the explicit profile-free prototype set");
        MassShapelessRecipe illicitPrototypeRecipe = new MassShapelessRecipe(ResourceLocation.parse("astratech:test_illicit_prototype"), "", CraftingBookCategory.MISC,
                new ItemStack(Items.SAND), NonNullList.of(Ingredient.EMPTY, Ingredient.of(prototypes.stream()
                        .map(BuiltInRegistries.ITEM::get).findFirst().orElseThrow())));
        helper.assertTrue(rejectedForPrototype(() -> MaterialRecipeAudit.auditRecipe(
                        illicitPrototypeRecipe, helper.getLevel().registryAccess())),
                "The audit must explicitly reject a prototype recipe edge");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void formalMaterialsAndLoadedCrankRemainFailClosed(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        helper.assertTrue(MaterialProfiles.find(new ItemStack(Items.IRON_INGOT)).isPresent(),
                "Approved vanilla iron remains a profiled material");
        ItemStack canister = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("astratech:material_canister")));
        helper.assertTrue(MaterialProfiles.find(canister).orElseThrow().elements().equals(Map.of("iron", 97_000_000_000L))
                        && !MaterialProfiles.isDynamicMaterialContainer(canister),
                "The fixed-tare canister must remain an ordinarily audited item, not a dynamic container");
        MassShapelessRecipe unbalancedIronRecipe = new MassShapelessRecipe(ResourceLocation.parse("astratech:test_unbalanced_iron"), "", CraftingBookCategory.MISC,
                new ItemStack(Items.SAND), NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.IRON_INGOT)));
        helper.assertTrue(rejects(() -> MaterialRecipeAudit.auditRecipe(unbalancedIronRecipe, registries)),
                "Formal profiled materials must still fail an unbalanced recipe audit");

        var crankHolder = helper.getLevel().getRecipeManager()
                .byKey(ResourceLocation.parse("astratech:forming_crank")).orElseThrow();
        helper.assertTrue(crankHolder instanceof net.minecraft.world.item.crafting.CraftingRecipe,
                "The loaded crank remains a crafting recipe");
        MaterialRecipeAudit.auditRecipe(crankHolder, registries);
        Map<ResourceLocation, Integer> crankInputs = new TreeMap<>();
        for (Ingredient ingredient : crankHolder.getIngredients()) {
            if (!ingredient.isEmpty()) {
                ItemStack[] alternatives = ingredient.getItems();
                helper.assertTrue(alternatives.length == 1,
                        "Crank inputs must use exact reviewed IDs rather than extensible third-party tags");
                crankInputs.merge(BuiltInRegistries.ITEM.getKey(alternatives[0].getItem()), 1, Integer::sum);
            }
        }
        helper.assertTrue(crankInputs.equals(Map.of(
                        ResourceLocation.parse("astratech:copper_plate"), 1,
                        ResourceLocation.parse("astratech:copper_wire"), 2,
                        ResourceLocation.parse("astratech:copper_rod"), 1,
                        ResourceLocation.parse("minecraft:iron_ingot"), 2)),
                "The crank must consume the approved plate, rod, two wires and two vanilla iron ingots");
        helper.assertTrue(MaterialProfiles.require(EngineeringItems.COPPER_PLATE.toStack()).totalMicrograms()
                        == 504_000_000_000L
                        && MaterialProfiles.require(EngineeringItems.COPPER_ROD.toStack()).totalMicrograms()
                        == 252_000_000_000L
                        && MaterialProfiles.require(EngineeringItems.COPPER_WIRE.toStack()).totalMicrograms()
                        == 126_000_000_000L,
                "Approved copper plate/rod/wire masses must remain 504/252/126 kg");
        helper.assertTrue(MaterialProfiles.require(new ItemStack(BuiltInRegistries.ITEM.get(
                        ResourceLocation.parse("astratech:forming_crank")))).totalMicrograms()
                        == 2_754_000_000_000L,
                "The existing forming crank mass must remain 2754 kg");

        if (ModList.get().isLoaded("create")) {
            Ingredient sharedCopperPlates = Ingredient.of(TagKey.create(Registries.ITEM,
                    ResourceLocation.parse("c:plates/copper")));
            boolean createSheetIsInSharedTag = Arrays.stream(sharedCopperPlates.getItems())
                    .anyMatch(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem())
                            .equals(ResourceLocation.parse("create:copper_sheet")));
            helper.assertTrue(createSheetIsInSharedTag,
                    "The loaded Create copper sheet must remain visible at the shared-tag boundary");
            helper.assertTrue(rejects(() -> MaterialRecipeAudit.ingredientMass(sharedCopperPlates)),
                    "An unadapted third-party copper sheet must not receive an inferred mass");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void roundOneMachineRecipesConserveAndCopperReductionRemainsPlayable(GameTestHelper helper) {
        var manager = helper.getLevel().getRecipeManager();
        var registries = helper.getLevel().registryAccess();
        for (String name : ROUND_ONE_RECIPES) {
            var recipe = manager.byKey(ResourceLocation.parse("astratech:" + name)).orElseThrow();
            MaterialRecipeAudit.auditRecipe(recipe, registries);
        }

        MaterialComposition cobblestone = MaterialProfiles.require(new ItemStack(Items.COBBLESTONE));
        MaterialComposition frame = MaterialProfiles.require(new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.parse("astratech:crusher_frame"))));
        MaterialComposition jaw = MaterialProfiles.require(new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.parse("astratech:crusher_jaw"))));
        helper.assertTrue(frame.equals(cobblestone) && jaw.times(2).equals(frame),
                "Crusher frame and jaw profiles must use the same calibrated scale as cobblestone");
        helper.assertTrue(frame.elements().equals(Map.of("silicon", 1_232_000_000_000L,
                        "oxygen", 1_408_000_000_000L)),
                "The one-block crusher frame ledger must equal calibrated cobblestone exactly");

        var copperHolder = manager.byKey(ResourceLocation.parse("astratech:copper_reduction")).orElseThrow(
                () -> new AssertionError("The approved first copper-reduction recipe must remain loaded"));
        helper.assertTrue(copperHolder instanceof KilnRecipe,
                "The first copper-reduction route must retain its kiln recipe type");
        KilnRecipe copperReduction = (KilnRecipe) copperHolder;
        copperReduction.audit(registries);
        helper.assertTrue(copperReduction.acceptsMaterials(new ItemStack(Items.RAW_COPPER, 4),
                        new ItemStack(Items.CHARCOAL)),
                "Approved raw copper and charcoal must pass the first playable reduction batch");
        helper.succeed();
    }

    private static boolean rejects(Runnable operation) {
        try {
            operation.run();
            return false;
        } catch (RuntimeException expected) {
            return true;
        }
    }

    private static boolean rejectedForPrototype(Runnable operation) {
        try {
            operation.run();
            return false;
        } catch (RuntimeException exception) {
            return exception.getMessage() != null
                    && exception.getMessage().contains("Unprofiled prototype cannot be used by a recipe");
        }
    }
}
