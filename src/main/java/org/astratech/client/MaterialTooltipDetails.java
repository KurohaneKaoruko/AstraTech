package org.astratech.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import org.astratech.AstraTech;
import org.astratech.material.MaterialTooltips;

/** Keeps the detailed element ledger out of ordinary tooltips. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, value = Dist.CLIENT)
public final class MaterialTooltipDetails {
    private MaterialTooltipDetails() {
    }

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        if (Screen.hasShiftDown()) {
            MaterialTooltips.appendElementBreakdown(event.getItemStack(), event.getToolTip());
        }
    }
}
