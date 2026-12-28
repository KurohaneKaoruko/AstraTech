package org.astratech.content.waterpurification;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.astratech.material.MaterialLedger;

/** Bounded exact batch inventory. No externally mutable FluidStack or live collection is exposed. */
public final class NaturalWaterTank {
    public static final int CAPACITY_MB = 16_000;
    private List<NaturalWaterBatch> batches = List.of();

    public int millibuckets() {
        return batches.stream().mapToInt(NaturalWaterBatch::inputMillibuckets).sum();
    }

    public MaterialLedger ledger() {
        MaterialLedger result = MaterialLedger.EMPTY;
        for (NaturalWaterBatch batch : batches) {
            result = result.plus(batch.inputLedger());
        }
        return result;
    }

    public List<NaturalWaterBatch> batches() {
        return batches;
    }

    NaturalWaterTank copy() {
        NaturalWaterTank candidate = new NaturalWaterTank();
        candidate.batches = batches;
        return candidate;
    }

    public boolean fill(NaturalWaterBatch batch, boolean simulate) {
        NaturalWaterProfiles.requireSupported(batch);
        if (batch.inputMillibuckets() > CAPACITY_MB - millibuckets()) {
            return false;
        }
        List<NaturalWaterBatch> next = new ArrayList<>(batches);
        int matching = -1;
        for (int index = 0; index < next.size(); index++) {
            if (next.get(index).inputMapping().equals(batch.inputMapping())) {
                matching = index;
                break;
            }
        }
        if (matching >= 0) {
            next.set(matching, NaturalWaterProfiles.merge(next.get(matching), batch));
        } else {
            next.add(batch);
        }
        if (!simulate) {
            batches = List.copyOf(next);
        }
        return true;
    }

    public NaturalWaterBatch drain(int maximumMillibuckets, boolean simulate) {
        if (maximumMillibuckets <= 0 || batches.isEmpty()) {
            return null;
        }
        NaturalWaterProfiles.Split split = NaturalWaterProfiles.split(batches.get(0),
                Math.min(maximumMillibuckets, batches.get(0).inputMillibuckets()));
        if (!simulate) {
            List<NaturalWaterBatch> next = new ArrayList<>(batches);
            if (split.remainder() == null) {
                next.remove(0);
            } else {
                next.set(0, split.remainder());
            }
            batches = List.copyOf(next);
        }
        return split.portion();
    }

    /**
     * Moves one head batch to another module-owned tank on the server thread.  All splits,
     * merges and capacity checks run against private candidates before either live inventory
     * changes.  No callbacks run between the two reference assignments; callers must defer
     * persistence/neighbor notifications until this method returns.
     *
     * @return the exact moved batch, or null when either end cannot complete the whole request
     */
    public NaturalWaterBatch transferTo(NaturalWaterTank destination, int maximumMillibuckets, boolean simulate) {
        if (destination == null || destination == this || maximumMillibuckets <= 0) return null;
        NaturalWaterTank nextSource = copy();
        NaturalWaterTank nextDestination = destination.copy();
        NaturalWaterBatch moved = nextSource.drain(maximumMillibuckets, false);
        if (moved == null || !nextDestination.fill(moved, false)) return null;
        if (!simulate) {
            batches = nextSource.batches;
            destination.batches = nextDestination.batches;
        }
        return moved;
    }

    public ListTag save() {
        ListTag saved = new ListTag();
        for (NaturalWaterBatch batch : batches) {
            saved.add(NaturalWaterBatch.CODEC.encodeStart(NbtOps.INSTANCE, batch).result().orElseThrow());
        }
        return saved;
    }

    /** Parse into a fresh inventory and replace only on complete success; repeated load never appends. */
    public void load(Tag raw) {
        if (!(raw instanceof ListTag list) || list.size() > 3) {
            throw new IllegalArgumentException("Invalid water tank list");
        }
        NaturalWaterTank candidate = new NaturalWaterTank();
        for (Tag entry : list) {
            NaturalWaterBatch batch = NaturalWaterBatch.CODEC.parse(NbtOps.INSTANCE, entry).result().orElseThrow();
            if (!candidate.fill(batch, false)) {
                throw new IllegalArgumentException("Saved water tank exceeds capacity");
            }
        }
        batches = candidate.batches;
    }

    public void clear() {
        batches = List.of();
    }
}
