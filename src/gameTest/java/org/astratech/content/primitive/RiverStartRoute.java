package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.astratech.content.geology.NaturalFeedstockProcessing;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.tinbeneficiation.CassiteritePlacer;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.tinbeneficiation.TinBeneficiationProcess;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

/** Same finite river, glass furnace, clay and ore operations with either charcoal process. */
class RiverStartRoute extends WaterWorkshopRoute {
    private static final long K = 1_000_000_000L;
    private static final BlockPos OVEN = TABLE.east(), BANK = new BlockPos(3, 4, 2);
    private final Item gravel = TinBeneficiationContent.CASSITERITE_GRAVEL_ITEM.get();
    private final List<BlockPos> banks = new ArrayList<>(), beds = new ArrayList<>();
    private final MaterialLedger wet = MineralDeposits.amount("water", 306 * K);
    private final MaterialLedger quartz = MineralDeposits.amount("silicon_dioxide", 4_521_300_000_000L);
    private FurnaceBlockEntity oven;
    private ItemStack fuel, potSample, washWater, gravelSample, gritSample;
    private MaterialComposition sandBill;
    private int fills, dug, firedPots, washes, sieves;
    private long glassStart, lastWash;
    private boolean tinCast, bronzeCast;

    RiverStartRoute(GameTestHelper h, GameTestPlayers players) { super(h, players); }

    // Use the two spare planks from the original eight. Do not add another log or postpone payment.
    @Override int reserveLogs() { return 0; }
    @Override int reservePlanks() { return 0; }
    @Override int stoneWear() { return 9 + 4 + 6 + 3 + 6; }
    @Override int copperWear() { return 7 * 7 + 3; }
    @Override void beforeWheel() { exact(Items.OAK_PLANKS, 6); exact(Items.OAK_LOG, woodLeft()); }
    @Override void soilAndClay() {
        for (int i = 0; i < 5; i++) {
            mine(Blocks.DIRT, null, Items.DIRT, 1);
            mine(Blocks.CLAY, null, Items.CLAY_BALL, 4);
        }
        for (int i = 0; i < 8; i++) mine(Blocks.STONE, stone, Items.COBBLESTONE, 1);
        for (int i = 0; i < 3; i++) mine(Blocks.SAND, null, Items.SAND, 1);
    }
    @Override void verifyDeposits() {
        sourceCount(Items.SAND, 17);
        sourceCount(Items.DIRT, 5);
        sourceCount(Items.MUD, 0);
        sourceCount(Items.COBBLESTONE, 9);
        sourceCount(cuprite, 48);
        sourceCount(tinOre, 0);
        sourceCount(gravel, 4);
    }

