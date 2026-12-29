package org.astratech.content.ceramics;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.nativepower.MechanicalWorkReceiver;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.block.entity.BlockEntity;

/** Shaft work is charged per accepted step. A kiln burns one real charcoal before its first step. */
public final class CeramicWorkshopEntity extends BlockEntity implements MechanicalWorkReceiver {
    public static final String STATE_KEY = "CeramicWorkshopState";
    public static final int OUTPUT = 3, FLUE = 11, ASH = 12, SLOTS = 13;
    private final boolean heated;
    private final ProcessingBatch batch = new ProcessingBatch();
    private CeramicProcess.Mode mode;
    private CompoundTag firing = new CompoundTag();
    private Tag quarantine;
    private long workedAt = Long.MIN_VALUE, generation;
    private boolean released, committing;
    private ProcessingBatch.TickResult result = ProcessingBatch.TickResult.IDLE;
    private CeramicProcess.Plan cached;
    private IItemHandler items;
    private final ItemStackHandler storage = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot < OUTPUT && CeramicProcess.accepts(mode, slot, stack);
        }
        @Override protected void onContentsChanged(int slot) { cached = null; setChanged(); }
    };
    public CeramicWorkshopEntity(BlockPos pos, BlockState state) {
        super(CeramicsContent.ENTITY.get(), pos, state);
        heated = state.is(CeramicsContent.KILN.get());
        mode = heated ? CeramicProcess.Mode.CALCINE : CeramicProcess.Mode.WASH;
        renewPorts();
    }
    private void checkSlot(int slot) { if (slot < 0 || slot >= SLOTS) throw new IllegalArgumentException("Invalid ceramic slot"); }
    private void renewPorts() {
        long lease = ++generation;
        items = new IItemHandler() {
            private boolean live() { return lease == generation && available(); }
            @Override public int getSlots() { return SLOTS; }
            @Override public int getSlotLimit(int slot) { checkSlot(slot); return slot == 2 && heated ? 64 : 1; }
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                checkSlot(slot); return live() && slot < OUTPUT && storage.isItemValid(slot, stack);
            }
            @Override public ItemStack getStackInSlot(int slot) {
                checkSlot(slot); return live() ? storage.getStackInSlot(slot).copy() : ItemStack.EMPTY;
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                checkSlot(slot);
                if (!live() || slot >= OUTPUT || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()
                        || !(slot == 2 && heated) && !storage.getStackInSlot(slot).isEmpty()) return stack;
                return storage.insertItem(slot, stack.copy(), simulate);
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                checkSlot(slot); return live() && slot >= OUTPUT ? storage.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
            }
        };
        if (level != null) invalidateCapabilities(worldPosition);
    }
    public IItemHandler items() { return items; }
    public int progress() { return batch.progress(); }
    public CeramicProcess.Mode mode() { return mode; }
    public ProcessingBatch.TickResult result() { return result; }
    public boolean quarantined() { return quarantine != null; }
    private boolean available() {
        return !released && !committing && quarantine == null && !isRemoved() && level instanceof ServerLevel
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this
                && (workedAt == Long.MIN_VALUE || workedAt <= level.getGameTime());
    }
    @Override public boolean operational() { return !heated && available(); }
    @Override public Level mechanicalLevel() { return level; }
    @Override public BlockPos mechanicalPosition() { return worldPosition; }
    @Override public Direction facing() { return getBlockState().getValue(CeramicWorkshopBlock.FACING).getOpposite(); }
    public ProcessingStructure.Inspection inspect() {
        return CeramicWorkshopStructure.inspect(level, worldPosition, getBlockState().getValue(CeramicWorkshopBlock.FACING), heated);
    }
    public boolean selectMode(CeramicProcess.Mode next) {
        if (!available() || next == null || next.heated != heated || batch.activeRecipe() != null || !firing.isEmpty()) return false;
        for (int slot = 0; slot < OUTPUT; slot++) if (!storage.getStackInSlot(slot).isEmpty()) return false;
        mode = next; cached = null; setChanged(); return true;
    }
    private CeramicProcess.Plan plan() {
        if (cached == null) cached = CeramicProcess.prepare(mode, List.of(storage.getStackInSlot(0), storage.getStackInSlot(1), storage.getStackInSlot(2)));
        return cached;
    }
    private ProcessingTransaction.Prepared transaction(CeramicProcess.Plan plan) {
        var uses = new java.util.ArrayList<ProcessingTransaction.Consumption>();
        for (int slot = 0; slot < OUTPUT; slot++) if (plan.counts().get(slot) > 0)
            uses.add(new ProcessingTransaction.Consumption(slot, storage.getStackInSlot(slot), plan.counts().get(slot)));
        return ProcessingTransaction.prepareProducts(storage, uses, plan.products(), slot -> slot >= OUTPUT && slot < FLUE);
    }
    private static CompoundTag heatContract(CeramicProcess.Plan plan) {
        var tag = new CompoundTag();
        tag.putString("Recipe", plan.definition().id().toString());
        tag.put("Definition", plan.definition().fingerprint()); tag.put("InputSnapshot", plan.snapshot());
        tag.putInt("Duration", plan.ticks()); tag.putInt("CharcoalBurned", 1);
        return tag;
    }
    private boolean matchesWork(CeramicProcess.Plan plan) {
        return matchesWork(plan, level.registryAccess());
    }
    private boolean matchesWork(CeramicProcess.Plan plan, RegistryAccess registries) {
        if (batch.activeRecipe() == null) return true;
        var saved = batch.save(registries);
        return plan.definition().id().equals(batch.activeRecipe()) && batch.duration() == plan.ticks() - 1
                && saved.getCompound("Definition").equals(plan.definition().fingerprint())
                && saved.getCompound("InputSnapshot").equals(plan.snapshot());
    }
    @Override public int receiveWork(int maximum, Direction side, boolean simulate) {
        if (maximum <= 0 || !operational() || side != facing().getOpposite()
                || workedAt == level.getGameTime() || !inspect().formed()) return 0;
        var plan = plan();
        if (plan == null || !matchesWork(plan) || !transaction(plan).ready()) return 0;
        if (simulate) return 1;
        workedAt = level.getGameTime();
        return paid(step(plan)) ? 1 : 0;
    }
    private static boolean paid(ProcessingBatch.TickResult value) {
        return value == ProcessingBatch.TickResult.PROGRESSED || value == ProcessingBatch.TickResult.COMPLETED;
    }
    private ProcessingBatch.TickResult step(CeramicProcess.Plan plan) {
        var transaction = transaction(plan);
        committing = true;
        try {
            result = batch.tickSnapshotTransactional(plan.definition().id(), plan.definition().fingerprint(), plan.snapshot(),
                    plan.ticks() - 1, true, true, transaction.ready(), () -> ProcessingTransaction.commitDetailed(transaction));
            if (result == ProcessingBatch.TickResult.COMPLETED) {
                firing = new CompoundTag();
                org.astratech.content.progression.MaterialRefiningProgress.onCompleted((ServerLevel) level, worldPosition);
            }
            return result;
        } finally { committing = false; setChanged(); }
    }
    public static void tick(Level world, BlockPos pos, BlockState state, CeramicWorkshopEntity entity) { entity.fireTick(); }
    public void fireTick() {
        if (!heated || !available() || workedAt == level.getGameTime()) return;
        var plan = plan();
        if (plan == null) { if (result != ProcessingBatch.TickResult.COMPLETED) result = ProcessingBatch.TickResult.IDLE; return; }
        if (!inspect().formed()) { result = ProcessingBatch.TickResult.NEEDS_STRUCTURE; return; }
        if (!matchesWork(plan) || !firing.isEmpty() && !firing.equals(heatContract(plan))) {
            // Keep every stack and the paid exhaust. The old heat cannot be used by a different charge.
            result = ProcessingBatch.TickResult.INVALIDATED; return;
        }
        if (!transaction(plan).ready()) { result = ProcessingBatch.TickResult.OUTPUT_BLOCKED; return; }
        if (firing.isEmpty()) {
            if (!CeramicProcess.fuel(storage.getStackInSlot(2))) { result = ProcessingBatch.TickResult.NEEDS_HEAT; return; }
            if (!storage.getStackInSlot(FLUE).isEmpty() || !storage.getStackInSlot(ASH).isEmpty()) {
                result = ProcessingBatch.TickResult.OUTPUT_BLOCKED; return;
            }
            // These are the full products of external combustion, including explicitly imported air.
            ItemStack flue = ImpurityMaterials.create(CeramicProcess.flue());
            ItemStack ash = ImpurityMaterials.create(CeramicProcess.ash());
            CompoundTag contract = heatContract(plan);
            committing = true;
            try {
                storage.getStackInSlot(2).shrink(1); storage.setStackInSlot(FLUE, flue); storage.setStackInSlot(ASH, ash);
                firing = contract;
            } finally { committing = false; }
        }
        workedAt = level.getGameTime();
        step(plan);
    }
    public void interact(Player player, ItemStack held) {
        if (!available() || !player.isAlive() || player.isSpectator() || player.level() != level
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (held.is(Items.STICK) && MaterialProfiles.isUnmodifiedFeed(held)) selectMode(mode.next());
        else if (held.isEmpty()) {
            int start = player.isShiftKeyDown() ? 0 : OUTPUT;
            if (start == 0) { batch.cancel(); firing = new CompoundTag(); result = ProcessingBatch.TickResult.IDLE; }
            for (int slot = start; slot < SLOTS; slot++) {
                var item = storage.getStackInSlot(slot).copy();
                if (item.isEmpty()) continue;
                storage.setStackInSlot(slot, ItemStack.EMPTY);
                if (!player.addItem(item) && !item.isEmpty()) player.drop(item, false);
            }
            setChanged();
        } else {
            for (int slot = 0; slot < OUTPUT; slot++) {
                var one = held.copyWithCount(1);
                if (!items.insertItem(slot, one, false).isEmpty()) continue;
                held.shrink(1); break;
            }
        }
        var inspection = inspect();
        if (!inspection.formed()) { player.displayClientMessage(inspection.message(), true); return; }
        var plan = plan();
        player.displayClientMessage(Component.translatable("message.astratech.ceramics.status",
                Component.translatable("mode.astratech.ceramics." + mode.name().toLowerCase(Locale.ROOT)),
                Component.translatable(plan == null ? "stage.astratech.ceramics.load" : "stage.astratech.ceramics." + plan.stage(progress())),
                progress(), plan == null ? 0 : plan.ticks(),
                Component.translatable("status.astratech.ceramics." + result.name().toLowerCase(Locale.ROOT))), true);
    }
    @Override public void setRemoved() { generation++; super.setRemoved(); }
    public void recoverOnRemoval() {
        if (released || committing || !(level instanceof ServerLevel) || !level.hasChunkAt(worldPosition)
                || level.getBlockEntity(worldPosition) != this) return;
        ItemStack body = new ItemStack(getBlockState().getBlock()); saveToItem(body);
        released = true; generation++; invalidateCapabilities(worldPosition); clear();
        Block.popResource(level, worldPosition, body); setChanged();
    }
    private void clear() {
        for (int slot = 0; slot < SLOTS; slot++) storage.setStackInSlot(slot, ItemStack.EMPTY);
        batch.cancel(); firing = new CompoundTag(); workedAt = Long.MIN_VALUE; result = ProcessingBatch.TickResult.IDLE;
        cached = null;
    }
    private CompoundTag state(RegistryAccess registries) {
        var state = new CompoundTag(); state.putInt("Version", 1); state.putString("Mode", mode.name());
        state.putLong("WorkedAt", workedAt); state.put("Inventory", storage.serializeNBT());
        state.put("Batch", batch.save(registries)); state.put("Firing", firing.copy()); return state;
    }
    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries); tag.put(STATE_KEY, quarantine == null ? state(registries) : quarantine.copy());
    }
    private static boolean output(ItemStack stack, int slot) {
        if (slot == FLUE) return CeramicProcess.packet(stack).equals(CeramicProcess.flue());
        if (slot == ASH) return CeramicProcess.packet(stack).equals(CeramicProcess.ash());
        return (stack.is(CeramicsContent.FIREBRICK.get()) || stack.is(CeramicsContent.PORCELAIN_INSULATOR.get())) && MaterialProfiles.isUnmodifiedFeed(stack)
                || !CeramicProcess.packet(stack).equals(MaterialLedger.EMPTY);
    }
    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        renewPorts(); released = false; committing = false; quarantine = null; clear();
        mode = heated ? CeramicProcess.Mode.CALCINE : CeramicProcess.Mode.WASH;
        Tag raw = tag.get(STATE_KEY); if (raw == null) return;
        try {
            if (!(raw instanceof CompoundTag state)
                    || !state.getAllKeys().equals(Set.of("Version", "Mode", "WorkedAt", "Inventory", "Batch", "Firing"))
                    || !state.contains("Version", Tag.TAG_INT) || state.getInt("Version") != 1
                    || !state.contains("Mode", Tag.TAG_STRING) || !state.contains("WorkedAt", Tag.TAG_LONG)
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("Batch", Tag.TAG_COMPOUND)
                    || !state.contains("Firing", Tag.TAG_COMPOUND)) throw new IllegalArgumentException("Invalid ceramic state");
            mode = CeramicProcess.Mode.valueOf(state.getString("Mode"));
            if (mode.heated != heated) throw new IllegalArgumentException("Wrong ceramic station");
            var stored = state.getCompound("Inventory");
            if (!stored.getAllKeys().equals(Set.of("Size", "Items")) || !stored.contains("Size", Tag.TAG_INT)
                    || stored.getInt("Size") != SLOTS || !(stored.get("Items") instanceof ListTag entries)
                    || entries.getElementType() != Tag.TAG_END && entries.getElementType() != Tag.TAG_COMPOUND
                    || entries.size() > SLOTS) throw new IllegalArgumentException("Invalid ceramic inventory");
            ItemStack[] decoded = new ItemStack[SLOTS]; Arrays.fill(decoded, ItemStack.EMPTY);
            for (var entry : entries) {
                CompoundTag item = (CompoundTag) entry; int slot = item.getInt("Slot");
                if (!item.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty())
                    throw new IllegalArgumentException("Duplicate ceramic slot");
                var stack = ItemStack.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries), item).result().orElseThrow();
                if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()
                        || (slot < OUTPUT ? !CeramicProcess.accepts(mode, slot, stack) : !output(stack, slot)))
                    throw new IllegalArgumentException("Noncanonical ceramic stack");
                decoded[slot] = stack;
            }
            for (int slot = 0; slot < SLOTS; slot++) storage.setStackInSlot(slot, decoded[slot]);
            if (!stored.equals(storage.serializeNBT())) throw new IllegalArgumentException("Unknown inventory fields");
            workedAt = state.getLong("WorkedAt");
            if (workedAt < 0 && workedAt != Long.MIN_VALUE || level != null && workedAt > level.getGameTime())
                throw new IllegalArgumentException("Invalid ceramic clock");
            batch.load(state.getCompound("Batch"), registries);
            if (!batch.save(registries).equals(state.getCompound("Batch"))) throw new IllegalArgumentException("Invalid ceramic work");
            firing = state.getCompound("Firing").copy();
            if (!firing.isEmpty() && batch.activeRecipe() == null)
                throw new IllegalArgumentException("Paid ceramic heat has no active charge");
            if (batch.activeRecipe() != null || !firing.isEmpty()) {
                var plan = plan();
                if (plan == null || !matchesWork(plan, registries) || workedAt == Long.MIN_VALUE
                        || (heated ? firing.isEmpty() || !firing.equals(heatContract(plan)) : !firing.isEmpty()))
                    throw new IllegalArgumentException("Unpaid or changed ceramic charge");
            }
        } catch (RuntimeException invalid) { quarantine = raw.copy(); clear(); generation++; }
    }
}
