package org.astratech.content.standardization;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.nativepower.MechanicalWorkReceiver;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingInventory;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.content.processing.WorkshopLine;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialForms;
import org.astratech.material.MaterialLedger;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialItems;

/** Consolidates explicit standard gram/kilogram stacks without merging distinct material lots. */
public final class StandardizationBlockEntity extends BlockEntity implements MechanicalWorkReceiver {
    public static final int INPUT_SLOTS = 9;
    public static final int OUTPUT_SLOTS = 36;
    public static final int SHELL_SLOT = INPUT_SLOTS - 1;
    private static final int OPERATION_INTERVAL = 4;

    private boolean committing;
    private boolean notifyAfterPayment;
    private final WorkshopLine line = new WorkshopLine();
    private final ProcessingInventory inventory = new ProcessingInventory(INPUT_SLOTS, OUTPUT_SLOTS,
            this::acceptsInput,
            this::inventoryChanged, () -> !committing && operational());
    private MaterialLedger remainder = MaterialLedger.EMPTY;
    private Tag quarantinedRemainder;
    private boolean quarantinedMachineDropped;
    private Status status = Status.IDLE;
    private long lastOperation = Long.MIN_VALUE;

    public StandardizationBlockEntity(BlockPos pos, BlockState state) {
        super(StandardizationContent.STANDARDIZATION_ENTITY.get(), pos, state);
    }

    @Override public Level mechanicalLevel() { return level; }
    @Override public BlockPos mechanicalPosition() { return worldPosition; }

    private static boolean emptyShell(ItemStack stack) {
        return stack.is(MaterialItems.MATERIAL_CANISTER.get()) && stack.getCount() == 1 && !stack.hasTag();
    }

    private boolean acceptsInput(int slot, ItemStack stack) {
        return !MaterialForms.containsMixedGases(remainder)
                && (slot == SHELL_SLOT && emptyShell(stack) || validInput(stack));
    }

