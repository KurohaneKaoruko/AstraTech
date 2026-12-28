package org.astratech.content.windpower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.astratech.content.nativepower.MechanicalWorkSource;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.nativepower.NativePowerKind;

/**
 * Renewable but deliberately low-rate wind work. There is no FE capability or offline work buffer;
 * one work unit is available after each twenty-tick cooldown in rainy, open-sky conditions.
 * Rainy world weather is the current environmental wind model, not a material feed.
 */
public final class WindTurbineBlockEntity extends BlockEntity implements MechanicalWorkSource {
    public static final int DATA_VERSION = 1;
    public static final int PULSE_INTERVAL_TICKS = 20;
    public static final int WORK_PER_PULSE = 1;
    private static final String DATA_KEY = "WindTurbine";
    private static final String QUARANTINE_KEY = "WindTurbineQuarantine";

    public enum Environment {
        OPEN, CALM, BLOCKED, UNLOADED, INVALID_DATA
    }

    private enum Check {
        READY, BEARING, SHAFT, MISALIGNED, DIMENSION, HEIGHT, CLEARANCE, ROOF, DRY, UNLOADED, INVALID
    }

    private long lastOutputTick = Long.MIN_VALUE;
    private long lastServerTick = Long.MIN_VALUE;
    private CompoundTag quarantined;
    private CompoundTag loadedEnvelope;
    private boolean disposed;

    public WindTurbineBlockEntity(BlockPos pos, BlockState state) {
        super(WindPowerContent.WIND_TURBINE_ENTITY.get(), pos, state);
    }

    @Override
    public Level mechanicalLevel() { return level; }

    @Override
    public BlockPos mechanicalPosition() { return worldPosition; }

    @Override
    public boolean operational() {
        return operational(true);
    }

    private boolean operational(boolean quarantineFutureClock) {
        if (disposed || quarantined != null || level == null || level.isClientSide || isRemoved()
                || !level.hasChunkAt(worldPosition) || level.getBlockEntity(worldPosition) != this) {
            return false;
        }
        if (futureClock(lastOutputTick) || futureClock(lastServerTick)) {
            if (quarantineFutureClock) quarantineLoadedEnvelope();
            return false;
        }
        return true;
    }

    private boolean futureClock(long tick) {
        return tick != Long.MIN_VALUE && tick > level.getGameTime();
    }

    private void quarantineLoadedEnvelope() {
        if (quarantined == null) {
            quarantined = loadedEnvelope == null ? new CompoundTag() : loadedEnvelope.copy();
            setChanged();
        }
    }

    public boolean hasInvalidSavedData() {
        if (level != null && !level.isClientSide) operational();
        return quarantined != null;
    }

    @Override
    public Direction facing() {
        return getBlockState().getValue(WindTurbineBlock.FACING);
    }

    /** A 3x3x3 swept field must be clear; direct sky and rainy world weather define the wind window. */
    public Environment environment() {
        if (!operational()) return Environment.INVALID_DATA;
        return switch (checkExposure(new BlockPos.MutableBlockPos())) {
            case READY -> Environment.OPEN;
            case DIMENSION, DRY -> Environment.CALM;
            case UNLOADED -> Environment.UNLOADED;
            case HEIGHT, CLEARANCE, ROOF -> Environment.BLOCKED;
            default -> Environment.INVALID_DATA;
        };
    }

