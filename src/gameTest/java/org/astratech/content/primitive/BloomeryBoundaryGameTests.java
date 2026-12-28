package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BloomeryBoundaryGameTests {
    private static final BlockPos SITE = new BlockPos(3, 3, 3);

    private static BloomeryEntity place(GameTestHelper h) {
        h.setBlock(SITE.below(2), Blocks.STONE);
        h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE, PrimitiveStartContent.BLOOMERY.get());
        return (BloomeryEntity) h.getLevel().getBlockEntity(h.absolutePos(SITE));
    }

    private static NonNullList<ItemStack> charge(boolean paid) {
        var sorted = BloomeryProcess.sort(ImpurityMaterials.create(SteelMaterials.source().childLedger(1)));
        var slots = NonNullList.withSize(8, ItemStack.EMPTY);
        slots.set(0, ImpurityMaterials.create(sorted.concentrate()));
        slots.set(1, ImpurityMaterials.create(sorted.rejects()));
        if (paid) {
            slots.set(2, ImpurityMaterials.create(BloomeryProcess.REDUCTANT));
            slots.set(3, ImpurityMaterials.create(BloomeryProcess.FLUE));
            slots.set(4, ImpurityMaterials.create(BloomeryProcess.ASH));
        }
        return slots;
    }

    private static CompoundTag state(String stage, NonNullList<ItemStack> slots) {
        var tag = new CompoundTag();
        tag.putString("Stage", stage);
        ContainerHelper.saveAllItems(tag, slots);
        return tag;
    }

    private static NonNullList<ItemStack> read(BloomeryEntity furnace) {
        var slots = NonNullList.withSize(8, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(furnace.saveWithoutMetadata(), slots);
        return slots;
    }

    @GameTest(template = "empty", batch = "bloomery_boundaries")
    public static void reserveBloomeryOutputsBeforePayingAndRejectDuplicateUse(GameTestHelper h) {
        var furnace = place(h);
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var fuel = new ItemStack(Items.CHARCOAL, 6);
            player.setItemInHand(InteractionHand.MAIN_HAND, fuel);
            for (int slot : List.of(2, 3, 4, 5, 6, 7)) {
                var blocked = charge(false);
                blocked.set(slot, new ItemStack(Items.FLINT, 64));
                furnace.load(state("SORTED", blocked));
                furnace.interact(player);
                var actual = read(furnace);
                h.assertTrue(fuel.getCount() == 6 && furnace.saveWithoutMetadata().getString("Stage").equals("SORTED"),
                        "Reserve output before burning fuel, slot " + slot);
                for (int i = 0; i < blocked.size(); i++) h.assertTrue(ItemStack.matches(actual.get(i), blocked.get(i)),
                        "Blocked heat changed slot " + i);
            }
            furnace.load(state("SORTED", charge(false)));
            furnace.interact(player);
            var saved = furnace.saveWithoutMetadata();
            furnace.load(saved.copy());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get()));
            furnace.interact(player);
            var on = PrimitiveStartConfig.enabled();
            var actual = read(furnace);
            h.assertTrue(saved.equals(furnace.saveWithoutMetadata()) && fuel.getCount() == (on ? 3 : 6)
                    && saved.getString("Stage").equals(on ? "REDUCE" : "SORTED") && saved.getInt("Draft") == 0
                    && BloomeryProcess.paid(actual.get(2), actual.get(3), actual.get(4)) == on,
                    "Reload must preserve payment and reject a second interaction in the same tick");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "bloomery_boundaries")
    public static void paidBlastPausesWithoutFireOrVentAndAdvancesOnlyOnce(GameTestHelper h) {
        var furnace = place(h);
        var slots = charge(true);
        var saved = state("REDUCE", slots);
        saved.putInt("Progress", 477);
        saved.putInt("Draft", 3);
        furnace.load(saved);
        var before = furnace.saveWithoutMetadata();
        h.setBlock(SITE.below(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        furnace.tick();
        h.assertTrue(before.equals(furnace.saveWithoutMetadata()), "Extinguishing the fire retains the paid draft");
        h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE.above(), Blocks.STONE);
        furnace.tick();
        h.assertTrue(before.equals(furnace.saveWithoutMetadata()), "A blocked vent suspends heat progression");
        h.setBlock(SITE.above(), Blocks.AIR);
        slots.set(6, new ItemStack(Items.FLINT, 64));
        ContainerHelper.saveAllItems(saved, slots);
        furnace.load(saved);
        var blocked = furnace.saveWithoutMetadata();
        furnace.tick();
        h.assertTrue(blocked.equals(furnace.saveWithoutMetadata()), "A blocked product slot protects paid progress");
        furnace.load(before.copy());
        furnace.tick();
        var once = furnace.saveWithoutMetadata();
        int ticks = PrimitiveStartConfig.enabled() ? 1 : 0;
        furnace.load(once.copy());
        furnace.tick();
        h.assertTrue(once.equals(furnace.saveWithoutMetadata()) && once.getInt("Progress") == 477 + ticks
                && once.getInt("Draft") == 3 - ticks, "One heat tick after resuming, even across reload");
        var corrupt = once.copy();
        corrupt.putInt("Draft", 61);
        furnace.load(corrupt);
        furnace.tick();
        h.assertTrue(furnace.saveWithoutMetadata().getString("Stage").equals("RECOVER")
                && furnace.drain().size() == 5 && furnace.drain().isEmpty(), "Malformed draft allows one recovery, no product");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "bloomery_boundaries", timeoutTicks = 230)
    public static void coolDismantleAndReheatWithMatchingSlag(GameTestHelper h) {
        var old = place(h);
        var slots = charge(true);
        var heat = BloomeryProcess.reduce(slots.get(0), slots.get(2), slots.get(3), slots.get(4));
        var first = BloomeryProcess.hammer(ImpurityMaterials.create(heat.bloom()), ItemStack.EMPTY, 0);
        slots.set(0, ImpurityMaterials.create(first.bloom()));
        slots.set(2, ImpurityMaterials.create(heat.carbon()));
        slots.set(3, ImpurityMaterials.create(heat.gas()));
        slots.set(5, ImpurityMaterials.create(first.slag()));
        var hot = state("HOT", slots);
        hot.putInt("Blows", 1);
        hot.putLong("HotUntil", h.getLevel().getGameTime());
        old.load(hot);
        old.tick();
        boolean on = PrimitiveStartConfig.enabled();
        var cold = old.saveWithoutMetadata();
        h.assertTrue(cold.getString("Stage").equals(on ? "COLD" : "HOT") && cold.getInt("Blows") == 1,
                "Expired bloom retains the paid hammer work, disabled hearth stays frozen");
        h.setBlock(SITE, Blocks.AIR);
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(SITE)).inflate(.4));
        h.assertTrue(drops.size() == 6 && old.drain().isEmpty(), "Break drops the six paid stacks exactly once");
        var carried = NonNullList.withSize(6, ItemStack.EMPTY);
        for (int i = 0; i < carried.size(); i++) {
            var expected = slots.get(i);
            var found = drops.stream().filter(e -> ItemStack.matches(expected, e.getItem())).toList();
            h.assertTrue(found.size() == 1, "Retain exact spent or partially worked lot " + i);
            carried.set(i, found.get(0).getItem().copy());
            found.get(0).discard();
        }
        var replacement = place(h);
        var group = new GameTestPlayers(h);
        var player = group.create();
        var fuel = new ItemStack(Items.CHARCOAL, 2);
        var hammer = new ItemStack(PrimitiveStartContent.STONE_HAMMER.get());
        var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
        class Route {
            void at(int delay, Runnable action) {
                h.runAfterDelay(delay, () -> {
                    try { action.run(); }
                    catch (Error | RuntimeException failure) { group.close(); throw failure; }
                });
            }
            void use(ItemStack held, String stage) {
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
                replacement.interact(player);
                var tag = replacement.saveWithoutMetadata();
                h.assertTrue(tag.getString("Stage").equals(stage), "Expected " + stage + " got " + tag.getString("Stage"));
            }
        }
        var r = new Route();
        r.at(1, () -> {
            var bloom = carried.get(0);
            player.setItemInHand(InteractionHand.MAIN_HAND, bloom);
            old.tick();
            h.assertTrue(!old.interact(player) && old.drain().isEmpty() && !bloom.isEmpty() && replacement != old,
                    "Stale block reference cannot take a recovered bloom or return products");
            r.use(bloom, on ? "COLD" : "EMPTY");
            h.assertTrue(bloom.isEmpty() == on, "Reinserting the recovered bloom follows the server rule");
            if (!on) { group.close(); h.succeed(); }
        });
        if (!on) return;
        r.at(3, () -> { r.use(fuel, "COLD"); h.assertTrue(fuel.getCount() == 2, "Missing slag blocks payment"); });
        r.at(5, () -> { r.use(carried.get(1), "COLD"); h.assertTrue(!carried.get(1).isEmpty(), "Sorting rejects cannot stand in for expelled slag"); });
        r.at(7, () -> { r.use(carried.get(5), "COLD"); h.assertTrue(carried.get(5).isEmpty(), "Load the recovered slag"); });
        r.at(9, () -> { r.use(hammer, "COLD"); h.assertTrue(!hammer.isDamaged(), "No cold forging or tool wear"); });
        r.at(11, () -> {
            r.use(fuel, "REHEAT");
            replacement.load(replacement.saveWithoutMetadata());
            r.use(fuel, "REHEAT");
            h.assertTrue(fuel.getCount() == 1, "Pay for one reheat only");
        });
        r.at(13, () -> r.use(tube, "REHEAT"));
        r.at(79, () -> r.use(tube, "REHEAT"));
        r.at(145, () -> {
            r.use(hammer, "REHEATED");
            var once = replacement.saveWithoutMetadata();
            replacement.load(once.copy());
            r.use(hammer, "REHEATED");
            h.assertTrue(once.equals(replacement.saveWithoutMetadata()) && once.getInt("Blows") == 2
                    && hammer.getDamageValue() == 1, "First reheat strike resumes the old work only once");
        });
        r.at(147, () -> { r.use(hammer, "REHEATED"); h.assertTrue(hammer.getDamageValue() == 1, "Strike interval survives reload"); });
        for (int i = 1; i <= 3; i++) r.at(145 + 6 * i, () -> r.use(hammer, "REHEATED"));
        r.at(169, () -> {
            r.use(hammer, "DONE");
            var actual = read(replacement);
            h.assertTrue(hammer.getDamageValue() == 5 && ItemStack.matches(actual.get(6), new ItemStack(Items.IRON_INGOT))
                    && HearthCopper.read(actual.get(5)).totalMicrograms() == 329_600_000_000L
                    && HearthCopper.read(actual.get(0)).totalMicrograms() == 1_120_000_000_000L - org.astratech.material.MaterialProfiles.IRON_INGOT_MICROGRAMS
                    && HearthBronze.paid(actual.get(2), actual.get(3), actual.get(4)), "Five more blows yield one bar with heel, slag and spent reheat charge");
            group.close();
            h.succeed();
        });
    }
}
