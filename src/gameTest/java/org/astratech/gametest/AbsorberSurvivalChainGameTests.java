package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ControlledAbsorptionContent;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.GasBatchPackets.Species;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.gametest.WetElectrolysisSurvivalGameTests.CellProducts;
import org.astratech.gametest.WetElectrolysisSurvivalGameTests.Fabrication;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

import static org.astratech.content.electrochemistry.ElectrochemistryProcess.read;
import static org.astratech.gametest.WetElectrolysisSurvivalGameTests.*;

/** Keep the actual spring, mined salt, equipment and water lots through a second absorption. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class AbsorberSurvivalChainGameTests {
    private static final BlockPos ABSORBER = new BlockPos(5, 1, 1);
    private static final BlockPos SCALE = new BlockPos(5, 2, 0);
    private static final ItemStack EMPTY = ItemStack.EMPTY;

    @GameTest(template = "empty", batch = "absorber_survival", timeoutTicks = 720)
    public static void minedBrineAndMeasuredSpringWaterSurviveAbsorptionRecoveryAndReuse(GameTestHelper h) {
        runAbsorberChain(h, false);
    }

    @GameTest(template = "empty", batch = "quartz_glass_absorber_survival", timeoutTicks = 720)
    public static void recoveredQuartzMakesTheWorkingAbsorberWithoutVanillaGlass(GameTestHelper h) {
        runAbsorberChain(h, true);
    }

    private static void runAbsorberChain(GameTestHelper h, boolean recoveredQuartz) {
        runPhysicalCellChain(h, (station, first) -> {
            var absorber = buildAbsorber(h, recoveredQuartz);
            var condenser = column(h, 3, Stage.CONCENTRATE_BRINE);
            var water = station.items().extractItem(1, 1, false);
            var scale = scale(h, SCALE, 0, water);
            var solvent = scale.items(Direction.DOWN).extractItem(1, 1, false);
            var coolant = scale.items(Direction.EAST).extractItem(2, 1, false);
            var split = read(water).partition(166_356L);
            var cooling = split.remainder().partition(1_500_000L);
            h.assertTrue(read(solvent).equals(split.portion()) && read(coolant).equals(cooling.portion())
                            && read(scale.items(null).getStackInSlot(0)).equals(cooling.remainder()),
                    "The two water lines and scale balance must originate in the actual unused spring distillate");
            var acid = absorb(h, absorber, first, solvent, coolant);
            var cold = cool(h, condenser, absorber, read(coolant));
            var calcite = scale(h, new BlockPos(6, 2, 0), 5, new ItemStack(Items.CALCITE));
            var solid = calcite.items(Direction.DOWN).extractItem(1, 1, false);
            var initial = read(acid).plus(read(first.liquor())).plus(read(solid));
            var recovered = recover(h, condenser, acid, first.liquor(), solid);
            var cell = (ElectrochemistryMachineBlockEntity) org.astratech.gametest.TestStackData.getBlockEntity(h, CELL);
            feed(h, cell, 0, recovered.brine());
            complete(h, cell, 100, 1_200);
            var second = new CellProducts(take(cell, 3), take(cell, 4), take(cell, 5));
            var nextAcid = absorb(h, absorber, second, recovered.solvent(), cold);
            var nextCold = cool(h, condenser, absorber, read(coolant));
            var terminal = read(nextAcid).plus(read(second.liquor())).plus(read(recovered.calcite()));
            h.assertTrue(terminal.totalMicrograms() == 1_166_356L && terminal.elementalComposition().equals(initial.elementalComposition())
                            && read(nextCold).equals(read(coolant)) && read(scale.items(null).getStackInSlot(0)).equals(cooling.remainder()),
                    "The second absorber must operate on recovered liquid alone with the entire cooling charge returned");
            System.out.println("ABSORBER_CHAIN_PASS acid_ug=271000 HCl_ug=73000 water_ug=198000 coolant_ug=1500000"
                    + " spring_tail_ug=" + cooling.remainder().totalMicrograms() + " calcite_ug=100000 liquor_ug=795356"
                    + " pulses=2 absorber_fabrication_FE=" + (recoveredQuartz ? 29120 : 24000)
                    + " recovered_quartz=" + recoveredQuartz + " cell_FE=3120 absorption_FE=24 cooling_FE=160 recovery_FE=2880");
            h.succeed();
        });
    }

    private static ElectrochemistryMachineBlockEntity buildAbsorber(GameTestHelper h, boolean recoveredQuartz) {
        ComponentWorkstationBlockEntity factory = org.astratech.gametest.TestStackData.getBlockEntity(h, new BlockPos(6, 1, 1));
        var bill = new Fabrication();
        var vessel = ceramic(h, factory, bill, Mode.VESSEL_PRESS, Mode.VESSEL_FIRE, Mode.VESSEL_WATER,
                EngineeringComponentContent.GREEN_VESSEL.get(), EngineeringComponentContent.FIRED_VESSEL.get(),
                EngineeringComponentContent.CERAMIC_VESSEL.get(), 4);
        var left = gasPath(h, factory, bill);
        var right = gasPath(h, factory, bill);
        ItemStack blank;
        org.astratech.material.MaterialComposition glassSource;
        if (recoveredQuartz) {
            var mineral = QuartzGlassGameTests.recoverQuartz(h);
            glassSource = mineral.source().elementalComposition();
            bill.retained.addAll(mineral.retained());
            var melt = program(h, factory, bill, Mode.QUARTZ_GLASS, mineral.quartz(), EMPTY, EMPTY);
            blank = WetElectrolysisSurvivalGameTests.take(melt, EngineeringComponentContent.GLASS_BLANK.get());
            h.assertTrue(melt.size() == 1 && read(melt.get(0)).totalMicrograms() == 500_000_000_000L,
                    "Actual quartz melting retains the entire unneeded 500 kg mineral lot");
            bill.retained.addAll(melt);
        } else {
            var glass = new ItemStack(Items.GLASS);
            glassSource = MaterialProfiles.require(glass);
            blank = craft(h, "silica_glass_blank", EngineeringComponentContent.GLASS_BLANK.get(),
                    List.of(glass, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY));
        }
        var formed = program(h, factory, bill, Mode.COOLER_FORM, blank, EMPTY, EMPTY);
        var checkWater = ImpurityMaterials.create(EngineeringComponentMaterials.water(1_000_000_000L));
        var checked = program(h, factory, bill, Mode.COOLER_WATER,
                WetElectrolysisSurvivalGameTests.take(formed, EngineeringComponentContent.FORMED_COOLER.get()), EMPTY, checkWater);
        var cooler = WetElectrolysisSurvivalGameTests.take(checked, EngineeringComponentContent.GLASS_COOLER.get());
        h.assertTrue(formed.isEmpty() && checked.size() == 1 && ItemStack.matches(checked.get(0), checkWater),
                "The cooler must return the complete inspection water");
        bill.retained.addAll(checked);
        var core = craft(h, "controlled_absorber_core", ControlledAbsorptionContent.ABSORBER_CORE.get(),
                List.of(left, cooler, right, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY));
        var plate = EngineeringItems.IRON_PLATE.toStack();
        var wire = EngineeringItems.COPPER_WIRE.toStack();
        var body = craft(h, "hydrogen_chlorine_absorber", ElectrochemistryMachineContent.item(Stage.SYNTHESIZE_AND_ABSORB),
                List.of(plate, wire, plate, plate, vessel, plate, wire, core, EMPTY));
        var inputs = bill.source.plus(glassSource).plus(read(checkWater).elementalComposition())
                .plus(MaterialProfiles.require(plate).times(4)).plus(MaterialProfiles.require(wire).times(2));
        var output = MaterialProfiles.require(body);
        h.assertTrue(bill.fe == (recoveredQuartz ? 29_120 : 24_000) && output.totalMicrograms() == 7_380_000_000_000L
                        && !MaterialProfiles.isRefiningAllowed(body),
                "7,380 kg of actual stock makes a working absorber; mineral melting pays an additional 5120 FE");
        for (var retained : bill.retained) output = output.plus(read(retained).elementalComposition());
        h.assertTrue(inputs.equals(output), "Every fabrication input must be in the body or in a returned water lot");
        h.setBlock(ABSORBER.below(), Blocks.STONE);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var support = h.absolutePos(ABSORBER.below());
            player.setPos(support.getCenter().add(0, 1, 2));
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
            var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit);
            h.assertTrue(!player.getAbilities().instabuild && context.getClickedPos().equals(h.absolutePos(ABSORBER))
                            && ((BlockItem) body.getItem()).place(context).consumesAction() && body.isEmpty(),
                    "Place the assembled absorber from a survival hand");
        }
        return org.astratech.gametest.TestStackData.getBlockEntity(h, ABSORBER);
    }

    private static ItemStack gasPath(GameTestHelper h, ComponentWorkstationBlockEntity factory, Fabrication bill) {
        return ceramic(h, factory, bill, Mode.GAS_PATH_PRESS, Mode.GAS_PATH_FIRE, Mode.GAS_PATH_WATER,
                EngineeringComponentContent.GREEN_GAS_PATH.get(), EngineeringComponentContent.FIRED_GAS_PATH.get(),
                EngineeringComponentContent.CERAMIC_GAS_PATH.get(), 1);
    }

    private static ProcessScaleEntity scale(GameTestHelper h, BlockPos pos, int clicks, ItemStack input) {
        h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get());
        h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        ProcessScaleEntity scale = org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(scale.getBlockPos().getCenter().add(0, 0, 2));
            for (int i = 0; i < clicks; i++) scale.select(player);
            h.assertTrue(scale.items(null).insertItem(0, input, false).isEmpty() && scale.signal() == 15,
                    "The scale must be ready with the selected feed");
            scale.interact(player, EMPTY);
        }
        return scale;
    }

    private static ItemStack absorb(GameTestHelper h, ElectrochemistryMachineBlockEntity absorber,
                                    CellProducts cell, ItemStack solvent, ItemStack coolant) {
        var wetH = WetGasBatchPackets.require(cell.hydrogen(), Species.HYDROGEN);
        var wetCl = WetGasBatchPackets.require(cell.chlorine(), Species.CHLORINE);
        var acidWater = wetH.waterLedger().plus(wetCl.waterLedger()).plus(read(solvent));
        feed(h, absorber, 0, cell.hydrogen());
        feed(h, absorber, 1, cell.chlorine());
        feed(h, absorber, 2, solvent);
        feed(h, absorber, 4, coolant);
        complete(h, absorber, 100, 12);
        var acid = take(absorber, 3);
        var actual = ElectrochemistryProcess.solutionContents(read(acid), ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION);
        var hcl = ElectrochemistryMaterials.compoundLedger(ElectrochemistryMaterials.HYDROGEN_CHLORIDE, 73_000L);
        h.assertTrue(acidWater.totalMicrograms() == 198_000L && actual.equals(acidWater.plus(hcl))
                        && read(cell.liquor()).totalMicrograms() == 795_356L && read(solvent).totalMicrograms() == 166_356L,
                "Every carried water lot and the measured solvent must survive inside the actual acid");
        var port = new BlockPos(0, 2, 2);
        h.setBlock(port, SiliconContent.FURNACE.get());
        SiliconFurnaceBlockEntity silicon = org.astratech.gametest.TestStackData.getBlockEntity(h, port);
        var saved = acid.copy();
        h.assertTrue(ItemStack.matches(silicon.items().insertItem(1, acid, false), saved) && ItemStack.matches(acid, saved)
                        && silicon.items().getStackInSlot(1).isEmpty(), "Aqueous acid must remain available for recovery");
        return acid;
    }

    private static ItemStack cool(GameTestHelper h, ElectrochemistryMachineBlockEntity condenser,
                                  ElectrochemistryMachineBlockEntity absorber, MaterialLedger expected) {
        var warm = take(absorber, 5);
        h.assertTrue(ThermalWaterPackets.require(warm).sourceLedger().equals(expected), "Coolant crossed into the acid");
        feed(h, condenser, 0, warm);
        complete(h, condenser, 80, 80);
        var cold = take(condenser, 4);
        h.assertTrue(read(cold).equals(expected) && condenser.items().getStackInSlot(3).isEmpty(), "Return the same water once");
        return cold;
    }

    private record Recovered(ItemStack brine, ItemStack solvent, ItemStack calcite) { }

    private static Recovered recover(GameTestHelper h, ElectrochemistryMachineBlockEntity condenser,
                                     ItemStack acid, ItemStack liquor, ItemStack solid) {
        var digestion = column(h, 0, Stage.ACID_DIGEST_CALCITE);
        var carbonator = column(h, 1, Stage.ABSORB_CARBON_DIOXIDE);
        var filter = column(h, 2, Stage.PRECIPITATE_CALCITE);
        feed(h, digestion, 0, acid);
        feed(h, digestion, 1, solid);
        complete(h, digestion, 100, 0);
        feed(h, carbonator, 0, liquor);
        feed(h, carbonator, 1, take(digestion, 4));
        complete(h, carbonator, 100, 0);
        feed(h, filter, 0, take(digestion, 3));
        feed(h, filter, 1, take(carbonator, 3));
        complete(h, filter, 120, 480);
        feed(h, condenser, 0, take(filter, 4));
        complete(h, condenser, 200, 2_400);
        var recovered = new Recovered(take(condenser, 3), take(condenser, 4), take(filter, 3));
        h.assertTrue(read(recovered.brine()).totalMicrograms() == 900_000L && read(recovered.solvent()).totalMicrograms() == 166_356L
                        && read(recovered.calcite()).totalMicrograms() == 100_000L,
                "Recover all salt solution, calcite and solvent before the second pulse");
        return recovered;
    }

    private static ElectrochemistryMachineBlockEntity column(GameTestHelper h, int x, Stage stage) {
        var pos = new BlockPos(x, 1, 0);
        h.setBlock(pos.below(), ModContent.KILN_BRICKS.get());
        h.setBlock(pos, ElectrochemistryMachineContent.block(stage));
        h.setBlock(pos.above(), stage == Stage.PRECIPITATE_CALCITE ? MaterialBlocks.FILTER_HOUSING.get()
                : MaterialBlocks.CHEMICAL_MANIFOLD.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
    }

    private static ItemStack take(ElectrochemistryMachineBlockEntity machine, int slot) {
        var stack = machine.items().extractItem(slot, 1, false);
        if (stack.isEmpty()) throw new IllegalStateException("Missing " + machine.stage() + " output " + slot);
        return stack;
    }

    private static void feed(GameTestHelper h, ElectrochemistryMachineBlockEntity machine, int slot, ItemStack product) {
        h.assertTrue(!product.isEmpty() && machine.items().insertItem(slot, product, false).isEmpty(),
                "Transfer the preceding output to " + machine.stage() + " slot " + slot);
    }

    private static void complete(GameTestHelper h, ElectrochemistryMachineBlockEntity machine, int ticks, int budget) {
        int supplied = 0;
        for (int step = 0; step <= ticks; step++) {
            advance(h);
            if (step < ticks) supplied += machine.energyStorage().receiveEnergy(budget - supplied, false);
            machine.processTick();
        }
        h.assertTrue(machine.result() == ElectrochemistryMachineBlockEntity.Result.COMPLETED && machine.progress() == 0
                        && supplied == budget && machine.energyStorage().getEnergyStored() == 0,
                machine.stage() + " charged " + supplied + " FE and ended with " + machine.result());
    }
}
