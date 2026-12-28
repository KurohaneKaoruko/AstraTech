package org.astratech.material;

import net.minecraftforge.eventbus.api.IEventBus;

/** Typed material stack keys persisted in ItemStack NBT on Forge 1.20.1. */
public final class MaterialComponents {
    public static final MaterialComponentKey<MaterialComposition> COMPOSITION =
            new MaterialComponentKey<>("astratech:composition", MaterialComposition.CODEC);
    public static final MaterialComponentKey<StandardMatterComponent> STANDARD_MATTER =
            new MaterialComponentKey<>("astratech:standard_matter", StandardMatterComponent.CODEC);
    public static final MaterialComponentKey<MaterialParticleCountComponent> STANDARD_PARTICLE_COUNT =
            new MaterialComponentKey<>("astratech:standard_particle_count", MaterialParticleCountComponent.CODEC);
    public static final MaterialComponentKey<MaterialLedger> IMPURITY_CONTENTS =
            new MaterialComponentKey<>("astratech:impurity_contents", MaterialLedger.CODEC);
    public static final MaterialComponentKey<MaterialLedger> CONTAINED_MATERIAL =
            new MaterialComponentKey<>("astratech:contained_material", MaterialLedger.CODEC);

    private MaterialComponents() {
    }

    /** No registry event is needed for NBT-backed values; retained for the common initialization path. */
    public static void register(IEventBus bus) {
    }
}
