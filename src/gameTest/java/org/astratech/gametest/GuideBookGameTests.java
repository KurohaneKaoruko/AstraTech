package org.astratech.gametest;

import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.documentation.GuideBooks;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class GuideBookGameTests {
    @GameTest(template = "empty")
    public static void everyHandbookUsesTheInstalledReaderAndKeepsItsActualConstructionMass(GameTestHelper helper) {
        List<String> names = List.of("field_notes", "mineral_notes", "industrial_notes", "steel_notes",
                "uranium_processing_notes", "water_power_notes", "wind_power_notes");
        if (!GuideBooks.hasPatchouli()) {
            for (String name : names) {
                helper.assertTrue(helper.getLevel().getRecipeManager()
                                .byKey(ResourceLocation.parse("astratech:" + name)).isEmpty(),
                        "Patchouli handbook recipe must be absent without Patchouli: " + name);
            }
            System.out.println("GUIDE_BOOK_RECIPES_PASS patchouli=false recipes=0 tree_fallback=true");
            helper.succeed();
            return;
        }
        for (String name : names) {
            var recipe = helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse("astratech:" + name))
                    .orElseThrow();
            List<ItemStack> inputs = recipe.getIngredients().stream().map(i -> i.getItems()[0].copyWithCount(1)).toList();
            int width = Math.min(3, inputs.size());
            var padded = new java.util.ArrayList<>(inputs);
            while (padded.size() % width != 0) padded.add(ItemStack.EMPTY);
            var input = CraftingInput.of(width, padded.size() / width, padded);
            var crafting = (net.minecraft.world.item.crafting.CraftingRecipe) recipe;
            helper.assertTrue(crafting.matches(input, helper.getLevel()), "Real handbook recipe must match: " + name);
            ItemStack result = crafting.assemble(input, helper.getLevel().registryAccess());
            MaterialComposition sum = MaterialComposition.ZERO;
            for (ItemStack stack : inputs) sum = sum.plus(MaterialProfiles.require(stack));
            helper.assertTrue(GuideBooks.isCurrentReader(result) && result.getCount() == 1
                    && MaterialProfiles.require(result).equals(sum), "Reader must preserve exact mass: " + name);
            helper.assertTrue(ItemStack.matches(result, recipe.getResultItem(helper.getLevel().registryAccess())),
                    "Recipe preview and actual craft must yield identical components: " + name);
            ItemStack reloaded = TestStackData.load(TestStackData.save(result));
            helper.assertTrue(ItemStack.matches(result, reloaded) && GuideBooks.isCurrentReader(reloaded),
                    "Reader, book identity and exact contents must survive serialization: " + name);
        }
        System.out.println("GUIDE_BOOK_RECIPES_PASS patchouli=" + GuideBooks.hasPatchouli() + " recipes=7 exact_mass=true");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unrelatedWrittenBooksAreNeverConverted(GameTestHelper helper) {
        ItemStack original = new ItemStack(Items.WRITTEN_BOOK);
        helper.assertTrue(GuideBooks.forReader(original) == original && !GuideBooks.isHandbook(original),
                "Books without this mod's authored tutorial components must remain untouched");
        helper.succeed();
    }
}
