package org.astratech.content.orbital;

import java.util.Locale;
import java.util.UUID;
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
    private long controlRevision;
    long panelGeneration() { return generation; }
    long panelRevision() { return controlRevision; }
    boolean instrumentFitted() { return !mirror.isEmpty(); }
    boolean panelAccess(Player player, long lease) {
        return lease == generation && installed() && player.level() == level && player.isAlive() && !player.isSpectator()
                && player.distanceToSqr(worldPosition.getCenter()) <= 64;
    }
    // Player menus are often sampled before the next block entity tick. Never display stale offline power.
    private boolean recentSample() {
        return tick >= 0 && tick <= level.getGameTime() && level.getGameTime() - tick <= 1;
    }
    int panelReceived() { return recentSample() ? received : 0; }
    int panelSent() { return recentSample() ? sent : 0; }
    int panelDraw() { return recentSample() ? guidance : 0; }
    int panelStatus() { return status().ordinal(); }
    static Component panelDiagnosis(int state) {
        return Component.translatable(MESSAGE + State.values()[state].name().toLowerCase(Locale.ROOT));
    }
    private Port port = new Port();
    private boolean removed, unloaded, busy, transferFault;
    private Tag quarantine;
    private static final String DYSON = "dyson.astratech.";
    private DysonSwarm.Plane plane = DysonSwarm.Plane.EQUATOR;
    private ItemStack mirror = ItemStack.EMPTY;
    private UUID target;
    // Only the nearby player who installed the instrument is notified automatically.
    private UUID operator;
    private int guidance;
    private boolean mounting;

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
        sent = received = guidance = 0;
        served = transferFault = false;
    }

    // Leave at most one guidance step in the buffer so even a 4 FE/t link can make progress under load.
    private int available() { return Math.min(Math.max(0, stored - reserve()), MAX_OUTPUT - sentThisTick()); }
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
            station.guide(world, ledger);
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

    /** The mirror is reusable ground equipment. Its exact lot stays here, never in the orbital manifest. */
    public ItemStack trackingMirror() { return mirror.copy(); }
    public DysonSwarm.Plane plane() { return plane; }
    public int guidanceSteps() {
        return target != null && installed() ? OrbitalLedger.get((ServerLevel) level).steps(target, plane) : -1;
    }
    public int guidancePaid() { return DysonSwarm.paid(Math.max(0, guidanceSteps())); }
    public int guidanceThisTick() { return current() ? guidance : 0; }

    private boolean controlsLoaded(ServerLevel world) {
        // A conductor can query direct power one block beyond the immediate neighbour.
        return world.hasChunksAt(worldPosition.offset(-2, 0, -2), worldPosition.offset(2, 0, 2));
    }
    boolean canTrack(ServerLevel world) {
        return level == world && operational() && supportedBase() && OrbitalLedger.openSky(world, worldPosition)
                && controlsLoaded(world) && !world.hasNeighborSignal(worldPosition);
    }
    boolean tracks(UUID order) { return target != null && target.equals(order) && !mirror.isEmpty(); }
    boolean isMounting() { return mounting && busy && target == null && mirror.isEmpty(); }
    boolean readyForGuidance() { return busy && served && current() && guidance == 0 && !mounting; }
    void spendGuidance(int charge) {
        stored -= charge;
        guidance = charge;
    }
    private int reserve() {
        if (target == null || !(level instanceof ServerLevel world) || !canTrack(world)) return 0;
        var ledger = OrbitalLedger.get(world);
        return ledger.canGuide(world) ? DysonSwarm.nextCost(ledger.steps(target, plane)) : 0;
    }

    public enum Guidance {
        READY, UNASSIGNED, ACQUIRE, TRANSFER, LINK, COMPLETE, LOW_POWER, PAUSED, SKY, BASE, DIMENSION, CLOCK, DATA, LOST, UNLOADED;
        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    public Guidance guidanceStatus() {
        if (quarantined() || !installed()) return Guidance.DATA;
        var world = (ServerLevel) level;
        if (!OrbitalLedger.supported(world)) return Guidance.DIMENSION;
        var ledger = OrbitalLedger.get(world);
        if (ledger.quarantined()) return Guidance.DATA;
        if (tick > world.getGameTime() || !ledger.canGuide(world)) return Guidance.CLOCK;
        int progress = guidanceSteps();
        if (progress == DysonSwarm.STEPS) return Guidance.COMPLETE;
        if (target != null && progress < 0) return Guidance.LOST;
        if (!supportedBase()) return Guidance.BASE;
        if (!OrbitalLedger.openSky(world, worldPosition)) return Guidance.SKY;
        if (!controlsLoaded(world)) return Guidance.UNLOADED;
        if (world.hasNeighborSignal(worldPosition)) return Guidance.PAUSED;
        if (target == null) {
            var view = ledger.swarm();
            return view.free() > 0 || view.steps(plane) >= 0 ? Guidance.READY : Guidance.UNASSIGNED;
        }
        if (stored < DysonSwarm.nextCost(progress) && guidanceThisTick() == 0) return Guidance.LOW_POWER;
        if (progress < DysonSwarm.ACQUIRE) return Guidance.ACQUIRE;
        return progress < DysonSwarm.TRANSFER ? Guidance.TRANSFER : Guidance.LINK;
    }

    /** Both admission and binding happen synchronously. No inventory is touched on a dry run or refusal. */
    boolean mount(ItemStack hand, boolean simulate) {
        if (busy || !operational() || !mirror.isEmpty() || target != null || !OrbitalFabrication.isDish(hand)) return false;
        var world = (ServerLevel) level;
        var ledger = OrbitalLedger.get(world);
        busy = mounting = true;
        try {
            UUID flight = ledger.assign(world, this, plane, simulate);
            if (flight == null) return false;
            if (!simulate) {
                mirror = hand.split(1);
                target = flight;
                controlRevision++;
                setChanged();
            }
            return true;
        } finally { mounting = busy = false; }
    }

    /** Removing an instrument does not cancel or refund the travelling satellite. Any station can finish its order. */
    ItemStack unmount() {
        if (busy || quarantined() || !installed() || mirror.isEmpty()) return ItemStack.EMPTY;
        ItemStack stack = mirror;
        controlRevision++;
        mirror = ItemStack.EMPTY;
        target = operator = null;
        setChanged();
        return stack;
    }

    private boolean usable(Player player) {
        return !busy && installed() && player != null && player.isAlive() && !player.isSpectator() && player.mayBuild()
                && player.level() == level && player.distanceToSqr(worldPosition.getCenter()) <= 64;
    }
    private static Component label(DysonSwarm.Plane plane) { return Component.translatable(DYSON + "plane." + plane.id()); }
    private static Component statusLabel(Guidance state) { return Component.translatable(DYSON + "state." + state.id()); }

    /** Call on the server with the live player's hand, never a stack received in a packet. */
    public boolean installTracking(Player player, net.minecraft.world.InteractionHand hand) {
        return hand != null && usable(player) && insert(player, player.getItemInHand(hand));
    }

    /** The menu may reference a player inventory slot, never armour, offhand or a client-provided stack. */
    public boolean installTrackingSlot(Player player, int slot) {
        if (slot < 0 || slot >= 36 || !usable(player)) return false;
        return insert(player, player.getInventory().getItem(slot));
    }

    private boolean insert(Player player, ItemStack held) {
        if (!mirror.isEmpty()) player.displayClientMessage(Component.translatable(DYSON + "occupied"), true);
        else if (!OrbitalFabrication.isDish(held)) player.displayClientMessage(Component.translatable(DYSON + "invalid"), true);
        else if (mount(player.getAbilities().instabuild ? held.copy() : held, false)) {
            operator = player.getUUID();
            player.getInventory().setChanged();
            player.displayClientMessage(Component.translatable(DYSON + "started", label(plane), guidanceSteps(), DysonSwarm.STEPS), true);
            return true;
        } else {
            player.displayClientMessage(statusLabel(guidanceStatus()), true);
            showPending(player, OrbitalLedger.get((ServerLevel) level).swarm());
        }
        return false;
    }

    public boolean selectPlane(Player player, DysonSwarm.Plane chosen) {
        if (chosen == null || !usable(player)) return false;
        if (quarantined()) { player.displayClientMessage(statusLabel(Guidance.DATA), true); return false; }
        if (!mirror.isEmpty()) { player.displayClientMessage(Component.translatable(DYSON + "occupied"), true); return false; }
        plane = chosen;
        controlRevision++;
        setChanged();
        var view = OrbitalLedger.get((ServerLevel) level).swarm();
        int steps = view.steps(plane);
        player.displayClientMessage(steps >= 0
                ? Component.translatable(DYSON + "resume", label(plane), steps, DysonSwarm.STEPS)
                : Component.translatable(DYSON + "selected", label(plane), plane.dayFE(), plane.nightFE(), view.free()), true);
        return true;
    }

    public boolean removeTracking(Player player) {
        if (!usable(player) || quarantined() || mirror.isEmpty()) return false;
        int steps = guidanceSteps();
        var returned = unmount();
        if (returned.isEmpty()) return false;
        if (!player.addItem(returned) && !returned.isEmpty()) player.drop(returned, false);
        player.displayClientMessage(steps >= 0 && steps < DysonSwarm.STEPS
                ? Component.translatable(DYSON + "paused", label(plane), steps, DysonSwarm.STEPS)
                : Component.translatable(DYSON + "returned"), true);
        return true;
    }

    void adjust(Player player) {
        if (mirror.isEmpty()) selectPlane(player, plane.next());
        else removeTracking(player);
    }

    private void showPending(Player player, DysonSwarm.Snapshot view) {
        if (view.pending() == 0) return;
        for (var orbit : DysonSwarm.Plane.values()) {
            if (view.steps(orbit) >= 0)
                player.displayClientMessage(Component.translatable(DYSON + "pending", label(orbit), view.steps(orbit), DysonSwarm.STEPS), false);
        }
    }
    private void showGuidance(Player player, DysonSwarm.Snapshot view) {
        if (view.deployed() == 0 && mirror.isEmpty()) return;
        player.displayClientMessage(Component.translatable(DYSON + "formation", Component.translatable(DYSON + "stage." + view.stage().id()),
                view.equator(), view.inclined(), view.polar(), view.free()), false);
        player.displayClientMessage(Component.translatable(DYSON + "output", view.sets(), view.dayFE(), view.nightFE()), false);
        showPending(player, view);
        player.displayClientMessage(mirror.isEmpty() ? Component.translatable(DYSON + "controls", label(plane))
                : Component.translatable(DYSON + "charge", label(plane), guidancePaid(), DysonSwarm.COST), false);
        player.displayClientMessage(statusLabel(guidanceStatus()), false);
    }

    private void guide(ServerLevel world, OrbitalLedger ledger) {
        if (target == null) return;
        ledger.guide(world, this, target, stored, false);
        if (operator != null && guidanceSteps() == DysonSwarm.STEPS) {
            Player player = world.getPlayerByUUID(operator);
            operator = null;
            if (player != null && player.distanceToSqr(worldPosition.getCenter()) <= 32 * 32) {
                var view = ledger.swarm();
                player.displayClientMessage(Component.translatable(DYSON + "commissioned", label(plane), view.dayFE(), view.nightFE()), true);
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
        showGuidance(player, ledger.swarm());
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
        if (level instanceof ServerLevel world) {
            if (quarantined()) {
                var body = new ItemStack(OrbitalContent.RECTENNA.get());
                saveToItem(body);
                Block.popResource(world, worldPosition, body);
            } else if (!mirror.isEmpty()) {
                var returned = mirror;
                mirror = ItemStack.EMPTY;
                Block.popResource(world, worldPosition, returned);
            }
        }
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
        stored = opening = received = sent = cursor = guidance = 0;
        target = operator = null;
        plane = DysonSwarm.Plane.EQUATOR;
        mirror = ItemStack.EMPTY;
        served = transferFault = false;
    }

    private CompoundTag data() {
        CompoundTag state = new CompoundTag();
        if (mirror.isEmpty() && plane == DysonSwarm.Plane.EQUATOR && guidance == 0) state.putInt("Version", 1);
        else {
            state.putInt("Version", 2);
            state.putInt("Guidance", guidance);
            state.putString("Plane", plane.id());
            if (!mirror.isEmpty()) {
                state.put("Mirror", mirror.save(new CompoundTag()));
                state.putUUID("Target", target);
            }
        }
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
        if (busy || removed) return;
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
            if (state.getInt("Version") == 2) {
                guidance = state.getInt("Guidance");
                plane = DysonSwarm.Plane.read(state.getString("Plane"));
                if (state.contains("Mirror")) {
                    if (!state.hasUUID("Target")) throw new IllegalArgumentException("Missing mirror target");
                    target = state.getUUID("Target");
                    mirror = ItemStack.of(state.getCompound("Mirror").copy());
                    if (!OrbitalFabrication.isDish(mirror)) throw new IllegalArgumentException("Invalid tracking mirror");
                }
            }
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
                    || guidance != 0 && guidance != 8 && guidance != 24 && guidance != 16
                    || !served && (received > 0 || guidance > 0) || opening + received - sent - guidance != stored
                    || cursor < 0 || cursor >= PORTS) {
                throw new IllegalArgumentException("Invalid receiver account");
            }
        } catch (RuntimeException invalid) {
            quarantine = tag.get(DATA_KEY).copy();
            reset();
        } finally {
            if (level != null && !isRemoved()) invalidateCapabilities(worldPosition);
        }
    }
}
