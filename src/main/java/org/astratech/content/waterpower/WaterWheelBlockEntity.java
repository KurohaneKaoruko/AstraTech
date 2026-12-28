package org.astratech.content.waterpower;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.nativepower.MechanicalWorkSource;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerNetwork;

/** Live natural head pays one work unit per four ticks; there is no stored or offline work. */
public final class WaterWheelBlockEntity extends BlockEntity implements MechanicalWorkSource {
    public static final int WORK_INTERVAL = 4;
    public static final int DATA_VERSION = 1;
    // Four independent rotors per phase fill the existing generator's four strokes per tick.
    public static final int MAX_WHEELS = WORK_INTERVAL * NativePowerBlockEntity.WORK_PER_TICK;
    private static final String DATA_KEY = "WaterWheel";
    private static final String QUARANTINE_KEY = "WaterWheelQuarantine";
    private long lastAttemptTick = Long.MIN_VALUE;
    private long lastOutputTick = Long.MIN_VALUE;
    private long lastServerTick = Long.MIN_VALUE;
    private CompoundTag quarantined;
    private CompoundTag loadedEnvelope;
    private boolean disposed;
    private boolean unloaded;
    private long generation;
    private long lastSweepTick = Long.MIN_VALUE;
    private NativePowerNetwork.Status lastRoute = NativePowerNetwork.Status.WAITING_WORK;

    public WaterWheelBlockEntity(BlockPos pos, BlockState state) {
        super(WaterPowerContent.WATER_WHEEL_ENTITY.get(), pos, state);
    }

    @Override
    public Level mechanicalLevel() { return level; }

    @Override
    public BlockPos mechanicalPosition() { return worldPosition; }

    @Override
    public boolean operational() {
        return !disposed && !unloaded && quarantined == null && level != null && !level.isClientSide && !isRemoved() && !futureClock()
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this
                && getBlockState().is(WaterPowerContent.WATER_WHEEL.get());
    }

    @Override
    public Direction facing() {
        return getBlockState().getValue(WaterWheelBlock.FACING);
    }

    public boolean hasInvalidSavedData() { return quarantined != null || futureClock(); }

    private boolean futureClock() {
        return level != null && (lastAttemptTick > level.getGameTime() || lastOutputTick > level.getGameTime()
                || lastServerTick > level.getGameTime());
    }

    private WaterWheelBlockEntity adjacent(Direction offset) {
        BlockPos next = worldPosition.relative(offset);
        if (!level.hasChunkAt(next)) return null;
        return level.getBlockEntity(next) instanceof WaterWheelBlockEntity wheel && wheel.facing() == facing() ? wheel : null;
    }

    /** Hub to hub only. Ordinary shafts can extend the output, never splice separate banks. */
    public boolean inLine() {
        return level != null && (adjacent(facing()) != null || adjacent(facing().getOpposite()) != null);
    }

    private boolean onPhase() {
        if (!inLine()) return true;
        var axis = facing();
        int along = worldPosition.getX() * axis.getStepX() + worldPosition.getZ() * axis.getStepZ();
        return Math.floorMod(along, WORK_INTERVAL) == Math.floorMod(level.getGameTime(), WORK_INTERVAL);
    }

    /** An intermediate hub carries only the already offered stroke. Its own budget stays untouched. */
    public NativePowerNetwork.Status throughStatus(Direction direction) {
        if (!operational()) return NativePowerNetwork.Status.INVALID_DATA;
        if (direction != facing()) return NativePowerNetwork.Status.WRONG_DIRECTION;
        return switch (WaterWheelFlow.rim(level, worldPosition, direction.getCounterClockWise())) {
            case READY -> NativePowerNetwork.Status.READY;
            case UNLOADED -> NativePowerNetwork.Status.UNLOADED;
            default -> NativePowerNetwork.Status.STOPPED;
        };
    }

    @Override
    public long offerGeneration() { return generation; }

    @Override
    public boolean payableAfterPreview(long lease, int offered) {
        return lease == generation && offered == 1 && availableWork() == offered;
    }

    private boolean due() {
        if (level == null) return false;
        long now = level.getGameTime();
        return WaterWheelOutputBudget.available(level, worldPosition) && (lastAttemptTick == Long.MIN_VALUE
                || now >= lastAttemptTick && now - lastAttemptTick >= WORK_INTERVAL) && onPhase();
    }

    public WaterWheelFlow.Status flowStatus() {
        return WaterWheelFlow.inspect(level, worldPosition, facing());
    }

    @Override
    public int availableWork() {
        return operational() && due() && flowStatus() == WaterWheelFlow.Status.READY ? 1 : 0;
    }

    @Override
    public int remainingWorkOutput() {
        return operational() && due() ? 1 : 0;
    }

