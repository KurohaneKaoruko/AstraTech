package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.*;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.material.*;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MaterialFormsGameTests {
    private MaterialFormsGameTests() { }

    @GameTest(template = "empty")
    public static void distinctPhysicalItemsAndActualLots(GameTestHelper h) {
        var seen = new HashSet<Item>();
        for (var element : ElementCatalog.all()) {
            var id = MaterialDefinitions.pureElement(element.materialId());
            var shell = org.astratech.registry.MaterialItems.MATERIAL_CANISTER.toStack();
            var fill = MaterialCanisterItem.prepareFill(shell, StandardMaterials.kilogram(id));
            h.assertTrue(fill.isPresent() == (element.phase() == org.astratech.content.element.ElementPhase.SOLID),
                    "Solid storage must use the reviewed bulk phase of " + id);
            fill.ifPresent(exchange -> h.assertTrue(MaterialCanisterItem.contents(exchange.canister()).orElseThrow()
                    .equals(MaterialLedger.of(MaterialLot.fixed(id), 1_000_000_000L)) && exchange.material().isEmpty(), "Packing altered the solid lot"));
            for (var stack : List.of(StandardMaterials.gram(id), StandardMaterials.kilogram(id),
                    ImpurityMaterials.create(MaterialLedger.of(MaterialLot.fixed(id), 123)))) {
                h.assertTrue(seen.add(stack.getItem()) && !stack.is(ModContent.IMPURITY.get()), "Shared registry identity " + id);
                var restored = TestStackData.load(TestStackData.save(stack));
                h.assertTrue(ItemStack.matches(stack, restored) && MaterialStackPacking.readCanonicalStack(restored)
                        .amountsMicrograms().keySet().iterator().next().identity().equals(id), "Lost actual lot " + id);
            }
        }
        var iron = StandardMaterials.gram(MaterialDefinitions.pureElement("iron"));
        var copper = StandardMaterials.gram(MaterialDefinitions.pureElement("copper"));
        var forged = TestStackData.transmuteCopy(iron, copper.getItem());
        h.assertTrue(StandardMaterials.lot(forged).isEmpty() && MaterialProfiles.find(forged).isEmpty()
                && MaterialProfiles.refiningLedger(forged).isEmpty(), "A copper icon cannot carry iron");
        var old = TestStackData.transmuteCopy(iron, ModContent.MATERIAL_GRAM.get(), 13);
        h.assertTrue(ItemStack.matches(MaterialForms.rehouse(old), iron.copyWithCount(13)) && old.getCount() == 13,
                "Rehousing must retain exact unit counts and components");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void sealedVesselsRejectMismatchesAndLostSidecars(GameTestHelper h) {
        var examples = MaterialDisplay.processExamples();
        var ids = new HashSet<Item>();
        for (var stack : examples) {
            var old = TestStackData.transmuteCopy(stack, ModContent.IMPURITY.get());
            h.assertTrue(ids.add(stack.getItem()) && ItemStack.matches(MaterialForms.rehouse(old), stack),
                    "Process example must round-trip through the prior registry ID " + stack);
        }
        var spring = examples.get(0);
        var water = examples.get(1);
        var half = examples.get(5);
        var brine = examples.get(6);
        var wet = examples.get(8);
        var hydrogen = examples.get(9);
        var warm = ThermalWaterPackets.createWarmWater(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, ThermalWaterPackets.COOLANT_MICROGRAMS));
        var dry = GasBatchPackets.createFromMass(GasBatchPackets.Species.CHLORINE, 71_000, GasBatchPackets.ELECTROLYSIS);
        h.assertTrue(!WaterBatchPackets.valid(TestStackData.transmuteCopy(spring, water.getItem())) && !warm.is(water.getItem())
                && ImpurityMaterials.contents(TestStackData.transmuteCopy(brine, half.getItem())).isEmpty(), "Vessel mismatch must fail closed");
        for (var stack : List.of(dry, warm, wet, hydrogen, spring)) {
            var stripped = stack.copy();
            MaterialStackData.setCustomData(stripped, null);
            h.assertTrue(ImpurityMaterials.contents(stripped).isEmpty() && ImpurityMaterials.contents(stack).isEmpty()
                    && ItemStack.matches(MaterialForms.rehouse(TestStackData.transmuteCopy(stack, ModContent.IMPURITY.get())), stack),
                    "Lost seal must never downgrade a process vessel to ordinary feed");
        }
        var split = WetGasBatchPackets.partition(wet, 1);
        h.assertTrue(WetGasBatchPackets.require(split.portion()).waterMicrograms() == 0 && split.portion().is(wet.getItem())
                && !split.portion().is(dry.getItem()) && WetGasBatchPackets.ledger(split.portion()).plus(WetGasBatchPackets.ledger(split.remainder()))
                .elementalComposition().equals(WetGasBatchPackets.ledger(wet).elementalComposition()), "Wet source must survive integer rounding");
        for (Item impostor : List.of(dry.getItem(), hydrogen.getItem(), water.getItem())) {
            try {
                WetGasBatchPackets.require(TestStackData.transmuteCopy(wet, impostor));
                h.fail("Wrong carrier accepted " + BuiltInRegistries.ITEM.getKey(impostor));
            } catch (IllegalArgumentException expected) { }
        }
        h.succeed();
    }
}
