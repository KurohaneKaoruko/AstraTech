package org.astratech.platform.forge.capability;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;

/** Forge 1.20.1 attachment bridge for the later registerBlockEntity capability API. */
public final class ForgeBlockEntityCapabilities {
    private static final ResourceLocation ATTACHMENT_ID =
            new ResourceLocation("astratech", "machine_capabilities");
    private static final List<Binding<?, ?>> BINDINGS = new CopyOnWriteArrayList<>();

    private ForgeBlockEntityCapabilities() {
    }

    public static <E extends BlockEntity, C> void register(
            Capability<C> capability,
            BlockEntityType<E> type,
            BiFunction<? super E, Direction, ? extends C> provider) {
        register(capability, () -> type, provider);
    }

    /**
     * Registers a binding without resolving a RegistryObject during RegisterCapabilitiesEvent.
     * Forge fires that event before LOAD_REGISTRIES, so the holder is resolved only when a real
     * block entity is attached after registries have been populated.
     */
    public static <E extends BlockEntity, C> void register(
            Capability<C> capability,
            Supplier<? extends BlockEntityType<E>> type,
            BiFunction<? super E, Direction, ? extends C> provider) {
        BINDINGS.add(new Binding<>(Objects.requireNonNull(type), Objects.requireNonNull(capability),
                Objects.requireNonNull(provider)));
    }

    public static void attach(AttachCapabilitiesEvent<BlockEntity> event) {
        BlockEntity entity = event.getObject();
        List<AttachedBinding<?>> attached = new ArrayList<>();
        for (Binding<?, ?> binding : BINDINGS) {
            if (binding.type.get() == entity.getType()) attached.add(binding.attach(entity));
        }
        if (attached.isEmpty()) return;

        ICapabilityProvider provider = new ICapabilityProvider() {
            @Override
            public <T> LazyOptional<T> getCapability(Capability<T> requested, Direction side) {
                for (AttachedBinding<?> binding : attached) {
                    if (binding.capability == requested) return binding.optional(side).cast();
                }
                return LazyOptional.empty();
            }
        };
        event.addCapability(ATTACHMENT_ID, provider);
        event.addListener(() -> attached.forEach(AttachedBinding::invalidate));
    }

    private static final class Binding<E extends BlockEntity, C> {
        private final Supplier<? extends BlockEntityType<E>> type;
        private final Capability<C> capability;
        private final BiFunction<? super E, Direction, ? extends C> provider;

        private Binding(Supplier<? extends BlockEntityType<E>> type, Capability<C> capability,
                        BiFunction<? super E, Direction, ? extends C> provider) {
            this.type = type;
            this.capability = capability;
            this.provider = provider;
        }

        @SuppressWarnings("unchecked")
        private AttachedBinding<C> attach(BlockEntity entity) {
            return new AttachedBinding<>(capability, (side) -> provider.apply((E) entity, side));
        }
    }

    @FunctionalInterface
    private interface SideProvider<C> {
        C get(Direction side);
    }

    private static final class AttachedBinding<C> {
        private final Capability<C> capability;
        private final SideProvider<C> provider;
        private final LazyOptional<C>[] sides;

        @SuppressWarnings("unchecked")
        private AttachedBinding(Capability<C> capability, SideProvider<C> provider) {
            this.capability = capability;
            this.provider = provider;
            this.sides = (LazyOptional<C>[]) new LazyOptional<?>[7];
        }

        private synchronized LazyOptional<C> optional(Direction side) {
            int index = side == null ? 0 : side.ordinal() + 1;
            LazyOptional<C> optional = sides[index];
            if (optional != null) return optional;

            C value = provider.get(side);
            if (value == null) return LazyOptional.empty();

            optional = LazyOptional.of(() -> value);
            sides[index] = optional;
            return optional;
        }

        private void invalidate() {
            LazyOptional<C>[] invalidated;
            synchronized (this) {
                invalidated = sides.clone();
                java.util.Arrays.fill(sides, null);
            }
            for (LazyOptional<C> side : invalidated) {
                if (side != null) side.invalidate();
            }
        }
    }
}
