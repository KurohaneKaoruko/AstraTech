package org.astratech.material;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Read-only public view of one canonical material definition.
 *
 * <p>The composition basis is the smallest basis used by the ledger to retain an
 * exact fixed composition. It is deliberately separate from the optional formula
 * basis: a reviewed assay or reference vector may be usable for mass accounting
 * without being a trustworthy molar-mass definition.</p>
 */
public record MaterialDefinition(MaterialIdentity identity, long compositionBasisMicrograms,
                                 Optional<MaterialComposition> basisComposition,
                                 Optional<MaterialLot> defaultLot,
                                 OptionalLong formulaBasisMicrograms) {
    public MaterialDefinition {
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(basisComposition, "basisComposition");
        Objects.requireNonNull(defaultLot, "defaultLot");
        Objects.requireNonNull(formulaBasisMicrograms, "formulaBasisMicrograms");
        if (compositionBasisMicrograms < 0) {
            throw new IllegalArgumentException("A composition basis cannot be negative");
        }
        if (basisComposition.isPresent()
                && basisComposition.orElseThrow().totalMicrograms() != compositionBasisMicrograms) {
            throw new IllegalArgumentException("Composition basis does not match its elemental vector: "
                    + identity.key());
        }
        if (formulaBasisMicrograms.isPresent()
                && (identity.kind() != MaterialKind.COMPOUND
                || formulaBasisMicrograms.orElseThrow() <= 0
                || formulaBasisMicrograms.orElseThrow() != compositionBasisMicrograms)) {
            throw new IllegalArgumentException("Invalid formula basis for " + identity.key());
        }
        if (defaultLot.isPresent() && !defaultLot.orElseThrow().identity().equals(identity)) {
            throw new IllegalArgumentException("Default lot identity does not match definition: " + identity.key());
        }
    }

    public boolean hasFixedComposition() {
        return basisComposition.isPresent();
    }

    public boolean hasFormulaBasis() {
        return formulaBasisMicrograms.isPresent();
    }
}
