package org.astratech.content.primitive;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.VanillaPackResources;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.storage.loot.Deserializers;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.functions.SetItemCountFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.providers.number.ConstantValue;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.event.LootTableLoadEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CampfireRecoveryGameTests {
    private static final BlockPos FIRE = new BlockPos(3, 2, 3);
    private static final InteractionHand MAIN = InteractionHand.MAIN_HAND, OFF = InteractionHand.OFF_HAND;
    private static final String KEY = "astratech:recover_campfire_frame";
    private static final ResourceLocation TABLE = ResourceLocation.withDefaultNamespace("blocks/campfire");
    private static final ResourceLocation FILE = ResourceLocation.withDefaultNamespace("loot_tables/blocks/campfire.json");
    private CampfireRecoveryGameTests() { }

    @GameTest(template = "empty", batch = "campfire_recovery")
    public static void craftPlaceBreakCollectAndRepeatWithoutMakingFuel(GameTestHelper h) {
        String report;
        try (var group = new GameTestPlayers(h)) {
            var p = setup(h, group);
            var frame = craft(h, p);
            var bom = MaterialProfiles.require(new ItemStack(Items.OAK_LOG)).times(3)
                    .plus(MaterialProfiles.require(new ItemStack(Items.STICK)).times(3));
            h.assertTrue(MaterialProfiles.require(frame).equals(bom) && !MaterialProfiles.isRefiningAllowed(frame)
                    && ForgeHooks.getBurnTime(frame, RecipeType.SMELTING) == 0 && !HearthCopper.fuel(frame),
                    "The frame is the original timber assembly, not fuel or refining stock");
            var level = h.getLevel();
            var entry = level.getServer().getResourceManager().getResource(FILE).orElseThrow();
            h.assertTrue(entry.isBuiltin() && entry.sourcePackId().equals("vanilla") && entry.source().getClass() == VanillaPackResources.class, "Fixture must exercise the actual vanilla resource: " + entry.sourcePackId());
            int cycles = enabled() ? 3 : 1;
            for (int n = 0; n < cycles; n++) {
                place(h, p, MAIN, frame);
                h.assertTrue(marked(h) == enabled() && lit(h) != enabled(), "Fresh placement follows the effective survival rule");
                var actual = collect(h, p, new ItemStack(Items.IRON_AXE));
                h.assertTrue(actual.size() == 1, "Exactly one frame or charcoal stack per break");
                verifyReward(h, actual, enabled());
                if (enabled()) {
                    h.assertTrue(count(p, Items.CAMPFIRE) == 1 && count(p, Items.CHARCOAL) == 0, "A break cannot manufacture fuel");
                    frame = take(p, Items.CAMPFIRE);
                    h.assertTrue(MaterialProfiles.isUnmodifiedFeed(frame) && MaterialProfiles.require(frame).equals(bom), "The picked-up frame keeps its original structural BOM");
                } else h.assertTrue(count(p, Items.CAMPFIRE) == 0 && count(p, Items.CHARCOAL) == 2, "Disabled vanilla drops are intact");
            }
            namedFrames(h, setup(h, group));
            report = "cycles=" + cycles + " fuel_ticks=0 charcoal=" + (enabled() ? 0 : 2) + " anvil=64 clear=1";
        }
        done(h, "craft", report);
    }

    @GameTest(template = "empty", batch = "campfire_recovery")
    public static void ignitionDousingReloadAndFoodPreserveExactStacks(GameTestHelper h) {
        String report;
        try (var group = new GameTestPlayers(h)) {
            var p = setup(h, group);
            place(h, p, MAIN, new ItemStack(Items.CAMPFIRE));
            if (lit(h)) use(h, p, new ItemStack(Items.IRON_SHOVEL));
            h.assertTrue(!lit(h), "Dry unlit fire ready to kindle");
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL));
            h.assertTrue(lit(h) && marked(h) == enabled(), "Ignition is not fresh placement or carbonization");
            verifyReward(h, preview(h, p, ItemStack.EMPTY), enabled());
            use(h, p, new ItemStack(Items.IRON_SHOVEL));
            h.assertTrue(!lit(h) && marked(h) == enabled(), "Dousing cannot reset frame ownership");
            verifyReward(h, preview(h, p, ItemStack.EMPTY), enabled());
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL));
            var foods = List.of(Items.BEEF, Items.PORKCHOP, Items.CHICKEN, Items.POTATO);
            for (int i = 0; i < foods.size(); i++) {
                var raw = new ItemStack(foods.get(i));
                raw.getOrCreateTag().putString("other:batch", "lot-" + i);
                use(h, p, raw);
                h.assertTrue(p.getMainHandItem().isEmpty(), "The cookable ingredient was paid exactly once");
            }
            var original = fire(h);
            original.getPersistentData().putLong("other:payload", 6123L);
            var pos = h.absolutePos(FIRE);
            var saved = original.saveWithFullMetadata();
            var restored = (CampfireBlockEntity) BlockEntity.loadStatic(pos, h.getBlockState(FIRE), saved.copy());
            h.assertTrue(restored != null && restored != original && restored.saveWithFullMetadata().equals(saved), "Round trip every BE tag and cooking slot");
            h.getLevel().removeBlockEntity(pos);
            h.getLevel().setBlockEntity(restored);
            h.assertTrue(fire(h) == restored && marked(h) == enabled() && restored.getPersistentData().getLong("other:payload") == 6123L,
                    "Reattached vanilla campfire retains the ownership marker and foreign Forge data");
            var drops = collect(h, p, new ItemStack(Items.IRON_AXE));
            h.assertTrue(drops.size() == 5, "The campfire and all four distinct cooking items drop, once each: " + drops);
            verifyReward(h, drops, enabled());
            for (int i = 0; i < foods.size(); i++) {
                var food = take(p, foods.get(i));
                h.assertTrue(food.getCount() == 1 && food.hasTag() && food.getTag().size() == 1
                        && food.getTag().getString("other:batch").equals("lot-" + i), "Exact pickup of cooking lot " + i);
            }
            h.assertTrue(restored.getItems().stream().allMatch(ItemStack::isEmpty), "No second copy left in the detached cooking slots");
            report = "relit=2 foods=4 restored=true";
        }
        done(h, "cooking", report);
    }

    @GameTest(template = "empty", batch = "campfire_recovery")
    public static void naturalCreativeSilkTouchAndOldMarkersAreIndependent(GameTestHelper h) {
        String report;
        try (var group = new GameTestPlayers(h)) {
            var p = setup(h, group);
            h.setBlock(FIRE, Blocks.CAMPFIRE);
            use(h, p, new ItemStack(Items.IRON_SHOVEL));
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL));
            h.assertTrue(!marked(h) && lit(h), "An existing world fire never becomes a player-placed fire by relighting it");
            verifyReward(h, collect(h, p, new ItemStack(Items.IRON_AXE)), false);
            p.setGameMode(GameType.CREATIVE);
            place(h, p, MAIN, new ItemStack(Items.CAMPFIRE));
            h.assertTrue(!marked(h) && lit(h) && p.getMainHandItem().getCount() == 1, "Creative placement is unmodified");
            p.setGameMode(GameType.SURVIVAL);
            verifyReward(h, collect(h, p, new ItemStack(Items.IRON_AXE)), false);
            place(h, p, MAIN, new ItemStack(Items.CAMPFIRE));
            var silk = new ItemStack(Items.IRON_AXE);
            silk.enchant(Enchantments.SILK_TOUCH, 1);
            verifyReward(h, collect(h, p, silk), true);
            place(h, p, MAIN, new ItemStack(Items.CAMPFIRE));
            var data = fire(h).getPersistentData();
            data.putBoolean(KEY, true); // A saved enabled-world fire in either configuration.
            verifyReward(h, preview(h, p, ItemStack.EMPTY), enabled());
            data.putString(KEY, "foreign");
            verifyReward(h, preview(h, p, ItemStack.EMPTY), false);
            h.assertTrue("foreign".equals(data.getString(KEY)), "Unexpected marker shape is not rewritten");
            data.putBoolean(KEY, true);
            p.setGameMode(GameType.CREATIVE);
            verifyReward(h, preview(h, p, ItemStack.EMPTY), false);
            h.assertTrue(p.gameMode.destroyBlock(h.absolutePos(FIRE)) && entities(h).isEmpty(), "Creative destruction produces no reward");
            h.setBlock(FIRE, Blocks.SOUL_CAMPFIRE);
            h.assertTrue(!marked(h), "A soul campfire remains unmarked");
            report = "unmarked=2 silk=1 creative_drops=0";
        }
        done(h, "ownership", report);
    }

    @GameTest(template = "empty", batch = "campfire_recovery")
    public static void offhandWaterloggedAndTaggedCampfires(GameTestHelper h) {
        String report;
        try (var group = new GameTestPlayers(h)) {
            var p = setup(h, group);
            h.setBlock(FIRE, Blocks.WATER);
            place(h, p, OFF, new ItemStack(Items.CAMPFIRE));
            h.assertTrue(h.getBlockState(FIRE).getValue(CampfireBlock.WATERLOGGED) && !lit(h) && marked(h) == enabled(),
                    "A frame placed into water cannot skip ownership just because it starts unlit");
            verifyReward(h, collect(h, p, new ItemStack(Items.IRON_AXE)), enabled());
            h.setBlock(FIRE, Blocks.AIR);
            var tagged = new ItemStack(Items.CAMPFIRE, 2);
            tagged.setRepairCost(0);
            tagged.setHoverName(net.minecraft.network.chat.Component.literal("named with foreign data"));
            tagged.getOrCreateTag().putString("other:source", "decorated");
            p.setItemInHand(OFF, tagged);
            var untouched = tagged.copy();
            place(h, p, MAIN, new ItemStack(Items.CAMPFIRE));
            h.assertTrue(marked(h) == enabled() && ItemStack.matches(untouched, p.getOffhandItem()),
                    "Holding a decorated frame cannot suppress recovery of a bare frame in the other hand");
            verifyReward(h, collect(h, p, new ItemStack(Items.IRON_AXE)), enabled());
            p.setItemInHand(OFF, new ItemStack(Items.CAMPFIRE));
            place(h, p, MAIN, tagged);
            h.assertTrue(!marked(h) && tagged.getCount() == 1 && tagged.getTag().getString("other:source").equals("decorated"),
                    "No claim on noncanonical item sources or the rest of their stack");
            verifyReward(h, preview(h, p, ItemStack.EMPTY), false);
            report = "offhand=true waterlogged=true foreign=1 mixed_hands=2";
        }
        done(h, "water", report);
    }

    @GameTest(template = "empty", batch = "campfire_recovery")
    public static void replacementPoolsAndCustomPacksKeepTheirIdenticalCharcoal(GameTestHelper h) throws IOException {
        String report;
        try (var group = new GameTestPlayers(h)) {
            var p = setup(h, group);
            place(h, p, MAIN, new ItemStack(Items.CAMPFIRE));
            var server = h.getLevel().getServer();
            var loot = server.getLootData().getLootTable(TABLE);
            h.assertTrue(loot.isFrozen() && loot.getPool("main") != null, "Normal table is loaded");
            var gson = Deserializers.createLootTableSerializer().create();
            var encoded = gson.toJsonTree(loot.getPool("main"), LootPool.class).toString();
            h.assertTrue(encoded.contains("astratech:recover_campfire_frame"), "One registered serializer on the original pool: " + encoded);
            var params = new LootParams.Builder(h.getLevel())
                    .withParameter(LootContextParams.BLOCK_STATE, h.getBlockState(FIRE))
                    .withParameter(LootContextParams.BLOCK_ENTITY, fire(h))
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(h.absolutePos(FIRE)))
                    .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                    .withParameter(LootContextParams.THIS_ENTITY, p).create(LootContextParamSets.BLOCK);
            verifyReward(h, loot.getRandomItems(params), enabled());
            var alternate = LootTable.lootTable().setParamSet(LootContextParamSets.BLOCK)
                    .withPool(LootPool.lootPool().name("main").add(LootItem.lootTableItem(Items.CHARCOAL)
                            .apply(SetItemCountFunction.setCount(ConstantValue.exactly(2)))))
                    .withPool(LootPool.lootPool().name("foreign").add(LootItem.lootTableItem(Items.FLINT))).build();
            alternate.setLootTableId(TABLE);
            var main = alternate.getPool("main");
            var extra = alternate.getPool("foreign");
            CampfireRecovery.onLootTable(new LootTableLoadEvent(TABLE, alternate));
            h.assertTrue(alternate.getPool("main") == main && alternate.getPool("foreign") == extra,
                    "A nonstandard main and additional mod pool retain their exact objects");
            var drops = alternate.getRandomItems(params);
            h.assertTrue(drops.size() == 2 && quantity(drops, Items.FLINT) == 1, "Foreign pool still pays its own item");
            verifyReward(h, drops, false);
            try (var reader = server.getResourceManager().getResource(FILE).orElseThrow().openAsReader()) {
                var custom = ForgeHooks.loadLootTable(gson, TABLE, JsonParser.parseReader(reader), true);
                h.assertTrue(custom != null && custom != loot && custom.isFrozen(), "An independently loaded user data pack table");
                verifyReward(h, custom.getRandomItems(params), false);
            }
            try (var reader = server.getResourceManager().getResource(FILE).orElseThrow().openAsReader()) {
                var clone = ForgeHooks.loadLootTable(gson, TABLE, JsonParser.parseReader(reader), false);
                h.assertTrue(clone != null && clone != loot && clone.isFrozen() && clone.getPool("main") != null,
                        "An independently loaded builtin with identical name and entries");
                verifyReward(h, clone.getRandomItems(params), false);
            }
            report = "same_shape=3 extra_pool=1";
        }
        done(h, "foreign", report);
    }

    @GameTest(template = "empty", batch = "campfire_recovery_reload", timeoutTicks = 1200)
    public static void twoDatapackReloadsKeepRecipeSelectionAndFrameOwnership(GameTestHelper h) {
        try (var group = new GameTestPlayers(h)) {
            var p = setup(h, group);
            place(h, p, MAIN, craft(h, p));
        }
        reload(h, enabled(), 2);
    }

    private static void reload(GameTestHelper h, boolean rule, int remaining) {
        var server = h.getLevel().getServer();
        var old = server.getLootData().getLootTable(TABLE);
        server.reloadResources(server.getPackRepository().getSelectedIds()).whenComplete((ignored, problem) -> server.execute(() -> h.runAfterDelay(1, () -> {
            if (problem != null) throw new IllegalStateException("Real datapack reload failed", problem);
            var manager = server.getRecipeManager();
            h.assertTrue(enabled() == rule && PrimitiveStartConfig.serverActive() && old != server.getLootData().getLootTable(TABLE)
                    && manager.byKey(ResourceLocation.withDefaultNamespace("campfire")).isPresent() != rule
                    && manager.byKey(ResourceLocation.fromNamespaceAndPath("astratech", "primitive_start/campfire")).isPresent() == rule
                    && manager.byKey(ResourceLocation.withDefaultNamespace("charcoal")).isPresent(), "Reload selects exactly one frame recipe and retains charcoal smelting");
            try (var group = new GameTestPlayers(h)) {
                var p = setup(h, group);
                h.assertTrue(marked(h) == rule, "Reload does not rewrite an existing campfire");
                verifyReward(h, preview(h, p, ItemStack.EMPTY), rule);
                verifyReward(h, collect(h, p, new ItemStack(Items.IRON_AXE)), rule);
                place(h, p, MAIN, craft(h, p));
                h.assertTrue(marked(h) == rule && lit(h) != rule, "Freshly crafted frame follows the running rule after reload");
                verifyReward(h, preview(h, p, ItemStack.EMPTY), rule);
            }
            if (remaining > 1) reload(h, rule, remaining - 1);
            else done(h, "reload", "reloads=2 recipes=1 furnace=true");
        })));
    }

    private static boolean enabled() { return PrimitiveStartConfig.enabled(); }
    private static boolean lit(GameTestHelper h) { return h.getBlockState(FIRE).getValue(CampfireBlock.LIT); }
    private static CampfireBlockEntity fire(GameTestHelper h) {
        return (CampfireBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(FIRE));
    }
    private static boolean marked(GameTestHelper h) { return fire(h).getPersistentData().getBoolean(KEY); }

    private static ServerPlayer setup(GameTestHelper h, GameTestPlayers group) {
        var p = group.create();
        h.setBlock(FIRE.below(), Blocks.STONE);
        h.setBlock(FIRE.south(2).below(), Blocks.STONE);
        var feet = h.absolutePos(FIRE.south(2));
        p.teleportTo(h.getLevel(), feet.getX() + .5, feet.getY(), feet.getZ() + .5, 180, 25);
        p.setOnGround(true);
        return p;
    }

    private static ItemStack rename(GameTestHelper h, ServerPlayer p, ItemStack stack, String name) {
        var pos = FIRE.east(2);
        h.setBlock(pos.below(), Blocks.STONE);
        h.setBlock(pos, Blocks.ANVIL);
        var menu = new AnvilMenu(75, p.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(pos)));
        p.containerMenu = menu;
        int quantity = stack.getCount();
        int levels = p.experienceLevel;
        menu.getSlot(0).set(stack);
        h.assertTrue(menu.setItemName(name) && menu.getCost() == 1, "A bare frame can be renamed in a survival anvil");
        menu.clicked(2, 0, ClickType.PICKUP, p);
        var result = menu.getCarried();
        h.assertTrue(menu.getSlot(0).getItem().isEmpty() && menu.getSlot(1).getItem().isEmpty()
                && menu.getSlot(2).getItem().isEmpty() && result.is(Items.CAMPFIRE) && result.getCount() == quantity
                && result.hasCustomHoverName() == !name.isEmpty() && p.experienceLevel == levels - 1,
                "Genuine anvil output, paid exactly once: " + result + " " + result.getTag());
        menu.setCarried(ItemStack.EMPTY);
        p.closeContainer();
        return result;
    }

    private static void namedFrames(GameTestHelper h, ServerPlayer p) {
        p.giveExperienceLevels(4);
        var stack = rename(h, p, new ItemStack(Items.CAMPFIRE, 64), "河畔驿站 #3");
        p.getInventory().setItem(23, stack);
        for (boolean silk : List.of(false, true)) {
            int before = count(p, Items.CAMPFIRE);
            var one = take(p, Items.CAMPFIRE);
            var expected = one.copy();
            place(h, p, MAIN, one);
            h.assertTrue(marked(h) == enabled(), "Renaming a whole stack cannot bypass recovery");
            if (lit(h)) use(h, p, new ItemStack(Items.IRON_SHOVEL));
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL));
            use(h, p, new ItemStack(Items.IRON_SHOVEL));
            use(h, p, new ItemStack(Items.FLINT_AND_STEEL));
            var tool = new ItemStack(Items.IRON_AXE);
            if (silk) tool.enchant(Enchantments.SILK_TOUCH, 1);
            var drops = collect(h, p, tool);
            h.assertTrue(drops.size() == 1, "One renamed frame can pay only one result");
            if (enabled()) {
                h.assertTrue(ItemStack.matches(expected, drops.get(0)) && count(p, Items.CAMPFIRE) == before
                        && count(p, Items.CHARCOAL) == 0 && ItemStack.isSameItemSameTags(expected, p.getInventory().getItem(23)),
                        "Lit renamed frame retains exact name and repair cost with or without silk touch");
            } else {
                verifyReward(h, drops, silk);
                h.assertTrue(count(p, Items.CAMPFIRE) == before - (silk ? 0 : 1) && count(p, Items.CHARCOAL) == 2,
                        "Disabled opening retains raw vanilla rewards");
            }
        }
        var renamed = p.getInventory().getItem(23).split(1);
        var cleared = rename(h, p, renamed, "");
        var snapshot = cleared.copy();
        place(h, p, MAIN, cleared);
        h.assertTrue(marked(h) == enabled(), "Clearing a name in an anvil cannot bypass recovery");
        var actual = collect(h, p, new ItemStack(Items.IRON_AXE));
        h.assertTrue(actual.size() == 1, "No second drop after clearing the name");
        if (enabled()) {
            h.assertTrue(ItemStack.matches(snapshot, actual.get(0)) && count(p, Items.CAMPFIRE) == 64 && count(p, Items.CHARCOAL) == 0,
                    "Preserve even a zero repair tag from a cleared name");
        } else verifyReward(h, actual, false);
    }

    private static ItemStack craft(GameTestHelper h, ServerPlayer p) {
        var table = FIRE.west(2);
        h.setBlock(table, Blocks.CRAFTING_TABLE);
        var menu = new CraftingMenu(74, p.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(table)));
        p.containerMenu = menu;
        for (int slot : List.of(2, 4, 6)) menu.getSlot(slot).set(new ItemStack(Items.STICK));
        for (int slot : List.of(7, 8, 9)) menu.getSlot(slot).set(new ItemStack(Items.OAK_LOG));
        if (!enabled()) menu.getSlot(5).set(new ItemStack(Items.COAL));
        menu.clicked(0, 0, ClickType.PICKUP, p);
        var frame = menu.getCarried();
        h.assertTrue(frame.is(Items.CAMPFIRE) && frame.getCount() == 1 && MaterialProfiles.isUnmodifiedFeed(frame), "Actual result slot, one vanilla frame");
        for (int i = 1; i < 10; i++) h.assertTrue(menu.getSlot(i).getItem().isEmpty(), "Exact bill charged once in slot " + i);
        menu.setCarried(ItemStack.EMPTY);
        p.closeContainer();
        return frame;
    }

    private static void place(GameTestHelper h, ServerPlayer p, InteractionHand hand, ItemStack frame) {
        p.setItemInHand(hand, frame);
        int initial = frame.getCount();
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(h.absolutePos(FIRE)), Direction.UP, h.absolutePos(FIRE.below()), false);
        h.assertTrue(p.gameMode.useItemOn(p, h.getLevel(), frame, hand, hit).consumesAction()
                && h.getBlockState(FIRE).is(Blocks.CAMPFIRE) && frame.getCount() == initial - (p.isCreative() ? 0 : 1), "Actual placement and payment");
    }

    private static void use(GameTestHelper h, ServerPlayer p, ItemStack held) {
        p.setItemInHand(MAIN, held);
        var pos = h.absolutePos(FIRE);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        h.assertTrue(p.gameMode.useItemOn(p, h.getLevel(), held, MAIN, hit).consumesAction(), "Use on campfire: " + held);
    }

    private static List<ItemStack> preview(GameTestHelper h, ServerPlayer p, ItemStack tool) {
        return Block.getDrops(h.getBlockState(FIRE), h.getLevel(), h.absolutePos(FIRE), fire(h), p, tool);
    }

    private static List<ItemEntity> entities(GameTestHelper h) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(FIRE)).inflate(1.5));
    }

    private static List<ItemStack> collect(GameTestHelper h, ServerPlayer p, ItemStack tool) {
        p.setItemInHand(MAIN, tool);
        h.assertTrue(p.gameMode.destroyBlock(h.absolutePos(FIRE)) && !h.getBlockState(FIRE).is(Blocks.CAMPFIRE), "Actual survival destruction");
        var drops = entities(h);
        var snapshot = drops.stream().map(d -> d.getItem().copy()).toList();
        for (var d : drops) { d.setPickUpDelay(0); d.playerTouch(p); }
        h.assertTrue(entities(h).isEmpty(), "All actual drops collected");
        return snapshot;
    }

    private static void verifyReward(GameTestHelper h, List<ItemStack> drops, boolean expectFrame) {
        h.assertTrue(quantity(drops, Items.CAMPFIRE) == (expectFrame ? 1 : 0)
                && quantity(drops, Items.CHARCOAL) == (expectFrame ? 0 : 2)
                && drops.stream().filter(s -> s.is(Items.CAMPFIRE) || s.is(Items.CHARCOAL)).allMatch(MaterialProfiles::isUnmodifiedFeed),
                "Expected " + (expectFrame ? "one bare frame" : "two ordinary charcoal") + ", got " + drops);
    }

    private static int quantity(List<ItemStack> items, Item item) {
        return items.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static int count(ServerPlayer p, Item item) { return quantity(p.getInventory().items, item); }

    private static ItemStack take(ServerPlayer p, Item item) {
        for (var stack : p.getInventory().items) if (stack.is(item)) return stack.split(1);
        throw new IllegalStateException("Missing real pickup of " + item);
    }

    private static void done(GameTestHelper h, String branch, String details) {
        System.out.println("CAMPFIRE_AUDIT " + branch + " enabled=" + enabled() + " " + details);
        h.succeed();
    }
}
