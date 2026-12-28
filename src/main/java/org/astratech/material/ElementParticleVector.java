package org.astratech.material;

import java.math.BigInteger;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;

/** Exact per-element atom counts used to compile and audit fixed chemical formulae. */
public record ElementParticleVector(Map<String, BigInteger> atoms) {
    private static final java.util.Set<String> ELEMENT_IDS = ElementCatalog.all().stream()
            .map(Element::materialId).collect(Collectors.toUnmodifiableSet());

    public static final ElementParticleVector ZERO = new ElementParticleVector(Map.of());

    public ElementParticleVector {
        if (atoms == null || atoms.size() > ElementCatalog.ELEMENT_COUNT) {
            throw new IllegalArgumentException("An atom vector must contain at most 118 elements");
        }
        TreeMap<String, BigInteger> sorted = new TreeMap<>();
        for (Map.Entry<String, BigInteger> entry : atoms.entrySet()) {
            String elementId = entry.getKey();
            BigInteger count = entry.getValue();
            if (elementId == null || !ELEMENT_IDS.contains(elementId)) {
                throw new IllegalArgumentException("Unknown elemental material ID: " + elementId);
            }
            if (count == null || count.signum() <= 0) {
                throw new IllegalArgumentException("Atom count must be positive: " + elementId + "=" + count);
            }
            sorted.put(elementId, count);
        }
        atoms = Collections.unmodifiableMap(sorted);
    }

    /** Creates a fixed formula's atom coefficients without a runtime formula parser. */
    public static ElementParticleVector stoichiometry(Map<String, Long> atomsPerCountingUnit) {
        if (atomsPerCountingUnit == null || atomsPerCountingUnit.isEmpty()) {
            throw new IllegalArgumentException("A fixed formula needs at least one elemental atom");
        }
        TreeMap<String, BigInteger> atoms = new TreeMap<>();
        atomsPerCountingUnit.forEach((elementId, count) -> {
            if (count == null || count <= 0) {
                throw new IllegalArgumentException("Formula atom coefficients must be positive: " + elementId);
            }
            atoms.put(elementId, BigInteger.valueOf(count));
        });
        return new ElementParticleVector(atoms);
    }

    public ElementParticleVector plus(ElementParticleVector other) {
        TreeMap<String, BigInteger> sum = new TreeMap<>(atoms);
        other.atoms.forEach((elementId, count) -> sum.merge(elementId, count, BigInteger::add));
        return new ElementParticleVector(sum);
    }

    public ElementParticleVector times(BigInteger multiplier) {
        if (multiplier == null || multiplier.signum() < 0) {
            throw new IllegalArgumentException("An atom-vector multiplier must be non-negative");
        }
        if (multiplier.signum() == 0 || atoms.isEmpty()) {
            return ZERO;
        }
        TreeMap<String, BigInteger> product = new TreeMap<>();
        atoms.forEach((elementId, count) -> product.put(elementId, count.multiply(multiplier)));
        return new ElementParticleVector(product);
    }
}
