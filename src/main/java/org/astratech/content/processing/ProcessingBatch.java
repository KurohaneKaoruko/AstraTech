package org.astratech.content.processing;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.ProcessingTransaction.CommitStatus;

/** Saved work state that pins one recipe definition and one exact input stack until commit. */
public final class ProcessingBatch {
    private ResourceLocation activeRecipe;
    private CompoundTag activeDefinition = new CompoundTag();
    private CompoundTag activeInputSnapshot = new CompoundTag();
    private int progress;
    private int duration;

    public enum TickResult {
        IDLE,
        PROGRESSED,
        NEEDS_STRUCTURE,
        NEEDS_HEAT,
        OUTPUT_BLOCKED,
        COMPLETED,
        INVALIDATED,
        INPUT_CHANGED,
        INVENTORY_CHANGED,
        INVALID_TRANSACTION,
        COMMIT_FAILED
    }

    public int progress() {
        return progress;
    }

    public int duration() {
        return duration;
    }

    public ResourceLocation activeRecipe() {
        return activeRecipe;
    }

    public TickResult tick(ResourceLocation recipeId, CompoundTag definition, ItemStack input, int recipeDuration,
                           boolean structureFormed, boolean heatAvailable, boolean outputsReady,
                           BooleanSupplier commit) {
        Objects.requireNonNull(input, "input");
        if (input.isEmpty()) {
            cancel();
            return TickResult.IDLE;
        }
        CompoundTag snapshot = new CompoundTag();
        snapshot.putString("Item", BuiltInRegistries.ITEM.getKey(input.getItem()).toString());
        snapshot.putInt("Count", input.getCount());
        snapshot.putString("Components", input.getTag() == null ? "" : input.getTag().toString());
        return tickSnapshot(recipeId, definition, snapshot, recipeDuration, structureFormed, heatAvailable,
                outputsReady, commit);
    }

    /** Variant for machines whose batch consumes several inventory slots or a fluid/material ledger. */
    public TickResult tickSnapshot(ResourceLocation recipeId, CompoundTag definition, CompoundTag inputSnapshot,
                                   int recipeDuration, boolean structureFormed, boolean heatAvailable,
                                   boolean outputsReady, BooleanSupplier commit) {
        Objects.requireNonNull(commit, "commit");
        return tickSnapshotTransactional(recipeId, definition, inputSnapshot, recipeDuration, structureFormed,
                heatAvailable, outputsReady, () -> commit.getAsBoolean()
                        ? ProcessingTransaction.CommitStatus.COMMITTED
                        : ProcessingTransaction.CommitStatus.OUTPUT_BLOCKED);
    }

    /**
     * Transaction-aware variant that preserves commit failure details for machine status APIs.
     * A batch is completed and cleared only after the callback reports {@code COMMITTED}.
     */
    public TickResult tickSnapshotTransactional(ResourceLocation recipeId, CompoundTag definition,
                                                CompoundTag inputSnapshot, int recipeDuration,
                                                boolean structureFormed, boolean heatAvailable,
                                                boolean outputsReady,
                                                Supplier<CommitStatus> commit) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(inputSnapshot, "inputSnapshot");
        Objects.requireNonNull(commit, "commit");
        if (recipeId == null || inputSnapshot.isEmpty() || recipeDuration < 1 || recipeDuration > 72000) {
            cancel();
            return TickResult.IDLE;
        }
        if (activeRecipe == null) {
            if (!structureFormed) {
                return TickResult.NEEDS_STRUCTURE;
            }
            activeRecipe = recipeId;
            activeDefinition = definition.copy();
            activeInputSnapshot = inputSnapshot.copy();
            duration = recipeDuration;
        } else if (!activeRecipe.equals(recipeId) || !activeDefinition.equals(definition)
                || !activeInputSnapshot.equals(inputSnapshot) || recipeDuration != duration) {
            cancel();
            return TickResult.INVALIDATED;
        }
        if (!structureFormed) {
            cancel();
            return TickResult.NEEDS_STRUCTURE;
        }
        if (!heatAvailable) {
            return TickResult.NEEDS_HEAT;
        }
        if (!outputsReady) {
            return TickResult.OUTPUT_BLOCKED;
        }
        if (progress < duration) {
            progress++;
            return TickResult.PROGRESSED;
        }
        CommitStatus transaction = commit.get();
        if (transaction == null) {
            return TickResult.INVALID_TRANSACTION;
        }
        switch (transaction) {
            case COMMITTED -> {
                cancel();
                return TickResult.COMPLETED;
            }
            case INPUT_CHANGED -> {
                cancel();
                return TickResult.INPUT_CHANGED;
            }
            case INVENTORY_CHANGED -> {
                return TickResult.INVENTORY_CHANGED;
            }
            case OUTPUT_BLOCKED -> {
                return TickResult.OUTPUT_BLOCKED;
            }
            case COMMIT_FAILED -> {
                return TickResult.COMMIT_FAILED;
            }
            case INVALID -> {
                cancel();
                return TickResult.INVALID_TRANSACTION;
            }
        }
        return TickResult.INVALID_TRANSACTION;
    }

    public void cancel() {
        activeRecipe = null;
        activeDefinition = new CompoundTag();
        activeInputSnapshot = new CompoundTag();
        progress = 0;
        duration = 0;
    }

    public CompoundTag save(RegistryAccess registries) {
        CompoundTag tag = new CompoundTag();
        if (activeRecipe != null) {
            tag.putString("Recipe", activeRecipe.toString());
            tag.put("Definition", activeDefinition.copy());
            tag.put("InputSnapshot", activeInputSnapshot.copy());
            tag.putInt("Progress", progress);
            tag.putInt("Duration", duration);
        }
        return tag;
    }

    public void load(CompoundTag tag, RegistryAccess registries) {
        cancel();
        ResourceLocation recipe = ResourceLocation.tryParse(tag.getString("Recipe"));
        CompoundTag inputSnapshot = tag.getCompound("InputSnapshot").copy();
        int restoredDuration = tag.getInt("Duration");
        int restoredProgress = tag.getInt("Progress");
        if (recipe == null || inputSnapshot.isEmpty() || restoredDuration < 1 || restoredDuration > 72000
                || restoredProgress < 0 || restoredProgress > restoredDuration) {
            return;
        }
        activeRecipe = recipe;
        activeDefinition = tag.getCompound("Definition").copy();
        activeInputSnapshot = inputSnapshot;
        duration = restoredDuration;
        progress = restoredProgress;
    }
}
