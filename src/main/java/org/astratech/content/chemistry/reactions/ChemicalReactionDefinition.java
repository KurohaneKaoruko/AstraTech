package org.astratech.content.chemistry.reactions;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.astratech.content.chemistry.StoichiometricTerm;
import org.astratech.material.ElementParticleVector;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.ParticleCount;
import java.math.BigInteger;

/** Immutable equation with integer formula-unit mol coefficients and separately classified outputs. */
public record ChemicalReactionDefinition(List<StoichiometricTerm> reactants,
                                         List<StoichiometricTerm> products,
                                         List<StoichiometricTerm> byproducts) {
    public ChemicalReactionDefinition(List<StoichiometricTerm> reactants, List<StoichiometricTerm> products) {
        this(reactants, products, List.of());
    }

    public ChemicalReactionDefinition {
        reactants = immutableTerms(reactants, "reactants");
        products = immutableTerms(products, "products");
        byproducts = immutableTerms(byproducts, "byproducts");
        if (reactants.isEmpty() || (products.isEmpty() && byproducts.isEmpty())) {
            throw new IllegalArgumentException("A chemical reaction needs reactants and at least one output");
        }
        requireDistinctIdentities(reactants, "reactants");
        Set<MaterialIdentity> outputIdentities = new HashSet<>();
        addDistinctIdentities(products, outputIdentities, "products");
        addDistinctIdentities(byproducts, outputIdentities, "byproducts");
        requireParticleBalance(reactants, products, byproducts);
    }

    /** Builds the exact input ledger for a positive whole-number reaction extent. */
    public MaterialLedger reactantLedger(long reactionUnits, MolarMassProvider molarMasses) {
        return ledger(reactants, reactionUnits, molarMasses);
    }

    /** Builds one exact ledger for each declared product, in equation order. */
    public List<MaterialLedger> productLedgers(long reactionUnits, MolarMassProvider molarMasses) {
        return ledgers(products, reactionUnits, molarMasses);
    }

    /** Builds one exact ledger for each declared byproduct, in equation order. */
    public List<MaterialLedger> byproductLedgers(long reactionUnits, MolarMassProvider molarMasses) {
        return ledgers(byproducts, reactionUnits, molarMasses);
    }

    /** Builds and elementally audits a complete batch, retaining all product and byproduct identities. */
    public ReactionBatch batch(long reactionUnits, MolarMassProvider molarMasses) {
        return new ReactionBatch(reactionUnits,
                ledger(reactants, reactionUnits, molarMasses),
                ledgers(products, reactionUnits, molarMasses),
                ledgers(byproducts, reactionUnits, molarMasses));
    }

    /** Checks exact per-element balance in integer micrograms, including all byproducts. */
    public void requireBalanced(MolarMassProvider molarMasses) {
        batch(1L, molarMasses);
    }

    private static List<StoichiometricTerm> immutableTerms(List<StoichiometricTerm> terms, String side) {
        Objects.requireNonNull(terms, side);
        List<StoichiometricTerm> copy = List.copyOf(terms);
        copy.forEach(term -> Objects.requireNonNull(term, side + " term"));
        return copy;
    }

    private static void requireDistinctIdentities(List<StoichiometricTerm> terms, String side) {
        addDistinctIdentities(terms, new HashSet<>(), side);
    }

    private static void addDistinctIdentities(List<StoichiometricTerm> terms, Set<MaterialIdentity> identities,
                                               String side) {
        for (StoichiometricTerm term : terms) {
            if (!identities.add(term.identity())) {
                throw new IllegalArgumentException("A material identity may appear only once on a reaction side: "
                        + side + " / " + term.identity().key());
            }
        }
    }

    private static void requireParticleBalance(List<StoichiometricTerm> reactants,
                                              List<StoichiometricTerm> products,
                                              List<StoichiometricTerm> byproducts) {
        ElementParticleVector input = particleVector(reactants);
        ElementParticleVector output = particleVector(products).plus(particleVector(byproducts));
        if (!input.equals(output)) {
            throw new IllegalArgumentException("Unbalanced particle equation: reactants=" + input.atoms()
                    + ", products and byproducts=" + output.atoms());
        }
    }

    private static ElementParticleVector particleVector(List<StoichiometricTerm> terms) {
        ElementParticleVector vector = ElementParticleVector.ZERO;
        for (StoichiometricTerm term : terms) {
            BigInteger countedParticles = ParticleCount.N_A.multiply(BigInteger.valueOf(term.formulaUnitMoles()));
            vector = vector.plus(MaterialDefinitions.elementalParticleVector(
                    term.identity(), ParticleCount.ofParticles(countedParticles)));
        }
        return vector;
    }

    private static List<MaterialLedger> ledgers(List<StoichiometricTerm> terms, long reactionUnits,
                                                MolarMassProvider molarMasses) {
        requirePositiveReactionUnits(reactionUnits);
        Objects.requireNonNull(molarMasses, "molarMasses");
        List<MaterialLedger> result = new ArrayList<>(terms.size());
        for (StoichiometricTerm term : terms) {
            result.add(ledger(List.of(term), reactionUnits, molarMasses));
        }
        return List.copyOf(result);
    }

    private static MaterialLedger ledger(List<StoichiometricTerm> terms, long reactionUnits,
                                         MolarMassProvider molarMasses) {
        requirePositiveReactionUnits(reactionUnits);
        Objects.requireNonNull(molarMasses, "molarMasses");
        Map<MaterialLot, Long> amounts = new LinkedHashMap<>();
        for (StoichiometricTerm term : terms) {
            MaterialIdentity identity = term.identity();
            long molarMass = molarMasses.requireMicrogramsPerMole(identity);
            if (identity.kind() == MaterialKind.COMPOUND) {
                long formulaBasis = MaterialDefinitions.formulaBasisMicrograms(identity).orElseThrow(() ->
                        new IllegalArgumentException("No canonical formula basis for " + identity.key()));
                if (molarMass != formulaBasis) {
                    throw new IllegalArgumentException("Molar mass does not match the canonical formula basis for "
                            + identity.key() + ": " + molarMass + " != " + formulaBasis + " micrograms");
                }
            }
            long formulaUnitMoles = Math.multiplyExact(term.formulaUnitMoles(), reactionUnits);
            long amountMicrograms = Math.multiplyExact(molarMass, formulaUnitMoles);
            MaterialLot lot = MaterialLot.fixed(identity);
            // Ledger construction verifies that this exact batch is representable by its registered identity.
            MaterialLedger.of(lot, amountMicrograms);
            amounts.merge(lot, amountMicrograms, Math::addExact);
        }
        return MaterialLedger.of(amounts);
    }

    private static void requirePositiveReactionUnits(long reactionUnits) {
        if (reactionUnits <= 0) {
            throw new IllegalArgumentException("A reaction batch must contain a positive whole number of extents");
        }
    }
}
