package org.astratech.content.nativepower;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.EnergyStorage;
import net.minecraftforge.energy.IEnergyStorage;
import org.astratech.content.control.NativeBufferRelayControl;
import org.astratech.content.nativepower.NativePowerNetwork.Status;

/** Server-owned mechanical buffers and ordinary Forge FE storage; no Create or process internals. */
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
    // A short-lived indication of actual deliveries, independent of stored or offered power.
    private static final int METER_HOLD_TICKS = 10;
    private long meteredTick = Long.MIN_VALUE;
    private int meteredFE;
    private long portVersion;
    private Port unsidedPort = new Port(true, true);
    private Port inputPort = new Port(true, false);
    private Port outputPort = new Port(false, true);

    private void renewPorts() {
        portVersion++;
        unsidedPort = new Port(true, true);
        inputPort = new Port(true, false);
        outputPort = new Port(false, true);
    }

    private final class Port implements IEnergyStorage {
        private final long version = portVersion;
        private final boolean input;
        private final boolean output;

        private Port(boolean input, boolean output) {
            this.input = input;
            this.output = output;
        }

        private boolean live() {
            return version == portVersion && operational();
        }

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
                recordDelivery();
                setChanged();
            }
            return extracted;
        }

        @Override
        public int getEnergyStored() {
            return live() ? storedEnergy() : 0;
        }

        @Override
        public int getMaxEnergyStored() {
            return live() ? kind().energyCapacity() : 0;
        }

        @Override
        public boolean canExtract() {
            return output && live() && !busy() && remainingFeOutput() > 0
                    && relayAllowsOutput()
                    && (kind() == NativePowerKind.BUFFER || kind() == NativePowerKind.GENERATOR);
        }

        @Override
        public boolean canReceive() {
            return input && live() && !busy() && remainingFeInput() > 0
                    && (kind() == NativePowerKind.MOTOR || kind() == NativePowerKind.BUFFER);
        }
    }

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
    private boolean unloaded;
    private Delivery pending;

    private boolean busy() {
        return transferring || receivingWork || pending != null && pending.active;
    }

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
        if (previous != facing()) {
            renewPorts();
            invalidateCapabilities(worldPosition);
        }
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

    private void recordDelivery() {
        if (kind() != NativePowerKind.GENERATOR) return;
        meteredTick = budgetTick;
        meteredFE = sentFE;
    }

    /** Last active tick, held for half a second so even a hand crank can pulse a comparator. */
    public int recentOutputFE() {
        if (meteredTick == Long.MIN_VALUE || !operational()) return 0;
        long age = level.getGameTime() - meteredTick;
        return age >= 0 && age < METER_HOLD_TICKS ? meteredFE : 0;
    }

    public int comparatorSignal() {
        if (kind() == NativePowerKind.GENERATOR) {
            int peak = WORK_PER_TICK * GENERATOR_FE_PER_WORK;
            return (recentOutputFE() * 15 + peak - 1) / peak;
        }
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
        return !disposed && !unloaded && quarantined == null && level != null && !level.isClientSide && !isRemoved()
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this;
    }

    /** Front is an output port. Unsided queries expose the same budgets, never a second storage. */
    public IEnergyStorage energyStorage(Direction side) {
        if (kind() == NativePowerKind.HAND_DRIVE || kind() == NativePowerKind.SHAFT) {
            return null;
        }
        if (side == null) {
            return unsidedPort;
        }
        if (kind() == NativePowerKind.MOTOR) {
            return side == facing() ? null : inputPort;
        }
        if (kind() == NativePowerKind.GENERATOR) {
            return side == facing() ? outputPort : null;
        }
        // Separate directional wrappers prevent receiving into the buffer's output or pulling from its input.
        return side == facing() ? outputPort : inputPort;
    }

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
        return receiveWork(maximum, inputSide, simulate, () -> true, false, false);
    }

    /** The network checks the live source/path after FE previews and settles payment before receiver notifications. */
    int receiveOfferedWork(int maximum, Direction inputSide, boolean simulate, BooleanSupplier stillLive, boolean staged) {
        return receiveWork(maximum, inputSide, simulate, stillLive, true, staged);
    }

    private int receiveWork(int maximum, Direction inputSide, boolean simulate,
                            BooleanSupplier stillLive, boolean deferNotifications, boolean staged) {
        if (busy()) return 0;
        receivingWork = true;
        try {
            return receiveAvailableWork(maximum, inputSide, simulate, stillLive, deferNotifications, staged);
        } finally {
            receivingWork = false;
        }
    }

    private int receiveAvailableWork(int maximum, Direction inputSide, boolean simulate,
                                     BooleanSupplier stillLive, boolean deferNotifications, boolean staged) {
        if (!operational() || kind() != NativePowerKind.GENERATOR || inputSide != facing().getOpposite()) {
            return 0;
        }
        int request = Math.min(Math.max(0, maximum), Math.min(kind().workCapacity() - work,
                remainingWorkInput()));
        if (request == 0) {
            return 0;
        }
        Output output = findOutput();
        if (!output.live(this)) {
            return 0;
        }
        // When the generator tick ran first its conversion slots just closed. A staged drive may
        // queue one already-paid tick, bounded by real sink space and existing work + residual FE.
        int budget = staged && lastServerTick == level.getGameTime()
                ? WORK_PER_TICK * GENERATOR_FE_PER_WORK : remainingFeOutput();
        int feSpace = net.minecraft.util.Mth.clamp(output.storage().receiveEnergy(budget, true), 0, budget);
        // A capability preview can remove/reload the source, receiver or a shaft. It cannot authorize payment
        // from the detached instances that were examined before that callback.
        if (!output.live(this) || kind() != NativePowerKind.GENERATOR || inputSide != facing().getOpposite()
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
        if (!machine.operational() || machine.busy() || machine.lastServerTick == level.getGameTime()) {
            return;
        }
        if (machine.kind() == NativePowerKind.SHAFT) {
            return;
        }
        long version = machine.portVersion;
        machine.lastServerTick = level.getGameTime();
        if (machine.redstoneRelayEnabled()) {
            boolean loaded = machine.relayNeighborhoodLoaded();
            machine.relay.sample(level.getGameTime(), loaded ? level.getBestNeighborSignal(pos) : 0, loaded);
        }
        switch (machine.kind()) {
            case HAND_DRIVE, MOTOR -> NativePowerNetwork.offer(machine, WORK_PER_TICK, false);
            case GENERATOR, BUFFER -> machine.deliverEnergy();
            default -> { }
        }
        if (machine.portVersion != version || !machine.operational()) return;
        machine.setChanged();
        machine.updateComparator();
    }

    private void updateComparator() {
        if (level != null && !level.isClientSide
                && (kind() == NativePowerKind.BUFFER || kind() == NativePowerKind.GENERATOR)) {
            int signal = comparatorSignal();
            if (signal != lastComparatorSignal) {
                lastComparatorSignal = signal;
                level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
            }
        }
    }

    private record Output(IEnergyStorage storage, Status status, long version, long tick,
                          net.minecraft.world.level.block.entity.BlockEntity target,
                          LazyOptional<IEnergyStorage> capability) {
        boolean live(NativePowerBlockEntity source) {
            return storage != null && source.portVersion == version && source.operational()
                    && source.level.getGameTime() == tick && capability.isPresent() && !target.isRemoved()
                    && source.level.hasChunkAt(target.getBlockPos())
                    && source.level.getBlockEntity(target.getBlockPos()) == target;
        }
    }

    private Output findOutput() {
        long version = portVersion;
        long tick = level.getGameTime();
        BlockPos outputPos = worldPosition.relative(facing());
        if (!level.hasChunkAt(outputPos)) {
            return new Output(null, Status.UNLOADED, version, tick, null, LazyOptional.empty());
        }
        net.minecraft.world.level.block.entity.BlockEntity targetEntity = level.getBlockEntity(outputPos);
        LazyOptional<IEnergyStorage> capability = targetEntity == null ? LazyOptional.empty()
                : targetEntity.getCapability(ForgeCapabilities.ENERGY, facing().getOpposite());
        IEnergyStorage target = capability.orElse(null);
        return new Output(target, target == null ? Status.NO_TARGET : Status.READY, version, tick, targetEntity, capability);
    }

    Status outputStatus() {
        if (!operational()) return Status.INVALID_DATA;
        if (busy()) return Status.THROUGHPUT;
        // Inspection calls third-party capabilities too. A receiver cannot pull FE or recurse while queried.
        transferring = true;
        try {
            Output output = findOutput();
            if (output.storage() == null) return output.status();
            if (!output.live(this)) return Status.NO_TARGET;
            boolean generator = kind() == NativePowerKind.GENERATOR;
            int minimum = generator && storedEnergy() == 0 ? GENERATOR_FE_PER_WORK : 1;
            if (remainingFeOutput() < minimum || generator && remainingWorkInput() == 0 && work == 0) {
                return Status.THROUGHPUT;
            }
            int space = output.storage().receiveEnergy(minimum, true);
            if (!output.live(this)) return Status.NO_TARGET;
            if (space < minimum) return Status.OUTPUT_FULL;
            if (storedEnergy() > 0 || work > 0) return Status.READY;
            return generator ? Status.WAITING_WORK : Status.NO_FE;
        } finally {
            transferring = false;
        }
    }

    // Keep the same loaded endpoint, Forge lease, source version and tick from preview through debit.
    private void deliverEnergy() {
        if (!relayAllowsOutput() || remainingFeOutput() == 0 || (storedEnergy() == 0 && work == 0)) return;
        transferring = true;
        try {
            Output output = findOutput();
            if (!output.live(this)) return;
            if (storedEnergy() > 0) {
                int offered = Math.min(storedEnergy(), remainingFeOutput());
                int planned = net.minecraft.util.Mth.clamp(output.storage().receiveEnergy(offered, true), 0, offered);
                if (planned == 0 || !output.live(this) || !relayAllowsOutput()
                        || storedEnergy() < planned || remainingFeOutput() < planned) return;
                send(output, planned, false);
            }
            // A partial generator delivery leaves FE, which must leave before converting any further work.
            while (output.live(this) && kind() == NativePowerKind.GENERATOR && storedEnergy() == 0 && work > 0
                    && current(convertedWork) < WORK_PER_TICK && remainingFeOutput() >= GENERATOR_FE_PER_WORK) {
                if (output.storage().receiveEnergy(GENERATOR_FE_PER_WORK, true) < GENERATOR_FE_PER_WORK
                        || !output.live(this) || work == 0 || storedEnergy() != 0
                        || remainingFeOutput() < GENERATOR_FE_PER_WORK) return;
                if (send(output, GENERATOR_FE_PER_WORK, true) < GENERATOR_FE_PER_WORK) return;
            }
        } finally {
            transferring = false;
        }
    }

    // Debit before the external commit so a synchronous save can never replay the offered balance.
    private int send(Output output, int amount, boolean convert) {
        beginAccounting();
        if (convert) {
            work--;
            convertedWork++;
        } else {
            amount = energy.extractEnergy(amount, false);
            if (amount == 0) return 0;
        }
        sentFE += amount;
        Level sourceLevel = level;
        Delivery delivery = new Delivery();
        pending = delivery;
        try {
            int accepted = net.minecraft.util.Mth.clamp(output.storage().receiveEnergy(amount, false), 0, amount);
            // Only the original body, or a synchronous reload of this exact debit, owns the refund.
            if (sourceLevel.hasChunkAt(worldPosition)
                    && sourceLevel.getBlockEntity(worldPosition) instanceof NativePowerBlockEntity owner
                    && owner.pending == delivery && owner.operational()) {
                owner.pending = null;
                owner.sentFE -= amount - accepted;
                if (accepted > 0) owner.recordDelivery();
                if (convert && accepted == 0) {
                    owner.work++;
                    owner.convertedWork--;
                } else {
                    owner.energy.restore(owner.storedEnergy() + amount - accepted);
                    if (convert) owner.markMotion();
                }
                owner.setChanged();
            }
            return accepted;
        } finally {
            delivery.finish();
            if (pending == delivery) pending = null;
        }
    }

    // Allocate a token only on save inside receiveEnergy(false). No token can be redeemed after it returns.
    private static final class Delivery {
        private static final Map<UUID, Delivery> SAVED = new ConcurrentHashMap<>();
        private UUID token;
        private CompoundTag debited;
        private boolean active = true;

        void save(CompoundTag data) {
            if (token == null) {
                token = UUID.randomUUID();
                debited = data.copy();
                SAVED.put(token, this);
            }
            data.putUUID("Delivery", token);
        }

        static Delivery restore(CompoundTag data) {
            if (!data.hasUUID("Delivery")) return null;
            Delivery delivery = SAVED.get(data.getUUID("Delivery"));
            if (delivery == null) return null;
            CompoundTag snapshot = data.copy();
            snapshot.remove("Delivery");
            return delivery.debited.equals(snapshot) ? delivery : null;
        }

        void finish() {
            active = false;
            if (token != null) SAVED.remove(token);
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
            case GENERATOR, BUFFER -> outputStatus();
        };
    }

    public void showStatus(Player player) {
        if (kind() == NativePowerKind.GENERATOR) {
            player.displayClientMessage(Component.translatable("gui.astratech.native_power.generator",
                    Component.translatable("direction.astratech.native_power." + facing().getSerializedName()),
                    recentOutputFE(), storedEnergy(), work,
                    Component.translatable("gui.astratech.native_power.state." + status().name().toLowerCase(java.util.Locale.ROOT))), true);
            return;
        }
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
        if (pending != null && pending.active) pending.save(data);
        tag.put(DATA_KEY, data);
        if (kind() == NativePowerKind.BUFFER) tag.put("BufferRelay", relay.save());
    }

    protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        renewPorts();
        pending = null;
        meteredTick = Long.MIN_VALUE;
        lastComparatorSignal = -1;
        try {
            readPower(tag);
        } finally {
            if (level != null && !isRemoved()) invalidateCapabilities(worldPosition);
        }
    }

    private void readPower(CompoundTag tag) {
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
        pending = Delivery.restore(data);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        unloaded = false;
        relay.resetLiveState();
        lastComparatorSignal = -1;
    }

    @Override
    public void setRemoved() {
        renewPorts();
        relay.resetLiveState();
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        unloaded = true;
        meteredTick = Long.MIN_VALUE;
        renewPorts();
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
}
