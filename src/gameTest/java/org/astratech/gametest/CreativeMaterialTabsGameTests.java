package org.astratech.gametest;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.element.LegacyElementItem;
import org.astratech.material.MaterialKind;
import org.astratech.material.StandardMaterials;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CreativeMaterialTabsGameTests {
    private static final Set<String> USABLE_ELEMENTS = org.astratech.content.element.ElementCatalog.all().stream()
            .filter(element -> element.phase().hasMeasuredBulkPhase()).map(element -> element.materialId())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private CreativeMaterialTabsGameTests() { }

    @GameTest(template = "empty")
    public static void actualCreativeTabsUseCanonicalVanillaMetalsAndStandardSilicon(GameTestHelper helper) {
        Set<String> checked = new HashSet<>();
        for (var entry : BuiltInRegistries.CREATIVE_MODE_TAB.entrySet()) {
            if (!entry.getKey().location().getNamespace().equals("astratech")) continue;
            String path = entry.getKey().location().getPath();
            helper.assertTrue(!Set.of("elements", "element_reference", "element_materials", "compound_materials",
                            "mixture_materials").contains(path),
                    "Element and material data must not create fragmented tabs");
            CreativeModeTab tab = entry.getValue();
            ItemStack icon = tab.getIconItem();
            helper.assertTrue(!icon.isEmpty(), "Every actual tab icon must produce a valid item");
            tab.buildContents(new CreativeModeTab.ItemDisplayParameters(
                    helper.getLevel().enabledFeatures(), true, helper.getLevel().registryAccess()));
            helper.assertTrue(!tab.getDisplayItems().isEmpty(), "AstraTech tabs must build actual contents");
            Set<String> grams = new HashSet<>();
            Set<String> kilograms = new HashSet<>();
            for (ItemStack stack : tab.getDisplayItems()) {
                helper.assertTrue(!(stack.getItem() instanceof LegacyElementItem),
                        "Recovery-only legacy IDs must not appear in creative tabs");
                if (!StandardMaterials.isStandardItem(stack.getItem())) continue;
                assertUsableStandardElement(helper, stack);
                String element = StandardMaterials.requireIdentity(stack).materialId().getPath();
                (StandardMaterials.isGramItem(stack.getItem()) ? grams : kilograms).add(element);
            }
            if (path.equals("main")) {
                helper.assertTrue(grams.equals(USABLE_ELEMENTS) && kilograms.equals(USABLE_ELEMENTS),
                        "Existing main tab must contain usable gram/kilogram forms only");
            } else {
                helper.assertTrue(grams.isEmpty() && kilograms.isEmpty(),
                        "Other existing categories must not duplicate the standard material showcase");
            }
            checked.add(path);
        }
        helper.assertTrue(checked.contains("main"), "The existing main category must be exercised");
        helper.succeed();
    }

    private static void assertUsableStandardElement(GameTestHelper helper, ItemStack stack) {
        helper.assertTrue(StandardMaterials.lot(stack).isPresent() && StandardMaterials.composition(stack).isPresent(),
                "Every displayed standard item must retain an explicit material identity and ledger");
        long unitMass = StandardMaterials.isGramItem(stack.getItem())
                ? StandardMaterials.GRAM_MICROGRAMS : StandardMaterials.KILOGRAM_MICROGRAMS;
        helper.assertTrue(StandardMaterials.requireIdentity(stack).kind() == MaterialKind.ELEMENT
                        && USABLE_ELEMENTS.contains(StandardMaterials.requireIdentity(stack).materialId().getPath())
                        && StandardMaterials.requireComposition(stack).totalMicrograms()
                                == Math.multiplyExact(unitMass, stack.getCount()),
                "Displayed units must be exact g/kg forms of measured elements");
    }
}
