package org.astratech.content.kiln;

import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.core.NonNullList;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import org.astratech.registry.ModContent;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

public record KilnRecipe(ResourceLocation id, Ingredient ingredient, int inputCount, Ingredient reductant, int reductantCount,
                         ItemStack result, ItemStack byproduct, MaterialComposition emissions, int duration)
        implements Recipe<Container>, MassAuditableRecipe {
    public KilnRecipe(Ingredient ingredient, int inputCount, Ingredient reductant, int reductantCount,
                      ItemStack result, ItemStack byproduct, MaterialComposition emissions, int duration) {
        this(new ResourceLocation("astratech", "unassigned_kiln_recipe"), ingredient, inputCount, reductant,
                reductantCount, result, byproduct, emissions, duration);
    }

    public KilnRecipe {
        if (inputCount < 1 || inputCount > 64 || reductantCount < 1 || reductantCount > 64
                || duration < 20 || duration > 72000 || result.isEmpty() || byproduct.isEmpty()) {
            throw new IllegalArgumentException("Invalid kiln recipe count, result or duration");
        }
        result = result.copy();
        byproduct = byproduct.copy();
    }

    @Override
    public ResourceLocation getId() { return id; }

    @Override
    public ItemStack result() {
        return result.copy();
    }

    @Override
    public ItemStack byproduct() {
        return byproduct.copy();
    }

    @Override
    public boolean matches(Container input, Level level) {
        return input.getContainerSize() == 1 && input.getItem(0).getCount() >= inputCount
                && ingredient.test(input.getItem(0));
    }

    @Override
    public ItemStack assemble(Container input, RegistryAccess registries) {
        return result.copy();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return false;
    }

    @Override
    public ItemStack getResultItem(RegistryAccess registries) {
        return result.copy();
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        return NonNullList.of(Ingredient.EMPTY, ingredient, reductant);
    }

    /** Check the actual stacks, including composition overrides, immediately before committing a batch. */
    public boolean acceptsMaterials(ItemStack feed, ItemStack fuel) {
        if (feed.getCount() < inputCount || fuel.getCount() < reductantCount
                || !ingredient.test(feed) || !reductant.test(fuel)) {
            return false;
        }
        var feedMass = MaterialProfiles.find(feed);
        var fuelMass = MaterialProfiles.find(fuel);
        if (feedMass.isEmpty() || fuelMass.isEmpty()) {
            return false;
        }
        try {
            return feedMass.get().times(inputCount).plus(fuelMass.get().times(reductantCount)).equals(outputs());
        } catch (ArithmeticException invalidMass) {
            return false;
        }
    }

    private MaterialComposition outputs() {
        return MaterialProfiles.find(result).orElseThrow(() -> new IllegalStateException("Unmodelled kiln product"))
                .times(result.getCount())
                .plus(MaterialProfiles.find(byproduct).orElseThrow(() -> new IllegalStateException("Unmodelled kiln residue"))
                        .times(byproduct.getCount()))
                .plus(emissions);
    }

    @Override
    public void audit(RegistryAccess registries) {
        if (ingredient.getItems().length == 0 || reductant.getItems().length == 0) {
            throw new IllegalStateException("Kiln ingredient or reductant has no loaded alternatives");
        }
        for (ItemStack feed : ingredient.getItems()) {
            for (ItemStack fuel : reductant.getItems()) {
                if (!acceptsMaterials(feed.copyWithCount(inputCount), fuel.copyWithCount(reductantCount))) {
                    throw new IllegalStateException("Kiln recipe fails elemental mass balance for " + feed + " + " + fuel);
                }
            }
        }
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeType<?> getType() {
        return ModContent.KILN_RECIPE.get();
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ModContent.KILN_SERIALIZER.get();
    }

    public static final class Serializer implements RecipeSerializer<KilnRecipe> {
        @Override
        public KilnRecipe fromJson(ResourceLocation id, JsonObject json) {
            MaterialComposition emissions = MaterialComposition.CODEC
                    .parse(com.mojang.serialization.JsonOps.INSTANCE, json.get("emissions"))
                    .result().orElseThrow(() -> new IllegalArgumentException("Invalid kiln emission ledger"));
            return new KilnRecipe(id, Ingredient.fromJson(GsonHelper.getAsJsonObject(json, "ingredient")),
                    GsonHelper.getAsInt(json, "input_count"),
                    Ingredient.fromJson(GsonHelper.getAsJsonObject(json, "reductant")),
                    GsonHelper.getAsInt(json, "reductant_count"),
                    resultFromJson(GsonHelper.getAsJsonObject(json, "result")),
                    net.minecraft.world.item.crafting.ShapedRecipe.itemStackFromJson(GsonHelper.getAsJsonObject(json, "byproduct")),
                    emissions, GsonHelper.getAsInt(json, "duration"));
        }

        private static ItemStack resultFromJson(JsonObject json) {
            if (json.has("element") && json.has("micrograms")) {
                String element = GsonHelper.getAsString(json, "element");
                long mass = GsonHelper.getAsLong(json, "micrograms");
                return org.astratech.material.ImpurityMaterials.create(org.astratech.material.MaterialLedger.of(
                        org.astratech.material.MaterialLot.fixed(org.astratech.material.MaterialDefinitions.pureElement(element)), mass));
            }
            return net.minecraft.world.item.crafting.ShapedRecipe.itemStackFromJson(json);
        }

        @Override
        public KilnRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            return new KilnRecipe(id, Ingredient.fromNetwork(buffer), buffer.readVarInt(),
                    Ingredient.fromNetwork(buffer), buffer.readVarInt(), buffer.readItem(), buffer.readItem(),
                    MaterialComposition.STREAM_CODEC.decode(buffer), buffer.readVarInt());
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, KilnRecipe recipe) {
            recipe.ingredient().toNetwork(buffer);
            buffer.writeVarInt(recipe.inputCount());
            recipe.reductant().toNetwork(buffer);
            buffer.writeVarInt(recipe.reductantCount());
            buffer.writeItem(recipe.result());
            buffer.writeItem(recipe.byproduct());
            MaterialComposition.STREAM_CODEC.encode(buffer, recipe.emissions());
            buffer.writeVarInt(recipe.duration());
        }
    }
}
