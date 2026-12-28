package org.astratech.content.geology.ores;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = "astratech", value = Dist.CLIENT)
public final class MineralImportClient {
    private MineralImportClient() { }

    @SubscribeEvent
    public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        if (event.getConnection() != null && !event.getConnection().isMemoryConnection()) MineralImports.clear();
    }
}
