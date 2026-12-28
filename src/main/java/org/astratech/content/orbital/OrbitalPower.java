package org.astratech.content.orbital;

import java.util.Map;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** One global FE budget, per-site usage and next-tick demand. Contains no world or machine references. */
final class OrbitalPower {
    static final int RECEIVER_LIMIT = 256;
    private static final int DAY = 64, NIGHT = 16;
    private Frame current;

    /** Input is celestial time. The budget clock is always the separate, monotone game time. */
    static int rate(long dayTime, boolean rain, boolean thunder) {
        int clear = Math.floorMod(dayTime, 24_000L) < 12_000L ? DAY : NIGHT;
        return clear / (thunder ? 4 : rain ? 2 : 1);
    }

    static int total(int stars, int rate) {
        return (int) Math.min(Integer.MAX_VALUE, (long) stars * rate);
    }

    boolean current(long now) { return now >= 0 && (current == null || now >= current.tick); }

    int capacity(long now, int stars, int rate) {
        return capacity(now, stars, rate, DysonSwarm.Coverage.EMPTY, false);
    }
    int capacity(long now, int stars, int rate, DysonSwarm.Coverage formation, boolean day) {
        if (!current(now)) return 0;
        return current != null && now == current.tick ? current.capacity : formation.budget(stars, rate, day);
    }

    int delivered(long now) {
        return current != null && current.tick == now ? current.spent : 0;
    }

    int receive(long now, int stars, int rate, long site, int maximum, boolean simulate) {
        return receive(now, stars, rate, site, maximum, simulate, DysonSwarm.Coverage.EMPTY, false);
    }

    int receive(long now, int stars, int rate, long site, int maximum, boolean simulate,
                DysonSwarm.Coverage formation, boolean day) {
        if (maximum <= 0 || stars <= 0 || !current(now)) return 0;
        Frame frame = current;
        if (frame == null || frame.tick < now) {
            frame = new Frame(now, stars, rate, formation, day);
            if (current != null && current.tick == now - 1) frame.allocate(current.sites);
            if (!simulate) current = frame;
        }
        return frame.take(site, maximum, simulate);
    }

    /** Disconnecting frees a reservation immediately, but never restores the energy already delivered. */
    boolean disconnect(long site) {
        if (current == null) return false;
        Port port = current.sites.get(site);
        if (port == null || port.reserved == 0 && port.demand == 0) return false;
        current.held -= port.remaining();
        if (port.used == 0) current.sites.remove(site);
        else current.sites.put(site, new Port(0, port.used, 0));
        return true;
    }

    private record Port(int reserved, int used, int demand) {
        Port {
            if (reserved < 0 || used < 0 || demand < 0 || reserved > RECEIVER_LIMIT || used > RECEIVER_LIMIT
                    || demand > RECEIVER_LIMIT || demand != 0 && demand < used
                    || reserved == 0 && used == 0 && demand == 0) throw new IllegalArgumentException("Invalid downlink quota");
        }
        int remaining() { return Math.max(0, reserved - used); }
    }

    private static final class Frame {
        private final long tick;
        private final int stars, rate, capacity;
        private final DysonSwarm.Coverage formation;
        private final boolean daylight;
        private final Map<Long, Port> sites = new TreeMap<>();
        private int spent, held;

        private Frame(long tick, int stars, int rate, DysonSwarm.Coverage formation, boolean daylight) {
            if (tick < 0 || stars < 1 || (rate != 4 && rate != 8 && rate != 16 && rate != 32 && rate != 64)) {
                throw new IllegalArgumentException("Invalid orbital power frame");
            }
            this.tick = tick;
            this.stars = stars;
            this.rate = rate;
            this.formation = formation;
            this.daylight = daylight;
            this.capacity = formation.budget(stars, rate, daylight);
        }

