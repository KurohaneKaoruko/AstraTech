package org.astratech.content.waterpurification;

import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Author-calibrated game samples, restricted to the dedicated mineral spring, never vanilla water. */
public final class NaturalWaterProfiles {
    public static final ResourceLocation MINERAL_SPRING = ResourceLocation.parse("astratech:mineral_spring");
    public static final int VERSION = 1;
    public static final int RESERVE_MILLIBUCKETS = 64_000;
    public static final int TRANSFER_MILLIBUCKETS = 1_000;
    public static final long WATER_MICROGRAMS_PER_MB = 998_208L;
    public static final NaturalWaterBatch.MassVolumeMapping PRODUCT_MAPPING = mapping(998_210L);
    private static final List<MaterialLedger> SAMPLES = List.of(unit(117, 100), unit(234, 200), unit(351, 300));

    private NaturalWaterProfiles() {
    }

    public static NaturalWaterBatch.MassVolumeMapping mapping(long microgramsPerMb) {
        return new NaturalWaterBatch.MassVolumeMapping(microgramsPerMb, 293_150, 101_325);
    }

    /** One deterministic discrete draw for the entire finite reserve. The actual result is saved by the BE. */
    public static NaturalWaterBatch sample(long seed) {
        long mixed = (seed ^ (seed >>> 30)) * 0xbf58476d1ce4e5b9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
        return sampleVariant((int) Math.floorMod(mixed ^ (mixed >>> 31), 3L), RESERVE_MILLIBUCKETS);
    }

    public static NaturalWaterBatch sampleVariant(int variant, int millibuckets) {
        if (variant < 0 || variant >= SAMPLES.size() || millibuckets < 1
                || millibuckets > RESERVE_MILLIBUCKETS) {
            throw new IllegalArgumentException("Unknown spring sample or invalid volume");
        }
        MaterialLedger perMb = SAMPLES.get(variant);
        return new NaturalWaterBatch(MINERAL_SPRING, VERSION,
                MaterialLot.mixture(WaterPurificationMaterials.NATURAL_WATER, perMb.times(millibuckets)),
                millibuckets, mapping(perMb.totalMicrograms()));
    }

    /** Validates the explicit provenance AND the exact saved sample; names, water tags and density alone do not qualify. */
    public static void requireSupported(NaturalWaterBatch batch) {
        if (!batch.sourceProfile().equals(MINERAL_SPRING) || batch.sourceProfileVersion() != VERSION
                || batch.inputMillibuckets() > RESERVE_MILLIBUCKETS) {
            throw new IllegalArgumentException("Unknown water source profile/version");
        }
        MaterialLedger unit = batch.sourceLot().constituents().divideExact(batch.inputMillibuckets());
        if (!SAMPLES.contains(unit) || !batch.inputMapping().equals(mapping(unit.totalMicrograms()))) {
            throw new IllegalArgumentException("Water payload is outside its saved discrete source profile");
        }
    }

    /** Takes only exactly representable whole mB. Constituent lots, including their element remainders, are reused. */
    public static Split split(NaturalWaterBatch batch, int millibuckets) {
        requireSupported(batch);
        if (millibuckets < 1 || millibuckets > batch.inputMillibuckets()) {
            throw new IllegalArgumentException("Water split exceeds the stored batch");
        }
        MaterialLedger unit = batch.sourceLot().constituents().divideExact(batch.inputMillibuckets());
        NaturalWaterBatch portion = withContents(batch, unit.times(millibuckets), millibuckets);
        int remaining = batch.inputMillibuckets() - millibuckets;
        return new Split(portion, remaining == 0 ? null : withContents(batch, unit.times(remaining), remaining));
    }

    public static NaturalWaterBatch merge(NaturalWaterBatch first, NaturalWaterBatch second) {
        requireSupported(first);
        requireSupported(second);
        if (!first.inputMapping().equals(second.inputMapping())
                || !first.sourceLot().constituents().divideExact(first.inputMillibuckets()).equals(
                        second.sourceLot().constituents().divideExact(second.inputMillibuckets()))) {
            throw new IllegalArgumentException("Different spring samples must occupy separate tank batches");
        }
        int amount = Math.addExact(first.inputMillibuckets(), second.inputMillibuckets());
        NaturalWaterBatch merged = withContents(first,
                first.sourceLot().constituents().plus(second.sourceLot().constituents()), amount);
        requireSupported(merged);
        return merged;
    }

    private static NaturalWaterBatch withContents(NaturalWaterBatch source, MaterialLedger contents, int amount) {
        return new NaturalWaterBatch(source.sourceProfile(), source.sourceProfileVersion(),
                MaterialLot.mixture(WaterPurificationMaterials.NATURAL_WATER, contents), amount, source.inputMapping());
    }

    private static MaterialLedger unit(long salt, long carbonate) {
        // Each compound quantity has an exact game-formula element vector (H2O quantum 9 µg, NaCl 117, CaCO3 25).
        return new MaterialLedger(Map.of(MaterialLot.fixed(WaterPurificationMaterials.WATER), WATER_MICROGRAMS_PER_MB,
                MaterialLot.fixed(WaterPurificationMaterials.HALITE), salt,
                MaterialLot.fixed(WaterPurificationMaterials.CALCITE), carbonate));
    }

    public record Split(NaturalWaterBatch portion, NaturalWaterBatch remainder) {
    }
}
