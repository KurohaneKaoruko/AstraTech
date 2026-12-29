package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.engineering.RecoveredCopperCastingProcess;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class HearthRemeltGameTests {
    private static final BlockPos SITE = new BlockPos(3, 3, 3);
    private static final List<HearthRemelt.Metal> METALS = List.of(HearthRemelt.Metal.COPPER, HearthRemelt.Metal.TIN, HearthRemelt.Metal.BRONZE);
    private static ItemStack packet(MaterialLedger ledger) { return ImpurityMaterials.create(ledger); }
    private static ItemStack grit() { return packet(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand()); }

    private static ItemStack source(HearthRemelt.Metal metal) {
        if (metal == HearthRemelt.Metal.COPPER) {
            var rock = MineralDeposits.deposits().stream().filter(d -> d.key().equals("cuprite")).findFirst().orElseThrow();
            var load = HearthCopper.load(rock.stack().copyWithCount(HearthCopper.count(rock)));
            var sorted = HearthCopper.sort(packet(load.broken()));
            var melt = HearthCopper.melt(packet(sorted.concentrate()), packet(HearthCopper.REDUCTANT),
                    packet(HearthCopper.FLUE), packet(HearthCopper.ASH));
            return packet(RecoveredCopperCastingProcess.prepare(packet(melt.metal())).remainder());
        }
        if (metal == HearthRemelt.Metal.TIN) {
            var heat = HearthBronze.reduce(TinBeneficiationMaterials.concentratePacket(), packet(HearthCopper.REDUCTANT),
                    packet(HearthCopper.FLUE), packet(HearthCopper.ASH));
            return HearthBronze.cast(false, packet(heat.liquid()), packet(heat.carbon()), packet(heat.gas()),
                    packet(HearthCopper.ASH), packet(heat.oxide())).heel();
        }
        var alloy = HearthBronze.alloy(new ItemStack(Items.COPPER_INGOT), new ItemStack(TinBronzeContent.TIN_INGOT.get()));
        var heel = HearthBronze.cast(true, packet(alloy), packet(HearthCopper.REDUCTANT), packet(HearthCopper.FLUE),
                packet(HearthCopper.ASH), ItemStack.EMPTY).heel();
        return packet(ImpurityMaterials.mergeContents(List.of(heel.copy(), heel.copy(), heel.copy())));
    }

    private static PotteryHearthEntity place(GameTestHelper h) {
        h.setBlock(SITE.below(2), Blocks.STONE);
        h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE, PrimitiveStartContent.HEARTH.get());
        return (PotteryHearthEntity) h.getLevel().getBlockEntity(h.absolutePos(SITE));
    }

    private static NonNullList<ItemStack> slots(CompoundTag tag) {
        var slots = NonNullList.withSize(9, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, slots);
        return slots;
    }

    private static CompoundTag mould(PotteryHearthEntity hearth, boolean paid) {
        var charge = HearthRemelt.prepare(source(HearthRemelt.Metal.COPPER));
        var slots = NonNullList.withSize(9, ItemStack.EMPTY);
        slots.set(0, new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()));
        slots.set(1, grit()); slots.set(2, charge.cold()); slots.set(3, charge.hot());
        if (paid) { slots.set(4, packet(HearthCopper.FLUE)); slots.set(5, packet(HearthCopper.REDUCTANT)); slots.set(6, packet(HearthCopper.ASH)); }
        var tag = hearth.saveWithoutMetadata();
        tag.putString("Hearth", paid ? "SMELT" : "MOULD");
        tag.putString("RemeltMetal", "COPPER");
        tag.putInt("Progress", 0); tag.putInt("Draft", paid ? 60 : 0);
        tag.putLong("LastUse", Long.MIN_VALUE); tag.putLong("LastTick", Long.MIN_VALUE);
        ContainerHelper.saveAllItems(tag, slots);
        return tag;
    }

    private static MaterialComposition sum(List<ItemStack> items) {
        var sum = MaterialComposition.ZERO;
        for (var item : items) if (!item.isEmpty()) sum = sum.plus(MaterialProfiles.require(item).times(item.getCount()));
        return sum;
    }

    @GameTest(template = "empty")
    public static void everyOreHeelHasAConservingConsumerAndExactLastCut(GameTestHelper h) {
        for (var metal : METALS) {
            var original = source(metal);
            var before = original.copy();
            h.assertTrue(HearthRemelt.prepare(original) != null, "Valid produced heel must prepare " + metal
                    + " recognized=" + HearthRemelt.metal(original) + " contents=" + HearthCopper.read(original));
            var remaining = original;
            var products = MaterialLedger.EMPTY;
            int passes = 0;
            while (true) {
                var charge = HearthRemelt.prepare(remaining);
                if (charge == null) break;
                var again = HearthRemelt.prepare(remaining);
                h.assertTrue(ItemStack.matches(charge.hot(), again.hot()) && ItemStack.matches(charge.cold(), again.cold()), "Simulation is deterministic");
                var product = HearthRemelt.cast(metal, charge.hot());
                h.assertTrue(product != null && HearthCopper.read(charge.hot()).plus(HearthCopper.read(charge.cold()))
                        .equals(HearthCopper.read(remaining)), "Retain the entire original lot");
                products = products.plus(MaterialStackPacking.readCanonicalStack(product));
                remaining = charge.cold(); passes++;
                h.assertTrue(passes < 1000, "Every pass consumes a positive casting charge");
            }
            h.assertTrue(products.plus(HearthCopper.read(remaining)).equals(HearthCopper.read(original))
                    && ItemStack.matches(original, before) && passes > 0, "All ingots, blanks and the final cold heel close for " + metal);
            var first = HearthRemelt.prepare(original);
            var exact = HearthRemelt.prepare(packet(MaterialStackPacking.readCanonicalStack(
                    HearthRemelt.cast(metal, first.hot()).copyWithCount(1))));
            h.assertTrue(exact != null && exact.cold().isEmpty(), "No empty packet on an exact final cut");
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void rejectOxideLooseMixtureShortBatchAndExtraData(GameTestHelper h) {
        var cu = source(HearthRemelt.Metal.COPPER);
        var sn = source(HearthRemelt.Metal.TIN);
        var mixed = packet(HearthCopper.read(cu).plus(HearthCopper.read(sn)));
        var shortBatch = packet(HearthCopper.read(cu).partition(MaterialProfiles.COPPER_INGOT_MICROGRAMS - 1).portion());
        for (var bad : List.of(TinBeneficiationMaterials.concentratePacket(), mixed, shortBatch, cu.copyWithCount(2),
                new ItemStack(Items.COPPER_INGOT), packet(HearthCopper.ASH))) {
            var before = bad.copy();
            h.assertTrue(HearthRemelt.prepare(bad) == null && ItemStack.matches(bad, before), "Reject without consuming " + bad);
        }
        cu.getOrCreateTag().putBoolean("extra", true);
        h.assertTrue(HearthRemelt.prepare(cu) == null, "Do not strip extra data");
        h.assertTrue(HearthRemelt.cast(HearthRemelt.Metal.COPPER, sn) == null, "No identity substitution");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void blockedReservationNeverPaysFuelOrDestroysTheBlocker(GameTestHelper h) {
        var hearth = place(h);
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            for (int index : List.of(4, 5, 6, 7, 8)) {
                var tag = mould(hearth, false); var items = slots(tag); items.set(index, new ItemStack(Items.FLINT));
                ContainerHelper.saveAllItems(tag, items); hearth.load(tag);
                var fuel = new ItemStack(Items.CHARCOAL, 2); player.setItemInHand(InteractionHand.MAIN_HAND, fuel);
                hearth.interact(player); hearth.tick();
                h.assertTrue(fuel.getCount() == 2 && hearth.saveWithoutMetadata().getInt("Progress") == 0
                        && slots(hearth.saveWithoutMetadata()).get(index).is(Items.FLINT), "Keep reservation and fuel at slot " + index);
                h.assertTrue(hearth.drain().size() == 5, "Recover cold metal, charge, pot, grit and blocker");
            }
            hearth.load(mould(hearth, false));
            var oversized = new ItemStack(Items.CHARCOAL, 65);
            player.setItemInHand(InteractionHand.MAIN_HAND, oversized); hearth.interact(player);
            h.assertTrue(oversized.getCount() == 65 && hearth.saveWithoutMetadata().getString("Hearth").equals("MOULD"),
                    "Reject an oversized fuel stack without consuming it");
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedHeatHeadersAreRecoverOnlyWithOriginalLots(GameTestHelper h) {
        var hearth = place(h);
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            for (int fault = 0; fault < 7; fault++) {
                var tag = mould(hearth, true);
                switch (fault) {
                    case 0 -> tag.putString("RemeltMetal", "unknown");
                    case 1 -> tag.remove("LastTick");
                    case 2 -> tag.putInt("Progress", HearthRemelt.HEAT + 1);
                    case 3 -> tag.putInt("Draft", 61);
                    case 4 -> tag.putInt("Progress", -1);
                    case 5 -> { var items = slots(tag); items.set(4, packet(HearthCopper.REDUCTANT)); ContainerHelper.saveAllItems(tag, items); }
                    case 6 -> tag.putString("Hearth", "ALLOY_FIRE");
                }
                var expected = slots(tag).stream().filter(s -> !s.isEmpty()).map(ItemStack::copy).toList();
                hearth.load(tag); player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get()));
                hearth.interact(player); hearth.tick();
                h.assertTrue(hearth.saveWithoutMetadata().getString("RemeltMetal").equals("RECOVER"), "Invalid heat must be recover-only " + fault);
                h.assertTrue(sum(hearth.drain()).equals(sum(expected)), "Return every lot from invalid state");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void missingFireVentAndDisabledRuleFreezeAPaidRun(GameTestHelper h) {
        var hearth = place(h); var tag = mould(hearth, true); hearth.load(tag);
        h.setBlock(SITE.above(), Blocks.STONE); hearth.tick();
        h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == 0 && hearth.saveWithoutMetadata().getInt("Draft") == 60, "Blocked vent preserves paid progress");
        h.setBlock(SITE.above(), Blocks.AIR);
        h.setBlock(SITE.below(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false)); hearth.tick();
        h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == 0, "No heat without fire");
        h.setBlock(SITE.below(), Blocks.CAMPFIRE); hearth.tick();
        int progress = PrimitiveStartConfig.enabled() ? 1 : 0;
        h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == progress, "Opening rule controls the paid process");
        var snapshot = hearth.saveWithoutMetadata(); hearth.load(snapshot.copy()); hearth.tick();
        h.assertTrue(hearth.saveWithoutMetadata().equals(snapshot), "Same-tick reload does not spend draft twice");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void paidTeardownReturnsBothMetalPortionsAndAllCombustionLotsOnce(GameTestHelper h) {
        var hearth = place(h); var saved = mould(hearth, true); hearth.load(saved);
        var expected = sum(slots(saved).stream().toList());
        h.setBlock(SITE, Blocks.AIR);
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(SITE)).inflate(.5)).stream().map(ItemEntity::getItem).toList();
        h.assertTrue(sum(drops).equals(expected) && drops.size() == 7 && hearth.drain().isEmpty()
                && drops.stream().noneMatch(s -> s.is(Items.CHARCOAL) || s.is(Items.COPPER_INGOT)), "No fuel refund, ingot invention or lost cold heel");
        try (var group = new GameTestPlayers(h)) { h.assertTrue(!hearth.interact(group.create()), "Detached entity cannot be used"); }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 1460, batch = "primitive_remelt_route")
    public static void realThreeMetalHeatsThenWorkAndMineWithAReclaimedBronzePickOrDisabled(GameTestHelper h) {
        var hearth = place(h); var pos = h.absolutePos(SITE);
        var group = new GameTestPlayers(h); var player = group.create(); var inv = player.getInventory();
        player.teleportTo(h.getLevel(), pos.getX() + .5, pos.getY(), pos.getZ() + 2.5, 180, 25);
        if (!PrimitiveStartConfig.enabled()) {
            try (group) {
                for (var metal : METALS) {
                    var feed = source(metal); var before = feed.copy(); player.setItemInHand(InteractionHand.MAIN_HAND, feed);
                    h.assertTrue(!hearth.interact(player) && ItemStack.matches(feed, before), "Disabled intake preserves " + metal);
                }
                var tag = mould(hearth, true); hearth.load(tag);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); hearth.interact(player);
                h.assertTrue(sum(inv.items).equals(sum(slots(tag).stream().toList())) && hearth.drain().isEmpty(), "Disabled paid batch remains recoverable");
            }
            h.succeed(); return;
        }
        class Route {
            void at(int tick, Runnable work) { h.runAfterDelay(tick, () -> { try { work.run(); } catch (Error | RuntimeException failure) { group.close(); throw failure; } }); }
            void use(ItemStack held) {
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), held, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)).consumesAction(), "Real server use");
            }
            void check(String name) { h.assertTrue(hearth.saveWithoutMetadata().getString("Hearth").equals(name), "Expected " + name + " got " + hearth.saveWithoutMetadata()); }
        }
        var r = new Route(); var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
        for (int i = 0; i < METALS.size(); i++) {
            var metal = METALS.get(i); int start = i * 450; var input = source(metal); var fuel = new ItemStack(Items.CHARCOAL, 2);
            String liquid = metal == HearthRemelt.Metal.COPPER ? "LIQUID" : metal == HearthRemelt.Metal.TIN ? "TIN_LIQUID" : "ALLOY_LIQUID";
            String ready = metal == HearthRemelt.Metal.COPPER ? "CAST" : metal == HearthRemelt.Metal.TIN ? "TIN_CAST" : "ALLOY_CAST";
            var original = HearthCopper.read(input);
            r.at(start + 1, () -> { r.use(input); h.assertTrue(input.isEmpty(), "Consume one packet"); });
            r.at(start + 3, () -> r.use(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get())));
            r.at(start + 5, () -> r.use(grit()));
            r.at(start + 7, () -> { r.use(fuel); h.assertTrue(fuel.getCount() == 1, "Pay one charcoal"); });
            r.at(start + 9, () -> { r.use(fuel); h.assertTrue(fuel.getCount() == 1, "No second heat charge"); });
            for (int time : List.of(11, 115, 185, 255)) r.at(start + time, () -> r.use(tube));
            r.at(start + 32, () -> {
                hearth.tick(); var snapshot = hearth.saveWithoutMetadata(); hearth.load(snapshot.copy()); hearth.tick();
                h.assertTrue(snapshot.equals(hearth.saveWithoutMetadata()), "Same-tick tick after reload");
                h.setBlock(SITE.below(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
            });
            r.at(start + 62, () -> h.setBlock(SITE.below(), Blocks.CAMPFIRE));
            r.at(start + 325, () -> { r.check(liquid); hearth.load(hearth.saveWithoutMetadata()); r.use(new ItemStack(Items.STICK)); });
            r.at(start + 433, () -> {
                r.check(ready);
                var outputs = slots(hearth.saveWithoutMetadata()).stream().toList();
                var expected = original.plus(HearthCopper.AIR).elementalComposition().plus(MaterialProfiles.require(new ItemStack(Items.CHARCOAL)))
                        .plus(MaterialProfiles.require(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()))).plus(HearthCopper.read(grit()).elementalComposition());
                h.assertTrue(sum(outputs).equals(expected), "Actual hot/cold lots, reused mould, air and all paid combustion residues close for " + metal);
                for (int slot = 0; slot < inv.items.size(); slot++) inv.items.set(slot, new ItemStack(Items.COBBLESTONE, 64));
                r.use(ItemStack.EMPTY);
                r.check(ready);
                h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1)).isEmpty(), "Full inventory leaves the entire batch in the hearth");
            });
            r.at(start + 435, () -> {
                for (int slot = 0; slot < inv.items.size(); slot++) inv.items.set(slot, ItemStack.EMPTY);
                r.use(ItemStack.EMPTY); r.check("EMPTY");
                var product = metal == HearthRemelt.Metal.COPPER ? Items.COPPER_INGOT : metal == HearthRemelt.Metal.TIN
                        ? TinBronzeContent.TIN_INGOT.get() : TinBronzeContent.BRONZE_ROD_BLANK.get();
                h.assertTrue(inv.countItem(product) == 1, "Collect the real casting product");
                if (metal != HearthRemelt.Metal.BRONZE) for (int slot = 0; slot < inv.items.size(); slot++) inv.items.set(slot, ItemStack.EMPTY);
            });
        }
        var hammer = new ItemStack(PrimitiveStartContent.COPPER_HAMMER.get());
        r.at(1337, () -> { int slot = inv.findSlotMatchingItem(new ItemStack(TinBronzeContent.BRONZE_ROD_BLANK.get())); r.use(inv.removeItemNoUpdate(slot)); });
        for (int tick : List.of(1339, 1341, 1343)) r.at(tick, () -> r.use(hammer));
        r.at(1345, () -> r.use(ItemStack.EMPTY));
        r.at(1347, () -> {
            try (group) {
                int slot = inv.findSlotMatchingItem(new ItemStack(TinBronzeContent.BRONZE_ROD.get()));
                h.assertTrue(slot >= 0, "The remelted blank is actually workable");
                var menu = player.inventoryMenu; menu.getSlot(1).set(inv.removeItemNoUpdate(slot));
                menu.getSlot(2).set(new ItemStack(PrimitiveStartContent.PLANT_CORD.get())); menu.getSlot(4).set(new ItemStack(Items.STICK));
                menu.clicked(0, 0, ClickType.PICKUP, player); var pick = menu.getCarried(); menu.setCarried(ItemStack.EMPTY);
                h.assertTrue(pick.is(PrimitiveStartContent.BRONZE_PICK.get()), "Craft the reclaimed bronze into a real consumer");
                player.setItemInHand(InteractionHand.MAIN_HAND, pick); var mine = SITE.west(); h.setBlock(mine, Blocks.GOLD_ORE);
                h.assertTrue(player.gameMode.destroyBlock(h.absolutePos(mine)) && pick.getDamageValue() == 1
                        && h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(mine)), e -> e.getItem().is(Items.RAW_GOLD)).size() == 1, "Reclaimed bronze pick mines gold and takes wear");
            }
            h.succeed();
        });
    }
}
