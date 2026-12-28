package org.astratech.integration;


import org.astratech.material.MaterialStackData;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import org.astratech.platform.forge.recipe.RecipeHolder;
import org.astratech.platform.forge.recipe.RecipeInput;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Audits declared conversion contracts, never arbitrary recipes or every member of a common tag. */
@EventBusSubscriber(modid = AstraTech.MOD_ID)
public final class MaterialInteropAudit {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<String> METALS = List.of("copper", "iron", "gold");

    private MaterialInteropAudit() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStarted(ServerStartedEvent event) {
        auditServer(event.getServer());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null && event.getPlayerList().getServer().overworld() != null) {
            auditServer(event.getPlayerList().getServer());
        }
    }

    /** Read-only audit for explicit vanilla storage-form recipes. Duplicate element conversions are not contracts. */
    public static List<ResourceLocation> audit(Level level) {
        List<String> failures = new ArrayList<>();
        List<ResourceLocation> checked = new ArrayList<>();
        // A datapack may remove a vanilla form. Only present, explicitly selected IDs are contracts.
        auditContracts(level, vanillaForms(), false, checked, failures);
        if (!failures.isEmpty()) {
            throw new IllegalStateException("AstraTech interop conservation audit failed:\n"
                    + String.join("\n", failures)
                    + "\nReview the named loaded recipe/datapack or KubeJS script, its counts, components and remainders; "
                    + "restore the declared conversion or explicitly review a new material calibration.");
        }
        return List.copyOf(checked);
    }

    /**
     * Executes one actual crafting/stonecutting operation without changing its input inventory.
     * These recipe types consume one item per occupied input slot, not the entire stack in that slot.
     * Every assembled output item and every returned stack is included; unknown contents fail closed.
     * Exposed for loaded-loop GameTests and deliberately malformed recipe fixtures.
     */
    public static Exchange evaluate(RecipeHolder<?> holder, RecipeInput input, Level level) {
        try {
            if (holder.value() instanceof CraftingRecipe crafting && input instanceof CraftingInput grid) {
                return evaluateRecipe(crafting, grid, level);
            }
            if (holder.value() instanceof StonecutterRecipe stonecutting && input instanceof SingleRecipeInput single) {
                return evaluateRecipe(stonecutting, single, level);
            }
            throw new IllegalArgumentException("Unsupported conversion/input type: " + holder.value().getType());
        } catch (RuntimeException exception) {
            throw new IllegalStateException(holder.id() + ": " + exception.getMessage(), exception);
        }
    }

    public record Exchange(ItemStack output, List<ItemStack> remainders,
                           MaterialComposition consumed, MaterialComposition produced) {
    }

    private static <I extends net.minecraft.world.Container> Exchange evaluateRecipe(Recipe<I> recipe, I input, Level level) {
        List<ItemStack> before = new ArrayList<>();
        MaterialComposition consumed = MaterialComposition.ZERO;
        for (int slot = 0; slot < input.getContainerSize(); slot++) {
            ItemStack stack = input.getItem(slot).copy();
            before.add(stack);
            consumed = consumed.plus(contents(stack.isEmpty() ? stack : stack.copyWithCount(1)));
        }
        require(!consumed.elements().isEmpty(), "A conversion must consume known material");
        require(recipe.matches(input, level), "Loaded recipe does not match the declared source and input counts");
        ItemStack output = recipe.assemble(input, level.registryAccess());
        require(!output.isEmpty(), "Loaded recipe assembled an empty output");
        List<ItemStack> remainders = recipe.getRemainingItems(input).stream().map(ItemStack::copy).toList();
        require(remainders.size() == input.getContainerSize(), "Remainder slots differ from the actual input slots");
        MaterialComposition produced = contents(output);
        for (ItemStack remainder : remainders) {
            produced = produced.plus(contents(remainder));
        }
        for (int slot = 0; slot < input.getContainerSize(); slot++) {
            require(ItemStack.matches(before.get(slot), input.getItem(slot)),
                    "Recipe mutated source inventory/components at slot " + slot);
        }
        require(consumed.equals(produced), "Elemental imbalance: consumed=" + consumed.elements()
                + ", output plus all remainders=" + produced.elements()
                + "; assembled=" + describe(output) + ", remainders=" + remainders);
        return new Exchange(output.copy(), remainders, consumed, produced);
    }

    private static void auditContracts(Level level, List<Contract> contracts, boolean required,
                                       List<ResourceLocation> checked, List<String> failures) {
        for (Contract contract : contracts) {
            var loaded = level.getRecipeManager().byKey(contract.id());
            if (loaded.isEmpty()) {
                if (required) {
                    failures.add(contract.id() + ": missing required conversion " + contract.description()
                            + (contract.id().getNamespace().equals("fromscratch")
                            ? "; the other fromscratch silicon bridge declares a two-way contract: restore its reverse "
                            + "(从零开始的科技发展: check server_scripts/10_material_interop.js)" : ""));
                }
                continue;
            }
            try {
                auditContract(contract, RecipeHolder.of(loaded.get()), level);
                checked.add(contract.id());
            } catch (RuntimeException exception) {
                failures.add(contract.id() + ": " + exception.getMessage());
            }
        }
    }

    // Item defaults may be rebound after recipes have built their example stacks.
    private static boolean matchesBare(ItemStack actual, ItemStack expected) {
        if (ItemStack.matches(actual, expected)) return true;
        if (actual.getCount() != expected.getCount() || !actual.is(expected.getItem())
                || !BuiltInRegistries.ITEM.getKey(expected.getItem()).getNamespace().equals("minecraft")) return false;
        ItemStack refreshed = actual.copy();
        return MaterialProfiles.isUnmodifiedFeed(refreshed) && MaterialProfiles.isUnmodifiedFeed(expected)
                && ItemStack.matches(refreshed, expected)
                && MaterialProfiles.require(actual).equals(MaterialProfiles.require(expected));
    }

    private static void auditContract(Contract contract, RecipeHolder<?> holder, Level level) {
        ItemStack source = registeredStack(contract.source());
        ItemStack expected = registeredStack(contract.target()).copyWithCount(contract.outputCount());
        require(contract.stonecutting() ? holder.value() instanceof StonecutterRecipe
                        : holder.value() instanceof CraftingRecipe,
                "Changed process type for " + contract.description());
        int ingredientCount = 0;
        for (Ingredient ingredient : holder.value().getIngredients()) {
            if (!ingredient.isEmpty()) {
                require(ingredient.isVanilla(), "Custom ingredient requires an explicit alternative review");
                ItemStack[] alternatives = ingredient.getItems();
                require(alternatives.length == 1 && matchesBare(alternatives[0], source),
                        "Ingredient must be the declared bare source " + contract.source()
                                + "; tags do not calibrate extra materials");
                ingredientCount++;
            }
        }
        require(ingredientCount == contract.inputCount(), "Changed input quantity: expected "
                + contract.inputCount() + " occupied ingredient slots, found " + ingredientCount);
        ItemStack advertised = holder.value().getResultItem(level.registryAccess());
        require(matchesBare(advertised, expected),
                "Changed advertised output count/item/components; expected " + describe(expected)
                        + ", found " + describe(advertised));
        Exchange exchange = evaluate(holder, contract.input(source), level);
        require(matchesBare(exchange.output(), expected),
                "Changed assembled output count/item/components; expected " + describe(expected)
                        + ", found " + describe(exchange.output()));
        require(exchange.remainders().stream().allMatch(ItemStack::isEmpty),
                "Bare-material conversion unexpectedly returns containers/byproducts");
        if (contract.guarded()) {
            auditActualComponents(contract, holder, source, level);
        }
    }

    private static void auditActualComponents(Contract contract, RecipeHolder<?> holder, ItemStack source, Level level) {
        ResourceLocation serializer = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
        Set<ResourceLocation> allowed = contract.stonecutting()
                ? Set.of(id("astratech:mass_stonecutting"))
                : Set.of(id("astratech:mass_shaped"), id("astratech:mass_shapeless"));
        require(allowed.contains(serializer), "Conversion requires a AstraTech serializer that checks actual input composition; found "
                + serializer);
        MaterialComposition canonical = known(source);
        TreeMap<String, Long> depleted = new TreeMap<>(canonical.elements());
        String first = depleted.firstKey();
        long mass = depleted.get(first);
        require(mass > 1, "Guard probe needs a source unit larger than one microgram");
        depleted.put(first, mass - 1);
        TreeMap<String, Long> substituted = new TreeMap<>(depleted);
        substituted.merge(first.equals("carbon") ? "oxygen" : "carbon", 1L, Math::addExact);
        TreeMap<String, Long> enriched = new TreeMap<>(canonical.elements());
        enriched.put(first, Math.addExact(mass, 1));
        for (MaterialComposition changed : List.of(new MaterialComposition(depleted),
                new MaterialComposition(substituted), new MaterialComposition(enriched), MaterialComposition.ZERO)) {
            ItemStack modified = source.copy();
            MaterialStackData.set(modified, MaterialComponents.COMPOSITION, changed);
            requireRejected(holder, contract.input(modified), level);
        }
        ItemStack explicitCanonical = source.copy();
        MaterialStackData.set(explicitCanonical, MaterialComponents.COMPOSITION, canonical);
        Exchange explicit = evaluate(holder, contract.input(explicitCanonical), level);
        require(explicit.consumed().equals(canonical) && explicit.remainders().stream().allMatch(ItemStack::isEmpty),
                "An equivalent explicit composition must remain usable without extra material");
    }

    private static void requireRejected(RecipeHolder<?> holder, RecipeInput input, Level level) {
        if (holder.value() instanceof CraftingRecipe crafting && input instanceof CraftingInput grid) {
            requireRejected(crafting, grid, level);
        } else if (holder.value() instanceof StonecutterRecipe stonecutting && input instanceof SingleRecipeInput single) {
            requireRejected(stonecutting, single, level);
        } else {
            throw new IllegalArgumentException("Cannot probe changed components for this recipe type");
        }
    }

    private static <I extends net.minecraft.world.Container> void requireRejected(Recipe<I> recipe, I input, Level level) {
        ItemStack before = input.getItem(0).copy();
        require(!recipe.matches(input, level), "Actual input with altered/unknown elemental components still matches: "
                + describe(before));
        require(recipe.assemble(input, level.registryAccess()).isEmpty(),
                "Direct assembly strips altered physical components and manufactures the default output from " + describe(before));
        require(ItemStack.matches(before, input.getItem(0)), "Rejected component probe mutated its source");
    }

    private static List<Contract> vanillaForms() {
        List<Contract> contracts = new ArrayList<>();
        for (String metal : METALS) {
            String block = "minecraft:" + metal + "_block";
            String ingot = "minecraft:" + metal + "_ingot";
            contracts.add(new Contract(id(block), ingot, block, 9, 1, false, false));
            String unpack = metal.equals("copper") ? ingot : ingot + "_from_" + metal + "_block";
            contracts.add(new Contract(id(unpack), block, ingot, 1, 9, false, false));
        }
        for (String metal : List.of("iron", "gold")) {
            String nugget = "minecraft:" + metal + "_nugget";
            String ingot = "minecraft:" + metal + "_ingot";
            contracts.add(new Contract(id(ingot + "_from_nuggets"), nugget, ingot, 9, 1, false, false));
            contracts.add(new Contract(id(nugget), ingot, nugget, 1, 9, false, false));
        }
        return contracts;
    }

    private static void auditServer(MinecraftServer server) {
        try {
            List<ResourceLocation> checked = audit(server.overworld());
            LOGGER.info("ASTRATECH_INTEROP_AUDIT_PASS: {} explicit loaded vanilla-form contracts: {}",
                    checked.size(), checked);
        } catch (RuntimeException exception) {
            // Reload already installed its recipes. Quarantine only the explicit contract IDs, not a mod namespace.
            List<Contract> contracts = new ArrayList<>(vanillaForms());
            Set<ResourceLocation> ids = contracts.stream().map(Contract::id).collect(Collectors.toSet());
            var manager = server.getRecipeManager();
            manager.replaceRecipes(manager.getRecipes().stream().filter(recipe -> !ids.contains(recipe.getId())).toList());
            LOGGER.error("Explicit interop conversion contracts disabled after failed audit; unrelated recipes are retained", exception);
            throw new IllegalStateException("AstraTech interop audit rejected loaded conversions; explicit contract IDs disabled: "
                    + exception.getMessage(), exception);
        }
    }

    private static MaterialComposition contents(ItemStack stack) {
        return stack.isEmpty() ? MaterialComposition.ZERO : known(stack).times(stack.getCount());
    }

    private static MaterialComposition known(ItemStack stack) {
        return MaterialProfiles.find(stack).orElseThrow(() -> new IllegalArgumentException(
                "Unknown physical contents for " + describe(stack) + "; register/review an explicit profile, never infer mass from a tag"));
    }

    private static ItemStack registeredStack(String itemId) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id(itemId))
                .orElseThrow(() -> new IllegalArgumentException("Missing declared material item " + itemId)));
    }

    private static String describe(ItemStack stack) {
        return stack.isEmpty() ? "empty" : stack.getCount() + "x " + BuiltInRegistries.ITEM.getKey(stack.getItem())
                + " components=" + stack.getTag();
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }

    private record Contract(ResourceLocation id, String source, String target, int inputCount, int outputCount,
                            boolean stonecutting, boolean guarded) {
        RecipeInput input(ItemStack unit) {
            if (stonecutting) {
                return new SingleRecipeInput(unit.copy());
            }
            List<ItemStack> slots = new ArrayList<>();
            for (int slot = 0; slot < inputCount; slot++) {
                slots.add(unit.copy());
            }
            int dimension = inputCount == 9 ? 3 : 1;
            return CraftingInput.of(dimension, dimension, slots);
        }

        String description() {
            return inputCount + "x " + source + " -> " + outputCount + "x " + target;
        }
    }
}
