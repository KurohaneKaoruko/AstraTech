package org.astratech.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.astratech.AstraTech;
import org.astratech.content.forming.FormingContent;

@EventBusSubscriber(modid = AstraTech.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class FormingScreenRegistration {
    private FormingScreenRegistration() {
    }

    @SubscribeEvent
    public static void registerScreens(FMLClientSetupEvent event) {
        event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(
                FormingContent.FORMING_MENU.get(), FormingScreen::new));
    }
}
