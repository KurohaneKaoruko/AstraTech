package org.astratech.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.astratech.AstraTech;
import org.astratech.content.silicon.SiliconMenus;

@EventBusSubscriber(modid = AstraTech.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class SiliconFurnaceScreenRegistration {
    private SiliconFurnaceScreenRegistration() { }

    @SubscribeEvent public static void registerScreens(FMLClientSetupEvent event) {
        event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(
                SiliconMenus.SILICON_FURNACE.get(), SiliconFurnaceScreen::new));
    }
}
