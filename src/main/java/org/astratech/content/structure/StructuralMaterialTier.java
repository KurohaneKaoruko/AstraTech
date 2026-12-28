package org.astratech.content.structure;

/**
 * Game-calibrated structural material ratings.
 *
 * <p>The limits are gameplay contract values, not measurements of real materials. Both limits are
 * inclusive: a condition equal to either rating boundary is supported. Tiers are explicit and are
 * not inferred from one another; in particular, {@link #HIGH_STRENGTH} is not fusion containment.</p>
 */
public enum StructuralMaterialTier {
    STONE(600, 100),
    STEEL(1_400, 1_000),
    HIGH_STRENGTH(2_200, 5_000),
    // Retained as a separate non-fusion tier for existing structure profiles.
    REFRACTORY(1_800, 1_500),
    // Fusion containment is deliberately independent; HIGH_STRENGTH does not imply it.
    FUSION_CONTAINMENT(50_000_000, 100_000);

    private final int maxTemperatureCelsius;
    private final int maxPressureKPa;

    StructuralMaterialTier(int maxTemperatureCelsius, int maxPressureKPa) {
        this.maxTemperatureCelsius = maxTemperatureCelsius;
        this.maxPressureKPa = maxPressureKPa;
    }

    /** Maximum supported temperature in game-calibrated degrees Celsius, inclusive. */
    public int maxTemperatureCelsius() {
        return maxTemperatureCelsius;
    }

    /** Maximum supported pressure in game-calibrated kPa, inclusive. */
    public int maxPressureKPa() {
        return maxPressureKPa;
    }

    /**
     * Returns whether both supplied game conditions are within this tier's inclusive rating.
     * Non-finite inputs are rejected so a malformed structure check cannot pass open.
     */
    public boolean supports(double temperatureCelsius, double pressureKPa) {
        return Double.isFinite(temperatureCelsius)
                && Double.isFinite(pressureKPa)
                && temperatureCelsius <= maxTemperatureCelsius
                && pressureKPa <= maxPressureKPa;
    }
}
