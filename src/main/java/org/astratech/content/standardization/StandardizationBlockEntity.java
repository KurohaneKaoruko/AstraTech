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
import org.astratech.content.stockroom.PacketBundleItem;
import org.astratech.content.stockroom.ParcelOperation;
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
    public static final int BUNDLE_IDLE_TICKS = 40;
    private static final String PARCEL = "message.astratech.parcel.";

    public enum Mode { STANDARD, BIND, UNBIND, RECOVER }
    private Mode mode = Mode.STANDARD;
    private Tag recoveryMode;
    private boolean parcelNotification;

    private boolean committing;
    private boolean dropping;
    private boolean notifyAfterPayment;
    private final WorkshopLine line = new WorkshopLine();
    private final ProcessingInventory inventory = new ProcessingInventory(INPUT_SLOTS, OUTPUT_SLOTS,
            this::acceptsInput,
            this::inventoryChanged, () -> !committing && operational());
    // A capability can outlive its controller. Don't let callers retain or mutate the queue or paid balance.
    private final IItemHandler port = new IItemHandler() {
        private final IItemHandler slots = inventory.automationInventory();

        @Override public int getSlots() { return slots.getSlots(); }
        @Override public int getSlotLimit(int slot) { return slots.getSlotLimit(slot); }
        @Override public ItemStack getStackInSlot(int slot) { return slots.getStackInSlot(slot).copy(); }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return slots.isItemValid(slot, stack); }

        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack.isEmpty() || !inventory.isInput(slot)) return stack;
            return slots.insertItem(slot, simulate ? stack : stack.copy(), simulate);
        }

        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount < 1 || mode == Mode.RECOVER || !inventory.isOutput(slot)) return ItemStack.EMPTY;
            ItemStack result = slots.extractItem(slot, amount, simulate);
            return simulate ? result.copy() : result;
        }
    };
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
        if (mode != Mode.STANDARD) {
            if (mode == Mode.RECOVER || quarantinedRemainder != null || slot >= SHELL_SLOT || stack.isEmpty()
                    || freeOutput() < 0 || MaterialForms.containsMixedGases(remainder)) return false;
            if (mode == Mode.UNBIND) return PacketBundleItem.contents(stack).isPresent();
            if (!ParcelOperation.acceptsLoose(stack) || !ParcelOperation.matchesRetained(stack, buffer())) return false;
            for (int i = 0; i < SHELL_SLOT; i++) {
                var queued = inventory.menuInventory().getStackInSlot(i);
                if (!queued.isEmpty() && !ParcelOperation.matches(stack, queued)) return false;
            }
            return true;
        }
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
        return port;
    }

    public Status status() {
        return status;
    }

    public Mode mode() { return mode; }

    /** The ninth slot is reserved for the paid balance, never an external feed in parcel modes. */
    public boolean hasBindingBuffer() {
        return mode == Mode.BIND && !buffer().isEmpty() && ParcelOperation.size(buffer()) > 0;
    }

    private ItemStack buffer() { return inventory.menuInventory().getStackInSlot(SHELL_SLOT); }

    private int freeOutput() {
        for (int i = INPUT_SLOTS; i < INPUT_SLOTS + OUTPUT_SLOTS; i++) {
            if (inventory.menuInventory().getStackInSlot(i).isEmpty()) return i;
        }
        return -1;
    }

    private int firstSupply() {
        for (int i = 0; i < SHELL_SLOT; i++) {
            if (!inventory.menuInventory().getStackInSlot(i).isEmpty()) return i;
        }
        return -1;
    }

    private boolean nearby(Player player) {
        return operational() && !committing && !line.moving() && player.level() == level && player.isAlive()
                && !player.isSpectator() && player.distanceToSqr(worldPosition.getCenter()) <= 64.0;
    }

    void cycleMode(Player player) {
        if (!nearby(player) || !player.getMainHandItem().is(net.minecraft.world.item.Items.STRING)) return;
        if (hasQuarantinedRemainder() || MaterialForms.containsMixedGases(remainder)) {
            showStatus(player);
            return;
        }
        for (int slot = 0; slot < INPUT_SLOTS + OUTPUT_SLOTS; slot++) {
            if (!inventory.menuInventory().getStackInSlot(slot).isEmpty()) {
                player.displayClientMessage(Component.translatable(PARCEL + "occupied"), true);
                return;
            }
        }
        mode = switch (mode) {
            case STANDARD -> Mode.BIND;
            case BIND -> Mode.UNBIND;
            case UNBIND, RECOVER -> Mode.STANDARD;
        };
        recoveryMode = null;
        status = Status.IDLE;
        setChanged();
        player.displayClientMessage(Component.translatable(PARCEL + mode.name().toLowerCase(java.util.Locale.ROOT)), true);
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
        if (machine.parcelNotification && !machine.committing && machine.operational()) {
            machine.parcelNotification = false;
            machine.setChanged();
        }
        if (machine.committing || machine.hasQuarantinedRemainder() || machine.mode == Mode.RECOVER) return;
        machine.line.scale(level, pos, machine);
        if (machine.mode == Mode.BIND && machine.operational()) machine.releaseIdleBundle(level.getGameTime());
    }

    private void inventoryChanged() {
        if (!committing && !dropping && !line.moving()) setChanged();
    }

    @Override
    public boolean operational() {
        return level instanceof ServerLevel && !dropping && !isRemoved() && level.hasChunkAt(worldPosition)
                && level.getBlockEntity(worldPosition) == this
                && getBlockState().is(StandardizationContent.STANDARDIZATION_MACHINE.get());
    }

    @Override
    public Direction facing() {
        return getBlockState().getValue(StandardizationBlock.FACING);
    }

    @Override
    public int receiveWork(int maximum, Direction side, boolean simulate) {
        if (maximum <= 0 || !operational() || side != facing().getOpposite() || committing || line.moving()) return 0;
        return process(simulate, true) == Status.READY ? 1 : 0;
    }

    public void operate(Player player) {
        if (!nearby(player)) return;
        if (mode == Mode.STANDARD) status = process(false, false);
        showStatus(player);
    }

    public void applyExternalWorkBudget(int workUnits) {
        if (mode == Mode.STANDARD && workUnits > 0 && operational() && !committing && !line.moving()) status = process(false, false);
    }

    private Status process(boolean simulate, boolean shaft) {
        if (quarantinedRemainder != null || MaterialForms.containsMixedGases(remainder)) return Status.INVALID_MATERIAL;
        long now = level.getGameTime();
        if (lastOperation != Long.MIN_VALUE && now - lastOperation < OPERATION_INTERVAL) return Status.RATE_LIMITED;
        if (mode != Mode.STANDARD) return shaft && mode != Mode.RECOVER ? parcelStroke(simulate, now) : Status.INVALID_MATERIAL;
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

    private Status parcelStroke(boolean simulate, long now) {
        var held = buffer();
        boolean continuing = mode == Mode.UNBIND && !held.isEmpty();
        int source = continuing ? SHELL_SLOT : firstSupply();
        if (source < 0) return Status.IDLE;
        int target = freeOutput();
        if (target < 0) return Status.OUTPUT_BLOCKED;
        var feed = inventory.menuInventory().getStackInSlot(source);
        var step = (mode == Mode.BIND ? ParcelOperation.bind(held, feed)
                : ParcelOperation.unbind(feed, continuing)).orElse(null);
        if (step == null) return Status.INVALID_MATERIAL;
        var inputs = new ArrayList<ProcessingTransaction.Consumption>();
        inputs.add(new ProcessingTransaction.Consumption(source, feed, 1));
        if (mode == Mode.BIND && !held.isEmpty()) inputs.add(new ProcessingTransaction.Consumption(SHELL_SLOT, held, 1));
        var outputs = new ArrayList<ProcessingTransaction.Production>();
        if (!step.retained().isEmpty()) outputs.add(new ProcessingTransaction.Production(SHELL_SLOT, step.retained()));
        if (!step.output().isEmpty()) outputs.add(new ProcessingTransaction.Production(target, step.output()));
        var plan = ProcessingTransaction.prepare(inventory.menuInventory(), inputs, outputs,
                slot -> slot == SHELL_SLOT || slot == target);
        if (!plan.ready()) return Status.INVALID_MATERIAL;
        if (simulate) return Status.READY;
        committing = true;
        try {
            if (ProcessingTransaction.commit(plan) != ProcessingTransaction.Result.COMMITTED) return Status.INVALID_MATERIAL;
            lastOperation = now;
            status = Status.READY;
            // Inventory notification follows source payment. Storage is not material refining.
            parcelNotification = true;
            level.blockEntityChanged(worldPosition);
            return Status.READY;
        } finally {
            committing = false;
        }
    }

    /** Unlock the already paid stack for extraction. No feed, sampling, new work or crafting reward. */
    private void releaseIdleBundle(long now) {
        if (lastOperation == Long.MIN_VALUE || now - lastOperation < BUNDLE_IDLE_TICKS || line.moving()
                || buffer().isEmpty() || firstSupply() >= 0 || MaterialForms.containsMixedGases(remainder)) return;
        int target = freeOutput();
        if (target < 0 || !hasBindingBuffer()) return;
        var held = buffer();
        var plan = ProcessingTransaction.prepare(inventory.menuInventory(),
                List.of(new ProcessingTransaction.Consumption(SHELL_SLOT, held, 1)),
                List.of(new ProcessingTransaction.Production(target, held)), slot -> slot == target);
        committing = true;
        try {
            if (ProcessingTransaction.commit(plan) != ProcessingTransaction.Result.COMMITTED) return;
        } finally {
            committing = false;
        }
        setChanged();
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
        if (!nearby(player) || held.isEmpty()) return false;
        if (mode != Mode.STANDARD && held != player.getMainHandItem() && held != player.getOffhandItem()) return false;
        int firstSlot = mode == Mode.STANDARD && emptyShell(held) ? SHELL_SLOT : 0;
        if (firstSlot == 0 && !acceptsInput(0, held)) return false;
        // Suppress comparator callbacks until both the hand and the machine have their final counts.
        committing = true;
        int inserted = 0;
        try {
            for (int slot = firstSlot; slot < INPUT_SLOTS; slot++) {
                ItemStack rest = inventory.menuInventory().insertItem(slot, held.copy(), false);
                inserted = held.getCount() - rest.getCount();
                if (inserted > 0) {
                    if (!player.getAbilities().instabuild) held.shrink(inserted);
                    break;
                }
            }
        } finally {
            committing = false;
        }
        if (inserted > 0) setChanged();
        return inserted > 0;
    }

    public void collectOutputs(Player player) {
        if (!nearby(player)) return;
        List<ItemStack> collected = new ArrayList<>();
        committing = true;
        try {
            for (int slot = INPUT_SLOTS; slot < INPUT_SLOTS + OUTPUT_SLOTS; slot++) {
                ItemStack stack = inventory.menuInventory().getStackInSlot(slot);
                if (stack.isEmpty()) continue;
                inventory.menuInventory().setStackInSlot(slot, ItemStack.EMPTY);
                collected.add(stack);
            }
            // In a parcel mode a deliberate collection also returns all queued and paid physical stacks.
            // Do not convert or split even a malformed saved stack on the recovery path.
            for (int slot = 0; slot < INPUT_SLOTS; slot++) {
                ItemStack stored = inventory.menuInventory().getStackInSlot(slot);
                if (stored.isEmpty() || (mode == Mode.STANDARD && !mixedGas(stored))) continue;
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
            if (mode != Mode.STANDARD) status = Status.IDLE;
            setChanged();
            for (ItemStack stack : collected) {
                // Creative inventories silently discard an unstackable overflow. Drop it intact instead.
                // A damaged stack must also never become several individually valid packets on recovery.
                if (stack.getCount() <= stack.getMaxStackSize() && (!player.getAbilities().instabuild
                        || stack.isStackable() || player.getInventory().getFreeSlot() >= 0)) player.addItem(stack);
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
        if (mode != Mode.STANDARD) {
            int size = ParcelOperation.size(buffer());
            int queued = 0, ready = 0;
            for (int slot = 0; slot < SHELL_SLOT; slot++) {
                var incoming = inventory.menuInventory().getStackInSlot(slot);
                if (incoming.isEmpty()) continue;
                if (mode == Mode.BIND ? !ParcelOperation.acceptsLoose(incoming) : PacketBundleItem.contents(incoming).isEmpty()) size = -1;
                queued++;
            }
            for (int slot = INPUT_SLOTS; slot < INPUT_SLOTS + OUTPUT_SLOTS; slot++) {
                if (!inventory.menuInventory().getStackInSlot(slot).isEmpty()) ready++;
            }
            if (mode == Mode.RECOVER || size < 0) player.displayClientMessage(Component.translatable(PARCEL + "recover"), true);
            else if (freeOutput() < 0) player.displayClientMessage(Component.translatable(
                    "message.astratech.standardization.status.output_blocked"), true);
            else if (!rejected.isEmpty() && queued == SHELL_SLOT) player.displayClientMessage(
                    Component.translatable(PARCEL + "full"), true);
            else if (!rejected.isEmpty()) player.displayClientMessage(Component.translatable(PARCEL
                    + (mode == Mode.BIND ? "loose" : "bundle")), true);
            else player.displayClientMessage(Component.translatable(PARCEL + (mode == Mode.BIND ? "binding" : "unbinding"),
                    queued, size, ready), true);
            return;
        }
        if (mixedGas(rejected) || storedMixedGas()) {
            player.displayClientMessage(Component.translatable("message.astratech.mixed_gas_requires_separation"), true);
            return;
        }
        player.displayClientMessage(Component.translatable("message.astratech.standardization.status",
                Component.translatable("message.astratech.standardization.status." + status.name().toLowerCase()),
                org.astratech.material.MassDisplay.exact(remainder.totalMicrograms())), true);
    }

    public void dropContents() {
        // An unloaded controller can still have a populated old inventory after a reload.
        if (!(level instanceof ServerLevel) || dropping || isRemoved() || !level.hasChunkAt(worldPosition)
                || level.getBlockEntity(worldPosition) != this) return;
        dropping = true;
        try {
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
            }
            level.blockEntityChanged(worldPosition);
        } finally {
            dropping = false;
        }
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put("Inventory", inventory.menuInventory().serializeNBT());
        tag.putString("Status", status.name());
        tag.putLong("LastOperation", lastOperation);
        if (recoveryMode != null) tag.put("ParcelMode", recoveryMode.copy());
        else if (mode != Mode.STANDARD) tag.putString("ParcelMode", mode.name());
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
        parcelNotification = false;
        mode = Mode.STANDARD;
        recoveryMode = null;
        if (tag.contains("ParcelMode")) {
            mode = switch (tag.getString("ParcelMode")) {
                case "STANDARD" -> Mode.STANDARD;
                case "BIND" -> Mode.BIND;
                case "UNBIND" -> Mode.UNBIND;
                default -> Mode.RECOVER;
            };
        }
        CompoundTag saved = tag.getCompound("Inventory").copy();
        saved.putInt("Size", INPUT_SLOTS + OUTPUT_SLOTS);
        inventory.menuInventory().deserializeNBT(saved);
        try {
            status = Status.valueOf(tag.getString("Status"));
        } catch (IllegalArgumentException invalid) {
            status = Status.IDLE;
        }
        lastOperation = tag.contains("LastOperation") ? tag.getLong("LastOperation") : Long.MIN_VALUE;
        if (mode != Mode.STANDARD && !validParcelLoad(tag)) {
            // Preserve the exact selector tag. Recovery permits only explicit unloading or dismantling.
            recoveryMode = tag.get("ParcelMode").copy();
            mode = Mode.RECOVER;
        }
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

    private boolean validParcelLoad(CompoundTag tag) {
        if (mode == Mode.RECOVER || !tag.contains("LastOperation", Tag.TAG_LONG)) return false;
        ItemStack held = buffer();
        if (!held.isEmpty()) {
            int count = ParcelOperation.size(held);
            if (lastOperation == Long.MIN_VALUE || count < 1 || count >= PacketBundleItem.CAPACITY) return false;
        }
        ItemStack first = ItemStack.EMPTY;
        for (int slot = 0; slot < SHELL_SLOT; slot++) {
            ItemStack queued = inventory.menuInventory().getStackInSlot(slot);
            if (queued.isEmpty()) continue;
            if (mode == Mode.BIND) {
                if (!ParcelOperation.acceptsLoose(queued) || !ParcelOperation.matchesRetained(queued, held)
                        || !first.isEmpty() && !ParcelOperation.matches(first, queued)) return false;
                first = queued;
            } else if (PacketBundleItem.contents(queued).isEmpty()) return false;
        }
        for (int slot = INPUT_SLOTS; slot < inventory.menuInventory().getSlots(); slot++) {
            ItemStack ready = inventory.menuInventory().getStackInSlot(slot);
            if (ready.isEmpty()) continue;
            int count = ParcelOperation.size(ready);
            if (count < 1 || mode == Mode.UNBIND && count != 1) return false;
        }
        return true;
    }
}
