package org.astratech.content.stockroom;

import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.stockroom.PacketBundleItem.Contents;

/** Pure one-packet operations. Storage never samples lots or converts them to standard units. */
public final class ParcelOperation {
    private ParcelOperation() { }

    public record Step(ItemStack retained, ItemStack output) { }

    public static boolean acceptsLoose(ItemStack item) {
        var unit = PacketBundleItem.read(item).orElse(null);
        return unit != null && unit.units() == 1 && unit.total().totalMicrograms() <= Long.MAX_VALUE / 2;
    }

    /** Compare the full packet and payload. Callers must validate the incoming loose packet first. */
    public static boolean matches(ItemStack item, ItemStack queued) {
        return ItemStack.matches(item, queued) && item.save(new CompoundTag()).equals(queued.save(new CompoundTag()));
    }

    public static int size(ItemStack item) {
        return item.isEmpty() ? 0 : PacketBundleItem.read(item).map(Contents::units).orElse(-1);
    }

    public static boolean matchesRetained(ItemStack item, ItemStack retained) {
        return retained.isEmpty() || PacketBundleItem.read(retained).filter(c -> c.units() < PacketBundleItem.CAPACITY
                && matches(item, c.packet())).isPresent();
    }

    /** Move exactly one incoming loose packet to the paid bundle. Never admit whole bundles here. */
    public static Optional<Step> bind(ItemStack retained, ItemStack item) {
        try {
            var incoming = PacketBundleItem.read(item).orElseThrow();
            if (incoming.units() != 1 || incoming.total().totalMicrograms() > Long.MAX_VALUE / 2) return Optional.empty();
            var next = incoming;
            if (!retained.isEmpty()) {
                var held = PacketBundleItem.read(retained).orElseThrow();
                if (!held.samePacket(incoming) || held.units() >= PacketBundleItem.CAPACITY) return Optional.empty();
                next = held.withUnits(held.units() + 1);
                if (!next.total().equals(held.total().plus(incoming.total()))) return Optional.empty();
            }
            // Seal early if another copy would overflow the integer microgram ledger.
            boolean seal = next.units() == PacketBundleItem.CAPACITY
                    || next.total().totalMicrograms() > Long.MAX_VALUE - incoming.total().totalMicrograms();
            return Optional.of(seal ? new Step(ItemStack.EMPTY, next.stack()) : new Step(next.stack(), ItemStack.EMPTY));
        } catch (ArithmeticException | IllegalArgumentException | java.util.NoSuchElementException invalid) {
            return Optional.empty();
        }
    }

    /** An external supply must be a real bundle. Only its in-machine balance can become a loose last packet. */
    public static Optional<Step> unbind(ItemStack source, boolean internal) {
        try {
            var held = PacketBundleItem.read(source).orElseThrow();
            if (held.units() == 1) return internal ? Optional.of(new Step(ItemStack.EMPTY, held.packet())) : Optional.empty();
            var left = held.withUnits(held.units() - 1);
            if (!left.total().plus(held.unit()).equals(held.total())) return Optional.empty();
            return Optional.of(new Step(left.stack(), held.packet()));
        } catch (ArithmeticException | IllegalArgumentException | java.util.NoSuchElementException invalid) {
            return Optional.empty();
        }
    }
}
