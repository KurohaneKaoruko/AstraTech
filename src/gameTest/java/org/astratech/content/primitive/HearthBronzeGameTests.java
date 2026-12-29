package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class HearthBronzeGameTests {
    private static final BlockPos SITE = new BlockPos(3, 3, 3);
    private static ItemStack grit() { return ImpurityMaterials.create(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand()); }
    private static ItemStack ore() { return new ItemStack(TinBeneficiationContent.CASSITERITE_ORE_ITEM.get()); }
    private static PotteryHearthEntity place(GameTestHelper h) {
        h.setBlock(SITE.below(2), Blocks.STONE);
        h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE, PrimitiveStartContent.HEARTH.get());
        return (PotteryHearthEntity) h.getLevel().getBlockEntity(h.absolutePos(SITE));
    }

    @GameTest(template = "empty")
    public static void tinAndBronzeLedgerThroughBothFires(GameTestHelper h) {
        var carbon = ImpurityMaterials.create(HearthCopper.REDUCTANT);
        var gas = ImpurityMaterials.create(HearthCopper.FLUE);
        var ash = ImpurityMaterials.create(HearthCopper.ASH);
        var input = TinBeneficiationMaterials.concentratePacket();
        h.assertTrue(HearthBronze.ore(ore()) && !HearthBronze.ore(new ItemStack(Items.RAW_COPPER)), "Only assayed cassiterite");
        var heat = HearthBronze.reduce(input, carbon, gas, ash);
        h.assertTrue(heat != null && heat.oxide().totalMicrograms() == 45_213_000_000L && heat.liquid().totalMicrograms() == 178_065_000_000L
                && heat.gas().totalMicrograms() == 1_008_000_000_000L && heat.carbon().totalMicrograms() == 90_000_000_000L,
                "1500 mol tin, 300 mol unreduced oxide, 3000 mol CO and all fuel residues");
        var liquid = ImpurityMaterials.create(heat.liquid());
        var flue = ImpurityMaterials.create(heat.gas());
        var excess = ImpurityMaterials.create(heat.carbon());
        var oxide = ImpurityMaterials.create(heat.oxide());
        var cut = HearthBronze.cast(false, liquid, excess, flue, ash, oxide);
        h.assertTrue(cut != null && cut.product().is(TinBronzeContent.TIN_INGOT.get())
                && HearthCopper.read(cut.heel()).totalMicrograms() == heat.liquid().totalMicrograms()
                - TinBronzeMaterials.TIN_INGOT_MICROGRAMS, "Preserve actual tin heel");
        h.assertTrue(HearthBronze.cast(false, liquid, excess, flue, ash, ItemStack.EMPTY) == null
                && HearthBronze.reduce(input, carbon, gas, ItemStack.EMPTY) == null, "No unpaid casting");
        var cu = new ItemStack(Items.COPPER_INGOT);
        var bronze = HearthBronze.alloy(cu, cut.product());
        var bars = HearthBronze.cast(true, ImpurityMaterials.create(bronze), carbon, gas, ash, ItemStack.EMPTY);
        h.assertTrue(bars != null && bars.product().is(TinBronzeContent.BRONZE_ROD_BLANK.get()) && bars.product().getCount() == 4
                && HearthCopper.read(bars.heel()).equals(TinBronzeMaterials.bronze(
                        MaterialProfiles.COPPER_INGOT_MICROGRAMS + TinBronzeMaterials.TIN_INGOT_MICROGRAMS
                        - 4 * TinBronzeMaterials.BRONZE_ROD_MICROGRAMS)), "Four blanks plus an alloy heel");
        var source = TinBeneficiationMaterials.source().materialLedger(1).plus(HearthCopper.AIR.times(2)).elementalComposition()
                .plus(MaterialProfiles.require(cu)).plus(MaterialProfiles.require(new ItemStack(Items.CHARCOAL)).times(2));
        var out = TinBeneficiationMaterials.tailingsLedger().plus(heat.oxide()).plus(heat.carbon()).plus(heat.gas())
                .plus(HearthCopper.REDUCTANT).plus(HearthCopper.FLUE).plus(HearthCopper.ASH.times(2))
                .plus(HearthCopper.read(cut.heel())).plus(HearthCopper.read(bars.heel())).elementalComposition()
                .plus(MaterialProfiles.require(bars.product().copyWithCount(1)).times(4));
        h.assertTrue(source.equals(out), "Ore, copper, air and charcoal must match all solid and gas outputs");
        var spoiled = ore(); spoiled.getOrCreateTag().putBoolean("edited", true);
        cu.getOrCreateTag().putBoolean("edited", true);
        h.assertTrue(!HearthBronze.ore(spoiled) && HearthBronze.alloy(cu, cut.product()).totalMicrograms() == 0, "Reject edited feeds");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void reservedOxideAndProductSlotsAndPaidTeardown(GameTestHelper h) {
        var hearth = place(h);
        var pos = h.absolutePos(SITE);
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var fuel = new ItemStack(Items.CHARCOAL, 2);
            player.setItemInHand(InteractionHand.MAIN_HAND, fuel);
            var saved = hearth.saveWithoutMetadata();
            saved.putString("Hearth", "TIN_MOULD");
            var slots = NonNullList.withSize(9, ItemStack.EMPTY);
            slots.set(0, new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()));
            slots.set(1, grit()); slots.set(2, TinBeneficiationMaterials.tailingsPacket());
            slots.set(3, TinBeneficiationMaterials.concentratePacket());
            for (int slot : List.of(7,8)) {
                slots.set(slot, new ItemStack(Items.FLINT));
                ContainerHelper.saveAllItems(saved, slots); hearth.load(saved); hearth.interact(player);
                h.assertTrue(fuel.getCount() == 2 && hearth.saveWithoutMetadata().getString("Hearth").equals("TIN_MOULD"), "Block before charging " + slot);
                slots.set(slot, ItemStack.EMPTY);
            }
            ContainerHelper.saveAllItems(saved, slots); hearth.load(saved); hearth.interact(player);
            hearth.load(hearth.saveWithoutMetadata()); hearth.interact(player);
            boolean on = PrimitiveStartConfig.enabled();
            h.assertTrue(fuel.getCount() == (on ? 1 : 2), "Pay once unless disabled");
            h.setBlock(SITE, Blocks.AIR);
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.4)).stream().map(ItemEntity::getItem).toList();
            h.assertTrue(drops.size() == (on ? 7 : 4) && drops.stream().filter(HearthBronze::concentrate).count() == 1
                    && drops.stream().noneMatch(s -> s.is(Items.CHARCOAL)) && !hearth.interact(player) && hearth.drain().isEmpty(), "Break once without refunding fuel");
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 1120, batch = "first_bronze_route")
    public static void mineCassiteriteReduceCastWorkAndMineWithBronzeOrDisabled(GameTestHelper h) {
        var hearth = place(h);
        var pos = h.absolutePos(SITE);
        var group = new GameTestPlayers(h);
        var player = group.create();
        var inv = player.getInventory();
        player.teleportTo(h.getLevel(), pos.getX() + .5, pos.getY(), pos.getZ() + 2.5, 180, 25);
        if (!PrimitiveStartConfig.enabled()) {
            try (group) {
                for (var item : List.of(ore(), new ItemStack(Items.COPPER_INGOT), new ItemStack(TinBronzeContent.BRONZE_ROD_BLANK.get()))) {
                    player.setItemInHand(InteractionHand.MAIN_HAND, item);
                    h.assertTrue(!hearth.interact(player) && item.getCount() == 1, "Disabled hearth must retain input");
                }
                var tag = hearth.saveWithoutMetadata(); tag.putString("Hearth", "ALLOY_MIX");
                var slots = NonNullList.withSize(9, ItemStack.EMPTY);
                slots.set(2, new ItemStack(TinBronzeContent.TIN_INGOT.get())); slots.set(3, new ItemStack(Items.COPPER_INGOT));
                ContainerHelper.saveAllItems(tag, slots); hearth.load(tag);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); hearth.interact(player);
                h.assertTrue(inv.countItem(Items.COPPER_INGOT) == 1 && inv.countItem(TinBronzeContent.TIN_INGOT.get()) == 1
                        && hearth.drain().isEmpty(), "Recover both metals on disabled world");
            }
            h.succeed(); return;
        }
        class Route {
            void at(int delay, Runnable step) {
                h.runAfterDelay(delay, () -> {
                    try { step.run(); } catch (Error | RuntimeException failure) { group.close(); throw failure; }
                });
            }
            void check(String expect) {
                var saved = hearth.saveWithoutMetadata();
                h.assertTrue(saved.getString("Hearth").equals(expect), "Expected " + expect + " got " + saved.getString("Hearth") + " progress " + saved.getInt("Progress"));
            }
            void use(ItemStack input) {
                player.setItemInHand(InteractionHand.MAIN_HAND, input);
                var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), input, InteractionHand.MAIN_HAND, hit).consumesAction(), "Server use");
            }
            void clearHand() {
                if (!player.getMainHandItem().isEmpty()) {
                    int free = inv.getFreeSlot();
                    h.assertTrue(free >= 0, "Inventory full");
                    inv.setItem(free, inv.removeItemNoUpdate(inv.selected));
                }
            }
            ItemStack take(net.minecraft.world.item.Item item) {
                int found = inv.findSlotMatchingItem(new ItemStack(item));
                h.assertTrue(found >= 0, "Missing recovered " + item);
                return inv.removeItemNoUpdate(found);
            }
        }
        var r = new Route();
        var hammer = new ItemStack(PrimitiveStartContent.COPPER_HAMMER.get());
        var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
        var fuel = new ItemStack(Items.CHARCOAL, 2);
        r.at(1, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, hammer);
            var mine = SITE.west(); h.setBlock(mine, TinBeneficiationContent.CASSITERITE_ORE.get());
            h.assertTrue(player.gameMode.destroyBlock(h.absolutePos(mine)), "Copper hammer mines tin");
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(mine)), e -> e.getItem().is(ore().getItem()));
            h.assertTrue(drops.size() == 1, "One real cassiterite drop");
            var charge = drops.get(0).getItem().copy(); drops.get(0).discard(); r.use(charge); r.check("TIN_ORE");
        });
        r.at(3, () -> { var stone = new ItemStack(PrimitiveStartContent.STONE_HAMMER.get()); r.use(stone); r.check("TIN_ORE"); h.assertTrue(!stone.isDamaged(), "No wear on rejected tool"); });
        r.at(5, () -> { r.use(hammer); r.check("TIN_GRIT"); });
        for (int i = 0; i < 16; i++) r.at(7 + i * 4, () -> r.use(ItemStack.EMPTY));
        r.at(9, () -> { hearth.load(hearth.saveWithoutMetadata()); r.use(ItemStack.EMPTY); h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == 1, "Sieve cooldown survives reload"); });
        r.at(70, () -> { r.check("TIN_SORTED"); r.use(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get())); });
        r.at(72, () -> r.use(grit()));
        r.at(74, () -> { r.use(fuel); r.check("TIN_FIRE"); });
        r.at(76, () -> { r.use(fuel); h.assertTrue(fuel.getCount() == 1, "Never repay"); });
        for (int i = 0; i < 5; i++) r.at(80 + 68*i, () -> r.use(tube));
        r.at(106, () -> { hearth.tick(); var saved = hearth.saveWithoutMetadata(); hearth.load(saved.copy()); hearth.tick(); h.assertTrue(hearth.saveWithoutMetadata().equals(saved), "One heat tick"); });
        r.at(416, () -> { r.check("TIN_LIQUID"); hearth.load(hearth.saveWithoutMetadata()); r.use(new ItemStack(Items.STICK)); r.check("TIN_COOL"); });
        r.at(524, () -> { r.check("TIN_CAST"); r.use(ItemStack.EMPTY); r.check("EMPTY"); r.clearHand(); h.assertTrue(inv.countItem(TinBronzeContent.TIN_INGOT.get()) == 1, "One tin ingot"); });
        r.at(526, () -> r.use(new ItemStack(Items.COPPER_INGOT)));
        r.at(528, () -> r.use(r.take(PrimitiveStartContent.CLAY_RETORT.get())));
        r.at(530, () -> {
            for (int i=0; i<inv.items.size(); i++) if (HearthMaterials.sand(inv.getItem(i))) { r.use(inv.removeItemNoUpdate(i)); return; }
            h.fail("Missing recovered sand");
        });
        r.at(532, () -> { r.use(fuel); r.check("ALLOY_FIRE"); h.assertTrue(fuel.isEmpty(), "Both fuels spent"); });
        for (int i = 0; i < 4; i++) r.at(535 + 68*i, () -> r.use(tube));
        r.at(805, () -> { r.check("ALLOY_HOT"); r.use(r.take(TinBronzeContent.TIN_INGOT.get())); r.check("ALLOY_MIX"); });
        r.at(807, () -> { hearth.load(hearth.saveWithoutMetadata()); r.use(tube); });
        r.at(870, () -> { r.check("ALLOY_LIQUID"); r.use(new ItemStack(Items.STICK)); });
        r.at(980, () -> { r.check("ALLOY_CAST"); r.use(ItemStack.EMPTY); h.assertTrue(inv.countItem(TinBronzeContent.BRONZE_ROD_BLANK.get()) == 4, "Four cast blanks"); });
        r.at(982, () -> { var blanks = r.take(TinBronzeContent.BRONZE_ROD_BLANK.get()); r.use(blanks); h.assertTrue(blanks.getCount() == 3, "Work a single blank"); player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); inv.add(blanks); r.clearHand(); });
        for (int i = 0; i < 3; i++) r.at(984 + 2*i, () -> r.use(hammer));
        r.at(990, () -> { r.check("ROD"); r.use(ItemStack.EMPTY); });
        r.at(993, () -> {
            try (group) {
                var menu = player.inventoryMenu;
                menu.getSlot(1).set(r.take(TinBronzeContent.BRONZE_ROD.get()));
                menu.getSlot(2).set(new ItemStack(PrimitiveStartContent.PLANT_CORD.get()));
                menu.getSlot(4).set(new ItemStack(Items.STICK)); menu.clicked(0, 0, ClickType.PICKUP, player);
                var pick = menu.getCarried(); menu.setCarried(ItemStack.EMPTY);
                h.assertTrue(pick.is(PrimitiveStartContent.BRONZE_PICK.get()) && !MaterialProfiles.isRefiningAllowed(pick), "Working bronze pick from real rod");
                var mine = SITE.west(); h.setBlock(mine, Blocks.GOLD_ORE);
                player.setItemInHand(InteractionHand.MAIN_HAND, pick);
                h.assertTrue(player.gameMode.destroyBlock(h.absolutePos(mine)) && pick.getDamageValue() == 1
                        && h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(mine)), e -> e.getItem().is(Items.RAW_GOLD)).size() == 1, "Bronze mines a gold ore block and takes wear");
            }
            h.succeed();
        });
    }
}
