package org.astratech.content.progression;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import org.astratech.AstraTech;
import org.astratech.client.technology.TechnologyTreeScreen;

@EventBusSubscriber(modid = AstraTech.MOD_ID, value = Dist.CLIENT)
public final class TechnologyTreeGuideKeyHandler {
    private TechnologyTreeGuideKeyHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        while (TechnologyTreeGuideKey.OPEN_GUIDE.consumeClick()) {
            if (minecraft.player != null && minecraft.level != null && minecraft.screen == null) {
                minecraft.setScreen(new TechnologyTreeScreen());
            }
        }
    }
}
