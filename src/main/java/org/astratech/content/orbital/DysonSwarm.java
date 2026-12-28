package org.astratech.content.orbital;

import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** One guidance ticket per physical collector. Mirrors and FE remain at the ground stations. */
public final class DysonSwarm {
    public static final int ACQUIRE = 40, TRANSFER = 200, STEPS = 240;
    public static final int COST = paid(STEPS);

    /** The independent planes favour daylight collection, even coverage or night service. */
    public enum Plane {
        EQUATOR(128, 16), INCLINED(96, 48), POLAR(72, 72);
        private final int day, night;
        Plane(int day, int night) { this.day = day; this.night = night; }
        public int dayFE() { return day; }
        public int nightFE() { return night; }
        public String id() { return name().toLowerCase(Locale.ROOT); }
        public Plane next() {
            return switch (this) { case EQUATOR -> INCLINED; case INCLINED -> POLAR; case POLAR -> EQUATOR; };
        }
        static Plane read(String id) { return valueOf(id.toUpperCase(Locale.ROOT)); }
    }

    public enum Stage {
        IDLE, TRACKING, ARC, RELAY, SWARM, GRID;
        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    /** Only numbers cross the display boundary. A pending count of zero steps is a real reservation. */
    public record Snapshot(int deployed, int equator, int inclined, int polar,
                           int equatorSteps, int inclinedSteps, int polarSteps) {
        public Snapshot {
            if (equatorSteps < -1 || equatorSteps >= STEPS || inclinedSteps < -1 || inclinedSteps >= STEPS
                    || polarSteps < -1 || polarSteps >= STEPS || equator < 0 || inclined < 0 || polar < 0
                    || (long) equator + inclined + polar + reserved(equatorSteps, inclinedSteps, polarSteps) > deployed) {
                throw new IllegalArgumentException("Invalid swarm readout");
            }
        }
        private static int reserved(int a, int b, int c) { return (a >= 0 ? 1 : 0) + (b >= 0 ? 1 : 0) + (c >= 0 ? 1 : 0); }
        public int pending() { return reserved(equatorSteps, inclinedSteps, polarSteps); }
        public int complete() { return equator + inclined + polar; }
        public int free() { return deployed - complete() - pending(); }
        public int sets() { return Math.min(equator, Math.min(inclined, polar)); }
        /** Four balanced relay sets form a power grid. They carry no stellar construction cargo. */
        public int grids() { return sets() / 4; }
        public int count(Plane plane) {
            return switch (plane) { case EQUATOR -> equator; case INCLINED -> inclined; case POLAR -> polar; };
        }
        /** -1 means no pending ticket on that plane. A commissioned collector stays in the count. */
        public int steps(Plane plane) {
            return switch (plane) { case EQUATOR -> equatorSteps; case INCLINED -> inclinedSteps; case POLAR -> polarSteps; };
        }
        public int dayFE() { return new Coverage(equator, inclined, polar).budget(deployed, 64, true); }
        public int nightFE() { return new Coverage(equator, inclined, polar).budget(deployed, 16, false); }
        public Stage stage() {
            if (grids() > 0) return Stage.GRID;
            if (sets() >= 2) return Stage.SWARM;
            if (sets() >= 1) return Stage.RELAY;
            if (complete() > 0) return Stage.ARC;
            return pending() > 0 ? Stage.TRACKING : Stage.IDLE;
        }
    }

    /** First acquire a beacon, then guide the collector, finally synchronise its downlink. */
    public static int paid(int steps) {
        if (steps < 0 || steps > STEPS) throw new IllegalArgumentException("Unknown guidance step");
        return Math.min(steps, ACQUIRE) * 8 + Math.max(0, Math.min(steps, TRANSFER) - ACQUIRE) * 24
                + Math.max(0, steps - TRANSFER) * 16;
    }
    static int nextCost(int steps) { return steps < 0 || steps >= STEPS ? 0 : paid(steps + 1) - paid(steps); }

