package org.astratech.content.waterpurification;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import org.astratech.material.MaterialLedger;

/** The existing fluid_tank ID now stores real, provenance-bearing batch payloads instead of a generic raw fluid. */
public final class WaterBatchTankBlockEntity extends WaterMachineBlockEntity {
    private NaturalWaterTank tank = new NaturalWaterTank();
    private final IItemHandler items = new IItemHandler() {
        @Override public int getSlots() { return 2; }
        @Override public ItemStack getStackInSlot(int slot) {
            checkSlot(slot);
            if (slot == 0 || !available()) return ItemStack.EMPTY;
            NaturalWaterBatch batch = tank.drain(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, true);
            return batch == null ? ItemStack.EMPTY : WaterBatchPackets.create(batch);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            checkSlot(slot);
            if (slot != 0 || !available() || !WaterBatchPackets.valid(stack)) return stack;
            if (!tank.fill(WaterBatchPackets.require(stack.copyWithCount(1)), simulate)) return stack;
            if (!simulate) setChanged();
            return stack.copyWithCount(stack.getCount() - 1);
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            checkSlot(slot);
            if (slot != 1 || amount < 1 || !available()) return ItemStack.EMPTY;
            NaturalWaterBatch batch = tank.drain(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, simulate);
            if (batch == null) return ItemStack.EMPTY;
            if (!simulate) setChanged();
            return WaterBatchPackets.create(batch);
        }
        @Override public int getSlotLimit(int slot) { checkSlot(slot); return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            checkSlot(slot);
            return slot == 0 && available() && WaterBatchPackets.valid(stack);
        }
    };

    public WaterBatchTankBlockEntity(BlockPos pos, BlockState state) {
        super(WaterPurificationContent.WATER_TANK_ENTITY.get(), pos, state);
    }

    private static void checkSlot(int slot) {
        if (slot < 0 || slot > 1) throw new IndexOutOfBoundsException(slot);
    }

    @Override public IItemHandler itemHandler() { return items; }
    public int storedMillibuckets() { return tank.millibuckets(); }
    public MaterialLedger storedLedger() { return tank.ledger(); }
    public List<NaturalWaterBatch> batches() { return tank.batches(); }

    boolean sendPumpTransfer(WaterMachineBlockEntity destination, boolean simulate) {
        if (!MechanicalPumpTransfer.authorizes(this, destination)) return false;
        NaturalWaterTank candidate = tank.copy();
        NaturalWaterBatch portion = candidate.drain(MechanicalWaterPumpBlockEntity.MAX_TRANSFER_MILLIBUCKETS, false);
        if (!MechanicalPumpTransfer.deliver(this, destination, portion, simulate)) return false;
        if (!simulate) tank = candidate;
        return true;
    }

    boolean receivePumpTransfer(WaterMachineBlockEntity source, NaturalWaterBatch portion, boolean simulate) {
        return MechanicalPumpTransfer.authorizes(source, this) && tank.fill(portion, simulate);
    }

    /** Exact local tank-to-tank transfer, with both dirty notifications after the atomic debit/credit. */
    public boolean pullFromTank(WaterBatchTankBlockEntity source, boolean simulate) {
        if (source == null || source == this || level == null || source.getLevel() != level
                || !worldPosition.closerThan(source.getBlockPos(), 1.1)
                || !level.hasChunkAt(worldPosition) || !level.hasChunkAt(source.getBlockPos())
                || !available() || !source.available()) return false;
        beginUpdate();
        source.beginUpdate();
        try {
            if (source.tank.transferTo(tank, NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, simulate) == null) return false;
            if (!simulate) {
                source.setChanged();
                setChanged();
            }
            return true;
        } finally {
            source.endUpdate();
            endUpdate();
        }
    }

    /** Local server-thread transfer: destination is completely preflighted before any source debit. */
    public boolean pullFromSpring(MineralSpringBlockEntity spring, boolean simulate) {
        if (!available() || spring.getLevel() != level
                || !worldPosition.closerThan(spring.getBlockPos(), 1.1)) return false;
        NaturalWaterBatch batch = spring.drain(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, true);
        if (batch == null || !tank.fill(batch, true)) return false;
        if (!simulate) {
            beginUpdate();
            spring.beginUpdate();
            try {
                NaturalWaterBatch extracted = spring.drain(batch.inputMillibuckets(), false);
                // Both participants are module-owned; notifications run only after both writes finish.
                tank.fill(extracted, false);
                setChanged();
            } finally {
                spring.endUpdate();
                endUpdate();
            }
        }
        return true;
    }

    @Override
    public void interact(Player player, ItemStack held) {
        if (!canUse(player)) return;
        if (!held.isEmpty()) {
            ItemStack remainder = items.insertItem(0, held.copy(), false);
            held.setCount(remainder.getCount());
        } else if (player.isShiftKeyDown() && available()) {
            for (Direction side : Direction.values()) {
                BlockPos adjacent = worldPosition.relative(side);
                if (!level.hasChunkAt(adjacent)) continue;
                var neighbor = level.getBlockEntity(adjacent);
                if (neighbor instanceof MineralSpringBlockEntity spring && pullFromSpring(spring, false)
                        || neighbor instanceof WaterBatchTankBlockEntity source && pullFromTank(source, false)) break;
            }
        } else {
            give(player, items.extractItem(1, 1, false));
        }
        showStatus(player);
    }

    @Override
    public void showStatus(Player player) {
        if (showQuarantine(player)) return;
        var message = Component.translatable(
                "message.astratech.water.tank", tank.millibuckets(), NaturalWaterTank.CAPACITY_MB,
                org.astratech.material.MassDisplay.compact(tank.ledger().totalMicrograms()), tank.batches().size());
        for (NaturalWaterBatch batch : tank.batches()) message.append(" | ").append(WaterBatchReadout.sample(batch));
        player.displayClientMessage(message, true);
    }

    @Override
    protected CompoundTag writeState(RegistryAccess registries) {
        CompoundTag saved = new CompoundTag();
        saved.put("Batches", tank.save());
        return saved;
    }

    @Override
    protected void readState(CompoundTag state, RegistryAccess registries) {
        requireOnlyFields(state, "Version", "Batches");
        requireFields(state, "Batches");
        tank.load(state.get("Batches"));
    }

    @Override protected void clearState() { tank.clear(); }
}
