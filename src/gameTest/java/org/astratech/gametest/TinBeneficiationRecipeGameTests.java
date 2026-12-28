package org.astratech.gametest;

import java.util.Optional;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;

/** Runtime contract for the cassiterite ore to canonical crushed-batch hand-off. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class TinBeneficiationRecipeGameTests {
    private TinBeneficiationRecipeGameTests() {
    }

    @GameTest(template = "empty")
    public static void cassiteriteOreHasOneExactCrushingRoute(GameTestHelper helper) {
        TinBeneficiationMaterials.registerProfiles();
        ItemStack ore = new ItemStack(TinBeneficiationContent.CASSITERITE_ORE_ITEM.get());
        Optional<MineralProcessingRecipe> found = MineralProcessingContent.findRecipe(ore);
        helper.assertTrue(found.isPresent(),
                "The registered hand jaw crusher must expose a cassiterite ore crushing route");
        MineralProcessingRecipe recipe = found.orElseThrow();
        helper.assertTrue(recipe.id().equals(TinBeneficiationMaterials.id("cassiterite_ore_jaw_crushing"))
                        && recipe.products().size() == 1
                        && ItemStack.matches(recipe.products().get(0), TinBeneficiationMaterials.crushedPacket()),
                "Crushing must emit exactly one canonical crushed mixture packet");
        MaterialProcessAudit.requireConserved(recipe.definition().input(),
                recipe.definition().outputs(), recipe.definition().rule());
        helper.assertTrue(recipe.definition().outputs().get(0).equals(TinBeneficiationMaterials.crushedLedger())
                        && recipe.definition().durationTicks() == 48,
                "The crushing contract must preserve the complete ore ledger and use the crusher work budget");
        helper.succeed();
    }
}
