package org.astratech.material;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;

/** Vanilla shaped format and placement, with an additional elemental equality check at matching time. */
public final class MassShapedRecipe extends ShapedRecipe implements MassAuditableRecipe {
    public MassShapedRecipe(ResourceLocation id, String group, CraftingBookCategory category, int width, int height,
                            NonNullList<Ingredient> ingredients, ItemStack result, boolean showNotification) {
        super(id, group, category, width, height, ingredients, result.copy(), showNotification);
    }

    private MassShapedRecipe(ShapedRecipe source) {
        // Vanilla's static result getter does not consult its lookup argument, including during decoding.
        this(source.getId(), source.getGroup(), source.category(), source.getRecipeWidth(), source.getRecipeHeight(),
                source.getIngredients(), source.getResultItem(null), source.showNotification());
    }

    @Override
    public boolean matches(net.minecraft.world.inventory.CraftingContainer input, Level level) {
        return super.matches(input, level) && MassRecipeChecks.craftingMatches(this, input, level.registryAccess());
    }

    @Override
    public ItemStack assemble(net.minecraft.world.inventory.CraftingContainer input, RegistryAccess registries) {
        return MassRecipeChecks.craftingMatches(this, input, registries) ? super.assemble(input, registries) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess registries) {
        return super.getResultItem(registries).copy();
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return MaterialRecipeSerializers.MASS_SHAPED.get();
    }

    @Override
    public void audit(RegistryAccess registries) {
        MaterialRecipeAudit.auditCrafting(this, registries);
    }

    public static final class Serializer implements RecipeSerializer<MassShapedRecipe> {
        private static final ShapedRecipe.Serializer VANILLA = new ShapedRecipe.Serializer();
        @Override
        public MassShapedRecipe fromJson(ResourceLocation id, com.google.gson.JsonObject json) {
            return new MassShapedRecipe(VANILLA.fromJson(id, json));
        }

        @Override
        public MassShapedRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new MassShapedRecipe(VANILLA.fromNetwork(id, buffer));
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, MassShapedRecipe recipe) {
            VANILLA.toNetwork(buffer, recipe);
        }
    }
}
