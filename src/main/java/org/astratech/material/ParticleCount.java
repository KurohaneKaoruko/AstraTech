package org.astratech.material;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Objects;

/** An exact, immutable, non-negative count of material particles. */
public final class ParticleCount implements Comparable<ParticleCount> {
    /** Exact Avogadro constant, in particles per mole. */
    public static final BigInteger N_A = new BigInteger("602214076000000000000000");

    public static final ParticleCount ZERO = new ParticleCount(BigInteger.ZERO, BigInteger.ZERO);
    public static final ParticleCount ONE_PARTICLE = new ParticleCount(BigInteger.ZERO, BigInteger.ONE);
    public static final ParticleCount ONE_MOLE = new ParticleCount(BigInteger.ONE, BigInteger.ZERO);

    private final BigInteger groups;
    private final BigInteger remainderParticles;

    /**
     * Creates a count from its canonical Avogadro groups and particle remainder.
     * The remainder must be in the range {@code [0, N_A)}.
     */
    public ParticleCount(BigInteger groups, BigInteger remainderParticles) {
        this.groups = Objects.requireNonNull(groups, "groups");
        this.remainderParticles = Objects.requireNonNull(remainderParticles, "remainderParticles");

        if (groups.signum() < 0) {
            throw new IllegalArgumentException("Avogadro groups must be non-negative");
        }
        if (remainderParticles.signum() < 0 || remainderParticles.compareTo(N_A) >= 0) {
            throw new IllegalArgumentException("Particle remainder must be in the range [0, N_A)");
        }
    }

    /** Creates the canonical grouped representation of an exact particle count. */
    public static ParticleCount ofParticles(BigInteger particles) {
        Objects.requireNonNull(particles, "particles");
        if (particles.signum() < 0) {
            throw new IllegalArgumentException("Particle count must be non-negative");
        }

        BigInteger[] groupsAndRemainder = particles.divideAndRemainder(N_A);
        if (groupsAndRemainder[0].signum() == 0 && groupsAndRemainder[1].signum() == 0) {
            return ZERO;
        }
        if (groupsAndRemainder[0].equals(BigInteger.ONE)
                && groupsAndRemainder[1].signum() == 0) {
            return ONE_MOLE;
        }
        if (groupsAndRemainder[0].signum() == 0
                && groupsAndRemainder[1].equals(BigInteger.ONE)) {
            return ONE_PARTICLE;
        }
        return new ParticleCount(groupsAndRemainder[0], groupsAndRemainder[1]);
    }

    /**
     * Imports the canonical signed two's-complement big-endian encoding used by
     * {@link BigInteger#toByteArray()}. Negative values and non-canonical encodings are rejected.
     */
    public static ParticleCount fromCanonicalBytes(byte[] encoded) {
        Objects.requireNonNull(encoded, "encoded");
        if (encoded.length == 0) {
            throw new IllegalArgumentException("Particle count encoding must not be empty");
        }

        byte[] copy = encoded.clone();
        BigInteger particles = new BigInteger(copy);
        if (particles.signum() < 0) {
            throw new IllegalArgumentException("Particle count encoding must be non-negative");
        }
        if (!Arrays.equals(copy, particles.toByteArray())) {
            throw new IllegalArgumentException("Particle count encoding is not canonical");
        }
        return ofParticles(particles);
    }

    /** Returns the number of complete Avogadro groups. */
    public BigInteger groups() {
        return groups;
    }

    /** Returns the exact particle remainder, strictly less than {@link #N_A}. */
    public BigInteger remainderParticles() {
        return remainderParticles;
    }

    /** Returns the exact, ungrouped particle count. */
    public BigInteger toBigInteger() {
        return groups.multiply(N_A).add(remainderParticles);
    }

    /** Exports this count using the canonical {@link BigInteger#toByteArray()} representation. */
    public byte[] toCanonicalBytes() {
        return toBigInteger().toByteArray();
    }

    /** Adds another exact particle count. */
    public ParticleCount plus(ParticleCount other) {
        Objects.requireNonNull(other, "other");

        BigInteger remainderSum = remainderParticles.add(other.remainderParticles);
        BigInteger groupSum = groups.add(other.groups);
        if (remainderSum.compareTo(N_A) >= 0) {
            remainderSum = remainderSum.subtract(N_A);
            groupSum = groupSum.add(BigInteger.ONE);
        }
        return new ParticleCount(groupSum, remainderSum);
    }

    /** Subtracts another count, failing if the result would be negative. */
    public ParticleCount minus(ParticleCount other) {
        Objects.requireNonNull(other, "other");
        if (compareTo(other) < 0) {
            throw new ArithmeticException("Particle count underflow");
        }

        BigInteger groupDifference = groups.subtract(other.groups);
        BigInteger remainderDifference = remainderParticles.subtract(other.remainderParticles);
        if (remainderDifference.signum() < 0) {
            groupDifference = groupDifference.subtract(BigInteger.ONE);
            remainderDifference = remainderDifference.add(N_A);
        }
        return new ParticleCount(groupDifference, remainderDifference);
    }

    /** Multiplies this count by an exact, non-negative integer coefficient. */
    public ParticleCount times(BigInteger coefficient) {
        Objects.requireNonNull(coefficient, "coefficient");
        if (coefficient.signum() < 0) {
            throw new IllegalArgumentException("Particle count coefficient must be non-negative");
        }
        if (coefficient.signum() == 0 || isZero()) {
            return ZERO;
        }

        BigInteger[] carryAndRemainder = remainderParticles.multiply(coefficient).divideAndRemainder(N_A);
        BigInteger productGroups = groups.multiply(coefficient).add(carryAndRemainder[0]);
        return new ParticleCount(productGroups, carryAndRemainder[1]);
    }

    /** Multiplies this count by a non-negative {@code long} coefficient. */
    public ParticleCount times(long coefficient) {
        return times(BigInteger.valueOf(coefficient));
    }

    /** Returns whether this count is zero. */
    public boolean isZero() {
        return groups.signum() == 0 && remainderParticles.signum() == 0;
    }

    @Override
    public int compareTo(ParticleCount other) {
        Objects.requireNonNull(other, "other");
        int groupComparison = groups.compareTo(other.groups);
        return groupComparison != 0 ? groupComparison : remainderParticles.compareTo(other.remainderParticles);
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (!(object instanceof ParticleCount other)) {
            return false;
        }
        return groups.equals(other.groups) && remainderParticles.equals(other.remainderParticles);
    }

    @Override
    public int hashCode() {
        return 31 * groups.hashCode() + remainderParticles.hashCode();
    }

    @Override
    public String toString() {
        return "ParticleCount[groups=" + groups + ", remainderParticles=" + remainderParticles + "]";
    }
}
