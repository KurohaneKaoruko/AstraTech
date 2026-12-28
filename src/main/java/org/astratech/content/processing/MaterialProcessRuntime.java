package org.astratech.content.processing;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.material.MaterialLedger;
import org.astratech.content.progression.MaterialRefiningProgress;

/** Shared item-backed batch runner: ledger audit, locked progress, output preflight and atomic commit. */
public final class MaterialProcessRuntime {
    private MaterialProcessRuntime() {
    }

    public record SlotInput(int slot, ItemStack expected, int amount) {
        public SlotInput {
            if (slot < 0 || expected == null || expected.isEmpty() || amount < 1 || amount > expected.getCount()) {
                throw new IllegalArgumentException("Invalid material process input reservation");
            }
            expected = expected.copy();
        }

        @Override
        public ItemStack expected() {
            return expected.copy();
        }
    }

    public enum Result {
        IDLE,
        PROGRESSED,
        NEEDS_STRUCTURE,
        NEEDS_HEAT,
        OUTPUT_BLOCKED,
        COMPLETED,
        INVALID_INPUT,
        INVALID_OUTPUT,
        INVALIDATED,
        INPUT_CHANGED,
        INVENTORY_CHANGED,
        INVALID_TRANSACTION,
        COMMIT_FAILED
    }

    /** Product stacks must already carry core canonical lot/impurity data; no item-name inference occurs here. */
    public static Result tick(ServerLevel level, BlockPos controllerPos,
                              MaterialProcessDefinition definition, ProcessingBatch batch,
                              ItemStackHandler inventory, List<SlotInput> inputs, List<ItemStack> products,
                              CompoundTag inputSnapshot, boolean structureFormed, boolean heatAvailable,
                              boolean[] outputSlots) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(controllerPos, "controllerPos");
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(batch, "batch");
        Objects.requireNonNull(inventory, "inventory");
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(products, "products");
        Objects.requireNonNull(inputSnapshot, "inputSnapshot");
        Objects.requireNonNull(outputSlots, "outputSlots");
        if (outputSlots.length != inventory.getSlots()) {
            throw new IllegalArgumentException("Output slot mask does not match inventory size");
        }
        boolean[] outputMask = outputSlots.clone();
        List<ItemStack> productSnapshot = new ArrayList<>(products.size());
        for (ItemStack product : products) {
            if (product == null) {
                return Result.INVALID_OUTPUT;
            }
            productSnapshot.add(product.copy());
        }
        List<ProcessingTransaction.Consumption> reservations = new ArrayList<>();
        MaterialLedger actualInput = MaterialLedger.EMPTY;
        try {
            for (SlotInput input : inputs) {
                if (input == null) {
                    return Result.INVALID_INPUT;
                }
                if (input.slot() >= inventory.getSlots()) {
                    return Result.INVALID_INPUT;
                }
                ItemStack stack = input.expected().copyWithCount(input.amount());
                actualInput = actualInput.plus(MaterialStackPacking.readCanonicalStack(stack));
                reservations.add(new ProcessingTransaction.Consumption(input.slot(), input.expected(), input.amount()));
            }
        } catch (IllegalArgumentException | ArithmeticException unknownMatter) {
            return Result.INVALID_INPUT;
        }
        if (!actualInput.equals(definition.input())) {
            return Result.INVALID_INPUT;
        }

        List<MaterialLedger> outputLedgers = new ArrayList<>();
        MaterialLedger actualOutput = MaterialLedger.EMPTY;
        try {
            for (ItemStack product : productSnapshot) {
                MaterialLedger ledger = MaterialStackPacking.readCanonicalStack(product);
                outputLedgers.add(ledger);
                actualOutput = actualOutput.plus(ledger);
            }
            MaterialLedger declaredOutput = MaterialLedger.EMPTY;
            for (MaterialLedger output : definition.outputs()) {
                declaredOutput = declaredOutput.plus(output);
            }
            if (!actualOutput.equals(declaredOutput)) {
                return Result.INVALID_OUTPUT;
            }
            MaterialProcessAudit.requireConserved(definition.input(), outputLedgers, definition.rule());
        } catch (IllegalArgumentException | ArithmeticException unknownProduct) {
            return Result.INVALID_OUTPUT;
        }

        ProcessingTransaction.Prepared plan = ProcessingTransaction.prepareProducts(inventory, reservations,
                productSnapshot,
                slot -> slot >= 0 && slot < outputMask.length && outputMask[slot]);
        switch (plan.result()) {
            case INPUT_CHANGED -> {
                batch.cancel();
                return Result.INPUT_CHANGED;
            }
            case INVALID -> {
                batch.cancel();
                return Result.INVALID_TRANSACTION;
            }
            case COMMITTED, OUTPUT_BLOCKED -> {
                // Continue into the batch tick; a blocked plan holds progress without writes.
            }
        }
        boolean outputsReady = plan.ready();
        ProcessingBatch.TickResult result = batch.tickSnapshotTransactional(definition.id(), definition.fingerprint(),
                inputSnapshot, definition.durationTicks(), structureFormed, heatAvailable, outputsReady,
                () -> ProcessingTransaction.commitDetailed(plan));
        return switch (result) {
            case IDLE -> Result.IDLE;
            case PROGRESSED -> Result.PROGRESSED;
            case NEEDS_STRUCTURE -> Result.NEEDS_STRUCTURE;
            case NEEDS_HEAT -> Result.NEEDS_HEAT;
            case OUTPUT_BLOCKED -> Result.OUTPUT_BLOCKED;
            case COMPLETED -> {
                MaterialRefiningProgress.onCompleted(level, controllerPos);
                yield Result.COMPLETED;
            }
            case INVALIDATED -> Result.INVALIDATED;
            case INPUT_CHANGED -> Result.INPUT_CHANGED;
            case INVENTORY_CHANGED -> Result.INVENTORY_CHANGED;
            case INVALID_TRANSACTION -> Result.INVALID_TRANSACTION;
            case COMMIT_FAILED -> Result.COMMIT_FAILED;
        };
    }

    /**
     * The only shared achievement hook. Call immediately after all inputs and outputs have atomically committed;
     * passing any other transaction result is a no-op.
     */
    public static boolean onAtomicCommit(ServerLevel level, BlockPos controllerPos,
                                         ProcessingTransaction.Result transaction) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(controllerPos, "controllerPos");
        if (transaction != ProcessingTransaction.Result.COMMITTED) {
            return false;
        }
        MaterialRefiningProgress.onCompleted(level, controllerPos);
        return true;
    }
}
