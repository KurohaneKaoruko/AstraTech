package org.astratech.platform.forge.recipe;

import java.util.List;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;

public final class CraftingInput extends SimpleContainer implements CraftingContainer, RecipeInput {
    private final int width;
    private final int height;

    private CraftingInput(int width, int height, List<ItemStack> items) {
        super(items.toArray(ItemStack[]::new));
        if (width < 1 || height < 1 || width * height != items.size()) {
            throw new IllegalArgumentException("Crafting input dimensions do not match its inventory");
        }
        this.width = width;
        this.height = height;
    }

    public static CraftingInput of(int width, int height, List<ItemStack> items) {
        return new CraftingInput(width, height, items);
    }

    @Override
    public int getWidth() {
        return width;
    }

    @Override
    public int getHeight() {
        return height;
    }

    public List<ItemStack> getItems() {
        return java.util.stream.IntStream.range(0, getContainerSize()).mapToObj(this::getItem).toList();
    }
}
