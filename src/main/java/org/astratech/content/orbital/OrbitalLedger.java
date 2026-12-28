package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import org.astratech.registry.MaterialBlocks;

/** Overworld solar collectors. Each independent launch keeps its exact assembled payload indefinitely. */
public final class OrbitalLedger extends SavedData {
    public static final String DATA_NAME = "astratech_orbital_collectors";
    public static final int RECEIVER_LIMIT = OrbitalPower.RECEIVER_LIMIT;
    private static final int VERSION = 1, GUIDANCE_VERSION = 2;

    public enum Stage {
        NONE("none", 0), SINGLE("single", 1), ARRAY("array", 2), RING("ring", 8), SWARM("swarm", 32);

        private final String id;
        private final int threshold;
        Stage(String id, int threshold) { this.id = id; this.threshold = threshold; }
        public String id() { return id; }
        public int threshold() { return threshold; }
        public static Stage at(int count) {
            if (count < 0) throw new IllegalArgumentException("Invalid satellite count");
            if (count >= SWARM.threshold) return SWARM;
            if (count >= RING.threshold) return RING;
            if (count >= ARRAY.threshold) return ARRAY;
            return count == 1 ? SINGLE : NONE;
        }
    }

    // Different actual glass, fluid and tracker lots never share a payload entry. Equal full tags may share storage.
    private final Map<UUID, Integer> flights = new LinkedHashMap<>();
    private final Map<CompoundTag, Integer> indices = new HashMap<>();
    private final List<CompoundTag> payloads = new ArrayList<>();
    private OrbitalPower power = new OrbitalPower();
    private DysonSwarm formation = new DysonSwarm();
    private CompoundTag quarantine;
    private ServerLevel owner;
    private final boolean enabled;

    public OrbitalLedger() { this(true); }
    private OrbitalLedger(boolean enabled) { this.enabled = enabled; }

    public static boolean supported(ServerLevel level) {
        return level != null && level.getServer().isSameThread() && level.dimension().equals(Level.OVERWORLD)
                && level.getServer().overworld() == level && level.dimensionType().hasSkyLight() && !level.dimensionType().hasCeiling();
    }

    public static OrbitalLedger get(ServerLevel level) {
        if (!supported(level)) return new OrbitalLedger(false);
        var ledger = org.astratech.platform.forge.registry.LegacyPayloads.ledger(level, OrbitalLedger::load, OrbitalLedger::new, DATA_NAME);
        ledger.owner = level;
        return ledger;
    }

    private boolean attached(ServerLevel level) {
        return enabled && quarantine == null && owner == level && supported(level) && get(level) == this;
    }

    public synchronized boolean quarantined() { return quarantine != null; }
    public synchronized int count() { return flights.size(); }
    public synchronized Stage stage() { return Stage.at(count()); }
    public synchronized boolean contains(UUID order) { return flights.containsKey(order); }

    /** Physical flights, free slots, pending commands, completed planes and nominal clear-weather power. */
    public synchronized DysonSwarm.Snapshot swarm() { return formation.snapshot(count()); }

    synchronized boolean canGuide(ServerLevel level) {
        return attached(level) && power.current(level.getGameTime()) && formation.current(level.getGameTime());
    }
    synchronized int steps(UUID target, DysonSwarm.Plane plane) { return formation.steps(target, plane); }

    /** Only a live station may create a guidance order. It will use that specific flight until the mirror is removed. */
    synchronized UUID assign(ServerLevel level, RectennaEntity station, DysonSwarm.Plane plane, boolean simulate) {
        if (!canGuide(level) || station == null || !station.canTrack(level) || plane != station.plane()
                || !station.isMounting()) return null;
        UUID flight = formation.assign(level.getGameTime(), flights.keySet(), plane, simulate);
        if (flight != null && !simulate) setDirty();
        return flight;
    }
    synchronized int guide(ServerLevel level, RectennaEntity station, UUID flight, int available, boolean simulate) {
        if (!canGuide(level) || station == null || !station.canTrack(level) || !station.tracks(flight)
                || !station.readyForGuidance()) return 0;
        int charge = formation.advance(level.getGameTime(), flight, station.plane(), Math.min(available, station.storedEnergy()), simulate);
        if (charge > 0 && !simulate) {
            station.spendGuidance(charge);
            setDirty();
        }
        return charge;
    }

    /** A replay is successful only for the exact same physical payload under this order number. */
    public synchronized boolean matches(UUID order, ItemStack satellite) {
        Integer index = flights.get(order);
        return index != null && OrbitalFabrication.isSatellite(satellite)
                && payloads.get(index).equals(satellite.save(new CompoundTag()));
    }

    /** For audit and inspection only. Never expose a mutable stack belonging to saved data. */
    public synchronized ItemStack satellite(UUID order) {
        Integer index = flights.get(order);
        return index == null ? ItemStack.EMPTY : ItemStack.of(payloads.get(index).copy());
    }

    /** The launch controller commits its held inputs. A repeated order cannot deploy a second satellite. */
    public synchronized boolean deploy(UUID order, ItemStack satellite, boolean simulate) {
        if (!enabled || quarantine != null || owner != null && !attached(owner) || order == null || flights.containsKey(order)
                || !OrbitalFabrication.isSatellite(satellite)) return false;
        if (simulate) return true;
        index(order, satellite.save(new CompoundTag()).copy());
        setDirty();
        return true;
    }

