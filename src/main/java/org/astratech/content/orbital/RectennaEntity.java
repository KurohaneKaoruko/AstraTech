package org.astratech.content.orbital;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import org.astratech.platform.forge.block.entity.BlockEntity;
import org.astratech.registry.MaterialBlocks;

/** A receiver owns its local buffer. All pushes and pulls draw from a single metered output allowance. */
public final class RectennaEntity extends BlockEntity {
    public static final int CAPACITY = 30_000;
    public static final int MAX_OUTPUT = 256;
    public static final String DATA_KEY = "Rectenna";
    private static final String MESSAGE = "message.astratech.rectenna.";
    private static final int PORTS = 5;
    private long tick = Long.MIN_VALUE;
    private int stored, opening, received, sent, cursor;
    private boolean served;
    private long generation;
    private Port port = new Port();
    private boolean removed, unloaded, busy, transferFault;
    private Tag quarantine;

    public RectennaEntity(BlockPos pos, BlockState state) {
        super(OrbitalContent.RECTENNA_ENTITY.get(), pos, state);
    }

    public int storedEnergy() { return stored; }
    public int receivedThisTick() { return current() ? received : 0; }
    public int sentThisTick() { return current() ? sent : 0; }
    public boolean quarantined() { return quarantine != null; }
    public int comparatorSignal() { return stored <= 0 ? 0 : 1 + 14 * stored / CAPACITY; }
    public IEnergyStorage energyStorage(Direction side) {
        return side == Direction.UP || removed || unloaded || isRemoved() ? null : port;
    }

    private boolean current() { return level != null && level.getGameTime() == tick; }
    private boolean installed() {
        return !removed && !unloaded && !isRemoved() && level instanceof ServerLevel world
                && world.getServer().isSameThread() && world.hasChunkAt(worldPosition)
                && world.getBlockState(worldPosition).is(OrbitalContent.RECTENNA.get())
                && world.getBlockEntity(worldPosition) == this;
    }

    private boolean operational() {
        return installed() && !quarantined() && tick <= level.getGameTime() && OrbitalLedger.supported((ServerLevel) level);
    }

    private boolean supportedBase() {
        var below = worldPosition.below();
        return !level.isOutsideBuildHeight(below) && level.hasChunkAt(below)
                && level.getBlockState(below).is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
    }

    private void startTick() {
        if (current()) return;
        tick = level.getGameTime();
        opening = stored;
        sent = received = 0;
        served = transferFault = false;
    }

    private int available() { return Math.min(stored, MAX_OUTPUT - sentThisTick()); }
    private void debit(int amount) {
        startTick();
        stored -= amount;
        sent += amount;
    }

    private final class Port implements IEnergyStorage {
        private final long lease = generation;
        private boolean live() { return lease == generation && operational(); }
        @Override public int receiveEnergy(int maximum, boolean simulate) { return 0; }
        @Override public boolean canReceive() { return false; }
        @Override public boolean canExtract() { return !busy && live() && sentThisTick() < MAX_OUTPUT; }
        @Override public int getEnergyStored() { return live() ? stored : 0; }
        @Override public int getMaxEnergyStored() { return live() ? CAPACITY : 0; }
        @Override public int extractEnergy(int maximum, boolean simulate) {
            if (maximum <= 0 || !canExtract()) return 0;
            int moved = Math.min(maximum, available());
            if (moved > 0 && !simulate) {
                debit(moved);
                setChanged();
            }
            return moved;
        }
    }

