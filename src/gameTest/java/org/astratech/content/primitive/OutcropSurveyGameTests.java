package org.astratech.content.primitive;

import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biomes;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OutcropSurveyGameTests {
    private static final BlockPos WALL = new BlockPos(3, 2, 2);
    private static final String KEY = "message.astratech.outcrop.";
    private static final InteractionHand MAIN = InteractionHand.MAIN_HAND;
    private static final InteractionHand OFF = InteractionHand.OFF_HAND;
    private static final Direction FRONT = Direction.SOUTH;

    private OutcropSurveyGameTests() { }

    @GameTest(template = "empty", batch = "outcrop")
    public static void sameOreOnlyCountsExposedFacesAndReadyStock(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = stand(h, players, PrimitiveStartContent.STONE_HAMMER.get());
            var witness = stand(h, players, PrimitiveStartContent.COPPER_HAMMER.get());
            var copper = ore("cuprite_ore");
            var stock = new ItemStack(copper, 4);
            var tagged = new ItemStack(copper, 2);
            tagged.setHoverName(Component.literal("kept"));
            player.getInventory().setItem(10, stock);
            player.getInventory().setItem(11, tagged);
            var savedTool = player.getMainHandItem().copy();
            h.setBlock(WALL, copper);
            h.setBlock(WALL.west(), copper);
            h.setBlock(WALL.east(), ore("native_copper_ore"));
            var hidden = WALL.above().east(2);
            h.setBlock(hidden, copper);
            h.setBlock(hidden.south(), Blocks.STONE);
            h.setBlock(WALL.north(), copper);
            h.setBlock(WALL.east(3), copper);
            for (int i = 0; i < 4; i++) click(h, player, WALL, FRONT);
            var original = player.getMainHandItem();
            player.setItemInHand(MAIN, new ItemStack(PrimitiveStartContent.COPPER_HAMMER.get()));
            click(h, player, WALL, FRONT);
            player.setItemInHand(MAIN, original);
            int expected = PrimitiveStartConfig.enabled() ? 1 : 0;
            h.assertTrue(messages(player).size() == expected && marks(player, copper) == expected * 2,
                    "Only the centre and exposed neighbour are marked, once per cooldown");
            if (expected == 1) assertFound(h, player, copper, 2, 4, 6);
            h.assertTrue(messages(witness).isEmpty() && marks(witness, copper) == 0, "Private survey");
            h.assertTrue(player.getCooldowns().isOnCooldown(savedTool.getItem()) == (expected == 1), "Correct cooldown state");
            h.assertTrue(ItemStack.matches(savedTool, player.getMainHandItem()) && stock.getCount() == 4
                    && tagged.getCount() == 2 && tagged.hasCustomHoverName() && player.getInventory().countItem(copper.asItem()) == 6,
                    "Inspecting stone does not pay or spend ore or damage tools");
            for (var p : List.of(WALL, WALL.west(), hidden, WALL.north(), WALL.east(3))) {
                h.assertTrue(h.getBlockState(p).is(copper), "Outcrop intact");
            }
            result("visibility", expected, expected * 2);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "outcrop")
    public static void fiveOutcropsReportDistinctChargeSizes(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = stand(h, players, PrimitiveStartContent.COPPER_HAMMER.get());
            var ids = List.of("cuprite_ore", "native_copper_ore", "cassiterite_ore", "cassiterite_gravel", "hematite_ore");
            var charges = List.of(6, 11, 1, 4, 1);
            int expected = 0;
            h.setBlock(WALL, Blocks.STONE);
            for (int i = 0; i < ids.size(); i++) {
                var ore = ore(ids.get(i));
                h.setBlock(WALL.west().below(), Blocks.STONE);
                h.setBlock(WALL.west(), ore);
                player.getCooldowns().removeCooldown(player.getMainHandItem().getItem());
                click(h, player, WALL, FRONT);
                if (PrimitiveStartConfig.enabled()) {
                    expected++;
                    assertFound(h, player, ore, 1, 0, charges.get(i));
                }
                h.assertTrue(messages(player).size() == expected && marks(player, ore) == (expected > 0 ? 1 : 0),
                        "A wall survey must identify the actual neighbour " + ids.get(i));
            }
            result("charges", expected, expected);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "outcrop")
    public static void ordinaryFacesGiveLeadsWithoutUndergroundReadings(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = stand(h, players, PrimitiveStartContent.STONE_HAMMER.get());
            var tools = List.of(PrimitiveStartContent.STONE_HAMMER.get(), PrimitiveStartContent.COPPER_HAMMER.get(),
                    PrimitiveStartContent.BRONZE_PICK.get());
            var sides = List.of(List.of("cuprite"), List.of("tin_zone", "tin_host"), List.of("iron_zone", "iron_host"));
            h.setBlock(WALL, Blocks.SANDSTONE);
            var hidden = ore("hematite_ore");
            h.setBlock(WALL.north(), hidden);
            int expected = 0;
            for (int i = 0; i < tools.size(); i++) {
                player.setItemInHand(MAIN, new ItemStack(tools.get(i)));
                var tooltip = player.getMainHandItem().getTooltipLines(player, TooltipFlag.NORMAL);
                long cues = tooltip.stream().filter(line -> line.getContents() instanceof TranslatableContents text
                        && text.getKey().equals("tooltip.astratech.outcrop")).count();
                h.assertTrue(cues == (PrimitiveStartConfig.enabled() ? 1 : 0), "Enabled-only tooltip");
                click(h, player, WALL, FRONT);
                if (PrimitiveStartConfig.enabled()) {
                    expected++;
                    String key = messages(player).get(expected - 1).getKey();
                    h.assertTrue(sides.get(i).stream().anyMatch(t -> key.equals(KEY + t)), "Tool-specific host advice " + key);
                }
                for (var tool : tools) player.getCooldowns().removeCooldown(tool);
            }
            h.setBlock(WALL.below(), Blocks.DIRT);
            h.setBlock(WALL, Blocks.GRAVEL);
            click(h, player, WALL, FRONT);
            if (PrimitiveStartConfig.enabled()) {
                var gravel = messages(player).get(expected++);
                h.assertTrue(gravel.getKey().equals(KEY + "gravel") && gravel.getArgs()[0].toString().equals("4"), "Dry gravel directions");
            }
            h.assertTrue(messages(player).size() == expected && marks(player, hidden) == 0
                    && h.getBlockState(WALL.north()).is(hidden), "No underground report or mark");
            result("guides", expected, 0);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "outcrop")
    public static void sideHandsModesAndImpossibleClicksArePassive(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = stand(h, players, PrimitiveStartContent.BRONZE_PICK.get());
            var target = ore("hematite_ore");
            h.setBlock(WALL, target);
            for (var mode : List.of(GameType.CREATIVE, GameType.SPECTATOR)) {
                player.setGameMode(mode);
                click(h, player, WALL, FRONT);
            }
            player.setGameMode(GameType.SURVIVAL);
            player.setShiftKeyDown(false);
            click(h, player, WALL, FRONT);
            player.setShiftKeyDown(true);
            player.setItemInHand(OFF, new ItemStack(Items.STICK));
            click(h, player, WALL, FRONT);
            player.setItemInHand(OFF, player.getMainHandItem());
            player.setItemInHand(MAIN, ItemStack.EMPTY);
            player.gameMode.useItemOn(player, h.getLevel(), player.getOffhandItem(), OFF, hit(h, WALL, FRONT));
            player.setItemInHand(MAIN, player.getOffhandItem());
            player.setItemInHand(OFF, ItemStack.EMPTY);
            click(h, player, WALL, Direction.NORTH);
            var centre = h.absolutePos(WALL);
            var bad = new BlockHitResult(Vec3.atCenterOf(centre).add(4, 0, .5), FRONT, centre, false);
            h.assertTrue(!player.getMainHandItem().useOn(new UseOnContext(player, MAIN, bad)).consumesAction(), "Miss the face");
            h.setBlock(WALL.south(), Blocks.STONE);
            click(h, player, WALL, FRONT);
            h.setBlock(WALL.south(), Blocks.AIR);
            var remote = Vec3.atBottomCenterOf(centre.south(8));
            player.teleportTo(h.getLevel(), remote.x, remote.y, remote.z, 180, 15);
            click(h, player, WALL, FRONT);
            var feet = Vec3.atBottomCenterOf(centre.south(3));
            player.teleportTo(h.getLevel(), feet.x, feet.y, feet.z, 180, 15);
            player.setShiftKeyDown(true);
            h.setBlock(WALL, Blocks.DIRT);
            click(h, player, WALL, FRONT);
            h.assertTrue(messages(player).isEmpty() && marks(player, target) == 0
                    && !player.getCooldowns().isOnCooldown(player.getMainHandItem().getItem()), "Excluded inputs leave no state");
            result("passive", 0, 0);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "outcrop")
    public static void overheadViewWorksThroughWaterButNotThroughASealedCap(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = stand(h, players, PrimitiveStartContent.STONE_HAMMER.get());
            var bed = WALL.south(2).below();
            var tin = ore("cassiterite_gravel");
            h.setBlock(bed, tin);
            h.setBlock(bed.above(), Blocks.STONE);
            click(h, player, bed, Direction.UP);
            h.assertTrue(messages(player).isEmpty() && marks(player, tin) == 0, "Covered bed concealed");
            h.setBlock(bed.above(), Blocks.WATER);
            click(h, player, bed, Direction.UP);
            int expected = PrimitiveStartConfig.enabled() ? 1 : 0;
            if (expected == 1) assertFound(h, player, tin, 1, 0, 4);
            h.assertTrue(messages(player).size() == expected && marks(player, tin) == expected
                    && h.getBlockState(bed).is(tin) && h.getLevel().getFluidState(h.absolutePos(bed.above())).isSource(),
                    "Water remains and one exposed bed is inspected");
            result("bed", expected, expected);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "outcrop")
    public static void visibleContactsUseTheHostHeightAndBiome(GameTestHelper h) {
        var registry = h.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        var outside = registry.getHolderOrThrow(Biomes.THE_END);
        for (var deposit : List.of(SteelMaterials.source(), TinBeneficiationMaterials.source())) {
            var source = deposit.worldgenSource().orElseThrow();
            var tag = TagKey.create(Registries.BIOME, source.biomeTagId());
            var inside = registry.holders().filter(candidate -> candidate.is(tag)).findFirst().orElseThrow();
            boolean iron = deposit == SteelMaterials.source();
            var host = iron ? Blocks.STONE : Blocks.GRANITE;
            var other = iron ? Blocks.GRANITE : Blocks.STONE;
            for (int y : new int[] { source.minimumY(), source.maximumY() }) {
                var at = new BlockPos(0, y, 0);
                var pair = List.of(face(at, host, 1), face(at.east(), other, 2));
                h.assertTrue(at.equals(OutcropSurvey.contact(pair, source, ignored -> inside)), "Inclusive contact height");
                h.assertTrue(OutcropSurvey.contact(pair, source, ignored -> outside) == null, "Wrong biome");
                var diagonal = List.of(face(at, host, 1), face(at.east().above(), other, 2));
                h.assertTrue(OutcropSurvey.contact(diagonal, source, ignored -> inside) == null, "Diagonal is not a contact");
                var wrong = y == source.minimumY() ? at.below() : at.above();
                var off = List.of(face(wrong, host, 1), face(at, other, 0));
                h.assertTrue(OutcropSurvey.contact(off, source, ignored -> inside) == null, "Height follows host, not click");
                var near = List.of(face(at.east(2), host, 4), face(at.east(), other, 1), face(at, host, 0));
                h.assertTrue(at.equals(OutcropSurvey.contact(near, source, ignored -> inside)), "Prefer nearest visible contact");
            }
        }
        result("contacts", 0, 0);
        h.succeed();
    }

    private static OutcropSurvey.Face face(BlockPos pos, Block block, int distance) {
        return new OutcropSurvey.Face(pos, block.defaultBlockState(), Vec3.atCenterOf(pos), distance);
    }

    private static Block ore(String name) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("astratech", name)).orElseThrow();
    }

    private static ServerPlayer stand(GameTestHelper h, GameTestPlayers players, Item tool) {
        var p = players.create();
        var at = WALL.south(3);
        h.setBlock(at.below(), Blocks.STONE);
        var feet = Vec3.atBottomCenterOf(h.absolutePos(at));
        p.teleportTo(h.getLevel(), feet.x, feet.y, feet.z, 180, 15);
        p.setOnGround(true);
        p.setShiftKeyDown(true);
        p.setItemInHand(MAIN, new ItemStack(tool));
        p.setItemInHand(OFF, ItemStack.EMPTY);
        return p;
    }

    private static BlockHitResult hit(GameTestHelper h, BlockPos at, Direction side) {
        var pos = h.absolutePos(at);
        return new BlockHitResult(Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(side.getNormal()).scale(.5)), side, pos, false);
    }

    private static void click(GameTestHelper h, ServerPlayer observer, BlockPos at, Direction side) {
        observer.gameMode.useItemOn(observer, h.getLevel(), observer.getMainHandItem(), MAIN, hit(h, at, side));
    }

    private static List<TranslatableContents> messages(ServerPlayer p) {
        var result = new ArrayList<TranslatableContents>();
        for (var packet : ((EmbeddedChannel) p.connection.connection.channel()).outboundMessages()) {
            if (packet instanceof ClientboundSystemChatPacket m && m.overlay()
                    && m.content().getContents() instanceof TranslatableContents text && text.getKey().startsWith(KEY)) result.add(text);
        }
        return result;
    }

    private static int marks(ServerPlayer p, Block ore) {
        int count = 0;
        for (var packet : ((EmbeddedChannel) p.connection.connection.channel()).outboundMessages()) {
            if (packet instanceof ClientboundLevelParticlesPacket m && m.getParticle() instanceof BlockParticleOption option
                    && option.getType() == ParticleTypes.BLOCK && option.getState().is(ore)) count++;
        }
        return count;
    }

    private static void assertFound(GameTestHelper h, ServerPlayer p, Block ore, int visible, int stock, int charge) {
        var reports = messages(p);
        h.assertTrue(!reports.isEmpty(), "Expected ore action bar");
        var text = reports.get(reports.size() - 1);
        var args = text.getArgs();
        h.assertTrue(text.getKey().equals(KEY + "found") && args.length == 4 && args[0] instanceof Component name
                && name.equals(ore.getName()) && args[1].toString().equals(Integer.toString(visible))
                && args[2].toString().equals(Integer.toString(stock)) && args[3].toString().equals(Integer.toString(charge)),
                "Visible, matching stock and workshop charge must be exact " + text);
    }

    private static void result(String kind, int overlays, int particles) {
        System.out.println("OUTCROP_PASS case=" + kind + " enabled=" + PrimitiveStartConfig.enabled()
                + " overlays=" + overlays + " marks=" + particles);
    }
}
