package org.astratech.content.chemistry;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.ProcessingBatch;

/** Three role-specific inputs, six output slots, no material or energy consumed before atomic completion. */
public final class LimeVesselBlockEntity extends BlockEntity {
    public static final int OUTPUT_START = 3;
    public static final int SLOTS = 9;
    private final ProcessingBatch batch = new ProcessingBatch();
    private boolean released;
    private Tag quarantine;
    private MaterialProcessRuntime.Result result = MaterialProcessRuntime.Result.IDLE;
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot < OUTPUT_START && LimeVesselProcess.accepts(slot, stack);
        }
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private final IItemHandler automation = new IItemHandler() {
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot).copy(); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return available() && slot < OUTPUT_START ? inventory.insertItem(slot, stack, simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return available() && slot >= OUTPUT_START ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return available() && inventory.isItemValid(slot, stack);
        }
    };

    public LimeVesselBlockEntity(BlockPos pos, BlockState state) {
        super(ChemistryContent.LIME_VESSEL_ENTITY.get(), pos, state);
    }

    public IItemHandler automationInventory() { return automation; }
    public int progress() { return batch.progress(); }
    public int duration() { return batch.duration(); }
    public MaterialProcessRuntime.Result result() { return result; }
    public boolean quarantined() { return quarantine != null; }

    private boolean available() {
        return !released && quarantine == null && !isRemoved() && level instanceof ServerLevel
                && level.getBlockEntity(worldPosition) == this;
    }

    public void processTick() {
        if (!available()) return;
        try {
            LimeVesselProcess.Plan plan = LimeVesselProcess.prepare(List.of(inventory.getStackInSlot(0),
                    inventory.getStackInSlot(1), inventory.getStackInSlot(2)));
            if (plan == null) {
                if (batch.activeRecipe() != null || result != MaterialProcessRuntime.Result.IDLE) setChanged();
                batch.cancel();
                result = MaterialProcessRuntime.Result.IDLE;
                return;
            }
            boolean[] outputSlots = new boolean[SLOTS];
            java.util.Arrays.fill(outputSlots, OUTPUT_START, SLOTS, true);
            result = MaterialProcessRuntime.tick((ServerLevel) level, worldPosition, plan.definition(), batch,
                    inventory, plan.inputs(), plan.products(), plan.snapshot(), true, true, outputSlots);
            setChanged();
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            batch.cancel();
            result = MaterialProcessRuntime.Result.INVALID_INPUT;
            setChanged();
        }
    }

    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || player.level() != level || player.isSpectator()
                || !player.isAlive() || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (available()) {
            if (held.isEmpty()) {
                // Ordinary empty hand collects products; sneaking also cancels and recovers unconsumed inputs.
                int start = player.isShiftKeyDown() ? 0 : OUTPUT_START;
                if (start == 0) batch.cancel();
                for (int slot = start; slot < SLOTS; slot++) {
                    ItemStack recovered = inventory.extractItem(slot, 64, false);
                    if (!recovered.isEmpty() && !player.addItem(recovered) && !recovered.isEmpty()) {
                        player.drop(recovered, false);
                    }
                }
            } else {
                for (int slot = 0; slot < OUTPUT_START; slot++) {
                    ItemStack remainder = automation.insertItem(slot, held.copy(), false);
                    int inserted = held.getCount() - remainder.getCount();
                    if (inserted > 0) {
                        held.shrink(inserted);
                        break;
                    }
                }
            }
        }
        String status = quarantine != null ? "quarantined"
                : result == MaterialProcessRuntime.Result.IDLE ? "needs_feed"
                : result.name().toLowerCase(java.util.Locale.ROOT);
        player.displayClientMessage(Component.translatable("message.astratech.lime_vessel.status",
                Component.translatable("message.astratech.lime_vessel." + status), progress(), duration()), true);
    }

    public void recoverOnRemoval() {
        if (released || !(level instanceof ServerLevel)) return;
        ItemStack body = new ItemStack(getBlockState().getBlock());
        saveToItem(body);
        released = true;
        batch.cancel();
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        Block.popResource(level, worldPosition, body);
        setChanged();
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        if (quarantine != null) tag.put("LimeState", quarantine.copy());
        else {
            CompoundTag state = new CompoundTag();
            state.putInt("Version", 1);
            state.put("Inventory", inventory.serializeNBT());
            state.put("Batch", batch.save(registries));
            tag.put("LimeState", state);
        }
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        released = false;
        quarantine = null;
        batch.cancel();
        result = MaterialProcessRuntime.Result.IDLE;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        Tag raw = tag.get("LimeState");
        if (raw == null) return; // An earlier inert block item has no saved processing state.
        try {
            if (!(raw instanceof CompoundTag state) || !state.contains("Version", Tag.TAG_INT)
                    || state.getInt("Version") != 1 || !state.getAllKeys().equals(java.util.Set.of("Version", "Inventory", "Batch"))
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("Batch", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Unknown lime vessel state");
            }
            CompoundTag stored = state.getCompound("Inventory");
            if (!stored.contains("Size", Tag.TAG_INT) || stored.getInt("Size") != SLOTS
                    || !stored.contains("Items", Tag.TAG_LIST)) throw new IllegalArgumentException("Invalid inventory");
            ListTag items = stored.getList("Items", Tag.TAG_COMPOUND);
            if (items.size() != ((ListTag) stored.get("Items")).size() || items.size() > SLOTS) {
                throw new IllegalArgumentException("Invalid inventory entries");
            }
            ItemStack[] decoded = new ItemStack[SLOTS];
            java.util.Arrays.fill(decoded, ItemStack.EMPTY);
            for (int index = 0; index < items.size(); index++) {
                CompoundTag entry = items.getCompound(index);
                int slot = entry.getInt("Slot");
                if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                    throw new IllegalArgumentException("Invalid or duplicate slot");
                }
                ItemStack stack = ItemStack.of(entry);
                if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()
                        || slot < OUTPUT_START && !LimeVesselProcess.accepts(slot, stack)) {
                    throw new IllegalArgumentException("Invalid saved feed or stack count");
                }
                decoded[slot] = stack;
            }
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            batch.load(state.getCompound("Batch"), registries);
        } catch (RuntimeException invalid) {
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
            batch.cancel();
            quarantine = raw.copy(); // No partially decoded inventory can escape beside this original payload.
        }
    }
}
