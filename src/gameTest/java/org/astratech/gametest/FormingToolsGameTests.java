package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.List;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.engineering.FormingTools;
import org.astratech.material.MassShapedRecipe;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class FormingToolsGameTests {
    private FormingToolsGameTests() {
    }

    @GameTest(template = "empty")
    public static void onlyTheExactCrankWithItsActualContentsProvidesABonus(GameTestHelper helper) {
        ItemStack crank = FormingTools.FORMING_CRANK.toStack();
        MaterialComposition expected = new MaterialComposition(Map.of(
                "copper", 1_008_000_000_000L, "iron", 1_746_000_000_000L));
        helper.assertTrue(MaterialProfiles.require(crank).equals(expected)
                        && expected.totalMicrograms() == 2_754_000_000_000L,
                "The reusable component must contain exactly 1008 kg copper and 1746 kg iron");
        helper.assertTrue(crank.getMaxStackSize() == 1 && !crank.isDamageableItem(),
                "A forming crank is a single reusable component without durability");
        helper.assertTrue(!MaterialStackData.has(crank, MaterialComponents.COMPOSITION),
                "The default profile must not add composition components to ordinary crank stacks");
        assertMultiplier(helper, crank, 2);
        MaterialStackData.set(crank, MaterialComponents.COMPOSITION, expected);
        TestStackData.setCustomName(crank, Component.literal("A named but materially identical crank"));
        assertMultiplier(helper, crank, 2);

        ItemStack impostor = new ItemStack(Items.IRON_PICKAXE);
        MaterialStackData.set(impostor, MaterialComponents.COMPOSITION, expected);
        assertMultiplier(helper, impostor, 1);
        assertMultiplier(helper, ItemStack.EMPTY, 1);
        assertMultiplier(helper, new ItemStack(Items.DIAMOND), 1);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void depletedEnrichedEmptyAndSubstitutedCranksCannotMultiplyStrokes(GameTestHelper helper) {
        long copper = 1_008_000_000_000L;
        long iron = 1_746_000_000_000L;
        List<MaterialComposition> invalid = List.of(
                MaterialComposition.ZERO,
                new MaterialComposition(Map.of("copper", copper)),
                new MaterialComposition(Map.of("iron", iron)),
                new MaterialComposition(Map.of("copper", copper - 1, "iron", iron)),
                new MaterialComposition(Map.of("copper", copper + 1, "iron", iron)),
                new MaterialComposition(Map.of("copper", copper, "iron", iron - 1)),
                new MaterialComposition(Map.of("copper", copper, "iron", iron + 1)),
                new MaterialComposition(Map.of("copper", copper - 1, "iron", iron + 1)),
                new MaterialComposition(Map.of("copper", copper, "gold", iron)),
                new MaterialComposition(Map.of("gold", copper + iron)),
                new MaterialComposition(Map.of("copper", copper, "iron", iron, "carbon", 1L)));
        for (MaterialComposition contents : invalid) {
            ItemStack altered = FormingTools.FORMING_CRANK.toStack();
            MaterialStackData.set(altered, MaterialComponents.COMPOSITION, contents);
            assertMultiplier(helper, altered, 1);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedCrankAssemblyConservesEveryPartAndProducesOneReusableTool(GameTestHelper helper) {
        MassShapedRecipe recipe = loadedRecipe(helper);
        MaterialRecipeAudit.auditRecipe(recipe, helper.getLevel().registryAccess());
        List<ItemStack> parts = assemblyParts();
        List<ItemStack> before = parts.stream().map(ItemStack::copy).toList();
        CraftingInput input = CraftingInput.of(3, 2, parts);
        helper.assertTrue(recipe.matches(input, helper.getLevel()),
                "The actual loaded PWR/IWI recipe must accept plate, two wires, rod and two iron ingots");
        MaterialComposition consumed = MaterialComposition.ZERO;
        for (ItemStack part : parts) {
            consumed = consumed.plus(MaterialProfiles.require(part));
        }
        helper.assertTrue(consumed.elements().equals(Map.of(
                        "copper", 1_008_000_000_000L, "iron", 1_746_000_000_000L)),
                "All six consumed parts must sum to the independent Cu/Fe assembly ledger");
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(FormingTools.FORMING_CRANK.get()) && result.getCount() == 1,
                "The loaded assembly must produce exactly one forming crank");
        helper.assertTrue(MaterialProfiles.require(result).times(result.getCount()).equals(consumed),
                "The full loaded recipe output must retain each elemental microgram");
        helper.assertTrue(recipe.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty),
                "Crank assembly has no discarded or duplicated material remainders");
        assertMultiplier(helper, result, 2);
        assertUnchanged(helper, parts, before);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedCrankAssemblyRejectsActualWireMassChangesWithoutConsumingParts(GameTestHelper helper) {
        MassShapedRecipe recipe = loadedRecipe(helper);
        for (MaterialComposition altered : List.of(MaterialComposition.ZERO,
                new MaterialComposition(Map.of("copper", 126_000_000_000L - 1)),
                new MaterialComposition(Map.of("copper", 126_000_000_000L + 1)),
                new MaterialComposition(Map.of("silicon", 126_000_000_000L)))) {
            List<ItemStack> parts = assemblyParts();
            MaterialStackData.set(parts.get(1), MaterialComponents.COMPOSITION, altered);
            List<ItemStack> before = parts.stream().map(ItemStack::copy).toList();
            CraftingInput input = CraftingInput.of(3, 2, parts);
            helper.assertTrue(!recipe.matches(input, helper.getLevel())
                            && recipe.assemble(input, helper.getLevel().registryAccess()).isEmpty(),
                    "Loaded crafting must reject empty, depleted, enriched and equal-total substituted wire contents");
            assertUnchanged(helper, parts, before);
        }
        helper.succeed();
    }

    private static MassShapedRecipe loadedRecipe(GameTestHelper helper) {
        var recipe = helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse("astratech:forming_crank"))
                .orElseThrow();
        helper.assertTrue(recipe instanceof MassShapedRecipe,
                "The real crank assembly must use the existing mass-checked shaped serializer");
        return (MassShapedRecipe) recipe;
    }

    private static List<ItemStack> assemblyParts() {
        return List.of(EngineeringItems.COPPER_PLATE.toStack(), EngineeringItems.COPPER_WIRE.toStack(),
                EngineeringItems.COPPER_ROD.toStack(), new ItemStack(Items.IRON_INGOT),
                EngineeringItems.COPPER_WIRE.toStack(), new ItemStack(Items.IRON_INGOT));
    }

    private static void assertMultiplier(GameTestHelper helper, ItemStack stack, int expected) {
        ItemStack before = stack.copy();
        helper.assertTrue(FormingTools.strokeMultiplier(stack) == expected,
                "Incorrect forming multiplier for actual item/components: " + stack);
        helper.assertTrue(ItemStack.matches(stack, before),
                "Multiplier lookup must not consume, damage or rewrite the player's tool");
    }

    private static void assertUnchanged(GameTestHelper helper, List<ItemStack> parts, List<ItemStack> before) {
        for (int slot = 0; slot < parts.size(); slot++) {
            helper.assertTrue(ItemStack.matches(parts.get(slot), before.get(slot)),
                    "Crafting matching and assembly must not mutate input slot " + slot);
        }
    }
}
