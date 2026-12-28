package org.astratech.content.electrochemistry.brine;

import java.math.BigInteger;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Process identities; neither is a purity certificate or a generic compound replacement. */
public final class BrineSeparationMaterials {
    public static final MaterialIdentity CRUSHED_HALITE = new MaterialIdentity(
            ElectrochemistryMaterials.id("crushed_halite"), MaterialKind.MIXTURE, "crushed");
    public static final MaterialIdentity FILTER_CAKE = new MaterialIdentity(
            ElectrochemistryMaterials.id("halite_filter_cake"), MaterialKind.MIXTURE, "ideal_binary_filter");

    private BrineSeparationMaterials() { }

    /** Explicit registration by the integrating owner; no content, station or recipe registrations. */
    public static synchronized void registerDefinitions() {
        MaterialDefinitions.bootstrap();
        MaterialDefinitions.registerMixture(CRUSHED_HALITE);
        MaterialDefinitions.registerMixture(FILTER_CAKE);
    }

    /** A real crushed 80:20 NaCl/gypsum batch, retaining its supplied actual child lots. */
    public static MaterialLedger crushedHalite(MaterialLedger actualConstituents) {
        requireCrushedContents(actualConstituents);
        return wrap(CRUSHED_HALITE, actualConstituents);
    }

    static MaterialLedger filterCake(MaterialLedger actualGypsum) {
        requireGypsum(actualGypsum);
        if (actualGypsum.totalMicrograms() != BrineSeparation.GYPSUM_MICROGRAMS) {
            throw new IllegalArgumentException("A filter-cake packet must hold one actual gypsum dose");
        }
        return wrap(FILTER_CAKE, actualGypsum);
    }

    static void requireCrushedContents(MaterialLedger contents) {
        if (contents == null || contents.amountsMicrograms().isEmpty()
                || contents.amountsMicrograms().keySet().stream().anyMatch(lot ->
                !lot.identity().equals(MaterialCatalog.SODIUM_CHLORIDE)
                        && !lot.identity().equals(MaterialCatalog.GYPSUM))) {
            throw new IllegalArgumentException("Crushed halite requires actual NaCl and gypsum identities");
        }
        long salt = amountOf(contents, MaterialCatalog.SODIUM_CHLORIDE);
        long gypsum = amountOf(contents, MaterialCatalog.GYPSUM);
        if (salt <= 0 || gypsum <= 0 || !BigInteger.valueOf(salt).equals(BigInteger.valueOf(gypsum).multiply(BigInteger.valueOf(4)))) {
            throw new IllegalArgumentException("Outside the reviewed 80:20 crushed halite assay");
        }
    }

    static void requireGypsum(MaterialLedger contents) {
        if (contents == null || contents.amountsMicrograms().isEmpty()
                || contents.amountsMicrograms().keySet().stream().anyMatch(lot -> !lot.identity().equals(MaterialCatalog.GYPSUM))) {
            throw new IllegalArgumentException("Filter cake must retain actual gypsum lots");
        }
    }

    static long amountOf(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().entrySet().stream().filter(entry -> entry.getKey().identity().equals(identity))
                .mapToLong(java.util.Map.Entry::getValue).reduce(0L, Math::addExact);
    }

    private static MaterialLedger wrap(MaterialIdentity identity, MaterialLedger actualContents) {
        return MaterialLedger.of(MaterialLot.mixture(identity, actualContents), actualContents.totalMicrograms());
    }
}
