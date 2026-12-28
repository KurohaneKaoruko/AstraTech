package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SpongeConsolidationGameTests {
    private static final BlockPos SITE = new BlockPos(3, 3, 3);
    private static final long UNIT = MaterialProfiles.IRON_INGOT_MICROGRAMS;
    private static ItemStack packet(MaterialLedger batch) { return ImpurityMaterials.create(batch); }
    private static ItemStack sponge(long mass) { return packet(MaterialLedger.of(SteelMaterials.reducedIronLot(), mass)); }
    private static BloomeryEntity place(GameTestHelper h) {
        h.setBlock(SITE.below(2), Blocks.STONE);
        h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE, PrimitiveStartContent.BLOOMERY.get());
        return (BloomeryEntity) h.getLevel().getBlockEntity(h.absolutePos(SITE));
    }
    private static NonNullList<ItemStack> slots(BloomeryEntity furnace) {
        var slots = NonNullList.withSize(8, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(furnace.saveWithoutMetadata(), slots);
        return slots;
    }
    private static CompoundTag state(String stage, long mass, boolean paid) {
        var slots = NonNullList.withSize(8, ItemStack.EMPTY);
        slots.set(0, sponge(mass));
        if (paid) {
            slots.set(2, packet(HearthCopper.REDUCTANT));
            slots.set(3, packet(HearthCopper.FLUE));
            slots.set(4, packet(HearthCopper.ASH));
        }
        var tag = new CompoundTag();tag.putString("Stage", stage);
        ContainerHelper.saveAllItems(tag, slots);return tag;
    }
    private static void use(BloomeryEntity f, net.minecraft.server.level.ServerPlayer p, ItemStack held) {
        p.setItemInHand(InteractionHand.MAIN_HAND, held);f.interact(p);
    }

    @GameTest(template = "empty")
    public static void exhaustActualOreHeelWithoutLosingOneMicrogram(GameTestHelper h) {
        var sorted = BloomeryProcess.sort(packet(SteelMaterials.source().childLedger(1)));
        var heat = BloomeryProcess.reduce(packet(sorted.concentrate()), packet(BloomeryProcess.REDUCTANT),
                packet(BloomeryProcess.FLUE), packet(BloomeryProcess.ASH));
        var bloom = packet(heat.bloom());var slag = ItemStack.EMPTY;
        for (int i = 0; i < BloomeryProcess.BLOWS; i++) {
            var hit = BloomeryProcess.hammer(bloom, slag, i);
            h.assertTrue(hit != null, "Actual reduced bloom strike " + i);
            bloom = packet(hit.bloom());slag = packet(hit.slag());
        }
        var starting = HearthCopper.read(bloom);
        var batch = bloom;int ingots = 0;
        while (BloomeryProcess.sponge(batch)) {
            var before = batch.save(new CompoundTag());
            var cut = BloomeryProcess.consolidate(batch);
            h.assertTrue(cut != null && ItemStack.matches(cut.ingot(), new ItemStack(Items.IRON_INGOT))
                    && batch.save(new CompoundTag()).equals(before), "Preview is non-mutating and yields one bar");
            h.assertTrue(HearthCopper.read(batch).elementalComposition().equals(cut.remainder().elementalComposition()
                    .plus(MaterialProfiles.require(cut.ingot()))), "Each bar closes on every element");
            h.assertTrue(cut.remainder().amountsMicrograms().isEmpty()
                    || cut.remainder().amountsMicrograms().containsKey(SteelMaterials.reducedIronLot()), "Retain the actual sponge lot");
            ingots++;
            batch = cut.remainder().equals(MaterialLedger.EMPTY) ? ItemStack.EMPTY
                    : ItemStack.of(packet(cut.remainder()).save(new CompoundTag()));
        }
        var heel = HearthCopper.read(batch);
        h.assertTrue(ingots == starting.totalMicrograms() / UNIT && heel.totalMicrograms() == starting.totalMicrograms() % UNIT
                && starting.elementalComposition().equals(heel.elementalComposition().plus(MaterialProfiles.require(new ItemStack(Items.IRON_INGOT)).times(ingots)))
                && BloomeryProcess.consolidate(batch) == null, "Whole heel becomes whole ingots and one exact sub-ingot remainder");
        var merged = ImpurityMaterials.mergeContents(List.of(batch, sponge(UNIT)));
        h.assertTrue(BloomeryProcess.sponge(packet(merged)) && merged.equals(heel.plus(HearthCopper.read(sponge(UNIT)))),
                "Sub-ingot heel can merge with more of the same real lot");
        var source = MaterialProfiles.require(org.astratech.content.steel.SteelContent.HEMATITE_ORE_ITEM.get().getDefaultInstance())
                .plus(MaterialProfiles.require(new ItemStack(Items.CHARCOAL)).times(3L + ingots))
                .plus(BloomeryProcess.AIR.elementalComposition()).plus(HearthCopper.AIR.elementalComposition().times(ingots));
        var outputs = sorted.rejects().plus(HearthCopper.read(slag)).plus(heat.carbon()).plus(heat.gas()).plus(BloomeryProcess.ASH)
                .plus(heel).plus(HearthCopper.REDUCTANT.plus(HearthCopper.FLUE).plus(HearthCopper.ASH).times(ingots))
                .elementalComposition().plus(MaterialProfiles.require(new ItemStack(Items.IRON_INGOT)).times(1L + ingots));
        h.assertTrue(source.equals(outputs), "Ore, air and every subsequent charcoal heat close on bars and all residues");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void rejectWrongLotsExtraDataAndInsufficientSponge(GameTestHelper h) {
        var good = sponge(UNIT);
        var edited = good.copy();edited.getOrCreateTag().putBoolean("edited", true);
        var quartz = packet(MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.QUARTZ), UNIT));
        var dirty = packet(HearthCopper.read(good).plus(HearthCopper.read(quartz)));
        for (var invalid : List.of(ItemStack.EMPTY, sponge(UNIT - 1), good.copyWithCount(2), edited, quartz, dirty, new ItemStack(Items.IRON_INGOT))) {
            var before = invalid.save(new CompoundTag());
            h.assertTrue(!BloomeryProcess.sponge(invalid) && BloomeryProcess.consolidate(invalid) == null
                    && before.equals(invalid.save(new CompoundTag())), "Invalid feed is preserved");
        }
        var exact = BloomeryProcess.consolidate(good);
        h.assertTrue(exact != null && exact.remainder().equals(MaterialLedger.EMPTY), "Exact bar produces no phantom empty batch");
        var larger = sponge(64 * UNIT + 7);
        var cut = BloomeryProcess.consolidate(larger);
        h.assertTrue(cut.ingot().getCount() == 1 && cut.remainder().totalMicrograms() == 63 * UNIT + 7,
                "A large batch still pays a separate heat for every bar");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "sponge_boundaries")
    public static void reserveAllOutputsBeforeHeatAndRejectDuplicatePayment(GameTestHelper h) {
        var expected = System.getProperty("astratech.test.primitiveExpected");
        h.assertTrue(expected == null || PrimitiveStartConfig.enabled() == Boolean.parseBoolean(expected),
                "The server must load the requested primitive opening rule");
        var f = place(h);
        try (var group = new GameTestPlayers(h)) {
            var p = group.create();var fuel = new ItemStack(Items.CHARCOAL, 2);
            for (int i = 1; i < 8; i++) {
                var tag = state("SPONGE", 2 * UNIT, false);
                var stock = NonNullList.withSize(8, ItemStack.EMPTY);ContainerHelper.loadAllItems(tag, stock);
                stock.set(i, new ItemStack(Items.FLINT, 64));ContainerHelper.saveAllItems(tag, stock);
                f.load(tag);use(f, p, fuel);
                h.assertTrue(fuel.getCount() == 2 && f.saveWithoutMetadata().getString("Stage").equals("SPONGE"), "Reserve slot " + i);
                for (int j = 0; j < 8; j++) h.assertTrue(ItemStack.matches(stock.get(j), slots(f).get(j)), "No slot changed");
            }
            f.load(state("SPONGE", 2 * UNIT, false));use(f, p, fuel);
            var once = f.saveWithoutMetadata();f.load(once.copy());use(f, p, fuel);
            boolean on = PrimitiveStartConfig.enabled();
            h.assertTrue(once.equals(f.saveWithoutMetadata()) && fuel.getCount() == (on ? 1 : 2)
                    && once.getString("Stage").equals(on ? "HEAT_SPONGE" : "SPONGE")
                    && (HearthBronze.paid(slots(f).get(2), slots(f).get(3), slots(f).get(4)) == on),
                    "One payment survives reload, disabled rules take no fuel");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "sponge_boundaries")
    public static void paidHeatPausesAndOnlyAdvancesOnceAcrossReload(GameTestHelper h) {
        var f = place(h);var tag = state("HEAT_SPONGE", 2 * UNIT, true);
        tag.putInt("Progress", 118);tag.putInt("Draft", 2);f.load(tag);
        var before = f.saveWithoutMetadata();
        h.setBlock(SITE.below(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));f.tick();
        h.assertTrue(before.equals(f.saveWithoutMetadata()), "No heat without fire");
        h.setBlock(SITE.below(), Blocks.CAMPFIRE);h.setBlock(SITE.above(), Blocks.STONE);f.tick();
        h.assertTrue(before.equals(f.saveWithoutMetadata()), "No heat with blocked vent");
        h.setBlock(SITE.above(), Blocks.AIR);f.tick();var once = f.saveWithoutMetadata();f.load(once.copy());f.tick();
        h.assertTrue(once.equals(f.saveWithoutMetadata()) && once.getInt("Progress") == (PrimitiveStartConfig.enabled() ? 119 : 118),
                "Paid progress advances at most once in one game tick");
        var corrupt = once.copy();corrupt.putInt("Draft", 61);f.load(corrupt);f.tick();
        h.assertTrue(f.saveWithoutMetadata().getString("Stage").equals("RECOVER") && f.drain().size() == 4 && f.drain().isEmpty(),
                "Malformed progress recovers the actual stock and all paid residues once");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "sponge_boundaries")
    public static void forgedHotStageCannotBypassHeatOrOverwriteAnOutput(GameTestHelper h) {
        var f = place(h);
        try (var group = new GameTestPlayers(h)) {
            var p = group.create();var hammer = new ItemStack(PrimitiveStartContent.STONE_HAMMER.get());
            for (int bad : List.of(0, 1, 2, 3, 4, 5, 6, 7)) {
                var tag = state("HOT_SPONGE", UNIT, true);tag.putLong("HotUntil", h.getLevel().getGameTime() + 300);
                var stock = NonNullList.withSize(8, ItemStack.EMPTY);ContainerHelper.loadAllItems(tag, stock);
                stock.set(bad, new ItemStack(Items.FLINT, 64));ContainerHelper.saveAllItems(tag, stock);
                f.load(tag);use(f, p, hammer);
                h.assertTrue(!hammer.isDamaged() && f.saveWithoutMetadata().getInt("Blows") == 0, "Reject hot slot " + bad);
                for (int i = 0; i < 8; i++) h.assertTrue(ItemStack.matches(stock.get(i), slots(f).get(i)), "Keep invalid stock");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "sponge_boundaries")
    public static void dismantlePaidSpongeHeatReturnsEveryExactStackOnce(GameTestHelper h) {
        var f = place(h);var tag = state("HEAT_SPONGE", 3 * UNIT + 7, true);
        tag.putInt("Progress", 61);tag.putInt("Draft", 59);f.load(tag);var expected = slots(f);
        h.setBlock(SITE, Blocks.AIR);
        var drops = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(h.absolutePos(SITE)).inflate(.4));
        h.assertTrue(drops.size() == 4 && f.drain().isEmpty(), "Stock and all three heat residues drop once");
        for (var item : expected) if (!item.isEmpty()) h.assertTrue(drops.stream().filter(e -> ItemStack.matches(e.getItem(), item)).count() == 1,
                "Keep each actual stock or paid residue stack");
        try (var group = new GameTestPlayers(h)) {
            var p = group.create();var fuel = new ItemStack(Items.CHARCOAL);
            use(f, p, fuel);f.tick();
            h.assertTrue(fuel.getCount() == 1 && f.drain().isEmpty(), "Stale references cannot consume fuel or return another batch");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "sponge_boundaries", timeoutTicks = 220)
    public static void coldSpongeRetainsWorkThenRequiresANewPaidHeat(GameTestHelper h) {
        var f = place(h);var tag = state("HOT_SPONGE", UNIT, true);
        tag.putInt("Blows", 2);tag.putLong("HotUntil", h.getLevel().getGameTime());f.load(tag);f.tick();
        var group = new GameTestPlayers(h);var p = group.create();
        var hammer = new ItemStack(PrimitiveStartContent.STONE_HAMMER.get());var fuel = new ItemStack(Items.CHARCOAL, 2);
        var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
        class Route {
            void at(int time, Runnable action) { h.runAfterDelay(time, () -> {
                try { action.run(); } catch (Error | RuntimeException failure) { group.close();throw failure; }
            }); }
            void use(ItemStack held) { SpongeConsolidationGameTests.use(f, p, held); }
        }
        var r = new Route();
        if (!PrimitiveStartConfig.enabled()) {
            use(f, p, fuel);
            h.assertTrue(fuel.getCount() == 2 && f.saveWithoutMetadata().getInt("Blows") == 2, "Disabled heat stays frozen");
            use(f, p, ItemStack.EMPTY);
            h.assertTrue(f.drain().isEmpty() && p.getInventory().countItem(Items.IRON_INGOT) == 0,
                    "Disabled recovery returns stock and paid residue without forging");
            group.close();h.succeed();return;
        }
        h.assertTrue(f.saveWithoutMetadata().getString("Stage").equals("SPONGE"), "Expired heat cools, two blows remain");
        r.at(1, () -> { r.use(hammer);h.assertTrue(!hammer.isDamaged(), "Cannot cold forge"); });
        r.at(3, () -> {
            r.use(fuel);var saved = f.saveWithoutMetadata();f.load(saved.copy());r.use(fuel);
            h.assertTrue(fuel.getCount() == 1 && saved.equals(f.saveWithoutMetadata()) && saved.getInt("Blows") == 2
                    && HearthBronze.paid(slots(f).get(2), slots(f).get(3), slots(f).get(4)), "Reheat once, retain work and return spent batch");
            var returned = MaterialLedger.EMPTY;
            for (var item : p.getInventory().items) returned = returned.plus(HearthCopper.read(item));
            h.assertTrue(returned.equals(HearthCopper.REDUCTANT.plus(HearthCopper.FLUE).plus(HearthCopper.ASH)), "Recover every previous residue");
            p.getInventory().clearContent();
        });
        r.at(5, () -> r.use(tube));r.at(71, () -> r.use(tube));
        r.at(139, () -> {
            r.use(hammer);var once = f.saveWithoutMetadata();f.load(once.copy());r.use(hammer);
            h.assertTrue(hammer.getDamageValue() == 1 && once.equals(f.saveWithoutMetadata()) && once.getInt("Blows") == 3,
                    "One strike across reload, retained work resumes");
        });
        r.at(141, () -> { r.use(hammer);h.assertTrue(hammer.getDamageValue() == 1, "Five-tick strike interval"); });
        r.at(145, () -> r.use(hammer));r.at(151, () -> r.use(hammer));
        r.at(157, () -> {
            r.use(hammer);var actual = slots(f);
            h.assertTrue(f.saveWithoutMetadata().getString("Stage").equals("DONE") && hammer.getDamageValue() == 4
                    && actual.get(0).isEmpty() && actual.get(6).is(Items.IRON_INGOT) && actual.get(6).getCount() == 1
                    && HearthBronze.paid(actual.get(2), actual.get(3), actual.get(4)), "Four more blows finish the exact-size workpiece");
        });
        r.at(160, () -> {
            r.use(ItemStack.EMPTY);var once = f.saveWithoutMetadata();r.use(ItemStack.EMPTY);
            h.assertTrue(once.equals(f.saveWithoutMetadata()) && p.getInventory().countItem(Items.IRON_INGOT) == 1
                    && f.drain().isEmpty(), "Collect exactly once with no empty material packet");
            h.setBlock(SITE, Blocks.AIR);
            var old = f.saveWithoutMetadata();r.use(sponge(UNIT));f.tick();
            h.assertTrue(old.equals(f.saveWithoutMetadata()) && p.getMainHandItem().getCount() == 1, "Removed block reference cannot accept or forge");
            group.close();h.succeed();
        });
    }
}
