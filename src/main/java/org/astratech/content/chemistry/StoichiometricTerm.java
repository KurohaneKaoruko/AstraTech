package org.astratech.content.chemistry;

import java.util.Objects;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;

/** A chemical identity and its positive integer formula-unit mol coefficient. */
public record StoichiometricTerm(MaterialIdentity identity, long moles) {
    public StoichiometricTerm {
        Objects.requireNonNull(identity, "identity");
        if (identity.kind() == MaterialKind.MIXTURE) {
            throw new IllegalArgumentException("A mixture has no single molar mass; expand its constituent lots: "
                    + identity.key());
        }
        if (moles <= 0) {
            throw new IllegalArgumentException("Stoichiometric coefficients must be positive whole moles");
        }
    }

    /** Explicit name for {@link #moles()}, which is a formula-unit mol coefficient, not a measured quantity. */
    public long formulaUnitMoles() {
        return moles;
    }
}
