package org.astratech.gametest;

import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WaterPowerNotesGameTests {
    private WaterPowerNotesGameTests() { }

    @GameTest(template = "empty")
    public static void waterGuideIsCraftableWithoutOverflowingTheExistingHundredPageBook(GameTestHelper helper) {
        var manager = helper.getLevel().getRecipeManager();
        ResourceLocation waterNotesId = ResourceLocation.fromNamespaceAndPath("astratech", "water_power_notes");
        ResourceLocation fieldNotesId = ResourceLocation.fromNamespaceAndPath("astratech", "field_notes");
        if (!org.astratech.content.documentation.GuideBooks.hasPatchouli()) {
            helper.assertTrue(manager.byKey(waterNotesId).isEmpty() && manager.byKey(fieldNotesId).isEmpty(),
                    "Patchouli-only handbook recipes must be absent when Patchouli is not installed");
            helper.succeed();
            return;
        }
        var paper = new ItemStack(Items.PAPER);
        var clay = new ItemStack(Items.CLAY_BALL);
        var input = CraftingInput.of(3, 1, List.of(paper, paper.copy(), clay));
        var found = manager.getRecipeFor(RecipeType.CRAFTING, input, helper.getLevel()).orElseThrow();
        helper.assertTrue(found.getId().equals(waterNotesId),
                "Two paper and one clay ball select the supplement through the real recipe manager");
        ItemStack book = found.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(org.astratech.content.documentation.GuideBooks.isCurrentReader(book) && book.getCount() == 1
                        && MaterialProfiles.require(book).equals(MaterialProfiles.require(paper).times(2).plus(MaterialProfiles.require(clay))),
                "The guide preserves all paper and clay rather than creating unaccounted book material");
        var contents = TestStackData.writtenBookPages(book);
        helper.assertTrue(contents.size() >= 9 && contents.size() <= 100,
                "Water instructions are available in an independently valid written book");
        var original = manager.byKey(fieldNotesId).orElseThrow()
                .getResultItem(helper.getLevel().registryAccess());
        helper.assertTrue(TestStackData.writtenBookPages(original).size() <= 100,
                "The existing field notes retain a valid page count");
        helper.succeed();
    }
}
