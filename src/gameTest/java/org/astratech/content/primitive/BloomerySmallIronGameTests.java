package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BloomerySmallIronGameTests {
    private static final BlockPos SITE = new BlockPos(3, 3, 3);
    private static final long UNIT = MaterialProfiles.IRON_NUGGET_MICROGRAMS;
    private static final MaterialLot IRON = MaterialLot.fixed(MaterialDefinitions.pureElement("iron"));
    private static ItemStack packet(MaterialLedger batch) { return ImpurityMaterials.create(batch); }
    private static ItemStack iron(long mass) { return packet(MaterialLedger.of(IRON, mass)); }
    private static BloomeryEntity place(GameTestHelper h) {
        h.setBlock(SITE.below(2), Blocks.STONE); h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE, PrimitiveStartContent.BLOOMERY.get());
        return (BloomeryEntity) h.getLevel().getBlockEntity(h.absolutePos(SITE));
    }
    private static NonNullList<ItemStack> slots(BloomeryEntity f) {
        var result = NonNullList.withSize(8, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(f.saveWithoutMetadata(), result); return result;
    }
    private static void use(BloomeryEntity f, ServerPlayer p, ItemStack held) {
        p.setItemInHand(InteractionHand.MAIN_HAND, held); f.interact(p);
    }
    private static CompoundTag state(String stage, boolean paid) {
        var slots = NonNullList.withSize(8, ItemStack.EMPTY);
        slots.set(0, iron(64 * UNIT)); slots.set(1, iron(7));
        if (paid) {
            slots.set(2, packet(HearthCopper.REDUCTANT)); slots.set(3, packet(HearthCopper.FLUE)); slots.set(4, packet(HearthCopper.ASH));
        }
        var tag = new CompoundTag(); tag.putString("Stage", stage); ContainerHelper.saveAllItems(tag, slots); return tag;
    }

    @GameTest(template = "empty")
    public static void oneIngotYields180SmallBilletsAcrossThreeExactHeats(GameTestHelper h) {
        var stock = new ItemStack(Items.IRON_INGOT); var source = BloomeryIron.read(stock); int total = 0;
        for (int n : new int[]{64, 64, 52}) {
            var before = stock.save(new CompoundTag()); var cut = BloomeryIron.prepare(stock);
            h.assertTrue(cut != null && before.equals(stock.save(new CompoundTag())), "Planning does not modify feed");
            var hot = BloomeryIron.read(cut.hot()); var cold = BloomeryIron.read(cut.cold());
            h.assertTrue(hot.plus(cold).equals(BloomeryIron.read(stock)) && hot.totalMicrograms() == n * UNIT,
                    "Split this heat's billets, retain original lot on both sides");
            var product = BloomeryIron.product(cut.hot(), cut.cold());
            h.assertTrue(product != null && product.is(Items.IRON_NUGGET) && product.getCount() == n, "Canonical product stack");
            total += n; stock = cut.cold();
        }
        h.assertTrue(total == 180 && stock.isEmpty()
                && source.elementalComposition().equals(MaterialProfiles.require(new ItemStack(Items.IRON_NUGGET)).times(total)),
                "Existing calibrated volumes give 180 nuggets, with no mass created or lost");
        var steel = BloomerySteel.carburize(new ItemStack(Items.IRON_INGOT), packet(HearthCopper.REDUCTANT),
                packet(HearthCopper.FLUE), packet(HearthCopper.ASH));
        var cut = BloomeryIron.prepare(packet(steel.ironTail()));
        h.assertTrue(cut != null && BloomeryIron.read(cut.hot()).plus(BloomeryIron.read(cut.cold())).equals(steel.ironTail())
                && BloomeryIron.product(cut.hot(), cut.cold()) != null, "Use actual unalloyed iron from carburizing");
        var sponge = packet(MaterialLedger.of(SteelMaterials.reducedIronLot(), 70 * UNIT + 7)); cut = BloomeryIron.prepare(sponge);
        h.assertTrue(cut != null && BloomeryIron.read(cut.hot()).plus(BloomeryIron.read(cut.cold())).equals(HearthCopper.read(sponge))
                && BloomeryIron.product(cut.hot(), cut.cold()) != null, "Keep actual sponge lot");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void rejectDirtyIronAndNoncanonicalPackets(GameTestHelper h) {
        var good = iron(64 * UNIT); var edited = good.copy(); edited.getOrCreateTag().putBoolean("edited", true);
        var mixed = packet(HearthCopper.read(good).plus(HearthCopper.ASH));
        for (var invalid : List.of(ItemStack.EMPTY, iron(UNIT - 1), good.copyWithCount(2), edited, mixed,
                new ItemStack(Items.IRON_NUGGET), new ItemStack(org.astratech.content.steel.SteelContent.STEEL_INGOT.get()))) {
            var before = invalid.save(new CompoundTag());
            h.assertTrue(BloomeryIron.prepare(invalid) == null && before.equals(invalid.save(new CompoundTag())), "Keep rejected feed");
        }
        h.assertTrue(BloomeryIron.product(new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY) == null
                && BloomeryIron.product(iron(65 * UNIT), ItemStack.EMPTY) == null
                && BloomeryIron.product(iron(UNIT + 1), ItemStack.EMPTY) == null
                && BloomeryIron.product(good, packet(MaterialLedger.of(SteelMaterials.reducedIronLot(), 7))) == null,
                "Require an exact hot portion and matching cold lot");
        var f = place(h); f.load(state("HOT_SMALL_IRON", false));
        h.assertTrue(f.saveWithoutMetadata().getString("Stage").equals("RECOVER") && f.drain().size() == 2,
                "Unpaid forged heat only recovers both original packets");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "small_iron_boundaries")
    public static void reserveEverySlotAndSpendOnceAfterReload(GameTestHelper h) {
        var expected = System.getProperty("astratech.test.primitiveExpected");
        h.assertTrue(expected == null || PrimitiveStartConfig.enabled() == Boolean.parseBoolean(expected), "Requested server rule");
        var f = place(h);
        try (var players = new GameTestPlayers(h)) {
            var p = players.create(); var fuel = new ItemStack(Items.CHARCOAL, 2);
            for (int bad = 1; bad < 8; bad++) {
                var tag = new CompoundTag(); tag.putString("Stage", "SMALL_IRON");
                var stock = NonNullList.withSize(8, ItemStack.EMPTY); stock.set(0, iron(100 * UNIT + 7)); stock.set(bad, new ItemStack(Items.FLINT));
                ContainerHelper.saveAllItems(tag, stock); f.load(tag); use(f, p, fuel);
                h.assertTrue(fuel.getCount() == 2, "No payment with occupied slot " + bad);
                for (int i = 0; i < 8; i++) h.assertTrue(ItemStack.matches(stock.get(i), slots(f).get(i)), "Keep every stack");
            }
            var tag = new CompoundTag(); tag.putString("Stage", "SMALL_IRON");
            var stock = NonNullList.withSize(8, ItemStack.EMPTY); stock.set(0, iron(100 * UNIT + 7)); ContainerHelper.saveAllItems(tag, stock);
            f.load(tag); use(f, p, fuel); var once = f.saveWithoutMetadata(); f.load(once.copy()); use(f, p, fuel);
            boolean on = PrimitiveStartConfig.enabled();
            h.assertTrue(once.equals(f.saveWithoutMetadata()) && fuel.getCount() == (on ? 1 : 2)
                    && once.getString("Stage").equals(on ? "HEAT_SMALL_IRON" : "SMALL_IRON"), "One payment across reload");
            if (on) h.assertTrue(BloomeryIron.read(slots(f).get(0)).totalMicrograms() == 64 * UNIT
                    && BloomeryIron.read(slots(f).get(1)).totalMicrograms() == 36 * UNIT + 7, "Cold stock stays separate");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "small_iron_boundaries")
    public static void paidHeatPausesAndAdvancesOncePerTick(GameTestHelper h) {
        var f = place(h); var tag = state("HEAT_SMALL_IRON", true); tag.putInt("Progress", 118); tag.putInt("Draft", 2);
        f.load(tag); var before = f.saveWithoutMetadata();
        h.setBlock(SITE.below(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false)); f.tick();
        h.assertTrue(before.equals(f.saveWithoutMetadata()), "No fire, no progress");
        h.setBlock(SITE.below(), Blocks.CAMPFIRE); h.setBlock(SITE.above(), Blocks.STONE); f.tick();
        h.assertTrue(before.equals(f.saveWithoutMetadata()), "Blocked vent, no progress");
        h.setBlock(SITE.above(), Blocks.AIR); f.tick(); var once = f.saveWithoutMetadata(); f.load(once.copy()); f.tick();
        h.assertTrue(once.equals(f.saveWithoutMetadata()) && once.getInt("Progress") == (PrimitiveStartConfig.enabled() ? 119 : 118),
                "One step across reload, disabled opening stays frozen");
        var corrupt = once.copy(); corrupt.putInt("Draft", 61); f.load(corrupt);
        h.assertTrue(f.saveWithoutMetadata().getString("Stage").equals("RECOVER") && f.drain().size() == 5,
                "Bad progress preserves both iron packets and every residue");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "small_iron_boundaries")
    public static void dismantleRetainsBothIronLotsAndStaleReferenceCannotWork(GameTestHelper h) {
        var f = place(h); f.load(state("HEAT_SMALL_IRON", true)); var expected = slots(f); h.setBlock(SITE, Blocks.AIR);
        var drops = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(h.absolutePos(SITE)).inflate(.4));
        h.assertTrue(drops.size() == 5 && f.drain().isEmpty(), "Every stock and residue drops once");
        for (var item : expected) if (!item.isEmpty()) h.assertTrue(drops.stream().filter(e -> ItemStack.matches(e.getItem(), item)).count() == 1,
                "Actual dismantled lot");
        try (var players = new GameTestPlayers(h)) {
            var p = players.create(); var fuel = new ItemStack(Items.CHARCOAL); use(f, p, fuel); f.tick();
            h.assertTrue(fuel.getCount() == 1 && f.drain().isEmpty(), "Removed entity cannot act");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "small_iron_boundaries", timeoutTicks = 260)
    public static void reheatRetainsBlowsThenMakeActualCrusherChute(GameTestHelper h) {
        var f = place(h); var tag = state("HOT_SMALL_IRON", true);
        tag.putInt("Blows", 2); tag.putLong("HotUntil", h.getLevel().getGameTime()); f.load(tag); f.tick();
        var players = new GameTestPlayers(h); var p = players.create();
        var hammer = new ItemStack(PrimitiveStartContent.FORGE_HAMMER.get()); var fuel = new ItemStack(Items.CHARCOAL, 2);
        var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
        class Route {
            FormingMenu menu;
            void at(int tick, Runnable step) { h.runAfterDelay(tick, () -> {
                try { step.run(); } catch (Error | RuntimeException failure) { players.close(); throw failure; }
            }); }
            void use(ItemStack held) { BloomerySmallIronGameTests.use(f, p, held); }
        }
        var r = new Route();
        if (!PrimitiveStartConfig.enabled()) {
            use(f, p, fuel); use(f, p, ItemStack.EMPTY);
            h.assertTrue(fuel.getCount() == 2 && f.drain().isEmpty() && p.getInventory().countItem(Items.IRON_NUGGET) == 0,
                    "Disabled route recovers stock, never produces nuggets");
            players.close(); h.succeed(); return;
        }
        h.assertTrue(f.saveWithoutMetadata().getString("Stage").equals("COLD_SMALL_IRON"), "Expired work cools");
        r.at(1, () -> { r.use(hammer); h.assertTrue(!hammer.isDamaged(), "Cannot cold forge"); });
        r.at(3, () -> {
            r.use(fuel); var once = f.saveWithoutMetadata(); f.load(once.copy()); r.use(fuel);
            h.assertTrue(once.equals(f.saveWithoutMetadata()) && fuel.getCount() == 1 && once.getInt("Blows") == 2, "One reheat, retain blows");
            var recovered = MaterialLedger.EMPTY;
            for (var item : p.getInventory().items) recovered = recovered.plus(HearthCopper.read(item));
            h.assertTrue(recovered.equals(HearthCopper.REDUCTANT.plus(HearthCopper.FLUE).plus(HearthCopper.ASH)), "Old residues returned intact");
            p.getInventory().clearContent();
        });
        r.at(5, () -> r.use(tube)); r.at(71, () -> r.use(tube));
        r.at(139, () -> {
            r.use(hammer); var once = f.saveWithoutMetadata(); f.load(once.copy()); r.use(hammer);
            h.assertTrue(once.equals(f.saveWithoutMetadata()) && hammer.getDamageValue() == 1, "One blow across reload");
        });
        r.at(141, () -> { r.use(hammer); h.assertTrue(hammer.getDamageValue() == 1, "Strike spacing"); });
        r.at(145, () -> r.use(hammer)); r.at(151, () -> r.use(hammer)); r.at(157, () -> r.use(hammer));
        r.at(160, () -> {
            var actual = slots(f);
            h.assertTrue(actual.get(0).isEmpty() && actual.get(6).is(Items.IRON_NUGGET) && actual.get(6).getCount() == 64
                    && BloomeryIron.read(actual.get(1)).totalMicrograms() == 7 && hammer.getDamageValue() == 4, "Only hot iron becomes billets");
            for (int i = 0; i < p.getInventory().items.size(); i++) p.getInventory().setItem(i, new ItemStack(Items.FLINT, 64));
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); var before = f.saveWithoutMetadata(); r.use(ItemStack.EMPTY);
            h.assertTrue(before.equals(f.saveWithoutMetadata()), "One hand slot cannot accept all outputs"); p.getInventory().clearContent();
        });
        r.at(162, () -> { r.use(ItemStack.EMPTY); h.assertTrue(f.drain().isEmpty() && p.getInventory().countItem(Items.IRON_NUGGET) == 64, "Recover once"); });
        r.at(164, () -> {
            var input = BloomeryIron.read(iron(64 * UNIT + 7)).elementalComposition()
                    .plus(MaterialProfiles.require(new ItemStack(Items.CHARCOAL))).plus(HearthCopper.AIR.elementalComposition());
            var output = MaterialLedger.EMPTY;
            for (var stack : p.getInventory().items) if (!stack.isEmpty() && !stack.is(Items.IRON_NUGGET)) output = output.plus(HearthCopper.read(stack));
            h.assertTrue(input.equals(output.elementalComposition().plus(MaterialProfiles.require(new ItemStack(Items.IRON_NUGGET)).times(64))),
                    "Iron, charcoal and air close against every retained output");
            ItemStack nugget = ItemStack.EMPTY;
            for (var stack : p.getInventory().items) if (stack.is(Items.IRON_NUGGET)) { nugget = stack.split(1); break; }
            var tablePos = h.absolutePos(SITE.east(2)); h.getLevel().setBlockAndUpdate(tablePos, Blocks.CRAFTING_TABLE.defaultBlockState());
            var menu = new CraftingMenu(74, p.getInventory(), ContainerLevelAccess.create(h.getLevel(), tablePos)); p.containerMenu = menu;
            var plate = new ItemStack(EngineeringItems.COPPER_PLATE.get()); var rod = new ItemStack(EngineeringItems.COPPER_ROD.get());
            menu.getSlot(1).set(plate.copy()); menu.getSlot(3).set(plate.copy()); menu.getSlot(4).set(nugget); menu.getSlot(5).set(rod);
            var bill = MaterialProfiles.require(plate).times(2).plus(MaterialProfiles.require(rod)).plus(MaterialProfiles.require(nugget));
            menu.clicked(0, 0, ClickType.PICKUP, p); var result = menu.getCarried();
            h.assertTrue(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(result.getItem()).toString().equals("astratech:fine_chute")
                    && result.getCount() == 1 && MaterialProfiles.require(result).equals(bill), "Actual mass-checked chute consumes forged nugget");
            for (int i = 1; i <= 9; i++) h.assertTrue(!menu.getSlot(i).hasItem(), "Consume each part once");
            menu.setCarried(ItemStack.EMPTY); p.closeContainer();
            h.getLevel().setBlockAndUpdate(tablePos, FormingContent.MANUAL_FORMING_PRESS.get().defaultBlockState());
            p.teleportTo(h.getLevel(), tablePos.getX() + .5, tablePos.getY(), tablePos.getZ() + 1.5, 180, 20);
            var press = (FormingBlockEntity) h.getLevel().getBlockEntity(tablePos);
            r.menu = (FormingMenu) press.createMenu(75, p.getInventory(), p); p.containerMenu = r.menu;
            int selected = -1;
            for (int i = 0; i < r.menu.recipes().size(); i++) if (r.menu.recipes().get(i).id().toString().equals("astratech:forming/material_canister")) selected = i;
            h.assertTrue(selected >= 0 && r.menu.clickMenuButton(p, FormingMenu.SELECT_RECIPE_BASE + selected), "Select actual canister recipe");
            for (var stack : p.getInventory().items) if (stack.is(Items.IRON_NUGGET)) { r.menu.setCarried(stack.split(1)); break; }
            r.menu.clicked(FormingBlockEntity.INPUT, 0, ClickType.PICKUP, p);
            h.assertTrue(r.menu.getCarried().isEmpty(), "Load second actually forged nugget");
        });
        for (int i = 0; i < 10; i++) r.at(166 + 6 * i,
                () -> h.assertTrue(r.menu.clickMenuButton(p, FormingMenu.APPLY_STROKE), "Paid manual forming stroke"));
        r.at(224, () -> {
            r.menu.clicked(FormingBlockEntity.OUTPUT, 0, ClickType.PICKUP, p);
            var result = r.menu.getCarried();
            h.assertTrue(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(result.getItem()).toString().equals("astratech:material_canister")
                    && result.getCount() == 1 && MaterialProfiles.require(result).equals(MaterialProfiles.require(new ItemStack(Items.IRON_NUGGET))),
                    "Forged nugget becomes one canister with the same mass");
            r.menu.setCarried(ItemStack.EMPTY); p.closeContainer(); players.close(); h.succeed();
        });
    }
}
