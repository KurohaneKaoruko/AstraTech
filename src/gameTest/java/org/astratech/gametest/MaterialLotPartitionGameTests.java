package org.astratech.gametest;

import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MaterialLotPartitionGameTests {
    private MaterialLotPartitionGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void binaryAndTernaryCompoundsRetainBothFormulaBoundsAcrossRepeatedSplits(GameTestHelper helper) {
        for (MaterialIdentity identity : List.of(MaterialCatalog.WATER, MaterialCatalog.SILICON_DIOXIDE,
                MaterialCatalog.CALCIUM_CARBONATE, MaterialCatalog.ALUMINIUM_OXIDE)) {
            for (long mass = 2; mass <= 48; mass++) {
                MaterialLedger source = MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
                for (long take = 1; take < mass; take++) assertSplit(helper, source, take);
                MaterialLedger remaining = source;
                MaterialLedger collected = MaterialLedger.EMPTY;
                while (remaining.totalMicrograms() > 1) {
                    var split = remaining.partition(1);
                    collected = collected.plus(split.portion());
                    remaining = split.remainder();
                    helper.assertTrue(collected.elementalComposition().plus(remaining.elementalComposition())
                                    .equals(source.elementalComposition()),
                            "Repeated single-microgram removal must conserve the original " + identity.key());
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void actualRoundedVectorsAndLongMassesAreNeverReplacedByDefaultLots(GameTestHelper helper) {
        MaterialLedger silica = MaterialLedger.of(new MaterialLot(MaterialCatalog.SILICON_DIOXIDE,
                MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("silicon")), 74_666L)
                        .plus(MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("oxygen")), 85_334L))),
                160_000L);
        for (long take : List.of(1L, 15L, 80_000L, 159_999L)) assertSplit(helper, silica, take);
        for (MaterialIdentity identity : List.of(MaterialCatalog.WATER, MaterialCatalog.SILICON_DIOXIDE,
                MaterialCatalog.CALCIUM_CARBONATE)) {
            long formula = MaterialDefinitions.formulaBasisMicrograms(identity).orElseThrow();
            for (long mass : List.of(formula, formula + 1, Long.MAX_VALUE)) {
                MaterialLedger source = MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
                for (long take : List.of(1L, mass / 2, mass - 1)) assertSplit(helper, source, take);
            }
        }
        boolean rejected = false;
        try {
            new MaterialLot(MaterialCatalog.SILICON_DIOXIDE,
                    MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("silicon")), 74_668L)
                            .plus(MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("oxygen")), 85_332L)));
        } catch (IllegalArgumentException exception) {
            rejected = true;
        }
        helper.assertTrue(rejected, "Partition support must retain strict rejection of non-formula source lots");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void hydratedCompoundAndMixturePartitionsKeepTheirActualNestedLots(GameTestHelper helper) {
        MaterialLedger sulfate = MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.CALCIUM_SULFATE,
                136_000_000L), 136_000_000L);
        MaterialLedger water = MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, 36_000_000L), 36_000_000L);
        MaterialLot hydrated = new MaterialLot(MaterialCatalog.GYPSUM, sulfate.plus(water));
        MaterialLedger source = MaterialLedger.of(hydrated, 172_000_000L);
        var split = source.partition(86_000_000L);
        helper.assertTrue(split.portion().elementalComposition().plus(split.remainder().elementalComposition())
                        .equals(source.elementalComposition()), "Nested hydration constituents retain exact element totals");
        for (MaterialLedger side : List.of(split.portion(), split.remainder())) {
            MaterialLot lot = side.amountsMicrograms().keySet().iterator().next();
            helper.assertTrue(lot.identity().equals(MaterialCatalog.GYPSUM)
                            && lot.constituents().amountsMicrograms().size() == 2
                            && lot.constituents().amountsMicrograms().entrySet().stream().allMatch(entry ->
                                    entry.getKey().identity().equals(MaterialCatalog.CALCIUM_SULFATE)
                                            && entry.getValue() == 68_000_000L
                                    || entry.getKey().identity().equals(MaterialCatalog.WATER)
                                            && entry.getValue() == 18_000_000L),
                    "Hydrated compounds must preserve both actual child compound identities");
        }
        MaterialLedger charcoal = MaterialLedger.of(MaterialDefinitions.defaultLot(MaterialCatalog.CHARCOAL_MIX)
                .orElseThrow(), 408_000_000_000L);
        MaterialLedger.Partition fuel = charcoal.partition(2_176_000L);
        for (MaterialLedger side : List.of(fuel.portion(), fuel.remainder())) {
            MaterialLot lot = side.amountsMicrograms().keySet().iterator().next();
            helper.assertTrue(lot.identity().equals(MaterialCatalog.CHARCOAL_MIX)
                            && lot.constituents().amountsMicrograms().keySet().stream()
                                    .anyMatch(child -> child.identity().equals(MaterialCatalog.SILICON_DIOXIDE)),
                    "Mixture partitions retain their silica child rather than flattening it into elements");
        }
        helper.succeed();
    }

    private static void assertSplit(GameTestHelper helper, MaterialLedger source, long take) {
        var split = source.partition(take);
        helper.assertTrue(split.portion().totalMicrograms() == take
                        && split.remainder().totalMicrograms() == source.totalMicrograms() - take
                        && split.portion().elementalComposition().plus(split.remainder().elementalComposition())
                                .equals(source.elementalComposition()),
                "Both complementary formula-valid lots must retain every original elemental microgram");
        MaterialIdentity identity = source.amountsMicrograms().keySet().iterator().next().identity();
        for (MaterialLedger side : List.of(split.portion(), split.remainder())) {
            helper.assertTrue(side.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity)),
                    "Partition must preserve the compound identity on both sides");
            for (MaterialLot lot : side.amountsMicrograms().keySet()) new MaterialLot(identity, lot.constituents());
        }
    }
}