    private FurnaceMenu openFurnace() {
        stand(OVEN.south());
        click(OVEN);
        require(player.containerMenu instanceof FurnaceMenu && player.containerMenu.stillValid(player)
                && player.containerMenu.getCarried().isEmpty(), "Open the placed furnace");
        return (FurnaceMenu) player.containerMenu;
    }
    private void put(FurnaceMenu menu, int slot, ItemStack item) {
        var before = item.copy();
        require(!menu.getSlot(slot).hasItem() && menu.getSlot(slot).mayPlace(item), "Furnace input " + slot);
        menu.setCarried(item);
        menu.clicked(slot, 0, ClickType.PICKUP, player);
        require(menu.getCarried().isEmpty() && ItemStack.matches(before, oven.getItem(slot)), "Unpaid furnace slot " + slot);
    }
    private void startGlass() {
        phase("three glass blocks");
        exact(Items.MUD, 0); exact(tinOre, 0); exact(Items.DIRT, 5); exact(Items.SAND, 17);
        exact(Items.COBBLESTONE, 8); wear(stone, 9);
        var c = Items.COBBLESTONE;
        table(Items.FURNACE, c, c, c, c, null, c, c, c, c);
        place(OVEN, Items.FURNACE);
        oven = (FurnaceBlockEntity) h.getLevel().getBlockEntity(pos(OVEN));
        require(oven != null && oven.isEmpty(), "New empty furnace");
        for (int i = 0; i < 2; i++) hand(Items.OAK_PLANKS, 4, Items.OAK_LOG);
        checkpoint("river furnace built", true);
        var menu = openFurnace();
        var sand = take(Items.SAND, 3);
        sandBill = mass(sand);
        put(menu, 0, sand);
        var planks = take(Items.OAK_PLANKS, 2);
        fuel = planks.copy();
        put(menu, 1, planks);
        player.closeContainer();
        stand(STAND);
        glassStart = h.getTick();
        require(player.getInventory().isEmpty() && sandBill.totalMicrograms() == 4_860 * K
                && mass(fuel).totalMicrograms() == 350 * K, "Measured glass and fuel charges");
    }
    private void watchGlass(int elapsed) {
        int done = Math.min(3, elapsed / 200), remaining = elapsed <= 300 ? 1 : 0;
        int burn = elapsed > 600 ? 0 : 300 - (elapsed - 1) % 300;
        var saved = oven.saveWithoutMetadata();
        var sand = oven.getItem(0); var planks = oven.getItem(1); var glass = oven.getItem(2);
        require(h.getTick() - glassStart == elapsed && oven == h.getLevel().getBlockEntity(pos(OVEN))
                && saved.getInt("BurnTime") == burn && saved.getInt("CookTime") == (done == 3 ? 0 : elapsed % 200)
                && h.getBlockState(OVEN).getValue(FurnaceBlock.LIT) == (burn > 0), "Furnace progress at " + elapsed + " " + saved);
        require(sand.getCount() == 3 - done && (sand.isEmpty() || sand.is(Items.SAND))
                && planks.getCount() == remaining && (planks.isEmpty() || ItemStack.isSameItemSameTags(planks, fuel))
                && glass.getCount() == done && (glass.isEmpty() || glass.is(Items.GLASS)), "Unexpected furnace stock at " + elapsed);
        if (elapsed == 1 || elapsed == 301 || elapsed % 200 == 0 || elapsed == 601)
            LOG.info("RIVER_GLASS tick={} elapsed={} burn={} sand={} planks={} glass={}",
                    h.getTick(), elapsed, burn, sand.getCount(), planks.getCount(), glass.getCount());
    }
    private void collectBottles() {
        var menu = openFurnace();
        menu.clicked(2, 0, ClickType.PICKUP, player);
        var glass = menu.getCarried(); menu.setCarried(ItemStack.EMPTY);
        require(oven.isEmpty() && glass.is(Items.GLASS) && glass.getCount() == 3 && mass(glass).equals(sandBill),
                "All three paid glass blocks reached the output");
        player.closeContainer();
        stand(STAND);
        keep(glass);
        accountFurnaceFuel(fuel);
        bottles();
        exact(Items.GLASS_BOTTLE, 3); exact(Items.OAK_PLANKS, 6); exact(Items.SAND, 14); exact(Items.GLASS, 0);
        checkpoint("three reusable bottles", true);
        LOG.info("RIVER_BOTTLES tick={} glass_ug={} bottles=3 planks=2 exported_ug={} fuel_elements={}",
                h.getTick(), sandBill.totalMicrograms(), mass(fuel).totalMicrograms(), mass(fuel).elements());
    }

