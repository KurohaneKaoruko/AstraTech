package org.astratech.content.waterpurification;


import org.astratech.material.MaterialStackData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import org.astratech.material.ImpurityMaterials;

/** A finite geological inventory, not a fluid source block and never subject to vanilla source conversion. */
public final class MineralSpringBlockEntity extends WaterMachineBlockEntity {
    private boolean sampled;
    private NaturalWaterBatch reserve;
    private final IItemHandler items = new IItemHandler() {
        @Override public int getSlots() { return 1; }
        @Override public ItemStack getStackInSlot(int slot) {
            checkSlot(slot);
            NaturalWaterBatch preview = drain(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, true);
            return preview == null ? ItemStack.EMPTY : WaterBatchPackets.create(preview);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { checkSlot(slot); return stack; }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            checkSlot(slot);
            NaturalWaterBatch batch = amount <= 0 ? null : drain(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, simulate);
            return batch == null ? ItemStack.EMPTY : WaterBatchPackets.create(batch);
        }
        @Override public int getSlotLimit(int slot) { checkSlot(slot); return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { checkSlot(slot); return false; }
    };

    public MineralSpringBlockEntity(BlockPos pos, BlockState state) {
        super(WaterPurificationContent.MINERAL_SPRING_ENTITY.get(), pos, state);
    }

    private static void checkSlot(int slot) {
        if (slot != 0) throw new IndexOutOfBoundsException(slot);
    }

    /** Worldgen may pin the sample immediately. Ordinary placement/test sources pin it in onLoad or first real draw. */
    public void initialize(long seed) {
        if (!sampled && !quarantined()) {
            reserve = NaturalWaterProfiles.sample(seed ^ worldPosition.asLong());
            sampled = true;
            setChanged();
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) initialize(server.getSeed());
    }

    private NaturalWaterBatch currentReserve() {
        if (sampled) return reserve;
        return level instanceof ServerLevel server
                ? NaturalWaterProfiles.sample(server.getSeed() ^ worldPosition.asLong()) : null;
    }

    public int remainingMillibuckets() {
        NaturalWaterBatch current = quarantined() ? null : currentReserve();
        return current == null ? 0 : current.inputMillibuckets();
    }

    public NaturalWaterBatch drain(int maximumMillibuckets, boolean simulate) {
        if (!available() || maximumMillibuckets <= 0) return null;
        NaturalWaterBatch current = currentReserve();
        if (current == null) return null;
        NaturalWaterProfiles.Split split = NaturalWaterProfiles.split(current,
                Math.min(maximumMillibuckets, current.inputMillibuckets()));
        if (!simulate) {
            reserve = split.remainder();
            sampled = true;
            setChanged();
        }
        return split.portion();
    }

    /** A pump candidate samples/splits without pinning or spending the finite reserve. */
    NaturalWaterProfiles.Split previewPumpDraw() {
        if (!MechanicalPumpTransfer.authorizesSpring(this)) return null;
        NaturalWaterBatch current = currentReserve();
        return current == null ? null : NaturalWaterProfiles.split(current,
                Math.min(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, current.inputMillibuckets()));
    }

    /** Called only after the paired destination candidate is complete; no callbacks or fallible parsing here. */
    void commitPumpDraw(NaturalWaterProfiles.Split split) {
        if (!MechanicalPumpTransfer.authorizesSpring(this)) throw new IllegalStateException("No local pump transaction");
        reserve = split.remainder();
        sampled = true;
    }

    @Override public IItemHandler itemHandler() { return items; }

    @Override
    public void interact(Player player, ItemStack held) {
        if (!canUse(player)) return;
        if (held.isEmpty() && !player.isShiftKeyDown()) {
            give(player, items.extractItem(0, 1, false));
        }
        showStatus(player);
    }

    @Override
    public void showStatus(Player player) {
        if (showQuarantine(player)) return;
        NaturalWaterBatch current = currentReserve();
        var message = Component.translatable("message.astratech.water.spring", remainingMillibuckets());
        if (current != null) message.append(" | ").append(WaterBatchReadout.sample(current));
        player.displayClientMessage(message, true);
    }

    @Override
    protected CompoundTag writeState(RegistryAccess registries) {
        CompoundTag saved = new CompoundTag();
        // Persist even a never-extracted source so the sample cannot change after a profile update.
        NaturalWaterBatch current = currentReserve();
        saved.putBoolean("Sampled", sampled || current != null);
        if (current != null) saved.put("Reserve", NaturalWaterBatch.CODEC.encodeStart(NbtOps.INSTANCE, current).result().orElseThrow());
        return saved;
    }

    @Override
    protected void readState(CompoundTag state, RegistryAccess registries) {
        requireOnlyFields(state, "Version", "Sampled", "Reserve");
        if (!state.contains("Sampled", Tag.TAG_BYTE) || !state.getBoolean("Sampled")) {
            throw new IllegalArgumentException("A saved spring must already have a pinned sample");
        }
        sampled = true;
        if (state.contains("Reserve")) {
            reserve = NaturalWaterBatch.CODEC.parse(NbtOps.INSTANCE, state.get("Reserve")).result().orElseThrow();
            NaturalWaterProfiles.requireSupported(reserve);
        }
    }

    @Override protected void clearState() { sampled = false; reserve = null; }

    @Override
    public void recoverOnRemoval() {
        if (!beginSourceRecovery()) return;
        if (quarantined()) {
            ItemStack packet = ImpurityMaterials.emptyPacket();
            CompoundTag raw = new CompoundTag();
            raw.put("QuarantinedMineralSpring", saveWithFullMetadata());
            MaterialStackData.setCustomData(packet, raw);
            Block.popResource(level, worldPosition, packet);
        } else {
            NaturalWaterBatch remaining = currentReserve();
            while (remaining != null) {
                NaturalWaterProfiles.Split split = NaturalWaterProfiles.split(remaining,
                        Math.min(NaturalWaterProfiles.TRANSFER_MILLIBUCKETS, remaining.inputMillibuckets()));
                Block.popResource(level, worldPosition, WaterBatchPackets.create(split.portion()));
                remaining = split.remainder();
            }
        }
        reserve = null;
        sampled = true;
        setChanged();
    }
}
