package org.astratech.content.processing;

import java.util.List;
import org.astratech.material.MaterialLedger;

/** Ledger checks for identity-preserving handling and explicit identity-changing processes. */
public final class MaterialProcessAudit {
    private MaterialProcessAudit() {
    }

    public enum Rule {
        /** Mechanical sizing, screening, or packaging may not alter any lot identity or ratio. */
        IDENTITY_PRESERVING,
        /** An explicit chemistry or separation recipe may change identities but must balance every element. */
        EXPLICIT_TRANSFORMATION
    }

    public static void requireConserved(MaterialLedger input, List<MaterialLedger> outputs, Rule rule) {
        if (input == null || outputs == null || rule == null || input.amountsMicrograms().isEmpty()) {
            throw new IllegalArgumentException("A material process needs a nonempty input ledger and a conservation rule");
        }
        MaterialLedger produced = MaterialLedger.EMPTY;
        for (MaterialLedger output : outputs) {
            if (output == null) {
                throw new IllegalArgumentException("A material process has a null output ledger");
            }
            produced = produced.plus(output);
        }
        boolean conserved = rule == Rule.IDENTITY_PRESERVING ? input.equals(produced)
                : input.elementalComposition().equals(produced.elementalComposition());
        if (!conserved) {
            throw new IllegalArgumentException("Material ledger imbalance for " + rule + ": input="
                    + input.amountsMicrograms() + ", output=" + produced.amountsMicrograms());
        }
    }
}
