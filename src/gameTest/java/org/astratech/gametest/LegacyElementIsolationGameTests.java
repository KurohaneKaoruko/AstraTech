package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.element.ElementForm;
import org.astratech.content.element.LegacyElementItem;
import org.astratech.content.kiln.KilnRecipe;
import org.astratech.material.MassShapelessRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LegacyElementIsolationGameTests {
    private LegacyElementIsolationGameTests() {
    }

    @GameTest(template = "empty")
    public static void legacyIdsRemainProfileFreeRecoveryOnlyItems(GameTestHelper helper) {
        int expectedCount = 0;
        for (Element element : ElementCatalog.all()) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("astratech", element.legacyItemId());
            if (element.form() == ElementForm.INGOT_UNIT) {
                continue;
            }
            expectedCount++;
            var item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            helper.assertTrue(item != null && item.getClass() == LegacyElementItem.class,
                    "Retired ID must resolve to its exact recovery item: " + id);
            LegacyElementItem legacy = (LegacyElementItem) item;
            helper.assertTrue(legacy.element().equals(element),
                    "Recovery ID must preserve its original element identity: " + id);

            ItemStack stack = new ItemStack(item);
            helper.assertTrue(MaterialProfiles.find(stack).isEmpty()
                            && MaterialProfiles.lot(stack).isEmpty()
                            && MaterialProfiles.identity(stack).isEmpty()
                            && !MaterialProfiles.isRefiningAllowed(stack)
                            && MaterialProfiles.refiningLot(stack).isEmpty()
                            && MaterialProfiles.refiningLedger(stack).isEmpty()
                            && MaterialProfiles.purpose(stack) == MaterialProfiles.ProfilePurpose.UNKNOWN
                            && !MaterialProfiles.isUnprofiledPrototype(stack),
                    "Recovery items must have no material profile, refining identity, or inert-prototype classification: " + id);

            List<ItemStack> recovered = legacy.recoverOne();
            long recoveredMass = 0;
            for (ItemStack output : recovered) {
                MaterialComposition contents = StandardMaterials.requireComposition(output);
                helper.assertTrue(StandardMaterials.requireIdentity(output).materialId().getPath()
                                .equals(element.materialId())
                                && contents.elements().equals(java.util.Map.of(element.materialId(), contents.totalMicrograms())),
                        "Recovery must yield standard material units with only the original element: " + id);
                recoveredMass = Math.addExact(recoveredMass, contents.totalMicrograms());
            }
            long expectedMass = element.form() == ElementForm.GENERAL_SILICON
                    ? MaterialProfiles.SILICON_UNIT_MICROGRAMS : MaterialProfiles.REFERENCE_SAMPLE_MICROGRAMS;
            helper.assertTrue(recoveredMass == expectedMass,
                    "Recovery must preserve its exact calibrated mass: " + id);
        }
        helper.assertTrue(expectedCount == 115,
                "The retired non-vanilla element IDs must remain available only for save recovery");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedRecipesAndAuditRejectEveryLegacyMaterialEdge(GameTestHelper helper) {
        int audited = MaterialRecipeAudit.auditAll(helper.getLevel().getRecipeManager(),
                helper.getLevel().registryAccess());
        helper.assertTrue(audited > 0,
                "The complete loaded AstraTech recipe audit must pass with legacy recovery IDs isolated");

        LegacyElementItem legacy = ElementCatalog.all().stream()
                .filter(element -> element.form() != ElementForm.INGOT_UNIT)
                .map(element -> BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(
                        "astratech", element.legacyItemId())))
                .map(LegacyElementItem.class::cast)
                .findFirst().orElseThrow();
        ItemStack retired = new ItemStack(legacy);

        MassShapelessRecipe legacyInput = new MassShapelessRecipe(ResourceLocation.parse("astratech:test_legacy_input"), "", CraftingBookCategory.MISC,
                new ItemStack(Items.DIRT), NonNullList.of(Ingredient.EMPTY, Ingredient.of(retired)));
        helper.assertTrue(rejects(() -> MaterialRecipeAudit.auditRecipe(legacyInput,
                        helper.getLevel().registryAccess())),
                "A recovery ID must be rejected as a recipe input before material balance checks");

        MassShapelessRecipe legacyResult = new MassShapelessRecipe(ResourceLocation.parse("astratech:test_legacy_result"), "", CraftingBookCategory.MISC,
                retired, NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.DIRT)));
        helper.assertTrue(rejects(() -> MaterialRecipeAudit.auditRecipe(legacyResult,
                        helper.getLevel().registryAccess())),
                "A recovery ID must be rejected as a recipe result");

        KilnRecipe legacyByproduct = new KilnRecipe(Ingredient.of(Items.COBBLESTONE), 1,
                Ingredient.of(Items.CHARCOAL), 1, new ItemStack(Items.DIRT), retired,
                MaterialComposition.ZERO, 20);
        helper.assertTrue(rejects(() -> MaterialRecipeAudit.auditRecipe(legacyByproduct,
                        helper.getLevel().registryAccess())),
                "A recovery ID must be rejected as an industrial byproduct");

        MassShapelessRecipe unknownItem = new MassShapelessRecipe(ResourceLocation.parse("astratech:test_unknown_item"), "", CraftingBookCategory.MISC,
                new ItemStack(Items.DIRT), NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.DIAMOND)));
        helper.assertTrue(rejects(() -> MaterialRecipeAudit.auditRecipe(unknownItem,
                        helper.getLevel().registryAccess())),
                "Ordinary unknown material inputs must continue to fail closed");
        helper.succeed();
    }

    private static boolean rejects(Runnable action) {
        try {
            action.run();
            return false;
        } catch (RuntimeException expected) {
            return true;
        }
    }
}
