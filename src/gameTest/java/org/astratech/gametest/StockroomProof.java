package org.astratech.gametest;

import com.mojang.logging.LogUtils;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.stockroom.PacketBundleItem;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialForms;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.slf4j.Logger;

/** Temporarily pack the entire real survival stock. Only stacks returned by menu clicks go back into stock. */
public final class StockroomProof {
    private static final Logger LOG = LogUtils.getLogger();

    private StockroomProof() { }

    public static void verify(GameTestHelper h, ServerPlayer player, List<ItemStack> store) {
        checkClear(h, player);
        var snapshots = store.stream().map(StockroomProof::saved).toList();
        var groups = new LinkedHashMap<CompoundTag, List<Integer>>();
        var lots = new HashMap<MaterialLot, Long>();
        int packets = 0;
        long mass = 0;
        for (int i = 0; i < store.size(); i++) {
            var stack = store.get(i);
            h.assertTrue(!stack.isEmpty() && !(stack.getItem() instanceof PacketBundleItem), "Unpacked survival stock");
            if (!ImpurityMaterials.isImpurity(stack.getItem())) continue;
            h.assertTrue(stack.getItem() instanceof MaterialForms.BatchItem && stack.getCount() == 1
                    && stack.getMaxStackSize() == 1, "One genuine process packet per occupied slot");
            var ledger = ImpurityMaterials.requireContents(stack);
            add(lots, ledger);
            mass = Math.addExact(mass, ledger.totalMicrograms());
            groups.computeIfAbsent(snapshots.get(i), k -> new ArrayList<>()).add(i);
            packets++;
        }
        int bundles = 0, loose = 0, joins = 0, shifts = 0;
        var compressed = new ArrayList<List<Integer>>();
        for (var entry : groups.entrySet()) {
            var group = entry.getValue();
            var sample = store.get(group.get(0));
            var id = BuiltInRegistries.ITEM.getKey(sample.getItem());
            var unit = ImpurityMaterials.requireContents(sample);
            int slots = 0;
            for (int start = 0; start < group.size(); start += 64) {
                var indices = group.subList(start, Math.min(group.size(), start + 64));
                if (indices.size() == 1) {
                    loose++;
                } else {
                    joins += pack(h, player, store, indices, entry.getKey(), unit);
                    compressed.add(indices);
                    bundles++;
                }
                slots++;
            }
            LOG.info("STOCKROOM_GROUP item={} units={} unit_ug={} packed_slots={} packet_sha256={}",
                    id, group.size(), unit.totalMicrograms(), slots, digest(entry.getKey()));
        }
        var packedLots = new HashMap<MaterialLot, Long>();
        int occupied = 0, packed = 0;
        long packedMass = 0;
        for (var stack : store) {
            if (stack.isEmpty()) continue;
            occupied++;
            MaterialLedger ledger;
            if (stack.getItem() instanceof PacketBundleItem) {
                var contents = PacketBundleItem.contents(stack).orElseThrow();
                packed += contents.units();
                ledger = contents.total();
            } else if (ImpurityMaterials.isImpurity(stack.getItem())) {
                ledger = ImpurityMaterials.requireContents(stack);
            } else continue;
            add(packedLots, ledger);
            packedMass = Math.addExact(packedMass, MaterialProfiles.require(stack).totalMicrograms());
        }
        h.assertTrue(packed > 0 && packed + loose == packets && lots.equals(packedLots) && mass == packedMass
                        && occupied == store.size() - packed + bundles && occupied < store.size(),
                "Whole compacted inventory must preserve its actual mass, lot keys and quantities");
        checkClear(h, player);
        for (var indices : compressed) shifts += unpack(h, player, store, indices, snapshots);
        for (int i = 0; i < store.size(); i++) {
            h.assertTrue(snapshots.get(i).equals(saved(store.get(i))), "Restore the complete NBT in survival slot " + i);
        }
        checkClear(h, player);
        LOG.info("STOCKROOM_PROOF before={} packets={} groups={} packed={} bundles={} loose={} after={} saved={} "
                        + "packet_ug={} joins={} shifts={} restored={}", store.size(), packets, groups.size(), packed,
                bundles, loose, occupied, store.size() - occupied, mass, joins, shifts, store.size());
    }

