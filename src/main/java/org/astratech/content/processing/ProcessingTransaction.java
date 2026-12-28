package org.astratech.content.processing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.IntPredicate;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;

/**
 * Server-thread, all-or-nothing inventory update for one machine batch.
 *
 * <p>A transaction is always prepared against a private inventory snapshot.  The prepared
 * snapshot is checked again immediately before writes, so callers may safely preview inputs,
 * products, by-products and tailings before allowing a machine batch to commit.</p>
 */
public final class ProcessingTransaction {
    private ProcessingTransaction() {
    }

    public record Consumption(int slot, ItemStack expected, int amount) {
        public Consumption {
            if (slot < 0 || expected == null || expected.isEmpty() || amount < 1
                    || amount > expected.getCount()) {
                throw new IllegalArgumentException("Invalid processing input reservation");
            }
            expected = expected.copy();
        }

        @Override
        public ItemStack expected() {
            return expected.copy();
        }
    }

    public record Production(int slot, ItemStack stack) {
        public Production {
            if (slot < 0 || stack == null || stack.isEmpty()) {
                throw new IllegalArgumentException("Invalid processing output");
            }
            stack = stack.copy();
        }

        @Override
        public ItemStack stack() {
            return stack.copy();
        }
    }

    public enum Result {
        COMMITTED,
        INPUT_CHANGED,
        OUTPUT_BLOCKED,
        INVALID
    }

    /** Detailed result for new machine APIs; {@link Result} remains source compatible. */
    public enum CommitStatus {
        COMMITTED,
        INPUT_CHANGED,
        OUTPUT_BLOCKED,
        INVALID,
        INVENTORY_CHANGED,
        COMMIT_FAILED
    }

    /**
     * An immutable handle to a staged transaction.  The inventory contents are not exposed;
     * callers can inspect the result and pass the handle to {@link #commit(Prepared)}.
     */
    public static final class Prepared {
        private final ItemStackHandler inventory;
        private final ItemStack[] before;
        private final ItemStack[] staged;
        private final List<Consumption> inputs;
        private final Result result;

        private Prepared(ItemStackHandler inventory, ItemStack[] before, ItemStack[] staged,
                         List<Consumption> inputs, Result result) {
            this.inventory = inventory;
            this.before = before;
            this.staged = staged;
            this.inputs = inputs.stream().filter(Objects::nonNull).toList();
            this.result = result;
        }

        public Result result() {
            return result;
        }

        public boolean ready() {
            return result == Result.COMMITTED;
        }
    }

    /**
     * Preflights all reservations and all outputs against one private snapshot.  This method
     * never changes the handler, including when the result is {@link Result#OUTPUT_BLOCKED} or
     * {@link Result#INVALID}.
     */
    public static Prepared prepare(ItemStackHandler inventory, List<Consumption> inputs,
                                   List<Production> outputs, IntPredicate outputSlot) {
        Objects.requireNonNull(inventory, "inventory");
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(outputs, "outputs");
        Objects.requireNonNull(outputSlot, "outputSlot");
        synchronized (inventory) {
            ItemStack[] before = snapshot(inventory);
            ItemStack[] staged = copy(before);
            Result result = applyConsumptions(staged, inputs);
            if (result != Result.COMMITTED) {
                return new Prepared(inventory, before, staged, inputs, result);
            }
            result = applyProductions(inventory, staged, outputs, outputSlot);
            return new Prepared(inventory, before, staged, inputs, result);
        }
    }