    /** Never mint catch-up FE for an unloaded chunk. An idle receiver releases its next-tick demand. */
    public static void serverTick(Level level, BlockPos pos, BlockState state, RectennaEntity station) {
        if (!(level instanceof ServerLevel world) || level != station.level || !station.worldPosition.equals(pos)
                || !state.is(OrbitalContent.RECTENNA.get()) || station.busy || !station.installed()) return;
        if (!station.operational()) {
            station.light(false);
            return;
        }
        if (station.current() && station.served) return;
        station.busy = true;
        try {
            station.startTick();
            station.served = true;
            long lease = station.generation;
            OrbitalLedger ledger = OrbitalLedger.get(world);
            if (station.stored < CAPACITY && station.supportedBase()) {
                // A non-simulated request is also next tick's bid, including when the current grant is zero.
                station.received = ledger.receive(world, pos, CAPACITY - station.stored, false);
                station.stored += station.received;
            } else ledger.disconnect(pos);
            if (station.available() > 0) station.push(world, lease);
            if (station.generation != lease || !station.installed()) return;
            station.light(station.received > 0);
            station.setChanged();
        } finally {
            station.busy = false;
        }
    }

    private void light(boolean active) {
        var state = getBlockState();
        if (state.is(OrbitalContent.RECTENNA.get()) && state.getValue(RectennaBlock.ACTIVE) != active) {
            level.setBlock(worldPosition, state.setValue(RectennaBlock.ACTIVE, active), Block.UPDATE_CLIENTS);
        }
    }

    private static Direction outlet(Direction front, int index) {
        return switch (index) {
            case 0 -> front;
            case 1 -> front.getClockWise();
            case 2 -> front.getOpposite();
            case 3 -> front.getCounterClockWise();
            default -> Direction.DOWN;
        };
    }

    /** Rotate the first opportunity among loaded neighbours. */
    private void push(ServerLevel world, long lease) {
        var front = getBlockState().getValue(RectennaBlock.FACING);
        int first = cursor;
        for (int offset = 0; offset < PORTS && available() > 0; offset++) {
            if (generation != lease || !current() || !operational()) return;
            int index = (first + offset) % PORTS;
            Direction direction = outlet(front, index);
            BlockPos next = worldPosition.relative(direction);
            if (world.isOutsideBuildHeight(next) || !world.hasChunkAt(next)) continue;
            var target = world.getBlockEntity(next);
            if (target == null || target.isRemoved()) continue;
            try {
                var channel = target.getCapability(ForgeCapabilities.ENERGY, direction.getOpposite());
                var sink = channel.orElse(null);
                if (sink == null || sink == port || !sink.canReceive()) continue;
                if (generation != lease || !current() || !operational()) return;
                int offered = available();
                int quote = sink.receiveEnergy(offered, true);
                if (quote < 0 || quote > offered) { transferFault = true; continue; }
                if (quote == 0 || !channel.isPresent() || target.isRemoved() || !world.hasChunkAt(next)
                        || world.getBlockEntity(next) != target || generation != lease || !current() || !operational()) continue;
                // Reserve locally before calling out, so a reentrant save or an invalidated source cannot duplicate FE.
                debit(quote);
                int accepted = sink.receiveEnergy(quote, false);
                if (generation != lease || !current() || !operational()) return;
                if (accepted < 0 || accepted > quote) { transferFault = true; continue; }
                stored += quote - accepted;
                sent -= quote - accepted;
                if (accepted > 0) cursor = (index + 1) % PORTS;
            } catch (RuntimeException badPort) {
                // A foreign commit that throws may already have accepted its full quote. Do not credit it twice.
                transferFault = true;
            }
        }
    }

    private enum State { READY, SHARING, FULL, BASE, SKY, DIMENSION, EMPTY, DATA, CLOCK, PORT }

    private State status() {
        if (quarantined() || !installed()) return State.DATA;
        var world = (ServerLevel) level;
        if (!OrbitalLedger.supported(world)) return State.DIMENSION;
        if (tick > world.getGameTime()) return State.CLOCK;
        var ledger = OrbitalLedger.get(world);
        if (ledger.quarantined()) return State.DATA;
        if (!supportedBase()) return State.BASE;
        if (!OrbitalLedger.openSky(world, worldPosition)) return State.SKY;
        if (ledger.count() == 0) return State.EMPTY;
        if (transferFault) return State.PORT;
        if (stored == CAPACITY) return State.FULL;
        return served && received == 0 ? State.SHARING : State.READY;
    }

