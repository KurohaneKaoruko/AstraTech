package org.astratech.content.processing;

import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraft.world.item.ItemStack;

/** Fixed input/output inventory with sided automation rules shared by processing controllers. */
public final class ProcessingInventory {
    private final int inputSlots;
    private final int outputSlots;
    private final BiPredicate<Integer, ItemStack> inputValidator;
    private final BooleanSupplier accessible;
    private final ItemStackHandler inventory;
    private final IItemHandler automation = new IItemHandler() {
        @Override
        public int getSlots() {
            return inventory.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return accessible.getAsBoolean() ? inventory.getStackInSlot(slot) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return isInput(slot) && accessible.getAsBoolean() ? inventory.insertItem(slot, stack, simulate) : stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return isOutput(slot) && accessible.getAsBoolean() ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return inventory.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return isInput(slot) && accessible.getAsBoolean() && inventory.isItemValid(slot, stack);
        }
    };

    public ProcessingInventory(int inputSlots, int outputSlots, Predicate<ItemStack> inputValidator, Runnable onChanged) {
        this(inputSlots, outputSlots, inputValidator, onChanged, () -> true);
    }

    public ProcessingInventory(int inputSlots, int outputSlots, Predicate<ItemStack> inputValidator, Runnable onChanged,
                               BooleanSupplier accessible) {
        this(inputSlots, outputSlots, (slot, stack) -> inputValidator.test(stack), onChanged, accessible);
        Objects.requireNonNull(inputValidator, "inputValidator");
    }

    public ProcessingInventory(int inputSlots, int outputSlots, BiPredicate<Integer, ItemStack> inputValidator,
                               Runnable onChanged, BooleanSupplier accessible) {
        if (inputSlots < 1 || outputSlots < 1) {
            throw new IllegalArgumentException("A processing inventory needs at least one input and output slot");
        }
        this.inputSlots = inputSlots;
        this.outputSlots = outputSlots;
        this.inputValidator = Objects.requireNonNull(inputValidator, "inputValidator");
        this.accessible = Objects.requireNonNull(accessible, "accessible");
        Objects.requireNonNull(onChanged, "onChanged");
        inventory = new ItemStackHandler(inputSlots + outputSlots) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return isInput(slot) && ProcessingInventory.this.inputValidator.test(slot, stack);
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return slot >= ProcessingInventory.this.inputSlots ? super.extractItem(slot, amount, simulate)
                        : ItemStack.EMPTY;
            }

            @Override
            protected void onContentsChanged(int slot) {
                onChanged.run();
            }
        };
    }

    public ItemStackHandler menuInventory() {
        return inventory;
    }

    public IItemHandler automationInventory() {
        return automation;
    }

    public int inputSlots() {
        return inputSlots;
    }

    public int outputStart() {
        return inputSlots;
    }

    public int outputSlots() {
        return outputSlots;
    }

    public boolean isInput(int slot) {
        return slot >= 0 && slot < inputSlots;
    }

    public boolean isOutput(int slot) {
        return slot >= inputSlots && slot < inputSlots + outputSlots;
    }
}
