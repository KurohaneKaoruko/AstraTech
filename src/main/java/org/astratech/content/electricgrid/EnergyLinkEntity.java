package org.astratech.content.electricgrid;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import org.astratech.platform.forge.block.entity.BlockEntity;

/** A paid, directional FE hop. Fractional loss survives saves, so splitting a pulse cannot avoid heating. */
public final class EnergyLinkEntity extends BlockEntity {
    public static final int CAPACITY = 512, RATE = 128, LOSS_DENOMINATOR = 32;
    public static final String STATE = "PorcelainGrid";
    private int stored, remainder, received, sent, heat, cursor;
    private long budgetTick = Long.MIN_VALUE, lastTick = Long.MIN_VALUE, generation;
    private boolean transferring, released, unloaded;
    private Tag quarantine;
    private Delivery pending;
    private final Map<Direction, IEnergyStorage> sides = new EnumMap<>(Direction.class);
    private IEnergyStorage unsided;

    public EnergyLinkEntity(BlockPos pos, BlockState state) { super(ElectricGridContent.ENTITY.get(), pos, state); renew(); }
    public boolean junction() { return getBlockState().is(ElectricGridContent.JUNCTION.get()); }
    public Direction facing() { return getBlockState().getValue(EnergyLinkBlock.FACING); }
    public int stored() { return stored; }
    public int lossRemainder() { return remainder; }
    public int dissipatedThisTick() { return current(heat); }
    public int deliveredThisTick() { return current(sent); }
    public boolean quarantined() { return quarantine != null; }
    private boolean busy() { return transferring || pending != null && pending.active; }
    private boolean live() {
        return !released && !unloaded && quarantine == null && !isRemoved() && level != null && !level.isClientSide
                && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this
                && (budgetTick == Long.MIN_VALUE || budgetTick <= level.getGameTime())
                && (lastTick == Long.MIN_VALUE || lastTick <= level.getGameTime());
    }
    private int current(int value) { return level != null && level.getGameTime() == budgetTick ? value : 0; }
    private void account() {
        if (budgetTick != level.getGameTime()) { budgetTick = level.getGameTime(); received = sent = heat = 0; }
    }
    private boolean input(Direction side) { return side == null || (junction() ? side == facing() : side != facing()); }
    private boolean output(Direction side) { return side == null || (junction() ? side != facing() : side == facing()); }
    private void renew() {
        generation++; sides.clear();
        for (Direction direction : Direction.values()) sides.put(direction, new Port(direction));
        unsided = new Port(null);
    }
    public IEnergyStorage port(Direction side) { return side == null ? unsided : sides.get(side); }
    private final class Port implements IEnergyStorage {
        private final long lease = generation;
        private final Direction side;
        private Port(Direction side) { this.side = side; }
        private boolean valid() { return lease == generation && live() && !busy(); }
        @Override public boolean canReceive() { return valid() && input(side); }
        @Override public boolean canExtract() { return valid() && output(side); }
        @Override public int getEnergyStored() { return lease == generation && live() ? stored : 0; }
        @Override public int getMaxEnergyStored() { return lease == generation && live() ? CAPACITY : 0; }
        @Override public int receiveEnergy(int maximum, boolean simulate) {
            if (!canReceive() || maximum <= 0) return 0;
            int amount = Math.min(maximum, Math.min(CAPACITY - stored, RATE - current(received)));
            if (amount > 0 && !simulate) { account(); stored += amount; received += amount; setChanged(); }
            return amount;
        }
        @Override public int extractEnergy(int maximum, boolean simulate) {
            if (!canExtract() || maximum <= 0) return 0;
            int amount = offer(Math.min(maximum, RATE - current(sent)));
            if (amount > 0 && !simulate) {
                account(); int lost = (remainder + amount) / LOSS_DENOMINATOR;
                stored -= amount + lost; heat += lost; remainder = (remainder + amount) % LOSS_DENOMINATOR;
                sent += amount; setChanged();
            }
            return amount;
        }
    }
    /** Largest delivered pulse whose complete heating charge is already in this body. */
    private int offer(int maximum) {
        int amount = Math.min(Math.max(0, maximum), stored);
        while (amount > 0 && amount + (remainder + amount) / LOSS_DENOMINATOR > stored) amount--;
        return amount;
    }
    public boolean turn(Direction face) {
        if (!live() || busy() || face == null) return false;
        level.setBlock(worldPosition, getBlockState().setValue(EnergyLinkBlock.FACING, face), Block.UPDATE_ALL);
        return true;
    }
    @Override public void setBlockState(BlockState state) {
        Direction previous = facing(); super.setBlockState(state);
        if (previous != facing()) { renew(); if (level != null) invalidateCapabilities(worldPosition); }
    }
    public void show(Player player) {
        if (player.level() != level || !player.isAlive() || player.isSpectator() || player.distanceToSqr(worldPosition.getCenter()) > 64) return;
        player.displayClientMessage(Component.translatable("message.astratech.grid.status", stored, CAPACITY,
                Component.translatable("message.astratech.grid." + (junction() ? "input" : "output")),
                Component.translatable("direction.astratech.native_power." + facing().getSerializedName()),
                deliveredThisTick(), dissipatedThisTick()), true);
    }
    public static void tick(Level world, BlockPos pos, BlockState state, EnergyLinkEntity entity) { entity.tick(); }
    public void tick() {
        if (!live() || busy() || lastTick == level.getGameTime()) return;
        lastTick = level.getGameTime();
        transferring = true;
        try {
            if (!junction()) send(facing());
            else {
                int start = cursor;
                for (int i = 0; i < 6 && live() && stored > 0 && RATE - current(sent) > 0; i++) {
                    Direction side = Direction.from3DDataValue((start + i) % 6);
                    if (side != facing()) {
                        int before = current(sent);
                        send(side);
                        // Advance on actual delivery. Idle ticks cannot align periodic input with one branch forever.
                        if (live() && current(sent) > before) cursor = (side.get3DDataValue() + 1) % 6;
                    }
                }
            }
        } finally { transferring = false; if (live()) setChanged(); }
    }
    private void send(Direction side) {
        int offered = offer(RATE - current(sent)); if (offered == 0) return;
        BlockPos targetPos = worldPosition.relative(side); if (!level.hasChunkAt(targetPos)) return;
        long lease = generation, now = level.getGameTime();
        var target = level.getBlockEntity(targetPos); if (target == null || target.isRemoved()) return;
        LazyOptional<IEnergyStorage> capability = target.getCapability(ForgeCapabilities.ENERGY, side.getOpposite());
        var sink = capability.orElse(null);
        if (sink == null || !endpoint(target, capability, lease, now)) return;
        int amount = net.minecraft.util.Mth.clamp(sink.receiveEnergy(offered, true), 0, offered);
        if (amount == 0 || !endpoint(target, capability, lease, now)) return;
        // Reserve all energy before external code can save, reload, rotate, remove or query this conductor.
        account(); int previous = remainder, loss = (previous + amount) / LOSS_DENOMINATOR;
        stored -= amount + loss; sent += amount; heat += loss; remainder = (previous + amount) % LOSS_DENOMINATOR;
        Level originalLevel = level; Delivery delivery = new Delivery(); pending = delivery; setChanged();
        try {
            int accepted = net.minecraft.util.Mth.clamp(sink.receiveEnergy(amount, false), 0, amount);
            if (originalLevel.hasChunkAt(worldPosition) && originalLevel.getBlockEntity(worldPosition) instanceof EnergyLinkEntity owner
                    && owner.pending == delivery && owner.live()) {
                int actualLoss = (previous + accepted) / LOSS_DENOMINATOR;
                owner.stored += amount - accepted + loss - actualLoss;
                owner.sent -= amount - accepted; owner.heat -= loss - actualLoss;
                owner.remainder = (previous + accepted) % LOSS_DENOMINATOR;
                owner.pending = null; owner.setChanged();
            }
        } finally { delivery.finish(); if (pending == delivery) pending = null; }
    }
    private boolean endpoint(net.minecraft.world.level.block.entity.BlockEntity target, LazyOptional<IEnergyStorage> capability,
                             long lease, long now) {
        return live() && generation == lease && level.getGameTime() == now && capability.isPresent()
                && !target.isRemoved() && level.hasChunkAt(target.getBlockPos()) && level.getBlockEntity(target.getBlockPos()) == target;
    }
    /** A synchronous reload may receive the refund only for the exact saved debit while its call is active. */
    private static final class Delivery {
        private static final Map<UUID, Delivery> SAVED = new ConcurrentHashMap<>();
        private UUID token; private CompoundTag debited; private boolean active = true;
        void save(CompoundTag state) {
            if (token == null) { token = UUID.randomUUID(); debited = state.copy(); SAVED.put(token, this); }
            state.putUUID("Delivery", token);
        }
        static Delivery restore(CompoundTag state) {
            if (!state.hasUUID("Delivery")) return null;
            var candidate = SAVED.get(state.getUUID("Delivery")); if (candidate == null) return null;
            var copy = state.copy(); copy.remove("Delivery"); return copy.equals(candidate.debited) ? candidate : null;
        }
        void finish() { active = false; if (token != null) SAVED.remove(token); }
    }
    private CompoundTag state() {
        var tag = new CompoundTag(); tag.putInt("Version", 1); tag.putBoolean("Junction", junction());
        tag.putInt("Stored", stored); tag.putInt("Remainder", remainder); tag.putInt("Received", received);
        tag.putInt("Sent", sent); tag.putInt("Heat", heat); tag.putInt("Cursor", cursor);
        tag.putLong("BudgetTick", budgetTick); tag.putLong("LastTick", lastTick);
        if (pending != null && pending.active) pending.save(tag); return tag;
    }
    @Override protected void saveAdditional(CompoundTag tag, RegistryAccess registries) {
        super.saveAdditional(tag, registries); tag.put(STATE, quarantine == null ? state() : quarantine.copy());
    }
    @Override protected void loadAdditional(CompoundTag tag, RegistryAccess registries) {
        super.loadAdditional(tag, registries); renew(); pending = null; transferring = released = unloaded = false;
        stored = remainder = received = sent = heat = cursor = 0; budgetTick = lastTick = Long.MIN_VALUE; quarantine = null;
        Tag raw = tag.get(STATE);
        if (raw != null) try {
            if (!(raw instanceof CompoundTag data)) throw new IllegalArgumentException("Invalid grid state");
            var keys = new HashSet<>(List.of("Version", "Junction", "Stored", "Remainder", "Received", "Sent", "Heat", "Cursor", "BudgetTick", "LastTick"));
            if (data.contains("Delivery")) keys.add("Delivery");
            if (!data.getAllKeys().equals(keys) || !data.contains("Version", Tag.TAG_INT) || data.getInt("Version") != 1
                    || !data.contains("Junction", Tag.TAG_BYTE) || data.getBoolean("Junction") != junction()
                    || !bounded(data, "Stored", CAPACITY) || !bounded(data, "Remainder", LOSS_DENOMINATOR - 1)
                    || !bounded(data, "Received", RATE) || !bounded(data, "Sent", RATE)
                    || !bounded(data, "Heat", RATE / LOSS_DENOMINATOR + 1) || !bounded(data, "Cursor", 5)
                    || !clock(data, "BudgetTick") || !clock(data, "LastTick")
                    || data.contains("Delivery") && !data.hasUUID("Delivery")) throw new IllegalArgumentException("Invalid grid account");
            stored = data.getInt("Stored"); remainder = data.getInt("Remainder"); received = data.getInt("Received");
            sent = data.getInt("Sent"); heat = data.getInt("Heat"); cursor = data.getInt("Cursor");
            budgetTick = data.getLong("BudgetTick"); lastTick = data.getLong("LastTick"); pending = Delivery.restore(data);
        } catch (RuntimeException invalid) { quarantine = raw.copy(); stored = 0; }
        if (level != null && !isRemoved()) invalidateCapabilities(worldPosition);
    }
    private static boolean bounded(CompoundTag tag, String key, int max) {
        return tag.contains(key, Tag.TAG_INT) && tag.getInt(key) >= 0 && tag.getInt(key) <= max;
    }
    private boolean clock(CompoundTag tag, String key) {
        if (!tag.contains(key, Tag.TAG_LONG)) return false;
        long time = tag.getLong(key); return time == Long.MIN_VALUE || time >= 0 && (level == null || time <= level.getGameTime());
    }
    public void recover() {
        if (released || level == null || level.isClientSide || level.getBlockEntity(worldPosition) != this) return;
        ItemStack body = new ItemStack(getBlockState().getBlock()); saveToItem(body);
        released = true; renew(); invalidateCapabilities(worldPosition); stored = 0;
        Block.popResource(level, worldPosition, body); setChanged();
    }
    @Override public void setRemoved() { renew(); super.setRemoved(); }
    @Override public void onChunkUnloaded() { unloaded = true; renew(); super.onChunkUnloaded(); }
    @Override public void onLoad() {
        super.onLoad(); unloaded = false;
        if (quarantine == null && level != null && (budgetTick != Long.MIN_VALUE && budgetTick > level.getGameTime()
                || lastTick != Long.MIN_VALUE && lastTick > level.getGameTime())) { quarantine = state(); stored = 0; renew(); }
    }
}
