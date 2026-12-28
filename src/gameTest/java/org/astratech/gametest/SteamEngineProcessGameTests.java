package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.steampower.SteamEngineProcess.Plan;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamEngineProcessGameTests {
    private SteamEngineProcessGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void vanillaCharcoalChargePreservesEveryInputTailAndImportsDryAir(GameTestHelper helper) {
        ItemStack fuel = new ItemStack(Items.CHARCOAL);
        ItemStack water = packet(MaterialCatalog.WATER, 7_200_001L);
        MaterialLedger sourceFuel = read(fuel), sourceWater = read(water);
        Plan plan = SteamEngineProcess.prepare(fuel, water);
        helper.assertTrue(plan != null && ItemStack.matches(fuel, plan.inputs().get(0))
                        && ItemStack.matches(water, plan.inputs().get(1)),
                "One whole actual charcoal and water stack are reserved without changing either source");
        helper.assertTrue(read(plan.fuelRemainder()).equals(sourceFuel.partition(2_176_000).remainder())
                        && read(plan.waterRemainder()).equals(sourceWater.partition(7_200_000).remainder())
                        && plan.internalWater().equals(sourceWater.partition(7_200_000).portion()),
                "Combustion retains the complete actual charcoal and water tails and the exact held water portion");
        helper.assertTrue(SteamEngineProcess.acceptsFuel(plan.fuelRemainder())
                        && SteamEngineProcess.acceptsWater(plan.waterRemainder())
                        && SteamEngineProcess.prepare(plan.fuelRemainder(), plan.waterRemainder()) == null,
                "Insufficient but valid one-microgram water remains legal inventory and cannot create another charge");
        MaterialLedger air = plan.importedAir();
        long oxygen = air.elementalComposition().elements().get("oxygen");
        long nitrogen = air.elementalComposition().elements().get("nitrogen");
        helper.assertTrue(oxygen == 5_376_000L && nitrogen == 17_696_000L
                        && oxygen * 28L * 79L == nitrogen * 32L * 21L
                        && air.equals(SteamEngineProcess.importedAirPerCharge()),
                "Environmental air explicitly supplies O2 and unchanged N2 at the dry binary 21:79 mole ratio");
        helper.assertTrue(plan.products().size() == 2 && SteamEngineProcess.isFlue(plan.flue())
                        && read(plan.flue()).totalMicrograms() == 25_088_000L
                        && SteamEngineProcess.isAsh(plan.ash()) && read(plan.ash()).totalMicrograms() == 160_000L,
                "One charge emits both exact flue and ash packets without silently discarding nitrogen");
        audit(plan);
        helper.assertTrue(fuel.getCount() == 1 && read(water).equals(sourceWater), "Preparation is a read-only preview");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void nineConsecutiveChargesUseActualVanillaCharcoalAndWaterRemainders(GameTestHelper helper) {
        ItemStack fuel = new ItemStack(Items.CHARCOAL);
        ItemStack water = packet(MaterialCatalog.WATER, 64_800_000L);
        MaterialLedger source = read(fuel).plus(read(water));
        MaterialLedger air = MaterialLedger.EMPTY;
        List<MaterialLedger> collected = new ArrayList<>();
        long chemical = 0, shaft = 0;
        for (int charge = 1; charge <= 9; charge++) {
            helper.assertTrue(SteamEngineProcess.acceptsFuel(fuel) && SteamEngineProcess.acceptsWater(water),
                    "Actual retained feeds remain legal before consecutive charge " + charge);
            Plan plan = SteamEngineProcess.prepare(fuel, water);
            helper.assertTrue(plan != null, "Actual sampled charcoal and water tails prepare consecutive charge " + charge);
            audit(plan);
            air = air.plus(plan.importedAir());
            for (ItemStack product : plan.products()) collected.add(read(product));
            collected.add(read(SteamEngineProcess.condensate(plan.internalWater())));
            chemical = Math.addExact(chemical, plan.energy().chemicalHeatMilliJoules());
            shaft = Math.addExact(shaft, plan.energy().shaftMilliJoules());
            fuel = plan.fuelRemainder();
            water = plan.waterRemainder();
            List<MaterialLedger> allActualOutputs = new ArrayList<>(collected);
            if (!fuel.isEmpty()) allActualOutputs.add(read(fuel));
            if (!water.isEmpty()) allActualOutputs.add(read(water));
            MaterialProcessAudit.requireConserved(source.plus(air), allActualOutputs,
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            helper.assertTrue(read(fuel).totalMicrograms() == 408_000_000_000L - charge * 2_176_000L
                            && (water.isEmpty() ? 0L : read(water).totalMicrograms()) == 64_800_000L - charge * 7_200_000L,
                    "Consecutive charge " + charge + " retains every unburned fuel and unheated water microgram");
        }
        helper.assertTrue(water.isEmpty() && SteamEngineProcess.acceptsFuel(fuel)
                        && SteamEngineProcess.prepare(fuel, water) == null && collected.size() == 27
                        && chemical == 595_123_200L && shaft == 5_040_000L
                        && air.equals(SteamEngineProcess.importedAirPerCharge().times(9)),
                "Nine finite charges exhaust exactly the supplied water and retain all 27 collected packets plus actual fuel tail");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void sampledSilicaAndMultipleActualWaterLotsSurviveTheWholeCycle(GameTestHelper helper) {
        MaterialLedger actualSilica = MaterialLedger.of(new MaterialLot(MaterialCatalog.SILICON_DIOXIDE,
                element("silicon", 74_666L).plus(element("oxygen", 85_334L))), 160_000L);
        MaterialLedger charcoalContents = element("carbon", 2_016_000L).plus(actualSilica);
        MaterialLedger actualFuel = MaterialLedger.of(MaterialLot.mixture(MaterialCatalog.CHARCOAL_MIX,
                charcoalContents), 2_176_000L);
        MaterialLedger actualWater = compound(MaterialCatalog.WATER, 3_600_001L)
                .plus(compound(MaterialCatalog.WATER, 3_599_999L));
        helper.assertTrue(!actualSilica.equals(compound(MaterialCatalog.SILICON_DIOXIDE, 160_000L))
                        && !actualWater.equals(compound(MaterialCatalog.WATER, 7_200_000L)),
                "The source batches carry legitimate sampled lots distinct from freshly reconstructed defaults");
        Plan plan = SteamEngineProcess.prepare(ImpurityMaterials.create(actualFuel), ImpurityMaterials.create(actualWater));
        helper.assertTrue(plan != null && plan.fuelRemainder().isEmpty() && plan.waterRemainder().isEmpty()
                        && read(plan.ash()).equals(actualSilica) && plan.internalWater().equals(actualWater),
                "Actual silica ash and both actual water lots survive the combustion plan without reconstruction");
        for (int work = 4; work >= 0; work--) {
            helper.assertTrue(SteamEngineProcess.validateCharge(actualWater, work),
                    "All 7.2 grams remain held for each work count including pending condensation at zero");
        }
        ItemStack condensate = SteamEngineProcess.condensate(plan.internalWater());
        helper.assertTrue(SteamEngineProcess.isCondensate(condensate) && read(condensate).equals(actualWater)
                        && SteamEngineProcess.validateCharge(MaterialLedger.EMPTY, 0)
                        && !SteamEngineProcess.validateCharge(MaterialLedger.EMPTY, 1),
                "One condensation commit returns exactly the original water and only then permits an empty internal ledger");
        MaterialProcessAudit.requireConserved(actualWater, List.of(read(condensate)), MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        audit(plan);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void strictSingleCanonicalFeedsRejectUnrelatedDataAndFakeIdentities(GameTestHelper helper) {
        ItemStack fuel = packet(MaterialCatalog.CHARCOAL_MIX, 2_176_000L);
        ItemStack water = packet(MaterialCatalog.WATER, 7_200_000L);
        ItemStack namedFuel = fuel.copy();
        TestStackData.setCustomName(namedFuel, Component.literal("unmodeled source data"));
        ItemStack namedCharcoal = new ItemStack(Items.CHARCOAL);
        TestStackData.setCustomName(namedCharcoal, Component.literal("modified charcoal"));
        ItemStack gasWater = water.copy();
        CompoundTag gasSidecar = new CompoundTag();
        gasSidecar.putString("Species", "steam");
        MaterialStackData.setCustomData(gasWater, gasSidecar);
        MaterialLedger wrongCharcoal = MaterialLedger.of(MaterialLot.mixture(MaterialCatalog.CHARCOAL_MIX,
                element("carbon", 2_100_000L).plus(compound(MaterialCatalog.SILICON_DIOXIDE, 76_000L))), 2_176_000L);
        MaterialLedger natural = MaterialLedger.of(MaterialLot.mixture(MaterialCatalog.NATURAL_WATER, read(water)), 7_200_000L);
        List<ItemStack> badFuels = List.of(fuel.copyWithCount(2), new ItemStack(Items.CHARCOAL, 2),
                namedFuel, namedCharcoal, new ItemStack(Items.COAL), ImpurityMaterials.create(element("carbon", 2_176_000L)),
                ImpurityMaterials.create(wrongCharcoal), ImpurityMaterials.create(element("carbon", 2_016_000L)
                        .plus(compound(MaterialCatalog.SILICON_DIOXIDE, 160_000L))));
        for (ItemStack invalid : badFuels) helper.assertTrue(!SteamEngineProcess.acceptsFuel(invalid)
                        && SteamEngineProcess.prepare(invalid, water) == null,
                "Invalid counts, unknown components, flat elements and counterfeit charcoal mixtures cannot become fuel");
        for (ItemStack invalid : List.of(water.copyWithCount(2), gasWater, ImpurityMaterials.create(natural),
                ImpurityMaterials.create(element("hydrogen", 800_000L).plus(element("oxygen", 6_400_000L))))) {
            helper.assertTrue(!SteamEngineProcess.acceptsWater(invalid) && SteamEngineProcess.prepare(fuel, invalid) == null,
                    "Only one ordinary actual H2O packet is water; unrelated sidecars and elemental impostors are retained on source");
        }
        helper.assertTrue(!SteamEngineProcess.acceptsFuel(ItemStack.EMPTY) && !SteamEngineProcess.acceptsWater(ItemStack.EMPTY)
                        && SteamEngineProcess.prepare(null, water) == null && SteamEngineProcess.prepare(fuel, null) == null,
                "Missing inputs produce no process plan");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void insufficientExactTailsRemainLegalButCannotRunOrShrinkHeldWater(GameTestHelper helper) {
        ItemStack tinyFuel = packet(MaterialCatalog.CHARCOAL_MIX, 68L);
        ItemStack tinyWater = packet(MaterialCatalog.WATER, 1L);
        helper.assertTrue(SteamEngineProcess.acceptsFuel(tinyFuel) && SteamEngineProcess.acceptsWater(tinyWater)
                        && SteamEngineProcess.prepare(tinyFuel, packet(MaterialCatalog.WATER, 7_200_000L)) == null
                        && SteamEngineProcess.prepare(packet(MaterialCatalog.CHARCOAL_MIX, 2_176_000L), tinyWater) == null,
                "Legitimate subcharge material tails stay transferable and reloadable while preparation requires a full dose");
        for (int work = 0; work < 4; work++) helper.assertTrue(!SteamEngineProcess.validateCharge(
                        compound(MaterialCatalog.WATER, Math.max(1L, 1_800_000L * work)), work),
                "The working water inventory does not decrease with remaining mechanical work");
        helper.assertTrue(!SteamEngineProcess.validateCharge(compound(MaterialCatalog.WATER, 7_200_000L), -1)
                        && !SteamEngineProcess.validateCharge(compound(MaterialCatalog.WATER, 7_200_000L), 5)
                        && !SteamEngineProcess.validateCharge(element("oxygen", 7_200_000L), 4),
                "Malformed work counts and non-water internal matter are rejected");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void thermalChargeBalancesChemicalHeatShaftWorkAndBothRejections(GameTestHelper helper) {
        Plan plan = SteamEngineProcess.prepare(packet(MaterialCatalog.CHARCOAL_MIX, 2_176_000L),
                packet(MaterialCatalog.WATER, 7_200_000L));
        var energy = plan.energy();
        helper.assertTrue(SteamEngineProcess.WORK_PER_CHARGE == 4 && SteamEngineProcess.HEATING_TICKS == 20
                        && SteamEngineProcess.MAX_HOT_TICKS == 100
                        && energy.chemicalHeatMilliJoules() == 66_124_800L
                        && energy.steamHeatMilliJoules() == 18_864_000L
                        && energy.boilerRejectMilliJoules() == 47_260_800L
                        && energy.shaftMilliJoules() == 560_000L
                        && energy.condenserRejectMilliJoules() == 18_304_000L,
                "Four finite calibrated work units carry the reviewed mJ charge totals");
        helper.assertTrue(energy.chemicalHeatMilliJoules() == energy.steamHeatMilliJoules() + energy.boilerRejectMilliJoules()
                        && energy.steamHeatMilliJoules() == energy.shaftMilliJoules() + energy.condenserRejectMilliJoules()
                        && SteamEngineProcess.CHEMICAL_HEAT_PER_WORK_MJ == SteamEngineProcess.CARBON_PER_WORK * 32_800L / 1_000L,
                "The modeled carbon heating value and both thermal splits balance with integer arithmetic");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 5)
    public static void immutablePlansSerializeActualStacksAndCanonicalProducts(GameTestHelper helper) {
        ItemStack fuel = packet(MaterialCatalog.CHARCOAL_MIX, 4_352_068L);
        ItemStack water = packet(MaterialCatalog.WATER, 14_400_001L);
        Plan plan = SteamEngineProcess.prepare(fuel, water);
        helper.assertTrue(plan != null, "An exact two-charge feed with retained tails prepares successfully");
        var registries = helper.getLevel().registryAccess();
        CompoundTag snapshot = plan.snapshot(registries);
        helper.assertTrue(ItemStack.matches(TestStackData.load(snapshot.getCompound("InputFuel")), fuel)
                        && ItemStack.matches(TestStackData.load(snapshot.getCompound("InputWater")), water)
                        && MaterialLedger.CODEC.parse(NbtOps.INSTANCE, snapshot.get("InternalWater")).result().orElseThrow().equals(plan.internalWater())
                        && MaterialLedger.CODEC.parse(NbtOps.INSTANCE, snapshot.get("ImportedAir")).result().orElseThrow().equals(plan.importedAir()),
                "Snapshots serialize full actual stack components plus exact internal water and environmental air ledgers");
        CompoundTag expected = snapshot.copy();
        fuel.setCount(0);
        TestStackData.setCustomName(water, Component.literal("later source mutation"));
        plan.inputs().get(0).setCount(0);
        plan.remainders().get(0).setCount(0);
        plan.products().get(0).setCount(0);
        plan.flue().setCount(0);
        plan.ash().setCount(0);
        snapshot.putInt("Work", 999);
        helper.assertTrue(plan.snapshot(registries).equals(expected) && plan.products().stream().allMatch(stack -> stack.getCount() == 1)
                        && SteamEngineProcess.isFlue(plan.flue()) && SteamEngineProcess.isAsh(plan.ash())
                        && !SteamEngineProcess.isFlue(plan.flue().copyWithCount(2))
                        && !SteamEngineProcess.isAsh(plan.ash().copyWithCount(2))
                        && !SteamEngineProcess.isCondensate(SteamEngineProcess.condensate(plan.internalWater()).copyWithCount(2)),
                "Mutating sources, returned stacks or snapshots cannot alter a reserved plan or bypass single-packet products");
        audit(plan);
        helper.succeed();
    }

    private static void audit(Plan plan) {
        MaterialLedger inputs = plan.importedAir();
        for (ItemStack input : plan.inputs()) inputs = inputs.plus(read(input));
        List<MaterialLedger> outputs = new ArrayList<>();
        for (ItemStack tail : plan.remainders()) if (!tail.isEmpty()) outputs.add(read(tail));
        for (ItemStack product : plan.products()) outputs.add(read(product));
        outputs.add(plan.internalWater());
        MaterialProcessAudit.requireConserved(inputs, outputs, MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
    }

    private static MaterialLedger compound(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }
    private static MaterialLedger element(String id, long mass) {
        return MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement(id)), mass);
    }
    private static ItemStack packet(MaterialIdentity identity, long mass) { return ImpurityMaterials.create(compound(identity, mass)); }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
}
