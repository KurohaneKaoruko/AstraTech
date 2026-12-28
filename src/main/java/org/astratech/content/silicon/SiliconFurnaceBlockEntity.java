package org.astratech.content.silicon;

import java.util.Arrays;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingStructure;

/** Electric heat pays only for real progress; feed, captured gas and all tails commit together. */
public final class SiliconFurnaceBlockEntity extends BlockEntity implements MenuProvider {
    public static final int OUTPUT_START = 2;
    public static final int SLOTS = 8;
    public static final int CAPACITY = 32_000;
    public static final int MAX_RECEIVE = 512;
    private static final Set<String> LEGACY_FIELDS = Set.of("Version", "Energy", "Inventory", "Batch");
    private static final Set<String> STATE_FIELDS = Set.of("Version", "Energy", "Inventory", "Batch", "LastProcessTick");
    private final ProcessingBatch batch = new ProcessingBatch();
    private MaterialProcessRuntime.Result result = MaterialProcessRuntime.Result.IDLE;
    private int energy;
    private boolean released;
    private boolean committing;
    private Tag quarantine;
    private long lastProcessTick = Long.MIN_VALUE;
    private int plannedMoles;
    private boolean suppressChanged;
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot < OUTPUT_START && SiliconReductionProcess.accepts(slot, stack);
        }
        @Override protected void onContentsChanged(int slot) {
            if (!suppressChanged) setChanged();
        }
    };
    private final IItemHandler items = new IItemHandler() {
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) {
            return available() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return available() && inventory.isItemValid(slot, stack);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!available() || slot < 0 || slot >= OUTPUT_START || stack.isEmpty()) return stack;
            return inventory.insertItem(slot, simulate ? stack : stack.copy(), simulate);
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return available() && amount > 0 && slot >= OUTPUT_START && slot < SLOTS
                    ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
    };
    /** Menu mutations pass through the same live-instance gate as automation. */
    private final IItemHandlerModifiable playerItems = new IItemHandlerModifiable() {
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) { return items.getStackInSlot(slot); }
        @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return available() && inventory.isItemValid(slot, stack);
        }
        @Override public void setStackInSlot(int slot, ItemStack stack) {
            if (!available()) return;
            ItemStack previous = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && (stack.getCount() > Math.min(stack.getMaxStackSize(), getSlotLimit(slot))
                    || slot < OUTPUT_START && !SiliconReductionProcess.accepts(slot, stack)
                    || slot >= OUTPUT_START && (!ItemStack.isSameItemSameTags(previous, stack)
                            || stack.getCount() > previous.getCount()))) return;
            if (slot < OUTPUT_START && (stack.getCount() < previous.getCount()
                    || !ItemStack.isSameItemSameTags(previous, stack))) batch.cancel();
            inventory.setStackInSlot(slot, stack.copy());
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return items.insertItem(slot, stack, simulate);
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (!available() || amount <= 0 || slot < 0 || slot >= SLOTS) return ItemStack.EMPTY;
            ItemStack extracted = inventory.extractItem(slot, amount, simulate);
            if (!simulate && slot < OUTPUT_START && !extracted.isEmpty()) batch.cancel();
            return extracted;
        }
    };
    private final IEnergyStorage power = new IEnergyStorage() {
        @Override public int receiveEnergy(int maximum, boolean simulate) {
            if (!available() || maximum <= 0) return 0;
            int received = Math.min(Math.min(MAX_RECEIVE, maximum), CAPACITY - energy);
            if (!simulate && received > 0) { energy += received; setChanged(); }
            return received;
        }
        @Override public int extractEnergy(int maximum, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return available() ? energy : 0; }
        @Override public int getMaxEnergyStored() { return CAPACITY; }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return available(); }
    };

    public SiliconFurnaceBlockEntity(BlockPos pos, BlockState state) { super(SiliconContent.ENTITY.get(), pos, state); }
    public IItemHandler items() { return items; }
    public IItemHandlerModifiable playerInventory() { return playerItems; }
    @Override public Component getDisplayName() {
        return Component.translatable("block.astratech.silicon_reduction_furnace");
    }
    @Override public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new SiliconFurnaceMenu(id, playerInventory, this);
    }
    public IEnergyStorage energyStorage() { return power; }
    public int progress() { return batch.progress(); }
    int plannedMoles() { return available() && batch.activeRecipe() != null ? plannedMoles : 0; }
    public MaterialProcessRuntime.Result result() { return result; }
    public boolean quarantined() { return quarantine != null; }

    private boolean installed() {
        return !released && !committing && !isRemoved() && level instanceof ServerLevel
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }

    private boolean available() {
        return quarantine == null && installed();
    }

    public ProcessingStructure.Inspection inspection() {
        return SiliconFurnaceStructure.inspect(level, worldPosition, getBlockState().getValue(SiliconFurnaceBlock.FACING));
    }

    public void processTick() {
        if (!available() || lastProcessTick == level.getGameTime()) return;
        lastProcessTick = level.getGameTime(); // Multiple capability callers cannot multiply the heat budget.
        if (!inspection().formed()) {
            // A damaged shell or absent neighboring chunk pauses the existing reservation.
            // Feed removal still cancels it, and the snapshot is checked again on repair.
            update(MaterialProcessRuntime.Result.NEEDS_STRUCTURE);
            return;
        }
        try {
            ItemStack silica = inventory.getStackInSlot(0);
            ItemStack carbon = inventory.getStackInSlot(1);
            var plan = SiliconReductionProcess.prepare(silica, carbon, plannedMoles() * SiliconReductionProcess.CARBON_GRAMS);
            if (plan == null) {
                batch.cancel();
                update(silica.isEmpty() || carbon.isEmpty() ? MaterialProcessRuntime.Result.IDLE
                        : MaterialProcessRuntime.Result.INVALID_INPUT);
                return;
            }
            plannedMoles = Math.toIntExact(plan.moles());
            boolean[] outputs = new boolean[SLOTS];
            Arrays.fill(outputs, OUTPUT_START, SLOTS, true);
            boolean paid = batch.progress() >= SiliconReductionProcess.DURATION;
            committing = true;
            try {
                result = MaterialProcessRuntime.tick((ServerLevel) level, worldPosition, plan.definition(), batch, inventory,
                        plan.inputs(), plan.products(), plan.snapshot(), true,
                        paid || energy >= SiliconReductionProcess.FE_PER_TICK, outputs);
                if (result == MaterialProcessRuntime.Result.PROGRESSED) energy -= SiliconReductionProcess.FE_PER_TICK;
            } finally { committing = false; }
            setChanged();
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            batch.cancel();
            update(MaterialProcessRuntime.Result.INVALID_INPUT);
        }
    }

    private void update(MaterialProcessRuntime.Result next) {
        result = next;
        setChanged();
    }

    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || player.level() != level || player.isSpectator() || !player.isAlive()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (available()) {
            if (held.isEmpty()) {
                int start = player.isShiftKeyDown() ? 0 : OUTPUT_START;
                if (start == 0) batch.cancel();
                for (int slot = start; slot < SLOTS; slot++) {
                    ItemStack stack = inventory.extractItem(slot, 64, false);
                    if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) player.drop(stack, false);
                }
            } else {
                for (int slot = 0; slot < OUTPUT_START; slot++) {
                    ItemStack remaining = items.insertItem(slot, held.copy(), false);
                    int inserted = held.getCount() - remaining.getCount();
                    if (inserted > 0) { held.shrink(inserted); break; }
                }
            }
        }
        var structure = inspection();
        Component status = quarantine != null ? Component.translatable("message.astratech.silicon.quarantined")
                : !structure.formed() ? Component.translatable("message.astratech.silicon.structure",
                        structure.expected(), structure.position().toShortString())
                : Component.translatable("message.astratech.silicon." + result.name().toLowerCase(java.util.Locale.ROOT));
        player.displayClientMessage(Component.translatable("message.astratech.silicon.status", status, progress(),
                SiliconReductionProcess.DURATION, energy, CAPACITY), true);
    }

    public void recoverOnRemoval() {
        if (!installed()) return;
        ItemStack body = new ItemStack(getBlockState().getBlock());
        saveToItem(body);
        released = true;
        batch.cancel();
        energy = 0;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        Block.popResource(level, worldPosition, body);
        setChanged();
    }

    private CompoundTag state(RegistryAccess registries) {
        CompoundTag state = new CompoundTag();
        boolean pendingMigration = batch.activeRecipe() != null && lastProcessTick == Long.MIN_VALUE;
        state.putInt("Version", pendingMigration ? 1 : 2);
        if (!pendingMigration) state.putLong("LastProcessTick", lastProcessTick);
        state.putInt("Energy", energy);
        state.put("Inventory", inventory.serializeNBT());
        state.put("Batch", batch.save(registries));
        return state;
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put("SiliconState", quarantine == null ? state(registries) : quarantine.copy());
    }

    private void clearState() {
        energy = 0;
        plannedMoles = 0;
        batch.cancel();
        result = MaterialProcessRuntime.Result.IDLE;
        lastProcessTick = Long.MIN_VALUE;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
    }

    // A decoded chunk may not have a level yet. Old active batches resume on the next distinct tick.
    private void bindClock() {
        if (!(level instanceof ServerLevel) || quarantine != null) return;
        if (lastProcessTick > level.getGameTime()) {
            quarantine = state(level.registryAccess());
            clearState();
        } else if (lastProcessTick == Long.MIN_VALUE && batch.activeRecipe() != null) {
            lastProcessTick = level.getGameTime();
        }
    }

    @Override public void setLevel(Level level) {
        // Chunk loading calls setLevel before the chunk is fully installed. A clock
        // quarantine may clear inventory here; suppress the ItemStackHandler
        // notification so setChanged() cannot recursively request this chunk.
        suppressChanged = true;
        try {
            super.setLevel(level);
            bindClock();
        } finally {
            suppressChanged = false;
        }
    }

    private boolean matchesReservation(CompoundTag saved) {
        int grams = saved.getCompound("InputSnapshot").getInt("CarbonGrams");
        var plan = SiliconReductionProcess.prepare(inventory.getStackInSlot(0), inventory.getStackInSlot(1), grams);
        if (plan == null) return false;
        plannedMoles = Math.toIntExact(plan.moles());
        return plan.definition().id().equals(batch.activeRecipe())
                && plan.definition().durationTicks() == batch.duration()
                && plan.definition().fingerprint().equals(saved.getCompound("Definition"))
                && plan.snapshot().equals(saved.getCompound("InputSnapshot"));
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        released = false;
        quarantine = null;
        clearState();
        Tag raw = tag.get("SiliconState");
        if (raw == null) return;
        try {
            if (!(raw instanceof CompoundTag state) || !state.contains("Version", Tag.TAG_INT)
                    || !state.contains("Energy", Tag.TAG_INT) || state.getInt("Energy") < 0 || state.getInt("Energy") > CAPACITY
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("Batch", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Invalid furnace state");
            }
            if (state.getInt("Version") == 2 && state.getAllKeys().equals(STATE_FIELDS)
                    && state.contains("LastProcessTick", Tag.TAG_LONG)) {
                lastProcessTick = state.getLong("LastProcessTick");
                if (lastProcessTick < 0 && (lastProcessTick != Long.MIN_VALUE || !state.getCompound("Batch").isEmpty())) {
                    throw new IllegalArgumentException("Invalid furnace clock");
                }
            } else if (state.getInt("Version") != 1 || !state.getAllKeys().equals(LEGACY_FIELDS)) {
                throw new IllegalArgumentException("Unknown furnace state format");
            }
            CompoundTag stored = state.getCompound("Inventory");
            if (!stored.contains("Size", Tag.TAG_INT) || stored.getInt("Size") != SLOTS || !stored.contains("Items", Tag.TAG_LIST)) {
                throw new IllegalArgumentException("Invalid furnace inventory");
            }
            ListTag entries = stored.getList("Items", Tag.TAG_COMPOUND);
            if (entries.size() != ((ListTag) stored.get("Items")).size() || entries.size() > SLOTS) {
                throw new IllegalArgumentException("Invalid furnace entries");
            }
            ItemStack[] decoded = new ItemStack[SLOTS];
            Arrays.fill(decoded, ItemStack.EMPTY);
            for (int index = 0; index < entries.size(); index++) {
                CompoundTag entry = entries.getCompound(index);
                int slot = entry.getInt("Slot");
                if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                    throw new IllegalArgumentException("Duplicate or invalid slot");
                }
                ItemStack stack = ItemStack.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries), entry)
                        .result().orElseThrow();
                if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()
                        || slot < OUTPUT_START && !SiliconReductionProcess.accepts(slot, stack)) {
                    throw new IllegalArgumentException("Invalid saved furnace input");
                }
                decoded[slot] = stack;
            }
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            if (!inventory.serializeNBT().equals(stored)) {
                throw new IllegalArgumentException("Furnace inventory contains unknown or noncanonical state");
            }
            energy = state.getInt("Energy");
            CompoundTag saved = state.getCompound("Batch");
            batch.load(saved, registries);
            if (!batch.save(registries).equals(saved) || !saved.isEmpty() && !matchesReservation(saved)) {
                throw new IllegalArgumentException("Invalid saved furnace batch");
            }
            bindClock();
        } catch (RuntimeException invalid) {
            quarantine = raw.copy();
            clearState();
        }
    }
}
