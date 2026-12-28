package org.astratech.content.steampower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.electrochemistry.ControlledAbsorptionProcess;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

import static org.astratech.content.electrochemistry.ElectrochemistryMaterials.compoundLedger;
import static org.astratech.content.electrochemistry.ElectrochemistryProcess.read;

/** Boundary of the existing carbonator. A binary flue packet carries no separated-CO2 evidence. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamFlueCarbonationGameTests {
    private static final BlockPos TOWER = new BlockPos(2, 1, 3);

    private static ElectrochemistryMachineBlockEntity column(GameTestHelper h, BlockPos pos, Stage stage) {
        h.setBlock(pos.below(), ModContent.KILN_BRICKS.get());
        h.setBlock(pos.above(), MaterialBlocks.CHEMICAL_MANIFOLD.get());
        h.setBlock(pos, ElectrochemistryMachineContent.block(stage));
        return TestStackData.getBlockEntity(h, pos);
    }

    private static IItemHandler port(GameTestHelper h, ElectrochemistryMachineBlockEntity machine) {
        var result = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), Direction.WEST);
        h.assertTrue(result != null, "A formed column exposes its Forge item port");
        return result;
    }

    private static void feed(GameTestHelper h, IItemHandler port, int slot, ItemStack stack) {
        h.assertTrue(!stack.isEmpty() && port.isItemValid(slot, stack) && port.insertItem(slot, stack.copy(), true).isEmpty()
                && port.getStackInSlot(slot).isEmpty() && port.insertItem(slot, stack.copy(), false).isEmpty()
                && ItemStack.matches(port.getStackInSlot(slot), stack), "Feed the original batch through port " + slot);
    }

    private static ItemStack water(long mass) {
        return ImpurityMaterials.create(compoundLedger(MaterialCatalog.WATER, mass));
    }

    private static ElectrochemistryProcess.Plan cellPulse() {
        var salt = ImpurityMaterials.create(compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_000));
        var brine = ElectrochemistryProcess.prepareBrine(salt, water(666_000)).product(Port.PREPARED_BRINE);
        return ElectrochemistryProcess.electrolyze(brine, 353_150);
    }

    private static long mass(MaterialLedger ledger, MaterialIdentity id) {
        return ledger.amountsMicrograms().entrySet().stream().filter(e -> e.getKey().identity().equals(id))
                .mapToLong(e -> e.getValue()).sum();
    }

    /** Use actual complementary charcoal tails and the returned two-lot water on every charge. */
    private static SteamExhaustBatch.Products collector(GameTestHelper h) {
        ItemStack fuel = new ItemStack(Items.CHARCOAL);
        var original = MaterialStackPacking.readCanonicalStack(fuel);
        var water = compoundLedger(MaterialCatalog.WATER, 3_600_001).plus(compoundLedger(MaterialCatalog.WATER, 3_599_999));
        var reservoir = ImpurityMaterials.create(water);
        var batch = new SteamExhaustBatch.Products(ItemStack.EMPTY, ItemStack.EMPTY);
        var air = MaterialLedger.EMPTY;
        var flue = MaterialLedger.EMPTY;
        var ash = MaterialLedger.EMPTY;
        long heat = 0, work = 0, rejected = 0;
        for (int i = 0; i < 32; i++) {
            var plan = SteamEngineProcess.prepare(fuel, reservoir);
            h.assertTrue(plan != null && plan.internalWater().equals(water) && plan.waterRemainder().isEmpty(),
                    "An intact fuel and water dose is required for charge " + (i + 1));
            batch = SteamExhaustBatch.append(i, batch.flue(), batch.ash(), plan);
            air = air.plus(plan.importedAir());
            flue = flue.plus(read(plan.flue()));
            ash = ash.plus(read(plan.ash()));
            fuel = plan.fuelRemainder();
            reservoir = SteamCondensateReturn.prepare(plan.waterRemainder(), SteamEngineProcess.condensate(plan.internalWater()));
            heat += plan.energy().chemicalHeatMilliJoules();
            work += plan.energy().shaftMilliJoules();
            rejected += plan.energy().boilerRejectMilliJoules() + plan.energy().condenserRejectMilliJoules();
            h.assertTrue(read(batch.flue()).equals(flue) && read(batch.ash()).equals(ash) && read(reservoir).equals(water)
                    && original.plus(air).plus(water).elementalComposition()
                            .equals(read(fuel).plus(flue).plus(ash).plus(read(reservoir)).elementalComposition())
                    && heat == work + rejected, "Retain all measured lots and balance energy after charge " + (i + 1));
        }
        h.assertTrue(water.amountsMicrograms().size() == 2 && read(fuel).totalMicrograms() == 407_930_368_000L
                && air.totalMicrograms() == 738_304_000L && ash.totalMicrograms() == 5_120_000L
                && flue.amountsMicrograms().size() == 2 && flue.totalMicrograms() == 802_816_000L
                && mass(flue, MaterialCatalog.CARBON_DIOXIDE) == 236_544_000L
                && mass(flue, MaterialDefinitions.pureElement("nitrogen")) == 566_272_000L
                && heat == 2_115_993_600L && work == 17_920_000L,
                "32 finite dry-air charges with both gas roots and an untouched water circuit");
        return batch;
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 60)
    public static void binarySteamExhaustCannotEnterAnOrdinaryCarbonDioxidePort(GameTestHelper h) {
        var batch = collector(h);
        var smoke = batch.flue();
        var original = smoke.copy();
        var dust = batch.ash().copy();
        var liquor = cellPulse().product(Port.CELL_LIQUOR);
        var tower = column(h, TOWER, Stage.ABSORB_CARBON_DIOXIDE);
        var inlet = port(h, tower);
        feed(h, inlet, 0, liquor);
        var before = tower.saveWithoutMetadata();
        h.assertTrue(!inlet.isItemValid(1, smoke) && ItemStack.matches(inlet.insertItem(1, smoke, true), original)
                && ItemStack.matches(inlet.insertItem(1, smoke, false), original) && tower.saveWithoutMetadata().equals(before),
                "The ordinary CO2 inlet must reject both simulated and actual mixed gas without taking either root");
        boolean rejected = false;
        try { ElectrochemistryProcess.absorbCarbonDioxide(liquor, smoke); }
        catch (IllegalArgumentException expected) { rejected = true; }
        h.assertTrue(rejected && ItemStack.matches(original, smoke), "The pure process also refuses a mixed gas dose");
        h.runAfterDelay(20, () -> {
            var saved = tower.saveWithFullMetadata();
            tower.load(saved.copy());
            var fresh = port(h, tower);
            h.assertTrue(!tower.quarantined() && tower.progress() == 0 && ItemStack.matches(fresh.getStackInSlot(0), liquor)
                    && ItemStack.matches(original, smoke) && ItemStack.matches(dust, batch.ash())
                    && !fresh.isItemValid(1, smoke) && ItemStack.matches(fresh.insertItem(1, smoke, false), original),
                    "Time and reload cannot turn a binary flue into a pure feed or consume the liquor");
            for (int i = 1; i < fresh.getSlots(); i++) h.assertTrue(fresh.getStackInSlot(i).isEmpty(), "No gas or unearned product");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 280)
    public static void acidColumnGasReachesTheCarbonatorWithAllWaterAndCalciteAccountedFor(GameTestHelper h) {
        var cell = cellPulse();
        var solvent = water(366_356);
        var cooling = water(1_700_000);
        var absorber = ControlledAbsorptionProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), solvent, cooling);
        var acid = absorber.products().get(0);
        var warm = ThermalWaterPackets.require(absorber.products().get(1));
        var solventLeft = read(absorber.remainders().get(2));
        var coolantLeft = read(absorber.remainders().get(3));
        h.assertTrue(absorber.remainders().get(0).isEmpty() && absorber.remainders().get(1).isEmpty()
                && solventLeft.totalMicrograms() == 200_000 && coolantLeft.totalMicrograms() == 200_000
                && warm.sourceLedger().totalMicrograms() == 1_500_000 && warm.heatAbsorbedMilliJoules() == 327_620,
                "Keep the actual solvent tail, cold return and the warm-water heat record");
        var calcite = ImpurityMaterials.create(compoundLedger(MaterialCatalog.CALCIUM_CARBONATE, 200_000));
        var source = read(cell.inputs().get(0)).plus(read(solvent)).plus(read(cooling)).plus(read(calcite));
        var digest = ElectrochemistryProcess.acidDigestCalcite(acid, calcite);
        var digester = column(h, TOWER.east(2), Stage.ACID_DIGEST_CALCITE);
        var tower = column(h, TOWER, Stage.ABSORB_CARBON_DIOXIDE);
        var reactor = port(h, digester);
        var inlet = port(h, tower);
        feed(h, reactor, 0, acid);
        feed(h, reactor, 1, calcite);
        var liquor = cell.product(Port.CELL_LIQUOR);
        feed(h, inlet, 0, liquor);
        h.runAfterDelay(115, () -> {
            var before = digester.saveWithoutMetadata();
            var preview = reactor.extractItem(4, 1, true);
            h.assertTrue(ItemStack.matches(preview, digest.product(Port.CARBON_DIOXIDE)) && before.equals(digester.saveWithoutMetadata()),
                    "Preview the complete sealed gas without spending it");
            var gas = reactor.extractItem(4, 1, false);
            var seal = GasBatchPackets.require(gas, GasBatchPackets.Species.CARBON_DIOXIDE);
            h.assertTrue(ItemStack.matches(preview, gas) && seal.producer().equals(GasBatchPackets.CALCITE_ACID_DIGESTION)
                    && seal.massMicrograms() == 44_000 && reactor.extractItem(4, 1, false).isEmpty(),
                    "Transfer one real 44,000 microgram CO2 lot from the digester exactly once");
            var expected = ElectrochemistryProcess.absorbCarbonDioxide(liquor, gas).product(Port.CARBONATED_CELL_LIQUOR);
            feed(h, inlet, 1, gas);
            h.runAfterDelay(32, () -> {
                tower.processTick();
                var saved = tower.saveWithFullMetadata();
                h.assertTrue(tower.progress() > 0 && ItemStack.matches(inlet.getStackInSlot(1), gas), "Pin the complete producer seal during reaction");
                tower.load(saved.copy());
                tower.processTick();
                h.assertTrue(!tower.quarantined() && tower.saveWithFullMetadata().get(ElectrochemistryMachineBlockEntity.STATE_KEY)
                        .equals(saved.get(ElectrochemistryMachineBlockEntity.STATE_KEY)) && inlet.extractItem(1, 1, false).isEmpty(),
                        "Reload does not advance the same tick or allow the retired port to take the gas");
            });
            h.runAfterDelay(121, () -> {
                var output = port(h, tower);
                var carbonate = output.extractItem(3, 1, false);
                var calcium = reactor.extractItem(3, 1, false);
                var leftover = reactor.extractItem(1, 1, false);
                h.assertTrue(ItemStack.matches(carbonate, expected) && ItemStack.matches(calcium, digest.product(Port.CALCIUM_CHLORIDE_SOLUTION))
                        && ItemStack.matches(leftover, digest.remainders().get(1)) && read(leftover).totalMicrograms() == 100_000
                        && read(carbonate).totalMicrograms() == 839_356 && read(calcium).totalMicrograms() == 327_000,
                        "Both actual liquid products and the unreacted mineral must survive");
                var contents = ElectrochemistryProcess.solutionContents(read(carbonate), ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR);
                var recovered = read(carbonate).plus(read(calcium)).plus(read(leftover)).plus(solventLeft).plus(coolantLeft).plus(warm.sourceLedger());
                h.assertTrue(mass(contents, MaterialCatalog.WATER) == 616_356 && mass(contents, MaterialCatalog.SODIUM_CHLORIDE) == 117_000
                        && mass(contents, ElectrochemistryMaterials.SODIUM_CARBONATE) == 106_000
                        && source.totalMicrograms() == recovered.totalMicrograms() && source.elementalComposition().equals(recovered.elementalComposition()),
                        "Close all water, salt, sodium carbonate, calcium and gas from the original brine and measured inputs");
                for (int i = 0; i < 6; i++) h.assertTrue(reactor.getStackInSlot(i).isEmpty() && output.getStackInSlot(i).isEmpty(),
                        "No duplicate gas, mineral or liquid after collection");
                h.succeed();
            });
        });
    }
}
