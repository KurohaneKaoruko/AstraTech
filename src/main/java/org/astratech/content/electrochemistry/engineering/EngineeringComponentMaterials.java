package org.astratech.content.electrochemistry.engineering;

import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Fixed prototype batches; physical flow checks never grant chemical durability or an industrial grade. */
public final class EngineeringComponentMaterials {
    public static final long KG = 1_000_000_000L;
    public static final MaterialIdentity SUCROSE = compound("electrode_sucrose_binder");
    public static final MaterialIdentity GREEN_CARBON = mixture("wet_carbon_electrode_prototype");
    public static final MaterialIdentity BAKED_CARBON = mixture("baked_carbon_composite_prototype");
    public static final MaterialIdentity GREEN_CERAMIC = mixture("wet_ceramic_prototype");
    public static final MaterialComposition ANODE = new MaterialComposition(Map.of(
            "carbon", 2_034_000_000L, "silicon", 70_000_000L, "oxygen", 80_000_000L));
    public static final MaterialComposition IRON_CATHODE = new MaterialComposition(Map.of(
            "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS / 2));
    public static final MaterialComposition DIAPHRAGM = new MaterialComposition(Map.of(
            "aluminium", 54 * KG, "silicon", 245 * KG, "oxygen", 328 * KG));
    public static final MaterialComposition GAS_PATH = DIAPHRAGM;
    public static final MaterialComposition VESSEL = DIAPHRAGM.times(4);
    public static final MaterialComposition COOLER = new MaterialComposition(Map.of(
            "silicon", 756 * KG, "oxygen", 864 * KG));
    public static final MaterialComposition WORKSTATION = new MaterialComposition(Map.of(
            "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 2, "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4, "aluminium", 648 * KG,
            "silicon", 2_940 * KG, "oxygen", 3_936 * KG));

    private EngineeringComponentMaterials() { }

    public static synchronized void register() {
        MaterialDefinitions.bootstrap();
        MaterialDefinitions.registerCompound(SUCROSE, 342_000_000L, new MaterialComposition(Map.of(
                "carbon", 144_000_000L, "hydrogen", 22_000_000L, "oxygen", 176_000_000L)));
        MaterialDefinitions.registerFixedMixture(GREEN_CARBON, charcoal(2_040_000_000L)
                .plus(ledger(SUCROSE, 342_000_000L)).plus(water(18_000_000L)));
        MaterialDefinitions.registerFixedMixture(BAKED_CARBON, ledger(MaterialDefinitions.pureElement("carbon"), 2_034_000_000L)
                .plus(ledger(MaterialCatalog.QUARTZ, 150_000_000L)));
        MaterialDefinitions.registerFixedMixture(GREEN_CERAMIC, lining(1).plus(water(18 * KG)));
        identity("electrode_sugar_binder", SUCROSE, 342_000_000L);
        identity("electrode_green_compact", GREEN_CARBON, 2_400_000_000L);
        identity("baked_carbon_anode", BAKED_CARBON, 2_184_000_000L);
        identity("iron_cathode", MaterialDefinitions.pureElement("iron"), MaterialProfiles.IRON_INGOT_MICROGRAMS / 2);
        for (String path : new String[] {"green_ceramic_diaphragm", "green_ceramic_gas_path"}) identity(path, GREEN_CERAMIC, 645 * KG);
        identity("green_ceramic_vessel", GREEN_CERAMIC, 2_580 * KG);
        for (String path : new String[] {"fired_ceramic_diaphragm", "fired_ceramic_gas_path", "ceramic_diaphragm", "ceramic_gas_path"}) {
            identity(path, MaterialCatalog.FIRED_LINING, 627 * KG);
        }
        identity("fired_ceramic_vessel", MaterialCatalog.FIRED_LINING, 2_508 * KG);
        identity("ceramic_vessel_prototype", MaterialCatalog.FIRED_LINING, 2_508 * KG);
        for (String path : new String[] {"silica_glass_blank", "formed_glass_cooler", "glass_cooler"}) {
            identity(path, MaterialCatalog.QUARTZ, 1_620 * KG);
        }
        MaterialProfiles.registerItem("astratech:component_workstation", WORKSTATION);
    }

    private static void identity(String path, MaterialIdentity identity, long mass) {
        MaterialProfiles.registerIdentity("astratech:" + path, MaterialDefinitions.lot(identity, mass), mass);
    }
    public static MaterialLedger ledger(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }
    public static MaterialLedger charcoal(long mass) { return ledger(MaterialCatalog.CHARCOAL_MIX, mass); }
    public static MaterialLedger lining(int units) { return ledger(MaterialCatalog.LINING_MIX, 627 * KG * units); }
    public static MaterialLedger water(long mass) { return ledger(MaterialCatalog.WATER, mass); }
    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
    private static MaterialIdentity compound(String path) { return new MaterialIdentity(id(path), MaterialKind.COMPOUND, "prototype"); }
    private static MaterialIdentity mixture(String path) { return new MaterialIdentity(id(path), MaterialKind.MIXTURE, "prototype"); }
}
