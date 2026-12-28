package org.astratech.content.forming;

import java.util.Comparator;
import com.google.gson.JsonObject;
import net.minecraft.util.GsonHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;

/** Cold deformation only: every input element must be present in the single product stack. */
public record FormingRecipe(ResourceLocation id, Ingredient ingredient, int inputCount, ItemStack result, int strokes)
        implements Recipe<Container>, MassAuditableRecipe {
    public FormingRecipe(Ingredient ingredient, int inputCount, ItemStack result, int strokes) {
        this(new ResourceLocation("astratech", "unassigned_forming_recipe"), ingredient, inputCount, result, strokes);
    }

    public FormingRecipe {
        if (inputCount < 1 || inputCount > 64 || strokes < 1 || strokes > 256
                || result.isEmpty() || result.getCount() > result.getMaxStackSize()
                || !MaterialProfiles.isUnmodifiedFeed(result)) {
            throw new IllegalArgumentException("Invalid manual forming count, result components or strokes");
        }
        result = result.copy();
    }

    @Override
    public ResourceLocation getId() { return id; }

    @Override
    public ItemStack result() {
        return result.copy();
    }

    /** Also used for inserting a partial batch; arbitrary item components are never stripped by forming. */
    public boolean acceptsInput(ItemStack stack) {
        return !stack.isEmpty() && MaterialProfiles.isUnmodifiedFeed(stack) && ingredient.test(stack)
                && MaterialProfiles.find(stack).isPresent()
                && (!stack.hasCraftingRemainingItem() || stack.getCraftingRemainingItem().isEmpty());
    }

    /** Check the real inventory again immediately before charging work or committing a batch. */
    public boolean acceptsMaterials(ItemStack stack) {
        if (stack.getCount() < inputCount || !acceptsInput(stack)) {
            return false;
        }
        try {
            return MaterialProfiles.require(stack).times(inputCount)
                    .equals(MaterialProfiles.require(result).times(result.getCount()));
        } catch (IllegalArgumentException | ArithmeticException invalidMaterial) {
            return false;
        }
    }

    /** Compare complete saved definitions after reload, including changes to a referenced tag's alternatives. */
    CompoundTag workDefinition(RegistryAccess registries) {
        CompoundTag definition = new CompoundTag();
        definition.put("ingredient", net.minecraft.nbt.StringTag.valueOf(ingredient.toJson().toString()));
        definition.putInt("input_count", inputCount);
        definition.put("result", result.save(new CompoundTag()));
        definition.putInt("strokes", strokes);
        ListTag alternatives = new ListTag();
        java.util.Arrays.stream(ingredient.getItems())
                .sorted(Comparator.comparing(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()))
                .forEach(stack -> alternatives.add(stack.copyWithCount(1).save(new net.minecraft.nbt.CompoundTag())));
        definition.put("ResolvedInputs", alternatives);
        return definition;
    }

    @Override
    public boolean matches(Container input, Level level) {
        return input.getContainerSize() == 1 && acceptsMaterials(input.getItem(0));
    }

    @Override
    public ItemStack assemble(Container input, RegistryAccess registries) {
        return input.getContainerSize() == 1 && acceptsMaterials(input.getItem(0)) ? result.copy() : ItemStack.EMPTY;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess registries) {
        return result.copy();
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        return NonNullList.of(Ingredient.EMPTY, ingredient);
    }

    @Override
    public void audit(RegistryAccess registries) {
        MaterialRecipeAudit.requireConserved(
                MaterialRecipeAudit.ingredientWithoutRemainder(ingredient).times(inputCount),
                MaterialProfiles.require(result).times(result.getCount()));
        for (ItemStack alternative : ingredient.getItems()) {
            if (!acceptsMaterials(alternative.copyWithCount(inputCount))) {
                throw new IllegalArgumentException("Invalid manual forming ingredient components or material: " + alternative);
            }
        }
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return false;
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeType<?> getType() {
        return FormingContent.FORMING_RECIPE.get();
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return FormingContent.FORMING_SERIALIZER.get();
    }

    public static final class Serializer implements RecipeSerializer<FormingRecipe> {
        @Override
        public FormingRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new FormingRecipe(id, Ingredient.fromJson(GsonHelper.getAsJsonObject(json, "ingredient")),
                    GsonHelper.getAsInt(json, "input_count"),
                    net.minecraft.world.item.crafting.ShapedRecipe.itemStackFromJson(
                            GsonHelper.getAsJsonObject(json, "result")),
                    GsonHelper.getAsInt(json, "strokes"));
        }

        @Override
        public FormingRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new FormingRecipe(id, Ingredient.fromNetwork(buffer), buffer.readVarInt(),
                    buffer.readItem(), buffer.readVarInt());
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, FormingRecipe recipe) {
            recipe.ingredient().toNetwork(buffer);
            buffer.writeVarInt(recipe.inputCount());
            buffer.writeItem(recipe.result());
            buffer.writeVarInt(recipe.strokes());
        }
    }
}
