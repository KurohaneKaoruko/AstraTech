package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.element.LegacyElementItem;
import org.astratech.material.MassCampfireCookingRecipe;
import org.astratech.material.MassShapedRecipe;
import org.astratech.material.MassShapelessRecipe;
import org.astratech.material.MassStonecutterRecipe;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialPhysicalProperties;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.material.MaterialTooltips;
import org.astratech.material.StandardMaterials;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MassGameTests {
    private MassGameTests() {
    }

    @GameTest(template = "empty")
    public static void canonicalMetalAndStandardSiliconMassesRemainExact(GameTestHelper helper) {
        assertMass(helper, new ItemStack(Items.IRON_INGOT), Map.of("iron", 17_716_500_000L));
        assertMass(helper, new ItemStack(Items.COPPER_INGOT), Map.of("copper", 20_160_000_000L));
        assertMass(helper, new ItemStack(Items.GOLD_INGOT), Map.of("gold", 43_470_000_000L));
        assertMass(helper, StandardMaterials.gram(MaterialDefinitions.pureElement("silicon")), Map.of("silicon", 1_000_000L));
        assertMass(helper, StandardMaterials.kilogram(MaterialDefinitions.pureElement("silicon")), Map.of("silicon", 1_000_000_000L));
        var siliconId = ResourceLocation.parse("ae2:silicon");
        if (BuiltInRegistries.ITEM.containsKey(siliconId)) {
            helper.assertTrue(MaterialProfiles.require(new ItemStack(BuiltInRegistries.ITEM.get(siliconId)))
                    .equals(new MaterialComposition(Map.of("silicon", MaterialProfiles.SILICON_UNIT_MICROGRAMS))),
                    "The explicit external AE2 profile remains independently calibrated");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void cubicMetreAnchorsAndRecipeRatiosAreExact(GameTestHelper helper) {
        assertMass(helper, new ItemStack(Items.COPPER_BLOCK), Map.of("copper", 8_960_000_000_000L));
        assertMass(helper, new ItemStack(Items.IRON_BLOCK), Map.of("iron", 7_874_000_000_000L));
        assertMass(helper, new ItemStack(Items.GOLD_BLOCK), Map.of("gold", 19_320_000_000_000L));
        assertMass(helper, new ItemStack(Items.IRON_NUGGET), Map.of("iron", 98_425_000L));
        assertMass(helper, new ItemStack(Items.GOLD_NUGGET), Map.of("gold", 241_500_000L));
        for (Item[] units : new Item[][] {{Items.COPPER_INGOT, Items.COPPER_BLOCK},
                {Items.IRON_INGOT, Items.IRON_BLOCK}, {Items.GOLD_INGOT, Items.GOLD_BLOCK}}) {
            helper.assertTrue(profile(units[0]).times(4000).equals(profile(units[1]).times(9)), "Mould volume must be 9/4000 of a cubic metre");
        }
        helper.assertTrue(profile(Items.IRON_NUGGET).times(180).equals(profile(Items.IRON_INGOT)), "Iron nuggets must divide exactly");
        helper.assertTrue(profile(Items.GOLD_NUGGET).times(180).equals(profile(Items.GOLD_INGOT)), "Gold nuggets must divide exactly");
        ItemStack stack = new ItemStack(Items.COPPER_INGOT, 64);
        helper.assertTrue(MaterialProfiles.require(stack).totalMicrograms() == 20_160_000_000L,
                "Profile lookup must be per item even when the stack holds 64");
        helper.assertTrue(!MaterialStackData.has(stack, MaterialComponents.COMPOSITION), "Vanilla storage keys must retain their components");
        helper.assertTrue(profile(Items.CLAY_BALL).times(4).equals(profile(Items.CLAY)), "Four clay balls must equal the clay block");
        MaterialComposition lining = MaterialProfiles.require(astratechItem("lining_mix"));
        helper.assertTrue(profile(Items.CLAY_BALL).times(2).plus(profile(Items.SAND)).equals(lining.times(4)),
                "Clay and sand must conserve each element through mixing");
        helper.assertTrue(profile(Items.SAND).equals(profile(Items.RED_SAND)), "Sand alternatives must have equal composition");
        helper.assertTrue(lining.equals(MaterialProfiles.require(astratechItem("fired_lining"))), "Dry firing must retain all material");
        MaterialComposition bricks = MaterialProfiles.require(astratechItem("kiln_bricks"));
        helper.assertTrue(lining.times(4).equals(bricks) && bricks.totalMicrograms() == 2_508_000_000_000L,
                "Four fired units make one full refractory block");
        helper.assertTrue(profile(Items.COBBLESTONE).times(8).equals(profile(Items.FURNACE)), "Furnace mass is the sum of eight blocks");
        helper.assertTrue(bricks.times(8).plus(profile(Items.FURNACE))
                .equals(MaterialProfiles.require(astratechItem("reduction_kiln"))), "Controller mass must include every part");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void kilnLedgerBalancesProductsSlagAndStoredGas(GameTestHelper helper) {
        assertMass(helper, new ItemStack(Items.RAW_COPPER), Map.of(
                "copper", 1_008_000_000_000L, "silicon", 42_000_000_000L, "oxygen", 300_000_000_000L));
        assertMass(helper, new ItemStack(Items.CHARCOAL), Map.of(
                "carbon", 378_000_000_000L, "silicon", 14_000_000_000L, "oxygen", 16_000_000_000L));
        MaterialComposition input = profile(Items.RAW_COPPER).times(4).plus(profile(Items.CHARCOAL));
        MaterialComposition emissions = new MaterialComposition(Map.of("carbon", 378_000_000_000L, "oxygen", 1_008_000_000_000L));
        var recipe = (org.astratech.content.kiln.KilnRecipe) helper.getLevel().getRecipeManager()
                .byKey(ResourceLocation.parse("astratech:copper_reduction")).orElseThrow();
        MaterialComposition output = MaterialProfiles.require(recipe.result()).times(recipe.result().getCount())
                .plus(MaterialProfiles.require(astratechItem("copper_slag"))).plus(emissions);
        helper.assertTrue(input.totalMicrograms() == 5_808_000_000_000L && input.equals(output),
                "The full 5808 kg batch must balance per element, including ash and stored emissions");
        assertMass(helper, new ItemStack(Items.PAPER), Map.of("carbon", 72_000_000L, "hydrogen", 10_000_000L, "oxygen", 80_000_000L));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void liningAcceptsOnlyReviewedSandWithoutBuriedContents(GameTestHelper helper) {
        var recipe = (net.minecraft.world.item.crafting.CraftingRecipe) helper.getLevel().getRecipeManager()
                .byKey(ResourceLocation.parse("astratech:lining_mix")).orElseThrow();
        for (Item sand : List.of(Items.SAND, Items.RED_SAND)) {
            CraftingInput input = CraftingInput.of(3, 1, List.of(new ItemStack(Items.CLAY_BALL),
                    new ItemStack(Items.CLAY_BALL), new ItemStack(sand)));
            helper.assertTrue(recipe.matches(input, helper.getLevel()), "Reviewed sand must be usable: " + sand);
            ItemStack output = recipe.assemble(input, helper.getLevel().registryAccess());
            MaterialComposition consumed = profile(Items.CLAY_BALL).times(2).plus(profile(sand));
            helper.assertTrue(MaterialProfiles.require(output).times(output.getCount()).equals(consumed),
                    "Loaded lining recipe must conserve all elements for each permitted sand");
        }
        CraftingInput archaeological = CraftingInput.of(3, 1, List.of(new ItemStack(Items.CLAY_BALL),
                new ItemStack(Items.CLAY_BALL), new ItemStack(Items.SUSPICIOUS_SAND)));
        helper.assertTrue(!recipe.matches(archaeological, helper.getLevel())
                        && recipe.assemble(archaeological, helper.getLevel().registryAccess()).isEmpty(),
                "The broad vanilla sand tag must not silently consume unmodelled buried materials");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vanillaBookCopyingCannotDuplicateTheManualMaterial(GameTestHelper helper) {
        var manager = helper.getLevel().getRecipeManager();
        ResourceLocation manualId = ResourceLocation.parse("astratech:field_notes");
        if (!org.astratech.content.documentation.GuideBooks.hasPatchouli()) {
            helper.assertTrue(manager.byKey(manualId).isEmpty(),
                    "The field-notes recipe must be absent when Patchouli is not installed");
            helper.succeed();
            return;
        }
        ItemStack manual = manager.byKey(manualId).orElseThrow()
                .getResultItem(helper.getLevel().registryAccess()).copy();
        helper.assertTrue(MaterialProfiles.find(manual).isPresent(), "Teaching items must retain their physical contents");
        var copying = manager.getRecipes().stream()
                .filter(net.minecraft.world.item.crafting.BookCloningRecipe.class::isInstance)
                .map(net.minecraft.world.item.crafting.BookCloningRecipe.class::cast).findFirst().orElseThrow();
        CraftingInput input = CraftingInput.of(2, 1, List.of(manual, new ItemStack(Items.WRITABLE_BOOK)));
        helper.assertTrue(copying.assemble(input, helper.getLevel().registryAccess()).isEmpty(),
                "Vanilla copying must not copy the manual's clay mass into new paper books");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void arithmeticRejectsOverflowInvalidIdentityAndNonpositiveEntries(GameTestHelper helper) {
        Map<String, Long> source = new LinkedHashMap<>();
        source.put("oxygen", 16L);
        source.put("carbon", 12L);
        MaterialComposition composition = new MaterialComposition(source);
        source.put("carbon", 999L);
        helper.assertTrue(new ArrayList<>(composition.elements().keySet()).equals(List.of("carbon", "oxygen")),
                "Composition iteration order must be deterministic");
        helper.assertTrue(composition.totalMicrograms() == 28, "Composition must defensively copy the input map");
        assertRejects(helper, () -> composition.elements().put("hydrogen", 1L), "Exposed map must be immutable");
        assertRejects(helper, () -> new MaterialComposition(Map.of("vibranium", 1L)), "Unknown elements must be rejected");
        assertRejects(helper, () -> new MaterialComposition(Map.of("Cu", 1L)), "Symbols are not material IDs");
        assertRejects(helper, () -> new MaterialComposition(Map.of("copper", 0L)), "Zero entries must be rejected");
        assertRejects(helper, () -> new MaterialComposition(Map.of("copper", -1L)), "Negative entries must be rejected");
        assertRejects(helper, () -> composition.times(-1), "Negative multipliers must be rejected");
        MaterialComposition maximum = new MaterialComposition(Map.of("carbon", Long.MAX_VALUE));
        assertRejects(helper, () -> maximum.plus(new MaterialComposition(Map.of("carbon", 1L))), "Element addition must detect overflow");
        assertRejects(helper, () -> maximum.times(2), "Element multiplication must detect overflow");
        assertRejects(helper, () -> new MaterialComposition(Map.of("carbon", Long.MAX_VALUE, "oxygen", 1L)),
                "Total mass must also detect overflow across different elements");
        assertRejects(helper, () -> composition.minus(new MaterialComposition(Map.of("carbon", 13L))), "Ledger must not go negative");
        helper.assertTrue(composition.times(0).equals(MaterialComposition.ZERO)
                && composition.minus(composition).equals(MaterialComposition.ZERO), "Empty ledgers must be representable");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void codecPreservesEveryElementAndRejectsTruncatedNumbers(GameTestHelper helper) {
        MaterialComposition original = allElements();
        var encoded = MaterialComposition.CODEC.encodeStart(JsonOps.INSTANCE, original).result().orElseThrow();
        helper.assertTrue(MaterialComposition.CODEC.parse(JsonOps.INSTANCE, encoded).result().orElseThrow().equals(original),
                "JSON composition round trip must preserve all 118 entries exactly");
        var nbt = MaterialComposition.CODEC.encodeStart(NbtOps.INSTANCE, original).result().orElseThrow();
        helper.assertTrue(MaterialComposition.CODEC.parse(NbtOps.INSTANCE, nbt).result().orElseThrow().equals(original),
                "NBT composition round trip must preserve all entries");
        for (String malformed : List.of("{\"carbon\":1.5}", "{\"carbon\":0}", "{\"carbon\":-1}",
                "{\"carbon\":9223372036854775808}", "{\"carbon\":9223372036854775807,\"oxygen\":1}",
                "{\"vibranium\":1}", "{\"carbon\":null}", "{\"carbon\":\"1\"}")) {
            helper.assertTrue(MaterialComposition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(malformed)).error().isPresent(),
                    "Malformed composition must be a codec error: " + malformed);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void networkCodecIsBoundedAndRejectsDuplicateIdentities(GameTestHelper helper) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            MaterialComposition original = allElements();
            MaterialComposition.STREAM_CODEC.encode(buffer, original);
            helper.assertTrue(MaterialComposition.STREAM_CODEC.decode(buffer).equals(original) && buffer.readableBytes() == 0,
                    "Network round trip must preserve exactly all 118 elements");
            buffer.clear();
            buffer.writeVarInt(119);
            assertRejects(helper, () -> MaterialComposition.STREAM_CODEC.decode(buffer), "Reject oversized count before reading entries");
            buffer.clear();
            buffer.writeVarInt(-1);
            assertRejects(helper, () -> MaterialComposition.STREAM_CODEC.decode(buffer), "Reject negative network count");
            buffer.clear();
            buffer.writeVarInt(2);
            buffer.writeUtf("carbon");
            buffer.writeVarLong(1);
            buffer.writeUtf("carbon");
            buffer.writeVarLong(1);
            assertRejects(helper, () -> MaterialComposition.STREAM_CODEC.decode(buffer), "Duplicate identities must not overwrite mass");
            buffer.clear();
            buffer.writeVarInt(1);
            buffer.writeUtf("oxygen");
            buffer.writeVarLong(0);
            assertRejects(helper, () -> MaterialComposition.STREAM_CODEC.decode(buffer), "Network zero entries must be rejected");
        } finally {
            buffer.release();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void explicitItemOverridesPersistAndSynchronize(GameTestHelper helper) {
        MaterialComposition override = new MaterialComposition(Map.of("carbon", 12_345_678L, "oxygen", 90_123_456L));
        ItemStack stack = new ItemStack(Items.SAND, 7);
        MaterialStackData.set(stack, MaterialComponents.COMPOSITION, override);
        var ops = TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE);
        var encoded = ItemStack.CODEC.encodeStart(ops, stack).result().orElseThrow();
        ItemStack loaded = ItemStack.CODEC.parse(ops, encoded).result().orElseThrow();
        helper.assertTrue(ItemStack.matches(stack, loaded) && MaterialProfiles.require(loaded).equals(override),
                "Item persistence must retain the overriding composition and count");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeItem(stack);
            ItemStack received = buffer.readItem();
            helper.assertTrue(ItemStack.matches(stack, received) && MaterialProfiles.require(received).equals(override),
                    "Network item serialization must retain overriding composition");
        } finally {
            buffer.release();
        }
        helper.assertTrue(MaterialProfiles.find(ItemStack.EMPTY).isEmpty() && MaterialProfiles.find(new ItemStack(Items.CLOCK)).isEmpty(),
                "Empty and unmodeled physical inputs must stay unknown");
        MaterialStackData.set(stack, MaterialComponents.COMPOSITION, MaterialComposition.ZERO);
        helper.assertTrue(MaterialProfiles.find(stack).isEmpty(), "An empty ledger cannot make a physical sand unit massless");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void craftingRejectsActualCompositionChangesWithoutMutatingInputs(GameTestHelper helper) {
        MassShapelessRecipe shapeless = shapeless(Ingredient.of(Items.COPPER_INGOT), new ItemStack(Items.COPPER_INGOT));
        ItemStack input = new ItemStack(Items.COPPER_INGOT, 64);
        helper.assertTrue(shapeless.matches(CraftingInput.of(1, 1, List.of(input)), helper.getLevel()), "One craft consumes one unit, not all 64");
        MaterialStackData.set(input, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("carbon", 1_008_000_000_000L)));
        ItemStack before = input.copy();
        helper.assertTrue(!shapeless.matches(CraftingInput.of(1, 1, List.of(input)), helper.getLevel()),
                "Equal total mass with a different element must fail runtime crafting");
        helper.assertTrue(shapeless.assemble(CraftingInput.of(1, 1, List.of(input)), helper.getLevel().registryAccess()).isEmpty(),
                "Direct assembly must also reject altered contents");
        helper.assertTrue(ItemStack.matches(input, before), "Failed crafting must not mutate the input");
        MaterialStackData.set(input, MaterialComponents.COMPOSITION, profile(Items.COPPER_INGOT));
        helper.assertTrue(shapeless.matches(CraftingInput.of(1, 1, List.of(input)), helper.getLevel()), "An equivalent explicit profile is valid");

        MassShapedRecipe shaped = new MassShapedRecipe(ResourceLocation.parse("astratech:test_mass_shaped"), "",
                CraftingBookCategory.MISC, 2, 1,
                NonNullList.withSize(2, Ingredient.of(Items.COPPER_INGOT)),
                new ItemStack(Items.COPPER_INGOT, 2), true);
        ItemStack second = new ItemStack(Items.COPPER_INGOT);
        CraftingInput shapedInput = CraftingInput.of(2, 1, List.of(input, second));
        helper.assertTrue(shaped.matches(shapedInput, helper.getLevel()), "Shaped output counts must conserve mass");
        ItemStack assembled = shaped.assemble(shapedInput, helper.getLevel().registryAccess());
        assembled.setCount(1);
        helper.assertTrue(shaped.getResultItem(helper.getLevel().registryAccess()).getCount() == 2, "Outputs must be defensively copied");
        MaterialStackData.set(second, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("copper", 1L)));
        helper.assertTrue(!shaped.matches(shapedInput, helper.getLevel()), "Shaped matching must inspect actual component contents");
        helper.assertTrue(shaped.assemble(shapedInput, helper.getLevel().registryAccess()).isEmpty(), "Direct shaped assembly must reject altered mass");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void stonecuttingAndCampfireCheckActualComponents(GameTestHelper helper) {
        MassStonecutterRecipe stonecutting = new MassStonecutterRecipe(ResourceLocation.parse("astratech:test_mass_stonecutting"),
                "", Ingredient.of(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT));
        ItemStack iron = new ItemStack(Items.IRON_INGOT, 64);
        helper.assertTrue(stonecutting.matches(new SingleRecipeInput(iron), helper.getLevel()), "Unmodified stonecutting input must match");
        MaterialStackData.set(iron, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("iron", 1L)));
        helper.assertTrue(!stonecutting.matches(new SingleRecipeInput(iron), helper.getLevel()), "Stonecutting must reject altered mass");
        helper.assertTrue(stonecutting.assemble(new SingleRecipeInput(iron), helper.getLevel().registryAccess()).isEmpty(),
                "Cached stonecutting assembly must revalidate its actual input");
        ItemStack lining = astratechItem("lining_mix");
        MassCampfireCookingRecipe campfire = new MassCampfireCookingRecipe(ResourceLocation.parse("astratech:test_mass_campfire"),
                "", CookingBookCategory.MISC, Ingredient.of(lining.getItem()), astratechItem("fired_lining"), 0.0F, 100);
        helper.assertTrue(campfire.matches(new SingleRecipeInput(lining), helper.getLevel()), "Dry anhydrous firing must match");
        MaterialStackData.set(lining, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("carbon", 627_000_000_000L)));
        helper.assertTrue(!campfire.matches(new SingleRecipeInput(lining), helper.getLevel()), "Campfire must reject elemental substitution");
        helper.assertTrue(campfire.assemble(new SingleRecipeInput(lining), helper.getLevel().registryAccess()).isEmpty(),
                "Direct campfire assembly must reject altered contents");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void auditRejectsUnknownUnequalAlternativesRemaindersAndUntrackedFuel(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        MaterialRecipeAudit.auditRecipe(shapeless(Ingredient.of(Items.SAND, Items.RED_SAND), new ItemStack(Items.SAND)), registries);
        assertRejects(helper, () -> MaterialRecipeAudit.auditRecipe(
                shapeless(Ingredient.of(Items.COPPER_INGOT, Items.CLOCK), new ItemStack(Items.COPPER_INGOT)), registries),
                "Every alternative must be known, including alternatives after the first");
        ItemStack alteredSand = new ItemStack(Items.RED_SAND);
        MaterialStackData.set(alteredSand, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("carbon", 1_620_000_000_000L)));
        assertRejects(helper, () -> MaterialRecipeAudit.ingredientMass(Ingredient.of(new ItemStack(Items.SAND), alteredSand)),
                "Alternatives with equal total mass and different elements must fail");
        Ingredient emptyTag = Ingredient.of(TagKey.create(Registries.ITEM, ResourceLocation.parse("astratech:missing_mass_test_material")));
        assertRejects(helper, () -> MaterialRecipeAudit.ingredientMass(emptyTag), "Empty required tags must fail closed");
        assertRejects(helper, () -> MaterialRecipeAudit.auditRecipe(
                shapeless(Ingredient.of(Items.SAND), new ItemStack(Items.SAND, 2)), registries), "Output count must be included");
        assertRejects(helper, () -> MaterialRecipeAudit.auditRecipe(
                shapeless(Ingredient.of(Items.SAND), new ItemStack(Items.CLOCK)), registries), "Unknown results must fail");
        ItemStack water = new ItemStack(Items.WATER_BUCKET);
        MaterialStackData.set(water, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("oxygen", 1_620_000_000_000L)));
        assertRejects(helper, () -> MaterialRecipeAudit.ingredientMass(Ingredient.of(water)), "Unknown returned containers must fail");
        SmeltingRecipe fueled = new SmeltingRecipe(ResourceLocation.parse("astratech:test_untracked_smelting"), "",
                CookingBookCategory.MISC, Ingredient.of(Items.SAND), new ItemStack(Items.RED_SAND), 0.0F, 200);
        assertRejects(helper, () -> MaterialRecipeAudit.auditRecipe(fueled, registries), "Fuel cannot silently disappear outside the material ledger");
        StonecutterRecipe unguarded = new StonecutterRecipe(ResourceLocation.parse("astratech:test_unguarded_stonecutting"),
                "", Ingredient.of(Items.SAND), new ItemStack(Items.RED_SAND));
        assertRejects(helper, () -> MaterialRecipeAudit.auditRecipe(unguarded, registries), "AstraTech processing needs a runtime mass guard");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void everyLoadedAstraTechRecipeAndRegisteredItemPassesTheAudit(GameTestHelper helper) {
        var manager = helper.getLevel().getRecipeManager();
        long expected = manager.getRecipes().stream().filter(recipe -> recipe.getId().getNamespace().equals("astratech")).count();
        int audited = MaterialRecipeAudit.auditAll(manager, helper.getLevel().registryAccess());
        helper.assertTrue(expected > 0 && audited == expected, "Audit must cover the entire loaded namespace, with no type skipped");
        for (var id : BuiltInRegistries.ITEM.keySet()) {
            if (id.getNamespace().equals("astratech")) {
                ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
                if (MaterialProfiles.isUnprofiledPrototype(stack)) {
                    helper.assertTrue(MaterialProfiles.find(stack).isEmpty(),
                            "An explicitly unprofiled future prototype must not receive a guessed composition: " + id);
                    continue;
                }
                if (stack.getItem() instanceof LegacyElementItem legacy) {
                    helper.assertTrue(MaterialProfiles.find(stack).isEmpty()
                                    && !MaterialProfiles.isRefiningAllowed(stack)
                                    && legacy.element().legacyItemId().equals(id.getPath()),
                            "A retired element item remains profile-free recovery-only content: " + id);
                    continue;
                }
                if (MaterialProfiles.isDynamicMaterialContainer(stack)) {
                    continue;
                }
                helper.assertTrue(MaterialProfiles.find(stack).isPresent(), "Unknown registered item: " + id);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void registeredTooltipDefersFormulaSharesAndExactMass(GameTestHelper helper) {
        ItemStack stack = new ItemStack(Items.RAW_COPPER, 2);
        List<Component> tooltip = stack.getTooltipLines(null, TooltipFlag.NORMAL);
        helper.assertTrue(countKey(tooltip, "tooltip.astratech.mass.unit") == 0
                        && countKey(tooltip, "tooltip.astratech.material.form_share") == 0,
                "A stack shows only its combined mass until Shift is down");
        helper.assertTrue(countKey(tooltip, "tooltip.astratech.mass.element") == 0,
                "Ordinary tooltips must keep exact element masses behind Shift");
        helper.assertTrue(countKey(tooltip, "tooltip.astratech.mass.total") == 1
                        && countKey(tooltip, "tooltip.astratech.mass.stack") == 0,
                "A multi-item stack must show one clear total mass without internal accounting labels");
        helper.assertTrue(countKey(tooltip, "tooltip.astratech.mass.shift_hint") == 1,
                "Ordinary material tooltips must tell players where the exact element ledger appears");
        helper.assertTrue(countKey(tooltip, "tooltip.astratech.material.identity") == 0,
                "Internal material identity and grade must not appear in player tooltips");
        var expanded = new ArrayList<Component>();
        MaterialTooltips.append(stack, expanded, true);
        helper.assertTrue(countKey(expanded, "tooltip.astratech.mass.unit") == 1
                        && countKey(expanded, "tooltip.astratech.mass.total") == 1
                        && countKey(expanded, "tooltip.astratech.material.form_share") == 2
                        && countKey(expanded, "tooltip.astratech.mass.shift_hint") == 0,
                "Shift must show both masses and the two forms once without a redundant hint");
        for (Component line : expanded) {
            if (line.getContents() instanceof TranslatableContents translated
                    && translated.getKey().equals("tooltip.astratech.material.form_share")) {
                helper.assertTrue(translated.getArgs().length == 2 && translated.getArgs()[0] instanceof String formula
                                && (formula.equals("CuO") || formula.equals("SiO2"))
                                && translated.getArgs()[1] instanceof String proportion && proportion.endsWith("%"),
                        "Mixture tooltips must use the registered compound formula and its real mass share");
            }
        }
        List<Component> details = new ArrayList<>();
        MaterialTooltips.appendElementBreakdown(stack, details);
        MaterialComposition fullStack = MaterialProfiles.require(stack).times(stack.getCount());
        helper.assertTrue(countKey(details, "tooltip.astratech.mass.element") == fullStack.elements().size(),
                "The detailed material ledger must expose every actual element after the Shift-only expansion call");
        Map<String, Long> displayedElements = new LinkedHashMap<>();
        for (Component line : details) {
            if (line.getContents() instanceof TranslatableContents translated
                    && translated.getKey().equals("tooltip.astratech.mass.element")) {
                Object[] args = translated.getArgs();
                helper.assertTrue(args.length == 3 && args[0] instanceof Component elementName
                                && elementName.getContents() instanceof TranslatableContents elementKey
                                && elementKey.getKey().startsWith("element.astratech.")
                                && args[1] instanceof String && args[2] instanceof Component,
                        "Detailed element masses must use the actual localized element, symbol and exact micrograms");
                String id = ((TranslatableContents) ((Component) args[0]).getContents()).getKey()
                        .substring("element.astratech.".length());
                Long expectedMass = fullStack.elements().get(id);
                Element element = ElementCatalog.all().stream().filter(candidate -> candidate.materialId().equals(id))
                        .findFirst().orElse(null);
                helper.assertTrue(expectedMass != null && element != null && args[1].equals(element.symbol())
                                && MaterialShareGameTests.readMass((Component) args[2]) == expectedMass
                                && displayedElements.put(id, MaterialShareGameTests.readMass((Component) args[2])) == null,
                        "Detailed tooltip must show each actual element and exact microgram mass once: " + id);
            }
        }
        helper.assertTrue(displayedElements.equals(fullStack.elements()),
                "Shift breakdown must equal the complete exact stack ledger");
        assertDisplayedMass(helper, new ItemStack(Items.COPPER_INGOT), "tooltip.astratech.mass.kilograms", "20.16");
        assertDisplayedMass(helper, new ItemStack(Items.IRON_INGOT), "tooltip.astratech.mass.kilograms", "17.7165");
        assertDisplayedMass(helper, new ItemStack(Items.GOLD_INGOT), "tooltip.astratech.mass.kilograms", "43.47");
        List<Component> paper = new ItemStack(Items.PAPER)
                .getTooltipLines(null, TooltipFlag.NORMAL);
        helper.assertTrue(countKey(paper, "tooltip.astratech.mass.unit") == 0
                        && countKey(paper, "tooltip.astratech.material.form_share") == 0,
                "A finished paper item without a registered compound lot must not claim a material formula or content");
        ItemStack exact = new ItemStack(Items.SAND);
        MaterialStackData.set(exact, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("silicon", 1_234_567_890L)));
        assertDisplayedMass(helper, exact, "tooltip.astratech.mass.kilograms", "1.23457", true);
        helper.assertTrue(MaterialProfiles.require(exact).elements().equals(Map.of("silicon", 1_234_567_890L)),
                "Rounded tooltip text must leave the exact internal microgram ledger unchanged");
        MaterialStackData.set(exact, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("silicon", 1_000_000_000L)));
        assertDisplayedMass(helper, exact, "tooltip.astratech.mass.kilograms", "1");
        MaterialStackData.set(exact, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("silicon", 1_000_000_000_000L)));
        assertDisplayedMass(helper, exact, "tooltip.astratech.mass.tonnes", "1");
        for (long mass : new long[]{1, 999, 1_000, 999_999, 1_000_000, 999_999_999, 1_000_000_000,
                999_999_999_999L, 1_000_000_000_000L, Long.MAX_VALUE}) {
            helper.assertTrue(MaterialShareGameTests.readMass(org.astratech.material.MassDisplay.exact(mass)) == mass,
                    "SI unit boundary changed the exact quantity " + mass);
        }
        MaterialStackData.set(exact, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("silicon", 999_999_999L)));
        assertDisplayedMass(helper, exact, "tooltip.astratech.mass.kilograms", "1", true);
        MaterialStackData.set(exact, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("silicon", Long.MAX_VALUE)));
        exact.setCount(2);
        helper.assertTrue(countKey(exact.getTooltipLines(null, TooltipFlag.NORMAL), "tooltip.astratech.mass.overflow") == 1,
                "Overflow must be visible and must never wrap");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vanillaMetalFormsShowConditionedDensityAndDerivedVolume(GameTestHelper helper) {
        assertMetalPhysicalTooltip(helper, Items.COPPER_BLOCK, 8_960L, "1", false);
        assertMetalPhysicalTooltip(helper, Items.COPPER_INGOT, 8_960L, "2.25", false);
        assertMetalPhysicalTooltip(helper, Items.IRON_BLOCK, 7_874L, "1", false);
        assertMetalPhysicalTooltip(helper, Items.IRON_INGOT, 7_874L, "2.25", false);
        assertMetalPhysicalTooltip(helper, Items.IRON_NUGGET, 7_874L, "12.5", false);
        assertMetalPhysicalTooltip(helper, Items.GOLD_BLOCK, 19_320L, "1", false);
        assertMetalPhysicalTooltip(helper, Items.GOLD_INGOT, 19_320L, "2.25", false);
        assertMetalPhysicalTooltip(helper, Items.GOLD_NUGGET, 19_320L, "12.5", false);

        List<Component> unrelated = new ItemStack(Items.STONE)
                .getTooltipLines(null, TooltipFlag.NORMAL);
        helper.assertTrue(countKey(unrelated, "tooltip.astratech.physical.volume") == 0
                        && countKey(unrelated, "tooltip.astratech.physical.density") == 0,
                "Uncalibrated non-metal items must not receive guessed density or volume values");
        helper.assertTrue(MaterialPhysicalProperties.densityKgPerCubicMeter("copper",
                                MaterialPhysicalProperties.STANDARD_REFERENCE).orElseThrow() == 8_960L
                        && MaterialPhysicalProperties.densityKgPerCubicMeter("copper",
                                new MaterialPhysicalProperties.ReferenceCondition(300_000, 200_000)).isEmpty(),
                "Density lookup must use an exact temperature/pressure key and never silently extrapolate");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void structuralMachineMassDoesNotAppearAsMaterialContents(GameTestHelper helper) {
        ItemStack kiln = astratechItem("reduction_kiln");
        helper.assertTrue(MaterialProfiles.find(kiln).isPresent()
                        && MaterialProfiles.purpose(kiln) == MaterialProfiles.ProfilePurpose.STRUCTURAL_ONLY
                        && !MaterialProfiles.isRefiningAllowed(kiln),
                "The kiln needs a structural construction ledger without a refining identity");
        List<Component> tooltip = kiln.getTooltipLines(null, TooltipFlag.NORMAL);
        for (String key : List.of("tooltip.astratech.mass.unknown", "tooltip.astratech.mass.unit",
                "tooltip.astratech.mass.total", "tooltip.astratech.mass.element",
                "tooltip.astratech.material.form_share", "tooltip.astratech.mass.shift_hint",
                "tooltip.astratech.physical.volume", "tooltip.astratech.physical.density")) {
            helper.assertTrue(countKey(tooltip, key) == 0,
                    "A structural machine must not present its construction ledger as player material contents: " + key);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void springTooltipReadsPersistedMassOnlyOnShift(GameTestHelper h) {
        var batch = org.astratech.content.waterpurification.NaturalWaterProfiles.sampleVariant(1, 1000);
        var can = org.astratech.content.waterpurification.WaterBatchPackets.create(batch);
        var before = can.save(new net.minecraft.nbt.CompoundTag());
        var normal = can.getTooltipLines(null, TooltipFlag.NORMAL);
        h.assertTrue(countKey(normal, "tooltip.astratech.water.packet") == 1
                        && countKey(normal, "tooltip.astratech.water.constituents") == 0
                        && countKey(normal, "tooltip.astratech.mass.shift_hint") == 1
                        && countKey(normal, "tooltip.astratech.mass.unknown") == 0,
                "A valid spring can needs one concise reading and one hint");
        var details = new ArrayList<Component>();
        MaterialTooltips.append(can, details, true);
        var values = new LinkedHashMap<String, Long>();
        for (Component line : details) {
            if (line.getContents() instanceof TranslatableContents text
                    && text.getKey().equals("tooltip.astratech.water.constituents")) {
                var args = text.getArgs();
                values.put((String) args[0], MaterialShareGameTests.readMass((Component) args[1]));
            }
        }
        h.assertTrue(values.equals(Map.of("H₂O", 998_208_000L, "NaCl", 234_000L, "CaCO₃", 200_000L))
                        && countKey(details, "tooltip.astratech.water.reference") == 1
                        && countKey(details, "tooltip.astratech.mass.shift_hint") == 0
                        && before.equals(can.save(new net.minecraft.nbt.CompoundTag())),
                "Shift must read this sample without rounding or resampling");
        var data = MaterialStackData.customData(can);
        data.putInt("WaterPacketVersion", -1);
        MaterialStackData.setCustomData(can, data);
        var invalid = can.getTooltipLines(null, TooltipFlag.NORMAL);
        h.assertTrue(countKey(invalid, "message.astratech.water.quarantined") == 1
                        && countKey(invalid, "tooltip.astratech.water.packet") == 0,
                "Quarantine must remain visible before Shift");
        h.succeed();
    }

    private static void assertMetalPhysicalTooltip(GameTestHelper helper, Item item, long expectedDensity,
                                                   String expectedVolume, boolean approximate) {
        ItemStack stack = new ItemStack(item);
        List<Component> compact = stack.getTooltipLines(null, TooltipFlag.NORMAL);
        helper.assertTrue(countKey(compact, "tooltip.astratech.physical.volume") == 0
                        && countKey(compact, "tooltip.astratech.physical.density") == 0
                        && countKey(compact, "tooltip.astratech.mass.total") == 0,
                "Single items must not duplicate mass or show physical details without Shift");
        List<Component> tooltip = new ArrayList<>();
        MaterialTooltips.append(stack, tooltip, true);
        Component volumeLine = tooltip.stream().filter(line -> line.getContents() instanceof TranslatableContents translated
                        && translated.getKey().equals("tooltip.astratech.physical.volume"))
                .findFirst().orElseThrow();
        Component volumeValue = (Component) ((TranslatableContents) volumeLine.getContents()).getArgs()[0];
        if (approximate) {
            helper.assertTrue(volumeValue.getContents() instanceof TranslatableContents marker
                            && marker.getKey().equals("tooltip.astratech.mass.approximate"),
                    "A rounded volume must be visibly marked approximate");
            volumeValue = (Component) ((TranslatableContents) volumeValue.getContents()).getArgs()[0];
        }
        helper.assertTrue(volumeValue.getContents() instanceof TranslatableContents quantity
                        && quantity.getKey().equals("tooltip.astratech.physical." + (expectedVolume.equals("1") ? "cubic_meters"
                                : expectedVolume.equals("2.25") ? "litres" : "cubic_centimetres"))
                        && quantity.getArgs()[0].equals(expectedVolume),
                "Wrong derived volume for " + BuiltInRegistries.ITEM.getKey(item));
        Component densityLine = tooltip.stream().filter(line -> line.getContents() instanceof TranslatableContents translated
                        && translated.getKey().equals("tooltip.astratech.physical.density"))
                .findFirst().orElseThrow();
        Object[] args = ((TranslatableContents) densityLine.getContents()).getArgs();
        helper.assertTrue(args.length == 3 && args[0].toString().equals(Long.toString(expectedDensity))
                        && args[1].equals("20") && args[2].equals("101.325"),
                "Density must name its exact reference temperature and pressure for " + BuiltInRegistries.ITEM.getKey(item));
        helper.assertTrue(countKey(tooltip, "tooltip.astratech.physical.volume") == 1
                        && countKey(tooltip, "tooltip.astratech.physical.density") == 1,
                "Each calibrated vanilla metal item shows one volume and one density line");
    }

    private static void assertDisplayedMass(GameTestHelper helper, ItemStack stack, String expectedUnitKey, String expectedValue) {
        assertDisplayedMass(helper, stack, expectedUnitKey, expectedValue, false);
    }

    private static void assertDisplayedMass(GameTestHelper helper, ItemStack stack, String expectedUnitKey,
                                            String expectedValue, boolean approximate) {
        Component unitLine = stack.getTooltipLines(null, TooltipFlag.NORMAL).stream()
                .filter(line -> line.getContents() instanceof TranslatableContents translated
                        && translated.getKey().equals("tooltip.astratech.mass.unit"))
                .findFirst().orElseThrow();
        Object formatted = ((TranslatableContents) unitLine.getContents()).getArgs()[0];
        if (approximate) {
            helper.assertTrue(formatted instanceof Component component
                            && component.getContents() instanceof TranslatableContents marker
                            && marker.getKey().equals("tooltip.astratech.mass.approximate")
                            && marker.getArgs().length == 1 && marker.getArgs()[0] instanceof Component,
                    "A rounded mass must explicitly show the approximation marker");
            formatted = ((TranslatableContents) ((Component) formatted).getContents()).getArgs()[0];
        }
        helper.assertTrue(formatted instanceof Component component
                && component.getContents() instanceof TranslatableContents mass
                && mass.getKey().equals(expectedUnitKey) && mass.getArgs()[0].equals(expectedValue),
                "Incorrect SI display; expected " + expectedValue + " at " + expectedUnitKey
                        + "; approximate=" + approximate);
    }

    private static long countKey(List<Component> tooltip, String key) {
        return tooltip.stream().filter(line -> line.getContents() instanceof TranslatableContents translated && translated.getKey().equals(key)).count();
    }

    private static MaterialComposition allElements() {
        Map<String, Long> map = new TreeMap<>();
        ElementCatalog.all().forEach(element -> map.put(element.materialId(), 1_000_000L));
        return new MaterialComposition(map);
    }

    private static MassShapelessRecipe shapeless(Ingredient ingredient, ItemStack result) {
        return new MassShapelessRecipe(ResourceLocation.parse("astratech:test_mass_shapeless"), "",
                CraftingBookCategory.MISC, result, NonNullList.of(Ingredient.EMPTY, ingredient));
    }

    private static MaterialComposition profile(Item item) {
        return MaterialProfiles.require(new ItemStack(item));
    }

    private static ItemStack astratechItem(String path) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("astratech", path)));
    }

    private static void assertMass(GameTestHelper helper, ItemStack stack, Map<String, Long> expected) {
        helper.assertTrue(MaterialProfiles.require(stack).elements().equals(expected), "Incorrect profile for " + stack);
    }

    private static void assertRejects(GameTestHelper helper, Runnable action, String message) {
        boolean rejected = false;
        try {
            action.run();
        } catch (RuntimeException exception) {
            rejected = true;
        }
        helper.assertTrue(rejected, message);
    }
}