    private Check checkExposure(BlockPos.MutableBlockPos cell) {
        if (!level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling()) return Check.DIMENSION;
        for (int dy = 1; dy <= 3; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    cell.setWithOffset(worldPosition, dx, dy, dz);
                    if (level.isOutsideBuildHeight(cell)) return Check.HEIGHT;
                    if (!level.hasChunkAt(cell)) return Check.UNLOADED;
                    if (!level.getBlockState(cell).isAir()) return Check.CLEARANCE;
                }
            }
        }
        BlockPos rotor = worldPosition.above(2);
        if (!level.hasChunkAt(rotor)) return Check.UNLOADED;
        // canSeeSky reads propagated light, which may lag a new roof or pass through glass.
        // WORLD_SURFACE updates synchronously and requires a physically open centre column.
        if (level.getHeight(Heightmap.Types.WORLD_SURFACE, rotor.getX(), rotor.getZ()) > rotor.getY()) {
            return Check.ROOF;
        }
        return level.isRaining() ? Check.READY : Check.DRY;
    }

    /** A separate calibrated bearing supports the turbine; a real aligned shaft connects its output. */
    public boolean hasShaftBearing() {
        return operational() && checkDrive() == Check.READY;
    }

    private Check checkDrive() {
        BlockPos supportPos = worldPosition.below();
        if (!level.hasChunkAt(supportPos)) return Check.UNLOADED;
        if (!level.getBlockState(supportPos).is(WindPowerContent.WIND_TURBINE_BEARING.get())) return Check.BEARING;
        BlockPos shaftPos = worldPosition.relative(facing());
        if (!level.hasChunkAt(shaftPos)) return Check.UNLOADED;
        if (!(level.getBlockEntity(shaftPos) instanceof NativePowerBlockEntity shaft)
                || shaft.kind() != NativePowerKind.SHAFT) return Check.SHAFT;
        if (!shaft.operational()) return Check.INVALID;
        return shaft.facing() == facing() ? Check.READY : Check.MISALIGNED;
    }

    public Component diagnosis() {
        if (!operational(false)) return Component.translatable("message.astratech.wind_turbine.unavailable");
        Check check = checkDrive();
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        if (check == Check.READY) check = checkExposure(cell);
        return switch (check) {
            case BEARING -> Component.translatable("message.astratech.wind_turbine.bearing");
            case SHAFT -> Component.translatable("message.astratech.wind_turbine.shaft", outputDirection());
            case MISALIGNED -> alignment(1);
            case DIMENSION -> Component.translatable("message.astratech.wind_turbine.dimension");
            case HEIGHT -> Component.translatable("message.astratech.wind_turbine.height");
            case CLEARANCE -> Component.translatable("message.astratech.wind_turbine.clearance",
                    cell.getX(), cell.getY(), cell.getZ());
            case ROOF -> Component.translatable("message.astratech.wind_turbine.roof");
            case DRY -> Component.translatable("message.astratech.wind_turbine.rain");
            case UNLOADED -> Component.translatable("message.astratech.wind_turbine.unloaded");
            case INVALID -> Component.translatable("message.astratech.wind_turbine.unavailable");
            case READY -> pulseAvailable() ? previewLoad()
                    : Component.translatable("message.astratech.wind_turbine.cooldown");
        };
    }

    private Component outputDirection() {
        return Component.translatable("direction.astratech.native_power." + facing().getSerializedName());
    }

    private Component alignment(int distance) {
        return Component.translatable("message.astratech.wind_turbine.align", outputDirection(), distance);
    }

    private Component previewLoad() {
        NativePowerNetwork.Result result = NativePowerNetwork.offer(this, WORK_PER_PULSE, true);
        if (result.accepted() == WORK_PER_PULSE) {
            return Component.translatable("message.astratech.wind_turbine.ready");
        }
        return switch (result.status()) {
            case WRONG_DIRECTION -> alignment(result.visited());
            case TOO_LONG -> Component.translatable("gui.astratech.native_power.state.too_long");
            case UNLOADED -> Component.translatable("message.astratech.wind_turbine.unloaded");
            case NO_TARGET -> Component.translatable("message.astratech.wind_turbine.connections");
            case CYCLE -> Component.translatable("gui.astratech.native_power.state.cycle");
            case OUTPUT_FULL -> Component.translatable("gui.astratech.native_power.state.output_full");
            case THROUGHPUT -> Component.translatable("gui.astratech.native_power.state.throughput");
            case INVALID_DATA, STOPPED -> Component.translatable("message.astratech.wind_turbine.unavailable");
            default -> Component.translatable("message.astratech.wind_turbine.waiting");
        };
    }

    private boolean pulseAvailable() {
        long now = level.getGameTime();
        return now >= 0 && WindTurbineOutputBudget.available(level, worldPosition)
                && (lastOutputTick == Long.MIN_VALUE
                || now - lastOutputTick >= PULSE_INTERVAL_TICKS);
    }

    @Override
    public int availableWork() {
        return operational() && environment() == Environment.OPEN && hasShaftBearing() && pulseAvailable()
                ? WORK_PER_PULSE : 0;
    }

    @Override
    public int remainingWorkOutput() {
        return availableWork();
    }

    @Override
    public void commitWorkOutput(int accepted) {
        // The network has already qualified the environment and the receiver has accepted the work.
        // A receiver callback changing weather/clearance must not cancel the accepted pulse's debit.
        if (accepted != WORK_PER_PULSE || !operational() || !pulseAvailable()) return;
        long now = level.getGameTime();
        WindTurbineOutputBudget.commit(level, worldPosition);
        lastOutputTick = now;
        lastServerTick = now;
        BlockState state = getBlockState();
        level.setBlock(worldPosition, state.setValue(WindTurbineBlock.ROTATION,
                (state.getValue(WindTurbineBlock.ROTATION) + 1) % 4), Block.UPDATE_CLIENTS);
        setChanged();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, WindTurbineBlockEntity turbine) {
        if (!turbine.operational() || turbine.lastServerTick == level.getGameTime()) return;
        turbine.lastServerTick = level.getGameTime();
        if (turbine.availableWork() > 0) {
            NativePowerNetwork.offer(turbine, WORK_PER_PULSE, false);
        }
        turbine.setChanged();
    }

    public void dispose() {
        disposed = true;
        setChanged();
    }

    protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        if (quarantined != null) {
            tag.put(QUARANTINE_KEY, quarantined.copy());
            return;
        }
        CompoundTag data = new CompoundTag();
        data.putInt("Version", DATA_VERSION);
        data.putString("Facing", facing().getSerializedName());
        data.putLong("LastOutputTick", lastOutputTick);
        data.putLong("LastServerTick", lastServerTick);
        tag.put(DATA_KEY, data);
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        disposed = false;
        quarantined = null;
        loadedEnvelope = tag.copy();
        lastOutputTick = Long.MIN_VALUE;
        lastServerTick = Long.MIN_VALUE;
        if (tag.contains(QUARANTINE_KEY)) {
            quarantined = tag.contains(QUARANTINE_KEY, Tag.TAG_COMPOUND) ? tag.getCompound(QUARANTINE_KEY).copy() : tag.copy();
            return;
        }
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (!validData(data)) {
            quarantined = tag.copy();
            return;
        }
        lastOutputTick = data.getLong("LastOutputTick");
        lastServerTick = data.getLong("LastServerTick");
    }

    private boolean validData(CompoundTag data) {
        if (!(data.contains("Version", Tag.TAG_INT) && data.getInt("Version") == DATA_VERSION
                && data.contains("Facing", Tag.TAG_STRING) && data.getString("Facing").equals(facing().getSerializedName())
                && data.contains("LastOutputTick", Tag.TAG_LONG)
                && validClock(data.getLong("LastOutputTick"))
                && data.contains("LastServerTick", Tag.TAG_LONG)
                && validClock(data.getLong("LastServerTick")))) {
            return false;
        }
        long outputTick = data.getLong("LastOutputTick");
        long serverTick = data.getLong("LastServerTick");
        return outputTick == Long.MIN_VALUE || serverTick >= outputTick;
    }

    private static boolean validClock(long tick) {
        return tick == Long.MIN_VALUE || tick >= 0;
    }
}