    private void index(UUID order, CompoundTag stack) {
        Integer index = indices.get(stack);
        if (index == null) {
            index = payloads.size();
            indices.put(stack, index);
            payloads.add(stack);
        }
        flights.put(order, index);
    }

    /** WORLD_SURFACE changes immediately when an overhead roof is placed. Glass also blocks the antenna. */
    public static boolean openSky(ServerLevel level, BlockPos site) {
        return supported(level) && site != null && !level.isOutsideBuildHeight(site) && level.hasChunkAt(site)
                && level.getHeight(Heightmap.Types.WORLD_SURFACE, site.getX(), site.getZ()) <= site.getY() + 1;
    }

    private static int rate(ServerLevel level) {
        return OrbitalPower.rate(level.getDayTime(), level.isRaining(), level.isThundering());
    }

    private static boolean daylight(ServerLevel level) {
        return Math.floorMod(level.getDayTime(), 24_000L) < 12_000L;
    }

    /** Network-wide output for this tick. A change of celestial time, weather or fleet takes effect next tick. */
    public synchronized int capacity(ServerLevel level) {
        return canGuide(level) ? power.capacity(level.getGameTime(), count(), rate(level),
                formation.coverage(level.getGameTime()), daylight(level)) : 0;
    }

    public synchronized int delivered(ServerLevel level) {
        return attached(level) ? power.delivered(level.getGameTime()) : 0;
    }

    /** Call once each tick with the receiver's actual free space. A dry run never reserves a share. */
    public synchronized int receive(ServerLevel level, BlockPos site, int maximum, boolean simulate) {
        if (maximum <= 0 || flights.isEmpty() || !canGuide(level) || site == null) return 0;
        if (!openSky(level, site) || level.isOutsideBuildHeight(site.below())
                || !level.getBlockState(site.below()).is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get())
                || !level.getBlockState(site).is(OrbitalContent.RECTENNA.get())
                || level.getBlockEntity(site) == null) {
            if (!simulate) disconnect(site);
            return 0;
        }
        int amount = power.receive(level.getGameTime(), count(), rate(level), site.asLong(), maximum, simulate,
                formation.coverage(level.getGameTime()), daylight(level));
        if (!simulate) setDirty();
        return amount;
    }

    /** Release unused reservations on removal or shutdown while retaining this site's already paid FE. */
    public synchronized void disconnect(BlockPos site) {
        if (site != null && attached(owner) && power.disconnect(site.asLong())) setDirty();
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag) {
        if (quarantine != null) return quarantine.copy();
        // Untouched A21 saves retain their exact schema and bytes until a first command is accepted.
        tag.putInt("Version", formation.empty() ? VERSION : GUIDANCE_VERSION);
        if (!formation.empty()) tag.put("Guidance", formation.save());
        tag.putInt("Count", flights.size());
        ListTag designs = new ListTag();
        for (CompoundTag payload : payloads) designs.add(payload.copy());
        tag.put("Payloads", designs);
        ListTag orders = new ListTag();
        flights.forEach((order, index) -> {
            var row = new CompoundTag();
            row.putUUID("Order", order);
            row.putInt("Payload", index);
            orders.add(row);
        });
        tag.put("Flights", orders);
        tag.put("Power", power.save());
        return tag;
    }

    public static OrbitalLedger load(CompoundTag raw) {
        try {
            int version = raw.getInt("Version");
            if (version != VERSION && version != GUIDANCE_VERSION) throw new IllegalArgumentException("Unknown orbital ledger");
            OrbitalLedger ledger = new OrbitalLedger();
            ListTag designs = raw.getList("Payloads", Tag.TAG_COMPOUND);
            ListTag orders = raw.getList("Flights", Tag.TAG_COMPOUND);
            if (orders.size() != raw.getInt("Count") || designs.size() > orders.size()) {
                throw new IllegalArgumentException("Invalid flight manifest");
            }
            for (int i = 0; i < designs.size(); i++) {
                CompoundTag data = designs.getCompound(i);
                ItemStack satellite = ItemStack.of(data.copy());
                if (!OrbitalFabrication.isSatellite(satellite) || !data.equals(satellite.save(new CompoundTag()))
                        || ledger.indices.containsKey(data)) {
                    throw new IllegalArgumentException("Invalid collector payload");
                }
                CompoundTag copy = data.copy();
                ledger.indices.put(copy, i);
                ledger.payloads.add(copy);
            }
            int next = 0;
            for (int i = 0; i < orders.size(); i++) {
                var row = orders.getCompound(i);
                var order = row.getUUID("Order");
                int index = row.getInt("Payload");
                if (index < 0 || index >= designs.size() || index > next || ledger.contains(order)) {
                    throw new IllegalArgumentException("Duplicate or invalid launch order");
                }
                if (index == next) next++;
                ledger.flights.put(order, index);
            }
            if (next != designs.size()) throw new IllegalArgumentException("Orphaned collector payload");
            if (version == GUIDANCE_VERSION) ledger.formation = DysonSwarm.load(raw.getCompound("Guidance"), ledger.flights.keySet());
            ledger.power = OrbitalPower.load(raw.getCompound("Power"), ledger.count(), ledger.formation);
            if (!ledger.save(new CompoundTag()).equals(raw)) throw new IllegalArgumentException("Unexpected orbital data");
            return ledger;
        } catch (RuntimeException invalid) {
            OrbitalLedger ledger = new OrbitalLedger();
            ledger.quarantine = raw.copy();
            return ledger;
        }
    }
}
