package org.astratech.content.uraniumfuel;

import java.util.List;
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
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.ProcessingTransaction;

/** Manual density separation with atomic concentrate and tailings outputs. */
public final class UraniumSeparationBenchBlockEntity extends BlockEntity {
    public static final int INPUT = 0;
    public static final int CONCENTRATE = 1;
    public static final int TAILINGS = 2;
    public static final int SLOTS = 3;
    public static final int STROKE_INTERVAL = FormingBlockEntity.STROKE_INTERVAL;
    private int progress;
    private long lastStroke = Long.MIN_VALUE;
    private ItemStack pinnedFeed = ItemStack.EMPTY;
    private boolean released;
    private Tag quarantine;
    private Status status = Status.NEEDS_FEED;
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot == INPUT && UraniumBeneficiationProcess.accepts(stack);
        }
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private final IItemHandler automation = new IItemHandler() {
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot).copy(); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return available() && slot == INPUT ? inventory.insertItem(slot, stack, simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return available() && slot > INPUT && slot < SLOTS
                    ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return available() && inventory.isItemValid(slot, stack);
        }
    };

    public UraniumSeparationBenchBlockEntity(BlockPos pos, BlockState state) {
        super(UraniumFuelContent.SEPARATION_BENCH_ENTITY.get(), pos, state);
    }

    public IItemHandler items() { return automation; }
    public int progress() { return progress; }
    public Status status() { return quarantine == null ? status : Status.QUARANTINED; }
    private boolean available() {
        return !released && quarantine == null && !isRemoved() && level instanceof ServerLevel
                && level.getBlockEntity(worldPosition) == this;
    }
    private boolean validPlayer(Player player) {
        return available() && player.level() == level && player.isAlive() && !player.isSpectator()
                && player.distanceToSqr(worldPosition.getCenter()) <= 64.0;
    }

    public void interact(Player player, ItemStack held) {
        if (!validPlayer(player)) { showStatus(player); return; }
        if (player.isShiftKeyDown()) collect(player);
        else if (held.isEmpty()) stroke(player);
        else if (UraniumBeneficiationProcess.accepts(held)) {
            ItemStack remainder = automation.insertItem(INPUT, held.copy(), false);
            held.shrink(held.getCount() - remainder.getCount());
            status = Status.READY;
        } else status = Status.INVALID_FEED;
        showStatus(player);
    }

    public void stroke(Player player) {
        if (!validPlayer(player) || !player.getMainHandItem().isEmpty()) return;
        ItemStack feed = inventory.getStackInSlot(INPUT);
        if (!UraniumBeneficiationProcess.accepts(feed)) {
            cancel(); status = feed.isEmpty() ? Status.NEEDS_FEED : Status.INVALID_FEED; setChanged(); return;
        }
        if (!pinnedFeed.isEmpty() && !ItemStack.isSameItemSameTags(pinnedFeed, feed)) {
            cancel(); status = Status.FEED_CHANGED; setChanged(); return;
        }
        List<ItemStack> products = UraniumBeneficiationProcess.products();
        var prepared = ProcessingTransaction.prepare(inventory,
                List.of(new ProcessingTransaction.Consumption(INPUT, feed, 1)),
                List.of(new ProcessingTransaction.Production(CONCENTRATE, products.get(0)),
                        new ProcessingTransaction.Production(TAILINGS, products.get(1))), slot -> slot > INPUT && slot < SLOTS);
        if (!prepared.ready()) { status = Status.OUTPUT_BLOCKED; setChanged(); return; }
        long now = level.getGameTime();
        if (lastStroke != Long.MIN_VALUE && now - lastStroke < STROKE_INTERVAL) {
            status = Status.RATE_LIMITED; return;
        }
        if (progress + 1 < UraniumBeneficiationProcess.STROKES) {
            pinnedFeed = feed.copyWithCount(1);
            progress++;
            status = Status.WORKING;
        } else {
            ProcessingTransaction.Result result = ProcessingTransaction.commit(prepared);
            if (result != ProcessingTransaction.Result.COMMITTED) { status = Status.OUTPUT_BLOCKED; return; }
            cancel();
            status = Status.COMPLETED;
            MaterialProcessRuntime.onAtomicCommit((ServerLevel) level, worldPosition, result);
        }
        lastStroke = now;
        setChanged();
    }

    private void cancel() { progress = 0; pinnedFeed = ItemStack.EMPTY; }
    public void collect(Player player) {
        if (!validPlayer(player)) return;
        cancel();
        for (int slot = 0; slot < SLOTS; slot++) {
            ItemStack recovered = inventory.extractItem(slot, 64, false);
            if (!recovered.isEmpty() && !player.addItem(recovered) && !recovered.isEmpty()) player.drop(recovered, false);
        }
        status = Status.NEEDS_FEED;
        setChanged();
    }
    private void showStatus(Player player) {
        if (level == null || level.isClientSide || player.level() != level) return;
        player.displayClientMessage(Component.translatable(
                "message.astratech.uranium_separation." + status().name().toLowerCase(java.util.Locale.ROOT),
                progress, UraniumBeneficiationProcess.STROKES), true);
    }

    public void recoverOnRemoval() {
        if (released || !(level instanceof ServerLevel) || level.getBlockEntity(worldPosition) != this) return;
        ItemStack body = new ItemStack(getBlockState().getBlock());
        saveToItem(body);
        released = true;
        cancel();
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        Block.popResource(level, worldPosition, body);
        setChanged();
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        if (quarantine != null) tag.put("UraniumSeparationState", quarantine.copy());
        else {
            CompoundTag state = new CompoundTag();
            state.putInt("Version", 1);
            state.put("Inventory", inventory.serializeNBT());
            state.putInt("Progress", progress);
            state.put("Snapshot", pinnedFeed.isEmpty() ? new CompoundTag() : pinnedFeed.save(new net.minecraft.nbt.CompoundTag()));
            state.putLong("LastStroke", lastStroke);
            state.put("Definition", UraniumBeneficiationProcess.definition().fingerprint());
            tag.put("UraniumSeparationState", state);
        }
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        released = false; quarantine = null; cancel(); lastStroke = Long.MIN_VALUE; status = Status.NEEDS_FEED;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        Tag raw = tag.get("UraniumSeparationState");
        if (raw == null) return;
        try {
            if (!(raw instanceof CompoundTag state) || state.getInt("Version") != 1
                    || !state.getAllKeys().equals(Set.of("Version", "Inventory", "Progress", "Snapshot", "LastStroke", "Definition"))
                    || !state.contains("Version", Tag.TAG_INT) || !state.contains("Progress", Tag.TAG_INT)
                    || !state.contains("LastStroke", Tag.TAG_LONG) || !state.contains("Snapshot", Tag.TAG_COMPOUND)
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("Definition", Tag.TAG_COMPOUND)
                    || !state.getCompound("Definition").equals(UraniumBeneficiationProcess.definition().fingerprint())) {
                throw new IllegalArgumentException("Unknown uranium separation state");
            }
            CompoundTag stored = state.getCompound("Inventory");
            if (!stored.getAllKeys().equals(Set.of("Size", "Items"))
                    || !stored.contains("Size", Tag.TAG_INT) || stored.getInt("Size") != SLOTS
                    || !stored.contains("Items", Tag.TAG_LIST)) throw new IllegalArgumentException("Invalid inventory");
            ListTag items = stored.getList("Items", Tag.TAG_COMPOUND);
            if (items.size() != ((ListTag) stored.get("Items")).size() || items.size() > SLOTS) {
                throw new IllegalArgumentException("Invalid inventory entries");
            }
            ItemStack[] decoded = { ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY };
            for (int index = 0; index < items.size(); index++) {
                CompoundTag entry = items.getCompound(index);
                int slot = entry.getInt("Slot");
                if (!entry.contains("Slot", Tag.TAG_INT) || slot < 0 || slot >= SLOTS || !decoded[slot].isEmpty()) {
                    throw new IllegalArgumentException("Invalid or duplicate slot");
                }
                ItemStack stack = ItemStack.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries), entry)
                        .result().orElseThrow();
                if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()
                        || slot == INPUT && !UraniumBeneficiationProcess.accepts(stack)) {
                    throw new IllegalArgumentException("Invalid saved feed or stack count");
                }
                CompoundTag canonical = (CompoundTag) stack.save(new net.minecraft.nbt.CompoundTag());
                canonical.putInt("Slot", slot);
                if (!entry.equals(canonical)) throw new IllegalArgumentException("Unrecognized saved item data");
                decoded[slot] = stack;
            }
            ItemStack input = decoded[INPUT];
            int savedProgress = state.getInt("Progress");
            CompoundTag snapshot = state.getCompound("Snapshot");
            if (savedProgress < 0 || savedProgress >= UraniumBeneficiationProcess.STROKES
                    || (savedProgress == 0) != snapshot.isEmpty()) throw new IllegalArgumentException("Invalid work state");
            ItemStack savedFeed = snapshot.isEmpty() ? ItemStack.EMPTY : ItemStack.of(snapshot);
            if (savedProgress > 0 && (state.getLong("LastStroke") == Long.MIN_VALUE
                    || savedFeed.getCount() != 1 || !savedFeed.save(new net.minecraft.nbt.CompoundTag()).equals(snapshot)
                    || !UraniumBeneficiationProcess.accepts(savedFeed)
                    || !ItemStack.isSameItemSameTags(savedFeed, input))) {
                throw new IllegalArgumentException("Saved work does not match actual feed");
            }
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            progress = savedProgress; pinnedFeed = savedFeed.isEmpty() ? ItemStack.EMPTY : savedFeed.copyWithCount(1);
            lastStroke = state.getLong("LastStroke");
            status = progress > 0 ? Status.WORKING : input.isEmpty() ? Status.NEEDS_FEED : Status.READY;
        } catch (RuntimeException invalid) {
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
            cancel(); quarantine = raw.copy();
        }
    }

    public enum Status { NEEDS_FEED, INVALID_FEED, READY, WORKING, RATE_LIMITED, OUTPUT_BLOCKED, FEED_CHANGED, COMPLETED, QUARANTINED }
}
