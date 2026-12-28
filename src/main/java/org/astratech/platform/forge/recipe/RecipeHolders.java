package org.astratech.platform.forge.recipe;

import java.util.List;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;

public final class RecipeHolders {
    private RecipeHolders() {
    }

    public static <T extends Recipe<?>> List<RecipeHolder<T>> all(RecipeManager manager, RecipeType<T> type) {
        return manager.getRecipes().stream().filter(recipe -> recipe.getType() == type)
                .map(recipe -> (T) recipe).map(RecipeHolder::of).toList();
    }
}
