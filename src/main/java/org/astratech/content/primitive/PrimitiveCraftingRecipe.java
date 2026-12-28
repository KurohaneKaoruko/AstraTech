package org.astratech.content.primitive;

import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MassRecipeChecks;
import org.astratech.material.MaterialRecipeAudit;

/** The ordinary mass-checked crafting contract, with the opening module's shared runtime guard. */
public final class PrimitiveCraftingRecipe extends ShapedRecipe implements MassAuditableRecipe {
    public PrimitiveCraftingRecipe(ShapedRecipe source) {
        super(source.getId(), source.getGroup(), source.category(), source.getRecipeWidth(), source.getRecipeHeight(),
                source.getIngredients(), source.getResultItem(null).copy(), source.showNotification());
    }

    @Override
    public boolean matches(CraftingContainer input, Level level) {
        return PrimitiveStartConfig.enabled() && acceptsInputs(input) && super.matches(input, level)
                && MassRecipeChecks.craftingMatches(this, input, level.registryAccess());
    }

    @Override
    public ItemStack assemble(CraftingContainer input, RegistryAccess registries) {
        return PrimitiveStartConfig.enabled() && acceptsInputs(input) && MassRecipeChecks.craftingMatches(this, input, registries)
                ? super.assemble(input, registries) : ItemStack.EMPTY;
    }

    private static boolean acceptsInputs(CraftingContainer input) {
        for (int slot = 0; slot < input.getContainerSize(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (!stack.isEmpty() && !org.astratech.material.MaterialProfiles.isUnmodifiedFeed(stack)) return false;
        }
        return true;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess registries) { return super.getResultItem(registries).copy(); }

    @Override
    public RecipeSerializer<?> getSerializer() { return PrimitiveStartContent.CRAFTING.get(); }

    @Override
    public void audit(RegistryAccess registries) { MaterialRecipeAudit.auditCrafting(this, registries); }

    public static final class Serializer implements RecipeSerializer<PrimitiveCraftingRecipe> {
        private static final ShapedRecipe.Serializer VANILLA = new ShapedRecipe.Serializer();

        @Override
        public PrimitiveCraftingRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new PrimitiveCraftingRecipe(VANILLA.fromJson(id, json));
        }

        @Override
        public PrimitiveCraftingRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new PrimitiveCraftingRecipe(VANILLA.fromNetwork(id, buffer));
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, PrimitiveCraftingRecipe recipe) { VANILLA.toNetwork(buffer, recipe); }
    }
}
