package org.astratech.content.tinbronze;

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
import net.minecraft.world.item.Items;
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

/** External FE is the game heat-work budget and pays only for real progress; feed, captured gas and all tails commit together. */
public final class MetallurgicalRetortBlockEntity extends BlockEntity implements MenuProvider {
    public static final int OUTPUT_START = 2;
    public static final int SLOTS = 8;
    public static final int CAPACITY = 32_000;
    public static final int MAX_RECEIVE = 512;
    private final ProcessingBatch batch = new ProcessingBatch();
    private MaterialProcessRuntime.Result result = MaterialProcessRuntime.Result.IDLE;
    private int energy;
    private int castingForm;
    private boolean released;
    private boolean committing;
    private Tag quarantine;
    private long lastProcessTick = Long.MIN_VALUE;
    private final ItemStackHandler inventory = new ItemStackHandler(SLOTS) {
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return slot < OUTPUT_START && TinBronzeProcess.accepts(slot, stack);
        }
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    private final IItemHandler items = new IItemHandler() {
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot).copy(); }
        @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return available() && inventory.isItemValid(slot, stack);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!available() || slot < 0 || slot >= OUTPUT_START) return stack;
            if (slot == 0 && inventory.getStackInSlot(1).isEmpty() && batch.activeRecipe() == null
                    && MetalCastingProcess.metal(stack) != null) {
                ItemStack combined = MetalCastingProcess.combine(inventory.getStackInSlot(0), stack);
                if (combined.isEmpty()) return stack;
                if (!simulate) inventory.setStackInSlot(0, combined);
                return ItemStack.EMPTY;
            }
            return inventory.insertItem(slot, stack, simulate);
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return available() && slot >= OUTPUT_START ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
    };
    /** Menu mutations pass through the same live-instance gate as automation. */
    private final IItemHandlerModifiable playerItems = new IItemHandlerModifiable() {
        @Override public int getSlots() { return SLOTS; }
        @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot).copy(); }
        @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return available() && inventory.isItemValid(slot, stack);
        }
        @Override public void setStackInSlot(int slot, ItemStack stack) {
            if (!available()) return;
            ItemStack previous = inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && (stack.getCount() > Math.min(stack.getMaxStackSize(), getSlotLimit(slot))
                    || slot < OUTPUT_START && !TinBronzeProcess.accepts(slot, stack)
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
            if (!available()) return ItemStack.EMPTY;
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
        @Override public int getEnergyStored() { return energy; }
        @Override public int getMaxEnergyStored() { return CAPACITY; }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return available(); }
    };

    public MetallurgicalRetortBlockEntity(BlockPos pos, BlockState state) { super(TinBronzeContent.ENTITY.get(), pos, state); }
    public IItemHandler items() { return items; }
    public IItemHandlerModifiable playerInventory() { return playerItems; }
    public IItemHandlerModifiable menuInventory() { return playerItems; }
    public ProcessingStructure.Inspection inspect() { return inspection(); }
    @Override public Component getDisplayName() {
        return Component.translatable("block.astratech.metallurgical_retort");
    }
    @Override public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new MetallurgicalRetortMenu(id, playerInventory, this);
    }
    public IEnergyStorage energyStorage() { return power; }
    public int progress() { return batch.progress(); }
    public int castingForm() { return castingForm; }
    public boolean selectCastingForm(int form) {
        if (!available() || form < 0 || form > 2 || batch.activeRecipe() != null) return false;
        castingForm = form;
        setChanged();
        return true;
    }
    public MaterialProcessRuntime.Result result() { return result; }
    public boolean quarantined() { return quarantine != null; }

    private boolean available() {
        return !released && !committing && quarantine == null && !isRemoved() && level instanceof ServerLevel
                && level.getBlockEntity(worldPosition) == this;
    }

    public ProcessingStructure.Inspection inspection() {
        return MetallurgicalRetortStructure.inspect(level, worldPosition, getBlockState().getValue(MetallurgicalRetortBlock.FACING));
    }

    public void processTick() {
        if (!available() || lastProcessTick == level.getGameTime()) return;
        lastProcessTick = level.getGameTime(); // Multiple capability callers cannot multiply the heat budget.
        if (!inspection().formed()) {
            update(MaterialProcessRuntime.Result.NEEDS_STRUCTURE);
            return;
        }
        try {
            var plan = TinBronzeProcess.prepare(inventory.getStackInSlot(0), inventory.getStackInSlot(1), castingForm);
            if (plan == null) {
                batch.cancel();
                update(MaterialProcessRuntime.Result.IDLE);
                return;
            }
            boolean[] outputs = new boolean[SLOTS];
            Arrays.fill(outputs, OUTPUT_START, SLOTS, true);
            boolean paid = batch.progress() >= TinBronzeProcess.DURATION;
            committing = true;
            try {
                result = MaterialProcessRuntime.tick((ServerLevel) level, worldPosition, plan.definition(), batch, inventory,
                        plan.inputs(), plan.products(), plan.snapshot(), true,
                        paid || energy >= TinBronzeProcess.FE_PER_TICK, outputs);
                if (result == MaterialProcessRuntime.Result.PROGRESSED) energy -= TinBronzeProcess.FE_PER_TICK;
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
        Component status = quarantine != null ? Component.translatable("message.astratech.tin_bronze.quarantined")
                : !structure.formed() ? Component.translatable("message.astratech.tin_bronze.structure",
                        structure.expected(), structure.position().toShortString())
                : Component.translatable("message.astratech.tin_bronze." + result.name().toLowerCase(java.util.Locale.ROOT));
        player.displayClientMessage(Component.translatable("message.astratech.tin_bronze.status", status, progress(),
                TinBronzeProcess.DURATION, energy, CAPACITY), true);
    }

    public void recoverOnRemoval() {
        if (released || !(level instanceof ServerLevel)) return;
        ItemStack body = new ItemStack(getBlockState().getBlock());
        saveToItem(body);
        released = true;
        batch.cancel();
        energy = 0;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        Block.popResource(level, worldPosition, body);
        setChanged();
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        if (quarantine != null) tag.put("RetortState", quarantine.copy());
        else {
            CompoundTag state = new CompoundTag();
            state.putInt("Version", 2);
            state.putInt("CastingForm", castingForm);
            state.putInt("Energy", energy);
            state.put("Inventory", inventory.serializeNBT());
            state.put("Batch", batch.save(registries));
            tag.put("RetortState", state);
        }
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        released = false;
        castingForm = 0;
        quarantine = null;
        energy = 0;
        batch.cancel();
        result = MaterialProcessRuntime.Result.IDLE;
        lastProcessTick = Long.MIN_VALUE;
        for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
        Tag raw = tag.get("RetortState");
        if (raw == null) return;
        try {
            if (!(raw instanceof CompoundTag state) || !(state.getInt("Version") == 1 && state.getAllKeys().equals(Set.of("Version", "Energy", "Inventory", "Batch"))
                    || state.getInt("Version") == 2 && state.getAllKeys().equals(Set.of("Version", "Energy", "Inventory", "Batch", "CastingForm"))
                    && state.contains("CastingForm", Tag.TAG_INT) && state.getInt("CastingForm") >= 0 && state.getInt("CastingForm") <= 2)
                    || !state.contains("Version", Tag.TAG_INT)
                    || !state.contains("Energy", Tag.TAG_INT) || state.getInt("Energy") < 0 || state.getInt("Energy") > CAPACITY
                    || !state.contains("Inventory", Tag.TAG_COMPOUND) || !state.contains("Batch", Tag.TAG_COMPOUND)) {
                throw new IllegalArgumentException("Invalid furnace state");
            }
            castingForm = state.getInt("CastingForm");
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
                        || slot < OUTPUT_START && !TinBronzeProcess.accepts(slot, stack)) {
                    throw new IllegalArgumentException("Invalid saved furnace input");
                }
                decoded[slot] = stack;
            }
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, decoded[slot]);
            energy = state.getInt("Energy");
            CompoundTag savedBatch = state.getCompound("Batch").copy();
            CompoundTag snapshot = savedBatch.getCompound("InputSnapshot");
            if (decoded[0].is(Items.COPPER_INGOT) && !decoded[0].hasTag()
                    && savedBatch.getString("Recipe").equals(TinBronzeProcess.ALLOYING_CASTING.toString())
                    && savedBatch.getInt("Duration") == TinBronzeProcess.DURATION
                    && snapshot.getString("Mode").equals(TinBronzeProcess.Mode.ALLOYING_CASTING.name())
                    && snapshot.getString("Feed").equals("1 astratech:copper_sample{}")) {
                snapshot.putString("Feed", "1 minecraft:copper_ingot{}");
            }
            batch.load(savedBatch, registries);
            if (!batch.save(registries).equals(savedBatch)) {
                throw new IllegalArgumentException("Invalid saved furnace batch");
            }
        } catch (RuntimeException invalid) {
            for (int slot = 0; slot < SLOTS; slot++) inventory.setStackInSlot(slot, ItemStack.EMPTY);
            batch.cancel();
            energy = 0;
            quarantine = raw.copy();
        }
    }
}
