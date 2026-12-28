package org.astratech.content.steel;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.nativepower.MechanicalWorkReceiver;
import org.astratech.content.nativepower.MechanicalWorkSource;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerKind;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingTransaction;

/** Closed heating is always paid in FE; a real shaft can replace only the electric forming work. */
public final class SteelForgingBlockEntity extends BlockEntity implements MechanicalWorkReceiver {
    public static final String STATE_KEY = "SteelForgingState";
    public static final int INPUT = 0;
    public static final int OUTPUT = 1;
    public static final int SLOTS = 2;
    public static final int CAPACITY = 32_000;
    public static final int MAX_RECEIVE = 512;
    public static final int HEATING_FE_PER_TICK = 12;
    public static final int ELECTRIC_FORMING_FE_PER_TICK = SteelForgingProcess.FE_PER_TICK - HEATING_FE_PER_TICK;
    private static final boolean[] OUTPUT_MASK = {false, true};

    private final ProcessingBatch batch = new ProcessingBatch();
    private MaterialProcessRuntime.Result result = MaterialProcessRuntime.Result.IDLE;
    private int energy;
    private long lastProcessTick = Long.MIN_VALUE;
    private boolean released;
    private boolean committing;
    private Tag quarantine;
    private Tag loadedState;

    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot == INPUT && SteelForgingProcess.accepts(stack);
        }
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private final IItemHandler items = new IItemHandler() {
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) {
            checkSlot(slot);
            return available() ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { checkSlot(slot); return 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            checkSlot(slot);
            return available() && inventory.isItemValid(slot, stack);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            checkSlot(slot);
            return available() && slot == INPUT ? inventory.insertItem(slot, stack, simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            checkSlot(slot);
            return available() && slot == OUTPUT ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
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

    public SteelForgingBlockEntity(BlockPos pos, BlockState state) {
        super(SteelForgingContent.ENTITY.get(), pos, state);
    }

    @Override public Level mechanicalLevel() { return level; }
    @Override public BlockPos mechanicalPosition() { return worldPosition; }

    public IItemHandler items() { return items; }
    public IEnergyStorage energyStorage() { return power; }
    public int progress() { return batch.progress(); }
    public MaterialProcessRuntime.Result result() { return result; }
    public boolean quarantined() { checkClock(); return quarantine != null; }
    @Override public boolean operational() { return available(); }
    @Override public Direction facing() { return getBlockState().getValue(SteelForgingBlock.FACING); }

    private static void checkSlot(int slot) {
        if (slot < 0 || slot >= SLOTS) throw new IllegalArgumentException("Invalid forging slot: " + slot);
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

    /**
     * A loaded, aligned source selects shaft forming even during its real cooldown.
     * A loose, overlong or reversed shaft cannot disable the ordinary electric path.
     * Discovery reserves no work; the existing network owns every actual source/shaft debit.
     */
    public boolean hasMechanicalDrive() {
        if (!available()) return false;
        Direction direction = facing();
        BlockPos cursor = worldPosition;
        for (int shafts = 0; shafts <= NativePowerNetwork.MAX_SHAFTS; shafts++) {
            cursor = cursor.relative(direction.getOpposite());
            if (!level.hasChunkAt(cursor)) return false;
            net.minecraft.world.level.block.entity.BlockEntity upstream = level.getBlockEntity(cursor);
            if (upstream instanceof NativePowerBlockEntity shaft && shaft.kind() == NativePowerKind.SHAFT) {
                if (shafts == NativePowerNetwork.MAX_SHAFTS || !shaft.operational() || shaft.facing() != direction) return false;
                continue;
            }
            return upstream instanceof MechanicalWorkSource source && source.operational()
                    && source.mechanicalLevel() == level && source.facing() == direction
                    && (!(upstream instanceof NativePowerBlockEntity nativeSource) || nativeSource.kind().isMechanicalSource());
        }
        return false;
    }

    private boolean outputReady(SteelForgingProcess.Plan plan) {
        return ProcessingTransaction.prepareProducts(inventory, plan.inputs().stream()
                        .map(input -> new ProcessingTransaction.Consumption(input.slot(), input.expected(), input.amount())).toList(),
                plan.products(), slot -> slot == OUTPUT).ready();
    }

    /**
     * Only unpaid forming steps are accepted here. Final inventory commit runs independently
     * on the furnace tick, so no achievement/consumer callback can reenter before source debit.
    */
    @Override public int receiveWork(int maximum, Direction inputSide, boolean simulate) {
        try {
            return receiveAvailableWork(maximum, inputSide, simulate);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            if (!simulate) {
                batch.cancel();
                result = MaterialProcessRuntime.Result.INVALID_INPUT;
                setChanged();
            }
            return 0;
        }
    }

    private int receiveAvailableWork(int maximum, Direction inputSide, boolean simulate) {
        if (maximum <= 0 || !available() || inputSide != facing().getOpposite()
                || lastProcessTick == level.getGameTime() || batch.progress() >= SteelForgingProcess.DURATION
                || energy < HEATING_FE_PER_TICK || !hasMechanicalDrive()) return 0;
        SteelForgingProcess.Plan plan = SteelForgingProcess.prepare(inventory.getStackInSlot(INPUT));
        if (plan == null || !outputReady(plan)) return 0;
        if (simulate) {
            CompoundTag savedBatch = batch.save(level.registryAccess());
            return savedBatch.isEmpty() || batch.activeRecipe().equals(plan.definition().id())
                    && batch.duration() == SteelForgingProcess.DURATION
                    && savedBatch.getCompound("Definition").equals(plan.definition().fingerprint())
                    && savedBatch.getCompound("InputSnapshot").equals(plan.snapshot()) ? 1 : 0;
        }
        lastProcessTick = level.getGameTime();
        committing = true;
        try {
            result = MaterialProcessRuntime.tick((ServerLevel) level, worldPosition, plan.definition(), batch,
                    inventory, plan.inputs(), plan.products(), plan.snapshot(), true, true, OUTPUT_MASK);
            if (result == MaterialProcessRuntime.Result.PROGRESSED) {
                energy -= HEATING_FE_PER_TICK;
                return 1;
            }
            return 0;
        } finally {
            committing = false;
            setChanged();
        }
    }

    /** At most one paid work step or one commit per live world tick, including across save/load. */
    public void processTick() {
        if (!available() || lastProcessTick == level.getGameTime()) return;
        try {
            SteelForgingProcess.Plan plan = SteelForgingProcess.prepare(inventory.getStackInSlot(INPUT));
            if (plan == null) {
                batch.cancel();
                result = MaterialProcessRuntime.Result.IDLE;
            } else {
                boolean fullyPaid = batch.progress() >= SteelForgingProcess.DURATION;
                if (!fullyPaid && hasMechanicalDrive()) {
                    // A source may tick before or after this furnace. Leave this logical tick
                    // available for its push, and never spend 16 FE ahead of a slower real source.
                    result = outputReady(plan) ? MaterialProcessRuntime.Result.NEEDS_HEAT
                            : MaterialProcessRuntime.Result.OUTPUT_BLOCKED;
                    return;
                }
                lastProcessTick = level.getGameTime();
                committing = true;
                try {
                    result = MaterialProcessRuntime.tick((ServerLevel) level, worldPosition, plan.definition(), batch,
                            inventory, plan.inputs(), plan.products(), plan.snapshot(), true,
                            fullyPaid || energy >= SteelForgingProcess.FE_PER_TICK, OUTPUT_MASK);
                    if (result == MaterialProcessRuntime.Result.PROGRESSED) energy -= SteelForgingProcess.FE_PER_TICK;
                } finally {
                    committing = false;
                }
            }
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            batch.cancel();
            result = MaterialProcessRuntime.Result.INVALID_INPUT;
        }
        setChanged();
    }

    /** Empty hand collects output; sneak-empty cancels and recovers feed as well. */
    public void interact(Player player, ItemStack held) {
        if (level == null || level.isClientSide || player.level() != level || player.isSpectator() || !player.isAlive()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (available()) {
            if (held.isEmpty()) {
                int start = player.isShiftKeyDown() ? INPUT : OUTPUT;
                if (start == INPUT) batch.cancel();
                for (int slot = start; slot < SLOTS; slot++) {
                    ItemStack stack = inventory.extractItem(slot, 64, false);
                    if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) player.drop(stack, false);
                }
                setChanged();
            } else {
                ItemStack remaining = items.insertItem(INPUT, held.copy(), false);
                held.shrink(held.getCount() - remaining.getCount());
            }
        }
        String statusKey = result.name().toLowerCase(Locale.ROOT);
        if (result == MaterialProcessRuntime.Result.NEEDS_HEAT && hasMechanicalDrive()) {
            statusKey = energy >= HEATING_FE_PER_TICK ? "needs_shaft_work" : "needs_heating";
        }
        Component status = quarantine != null
                ? Component.translatableWithFallback("message.astratech.steel_forging.quarantined", "Saved data quarantined; dismantle to retain it")
                : Component.translatableWithFallback("message.astratech.steel_forging." + statusKey, statusFallback());
        player.displayClientMessage(Component.translatableWithFallback("message.astratech.steel_forging.status",
                "%s | %s/%s ticks | %s/%s FE", status, progress(), SteelForgingProcess.DURATION, energy, CAPACITY), true);
    }

    private String statusFallback() {
        return switch (result) {
            case IDLE -> "Load a calibrated steel ingot";
            case PROGRESSED -> "Heating and pressure forming";
            case NEEDS_HEAT -> hasMechanicalDrive()
                    ? energy >= HEATING_FE_PER_TICK ? "Waiting for shaft work; heating remains separately paid"
                            : "Needs 12 FE per heated forming step; shaft work cannot supply heat"
                    : "Needs 16 FE per electric heating/forming step";
            case OUTPUT_BLOCKED -> "Output full; work and FE held";
            case COMPLETED -> "Forged component ready";
            default -> "Batch invalid; recover and reload the feed";
        };
    }

    /** The saved body, including quarantined data, is the only removal drop. */
    public void recoverOnRemoval() {
        if (released || committing || !(level instanceof ServerLevel) || !level.hasChunkAt(worldPosition)
                || level.getBlockEntity(worldPosition) != this) return;
        ItemStack body = new ItemStack(SteelForgingContent.FURNACE_ITEM.get());
        saveToItem(body);
        released = true;
        clearLiveState();
        Block.popResource(level, worldPosition, body);
        setChanged();
    }

    private CompoundTag state(RegistryAccess registries) {
        CompoundTag state = new CompoundTag();
        state.putInt("Version", 1);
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
        result = MaterialProcessRuntime.Result.IDLE;
    }

    private void quarantine(Tag raw) {
        quarantine = raw.copy();
        clearLiveState();
        setChanged();
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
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
                    || !state.getAllKeys().equals(Set.of("Version", "Energy", "LastProcessTick", "Inventory", "Batch"))
                    || !state.contains("Version", Tag.TAG_INT) || state.getInt("Version") != 1
                    || !state.contains("Energy", Tag.TAG_INT) || state.getInt("Energy") < 0 || state.getInt("Energy") > CAPACITY
                    || !state.contains("LastProcessTick", Tag.TAG_LONG)
                    || state.getLong("LastProcessTick") < 0 && state.getLong("LastProcessTick") != Long.MIN_VALUE
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("Batch", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Invalid steel forging state");
            }
            CompoundTag stored = state.getCompound("Inventory");
            if (!stored.getAllKeys().equals(Set.of("Size", "Items"))
                    || !stored.contains("Size", Tag.TAG_INT) || stored.getInt("Size") != SLOTS
                    || !(stored.get("Items") instanceof ListTag entries)
                    || entries.getElementType() != Tag.TAG_END && entries.getElementType() != Tag.TAG_COMPOUND
                    || entries.size() > SLOTS) throw new IllegalArgumentException("Invalid forging inventory");
            ItemStack[] decoded = new ItemStack[SLOTS];
            Arrays.fill(decoded, ItemStack.EMPTY);
            for (int index = 0; index < entries.size(); index++) {
                CompoundTag entry = entries.getCompound(index);
                int slot = entry.getInt("Slot");
                if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                    throw new IllegalArgumentException("Duplicate or invalid forging slot");
                }
                ItemStack stack = ItemStack.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries), entry)
                        .result().orElseThrow();
                if (slot == INPUT ? !SteelForgingProcess.accepts(stack) : !SteelForgingProcess.isProduct(stack)) {
                    throw new IllegalArgumentException("Noncanonical forging inventory item");
                }
                decoded[slot] = stack;
            }
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            if (!inventory.serializeNBT().equals(stored)) throw new IllegalArgumentException("Unknown forging item data");
            batch.load(state.getCompound("Batch"), registries);
            CompoundTag storedBatch = state.getCompound("Batch");
            if (!batch.save(registries).equals(storedBatch)) throw new IllegalArgumentException("Invalid saved forging work");
            if (!storedBatch.isEmpty()) {
                SteelForgingProcess.Plan plan = SteelForgingProcess.prepare(decoded[INPUT]);
                if (plan == null || !plan.definition().id().equals(batch.activeRecipe())
                        || batch.duration() != SteelForgingProcess.DURATION
                        || !storedBatch.getCompound("Definition").equals(plan.definition().fingerprint())
                        || !storedBatch.getCompound("InputSnapshot").equals(plan.snapshot())
                        || state.getLong("LastProcessTick") == Long.MIN_VALUE) {
                    throw new IllegalArgumentException("Saved forging work does not match the feed contract");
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
