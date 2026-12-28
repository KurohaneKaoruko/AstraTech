package org.astratech.content.chemistry;

import java.util.List;
import java.util.OptionalLong;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;

/** Exact integer-mole decomposition used by the calcite lime kiln. */
public final class CalciteLimeReaction {
    public static final long MICROGRAMS_PER_MOLE = MaterialDefinitions
            .formulaBasisMicrograms(CalciteLimeKilnMaterials.CALCIUM_CARBONATE).orElseThrow();
    public static final StoichiometricReaction EQUATION = new StoichiometricReaction(
            List.of(new StoichiometricTerm(CalciteLimeKilnMaterials.CALCIUM_CARBONATE, 1L)),
            List.of(new StoichiometricTerm(CalciteLimeKilnMaterials.CALCIUM_OXIDE, 1L),
                    new StoichiometricTerm(CalciteLimeKilnMaterials.CARBON_DIOXIDE, 1L)));

    static {
        EQUATION.requireBalanced(CalciteLimeReaction::molarMassMicrograms);
    }

    private CalciteLimeReaction() {
    }

    /** Builds the identity ledger for an exact whole-mole batch; fractional moles are not representable here. */
    public static Batch batch(long moles) {
        return new Batch(EQUATION.reactantLedger(moles, CalciteLimeReaction::molarMassMicrograms),
                EQUATION.productLedgers(moles, CalciteLimeReaction::molarMassMicrograms));
    }

    /**
     * Builds a reaction from the actual feed ledger. The ledger may carry a later, explicitly allowlisted
     * concentrate lot, but every lot must still be the canonical calcium-carbonate compound and the complete
     * feed must contain an integer number of moles.
     */
    public static Batch batch(MaterialLedger reactants) {
        if (!isPureCanonicalCalcite(reactants)) {
            throw new IllegalArgumentException("The lime kiln accepts only a pure canonical calcium-carbonate lot");
        }
        long amount = reactants.totalMicrograms();
        if (amount % MICROGRAMS_PER_MOLE != 0) {
            throw new IllegalArgumentException("Calcite feed must contain an integer number of moles");
        }
        return new Batch(reactants, EQUATION.productLedgers(amount / MICROGRAMS_PER_MOLE,
                CalciteLimeReaction::molarMassMicrograms));
    }

    /** Rejects run-of-mine mixtures even when their elemental contents happen to include calcite. */
    public static boolean isPureCanonicalCalcite(MaterialLedger ledger) {
        if (ledger == null || ledger.amountsMicrograms().isEmpty()) {
            return false;
        }
        if (ledger.amountsMicrograms().keySet().stream()
                .anyMatch(lot -> !CalciteLimeKilnMaterials.CALCIUM_CARBONATE.equals(lot.identity()))) {
            return false;
        }
        try {
            long amount = ledger.totalMicrograms();
            return ledger.elementalComposition().equals(MaterialDefinitions.composition(
                    MaterialDefinitions.lot(CalciteLimeKilnMaterials.CALCIUM_CARBONATE, amount), amount));
        } catch (IllegalArgumentException | ArithmeticException invalidLedger) {
            return false;
        }
    }

    private static long molarMassMicrograms(MaterialIdentity identity) {
        if (identity.kind() != MaterialKind.COMPOUND) {
            throw new IllegalArgumentException("Only fixed compound identities have this reaction molar mass: "
                    + identity.key());
        }
        OptionalLong basis = MaterialDefinitions.formulaBasisMicrograms(identity);
        if (basis.isEmpty()) {
            throw new IllegalArgumentException("No canonical molar-mass basis for " + identity.key());
        }
        return basis.getAsLong();
    }

    public record Batch(MaterialLedger reactants, List<MaterialLedger> products) {
        public Batch {
            products = List.copyOf(products);
            if (reactants == null || reactants.amountsMicrograms().isEmpty() || products.size() != 2) {
                throw new IllegalArgumentException("A calcite lime batch requires one reactant and two products");
            }
            MaterialLedger produced = products.get(0).plus(products.get(1));
            if (!reactants.elementalComposition().equals(produced.elementalComposition())) {
                throw new IllegalArgumentException("Calcite lime reaction batch is not element-balanced");
            }
        }
    }
}
