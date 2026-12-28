package org.astratech.platform.forge.block.entity;

import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

/** Restores registry-aware block-entity hooks for the current target API. */
public abstract class BlockEntity extends net.minecraft.world.level.block.entity.BlockEntity {
    protected BlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type,
                          net.minecraft.core.BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    protected final void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        saveAdditional(tag, level == null ? RegistryAccess.EMPTY : level.registryAccess());
    }

    @Override
    public final void load(CompoundTag tag) {
        tag = org.astratech.platform.forge.registry.LegacyPayloads.read(tag);
        super.load(tag);
        loadAdditional(tag, level == null ? RegistryAccess.EMPTY : level.registryAccess());
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
    }

    /** Test and migration bridge for callers that need to exercise only the custom payload. */
    public final void loadCustomOnly(CompoundTag tag, RegistryAccess registries) {
        loadAdditional(org.astratech.platform.forge.registry.LegacyPayloads.read(tag), registries == null ? RegistryAccess.EMPTY : registries);
    }

    /** Registry-aware overload retained for the cross-version test surface. */
    public final CompoundTag saveWithoutMetadata(RegistryAccess registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries == null ? RegistryAccess.EMPTY : registries);
        return tag;
    }

    /** Registry-aware overload retained for the cross-version test surface. */
    public final CompoundTag saveWithFullMetadata(RegistryAccess ignoredRegistries) {
        return saveWithFullMetadata();
    }

    protected final void invalidateCapabilities(net.minecraft.core.BlockPos ignoredPosition) {
        invalidateCaps();
        reviveCaps();
    }
}
