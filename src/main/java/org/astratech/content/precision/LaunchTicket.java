package org.astratech.content.precision;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.astratech.content.orbital.LaunchProcess;
import org.astratech.content.orbital.OrbitalLedger;

/** A flight follows the paid charge across controller moves and the two independently saved records. */
final class LaunchTicket {
    private final UUID order;
    private final ItemStack satellite;
    private OrbitalLedger confirmed;

    private LaunchTicket(UUID order, List<ItemStack> charge) {
        this.order = order;
        satellite = LaunchProcess.payload(charge);
        if (satellite.isEmpty() || order.version() != 4 || order.variant() != 2)
            throw new IllegalArgumentException("Invalid satellite order");
    }

    static LaunchTicket issue(List<ItemStack> charge) { return new LaunchTicket(UUID.randomUUID(), charge); }
    static LaunchTicket restore(CompoundTag ticket, List<ItemStack> charge) {
        return new LaunchTicket(ticket.getUUID("Order"), charge);
    }
    UUID id() { return order; }

    private static OrbitalLedger home(ServerLevel level) {
        ServerLevel overworld = level.getServer().overworld();
        return OrbitalLedger.supported(overworld) ? OrbitalLedger.get(overworld) : null;
    }

    /** A chunk may still contain a paid charge after the corresponding deployment was already saved. */
    boolean mayCancel(ServerLevel level) {
        var ledger = home(level);
        return ledger != null && !ledger.quarantined() && !ledger.contains(order);
    }

    /** Only a fully verified receipt can repair a world save behind the chunk. Queries never deploy. */
    boolean consistent(Level level, boolean completed, boolean repair) {
        if (!(level instanceof ServerLevel server)) return true;
        var ledger = home(server);
        if (ledger == null || ledger.quarantined()) return false;
        if (confirmed == ledger) return true;
        if (ledger.contains(order)) {
            if (!ledger.matches(order, satellite)) return false;
            confirmed = ledger;
            return true;
        }
        if (!completed) return true;
        return repair && OrbitalLedger.supported(server) && ledger.deploy(order, satellite, true) && register(ledger);
    }

    /** Validate the world and the exact payload immediately before committing the private inventory. */
    OrbitalLedger preflight(ServerLevel level) {
        if (!OrbitalLedger.supported(level)) return null;
        var ledger = OrbitalLedger.get(level);
        return ledger.matches(order, satellite) || ledger.deploy(order, satellite, true) ? ledger : null;
    }

    boolean register(OrbitalLedger ledger) {
        if (!ledger.matches(order, satellite) && !ledger.deploy(order, satellite, false)) return false;
        confirmed = ledger;
        return true;
    }
}
