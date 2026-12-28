package org.astratech.material;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.NonNullList;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;
import org.astratech.content.documentation.GuideBooks;

/** Uses the vanilla serializer's complete component-bearing result format. */
public final class MassShapelessRecipe extends ShapelessRecipe implements MassAuditableRecipe {
    public MassShapelessRecipe(ResourceLocation id, String group, CraftingBookCategory category, ItemStack result,
                               NonNullList<Ingredient> ingredients) {
        super(id, group, category, result.copy(), ingredients);
    }

    private MassShapelessRecipe(ShapelessRecipe source) {
        // The vanilla getter returns a stored result and does not require a live registry provider.
        this(source.getId(), source.getGroup(), source.category(), source.getResultItem(null), source.getIngredients());
    }

    @Override
    public boolean matches(net.minecraft.world.inventory.CraftingContainer input, Level level) {
        return super.matches(input, level) && MassRecipeChecks.craftingMatches(this, input, level.registryAccess());
    }

    @Override
    public ItemStack assemble(net.minecraft.world.inventory.CraftingContainer input, RegistryAccess registries) {
        return MassRecipeChecks.craftingMatches(this, input, registries)
                ? GuideBooks.forReader(super.assemble(input, registries)) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess registries) {
        return GuideBooks.forReader(super.getResultItem(registries).copy());
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return MaterialRecipeSerializers.MASS_SHAPELESS.get();
    }

    @Override
    public void audit(RegistryAccess registries) {
        MaterialRecipeAudit.auditCrafting(this, registries);
    }

    public static final class Serializer implements RecipeSerializer<MassShapelessRecipe> {
        private static final ShapelessRecipe.Serializer VANILLA = new ShapelessRecipe.Serializer();
        @Override
        public MassShapelessRecipe fromJson(ResourceLocation id, com.google.gson.JsonObject json) {
            return new MassShapelessRecipe(VANILLA.fromJson(id, json));
        }

        @Override
        public MassShapelessRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new MassShapelessRecipe(VANILLA.fromNetwork(id, buffer));
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, MassShapelessRecipe recipe) {
            VANILLA.toNetwork(buffer, recipe);
        }
    }
}
