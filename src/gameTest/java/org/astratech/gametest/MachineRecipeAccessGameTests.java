package org.astratech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.impurityseparator.ImpuritySeparatorContent;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.MassStonecutterRecipe;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MachineRecipeAccessGameTests {
    private static final BlockPos TABLE = new BlockPos(3, 2, 3);

    private MachineRecipeAccessGameTests() { }

    @GameTest(template = "empty")
    public static void workbenchAndStonecutterExposeAllFiveOneBlockResults(GameTestHelper h) {
        h.setBlock(TABLE, Blocks.CRAFTING_TABLE);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(h.absolutePos(TABLE.south()).getCenter());
            ItemStack stone = new ItemStack(Items.COBBLESTONE, 2);
            ItemStack lining = new ItemStack(ModContent.KILN_BRICKS.get(), 2);
            craft(h, player, stone, new ItemStack(MineralProcessingContent.CRUSHER_FRAME.get()));
            craft(h, player, lining, new ItemStack(StandardizationContent.STANDARDIZATION_MACHINE.get()));
            h.setBlock(TABLE, Blocks.STONECUTTER);
            cut(h, player, stone, new ItemStack(ChemistryContent.CALCITE_LIME_KILN.get()));
            cut(h, player, stone, new ItemStack(ChemistryContent.LIME_KILN_GAS_HOOD.get()));
            cut(h, player, lining, new ItemStack(ImpuritySeparatorContent.IMPURITY_SEPARATOR.get()));
        }
        h.succeed();
    }

    private static void craft(GameTestHelper h, ServerPlayer player, ItemStack input, ItemStack expected) {
        var menu = new CraftingMenu(1, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(TABLE)));
        player.containerMenu = menu;
        menu.getSlot(5).set(input.copy());
        menu.clicked(0, 0, ClickType.PICKUP, player);
        check(h, menu.getCarried(), menu.getSlot(5).getItem(), input, expected);
        player.closeContainer();
    }

    private static void cut(GameTestHelper h, ServerPlayer player, ItemStack input, ItemStack expected) {
        var menu = new StonecutterMenu(2, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(TABLE)));
        player.containerMenu = menu;
        MinecraftForge.EVENT_BUS.post(new PlayerContainerEvent.Open(player, menu));
        var slot = menu.getSlot(StonecutterMenu.INPUT_SLOT);
        slot.set(input.copy());
        var entry = menu.getRecipes().stream().filter(recipe -> recipe instanceof MassStonecutterRecipe
                && ItemStack.matches(recipe.getResultItem(h.getLevel().registryAccess()), expected)).findFirst().orElseThrow();
        int index = menu.getRecipes().indexOf(entry);
        h.assertTrue(menu.clickMenuButton(player, index), "Select the loaded stonecutter entry for " + expected);
        menu.clicked(StonecutterMenu.RESULT_SLOT, 0, ClickType.PICKUP, player);
        check(h, menu.getCarried(), slot.getItem(), input, expected);
        menu.setCarried(ItemStack.EMPTY);
        ItemStack changed = input.copyWithCount(1);
        TestStackData.setCustomName(changed, Component.literal("reserved"));
        slot.set(changed.copy());
        menu.clickMenuButton(player, index);
        menu.clicked(StonecutterMenu.RESULT_SLOT, 0, ClickType.PICKUP, player);
        h.assertTrue(ItemStack.matches(slot.getItem(), changed) && menu.getCarried().isEmpty(),
                "Re-selecting a cached stonecutter entry cannot strip an altered input");
        player.closeContainer();
    }

    private static void check(GameTestHelper h, ItemStack result, ItemStack remaining, ItemStack input, ItemStack expected) {
        h.assertTrue(ItemStack.matches(result, expected) && ItemStack.matches(remaining, input.copyWithCount(1))
                        && MaterialProfiles.require(result).equals(MaterialProfiles.require(input)),
                "Taking " + expected + " from the menu consumes exactly one calibrated block");
    }
}
