package org.astratech.integration;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import org.astratech.AstraTech;
import org.astratech.material.MassStonecutterRecipe;

/** Revalidates the actual input when vanilla retains a stonecutting recipe across component changes. */
@EventBusSubscriber(modid = AstraTech.MOD_ID)
public final class StonecutterMassGuard {
    private StonecutterMassGuard() {
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        Level level = event.getEntity().level();
        if (level.isClientSide() || !(event.getContainer() instanceof StonecutterMenu menu)) {
            return;
        }

        Runnable revalidate = () -> clearInvalidResult(menu, level);
        // This runs synchronously after input setChanged(), before another click can take a cached result.
        // A menu broadcast listener alone would leave that interval unguarded.
        menu.registerUpdateListener(revalidate);
        menu.addSlotListener(new ContainerListener() {
            @Override
            public void slotChanged(AbstractContainerMenu container, int slot, ItemStack stack) {
                if (slot == StonecutterMenu.INPUT_SLOT || slot == StonecutterMenu.RESULT_SLOT) {
                    revalidate.run();
                }
            }

            @Override
            public void dataChanged(AbstractContainerMenu container, int data, int value) {
                // Selecting an entry from vanilla's cached recipe list also broadcasts the result.
                revalidate.run();
            }
        });
        revalidate.run();
    }

    private static void clearInvalidResult(StonecutterMenu menu, Level level) {
        int selected = menu.getSelectedRecipeIndex();
        if (selected < 0 || selected >= menu.getRecipes().size()) {
            return;
        }
        var recipe = menu.getRecipes().get(selected);
        if (recipe instanceof MassStonecutterRecipe
                && !recipe.matches(new SingleRecipeInput(menu.getSlot(StonecutterMenu.INPUT_SLOT).getItem()), level)) {
            menu.getSlot(StonecutterMenu.RESULT_SLOT).set(ItemStack.EMPTY);
        }
    }
}
