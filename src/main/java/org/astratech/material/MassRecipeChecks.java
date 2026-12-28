package org.astratech.material;

import net.minecraft.core.RegistryAccess;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;

/** Runtime checks use actual components and one consumed item per occupied crafting/input slot. */
public final class MassRecipeChecks {
    private MassRecipeChecks() {
    }

    public static boolean craftingMatches(CraftingRecipe recipe,
                                          net.minecraft.world.inventory.CraftingContainer input,
                                          RegistryAccess registries) {
        try {
            MaterialComposition consumed = MaterialComposition.ZERO;
            for (int slot = 0; slot < input.getContainerSize(); slot++) {
                ItemStack stack = input.getItem(slot);
                if (!stack.isEmpty()) {
                    consumed = consumed.plus(MaterialProfiles.require(stack));
                }
            }
            MaterialComposition produced = stackMass(recipe.getResultItem(registries));
            for (ItemStack remainder : recipe.getRemainingItems(input)) {
                if (!remainder.isEmpty()) {
                    produced = produced.plus(stackMass(remainder));
                }
            }
            return !consumed.elements().isEmpty() && consumed.equals(produced);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return false;
        }
    }

    /** Stonecutters and campfires consume one unit and cannot return a crafting container. */
    public static boolean singleInputMatches(Recipe<?> recipe, Container input,
                                             RegistryAccess registries) {
        try {
            if (input.getContainerSize() != 1) return false;
            ItemStack stack = input.getItem(0);
            if (stack.isEmpty() || (stack.hasCraftingRemainingItem() && !stack.getCraftingRemainingItem().isEmpty())) {
                return false;
            }
            return MaterialProfiles.require(stack).equals(stackMass(recipe.getResultItem(registries)));
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return false;
        }
    }

    public static void auditSingleInputRecipe(Recipe<?> recipe, RegistryAccess registries) {
        if (recipe.getIngredients().size() != 1) {
            throw new IllegalArgumentException("A single-input process requires exactly one ingredient");
        }
        MaterialComposition consumed = MaterialRecipeAudit.ingredientWithoutRemainder(recipe.getIngredients().get(0));
        MaterialRecipeAudit.requireConserved(consumed, stackMass(recipe.getResultItem(registries)));
    }

    /** Output/remainder stacks use their full count. Empty physical stacks must be handled by the caller. */
    public static MaterialComposition stackMass(ItemStack stack) {
        return MaterialProfiles.require(stack).times(stack.getCount());
    }
}
