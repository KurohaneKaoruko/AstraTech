package org.astratech.client.technology;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.ScreenEvent;
import org.astratech.AstraTech;

/** Adds the technology guide beside the player inventory, alongside other inventory helpers. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, value = Dist.CLIENT)
public final class TechnologyTreeInventoryButton {
    private TechnologyTreeInventoryButton() {
    }

    @SubscribeEvent
    public static void onInventoryInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof InventoryScreen inventory)) return;
        int left = inventory.getGuiLeft();
        int y = inventory.getGuiTop() + 5;
        int x = left - 24;
        while (x >= 2 && overlapsExisting(event, x, y)) x -= 24;
        x = Math.max(2, x);
        Button button = Button.builder(Component.translatable("gui.astratech.technology.inventory_button"),
                        ignored -> {
                            Minecraft minecraft = Minecraft.getInstance();
                            if (minecraft.player != null && minecraft.level != null) {
                                minecraft.setScreen(new TechnologyTreeScreen(inventory));
                            }
                        })
                .bounds(x, y, 22, 20)
                .tooltip(Tooltip.create(Component.translatable(
                        "gui.astratech.technology.inventory_button.tooltip")))
                .build();
        event.addListener(button);
    }

    private static boolean overlapsExisting(ScreenEvent.Init.Post event, int x, int y) {
        for (var listener : event.getListenersList()) {
            if (listener instanceof AbstractWidget widget
                    && x < widget.getX() + widget.getWidth() && x + 22 > widget.getX()
                    && y < widget.getY() + widget.getHeight() && y + 20 > widget.getY()) {
                return true;
            }
        }
        return false;
    }
}
