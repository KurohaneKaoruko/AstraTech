package org.astratech.content.electrochemistry;

import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Pure data only. The integrating owner must explicitly register definitions; no machines or recipes exist here. */
public final class ElectrochemistryMaterials {
    public static final MaterialIdentity SODIUM_HYDROXIDE = compound("sodium_hydroxide");
    public static final MaterialIdentity HYDROGEN_CHLORIDE = compound("hydrogen_chloride");
    public static final MaterialIdentity SODIUM_CARBONATE = compound("sodium_carbonate");
    public static final MaterialIdentity CALCIUM_CHLORIDE = compound("calcium_chloride");
    public static final MaterialIdentity PREPARED_BRINE = mixture("prepared_electrolysis_brine");
    public static final MaterialIdentity CELL_LIQUOR = mixture("diaphragm_cell_liquor");
    public static final MaterialIdentity HYDROCHLORIC_ACID_SOLUTION = mixture("hydrochloric_acid_solution");
    public static final MaterialIdentity CARBONATED_CELL_LIQUOR = mixture("carbonated_cell_liquor");
    public static final MaterialIdentity CALCIUM_CHLORIDE_SOLUTION = mixture("calcium_chloride_solution");
    public static final MaterialIdentity RETURN_BRINE = mixture("filtered_return_brine");

    private ElectrochemistryMaterials() { }

    /** Idempotent with the silicon module's same HCl identity, mass and element vector. Never called implicitly. */
    public static synchronized void registerDefinitions() {
        MaterialDefinitions.bootstrap();
        MaterialDefinitions.registerCompound(SODIUM_HYDROXIDE, 40_000_000L,
                new MaterialComposition(Map.of("sodium", 23_000_000L, "oxygen", 16_000_000L, "hydrogen", 1_000_000L)));
        MaterialDefinitions.registerCompound(HYDROGEN_CHLORIDE, 36_500_000L,
                new MaterialComposition(Map.of("hydrogen", 1_000_000L, "chlorine", 35_500_000L)));
        MaterialDefinitions.registerCompound(SODIUM_CARBONATE, 106_000_000L,
                new MaterialComposition(Map.of("sodium", 46_000_000L, "carbon", 12_000_000L, "oxygen", 48_000_000L)));
        MaterialDefinitions.registerCompound(CALCIUM_CHLORIDE, 111_000_000L,
                new MaterialComposition(Map.of("calcium", 40_000_000L, "chlorine", 71_000_000L)));
        for (MaterialIdentity identity : new MaterialIdentity[] { PREPARED_BRINE, CELL_LIQUOR,
                HYDROCHLORIC_ACID_SOLUTION, CARBONATED_CELL_LIQUOR, CALCIUM_CHLORIDE_SOLUTION, RETURN_BRINE }) {
            MaterialDefinitions.registerMixture(identity);
        }
    }

    public static MaterialLedger compoundLedger(MaterialIdentity identity, long micrograms) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, micrograms), micrograms);
    }

    public static MaterialLedger solution(MaterialIdentity identity, MaterialLedger actualConstituents) {
        return MaterialLedger.of(MaterialLot.mixture(identity, actualConstituents), actualConstituents.totalMicrograms());
    }

    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
    private static MaterialIdentity compound(String path) { return new MaterialIdentity(id(path), MaterialKind.COMPOUND, "standard"); }
    private static MaterialIdentity mixture(String path) { return new MaterialIdentity(id(path), MaterialKind.MIXTURE, "process"); }
}