    private static int pack(GameTestHelper h, ServerPlayer player, List<ItemStack> store,
                            List<Integer> indices, CompoundTag original, MaterialLedger unit) {
        var menu = player.inventoryMenu;
        int joins = 0, consumed = 1;
        var current = store.set(indices.get(0), ItemStack.EMPTY);
        while (consumed < indices.size()) {
            checkClear(h, player);
            menu.getSlot(1).set(current);
            for (int cell = 2; cell <= 4 && consumed < indices.size(); cell++) {
                menu.getSlot(cell).set(store.set(indices.get(consumed++), ItemStack.EMPTY));
            }
            current = pickup(h, player, 0);
            var state = PacketBundleItem.contents(current).orElseThrow();
            h.assertTrue(state.units() == consumed && state.total().equals(unit.times(consumed))
                    && original.equals(saved(state.packet())), "Paid bundle of " + consumed + " exact packets");
            joins++;
        }
        checkClear(h, player);
        store.set(indices.get(0), current);
        return joins;
    }

    private static int unpack(GameTestHelper h, ServerPlayer player, List<ItemStack> store,
                              List<Integer> indices, List<CompoundTag> originals) {
        checkClear(h, player);
        var menu = player.inventoryMenu;
        var inventory = player.getInventory();
        var current = store.set(indices.get(0), ItemStack.EMPTY);
        menu.getSlot(4).set(current);
        int returned = 0, shifts = 0;
        while (returned < indices.size() - 1) {
            int n = Math.min(36, indices.size() - 1 - returned);
            menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
            shifts++;
            int received = 0;
            for (int i = 0; i < 36; i++) {
                if (inventory.getItem(i).isEmpty()) continue;
                h.assertTrue(received < n, "No additional packet on shift-click");
                restore(h, store, originals, indices.get(returned++), inventory.removeItemNoUpdate(i));
                received++;
            }
            h.assertTrue(received == n && inventory.isEmpty() && menu.getCarried().isEmpty(),
                    "Shift-click fills exactly the free slots or stops at the final loose packet");
        }
        h.assertTrue(!menu.getSlot(0).hasItem(), "Single loose packet is no longer a recipe");
        restore(h, store, originals, indices.get(returned), pickup(h, player, 4));
        checkClear(h, player);
        return shifts;
    }

    private static void restore(GameTestHelper h, List<ItemStack> store, List<CompoundTag> originals, int i, ItemStack stack) {
        h.assertTrue(store.get(i).isEmpty() && originals.get(i).equals(saved(stack)), "Restore a unique material slot " + i);
        store.set(i, stack);
    }

    private static ItemStack pickup(GameTestHelper h, ServerPlayer player, int cell) {
        var menu = player.inventoryMenu;
        h.assertTrue(menu.getCarried().isEmpty() && menu.getSlot(cell).hasItem(), "One available grid result");
        menu.clicked(cell, 0, ClickType.PICKUP, player);
        var item = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        h.assertTrue(!item.isEmpty() && item.getCount() == 1 && item.getMaxStackSize() == 1, "One legal carried stack");
        return item;
    }

    private static void checkClear(GameTestHelper h, ServerPlayer player) {
        var menu = player.inventoryMenu;
        h.assertTrue(menu == player.containerMenu && player.getInventory().isEmpty() && menu.getCarried().isEmpty(),
                "No pending transfer");
        for (int i = 0; i <= 4; i++) h.assertTrue(!menu.getSlot(i).hasItem(), "Empty 2x2 menu including output");
    }

    private static void add(Map<MaterialLot, Long> out, MaterialLedger ledger) {
        ledger.amountsMicrograms().forEach((lot, ug) -> out.merge(lot, ug, Math::addExact));
    }

    private static CompoundTag saved(ItemStack stack) { return stack.save(new CompoundTag()); }

    private static String digest(CompoundTag saved) {
        try {
            byte[] bytes = saved.toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
