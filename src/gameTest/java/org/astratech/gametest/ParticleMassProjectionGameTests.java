package org.astratech.gametest;

import java.math.BigInteger;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.AtomicMassBasis;
import org.astratech.material.ParticleCount;
import org.astratech.material.ParticleMassProjection;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class ParticleMassProjectionGameTests {
    private ParticleMassProjectionGameTests() {
    }

    @GameTest(template = "empty")
    public static void avogadroCountProjectsToIronAndCopperMoleBases(GameTestHelper helper) {
        ParticleCount avogadroParticles = ParticleCount.ofParticles(ParticleCount.N_A);
        long ironNanogramsPerMole = AtomicMassBasis.nanogramsPerMole("iron");
        long copperNanogramsPerMole = AtomicMassBasis.nanogramsPerMole("copper");

        helper.assertTrue(avogadroParticles.equals(ParticleCount.ONE_MOLE),
                "N_A particles must represent one mole");
        helper.assertTrue(ironNanogramsPerMole == 55_845_000_000L,
                "Iron must use its selected game nanogram-per-mole basis");
        helper.assertTrue(copperNanogramsPerMole == 64_000_000_000L,
                "Copper must use its selected game nanogram-per-mole basis");
        helper.assertTrue(ParticleMassProjection.projectNanograms(avogadroParticles,
                        ironNanogramsPerMole, 1L).equals(BigInteger.valueOf(55_845_000_000L)),
                "N_A iron particles must project to the iron mole basis");
        helper.assertTrue(ParticleMassProjection.projectNanograms(avogadroParticles,
                        copperNanogramsPerMole, 1L).equals(BigInteger.valueOf(64_000_000_000L)),
                "N_A copper particles must project to the copper mole basis");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void halfMoleProjectsToHalfTheSelectedMassBasis(GameTestHelper helper) {
        BigInteger halfAvogadro = ParticleCount.N_A.divide(BigInteger.valueOf(2));
        ParticleCount halfMole = ParticleCount.ofParticles(halfAvogadro);
        long ironNanogramsPerMole = AtomicMassBasis.nanogramsPerMole("iron");
        long copperNanogramsPerMole = AtomicMassBasis.nanogramsPerMole("copper");

        helper.assertTrue(ParticleCount.N_A.remainder(BigInteger.valueOf(2)).signum() == 0,
                "The configured Avogadro count must permit an exact half-mole particle count");
        helper.assertTrue(ParticleMassProjection.projectNanograms(halfMole,
                        ironNanogramsPerMole, 1L).equals(BigInteger.valueOf(27_922_500_000L)),
                "Half a mole of iron must project to half the iron mole basis");
        helper.assertTrue(ParticleMassProjection.projectNanograms(halfMole,
                        copperNanogramsPerMole, 1L).equals(BigInteger.valueOf(32_000_000_000L)),
                "Half a mole of copper must project to half the copper mole basis");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void projectionsAreQuantumMultiplesAndNeverUnderestimate(GameTestHelper helper) {
        long ironNanogramsPerMole = AtomicMassBasis.nanogramsPerMole("iron");
        long copperNanogramsPerMole = AtomicMassBasis.nanogramsPerMole("copper");
        ParticleCount[] counts = {
                ParticleCount.ZERO,
                ParticleCount.ONE_PARTICLE,
                ParticleCount.ofParticles(ParticleCount.N_A.divide(BigInteger.valueOf(2))),
                ParticleCount.ofParticles(ParticleCount.N_A.add(BigInteger.ONE)),
                ParticleCount.ofParticles(BigInteger.ONE.shiftLeft(256))
        };
        long[] bases = {ironNanogramsPerMole, copperNanogramsPerMole};
        long[] quanta = {1L, 7L, 1_000_000_000L};

        for (ParticleCount count : counts) {
            for (long basis : bases) {
                for (long quantum : quanta) {
                    assertProjectionInvariants(helper, count, basis, quantum);
                }
            }
        }

        BigInteger hugeProjection = ParticleMassProjection.projectNanograms(
                counts[counts.length - 1], ironNanogramsPerMole, 7L);
        helper.assertTrue(hugeProjection.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0,
                "Large particle counts must project without overflowing a machine integer");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void zeroCountAndInvalidMassBasesAreHandledExplicitly(GameTestHelper helper) {
        long ironNanogramsPerMole = AtomicMassBasis.nanogramsPerMole("iron");
        helper.assertTrue(ParticleMassProjection.projectNanograms(
                        ParticleCount.ZERO, ironNanogramsPerMole, 7L).signum() == 0,
                "Zero particles must project to zero nanograms");
        helper.assertTrue(throwsIllegalArgument(() ->
                        ParticleMassProjection.projectNanograms(ParticleCount.ZERO, 0L, 1L)),
                "A zero mole basis must be rejected even for a zero count");
        helper.assertTrue(throwsIllegalArgument(() ->
                        ParticleMassProjection.projectNanograms(ParticleCount.ZERO, ironNanogramsPerMole, 0L)),
                "A zero mass quantum must be rejected even for a zero count");
        helper.assertTrue(throwsIllegalArgument(() ->
                        ParticleMassProjection.projectNanograms(ParticleCount.ONE_PARTICLE, -1L, 1L)),
                "A negative mole basis must be rejected");
        helper.assertTrue(throwsIllegalArgument(() ->
                        ParticleMassProjection.projectNanograms(ParticleCount.ONE_PARTICLE, ironNanogramsPerMole, -1L)),
                "A negative mass quantum must be rejected");
        helper.succeed();
    }

    private static void assertProjectionInvariants(GameTestHelper helper, ParticleCount count,
                                                    long nanogramsPerMole, long quantumNanograms) {
        BigInteger projectedNanograms = ParticleMassProjection.projectNanograms(
                count, nanogramsPerMole, quantumNanograms);
        BigInteger quantum = BigInteger.valueOf(quantumNanograms);
        BigInteger exactMassNumerator = count.toBigInteger().multiply(BigInteger.valueOf(nanogramsPerMole));

        helper.assertTrue(projectedNanograms.remainder(quantum).signum() == 0,
                "Projected mass must be an integer multiple of its selected quantum");
        helper.assertTrue(projectedNanograms.multiply(ParticleCount.N_A).compareTo(exactMassNumerator) >= 0,
                "Projected mass must not be lower than the particle-count mass basis");
        helper.assertTrue(projectedNanograms.subtract(quantum).multiply(ParticleCount.N_A)
                        .compareTo(exactMassNumerator) < 0,
                "Projection must use the smallest quantum multiple that does not underestimate");
    }

    private static boolean throwsIllegalArgument(Runnable action) {
        try {
            action.run();
            return false;
        } catch (IllegalArgumentException exception) {
            return true;
        }
    }
}
