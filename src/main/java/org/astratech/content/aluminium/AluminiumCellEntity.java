package org.astratech.content.aluminium;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.material.MaterialLedger;
import org.astratech.platform.forge.block.entity.BlockEntity;

/** One closed salt bath and carbon-anode charge, with persisted paid electrical work. */
public final class AluminiumCellEntity extends BlockEntity {
    public static final String STATE_KEY = "AluminiumCellState";
    public static final int INPUTS = 3;
    public static final int OUTPUT = 3;
    public static final int SLOTS = 11;
    public static final int CAPACITY = 64_000;
    public static final int MAX_RECEIVE = 512;
    public static final int TICKS = 2_400;
    public static final int FE_PER_TICK = 96;
    public static final int TEMPERATURE_CELSIUS = 960;
    private static final String MODEL = "molten_salt_aluminium_carbon_anode_v1";
    private static final Set<String> STATE_FIELDS = Set.of("Version", "Model", "ProgramCelsius",
            "WorkTicks", "FePerTick", "Energy", "PaidFe", "LastProcessTick", "ReceiveTick",
            "ReceivedThisTick", "Released", "Inventory", "Batch");

    public enum Result {
        IDLE, INVALID_INPUT, NEEDS_STRUCTURE, NEEDS_FE, OUTPUT_BLOCKED, PROGRESSED, COMPLETED,
        INVALIDATED, INPUT_CHANGED, INVENTORY_CHANGED, INVALID_TRANSACTION, COMMIT_FAILED
    }

