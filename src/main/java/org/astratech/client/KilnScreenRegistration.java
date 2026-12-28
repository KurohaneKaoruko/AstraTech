package org.astratech.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.astratech.AstraTech;
import org.astratech.content.kiln.KilnMenus;

@EventBusSubscriber(modid = AstraTech.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class KilnScreenRegistration {
    private KilnScreenRegistration() {
    }

    @SubscribeEvent
    public static void registerScreens(FMLClientSetupEvent event) {
        event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(
                KilnMenus.REDUCTION_KILN.get(), KilnScreen::new));
    }
}
