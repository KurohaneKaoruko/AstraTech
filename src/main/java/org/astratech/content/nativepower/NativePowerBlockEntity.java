package org.astratech.content.nativepower;

import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.astratech.platform.forge.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.EnergyStorage;
import net.minecraftforge.energy.IEnergyStorage;
import org.astratech.content.control.NativeBufferRelayControl;
import org.astratech.content.nativepower.NativePowerNetwork.Status;

/** Server-owned mechanical buffers and ordinary NeoForge FE storage; no Create or process internals. */
public final class NativePowerBlockEntity extends BlockEntity implements MechanicalWorkSource {
    public static final int DATA_VERSION = 1;
    public static final int HAND_INTERVAL = 8;
    public static final int HAND_WORK = 4;
    public static final int WORK_PER_TICK = 4;
    public static final int MOTOR_FE_PER_WORK = 20;
    public static final int GENERATOR_FE_PER_WORK = 12;
    public static final int FE_TRANSFER_PER_TICK = 256;
    private static final String DATA_KEY = "NativePower";
    private static final String QUARANTINE_KEY = "NativePowerQuarantine";

    private final StoredEnergy energy;
    private final NativeBufferRelayControl relay = new NativeBufferRelayControl();
    private int lastComparatorSignal = -1;
    private final IEnergyStorage exposedEnergy = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int maximum, boolean simulate) {
            if (!canReceive()) {
                return 0;
            }
            int accepted = energy.receiveEnergy(Math.min(Math.max(0, maximum), remainingFeInput()), simulate);
            if (accepted > 0 && !simulate) {
                beginAccounting();
                receivedFE += accepted;
                setChanged();
            }
            return accepted;
        }

        @Override
        public int extractEnergy(int maximum, boolean simulate) {
            if (!canExtract()) {
                return 0;
            }
            int extracted = energy.extractEnergy(Math.min(Math.max(0, maximum), remainingFeOutput()), simulate);
            if (extracted > 0 && !simulate) {
                beginAccounting();
                sentFE += extracted;
                setChanged();
            }
            return extracted;
        }

        @Override
        public int getEnergyStored() {
            return storedEnergy();
        }

        @Override
        public int getMaxEnergyStored() {
            return kind().energyCapacity();
        }

        @Override
        public boolean canExtract() {
            return operational() && !transferring && remainingFeOutput() > 0
                    && relayAllowsOutput()
                    && (kind() == NativePowerKind.BUFFER || kind() == NativePowerKind.GENERATOR);
        }

        @Override
        public boolean canReceive() {
            return operational() && remainingFeInput() > 0
                    && (kind() == NativePowerKind.MOTOR || kind() == NativePowerKind.BUFFER);
        }
    };

    private int work;
    private long budgetTick = Long.MIN_VALUE;
    private int receivedFE;
    private int sentFE;
    private int receivedWork;
    private int sentWork;
    private int convertedWork;
    private long lastCrankTick = Long.MIN_VALUE;
    private long lastMotionTick = Long.MIN_VALUE;
    private long lastServerTick = Long.MIN_VALUE;
    private CompoundTag quarantined;
    private boolean disposed;
    private boolean transferring;
    private boolean receivingWork;

    public NativePowerBlockEntity(BlockPos pos, BlockState state) {
        super(NativePowerContent.MACHINE_ENTITY.get(), pos, state);
        energy = new StoredEnergy(kind().energyCapacity());
    }

    @Override
    public Level mechanicalLevel() { return level; }

    @Override
    public BlockPos mechanicalPosition() { return worldPosition; }

    @Override
    public void setBlockState(BlockState state) {
        Direction previous = facing();
        super.setBlockState(state);
        if (previous != facing()) invalidateCapabilities(worldPosition);
    }

    public NativePowerKind kind() {
        BlockState state = getBlockState();
        if (state.is(NativePowerContent.HAND_DRIVE.get())) {
            return NativePowerKind.HAND_DRIVE;
        }
        if (state.is(NativePowerContent.NATIVE_SHAFT.get()) || state.is(NativePowerContent.BRONZE_NATIVE_SHAFT.get())) {
            return NativePowerKind.SHAFT;
        }
        if (state.is(NativePowerContent.ELECTRIC_MOTOR.get())) {
            return NativePowerKind.MOTOR;
        }
        return state.is(NativePowerContent.MECHANICAL_GENERATOR.get())
                ? NativePowerKind.GENERATOR : NativePowerKind.BUFFER;
    }

    public Direction facing() {
        return getBlockState().getValue(NativePowerBlock.FACING);
    }

    public int storedEnergy() {
        return energy.getEnergyStored();
    }

    public boolean redstoneRelayEnabled() {
        return kind() == NativePowerKind.BUFFER && relay.enabled();
    }

    public boolean relayAllowsOutput() {
        return kind() != NativePowerKind.BUFFER || operational()
                && relay.allowsOutput(level.getGameTime()) && relayNeighborhoodLoaded();
    }

    private boolean relayNeighborhoodLoaded() {
        if (!redstoneRelayEnabled()) return true;
        // Vanilla signal lookup may inspect a conductor's adjacent blocks as well as our
        // six direct neighbors. Check that bounded two-block neighborhood without loading it.
        for (BlockPos pos : BlockPos.betweenClosed(worldPosition.offset(-2, -2, -2), worldPosition.offset(2, 2, 2))) {
            if (!level.hasChunkAt(pos)) return false;
        }
        return true;
    }

    public int comparatorSignal() {
        return kind() == NativePowerKind.BUFFER && !disposed && quarantined == null
                ? NativeBufferRelayControl.comparatorSignal(storedEnergy(), kind().energyCapacity()) : 0;
    }

    public boolean toggleRedstoneRelay(Player player) {
        if (!operational() || kind() != NativePowerKind.BUFFER || player.level() != level
                || !player.isAlive() || player.isSpectator() || !player.isShiftKeyDown()
                || player.distanceToSqr(worldPosition.getCenter()) > 64.0) return false;
        relay.setEnabled(!relay.enabled());
        setChanged();
        return true;
    }

    public int storedWork() {
        return work;
    }

    public boolean hasInvalidSavedData() {
        return quarantined != null;
    }

    public boolean operational() {
        return !disposed && quarantined == null && level != null && !level.isClientSide && !isRemoved()
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }

    /** Front is an output port. Unsided queries expose the same budgets, never a second storage. */
    public IEnergyStorage energyStorage(Direction side) {
        if (kind() == NativePowerKind.HAND_DRIVE || kind() == NativePowerKind.SHAFT) {
            return null;
        }
        if (side == null) {
            return exposedEnergy;
        }
        if (kind() == NativePowerKind.MOTOR) {
            return side == facing() ? null : exposedEnergy;
        }
        if (kind() == NativePowerKind.GENERATOR) {
            return side == facing() ? exposedEnergy : null;
        }
        // Separate directional wrappers prevent receiving into the buffer's output or pulling from its input.
        return side == facing() ? outputPort : inputPort;
    }

    private final IEnergyStorage inputPort = new Port(false);
    private final IEnergyStorage outputPort = new Port(true);

    /** Actual player action; the block owns its cooldown and finite reserve across all players and saves. */
    public boolean crank(Player player) {
        if (!operational() || kind() != NativePowerKind.HAND_DRIVE || player.level() != level
                || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(worldPosition.getCenter()) > 64.0) {
            return false;
        }
        long now = level.getGameTime();
        if ((lastCrankTick != Long.MIN_VALUE && now - lastCrankTick < HAND_INTERVAL)
                || work >= kind().workCapacity()) {
            return false;
        }
        work += Math.min(HAND_WORK, kind().workCapacity() - work);
        lastCrankTick = now;
        markMotion();
        setChanged();
        level.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.35F, 0.7F);
        return true;
    }

    /** Mechanical input is not FE. Simulation neither reserves downstream space nor changes accounting. */
    public int receiveWork(int maximum, Direction inputSide, boolean simulate) {
        return receiveWork(maximum, inputSide, simulate, () -> true, false);
    }

    /** The network checks the live source/path after FE previews and settles payment before receiver notifications. */
    int receiveOfferedWork(int maximum, Direction inputSide, boolean simulate, BooleanSupplier stillLive) {
        return receiveWork(maximum, inputSide, simulate, stillLive, true);
    }

    private int receiveWork(int maximum, Direction inputSide, boolean simulate,
                            BooleanSupplier stillLive, boolean deferNotifications) {
        if (receivingWork) return 0;
        receivingWork = true;
        try {
            return receiveAvailableWork(maximum, inputSide, simulate, stillLive, deferNotifications);
        } finally {
            receivingWork = false;
        }
    }

    private int receiveAvailableWork(int maximum, Direction inputSide, boolean simulate,
                                     BooleanSupplier stillLive, boolean deferNotifications) {
        if (!operational() || kind() != NativePowerKind.GENERATOR || inputSide != facing().getOpposite()) {
            return 0;
        }
        int request = Math.min(Math.max(0, maximum), Math.min(kind().workCapacity() - work,
                remainingWorkInput()));
        if (request == 0) {
            return 0;
        }
        Output output = findOutput();
        if (output.storage() == null) {
            return 0;
        }
        int feSpace = net.minecraft.util.Mth.clamp(output.storage().receiveEnergy(remainingFeOutput(), true), 0, remainingFeOutput());
        // A capability preview can remove/reload the source, receiver or a shaft. It cannot authorize payment
        // from the detached instances that were examined before that callback.
        if (!operational() || kind() != NativePowerKind.GENERATOR || inputSide != facing().getOpposite()
                || !stillLive.getAsBoolean()) return 0;
        request = Math.min(request, Math.min(kind().workCapacity() - work, remainingWorkInput()));
        int demand = Math.max(0, (feSpace - storedEnergy()) / GENERATOR_FE_PER_WORK - work);
        int accepted = Math.min(request, demand);
        if (accepted > 0 && !simulate) {
            beginAccounting();
            work += accepted;
            receivedWork += accepted;
            if (!deferNotifications) finishWorkReceive();
        }
        return accepted;
    }

    void finishWorkReceive() {
        if (!operational()) return;
        markMotion();
        setChanged();
    }

    @Override
    public int availableWork() {
        if (!operational() || !kind().isMechanicalSource()) return 0;
        return kind() == NativePowerKind.MOTOR ? storedEnergy() / MOTOR_FE_PER_WORK : storedWork();
    }

    @Override
    public int remainingWorkOutput() {
        return Math.max(0, WORK_PER_TICK - current(sentWork));
    }

    private int remainingWorkInput() {
        return Math.max(0, WORK_PER_TICK - current(receivedWork));
    }

    private int remainingFeInput() {
        return Math.max(0, FE_TRANSFER_PER_TICK - current(receivedFE));
    }

    private int remainingFeOutput() {
        int limit = kind() == NativePowerKind.GENERATOR ? WORK_PER_TICK * GENERATOR_FE_PER_WORK : FE_TRANSFER_PER_TICK;
        return Math.max(0, limit - current(sentFE));
    }

    private int current(int value) {
        return level != null && level.getGameTime() == budgetTick ? value : 0;
    }

    private void beginAccounting() {
        long now = level.getGameTime();
        if (budgetTick != now) {
            budgetTick = now;
            receivedFE = 0;
            sentFE = 0;
            receivedWork = 0;
            sentWork = 0;
            convertedWork = 0;
        }
    }

    /** Called only after the target accepts work; the receive-only motor reserve cannot be drained externally. */
    @Override
    public void commitWorkOutput(int accepted) {
        if (!operational() || accepted <= 0 || accepted > remainingWorkOutput()
                || (!kind().isMechanicalSource() && kind() != NativePowerKind.SHAFT)
                || (kind().isMechanicalSource() && accepted > availableWork())) {
            return;
        }
        beginAccounting();
        if (kind() == NativePowerKind.MOTOR) {
            energy.extractEnergy(Math.multiplyExact(accepted, MOTOR_FE_PER_WORK), false);
        } else if (kind() == NativePowerKind.HAND_DRIVE) {
            work -= accepted;
        }
        sentWork += accepted;
        markMotion();
        setChanged();
    }

    private void markMotion() {
        long now = level.getGameTime();
        if (lastMotionTick != now) {
            BlockState state = getBlockState();
            level.setBlock(worldPosition, state.setValue(NativePowerBlock.ROTATION,
                    (state.getValue(NativePowerBlock.ROTATION) + 1) % 4), Block.UPDATE_CLIENTS);
        }
        lastMotionTick = now;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, NativePowerBlockEntity machine) {
        if (!machine.operational() || machine.lastServerTick == level.getGameTime()) {
            return;
        }
        if (machine.kind() == NativePowerKind.SHAFT) {
            return;
        }
        machine.lastServerTick = level.getGameTime();
        if (machine.redstoneRelayEnabled()) {
            boolean loaded = machine.relayNeighborhoodLoaded();
            machine.relay.sample(level.getGameTime(), loaded ? level.getBestNeighborSignal(pos) : 0, loaded);
        }
        switch (machine.kind()) {
            case HAND_DRIVE, MOTOR -> NativePowerNetwork.offer(machine, WORK_PER_TICK, false);
            case GENERATOR -> machine.generate();
            case BUFFER -> machine.pushStoredEnergy();
            default -> { }
        }
        machine.setChanged();
        machine.updateComparator();
    }

    private void updateComparator() {
        if (level != null && !level.isClientSide && kind() == NativePowerKind.BUFFER) {
            int signal = comparatorSignal();
            if (signal != lastComparatorSignal) {
                lastComparatorSignal = signal;
                level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
            }
        }
    }

    private record Output(IEnergyStorage storage, Status status) {
    }

    private Output findOutput() {
        BlockPos outputPos = worldPosition.relative(facing());
        if (!level.hasChunkAt(outputPos)) {
            return new Output(null, Status.UNLOADED);
        }
        net.minecraft.world.level.block.entity.BlockEntity targetEntity = level.getBlockEntity(outputPos);
        IEnergyStorage target = targetEntity == null ? null
                : targetEntity.getCapability(ForgeCapabilities.ENERGY, facing().getOpposite()).orElse(null);
        return new Output(target, target == null ? Status.NO_TARGET : Status.READY);
    }

    Status outputStatus() {
        if (!operational()) {
            return Status.INVALID_DATA;
        }
        Output output = findOutput();
        if (output.storage() == null) {
            return output.status();
        }
        if (remainingWorkInput() == 0 || remainingFeOutput() < GENERATOR_FE_PER_WORK) {
            return Status.THROUGHPUT;
        }
        return output.storage().receiveEnergy(GENERATOR_FE_PER_WORK, true) < GENERATOR_FE_PER_WORK
                ? Status.OUTPUT_FULL : Status.WAITING_WORK;
    }

    private void generate() {
        // A partial receive from a third-party sink is retained as already-converted FE, never refunded as work.
        pushStoredEnergy();
        if (storedEnergy() > 0 || work == 0) {
            return;
        }
        Output output = findOutput();
        if (output.storage() == null) {
            return;
        }
        transferring = true;
        try {
            while (work > 0 && current(convertedWork) < WORK_PER_TICK
                    && remainingFeOutput() >= GENERATOR_FE_PER_WORK) {
                if (output.storage().receiveEnergy(GENERATOR_FE_PER_WORK, true) < GENERATOR_FE_PER_WORK) {
                    break;
                }
                int accepted = net.minecraft.util.Mth.clamp(output.storage().receiveEnergy(GENERATOR_FE_PER_WORK, false),
                        0, GENERATOR_FE_PER_WORK);
                if (accepted == 0) {
                    break;
                }
                beginAccounting();
                work--;
                convertedWork++;
                sentFE += accepted;
                energy.restore(GENERATOR_FE_PER_WORK - accepted);
                markMotion();
                setChanged();
                if (storedEnergy() > 0) {
                    break;
                }
            }
        } finally {
            transferring = false;
        }
    }

    private void pushStoredEnergy() {
        if (!relayAllowsOutput() || storedEnergy() == 0 || remainingFeOutput() == 0) {
            return;
        }
        Output output = findOutput();
        if (output.storage() == null) {
            return;
        }
        int offered = Math.min(storedEnergy(), remainingFeOutput());
        int planned = net.minecraft.util.Mth.clamp(output.storage().receiveEnergy(offered, true), 0, offered);
        if (planned == 0) {
            return;
        }
        transferring = true;
        try {
            int accepted = net.minecraft.util.Mth.clamp(output.storage().receiveEnergy(planned, false), 0, planned);
            if (accepted > 0) {
                energy.extractEnergy(accepted, false);
                beginAccounting();
                sentFE += accepted;
                setChanged();
            }
        } finally {
            transferring = false;
        }
    }

    public Status status() {
        if (!operational()) {
            return Status.INVALID_DATA;
        }
        return switch (kind()) {
            case HAND_DRIVE -> work == 0 ? Status.NEEDS_HAND : NativePowerNetwork.offer(this, 1, true).status();
            case MOTOR -> storedEnergy() < MOTOR_FE_PER_WORK ? Status.NO_FE : NativePowerNetwork.offer(this, 1, true).status();
            case SHAFT -> current(sentWork) > 0 ? Status.READY : Status.STOPPED;
            case GENERATOR -> work > 0 && outputStatus() == Status.WAITING_WORK ? Status.READY : outputStatus();
            case BUFFER -> bufferStatus();
        };
    }

    private Status bufferStatus() {
        Output output = findOutput();
        if (output.storage() == null) {
            return output.status();
        }
        return output.storage().receiveEnergy(1, true) == 0 ? Status.OUTPUT_FULL
                : storedEnergy() == 0 ? Status.NO_FE : Status.READY;
    }

    public void showStatus(Player player) {
        boolean moving = level != null && lastMotionTick != Long.MIN_VALUE
                && level.getGameTime() - lastMotionTick <= 2;
        player.displayClientMessage(Component.translatable("gui.astratech.native_power.status",
                Component.translatable(getBlockState().getBlock().getDescriptionId()),
                storedEnergy(), kind().energyCapacity(), work, kind().workCapacity(),
                Component.translatable("direction.astratech.native_power." + facing().getSerializedName()),
                Component.translatable("gui.astratech.native_power.motion." + (moving ? "moving" : "stopped")),
                getBlockState().getValue(NativePowerBlock.ROTATION),
                Component.translatable("gui.astratech.native_power.state." + status().name().toLowerCase(java.util.Locale.ROOT)))
                .append(kind() == NativePowerKind.BUFFER ? Component.translatable("gui.astratech.native_power.relay",
                        Component.translatable("gui.astratech.native_power.relay." + (relay.enabled() ? "enabled" : "disabled")),
                        Component.translatable("gui.astratech.native_power.relay." + (relayAllowsOutput() ? "allowed" : "blocked")))
                        : Component.empty()), true);
    }

    /** Loot is an ordinary empty block item. Neither energy nor quarantined data is copied into the body. */
    public void discardStoredPower() {
        disposed = true;
        relay.resetLiveState();
        energy.restore(0);
        work = 0;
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
        data.putString("Kind", kind().id());
        data.putString("Facing", facing().getSerializedName());
        data.putInt("StoredFE", storedEnergy());
        data.putInt("Work", work);
        data.putLong("BudgetTick", budgetTick);
        data.putInt("ReceivedFE", receivedFE);
        data.putInt("SentFE", sentFE);
        data.putInt("ReceivedWork", receivedWork);
        data.putInt("SentWork", sentWork);
        data.putInt("ConvertedWork", convertedWork);
        data.putLong("LastCrankTick", lastCrankTick);
        data.putLong("LastMotionTick", lastMotionTick);
        data.putLong("LastServerTick", lastServerTick);
        tag.put(DATA_KEY, data);
        if (kind() == NativePowerKind.BUFFER) tag.put("BufferRelay", relay.save());
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        disposed = false;
        energy.restore(0);
        work = 0;
        quarantined = null;
        relay.setEnabled(false);
        if (tag.contains(QUARANTINE_KEY)) {
            quarantined = tag.contains(QUARANTINE_KEY, Tag.TAG_COMPOUND)
                    ? tag.getCompound(QUARANTINE_KEY).copy() : tag.copy();
            return;
        }
        CompoundTag data = tag.getCompound(DATA_KEY);
        if (!validData(data)) {
            quarantined = tag.copy();
            return;
        }
        if (kind() == NativePowerKind.BUFFER && (tag.contains("BufferRelay")
                && (!tag.contains("BufferRelay", Tag.TAG_COMPOUND) || !relay.load(tag.getCompound("BufferRelay"))))) {
            quarantined = tag.copy();
            return;
        }
        energy.restore(data.getInt("StoredFE"));
        work = data.getInt("Work");
        budgetTick = data.getLong("BudgetTick");
        receivedFE = data.getInt("ReceivedFE");
        sentFE = data.getInt("SentFE");
        receivedWork = data.getInt("ReceivedWork");
        sentWork = data.getInt("SentWork");
        convertedWork = data.getInt("ConvertedWork");
        lastCrankTick = data.getLong("LastCrankTick");
        lastMotionTick = data.getLong("LastMotionTick");
        lastServerTick = data.getLong("LastServerTick");
    }

    @Override
    public void onLoad() {
        super.onLoad();
        relay.resetLiveState();
        lastComparatorSignal = -1;
    }

    @Override
    public void setRemoved() {
        relay.resetLiveState();
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        relay.resetLiveState();
        super.onChunkUnloaded();
    }

    private boolean validData(CompoundTag data) {
        return data.contains("Version", Tag.TAG_INT) && data.getInt("Version") == DATA_VERSION
                && data.contains("Kind", Tag.TAG_STRING) && data.getString("Kind").equals(kind().id())
                && data.contains("Facing", Tag.TAG_STRING) && data.getString("Facing").equals(facing().getSerializedName())
                && boundedInt(data, "StoredFE", kind().energyCapacity()) && boundedInt(data, "Work", kind().workCapacity())
                && boundedInt(data, "ReceivedFE", FE_TRANSFER_PER_TICK)
                && boundedInt(data, "SentFE", kind() == NativePowerKind.GENERATOR
                        ? WORK_PER_TICK * GENERATOR_FE_PER_WORK : FE_TRANSFER_PER_TICK)
                && boundedInt(data, "ReceivedWork", WORK_PER_TICK) && boundedInt(data, "SentWork", WORK_PER_TICK)
                && boundedInt(data, "ConvertedWork", WORK_PER_TICK)
                && data.contains("BudgetTick", Tag.TAG_LONG) && data.contains("LastCrankTick", Tag.TAG_LONG)
                && data.contains("LastMotionTick", Tag.TAG_LONG) && data.contains("LastServerTick", Tag.TAG_LONG);
    }

    private static boolean boundedInt(CompoundTag data, String key, int maximum) {
        return data.contains(key, Tag.TAG_INT) && data.getInt(key) >= 0 && data.getInt(key) <= maximum;
    }

    private static final class StoredEnergy extends EnergyStorage {
        StoredEnergy(int capacity) {
            super(capacity);
        }

        void restore(int amount) {
            energy = amount;
        }
    }

    private final class Port implements IEnergyStorage {
        private final boolean output;

        private Port(boolean output) {
            this.output = output;
        }

        @Override
        public int receiveEnergy(int maximum, boolean simulate) {
            return output ? 0 : exposedEnergy.receiveEnergy(maximum, simulate);
        }

        @Override
        public int extractEnergy(int maximum, boolean simulate) {
            return output ? exposedEnergy.extractEnergy(maximum, simulate) : 0;
        }

        @Override
        public int getEnergyStored() {
            return exposedEnergy.getEnergyStored();
        }

        @Override
        public int getMaxEnergyStored() {
            return exposedEnergy.getMaxEnergyStored();
        }

        @Override
        public boolean canExtract() {
            return output && exposedEnergy.canExtract();
        }

        @Override
        public boolean canReceive() {
            return !output && exposedEnergy.canReceive();
        }
    }
}
