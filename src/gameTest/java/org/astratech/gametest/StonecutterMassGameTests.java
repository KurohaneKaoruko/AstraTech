package org.astratech.gametest;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class StonecutterMassGameTests {
    private StonecutterMassGameTests() { }

    @GameTest(template = "empty")
    public static void retiredElementSampleStonecuttingRoutesAreAbsent(GameTestHelper helper) {
        for (String metal : java.util.List.of("iron", "copper", "gold")) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                    "astratech", "element_" + metal + "_sample_stonecutting");
            helper.assertTrue(helper.getLevel().getRecipeManager().byKey(id).isEmpty(),
                    "Vanilla metal ingots must not have duplicate element conversion routes: " + id);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void ordinaryVanillaStonecuttingIsUnaffected(GameTestHelper helper) {
        FakePlayer player = player(helper);
        StonecutterMenu menu = openMenu(player);
        menu.getSlot(StonecutterMenu.INPUT_SLOT).set(new ItemStack(Items.STONE, 2));
        int selected = -1;
        for (int index = 0; index < menu.getRecipes().size(); index++) {
            var recipe = menu.getRecipes().get(index);
            if (recipe.getSerializer() == RecipeSerializer.STONECUTTER
                    && recipe.getResultItem(helper.getLevel().registryAccess()).is(Items.STONE_SLAB)) {
                selected = index;
                break;
            }
        }
        helper.assertTrue(selected >= 0, "The loaded vanilla stone-to-slab recipe must be selectable");
        menu.clickMenuButton(player, selected);
        ItemStack expected = menu.getSlot(StonecutterMenu.RESULT_SLOT).getItem().copy();
        helper.assertTrue(expected.is(Items.STONE_SLAB) && expected.getCount() == 2,
                "The vanilla recipe must produce two slabs");
        menu.clicked(StonecutterMenu.RESULT_SLOT, 0, ClickType.PICKUP, player);
        helper.assertTrue(ItemStack.matches(menu.getCarried(), expected)
                        && menu.getSlot(StonecutterMenu.INPUT_SLOT).getItem().getCount() == 1,
                "Vanilla stonecutting remains extractable and consumes one input");
        helper.succeed();
    }

    private static FakePlayer player(GameTestHelper helper) {
        return new FakePlayer(helper.getLevel(), new GameProfile(UUID.randomUUID(), "stonecutter-test"));
    }

    private static StonecutterMenu openMenu(FakePlayer player) {
        StonecutterMenu menu = new StonecutterMenu(1, player.getInventory());
        player.containerMenu = menu;
        MinecraftForge.EVENT_BUS.post(new PlayerContainerEvent.Open(player, menu));
        return menu;
    }
}
