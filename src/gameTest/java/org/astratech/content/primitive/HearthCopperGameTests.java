package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.BlockItem;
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
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class HearthCopperGameTests {
    private static final BlockPos POS = new BlockPos(3, 3, 3);
    private static final long KG = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;

    private static ItemStack ore(boolean oxide) {
        return MineralDeposits.deposits().stream().filter(r -> r.key().equals(oxide ? "cuprite" : "native_copper"))
                .findFirst().orElseThrow().stack().copyWithCount(oxide ? 6 : 11);
    }

    @GameTest(template = "empty")
    public static void wholeOreLotsCloseIncludingTailsFuelAirAndCastingRemainder(GameTestHelper h) {
        for (boolean oxide : List.of(true, false)) {
            var ore = ore(oxide);
            var load = HearthCopper.load(ore);
            h.assertTrue(load != null && load.pieces() == ore.getCount(), "Correct calibrated batch for " + ore);
            var sorted = HearthCopper.sort(ImpurityMaterials.create(load.broken()));
            h.assertTrue(sorted != null && sorted.concentrate().plus(sorted.rejects()).elementalComposition().equals(
                    MaterialProfiles.refiningLedger(ore).orElseThrow().elementalComposition()), "Keep all gangue and unrecovered ore");
            var charcoal = new ItemStack(Items.CHARCOAL);
            h.assertTrue(HearthCopper.fuel(charcoal), "The unmodified charcoal lot funds both heating and reduction");
            var feed = ImpurityMaterials.create(sorted.concentrate());
            var gas = ImpurityMaterials.create(HearthCopper.FLUE);
            var ash = ImpurityMaterials.create(HearthCopper.ASH);
            var carbon = ImpurityMaterials.create(HearthCopper.REDUCTANT);
            var melt = HearthCopper.melt(feed, carbon, gas, ash);
            h.assertTrue(melt != null && melt.gas().equals(HearthCopper.FLUE) != oxide, "Only cuprite produces additional CO");
            var liquid = ImpurityMaterials.create(melt.metal());
            var rest = ImpurityMaterials.create(melt.carbon());
            var smoke = ImpurityMaterials.create(melt.gas());
            h.assertTrue(HearthCopper.settled(liquid, rest, smoke, ash) && !HearthCopper.settled(liquid, rest, ItemStack.EMPTY, ash)
                    && !HearthCopper.settled(liquid, rest, smoke, carbon), "Cannot cast after losing paid combustion products");
            var cast = RecoveredCopperCastingProcess.prepare(ImpurityMaterials.create(melt.metal()));
            h.assertTrue(cast != null && cast.remainder().totalMicrograms() == melt.metal().totalMicrograms()
                    - MaterialProfiles.COPPER_INGOT_MICROGRAMS, "Exact surplus copper from the unchanged ore lot");
            h.assertTrue(MaterialProfiles.refiningLedger(ore).orElseThrow().plus(HearthCopper.AIR).elementalComposition()
                    .plus(MaterialProfiles.require(charcoal)).equals(sorted.rejects().plus(melt.gas()).plus(melt.carbon())
                    .plus(HearthCopper.ASH).plus(cast.remainder()).elementalComposition().plus(MaterialProfiles.require(new ItemStack(Items.COPPER_INGOT)))),
                    "Whole process elemental closure");
            h.assertTrue(HearthCopper.melt(feed, carbon, ItemStack.EMPTY, ash) == null && HearthCopper.melt(feed, carbon, gas, carbon) == null,
                    "No unpaid or altered charges");
            ore.getOrCreateTag().putLong("untrusted", 1);
            h.assertTrue(HearthCopper.load(ore) == null && HearthCopper.load(new ItemStack(Items.RAW_COPPER, 6)) == null,
                    "Retain unknown or tagged inputs");
            feed.getOrCreateTag().putLong("untrusted", 1);
            h.assertTrue(!HearthCopper.concentrate(feed), "Preserve modified concentrates");
        }
        h.succeed();
    }

    private static ItemStack craft(ServerPlayer player, ItemStack head) {
        var menu = player.inventoryMenu;
        menu.getSlot(1).set(head);
        menu.getSlot(2).set(new ItemStack(PrimitiveStartContent.PLANT_CORD.get()));
        menu.getSlot(4).set(new ItemStack(Items.STICK));
        menu.clicked(0, 0, ClickType.PICKUP, player);
        var hammer = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        return hammer;
    }

    private static PotteryHearthEntity place(GameTestHelper h) {
        h.setBlock(POS.below(2), Blocks.STONE);
        h.setBlock(POS.below(), Blocks.CAMPFIRE.defaultBlockState());
        h.setBlock(POS, PrimitiveStartContent.HEARTH.get());
        return (PotteryHearthEntity) h.getLevel().getBlockEntity(h.absolutePos(POS));
    }

    @GameTest(template = "empty")
    public static void disabledOrShortChargeAndNoOverwrite(GameTestHelper h) {
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var hammer = craft(player, new ItemStack(PrimitiveStartContent.KNAPPING_CORE.get()));
            h.assertTrue(hammer.isEmpty() != PrimitiveStartConfig.enabled(), "Stone hammer follows the server rule");
            var hearth = place(h);
            var shortStack = ore(true).copyWithCount(5);
            player.setItemInHand(InteractionHand.MAIN_HAND, shortStack);
            hearth.interact(player);
            h.assertTrue(shortStack.getCount() == 5 && hearth.drain().isEmpty(), "Partial charge rejected without loss");
            var saved = hearth.saveWithoutMetadata();
            saved.putString("Hearth", "COOL"); saved.putInt("Progress", 99);
            var slots = net.minecraft.core.NonNullList.withSize(8, ItemStack.EMPTY);
            slots.set(0, new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()));
            slots.set(1, ImpurityMaterials.create(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand()));
            slots.set(3, ImpurityMaterials.create(MineralDeposits.amount("copper", 1036 * KG)));
            slots.set(7, new ItemStack(Items.STONE));
            net.minecraft.world.ContainerHelper.saveAllItems(saved, slots);
            hearth.load(saved);
            hearth.tick();
            h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == 99, "A blocked mould cannot lose a tick or the copper");
            var returned = hearth.drain();
            h.assertTrue(returned.size() == 4 && returned.stream().anyMatch(s -> s.is(Items.STONE))
                    && returned.stream().anyMatch(s -> HearthCopper.read(s).totalMicrograms() == 1036 * KG), "Recover all inputs and blocker");
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void paidChargeSurvivesBreakAndCannotBeClaimedTwice(GameTestHelper h) {
        var hearth = place(h);
        var load = HearthCopper.load(ore(true));
        var sorted = HearthCopper.sort(ImpurityMaterials.create(load.broken()));
        var slots = net.minecraft.core.NonNullList.withSize(8, ItemStack.EMPTY);
        slots.set(0, new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()));
        slots.set(1, ImpurityMaterials.create(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand()));
        slots.set(2, ImpurityMaterials.create(sorted.rejects()));
        slots.set(3, ImpurityMaterials.create(sorted.concentrate()));
        var saved = hearth.saveWithoutMetadata();
        saved.putString("Hearth", "MOULD");
        net.minecraft.world.ContainerHelper.saveAllItems(saved, slots);
        hearth.load(saved);
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var fuel = new ItemStack(Items.CHARCOAL, 2);
            player.setItemInHand(InteractionHand.MAIN_HAND, fuel);
            boolean enabled = PrimitiveStartConfig.enabled();
            hearth.interact(player);
            hearth.load(hearth.saveWithoutMetadata());
            hearth.interact(player);
            h.assertTrue(fuel.getCount() == (enabled ? 1 : 2), "Charge paid once, or disabled");
            h.setBlock(POS, Blocks.AIR);
            var recovered = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(POS)).inflate(.3))
                    .stream().map(ItemEntity::getItem).toList();
            h.assertTrue(recovered.size() == (enabled ? 7 : 4) && recovered.stream().noneMatch(s -> s.is(Items.CHARCOAL) || s.is(Items.COPPER_INGOT))
                    && recovered.stream().anyMatch(s -> HearthCopper.read(s).equals(sorted.rejects()))
                    && recovered.stream().anyMatch(s -> HearthCopper.read(s).equals(sorted.concentrate()))
                    && !hearth.interact(player) && hearth.drain().isEmpty(), "Retrieve every unreduced lot once, never the spent fuel");
            if (enabled) for (var lot : List.of(HearthCopper.FLUE, HearthCopper.REDUCTANT, HearthCopper.ASH)) {
                h.assertTrue(recovered.stream().filter(s -> HearthCopper.read(s).equals(lot)).count() == 1, "Recover combustion lot once");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 590, batch = "first_copper_route")
    public static void realStoneMiningThroughSandCastingAndNextHammerOrDisabled(GameTestHelper h) {
        var hearth = place(h);
        var group = new GameTestPlayers(h);
        var player = group.create();
        var pos = h.absolutePos(POS);
        player.teleportTo(h.getLevel(), pos.getX() + .5, pos.getY(), pos.getZ() + 2.5, 180, 25);
        if (!PrimitiveStartConfig.enabled()) {
            try (group) {
                var input = ore(true);
                player.setItemInHand(InteractionHand.MAIN_HAND, input);
                h.assertTrue(!hearth.interact(player) && input.getCount() == 6, "Disabled hearth never takes ore");
                var saved = hearth.saveWithoutMetadata();
                saved.putString("Hearth", "ORE"); saved.putLong("LastUse", -1);
                var slots = net.minecraft.core.NonNullList.withSize(8, ItemStack.EMPTY);
                slots.set(3, input);
                net.minecraft.world.ContainerHelper.saveAllItems(saved, slots);
                hearth.load(saved);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                hearth.interact(player);
                h.assertTrue(player.getInventory().countItem(input.getItem()) == 6 && hearth.drain().isEmpty(), "Disabled recovery once");
            }
            h.succeed();
            return;
        }
        class Route {
            void at(int time, Runnable step) {
                h.runAfterDelay(time, () -> {
                    try { step.run(); } catch (Error | RuntimeException failure) { group.close(); throw failure; }
                });
            }
            void check(String expected) {
                var tag = hearth.saveWithoutMetadata();
                h.assertTrue(tag.getString("Hearth").equals(expected), "Expected " + expected + " got " + tag.getString("Hearth") + " progress " + tag.getInt("Progress"));
            }
            void use(ItemStack item) {
                player.setItemInHand(InteractionHand.MAIN_HAND, item);
                var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), item, InteractionHand.MAIN_HAND, hit).consumesAction(), "Real survival use");
            }
        }
        var r = new Route();
        var hammer = craft(player, new ItemStack(PrimitiveStartContent.KNAPPING_CORE.get()));
        var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
        r.at(1, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, hammer);
            var source = ore(true);
            var mine = POS.west();
            var drops = ItemStack.EMPTY;
            for (int i = 0; i < 6; i++) {
                h.setBlock(mine, ((BlockItem) source.getItem()).getBlock());
                h.assertTrue(player.gameMode.destroyBlock(h.absolutePos(mine)), "Hammer mines ore");
                var pile = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(mine)), e -> e.getItem().is(source.getItem()));
                h.assertTrue(pile.size() == 1, "Get the ore via real harvest loot");
                if (drops.isEmpty()) drops = pile.get(0).getItem().copy(); else drops.grow(pile.get(0).getItem().getCount());
                pile.get(0).discard();
            }
            r.use(drops); r.check("ORE");
        });
        r.at(3, () -> { r.use(hammer); hearth.load(hearth.saveWithoutMetadata()); hearth.interact(player);
            h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == 1, "No repeat blow on same tick"); });
        r.at(5, () -> r.use(hammer));
        r.at(7, () -> { r.use(hammer); r.check("BROKEN"); h.assertTrue(hammer.getDamageValue() == 9, "Six blocks and three strikes"); });
        r.at(9, () -> { r.use(ItemStack.EMPTY); r.check("SORTED"); });
        r.at(11, () -> r.use(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get())));
        r.at(13, () -> r.use(ImpurityMaterials.create(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand())));
        r.at(15, () -> { r.use(new ItemStack(Items.CHARCOAL)); r.check("SMELT"); });
        r.at(30, () -> { h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == 0, "No free heat"); r.use(tube); });
        r.at(52, () -> {
            hearth.tick(); var paid = hearth.saveWithoutMetadata(); hearth.load(paid.copy()); hearth.tick();
            h.assertTrue(paid.equals(hearth.saveWithoutMetadata()), "Reload preserves draft and same-tick payment");
            h.setBlock(POS.below(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        });
        r.at(92, () -> {
            int progress = hearth.saveWithoutMetadata().getInt("Progress");
            h.assertTrue(progress >= 22 && progress <= 23, "An extinguished fire freezes draft");
            h.setBlock(POS.below(), Blocks.CAMPFIRE.defaultBlockState());
        });
        for (int tick : List.of(145, 215, 285)) r.at(tick, () -> r.use(tube));
        r.at(356, () -> { r.check("LIQUID"); r.use(new ItemStack(Items.STICK)); r.check("COOL"); });
        r.at(409, () -> { r.check("COOL"); hearth.load(hearth.saveWithoutMetadata()); });
        r.at(466, () -> {
            r.check("CAST"); r.use(ItemStack.EMPTY); r.check("EMPTY");
            var inv = player.getInventory();
            h.assertTrue(inv.countItem(Items.COPPER_INGOT) == 1 && inv.countItem(PrimitiveStartContent.CLAY_RETORT.get()) == 1,
                    "One vanilla ingot and the original pot");
            int i = inv.findSlotMatchingItem(new ItemStack(Items.COPPER_INGOT));
            var tool = craft(player, inv.removeItemNoUpdate(i));
            h.assertTrue(tool.is(PrimitiveStartContent.COPPER_HAMMER.get()) && !MaterialProfiles.isRefiningAllowed(tool), "Actual ingot consumed by hand crafting");
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        });
        r.at(468, () -> {
            var tool = player.getMainHandItem();
            r.use(ore(false));
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        });
        r.at(470, () -> {
            try (group) {
                r.use(player.getMainHandItem()); r.check("BROKEN");
                h.assertTrue(player.getMainHandItem().getDamageValue() == 1, "One copper hammer blow for the next batch");
                h.setBlock(POS, Blocks.AIR);
                h.assertTrue(!hearth.interact(player) && hearth.drain().isEmpty(), "Detached hearth cannot repeat the batch");
            }
            h.succeed();
        });
    }
}