    /**
     * Preflights a complete output list and assigns it to output slots after input consumption
     * has been staged.  Pass products, coproducts and tailings together in this list.
     */
    public static Prepared prepareProducts(ItemStackHandler inventory, List<Consumption> inputs,
                                           List<ItemStack> products, IntPredicate outputSlot) {
        Objects.requireNonNull(inventory, "inventory");
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(products, "products");
        Objects.requireNonNull(outputSlot, "outputSlot");
        List<Consumption> inputSnapshot = new ArrayList<>(inputs);
        List<ItemStack> productSnapshot = new ArrayList<>(products.size());
        for (ItemStack product : products) {
            productSnapshot.add(product == null ? null : product.copy());
        }
        synchronized (inventory) {
            ItemStack[] before = snapshot(inventory);
            ItemStack[] staged = copy(before);
            Result result = applyConsumptions(staged, inputSnapshot);
            if (result == Result.COMMITTED) {
                result = applyProductStacks(inventory, staged, productSnapshot, outputSlot);
            }
            return new Prepared(inventory, before, staged, inputSnapshot, result);
        }
    }

    /**
     * Commits a previously prepared transaction only if the source snapshot is still exact.
     * A failed preflight never writes anything.  A stale prepared transaction returns
     * {@link Result#INPUT_CHANGED} and must be prepared again.
     */
    public static Result commit(Prepared prepared) {
        return legacyResult(commitDetailed(prepared));
    }

    /** Commits a prepared plan and retains stale-inventory and write-failure diagnostics. */
    public static CommitStatus commitDetailed(Prepared prepared) {
        Objects.requireNonNull(prepared, "prepared");
        synchronized (prepared.inventory) {
            if (prepared.result != Result.COMMITTED) {
                return CommitStatus.valueOf(prepared.result.name());
            }
            if (prepared.inventory.getSlots() != prepared.before.length) {
                return CommitStatus.INVENTORY_CHANGED;
            }
            if (!sameInventory(prepared.inventory, prepared.before)) {
                return inputsUnchanged(prepared.inventory, prepared.inputs)
                        ? CommitStatus.INVENTORY_CHANGED : CommitStatus.INPUT_CHANGED;
            }
            try {
                for (int slot = 0; slot < prepared.staged.length; slot++) {
                    if (!ItemStack.matches(prepared.before[slot], prepared.staged[slot])) {
                        prepared.inventory.setStackInSlot(slot, prepared.staged[slot].copy());
                    }
                }
                return CommitStatus.COMMITTED;
            } catch (RuntimeException failure) {
                // ItemStackHandler writes are normally non-throwing.  Restore any slots already
                // written if a custom handler callback rejects a write, preventing a partial
                // inventory update where the handler permits rollback.
                for (int slot = 0; slot < prepared.before.length; slot++) {
                    try {
                        if (!ItemStack.matches(prepared.before[slot], prepared.inventory.getStackInSlot(slot))) {
                            prepared.inventory.setStackInSlot(slot, prepared.before[slot].copy());
                        }
                    } catch (RuntimeException rollbackFailure) {
                        failure.addSuppressed(rollbackFailure);
                    }
                }
                return CommitStatus.COMMIT_FAILED;
            }
        }
    }

    /**
     * Compatibility entry point: preflight and commit one complete transaction.
     */
    public static Result commit(ItemStackHandler inventory, List<Consumption> inputs, List<Production> outputs,
                                IntPredicate outputSlot) {
        return commit(prepare(inventory, inputs, outputs, outputSlot));
    }

    public static boolean canFit(ItemStackHandler inventory, List<Production> outputs, IntPredicate outputSlot) {
        return prepare(inventory, List.of(), outputs, outputSlot).ready();
    }

    /**
     * Assigns products to compatible output slots after previewing the reserved input removal.
     * The input-aware overload prevents an output slot shared by a machine's input and output
     * sides from being judged full before its reserved input is consumed.
     */
    public static Optional<List<Production>> distribute(ItemStackHandler inventory, List<ItemStack> products,
                                                        IntPredicate outputSlot) {
        return distribute(inventory, List.of(), products, outputSlot);
    }

