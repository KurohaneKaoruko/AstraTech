package org.astratech.content.waterpurification;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;

/** Twenty bounded work units preflight the complete distillate/salt/cake/remaining-water output set before commit. */
public final class WaterPurificationBlockEntity extends WaterMachineBlockEntity {
    public static final int WORK_PER_BATCH = 20;
    public static final int WORK_INTERVAL = 4;
    public static final int FE_PER_WORK = 20;
    public static final int ENERGY_CAPACITY = 4_000;
    public static final int MAX_RECEIVE = 200;
    public static final int INPUT = 0;
    public static final int DISTILLATE = 1;
    public static final int SALT = 2;
    public static final int CAKE = 3;
    public static final int RESIDUAL = 4;

    private final NaturalWaterTank input = new NaturalWaterTank();
    private final ItemStackHandler outputs = new ItemStackHandler(4) {
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private int progress;
    private int energy;
    private long lastWorkTick = Long.MIN_VALUE;
    private NaturalWaterBatch activeBatch;
    private Status status = Status.IDLE;
    private boolean working;

    private final IEnergyStorage fe = new IEnergyStorage() {
        @Override public int receiveEnergy(int requested, boolean simulate) {
            if (!available() || working || requested <= 0) return 0;
            int accepted = Math.min(Math.min(requested, MAX_RECEIVE), ENERGY_CAPACITY - energy);
            if (!simulate && accepted > 0) { energy += accepted; setChanged(); }
            return accepted;
        }
        @Override public int extractEnergy(int requested, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return energy; }
        @Override public int getMaxEnergyStored() { return ENERGY_CAPACITY; }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return available() && !working; }
    };

    private final IItemHandler items = new IItemHandler() {
        @Override public int getSlots() { return 5; }
        @Override public ItemStack getStackInSlot(int slot) {
            checkSlot(slot);
            if (!available() || working) return ItemStack.EMPTY;
            if (slot > 0) return outputs.getStackInSlot(slot - 1).copy();
            NaturalWaterBatch batch = input.drain(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, true);
            return batch == null ? ItemStack.EMPTY : WaterBatchPackets.create(batch);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            checkSlot(slot);
            if (slot != INPUT || !available() || working || activeBatch != null || !WaterBatchPackets.valid(stack)) return stack;
            if (!input.fill(WaterBatchPackets.require(stack.copyWithCount(1)), simulate)) return stack;
            if (!simulate) setChanged();
            return stack.copyWithCount(stack.getCount() - 1);
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            checkSlot(slot);
            return slot == INPUT || !available() || working ? ItemStack.EMPTY : outputs.extractItem(slot - 1, amount, simulate);
        }
        @Override public int getSlotLimit(int slot) { checkSlot(slot); return slot == 0 ? 1 : 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            checkSlot(slot);
            return slot == INPUT && available() && !working && activeBatch == null && WaterBatchPackets.valid(stack);
        }
    };

    public WaterPurificationBlockEntity(BlockPos pos, BlockState state) {
        super(WaterPurificationContent.PURIFIER_ENTITY.get(), pos, state);
    }

    private static void checkSlot(int slot) {
        if (slot < 0 || slot > 4) throw new IndexOutOfBoundsException(slot);
    }

    public enum Status { IDLE, WORKING, NEED_WORK, OUTPUT_BLOCKED, RATE_LIMITED, COMPLETE, INVALID_DATA }

    @Override public IItemHandler itemHandler() { return items; }
    public IEnergyStorage energyStorage() { return fe; }
    public int progress() { return progress; }
    public int inputMillibuckets() { return input.millibuckets(); }
    public MaterialLedger inputLedger() { return input.ledger(); }
    public Status status() { return quarantined() ? Status.INVALID_DATA : status; }

    boolean receivePumpTransfer(WaterMachineBlockEntity source, NaturalWaterBatch portion, boolean simulate) {
        if (!MechanicalPumpTransfer.authorizes(source, this) || working || activeBatch != null
                || status == Status.INVALID_DATA) return false;
        List<NaturalWaterBatch> queued = input.batches();
        if (!queued.isEmpty() && (queued.size() != 1 || !queued.get(0).inputMapping().equals(portion.inputMapping()))) {
            return false;
        }
        return input.fill(portion, simulate);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, WaterPurificationBlockEntity machine) {
        if (!level.isClientSide && machine.available() && machine.energy >= FE_PER_WORK) machine.work(true);
    }

