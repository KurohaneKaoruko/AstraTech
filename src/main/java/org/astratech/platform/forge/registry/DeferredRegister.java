package org.astratech.platform.forge.registry;

import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.RegistryObject;

/** Typed registration helpers for Forge 1.20.1. */
public class DeferredRegister<R> {
    protected final net.minecraftforge.registries.DeferredRegister<R> delegate;

    protected DeferredRegister(net.minecraftforge.registries.DeferredRegister<R> delegate) {
        this.delegate = delegate;
    }

    public static <R> DeferredRegister<R> create(ResourceKey<? extends Registry<R>> registry, String modId) {
        return new DeferredRegister<>(net.minecraftforge.registries.DeferredRegister.create(registry, modId));
    }

    public static Blocks createBlocks(String modId) {
        return new Blocks(net.minecraftforge.registries.DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK, modId));
    }

    public static Items createItems(String modId) {
        return new Items(net.minecraftforge.registries.DeferredRegister.create(net.minecraft.core.registries.Registries.ITEM, modId));
    }

    public <T extends R> DeferredHolder<R, T> register(String name, Supplier<? extends T> supplier) {
        return new DeferredHolder<>(delegate.register(name, supplier));
    }

    public void register(IEventBus bus) {
        delegate.register(bus);
    }

    public static final class Blocks extends DeferredRegister<Block> {
        private Blocks(net.minecraftforge.registries.DeferredRegister<Block> delegate) {
            super(delegate);
        }

        @Override
        public <T extends Block> DeferredBlock<T> register(String name, Supplier<? extends T> supplier) {
            return new DeferredBlock<>(delegate.register(name, supplier));
        }

        public DeferredBlock<Block> registerSimpleBlock(String name, BlockBehaviour.Properties properties) {
            return register(name, () -> new Block(properties));
        }
    }

    public static final class Items extends DeferredRegister<Item> {
        private Items(net.minecraftforge.registries.DeferredRegister<Item> delegate) {
            super(delegate);
        }

        @Override
        public <T extends Item> DeferredItem<T> register(String name, Supplier<? extends T> supplier) {
            return new DeferredItem<>(delegate.register(name, supplier));
        }

        public DeferredItem<Item> registerSimpleItem(String name) {
            return register(name, () -> new Item(new Item.Properties()));
        }

        public DeferredItem<BlockItem> registerSimpleBlockItem(DeferredBlock<? extends Block> block) {
            return register(block.getId().getPath(), () -> new BlockItem(block.get(), new Item.Properties()));
        }
    }
}