    /** A frame freezes the actual mature formation. An unassigned or travelling craft keeps its original rate. */
    record Coverage(int equator, int inclined, int polar) {
        static final Coverage EMPTY = new Coverage(0, 0, 0);
        Coverage {
            if (equator < 0 || inclined < 0 || polar < 0) throw new IllegalArgumentException("Invalid plane count");
        }
        boolean active() { return equator != 0 || inclined != 0 || polar != 0; }
        int budget(int deployed, int rate, boolean day) {
            long ordinary = (long) deployed - equator - inclined - polar;
            if (ordinary < 0) throw new IllegalArgumentException("More assignments than launches");
            if (!active()) return OrbitalPower.total(deployed, rate);
            int clear = day ? 64 : 16;
            if (rate != clear && rate != clear / 2 && rate != clear / 4) {
                throw new IllegalArgumentException("Inconsistent daylight and downlink rate");
            }
            long direct = ordinary * clear + (long) equator * (day ? Plane.EQUATOR.day : Plane.EQUATOR.night)
                    + (long) inclined * (day ? Plane.INCLINED.day : Plane.INCLINED.night)
                    + (long) polar * (day ? Plane.POLAR.day : Plane.POLAR.night);
            // Only complete, disjoint triples can relay energy through an occultation.
            int sets = Math.min(equator, Math.min(inclined, polar));
            // A complete grid has four phased groups. Opposite arcs restore otherwise unused night downlinks.
            long relay = 40L * sets + (day ? 0L : 192L * (sets / 4));
            return (int) Math.min(Integer.MAX_VALUE, (direct + relay) / (clear / rate));
        }
    }

    private static final class Ticket {
        private final UUID flight;
        private final Plane plane;
        private final long start;
        private long last;
        private int steps;
        private Ticket(UUID flight, Plane plane, long start) {
            this.flight = flight;
            this.plane = plane;
            this.start = last = start;
        }
        private CompoundTag save() {
            var row = new CompoundTag();
            row.putUUID("Flight", flight);
            row.putString("Plane", plane.id());
            row.putLong("Start", start);
            row.putLong("Last", last);
            row.putInt("Steps", steps);
            row.putInt("Paid", paid(steps));
            return row;
        }
    }

    // Admission order is the prefix of the ledger's insertion-ordered launch IDs. There is no second payload pool.
    private final Map<UUID, Ticket> tickets = new LinkedHashMap<>();
    private final EnumMap<Plane, Ticket> active = new EnumMap<>(Plane.class);
    private final int[] done = new int[3];
    private final long[] lastCompletion = {-1, -1, -1};
    private long clock = -1;

    DysonSwarm() { }
    boolean empty() { return tickets.isEmpty(); }
    boolean current(long tick) { return tick >= 0 && tick >= clock; }
    Snapshot snapshot(int deployed) {
        return new Snapshot(deployed, done[0], done[1], done[2],
                pending(Plane.EQUATOR), pending(Plane.INCLINED), pending(Plane.POLAR));
    }
    private int pending(Plane plane) { var ticket = active.get(plane); return ticket == null ? -1 : ticket.steps; }
    int steps(UUID flight, Plane plane) {
        var ticket = tickets.get(flight);
        return ticket != null && ticket.plane == plane ? ticket.steps : -1;
    }

    /** Joining another station's target is explicit. Completion never rolls over to the next satellite. */
    UUID assign(long tick, Set<UUID> launches, Plane plane, boolean simulate) {
        if (!current(tick) || plane == null) return null;
        Ticket previous = active.get(plane);
        if (previous != null) return previous.flight;
        if (tickets.size() >= launches.size()) return null;
        Iterator<UUID> order = launches.iterator();
        for (int i = 0; i < tickets.size(); i++) order.next();
        UUID flight = order.next();
        if (!simulate) {
            Ticket ticket = new Ticket(flight, plane, tick);
            tickets.put(flight, ticket);
            active.put(plane, ticket);
            clock = tick;
        }
        return flight;
    }

