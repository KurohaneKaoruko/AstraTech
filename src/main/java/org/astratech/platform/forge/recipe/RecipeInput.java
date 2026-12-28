package org.astratech.platform.forge.recipe;

import net.minecraft.world.Container;

/** Common recipe-input surface used by post-1.20 recipe adapters. */
public interface RecipeInput extends Container {
    default int size() {
        return getContainerSize();
    }
}