    public static Optional<List<Production>> distribute(ItemStackHandler inventory,
                                                        List<Consumption> inputs, List<ItemStack> products,
                                                        IntPredicate outputSlot) {
        Objects.requireNonNull(inventory, "inventory");
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(products, "products");
        Objects.requireNonNull(outputSlot, "outputSlot");
        synchronized (inventory) {
            ItemStack[] staged = snapshot(inventory);
            if (applyConsumptions(staged, inputs) != Result.COMMITTED) {
                return Optional.empty();
            }
            List<Production> plan = new ArrayList<>();
            for (ItemStack productStack : products) {
                if (productStack == null || productStack.isEmpty()) {
                    continue;
                }
                ItemStack remaining = productStack.copy();
                for (int pass = 0; pass < 2 && !remaining.isEmpty(); pass++) {
                    for (int slot = 0; slot < staged.length && !remaining.isEmpty(); slot++) {
                        if (!outputSlot.test(slot)) {
                            continue;
                        }
                        ItemStack current = staged[slot];
                        if (pass == 0 && (current.isEmpty()
                                || !ItemStack.isSameItemSameTags(current, remaining))) {
                            continue;
                        }
                        if (pass == 1 && !current.isEmpty()) {
                            continue;
                        }
                        int limit = slotLimit(inventory, slot, remaining);
                        long available = current.isEmpty() ? limit : (long) limit - current.getCount();
                        if (available <= 0) {
                            continue;
                        }
                        int moved = (int) Math.min(available, remaining.getCount());
                        ItemStack part = remaining.copyWithCount(moved);
                        staged[slot] = current.isEmpty() ? part.copy()
                                : current.copyWithCount(current.getCount() + moved);
                        plan.add(new Production(slot, part));
                        remaining.shrink(moved);
                    }
                }
                if (!remaining.isEmpty()) {
                    return Optional.empty();
                }
            }
            // The generated plan must itself pass the same complete preflight before it is
            // returned.  It still does not mutate the live handler.
            Prepared prepared = prepare(inventory, inputs, plan, outputSlot);
            return prepared.ready() ? Optional.of(List.copyOf(plan)) : Optional.empty();
        }
    }

    private static Result applyConsumptions(ItemStack[] staged, List<Consumption> inputs) {
        Map<Integer, Reservation> reservations = new TreeMap<>();
        for (Consumption input : inputs) {
            if (input == null || input.slot() < 0 || input.slot() >= staged.length) {
                return Result.INVALID;
            }
            ItemStack expected = input.expected();
            Reservation previous = reservations.get(input.slot());
            if (previous == null) {
                reservations.put(input.slot(), new Reservation(expected, input.amount()));
            } else {
                if (!ItemStack.matches(previous.expected(), expected)) {
                    return Result.INVALID;
                }
                try {
                    reservations.put(input.slot(), new Reservation(expected,
                            Math.addExact(previous.amount(), input.amount())));
                } catch (ArithmeticException overflow) {
                    return Result.INVALID;
                }
            }
        }

        for (Map.Entry<Integer, Reservation> entry : reservations.entrySet()) {
            int slot = entry.getKey();
            Reservation reservation = entry.getValue();
            if (reservation.amount() > reservation.expected().getCount()) {
                return Result.INVALID;
            }
            if (!ItemStack.matches(staged[slot], reservation.expected())) {
                return Result.INPUT_CHANGED;
            }
            staged[slot].shrink((int) reservation.amount());
            if (staged[slot].isEmpty()) {
                staged[slot] = ItemStack.EMPTY;
            }
        }
        return Result.COMMITTED;
    }

