package org.astratech.content.electrochemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.GasBatchPackets.Species;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlock;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.gametest.ElectrochemistryFixtures;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

import static org.astratech.content.electrochemistry.ElectrochemistryProcess.solutionContents;

/** Two full pulses on natural ticks. Only charcoal and the contents of a finite spring enter the plant. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamFlueCascadeGameTests {
    private static final BlockPos ENGINE = new BlockPos(1, 1, 1), CELL = ENGINE.east(2);
    private static final BlockPos MIXER = new BlockPos(6, 1, 0), SPRING = MIXER.south(), STILL = MIXER.south(2);
    private static final BlockPos SCALE = STILL.south(), DIGESTER = SCALE.west(), CONTACT = DIGESTER.west(3);
    private static final BlockPos ABSORBER = CONTACT.south(), REFLUX = ABSORBER.south(2), FILTER = REFLUX.east(2);

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 2500)
    public static void springAndHoodSupplyTwoWetPulsesWithActualSaltWaterSolidAndGasReturns(GameTestHelper h) {
        var run = new Run(h);
        run.start();
        run.cycle(1120, 1);
        run.cycle(1830, 2);
    }

    private static MaterialLedger read(ItemStack stack) {
        if (stack.isEmpty()) return MaterialLedger.EMPTY;
        return ThermalWaterPackets.isPacket(stack) ? ThermalWaterPackets.ledger(stack) : ElectrochemistryProcess.read(stack);
    }

    private static MaterialLedger only(MaterialLedger actual, MaterialIdentity id) {
        var part = MaterialLedger.EMPTY;
        for (var entry : actual.amountsMicrograms().entrySet()) {
            if (entry.getKey().identity().equals(id)) part = part.plus(MaterialLedger.of(entry.getKey(), entry.getValue()));
        }
        return part;
    }

    private record Cut(ItemStack dose, ItemStack coolant, ItemStack tail) { }

    private static final class Run {
        final GameTestHelper h;
        final MineralSpringBlockEntity spring;
        final WaterPurificationBlockEntity still;
        final ProcessScaleEntity scale;
        final SteamEngineBlockEntity engine;
        final List<NativePowerBlockEntity> generators = new ArrayList<>();
        final NativePowerBlockEntity cellDrive, scrubDrive, controlDrive, filterDrive, refluxDrive;
        final ElectrochemistryMachineBlockEntity mixer, cell, scrubber, absorber, digester, filter, reflux;
        final List<ItemStack> acidGas = new ArrayList<>();
        final ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        MaterialLedger source = read(charcoal), retained = MaterialLedger.EMPTY, brineWater, initialCoolant, initialExhaust;
        MaterialLedger activeBrine, carbonateWater, absorberWater, mother, charge;
        ItemStack fuel, boilerWater, water, cake, salt, extraSalt = ItemStack.EMPTY;
        ItemStack calcite, solvent, coolant, exhaust;
        MeteringProgram selected = MeteringProgram.ABSORBER;
        int draws, strokes;
        long springSolids;
        long heat;

        Run(GameTestHelper h) {
            this.h = h;
            h.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
            h.setBlock(STILL, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            h.setBlock(SCALE, MaterialBlocks.PROCESS_SCALE.get());
            h.setBlock(SCALE.above(), MaterialBlocks.PORTIONING_UNIT.get());
            spring = TestStackData.getBlockEntity(h, SPRING);
            still = TestStackData.getBlockEntity(h, STILL);
            scale = TestStackData.getBlockEntity(h, SCALE);
            mixer = station(MIXER, Stage.PREPARE_BRINE);
            cell = station(CELL, Stage.ELECTROLYZE);
            absorber = station(ABSORBER, Stage.SYNTHESIZE_AND_ABSORB);
            digester = column(DIGESTER, Stage.ACID_DIGEST_CALCITE);
            scrubber = column(CONTACT, Stage.ABSORB_CARBON_DIOXIDE);
            h.setBlock(CONTACT.above().west(), MaterialBlocks.CHEMICAL_MANIFOLD.get());
            h.setBlock(CONTACT.above().west(2), MaterialBlocks.FILTER_HOUSING.get());
            filter = column(FILTER, Stage.PRECIPITATE_CALCITE);
            reflux = column(REFLUX, Stage.CONCENTRATE_BRINE);
            h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState()
                    .setValue(SteamEngineBlock.FACING, Direction.EAST));
            for (Direction side : Direction.Plane.HORIZONTAL) h.setBlock(ENGINE.above().relative(side), ModContent.KILN_BRICKS.get());
            h.setBlock(ENGINE.above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            engine = TestStackData.getBlockEntity(h, ENGINE);
            generator(ENGINE.east(), Direction.EAST);
            cellDrive = hand(CELL, Direction.WEST);
            scrubDrive = hand(CONTACT, Direction.WEST);
            controlDrive = hand(ABSORBER, Direction.EAST);
            filterDrive = hand(FILTER, Direction.WEST);
            refluxDrive = hand(REFLUX, Direction.EAST);
            ElectrochemistryFixtures.filter(h, MIXER, Direction.WEST);
            ElectrochemistryFixtures.gasLines(h, CELL, Direction.NORTH, Direction.SOUTH);
        }

        ElectrochemistryMachineBlockEntity station(BlockPos pos, Stage stage) {
            h.setBlock(pos, ElectrochemistryMachineContent.block(stage));
            return TestStackData.getBlockEntity(h, pos);
        }

        ElectrochemistryMachineBlockEntity column(BlockPos pos, Stage stage) {
            h.setBlock(pos.below(), ModContent.KILN_BRICKS.get());
            h.setBlock(pos.above(), stage == Stage.PRECIPITATE_CALCITE ? MaterialBlocks.FILTER_HOUSING.get()
                    : MaterialBlocks.CHEMICAL_MANIFOLD.get());
            return station(pos, stage);
        }

        void generator(BlockPos pos, Direction out) {
            h.setBlock(pos, NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, out));
            generators.add(TestStackData.getBlockEntity(h, pos));
        }

        NativePowerBlockEntity hand(BlockPos target, Direction out) {
            var pos = target.relative(out.getOpposite(), 2);
            generator(pos.relative(out), out);
            h.setBlock(pos, NativePowerContent.HAND_DRIVE.get().defaultBlockState().setValue(NativePowerBlock.FACING, out));
            return TestStackData.getBlockEntity(h, pos);
        }

        void crank(NativePowerBlockEntity drive, int start, int count) {
            var operator = h.makeMockPlayer();
            operator.setPos(drive.getBlockPos().getCenter().add(0, 1, 0));
            for (int i = 0; i < count; i++) {
                h.runAfterDelay(start + i * 8, () -> {
                    int before = drive.storedWork();
                    h.assertTrue(drive.crank(operator) && drive.storedWork() == before + 4,
                            "Each paid crank must provide four untruncated work units at " + drive.getBlockPos());
                    strokes++;
                });
            }
        }

        IItemHandler port(ElectrochemistryMachineBlockEntity machine) {
            Direction face = switch (machine.stage()) {
                case ELECTROLYZE, PREPARE_BRINE -> Direction.UP;
                case SYNTHESIZE_AND_ABSORB, ACID_DIGEST_CALCITE -> Direction.SOUTH;
                case ABSORB_CARBON_DIOXIDE -> Direction.WEST;
                case PRECIPITATE_CALCITE, CONCENTRATE_BRINE -> Direction.NORTH;
            };
            h.assertTrue(h.getLevel().getBlockState(machine.getBlockPos().relative(face)).isAir(), "Obstructed " + machine.stage());
            var port = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), face);
            h.assertTrue(port != null, "Missing inventory capability on " + machine.stage());
            return port;
        }

        void put(IItemHandler inventory, int slot, ItemStack stack) {
            h.assertTrue(!stack.isEmpty() && inventory.getStackInSlot(slot).isEmpty() && inventory.isItemValid(slot, stack)
                    && inventory.insertItem(slot, stack.copy(), true).isEmpty() && inventory.getStackInSlot(slot).isEmpty()
                    && inventory.insertItem(slot, stack, false).isEmpty() && ItemStack.matches(inventory.getStackInSlot(slot), stack),
                    "One unchanged batch must enter port " + slot);
        }

        ItemStack take(IItemHandler inventory, int slot) {
            var preview = inventory.extractItem(slot, 1, true);
            var output = inventory.extractItem(slot, 1, false);
            h.assertTrue(!output.isEmpty() && ItemStack.matches(output, preview) && inventory.getStackInSlot(slot).isEmpty(),
                    "One complete output must leave port " + slot);
            return output;
        }

        ItemStack take(ElectrochemistryMachineBlockEntity machine, int slot, long mass) {
            var output = take(port(machine), slot);
            h.assertTrue(read(output).totalMicrograms() == mass, "Wrong dose from " + machine.stage() + " at " + slot);
            return output;
        }

        void start() {
            var coal = weigh(MeteringProgram.CHARCOAL_32, charcoal, ItemStack.EMPTY, 69_632_000);
            fuel = coal.dose();
            retained = read(coal.tail());
            draw();
            purify(1, 1);
            h.runAfterDelay(83, () -> {
                water = take(still.itemHandler(), 1);
                salt = take(still.itemHandler(), 2);
                cake = take(still.itemHandler(), 3);
                retained = retained.plus(read(take(still.itemHandler(), 4)));
                h.assertTrue(read(water).totalMicrograms() == 997_211_790 && still.inputMillibuckets() == 0,
                        "Recover one complete spring distillate");
                if (read(salt).totalMicrograms() < 234_000) draw();
            });
            purify(84, 2);
            h.runAfterDelay(89, () -> {
                var cut = weigh(MeteringProgram.BRINE, water, ItemStack.EMPTY, 666_000);
                brineWater = read(cut.dose());
                put(port(mixer), 1, cut.dose());
                water = cut.tail();
            });
            h.runAfterDelay(95, () -> {
                var cut = weigh(MeteringProgram.STEAM, water, ItemStack.EMPTY, 7_200_000);
                boilerWater = cut.dose();
                water = cut.tail();
            });
            h.runAfterDelay(101, () -> {
                var cut = weigh(MeteringProgram.ABSORBER, water, ItemStack.EMPTY, 166_356);
                solvent = cut.dose();
                coolant = cut.coolant();
                initialCoolant = read(coolant);
                retained = retained.plus(read(cut.tail()));
                h.assertTrue(initialCoolant.totalMicrograms() == 1_500_000 && read(cut.tail()).totalMicrograms() == 987_679_434,
                        "Account for both absorber water circuits and the remaining distillate");
            });
            h.runAfterDelay(107, () -> {
                var cut = weigh(MeteringProgram.CALCITE, cake, ItemStack.EMPTY, 100_000);
                calcite = cut.dose();
                retained = retained.plus(read(cut.tail()));
            });
            h.runAfterDelay(165, () -> {
                if (draws == 2) {
                    extraSalt = take(still.itemHandler(), 2);
                    for (int slot : List.of(1, 3, 4)) retained = retained.plus(read(take(still.itemHandler(), slot)));
                }
            });
            h.runAfterDelay(171, () -> {
                var cut = weigh(MeteringProgram.SALT, salt, extraSalt, 234_000);
                retained = retained.plus(read(cut.tail()));
                activeBrine = brineWater.plus(read(cut.dose()));
                put(port(mixer), 0, cut.dose());
            });
            h.runAfterDelay(180, this::startBoiler);
            h.runAfterDelay(1050, this::collectExhaust);
            crank(cellDrive, 1051, 8);
        }

        void draw() {
            int before = spring.remainingMillibuckets();
            var preview = spring.itemHandler().extractItem(0, 1, true);
            h.assertTrue(before == 64_000 - 1000 * draws && before == spring.remainingMillibuckets(), "Drawing preview spent reserve");
            var sample = spring.itemHandler().extractItem(0, 1, false);
            h.assertTrue(ItemStack.matches(preview, sample) && spring.remainingMillibuckets() == before - 1000,
                    "One real spring withdrawal per purification batch");
            var waterSample = WaterBatchPackets.require(sample).inputLedger();
            long solids = waterSample.totalMicrograms() - 998_208_000L;
            h.assertTrue((solids == 217_000L || solids == 434_000L || solids == 651_000L)
                    && (draws == 0 || solids == springSolids), "Each draw retains this spring's discrete assay");
            springSolids = solids;
            source = source.plus(waterSample);
            draws++;
            put(still.itemHandler(), 0, sample);
        }

        void purify(int at, int draw) {
            var operator = h.makeMockPlayer();
            operator.setPos(still.getBlockPos().getCenter().add(0, 1, 0));
            for (int i = 0; i < 20; i++) {
                int step = i;
                h.runAfterDelay(at + step * 4, () -> {
                    if (draws < draw) return;
                    h.assertTrue(still.progress() == step && still.energyStorage().getEnergyStored() == 0,
                            "Each spring cut costs twenty manual strokes");
                    still.manualWork(operator);
                });
            }
        }

        // The weakest spring supplies only 117 mg of salt per draw. Let the scale accumulate both actual packets.
        Cut weigh(MeteringProgram mode, ItemStack feed, ItemStack extra, long mass) {
            var expected = read(feed).plus(read(extra)).partition(mass);
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                player.setPos(scale.getBlockPos().getCenter().add(0, 0, 1));
                int clicks = Math.floorMod(mode.ordinal() - selected.ordinal(), MeteringProgram.values().length);
                for (int n = 0; n < clicks; n++) scale.select(player);
                selected = mode;
                put(scale.items(null), 0, feed);
                if (!extra.isEmpty()) {
                    h.assertTrue(scale.signal() == 3 && scale.items(null).insertItem(0, extra, false).isEmpty(),
                            "The two half charges of spring salt must meet on the scale");
                }
                h.assertTrue(!player.getAbilities().instabuild && scale.signal() == 15, "Insufficient feed for " + mode);
                scale.interact(player, ItemStack.EMPTY);
                var dose = take(scale.items(Direction.DOWN), 1);
                boolean split = mode == MeteringProgram.ABSORBER;
                var cold = split ? take(scale.items(Direction.EAST), 2) : ItemStack.EMPTY;
                var tail = scale.items(null).getStackInSlot(0);
                var rest = expected.remainder().partition(split ? 1_500_000 : 0);
                h.assertTrue(read(dose).equals(expected.portion()) && read(cold).equals(rest.portion())
                        && read(tail).equals(rest.remainder()), "Wrong complementary lots at " + mode);
                if (!tail.isEmpty()) {
                    player.setShiftKeyDown(true);
                    scale.interact(player, ItemStack.EMPTY);
                    var recovered = ItemStack.EMPTY;
                    for (int i = 0; i < player.getInventory().items.size(); i++) {
                        if (player.getInventory().getItem(i).isEmpty()) continue;
                        h.assertTrue(recovered.isEmpty(), "Only one scale tail may be collected");
                        recovered = player.getInventory().removeItemNoUpdate(i);
                    }
                    h.assertTrue(ItemStack.matches(tail, recovered) && scale.items(null).getStackInSlot(0).isEmpty(),
                            "The original tail must be retrievable by hand");
                    tail = recovered;
                }
                return new Cut(dose, cold, tail);
            }
        }

        void startBoiler() {
            var brine = take(mixer, 3, 900_000);
            h.assertTrue(solutionContents(read(brine), ElectrochemistryMaterials.PREPARED_BRINE).equals(activeBrine),
                    "Brine must contain the original spring salt and water lots");
            put(port(cell), 0, brine);
            charge = read(brine).plus(read(calcite)).plus(read(solvent)).plus(initialCoolant);
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                var pos = engine.getBlockPos();
                player.setPos(pos.getCenter().add(-2, 0, 0));
                player.setShiftKeyDown(true);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEVER));
                var hit = new BlockHitResult(pos.getCenter().add(-.5, 0, 0), Direction.WEST, pos, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                        .consumesAction() && engine.autoReturn() && engine.exhaustHood(), "Start the closed steam circuit");
            }
            put(engine.items(), 0, fuel);
            put(engine.items(), 1, boilerWater);
        }

        void collectExhaust() {
            h.assertTrue(engine.exhaustCharges() == 32 && engine.items().getStackInSlot(0).isEmpty()
                    && engine.storedWork() == 0 && engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                    && engine.items().getStackInSlot(4).isEmpty() && ItemStack.matches(engine.items().getStackInSlot(1), boilerWater)
                    && engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(32))
                    && engine.chemicalHeatMilliJoules() == 32 * 66_124_800L && engine.shaftWorkMilliJoules() == 32 * 560_000L
                    && engine.rejectedHeatMilliJoules() == 32 * (66_124_800L - 560_000L), "Thirty-two paid charges with all water returned");
            h.assertTrue(cell.temperatureMilliKelvin() == 353_150 && cell.progress() == 68 && stored(cell) == 0
                    && port(cell).getStackInSlot(3).isEmpty(), "Steam paid for preheat and exactly 68/100 reaction steps");
            exhaust = take(engine.items(), 2);
            initialExhaust = read(exhaust);
            var ash = read(take(engine.items(), 3));
            h.assertTrue(engine.exhaustCharges() == 0 && initialExhaust.totalMicrograms() == 802_816_000
                    && ash.totalMicrograms() == 5_120_000 && read(fuel).plus(engine.importedAirLedger()).elementalComposition()
                    .equals(ash.plus(initialExhaust).elementalComposition()), "Whole hood gas and complementary ash must close the burn");
            retained = retained.plus(ash);
        }

        int stored(ElectrochemistryMachineBlockEntity machine) {
            return machine.energyStorage().getEnergyStored();
        }

        void cycle(int start, int pass) {
            h.runAfterDelay(start, this::splitCell);
            // The first 120 FE scrub leaves two work units at the drive for the next 120 FE pass.
            crank(scrubDrive, start + 2, pass == 1 ? 3 : 2);
            if (pass == 1) crank(controlDrive, start + 5, 1);
            h.runAfterDelay(start + 110, this::digestAndCool);
            // Store the first half of the reflux work during cooling. The 1200 FE cap is never exceeded.
            crank(refluxDrive, start + 117, 26);
            h.runAfterDelay(start + 215, () -> precipitate(pass));
            crank(filterDrive, start + 225, 10);
            if (pass == 1) crank(cellDrive, start + 300, 25);
            h.runAfterDelay(start + 352, () -> concentrate(pass));
            crank(refluxDrive, start + 360, 26);
            h.runAfterDelay(start + 590, () -> recover(pass));
        }

        void splitCell() {
            h.assertTrue(stored(cell) == 0 && cell.temperatureMilliKelvin() == 353_150 && cell.progress() == 0,
                    "Each wet pulse must consume the exact remaining cell budget");
            var liquor = take(cell, 3, 795_356);
            var wetCl = take(cell, 4, 86_822);
            var wetH = take(cell, 5, 17_822);
            var chlorine = WetGasBatchPackets.require(wetCl, Species.CHLORINE);
            var hydrogen = WetGasBatchPackets.require(wetH, Species.HYDROGEN);
            var solution = solutionContents(read(liquor), ElectrochemistryMaterials.CELL_LIQUOR);
            carbonateWater = only(solution, MaterialCatalog.WATER);
            absorberWater = chlorine.waterLedger().plus(hydrogen.waterLedger()).plus(read(solvent));
            h.assertTrue(chlorine.gasMicrograms() == 71_000 && hydrogen.gasMicrograms() == 2_000
                    && carbonateWater.totalMicrograms() == 598_356 && absorberWater.totalMicrograms() == 198_000
                    && activeBrine.elementalComposition().equals(read(liquor).plus(read(wetCl)).plus(read(wetH)).elementalComposition()),
                    "One wet pulse must account for the liquid and both entrained water lots");
            put(port(absorber), 0, wetH);
            put(port(absorber), 1, wetCl);
            put(port(absorber), 2, solvent);
            put(port(absorber), 4, coolant);
            put(port(scrubber), 0, liquor);
            put(port(scrubber), 2, exhaust);
        }

        void digestAndCool() {
            var acid = take(absorber, 3, 271_000);
            var warm = take(absorber, 5, 1_500_000);
            var thermal = ThermalWaterPackets.require(warm);
            heat += thermal.heatAbsorbedMilliJoules();
            var solution = solutionContents(read(acid), ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION);
            h.assertTrue(thermal.sourceLedger().equals(initialCoolant) && thermal.heatAbsorbedMilliJoules() == 327_620
                    && only(solution, MaterialCatalog.WATER).equals(absorberWater), "No cooling water may enter the acid");
            put(port(digester), 0, acid);
            put(port(digester), 1, calcite);
            put(port(reflux), 0, warm);
        }

        void precipitate(int pass) {
            coolant = take(reflux, 4, 1_500_000);
            var calcium = take(digester, 3, 327_000);
            var sealed = take(digester, 4, 44_000);
            var carbonate = take(scrubber, 3, 839_356);
            exhaust = take(scrubber, 4, 802_816_000L - 44_000L * pass);
            var co2 = only(initialExhaust, MaterialCatalog.CARBON_DIOXIDE);
            var nitrogen = only(initialExhaust, MaterialDefinitions.pureElement("nitrogen"));
            var expectedGas = nitrogen.plus(co2.partition(44_000L * pass).remainder());
            h.assertTrue(nitrogen.totalMicrograms() == 566_272_000 && read(exhaust).equals(expectedGas)
                    && SteamFlueContactProcess.accepts(exhaust) && stored(scrubber) == 0
                    && scrubDrive.storedWork() == (pass == 1 ? 2 : 0), "Only the original CO2 vector may be depleted");
            h.assertTrue(GasBatchPackets.require(sealed, Species.CARBON_DIOXIDE).producer().equals(GasBatchPackets.CALCITE_ACID_DIGESTION)
                    && ThermalWaterPackets.requireColdWater(coolant).equals(initialCoolant),
                    "Retain the sealed acid offgas separately and recover the original coolant");
            acidGas.add(sealed);
            var a = solutionContents(read(calcium), ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION);
            var b = solutionContents(read(carbonate), ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR);
            var reactionWater = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 18_000);
            h.assertTrue(only(a, MaterialCatalog.WATER).equals(absorberWater.plus(reactionWater))
                    && only(b, MaterialCatalog.WATER).equals(carbonateWater.plus(reactionWater)),
                    "The two 18 mg reaction water increments must remain in their own columns");
            put(port(filter), 0, calcium);
            put(port(filter), 1, carbonate);
        }

        void concentrate(int pass) {
            calcite = take(filter, 3, 100_000);
            var dilute = take(filter, 4, 1_066_356);
            mother = solutionContents(read(dilute), ElectrochemistryMaterials.RETURN_BRINE);
            h.assertTrue(stored(filter) == 0 && stored(reflux) == 1168 + (pass - 1) * 16
                    && only(mother, MaterialCatalog.SODIUM_CHLORIDE).totalMicrograms() == 234_000
                    && only(mother, MaterialCatalog.WATER).totalMicrograms() == 832_356
                    && !port(cell).isItemValid(0, dilute) && ItemStack.matches(port(cell).insertItem(0, dilute, false), dilute)
                    && port(cell).getStackInSlot(0).isEmpty(), "The wet filtrate cannot bypass reflux");
            put(port(reflux), 0, dilute);
        }

        void recover(int pass) {
            var brine = take(reflux, 3, 900_000);
            solvent = take(reflux, 4, 166_356);
            activeBrine = solutionContents(read(brine), ElectrochemistryMaterials.PREPARED_BRINE);
            var next = read(brine).plus(read(calcite)).plus(read(solvent)).plus(read(coolant));
            h.assertTrue(stored(reflux) == 16 * pass && charge.totalMicrograms() == 2_666_356
                    && only(activeBrine, MaterialCatalog.SODIUM_CHLORIDE).equals(only(mother, MaterialCatalog.SODIUM_CHLORIDE))
                    && only(activeBrine, MaterialCatalog.WATER).totalMicrograms() == 666_000
                    && mother.elementalComposition().equals(activeBrine.plus(read(solvent)).elementalComposition())
                    && charge.elementalComposition().equals(next.elementalComposition()),
                    "All four returned streams must fund another batch without fresh spring water or calcite");
            if (pass == 1) {
                h.assertTrue(stored(cell) == 1200 && cellDrive.storedWork() == 0, "Second pulse fully funded by 25 cranks");
                put(port(cell), 0, brine);
            } else finish(next);
        }

        void finish(MaterialLedger returned) {
            int unusedWork = 0, unusedFe = 0;
            for (var drive : List.of(cellDrive, scrubDrive, controlDrive, filterDrive, refluxDrive)) unusedWork += drive.storedWork();
            for (var generator : generators) {
                h.assertTrue(generator.storedWork() == 0 && generator.storedEnergy() == 0, "Unsettled generator transfer");
            }
            for (var machine : List.of(mixer, cell, absorber, digester, scrubber, filter, reflux)) {
                h.assertTrue(!machine.quarantined() && machine.progress() == 0, "Incomplete process at " + machine.stage());
                var items = port(machine);
                for (int slot = 0; slot < items.getSlots(); slot++) {
                    h.assertTrue(items.getStackInSlot(slot).isEmpty(), "Stranded stock at " + machine.stage() + " port " + slot);
                }
                unusedFe += stored(machine);
            }
            h.assertTrue(strokes == 163 && controlDrive.storedWork() == 1 && unusedWork == 1 && stored(absorber) == 12
                    && unusedFe == 44 && (32 + strokes) * 48 == 9304 + unusedFe + 12 * unusedWork && heat == 655_240,
                    "Account for all steam and hand work, next control pulse, reflux reserve and rejected coolant heat");
            var allIn = source.plus(engine.importedAirLedger());
            var allOut = retained.plus(returned).plus(read(exhaust)).plus(read(engine.items().getStackInSlot(1)));
            for (var packet : acidGas) allOut = allOut.plus(read(packet));
            h.assertTrue(draws == (springSolids == 217_000L ? 2 : 1)
                    && allIn.totalMicrograms() == 408_000_000_000L + 32 * 23_072_000L
                    + draws * (998_208_000L + springSolids), "Check total independently against the spring assay and fuel");
            h.assertTrue(acidGas.size() == 2 && allIn.totalMicrograms() == allOut.totalMicrograms()
                    && allIn.elementalComposition().equals(allOut.elementalComposition())
                    && spring.remainingMillibuckets() == 64_000 - 1000 * draws && still.inputMillibuckets() == 0,
                    "Every spring, charcoal and air atom must remain in actual retained, returned or exported streams");
            System.out.println("STEAM_FLUE_CASCADE_PASS spring_mb=" + draws * 1000 + " solids_per_draw_ug=" + springSolids + " pulses=2 charges=32 cranks=" + strokes
                    + " paid_fe=9304 stored_fe=" + unusedFe + " stored_work=" + unusedWork + " coolant_heat_mj=" + heat
                    + " tail_ug=" + read(exhaust).totalMicrograms() + " sealed_co2_ug=88000 balanced_ug=" + allOut.totalMicrograms());
            h.succeed();
        }
    }
}
