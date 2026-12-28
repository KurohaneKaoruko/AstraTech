package org.astratech.content.primitive;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PotteryHearthGameTests {
    private static final BlockPos POS = new BlockPos(3, 3, 3);
    private static final long KG = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;

    @GameTest(template = "empty")
    public static void mudAndTwentyOneChargesCloseEveryElement(GameTestHelper h) {
        var mud = new ItemStack(Items.MUD);
        var dry = HearthMaterials.dry(mud).orElseThrow();
        h.assertTrue(dry.body().plus(dry.sand()).plus(dry.water()).equals(MaterialProfiles.lot(mud).orElseThrow().constituents())
                && dry.water().totalMicrograms() == 306 * KG, "All mud sublots and free water");
        h.assertTrue(HearthMaterials.dry(new ItemStack(Items.CLAY_BALL)).isEmpty(), "Vanilla clay cannot provide free water");
        var log = MaterialProfiles.require(new ItemStack(Items.OAK_LOG));
        var air = HearthMaterials.oxygen().elementalComposition();
        for (boolean tube : List.of(true, false)) {
            var fire = HearthMaterials.fire(ImpurityMaterials.create(dry.body()), tube);
            h.assertTrue(dry.body().elementalComposition().plus(log).plus(air).equals(MaterialProfiles.require(fire.product())
                    .plus(fire.gas().plus(fire.water()).elementalComposition())) && !MaterialProfiles.isRefiningAllowed(fire.product()),
                    "Closed structural BOM with no refining permission");
        }
        var grit = dry.sand();
        for (int i = 20; i >= 0; i--) {
            var batch = HearthMaterials.charWood(ImpurityMaterials.create(grit));
            var out = batch.sand().plus(batch.fines()).plus(batch.water()).plus(batch.gas());
            h.assertTrue(batch.charcoal().is(Items.CHARCOAL) && batch.fines().totalMicrograms() == 4 * KG
                    && batch.sand().totalMicrograms() == i * 34 * KG && grit.elementalComposition().plus(log.times(3)).plus(air)
                    .equals(MaterialProfiles.require(batch.charcoal()).plus(out.elementalComposition())), "Closed batch " + i);
            grit = batch.sand();
        }
        h.assertTrue(grit.equals(MaterialLedger.EMPTY), "No silica left after the last dose");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void handCraftAndIntakeRespectTheWorldRule(GameTestHelper h) {
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var menu = player.inventoryMenu;
            for (int i : List.of(1, 2)) menu.getSlot(i).set(new ItemStack(PrimitiveStartContent.STONE_FLAKES.get()));
            menu.clicked(0, 0, ClickType.PICKUP, player);
            boolean on = PrimitiveStartConfig.enabled();
            h.assertTrue(on ? menu.getCarried().is(PrimitiveStartContent.HEARTH_ITEM.get()) : menu.getCarried().isEmpty(),
                    "Survival hand crafting follows the world setting");
            h.assertTrue(menu.getSlot(1).getItem().isEmpty() == on && menu.getSlot(2).getItem().isEmpty() == on, "Both flakes spent together");
            menu.setCarried(ItemStack.EMPTY);
            var hearth = setup(h);
            var mud = new ItemStack(Items.MUD);
            mud.getOrCreateTag().putInt("custom", 3);
            player.setItemInHand(InteractionHand.MAIN_HAND, mud);
            hearth.interact(player);
            h.assertTrue(mud.getCount() == 1 && hearth.saveWithoutMetadata().getString("Hearth").equals("EMPTY"), "Preserve tagged mud");
            var batch = ImpurityMaterials.create(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand());
            batch.getOrCreateTag().putInt("custom", 7);
            h.assertTrue(!HearthMaterials.sand(batch), "Tampered grit cannot pay the silica charge");
            h.setBlock(POS, Blocks.AIR);
            var plain = new ItemStack(Items.MUD);
            player.setItemInHand(InteractionHand.MAIN_HAND, plain);
            h.assertTrue(!hearth.interact(player) && plain.getCount() == 1, "Stale reference rejects all inputs");
            setup(h).interact(player);
            h.assertTrue(plain.isEmpty() == on, "Only enabled worlds take mud");
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 1220, batch = "hearth_route")
    public static void potteryAndRetortSurvivalRouteOrDisabledRecovery(GameTestHelper h) {
        var hearth = setup(h);
        var players = new GameTestPlayers(h);
        var player = players.create();
        var pos = h.absolutePos(POS);
        player.teleportTo(h.getLevel(), pos.getX() + .5, pos.getY(), pos.getZ() + 2.5, 180, 25);
        if (!PrimitiveStartConfig.enabled()) {
            try (players) {
                var saved = hearth.saveWithoutMetadata();
                var items = net.minecraft.core.NonNullList.withSize(7, ItemStack.EMPTY);
                items.set(0, new ItemStack(Items.MUD));
                net.minecraft.world.ContainerHelper.saveAllItems(saved, items);
                saved.putString("Hearth", "WET_POT");
                saved.putInt("Progress", 195);
                hearth.load(saved);
                hearth.tick();
                h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == 195, "Disabled world pauses an existing load");
                use(h, player, ItemStack.EMPTY);
                h.assertTrue(player.getInventory().countItem(Items.MUD) == 1 && hearth.drain().isEmpty(), "Disabled recovery returns the input once");
            }
            h.succeed();
            return;
        }
        class Route {
            void at(int tick, Runnable action) {
                h.runAfterDelay(tick, () -> {
                    try { action.run(); }
                    catch (RuntimeException | Error problem) { players.close(); throw problem; }
                });
            }
            void stage(String name) {
                var tag = hearth.saveWithoutMetadata();
                h.assertTrue(name.equals(tag.getString("Hearth")), "Expected " + name + " got " + tag.getString("Hearth") + " at " + tag.getInt("Progress"));
            }
        }
        var route = new Route();
        route.at(1, () -> use(h, player, new ItemStack(Items.MUD)));
        route.at(3, () -> { use(h, player, ItemStack.EMPTY); route.stage("WET_POT"); });
        route.at(8, () -> {
            var log = new ItemStack(Items.OAK_LOG);
            use(h, player, log);
            h.assertTrue(log.getCount() == 1, "A wet vessel cannot be charged");
            h.setBlock(POS.above(), Blocks.STONE);
        });
        route.at(35, () -> {
            h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") <= 6, "Blocked vent pauses drying");
            h.setBlock(POS.above(), Blocks.AIR);
        });
        route.at(245, () -> { route.stage("DRY_POT"); use(h, player, new ItemStack(Items.OAK_LOG)); route.stage("FIRE_POT"); });
        route.at(265, () -> {
            h.setBlock(POS.below(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
            var tag = hearth.saveWithoutMetadata();
            hearth.load(tag.copy());
            h.assertTrue(tag.equals(hearth.saveWithoutMetadata()), "All paid inputs and progress round-trip");
        });
        route.at(305, () -> {
            h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") <= 21, "No heating with an extinguished fire");
            h.setBlock(POS.below(), Blocks.CAMPFIRE.defaultBlockState());
        });
        route.at(660, () -> {
            route.stage("POT");
            var extra = new ItemStack(Items.MUD);
            use(h, player, extra);
            h.assertTrue(extra.getCount() == 1, "A finished batch blocks intake");
        });
        route.at(662, () -> { use(h, player, ItemStack.EMPTY); route.stage("EMPTY"); });
        route.at(664, () -> use(h, player, take(player, s -> s.is(PrimitiveStartContent.CLAY_RETORT.get()))));
        route.at(666, () -> use(h, player, take(player, HearthMaterials::sand)));
        route.at(668, () -> {
            var shortStack = new ItemStack(Items.OAK_LOG, 2);
            use(h, player, shortStack);
            h.assertTrue(shortStack.getCount() == 2, "Two logs cannot pay both charges");
        });
        route.at(670, () -> {
            var logs = new ItemStack(Items.OAK_LOG, 3);
            use(h, player, logs);
            route.stage("CHAR");
            h.assertTrue(logs.isEmpty(), "Three logs committed");
            hearth.tick();
            var first = hearth.saveWithoutMetadata();
            hearth.tick();
            hearth.interact(player);
            h.assertTrue(first.equals(hearth.saveWithoutMetadata()), "No replay on the same server tick");
        });
        route.at(1160, () -> {
            route.stage("COOLED");
            use(h, player, ItemStack.EMPTY);
            h.assertTrue(player.getInventory().countItem(Items.CHARCOAL) == 1 && player.getInventory().countItem(PrimitiveStartContent.CLAY_RETORT.get()) == 1,
                    "Real survival extraction returns one charcoal and the vessel");
            var remainder = take(player, HearthMaterials::sand);
            h.assertTrue(ImpurityMaterials.requireContents(remainder).totalMicrograms() == 680 * KG && hearth.drain().isEmpty(), "Twenty unused cuts returned once");
            players.close();
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 660, batch = "hearth_route")
    public static void stickShapesWorkingTuyereAndFuelIsNotRefunded(GameTestHelper h) {
        var hearth = setup(h);
        var group = new GameTestPlayers(h);
        var player = group.create();
        var stick = new ItemStack(Items.STICK);
        var mud = new ItemStack(Items.MUD);
        player.setItemInHand(InteractionHand.MAIN_HAND, mud);
        if (!PrimitiveStartConfig.enabled()) {
            h.assertTrue(!hearth.interact(player) && mud.getCount() == 1, "No interaction on disabled worlds");
            group.close();
            h.succeed();
            return;
        }
        hearth.interact(player);
        h.runAfterDelay(2, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, stick);
            hearth.interact(player);
            h.assertTrue(stick.getCount() == 1 && hearth.saveWithoutMetadata().getString("Hearth").equals("WET_TUBE"), "Reusable mandrel");
        });
        h.runAfterDelay(210, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG));
            hearth.interact(player);
        });
        h.runAfterDelay(580, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            hearth.interact(player);
            h.assertTrue(player.getInventory().countItem(PrimitiveStartContent.CLAY_TUYERE.get()) == 1, "Fired working tuyere");
        });
        h.runAfterDelay(582, () -> {
            var tube = take(player, s -> s.is(PrimitiveStartContent.CLAY_TUYERE.get()));
            player.getInventory().setItem(28, tube);
            var dry = HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow();
            player.setItemInHand(InteractionHand.MAIN_HAND, ImpurityMaterials.create(dry.body()));
            hearth.interact(player);
        });
        h.runAfterDelay(584, () -> hearth.interact(player));
        h.runAfterDelay(586, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG));
            hearth.interact(player);
        });
        h.runAfterDelay(588, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, player.getInventory().removeItemNoUpdate(28));
            hearth.interact(player);
            h.assertTrue(hearth.saveWithoutMetadata().getInt("Draft") == 60, "Draft reaches the outer fire");
        });
        h.runAfterDelay(610, () -> {
            try (group) {
                var tag = hearth.saveWithoutMetadata();
                h.assertTrue(tag.getInt("Progress") >= 44 && tag.getInt("Progress") <= 48, "Draft doubles useful heat only");
                var old = h.absolutePos(POS);
                h.setBlock(POS, Blocks.AIR);
                var returned = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(old).inflate(0.3)).stream().map(net.minecraft.world.entity.item.ItemEntity::getItem).toList();
                h.assertTrue(returned.size() == 3 && returned.stream().noneMatch(stack -> stack.is(Items.OAK_LOG))
                        && returned.stream().anyMatch(HearthMaterials::dryBody) && hearth.drain().isEmpty(), "Recover dry body and combustion products once");
            }
            h.succeed();
        });
    }

    private static PotteryHearthEntity setup(GameTestHelper h) {
        h.setBlock(POS.below(2), Blocks.STONE);
        h.setBlock(POS.below(), Blocks.CAMPFIRE.defaultBlockState());
        h.setBlock(POS, PrimitiveStartContent.HEARTH.get());
        return (PotteryHearthEntity) h.getLevel().getBlockEntity(h.absolutePos(POS));
    }

    private static ItemStack take(ServerPlayer player, Predicate<ItemStack> match) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) if (match.test(inventory.getItem(i))) return inventory.removeItemNoUpdate(i);
        throw new AssertionError("Missing actual hearth product");
    }

    private static void use(GameTestHelper h, ServerPlayer player, ItemStack stack) {
        if (!player.getMainHandItem().isEmpty()) {
            int free = player.getInventory().getFreeSlot();
            h.assertTrue(free >= 0, "Fixture inventory must have space");
            player.getInventory().setItem(free, player.getMainHandItem());
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var pos = h.absolutePos(POS);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var result = player.gameMode.useItemOn(player, h.getLevel(), stack, InteractionHand.MAIN_HAND, hit);
        h.assertTrue(result.consumesAction(), "Hearth interaction was rejected: " + result);
    }
}
