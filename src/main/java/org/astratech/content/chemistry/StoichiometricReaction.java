package org.astratech.content.chemistry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToLongFunction;
import java.math.BigInteger;
import org.astratech.material.ElementParticleVector;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.ParticleCount;

/**
 * Immutable two-sided molar reaction retained for existing callers. New reactions with classified byproducts
 * should use {@code ChemicalReactionDefinition}.
 */
public record StoichiometricReaction(List<StoichiometricTerm> reactants,
                                    List<StoichiometricTerm> products) {
    public StoichiometricReaction {
        reactants = List.copyOf(reactants);
        products = List.copyOf(products);
        if (reactants.isEmpty() || products.isEmpty()) {
            throw new IllegalArgumentException("A chemical reaction needs reactants and products");
        }
        reactants.forEach(Objects::requireNonNull);
        products.forEach(Objects::requireNonNull);
    }

    /** Builds the exact reactant ledger using a micrograms-per-mole adapter. */
    public MaterialLedger reactantLedger(long reactionMoles, ToLongFunction<MaterialIdentity> molarMassMicrograms) {
        return ledger(reactants, reactionMoles, molarMassMicrograms);
    }

    public List<MaterialLedger> productLedgers(long reactionMoles,
                                               ToLongFunction<MaterialIdentity> molarMassMicrograms) {
        if (reactionMoles <= 0) {
            throw new IllegalArgumentException("A reaction batch must contain a positive whole number of moles");
        }
        return products.stream().map(term -> ledger(List.of(term), reactionMoles, molarMassMicrograms)).toList();
    }

    /** Checks exact integer atom balance once the core supplies canonical mass projections. */
    public void requireBalanced(ToLongFunction<MaterialIdentity> molarMassMicrograms) {
        ElementParticleVector inputParticles = particleVector(reactants, 1L);
        ElementParticleVector outputParticles = particleVector(products, 1L);
        if (!inputParticles.equals(outputParticles)) {
            throw new IllegalArgumentException("Unbalanced particle equation: reactants="
                    + inputParticles.atoms() + ", products=" + outputParticles.atoms());
        }
        MaterialLedger input = ledger(reactants, 1L, molarMassMicrograms);
        MaterialLedger output = ledger(products, 1L, molarMassMicrograms);
        if (!input.elementalComposition().equals(output.elementalComposition())) {
            throw new IllegalArgumentException("Unbalanced chemical equation: reactants="
                    + input.elementalComposition().elements() + ", products="
                    + output.elementalComposition().elements());
        }
    }

    private static ElementParticleVector particleVector(List<StoichiometricTerm> terms, long reactionMoles) {
        ElementParticleVector vector = ElementParticleVector.ZERO;
        for (StoichiometricTerm term : terms) {
            BigInteger countedParticles = ParticleCount.N_A
                    .multiply(BigInteger.valueOf(term.formulaUnitMoles()))
                    .multiply(BigInteger.valueOf(reactionMoles));
            vector = vector.plus(MaterialDefinitions.elementalParticleVector(
                    term.identity(), ParticleCount.ofParticles(countedParticles)));
        }
        return vector;
    }

    private static MaterialLedger ledger(List<StoichiometricTerm> terms, long reactionMoles,
                                         ToLongFunction<MaterialIdentity> molarMassMicrograms) {
        if (reactionMoles <= 0) {
            throw new IllegalArgumentException("A reaction batch must contain a positive whole number of moles");
        }
        Objects.requireNonNull(molarMassMicrograms, "molarMassMicrograms");
        Map<MaterialLot, Long> amounts = new LinkedHashMap<>();
        for (StoichiometricTerm term : terms) {
            long moles = Math.multiplyExact(term.moles(), reactionMoles);
            long molarMass = molarMassMicrograms.applyAsLong(term.identity());
            if (molarMass <= 0) {
                throw new IllegalArgumentException("Canonical molar mass must be positive: " + term.identity().key());
            }
            long amountMicrograms = Math.multiplyExact(molarMass, moles);
            MaterialLot lot = MaterialLot.fixed(term.identity());
            // Creating the ledger validates that this exact amount is representable by the canonical identity.
            MaterialLedger.of(lot, amountMicrograms);
            amounts.merge(lot, amountMicrograms, Math::addExact);
        }
        return MaterialLedger.of(amounts);
    }
}
