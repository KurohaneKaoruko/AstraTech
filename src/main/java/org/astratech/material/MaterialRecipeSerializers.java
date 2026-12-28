package org.astratech.material;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.platform.forge.registry.DeferredHolder;
import org.astratech.platform.forge.registry.DeferredRegister;

/** Serializer IDs change; the standard crafting, stonecutting and campfire recipe types are retained. */
public final class MaterialRecipeSerializers {
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, "astratech");

    public static final DeferredHolder<RecipeSerializer<?>, MassShapedRecipe.Serializer> MASS_SHAPED =
            SERIALIZERS.register("mass_shaped", MassShapedRecipe.Serializer::new);
    public static final DeferredHolder<RecipeSerializer<?>, MassShapelessRecipe.Serializer> MASS_SHAPELESS =
            SERIALIZERS.register("mass_shapeless", MassShapelessRecipe.Serializer::new);
    public static final DeferredHolder<RecipeSerializer<?>, MassStonecutterRecipe.Serializer> MASS_STONECUTTING =
            SERIALIZERS.register("mass_stonecutting", MassStonecutterRecipe.Serializer::new);
    public static final DeferredHolder<RecipeSerializer<?>, MassCampfireCookingRecipe.Serializer> MASS_CAMPFIRE_COOKING =
            SERIALIZERS.register("mass_campfire_cooking", MassCampfireCookingRecipe.Serializer::new);
    private MaterialRecipeSerializers() {
    }

    public static void register(IEventBus bus) {
        SERIALIZERS.register(bus);
    }
}