    @Override
    public void commitWorkOutput(int accepted) {
        if (accepted != 1 || !operational() || !due()) return;
        WaterWheelOutputBudget.commit(level, worldPosition);
        lastAttemptTick = level.getGameTime();
        lastOutputTick = lastAttemptTick;
        lastRoute = NativePowerNetwork.Status.READY;
        loadedEnvelope = null;
        BlockState state = getBlockState();
        level.setBlock(worldPosition, state.setValue(WaterWheelBlock.ROTATION,
                (state.getValue(WaterWheelBlock.ROTATION) + 1) % 4), Block.UPDATE_CLIENTS);
        setChanged();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, WaterWheelBlockEntity machine) {
        if (!machine.operational() || machine.lastSweepTick == level.getGameTime()
                || machine.adjacent(machine.facing()) != null || NativePowerNetwork.waterOfferActive(level)) return;
        // Only the hub at the output end schedules this row. Grouping all offers on the same
        // side of the generator tick avoids phase losses when chunks tick in a different order.
        machine.lastSweepTick = level.getGameTime();
        Direction axis = machine.facing();
        WaterWheelBlockEntity payer = machine;
        for (int i = 0; i < MAX_WHEELS && payer != null && payer.operational(); i++) {
            payer.attempt();
            if (!payer.operational() || payer.facing() != axis || !machine.operational()) break;
            payer = payer.adjacent(axis.getOpposite());
        }
    }

    private void attempt() {
        long now = level.getGameTime();
        if (lastServerTick == now || !due()) return;
        long lease = generation;
        var route = NativePowerNetwork.offer(this, 1, false);
        if (lease != generation || !operational() || level.getGameTime() != now) return;
        // Discard the opportunity on back-pressure. No shaft or hub is a store of unpaid work.
        lastServerTick = lastAttemptTick = now;
        loadedEnvelope = null;
        lastRoute = route.status();
        setChanged();
    }

    public void showStatus(Player player) {
        boolean live = operational();
        WaterWheelFlow.Status water = live ? flowStatus() : null;
        String state = !live ? "invalid_data" : water != WaterWheelFlow.Status.READY
                ? water.name().toLowerCase(Locale.ROOT) : !due() ? "cooldown" : "ready";
        // Keep the last real route diagnosis visible between opportunities. A failed water check
        // takes precedence over cooldown; inspecting a blocked wheel must explain the obstruction.
        var route = !live ? NativePowerNetwork.Status.INVALID_DATA
                : due() ? NativePowerNetwork.offer(this, 1, true).status() : lastRoute;
        player.displayClientMessage(Component.translatable("gui.astratech.water_wheel.status",
                Component.translatable("direction.astratech.native_power." + facing().getSerializedName()),
                Component.translatable("gui.astratech.water_wheel.state." + state),
                Component.translatable("gui.astratech.native_power.state." + route.name().toLowerCase(Locale.ROOT))), true);
    }

    public void discardPower() { disposed = true; generation++; setChanged(); }

    @Override
    public void onChunkUnloaded() {
        unloaded = true;
        generation++;
        super.onChunkUnloaded();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        unloaded = false;
    }

    @Override
    public void setRemoved() {
        generation++;
        super.setRemoved();
    }

    @Override
    public void setBlockState(BlockState state) {
        Direction old = facing();
        super.setBlockState(state);
        if (old != facing()) generation++;
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        if (quarantined != null) { tag.put(QUARANTINE_KEY, quarantined.copy()); return; }
        CompoundTag data = new CompoundTag();
        data.putInt("Version", DATA_VERSION);
        data.putString("Facing", facing().getSerializedName());
        data.putLong("LastAttemptTick", lastAttemptTick);
        data.putLong("LastOutputTick", lastOutputTick);
        data.putLong("LastServerTick", lastServerTick);
        // loadStatic has no Level. Once attached, future clocks fail closed even in public offer;
        // saving preserves the original envelope as quarantine without mutating a preview query.
        if (futureClock()) {
            CompoundTag raw = loadedEnvelope == null ? tag.copy() : loadedEnvelope.copy();
            if (loadedEnvelope == null) raw.put(DATA_KEY, data);
            tag.put(QUARANTINE_KEY, raw);
        } else tag.put(DATA_KEY, data);
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        generation++;
        disposed = false;
        lastAttemptTick = lastOutputTick = lastServerTick = Long.MIN_VALUE;
        quarantined = null;
        loadedEnvelope = null;
        lastRoute = NativePowerNetwork.Status.WAITING_WORK;
        if (tag.contains(QUARANTINE_KEY)) {
            quarantined = tag.contains(QUARANTINE_KEY, Tag.TAG_COMPOUND)
                    ? tag.getCompound(QUARANTINE_KEY).copy() : tag.copy();
            return;
        }
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (!validData(data)) { quarantined = tag.copy(); return; }
        loadedEnvelope = tag.copy();
        lastAttemptTick = data.getLong("LastAttemptTick");
        lastOutputTick = data.getLong("LastOutputTick");
        lastServerTick = data.getLong("LastServerTick");
    }

    private boolean validData(CompoundTag data) {
        return data.contains("Version", Tag.TAG_INT) && data.getInt("Version") == DATA_VERSION
                && data.contains("Facing", Tag.TAG_STRING) && data.getString("Facing").equals(facing().getSerializedName())
                && timestamp(data, "LastAttemptTick") && timestamp(data, "LastOutputTick")
                && timestamp(data, "LastServerTick") && data.getLong("LastOutputTick") <= data.getLong("LastAttemptTick")
                && data.getLong("LastServerTick") <= data.getLong("LastAttemptTick");
    }

    private static boolean timestamp(CompoundTag data, String key) {
        return data.contains(key, Tag.TAG_LONG) && (data.getLong(key) >= 0 || data.getLong(key) == Long.MIN_VALUE);
    }
}
