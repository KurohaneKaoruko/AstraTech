package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Plan;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.electrochemistry.GasBatchPackets.Species;
import org.astratech.content.element.ElementItems;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** Pure process contracts and physical-source checks; reactive-station survival assembly remains gated. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class ElectrochemistryProcessGameTests {
    private ElectrochemistryProcessGameTests() { }

    @GameTest(template = "empty")
    public static void newCompoundsUseTheReviewedGameVectorsAndSharedHclIdentity(GameTestHelper helper) {
        // Definitions are installed by the integrating owner, never silently by a plan or a test.
        helper.assertTrue(MaterialDefinitions.basisComposition(ElectrochemistryMaterials.SODIUM_HYDROXIDE).orElseThrow()
                        .elements().equals(Map.of("sodium", 23_000_000L, "oxygen", 16_000_000L, "hydrogen", 1_000_000L))
                        && MaterialDefinitions.basisComposition(ElectrochemistryMaterials.HYDROGEN_CHLORIDE).orElseThrow()
                        .elements().equals(Map.of("hydrogen", 1_000_000L, "chlorine", 35_500_000L))
                        && MaterialDefinitions.basisComposition(ElectrochemistryMaterials.SODIUM_CARBONATE).orElseThrow()
                        .elements().equals(Map.of("sodium", 46_000_000L, "carbon", 12_000_000L, "oxygen", 48_000_000L))
                        && MaterialDefinitions.basisComposition(ElectrochemistryMaterials.CALCIUM_CHLORIDE).orElseThrow()
                        .elements().equals(Map.of("calcium", 40_000_000L, "chlorine", 71_000_000L))
                        && Species.HYDROGEN_CHLORIDE.identity().equals(ElectrochemistryMaterials.HYDROGEN_CHLORIDE)
                        && Species.HYDROGEN_CHLORIDE.microgramsPerMole() == 36_500_000L,
                "NaOH/HCl/Na2CO3/CaCl2 must use the approved exact project basis without inventing a second HCl identity");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void approvedBrinePulseSeparatesGasSpeciesAndRetainsResidualSalt(GameTestHelper helper) {
        Plan mixing = mix();
        assertPlan(helper, mixing, 900_000L, Map.of("sodium", 92_000L, "chlorine", 142_000L,
                "hydrogen", 74_000L, "oxygen", 592_000L));
        helper.assertTrue(ElectrochemistryProcess.solutionContents(read(mixing.product(Port.PREPARED_BRINE)),
                        ElectrochemistryMaterials.PREPARED_BRINE).equals(ElectrochemistryProcess.brineContents()),
                "Mixing must preserve the exact NaCl/H2O constituents inside the named 26 wt% solution");
        Plan cell = ElectrochemistryProcess.electrolyze(mixing.product(Port.PREPARED_BRINE), 353_150);
        assertPlan(helper, cell, 900_000L, mixing.definition().input().elementalComposition().elements());
        var chlorine = WetGasBatchPackets.require(cell.product(Port.ANODE_CHLORINE), Species.CHLORINE);
        var hydrogen = WetGasBatchPackets.require(cell.product(Port.CATHODE_HYDROGEN), Species.HYDROGEN);
        MaterialLedger liquid = ElectrochemistryProcess.solutionContents(read(cell.product(Port.CELL_LIQUOR)),
                ElectrochemistryMaterials.CELL_LIQUOR);
        helper.assertTrue(chlorine.gasMicrograms() == 71_000L && hydrogen.gasMicrograms() == 2_000L
                        && chlorine.molesNumerator() == 1 && chlorine.molesDenominator() == 1_000
                        && hydrogen.molesNumerator() == 1 && hydrogen.molesDenominator() == 1_000
                        && chlorine.waterMicrograms() == 15_822L && hydrogen.waterMicrograms() == 15_822L
                        && liquid.totalMicrograms() == 795_356L
                        && amountOf(liquid, ElectrochemistryMaterials.SODIUM_HYDROXIDE) == 80_000L
                        && amountOf(liquid, MaterialCatalog.SODIUM_CHLORIDE) == 117_000L
                        && amountOf(liquid, MaterialCatalog.WATER) == 598_356L
                        && cell.productPorts().size() == 3 && cell.workTicks() == 100
                        && cell.consumedFe() == 1_200 && cell.generatedFe() == 0 && cell.survivalEquipmentImplemented(),
                "A pulse has isolated H2/Cl2 ports, complete salty catholyte, and a 1,200 FE contract with the explicit inert-contact wet-cell model");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void synthesisRequiresBothCollectedGasesAndActualAbsorberWater(GameTestHelper helper) {
        Plan cell = cell();
        Plan acid = ElectrochemistryProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), pure(MaterialCatalog.WATER, 166_356L));
        assertPlan(helper, acid, 271_000L,
                Map.of("hydrogen", 24_000L, "chlorine", 71_000L, "oxygen", 176_000L));
        MaterialLedger contents = ElectrochemistryProcess.solutionContents(read(acid.product(Port.HYDROCHLORIC_ACID_SOLUTION)),
                ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION);
        helper.assertTrue(amountOf(contents, ElectrochemistryMaterials.HYDROGEN_CHLORIDE) == 73_000L
                        && amountOf(contents, MaterialCatalog.WATER) == 198_000L && acid.generatedFe() == 0
                        && acid.requirements().contains(ElectrochemistryProcess.Requirement.EXTERNAL_COOLING),
                "HCl remains dissolved in all absorber water; synthesis heat is never converted to FE");
        reject(helper, () -> ElectrochemistryProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), ItemStack.EMPTY));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void calciteAcidDigestionAndCarbonationKeepEveryLiquidAndGasStream(GameTestHelper helper) {
        Plan cell = cell();
        Plan acid = ElectrochemistryProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), pure(MaterialCatalog.WATER, 166_356L));
        Plan digestion = ElectrochemistryProcess.acidDigestCalcite(acid.product(Port.HYDROCHLORIC_ACID_SOLUTION),
                pure(MaterialCatalog.CALCIUM_CARBONATE, 100_000L));
        assertPlan(helper, digestion, 371_000L, Map.of("hydrogen", 24_000L, "chlorine", 71_000L,
                "oxygen", 224_000L, "calcium", 40_000L, "carbon", 12_000L));
        MaterialLedger calciumLiquid = ElectrochemistryProcess.solutionContents(read(digestion.product(Port.CALCIUM_CHLORIDE_SOLUTION)),
                ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION);
        helper.assertTrue(amountOf(calciumLiquid, ElectrochemistryMaterials.CALCIUM_CHLORIDE) == 111_000L
                        && amountOf(calciumLiquid, MaterialCatalog.WATER) == 216_000L
                        && GasBatchPackets.require(digestion.product(Port.CARBON_DIOXIDE), Species.CARBON_DIOXIDE)
                                .massMicrograms() == 44_000L,
                "Digestion returns all CaCl2/water and the separate captured CO2 batch");
        Plan carbonation = ElectrochemistryProcess.absorbCarbonDioxide(cell.product(Port.CELL_LIQUOR), digestion.product(Port.CARBON_DIOXIDE));
        assertPlan(helper, carbonation, 839_356L, Map.of("sodium", 92_000L, "chlorine", 71_000L,
                "hydrogen", 68_484L, "oxygen", 595_872L, "carbon", 12_000L));
        MaterialLedger sodiumLiquid = ElectrochemistryProcess.solutionContents(read(carbonation.product(Port.CARBONATED_CELL_LIQUOR)),
                ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR);
        helper.assertTrue(amountOf(sodiumLiquid, ElectrochemistryMaterials.SODIUM_CARBONATE) == 106_000L
                        && amountOf(sodiumLiquid, MaterialCatalog.SODIUM_CHLORIDE) == 117_000L
                        && amountOf(sodiumLiquid, MaterialCatalog.WATER) == 616_356L,
                "The product is salty sodium carbonate solution, retaining the entire residual NaCl and solvent");
        Plan legacy = ElectrochemistryProcess.absorbCarbonDioxide(cell.product(Port.CELL_LIQUOR),
                pure(MaterialCatalog.CARBON_DIOXIDE, 88_000L));
        helper.assertTrue(read(legacy.remainders().get(1)).totalMicrograms() == 44_000L,
                "A canonical old lime-kiln CO2 packet supplies only one approved dose and retains its excess");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void excessInputsRemainExactAndDoNotTriggerAdditionalPulses(GameTestHelper helper) {
        ItemStack salt = pure(MaterialCatalog.SODIUM_CHLORIDE, 1_728_000_000_000L);
        ItemStack water = pure(MaterialCatalog.WATER, 1_994_423_580L);
        ItemStack saltBefore = salt.copy();
        ItemStack waterBefore = water.copy();
        Plan mixing = ElectrochemistryProcess.prepareBrine(salt, water);
        helper.assertTrue(ItemStack.matches(salt, saltBefore) && ItemStack.matches(water, waterBefore)
                        && read(mixing.remainders().get(0)).totalMicrograms() == 1_727_999_766_000L
                        && read(mixing.remainders().get(1)).totalMicrograms() == 1_993_757_580L,
                "Industrial salt/water packets are sampled once without consuming or rounding away the huge excess");
        audit(helper, mixing);
        ItemStack doubleBrine = ImpurityMaterials.create(read(mix().product(Port.PREPARED_BRINE)).times(2));
        Plan cell = ElectrochemistryProcess.electrolyze(doubleBrine, 353_150);
        helper.assertTrue(read(cell.remainders().get(0)).totalMicrograms() == 900_000L
                        && WetGasBatchPackets.require(cell.product(Port.CATHODE_HYDROGEN)).gasMicrograms() == 2_000L,
                "A double brine batch performs one pulse and returns the second complete prepared batch");
        Plan acid = ElectrochemistryProcess.synthesizeAndAbsorb(
                WetGasBatchPackets.create(Species.HYDROGEN, compound(Species.HYDROGEN.identity(), 2_001L), compound(MaterialCatalog.WATER, 15_830L)),
                WetGasBatchPackets.create(Species.CHLORINE, compound(Species.CHLORINE.identity(), 71_001L), compound(MaterialCatalog.WATER, 15_823L)),
                pure(MaterialCatalog.WATER, 166_357L));
        helper.assertTrue(WetGasBatchPackets.require(acid.remainders().get(0), Species.HYDROGEN).gasMicrograms() == 1
                        && WetGasBatchPackets.require(acid.remainders().get(1), Species.CHLORINE).gasMicrograms() == 1
                        && read(acid.remainders().get(2)).totalMicrograms() == 1,
                "Unreacted gases retain checked molecular shape, and the complementary sub-microbatch solvent tail remains actual matter");
        audit(helper, acid);
        ItemStack doubleAcid = ImpurityMaterials.create(read(acid.product(Port.HYDROCHLORIC_ACID_SOLUTION)).times(2));
        Plan digestion = ElectrochemistryProcess.acidDigestCalcite(doubleAcid, new ItemStack(Items.CALCITE));
        helper.assertTrue(read(digestion.remainders().get(0)).totalMicrograms() == 271_000L
                        && read(digestion.remainders().get(1)).totalMicrograms() == 2_709_999_900_000L,
                "Excess acid solution and nearly the whole canonical calcite block return without material loss");
        audit(helper, digestion);
        Plan carbonation = ElectrochemistryProcess.absorbCarbonDioxide(
                ImpurityMaterials.create(read(cell.product(Port.CELL_LIQUOR)).times(2)),
                GasBatchPackets.createFromMass(Species.CARBON_DIOXIDE, 88_000L, GasBatchPackets.CALCITE_ACID_DIGESTION));
        helper.assertTrue(read(carbonation.remainders().get(0)).totalMicrograms() == 795_356L
                        && GasBatchPackets.require(carbonation.remainders().get(1)).massMicrograms() == 44_000L,
                "Excess CO2 never makes undefined bicarbonate or consumes the second complete cell-liquor batch");
        audit(helper, carbonation);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void strictGasStateRejectsUnknownSpeciesVersionsWetPayloadsAndReferenceSamples(GameTestHelper helper) {
        ItemStack gas = GasBatchPackets.createFromMass(Species.HYDROGEN, 2_000L, GasBatchPackets.ELECTROLYSIS);
        reject(helper, () -> ImpurityMaterials.requireContents(gas));
        reject(helper, () -> GasBatchPackets.require(new ItemStack(ElementItems.legacyItem(1).get())));
        reject(helper, () -> GasBatchPackets.require(pure(Species.HYDROGEN.identity(), 2_000L)));
        reject(helper, () -> GasBatchPackets.require(gas, Species.CHLORINE));
        for (int corruption = 0; corruption < 11; corruption++) {
            ItemStack bad = gas.copy();
            CompoundTag data = MaterialStackData.customData(bad);
            CompoundTag batch = data.getCompound("GasBatch");
            switch (corruption) {
                case 0 -> data.putInt("GasPacketVersion", 2);
                case 1 -> data.putString("FuturePayload", "preserve original");
                case 2 -> batch.putString("Species", "H");
                case 3 -> batch.putString("Phase", "wet_gas");
                case 4 -> batch.putLong("WaterMicrograms", 1L);
                case 5 -> batch.putLong("MassMicrograms", 2_001L);
                case 6 -> batch.putLong("MolesNumerator", 99L);
                case 7 -> batch.putInt("ProcessVersion", 2);
                case 8 -> batch.putString("Process", "astratech:unapproved_gas_source");
                case 9 -> batch.putInt("ReferenceTemperatureMilliKelvin", 400_000);
                case 10 -> batch.putString("MassBasis", "atomic_mass_inference");
                default -> throw new AssertionError();
            }
            MaterialStackData.setCustomData(bad, data);
            ItemStack before = bad.copy();
            reject(helper, () -> GasBatchPackets.require(bad));
            helper.assertTrue(ItemStack.matches(before, bad), "Rejected gas bytes must remain untouched");
        }
        ItemStack renamed = gas.copy();
        TestStackData.setCustomName(renamed, net.minecraft.network.chat.Component.literal("collected hydrogen"));
        reject(helper, () -> GasBatchPackets.require(renamed));
        reject(helper, () -> GasBatchPackets.require(gas.copyWithCount(2)));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void dryHclAndOneMicrogramGasTailsKeepActualLotsAndExactRationalMoles(GameTestHelper helper) {
        ItemStack hcl = GasBatchPackets.createFromMass(Species.HYDROGEN_CHLORIDE, 73_000L, GasBatchPackets.SILICON_DEPOSITION);
        GasBatchPackets.Split split = GasBatchPackets.partition(hcl, 72_999L);
        var tail = GasBatchPackets.require(split.remainder(), Species.HYDROGEN_CHLORIDE);
        helper.assertTrue(tail.massMicrograms() == 1 && tail.molesNumerator() == 1
                        && tail.molesDenominator() == 36_500_000L
                        && GasBatchPackets.ledger(split.portion()).plus(tail.ledger()).elementalComposition()
                                .equals(GasBatchPackets.ledger(hcl).elementalComposition()),
                "The one-microgram dry-HCl tail retains its actual complementary H/Cl ledger and exact fractional mol");
        var hydrogen = GasBatchPackets.require(GasBatchPackets.createFromMass(Species.HYDROGEN, 1L,
                GasBatchPackets.SILICON_CHLORINATION));
        helper.assertTrue(hydrogen.molesNumerator() == 1 && hydrogen.molesDenominator() == 2_000_000L,
                "Half a micromole of H2 is exactly representable without dropping its microgram");
        RegistryAccess registries = helper.getLevel().registryAccess();
        ItemStack restored = ItemStack.CODEC.parse(net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries),
                TestStackData.save(split.remainder())).result().orElseThrow();
        helper.assertTrue(GasBatchPackets.require(restored).equals(tail), "Ordinary stack save/reload preserves every checked gas datum");
        reject(helper, () -> GasBatchPackets.require(acid().product(Port.HYDROCHLORIC_ACID_SOLUTION), Species.HYDROGEN_CHLORIDE));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void offPointConcentrationsContaminationAndMissingReagentsAreRejectedWithoutMutation(GameTestHelper helper) {
        ItemStack brine = mix().product(Port.PREPARED_BRINE);
        ItemStack original = brine.copy();
        reject(helper, () -> ElectrochemistryProcess.electrolyze(brine, 353_149));
        reject(helper, () -> ElectrochemistryProcess.electrolyze(brine, 353_151));
        reject(helper, () -> ElectrochemistryProcess.electrolyze(brine, 358_150));
        reject(helper, () -> ElectrochemistryProcess.electrolyze(brine, 363_150));
        reject(helper, () -> ElectrochemistryProcess.electrolyze(brine, 363_151));
        MaterialLedger contaminated = ElectrochemistryProcess.brineContents().plus(compound(MaterialCatalog.GYPSUM, 172_000L));
        ItemStack impure = solution(ElectrochemistryMaterials.PREPARED_BRINE, contaminated);
        reject(helper, () -> ElectrochemistryProcess.electrolyze(impure, 353_150));
        ItemStack diluted = solution(ElectrochemistryMaterials.PREPARED_BRINE,
                ElectrochemistryProcess.brineContents().plus(compound(MaterialCatalog.WATER, 18_000L)));
        reject(helper, () -> ElectrochemistryProcess.electrolyze(diluted, 353_150));
        reject(helper, () -> ElectrochemistryProcess.electrolyze(cell().product(Port.CELL_LIQUOR), 353_150));
        reject(helper, () -> ElectrochemistryProcess.prepareBrine(pure(MaterialCatalog.SODIUM_CHLORIDE, 233_999L),
                pure(MaterialCatalog.WATER, 666_000L)));
        reject(helper, () -> ElectrochemistryProcess.prepareBrine(ImpurityMaterials.create(compound(MaterialCatalog.SODIUM_CHLORIDE,
                234_000L).plus(compound(MaterialCatalog.CALCIUM_CARBONATE, 100_000L))), pure(MaterialCatalog.WATER, 666_000L)));
        reject(helper, () -> ElectrochemistryProcess.acidDigestCalcite(acid().product(Port.HYDROCHLORIC_ACID_SOLUTION),
                new ItemStack(ElementItems.legacyItem(20).get())));
        helper.assertTrue(ItemStack.matches(brine, original), "Failed work-point validation cannot mutate the supplied actual brine");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void planSnapshotsAndAccessorsRetainFullActualStacksAndGasComponents(GameTestHelper helper) {
        Plan cell = cell();
        Plan acid = ElectrochemistryProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), pure(MaterialCatalog.WATER, 396_000L));
        CompoundTag before = acid.snapshot(helper.getLevel().registryAccess());
        acid.inputs().get(0).shrink(1);
        acid.products().get(0).shrink(1);
        acid.remainders().get(2).shrink(1);
        CompoundTag altered = acid.snapshot(helper.getLevel().registryAccess());
        altered.putInt("PaidWork", 100);
        helper.assertTrue(acid.snapshot(helper.getLevel().registryAccess()).equals(before)
                        && before.getInt("PaidWork") == 0 && before.getInt("ProcessVersion") == 2
                        && before.getList("Inputs", net.minecraft.nbt.Tag.TAG_COMPOUND).size() == 3
                        && before.getList("Remainders", net.minecraft.nbt.Tag.TAG_COMPOUND).size() == 1,
                "A process plan owns immutable full stack/component snapshots and cannot claim paid machine work");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 130)
    public static void twoFiniteSpringDrawsAndRealPurifiersCloseTheEntireSourceLedger(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 2);
        helper.setBlock(sourcePos.below(), Blocks.STONE);
        helper.setBlock(sourcePos, WaterPurificationContent.MINERAL_SPRING.get());
        MineralSpringBlockEntity source = org.astratech.gametest.TestStackData.getBlockEntity(helper, sourcePos);
        // Pin the supported low-salinity generation variant; all subsequent extraction uses the actual finite source.
        CompoundTag pinned = source.saveWithoutMetadata();
        CompoundTag state = pinned.getCompound("WaterState");
        state.putBoolean("Sampled", true);
        state.put("Reserve", NaturalWaterBatch.CODEC.encodeStart(NbtOps.INSTANCE,
                NaturalWaterProfiles.sampleVariant(0, 64_000)).result().orElseThrow());
        source.loadCustomOnly(pinned, helper.getLevel().registryAccess());
        List<WaterPurificationBlockEntity> purifiers = new ArrayList<>();
        MaterialLedger[] sourceLedger = { MaterialLedger.EMPTY };
        for (BlockPos position : List.of(new BlockPos(3, 1, 2), new BlockPos(5, 1, 2))) {
            helper.setBlock(position.below(), Blocks.STONE);
            helper.setBlock(position, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            WaterPurificationBlockEntity purifier = org.astratech.gametest.TestStackData.getBlockEntity(helper, position);
            purifiers.add(purifier);
            ItemStack drawn = source.itemHandler().extractItem(0, 1, false);
            NaturalWaterBatch batch = WaterBatchPackets.require(drawn);
            sourceLedger[0] = sourceLedger[0].plus(batch.inputLedger());
            helper.assertTrue(batch.inputMillibuckets() == 1_000
                            && purifier.itemHandler().insertItem(0, drawn, false).isEmpty()
                            && purifier.energyStorage().receiveEnergy(200, false) == 200
                            && purifier.energyStorage().receiveEnergy(200, false) == 200,
                    "Each actual purifier receives one real spring draw and its separately accounted 400 FE");
        }
        helper.assertTrue(source.remainingMillibuckets() == 62_000, "Two actual draws spend exactly 2,000 mB of finite reserve");
        helper.runAfterDelay(95, () -> {
            MaterialLedger water = MaterialLedger.EMPTY;
            MaterialLedger salt = MaterialLedger.EMPTY;
            MaterialLedger cake = MaterialLedger.EMPTY;
            MaterialLedger residual = MaterialLedger.EMPTY;
            for (WaterPurificationBlockEntity purifier : purifiers) {
                helper.assertTrue(purifier.status() == WaterPurificationBlockEntity.Status.COMPLETE
                                && purifier.inputMillibuckets() == 0 && purifier.energyStorage().getEnergyStored() == 0,
                        "The real registered purifier must finish and pay all 400 FE before its outputs enter the core");
                water = water.plus(read(purifier.itemHandler().extractItem(WaterPurificationBlockEntity.DISTILLATE, 1, false)));
                salt = salt.plus(read(purifier.itemHandler().extractItem(WaterPurificationBlockEntity.SALT, 1, false)));
                cake = cake.plus(read(purifier.itemHandler().extractItem(WaterPurificationBlockEntity.CAKE, 1, false)));
                residual = residual.plus(read(purifier.itemHandler().extractItem(WaterPurificationBlockEntity.RESIDUAL, 1, false)));
            }
            Plan mixing = ElectrochemistryProcess.prepareBrine(ImpurityMaterials.create(salt), ImpurityMaterials.create(water));
            Plan cell = ElectrochemistryProcess.electrolyze(mixing.product(Port.PREPARED_BRINE), 353_150);
            Plan acid = ElectrochemistryProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                    cell.product(Port.ANODE_CHLORINE), mixing.remainders().get(1));
            Plan digestion = ElectrochemistryProcess.acidDigestCalcite(acid.product(Port.HYDROCHLORIC_ACID_SOLUTION),
                    ImpurityMaterials.create(cake));
            Plan carbonate = ElectrochemistryProcess.absorbCarbonDioxide(cell.product(Port.CELL_LIQUOR), digestion.product(Port.CARBON_DIOXIDE));
            MaterialLedger unusedWater = read(acid.remainders().get(2));
            MaterialLedger unusedCalcite = read(digestion.remainders().get(1));
            MaterialLedger sodiumLiquid = read(carbonate.product(Port.CARBONATED_CELL_LIQUOR));
            MaterialLedger calciumLiquid = read(digestion.product(Port.CALCIUM_CHLORIDE_SOLUTION));
            MaterialLedger finalOutputs = sodiumLiquid.plus(calciumLiquid).plus(unusedWater).plus(unusedCalcite).plus(residual);
            helper.assertTrue(sodiumLiquid.totalMicrograms() == 839_356L && calciumLiquid.totalMicrograms() == 327_000L
                            && unusedCalcite.totalMicrograms() == 100_000L && unusedWater.totalMicrograms() == 1_993_591_224L
                            && residual.totalMicrograms() == 1_992_420L && finalOutputs.totalMicrograms() == 1_996_850_000L
                            && finalOutputs.elementalComposition().equals(sourceLedger[0].elementalComposition())
                            && source.remainingMillibuckets() == 62_000 && cell.survivalEquipmentImplemented(),
                    "The core closes the actual source ledger including every unused water/calcite batch; electrolyzer assembly is enabled while downstream stations remain prototypes");
            helper.succeed();
        });
    }

    private static Plan mix() {
        return ElectrochemistryProcess.prepareBrine(pure(MaterialCatalog.SODIUM_CHLORIDE, 234_000L), pure(MaterialCatalog.WATER, 666_000L));
    }
    private static Plan cell() { return ElectrochemistryProcess.electrolyze(mix().product(Port.PREPARED_BRINE), 353_150); }
    private static Plan acid() {
        Plan cell = cell();
        return ElectrochemistryProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), pure(MaterialCatalog.WATER, 166_356L));
    }
    private static MaterialLedger read(ItemStack stack) { return ElectrochemistryProcess.read(stack); }
    private static MaterialLedger compound(MaterialIdentity identity, long mass) {
        return ElectrochemistryMaterials.compoundLedger(identity, mass);
    }
    private static ItemStack pure(MaterialIdentity identity, long mass) { return ImpurityMaterials.create(compound(identity, mass)); }
    private static ItemStack solution(MaterialIdentity identity, MaterialLedger contents) {
        return ImpurityMaterials.create(ElectrochemistryMaterials.solution(identity, contents));
    }
    private static long amountOf(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().entrySet().stream().filter(entry -> entry.getKey().identity().equals(identity))
                .mapToLong(Map.Entry::getValue).reduce(0L, Math::addExact);
    }
    private static void assertPlan(GameTestHelper helper, Plan plan, long mass, Map<String, Long> elements) {
        helper.assertTrue(plan.definition().input().totalMicrograms() == mass
                        && plan.definition().input().elementalComposition().elements().equals(elements),
                "The complete step input must match its reviewed mass and every element vector");
        audit(helper, plan);
    }
    private static void audit(GameTestHelper helper, Plan plan) {
        MaterialProcessAudit.requireConserved(plan.definition().input(), plan.allOutputs().stream().map(ElectrochemistryProcessGameTests::read).toList(),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        helper.assertTrue(plan.allOutputs().stream().allMatch(stack -> stack.getCount() <= stack.getMaxStackSize()),
                "Products and all returned tails must fit legal physical item stacks");
    }
    private static void reject(GameTestHelper helper, Runnable operation) {
        boolean rejected = false;
        try { operation.run(); } catch (IllegalArgumentException | ArithmeticException invalid) { rejected = true; }
        helper.assertTrue(rejected, "The unapproved input/state must be rejected before any process product is exposed");
    }
}