    private static boolean validInput(ItemStack stack) {
        if (stack.getItem() instanceof MaterialCanisterItem) {
            return MaterialCanisterItem.contents(stack).filter(load -> load.totalMicrograms() > 0).isPresent();
        }
        try {
            MaterialLedger ledger = MaterialStackPacking.readCanonicalStack(stack);
            if (MaterialForms.containsMixedGases(ledger)) return false;
            var particles = MaterialStackData.get(stack, MaterialComponents.STANDARD_PARTICLE_COUNT);
            if (particles != null && StandardMaterials.isStandardItem(stack.getItem())) {
                return MaterialDefinitions.standardUnitParticleCount(StandardMaterials.requireLot(stack).identity(),
                        ledger.totalMicrograms() / stack.getCount()).filter(particles.particleCount()::equals).isPresent();
            }
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    public IItemHandler automationInventory() {
        return inventory.automationInventory();
    }

    public Status status() {
        return status;
    }

    boolean hasQuarantinedRemainder() {
        return quarantinedRemainder != null;
    }

    public enum Status {
        IDLE,
        READY,
        RATE_LIMITED,
        WAITING_FOR_WHOLE_GRAM,
        WAITING_FOR_UNITS,
        OUTPUT_BLOCKED,
        INVALID_MATERIAL
    }

    public static void tick(Level level, BlockPos pos, BlockState state, StandardizationBlockEntity machine) {
        if (machine.notifyAfterPayment && !machine.committing && machine.operational()) {
            machine.notifyAfterPayment = false;
            machine.notifyCompletion();
        }
        if (!machine.committing && !machine.hasQuarantinedRemainder()) machine.line.scale(level, pos, machine);
    }

    private void inventoryChanged() {
        if (!committing && !line.moving()) setChanged();
    }

    @Override
    public boolean operational() {
        return level instanceof ServerLevel && !isRemoved() && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this
                && getBlockState().is(StandardizationContent.STANDARDIZATION_MACHINE.get());
    }

    @Override
    public Direction facing() {
        return getBlockState().getValue(StandardizationBlock.FACING);
    }

    @Override
    public int receiveWork(int maximum, Direction side, boolean simulate) {
        if (maximum <= 0 || !operational() || side != facing().getOpposite() || committing) return 0;
        return process(simulate, true) == Status.READY ? 1 : 0;
    }

    public void operate(Player player) {
        if (!operational() || committing || player.level() != level || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                        worldPosition.getZ() + 0.5) > 64.0) {
            return;
        }
        status = process(false, false);
        showStatus(player);
    }

    public void applyExternalWorkBudget(int workUnits) {
        if (workUnits > 0 && operational() && !committing) status = process(false, false);
    }

    private Status process(boolean simulate, boolean shaft) {
        if (quarantinedRemainder != null || MaterialForms.containsMixedGases(remainder)) return Status.INVALID_MATERIAL;
        long now = level.getGameTime();
        if (lastOperation != Long.MIN_VALUE && now - lastOperation < OPERATION_INTERVAL) return Status.RATE_LIMITED;
        ItemStack shell = inventory.menuInventory().getStackInSlot(SHELL_SLOT);
        if (emptyShell(shell)) {
            try {
                return fillCanister(shell, simulate, shaft, now);
            } catch (IllegalArgumentException | ArithmeticException invalidMaterial) {
                return Status.INVALID_MATERIAL;
            }
        }
        int slot = 0;
        while (slot < INPUT_SLOTS && inventory.menuInventory().getStackInSlot(slot).isEmpty()) slot++;
        if (slot == INPUT_SLOTS && remainder.amountsMicrograms().isEmpty()) return Status.IDLE;
        ItemStack feed = slot == INPUT_SLOTS ? ItemStack.EMPTY : inventory.menuInventory().getStackInSlot(slot);
        boolean canister = feed.getItem() instanceof MaterialCanisterItem;
        MaterialStackPacking.PackingPlan packed;
        List<ItemStack> products;
        try {
            MaterialLedger unit = MaterialLedger.EMPTY;
            if (canister) {
                var payload = MaterialCanisterItem.contents(feed);
                if (payload.isEmpty() || payload.get().totalMicrograms() == 0) return Status.INVALID_MATERIAL;
                unit = payload.get();
            } else if (!feed.isEmpty()) {
                unit = MaterialStackPacking.readCanonicalStack(feed.copyWithCount(1));
                if (shaft && unit.amountsMicrograms().isEmpty()) return Status.IDLE;
            }
            if (MaterialForms.containsMixedGases(unit)) return Status.INVALID_MATERIAL;
            // Different pure gases arriving separately must never share an internal tail. Return the
            // previous lot intact, reserving space for it in the same transaction as the new feed.
            MaterialLedger total = remainder.plus(unit);
            boolean returnTail = MaterialForms.containsMixedGases(total);
            packed = MaterialStackPacking.prepareWholeStandardUnits(returnTail ? unit : total);
            if (!packed.ready()) return Status.INVALID_MATERIAL;
            products = new ArrayList<>(packed.stacks());
            if (returnTail) products.add(ImpurityMaterials.create(remainder));
        } catch (IllegalArgumentException | ArithmeticException invalidLedger) {
            return Status.INVALID_MATERIAL;
        }
        // Tare is returned separately and must fit in the same transaction as every material stack.
        if (canister) products.add(MaterialItems.MATERIAL_CANISTER.toStack());
        if (feed.is(org.astratech.registry.ModContent.IMPURITY.get())) products.add(ImpurityMaterials.emptyPacket());
        if (products.isEmpty() && (feed.isEmpty() || packed.remainder().equals(remainder))) return Status.WAITING_FOR_WHOLE_GRAM;
        List<ProcessingTransaction.Consumption> inputs = feed.isEmpty() ? List.of()
                : List.of(new ProcessingTransaction.Consumption(slot, feed, 1));
        return finishOperation(inputs, products, packed.remainder(), simulate, shaft, now);
    }

    private Status fillCanister(ItemStack shell, boolean simulate, boolean shaft, long now) {
        List<ProcessingTransaction.Consumption> inputs = new ArrayList<>();
        inputs.add(new ProcessingTransaction.Consumption(SHELL_SLOT, shell, 1));
        ItemStack filled = shell;
        for (int slot = 0; slot < SHELL_SLOT; slot++) {
            ItemStack material = inventory.menuInventory().getStackInSlot(slot);
            if (material.isEmpty()) continue;
            var exchange = MaterialCanisterItem.prepareFill(filled, material);
            if (exchange.isEmpty()) continue;
            int consumed = material.getCount() - exchange.get().material().getCount();
            inputs.add(new ProcessingTransaction.Consumption(slot, material, consumed));
            filled = exchange.get().canister();
        }
        if (inputs.size() == 1) return Status.WAITING_FOR_UNITS;
        return finishOperation(inputs, List.of(filled), remainder, simulate, shaft, now);
    }

    private Status finishOperation(List<ProcessingTransaction.Consumption> inputs, List<ItemStack> products,
                                   MaterialLedger nextRemainder, boolean simulate, boolean shaft, long now) {
        var plan = ProcessingTransaction.prepareProducts(inventory.menuInventory(), inputs, products, inventory::isOutput);
        if (plan.result() == ProcessingTransaction.Result.OUTPUT_BLOCKED) return Status.OUTPUT_BLOCKED;
        if (!plan.ready()) return Status.INVALID_MATERIAL;
        if (simulate) return Status.READY;
        committing = true;
        try {
            if (ProcessingTransaction.commit(plan) != ProcessingTransaction.Result.COMMITTED) return Status.INVALID_MATERIAL;
            remainder = nextRemainder;
            lastOperation = now;
            status = Status.READY;
        } finally {
            committing = false;
        }
        // A shaft offer must return to the network for source payment before notifying observers.
        if (shaft) {
            level.blockEntityChanged(worldPosition);
            notifyAfterPayment = true;
        } else notifyCompletion();
        return Status.READY;
    }

    private void notifyCompletion() {
        setChanged();
        MaterialProcessRuntime.onAtomicCommit((ServerLevel) level, worldPosition, ProcessingTransaction.Result.COMMITTED);
    }

    public boolean insertFromPlayer(Player player, ItemStack held) {
        if (!operational() || committing || player.level() != level || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                        worldPosition.getZ() + 0.5) > 64.0) {
            return false;
        }
        int firstSlot = emptyShell(held) ? SHELL_SLOT : 0;
        if (firstSlot == 0 && !validInput(held)) return false;
        for (int slot = firstSlot; slot < INPUT_SLOTS; slot++) {
            ItemStack remainder = inventory.menuInventory().insertItem(slot, held.copy(), false);
            int inserted = held.getCount() - remainder.getCount();
            if (inserted > 0) {
                if (!player.getAbilities().instabuild) {
                    held.shrink(inserted);
                }
                return true;
            }
        }
        return false;
    }