    /** Uses the same cooldown and output checks as FE; one authenticated interaction supplies exactly one work unit. */
    public void manualWork(Player player) {
        if (canUse(player)) work(false);
    }

    private void work(boolean powered) {
        if (!available() || working) return;
        long now = level.getGameTime();
        if (lastWorkTick != Long.MIN_VALUE && now - lastWorkTick < WORK_INTERVAL) {
            status = Status.RATE_LIMITED;
            return;
        }
        NaturalWaterBatch next = input.drain(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, true);
        if (next == null) { status = Status.IDLE; return; }
        if (activeBatch != null && !activeBatch.equals(next)) { status = Status.INVALID_DATA; return; }
        working = true;
        beginUpdate();
        try {
            List<ProcessingTransaction.Production> products = products(next);
            ProcessingTransaction.Prepared transaction = ProcessingTransaction.prepare(outputs, List.of(), products,
                    slot -> slot >= 0 && slot < 4);
            if (!transaction.ready()) { status = Status.OUTPUT_BLOCKED; return; }
            if (powered && energy < FE_PER_WORK) { status = Status.NEED_WORK; return; }
            if (progress + 1 == WORK_PER_BATCH) {
                // The exact same peek is pinned until this point; no input extraction is exposed to automation.
                if (ProcessingTransaction.commit(transaction) != ProcessingTransaction.Result.COMMITTED) {
                    status = Status.OUTPUT_BLOCKED;
                    return;
                }
                input.drain(next.inputMillibuckets(), false);
                progress = 0;
                activeBatch = null;
                status = Status.COMPLETE;
            } else {
                activeBatch = next;
                progress++;
                status = Status.WORKING;
            }
            if (powered) energy -= FE_PER_WORK;
            lastWorkTick = now;
            setChanged();
        } catch (RuntimeException invalid) {
            status = Status.INVALID_DATA;
        } finally {
            working = false;
            endUpdate();
        }
    }

