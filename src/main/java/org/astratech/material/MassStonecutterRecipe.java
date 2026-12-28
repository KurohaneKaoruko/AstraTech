package org.astratech.material;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.Level;

/** Remains a vanilla stonecutting recipe type, including its selectable menu entry. */
public final class MassStonecutterRecipe extends StonecutterRecipe implements MassAuditableRecipe {
    public MassStonecutterRecipe(ResourceLocation id, String group, Ingredient ingredient, ItemStack result) {
        super(id, group, ingredient, result.copy());
    }

    @Override
    public boolean matches(Container input, Level level) {
        return input.getContainerSize() == 1 && !input.getItem(0).hasTag() && super.matches(input, level)
                && MassRecipeChecks.singleInputMatches(this, input, level.registryAccess());
    }

    @Override
    public ItemStack assemble(Container input, RegistryAccess registries) {
        return input.getContainerSize() == 1 && !input.getItem(0).hasTag() && ingredient.test(input.getItem(0))
                && MassRecipeChecks.singleInputMatches(this, input, registries)
                ? super.assemble(input, registries) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess registries) {
        return super.getResultItem(registries).copy();
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return MaterialRecipeSerializers.MASS_STONECUTTING.get();
    }

    @Override
    public void audit(RegistryAccess registries) {
        MaterialRecipeAudit.auditSingleInput(this, registries);
    }

    public static final class Serializer implements RecipeSerializer<MassStonecutterRecipe> {
        private static final RecipeSerializer<StonecutterRecipe> VANILLA = RecipeSerializer.STONECUTTER;

        public Serializer() {
        }

        @Override
        public MassStonecutterRecipe fromJson(ResourceLocation id, com.google.gson.JsonObject json) {
            StonecutterRecipe recipe = VANILLA.fromJson(id, json);
            return new MassStonecutterRecipe(id, recipe.getGroup(), recipe.getIngredients().get(0), recipe.getResultItem(null));
        }

        @Override
        public MassStonecutterRecipe fromNetwork(ResourceLocation id, net.minecraft.network.FriendlyByteBuf buffer) {
            StonecutterRecipe recipe = VANILLA.fromNetwork(id, buffer);
            return new MassStonecutterRecipe(id, recipe.getGroup(), recipe.getIngredients().get(0), recipe.getResultItem(null));
        }

        @Override
        public void toNetwork(net.minecraft.network.FriendlyByteBuf buffer, MassStonecutterRecipe recipe) {
            VANILLA.toNetwork(buffer, recipe);
        }
    }
}