    public void collectOutputs(Player player) {
        if (!operational() || committing || player.level() != level || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(worldPosition.getCenter()) > 64.0) return;
        List<ItemStack> collected = new ArrayList<>();
        committing = true;
        try {
            for (int slot = INPUT_SLOTS; slot < INPUT_SLOTS + OUTPUT_SLOTS; slot++) {
                ItemStack stack = inventory.menuInventory().extractItem(slot, 64, false);
                if (!stack.isEmpty()) collected.add(stack);
            }
            // Preserve each old input stack and the complete paid ledger. Neither is a packing job.
            for (int slot = 0; slot < INPUT_SLOTS; slot++) {
                ItemStack stored = inventory.menuInventory().getStackInSlot(slot);
                if (!mixedGas(stored)) continue;
                inventory.menuInventory().setStackInSlot(slot, ItemStack.EMPTY);
                collected.add(stored);
            }
            if (MaterialForms.containsMixedGases(remainder)) {
                collected.add(ImpurityMaterials.create(remainder));
                remainder = MaterialLedger.EMPTY;
            }
            ItemStack shell = inventory.menuInventory().getStackInSlot(SHELL_SLOT);
            if (collected.isEmpty() && emptyShell(shell)) {
                inventory.menuInventory().setStackInSlot(SHELL_SLOT, ItemStack.EMPTY);
                collected.add(shell);
                if (status == Status.WAITING_FOR_UNITS) status = Status.IDLE;
            }
            if (collected.isEmpty()) return;
            setChanged();
            for (ItemStack stack : collected) {
                player.addItem(stack);
                if (!stack.isEmpty()) player.drop(stack, false);
            }
        } finally {
            committing = false;
        }
    }

