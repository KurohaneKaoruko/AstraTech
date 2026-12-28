package org.astratech.content.waterpurification;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.nativepower.MechanicalWorkReceiver;

/** A shaft-paid displacement pulse; water always remains in its source or destination. */
public final class MechanicalWaterPumpBlockEntity extends WaterMachineBlockEntity implements MechanicalWorkReceiver {
    public static final int WORK_PER_PULSE = 20;
    public static final int MAX_TRANSFER_MILLIBUCKETS = 1_000;
    private static final IItemHandler NO_ITEMS = new IItemHandler() {
        @Override public int getSlots() { return 0; }
        @Override public ItemStack getStackInSlot(int slot) { throw new IndexOutOfBoundsException(slot); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { throw new IndexOutOfBoundsException(slot); }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { throw new IndexOutOfBoundsException(slot); }
        @Override public int getSlotLimit(int slot) { throw new IndexOutOfBoundsException(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) { throw new IndexOutOfBoundsException(slot); }
    };

    private int progress;
    private long lastWorkTick = Long.MIN_VALUE;
    private long lastCommitTick = Long.MIN_VALUE;
    private boolean receivingWork;
    private boolean transferring;
    private boolean dirtyWork;
    private CompoundTag loadedState;

    public MechanicalWaterPumpBlockEntity(BlockPos pos, BlockState state) {
        super(MechanicalWaterPumpContent.ENTITY.get(), pos, state);
    }

    @Override public Level mechanicalLevel() { return level; }
    @Override public BlockPos mechanicalPosition() { return worldPosition; }

    @Override public IItemHandler itemHandler() { return NO_ITEMS; }
    @Override public Direction facing() { return getBlockState().getValue(MechanicalWaterPumpBlock.FACING); }
    public int progress() { return progress; }
    public long lastWorkTick() { return lastWorkTick; }
    /** Last attempted transfer tick, including output blockage; never an accumulated pumping budget. */
    public long lastCommitTick() { return lastCommitTick; }

    private boolean live() {
        return level instanceof ServerLevel server && server.getServer().isSameThread()
                && level.hasChunkAt(worldPosition) && available()
                && getBlockState().is(MechanicalWaterPumpContent.PUMP.get());
    }

    @Override public boolean operational() {
        return live() && lastWorkTick <= level.getGameTime() && lastCommitTick <= level.getGameTime();
    }

    /** Only the deferred, already paid processTick transaction may request an actual endpoint transfer. */
    boolean committingTransfer() {
        return transferring && progress == WORK_PER_PULSE && operational()
                && level.getGameTime() > lastWorkTick && lastCommitTick == level.getGameTime();
    }

    /** Consume the paid pulse in the same callback-free section as the water endpoint writes. */
    void completeTransfer() {
        if (!committingTransfer() || !MechanicalPumpTransfer.authorizesCompletion(this)) {
            throw new IllegalStateException("No paid pump transfer transaction");
        }
        progress = 0;
        dirtyWork = true;
        loadedState = null;
    }

    /** loadStatic initially has no level; the first live lifecycle callback can reject future clocks exactly. */
    private void quarantineFutureClock() {
        if (!live() || lastWorkTick <= level.getGameTime() && lastCommitTick <= level.getGameTime()) return;
        CompoundTag envelope = new CompoundTag();
        CompoundTag raw = loadedState == null ? writeState(level.registryAccess()) : loadedState.copy();
        raw.putInt("Version", 1);
        envelope.put("WaterState", raw);
        loadAdditional(envelope, level.registryAccess());
        setChanged();
    }

    @Override public void onLoad() {
        super.onLoad();
        quarantineFutureClock();
    }

    /**
     * Returning one accepted work unit is the only change made before the network debits its
     * source and shafts. No water writes or external change notifications happen in this call.
     */
    @Override public int receiveWork(int maximum, Direction inputSide, boolean simulate) {
        if (!simulate && !receivingWork && !transferring) quarantineFutureClock();
        if (maximum <= 0 || receivingWork || transferring || !operational()
                || inputSide != facing().getOpposite() || progress >= WORK_PER_PULSE
                || lastWorkTick == level.getGameTime() || lastCommitTick == level.getGameTime()) return 0;
        receivingWork = true;
        try {
            if (!MechanicalPumpTransfer.transfer(this, true)) return 0;
            if (!simulate) {
                progress++;
                lastWorkTick = level.getGameTime();
                dirtyWork = true;
                loadedState = null;
            }
            return 1;
        } finally {
            receivingWork = false;
        }
    }

    /** Source payment has finished before a later world tick can perform the water transaction. */
    public void processTick() {
        if (receivingWork || transferring) return;
        quarantineFutureClock();
        if (!operational()) return;
        transferring = true;
        beginUpdate();
        try {
            long now = level.getGameTime();
            if (progress != WORK_PER_PULSE || now <= lastWorkTick || now <= lastCommitTick) return;
            lastCommitTick = now;
            loadedState = null;
            dirtyWork = true;
            MechanicalPumpTransfer.transfer(this, false);
        } finally {
            try {
                // Mark both blocked attempts and completed pulses even when an endpoint's later
                // dirty callback throws. Progress was consumed before any such callback.
                if (dirtyWork) {
                    dirtyWork = false;
                    setChanged();
                }
                endUpdate();
            } finally {
                transferring = false;
            }
        }
    }

    @Override public void interact(Player player, ItemStack held) {
        if (canUse(player)) showStatus(player);
    }

    @Override public void showStatus(Player player) {
        if (!canUse(player) || showQuarantine(player)) return;
        String status = !operational() ? "invalid_data" : progress == WORK_PER_PULSE ? "paid_waiting"
                : lastCommitTick > lastWorkTick && progress == 0 ? "transferred"
                : MechanicalPumpTransfer.transfer(this, true) ? "ready" : "needs_water_or_space";
        player.displayClientMessage(Component.translatableWithFallback("message.astratech.water.pump.status",
                "%s | %s/%s work", Component.translatableWithFallback("message.astratech.water.pump.state." + status,
                        switch (status) {
                            case "ready" -> "Ready for shaft work";
                            case "paid_waiting" -> "Paid pulse waiting for transfer";
                            case "transferred" -> "Water delivered";
                            case "invalid_data" -> "Saved data unavailable";
                            default -> "Check water below and tank ahead";
                        }), progress, WORK_PER_PULSE), true);
    }

    /** Inherit the single saved body, while excluding stale references and in-flight transactions. */
    @Override public void recoverOnRemoval() {
        if (receivingWork || transferring || !(level instanceof ServerLevel) || isRemoved()
                || !level.hasChunkAt(worldPosition) || level.getBlockEntity(worldPosition) != this) return;
        quarantineFutureClock();
        super.recoverOnRemoval();
    }

    @Override protected CompoundTag writeState(RegistryAccess registries) {
        CompoundTag state = new CompoundTag();
        state.putInt("Progress", progress);
        state.putLong("LastWorkTick", lastWorkTick);
        state.putLong("LastCommitTick", lastCommitTick);
        return state;
    }

    @Override protected void readState(CompoundTag state, RegistryAccess registries) {
        requireOnlyFields(state, "Version", "Progress", "LastWorkTick", "LastCommitTick");
        if (!state.contains("Progress", Tag.TAG_INT) || !state.contains("LastWorkTick", Tag.TAG_LONG)
                || !state.contains("LastCommitTick", Tag.TAG_LONG)) throw new IllegalArgumentException("Invalid pump state types");
        int savedProgress = state.getInt("Progress");
        long savedWorkTick = state.getLong("LastWorkTick");
        long savedCommitTick = state.getLong("LastCommitTick");
        if (savedProgress < 0 || savedProgress > WORK_PER_PULSE || !validTick(savedWorkTick) || !validTick(savedCommitTick)
                || savedProgress > 0 && savedWorkTick == Long.MIN_VALUE
                || savedProgress == 0 && (savedWorkTick == Long.MIN_VALUE ? savedCommitTick != Long.MIN_VALUE : savedCommitTick <= savedWorkTick)
                || savedProgress > 0 && savedProgress < WORK_PER_PULSE && savedCommitTick >= savedWorkTick
                || savedWorkTick != Long.MIN_VALUE && savedWorkTick == savedCommitTick
                || level != null && (savedWorkTick > level.getGameTime() || savedCommitTick > level.getGameTime())) {
            throw new IllegalArgumentException("Invalid pump progress or clock");
        }
        progress = savedProgress;
        lastWorkTick = savedWorkTick;
        lastCommitTick = savedCommitTick;
        loadedState = state.copy();
    }

    private static boolean validTick(long tick) { return tick == Long.MIN_VALUE || tick >= 0; }

    @Override protected void clearState() {
        progress = 0;
        lastWorkTick = lastCommitTick = Long.MIN_VALUE;
        dirtyWork = receivingWork = transferring = false;
        loadedState = null;
    }
}