    private static List<ProcessingTransaction.Production> products(NaturalWaterBatch batch) {
        NaturalWaterBatch.DistillationPlan plan = batch.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
        MaterialLedger salt = MaterialLedger.EMPTY;
        MaterialLedger cake = MaterialLedger.EMPTY;
        MaterialLedger residual = MaterialLedger.EMPTY;
        for (var entry : plan.residual().amountsMicrograms().entrySet()) {
            MaterialLedger part = MaterialLedger.of(entry.getKey(), entry.getValue());
            if (entry.getKey().identity().equals(WaterPurificationMaterials.HALITE)) salt = salt.plus(part);
            else if (entry.getKey().identity().equals(WaterPurificationMaterials.CALCITE)) cake = cake.plus(part);
            else residual = residual.plus(part);
        }
        MaterialProcessAudit.requireConserved(batch.inputLedger(), List.of(plan.pureWater(), salt, cake, residual),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        List<ProcessingTransaction.Production> products = new ArrayList<>();
        addProduct(products, 0, plan.pureWater());
        addProduct(products, 1, salt);
        addProduct(products, 2, cake);
        addProduct(products, 3, residual);
        return products;
    }

    private static void addProduct(List<ProcessingTransaction.Production> products, int slot, MaterialLedger ledger) {
        if (!ledger.amountsMicrograms().isEmpty()) products.add(new ProcessingTransaction.Production(slot,
                ImpurityMaterials.create(ledger)));
    }

    @Override
    public void interact(Player player, ItemStack held) {
        if (!canUse(player)) return;
        if (!held.isEmpty()) {
            ItemStack remainder = items.insertItem(INPUT, held.copy(), false);
            held.setCount(remainder.getCount());
        } else if (player.isShiftKeyDown()) {
            for (int slot = DISTILLATE; slot <= RESIDUAL; slot++) give(player, items.extractItem(slot, 64, false));
        } else {
            manualWork(player);
        }
        showStatus(player);
    }

    @Override
    public void showStatus(Player player) {
        if (!showQuarantine(player)) player.displayClientMessage(Component.translatable(
                "message.astratech.water.purifier", Component.translatable("message.astratech.water.status."
                        + status().name().toLowerCase(java.util.Locale.ROOT)), progress, WORK_PER_BATCH,
                input.millibuckets(), energy), true);
    }

    @Override
    protected CompoundTag writeState(RegistryAccess registries) {
        CompoundTag saved = new CompoundTag();
        saved.put("Input", input.save());
        saved.put("Outputs", outputs.serializeNBT());
        saved.putInt("Progress", progress);
        saved.putInt("Energy", energy);
        saved.putLong("LastWorkTick", lastWorkTick);
        if (activeBatch != null) saved.put("ActiveBatch", NaturalWaterBatch.CODEC.encodeStart(NbtOps.INSTANCE,
                activeBatch).result().orElseThrow());
        return saved;
    }

    @Override
    protected void readState(CompoundTag state, RegistryAccess registries) {
        requireOnlyFields(state, "Version", "Input", "Outputs", "Progress", "Energy", "LastWorkTick", "ActiveBatch");
        requireFields(state, "Input", "Outputs", "Progress", "Energy", "LastWorkTick");
        input.load(state.get("Input"));
        if (!state.contains("Progress", Tag.TAG_INT) || !state.contains("Energy", Tag.TAG_INT)
                || !state.contains("LastWorkTick", Tag.TAG_LONG)) throw new IllegalArgumentException("Bad work data");
        progress = state.getInt("Progress");
        energy = state.getInt("Energy");
        lastWorkTick = state.getLong("LastWorkTick");
        if (progress < 0 || progress >= WORK_PER_BATCH || energy < 0 || energy > ENERGY_CAPACITY) {
            throw new IllegalArgumentException("Saved water work/FE is out of bounds");
        }
        if (state.contains("ActiveBatch")) {
            activeBatch = NaturalWaterBatch.CODEC.parse(NbtOps.INSTANCE, state.get("ActiveBatch")).result().orElseThrow();
            NaturalWaterProfiles.requireSupported(activeBatch);
        }
        if ((progress > 0) != (activeBatch != null)
                || (activeBatch != null && !activeBatch.equals(input.drain(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, true)))) {
            throw new IllegalArgumentException("Saved progress is not pinned to the exact input batch");
        }
        readOutputs(state.getCompound("Outputs"), registries);
        status = progress == 0 ? Status.IDLE : Status.NEED_WORK;
    }

    private void readOutputs(CompoundTag saved, RegistryAccess registries) {
        if (!saved.contains("Size", Tag.TAG_INT) || saved.getInt("Size") != 4
                || !(saved.get("Items") instanceof ListTag entries)
                || (!entries.isEmpty() && entries.getElementType() != Tag.TAG_COMPOUND)) {
            throw new IllegalArgumentException("Invalid water output inventory");
        }
        boolean[] used = new boolean[4];
        ItemStack[] decoded = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
        for (Tag raw : entries) {
            CompoundTag item = (CompoundTag) raw;
            if (!item.contains("Slot", Tag.TAG_INT)) throw new IllegalArgumentException("Missing water output slot");
            int slot = item.getInt("Slot");
            if (slot < 0 || slot >= 4 || used[slot]) throw new IllegalArgumentException("Invalid water output slot");
            used[slot] = true;
            var result = ItemStack.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries), item);
            if (result.error().isPresent() || result.result().isEmpty()) {
                throw new IllegalArgumentException("Undecodable water output item");
            }
            decoded[slot] = result.result().orElseThrow();
        }
        for (int slot = 0; slot < 4; slot++) {
            ItemStack stack = decoded[slot];
            if (used[slot] == stack.isEmpty()) throw new IllegalArgumentException("Undecodable output item");
            if (!stack.isEmpty() && (stack.getCount() > stack.getMaxStackSize()
                    || ImpurityMaterials.requireContents(stack).amountsMicrograms().isEmpty())) {
                throw new IllegalArgumentException("Invalid water output payload");
            }
        }
        for (int slot = 0; slot < 4; slot++) outputs.setStackInSlot(slot, decoded[slot]);
    }

    @Override
    protected void clearState() {
        input.clear();
        for (int slot = 0; slot < 4; slot++) outputs.setStackInSlot(slot, ItemStack.EMPTY);
        progress = 0;
        energy = 0;
        activeBatch = null;
        lastWorkTick = Long.MIN_VALUE;
        status = Status.IDLE;
    }
}