    private static boolean mixedGas(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() instanceof MaterialCanisterItem) return false;
        try {
            return MaterialForms.containsMixedGases(MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1)));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    private boolean storedMixedGas() {
        if (MaterialForms.containsMixedGases(remainder)) return true;
        for (int slot = 0; slot < INPUT_SLOTS; slot++) {
            if (mixedGas(inventory.menuInventory().getStackInSlot(slot))) return true;
        }
        return false;
    }

    public void showStatus(Player player) {
        showStatus(player, ItemStack.EMPTY);
    }

    void showStatus(Player player, ItemStack rejected) {
        if (quarantinedRemainder != null) {
            player.displayClientMessage(Component.translatable("message.astratech.standardization.quarantined"), true);
            return;
        }
        if (mixedGas(rejected) || storedMixedGas()) {
            player.displayClientMessage(Component.translatable("message.astratech.mixed_gas_requires_separation"), true);
            return;
        }
        player.displayClientMessage(Component.translatable("message.astratech.standardization.status",
                Component.translatable("message.astratech.standardization.status." + status.name().toLowerCase()),
                remainder.totalMicrograms()), true);
    }

    public void dropContents() {
        if (level != null && !level.isClientSide) {
            for (int slot = 0; slot < inventory.menuInventory().getSlots(); slot++) {
                ItemStack stack = inventory.menuInventory().getStackInSlot(slot).copy();
                inventory.menuInventory().setStackInSlot(slot, ItemStack.EMPTY);
                Block.popResource(level, worldPosition, stack);
            }
            if (quarantinedRemainder != null && !quarantinedMachineDropped) {
                // Slots drop separately; only the unresolved payload travels with the original machine body.
                ItemStack machine = new ItemStack(StandardizationContent.STANDARDIZATION_MACHINE.get());
                saveToItem(machine);
                quarantinedMachineDropped = true;
                Block.popResource(level, worldPosition, machine);
            }
            if (!remainder.amountsMicrograms().isEmpty()) {
                ItemStack packet = ImpurityMaterials.create(remainder);
                remainder = MaterialLedger.EMPTY;
                Block.popResource(level, worldPosition, packet);
                setChanged();
            }
        }
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put("Inventory", inventory.menuInventory().serializeNBT());
        tag.putString("Status", status.name());
        tag.putLong("LastOperation", lastOperation);
        if (quarantinedRemainder != null) {
            tag.put("Remainder", quarantinedRemainder.copy());
        } else {
            tag.put("Remainder", MaterialLedger.CODEC.encodeStart(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries),
                    remainder).result().orElseThrow());
        }
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        notifyAfterPayment = false;
        CompoundTag saved = tag.getCompound("Inventory").copy();
        saved.putInt("Size", INPUT_SLOTS + OUTPUT_SLOTS);
        inventory.menuInventory().deserializeNBT(saved);
        try {
            status = Status.valueOf(tag.getString("Status"));
        } catch (IllegalArgumentException invalid) {
            status = Status.IDLE;
        }
        lastOperation = tag.contains("LastOperation") ? tag.getLong("LastOperation") : Long.MIN_VALUE;
        Tag savedRemainder = tag.get("Remainder");
        remainder = MaterialLedger.EMPTY;
        quarantinedRemainder = null;
        quarantinedMachineDropped = false;
        if (savedRemainder == null) {
            return;
        }
        try {
            var decoded = MaterialLedger.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries),
                    savedRemainder);
            if (decoded.error().isEmpty() && decoded.result().isPresent()) {
                remainder = decoded.result().get();
                return;
            }
        } catch (IllegalArgumentException | ArithmeticException invalidRemainder) {
            // Lot constructors can reject malformed payloads before the codec returns a DataResult.
        }
        // Preserve the entire payload, including entries rejected by a partial decode.
        quarantinedRemainder = savedRemainder.copy();
        status = Status.INVALID_MATERIAL;
    }
}
