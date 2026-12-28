package org.astratech.gametest;

import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;

/** Exercise the production forming-to-progression hook with actual server players and menu actions. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class FormingProgressGameTests {
    private static final ResourceLocation CRANK_ASSISTED = id("crank_assisted");
    private static final ResourceLocation PLATE_RECIPE = id("forming/copper_plate");
    private static final BlockPos PRESS = new BlockPos(3, 1, 3);

    private FormingProgressGameTests() {
    }

    @GameTest(template = "empty")
    public static void onlyAcceptedDoubleStrokeAwardsServerPlayer(GameTestHelper helper) {
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            Advancement advancement = advancement(helper);
            int initialExperience = player.totalExperience;
            ItemStack crank = new ItemStack(item("forming_crank"));
            player.setItemSlot(EquipmentSlot.OFFHAND, crank);
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), crank);
            ListTag inventoryBefore = player.getInventory().save(new ListTag());
            assertAward(helper, player, advancement, false, initialExperience, "Holding a valid crank");

            FormingBlockEntity blocked = build(helper, new BlockPos(2, 1, 3), 1);
            FormingMenu blockedMenu = openPlate(helper, player, blocked);
            ItemStack fullOutput = new ItemStack(item("copper_plate"), 64);
            blockedMenu.getSlot(FormingBlockEntity.OUTPUT).set(fullOutput);
            helper.assertTrue(!blockedMenu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "A full output must reject the crank request before any operation can be awarded");
            assertState(helper, blocked, 1, 64, 0);
            assertAward(helper, player, advancement, false, initialExperience, "An output-blocked request");
            blockedMenu.getSlot(FormingBlockEntity.OUTPUT).set(ItemStack.EMPTY);

            player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            helper.assertTrue(blockedMenu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "A normal accepted stroke establishes a real press cooldown");
            assertState(helper, blocked, 1, 0, 1);
            assertAward(helper, player, advancement, false, initialExperience, "An ordinary +1 stroke");
            player.setItemSlot(EquipmentSlot.OFFHAND, crank);
            helper.assertTrue(!blockedMenu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "Equipping a crank cannot bypass the existing press cooldown in the same tick");
            assertState(helper, blocked, 1, 0, 1);
            assertAward(helper, player, advancement, false, initialExperience, "A cooldown-rejected crank request");

            // A fresh press has its own cooldown; this still exercises the same real player's production hook.
            FormingBlockEntity ready = build(helper, new BlockPos(4, 1, 3), 1);
            FormingMenu readyMenu = openPlate(helper, player, ready);
            helper.assertTrue(readyMenu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "A valid server-player crank action must be accepted on the ready press");
            assertState(helper, ready, 1, 0, 2);
            assertAward(helper, player, advancement, true, initialExperience + 5, "An actual accepted +2 stroke");
            helper.assertTrue(inventoryBefore.equals(player.getInventory().save(new ListTag())),
                    "Rejecting or awarding an operation cannot consume the tool or add physical reward items");
            assertState(helper, blocked, 1, 0, 1);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void cappedFinalStrokeDoesNotAwardButNextBatchDoubleStrokeDoes(GameTestHelper helper) {
        GameTestPlayers players = new GameTestPlayers(helper);
        closeOnFailure(players, () -> {
            ServerPlayer player = players.create();
            Advancement advancement = advancement(helper);
            int initialExperience = player.totalExperience;
            assertAward(helper, player, advancement, false, initialExperience, "A new server player");
            player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            FormingBlockEntity original = build(helper, PRESS, 2);
            FormingMenu originalMenu = openPlate(helper, player, original);
            helper.assertTrue(originalMenu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "A real normal stroke must create the active input and loaded recipe snapshots");
            assertState(helper, original, 2, 0, 1);
            assertAward(helper, player, advancement, false, initialExperience, "The initial ordinary stroke");

            // Only advance this unpaid-work fixture. Keep the actual recipe/input snapshots and server cooldown.
            CompoundTag saved = original.saveWithFullMetadata();
            saved.putInt("Progress", 19);
            BlockEntity loaded = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
            helper.assertTrue(loaded instanceof FormingBlockEntity, "The real saved press must deserialize");
            FormingBlockEntity restored = (FormingBlockEntity) loaded;
            player.containerMenu = player.inventoryMenu;
            helper.getLevel().removeBlockEntity(original.getBlockPos());
            helper.getLevel().setBlockEntity(restored);
            FormingMenu menu = openPlate(helper, player, restored);
            FormingBlockEntity.validateTick(helper.getLevel(), restored.getBlockPos(), restored.getBlockState(), restored);
            assertState(helper, restored, 2, 0, 19);
            helper.assertTrue(menu.strokes() == 20, "The loaded plate recipe must require twenty strokes");

            ItemStack crank = new ItemStack(item("forming_crank"));
            player.setItemSlot(EquipmentSlot.OFFHAND, crank);
            ListTag inventoryBefore = player.getInventory().save(new ListTag());
            helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "Restoring a press with a crank equipped cannot erase its real cooldown");
            assertAward(helper, player, advancement, false, initialExperience, "The restored press's rejected request");
            assertState(helper, restored, 2, 0, 19);

            helper.runAfterDelay(FormingBlockEntity.STROKE_INTERVAL, () -> closeOnFailure(players, () -> {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                        "A valid offhand crank must finish the remaining one stroke after cooldown");
                assertState(helper, restored, 1, 2, 0);
                assertAward(helper, player, advancement, false, initialExperience, "The final request capped to actual +1");
                helper.assertTrue(inventoryBefore.equals(player.getInventory().save(new ListTag())),
                        "Completing a batch must preserve the player's actual tool and inventory");
            }));

            helper.runAfterDelay(2L * FormingBlockEntity.STROKE_INTERVAL, () -> closeOnFailure(players, () -> {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                        "The next batch must accept a genuine double stroke after cooldown");
                assertState(helper, restored, 1, 2, 2);
                assertAward(helper, player, advancement, true, initialExperience + 5, "The next batch's actual +2");
            }));

            helper.runAfterDelay(3L * FormingBlockEntity.STROKE_INTERVAL, () -> {
                try {
                    helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                            "Another valid double stroke must still perform work after the criterion is complete");
                    assertState(helper, restored, 1, 2, 4);
                    assertAward(helper, player, advancement, true, initialExperience + 5,
                            "Repeating a successful double stroke must not repeat the experience reward");
                    helper.assertTrue(inventoryBefore.equals(player.getInventory().save(new ListTag())),
                            "Only one input ingot may become two plates; work and advancement rewards add no items");
                } finally {
                    players.close();
                }
                helper.succeed();
            });
        });
    }

    private static FormingBlockEntity build(GameTestHelper helper, BlockPos pos, int inputCount) {
        helper.setBlock(pos.north(2).below(), Blocks.STONE);
        helper.setBlock(pos, FormingContent.MANUAL_FORMING_PRESS.get());
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT,
                        new ItemStack(Items.COPPER_INGOT, inputCount), false).isEmpty(),
                "The complete known-composition input must enter the press");
        return press;
    }

    private static FormingMenu openPlate(GameTestHelper helper, ServerPlayer player, FormingBlockEntity press) {
        BlockPos pos = press.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() - 1.5);
        FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        var recipes = menu.recipes();
        for (int index = 0; index < recipes.size(); index++) {
            if (recipes.get(index).id().equals(PLATE_RECIPE)) {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index),
                        "The real server player must be able to select the loaded plate recipe");
                return menu;
            }
        }
        throw new IllegalStateException("Required loaded forming recipe is missing: " + PLATE_RECIPE);
    }

    private static Advancement advancement(GameTestHelper helper) {
        Advancement advancement = helper.getLevel().getServer().getAdvancements().getAdvancement(CRANK_ASSISTED);
        helper.assertTrue(advancement != null && advancement.getCriteria().containsKey("assisted_stroke"),
                "The actual crank operation advancement and its assisted_stroke criterion must be loaded");
        return advancement;
    }

    private static void assertAward(GameTestHelper helper, ServerPlayer player, Advancement advancement,
                                    boolean expected, int experience, String operation) {
        helper.assertTrue(player.getAdvancements().getOrStartProgress(advancement).isDone() == expected,
                operation + ": crank operation completion must be " + expected);
        helper.assertTrue(player.totalExperience == experience,
                operation + ": total experience must be " + experience + ", got " + player.totalExperience);
    }

    private static void assertState(GameTestHelper helper, FormingBlockEntity press, int inputs, int plates, int progress) {
        ItemStack input = press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT);
        ItemStack output = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
        helper.assertTrue(input.is(Items.COPPER_INGOT) && input.getCount() == inputs,
                "The press must retain exactly " + inputs + " default copper ingots");
        helper.assertTrue(!input.hasTag(), "Progress and rewards cannot alter input components");
        helper.assertTrue(plates == 0 ? output.isEmpty()
                        : output.is(item("copper_plate")) && output.getCount() == plates && !output.hasTag(),
                "The press must contain exactly " + plates + " default copper plates");
        helper.assertTrue(press.progress() == progress,
                "Expected actual press progress " + progress + ", got " + press.progress());
    }

    private static void closeOnFailure(GameTestPlayers players, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | Error failure) {
            try {
                players.close();
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getOptional(id(path)).orElseThrow();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
