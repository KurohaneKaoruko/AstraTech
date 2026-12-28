package org.astratech.content.waterpurification;

import java.util.Map;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Exact structural-only BOMs matching the two water assembly mass_shaped recipes. No refining identity is invented. */
public final class WaterMachineBoms {
    private static final MaterialComposition IRON = new MaterialComposition(Map.of(
            "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS));
    private static final MaterialComposition COPPER_PLATE = copper(MaterialProfiles.COPPER_INGOT_MICROGRAMS / 2);
    private static final MaterialComposition COPPER_ROD = copper(MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4);
    private static final MaterialComposition COPPER_WIRE = copper(MaterialProfiles.COPPER_INGOT_MICROGRAMS / 8);
    // Exactly the existing MaterialProfiles kiln_bricks calibration: four fired lining units.
    public static final MaterialComposition KILN_BRICK = new MaterialComposition(Map.of(
            "aluminium", 216_000_000_000L, "silicon", 980_000_000_000L, "oxygen", 1_312_000_000_000L));
    public static final MaterialComposition TANK = IRON.times(3).plus(COPPER_PLATE.times(4)).plus(COPPER_ROD.times(2));
    public static final MaterialComposition PURIFIER = IRON.times(2).plus(COPPER_PLATE.times(2))
            .plus(COPPER_ROD.times(2)).plus(COPPER_WIRE).plus(KILN_BRICK.times(2));

    private WaterMachineBoms() {
    }

    private static MaterialComposition copper(long amount) {
        return new MaterialComposition(Map.of("copper", amount));
    }

    public static void registerProfiles() {
        MaterialProfiles.registerItem("astratech:fluid_tank", TANK);
        MaterialProfiles.registerItem("astratech:water_purification_controller", PURIFIER);
    }
}
