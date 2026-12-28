package org.astratech.material;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/** External permanent campfire heat consumes no fuel item in this recipe's material ledger. */
public final class MassCampfireCookingRecipe extends CampfireCookingRecipe implements MassAuditableRecipe {
    public MassCampfireCookingRecipe(ResourceLocation id, String group, CookingBookCategory category, Ingredient ingredient,
                                     ItemStack result, float experience, int cookingTime) {
        super(id, group, category, ingredient, result.copy(), experience, cookingTime);
    }

    @Override
    public boolean matches(Container input, Level level) {
        return super.matches(input, level) && MassRecipeChecks.singleInputMatches(this, input, level.registryAccess());
    }

    @Override
    public ItemStack assemble(Container input, RegistryAccess registries) {
        return input.getContainerSize() == 1 && ingredient.test(input.getItem(0))
                && MassRecipeChecks.singleInputMatches(this, input, registries)
                ? super.assemble(input, registries) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess registries) {
        return super.getResultItem(registries).copy();
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return MaterialRecipeSerializers.MASS_CAMPFIRE_COOKING.get();
    }

    @Override
    public void audit(RegistryAccess registries) {
        if (getCookingTime() <= 0 || !Float.isFinite(getExperience()) || getExperience() < 0) {
            throw new IllegalArgumentException("Invalid campfire cooking time or experience");
        }
        MaterialRecipeAudit.auditSingleInput(this, registries);
    }

    public static final class Serializer implements RecipeSerializer<MassCampfireCookingRecipe> {
        private static final RecipeSerializer<CampfireCookingRecipe> VANILLA =
                RecipeSerializer.CAMPFIRE_COOKING_RECIPE;

        public Serializer() {
        }

        @Override
        public MassCampfireCookingRecipe fromJson(ResourceLocation id, com.google.gson.JsonObject json) {
            CampfireCookingRecipe recipe = VANILLA.fromJson(id, json);
            return new MassCampfireCookingRecipe(id, recipe.getGroup(), recipe.category(), recipe.getIngredients().get(0),
                    recipe.getResultItem(null), recipe.getExperience(), recipe.getCookingTime());
        }

        @Override
        public MassCampfireCookingRecipe fromNetwork(ResourceLocation id, net.minecraft.network.FriendlyByteBuf buffer) {
            CampfireCookingRecipe recipe = VANILLA.fromNetwork(id, buffer);
            return new MassCampfireCookingRecipe(id, recipe.getGroup(), recipe.category(), recipe.getIngredients().get(0),
                    recipe.getResultItem(null), recipe.getExperience(), recipe.getCookingTime());
        }

        @Override
        public void toNetwork(net.minecraft.network.FriendlyByteBuf buffer, MassCampfireCookingRecipe recipe) {
            VANILLA.toNetwork(buffer, recipe);
        }
    }
}
