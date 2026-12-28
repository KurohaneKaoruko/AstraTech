package org.astratech.material;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import org.astratech.platform.forge.recipe.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import org.astratech.content.kiln.KilnRecipe;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.element.ElementForm;
import org.astratech.content.element.ElementItems;
import org.astratech.content.element.LegacyElementItem;
import org.slf4j.Logger;

/** Fail-closed validation of the complete loaded AstraTech recipe namespace, including datapack replacements. */
public final class MaterialRecipeAudit {
    private static final Logger LOGGER = LogUtils.getLogger();

    private MaterialRecipeAudit() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        auditServer(event.getServer());
    }

    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) {
            // This is the reload notification, after loaded recipes and tags are installed and before sync.
            auditServer(event.getPlayerList().getServer());
        }
    }

    /** Returns the number checked, or throws with every offending recipe/item ID. Does not mutate recipes. */
    public static int auditAll(RecipeManager manager, RegistryAccess registries) {
        List<String> failures = new ArrayList<>();
        auditRegisteredItems(failures);
        auditLegacyElementIsolation(manager, registries, failures);
        auditPrototypeIsolation(manager, registries, failures);
        List<Recipe<?>> recipes = manager.getRecipes().stream()
                .filter(MaterialRecipeAudit::isAstraTech)
                .sorted(Comparator.comparing(recipe -> recipe.getId().toString())).toList();
        for (Recipe<?> recipe : recipes) {
            try {
                auditRecipe(recipe, registries);
            } catch (RuntimeException exception) {
                failures.add(recipe.getId() + ": " + exception.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            throw new IllegalStateException("AstraTech elemental mass audit failed:\n" + String.join("\n", failures));
        }
        return recipes.size();
    }

    public static void auditRecipe(Recipe<?> recipe, RegistryAccess registries) {
        rejectLegacyElementRecipe(recipe, registries);
        rejectPrototypeRecipe(recipe, registries);
        rejectUncalibratedEquipment(recipe, registries);
        if (recipe instanceof MassAuditableRecipe auditable) {
            auditable.audit(registries);
            return;
        }
        if (recipe instanceof CraftingRecipe) {
            throw new IllegalArgumentException("Crafting requires astratech:mass_shaped or astratech:mass_shapeless runtime checks");
        }
        if (recipe instanceof StonecutterRecipe || recipe instanceof CampfireCookingRecipe) {
            // Recognize and check their material format, but do not permit bypassing actual-component checks.
            auditSingleInputRecipe(recipe, registries);
            throw new IllegalArgumentException("Use astratech:mass_stonecutting or astratech:mass_campfire_cooking for runtime checks");
        }
        if (recipe instanceof AbstractCookingRecipe) {
            throw new IllegalArgumentException("Fuel-consuming cooking must explicitly account for fuel, ash and emissions");
        }
        throw new IllegalArgumentException("Unrecognized AstraTech recipe type: " + recipe.getType()
                + "; implement MassAuditableRecipe with a complete material ledger");
    }

    private static void rejectPrototypeRecipe(Recipe<?> recipe, RegistryAccess registries) {
        List<Ingredient> ingredients = recipe.getIngredients();
        ItemStack result = recipe.getResultItem(registries);
        ItemStack byproduct = recipe instanceof KilnRecipe kiln ? kiln.byproduct() : ItemStack.EMPTY;
        for (var prototypeId : MaterialProfiles.unprofiledPrototypes()) {
            if (!BuiltInRegistries.ITEM.containsKey(prototypeId)) {
                continue;
            }
            ItemStack prototype = new ItemStack(BuiltInRegistries.ITEM.get(prototypeId));
            boolean usedAsInput = ingredients.stream().anyMatch(ingredient -> ingredient.test(prototype));
            boolean producedAsResult = !result.isEmpty()
                    && BuiltInRegistries.ITEM.getKey(result.getItem()).equals(prototypeId);
            boolean producedAsByproduct = !byproduct.isEmpty()
                    && BuiltInRegistries.ITEM.getKey(byproduct.getItem()).equals(prototypeId);
            if (usedAsInput || producedAsResult || producedAsByproduct) {
                throw new IllegalArgumentException("Unprofiled prototype cannot be used by a recipe: " + prototypeId);
            }
        }
    }

    /** Functional experiments have no industrial material contract yet. */
    private static void rejectUncalibratedEquipment(Recipe<?> recipe, RegistryAccess registries) {
        ItemStack result = recipe.getResultItem(registries);
        ItemStack byproduct = recipe instanceof KilnRecipe kiln ? kiln.byproduct() : ItemStack.EMPTY;
        if (MaterialProfiles.isFunctionalEquipment(result) || MaterialProfiles.isFunctionalEquipment(byproduct)) {
            throw new IllegalArgumentException("Uncalibrated equipment has no calibrated manufacturing contract");
        }
        for (var id : MaterialProfiles.functionalEquipment()) {
            if (recipe.getIngredients().stream().anyMatch(ingredient -> ingredient.test(new ItemStack(BuiltInRegistries.ITEM.get(id))))) {
                throw new IllegalArgumentException("Uncalibrated equipment has no calibrated manufacturing contract: " + id);
            }
        }
    }

    /** Every alternative must have identical gross input contents AND identical returned contents. */
    public static IngredientMass ingredientMass(Ingredient ingredient) {
        if (!ingredient.isVanilla()) {
            throw new IllegalArgumentException("Cannot prove exhaustive alternatives for a custom ingredient");
        }
        if (ingredient.isEmpty() || ingredient.getItems().length == 0) {
            throw new IllegalArgumentException("Required ingredient/tag has no alternatives");
        }
        IngredientMass expected = null;
        for (ItemStack alternative : ingredient.getItems()) {
            ItemStack unit = alternative.copyWithCount(1);
            MaterialComposition input = MaterialProfiles.require(unit);
            ItemStack remainder = unit.hasCraftingRemainingItem() ? unit.getCraftingRemainingItem() : ItemStack.EMPTY;
            MaterialComposition returned = remainder.isEmpty() ? MaterialComposition.ZERO : MassRecipeChecks.stackMass(remainder);
            IngredientMass actual = new IngredientMass(input, returned);
            if (expected != null && !expected.equals(actual)) {
                throw new IllegalArgumentException("Ingredient alternatives differ in input or remainder composition: "
                        + BuiltInRegistries.ITEM.getKey(alternative.getItem()));
            }
            expected = actual;
        }
        if (expected == null) {
            throw new IllegalArgumentException("Required ingredient has no alternatives");
        }
        return expected;
    }

    /** Useful for machines whose inventory cannot return a crafting container. */
    public static MaterialComposition ingredientWithoutRemainder(Ingredient ingredient) {
        IngredientMass mass = ingredientMass(ingredient);
        if (!mass.remainder().elements().isEmpty()) {
            throw new IllegalArgumentException("This process cannot return an ingredient's crafting remainder");
        }
        return mass.input();
    }

    public static void auditCrafting(CraftingRecipe recipe, RegistryAccess registries) {
        MaterialComposition consumed = MaterialComposition.ZERO;
        MaterialComposition returned = MaterialComposition.ZERO;
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (!ingredient.isEmpty()) {
                IngredientMass mass = ingredientMass(ingredient);
                consumed = consumed.plus(mass.input());
                returned = returned.plus(mass.remainder());
            }
        }
        if (consumed.elements().isEmpty()) {
            throw new IllegalArgumentException("A material recipe must consume a known nonempty input");
        }
        MaterialComposition produced = MassRecipeChecks.stackMass(recipe.getResultItem(registries)).plus(returned);
        requireConserved(consumed, produced);
    }

    public static void auditSingleInput(Recipe<?> recipe, RegistryAccess registries) {
        MassRecipeChecks.auditSingleInputRecipe(recipe, registries);
    }

    public static void requireConserved(MaterialComposition consumed, MaterialComposition produced) {
        if (!consumed.equals(produced)) {
            throw new IllegalArgumentException("Elemental imbalance; consumed=" + consumed.elements()
                    + ", produced/remainders/emissions=" + produced.elements());
        }
    }

    public record IngredientMass(MaterialComposition input, MaterialComposition remainder) {
    }

    private static void auditSingleInputRecipe(Recipe<?> recipe, RegistryAccess registries) {
        if (recipe.getIngredients().size() != 1) {
            throw new IllegalArgumentException("A single-input process requires exactly one ingredient");
        }
        MaterialComposition consumed = ingredientWithoutRemainder(recipe.getIngredients().get(0));
        requireConserved(consumed, MassRecipeChecks.stackMass(recipe.getResultItem(registries)));
    }

    private static void auditRegisteredItems(List<String> failures) {
        var expectedLegacy = ElementCatalog.all().stream()
                .filter(element -> element.form() != ElementForm.INGOT_UNIT)
                .collect(java.util.stream.Collectors.toMap(
                        element -> net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                                "astratech", element.legacyItemId()), element -> element));
        if (ElementItems.legacyItems().size() != expectedLegacy.size()) {
            failures.add("astratech legacy recovery declarations: expected " + expectedLegacy.size()
                    + " item IDs but found " + ElementItems.legacyItems().size());
        }
        int registeredLegacyCount = 0;
        for (var id : BuiltInRegistries.ITEM.keySet()) {
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
            if (isLegacyElementItem(stack)) {
                registeredLegacyCount++;
                LegacyElementItem legacy = (LegacyElementItem) stack.getItem();
                Element expected = expectedLegacy.get(id);
                if (expected == null || !expected.equals(legacy.element())) {
                    failures.add(id + ": legacy recovery ID does not match its declared element identity");
                }
                if (MaterialProfiles.find(stack).isPresent() || MaterialProfiles.lot(stack).isPresent()
                        || MaterialProfiles.identity(stack).isPresent() || MaterialProfiles.isRefiningAllowed(stack)
                        || MaterialProfiles.refiningLot(stack).isPresent()
                        || MaterialProfiles.refiningLedger(stack).isPresent()
                        || MaterialProfiles.purpose(stack) != MaterialProfiles.ProfilePurpose.UNKNOWN
                        || MaterialProfiles.isUnprofiledPrototype(stack)) {
                    failures.add(id + ": legacy recovery item must have no material profile, refining identity, or prototype classification");
                }
                continue;
            }
            if (id.getNamespace().equals("astratech")) {
                if (MaterialProfiles.isDynamicMaterialContainer(stack)) {
                    continue;
                }
                if (MaterialProfiles.isFunctionalEquipment(stack)) {
                    if (MaterialProfiles.find(stack).isPresent() || MaterialProfiles.isUnprofiledPrototype(stack)
                            || MaterialProfiles.isRefiningAllowed(stack)) {
                        failures.add(id + ": functional uncalibrated equipment must have no invented material profile or inert-prototype classification");
                    }
                    continue;
                }
                if (MaterialProfiles.isUnprofiledPrototype(stack)) {
                    if (MaterialProfiles.find(stack).isPresent()) {
                        failures.add(id + ": unprofiled prototype unexpectedly has a material profile");
                    }
                    continue;
                }
                if (MaterialProfiles.find(stack).isEmpty()) {
                    failures.add(id + ": registered AstraTech item has no known material profile");
                }
            }
        }
        if (registeredLegacyCount != expectedLegacy.size()) {
            failures.add("astratech legacy recovery registrations: expected " + expectedLegacy.size()
                    + " exact LegacyElementItem instances but found " + registeredLegacyCount);
        }
    }

    /** Retired element IDs are recovery-only: they are never material inputs or outputs of any loaded recipe. */
    private static void auditLegacyElementIsolation(RecipeManager manager, RegistryAccess registries,
                                                   List<String> failures) {
        for (Recipe<?> recipe : manager.getRecipes()) {
            try {
                rejectLegacyElementRecipe(recipe, registries);
            } catch (RuntimeException exception) {
                failures.add(recipe.getId() + ": " + exception.getMessage());
            }
        }
    }

    private static void rejectLegacyElementRecipe(Recipe<?> recipe, RegistryAccess registries) {
        List<ItemStack> legacyItems = BuiltInRegistries.ITEM.stream()
                .filter(item -> item.getClass() == LegacyElementItem.class)
                .map(ItemStack::new)
                .toList();
        if (legacyItems.isEmpty()) {
            return;
        }
        for (Ingredient ingredient : recipe.getIngredients()) {
            for (ItemStack alternative : ingredient.getItems()) {
                if (isLegacyElementItem(alternative)) {
                    throw new IllegalArgumentException("Legacy element recovery item cannot be consumed: "
                            + BuiltInRegistries.ITEM.getKey(alternative.getItem()));
                }
                ItemStack remainder = alternative.hasCraftingRemainingItem()
                        ? alternative.getCraftingRemainingItem() : ItemStack.EMPTY;
                if (isLegacyElementItem(remainder)) {
                    throw new IllegalArgumentException("Legacy element recovery item cannot be returned as an ingredient remainder: "
                            + BuiltInRegistries.ITEM.getKey(remainder.getItem()));
                }
            }
            for (ItemStack legacy : legacyItems) {
                if (ingredient.test(legacy)) {
                    throw new IllegalArgumentException("Legacy element recovery item cannot be consumed: "
                            + BuiltInRegistries.ITEM.getKey(legacy.getItem()));
                }
            }
        }
        ItemStack result = recipe.getResultItem(registries);
        if (isLegacyElementItem(result)) {
            throw new IllegalArgumentException("Legacy element recovery item cannot be produced: "
                    + BuiltInRegistries.ITEM.getKey(result.getItem()));
        }
        if (recipe instanceof KilnRecipe kiln && isLegacyElementItem(kiln.byproduct())) {
            ItemStack byproduct = kiln.byproduct();
            throw new IllegalArgumentException("Legacy element recovery item cannot be produced as a byproduct: "
                    + BuiltInRegistries.ITEM.getKey(byproduct.getItem()));
        }
    }

    private static boolean isLegacyElementItem(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem().getClass() == LegacyElementItem.class;
    }

    /** Prototypes stay inert: no loaded AstraTech recipe may consume or produce one. */
    private static void auditPrototypeIsolation(RecipeManager manager, RegistryAccess registries,
                                               List<String> failures) {
        var prototypeIds = MaterialProfiles.unprofiledPrototypes();
        for (var prototypeId : prototypeIds) {
            if (!BuiltInRegistries.ITEM.containsKey(prototypeId)) {
                failures.add(prototypeId + ": declared unprofiled prototype is not registered as an item");
            }
        }
        for (Recipe<?> recipe : manager.getRecipes().stream()
                .filter(MaterialRecipeAudit::isAstraTech).toList()) {
            List<Ingredient> ingredients = recipe.getIngredients();
            ItemStack result = recipe.getResultItem(registries);
            ItemStack byproduct = recipe instanceof KilnRecipe kiln ? kiln.byproduct() : ItemStack.EMPTY;
            for (var prototypeId : prototypeIds) {
                if (!BuiltInRegistries.ITEM.containsKey(prototypeId)) {
                    continue;
                }
                ItemStack prototype = new ItemStack(BuiltInRegistries.ITEM.get(prototypeId));
                boolean usedAsInput = ingredients.stream().anyMatch(ingredient -> ingredient.test(prototype));
                if (usedAsInput) {
                    failures.add(recipe.getId() + ": recipe uses unprofiled prototype " + prototypeId);
                }
                if (!result.isEmpty() && BuiltInRegistries.ITEM.getKey(result.getItem()).equals(prototypeId)) {
                    failures.add(recipe.getId() + ": recipe produces unprofiled prototype " + prototypeId);
                }
                if (!byproduct.isEmpty() && BuiltInRegistries.ITEM.getKey(byproduct.getItem()).equals(prototypeId)) {
                    failures.add(recipe.getId() + ": recipe produces unprofiled prototype " + prototypeId);
                }
            }
        }
    }

    private static boolean isAstraTech(Recipe<?> recipe) {
        return recipe.getId().getNamespace().equals("astratech");
    }

    private static void auditServer(MinecraftServer server) {
        RecipeManager manager = server.getRecipeManager();
        try {
            List<String> legacyFailures = new ArrayList<>();
            auditLegacyElementIsolation(manager, server.registryAccess(), legacyFailures);
            if (!legacyFailures.isEmpty()) {
                throw new IllegalStateException("AstraTech legacy element recovery isolation failed:\n"
                        + String.join("\n", legacyFailures));
            }
            List<String> prototypeFailures = new ArrayList<>();
            auditPrototypeIsolation(manager, server.registryAccess(), prototypeFailures);
            if (!prototypeFailures.isEmpty()) {
                throw new IllegalStateException("AstraTech unprofiled prototype isolation failed:\n"
                        + String.join("\n", prototypeFailures));
            }
            int quarantined = quarantineUncalibratedRecipes(manager);
            if (quarantined > 0) {
                LOGGER.warn("Disabled {} AstraTech kiln refining recipe(s) without explicit calibrated input identities",
                        quarantined);
            }
            int count = auditAll(manager, server.registryAccess());
            LOGGER.info("Audited all {} loaded AstraTech recipes for exact elemental mass conservation", count);
        } catch (RuntimeException exception) {
            // Reload has already installed its manager. Remove the entire namespace before propagating failure,
            // so a failed reload cannot leave a newly installed invalid processing recipe usable on the server.
            manager.replaceRecipes(manager.getRecipes().stream().filter(recipe -> !isAstraTech(recipe)).toList());
            LOGGER.error("All AstraTech recipes disabled after a failed elemental mass audit", exception);
            throw new IllegalStateException("AstraTech mass audit failed; all AstraTech recipes have been disabled", exception);
        }
    }

    /** Removes only kiln refining edges whose actual input alternatives have no explicit refining allowlist. */
    private static int quarantineUncalibratedRecipes(RecipeManager manager) {
        var recipes = manager.getRecipes();
        List<Recipe<?>> retained = recipes.stream()
                .filter(recipe -> !(recipe instanceof KilnRecipe kiln
                        && (!hasExplicitRefiningAlternatives(kiln.ingredient())
                        || !hasExplicitRefiningAlternatives(kiln.reductant())))).toList();
        int removed = recipes.size() - retained.size();
        if (removed > 0) {
            manager.replaceRecipes(retained);
        }
        return removed;
    }

    private static boolean hasExplicitRefiningAlternatives(Ingredient ingredient) {
        ItemStack[] alternatives = ingredient.getItems();
        if (ingredient.isEmpty() || alternatives.length == 0) {
            return false;
        }
        for (ItemStack alternative : alternatives) {
            if (!MaterialProfiles.isRefiningAllowed(alternative)) {
                return false;
            }
        }
        return true;
    }
}
