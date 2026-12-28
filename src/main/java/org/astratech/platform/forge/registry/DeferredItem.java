package org.astratech.platform.forge.registry;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.RegistryObject;

public final class DeferredItem<T extends Item> extends DeferredHolder<Item, T> implements net.minecraft.world.level.ItemLike {
    DeferredItem(RegistryObject<T> object) {
        super(object);
    }

    @Override
    public Item asItem() {
        return get();
    }

    public ItemStack toStack() {
        return new ItemStack(get());
    }

    public ItemStack toStack(int count) {
        return new ItemStack(get(), count);
    }
}
