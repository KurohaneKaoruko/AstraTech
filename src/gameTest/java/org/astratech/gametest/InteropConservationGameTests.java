package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import org.astratech.platform.forge.recipe.RecipeHolder;
import org.astratech.platform.forge.recipe.RecipeInput;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.integration.MaterialInteropAudit;
import org.astratech.integration.MaterialInteropAudit.Exchange;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class InteropConservationGameTests {
    private static final int CYCLES = 100;

    private InteropConservationGameTests() {
    }

    @GameTest(template = "empty")
    public static void explicitLoadedConversionContractsAreAudited(GameTestHelper helper) {
        List<ResourceLocation> checked = MaterialInteropAudit.audit(helper.getLevel());
        for (String obsolete : List.of("astratech:element_iron_sample_from_ingot",
                "astratech:element_copper_ingot_from_sample", "astratech:element_gold_sample_stonecutting")) {
            helper.assertTrue(helper.getLevel().getRecipeManager().byKey(id(obsolete)).isEmpty(),
                    "Duplicate element conversion must not be loaded: " + obsolete);
        }
        LogUtils.getLogger().info("ASTRATECH_INTEROP_CONSERVATION_PASS: only vanilla storage forms remain audited: {}", checked);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void vanillaMetalItemsAreUsedDirectlyWithoutDuplicateConversions(GameTestHelper helper) {
        for (String metal : List.of("copper", "iron", "gold")) {
            ItemStack ingot = stack("minecraft:" + metal + "_ingot");
            helper.assertTrue(MaterialProfiles.find(ingot).isPresent(), "Vanilla ingot must retain its material profile");
            helper.assertTrue(helper.getLevel().getRecipeManager().byKey(
                            id("astratech:element_" + metal + "_sample_from_ingot")).isEmpty()
                            && helper.getLevel().getRecipeManager().byKey(
                            id("astratech:element_" + metal + "_ingot_from_sample")).isEmpty(),
                    "No redundant ingot conversion may remain: " + metal);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void noElementSampleStonecuttingRoutesRemain(GameTestHelper helper) {
        for (String metal : List.of("iron", "gold")) {
            helper.assertTrue(helper.getLevel().getRecipeManager().byKey(
                            id("astratech:element_" + metal + "_sample_stonecutting")).isEmpty(),
                    "Vanilla ingots need no duplicate sample stonecutting route: " + metal);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void actualBlockIngotAndExistingNuggetLoopsConserveEveryItem(GameTestHelper helper) {
        for (String metal : List.of("copper", "iron", "gold")) {
            String ingot = "minecraft:" + metal + "_ingot";
            String unpack = metal.equals("copper") ? ingot : ingot + "_from_" + metal + "_block";
            String pack = "minecraft:" + metal + "_block";
            if (!present(helper, pack, unpack)) {
                LogUtils.getLogger().info("ASTRATECH_INTEROP_CONSERVATION_SKIP: {} vanilla form loop removed by datapack; not evaluated", metal);
                continue;
            }
            boolean nuggets = !metal.equals("copper")
                    && present(helper, "minecraft:" + metal + "_nugget", ingot + "_from_nuggets");
            if (!metal.equals("copper") && !nuggets) {
                LogUtils.getLogger().info("ASTRATECH_INTEROP_CONSERVATION_SKIP: {} nugget route removed by datapack; block/ingot loop still evaluated", metal);
            }
            ItemStack start = stack(pack);
            List<ItemStack> current = List.of(start.copy());
            for (int cycle = 0; cycle < CYCLES; cycle++) {
                current = traverse(helper, unpack, current, 1);
                helper.assertTrue(quantity(current) == 9, "Actual block unpacking must produce nine ingots: " + metal);
                if (nuggets) {
                    current = traverse(helper, "minecraft:" + metal + "_nugget", current, 1);
                    helper.assertTrue(quantity(current) == 81, "Actual nine-ingot route must produce 81 legal nugget items: " + metal);
                    current = traverse(helper, ingot + "_from_nuggets", current, 9);
                    helper.assertTrue(quantity(current) == 9, "All 81 nuggets must be consumed into nine ingots: " + metal);
                }
                // Copper has no vanilla nugget; its actual route is block -> nine ingots -> block.
                current = traverse(helper, pack, current, 9);
                assertInventoryEquals(helper, start, current, metal + " vanilla form cycle " + cycle);
            }
            LogUtils.getLogger().info("ASTRATECH_INTEROP_CONSERVATION_PASS: {} actual block/ingot{} loop, {} cycles",
                    metal, nuggets ? "/nugget" : "", CYCLES);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void retiredMetalConversionsAreNotCallable(GameTestHelper helper) {
        for (String metal : List.of("copper", "iron", "gold")) {
            helper.assertTrue(helper.getLevel().getRecipeManager()
                            .byKey(id("astratech:element_" + metal + "_ingot_from_sample")).isEmpty()
                            && helper.getLevel().getRecipeManager()
                            .byKey(id("astratech:element_" + metal + "_sample_from_ingot")).isEmpty(),
                    "Retired metal conversion IDs must not be callable: " + metal);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedActualAssemblyAndRemaindersFailWithRecipeIds(GameTestHelper helper) {
        ItemStack source = new ItemStack(Items.COPPER_INGOT);
        ItemStack sample = new ItemStack(Items.COPPER_INGOT);
        CraftingInput input = CraftingInput.of(1, 1, List.of(source));
        // The advertised result is honest. The assembled count is profitable: inspecting JSON alone misses it.
        assertAuditRejects(helper, "assembled_count_profit", fixture(sample, sample.copyWithCount(2), ItemStack.EMPTY, 1), input,
                "Elemental imbalance");
        assertAuditRejects(helper, "hidden_remainder_profit", fixture(sample, sample, source, 1), input,
                "output plus all remainders");
        assertAuditRejects(helper, "later_slot_remainder_profit",
                fixture(sample.copyWithCount(2), sample.copyWithCount(2), source, 2),
                CraftingInput.of(2, 1, List.of(source.copy(), source.copy())), "output plus all remainders");
        ItemStack unknownRemainder = new ItemStack(Items.BUCKET);
        assertAuditRejects(helper, "unknown_returned_container", fixture(sample, sample, unknownRemainder, 1), input,
                "minecraft:bucket");
        assertAuditRejects(helper, "unknown_output", fixture(sample, new ItemStack(Items.DIAMOND), ItemStack.EMPTY, 1), input,
                "minecraft:diamond");
        ItemStack changedElements = sample.copy();
        MaterialStackData.set(changedElements, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("iron", total(profile(source)))));
        assertAuditRejects(helper, "same_total_wrong_elements", fixture(sample, changedElements, ItemStack.EMPTY, 1), input,
                "Elemental imbalance");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void ledgerCountsEveryInputSlotOutputAndBalancedReturnedStack(GameTestHelper helper) {
        ItemStack source = new ItemStack(Items.COPPER_INGOT, 63);
        ItemStack sample = new ItemStack(Items.COPPER_INGOT);
        var level = helper.getLevel();
        Exchange one = MaterialInteropAudit.evaluate(new RecipeHolder<>(id("astratech:fixture_stack_is_not_consumed_whole"),
                fixture(sample, sample, ItemStack.EMPTY, 1)), CraftingInput.of(1, 1, List.of(source)), level);
        helper.assertTrue(one.consumed().equals(profile(source)) && source.getCount() == 63,
                "A craft consumes one unit in a slot and leaves the actual source stack untouched");
        Exchange two = MaterialInteropAudit.evaluate(new RecipeHolder<>(id("astratech:fixture_all_input_slots_count"),
                        fixture(sample.copyWithCount(2), sample.copyWithCount(2), ItemStack.EMPTY, 2)),
                CraftingInput.of(2, 1, List.of(source.copy(), source.copy())), level);
        helper.assertTrue(two.consumed().equals(profile(source).times(2)) && two.output().getCount() == 2,
                "Both occupied input slots and both output items must enter the ledger");

        Map.Entry<String, Long> element = profile(source).elements().entrySet().iterator().next();
        long firstPart = element.getValue() / 2;
        ItemStack output = sample.copy();
        MaterialStackData.set(output, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of(element.getKey(), firstPart)));
        ItemStack remainder = source.copyWithCount(2);
        // Use two real returned items so omitting a remainder stack's count also breaks this fixture.
        long remainingPerItem = (element.getValue() - firstPart) / remainder.getCount();
        helper.assertTrue(firstPart + remainingPerItem * remainder.getCount() == element.getValue(),
                "Split fixture must divide its actual profile exactly");
        MaterialStackData.set(remainder, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of(element.getKey(), remainingPerItem)));
        Exchange split = MaterialInteropAudit.evaluate(new RecipeHolder<>(id("astratech:fixture_balanced_returned_material"),
                        fixture(sample, output, remainder, 1)), CraftingInput.of(1, 1, List.of(source)), level);
        helper.assertTrue(split.consumed().equals(split.produced()) && split.remainders().get(0).getCount() == 2,
                "Known, balanced returned material must be counted and accepted by the ledger");
        helper.succeed();
    }

    private static List<ItemStack> traverse(GameTestHelper helper, String recipeId, List<ItemStack> inventory, int slotsPerCraft) {
        RecipeHolder<?> holder = loaded(helper, recipeId);
        List<ItemStack> units = new ArrayList<>();
        for (ItemStack stack : inventory) {
            helper.assertTrue(!stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize(), "Loop inventory must contain legal actual output stacks");
            for (int item = 0; item < stack.getCount(); item++) {
                units.add(stack.copyWithCount(1));
            }
        }
        helper.assertTrue(!units.isEmpty() && units.size() % slotsPerCraft == 0,
                "Every source item must be consumed in complete batches: " + recipeId);
        List<ItemStack> next = new ArrayList<>();
        for (int offset = 0; offset < units.size(); offset += slotsPerCraft) {
            List<ItemStack> slots = units.subList(offset, offset + slotsPerCraft);
            RecipeInput input = inputFor(holder, slots);
            Exchange exchange = MaterialInteropAudit.evaluate(holder, input, helper.getLevel());
            helper.assertTrue(exchange.remainders().stream().allMatch(ItemStack::isEmpty),
                    "Actual bare-material loop has unexpected returned material: " + recipeId);
            helper.assertTrue(exchange.output().getCount() <= exchange.output().getMaxStackSize(),
                    "Actual recipe assembled an illegal overstack: " + recipeId);
            next.add(exchange.output());
        }
        helper.assertTrue(contents(next).equals(contents(inventory)), "Full inventory contents changed at " + recipeId);
        return next;
    }

    private static RecipeInput inputFor(RecipeHolder<?> holder, List<ItemStack> slots) {
        if (holder.value() instanceof StonecutterRecipe) {
            if (slots.size() != 1) {
                throw new IllegalArgumentException("Stonecutting consumes a single input unit: " + holder.id());
            }
            return new SingleRecipeInput(slots.get(0));
        }
        int width = slots.size() == 9 ? 3 : slots.size();
        int height = slots.size() == 9 ? 3 : 1;
        return CraftingInput.of(width, height, slots);
    }

    private static void assertDepletedRejected(GameTestHelper helper, String recipeId, ItemStack source) {
        Map.Entry<String, Long> first = profile(source).elements().entrySet().iterator().next();
        helper.assertTrue(profile(source).elements().size() == 1 && first.getValue() > 1, "Current bridge source must be a weighed pure unit");
        ItemStack depleted = source.copy();
        MaterialStackData.set(depleted, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of(first.getKey(), first.getValue() - 1)));
        ItemStack before = depleted.copy();
        RecipeHolder<?> holder = loaded(helper, recipeId);
        boolean matches;
        ItemStack assembled;
        if (holder.value() instanceof CraftingRecipe recipe) {
            CraftingInput input = CraftingInput.of(1, 1, List.of(depleted));
            matches = recipe.matches(input, helper.getLevel());
            assembled = recipe.assemble(input, helper.getLevel().registryAccess());
        } else if (holder.value() instanceof StonecutterRecipe recipe) {
            SingleRecipeInput input = new SingleRecipeInput(depleted);
            matches = recipe.matches(input, helper.getLevel());
            assembled = recipe.assemble(input, helper.getLevel().registryAccess());
        } else {
            throw new IllegalStateException("Unsupported actual bridge type: " + recipeId);
        }
        helper.assertTrue(!matches && assembled.isEmpty(), "A one-microgram deficit must not become a full default output: " + recipeId);
        helper.assertTrue(ItemStack.matches(before, depleted), "Rejected conversion must leave its physical source untouched");
    }

    private static void assertInventoryEquals(GameTestHelper helper, ItemStack start, List<ItemStack> actual, String context) {
        helper.assertTrue(quantity(actual) == start.getCount(), "Full quantity changed after " + context);
        helper.assertTrue(actual.stream().allMatch(stack -> TestStackData.sameItemSameData(start, stack)),
                "Item identity/components changed after " + context);
        helper.assertTrue(contents(actual).equals(profile(start).times(start.getCount())),
                "Exact elemental contents changed after " + context);
    }

    private static void assertAuditRejects(GameTestHelper helper, String fixtureId, ShapelessRecipe recipe,
                                          CraftingInput input, String detail) {
        ResourceLocation id = id("astratech:interop_fixture_" + fixtureId);
        String message = null;
        try {
            MaterialInteropAudit.evaluate(new RecipeHolder<>(id, recipe), input, helper.getLevel());
        } catch (IllegalStateException exception) {
            message = exception.getMessage();
        }
        helper.assertTrue(message != null && message.contains(id.toString()) && message.contains(detail),
                "Audit must reject malformed actual execution and identify its recipe and cause: " + id + "; got " + message);
    }

    private static ShapelessRecipe fixture(ItemStack advertised, ItemStack assembled, ItemStack remainder, int inputs) {
        return new ExecutionFixture(advertised, assembled, remainder, inputs);
    }

    /** A local recipe object, never registered or installed into the loaded manager. */
    private static final class ExecutionFixture extends ShapelessRecipe {
        private final ItemStack assembled;
        private final ItemStack remainder;

        ExecutionFixture(ItemStack advertised, ItemStack assembled, ItemStack remainder, int inputs) {
            super(id("interop_fixture_local"), "", CraftingBookCategory.MISC, advertised, ingredients(inputs));
            this.assembled = assembled.copy();
            this.remainder = remainder.copy();
        }

        @Override
        public ItemStack assemble(net.minecraft.world.inventory.CraftingContainer input, RegistryAccess registries) {
            return assembled.copy();
        }

        @Override
        public NonNullList<ItemStack> getRemainingItems(net.minecraft.world.inventory.CraftingContainer input) {
            NonNullList<ItemStack> result = NonNullList.withSize(input.getContainerSize(), ItemStack.EMPTY);
            result.set(input.getContainerSize() - 1, remainder.copy());
            return result;
        }

        private static NonNullList<Ingredient> ingredients(int count) {
            NonNullList<Ingredient> result = NonNullList.create();
            for (int slot = 0; slot < count; slot++) {
                result.add(Ingredient.of(Items.COPPER_INGOT));
            }
            return result;
        }
    }

    private static RecipeHolder<?> loaded(GameTestHelper helper, String recipeId) {
        return RecipeHolder.of(helper.getLevel().getRecipeManager().byKey(id(recipeId))
                .orElseThrow(() -> new IllegalStateException("Missing actual loop edge: " + recipeId)));
    }

    private static boolean present(GameTestHelper helper, String first, String second) {
        return helper.getLevel().getRecipeManager().byKey(id(first)).isPresent()
                && helper.getLevel().getRecipeManager().byKey(id(second)).isPresent();
    }

    private static int quantity(List<ItemStack> stacks) {
        return stacks.stream().mapToInt(ItemStack::getCount).reduce(0, Math::addExact);
    }

    private static MaterialComposition contents(List<ItemStack> stacks) {
        MaterialComposition result = MaterialComposition.ZERO;
        for (ItemStack stack : stacks) {
            result = result.plus(profile(stack).times(stack.getCount()));
        }
        return result;
    }

    private static MaterialComposition profile(ItemStack stack) {
        return MaterialProfiles.find(stack).orElseThrow(() -> new IllegalStateException("Unknown test material " + stack));
    }

    private static long total(MaterialComposition composition) {
        return composition.elements().values().stream().reduce(0L, Math::addExact);
    }

    private static ItemStack stack(String itemId) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id(itemId))
                .orElseThrow(() -> new IllegalStateException("Missing actual test item: " + itemId)));
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }
}
