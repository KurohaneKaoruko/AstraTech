package org.astratech.content.chemistry.reactions;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;

/** Supplies an exact integer number of micrograms per mole of formula units. */
@FunctionalInterface
public interface MolarMassProvider {
    /** Returns empty when no reviewed molar mass is available for this identity. */
    OptionalLong findMicrogramsPerMole(MaterialIdentity identity);

    default long requireMicrogramsPerMole(MaterialIdentity identity) {
        Objects.requireNonNull(identity, "identity");
        if (identity.kind() == MaterialKind.MIXTURE) {
            throw new IllegalArgumentException("A mixture has no single molar mass: " + identity.key());
        }
        OptionalLong molarMass = Objects.requireNonNull(findMicrogramsPerMole(identity),
                "molar mass provider result");
        if (molarMass.isEmpty() || molarMass.getAsLong() <= 0) {
            throw new IllegalArgumentException("No positive exact molar mass is defined for " + identity.key());
        }
        return molarMass.getAsLong();
    }

    /**
     * Uses the reviewed material catalog for compounds. Elements are excluded because their catalog basis is not
     * an atomic molar mass; callers must supply an explicit value for an elemental species when needed.
     */
    static MolarMassProvider registeredCompounds() {
        return identity -> {
            Objects.requireNonNull(identity, "identity");
            if (identity.kind() != MaterialKind.COMPOUND) {
                return OptionalLong.empty();
            }
            return MaterialDefinitions.formulaBasisMicrograms(identity);
        };
    }

    /** Creates a provider from reviewed, explicit integer micrograms-per-mole values. */
    static MolarMassProvider explicit(Map<MaterialIdentity, Long> microgramsPerMole) {
        Objects.requireNonNull(microgramsPerMole, "microgramsPerMole");
        Map<MaterialIdentity, Long> masses = Map.copyOf(microgramsPerMole);
        masses.forEach((identity, mass) -> {
            if (identity.kind() == MaterialKind.MIXTURE || mass <= 0) {
                throw new IllegalArgumentException("An explicit molar mass needs a non-mixture identity and positive value: "
                        + identity.key() + " / " + mass);
            }
        });
        return identity -> {
            Long mass = masses.get(identity);
            return mass == null ? OptionalLong.empty() : OptionalLong.of(mass);
        };
    }
}
