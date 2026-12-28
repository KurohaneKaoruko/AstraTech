package org.astratech.platform.forge.registry;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.RegistryObject;

/** Small typed wrapper that keeps the registry declarations shared with the 1.21 line. */
public class DeferredHolder<R, T extends R> implements Supplier<T> {
    protected final RegistryObject<T> object;

    protected DeferredHolder(RegistryObject<T> object) {
        this.object = object;
    }

    @Override
    public T get() {
        return object.get();
    }

    public ResourceLocation getId() {
        return object.getId();
    }

    public boolean isPresent() {
        return object.isPresent();
    }

    public void ifPresent(Consumer<? super T> action) {
        object.ifPresent(action);
    }

    public Stream<T> stream() {
        return object.stream();
    }

    public Optional<Holder<T>> getHolder() {
        return object.getHolder();
    }

    public Optional<T> map(java.util.function.Function<? super T, T> mapper) {
        return object.map(mapper);
    }
}
