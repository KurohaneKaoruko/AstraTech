package org.astratech.content.electrochemistry.engineering;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.content.processing.ProcessingBatch;

/** FE is an ideal gameplay abstraction of closed heating plus pressure-forming work, not a heat-treatment grade. */
public final class ComponentWorkstationBlockEntity extends BlockEntity {
    public static final String STATE_KEY = "EngineeringComponentState";
    public static final int INPUT = 0;
    public static final int OUTPUT = 3;
    public static final int SLOTS = 7;
    public static final int CAPACITY = 32_000;
    public static final int MAX_RECEIVE = 512;

    private final ProcessingBatch batch = new ProcessingBatch();
    private ProcessingBatch.TickResult result = ProcessingBatch.TickResult.IDLE;
    private EngineeringComponentProcess.Mode mode = EngineeringComponentProcess.Mode.CARBON_PRESS;
    private int energy;
    private long lastProcessTick = Long.MIN_VALUE;
    private boolean released;
    private boolean committing;
    private Tag quarantine;
    private Tag loadedState;

    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot < OUTPUT && EngineeringComponentProcess.accepts(slot, stack);
        }
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private long generation;
    private IItemHandler items;
    private IEnergyStorage power;
    private void renewCapabilities() {
        final long lease = ++generation;
        items = new IItemHandler() {
        private boolean live() { return lease == generation && available(); }
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) {
            checkSlot(slot);
            return live() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { checkSlot(slot); return 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            checkSlot(slot);
            return live() && inventory.isItemValid(slot, stack);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            checkSlot(slot);
            return live() && slot < OUTPUT ? inventory.insertItem(slot, stack, simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            checkSlot(slot);
            return live() && slot >= OUTPUT ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
    };
        power = new IEnergyStorage() {
        private boolean live() { return lease == generation && available(); }
        @Override public int receiveEnergy(int maximum, boolean simulate) {
            if (!live() || maximum <= 0) return 0;
            int received = Math.min(Math.min(MAX_RECEIVE, maximum), CAPACITY - energy);
            if (!simulate && received > 0) { energy += received; setChanged(); }
            return received;
        }
        @Override public int extractEnergy(int maximum, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return live() ? energy : 0; }
        @Override public int getMaxEnergyStored() { return CAPACITY; }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return live(); }
    };

        if (level != null) invalidateCapabilities(worldPosition);
    }

    @Override public void setRemoved() {
        generation++;
        super.setRemoved();
    }

    public ComponentWorkstationBlockEntity(BlockPos pos, BlockState state) {
        super(EngineeringComponentContent.ENTITY.get(), pos, state);
        renewCapabilities();
    }

    public IItemHandler items() { return items; }
    public IEnergyStorage energyStorage() { return power; }
    public int progress() { return batch.progress(); }
    public ProcessingBatch.TickResult result() { return result; }
    public boolean quarantined() { checkClock(); return quarantine != null; }

    private static void checkSlot(int slot) {
        if (slot < 0 || slot >= SLOTS) throw new IllegalArgumentException("Invalid engineering slot: " + slot);
    }

    private boolean available() {
        if (released || committing || quarantine != null || isRemoved() || !(level instanceof ServerLevel)
                || !level.hasChunkAt(worldPosition) || level.getBlockEntity(worldPosition) != this) return false;
        checkClock();
        return quarantine == null;
    }

    private void checkClock() {
        if (quarantine == null && level instanceof ServerLevel && lastProcessTick != Long.MIN_VALUE
                && lastProcessTick > level.getGameTime()) {
            quarantine(loadedState == null ? state(level.registryAccess()) : loadedState);
        }
    }

    public EngineeringComponentProcess.Mode mode() { return mode; }
    public boolean selectMode(EngineeringComponentProcess.Mode next) {
        if (!available() || next == null || batch.activeRecipe() != null) return false;
        for (int slot = 0; slot < OUTPUT; slot++) if (!inventory.getStackInSlot(slot).isEmpty()) return false;
        mode = next;
        setChanged();
        return true;
    }

    private EngineeringComponentProcess.Plan plan() {
        return EngineeringComponentProcess.prepare(mode, inventory.getStackInSlot(0), inventory.getStackInSlot(1),
                inventory.getStackInSlot(2), level.registryAccess());
    }

    /** One paid step or one atomic commit per live world tick, including across save/load. */
    public void processTick() {
        if (!available() || lastProcessTick == level.getGameTime()) return;
        lastProcessTick = level.getGameTime();
        try {
            EngineeringComponentProcess.Plan plan = plan();
            if (plan == null) {
                batch.cancel();
                result = ProcessingBatch.TickResult.IDLE;
            } else {
                var uses = plan.uses().stream().map(use -> new ProcessingTransaction.Consumption(use.slot(),
                        inventory.getStackInSlot(use.slot()), use.count())).toList();
                var transaction = ProcessingTransaction.prepareProducts(inventory, uses, plan.products(), slot -> slot >= OUTPUT);
                committing = true;
                try {
                    result = batch.tickSnapshotTransactional(plan.definition().id(), plan.definition().fingerprint(),
                            plan.snapshot(), mode.ticks, true, batch.progress() >= mode.ticks || energy >= EngineeringComponentProcess.FE_PER_TICK,
                            transaction.ready(), () -> ProcessingTransaction.commitDetailed(transaction));
                    if (result == ProcessingBatch.TickResult.PROGRESSED) energy -= EngineeringComponentProcess.FE_PER_TICK;
                } finally { committing = false; }
            }
        } catch (RuntimeException invalid) {
            batch.cancel();
            result = ProcessingBatch.TickResult.INVALID_TRANSACTION;
        }
        setChanged();
    }

    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || player.level() != level || player.isSpectator() || !player.isAlive()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (available()) {
            if (held.isEmpty()) {
                boolean hasInputs = false;
                for (int slot = 0; slot < OUTPUT; slot++) hasInputs |= !inventory.getStackInSlot(slot).isEmpty();
                if (player.isShiftKeyDown() && !hasInputs) selectMode(mode.next());
                else {
                    int start = player.isShiftKeyDown() ? INPUT : OUTPUT;
                    if (start == INPUT) batch.cancel();
                    for (int slot = start; slot < SLOTS; slot++) {
                        ItemStack stack = inventory.extractItem(slot, 64, false);
                        if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) player.drop(stack, false);
                    }
                    setChanged();
                }
            } else {
                for (int slot = 0; slot < OUTPUT && !held.isEmpty(); slot++) {
                    ItemStack remaining = items.insertItem(slot, held.copy(), false);
                    held.shrink(held.getCount() - remaining.getCount());
                }
            }
        }
        player.displayClientMessage(Component.translatableWithFallback("message.astratech.engineering.status",
                "%s | ideal program %s C | %s | %s/%s ticks | %s/%s FE", Component.translatable("mode.astratech.engineering." + mode.name().toLowerCase(Locale.ROOT)), mode.programCelsius,
                Component.translatable("status.astratech.engineering." + (quarantine == null ? result.name().toLowerCase(Locale.ROOT) : "quarantined")), progress(), mode.ticks, energy, CAPACITY), true);
    }

    /** The saved body, including quarantined data, is the only removal drop. */
    public void recoverOnRemoval() {
        if (released || committing || !(level instanceof ServerLevel) || !level.hasChunkAt(worldPosition)
                || level.getBlockEntity(worldPosition) != this) return;
        ItemStack body = new ItemStack(EngineeringComponentContent.COMPONENT_WORKSTATION.get().asItem());
        saveToItem(body);
        released = true;
        generation++;
        invalidateCapabilities(worldPosition);
        clearLiveState();
        Block.popResource(level, worldPosition, body);
        setChanged();
    }

    private CompoundTag state(RegistryAccess registries) {
        CompoundTag state = new CompoundTag();
        state.putInt("Version", 1);
        state.putString("Mode", mode.name());
        state.putInt("Energy", energy);
        state.putLong("LastProcessTick", lastProcessTick);
        state.put("Inventory", inventory.serializeNBT());
        state.put("Batch", batch.save(registries));
        return state;
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        checkClock();
        tag.put(STATE_KEY, quarantine != null ? quarantine.copy() : state(registries));
    }

    private void clearLiveState() {
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        batch.cancel();
        energy = 0;
        lastProcessTick = Long.MIN_VALUE;
        result = ProcessingBatch.TickResult.IDLE;
    }

    private void quarantine(Tag raw) {
        generation++;
        if (level != null) invalidateCapabilities(worldPosition);
        quarantine = raw.copy();
        clearLiveState();
        setChanged();
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        renewCapabilities();
        released = false;
        committing = false;
        quarantine = null;
        loadedState = null;
        clearLiveState();
        Tag raw = tag.get(STATE_KEY);
        if (raw == null) return; // A newly crafted machine has no saved state.
        loadedState = raw.copy();
        try {
            if (!(raw instanceof CompoundTag state)
                    || !state.getAllKeys().equals(Set.of("Version", "Energy", "LastProcessTick", "Inventory", "Batch", "Mode"))
                    || !state.contains("Version", Tag.TAG_INT) || state.getInt("Version") != 1
                    || !state.contains("Energy", Tag.TAG_INT) || state.getInt("Energy") < 0 || state.getInt("Energy") > CAPACITY
                    || !state.contains("LastProcessTick", Tag.TAG_LONG)
                    || state.getLong("LastProcessTick") < 0 && state.getLong("LastProcessTick") != Long.MIN_VALUE
                    || !state.contains("Mode", Tag.TAG_STRING)
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("Batch", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Invalid engineering state");
            }
            mode = EngineeringComponentProcess.Mode.valueOf(state.getString("Mode"));
            CompoundTag stored = state.getCompound("Inventory");
            if (!stored.getAllKeys().equals(Set.of("Size", "Items"))
                    || !stored.contains("Size", Tag.TAG_INT) || stored.getInt("Size") != SLOTS
                    || !(stored.get("Items") instanceof ListTag entries)
                    || entries.getElementType() != Tag.TAG_END && entries.getElementType() != Tag.TAG_COMPOUND
                    || entries.size() > SLOTS) throw new IllegalArgumentException("Invalid engineering inventory");
            ItemStack[] decoded = new ItemStack[SLOTS];
            Arrays.fill(decoded, ItemStack.EMPTY);
            for (int index = 0; index < entries.size(); index++) {
                CompoundTag entry = entries.getCompound(index);
                int slot = entry.getInt("Slot");
                if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                    throw new IllegalArgumentException("Duplicate or invalid engineering slot");
                }
                ItemStack stack = ItemStack.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries), entry)
                        .result().orElseThrow();
                if (stack.getCount() < 1 || stack.getCount() > stack.getMaxStackSize()
                        || (slot < OUTPUT ? !EngineeringComponentProcess.accepts(slot, stack) : !EngineeringComponentProcess.isProduct(stack))) {
                    throw new IllegalArgumentException("Noncanonical engineering inventory item");
                }
                decoded[slot] = stack;
            }
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            if (!inventory.serializeNBT().equals(stored)) throw new IllegalArgumentException("Unknown engineering item data");
            batch.load(state.getCompound("Batch"), registries);
            CompoundTag storedBatch = state.getCompound("Batch");
            if (!batch.save(registries).equals(storedBatch)) throw new IllegalArgumentException("Invalid saved engineering work");
            if (!storedBatch.isEmpty()) {
                EngineeringComponentProcess.Plan plan = EngineeringComponentProcess.prepare(mode, decoded[0], decoded[1], decoded[2], registries);
                if (plan == null || !plan.definition().id().equals(batch.activeRecipe())
                        || batch.duration() != mode.ticks
                        || !storedBatch.getCompound("Definition").equals(plan.definition().fingerprint())
                        || !storedBatch.getCompound("InputSnapshot").equals(plan.snapshot())
                        || state.getLong("LastProcessTick") == Long.MIN_VALUE) {
                    throw new IllegalArgumentException("Saved engineering work does not match the feed contract");
                }
            }
            energy = state.getInt("Energy");
            lastProcessTick = state.getLong("LastProcessTick");
            checkClock();
        } catch (RuntimeException invalid) {
            quarantine(raw);
        }
    }
}
