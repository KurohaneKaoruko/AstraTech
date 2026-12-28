package org.astratech.content.electrochemistry;

import java.util.LinkedHashMap;
import java.util.Map;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Every body and column head keeps the complete structural bill without a refining identity. */
public final class ElectrochemistryPrototypeMaterials {
    private static final MaterialComposition CHASSIS = new MaterialComposition(Map.of(
            "iron", Math.multiplyExact(MaterialProfiles.IRON_INGOT_MICROGRAMS / 2, 4),
            "copper", Math.multiplyExact(MaterialProfiles.COPPER_INGOT_MICROGRAMS / 8, 2)));

    private ElectrochemistryPrototypeMaterials() { }

    public static String itemPath(Stage stage) {
        return switch (stage) {
            case PREPARE_BRINE -> "brine_preparation_station";
            case ELECTROLYZE -> "diaphragm_electrolyzer";
            case SYNTHESIZE_AND_ABSORB -> "hydrogen_chlorine_absorber";
            case ACID_DIGEST_CALCITE -> "calcite_acid_reactor";
            case ABSORB_CARBON_DIOXIDE -> "cell_liquor_carbonator";
            case PRECIPITATE_CALCITE -> "chemical_collector";
            case CONCENTRATE_BRINE -> "condenser";
        };
    }

    /** Quantities of real component items; kept explicit for independent loaded-registry audits. */
    public static Map<String, Integer> components(Stage stage) {
        Map<String, Integer> components = new LinkedHashMap<>();
        components.put("iron_plate", 4);
        components.put("copper_wire", 2);
        components.put("ceramic_vessel_prototype", 1);
        switch (stage) {
            case ELECTROLYZE -> {
                components.put("baked_carbon_anode", 1);
                components.put("iron_cathode", 1);
                components.put("ceramic_diaphragm", 1);
                components.put("ceramic_gas_path", 2);
            }
            case SYNTHESIZE_AND_ABSORB -> {
                components.put("glass_cooler", 1);
                components.put("ceramic_gas_path", 2);
            }
            case ACID_DIGEST_CALCITE, ABSORB_CARBON_DIOXIDE -> components.put("ceramic_gas_path", 1);
            case PRECIPITATE_CALCITE -> components.put("ceramic_diaphragm", 1);
            case CONCENTRATE_BRINE -> components.put("glass_cooler", 1);
            case PREPARE_BRINE -> { }
        }
        return Map.copyOf(components);
    }

    public static MaterialComposition bill(Stage stage) {
        MaterialComposition body = CHASSIS.plus(EngineeringComponentMaterials.VESSEL);
        return switch (stage) {
            case PREPARE_BRINE -> body;
            case ELECTROLYZE -> body.plus(EngineeringComponentMaterials.ANODE)
                    .plus(EngineeringComponentMaterials.IRON_CATHODE)
                    .plus(EngineeringComponentMaterials.DIAPHRAGM)
                    .plus(EngineeringComponentMaterials.GAS_PATH.times(2));
            case SYNTHESIZE_AND_ABSORB -> body.plus(EngineeringComponentMaterials.COOLER)
                    .plus(EngineeringComponentMaterials.GAS_PATH.times(2));
            case ACID_DIGEST_CALCITE, ABSORB_CARBON_DIOXIDE -> body.plus(EngineeringComponentMaterials.GAS_PATH);
            case PRECIPITATE_CALCITE -> body.plus(EngineeringComponentMaterials.DIAPHRAGM);
            case CONCENTRATE_BRINE -> body.plus(EngineeringComponentMaterials.COOLER);
        };
    }

    public static void registerProfiles() {
        MaterialComposition plates = new MaterialComposition(Map.of("iron", MaterialProfiles.IRON_INGOT_MICROGRAMS));
        MaterialProfiles.registerItem("astratech:chemical_manifold", plates.plus(EngineeringComponentMaterials.COOLER)
                .plus(EngineeringComponentMaterials.GAS_PATH.times(2)));
        MaterialProfiles.registerItem("astratech:filter_housing", plates.plus(EngineeringComponentMaterials.DIAPHRAGM)
                .plus(EngineeringComponentMaterials.VESSEL));
        for (Stage stage : Stage.values()) {
            MaterialProfiles.registerItem("astratech:" + itemPath(stage), bill(stage));
        }
    }
}
