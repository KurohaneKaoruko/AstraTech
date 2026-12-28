package org.astratech.platform.forge.recipe;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

public final class SingleRecipeInput extends SimpleContainer implements RecipeInput {
    public SingleRecipeInput(ItemStack item) {
        super(item);
    }

    public ItemStack item() {
        return getItem(0);
    }
}
