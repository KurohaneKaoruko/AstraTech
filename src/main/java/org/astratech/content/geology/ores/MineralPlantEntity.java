package org.astratech.content.geology.ores;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialProcessRuntime.Result;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingInventory;
import org.astratech.content.processing.ProcessingStructure;
import org.astratech.content.processing.ProcessingStructure.Requirement;
import org.astratech.content.processing.SealedFurnaceChamber;
import org.astratech.material.MaterialNames;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Two independent machines sharing the existing paid, atomic material transaction runner. */
public final class MineralPlantEntity extends BlockEntity {
    public static final int CAPACITY = 48000;
    private static final SealedFurnaceChamber FURNACE = new SealedFurnaceChamber(
            () -> MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get(), SealedFurnaceChamber.Port.BASE,
            () -> ModContent.KILN_BRICKS.get(), Optional.empty());
    private final boolean sorter;
    private final ProcessingInventory inventory;
    private final ProcessingBatch batch = new ProcessingBatch();
    private final boolean[] outputs;
    private final List<Requirement> sorterParts;
    private boolean released;
    private int energy;
    private int received;
    private long receivedAt = Long.MIN_VALUE;
    private long workedAt = Long.MIN_VALUE;
    private Result last = Result.IDLE;
    private MineralProcesses.Plan cached;
    private int selected;
    private IItemHandler items;
    private IEnergyStorage power;

    // An in-place reload reuses the block entity. A handle to the old batch must never
    // become a handle to the fresh one, even when an automation neighbour caches it.
    private final class EnergyPort implements IEnergyStorage {
        private boolean live() { return this == power && available(); }
        @Override public int receiveEnergy(int request, boolean simulate) {
            if (!live() || request <= 0) return 0;
            long now = level.getGameTime();
            int used = now == receivedAt ? received : 0;
            int amount = Math.min(CAPACITY - energy, Math.min(2000 - used, request));
            if (!simulate && amount > 0) {
                receivedAt = now;
                received = used + amount;
                energy += amount;
                setChanged();
            }
            return amount;
        }
        @Override public int extractEnergy(int maxExtract, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return live() ? energy : 0; }
        @Override public int getMaxEnergyStored() { return CAPACITY; }
        @Override public boolean canReceive() { return live(); }
        @Override public boolean canExtract() { return false; }
    }

