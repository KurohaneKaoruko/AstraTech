package org.astratech.content.steel;

import java.util.Arrays;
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
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.material.MaterialLedger;

/** Heat-work retort; all feed, CO, gangue, ash and residual metal commit atomically. */
public final class SteelRetortBlockEntity extends BlockEntity {
    public static final int OUTPUT_START = 2;
    public static final int SLOTS = 8;
    public static final int CAPACITY = 32_000;
    public static final int MAX_RECEIVE = 512;

    private final ProcessingBatch batch = new ProcessingBatch();
    private MaterialProcessRuntime.Result result = MaterialProcessRuntime.Result.IDLE;
    private int energy;
    private boolean released;
    private boolean unloaded;
    private boolean committing;
    private Tag quarantine;
    private Tag pendingClockValidation;
    private long lastProcessTick = Long.MIN_VALUE;
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot < OUTPUT_START && SteelProcess.accepts(slot, stack);
        }
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private ItemPort items = new ItemPort();
    private EnergyPort power = new EnergyPort();

    /** The first port may collect unstackable portions. A closed charge cannot be topped up mid-heat. */
    private ItemStack joinedCharge(MaterialLedger incoming) {
        if (!inventory.getStackInSlot(1).isEmpty() || batch.activeRecipe() != null) return ItemStack.EMPTY;
        return SteelProcess.combineSteel(inventory.getStackInSlot(0), incoming);
    }

    private final class ItemPort implements IItemHandler {
        private boolean live() { return this == items && available(); }
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) {
            return live() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            if (!live() || slot < 0 || slot >= OUTPUT_START || !inventory.isItemValid(slot, stack)) return false;
            MaterialLedger incoming = slot == 0 ? SteelProcess.looseSteel(stack) : MaterialLedger.EMPTY;
            if (!incoming.equals(MaterialLedger.EMPTY)) return !joinedCharge(incoming).isEmpty();
            return SteelProcess.looseSteel(inventory.getStackInSlot(0)).equals(MaterialLedger.EMPTY);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!live() || slot < 0 || slot >= OUTPUT_START) return stack;
            MaterialLedger incoming = slot == 0 ? SteelProcess.looseSteel(stack) : MaterialLedger.EMPTY;
            if (!incoming.equals(MaterialLedger.EMPTY)) {
                ItemStack joined = joinedCharge(incoming);
                if (joined.isEmpty()) return stack;
                if (!simulate) inventory.setStackInSlot(0, joined);
                return ItemStack.EMPTY;
            }
            if (!SteelProcess.looseSteel(inventory.getStackInSlot(0)).equals(MaterialLedger.EMPTY)) return stack;
            return inventory.insertItem(slot, stack, simulate);
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return amount > 0 && live() && slot >= OUTPUT_START && slot < SLOTS
                    ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
    }
    private final class EnergyPort implements IEnergyStorage {
        private boolean live() { return this == power && available(); }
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
    }

    private void renewPorts() {
        items = new ItemPort();
        power = new EnergyPort();
        if (level != null && !isRemoved() && !unloaded) invalidateCapabilities(worldPosition);
    }

    @Override public void onChunkUnloaded() {
        unloaded = true;
        super.onChunkUnloaded();
    }

    @Override public void onLoad() {
        super.onLoad();
        if (unloaded && !released && !isRemoved()) {
            unloaded = false;
            renewPorts();
        }
    }

    @Override public void setRemoved() {
        super.setRemoved();
        renewPorts();
    }

    @Override public void clearRemoved() {
        boolean removed = isRemoved();
        super.clearRemoved();
        if (removed) renewPorts();
    }

    public SteelRetortBlockEntity(BlockPos pos, BlockState state) {
        super(SteelContent.ENTITY.get(), pos, state);
    }

    public IItemHandler items() { return items; }
    public IEnergyStorage energyStorage() { return power; }
    public int progress() { return batch.progress(); }
    public MaterialProcessRuntime.Result result() { return result; }
    public boolean quarantined() {
        return quarantine != null || level instanceof ServerLevel && lastProcessTick > level.getGameTime();
    }

    /** Chunk and item loads can decode before the new instance has a world to validate against. */
    @Override public void setLevel(Level level) {
        super.setLevel(level);
        if (pendingClockValidation != null && level instanceof ServerLevel) {
            if (lastProcessTick > level.getGameTime()) quarantineState(pendingClockValidation);
            pendingClockValidation = null;
        }
    }

    private void quarantineState(Tag raw) {
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        batch.cancel();
        energy = 0;
        lastProcessTick = Long.MIN_VALUE;
        quarantine = raw == null ? new CompoundTag() : raw.copy();
    }

    private boolean installed() {
        return !released && !committing && !unloaded && !isRemoved() && level instanceof ServerLevel server
                && server.getServer().isSameThread() && server.hasChunkAt(worldPosition) && server.getBlockEntity(worldPosition) == this;
    }
    private boolean available() { return installed() && !quarantined(); }

    public ProcessingStructure.Inspection inspection() {
        return SteelRetortStructure.inspect(level, worldPosition, getBlockState().getValue(SteelRetortBlock.FACING));
    }

    public void processTick() {
        if (!available() || lastProcessTick >= level.getGameTime()) return;
        lastProcessTick = level.getGameTime();
        if (!inspection().formed()) {
            batch.cancel();
            update(MaterialProcessRuntime.Result.NEEDS_STRUCTURE);
            return;
        }
        try {
            SteelProcess.Plan plan = SteelProcess.prepare(inventory.getStackInSlot(0), inventory.getStackInSlot(1));
            if (plan == null) {
                batch.cancel();
                update(MaterialProcessRuntime.Result.IDLE);
                return;
            }
            boolean[] outputs = new boolean[SLOTS];
            Arrays.fill(outputs, OUTPUT_START, SLOTS, true);
            boolean paid = batch.progress() >= SteelProcess.DURATION;
            committing = true;
            try {
                result = MaterialProcessRuntime.tick((ServerLevel) level, worldPosition, plan.definition(), batch,
                        inventory, plan.inputs(), plan.products(), plan.snapshot(), true,
                        paid || energy >= SteelProcess.FE_PER_TICK, outputs);
                if (result == MaterialProcessRuntime.Result.PROGRESSED) energy -= SteelProcess.FE_PER_TICK;
            } finally {
                committing = false;
            }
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

    /** Right-click inserts accepted feed; empty hand extracts products, shift-empty also recovers feed. */
    public void interact(Player player, ItemStack held) {
        if (!installed() || player.level() != level || player.isSpectator() || !player.isAlive()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (available()) {
            if (held.isEmpty()) {
                int start = player.isShiftKeyDown() ? 0 : OUTPUT_START;
                if (start == 0) {
                    batch.cancel();
                    update(MaterialProcessRuntime.Result.IDLE);
                }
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
        Component status = statusMessage();
        player.displayClientMessage(Component.translatable("message.astratech.steel.status", status,
                progress(), SteelProcess.DURATION, energy, CAPACITY), true);
    }

    private Component statusMessage() {
        if (quarantined()) return Component.translatable("message.astratech.steel.quarantined");
        var shell = inspection();
        if (!shell.formed()) return shell.message();
        long loose = SteelProcess.looseSteel(inventory.getStackInSlot(0)).totalMicrograms();
        if (loose > 0 && loose < SteelMaterials.STEEL_INGOT_MICROGRAMS) {
            String missing = java.math.BigDecimal.valueOf(SteelMaterials.STEEL_INGOT_MICROGRAMS - loose, 9)
                    .stripTrailingZeros().toPlainString();
            return Component.translatable("message.astratech.steel.short_charge", missing);
        }
        if (loose > 0 && result != MaterialProcessRuntime.Result.OUTPUT_BLOCKED) {
            if (progress() < SteelProcess.DURATION && energy < SteelProcess.FE_PER_TICK) {
                return Component.translatable("message.astratech.steel.needs_heat");
            }
            return Component.translatable("message.astratech.steel.recasting");
        }
        return Component.translatable("message.astratech.steel." + result.name().toLowerCase(java.util.Locale.ROOT));
    }

    public void recoverOnRemoval() {
        if (!installed()) return;
        ItemStack body = new ItemStack(getBlockState().getBlock());
        saveToItem(body);
        released = true;
        batch.cancel();
        energy = 0;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        invalidateCaps();
        Block.popResource(level, worldPosition, body);
        setChanged();
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        if (quarantine != null) tag.put("SteelState", quarantine.copy());
        else {
            CompoundTag state = new CompoundTag();
            state.putInt("Version", 1);
            state.putInt("Energy", energy);
            state.putLong("LastProcessTick", lastProcessTick);
            if (SteelProcess.RECAST.equals(batch.activeRecipe())) state.putInt("RecastPaidFE", batch.progress() * SteelProcess.FE_PER_TICK);
            state.put("Inventory", inventory.serializeNBT());
            state.put("Batch", batch.save(registries));
            tag.put("SteelState", state);
        }
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        if (released || committing) return;
        committing = true;
        quarantine = null;
        pendingClockValidation = null;
        energy = 0;
        batch.cancel();
        result = MaterialProcessRuntime.Result.IDLE;
        lastProcessTick = Long.MIN_VALUE;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        Tag raw = tag.get("SteelState");
        try {
            if (raw == null) return;
            if (!(raw instanceof CompoundTag state)
                    || !(state.getAllKeys().equals(Set.of("Version", "Energy", "Inventory", "Batch"))
                    || state.getAllKeys().equals(Set.of("Version", "Energy", "Inventory", "Batch", "LastProcessTick"))
                    || state.getAllKeys().equals(Set.of("Version", "Energy", "Inventory", "Batch", "LastProcessTick", "RecastPaidFE")))
                    || state.contains("LastProcessTick") && !state.contains("LastProcessTick", Tag.TAG_LONG)
                    || !state.contains("Version", Tag.TAG_INT) || state.getInt("Version") != 1
                    || !state.contains("Energy", Tag.TAG_INT) || state.getInt("Energy") < 0 || state.getInt("Energy") > CAPACITY
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("Batch", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Invalid steel retort state");
            }
            // Older retorts have no saved tick. Keep those paid reduction and carburization jobs intact.
            if (state.contains("LastProcessTick")) lastProcessTick = state.getLong("LastProcessTick");
            if (lastProcessTick < 0 && lastProcessTick != Long.MIN_VALUE) throw new IllegalArgumentException("Invalid steel tick");
            if (level instanceof ServerLevel && lastProcessTick > level.getGameTime()) {
                throw new IllegalArgumentException("Invalid future steel tick");
            }
            CompoundTag stored = state.getCompound("Inventory").copy();
            if (!stored.contains("Size", Tag.TAG_INT) || stored.getInt("Size") != SLOTS
                    || !stored.contains("Items", Tag.TAG_LIST)) throw new IllegalArgumentException("Invalid steel inventory");
            ListTag entries = stored.getList("Items", Tag.TAG_COMPOUND);
            if (entries.size() > SLOTS) throw new IllegalArgumentException("Too many steel inventory entries");
            ItemStack[] decoded = new ItemStack[SLOTS];
            Arrays.fill(decoded, ItemStack.EMPTY);
            for (int index = 0; index < entries.size(); index++) {
                CompoundTag entry = entries.getCompound(index);
                int slot = entry.getInt("Slot");
                if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                    throw new IllegalArgumentException("Duplicate or invalid steel inventory slot");
                }
                ItemStack stack = ItemStack.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries), entry)
                        .result().orElseThrow();
                if (stack.isEmpty() || stack.getCount() > Math.min(stack.getMaxStackSize(), inventory.getSlotLimit(slot))
                        || slot < OUTPUT_START && !SteelProcess.accepts(slot, stack)) {
                    throw new IllegalArgumentException("Invalid saved steel process input");
                }
                decoded[slot] = stack;
                if (slot == 0 && stack.is(Items.IRON_INGOT) && !stack.hasTag()
                        && entry.getString("id").equals("astratech:iron_sample")) {
                    entry.putString("id", "minecraft:iron_ingot");
                }
            }
            boolean recasting = !SteelProcess.looseSteel(decoded[0]).equals(MaterialLedger.EMPTY);
            if (recasting && !decoded[1].isEmpty()) throw new IllegalArgumentException("Fuel inside steel casting charge");
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            if (!inventory.serializeNBT().equals(stored)) {
                throw new IllegalArgumentException("Invalid or unknown saved steel inventory data");
            }
            energy = state.getInt("Energy");
            CompoundTag savedBatch = state.getCompound("Batch").copy();
            CompoundTag snapshot = savedBatch.getCompound("InputSnapshot");
            if (decoded[0].is(Items.IRON_INGOT) && !decoded[0].hasTag()
                    && savedBatch.getString("Recipe").equals("astratech:sponge_iron_carburization")
                    && savedBatch.getInt("Duration") == SteelProcess.DURATION
                    && snapshot.getString("Mode").equals(SteelProcess.Mode.CARBURIZING.name())
                    && snapshot.getString("Feed").equals("1 astratech:iron_sample{}")) {
                snapshot.putString("Feed", "1 minecraft:iron_ingot{}");
            }
            batch.load(savedBatch, registries);
            if (!batch.save(registries).equals(savedBatch)) {
                throw new IllegalArgumentException("Invalid saved steel batch");
            }
            if (state.contains("RecastPaidFE") != SteelProcess.RECAST.equals(batch.activeRecipe())) {
                throw new IllegalArgumentException("Missing or unexpected casting payment");
            }
            if (!savedBatch.isEmpty() && (recasting || SteelProcess.RECAST.equals(batch.activeRecipe()))) {
                SteelProcess.Plan plan = SteelProcess.prepare(decoded[0], decoded[1]);
                if (plan == null || plan.mode() != SteelProcess.Mode.RECASTING || lastProcessTick == Long.MIN_VALUE
                        || !state.contains("RecastPaidFE", Tag.TAG_INT)
                        || state.getInt("RecastPaidFE") != batch.progress() * SteelProcess.FE_PER_TICK
                        || !plan.definition().id().equals(batch.activeRecipe()) || batch.duration() != SteelProcess.DURATION
                        || !savedBatch.getCompound("Definition").equals(plan.definition().fingerprint())
                        || !snapshot.equals(plan.snapshot())) {
                    throw new IllegalArgumentException("Saved casting heat does not match its steel charge");
                }
            }
            if (level == null && lastProcessTick != Long.MIN_VALUE) pendingClockValidation = state.copy();
        } catch (RuntimeException invalid) {
            quarantineState(raw);
        } finally {
            committing = false;
            renewPorts();
        }
    }
}
