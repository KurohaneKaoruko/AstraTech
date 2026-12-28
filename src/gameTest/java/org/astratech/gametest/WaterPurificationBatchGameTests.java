package org.astratech.gametest;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.WaterPurificationMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WaterPurificationBatchGameTests {
    private static final int INPUT_MILLIBUCKETS = 18;
    private static final long H2O_MASS_MICROGRAMS = 18_000_000L;
    private static final long INPUT_MICROGRAMS_PER_MILLIBUCKET = 1_000_000L;
    private static final long PRODUCT_MICROGRAMS_PER_MILLIBUCKET = 999_999L;

    private WaterPurificationBatchGameTests() {
    }

    @GameTest(template = "empty")
    public static void directBatchCodecAndDistillationContracts(GameTestHelper helper) {
        NaturalWaterBatch batch = validBatch();
        NaturalWaterBatch.MassVolumeMapping productMapping = new NaturalWaterBatch.MassVolumeMapping(
                PRODUCT_MICROGRAMS_PER_MILLIBUCKET, 298_150, 101_325);

        var mappingEncoded = NaturalWaterBatch.MassVolumeMapping.CODEC
                .encodeStart(JsonOps.INSTANCE, batch.inputMapping()).result().orElseThrow();
        helper.assertTrue(NaturalWaterBatch.MassVolumeMapping.CODEC.parse(JsonOps.INSTANCE, mappingEncoded)
                        .result().orElseThrow().equals(batch.inputMapping()),
                "Mass-volume mapping Codec round-trip must preserve integer mass and reference conditions");

        var batchEncoded = NaturalWaterBatch.CODEC.encodeStart(JsonOps.INSTANCE, batch).result().orElseThrow();
        helper.assertTrue(NaturalWaterBatch.CODEC.parse(JsonOps.INSTANCE, batchEncoded).result().orElseThrow().equals(batch),
                "Natural-water batch Codec round-trip must preserve the sampled lot and mapping");

        NaturalWaterBatch.DistillationPlan plan = batch.planDistillation(productMapping);
        var planEncoded = NaturalWaterBatch.DistillationPlan.CODEC.encodeStart(JsonOps.INSTANCE, plan).result().orElseThrow();
        helper.assertTrue(NaturalWaterBatch.DistillationPlan.CODEC.parse(JsonOps.INSTANCE, planEncoded)
                        .result().orElseThrow().equals(plan),
                "Distillation plan Codec round-trip must preserve both ledgers and product volume");

        JsonObject invalidMapping = mappingEncoded.getAsJsonObject().deepCopy();
        invalidMapping.addProperty("micrograms_per_millibucket", 0L);
        helper.assertTrue(NaturalWaterBatch.MassVolumeMapping.CODEC.parse(JsonOps.INSTANCE, invalidMapping)
                        .error().isPresent(),
                "Mass-volume Codec must reject a nonpositive integer mass mapping");

        JsonObject invalidBatch = batchEncoded.getAsJsonObject().deepCopy();
        invalidBatch.addProperty("input_millibuckets", INPUT_MILLIBUCKETS - 1);
        helper.assertTrue(NaturalWaterBatch.CODEC.parse(JsonOps.INSTANCE, invalidBatch).error().isPresent(),
                "Natural-water batch Codec must reject a lot whose mass no longer matches its mB mapping");

        helper.assertTrue(batch.inputMapping().massForMillibuckets(INPUT_MILLIBUCKETS) == H2O_MASS_MICROGRAMS
                        && batch.inputMapping().wholeMillibucketsForMass(H2O_MASS_MICROGRAMS) == INPUT_MILLIBUCKETS
                        && batch.inputMapping().remainderMicrograms(H2O_MASS_MICROGRAMS) == 0,
                "The input mapping must use exact integer micrograms-per-mB arithmetic");
        helper.assertTrue(plan.productMillibuckets() == INPUT_MILLIBUCKETS
                        && productMapping.massForMillibuckets(plan.productMillibuckets())
                                == H2O_MASS_MICROGRAMS - INPUT_MILLIBUCKETS
                        && plan.residual().totalMicrograms() == INPUT_MILLIBUCKETS
                        && plan.residual().totalMicrograms() < PRODUCT_MICROGRAMS_PER_MILLIBUCKET,
                "A sub-1mB water remainder must stay in the residual ledger");
        helper.assertTrue(plan.residual().amountsMicrograms().keySet().stream()
                        .allMatch(lot -> lot.identity().equals(WaterPurificationMaterials.WATER)),
                "The sub-1mB remainder must remain explicitly identified as H2O");
        helper.assertTrue(batch.inputLedger().elementalComposition().equals(
                        plan.pureWater().plus(plan.residual()).elementalComposition()),
                "Distillation pure water plus residual must conserve every H2O element");
        helper.assertTrue(plan.pureWater().amountsMicrograms().keySet().stream()
                        .allMatch(lot -> lot.identity().equals(WaterPurificationMaterials.WATER)),
                "The recovered product ledger must retain the explicit H2O identity");
        helper.succeed();
    }

    private static NaturalWaterBatch validBatch() {
        // The reviewed H2O formula is registered in MaterialDefinitions; this is an actual fixed H2O lot,
        // not a profile factory or a random source sample.
        MaterialLot h2oLot = MaterialDefinitions.lot(WaterPurificationMaterials.WATER, H2O_MASS_MICROGRAMS);
        MaterialLedger constituents = MaterialLedger.of(h2oLot, H2O_MASS_MICROGRAMS);
        MaterialLot naturalWaterLot = MaterialLot.mixture(WaterPurificationMaterials.NATURAL_WATER, constituents);
        NaturalWaterBatch.MassVolumeMapping inputMapping = new NaturalWaterBatch.MassVolumeMapping(
                INPUT_MICROGRAMS_PER_MILLIBUCKET, 298_150, 101_325);
        return new NaturalWaterBatch(ResourceLocation.fromNamespaceAndPath("astratech", "test_profile"), 1,
                naturalWaterLot, INPUT_MILLIBUCKETS, inputMapping);
    }
}
