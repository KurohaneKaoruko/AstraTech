package org.astratech.content.precision;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.orbital.LaunchProcess;
import org.astratech.content.orbital.OrbitalLedger;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.platform.forge.block.entity.BlockEntity;

/** Sealed reservations keep the original inputs until every process step has been paid. */
public final class PrecisionMachineEntity extends BlockEntity implements MenuProvider {
    public static final int OUTPUT = PrecisionPlan.INPUTS;
    public static final int SLOTS = OUTPUT + PrecisionPlan.OUTPUTS;
    public static final int CAPACITY = 30_000, MAX_RECEIVE = 512;
    public static final String KEY = "PrecisionWork";
    public enum Status { INPUT, STRUCTURE, POWER, RUNNING, COLLECT, FAULT }
    /** Result of the last scheduled transfer. Never persisted or used to authorize a move. */
    public enum Outlet {
        PENDING(false), REUSED(false), FORWARDED(false), SENT(false),
        UNLOADED(true), NO_HOPPER(true), LOCKED(true), REVERSED(true), UNAVAILABLE(true), FULL(true);

        public final boolean blocked;
        Outlet(boolean blocked) { this.blocked = blocked; }
    }
    private final PrecisionStation station;
    private PrecisionAutomation selection = PrecisionAutomation.MANUAL;
    private Outlet outlet = Outlet.PENDING;
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot >= 0 && slot < OUTPUT && (automatic()
                    ? selection.accepts(slot, stack, this::getStackInSlot) : station.accepts(slot, stack));
        }
        @Override protected void onContentsChanged(int slot) { changed(slot); }
    };
    private final List<ItemStack> reserved = new ArrayList<>();
    private PrecisionPlan order;
    private boolean checked, updating, released, unloaded;
    private int energy, paid, progress, received, signal;
    private long nextIdleInspection;
    private long lastTick = Long.MIN_VALUE, receivedAt = Long.MIN_VALUE;
    private Tag quarantine;
    private CompoundTag receipt;
    private LaunchTicket flight;
    private long generation;
    private IEnergyStorage power;
    private IItemHandler top, bottom, all;
    private PrecisionStation.Fault fault = PrecisionStation.Fault.READY;
    private Status status = Status.INPUT;

    public PrecisionMachineEntity(BlockPos pos, BlockState state) {
        super(PrecisionContent.ENTITY.get(), pos, state);
        station = ((PrecisionMachineBlock) state.getBlock()).station;
        renew();
    }
    public PrecisionStation station() { return station; }
    public int progress() { return progress; }
    public int paid() { return paid; }
    public int duration() { return order == null ? 0 : order.duration(); }
    public PrecisionPlan.Step step() { return order == null ? null : order.at(Math.min(progress, order.duration() - 1)); }
    public String program() { return order == null ? "idle" : order.id(); }
    public PrecisionStation.Fault fault() { return fault; }
    public Status status() { return quarantined() ? Status.FAULT : status; }
    public boolean quarantined() { return blocked(false); }
    private boolean blocked(boolean repairReceipt) {
        return quarantine != null || badClock() || flight != null && !flight.consistent(level, receipt != null, repairReceipt);
    }
    public boolean automatic() { return selection != PrecisionAutomation.MANUAL; }
    public String automaticProgram() { return selection.program; }
    PrecisionAutomation selection() { return selection; }
    Outlet outlet() { return automatic() && receipt != null ? outlet : Outlet.PENDING; }
    public boolean locked() { return progress != 0 || updating || automatic() && receipt != null || quarantined(); }
    public int comparator() { return quarantined() ? 0 : receipt != null ? 15 : progress == 0 ? 0 : 1 + 13 * progress / duration(); }
    public IItemHandler items() { return all; }
    public IItemHandler items(Direction side) {
        if (side == Direction.DOWN) return bottom;
        return side == null || side != Direction.UP && automatic() ? all : top;
    }
    public IEnergyStorage energyStorage() { return power; }
    ItemStackHandler playerSlots() { return inventory; }
    long generation() { return generation; }
    private boolean installed() {
        return !released && !unloaded && !updating && !isRemoved() && level instanceof ServerLevel server
                && server.getServer().isSameThread() && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this;
    }
    private boolean badClock() {
        return level instanceof ServerLevel && (lastTick > level.getGameTime() || receivedAt > level.getGameTime());
    }
    private boolean live() { return installed() && !quarantined(); }
    public boolean canUse(Player player) {
        return installed() && player.isAlive() && !player.isSpectator() && player.level() == level
                && player.distanceToSqr(worldPosition.getCenter()) <= 64;
    }
    @Override public Component getDisplayName() { return Component.translatable("block.astratech." + station.name); }
    @Override public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return canUse(player) ? new PrecisionMenu(id, playerInventory, this) : null;
    }
    private final class Ports implements IItemHandler {
        private final long lease = generation;
        private final boolean input, output;
        Ports(boolean in, boolean out) { input = in; output = out; }
        private boolean available(int slot) {
            return slot >= 0 && slot < SLOTS && (slot < OUTPUT ? input : output) && lease == generation && live();
        }
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) {
            return available(slot) ? inventory.getStackInSlot(slot).copy() : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { return available(slot) ? inventory.getSlotLimit(slot) : 0; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return available(slot) && slot < OUTPUT && !locked() && inventory.isItemValid(slot, stack);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!isItemValid(slot, stack)) return stack;
            return inventory.insertItem(slot, stack.copy(), simulate);
        }
        @Override public ItemStack extractItem(int slot, int n, boolean simulate) {
            return slot >= OUTPUT && n > 0 && available(slot) && receipt != null
                    && (!automatic() || returnInlet(slot) < 0)
                    ? inventory.extractItem(slot, n, simulate) : ItemStack.EMPTY;
        }
    }
    private void renew() {
        long lease = ++generation;
        top = new Ports(true, false);
        bottom = new Ports(false, true);
        all = new Ports(true, true);
        power = new IEnergyStorage() {
            @Override public int receiveEnergy(int requested, boolean simulate) {
                if (!canReceive() || requested <= 0) return 0;
                long now = level.getGameTime();
                int used = now == receivedAt ? received : 0;
                int n = Math.min(Math.min(requested, MAX_RECEIVE - used), CAPACITY - energy);
                if (n > 0 && !simulate) {
                    receivedAt = now;
                    received = used + n;
                    energy += n;
                    setChanged();
                }
                return n;
            }
            @Override public int getEnergyStored() { return canReceive() ? energy : 0; }
            @Override public boolean canReceive() { return lease == generation && live(); }
            @Override public int getMaxEnergyStored() { return CAPACITY; }
            @Override public boolean canExtract() { return false; }
            @Override public int extractEnergy(int requested, boolean simulate) { return 0; }
        };
    }
    @Override public void onChunkUnloaded() {
        unloaded = true;
        ++generation;
        super.onChunkUnloaded();
    }
    @Override public void onLoad() {
        super.onLoad();
        if (!unloaded || released || isRemoved()) return;
        renew();
        unloaded = false;
        invalidateCapabilities(worldPosition);
    }
    @Override public void setRemoved() { ++generation; super.setRemoved(); }
    @Override public void clearRemoved() {
        boolean wasRemoved = isRemoved();
        super.clearRemoved();
        if (wasRemoved) renew();
    }
    void changed(int slot) {
        if (updating) return;
        reconcile(slot);
        setChanged();
    }
    private void reconcile(int slot) {
        if (slot < OUTPUT && progress == 0) { checked = false; order = null; reserved.clear(); }
        if (slot >= OUTPUT && receipt != null && outputsEmpty()) { receipt = null; flight = null; status = Status.INPUT; }
    }
    private boolean outputsEmpty() {
        for (int i = OUTPUT; i < SLOTS; ++i) if (!inventory.getStackInSlot(i).isEmpty()) return false;
        return true;
    }
    boolean insertHeld(Player player, ItemStack held) {
        if (!canUse(player) || locked() || held != player.getMainHandItem() && held != player.getOffhandItem()) return false;
        for (int i = 0; i < OUTPUT; ++i) {
            ItemStack remaining = all.insertItem(i, held, false);
            if (remaining.getCount() < held.getCount()) {
                held.setCount(remaining.getCount());
                player.displayClientMessage(Component.translatable("precision.astratech.loaded", i + 1,
                        inventory.getStackInSlot(i).getHoverName()), true);
                return true;
            }
        }
        return false;
    }
    private boolean compatible(PrecisionAutomation candidate) {
        if (candidate.station != station || order != null && !order.id().equals(candidate.program)
                || receipt != null && !receipt.getString("Program").equals(candidate.program)) return false;
        for (int i = 0; i < OUTPUT; ++i) {
            ItemStack current = inventory.getStackInSlot(i);
            if (!current.isEmpty() && !candidate.accepts(i, current, inventory::getStackInSlot)) return false;
        }
        return true;
    }
    private void select(Player player, PrecisionAutomation candidate) {
        selection = candidate;
        outlet = Outlet.PENDING;
        // Cached capabilities and open menus cannot retain horizontal access after the switch.
        renew();
        invalidateCapabilities(worldPosition);
        setChanged();
        player.displayClientMessage(candidate.label(), true);
    }
    void cycleAutomation(Player player) {
        if (!canUse(player) || quarantined()) return;
        for (var option : PrecisionAutomation.values()) {
            if (option.ordinal() > selection.ordinal() && compatible(option)) {
                select(player, option);
                return;
            }
        }
        if (automatic()) select(player, PrecisionAutomation.MANUAL);
        else player.displayClientMessage(Component.translatable("precision.astratech.automation.conflict"), true);
    }
    void unload(Player player) {
        if (!canUse(player) || quarantined()) return;
        if (automatic()) select(player, PrecisionAutomation.MANUAL);
        if (!canUse(player) || quarantined()) return;
        boolean completed = receipt != null;
        if (!completed && flight != null && !flight.mayCancel((ServerLevel) level)) return;
        if (!completed) clearOrder();
        // On the first click take only the paid products. A second click can cancel a waiting charge.
        for (int i = completed ? OUTPUT : 0; i < (completed ? SLOTS : OUTPUT); ++i) {
            ItemStack stack = inventory.extractItem(i, 64, false);
            if (!stack.isEmpty() && !player.addItem(stack) && !stack.isEmpty()) player.drop(stack, false);
        }
        refreshSignal();
        setChanged();
    }
    private void clearOrder() {
        if (receipt == null) flight = null;
        progress = paid = 0;
        reserved.clear();
        order = null;
        checked = false;
    }
    private void preview() {
        if (checked) return;
        reserved.clear();
        for (int i = 0; i < OUTPUT; ++i) reserved.add(inventory.getStackInSlot(i).copy());
        order = station.prepare(reserved);
        if (automatic() && order != null && !order.id().equals(selection.program)) order = null;
        checked = true;
        if (order == null) reserved.clear();
    }
    private void refreshSignal() {
        int value = comparator();
        if (value != signal && installed()) {
            signal = value;
            level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
        }
    }
    public void processTick() {
        if (!installed() || lastTick == level.getGameTime()) return;
        boolean running = false;
        if (blocked(true)) status = Status.FAULT;
        else {
            lastTick = level.getGameTime();
            if (receipt != null) {
                status = Status.COLLECT;
                if (automatic() && (lastTick & 7L) == 0) outlet = dispatch();
            }
            else {
                preview();
                if (order != null || lastTick >= nextIdleInspection) {
                    fault = station.inspect(level, worldPosition, getBlockState().getValue(PrecisionMachineBlock.FACING));
                    nextIdleInspection = lastTick + 10;
                }
                if (fault != PrecisionStation.Fault.READY) status = Status.STRUCTURE;
                else if (order == null) status = Status.INPUT;
                else if (!outputsEmpty()) status = Status.COLLECT;
                else if (flight == null && LaunchProcess.isLaunch(order) && OrbitalLedger.get((ServerLevel) level).quarantined())
                    status = Status.FAULT;
                else if (progress == order.duration()) commit();
                else {
                    int cost = order.at(progress).fePerTick();
                    if (energy < cost) status = Status.POWER;
                    else {
                        if (progress == 0 && LaunchProcess.isLaunch(order)) flight = LaunchTicket.issue(reserved);
                        energy -= cost;
                        paid += cost;
                        ++progress;
                        running = true;
                        status = Status.RUNNING;
                        setChanged();
                    }
                }
            }
        }
        if (!installed()) return;
        if (getBlockState().getValue(PrecisionMachineBlock.ACTIVE) != running)
            level.setBlock(worldPosition, getBlockState().setValue(PrecisionMachineBlock.ACTIVE, running), Block.UPDATE_CLIENTS);
        refreshSignal();
    }
    private int returnInlet(int source) {
        ItemStack stack = inventory.getStackInSlot(source);
        if (stack.isEmpty()) return -1;
        for (int i = 0; i < station.inputs; ++i) {
            if (selection.returnsTo(source - OUTPUT, i) && inventory.insertItem(i, stack.copyWithCount(1), true).isEmpty()) return i;
        }
        return -1;
    }
    private Outlet dispatch() {
        // The persisted server tick gates every pass, including repeated calls after a same-tick reload.
        for (int source = OUTPUT; source < SLOTS; ++source) {
            int inlet = returnInlet(source);
            if (inlet >= 0) {
                moveOne(source, this, null, inlet);
                return Outlet.REUSED;
            }
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos next = worldPosition.relative(side);
            if (!level.hasChunkAt(next) || !(level.getBlockEntity(next) instanceof PrecisionMachineEntity target)
                    || !target.automatic() || !target.live() || target.locked()) continue;
            for (int source = OUTPUT; source < SLOTS; ++source) {
                int inlet = selection.destination(source - OUTPUT, target.selection);
                ItemStack stack = inventory.getStackInSlot(source);
                if (inlet < 0 || stack.isEmpty() || !target.inventory.insertItem(inlet, stack.copyWithCount(1), true).isEmpty()) continue;
                moveOne(source, target, null, inlet);
                return Outlet.FORWARDED;
            }
        }
        Direction front = getBlockState().getValue(PrecisionMachineBlock.FACING);
        BlockPos next = worldPosition.relative(front);
        if (!level.hasChunkAt(next)) return Outlet.UNLOADED;
        BlockState state = level.getBlockState(next);
        if (!state.is(Blocks.HOPPER)) return Outlet.NO_HOPPER;
        if (!state.getValue(HopperBlock.ENABLED)) return Outlet.LOCKED;
        if (state.getValue(HopperBlock.FACING) == front.getOpposite()) return Outlet.REVERSED;
        if (!(level.getBlockEntity(next) instanceof HopperBlockEntity hopper)
                || hopper.getClass() != HopperBlockEntity.class || hopper.isRemoved()
                || hopper.saveWithoutMetadata().contains("LootTable")) return Outlet.UNAVAILABLE;
        for (int source = OUTPUT; source < SLOTS; ++source) {
            ItemStack stack = inventory.getStackInSlot(source);
            if (stack.isEmpty()) continue;
            int limit = Math.min(hopper.getMaxStackSize(), stack.getMaxStackSize());
            for (int slot = 0; slot < hopper.getContainerSize(); ++slot) {
                ItemStack here = hopper.getItem(slot);
                if (here.getCount() >= limit || !hopper.canPlaceItem(slot, stack)
                        || !here.isEmpty() && !ItemStack.isSameItemSameTags(here, stack)) continue;
                moveOne(source, null, hopper, slot);
                return Outlet.SENT;
            }
        }
        return Outlet.FULL;
    }
    /** Only our own preflighted slots or a plain, unpacked vanilla hopper. Publish after both writes. */
    private void moveOne(int source, PrecisionMachineEntity target, HopperBlockEntity hopper, int inlet) {
        ItemStack from = inventory.getStackInSlot(source);
        ItemStack here = target == null ? hopper.getItem(inlet) : target.inventory.getStackInSlot(inlet);
        ItemStack after = from.copyWithCount(here.getCount() + 1);
        ItemStack rest = from.getCount() == 1 ? ItemStack.EMPTY : from.copyWithCount(from.getCount() - 1);
        updating = true;
        if (target != null) target.updating = true;
        try {
            inventory.setStackInSlot(source, rest);
            if (target == null) hopper.setItem(inlet, after);
            else target.inventory.setStackInSlot(inlet, after);
        } catch (RuntimeException failure) {
            inventory.setStackInSlot(source, from);
            if (target == null) hopper.setItem(inlet, here);
            else target.inventory.setStackInSlot(inlet, here);
            throw failure;
        } finally {
            updating = false;
            if (target != null) target.updating = false;
        }
        if (target != null) target.reconcile(inlet);
        reconcile(source);
        setChanged();
        if (target == null) hopper.setChanged();
        else if (target != this) target.setChanged();
    }
    private void commit() {
        List<ProcessingTransaction.Consumption> inputs = new ArrayList<>();
        List<ProcessingTransaction.Production> outputs = new ArrayList<>();
        for (int i = 0; i < OUTPUT; ++i) {
            if (!ItemStack.matches(reserved.get(i), inventory.getStackInSlot(i))) {
                if (flight != null) { status = Status.FAULT; return; }
                clearOrder(); status = Status.INPUT; setChanged(); return;
            }
            int count = order.counts().get(i);
            if (count > 0) inputs.add(new ProcessingTransaction.Consumption(i, reserved.get(i), count));
        }
        List<ItemStack> products = order.outputs();
        for (int i = 0; i < products.size(); ++i) outputs.add(new ProcessingTransaction.Production(OUTPUT + i, products.get(i)));
        var tx = ProcessingTransaction.prepare(inventory, inputs, outputs, i -> i >= OUTPUT && i < SLOTS);
        if (!tx.ready() || paid != order.cost() || LaunchProcess.isLaunch(order) != (flight != null)) {
            status = Status.FAULT;
            return;
        }
        var ledger = flight == null ? null : flight.preflight((ServerLevel) level);
        if (flight != null && ledger == null) { status = Status.FAULT; return; }
        CompoundTag ticket = proof(order, reserved);
        updating = true;
        try {
            if (ProcessingTransaction.commitDetailed(tx) != ProcessingTransaction.CommitStatus.COMMITTED) {
                status = Status.FAULT;
                return;
            }
            // No slot notifications or capabilities can run between committing the inventory and the manifest.
            if (flight != null && !flight.register(ledger)) {
                for (int i = 0; i < OUTPUT; ++i) inventory.setStackInSlot(i, reserved.get(i).copy());
                for (int i = OUTPUT; i < SLOTS; ++i) inventory.setStackInSlot(i, ItemStack.EMPTY);
                status = Status.FAULT;
                return;
            }
            receipt = ticket;
            outlet = Outlet.PENDING;
            clearOrder();
            status = Status.COLLECT;
        } finally { updating = false; setChanged(); }
    }
    private CompoundTag proof(PrecisionPlan plan, List<ItemStack> inputs) {
        CompoundTag proof = new CompoundTag();
        if (LaunchProcess.isLaunch(plan)) proof.putUUID("Order", flight.id());
        proof.putString("Program", plan.id());
        proof.putInt("Cost", plan.cost());
        proof.putIntArray("Consumed", plan.counts());
        ListTag sequence = new ListTag();
        for (PrecisionPlan.Step step : plan.steps()) {
            CompoundTag item = new CompoundTag();
            item.putString("Step", step.id());
            item.putInt("Ticks", step.ticks());
            item.putInt("Rate", step.fePerTick());
            sequence.add(item);
        }
        proof.put("Sequence", sequence);
        ListTag snapshots = new ListTag();
        for (ItemStack stack : inputs) snapshots.add(stack.isEmpty() ? new CompoundTag() : stack.save(new CompoundTag()));
        proof.put("Charge", snapshots);
        return proof;
    }
    private void loadReceipt(CompoundTag ticket) {
        ListTag charge = ticket.getList("Charge", Tag.TAG_COMPOUND);
        if (charge.size() != OUTPUT || outputsEmpty() || progress != 0) throw new IllegalArgumentException("Invalid receipt");
        List<ItemStack> inputs = new ArrayList<>();
        for (int i = 0; i < OUTPUT; ++i) {
            CompoundTag entry = charge.getCompound(i);
            ItemStack stack = entry.isEmpty() ? ItemStack.EMPTY : ItemStack.of(entry);
            if (!entry.isEmpty() && !station.accepts(i, stack)) throw new IllegalArgumentException("Invalid charge");
            inputs.add(stack);
        }
        PrecisionPlan plan = station.prepare(inputs);
        if (LaunchProcess.isLaunch(plan)) flight = LaunchTicket.restore(ticket, inputs);
        if (plan == null || !ticket.equals(proof(plan, inputs))) throw new IllegalArgumentException("Changed work order");
        List<ItemStack> products = plan.outputs();
        for (int i = 0; i < PrecisionPlan.OUTPUTS; ++i) {
            ItemStack actual = inventory.getStackInSlot(OUTPUT + i);
            if (actual.isEmpty()) continue;
            if (i >= products.size() || !ItemStack.isSameItemSameTags(actual, products.get(i))
                    || actual.getCount() > products.get(i).getCount()) throw new IllegalArgumentException("Unpaid output");
        }
        receipt = ticket.copy();
        status = Status.COLLECT;
    }
    private CompoundTag saveWork() {
        CompoundTag out = new CompoundTag();
        out.putInt("Version", 1);
        out.putString("Station", station.name);
        if (automatic()) out.putString("Automatic", selection.program);
        out.putInt("Energy", energy);
        out.putInt("Received", received);
        out.putLong("ReceivedAt", receivedAt);
        out.putLong("LastTick", lastTick);
        out.putInt("Progress", progress);
        out.putInt("Paid", paid);
        out.put("Inventory", inventory.serializeNBT());
        if (flight != null) out.putUUID("Flight", flight.id());
        if (progress > 0) out.put("Work", proof(order, reserved));
        if (receipt != null) out.put("Receipt", receipt.copy());
        return out;
    }
    @Override protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put(KEY, quarantine == null ? saveWork() : quarantine.copy());
    }
    private void reset() {
        selection = PrecisionAutomation.MANUAL;
        outlet = Outlet.PENDING;
        receipt = null;
        clearOrder();
        energy = received = signal = 0;
        nextIdleInspection = 0;
        receivedAt = lastTick = Long.MIN_VALUE;
        status = Status.INPUT;
        fault = PrecisionStation.Fault.READY;
        for (int i = 0; i < SLOTS; ++i) inventory.setStackInSlot(i, ItemStack.EMPTY);
    }
    @Override protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        if (updating || released) return;
        Tag raw = tag.get(KEY);
        updating = true;
        ++generation;
        try {
            reset();
            quarantine = null;
            if (raw == null) return;
            if (!(raw instanceof CompoundTag saved) || saved.getInt("Version") != 1 || !station.name.equals(saved.getString("Station")))
                throw new IllegalArgumentException("Mismatched precision station");
            energy = saved.getInt("Energy");
            received = saved.getInt("Received");
            receivedAt = saved.getLong("ReceivedAt");
            lastTick = saved.getLong("LastTick");
            progress = saved.getInt("Progress");
            paid = saved.getInt("Paid");
            if (energy < 0 || energy > CAPACITY || received < 0 || received > MAX_RECEIVE
                    || (receivedAt == Long.MIN_VALUE) != (received == 0)
                    || receivedAt < 0 && receivedAt != Long.MIN_VALUE || lastTick < 0 && lastTick != Long.MIN_VALUE
                    || badClock() || progress < 0 || paid < 0 || progress == 0 && paid != 0)
                throw new IllegalArgumentException("Invalid precision meter");
            CompoundTag stored = saved.getCompound("Inventory");
            ListTag entries = stored.getList("Items", Tag.TAG_COMPOUND);
            if (stored.getInt("Size") != SLOTS || entries.size() > SLOTS) throw new IllegalArgumentException("Invalid slot count");
            for (int i = 0; i < entries.size(); ++i) {
                CompoundTag entry = entries.getCompound(i);
                int slot = entry.getInt("Slot");
                ItemStack stack = ItemStack.of(entry);
                if (slot < 0 || slot >= SLOTS || !inventory.getStackInSlot(slot).isEmpty() || stack.isEmpty()
                        || stack.getCount() > stack.getMaxStackSize() || slot < OUTPUT && !station.accepts(slot, stack))
                    throw new IllegalArgumentException("Invalid precision slot");
                inventory.setStackInSlot(slot, stack);
            }
            if (progress > 0) {
                preview();
                if (LaunchProcess.isLaunch(order)) flight = LaunchTicket.restore(saved.getCompound("Work"), reserved);
                if (lastTick == Long.MIN_VALUE || order == null || progress > order.duration() || paid != order.paidThrough(progress)
                        || !saved.getCompound("Work").equals(proof(order, reserved))) throw new IllegalArgumentException("Invalid paid steps");
            }
            if (saved.contains("Receipt")) loadReceipt(saved.getCompound("Receipt"));
            if (saved.contains("Automatic")) {
                selection = PrecisionAutomation.read(station, saved.getString("Automatic"));
                if (!compatible(selection)) throw new IllegalArgumentException("Mismatched automatic charge");
            }
            if (receipt == null && !outputsEmpty() || !saveWork().equals(saved)) throw new IllegalArgumentException("Unaccounted state");
        } catch (RuntimeException invalid) {
            reset();
            quarantine = raw == null ? new CompoundTag() : raw.copy();
        } finally {
            updating = false;
            renew();
            if (level != null && !unloaded && !isRemoved()) invalidateCapabilities(worldPosition);
        }
    }
    /** No independent block loot. Quarantined data and every pending charge travel with this one body. */
    public void release() {
        if (!installed()) return;
        ItemStack body = new ItemStack(getBlockState().getBlock());
        saveToItem(body);
        released = true;
        ++generation;
        updating = true;
        reset();
        updating = false;
        invalidateCaps();
        Block.popResource(level, worldPosition, body);
    }
}
