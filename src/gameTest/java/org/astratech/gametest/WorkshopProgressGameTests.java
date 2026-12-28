package org.astratech.gametest;

import java.util.List;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.kiln.KilnBlock;
import org.astratech.content.kiln.KilnBlockEntity;
import org.astratech.content.kiln.KilnMenu;
import org.astratech.content.progression.WorkshopProgress;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WorkshopProgressGameTests {
    private static final BlockPos CENTER = new BlockPos(3, 2, 3);

    private WorkshopProgressGameTests() {
    }

    @GameTest(template = "empty")
    public static void copperRevealsPressBeforeCraftingAndSeparateFormsRevealCrank(GameTestHelper helper) {
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            helper.assertTrue(!player.getRecipeBook().contains(id("manual_forming_press")),
                    "A new player must start without the press recipe");
            give(player, new ItemStack(Items.COPPER_INGOT));
            helper.assertTrue(player.getRecipeBook().contains(id("manual_forming_press")),
                    "Copper must reveal the press recipe before the player obtains a press");
            helper.assertTrue(!done(helper, player, "manual_forming") && !done(helper, player, "first_reduction"),
                    "Ordinary copper cannot claim a press or a real kiln batch");
            give(player, item("manual_forming_press"));
            helper.assertTrue(done(helper, player, "manual_forming"), "Obtaining the press must record its inventory discovery");
            give(player, item("copper_plate"));
            helper.assertTrue(!done(helper, player, "copper_forms")
                            && !player.getRecipeBook().contains(id("forming_crank")),
                    "One form cannot unlock the crank assembly recipe");
            give(player, item("copper_rod"));
            helper.assertTrue(!done(helper, player, "copper_forms"), "Both plate and rod still require the wire discovery");
            give(player, item("copper_wire"));
            helper.assertTrue(done(helper, player, "copper_forms") && player.getRecipeBook().contains(id("forming_crank")),
                    "The three forms may be discovered at different times and must unlock crank assembly");
            give(player, item("forming_crank"));
            helper.assertTrue(!done(helper, player, "crank_assisted"), "Holding a crank is not a double-stroke operation");
            helper.assertTrue(player.getInventory().countItem(item("forming_crank").getItem()) == 1,
                    "Recipe and advancement rewards must not create extra material");
            for (String operation : List.of("form_kiln", "first_reduction", "crank_assisted")) {
                var advancement = advancement(helper, operation);
                helper.assertTrue(advancement.getCriteria().values().stream()
                                .allMatch(criterion -> criterion.getTrigger().getClass().getName().contains("Impossible")),
                        "Real operations must use server-granted criteria: " + operation);
                helper.assertTrue(advancement.getRewards().getRecipes().length == 0,
                        "Operation rewards cannot generate material: " + operation);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void openingBrokenKilnDoesNotClaimStructureOrCompletion(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            standAt(player, kiln.getBlockPos());
            open(player, kiln);
            BlockPos floor = CENTER.offset(-1, -1, -1);
            helper.setBlock(floor, Blocks.AIR);
            WorkshopProgress.onKilnOpened(player, kiln);
            helper.assertTrue(!done(helper, player, "form_kiln"), "Opening a broken kiln cannot record a formed structure");
            helper.setBlock(floor, ModContent.KILN_BRICKS.get());
            WorkshopProgress.onKilnOpened(player, kiln);
            helper.assertTrue(done(helper, player, "form_kiln"), "Opening the repaired structure must record its actual inspection");
            helper.assertTrue(!done(helper, player, "first_reduction"), "A valid structure alone has not completed a batch");
            int experience = player.totalExperience;
            WorkshopProgress.onKilnOpened(player, kiln);
            helper.assertTrue(player.totalExperience == experience, "Opening the same formed kiln repeatedly cannot repeat its reward");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void completionHookOnlyAwardsCurrentValidObserversOfThatKiln(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper);
        BlockPos otherController = CENTER.offset(2, 0, 0);
        helper.setBlock(otherController, ModContent.REDUCTION_KILN.get());
        KilnBlockEntity otherKiln = org.astratech.gametest.TestStackData.getBlockEntity(helper, otherController);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer watching = players.create();
            ServerPlayer differentKiln = players.create();
            ServerPlayer tooFar = players.create();
            ServerPlayer closed = players.create();
            for (ServerPlayer player : List.of(watching, differentKiln, tooFar, closed)) {
                standAt(player, kiln.getBlockPos());
            }
            KilnMenu watchingMenu = open(watching, kiln);
            open(differentKiln, otherKiln);
            KilnMenu farMenu = open(tooFar, kiln);
            tooFar.setPos(kiln.getBlockPos().getX() + 20.5, kiln.getBlockPos().getY() + 0.5,
                    kiln.getBlockPos().getZ() + 0.5);
            KilnMenu closedMenu = open(closed, kiln);
            closed.closeContainer();
            differentKiln.getInventory().setItem(0, new ItemStack(Items.COPPER_INGOT, 4));
            differentKiln.getInventory().setItem(1, ModContent.COPPER_SLAG.toStack());
            CriteriaTriggers.INVENTORY_CHANGED.trigger(differentKiln, differentKiln.getInventory(),
                    differentKiln.getInventory().getItem(1));
            helper.assertTrue(done(helper, differentKiln, "copper_and_slag"), "Stored products may teach their inventory discovery");
            helper.assertTrue(!done(helper, differentKiln, "first_reduction"), "Stored products must not forge machine completion");

            // Model the server's post-commit callback. Fixture menu identities bind known controllers;
            // the integrated caller supplies the corresponding current-menu position predicate.
            WorkshopProgress.onKilnCompleted(helper.getLevel(), kiln.getBlockPos(), player ->
                    player.containerMenu == watchingMenu || player.containerMenu == farMenu
                            || player.containerMenu == closedMenu);
            helper.assertTrue(done(helper, watching, "first_reduction"), "The current in-range observer must receive completion");
            helper.assertTrue(!done(helper, differentKiln, "first_reduction"), "Another kiln's observer is unrelated to this transaction");
            helper.assertTrue(!done(helper, tooFar, "first_reduction"), "A stale menu outside interaction range cannot receive completion");
            helper.assertTrue(!done(helper, closed, "first_reduction"), "Closing the menu stops observing that kiln");
        }
        helper.succeed();
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        player.getInventory().clearContent();
        player.getInventory().setItem(0, stack);
        CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), stack);
    }

    private static ItemStack item(String path) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id(path)).orElseThrow());
    }

    private static boolean done(GameTestHelper helper, ServerPlayer player, String path) {
        return player.getAdvancements().getOrStartProgress(advancement(helper, path)).isDone();
    }

    private static Advancement advancement(GameTestHelper helper, String path) {
        Advancement advancement = helper.getLevel().getServer().getAdvancements().getAdvancement(id(path));
        helper.assertTrue(advancement != null, "Required workshop advancement must be loaded: " + path);
        return advancement;
    }

    private static void standAt(ServerPlayer player, BlockPos controller) {
        player.setPos(controller.getX() + 0.5, controller.getY() + 0.5, controller.getZ() - 1.5);
    }

    private static KilnMenu open(ServerPlayer player, KilnBlockEntity kiln) {
        KilnMenu menu = new KilnMenu(1, player.getInventory(), kiln);
        player.containerMenu = menu;
        return menu;
    }

    private static KilnBlockEntity build(GameTestHelper helper) {
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    helper.setBlock(CENTER.offset(x, y, z), y >= 0 && x == 0 && z == 0
                            ? Blocks.AIR : ModContent.KILN_BRICKS.get());
                }
            }
        }
        BlockPos controller = CENTER.north();
        helper.setBlock(controller, ModContent.REDUCTION_KILN.get().defaultBlockState().setValue(KilnBlock.FACING, Direction.NORTH));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, controller);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
