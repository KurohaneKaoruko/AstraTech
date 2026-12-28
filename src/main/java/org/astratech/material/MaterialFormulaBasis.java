package org.astratech.material;

import java.util.Objects;
import java.util.Map;

/**
 * Exact game molar-mass and counted-particle anchor for a fixed compound.
 *
 * <p>The amount is micrograms per mole of the declared counting object (formula units
 * or molecules). The integer atom vector is registered separately from the mass vector;
 * it is only exposed for compounds whose formula and count basis were explicitly reviewed.
 * It is not inferred for elements, mixtures, ores, or reference assays.</p>
 */
public final class MaterialFormulaBasis {
    private final MaterialIdentity identity;
    private final String formula;
    private final String countingObject;
    private final long microgramsPerMole;
    private final MaterialComposition formulaComposition;
    private final ElementParticleVector atomsPerCountingUnit;

    MaterialFormulaBasis(MaterialIdentity identity, String formula, String countingObject,
                         long microgramsPerMole, MaterialComposition formulaComposition,
                         Map<String, Long> atomsPerCountingUnit) {
        this.identity = Objects.requireNonNull(identity, "identity");
        this.formula = Objects.requireNonNull(formula, "formula");
        this.countingObject = Objects.requireNonNull(countingObject, "countingObject");
        this.microgramsPerMole = microgramsPerMole;
        this.formulaComposition = Objects.requireNonNull(formulaComposition, "formulaComposition");
        this.atomsPerCountingUnit = ElementParticleVector.stoichiometry(atomsPerCountingUnit);
        if (identity.kind() != MaterialKind.COMPOUND || formula.isBlank() || formula.length() > 64
                || !countingObject.matches("[a-z_]{1,32}") || microgramsPerMole <= 0
                || formulaComposition.totalMicrograms() != microgramsPerMole) {
            throw new IllegalArgumentException("A formula basis must describe a fixed compound: " + identity.key());
        }
    }

    public MaterialIdentity identity() {
        return identity;
    }

    public String formula() {
        return formula;
    }

    public String countingObject() {
        return countingObject;
    }

    public long microgramsPerMole() {
        return microgramsPerMole;
    }

    public MaterialComposition formulaComposition() {
        return formulaComposition;
    }

    /** Exact integer atoms in one declared molecule or formula unit; never inferred from its mass vector. */
    public ElementParticleVector atomsPerCountingUnit() {
        return atomsPerCountingUnit;
    }

    /** Smallest positive microgram amount whose per-element formula vector is exact in integer micrograms. */
    public long minimumExactMassQuantumMicrograms() {
        long commonDivisor = 0;
        for (long elementMass : formulaComposition.elements().values()) {
            commonDivisor = greatestCommonDivisor(commonDivisor, elementMass);
        }
        return microgramsPerMole / commonDivisor;
    }

    private static long greatestCommonDivisor(long first, long second) {
        long left = first;
        long right = second;
        while (right != 0) {
            long remainder = left % right;
            left = right;
            right = remainder;
        }
        return left;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MaterialFormulaBasis basis)) {
            return false;
        }
        return microgramsPerMole == basis.microgramsPerMole
                && identity.equals(basis.identity)
                && formula.equals(basis.formula)
                && countingObject.equals(basis.countingObject)
                && formulaComposition.equals(basis.formulaComposition)
                && atomsPerCountingUnit.equals(basis.atomsPerCountingUnit);
    }

    @Override
    public int hashCode() {
        return Objects.hash(identity, formula, countingObject, microgramsPerMole, formulaComposition, atomsPerCountingUnit);
    }
}
