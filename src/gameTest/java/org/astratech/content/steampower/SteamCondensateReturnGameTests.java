package org.astratech.content.steampower;

import java.util.HashMap;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialStackData;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamCondensateReturnGameTests {
    private static final long DOSE = SteamEngineProcess.WATER_PER_CHARGE;

    private static MaterialLedger water(long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, mass), mass);
    }

    @GameTest(template = "empty")
    public static void returnSampledCondensateToEmptySlotOrOneMicrogramTail(GameTestHelper h) {
        var samples = water(3_600_001L).plus(water(3_599_999L));
        var original = SteamEngineProcess.prepare(new ItemStack(Items.CHARCOAL), ImpurityMaterials.create(samples));
        h.assertTrue(original != null && original.waterRemainder().isEmpty() && !samples.equals(water(DOSE)),
                "A complete charge can consist of two separately measured water lots");
        var condensate = SteamEngineProcess.condensate(original.internalWater());
        var before = condensate.copy();
        var emptyReturn = SteamCondensateReturn.prepare(ItemStack.EMPTY, condensate);
        h.assertTrue(emptyReturn != condensate && SteamEngineProcess.readSteamWater(emptyReturn).equals(samples),
                "An empty feed takes the complete original condensate in its own stack");
        emptyReturn.shrink(1);
        var small = SteamEngineProcess.prepare(new ItemStack(Items.CHARCOAL), ImpurityMaterials.create(water(DOSE + 1)));
        var feed = small.waterRemainder();
        var saved = feed.copy();
        var expected = SteamEngineProcess.readSteamWater(feed).plus(samples);
        var returned = SteamCondensateReturn.prepare(feed, condensate);
        var reloaded = ItemStack.of(returned.save(new CompoundTag()));
        h.assertTrue(expected.totalMicrograms() == DOSE + 1 && expected.amountsMicrograms().size() == 3
                && SteamEngineProcess.readSteamWater(reloaded).equals(expected)
                && ItemStack.matches(returned, SteamCondensateReturn.prepare(feed, condensate)),
                "Returning water keeps the microgram tail and each sampled lot through a save");
        returned.getOrCreateTag().putBoolean("edited", true);
        h.assertTrue(ItemStack.matches(saved, feed) && ItemStack.matches(before, condensate), "No stack or tag aliases in either preview");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void cycleDistilledSpringWaterWithFreshFuelAndExactExhaust(GameTestHelper h) {
        var sample = NaturalWaterProfiles.sampleVariant(1, NaturalWaterProfiles.TRANSFER_MILLIBUCKETS);
        var distillate = sample.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING).pureWater();
        var feed = ImpurityMaterials.create(distillate);
        var fuel = new ItemStack(Items.CHARCOAL);
        var source = MaterialStackPacking.readCanonicalStack(fuel).plus(distillate);
        var spent = MaterialLedger.EMPTY;
        for (int i = 1; i <= 12; i++) {
            var plan = SteamEngineProcess.prepare(fuel, feed);
            h.assertTrue(plan != null, "Recycled distillate must supply charge " + i);
            var tail = plan.waterRemainder();
            var condensate = SteamEngineProcess.condensate(plan.internalWater());
            var returned = SteamCondensateReturn.prepare(tail, condensate);
            feed = ItemStack.of(returned.save(new CompoundTag()));
            var actual = SteamEngineProcess.readSteamWater(feed);
            h.assertTrue(actual.equals(SteamEngineProcess.readSteamWater(tail).plus(plan.internalWater()))
                    && actual.elementalComposition().equals(distillate.elementalComposition()),
                    "Each cycle returns every water lot, hydrogen and oxygen microgram " + i);
            fuel = plan.fuelRemainder();
            source = source.plus(plan.importedAir());
            spent = spent.plus(ImpurityMaterials.requireContents(plan.flue())).plus(ImpurityMaterials.requireContents(plan.ash()));
            h.assertTrue(MaterialStackPacking.readCanonicalStack(fuel).plus(actual).plus(spent).elementalComposition()
                    .equals(source.elementalComposition()), "Returning water cannot refund fuel or omit flue and ash " + i);
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void rejectModifiedSteamInputsInvalidDosesAndLedgerOverflow(GameTestHelper h) {
        var condensate = SteamEngineProcess.condensate(water(DOSE));
        var feed = ImpurityMaterials.create(water(1));
        var edited = condensate.copy();
        edited.getOrCreateTag().putBoolean("edited", true);
        var nested = condensate.copy();
        nested.getTag().getList(MaterialComponents.IMPURITY_CONTENTS.name(), Tag.TAG_COMPOUND)
                .getCompound(0).putString("unrecognized", "retain");
        var conflict = condensate.copy();
        MaterialStackData.set(conflict, MaterialComponents.COMPOSITION, water(DOSE).elementalComposition());
        var elements = MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("hydrogen")), 800_000L)
                .plus(MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("oxygen")), 6_400_000L));
        var hiddenSource = MaterialLedger.of(MaterialLot.mixture(MaterialCatalog.NATURAL_WATER, water(DOSE)), DOSE);
        var disguised = ImpurityMaterials.create(MaterialLedger.of(new MaterialLot(MaterialCatalog.WATER, hiddenSource), DOSE));
        var spring = WaterBatchPackets.create(NaturalWaterProfiles.sampleVariant(0, 1_000));
        for (var invalid : List.of(new ItemStack(Items.WATER_BUCKET), condensate.copyWithCount(2), edited, nested,
                conflict, spring, disguised, ImpurityMaterials.emptyPacket(), ImpurityMaterials.create(elements))) {
            var before = invalid.copy();
            h.assertTrue(SteamCondensateReturn.prepare(invalid, condensate).isEmpty()
                    && SteamCondensateReturn.prepare(feed, invalid).isEmpty() && ItemStack.matches(invalid, before),
                    "Neither slot may silently discard additives, provenance, or unsupported stack data");
        }
        var wrongRatio = MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, 8), DOSE);
        for (var invalid : List.of(ItemStack.EMPTY, ImpurityMaterials.create(wrongRatio), ImpurityMaterials.create(water(DOSE - 1)),
                ImpurityMaterials.create(water(DOSE + 1)), ImpurityMaterials.create(water(DOSE * 2)))) {
            h.assertTrue(SteamCondensateReturn.prepare(feed, invalid).isEmpty(), "Only one whole steam charge may return");
        }
        var full = new HashMap<MaterialLot, Long>();
        for (long i = 1; i <= MaterialDefinitions.MAX_LEDGER_ENTRIES; i++) {
            full.put(MaterialDefinitions.lot(MaterialCatalog.WATER, i * 9), i * 9);
        }
        var fullFeed = ImpurityMaterials.create(MaterialLedger.of(full));
        var heavy = ImpurityMaterials.create(water(Long.MAX_VALUE));
        h.assertTrue(SteamCondensateReturn.prepare(fullFeed, condensate).isEmpty()
                && SteamCondensateReturn.prepare(heavy, condensate).isEmpty()
                && SteamCondensateReturn.prepare(condensate, condensate).isEmpty()
                && SteamCondensateReturn.prepare(null, condensate).isEmpty() && SteamCondensateReturn.prepare(feed, null).isEmpty()
                && SteamEngineProcess.readSteamWater(fullFeed).equals(MaterialLedger.of(full))
                && SteamEngineProcess.readSteamWater(heavy).totalMicrograms() == Long.MAX_VALUE
                && SteamEngineProcess.isCondensate(condensate), "Reject overflow or an aliased source without consuming either input");
        h.succeed();
    }
}
