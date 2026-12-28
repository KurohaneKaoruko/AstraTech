package org.astratech.content.waterpurification;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/**
 * Immutable, persisted evidence for one already-sampled natural-water batch.
 * This contract validates a sample; it does not create a source profile or sample one.
 */
public record NaturalWaterBatch(ResourceLocation sourceProfile, int sourceProfileVersion,
                                MaterialLot sourceLot, int inputMillibuckets,
                                MassVolumeMapping inputMapping) {
    private static final Codec<SerializedBatch> SERIALIZED_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("source_profile").forGetter(SerializedBatch::sourceProfile),
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("source_profile_version")
                    .forGetter(SerializedBatch::sourceProfileVersion),
            MaterialLot.CODEC.fieldOf("source_lot").forGetter(SerializedBatch::sourceLot),
            Codec.intRange(1, Integer.MAX_VALUE).fieldOf("input_millibuckets")
                    .forGetter(SerializedBatch::inputMillibuckets),
            MassVolumeMapping.CODEC.fieldOf("input_mapping").forGetter(SerializedBatch::inputMapping)
    ).apply(instance, SerializedBatch::new));

    /** Codec validation is identical to runtime construction, so invalid persisted batches are rejected. */
    public static final Codec<NaturalWaterBatch> CODEC = org.astratech.platform.forge.codec.Codecs.lazy(() -> SERIALIZED_CODEC.flatXmap(
            NaturalWaterBatch::decode, batch -> DataResult.success(new SerializedBatch(batch.sourceProfile,
                    batch.sourceProfileVersion, batch.sourceLot, batch.inputMillibuckets, batch.inputMapping))));

    public NaturalWaterBatch {
        Objects.requireNonNull(sourceProfile, "sourceProfile");
        Objects.requireNonNull(sourceLot, "sourceLot");
        Objects.requireNonNull(inputMapping, "inputMapping");
        if (sourceProfileVersion <= 0 || inputMillibuckets <= 0) {
            throw new IllegalArgumentException("A sampled water batch needs a positive profile version and volume");
        }
        if (!sourceLot.identity().equals(WaterPurificationMaterials.NATURAL_WATER)) {
            throw new IllegalArgumentException("A water batch must use the dedicated natural-water material identity");
        }
        MaterialLedger constituents = sourceLot.constituents();
        if (constituents.amountsMicrograms().isEmpty()
                || constituents.totalMicrograms() != inputMapping.massForMillibuckets(inputMillibuckets)) {
            throw new IllegalArgumentException("The sampled lot mass does not match its persisted mB mapping");
        }
        if (constituents.amountsMicrograms().keySet().stream()
                .noneMatch(lot -> lot.identity().equals(WaterPurificationMaterials.WATER))) {
            throw new IllegalArgumentException("A natural-water batch must contain an explicit water constituent");
        }
    }

    /** Exact top-level material ledger for this one batch; constituents remain those stored on sourceLot. */
    public MaterialLedger inputLedger() {
        return MaterialLedger.of(sourceLot, sourceLot.constituents().totalMicrograms());
    }

    /**
     * Plans water recovery without resampling or rounding mass. Only whole product mB are released;
     * sub-mB water remains in the residual ledger for a later transaction.
     */
    public DistillationPlan planDistillation(MassVolumeMapping productMapping) {
        Objects.requireNonNull(productMapping, "productMapping");
        MaterialLedger water = MaterialLedger.EMPTY;
        MaterialLedger nonWater = MaterialLedger.EMPTY;
        for (Map.Entry<MaterialLot, Long> entry : sourceLot.constituents().amountsMicrograms().entrySet()) {
            MaterialLedger portion = MaterialLedger.of(entry.getKey(), entry.getValue());
            if (entry.getKey().identity().equals(WaterPurificationMaterials.WATER)) {
                water = water.plus(portion);
            } else {
                nonWater = nonWater.plus(portion);
            }
        }

        long wholeProductMillibuckets = productMapping.wholeMillibucketsForMass(water.totalMicrograms());
        int productMillibuckets = Math.toIntExact(wholeProductMillibuckets);
        long productMassMicrograms = productMapping.massForMillibuckets(productMillibuckets);
        MaterialLedger.Partition recovered = water.partition(productMassMicrograms);
        return new DistillationPlan(this, productMapping, productMillibuckets, recovered.portion(),
                recovered.remainder().plus(nonWater));
    }

    private static DataResult<NaturalWaterBatch> decode(SerializedBatch data) {
        try {
            return DataResult.success(new NaturalWaterBatch(data.sourceProfile(), data.sourceProfileVersion(),
                    data.sourceLot(), data.inputMillibuckets(), data.inputMapping()));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return DataResult.error(() -> "Invalid natural-water batch: " + invalid.getMessage());
        }
    }

    /** Immutable, exact mapping at one declared reference state; no density is inferred from a fluid ID. */
    public record MassVolumeMapping(long microgramsPerMillibucket, int referenceTemperatureMilliKelvin,
                                    long referencePressurePascals) {
        private static final Codec<SerializedMapping> SERIALIZED_CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.LONG.fieldOf("micrograms_per_millibucket").forGetter(SerializedMapping::microgramsPerMillibucket),
                Codec.INT.fieldOf("reference_temperature_millikelvin")
                        .forGetter(SerializedMapping::referenceTemperatureMilliKelvin),
                Codec.LONG.fieldOf("reference_pressure_pascals").forGetter(SerializedMapping::referencePressurePascals)
        ).apply(instance, SerializedMapping::new));

        public static final Codec<MassVolumeMapping> CODEC = org.astratech.platform.forge.codec.Codecs.lazy(() -> SERIALIZED_CODEC.flatXmap(
                MassVolumeMapping::decode, mapping -> DataResult.success(new SerializedMapping(
                        mapping.microgramsPerMillibucket, mapping.referenceTemperatureMilliKelvin,
                        mapping.referencePressurePascals))));

        public MassVolumeMapping {
            if (microgramsPerMillibucket <= 0 || referenceTemperatureMilliKelvin <= 0
                    || referencePressurePascals <= 0) {
                throw new IllegalArgumentException("A mass-volume mapping needs positive mass and reference conditions");
            }
        }

        /** Exact derived density; the persisted integer µg/mB remains the sole mass authority. */
        public BigDecimal densityKilogramsPerCubicMeter() {
            return BigDecimal.valueOf(microgramsPerMillibucket, 3);
        }

        public long massForMillibuckets(long millibuckets) {
            if (millibuckets < 0) {
                throw new IllegalArgumentException("Millibucket quantity cannot be negative");
            }
            return Math.multiplyExact(microgramsPerMillibucket, millibuckets);
        }

        public long wholeMillibucketsForMass(long massMicrograms) {
            if (massMicrograms < 0) {
                throw new IllegalArgumentException("Microgram quantity cannot be negative");
            }
            return massMicrograms / microgramsPerMillibucket;
        }

        public long remainderMicrograms(long massMicrograms) {
            if (massMicrograms < 0) {
                throw new IllegalArgumentException("Microgram quantity cannot be negative");
            }
            return massMicrograms % microgramsPerMillibucket;
        }

        private static DataResult<MassVolumeMapping> decode(SerializedMapping data) {
            try {
                return DataResult.success(new MassVolumeMapping(data.microgramsPerMillibucket(),
                        data.referenceTemperatureMilliKelvin(), data.referencePressurePascals()));
            } catch (IllegalArgumentException invalid) {
                return DataResult.error(() -> "Invalid mass-volume mapping: " + invalid.getMessage());
            }
        }
    }

    /** A complete, immutable split result suitable for saving as pending machine transaction state. */
    public record DistillationPlan(NaturalWaterBatch sourceBatch, MassVolumeMapping productMapping,
                                   int productMillibuckets, MaterialLedger pureWater,
                                   MaterialLedger residual) {
        private static final Codec<SerializedPlan> SERIALIZED_CODEC = RecordCodecBuilder.create(instance -> instance.group(
                NaturalWaterBatch.CODEC.fieldOf("source_batch").forGetter(SerializedPlan::sourceBatch),
                MassVolumeMapping.CODEC.fieldOf("product_mapping").forGetter(SerializedPlan::productMapping),
                Codec.intRange(0, Integer.MAX_VALUE).fieldOf("product_millibuckets")
                        .forGetter(SerializedPlan::productMillibuckets),
                MaterialLedger.CODEC.fieldOf("pure_water").forGetter(SerializedPlan::pureWater),
                MaterialLedger.CODEC.fieldOf("residual").forGetter(SerializedPlan::residual)
        ).apply(instance, SerializedPlan::new));

        public static final Codec<DistillationPlan> CODEC = org.astratech.platform.forge.codec.Codecs.lazy(() -> SERIALIZED_CODEC.flatXmap(
                DistillationPlan::decode, plan -> DataResult.success(new SerializedPlan(plan.sourceBatch,
                        plan.productMapping, plan.productMillibuckets, plan.pureWater, plan.residual))));

        public DistillationPlan {
            Objects.requireNonNull(sourceBatch, "sourceBatch");
            Objects.requireNonNull(productMapping, "productMapping");
            Objects.requireNonNull(pureWater, "pureWater");
            Objects.requireNonNull(residual, "residual");
            if (productMillibuckets < 0
                    || pureWater.totalMicrograms() != productMapping.massForMillibuckets(productMillibuckets)
                    || pureWater.amountsMicrograms().keySet().stream()
                            .anyMatch(lot -> !lot.identity().equals(WaterPurificationMaterials.WATER))) {
                throw new IllegalArgumentException("Distillate ledger does not match its exact product volume and identity");
            }
            MaterialProcessAudit.requireConserved(sourceBatch.inputLedger(), List.of(pureWater, residual),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        }

        private static DataResult<DistillationPlan> decode(SerializedPlan data) {
            try {
                return DataResult.success(new DistillationPlan(data.sourceBatch(), data.productMapping(),
                        data.productMillibuckets(), data.pureWater(), data.residual()));
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                return DataResult.error(() -> "Invalid water distillation plan: " + invalid.getMessage());
            }
        }
    }

    private record SerializedBatch(ResourceLocation sourceProfile, int sourceProfileVersion,
                                   MaterialLot sourceLot, int inputMillibuckets, MassVolumeMapping inputMapping) {
    }

    private record SerializedMapping(long microgramsPerMillibucket, int referenceTemperatureMilliKelvin,
                                     long referencePressurePascals) {
    }

    private record SerializedPlan(NaturalWaterBatch sourceBatch, MassVolumeMapping productMapping,
                                  int productMillibuckets, MaterialLedger pureWater, MaterialLedger residual) {
    }
}
