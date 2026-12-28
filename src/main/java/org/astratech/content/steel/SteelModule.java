package org.astratech.content.steel;

import net.minecraftforge.eventbus.api.IEventBus;

/** Main-mod registration entry point for the early iron/steel route. */
public final class SteelModule {
    private SteelModule() { }

    public static void register(IEventBus modBus) {
        SteelContent.register(modBus);
    }
}
