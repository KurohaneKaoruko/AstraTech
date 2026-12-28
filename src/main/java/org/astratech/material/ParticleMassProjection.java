package org.astratech.material;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Projects an exact particle count onto a game-selected integer nanogram mass quantum.
 *
 * <p>The mole basis and mass quantum are model inputs. The resulting mass is rounded upward
 * according to those inputs and does not claim unlimited physical precision.</p>
 */
public final class ParticleMassProjection {
    private ParticleMassProjection() {
    }

    /**
     * Returns the smallest multiple of {@code massQuantumNanograms} that is at least the
     * approximate mass represented by {@code particleCount} at the supplied mole basis.
     *
     * @param particleCount exact, non-negative particle count
     * @param nanogramsPerMole positive game mass basis in nanograms per mole
     * @param massQuantumNanograms positive integer mass quantum in nanograms
     * @return projected mass in nanograms, always an integer multiple of the mass quantum
     * @throws IllegalArgumentException if either numeric basis is not positive
     * @throws NullPointerException if {@code particleCount} is null
     */
    public static BigInteger projectNanograms(ParticleCount particleCount, long nanogramsPerMole,
                                               long massQuantumNanograms) {
        Objects.requireNonNull(particleCount, "particleCount");
        if (nanogramsPerMole <= 0) {
            throw new IllegalArgumentException("Nanograms per mole must be positive");
        }
        if (massQuantumNanograms <= 0) {
            throw new IllegalArgumentException("Mass quantum must be positive");
        }
        if (particleCount.isZero()) {
            return BigInteger.ZERO;
        }

        BigInteger quantum = BigInteger.valueOf(massQuantumNanograms);
        BigInteger numerator = particleCount.toBigInteger().multiply(BigInteger.valueOf(nanogramsPerMole));
        BigInteger denominator = ParticleCount.N_A.multiply(quantum);
        BigInteger[] unitsAndRemainder = numerator.divideAndRemainder(denominator);
        BigInteger quantumUnits = unitsAndRemainder[0];
        if (unitsAndRemainder[1].signum() != 0) {
            quantumUnits = quantumUnits.add(BigInteger.ONE);
        }
        return quantumUnits.multiply(quantum);
    }
}