        /** Max-min allocation capped by actual demand. Rotate the indivisible FE among unsatisfied sites. */
        private void allocate(Map<Long, Port> previous) {
            int low = 0, high = RECEIVER_LIMIT;
            while (low < high) {
                int mid = (low + high + 1) / 2;
                long cost = 0;
                for (Port port : previous.values()) cost += Math.min(mid, port.demand);
                if (cost <= capacity) low = mid;
                else high = mid - 1;
            }
            int rest = capacity, eligible = 0;
            for (Port port : previous.values()) {
                rest -= Math.min(low, port.demand);
                if (port.demand > low) eligible++;
            }
            int first = eligible == 0 ? 0 : Math.floorMod(tick, eligible);
            int rank = 0;
            for (var entry : previous.entrySet()) {
                int demand = entry.getValue().demand;
                int share = Math.min(low, demand);
                if (demand > low && Math.floorMod(rank++ - first, eligible) < rest) share++;
                if (share > 0) {
                    sites.put(entry.getKey(), new Port(share, 0, 0));
                    held += share;
                }
            }
        }

        private int take(long site, int maximum, boolean simulate) {
            Port port = sites.get(site);
            int used = port == null ? 0 : port.used;
            int request = Math.min(maximum, RECEIVER_LIMIT - used);
            if (request <= 0) return 0;
            int remainder = port == null ? 0 : port.remaining();
            int amount = Math.min(request, capacity - spent - held + remainder);
            if (!simulate) {
                // A zero grant is still positive demand. It must participate in the next rotation.
                int demand = Math.max(used + request, port == null ? 0 : port.demand);
                sites.put(site, new Port(port == null ? 0 : port.reserved, used + amount, demand));
                held -= Math.min(amount, remainder);
                spent += amount;
            }
            return amount;
        }

        private CompoundTag save() {
            CompoundTag out = new CompoundTag();
            out.putLong("Tick", tick);
            out.putInt("Deployed", stars);
            out.putInt("Rate", rate);
            if (formation.active()) {
                out.putBoolean("Daylight", daylight);
                out.putInt("Budget", capacity);
                out.putIntArray("Formation", new int[]{formation.equator(), formation.inclined(), formation.polar()});
            }
            out.putInt("Delivered", spent);
            out.putInt("Reserved", held);
            ListTag entries = new ListTag();
            sites.forEach((position, port) -> {
                CompoundTag item = new CompoundTag();
                item.putLong("Position", position);
                item.putInt("Share", port.reserved);
                item.putInt("Used", port.used);
                item.putInt("Demand", port.demand);
                entries.add(item);
            });
            out.put("Sites", entries);
            return out;
        }
    }

    CompoundTag save() { return current == null ? new CompoundTag() : current.save(); }

    static OrbitalPower load(CompoundTag raw, int deployed) {
        return load(raw, deployed, new DysonSwarm());
    }

    static OrbitalPower load(CompoundTag raw, int deployed, DysonSwarm swarm) {
        OrbitalPower restored = new OrbitalPower();
        if (raw.isEmpty()) return restored;
        long tick = raw.getLong("Tick");
        int active = raw.getInt("Deployed");
        Frame frame = new Frame(tick, active, raw.getInt("Rate"), swarm.atSave(tick, active), raw.getBoolean("Daylight"));
        if (frame.stars > deployed) throw new IllegalArgumentException("Power precedes launch");
        ListTag sites = raw.getList("Sites", Tag.TAG_COMPOUND);
        for (int i = 0; i < sites.size(); i++) {
            var row = sites.getCompound(i);
            var port = new Port(row.getInt("Share"), row.getInt("Used"), row.getInt("Demand"));
            if (frame.sites.putIfAbsent(row.getLong("Position"), port) != null) {
                throw new IllegalArgumentException("Duplicate receiver");
            }
            frame.spent = Math.addExact(frame.spent, port.used);
            frame.held = Math.addExact(frame.held, port.remaining());
        }
        if ((long) frame.spent + frame.held > frame.capacity || !frame.save().equals(raw)) {
            throw new IllegalArgumentException("Inconsistent orbital power account");
        }
        restored.current = frame;
        return restored;
    }
}
