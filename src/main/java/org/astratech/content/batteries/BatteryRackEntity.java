package org.astratech.content.batteries;

import com.mojang.logging.LogUtils;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.material.MaterialLedger;
import org.astratech.platform.forge.block.entity.BlockEntity;
import org.slf4j.Logger;

/** A real flooded cell, fixed assembly material and one shared, persisted exchange budget. */
public final class BatteryRackEntity extends BlockEntity {
    public static final String STATE_KEY = "BatteryRackState";
    public static final int RATE = 128;
    private static final String MODEL = "flooded_lead_acid_reserve_v1";
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> BASE_FIELDS = Set.of("Version", "Model", "Mode", "HasCell", "Input",
            "BudgetTick", "UsedThisTick", "LastTick", "Released", "UnconfirmedOutputFe");

    public enum Mode {
        CHARGE, DISCHARGE, ISOLATE;
        public Mode next() { return values()[(ordinal() + 1) % values().length]; }
    }

    private final ItemStackHandler inventory = new ItemStackHandler(1) {
        @Override public int getSlotLimit(int slot) { checkSlot(slot); return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot == 0 && charge == null && accepts(stack);
        }
        @Override protected void onContentsChanged(int slot) { changed(); }
    };
    private final Map<Direction, IEnergyStorage> sides = new EnumMap<>(Direction.class);
    private IItemHandler items;
    private IEnergyStorage unsided;
    private LeadAcidChargeState charge;
    private MaterialLedger fixed = MaterialLedger.EMPTY;
    private Mode mode = Mode.ISOLATE;
    private long budgetTick = Long.MIN_VALUE;
    private long lastTick = Long.MIN_VALUE;
    private long generation;
    private long unconfirmedOutputFe;
    private int usedThisTick;
    private boolean released;
    private boolean unloaded;
    private boolean busy;
    private boolean dirty;
    private boolean capabilitiesDirty;
    private boolean notifying;
    private Tag quarantine;
    private Tag loadedState;
    private Delivery pending;

    public BatteryRackEntity(BlockPos pos, BlockState state) {
        super(BatteryRackContent.RACK_ENTITY.get(), pos, state);
        renewCapabilities();
    }

    public IItemHandler items() { return items; }
    public IEnergyStorage power(Direction side) { return side == null ? unsided : sides.get(side); }
    public Mode mode() { return mode; }
    public boolean hasCell() { return charge != null; }
    public boolean formed() { return charge != null && charge.formed(); }
    public long storedFe() { return charge == null ? 0 : charge.storedFe(); }
    public long chemicalFe() { return charge == null ? 0 : charge.chemicalFe(); }
    public long unconfirmedOutputFe() { return unconfirmedOutputFe; }
    public int transferredThisTick() { return currentUsed(); }
    public boolean quarantined() { return quarantine != null || futureClock(); }
    public MaterialLedger fixedMaterial() { return fixed; }
    public MaterialLedger activeMaterial() { return charge == null ? MaterialLedger.EMPTY : charge.activeMaterial(); }
    public LeadAcidChargeState.Snapshot chemistry() { return charge == null ? null : charge.snapshot(); }
    public ProcessingStructure.Inspection inspect() { return BatteryRackStructure.inspect(level, worldPosition, facing(getBlockState())); }

    private static Direction facing(BlockState state) {
        return state.hasProperty(BatteryRackBlock.FACING) ? state.getValue(BatteryRackBlock.FACING) : Direction.NORTH;
    }

    private static void checkSlot(int slot) {
        if (slot != 0) throw new IllegalArgumentException("Invalid battery rack slot");
    }

    private static boolean accepts(ItemStack stack) {
        return stack != null && stack.getCount() == 1 && LeadAcidManufacturing.install(stack.copy()) != null;
    }

    private boolean installed() {
        return !released && !unloaded && !isRemoved() && level instanceof ServerLevel server
                && server.getServer().isSameThread() && getBlockState().is(BatteryRackContent.RACK.get())
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }

    private boolean futureClock() {
        return level != null && (budgetTick > level.getGameTime() || lastTick > level.getGameTime());
    }

    private boolean operational() { return installed() && quarantine == null && !futureClock(); }
    private boolean locked() { return busy || notifying || pending != null && pending.active; }
    private boolean available() { return !locked() && operational(); }
    private int currentUsed() { return level != null && budgetTick == level.getGameTime() ? usedThisTick : 0; }
    private int remaining() { return RATE - currentUsed(); }

    private void account() {
        long now = level.getGameTime();
        if (budgetTick != now) { budgetTick = now; usedThisTick = 0; }
    }

