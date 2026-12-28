package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialItems;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MaterialCanisterSourceGameTests {
    private static final BlockPos PRESS = new BlockPos(3, 1, 3);
    private static final ResourceLocation RECIPE = ResourceLocation.parse("astratech:forming/material_canister");

    private MaterialCanisterSourceGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void ironNuggetFormsOneEmptyShellAfterBlockedAndAlteredInputAreRetained(GameTestHelper helper) {
        GameTestPlayers players = new GameTestPlayers(helper);
        closeOnFailure(players, () -> {
            helper.setBlock(PRESS.north(2).below(), Blocks.STONE);
            helper.setBlock(PRESS, FormingContent.MANUAL_FORMING_PRESS.get());
            FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, PRESS);
            var inventory = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(PRESS), Direction.UP);
            helper.assertTrue(inventory != null, "The placed press must expose its registered item capability");
            ItemStack nugget = new ItemStack(Items.IRON_NUGGET);
            var source = MaterialProfiles.require(nugget);
            helper.assertTrue(inventory.insertItem(FormingBlockEntity.INPUT, nugget.copy(), false).isEmpty(),
                    "The loaded canister recipe must admit one default iron nugget through automation");

            ServerPlayer player = players.create();
            BlockPos pos = press.getBlockPos();
            player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() - 1.5);
            helper.assertTrue(player.openMenu(press).isPresent() && player.containerMenu instanceof FormingMenu,
                    "The real server player must open the placed press menu");
            FormingMenu menu = (FormingMenu) player.containerMenu;
            var recipe = menu.recipes().stream().filter(holder -> holder.id().equals(RECIPE)).findFirst().orElseThrow();
            helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + menu.recipes().indexOf(recipe))
                            && menu.selectedRecipe().orElseThrow().id().equals(RECIPE) && menu.strokes() == 10,
                    "The loaded forming/material_canister recipe must be selectable and require ten strokes");

            // The registered shell stacks to one, so one prior product fills the real output slot.
            ItemStack blocker = MaterialItems.MATERIAL_CANISTER.toStack();
            menu.getSlot(FormingBlockEntity.OUTPUT).set(blocker.copy());
            helper.assertTrue(menu.status() == FormingMenu.OUTPUT_FULL
                            && !menu.clickMenuButton(player, FormingMenu.APPLY_STROKE) && press.progress() == 0
                            && ItemStack.matches(nugget, inventory.getStackInSlot(FormingBlockEntity.INPUT))
                            && ItemStack.matches(blocker, inventory.getStackInSlot(FormingBlockEntity.OUTPUT)),
                    "A single existing shell must block work without changing either actual inventory stack");
            helper.assertTrue(ItemStack.matches(blocker, inventory.extractItem(FormingBlockEntity.OUTPUT, 64, false)),
                    "Automation must recover the prior shell before a new batch can begin");
            helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE) && press.progress() == 1,
                    "Clearing the output must let an ordinary manual stroke start the batch");

            // Even an equal-mass override is unsupported; work cannot strip it from the actual input.
            MaterialStackData.set(inventory.getStackInSlot(FormingBlockEntity.INPUT), MaterialComponents.COMPOSITION, source);
            ItemStack altered = inventory.getStackInSlot(FormingBlockEntity.INPUT).copy();
            helper.assertTrue(!inventory.isItemValid(FormingBlockEntity.INPUT, altered)
                            && !menu.clickMenuButton(player, FormingMenu.APPLY_STROKE) && press.progress() == 0
                            && ItemStack.matches(altered, inventory.getStackInSlot(FormingBlockEntity.INPUT))
                            && inventory.getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                    "Changing components during work must cancel progress and retain the full altered nugget");
            ItemStack returned = menu.getSlot(FormingBlockEntity.INPUT).remove(1);
            helper.assertTrue(ItemStack.matches(altered, returned)
                            && inventory.getStackInSlot(FormingBlockEntity.INPUT).isEmpty(),
                    "The operator must be able to reclaim the unchanged rejected input");
            MaterialStackData.remove(returned, MaterialComponents.COMPOSITION);
            helper.assertTrue(inventory.insertItem(FormingBlockEntity.INPUT, returned, false).isEmpty(),
                    "Removing the test override must let the same nugget enter again as default input");

            for (int stroke = 1; stroke < 10; stroke++) {
                int expectedProgress = stroke;
                helper.runAfterDelay((long) stroke * FormingBlockEntity.STROKE_INTERVAL, () -> closeOnFailure(players, () -> {
                    helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                                    && press.progress() == expectedProgress
                                    && ItemStack.matches(nugget, inventory.getStackInSlot(FormingBlockEntity.INPUT))
                                    && inventory.getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                            "The restarted batch must retain its input and produce no shell before the tenth stroke");
                }));
            }
            helper.runAfterDelay(10L * FormingBlockEntity.STROKE_INTERVAL, () -> {
                try {
                    helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                                    && press.progress() == 0
                                    && inventory.getStackInSlot(FormingBlockEntity.INPUT).isEmpty(),
                            "The tenth real stroke must commit exactly the one-nugget batch and clear its work");
                    ItemStack shell = inventory.extractItem(FormingBlockEntity.OUTPUT, 64, false);
                    helper.assertTrue(shell.is(MaterialItems.MATERIAL_CANISTER.get()) && shell.getCount() == 1
                                    && shell.getMaxStackSize() == 1 && !shell.hasTag()
                                    && source.equals(MaterialProfiles.require(shell).times(shell.getCount())),
                            "The only collected product must be one empty default shell conserving every input element");
                    helper.assertTrue(inventory.getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty()
                                    && inventory.extractItem(FormingBlockEntity.OUTPUT, 64, false).isEmpty()
                                    && !menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                            "Collecting the shell once must leave no duplicate product or remaining source for another batch");
                } finally {
                    players.close();
                }
                helper.succeed();
            });
        });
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
}