    private final class ItemPort implements IItemHandler {
        private final IItemHandler delegate = inventory.automationInventory();
        @Override public int getSlots() { return delegate.getSlots(); }
        @Override public int getSlotLimit(int slot) { return delegate.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return this == items && delegate.isItemValid(slot, stack);
        }
        @Override public ItemStack getStackInSlot(int slot) {
            return this == items ? delegate.getStackInSlot(slot).copy() : ItemStack.EMPTY;
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return this == items ? delegate.insertItem(slot, stack.copy(), simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return this == items ? delegate.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
    }

    private void renewPorts() {
        power = new EnergyPort();
        items = new ItemPort();
    }

    @Override public void setRemoved() {
        renewPorts();
        super.setRemoved();
    }

    public MineralPlantEntity(BlockPos pos, BlockState state) {
        super(MineralDeposits.PLANT.get(), pos, state);
        sorter = state.is(MaterialBlocks.RESIDUE_SORTING_BENCH.get());
        inventory = new ProcessingInventory(sorter ? 1 : 2, 8, this::validInput, this::dirty, this::available);
        outputs = new boolean[inventory.menuInventory().getSlots()];
        Arrays.fill(outputs, inventory.outputStart(), outputs.length, true);
        sorterParts = sorter ? sorterStructure() : List.of();
        renewPorts();
    }

    private void dirty() { cached = null; setChanged(); }
    private boolean available() {
        return !released && !isRemoved() && level instanceof ServerLevel && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this;
    }
    public IEnergyStorage power() { return power; }
    public IItemHandler items() { return items; }
    public int progress() { return batch.progress(); }
    public int selectedProcess() { return selected; }
    public boolean selectNextProcess() {
        if (sorter || batch.activeRecipe() != null) return false;
        var options = MineralProcesses.options(inventory.menuInventory().getStackInSlot(0));
        if (options.size() < 2) return false;
        selected = Math.floorMod(selected + 1, options.size());
        dirty();
        return true;
    }
    public int cost() { return sorter ? 16 : 32; }
    public ProcessingStructure.Inspection inspect() {
        var front = getBlockState().getValue(MineralPlantBlock.FACING);
        return sorter ? ProcessingStructure.inspect(level, worldPosition, front, sorterParts)
                : FURNACE.inspect(level, worldPosition, front);
    }

    private static Requirement part(int x, int y, int z, Block block) {
        return Requirement.block(x, y, z, block, block.getName());
    }
    private static List<Requirement> sorterStructure() {
        return List.of(part(-1, 0, 0, MineralProcessingContent.FINE_CHUTE.get()),
                part(1, 0, 0, MineralProcessingContent.COARSE_CHUTE.get()),
                part(0, 1, 0, MineralProcessingContent.SIZING_SCREEN.get()),
                part(0, 0, 1, Blocks.IRON_BLOCK));
    }

    private boolean validInput(int slot, ItemStack stack) {
        ItemStack primary = slot == 0 ? stack : inventory.menuInventory().getStackInSlot(0);
        if (!MineralProcesses.accepts(sorter, slot, stack, primary, selected)) return false;
        if (sorter) return true;
        ItemStack other = inventory.menuInventory().getStackInSlot(1 - slot);
        if (other.isEmpty()) return true;
        return (slot == 0 ? MineralProcesses.react(stack, other, selected) : MineralProcesses.react(other, stack, selected)) != null;
    }

    private MineralProcesses.Plan plan() {
        if (cached != null) return cached;
        var slots = inventory.menuInventory();
        cached = sorter ? MineralProcesses.sort(slots.getStackInSlot(0))
                : MineralProcesses.react(slots.getStackInSlot(0), slots.getStackInSlot(1), selected);
        return cached;
    }

    public static void tick(Level world, BlockPos pos, BlockState state, MineralPlantEntity machine) {
        if (!(world instanceof ServerLevel server) || machine.energy < machine.cost() || !machine.available()
                || machine.workedAt == world.getGameTime() || machine.inventory.menuInventory().getStackInSlot(0).isEmpty()) return;
        machine.workedAt = server.getGameTime();
        machine.work(server);
    }

    private void work(ServerLevel server) {
        if (!inspect().formed()) return;
        var plan = plan();
        if (plan == null) return;
        var slots = inventory.menuInventory();
        var reserved = new ArrayList<MaterialProcessRuntime.SlotInput>();
        CompoundTag snapshot = new CompoundTag();
        for (int slot = 0; slot < inventory.inputSlots(); slot++) {
            var stack = slots.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            reserved.add(new MaterialProcessRuntime.SlotInput(slot, stack, 1));
            snapshot.put("Input" + slot, stack.copyWithCount(1).save(new CompoundTag()));
        }
        last = MaterialProcessRuntime.tick(server, worldPosition, plan.definition(), batch, slots, reserved,
                plan.products(), snapshot, true, true, outputs);
        if (last == Result.PROGRESSED || last == Result.COMPLETED) energy -= cost();
        if (last != Result.OUTPUT_BLOCKED) setChanged();
    }

    public void interact(Player player, ItemStack held) {
        if (!available() || !player.isAlive() || player.isSpectator() || player.level() != level
                || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        if (!sorter && held.is(net.minecraft.world.item.Items.STICK)) {
            var options = MineralProcesses.options(inventory.menuInventory().getStackInSlot(0));
            if (options.isEmpty()) return;
            if (batch.activeRecipe() != null) {
                player.displayClientMessage(Component.translatable("mineral.astratech.busy"), true);
                return;
            }
            selectNextProcess();
            int mode = Math.floorMod(selected, options.size());
            var route = options.get(mode);
            player.displayClientMessage(Component.translatable("mineral.astratech.selected", mode + 1,
                    options.size(), MineralDeposits.method(route.method()),
                    MaterialNames.material(MineralDeposits.phase(route.outputs().keySet().iterator().next()))), true);
            return;
        }
        if (held.isEmpty()) collect(player, player.isShiftKeyDown());
        else if (!insert(player, held)) {
            player.displayClientMessage(Component.translatable("mineral.astratech.invalid"), true);
            return;
        }
        player.displayClientMessage(status(), true);
    }

    private boolean insert(Player player, ItemStack held) {
        for (int slot = 0; slot < inventory.inputSlots(); slot++) {
            if (!items().insertItem(slot, held.copyWithCount(1), false).isEmpty()) continue;
            if (!player.getAbilities().instabuild) held.shrink(1);
            return true;
        }
        return false;
    }

    private Component status() {
        var inspection = inspect();
        if (!inspection.formed()) return inspection.message();
        var plan = plan();
        if (plan == null) {
            var reaction = MineralProcesses.reaction(MineralProcesses.read(inventory.menuInventory().getStackInSlot(0)), selected);
            if (reaction != null && !reaction.reagent().isEmpty()) return Component.translatable("mineral.astratech.needs",
                    MaterialNames.material(MineralDeposits.phase(reaction.reagent())));
            return Component.translatable("mineral.astratech.ready", energy);
        }
        if (last == Result.OUTPUT_BLOCKED) return Component.translatable("mineral.astratech.blocked");
        return Component.translatable("mineral.astratech.work", MineralDeposits.method(plan.method()),
                progress(), plan.ticks(), energy, (plan.ticks() - progress()) * cost());
    }

    private void collect(Player player, boolean all) {
        if (all) batch.cancel();
        var slots = inventory.menuInventory();
        for (int i = all ? 0 : inventory.outputStart(); i < slots.getSlots(); i++) {
            var item = slots.getStackInSlot(i).copy();
            if (item.isEmpty()) continue;
            slots.setStackInSlot(i, ItemStack.EMPTY);
            if (!player.addItem(item) && !item.isEmpty()) player.drop(item, false);
        }
        last = Result.IDLE;
        setChanged();
    }

    void drop() {
        if (released || !(level instanceof ServerLevel)) return;
        released = true;
        var slots = inventory.menuInventory();
        for (int i = 0; i < slots.getSlots(); i++) {
            var stack = slots.getStackInSlot(i);
            slots.setStackInSlot(i, ItemStack.EMPTY);
            if (!stack.isEmpty()) Block.popResource(level, worldPosition, stack);
        }
        batch.cancel();
        setChanged();
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put("Inventory", inventory.menuInventory().serializeNBT());
        tag.put("Batch", batch.save(registries));
        tag.putInt("Energy", energy);
        tag.putInt("ProcessMode", selected);
        tag.putInt("Received", received);
        tag.putLong("ReceivedAt", receivedAt);
        tag.putLong("WorkedAt", workedAt);
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        var storage = tag.getCompound("Inventory");
        if (storage.getInt("Size") != outputs.length) throw new IllegalArgumentException("Mineral inventory size mismatch");
        inventory.menuInventory().deserializeNBT(storage);
        batch.load(tag.getCompound("Batch"), registries);
        energy = net.minecraft.util.Mth.clamp(tag.getInt("Energy"), 0, CAPACITY);
        selected = Math.max(0, tag.getInt("ProcessMode"));
        received = net.minecraft.util.Mth.clamp(tag.getInt("Received"), 0, 2000);
        receivedAt = tag.getLong("ReceivedAt");
        workedAt = tag.getLong("WorkedAt");
        cached = null;
        last = Result.IDLE;
        renewPorts();
        if (level != null) invalidateCapabilities(worldPosition);
    }
}
