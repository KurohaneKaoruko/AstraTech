package org.astratech.content.primitive;

import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;

/** Real survival use, finite sources, and the action bar sent through the player's connection. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrimitiveGatheringGameTests {
    private static final BlockPos SITE = new BlockPos(3, 2, 3);
    private static final String GATHERED = "message.astratech.primitive.gathered";
    private static final String SPACE = "message.astratech.primitive.need_space";

    private PrimitiveGatheringGameTests() { }

    @GameTest(template = "empty")
    public static void continuousGatheringKeepsSelectedHandAndShowsEachActualReward(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            position(h, player);
            var inv = player.getInventory();
            var core = PrimitiveStartContent.KNAPPING_CORE.get();
            var fibre = PrimitiveStartContent.PLANT_FIBRE.get();
            // The first empty slot is the selected one even on the non-default hotbar slot.
            inv.selected = 6;
            for (int i = 0; i < 6; i++) inv.setItem(i, new ItemStack(Items.COBBLESTONE, 2 + i));
            var shield = new ItemStack(Items.SHIELD);
            player.setItemInHand(InteractionHand.OFF_HAND, shield);
            for (var mode : List.of(GameType.CREATIVE, GameType.SPECTATOR, GameType.SURVIVAL)) {
                player.setGameMode(mode);
                player.setShiftKeyDown(true);
                source(h, Blocks.GRAVEL);
                passive(h, player, InteractionHand.OFF_HAND);
                if (mode != GameType.SURVIVAL || !PrimitiveStartConfig.enabled()) {
                    passive(h, player, InteractionHand.MAIN_HAND);
                    h.assertTrue(inv.countItem(core) == 0 && messages(player).isEmpty(), "Excluded modes receive no harvest");
                }
            }
            int expected = 0;
            for (Block block : List.of(Blocks.GRAVEL, Blocks.GRASS, Blocks.FERN, Blocks.OAK_LEAVES,
                    Blocks.OAK_LEAVES, Blocks.OAK_LEAVES, Blocks.OAK_LEAVES, Blocks.OAK_LEAVES, Blocks.OAK_LEAVES)) {
                Item item = block == Blocks.GRAVEL ? core : block == Blocks.OAK_LEAVES ? Items.STICK : fibre;
                int count = item == core ? 4 : item == fibre ? 2 : 1;
                source(h, block);
                var before = h.getBlockState(SITE);
                int prior = inv.countItem(item);
                click(h, player);
                if (PrimitiveStartConfig.enabled()) {
                    h.assertTrue(h.getBlockState(SITE).isAir() && inv.countItem(item) == prior + count,
                            "One click removes and pays a single source: " + block);
                    assertReward(h, player, ++expected, item, count);
                    click(h, player);
                    h.assertTrue(messages(player).size() == expected && inv.countItem(item) == prior + count,
                            "An empty site never pays a second time");
                } else {
                    h.assertTrue(h.getBlockState(SITE).equals(before) && inv.countItem(item) == 0 && messages(player).isEmpty(),
                            "Disabled gathering leaves the vanilla source and inventory untouched");
                }
                h.assertTrue(inv.selected == 6 && player.getMainHandItem().isEmpty() && player.getOffhandItem() == shield,
                        "No slot change, selected item or offhand overwrite");
            }
            for (int i = 0; i < 6; i++) h.assertTrue(inv.getItem(i).is(Items.COBBLESTONE) && inv.getItem(i).getCount() == 2 + i,
                    "Unrelated hotbar stacks stay in place");
            h.assertTrue(inv.countItem(core) == (PrimitiveStartConfig.enabled() ? 4 : 0)
                    && inv.countItem(fibre) == (PrimitiveStartConfig.enabled() ? 4 : 0)
                    && inv.countItem(Items.STICK) == (PrimitiveStartConfig.enabled() ? 6 : 0), "Exact workshop stock");
            noDrops(h);
            System.out.println("CONTINUOUS_GATHER_PASS enabled=" + PrimitiveStartConfig.enabled() + " selected=" + inv.selected
                    + " overlays=" + expected + " stock=" + inv.countItem(core) + "/" + inv.countItem(fibre) + "/" + inv.countItem(Items.STICK));
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void partialStacksOffhandAndTaggedCoresPreserveWholeHarvest(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            position(h, player);
            source(h, Blocks.GRAVEL);
            var inv = player.getInventory();
            var core = PrimitiveStartContent.KNAPPING_CORE.get();
            fillExceptSelected(inv);
            var worked = new ItemStack(core, 4);
            worked.getOrCreateTag().putInt("AstraTechKnappingStrokes", 2);
            inv.setItem(3, worked);
            inv.setItem(10, new ItemStack(core, 62));
            inv.setItem(35, new ItemStack(core, 63));
            int stone = inv.countItem(Items.STONE);
            var snapshot = snapshot(inv);
            click(h, player);
            h.assertTrue(h.getBlockState(SITE).is(Blocks.GRAVEL) && sameInventory(inv, snapshot),
                    "Only three spaces in compatible stacks: keep the whole source and every original item");
            if (PrimitiveStartConfig.enabled()) {
                var alerts = messages(player);
                h.assertTrue(alerts.size() == 1 && alerts.get(0).getKey().equals(SPACE), "One storage warning without a false reward");
            } else h.assertTrue(messages(player).isEmpty(), "Disabled opening never displays a storage warning");
            // Put one matching piece in the offhand's last space, two in slot 10, one in slot 35.
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(core, 63));
            var before = snapshot(inv);
            click(h, player);
            if (PrimitiveStartConfig.enabled()) {
                h.assertTrue(h.getBlockState(SITE).isAir() && inv.getItem(10).getCount() == 64 && inv.getItem(35).getCount() == 64
                        && player.getOffhandItem().getCount() == 64 && player.getMainHandItem().isEmpty(), "Merge exact remaining capacity");
                h.assertTrue(inv.countItem(Items.STONE) == stone && inv.getItem(3) == worked && worked.getCount() == 4
                        && worked.getTag().getInt("AstraTechKnappingStrokes") == 2, "Retain unrelated stacks and half-worked cores");
                assertReward(h, player, 2, core, 4);
                source(h, Blocks.GRAVEL);
                var full = snapshot(inv);
                click(h, player);
                h.assertTrue(h.getBlockState(SITE).is(Blocks.GRAVEL) && sameInventory(inv, full)
                        && messages(player).size() == 3 && messages(player).get(2).getKey().equals(SPACE), "A full bag preserves the source");
            } else h.assertTrue(sameInventory(inv, before) && h.getBlockState(SITE).is(Blocks.GRAVEL) && messages(player).isEmpty(),
                    "An available merge must not re-enable collection");
            noDrops(h);
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void breakHooksCanFillLastSlotOrReplaceSourceBeforeCommit(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            position(h, player);
            var inv = player.getInventory();
            fillExceptSelected(inv);
            int count = inv.countItem(Items.STONE);
            for (boolean fill : new boolean[] {true, false}) {
                source(h, Blocks.GRAVEL);
                inv.setItem(34, ItemStack.EMPTY);
                Consumer<BlockEvent.BreakEvent> hook = event -> {
                    if (event.getPlayer() != player || !event.getPos().equals(h.absolutePos(SITE))) return;
                    if (fill) inv.setItem(34, new ItemStack(Items.BREAD));
                    else h.setBlock(SITE, Blocks.CLAY);
                };
                MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, BlockEvent.BreakEvent.class, hook);
                try { click(h, player); }
                finally { MinecraftForge.EVENT_BUS.unregister(hook); }
                boolean enabled = PrimitiveStartConfig.enabled();
                h.assertTrue(h.getBlockState(SITE).is(!enabled || fill ? Blocks.GRAVEL : Blocks.CLAY)
                        && inv.countItem(Items.BREAD) == (enabled && fill ? 1 : 0) && inv.countItem(Items.STONE) == count - 64
                        && inv.countItem(PrimitiveStartContent.KNAPPING_CORE.get()) == 0 && player.getMainHandItem().isEmpty(),
                        "Recheck both the source and current space after other break listeners run");
                h.assertTrue(messages(player).stream().noneMatch(t -> t.getKey().equals(GATHERED)), "No payment on a stale source");
            }
            noDrops(h);
        }
        h.succeed();
    }

    private static void fillExceptSelected(Inventory inv) {
        for (int i = 0; i < inv.items.size(); i++) if (i != inv.selected) inv.setItem(i, new ItemStack(Items.STONE, 64));
    }

    private static List<ItemStack> snapshot(Inventory inv) {
        var stacks = new ArrayList<ItemStack>();
        for (int i = 0; i < inv.getContainerSize(); i++) stacks.add(inv.getItem(i).copy());
        return stacks;
    }

    private static boolean sameInventory(Inventory inv, List<ItemStack> prior) {
        for (int i = 0; i < inv.getContainerSize(); i++) if (!ItemStack.matches(inv.getItem(i), prior.get(i))) return false;
        return true;
    }

    private static List<TranslatableContents> messages(ServerPlayer player) {
        var messages = new ArrayList<TranslatableContents>();
        var channel = (EmbeddedChannel) player.connection.connection.channel();
        for (var packet : channel.outboundMessages()) {
            if (packet instanceof ClientboundSystemChatPacket chat && chat.overlay()
                    && chat.content().getContents() instanceof TranslatableContents text
                    && (text.getKey().equals(GATHERED) || text.getKey().equals(SPACE))) messages.add(text);
        }
        return messages;
    }

    private static void assertReward(GameTestHelper h, ServerPlayer player, int total, Item expected, int count) {
        var messages = messages(player);
        h.assertTrue(messages.size() == total, "One action bar per gather attempt: " + messages);
        var text = messages.get(total - 1);
        h.assertTrue(text.getKey().equals(GATHERED) && text.getArgs().length == 2
                && Integer.toString(count).equals(text.getArgs()[0].toString()) && text.getArgs()[1] instanceof Component name
                && name.equals(new ItemStack(expected).getHoverName()), "Report the original item and amount on the player connection: " + text);
    }

    private static void noDrops(GameTestHelper h) {
        var area = new AABB(h.absolutePos(SITE)).inflate(2.5);
        h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class, area).isEmpty(), "No loose or duplicate rewards");
    }

    private static void source(GameTestHelper h, Block block) {
        h.setBlock(SITE.below(), Blocks.DIRT);
        h.setBlock(SITE, block);
    }

    private static void position(GameTestHelper h, ServerPlayer player) {
        h.setBlock(SITE.south(2).below(), Blocks.STONE);
        var feet = h.absolutePos(SITE.south(2));
        player.teleportTo(h.getLevel(), feet.getX() + .5, feet.getY(), feet.getZ() + .5, 180, 25);
        player.setOnGround(true);
        player.setShiftKeyDown(true);
    }

    private static BlockHitResult hit(GameTestHelper h) {
        var target = h.absolutePos(SITE);
        return new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false);
    }

    private static void click(GameTestHelper h, ServerPlayer player) {
        player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit(h));
    }

    private static void passive(GameTestHelper h, ServerPlayer player, InteractionHand hand) {
        var event = new PlayerInteractEvent.RightClickBlock(player, hand, h.absolutePos(SITE), hit(h));
        MinecraftForge.EVENT_BUS.post(event);
        h.assertTrue(!event.isCanceled() && h.getBlockState(SITE).is(Blocks.GRAVEL), "Pass through " + hand + " in " + player.gameMode.getGameModeForPlayer());
    }
}