    /** The station deducts the returned charge internally, without a callback or an external FE transfer. */
    int advance(long tick, UUID flight, Plane plane, int affordable, boolean simulate) {
        if (!current(tick) || plane == null) return 0;
        var ticket = active.get(plane);
        if (ticket == null || !ticket.flight.equals(flight) || tick <= ticket.last) return 0;
        int cost = nextCost(ticket.steps);
        if (affordable < cost) return 0;
        if (!simulate) {
            ticket.last = clock = tick;
            if (++ticket.steps == STEPS) finish(ticket);
        }
        return cost;
    }

    private void finish(Ticket ticket) {
        active.remove(ticket.plane);
        int index = ticket.plane.ordinal();
        done[index]++;
        lastCompletion[index] = ticket.last;
    }
    private int online(int index, long tick) { return done[index] - (lastCompletion[index] == tick ? 1 : 0); }
    /** A new downlink becomes available next tick, even if the commissioning station was already full. */
    Coverage coverage(long tick) {
        if (!current(tick)) throw new IllegalArgumentException("Cannot predict past assignments");
        if (tickets.isEmpty()) return Coverage.EMPTY;
        return new Coverage(online(0, tick), online(1, tick), online(2, tick));
    }

    /** Reconstruct exactly the old locked frame on load, including a last draw many game days ago. */
    Coverage atSave(long tick, int deployed) {
        int[] counts = new int[3];
        int index = 0;
        for (var ticket : tickets.values()) {
            if (ticket.steps == STEPS && ticket.last < tick) {
                if (index >= deployed) throw new IllegalArgumentException("Unlaunched collector in frame");
                counts[ticket.plane.ordinal()]++;
            }
            index++;
        }
        return new Coverage(counts[0], counts[1], counts[2]);
    }

    CompoundTag save() {
        var out = new CompoundTag();
        out.putInt("Version", 1);
        ListTag orders = new ListTag();
        for (Ticket ticket : tickets.values()) orders.add(ticket.save());
        out.put("Orders", orders);
        return out;
    }
    static DysonSwarm load(CompoundTag raw, Set<UUID> launches) {
        var result = new DysonSwarm();
        ListTag orders = raw.getList("Orders", Tag.TAG_COMPOUND);
        if (orders.isEmpty() || orders.size() > launches.size()) throw new IllegalArgumentException("Invalid flight reservations");
        Iterator<UUID> manifest = launches.iterator();
        long priorStart = -1;
        for (int i = 0; i < orders.size(); ++i) {
            var row = orders.getCompound(i);
            if (!row.hasUUID("Flight")) throw new IllegalArgumentException("Missing guidance target");
            var order = new Ticket(row.getUUID("Flight"), Plane.read(row.getString("Plane")), row.getLong("Start"));
            order.last = row.getLong("Last");
            order.steps = row.getInt("Steps");
            if (!order.flight.equals(manifest.next()) || result.active.containsKey(order.plane)
                    || order.start < 0 || order.start < priorStart || order.start < result.lastCompletion[order.plane.ordinal()]
                    || order.last < order.start || order.steps < 0 || order.steps > STEPS
                    || order.last - order.start < order.steps || order.steps == 0 && order.last != order.start
                    || paid(order.steps) != row.getInt("Paid")) {
                throw new IllegalArgumentException("Invalid satellite or guidance charge");
            }
            priorStart = order.start;
            result.clock = Math.max(result.clock, order.last);
            result.tickets.put(order.flight, order);
            if (order.steps == STEPS) result.finish(order);
            else result.active.put(order.plane, order);
        }
        if (!result.save().equals(raw)) throw new IllegalArgumentException("Unsupported guidance record");
        return result;
    }
}
