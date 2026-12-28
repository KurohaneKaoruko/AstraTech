package org.astratech.content.primitive;

import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class KnappingProgressGameTests {
    private static final BlockPos SITE = new BlockPos(3, 2, 3);
    private static final String STROKES = "AstraTechKnappingStrokes";
    private static final String SINGLE = "AstraTechSingleBlank";
    private static final String BATCH = "AstraTechKnappingBatch";
    private static final InteractionHand MAIN = InteractionHand.MAIN_HAND, OFF = InteractionHand.OFF_HAND;
    private static Item core() { return PrimitiveStartContent.KNAPPING_CORE.get(); }
    private static Item edge() { return PrimitiveStartContent.STONE_CUTTING_EDGE.get(); }
    private static Item flake() { return PrimitiveStartContent.STONE_FLAKES.get(); }
    private KnappingProgressGameTests() { }

    @GameTest(template = "empty", batch = "knapping_progress")
    public static void threeBlanksRequireTwelveBlowsAcrossRealInventoryClicks(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var p = setup(h, players, 3);
            var inv = p.getInventory();
            h.assertTrue(p.getMainHandItem().getMaxStackSize() == 64, "Bare cores still stack");
            if (enabled(h, p, "split")) {
                for (int i = 0; i < 3; i++) {
                    inv.selected = i;
                    hit(h, p);
                    active(h, p, 1);
                    h.assertTrue(!use(h, p, MAIN), "No second stroke in the cooldown");
                    h.assertTrue(count(p, core()) == 3 && count(p, edge()) == 0 && count(p, flake()) == 0, "Isolate only the active blank");
                    if (i < 2) h.assertTrue(inv.getItem(i + 1).getCount() == 2 - i && MaterialProfiles.isUnmodifiedFeed(inv.getItem(i + 1)), "Spare blanks are bare");
                }
                var menu = p.inventoryMenu;
                menu.clicked(36, 1, ClickType.PICKUP, p);
                h.assertTrue(menu.getCarried().getCount() == 1 && inv.getItem(0).isEmpty(), "Right click picks the entire one-core workpiece");
                menu.clicked(37, 0, ClickType.PICKUP, p);
                h.assertTrue(menu.getCarried().getCount() == 1 && inv.getItem(1).getCount() == 1,
                        "Identically worked cores cannot merge under a normal click");
                menu.clicked(36, 0, ClickType.PICKUP, p);
                h.assertTrue(menu.getCarried().isEmpty() && count(p, core()) == 3, "Return the cursor piece without duplication");
                for (int i = 0; i < 3; i++) {
                    inv.selected = i;
                    for (int n = 2; n <= 3; n++) { hit(h, p); active(h, p, n); }
                    var saved = p.getMainHandItem().save(new CompoundTag());
                    p.setItemInHand(MAIN, ItemStack.of(saved.copy()));
                    active(h, p, 3);
                    h.assertTrue(count(p, edge()) == i && count(p, flake()) == i, "No product on a partial blow");
                    hit(h, p);
                    h.assertTrue(count(p, core()) == 2 - i && count(p, edge()) == i + 1 && count(p, flake()) == i + 1, "Only one pair per four strokes");
                }
                h.assertTrue(MaterialProfiles.require(new ItemStack(core())).times(3).equals(MaterialProfiles.require(new ItemStack(edge())).times(3)
                        .plus(MaterialProfiles.require(new ItemStack(flake())).times(3))), "Close the three worked cores exactly");
            }
            checkHammer(h, p);
        }
        finish(h, "split", "blows=12 edges=3 flakes=3");
    }

    @GameTest(template = "empty", batch = "knapping_progress")
    public static void blockedFirstOrLastBlowKeepsInventoryProgressAndCooldown(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var p = setup(h, players, 4);
            var inv = p.getInventory();
            fill(p);
            inv.setItem(12, new ItemStack(core(), 62));
            if (enabled(h, p, "capacity")) {
                blocked(h, p, 1);
                inv.setItem(30, new ItemStack(core(), 63));
                hit(h, p);
                active(h, p, 1);
                h.assertTrue(inv.getItem(12).getCount() == 64 && inv.getItem(30).getCount() == 64 && count(p, core()) == 129,
                        "Three spare blanks merge into exactly two existing partial stacks");
                hit(h, p); hit(h, p); active(h, p, 3);
                ready(p);
                blocked(h, p, 2);
                active(h, p, 3);
                inv.setItem(32, new ItemStack(flake(), 63));
                hit(h, p);
                h.assertTrue(inv.getItem(32).getCount() == 64 && count(p, edge()) == 1 && count(p, core()) == 128,
                        "The released hand can hold one product, the other joins the last matching slot");
            }
            checkHammer(h, p);
        }
        finish(h, "capacity", "blocked=2 warnings=2 spare=3");
    }

    @GameTest(template = "empty", batch = "knapping_progress")
    public static void splitSavedLegacyPileCanRedeemItsOldThreeBlowsOnlyOnce(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var p = setup(h, players, 1);
            var original = legacy(3, 3);
            var batch = original.getTag().getUUID(BATCH);
            var single = original.split(1);
            p.setItemInHand(MAIN, single);
            h.assertTrue(batch.equals(single.getTag().getUUID(BATCH)) && original.getCount() == 2, "A split shares the old pile's one receipt");
            if (enabled(h, p, "legacy")) {
                var claims = KnappingCoreItem.LegacyClaims.get(h.getLevel());
                h.assertTrue(!claims.used(batch), "No paid work was claimed merely by reading or splitting a stack");
                hit(h, p);
                h.assertTrue(count(p, edge()) == 1 && count(p, flake()) == 1 && count(p, core()) == 0 && claims.used(batch), "Keep the legacy 3/4");
                var state = claims.save(new CompoundTag());
                h.assertTrue(KnappingCoreItem.LegacyClaims.load(state.copy()).used(batch), "Receipt is durable across data save/load");
                var other = setup(h, players, 1);
                other.setItemInHand(MAIN, ItemStack.of(original.save(new CompoundTag())));
                hit(h, other); active(h, other, 1);
                h.assertTrue(count(other, core()) == 2 && count(other, edge()) == 0 && count(other, flake()) == 0,
                        "A fragment in another player's inventory cannot spend the same old three blows");
                for (int n = 2; n <= 4; n++) hit(h, other);
                h.assertTrue(count(other, edge()) == 1 && count(other, flake()) == 1 && count(other, core()) == 1, "The sibling still earns its own edge at four");
                h.assertTrue(!batch.equals(legacy(3, 3).getTag().getUUID(BATCH)), "Separate old piles are independent");
                checkHammer(h, other);
                var full = setup(h, players, 1);
                var direct = legacy(64, 3);
                var directId = direct.getTag().getUUID(BATCH);
                full.setItemInHand(MAIN, direct);
                fill(full);
                full.getInventory().setItem(27, ItemStack.EMPTY);
                blocked(h, full, 1);
                h.assertTrue(!claims.used(directId), "A 3/4 receipt is not lost when the second drop cannot fit");
                full.getInventory().setItem(12, ItemStack.EMPTY);
                hit(h, full);
                h.assertTrue(claims.used(directId) && count(full, core()) == 63 && count(full, edge()) == 1 && count(full, flake()) == 1
                        && full.getMainHandItem() == direct && MaterialProfiles.isUnmodifiedFeed(direct), "Last blow on a full old stack keeps 63 bare cores");
            }
            checkHammer(h, p);
        }
        finish(h, "legacy", "paid=6 added=6 edges=3 flakes=3 remaining=64");
    }

    @GameTest(template = "empty", batch = "knapping_progress")
    public static void unsplitOldPileAndForeignInputsAreLossless(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var p = setup(h, players, 1);
            var entire = legacy(64, 2);
            var batch = entire.getTag().getUUID(BATCH);
            p.setItemInHand(MAIN, entire);
            fill(p);
            if (enabled(h, p, "guards")) {
                blocked(h, p, 1);
                var claims = KnappingCoreItem.LegacyClaims.get(h.getLevel());
                h.assertTrue(!claims.used(batch), "No debit while all spare slots are full");
                p.getInventory().setItem(15, ItemStack.EMPTY);
                hit(h, p); active(h, p, 3);
                var spare = p.getInventory().getItem(15);
                h.assertTrue(claims.used(batch) && spare.getCount() == 63 && MaterialProfiles.isUnmodifiedFeed(spare), "The whole old stack keeps one 2/4 and 63 bare blanks");
                ready(p);
                h.assertTrue(!use(h, p, OFF), "Offhand cannot supply the work stroke");
                for (int k = 0; k < 8; k++) {
                    var work = new ItemStack(core());
                    var tag = work.getOrCreateTag();
                    tag.putInt(STROKES, 2);
                    tag.putBoolean(SINGLE, true);
                    var hammer = new ItemStack(core());
                    switch (k) {
                        case 0 -> tag.putInt(STROKES, 0);
                        case 1 -> tag.putInt(STROKES, 4);
                        case 2 -> tag.putShort(STROKES, (short) 2);
                        case 3 -> tag.putString("other:payload", "keep");
                        case 4 -> tag.putBoolean(SINGLE, false);
                        case 5 -> work.setCount(2);
                        case 6 -> hammer.getOrCreateTag().putString("other:payload", "keep");
                        case 7 -> hammer.setCount(65);
                    }
                    p.setItemInHand(MAIN, work);
                    p.setItemInHand(OFF, hammer);
                    var snapshot = snapshot(p);
                    h.assertTrue(!use(h, p, MAIN) && unchanged(p, snapshot), "Invalid working input or hammer retained " + k);
                }
                p.setItemInHand(OFF, ItemStack.EMPTY);
                p.setItemInHand(MAIN, new ItemStack(core()));
                h.assertTrue(!use(h, p, MAIN), "No one-handed knapping");
                p.setItemInHand(OFF, new ItemStack(core()));
                p.setGameMode(GameType.SPECTATOR);
                var result = core().useOn(new UseOnContext(p, MAIN, target(h)));
                h.assertTrue(!result.consumesAction() && !p.getMainHandItem().hasTag(), "Spectators cannot strike");
            }
            checkHammer(h, p);
        }
        finish(h, "guards", "rejected=8 unsplit=64 spare=63");
    }

    @GameTest(template = "empty", batch = "knapping_progress")
    public static void creativePracticeNeverCreatesSurvivalCreditsOrDuplicatesBlanks(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var p = setup(h, players, 64);
            p.setGameMode(GameType.CREATIVE);
            if (enabled(h, p, "creative")) {
                for (int n = 1; n <= 7; n++) {
                    hit(h, p);
                    h.assertTrue(count(p, core()) == 64 && p.getMainHandItem().getCount() == 64 && !p.getMainHandItem().hasTag()
                                    && count(p, edge()) == n / 4 && count(p, flake()) == n / 4, "Creative stack and separate exercise " + n);
                }
                p.setGameMode(GameType.SURVIVAL);
                hit(h, p); active(h, p, 1);
                h.assertTrue(count(p, core()) == 64 && count(p, edge()) == 1 && count(p, flake()) == 1,
                        "Three creative practice strokes cannot complete a survival workpiece");
            }
            checkHammer(h, p);
        }
        finish(h, "creative", "practice=7 survival=1 blanks=64");
    }

    private static ServerPlayer setup(GameTestHelper h, GameTestPlayers players, int quantity) {
        var p = players.create();
        h.setBlock(SITE, Blocks.STONE);
        h.setBlock(SITE.south(2).below(), Blocks.STONE);
        var feet = h.absolutePos(SITE.south(2));
        p.teleportTo(h.getLevel(), feet.getX() + .5, feet.getY(), feet.getZ() + .5, 180, 25);
        p.setOnGround(true);
        p.getInventory().selected = 0;
        p.setItemInHand(MAIN, new ItemStack(core(), quantity));
        p.setItemInHand(OFF, new ItemStack(core()));
        return p;
    }

    private static ItemStack legacy(int quantity, int blows) {
        var raw = new ItemStack(core(), quantity);
        raw.getOrCreateTag().putInt(STROKES, blows);
        return ItemStack.of(raw.save(new CompoundTag()));
    }

    private static BlockHitResult target(GameTestHelper h) {
        var pos = h.absolutePos(SITE);
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
    }

    private static boolean use(GameTestHelper h, ServerPlayer p, InteractionHand hand) {
        return p.gameMode.useItemOn(p, h.getLevel(), p.getItemInHand(hand), hand, target(h)).consumesAction();
    }

    private static void ready(ServerPlayer p) { for (int t = 0; t < 8; t++) p.getCooldowns().tick(); }

    private static void hit(GameTestHelper h, ServerPlayer p) {
        ready(p);
        h.assertTrue(use(h, p, MAIN) && p.getCooldowns().isOnCooldown(core()), "A real use-on pays one blow and starts cooldown");
        checkHammer(h, p);
    }

    private static void active(GameTestHelper h, ServerPlayer p, int expected) {
        var held = p.getMainHandItem();
        h.assertTrue(held.is(core()) && held.getCount() == 1 && held.getMaxStackSize() == 1 && !held.isStackable()
                && held.hasTag() && held.getTag().getInt(STROKES) == expected && held.getTag().getBoolean(SINGLE)
                && !held.getTag().contains(BATCH), "One unstackable workpiece at " + expected + "/4");
    }

    private static int count(ServerPlayer p, Item item) {
        return p.getInventory().items.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static void fill(ServerPlayer p) {
        var inv = p.getInventory();
        for (int i = 1; i < inv.items.size(); i++) inv.setItem(i, new ItemStack(Items.STONE, 64));
    }

    private static List<ItemStack> snapshot(ServerPlayer p) {
        var result = new ArrayList<ItemStack>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) result.add(p.getInventory().getItem(i).copy());
        return result;
    }

    private static boolean unchanged(ServerPlayer p, List<ItemStack> snapshot) {
        for (int i = 0; i < snapshot.size(); i++) if (!ItemStack.matches(p.getInventory().getItem(i), snapshot.get(i))) return false;
        return true;
    }

    private static int warnings(ServerPlayer p) {
        var channel = (EmbeddedChannel) p.connection.connection.channel();
        return (int) channel.outboundMessages().stream().filter(v -> v instanceof ClientboundSystemChatPacket chat && chat.overlay()
                && chat.content().getContents() instanceof TranslatableContents txt
                && txt.getKey().equals("message.astratech.primitive.knapping_space")).count();
    }

    private static void blocked(GameTestHelper h, ServerPlayer p, int alerts) {
        var before = snapshot(p);
        h.assertTrue(!use(h, p, MAIN) && unchanged(p, before) && !p.getCooldowns().isOnCooldown(core()) && warnings(p) == alerts,
                "No charge, drop, partial insert or cooldown when a required destination is blocked");
    }

    private static boolean enabled(GameTestHelper h, ServerPlayer p, String branch) {
        if (PrimitiveStartConfig.enabled()) return true;
        var before = snapshot(p);
        h.assertTrue(!use(h, p, MAIN) && !use(h, p, OFF) && unchanged(p, before) && warnings(p) == 0
                && !p.getCooldowns().isOnCooldown(core()), "Disabled use preserves hands and inventory for " + branch);
        return false;
    }

    private static void checkHammer(GameTestHelper h, ServerPlayer p) {
        h.assertTrue(p.getOffhandItem().is(core()) && p.getOffhandItem().getCount() == 1 && !p.getOffhandItem().hasTag(), "Unchanged hammerstone");
    }

    private static void finish(GameTestHelper h, String branch, String stats) {
        if (!PrimitiveStartConfig.enabled()) stats = "retained=true";
        h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(SITE)).inflate(2.5)).isEmpty(), "No overflow drops");
        System.out.println("KNAPPING_AUDIT " + branch + " enabled=" + PrimitiveStartConfig.enabled() + " " + stats);
        h.succeed();
    }
}
