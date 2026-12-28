package org.astratech.material;

import net.minecraft.world.item.ItemStack;

/** A weighed element. Only the old universal IDs have an unbound identity. */
public final class StandardMaterialItem extends LegacyCarrierItem {
    private final long unitMassMicrograms;
    private final MaterialIdentity identity;

    public StandardMaterialItem(long unitMassMicrograms, Properties properties) {
        this(unitMassMicrograms, properties, null);
    }

    StandardMaterialItem(long unitMassMicrograms, Properties properties, MaterialIdentity identity) {
        super(properties);
        this.identity = identity;
        if (unitMassMicrograms <= 0) {
            throw new IllegalArgumentException("A standard material unit must have positive mass");
        }
        this.unitMassMicrograms = unitMassMicrograms;
    }

    public long unitMassMicrograms() {
        return unitMassMicrograms;
    }

    public MaterialIdentity identity() { return identity; }

    @Override
    public net.minecraft.network.chat.Component getName(ItemStack stack) {
        return StandardMaterials.lot(stack)
                .map(lot -> MaterialNames.standardUnit(lot, unitMassMicrograms == StandardMaterials.KILOGRAM_MICROGRAMS))
                .orElseGet(() -> super.getName(stack));
    }
}
