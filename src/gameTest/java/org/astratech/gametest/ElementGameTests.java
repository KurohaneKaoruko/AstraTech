package org.astratech.gametest;

import java.util.HashSet;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.TagKey;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.element.ElementForm;
import org.astratech.content.element.ElementItems;
import org.astratech.content.element.ElementOccurrence;
import org.astratech.content.element.ElementPhase;
import org.astratech.content.element.LegacyElementItem;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class ElementGameTests {
    private static final List<String> IUPAC_SYMBOLS = List.of(("""
            H He Li Be B C N O F Ne Na Mg Al Si P S Cl Ar K Ca Sc Ti V Cr Mn Fe Co Ni Cu Zn
            Ga Ge As Se Br Kr Rb Sr Y Zr Nb Mo Tc Ru Rh Pd Ag Cd In Sn Sb Te I Xe Cs Ba La
            Ce Pr Nd Pm Sm Eu Gd Tb Dy Ho Er Tm Yb Lu Hf Ta W Re Os Ir Pt Au Hg Tl Pb Bi Po
            At Rn Fr Ra Ac Th Pa U Np Pu Am Cm Bk Cf Es Fm Md No Lr Rf Db Sg Bh Hs Mt Ds
            Rg Cn Nh Fl Mc Lv Ts Og
            """).strip().split("\\s+"));

    private ElementGameTests() { }

    @GameTest(template = "empty")
    public static void catalogCoversEveryIupacIdentityOnce(GameTestHelper helper) {
        List<Element> elements = ElementCatalog.all();
        helper.assertTrue(elements.size() == 118, "Catalogue must cover all 118 recognised elements");
        Set<String> symbols = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < elements.size(); i++) {
            Element element = elements.get(i);
            helper.assertTrue(element.atomicNumber() == i + 1 && element.symbol().equals(IUPAC_SYMBOLS.get(i)),
                    "Incorrect IUPAC identity/order at Z=" + (i + 1));
            helper.assertTrue(symbols.add(element.symbol()) && ids.add(element.materialId()),
                    "Duplicate element identity at Z=" + (i + 1));
            helper.assertTrue(!element.chineseName().isBlank(), "Missing Chinese name: " + element.symbol());
        }
        helper.assertTrue(elements.get(12).materialId().equals("aluminium")
                        && elements.get(15).materialId().equals("sulfur")
                        && elements.get(54).materialId().equals("caesium"),
                "Element IDs use the reviewed IUPAC spellings");
        helper.assertTrue(elements.get(112).chineseName().equals("鿭")
                        && elements.get(114).chineseName().equals("镆")
                        && elements.get(116).chineseName().equals("鿬")
                        && elements.get(117).chineseName().equals("鿫"),
                "Official Chinese names must remain correct");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void neutralElectronShellTableMatchesEveryAtomicNumber(GameTestHelper helper) {
        for (Element element : ElementCatalog.all()) {
            List<Integer> shells = element.electronShells();
            helper.assertTrue(element.protonCount() == element.atomicNumber()
                            && element.neutralElectronCount() == element.atomicNumber()
                            && !shells.isEmpty() && shells.stream().allMatch(count -> count > 0)
                            && shells.stream().mapToInt(Integer::intValue).sum() == element.atomicNumber(),
                    "Neutral particle and shell counts must match Z=" + element.atomicNumber());
        }
        helper.assertTrue(ElementCatalog.byAtomicNumber(26).electronShells().equals(List.of(2, 8, 14, 2))
                        && ElementCatalog.byAtomicNumber(79).electronShells().equals(List.of(2, 8, 18, 32, 18, 1)),
                "Reviewed Fe and Au shell populations must remain exact");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void retiredIdsRecoverIntoCanonicalStandardMaterialUnits(GameTestHelper helper) {
        helper.assertTrue(ElementItems.legacyItems().size() == 115,
                "Only the 115 retired non-ingot IDs need compatibility handlers");
        for (Element element : ElementCatalog.all()) {
            ResourceLocation oldId = ResourceLocation.fromNamespaceAndPath("astratech", element.legacyItemId());
            Item resolved = BuiltInRegistries.ITEM.getOptional(oldId).orElse(null);
            if (element.form() == ElementForm.INGOT_UNIT) {
                Item vanilla = switch (element.atomicNumber()) {
                    case 26 -> Items.IRON_INGOT;
                    case 29 -> Items.COPPER_INGOT;
                    case 79 -> Items.GOLD_INGOT;
                    default -> throw new AssertionError("Unexpected vanilla ingot element");
                };
                helper.assertTrue(resolved == vanilla, "Legacy metal ID must resolve to the vanilla ingot: " + oldId);
                continue;
            }
            helper.assertTrue(resolved instanceof LegacyElementItem legacy && legacy.element().equals(element),
                    "Legacy saved element ID must resolve to its recovery handler: " + oldId);
            ItemStack retired = new ItemStack(resolved);
            helper.assertTrue(MaterialProfiles.find(retired).isEmpty() && !MaterialProfiles.isRefiningAllowed(retired)
                            && retired.getTags().noneMatch(tag -> tag.location().getNamespace().equals("c")),
                    "Recovery-only IDs cannot act as material inputs or shared-tag forms");
            List<ItemStack> recovered = ((LegacyElementItem) resolved).recoverOne();
            String elementId = element.materialId();
            long expectedMass = element.form() == ElementForm.GENERAL_SILICON
                    ? MaterialProfiles.SILICON_UNIT_MICROGRAMS : StandardMaterials.GRAM_MICROGRAMS;
            long actualMass = 0;
            for (ItemStack output : recovered) {
                helper.assertTrue(StandardMaterials.isStandardItem(output.getItem())
                                && StandardMaterials.requireIdentity(output).materialId().getPath().equals(elementId),
                        "Recovery output must be a standard unit with the original element identity");
                MaterialComposition composition = StandardMaterials.requireComposition(output);
                helper.assertTrue(composition.elements().equals(Map.of(elementId, composition.totalMicrograms())),
                        "Recovered units must not introduce another element");
                actualMass = Math.addExact(actualMass, composition.totalMicrograms());
            }
            helper.assertTrue(actualMass == expectedMass, "Recovery must preserve the legacy amount exactly: " + oldId);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vanillaMetalAndStandardSiliconMassesRemainCanonical(GameTestHelper helper) {
        assertMass(helper, Items.IRON_INGOT, "iron", 873_000_000_000L);
        assertMass(helper, Items.COPPER_INGOT, "copper", 1_008_000_000_000L);
        assertMass(helper, Items.GOLD_INGOT, "gold", 2_160_000_000_000L);
        assertStandard(helper, StandardMaterials.gram(MaterialDefinitions.pureElement("silicon")), "silicon", 1_000_000L);
        assertStandard(helper, StandardMaterials.kilogram(MaterialDefinitions.pureElement("silicon")), "silicon", 1_000_000_000L);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void scientificPhaseDataDoesNotInventUnmeasuredBulkStates(GameTestHelper helper) {
        Set<Integer> gases = Set.of(1, 2, 7, 8, 9, 10, 17, 18, 36, 54, 86);
        for (Element element : ElementCatalog.all()) {
            int number = element.atomicNumber();
            helper.assertTrue((element.phase() == ElementPhase.GAS) == gases.contains(number)
                            && (element.phase() == ElementPhase.LIQUID) == (number == 35 || number == 80),
                    "Incorrect reference phase at Z=" + number);
            if (number >= 100) helper.assertTrue(element.phase() == ElementPhase.UNKNOWN,
                    "Unmeasured superheavy bulk phase must remain unknown");
            if (number >= 95) helper.assertTrue(element.occurrence() == ElementOccurrence.SYNTHETIC,
                    "Artificial-element classification missing at Z=" + number);
        }
        helper.assertTrue(ElementCatalog.byAtomicNumber(85).phase() == ElementPhase.PREDICTED_SOLID
                        && ElementCatalog.byAtomicNumber(87).phase() == ElementPhase.PREDICTED_SOLID,
                "Astatine and francium retain predicted phase classifications");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vanillaTagsAndLoadedRecipesContainNoDuplicateElementForms(GameTestHelper helper) {
        TagKey<Item> aggregateIngots = TagKey.create(Registries.ITEM,
                ResourceLocation.fromNamespaceAndPath("c", "ingots"));
        for (Item ingot : List.of(Items.IRON_INGOT, Items.COPPER_INGOT, Items.GOLD_INGOT)) {
            helper.assertTrue(new ItemStack(ingot).is(aggregateIngots), "Canonical vanilla ingot must retain c:ingots");
        }
        ItemStack siliconGram = StandardMaterials.gram(MaterialDefinitions.pureElement("silicon"));
        ItemStack siliconKilogram = StandardMaterials.kilogram(MaterialDefinitions.pureElement("silicon"));
        TagKey<Item> siliconTag = TagKey.create(Registries.ITEM,
                ResourceLocation.fromNamespaceAndPath("c", "silicon"));
        helper.assertTrue(!siliconGram.is(siliconTag) && !siliconKilogram.is(siliconTag),
                "Silicon standard units do not imply a standalone silicon item bridge");
        for (String id : List.of("astratech:element_iron_sample_from_ingot",
                "astratech:element_copper_ingot_from_sample", "astratech:element_gold_sample_stonecutting")) {
            helper.assertTrue(helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse(id)).isEmpty(),
                    "Duplicate one-to-one element conversion must not load: " + id);
        }
        for (int number : List.of(26, 29, 79)) {
            Element element = ElementCatalog.byAtomicNumber(number);
            helper.assertTrue(element.canonicalProviderId().orElseThrow().equals(
                            "minecraft:" + element.materialId() + "_ingot"),
                    "Catalogue must point to the existing vanilla ingot");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void actualCreativeTabsAndSearchKeepElementFactsOutOfItemPages(GameTestHelper helper) {
        for (String retiredPage : List.of("elements", "element_reference", "element_materials")) {
            helper.assertTrue(!BuiltInRegistries.CREATIVE_MODE_TAB.containsKey(
                            ResourceLocation.fromNamespaceAndPath("astratech", retiredPage)),
                    "Element facts and standard units must not create fragmented categories");
        }
        CreativeModeTab main = BuiltInRegistries.CREATIVE_MODE_TAB.get(
                ResourceLocation.fromNamespaceAndPath("astratech", "main"));
        helper.assertTrue(main != null, "Existing main category must remain registered");
        main.buildContents(new CreativeModeTab.ItemDisplayParameters(helper.getLevel().enabledFeatures(), true,
                helper.getLevel().registryAccess()));
        for (Collection<ItemStack> entries : List.of(main.getDisplayItems(), main.getSearchTabDisplayItems())) {
            Set<String> grams = new HashSet<>();
            Set<String> kilograms = new HashSet<>();
            for (ItemStack stack : entries) {
                helper.assertTrue(!(stack.getItem() instanceof LegacyElementItem),
                        "Save-recovery items must not appear in creative inventory or search");
                if (!StandardMaterials.isStandardItem(stack.getItem())) continue;
                String element = StandardMaterials.requireIdentity(stack).materialId().getPath();
                (StandardMaterials.isGramItem(stack.getItem()) ? grams : kilograms).add(element);
            }
            helper.assertTrue(grams.size() == 97 && grams.equals(ElementCatalog.all().stream()
                            .filter(element -> element.phase().hasMeasuredBulkPhase()).map(Element::materialId).collect(java.util.stream.Collectors.toSet()))
                            && kilograms.equals(grams),
                    "Main category displays only standard units for the usable elements");
        }
        helper.succeed();
    }

    private static void assertMass(GameTestHelper helper, Item item, String element, long micrograms) {
        MaterialComposition composition = MaterialProfiles.require(new ItemStack(item));
        helper.assertTrue(composition.elements().equals(Map.of(element, micrograms))
                        && composition.totalMicrograms() == micrograms,
                "Vanilla material profile must retain calibrated mass: " + item);
    }

    private static void assertStandard(GameTestHelper helper, ItemStack stack, String element, long micrograms) {
        MaterialComposition composition = StandardMaterials.requireComposition(stack);
        helper.assertTrue(composition.elements().equals(Map.of(element, micrograms))
                        && composition.totalMicrograms() == micrograms,
                "Standard elemental unit must retain exact mass and identity");
    }
}