    private void changed() {
        loadedState = null;
        dirty = true;
        if (!busy) flushChanged();
    }

    /** Listeners only see a coherent chemical state, input slot and paid transfer account. */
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
        sides.clear();
        for (Direction side : Direction.values()) sides.put(side, new Port(lease));
        unsided = new Port(lease);
        items = new IItemHandler() {
            private boolean live() { return lease == generation && available(); }
            @Override public int getSlots() { return 1; }
            @Override public int getSlotLimit(int slot) { checkSlot(slot); return 1; }
            @Override public ItemStack getStackInSlot(int slot) {
                checkSlot(slot);
                return live() ? inventory.getStackInSlot(0).copy() : ItemStack.EMPTY;
            }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                checkSlot(slot);
                return live() && inventory.isItemValid(0, stack);
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                checkSlot(slot);
                if (!live() || !inventory.isItemValid(0, stack)) return stack;
                if (simulate) return inventory.insertItem(0, stack, true);
                busy = true;
                try { return inventory.insertItem(0, stack.copy(), false); }
                finally { busy = false; flushChanged(); }
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                checkSlot(slot);
                if (!live() || charge != null || amount <= 0) return ItemStack.EMPTY;
                if (simulate) return inventory.extractItem(0, amount, true).copy();
                busy = true;
                try { return inventory.extractItem(0, amount, false); }
                finally { busy = false; flushChanged(); }
            }
        };
        if (level != null) capabilitiesDirty = true;
    }

    private final class Port implements IEnergyStorage {
        private final long lease;
        private Port(long lease) { this.lease = lease; }
        private boolean live() { return lease == generation && available(); }
        private boolean permitted(Mode required) {
            return live() && mode == required && charge != null && remaining() > 0 && inspect().formed();
        }
        @Override public boolean canReceive() {
            return permitted(Mode.CHARGE) && charge.receiveEnergy(remaining(), true) > 0;
        }
        @Override public boolean canExtract() {
            return permitted(Mode.DISCHARGE) && charge.extractEnergy(remaining(), true) > 0;
        }
        @Override public int getEnergyStored() { return live() ? Math.toIntExact(storedFe()) : 0; }
        @Override public int getMaxEnergyStored() { return live() ? Math.toIntExact(LeadAcidChargeState.CAPACITY_FE) : 0; }
        @Override public int receiveEnergy(int maximum, boolean simulate) { return exchange(maximum, simulate, true); }
        @Override public int extractEnergy(int maximum, boolean simulate) { return exchange(maximum, simulate, false); }

        private int exchange(int maximum, boolean simulate, boolean receive) {
            if (maximum <= 0 || !permitted(receive ? Mode.CHARGE : Mode.DISCHARGE)) return 0;
            int request = Math.min(maximum, remaining());
            int amount = receive ? charge.receiveEnergy(request, true) : charge.extractEnergy(request, true);
            if (simulate || amount <= 0) return amount;
            busy = true;
            try {
                var next = charge.copy();
                int actual = receive ? next.receiveEnergy(amount, false) : next.extractEnergy(amount, false);
                if (actual != amount) throw new IllegalStateException("Battery charge preview disagrees with commit");
                account();
                charge = next;
                usedThisTick += actual;
                changed();
                return actual;
            } finally { busy = false; flushChanged(); }
        }
    }

    public boolean setMode(Mode selected) {
        if (selected == null || !available()) return false;
        if (mode == selected) return true;
        busy = true;
        try {
            mode = selected;
            renewCapabilities();
            changed();
            return true;
        } finally { busy = false; flushChanged(); }
    }

    private static void validateCell(LeadAcidChargeState state, MaterialLedger parts) {
        if (state == null || !LeadAcidManufacturing.validFixed(parts)
                || state.activeMaterial().totalMicrograms() != LeadAcidMaterials.ACTIVE_MASS
                || Math.addExact(parts.totalMicrograms(), state.activeMaterial().totalMicrograms()) != LeadAcidMaterials.CELL_MASS) {
            throw new IllegalArgumentException("Battery cell material account does not match its assembly");
        }
    }

    /** The manufacturing work has already been paid by the actual input batch. */
    private void installCell() {
        if (charge != null || inventory.getStackInSlot(0).isEmpty()) return;
        ItemStack before = inventory.getStackInSlot(0).copy();
        var installation = LeadAcidManufacturing.install(before.copy());
        if (installation == null) return;
        var next = installation.charge().copy();
        validateCell(next, installation.fixed());
        if (!ItemStack.matches(before, inventory.getStackInSlot(0))) return;
        inventory.setStackInSlot(0, ItemStack.EMPTY);
        charge = next;
        fixed = installation.fixed();
        renewCapabilities();
        changed();
    }

    public static void tick(Level level, BlockPos pos, BlockState state, BatteryRackEntity rack) {
        if (!level.isClientSide) rack.processTick();
    }

    public void processTick() {
        if (locked() || !installed()) return;
        busy = true;
        try {
            checkClock();
            if (quarantine != null || lastTick == level.getGameTime()) return;
            lastTick = level.getGameTime();
            changed();
            if (!inspect().formed()) return;
            installCell();
            if (charge != null && mode == Mode.DISCHARGE && remaining() > 0) deliverEnergy();
        } finally { busy = false; flushChanged(); }
    }

    private record Output(net.minecraft.world.level.block.entity.BlockEntity target,
                          LazyOptional<IEnergyStorage> capability, IEnergyStorage storage,
                          long generation, long tick, Direction facing) { }

    private boolean outputLive(Output output) {
        return operational() && generation == output.generation() && level.getGameTime() == output.tick()
                && facing(getBlockState()) == output.facing() && mode == Mode.DISCHARGE && charge != null
                && inspect().formed() && output.capability().isPresent() && !output.target().isRemoved()
                && level.hasChunkAt(output.target().getBlockPos())
                && level.getBlockEntity(output.target().getBlockPos()) == output.target();
    }

    /** Reserve chemical discharge before the receiver can save, reload, rotate or remove this body. */
    private void deliverEnergy() {
        int offered = charge.extractEnergy(remaining(), true);
        if (offered <= 0) return;
        Delivery delivery = null;
        try {
            Direction face = facing(getBlockState());
            long lease = generation, now = level.getGameTime();
            BlockPos targetPos = worldPosition.relative(face);
            if (!level.hasChunkAt(targetPos)) return;
            var target = level.getBlockEntity(targetPos);
            if (target == null || target.isRemoved()) return;
            var capability = target.getCapability(ForgeCapabilities.ENERGY, face.getOpposite());
            var storage = capability.orElse(null);
            if (storage == null) return;
            var output = new Output(target, capability, storage, lease, now, face);
            if (!outputLive(output)) return;
            int amount = Mth.clamp(storage.receiveEnergy(offered, true), 0, offered);
            if (amount == 0 || !outputLive(output) || remaining() < amount || charge.extractEnergy(amount, true) != amount) return;
            var before = charge.copy();
            var debited = before.copy();
            if (debited.extractEnergy(amount, false) != amount) throw new IllegalStateException("Battery output reserve is not payable");
            account();
            delivery = new Delivery(before, debited, unconfirmedOutputFe, usedThisTick, budgetTick);
            charge = debited;
            usedThisTick += amount;
            unconfirmedOutputFe = Math.addExact(unconfirmedOutputFe, amount);
            pending = delivery;
            Level sourceLevel = level;
            changed();
            int accepted = Mth.clamp(storage.receiveEnergy(amount, false), 0, amount);
            if (sourceLevel.hasChunkAt(worldPosition)
                    && sourceLevel.getBlockEntity(worldPosition) instanceof BatteryRackEntity owner
                    && owner.pending == delivery && owner.operational()
                    && owner.budgetTick == delivery.tick && owner.usedThisTick == delivery.usedBefore + amount
                    && owner.unconfirmedOutputFe == delivery.unconfirmedBefore + amount
                    && owner.charge != null && owner.charge.save().equals(delivery.debited.save())) {
                var settled = delivery.before.copy();
                if (settled.extractEnergy(accepted, false) != accepted) throw new IllegalStateException("Battery output receipt is invalid");
                owner.charge = settled;
                owner.usedThisTick = delivery.usedBefore + accepted;
                owner.unconfirmedOutputFe = delivery.unconfirmedBefore;
                owner.pending = null;
                owner.changed();
            }
        } catch (RuntimeException failure) {
            // The receiver may already own some FE. The reserved output remains explicitly unconfirmed.
            LOGGER.warn("Battery rack output callback failed at {}. Any paid reserve remains in UnconfirmedOutputFe.", worldPosition, failure);
        } finally {
            if (delivery != null) {
                delivery.finish();
                if (pending == delivery) pending = null;
            }
        }
    }

    /** Only the exact debited snapshot can redeem a synchronous partial-delivery refund. */
    private static final class Delivery {
        private static final Map<UUID, Delivery> SAVED = new ConcurrentHashMap<>();
        private final LeadAcidChargeState before;
        private final LeadAcidChargeState debited;
        private final long unconfirmedBefore;
        private final int usedBefore;
        private final long tick;
        private UUID token;
        private CompoundTag savedDebit;
        private boolean active = true;

        private Delivery(LeadAcidChargeState before, LeadAcidChargeState debited, long unconfirmedBefore,
                         int usedBefore, long tick) {
            this.before = before;
            this.debited = debited;
            this.unconfirmedBefore = unconfirmedBefore;
            this.usedBefore = usedBefore;
            this.tick = tick;
        }

        private void save(CompoundTag state) {
            if (token == null) {
                token = UUID.randomUUID();
                savedDebit = state.copy();
                SAVED.put(token, this);
            }
            state.putUUID("Delivery", token);
        }

        private static Delivery restore(CompoundTag state) {
            if (!state.hasUUID("Delivery")) return null;
            var candidate = SAVED.get(state.getUUID("Delivery"));
            if (candidate == null || !candidate.active) return null;
            var copy = state.copy();
            copy.remove("Delivery");
            return copy.equals(candidate.savedDebit) ? candidate : null;
        }

        private void finish() {
            active = false;
            if (token != null) SAVED.remove(token);
        }
    }

    public void interact(Player player, ItemStack held) {
        if (!installed() || locked() || player.level() != level || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (!available()) { show(player); return; }
        if (held.isEmpty() && player.isShiftKeyDown()) {
            setMode(mode.next());
        } else if (held.isEmpty() && charge == null) {
            ItemStack taken = items.extractItem(0, 1, false);
            if (!taken.isEmpty() && !player.addItem(taken) && !taken.isEmpty()) player.drop(taken, false);
        } else if (!held.isEmpty()) {
            ItemStack remaining = items.insertItem(0, held, false);
            held.shrink(held.getCount() - remaining.getCount());
        }
        show(player);
    }

    private void show(Player player) {
        Component status;
        var inspection = inspect();
        if (quarantined()) status = Component.translatable("status.astratech.battery.quarantined");
        else if (!inspection.formed()) status = inspection.message();
        else if (charge == null) status = Component.translatable("status.astratech.battery.needs_cell");
        else if (unconfirmedOutputFe > 0) status = Component.translatable("status.astratech.battery.unconfirmed", unconfirmedOutputFe);
        else if (mode == Mode.ISOLATE) status = Component.translatable("mode.astratech.battery.isolate");
        else if (!charge.formed()) status = Component.translatable("status.astratech.battery.forming");
        else status = Component.translatable("mode.astratech.battery." + mode.name().toLowerCase(java.util.Locale.ROOT));
        player.displayClientMessage(Component.translatable("message.astratech.battery.status", status,
                storedFe(), LeadAcidChargeState.CAPACITY_FE), true);
    }

    /** Recovery is allowed inside a receiver callback, after the output reserve has been debited. */
    public void recover() {
        if (!installed()) return;
        boolean oldBusy = busy;
        busy = true;
        try {
            checkClock();
            ItemStack body = new ItemStack(BatteryRackContent.RACK_ITEM.get());
            saveToItem(body);
            released = true;
            generation++;
            clearLiveState();
            quarantine = null;
            capabilitiesDirty = true;
            Block.popResource(level, worldPosition, body);
            changed();
        } finally { busy = oldBusy; if (!busy) flushChanged(); }
    }

    private void checkClock() {
        if (quarantine == null && installed() && futureClock()) {
            quarantine(loadedState == null ? state(false) : loadedState);
        }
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

    private CompoundTag state(boolean withDelivery) {
        var state = new CompoundTag();
        state.putInt("Version", 1);
        state.putString("Model", MODEL);
        state.putString("Mode", mode.name());
        state.putBoolean("HasCell", charge != null);
        ItemStack input = inventory.getStackInSlot(0);
        state.put("Input", input.isEmpty() ? new CompoundTag() : input.save(new CompoundTag()));
        state.putLong("BudgetTick", budgetTick);
        state.putInt("UsedThisTick", usedThisTick);
        state.putLong("LastTick", lastTick);
        state.putBoolean("Released", released);
        state.putLong("UnconfirmedOutputFe", unconfirmedOutputFe);
        if (charge != null) {
            state.put("Charge", charge.save());
            state.put("Fixed", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, fixed).result().orElseThrow());
        }
        if (withDelivery && pending != null && pending.active) pending.save(state);
        return state;
    }

    @Override protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        checkClock();
        tag.put(STATE_KEY, quarantine == null ? state(true) : quarantine.copy());
    }

    private void clearLiveState() {
        inventory.setStackInSlot(0, ItemStack.EMPTY);
        charge = null;
        fixed = MaterialLedger.EMPTY;
        mode = Mode.ISOLATE;
        budgetTick = lastTick = Long.MIN_VALUE;
        usedThisTick = 0;
        unconfirmedOutputFe = 0;
        loadedState = null;
        pending = null;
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

    private static boolean clock(CompoundTag data, String key) {
        return data.contains(key, Tag.TAG_LONG) && (data.getLong(key) == Long.MIN_VALUE || data.getLong(key) >= 0);
    }

    private static boolean bool(CompoundTag data, String key) {
        return data.contains(key, Tag.TAG_BYTE) && (data.getByte(key) == 0 || data.getByte(key) == 1);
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
            if (!(raw instanceof CompoundTag stored) || !bool(stored, "HasCell")) {
                throw new IllegalArgumentException("Unknown battery rack state");
            }
            var fields = new HashSet<>(BASE_FIELDS);
            boolean hasCell = stored.getBoolean("HasCell");
            if (hasCell) { fields.add("Charge"); fields.add("Fixed"); }
            if (stored.contains("Delivery")) fields.add("Delivery");
            if (!stored.getAllKeys().equals(fields) || !stored.contains("Version", Tag.TAG_INT) || stored.getInt("Version") != 1
                    || !stored.contains("Model", Tag.TAG_STRING) || !MODEL.equals(stored.getString("Model"))
                    || !stored.contains("Mode", Tag.TAG_STRING) || !stored.contains("Input", Tag.TAG_COMPOUND)
                    || !clock(stored, "BudgetTick") || !clock(stored, "LastTick") || !bool(stored, "Released")
                    || !stored.contains("UsedThisTick", Tag.TAG_INT) || stored.getInt("UsedThisTick") < 0 || stored.getInt("UsedThisTick") > RATE
                    || stored.getLong("BudgetTick") == Long.MIN_VALUE && stored.getInt("UsedThisTick") != 0
                    || !stored.contains("UnconfirmedOutputFe", Tag.TAG_LONG) || stored.getLong("UnconfirmedOutputFe") < 0
                    || stored.contains("Delivery") && !stored.hasUUID("Delivery")) {
                throw new IllegalArgumentException("Invalid battery rack account");
            }
            mode = Mode.valueOf(stored.getString("Mode"));
            CompoundTag savedInput = stored.getCompound("Input");
            if (!savedInput.isEmpty()) {
                ItemStack decoded = ItemStack.of(savedInput);
                if (hasCell || !accepts(decoded) || !decoded.save(new CompoundTag()).equals(savedInput)) {
                    throw new IllegalArgumentException("Noncanonical battery input");
                }
                inventory.setStackInSlot(0, decoded);
            }
            if (hasCell) {
                var loaded = LeadAcidChargeState.load(stored.get("Charge"));
                if (!loaded.valid()) throw new IllegalArgumentException("Invalid saved battery chemistry");
                charge = loaded.state();
                fixed = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, stored.get("Fixed")).result().orElseThrow();
                validateCell(charge, fixed);
            }
            budgetTick = stored.getLong("BudgetTick");
            usedThisTick = stored.getInt("UsedThisTick");
            lastTick = stored.getLong("LastTick");
            released = stored.getBoolean("Released");
            unconfirmedOutputFe = stored.getLong("UnconfirmedOutputFe");
            if (charge == null && (budgetTick != Long.MIN_VALUE || usedThisTick != 0)
                    || charge != null && charge.snapshot().inputFe() > 0 && budgetTick == Long.MIN_VALUE
                    || stored.contains("Delivery") && (charge == null || unconfirmedOutputFe == 0 || usedThisTick == 0)) {
                throw new IllegalArgumentException("Battery transfer history has no paid chemical state");
            }
            if (unconfirmedOutputFe > 0 && (charge == null || budgetTick == Long.MIN_VALUE
                    || unconfirmedOutputFe > charge.snapshot().outputFe())) throw new IllegalArgumentException("Unpaid battery output reserve");
            if (released && (charge != null || !inventory.getStackInSlot(0).isEmpty() || mode != Mode.ISOLATE
                    || budgetTick != Long.MIN_VALUE || lastTick != Long.MIN_VALUE || unconfirmedOutputFe != 0)) {
                throw new IllegalArgumentException("Released rack still owns live contents");
            }
            var canonical = stored.copy();
            canonical.remove("Delivery");
            if (futureClock() || !state(false).equals(canonical)) throw new IllegalArgumentException("Noncanonical battery rack state");
            pending = Delivery.restore(stored);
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