    public Component diagnosis() {
        return Component.translatable(MESSAGE + status().name().toLowerCase(Locale.ROOT));
    }

    public void showStatus(Player player) {
        if (!installed() || player.level() != level || player.distanceToSqr(worldPosition.getX() + .5,
                worldPosition.getY() + .5, worldPosition.getZ() + .5) > 64) return;
        ServerLevel world = (ServerLevel) level;
        var ledger = OrbitalLedger.get(world);
        Component stage = Component.translatable("orbital.astratech.stage." + ledger.stage().id());
        player.displayClientMessage(Component.translatable("orbital.astratech.status.fleet", stage,
                ledger.count(), ledger.capacity(world)), false);
        boolean recent = tick >= 0 && tick <= world.getGameTime() && world.getGameTime() - tick <= 1;
        player.displayClientMessage(Component.translatable(MESSAGE + "meter", recent ? received : 0,
                recent ? sent : 0, stored, CAPACITY), false);
        player.displayClientMessage(diagnosis(), false);
    }

    private void release() {
        if (level instanceof ServerLevel world && OrbitalLedger.supported(world)) {
            var chunk = world.getChunkSource().getChunkNow(worldPosition.getX() >> 4, worldPosition.getZ() >> 4);
            if (chunk != null && chunk.getBlockEntities().get(worldPosition) == this) {
                OrbitalLedger.get(world).disconnect(worldPosition);
            }
        }
        generation++;
        port = new Port();
    }

    public void discardStoredPower() {
        if (removed) return;
        removed = true;
        release();
        reset();
        setChanged();
    }

    @Override public void onChunkUnloaded() {
        unloaded = true;
        release();
        super.onChunkUnloaded();
    }
    @Override public void onLoad() {
        super.onLoad();
        if (unloaded && !isRemoved()) invalidateCapabilities(worldPosition);
        unloaded = false;
    }
    @Override public void setRemoved() {
        release();
        super.setRemoved();
    }

    private void reset() {
        tick = Long.MIN_VALUE;
        stored = opening = received = sent = cursor = 0;
        served = transferFault = false;
    }

    private CompoundTag data() {
        CompoundTag state = new CompoundTag();
        state.putInt("Version", 1);
        state.putLong("Tick", tick);
        state.putBoolean("Served", served);
        state.putInt("Opening", opening);
        state.putInt("Stored", stored);
        state.putInt("Received", received);
        state.putInt("Sent", sent);
        state.putInt("Cursor", cursor);
        return state;
    }

    @Override protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries);
        tag.put(DATA_KEY, quarantine == null ? data() : quarantine.copy());
    }

    @Override protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries);
        generation++;
        port = new Port();
        reset();
        quarantine = null;
        try {
            if (!tag.contains(DATA_KEY)) {
                // Keep bare fields visibly quarantined even when they resemble an otherwise valid inner record.
                var missing = new CompoundTag();
                missing.put("MissingRectennaEnvelope", tag.copy());
                quarantine = missing;
                return;
            }
            var state = tag.getCompound(DATA_KEY);
            tick = state.getLong("Tick");
            served = state.getBoolean("Served");
            opening = state.getInt("Opening");
            stored = state.getInt("Stored");
            received = state.getInt("Received");
            sent = state.getInt("Sent");
            cursor = state.getInt("Cursor");
            if (!data().equals(tag.get(DATA_KEY)) || tick < 0 && tick != Long.MIN_VALUE
                    || tick == Long.MIN_VALUE && (served || sent != 0 || opening != 0 || cursor != 0)
                    || opening < 0 || opening > CAPACITY || stored < 0 || stored > CAPACITY
                    || sent < 0 || sent > MAX_OUTPUT || received < 0 || received > OrbitalLedger.RECEIVER_LIMIT
                    || !served && received > 0 || opening + received - sent != stored || cursor < 0 || cursor >= PORTS) {
                quarantine = tag.get(DATA_KEY).copy();
                reset();
            }
        } finally {
            if (level != null && !isRemoved()) invalidateCapabilities(worldPosition);
        }
    }
}
