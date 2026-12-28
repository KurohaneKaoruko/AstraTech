package org.astratech.content.waterpurification;

import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;

/** Shared fail-closed save envelope and single-owner dismantling rules for the water module. */
public abstract class WaterMachineBlockEntity extends BlockEntity {
    private Tag quarantinedState;
    private boolean released;
    private boolean loading;
    private int updateDepth;
    private boolean deferredChange;

    protected WaterMachineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public abstract IItemHandler itemHandler();
    protected abstract CompoundTag writeState(RegistryAccess registries);
    protected abstract void readState(CompoundTag state, RegistryAccess registries);
    protected abstract void clearState();
    public abstract void interact(Player player, ItemStack held);
    public abstract void showStatus(Player player);

    public final boolean quarantined() {
        return quarantinedState != null;
    }

    protected final boolean available() {
        return !released && !loading && !quarantined() && !isRemoved() && level != null && !level.isClientSide
                && level.getBlockEntity(worldPosition) == this;
    }

    /** Defer neighbor notifications until all module-owned inventories in a transaction have been written. */
    protected final void beginUpdate() { updateDepth++; }

    protected final void endUpdate() {
        updateDepth--;
        if (updateDepth == 0 && deferredChange) {
            deferredChange = false;
            super.setChanged();
        }
    }

    @Override
    public void setChanged() {
        if (updateDepth > 0) deferredChange = true;
        else super.setChanged();
    }

    protected final boolean canUse(Player player) {
        return level != null && !level.isClientSide && player.level() == level && player.isAlive()
                && !player.isSpectator() && player.distanceToSqr(worldPosition.getX() + 0.5,
                        worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 64.0;
    }

    protected final void give(Player player, ItemStack stack) {
        if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) {
            player.drop(stack, false);
        }
    }

    protected final boolean showQuarantine(Player player) {
        if (quarantined()) {
            player.displayClientMessage(Component.translatable("message.astratech.water.quarantined"), true);
            return true;
        }
        return false;
    }

    /** No loose inventory drops accompany this one body; getDrops() suppresses ordinary loot. */
    public void recoverOnRemoval() {
        if (released || level == null || level.isClientSide) {
            return;
        }
        ItemStack body = new ItemStack(getBlockState().getBlock());
        saveToItem(body);
        released = true;
        clearState();
        setChanged();
        Block.popResource(level, worldPosition, body);
    }

    protected final boolean beginSourceRecovery() {
        if (released || level == null || level.isClientSide) {
            return false;
        }
        released = true;
        return true;
    }

    protected final void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        if (quarantinedState != null) {
            tag.put("WaterState", quarantinedState.copy());
        } else {
            CompoundTag state = writeState(registries);
            state.putInt("Version", 1);
            tag.put("WaterState", state);
        }
    }

    protected final void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        loading = true;
        beginUpdate();
        Tag raw = tag.get("WaterState");
        try {
            clearState();
            quarantinedState = null;
            released = false;
            if (!(raw instanceof CompoundTag state) || !state.contains("Version", Tag.TAG_INT)
                    || state.getInt("Version") != 1) {
                throw new IllegalArgumentException("Unknown or missing water machine save version");
            }
            readState(state, registries);
        } catch (RuntimeException invalid) {
            clearState();
            // Keep the complete original payload, never a partial Codec/ItemStackHandler decode.
            quarantinedState = raw == null ? tag.copy() : raw.copy();
        } finally {
            loading = false;
            endUpdate();
        }
    }

    protected static void requireFields(CompoundTag state, String... fields) {
        for (String field : fields) {
            if (!state.contains(field)) {
                throw new IllegalArgumentException("Missing water machine field " + field);
            }
        }
    }

    protected static void requireOnlyFields(CompoundTag state, String... fields) {
        java.util.Set<String> allowed = java.util.Set.of(fields);
        if (!allowed.containsAll(state.getAllKeys())) throw new IllegalArgumentException("Unknown water state field");
    }
}