    private static Result applyProductions(ItemStackHandler inventory, ItemStack[] staged,
                                           List<Production> outputs, IntPredicate outputSlot) {
        for (Production output : outputs) {
            if (output == null) {
                return Result.INVALID;
            }
            int slot = output.slot();
            ItemStack product = output.stack();
            if (slot < 0 || slot >= staged.length || !outputSlot.test(slot)
                    || product.getCount() > slotLimit(inventory, slot, product)) {
                return Result.INVALID;
            }
            ItemStack current = staged[slot];
            if (!current.isEmpty() && !ItemStack.isSameItemSameTags(current, product)) {
                return Result.OUTPUT_BLOCKED;
            }
            long count = (long) current.getCount() + product.getCount();
            if (count > slotLimit(inventory, slot, product)) {
                return Result.OUTPUT_BLOCKED;
            }
            staged[slot] = current.isEmpty() ? product.copy() : current.copyWithCount((int) count);
        }
        return Result.COMMITTED;
    }

    private static Result applyProductStacks(ItemStackHandler inventory, ItemStack[] staged,
                                            List<ItemStack> products, IntPredicate outputSlot) {
        for (ItemStack stack : products) {
            if (stack == null) {
                return Result.INVALID;
            }
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack remaining = stack.copy();
            for (int pass = 0; pass < 2 && !remaining.isEmpty(); pass++) {
                for (int slot = 0; slot < staged.length && !remaining.isEmpty(); slot++) {
                    if (!outputSlot.test(slot)) {
                        continue;
                    }
                    ItemStack current = staged[slot];
                    if (pass == 0 && (current.isEmpty()
                            || !ItemStack.isSameItemSameTags(current, remaining))) {
                        continue;
                    }
                    if (pass == 1 && !current.isEmpty()) {
                        continue;
                    }
                    int limit = slotLimit(inventory, slot, remaining);
                    long available = current.isEmpty() ? limit : (long) limit - current.getCount();
                    if (available <= 0) {
                        continue;
                    }
                    int moved = (int) Math.min(available, remaining.getCount());
                    staged[slot] = current.isEmpty() ? remaining.copyWithCount(moved)
                            : current.copyWithCount(current.getCount() + moved);
                    remaining.shrink(moved);
                }
            }
            if (!remaining.isEmpty()) {
                return Result.OUTPUT_BLOCKED;
            }
        }
        return Result.COMMITTED;
    }

    private static int slotLimit(ItemStackHandler inventory, int slot, ItemStack stack) {
        return Math.min(inventory.getSlotLimit(slot), stack.getMaxStackSize());
    }

    private static ItemStack[] snapshot(ItemStackHandler inventory) {
        ItemStack[] stacks = new ItemStack[inventory.getSlots()];
        for (int slot = 0; slot < stacks.length; slot++) {
            stacks[slot] = inventory.getStackInSlot(slot).copy();
        }
        return stacks;
    }

    private static ItemStack[] copy(ItemStack[] stacks) {
        return Arrays.stream(stacks).map(ItemStack::copy).toArray(ItemStack[]::new);
    }

    private static boolean sameInventory(ItemStackHandler inventory, ItemStack[] expected) {
        if (inventory.getSlots() != expected.length) {
            return false;
        }
        for (int slot = 0; slot < expected.length; slot++) {
            if (!ItemStack.matches(expected[slot], inventory.getStackInSlot(slot))) {
                return false;
            }
        }
        return true;
    }

    private static boolean inputsUnchanged(ItemStackHandler inventory, List<Consumption> inputs) {
        for (Consumption input : inputs) {
            if (input.slot() >= inventory.getSlots()
                    || !ItemStack.matches(input.expected(), inventory.getStackInSlot(input.slot()))) {
                return false;
            }
        }
        return true;
    }

    private static Result legacyResult(CommitStatus status) {
        return switch (status) {
            case COMMITTED -> Result.COMMITTED;
            case INPUT_CHANGED -> Result.INPUT_CHANGED;
            case OUTPUT_BLOCKED -> Result.OUTPUT_BLOCKED;
            case INVALID, INVENTORY_CHANGED, COMMIT_FAILED -> Result.INVALID;
        };
    }

    private record Reservation(ItemStack expected, long amount) {
        private Reservation {
            expected = expected.copy();
        }

        @Override
        public ItemStack expected() {
            return expected.copy();
        }
    }
}
