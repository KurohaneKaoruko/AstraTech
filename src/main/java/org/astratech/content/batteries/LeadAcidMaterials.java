package org.astratech.content.batteries;

import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Calibrated flooded-cell materials and the distinct physical forms used in manufacture. */
public final class LeadAcidMaterials {
    public static final long G = 1_000_000L;
    public static final MaterialIdentity LEAD = MaterialDefinitions.pureElement("lead");
    public static final MaterialIdentity LEAD_OXIDE = standard("lead_oxide");
    public static final MaterialIdentity LEAD_SULFATE = standard("anglesite");
    public static final MaterialIdentity SULFURIC_ACID = standard("sulfuric_acid");
    public static final MaterialIdentity WATER = MaterialCatalog.WATER;
    public static final MaterialIdentity LEAD_DIOXIDE = standard("lead_dioxide");
    public static final MaterialIdentity TRIBASIC_LEAD_SULFATE = standard("tribasic_lead_sulfate");
    public static final MaterialIdentity GRID = form("lead_battery_grid");
    public static final MaterialIdentity GLASS_PREFORM = form("battery_silica_glass_preform");
    public static final MaterialIdentity SILICA_FIBER = form("battery_silica_fiber");
    public static final MaterialIdentity SEPARATOR = form("silica_fiber_separator");
    public static final MaterialIdentity VESSEL = form("fused_silica_battery_vessel");
    public static final MaterialIdentity WET_PASTE = form("wet_lead_battery_paste");
    public static final MaterialIdentity WET_PLATES = form("pasted_lead_battery_plates");
    public static final MaterialIdentity CURED_WET_PLATES = form("cured_wet_lead_battery_plates");
    public static final MaterialIdentity CURED_PLATES = form("cured_lead_battery_plates");
    public static final MaterialIdentity FILLED_PLATES = form("immersed_lead_battery_plates");
    public static final MaterialIdentity NEGATIVE_PLATE = form("lead_battery_negative_plate");
    public static final MaterialIdentity POSITIVE_PLATE = form("lead_battery_positive_plate");
    public static final MaterialIdentity CELL = form("unformed_lead_acid_cell");
    public static final long GRID_MASS = 51_760_000L;
    public static final long SEPARATOR_MASS = 60 * G;
    public static final long VESSEL_MASS = 500 * G;
    public static final long OXIDE_MASS = 892_160_000L;
    public static final long PASTE_ACID_MASS = 49 * G;
    public static final long PASTE_WATER_MASS = 90 * G;
    public static final long TRIBASIC_MASS = 990_160_000L;
    public static final long PASTE_SOLID_MASS = OXIDE_MASS + PASTE_ACID_MASS;
    public static final long FILL_ACID_MASS = 539 * G;
    public static final long FILL_WATER_MASS = 1_176 * G;
    public static final long ELECTRODE_SULFATE_MASS = 606_080_000L;
    public static final long DISCHARGED_WATER_MASS = 1_248 * G;
    public static final long RESERVE_ACID_MASS = 196 * G;
    public static final long ACTIVE_MASS = 2_656_160_000L;
    public static final long FIXED_MASS = GRID_MASS * 2 + SEPARATOR_MASS + VESSEL_MASS;
    public static final long CELL_MASS = ACTIVE_MASS + FIXED_MASS;

    private LeadAcidMaterials() { }

    /** Must run before MaterialForms creates its physical batch carriers. */
    public static void register() {
        if (!MaterialDefinitions.contains(LEAD_DIOXIDE) || !MaterialDefinitions.contains(TRIBASIC_LEAD_SULFATE))
            throw new IllegalStateException("Battery phase formulas must be registered by the mineral catalogue first");
        for (var identity : new MaterialIdentity[] { GRID, GLASS_PREFORM, SILICA_FIBER, SEPARATOR, VESSEL, WET_PASTE, WET_PLATES, CURED_WET_PLATES,
                CURED_PLATES, FILLED_PLATES, NEGATIVE_PLATE, POSITIVE_PLATE, CELL }) {
            MaterialDefinitions.registerMixture(identity);
        }
    }

    public static MaterialLedger amount(MaterialIdentity identity, long mass) {
        return mass == 0 ? MaterialLedger.EMPTY : MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }

    public static MaterialLedger enclosed(MaterialIdentity identity, MaterialLedger actual) {
        return MaterialLedger.of(MaterialLot.mixture(identity, actual), actual.totalMicrograms());
    }

    private static MaterialIdentity standard(String path) {
        return MaterialDefinitions.identity(path, MaterialKind.COMPOUND, "standard");
    }
    private static MaterialIdentity form(String path) {
        return MaterialDefinitions.identity(path, MaterialKind.MIXTURE, "battery_form");
    }
}
