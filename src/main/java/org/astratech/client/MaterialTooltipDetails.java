package org.astratech.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.astratech.AstraTech;
import org.astratech.material.MaterialTooltips;

/** Never poll GLFW during a search index rebuild or on a server thread. */
@EventBusSubscriber(modid = AstraTech.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class MaterialTooltipDetails {
    private MaterialTooltipDetails() { }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MaterialTooltips.setDetailsKey(() ->
                Minecraft.getInstance().isSameThread() && Screen.hasShiftDown()));
    }
}
