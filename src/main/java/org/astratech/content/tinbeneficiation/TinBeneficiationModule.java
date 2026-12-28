package org.astratech.content.tinbeneficiation;

import net.minecraftforge.eventbus.api.IEventBus;

/** Explicit entrypoint called once by the main mod after the material system is initialized. */
public final class TinBeneficiationModule {
    private TinBeneficiationModule() { }

    public static void register(IEventBus modBus) {
        TinBeneficiationContent.register(modBus);
    }
}