    private final ProcessingBatch batch = new ProcessingBatch();
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot >= 0 && slot < INPUTS && AluminiumProcess.accepts(slot, stack);
        }
        @Override protected void onContentsChanged(int slot) { changed(); }
    };
    private int energy;
    private int paidFe;
    private long lastProcessTick = Long.MIN_VALUE;
    private long receiveTick = Long.MIN_VALUE;
    private int receivedThisTick;
    private long generation;
    private boolean released;
    private boolean unloaded;
    private boolean busy;
    private boolean dirty;
    private boolean capabilitiesDirty;
    private boolean notifying;
    private Tag quarantine;
    private Tag loadedState;
    private Result result = Result.IDLE;
    private IItemHandler items;
    private IEnergyStorage power;

    public AluminiumCellEntity(BlockPos pos, BlockState state) {
        super(AluminiumContent.CELL_ENTITY.get(), pos, state);
        renewCapabilities();
    }

    public IItemHandler items() { return items; }
    public IEnergyStorage power() { return power; }
    public int progress() { return batch.progress(); }
    public Result result() { return result; }
    public boolean quarantined() { checkClock(); return quarantine != null; }
    public ProcessingStructure.Inspection inspect() {
        return AluminiumCellStructure.inspect(level, worldPosition, facing(getBlockState()));
    }

    private static Direction facing(BlockState state) {
        return state.hasProperty(AluminiumCellBlock.FACING)
                ? state.getValue(AluminiumCellBlock.FACING) : Direction.NORTH;
    }

    private static void checkSlot(int slot) {
        if (slot < 0 || slot >= SLOTS) throw new IllegalArgumentException("Invalid aluminium cell slot");
    }

    private boolean installed() {
        return !released && !unloaded && !isRemoved() && level instanceof ServerLevel server
                && server.getServer().isSameThread() && getBlockState().is(AluminiumContent.CELL.get())
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }

    private boolean futureClock() {
        return level != null && (lastProcessTick > level.getGameTime() || receiveTick > level.getGameTime());
    }

    private boolean available() {
        return !busy && quarantine == null && installed() && !futureClock();
    }

    private void changed() {
        loadedState = null;
        dirty = true;
        if (!busy) flushChanged();
    }

    /** Notify cached capability users only after every inventory, work and FE field is coherent. */
    private void flushChanged() {
        if (busy || notifying) return;
        notifying = true;
        try {
            while (capabilitiesDirty || dirty) {
                if (capabilitiesDirty) {
                    capabilitiesDirty = false;
                    if (level != null && !unloaded && !isRemoved()) invalidateCapabilities(worldPosition);
                }
                if (dirty) { dirty = false; super.setChanged(); }
            }
        } finally { notifying = false; }
    }

    private void renewCapabilities() {
        final long lease = ++generation;
        items = new IItemHandler() {
            private boolean live() { return lease == generation && available(); }
            @Override public int getSlots() { return SLOTS; }
            @Override public int getSlotLimit(int slot) { checkSlot(slot); return inventory.getSlotLimit(slot); }
            @Override public ItemStack getStackInSlot(int slot) {
                checkSlot(slot);
                return live() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
            }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                checkSlot(slot);
                return live() && slot < INPUTS && inventory.isItemValid(slot, stack);
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                checkSlot(slot);
                if (!live() || slot >= INPUTS) return stack;
                if (simulate) return inventory.insertItem(slot, stack, true);
                busy = true;
                try { return inventory.insertItem(slot, stack, false); }
                finally { busy = false; flushChanged(); }
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                checkSlot(slot);
                if (!live() || slot < OUTPUT || amount <= 0) return ItemStack.EMPTY;
                if (simulate) return inventory.extractItem(slot, amount, true).copy();
                busy = true;
                try { return inventory.extractItem(slot, amount, false); }
                finally { busy = false; flushChanged(); }
            }
        };
        power = new IEnergyStorage() {
            private boolean live() { return lease == generation && available(); }
            @Override public int receiveEnergy(int maximum, boolean simulate) {
                if (!live() || maximum <= 0) return 0;
                long now = level.getGameTime();
                int used = receiveTick == now ? receivedThisTick : 0;
                int amount = Math.min(maximum, Math.min(MAX_RECEIVE - used, CAPACITY - energy));
                if (!simulate && amount > 0) {
                    busy = true;
                    try {
                        energy += amount;
                        receiveTick = now;
                        receivedThisTick = used + amount;
                        changed();
                    } finally { busy = false; flushChanged(); }
                }
                return amount;
            }
            @Override public int extractEnergy(int maximum, boolean simulate) { return 0; }
            @Override public int getEnergyStored() { return live() ? energy : 0; }
            @Override public int getMaxEnergyStored() { return CAPACITY; }
            @Override public boolean canExtract() { return false; }
            @Override public boolean canReceive() { return live(); }
        };
        if (level != null) capabilitiesDirty = true;
    }

    private void checkClock() {
        if (quarantine == null && installed() && futureClock()) {
            quarantine(loadedState == null ? state(level.registryAccess()) : loadedState);
            if (!busy) flushChanged();
        }
    }

    private ItemStack unit(int slot) {
        ItemStack stack = inventory.getStackInSlot(slot);
        return stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
    }

    /** Pin the three consumed units while allowing identical material to queue in their slots. */
    private AluminiumProcess.Plan plan() {
        return AluminiumProcess.prepare(unit(0), unit(1), unit(2));
    }

    private void validatePlan(AluminiumProcess.Plan plan) {
        if (plan == null || plan.definition().durationTicks() != TICKS || plan.snapshot().isEmpty()) {
            throw new IllegalArgumentException("Invalid aluminium cell work contract");
        }
        MaterialLedger actualInput = MaterialLedger.EMPTY;
        for (int slot = 0; slot < INPUTS; slot++) {
            ItemStack source = unit(slot);
            if (!AluminiumProcess.accepts(slot, source)) throw new IllegalArgumentException("Invalid cell feed");
            actualInput = actualInput.plus(AluminiumProcess.read(source));
        }
        List<MaterialLedger> actualOutputs = new ArrayList<>();
        MaterialLedger actualOutput = MaterialLedger.EMPTY;
        for (ItemStack product : plan.products()) {
            if (product == null || product.isEmpty() || !AluminiumProcess.isProduct(product)) {
                throw new IllegalArgumentException("Invalid aluminium cell product");
            }
            MaterialLedger material = AluminiumProcess.read(product);
            actualOutputs.add(material);
            actualOutput = actualOutput.plus(material);
        }
        MaterialLedger declaredOutput = MaterialLedger.EMPTY;
        for (MaterialLedger material : plan.definition().outputs()) declaredOutput = declaredOutput.plus(material);
        if (!actualInput.equals(plan.definition().input()) || !actualOutput.equals(declaredOutput)) {
            throw new IllegalArgumentException("Cell stacks disagree with their material contract");
        }
        MaterialProcessAudit.requireConserved(actualInput, actualOutputs, plan.definition().rule());
    }

    private boolean matchesWork(AluminiumProcess.Plan plan, RegistryAccess registries) {
        if (batch.activeRecipe() == null) return paidFe == 0;
        CompoundTag saved = batch.save(registries);
        return batch.activeRecipe().equals(plan.definition().id()) && batch.duration() == TICKS
                && saved.getCompound("Definition").equals(plan.definition().fingerprint())
                && saved.getCompound("InputSnapshot").equals(plan.snapshot())
                && paidFe == batch.progress() * FE_PER_TICK;
    }

    private ProcessingTransaction.Prepared transaction(AluminiumProcess.Plan plan) {
        List<ProcessingTransaction.Consumption> inputs = new ArrayList<>();
        for (int slot = 0; slot < INPUTS; slot++) {
            inputs.add(new ProcessingTransaction.Consumption(slot, inventory.getStackInSlot(slot), 1));
        }
        return ProcessingTransaction.prepareProducts(inventory, inputs, plan.products(), slot -> slot >= OUTPUT && slot < SLOTS);
    }

    public static void tick(Level world, BlockPos pos, BlockState state, AluminiumCellEntity cell) {
        if (!world.isClientSide) cell.processTick();
    }

    /** Exactly 2,400 paid steps followed by one free atomic material commit. */
    public void processTick() {
        if (busy || !installed()) return;
        boolean committed = false;
        busy = true;
        try {
            checkClock();
            if (quarantine != null || lastProcessTick == level.getGameTime()) return;
            if (!inspect().formed()) { result = Result.NEEDS_STRUCTURE; return; }
            AluminiumProcess.Plan plan;
            ProcessingTransaction.Prepared prepared;
            try {
                plan = plan();
                if (plan == null) {
                    result = batch.activeRecipe() == null && inventory.getStackInSlot(0).isEmpty()
                            ? Result.IDLE : Result.INVALID_INPUT;
                    return;
                }
                validatePlan(plan);
                if (!matchesWork(plan, level.registryAccess())) { result = Result.INVALIDATED; return; }
                prepared = transaction(plan);
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                result = Result.INVALID_INPUT;
                return;
            }
            if (!prepared.ready()) {
                result = switch (prepared.result()) {
                    case INPUT_CHANGED -> Result.INPUT_CHANGED;
                    case INVALID -> Result.INVALID_TRANSACTION;
                    default -> Result.OUTPUT_BLOCKED;
                };
                return;
            }
            if (batch.progress() < TICKS && energy < FE_PER_TICK) { result = Result.NEEDS_FE; return; }
            lastProcessTick = level.getGameTime();
            ProcessingBatch.TickResult tick = batch.tickSnapshotTransactional(plan.definition().id(),
                    plan.definition().fingerprint(), plan.snapshot(), TICKS, true, true, true,
                    () -> ProcessingTransaction.commitDetailed(prepared));
            result = switch (tick) {
                case NEEDS_HEAT -> Result.NEEDS_FE;
                default -> Result.valueOf(tick.name());
            };
            if (tick == ProcessingBatch.TickResult.PROGRESSED) {
                energy -= FE_PER_TICK;
                paidFe += FE_PER_TICK;
            }
            if (tick == ProcessingBatch.TickResult.COMPLETED) {
                paidFe = 0;
                committed = true;
            }
            changed();
        } finally { busy = false; flushChanged(); }
        if (committed) MaterialProcessRuntime.onAtomicCommit((ServerLevel) level, worldPosition,
                ProcessingTransaction.Result.COMMITTED);
    }

    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || busy || player.level() != level || !player.isAlive()
                || player.isSpectator() || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        checkClock();
        if (available()) {
            busy = true;
            try {
                if (held.isEmpty()) {
                    // Paid inputs remain reserved. The full saved body can always be recovered.
                    int start = player.isShiftKeyDown() && batch.activeRecipe() == null ? 0 : OUTPUT;
                    for (int slot = start; slot < SLOTS; slot++) {
                        ItemStack taken = inventory.extractItem(slot, inventory.getSlotLimit(slot), false);
                        if (!taken.isEmpty() && !player.addItem(taken) && !taken.isEmpty()) player.drop(taken, false);
                    }
                } else {
                    for (int slot = 0; slot < INPUTS && !held.isEmpty(); slot++) {
                        ItemStack remaining = inventory.insertItem(slot, held.copy(), false);
                        held.shrink(held.getCount() - remaining.getCount());
                    }
                }
            } finally { busy = false; flushChanged(); }
        }
        String status = quarantine != null ? "quarantined" : result.name().toLowerCase(Locale.ROOT);
        Component state = Component.translatableWithFallback("status.astratech.aluminium." + status, status.replace('_', ' '));
        ProcessingStructure.Inspection inspection = inspect();
        if (quarantine == null && !inspection.formed()) state = inspection.message();
        player.displayClientMessage(Component.translatableWithFallback("message.astratech.aluminium.cell_status",
                "%s | %s/%s ticks | %s/%s FE | %s °C", state, progress(), TICKS, energy, CAPACITY, TEMPERATURE_CELSIUS), true);
    }

    /** All inventory, salt, FE and paid work leave the world in one saved machine body. */
    public void recover() {
        if (busy || !installed()) return;
        busy = true;
        try {
            checkClock();
            ItemStack body = new ItemStack(AluminiumContent.CELL.get());
            saveToItem(body);
            released = true;
            generation++;
            clearLiveState();
            quarantine = null;
            capabilitiesDirty = true;
            Block.popResource(level, worldPosition, body);
            changed();
        } finally { busy = false; flushChanged(); }
    }

    @Override public void setBlockState(BlockState state) {
        BlockState previous = getBlockState();
        boolean oldBusy = busy;
        busy = true;
        try {
            super.setBlockState(state);
            if (previous.getBlock() != state.getBlock() || facing(previous) != facing(state)) renewCapabilities();
        } finally { busy = oldBusy; if (!busy) flushChanged(); }
    }

    @Override public void setRemoved() {
        boolean oldBusy = busy;
        busy = true;
        try { generation++; super.setRemoved(); }
        finally { busy = oldBusy; if (!busy) flushChanged(); }
    }

    @Override public void onChunkUnloaded() {
        boolean oldBusy = busy;
        busy = true;
        try { unloaded = true; generation++; super.onChunkUnloaded(); }
        finally { busy = oldBusy; if (!busy) flushChanged(); }
    }

    @Override public void onLoad() {
        boolean oldBusy = busy;
        busy = true;
        try {
            super.onLoad();
            unloaded = false;
            renewCapabilities();
            checkClock();
        } finally { busy = oldBusy; if (!busy) flushChanged(); }
    }

    private CompoundTag state(RegistryAccess registries) {
        CompoundTag state = new CompoundTag();
        state.putInt("Version", 1);
        state.putString("Model", MODEL);
        state.putInt("ProgramCelsius", TEMPERATURE_CELSIUS);
        state.putInt("WorkTicks", TICKS);
        state.putInt("FePerTick", FE_PER_TICK);
        state.putInt("Energy", energy);
        state.putInt("PaidFe", paidFe);
        state.putLong("LastProcessTick", lastProcessTick);
        state.putLong("ReceiveTick", receiveTick);
        state.putInt("ReceivedThisTick", receivedThisTick);
        state.putBoolean("Released", released);
        state.put("Inventory", inventory.serializeNBT());
        state.put("Batch", batch.save(registries));
        return state;
    }

    @Override protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        checkClock();
        tag.put(STATE_KEY, quarantine == null ? state(registries) : quarantine.copy());
    }

    private void clearLiveState() {
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        batch.cancel();
        energy = paidFe = receivedThisTick = 0;
        lastProcessTick = receiveTick = Long.MIN_VALUE;
        loadedState = null;
        result = Result.IDLE;
    }

    private void quarantine(Tag raw) {
        boolean oldBusy = busy;
        busy = true;
        try {
            quarantine = raw.copy();
            generation++;
            clearLiveState();
            if (level != null) capabilitiesDirty = true;
            dirty = true;
        } finally { busy = oldBusy; }
    }

    private static boolean bounded(CompoundTag data, String key, int maximum) {
        return data.contains(key, Tag.TAG_INT) && data.getInt(key) >= 0 && data.getInt(key) <= maximum;
    }

    private static boolean validClock(CompoundTag data, String key) {
        return data.contains(key, Tag.TAG_LONG) && (data.getLong(key) == Long.MIN_VALUE || data.getLong(key) >= 0);
    }

    @Override protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        boolean oldBusy = busy;
        busy = true;
        generation++;
        Tag raw = tag.get(STATE_KEY);
        try {
            super.loadAdditional(tag, registries);
            released = false;
            quarantine = null;
            clearLiveState();
            if (raw == null) return;
            if (!(raw instanceof CompoundTag stored) || !stored.getAllKeys().equals(STATE_FIELDS)
                    || !stored.contains("Version", Tag.TAG_INT) || stored.getInt("Version") != 1
                    || !stored.contains("Model", Tag.TAG_STRING) || !MODEL.equals(stored.getString("Model"))
                    || !stored.contains("ProgramCelsius", Tag.TAG_INT) || stored.getInt("ProgramCelsius") != TEMPERATURE_CELSIUS
                    || !stored.contains("WorkTicks", Tag.TAG_INT) || stored.getInt("WorkTicks") != TICKS
                    || !stored.contains("FePerTick", Tag.TAG_INT) || stored.getInt("FePerTick") != FE_PER_TICK
                    || !bounded(stored, "Energy", CAPACITY) || !bounded(stored, "PaidFe", TICKS * FE_PER_TICK)
                    || !validClock(stored, "LastProcessTick") || !validClock(stored, "ReceiveTick")
                    || !bounded(stored, "ReceivedThisTick", MAX_RECEIVE)
                    || (stored.getLong("ReceiveTick") == Long.MIN_VALUE) != (stored.getInt("ReceivedThisTick") == 0)
                    || stored.getInt("Energy") > 0 && stored.getLong("ReceiveTick") == Long.MIN_VALUE
                    || !stored.contains("Released", Tag.TAG_BYTE)
                    || !stored.contains("Inventory", Tag.TAG_COMPOUND) || !stored.contains("Batch", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Unknown aluminium cell state");
            }
            CompoundTag savedInventory = stored.getCompound("Inventory");
            if (!savedInventory.getAllKeys().equals(Set.of("Size", "Items"))
                    || !savedInventory.contains("Size", Tag.TAG_INT) || savedInventory.getInt("Size") != SLOTS
                    || !(savedInventory.get("Items") instanceof ListTag entries)
                    || entries.getElementType() != Tag.TAG_END && entries.getElementType() != Tag.TAG_COMPOUND
                    || entries.size() > SLOTS) throw new IllegalArgumentException("Unknown aluminium cell inventory");
            ItemStack[] decoded = new ItemStack[SLOTS];
            Arrays.fill(decoded, ItemStack.EMPTY);
            for (int index = 0; index < entries.size(); index++) {
                CompoundTag entry = entries.getCompound(index);
                int slot = entry.getInt("Slot");
                if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                    throw new IllegalArgumentException("Duplicate or invalid aluminium cell slot");
                }
                ItemStack stack = ItemStack.of(entry);
                if (stack.isEmpty() || stack.getCount() > Math.min(inventory.getSlotLimit(slot), stack.getMaxStackSize())
                        || !(slot < INPUTS ? AluminiumProcess.accepts(slot, stack) : AluminiumProcess.isProduct(stack))) {
                    throw new IllegalArgumentException("Noncanonical aluminium cell stack");
                }
                decoded[slot] = stack;
            }
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            if (!inventory.serializeNBT().equals(savedInventory)) throw new IllegalArgumentException("Unknown nested cell item data");
            batch.load(stored.getCompound("Batch"), registries);
            if (!batch.save(registries).equals(stored.getCompound("Batch"))) throw new IllegalArgumentException("Unknown paid cell work");
            energy = stored.getInt("Energy");
            paidFe = stored.getInt("PaidFe");
            lastProcessTick = stored.getLong("LastProcessTick");
            receiveTick = stored.getLong("ReceiveTick");
            receivedThisTick = stored.getInt("ReceivedThisTick");
            released = stored.getBoolean("Released");
            if (paidFe != batch.progress() * FE_PER_TICK) throw new IllegalArgumentException("Cell paid work and FE disagree");
            if (batch.activeRecipe() != null) {
                AluminiumProcess.Plan plan = plan();
                validatePlan(plan);
                if (!matchesWork(plan, registries) || batch.progress() < 1
                        || lastProcessTick == Long.MIN_VALUE || receiveTick == Long.MIN_VALUE || released) {
                    throw new IllegalArgumentException("Paid cell work no longer matches the original charge");
                }
            }
            // A recovery observer may save the now-empty block before its ordinary removal.
            if (released && (energy != 0 || paidFe != 0 || lastProcessTick != Long.MIN_VALUE
                    || receiveTick != Long.MIN_VALUE || receivedThisTick != 0
                    || Arrays.stream(decoded).anyMatch(stack -> !stack.isEmpty()))) {
                throw new IllegalArgumentException("Released cell still contains matter or paid work");
            }
            if (futureClock() || !state(registries).equals(stored)) throw new IllegalArgumentException("Noncanonical aluminium cell state");
            loadedState = raw.copy();
        } catch (RuntimeException invalid) {
            released = false;
            quarantine(raw == null ? tag : raw);
        } finally {
            renewCapabilities();
            busy = oldBusy;
            if (!busy) flushChanged();
        }
    }
}
