package org.astratech.material;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;

/** Call once from the mod constructor, before content registration. No item holders are resolved here. */
public final class MaterialSystem {
    private MaterialSystem() {
    }

    public static void register(IEventBus modBus) {
        MaterialDefinitions.bootstrap();
        MaterialComponents.register(modBus);
        MaterialRecipeSerializers.register(modBus);
        MinecraftForge.EVENT_BUS.addListener(MaterialRecipeAudit::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(MaterialRecipeAudit::onDatapackSync);
        MinecraftForge.EVENT_BUS.addListener(MaterialTooltips::onItemTooltip);
    }
}