    // Four separate finite blocks under four source cells. Clear only this empty terrain after sampling.
    private void river() {
        for (int x = 0; x <= 3; x++) for (int z = 0; z <= 3; z++) {
            boolean edgeX = x == 0 || x == 3, edgeZ = z == 0 || z == 3;
            if (edgeX && edgeZ) continue;
            var bed = new BlockPos(x, 2, z);
            require(h.getBlockState(bed).isAir() && h.getBlockState(bed.above()).isAir(), "Occupied river terrain");
            if (edgeX || edgeZ) {
                h.setBlock(bed, Blocks.STONE); h.setBlock(bed.above(), Blocks.STONE);
                banks.add(bed); banks.add(bed.above());
            } else {
                h.setBlock(bed, TinBeneficiationContent.CASSITERITE_GRAVEL.get());
                beds.add(bed);
            }
        }
        for (var bed : beds) h.setBlock(bed.above(), Blocks.WATER);
        require(banks.size() == 16 && beds.size() == 4, "One bounded patch");
    }
    private MaterialLedger assay(Item item) {
        return NaturalFeedstockProcessing.feedstocks().stream().filter(f -> f.item().equals(BuiltInRegistries.ITEM.getKey(item)))
                .findFirst().orElseThrow().contents();
    }
    private void fillAndWet(int n) {
        phase("bottle and dirt " + n);
        var source = beds.get(3).above();
        stand(BANK);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, pos(source).getCenter());
        var draw = player.pick(4.5, 1, true);
        require(draw instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos(source)), "Reach the intended source block from the bank");
        var bottle = take(Items.GLASS_BOTTLE);
        var before = bottle.copy();
        hold(bottle);
        require(h.getBlockState(source).is(Blocks.WATER) && h.getBlockState(source).getFluidState().isSource()
                && player.gameMode.useItem(player, h.getLevel(), bottle, InteractionHand.MAIN_HAND).consumesAction()
                && player.getMainHandItem().is(Items.POTION) && player.getMainHandItem().getCount() == 1
                && PotionUtils.getPotion(player.getMainHandItem()) == Potions.WATER, "Fill one bottle from this source");
        stand(STAND);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, pos(SOURCE).getCenter());
        var target = player.pick(4.5, 1, false);
        require(target instanceof BlockHitResult soil && soil.getType() == HitResult.Type.BLOCK
                && soil.getBlockPos().equals(pos(SOURCE)) && soil.getDirection() == net.minecraft.core.Direction.UP,
                "Reach the top of the installed dirt");
        click(SOURCE);
        require(h.getBlockState(SOURCE).is(Blocks.MUD) && ItemStack.matches(before, player.getMainHandItem())
                && unload().size() == 1 && h.getBlockState(source).getFluidState().isSource(), "Recover the empty bottle");
        var dry = assay(Items.DIRT); var hydrated = assay(Items.MUD);
        require(dry.totalMicrograms() == 1_500 * K && hydrated.equals(dry.plus(wet)), "Account for the dirt and hydration delta");
        wetDirt(SOURCE, wet);
        require(++fills == n, "One water charge per real conversion");
        checkpoint("wet dirt " + n, false);
        dig(SOURCE, null, Items.MUD, 1, false);
    }
    private void mineBed(BlockPos bed, int n) {
        phase("river gravel " + n);
        stand(BANK);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, pos(bed).getCenter());
        var hit = player.pick(4.5, 1, false);
        require(hit instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK && b.getBlockPos().equals(pos(bed))
                && h.getBlockState(bed).is(TinBeneficiationContent.CASSITERITE_GRAVEL.get())
                && h.getBlockState(bed.above()).getFluidState().isSource(), "Reach wet bed " + bed + " from the bank: " + hit);
        wear(stone, 9 + n);
        dig(bed, stone, gravel, 1, true);
    }
    private void reclaimBank() {
        stand(STAND);
        require(dug == 4 && fills == 5 && h.getBlockState(SOURCE).isAir(), "Natural supply exhausted");
        for (var bed : beds) for (var at : List.of(bed.above(), bed)) {
            require(h.getBlockState(at).is(Blocks.WATER) && h.getLevel().getBlockEntity(pos(at)) == null,
                    "No solids may remain in the water fixture " + at);
            h.setBlock(at, Blocks.AIR);
        }
        for (var at : banks) {
            require(h.getBlockState(at).is(Blocks.STONE), "Preserve non-fixture terrain");
            h.setBlock(at, Blocks.AIR);
        }
        exact(gravel, 4); exact(Items.MUD, 5); exact(Items.DIRT, 0); wear(stone, 13);
        checkpoint("all four river blocks", true);
    }
    @Override void prepareSoil() {
        after(4, this::startGlass);
        for (int i = 1; i <= 601; i++) {
            int elapsed = i;
            after(1, () -> watchGlass(elapsed));
        }
        after(4, this::collectBottles);
        after(4, this::river);
        for (int i = 1; i <= 5; i++) {
            int n = i;
            after(4, () -> place(SOURCE, Items.DIRT));
            after(4, () -> fillAndWet(n));
            after(4, () -> {
                exact(Items.MUD, n); exact(Items.DIRT, 5 - n); exact(Items.GLASS_BOTTLE, 3); exact(Items.POTION, 0);
                checkpoint("harvest paid mud " + n, false);
                LOG.info("RIVER_MUD tick={} paid={} water_ug={} dry_ug={} mud_ug={} returned=3",
                        h.getTick(), n, wet.totalMicrograms(), assay(Items.DIRT).totalMicrograms(), assay(Items.MUD).totalMicrograms());
            });
        }
        for (int i = 0; i < 4; i++) {
            int n = i;
            after(4, () -> mineBed(beds.get(n), n));
            after(4, () -> {
                require(++dug == n + 1, "One bed at a time");
                exact(gravel, dug); wear(stone, 9 + dug);
                checkpoint("wet bed " + dug, false);
                LOG.info("RIVER_MINE tick={} bed={} blocks={} hammer={}", h.getTick(), beds.get(n).toShortString(), dug, 9 + dug);
            });
        }
        after(8, this::reclaimBank);
    }

    private List<ItemStack> slots(String expected, int progress, int occupied) {
        var tag = stage(expected);
        var slots = NonNullList.withSize(9, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, slots);
        require(tag.getInt("Progress") == progress && tag.getInt("Draft") == 0
                && slots.stream().filter(s -> !s.isEmpty()).count() == occupied,
                "Hearth occupancy at " + expected + " step " + progress);
        return slots;
    }
    private void once(List<ItemStack> outputs, MaterialLedger actual) {
        require(outputs.stream().filter(s -> HearthCopper.read(s).equals(actual)).count() == 1,
                "Missing or duplicated material " + actual);
    }
    private void preserved(List<ItemStack> outputs) {
        require(outputs.stream().filter(s -> ItemStack.matches(s, potSample)).count() == 1
                && outputs.stream().filter(s -> ItemStack.matches(s, washWater)).count() == 1,
                "Keep the original pot and settled water");
    }
    @Override void loadTinGrit() {
        after(2, () -> {
            phase("river placer");
            exact(tinOre, 0); exact(tin, 0); exact(blank, 0); exact(gravel, 4); exact(pot, 1);
            wear(stone, stoneWear() - 6); wear(copperHammer, 49);
            require(firedPots == 5 && lots(CassiteritePlacer::water).equals(wet.times(5)) && boilerWater.equals(wet),
                    "All five fired bodies supplied actual water");
            var vessel = take(pot); potSample = vessel.copy();
            spend(WORK, vessel);
            require(ItemStack.matches(slots("LOADED", 0, 1).get(0), potSample), "Load the remaining pot");
        });
        after(4, () -> {
            var charge = take(gravel, 4); gravelSample = charge.copy();
            require(CassiteritePlacer.feed(charge) && MaterialProfiles.refiningLedger(charge).orElseThrow()
                    .equals(CassiteritePlacer.source().materialLedger(4)) && mass(charge).totalMicrograms() == 7_535_500_000_000L,
                    "The four harvested placer lots");
            spend(WORK, charge);
            require(ItemStack.matches(slots("PLACER_DRY", 0, 2).get(3), gravelSample), "Dry gravel charge");
        });
        after(4, () -> {
            var liquid = take(CassiteritePlacer::water, 1, "one settled-water packet from drying the clay");
            washWater = liquid.copy();
            require(HearthCopper.read(liquid).equals(wet), "Exact settled water");
            spend(WORK, liquid);
            preserved(slots("PLACER_WET", 0, 3));
            require(lots(CassiteritePlacer::water).equals(wet.times(4)), "Only one packet is busy");
        });
        for (int i = 1; i <= 8; i++) {
            int n = i;
            after(4, () -> {
                var before = slots("PLACER_WET", n - 1, 3);
                preserved(before);
                require(ItemStack.matches(before.get(3), gravelSample) && collect(WORK, false).isEmpty(), "No early dry cuts");
                long now = h.getLevel().getGameTime();
                var next = slots(n == 8 ? "PLACER_DONE" : "PLACER_WET", n == 8 ? 0 : n, n == 8 ? 4 : 3);
                preserved(next);
                require(++washes == n && (n == 1 || now - lastWash == 4), "Wash once per interval");
                if (n < 8) require(stage("PLACER_WET").getLong("LastSieve") == now && ItemStack.matches(next.get(3), gravelSample),
                        "Unchanged wet reservation");
                lastWash = now;
                exact(Items.CHARCOAL, charcoalYield() - 8);
                LOG.info("RIVER_WASH tick={} stroke={} draft=0 water_ug={}", h.getTick(), n, wet.totalMicrograms());
            });
        }
        after(4, () -> {
            var sealed = slots("PLACER_DONE", 0, 4);
            gritSample = sealed.get(3).copy();
            var grit = HearthCopper.read(gritSample);
            require(TinBeneficiationProcess.accepts(gritSample) && grit.equals(TinBeneficiationMaterials.crushedLedger())
                    && grit.totalMicrograms() == 3_014_200_000_000L && HearthCopper.read(sealed.get(6)).equals(quartz)
                    && mass(gravelSample).equals(grit.plus(quartz).elementalComposition()), "Close both dry cuts");
            var out = recover("PLACER_DONE", pot, 1);
            preserved(out); once(out, grit); once(out, quartz);
            require(out.size() == 4 && lots(CassiteritePlacer::water).equals(wet.times(5)), "Single collection of both dry cuts");
            checkpoint("wet separation", true);
            LOG.info("RIVER_CUT tick={} stone=4 feed_ug={} grit_ug={} quartz_ug={} water_ug={} pot=1",
                    h.getTick(), mass(gravelSample).totalMicrograms(), grit.totalMicrograms(), quartz.totalMicrograms(), wet.totalMicrograms());
        });
        after(4, () -> {
            spend(WORK, take(s -> ItemStack.matches(s, gritSample), 1, "the recovered crushed ore"));
            require(ItemStack.matches(slots("TIN_GRIT", 0, 1).get(3), gritSample), "Re-enter the washed ore without re-crushing");
        });
    }
    @Override void observeSieve(int n) {
        require(++sieves == n, "Sieve progress");
        exact(Items.CHARCOAL, charcoalYield() - 8);
        if (n < 16) {
            var charge = slots("TIN_GRIT", n, 1);
            require(ItemStack.matches(charge.get(3), gritSample) && stage("TIN_GRIT").getLong("LastSieve") == h.getLevel().getGameTime(),
                    "Keep the original grit until the last stroke");
        } else {
            var sorted = slots("TIN_SORTED", 0, 2);
            var concentrate = HearthCopper.read(sorted.get(3)); var tails = HearthCopper.read(sorted.get(2));
            require(concentrate.equals(TinBeneficiationMaterials.concentrateLedger())
                    && tails.equals(TinBeneficiationMaterials.tailingsLedger())
                    && mass(gritSample).equals(concentrate.plus(tails).elementalComposition()), "Conserve concentrate and gravity tails");
            LOG.info("RIVER_SORT tick={} strokes={} concentrate_ug={} tails_ug={}",
                    h.getTick(), n, concentrate.totalMicrograms(), tails.totalMicrograms());
        }
    }
    private MaterialLedger oxide() { return TinBeneficiationMaterials.concentrateLedger().partition(226_065_000_000L).remainder(); }
    private MaterialLedger tinHeel() { return MineralDeposits.amount("tin", 66_065_000_000L); }
    private MaterialLedger bronzeHeel() { return TinBronzeMaterials.bronze(112 * K); }
    @Override List<ItemStack> recover(String ready, Item item, int units) {
        var out = super.recover(ready, item, units);
        switch (ready) {
            case "POT", "TUBE" -> {
                once(out, wet);
                require(++firedPots <= 5 && lots(CassiteritePlacer::water).equals(wet.times(firedPots)), "One liquid lot per fired body");
                LOG.info("RIVER_CLAY tick={} fired={} type={} settled_ug={}", h.getTick(), firedPots, ready, wet.totalMicrograms());
            }
            case "TIN_CAST" -> {
                require(!tinCast && washes == 8 && sieves == 16 && out.size() == 9 && item == tin && units == 1,
                        "All nine paid tin outlets");
                once(out, mould); once(out, TinBeneficiationMaterials.tailingsLedger()); once(out, oxide()); once(out, tinHeel());
                once(out, HearthCopper.ASH); once(out, MineralDeposits.amount("carbon", 90 * K));
                once(out, HearthCopper.FLUE.plus(MineralDeposits.amount("carbon_monoxide", 84 * K)));
                require(out.stream().anyMatch(s -> ItemStack.matches(s, potSample)), "Retained tin pot");
                exact(tin, 1); exact(Items.CHARCOAL, charcoalYield() - 9);
                tinCast = true;
                LOG.info("RIVER_TIN tick={} ingot_ug=112000000000 heel_ug={} oxide_ug={} carbon_ug=90000000000 co_ug=84000000000",
                        h.getTick(), tinHeel().totalMicrograms(), oxide().totalMicrograms());
            }
            case "ALLOY_CAST" -> {
                require(tinCast && !bronzeCast && out.size() == 7 && item == blank && units == 4, "Seven paid bronze outlets");
                once(out, mould); once(out, bronzeHeel()); once(out, HearthCopper.FLUE);
                once(out, HearthCopper.ASH); once(out, HearthCopper.REDUCTANT);
                require(out.stream().anyMatch(s -> ItemStack.matches(s, potSample)) && out.stream().anyMatch(s -> s.is(blank)
                        && MaterialProfiles.refiningLedger(s).orElseThrow().equals(TinBronzeMaterials.bronze(1_008 * K))),
                        "Four assayed CuSn10 blanks with the original pot");
                exact(tin, 0); exact(blank, 4); exact(Items.COPPER_INGOT, 6); exact(Items.CHARCOAL, charcoalYield() - 10);
                bronzeCast = true;
                LOG.info("RIVER_BRONZE tick={} blanks=4 blanks_ug=1008000000000 heel_ug={} tin=0 copper=6", h.getTick(), bronzeHeel().totalMicrograms());
            }
            default -> { }
        }
        return out;
    }
    @Override void verify() {
        require(dug == 4 && fills == 5 && firedPots == 5 && washes == 8 && sieves == 16 && tinCast && bronzeCast,
                "No incomplete river stage");
        require(oven == h.getLevel().getBlockEntity(pos(OVEN)) && oven.isEmpty() && !h.getBlockState(OVEN).getValue(FurnaceBlock.LIT),
                "Old furnace is empty, cold and available");
        for (var cut : List.of(quartz, TinBeneficiationMaterials.tailingsLedger(), oxide(), tinHeel(), bronzeHeel()))
            require(lots(s -> HearthCopper.read(s).equals(cut)).equals(cut), "Retain the original lot " + cut);
        exact(Items.GLASS_BOTTLE, 3);
        for (var item : List.of(Items.DIRT, Items.POTION, Items.GLASS, Items.FURNACE, gravel)) exact(item, 0);
        LOG.info("RIVER_FINAL tick={} collected_dirt={} collected_mud=0 mountain_ore=0 river_gravel={} bottles=3 water_ug={} "
                + "wash={} sieve={} stone_wear={} copper_wear={} fuel_export_ug={}", h.getTick(), fills, dug,
                wet.times(fills).totalMicrograms(), washes, sieves, stoneWear(), copperWear(), mass(fuel).totalMicrograms());
        super.verify();
    }
}
