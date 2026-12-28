package org.astratech.content.tinbronze;

import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.astratech.AstraTech;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Reviewed CuSn10 alloy identity, separate from an unalloyed Cu/Sn charge and from reference samples. */
public final class TinBronzeMaterials {
    // A metered tin charge for CuSn10: 9 parts Cu to 1 part Sn by mass.
    public static final long TIN_INGOT_MICROGRAMS = MaterialProfiles.COPPER_INGOT_MICROGRAMS / 9;
    public static final long BRONZE_ROD_MICROGRAMS = MaterialProfiles.COPPER_INGOT_MICROGRAMS / 4;
    public static final MaterialIdentity TIN = MaterialDefinitions.pureElement("tin");
    public static final MaterialIdentity COPPER = MaterialDefinitions.pureElement("copper");
    public static final MaterialIdentity BRONZE = new MaterialIdentity(
            ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "bronze"), MaterialKind.MIXTURE,
            "cu_sn_90_10_alloyed");
    private static boolean registered;

    private TinBronzeMaterials() { }

    public static synchronized void registerProfiles() {
        if (registered) return;
        MaterialDefinitions.registerFixedMixture(BRONZE, MaterialLedger.of(Map.of(
                MaterialLot.fixed(COPPER), 9L, MaterialLot.fixed(TIN), 1L)));
        MaterialProfiles.registerIdentity(AstraTech.MOD_ID + ":tin_ingot", MaterialLot.fixed(TIN),
                TIN_INGOT_MICROGRAMS);
        MaterialProfiles.registerIdentity(AstraTech.MOD_ID + ":bronze_rod_blank", bronzeLot(),
                BRONZE_ROD_MICROGRAMS);
        MaterialProfiles.registerIdentity(AstraTech.MOD_ID + ":bronze_rod", bronzeLot(),
                BRONZE_ROD_MICROGRAMS);
        MaterialProfiles.registerItem(AstraTech.MOD_ID + ":metallurgical_retort", new MaterialComposition(Map.of(
                "iron", MaterialProfiles.IRON_INGOT_MICROGRAMS * 4, "copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS / 8, "aluminium", 216_000_000_000L,
                "silicon", 980_000_000_000L, "oxygen", 1_312_000_000_000L)));
        registered = true;
    }

    /** A 10 microgram ratio basis; callers scale it only to exact multiples, never remove its alloy identity. */
    public static MaterialLot bronzeLot() {
        return MaterialDefinitions.defaultLot(BRONZE).orElseThrow();
    }

    public static MaterialLedger bronze(long micrograms) {
        return MaterialLedger.of(bronzeLot(), micrograms);
    }

    /** Only the reviewed alloy lot enters casting; a loose Cu/Sn charge is a different material. */
    public static boolean isBronze(MaterialLedger ledger) {
        if (ledger.amountsMicrograms().size() != 1) return false;
        var entry = ledger.amountsMicrograms().entrySet().iterator().next();
        return entry.getValue() % 10 == 0 && entry.getKey().equals(bronzeLot());
    }
}
