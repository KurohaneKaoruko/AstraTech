package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.GasBatchPackets.Species;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlock;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** One cold wet pulse. Natural world ticks, no external FE, intermediate products always come from real machines. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamElectrolysisGameTests {
    private static final BlockPos ENGINE = new BlockPos(2, 1, 2), GENERATOR = ENGINE.east(), CELL = ENGINE.east(2);
    private static final BlockPos MIXER = CELL.above(2), SCALE = new BlockPos(2, 1, 5), STILL = SCALE.east(2);
    private static final BlockPos STOP = ENGINE.north();
    private static final long HEAT = 66_124_800L, WORK = 560_000L;

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 1400)
    public static void fortyMeteredSteamChargesPowerOneColdWetCellAndShipEveryProduct(GameTestHelper h) {
        var run = new Run(h);
        run.distill();
        run.meterFuel();
        h.runAfterDelay(84, run::meterBrineWater);
        h.runAfterDelay(90, run::meterBoilerWater);
        h.runAfterDelay(96, run::meterSalt);
        h.runAfterDelay(136, run::startBoiler);
        h.runAfterDelay(520, () -> run.paid(15));
        h.runAfterDelay(1100, () -> run.pauseAt39(100));
    }

    private static MaterialLedger read(ItemStack stack) {
        return stack.isEmpty() ? MaterialLedger.EMPTY : MaterialStackPacking.readCanonicalStack(stack);
    }

    private record Cut(ItemStack dose, ItemStack rest) { }

    private static final class Run {
        final GameTestHelper h;
        final ProcessScaleEntity scale;
        final WaterPurificationBlockEntity still;
        final ElectrochemistryMachineBlockEntity cell, mixer;
        final NativePowerBlockEntity generator;
        final SteamEngineBlockEntity engine;
        final List<MaterialLedger> flue = new ArrayList<>(), ash = new ArrayList<>();
        final MaterialLedger charcoal = read(new ItemStack(Items.CHARCOAL));
        MaterialLedger sample, retained = MaterialLedger.EMPTY, brine, salt, solvent, lastFuel;
        ItemStack fuel, boilerWater, waterTail;

        Run(GameTestHelper h) {
            this.h = h;
            for (BlockPos pos : List.of(ENGINE, CELL)) {
                h.setBlock(pos.below().south(), Blocks.CHEST);
                h.setBlock(pos.below(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.SOUTH));
            }
            h.setBlock(CELL, ElectrochemistryMachineContent.block(Stage.ELECTROLYZE));
            h.setBlock(CELL.above(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
            h.setBlock(MIXER, ElectrochemistryMachineContent.block(Stage.PREPARE_BRINE));
            h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState()
                    .setValue(SteamEngineBlock.FACING, Direction.EAST));
            h.setBlock(GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState()
                    .setValue(NativePowerBlock.FACING, Direction.EAST));
            for (Direction side : Direction.Plane.HORIZONTAL) h.setBlock(ENGINE.above().relative(side), ModContent.KILN_BRICKS.get());
            h.setBlock(ENGINE.above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(ENGINE.above(3), Blocks.AIR);
            h.setBlock(SCALE.below(), Blocks.STONE);
            h.setBlock(SCALE, MaterialBlocks.PROCESS_SCALE.get());
            h.setBlock(SCALE.above(), MaterialBlocks.PORTIONING_UNIT.get());
            h.setBlock(STILL.below(), Blocks.STONE);
            h.setBlock(STILL, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            ElectrochemistryFixtures.filter(h, MIXER, Direction.EAST);
            ElectrochemistryFixtures.gasLines(h, CELL, Direction.NORTH, Direction.EAST);
            still = TestStackData.getBlockEntity(h, STILL);
            scale = TestStackData.getBlockEntity(h, SCALE);
            mixer = TestStackData.getBlockEntity(h, MIXER);
            cell = TestStackData.getBlockEntity(h, CELL);
            engine = TestStackData.getBlockEntity(h, ENGINE);
            generator = TestStackData.getBlockEntity(h, GENERATOR);
        }

        void distill() {
            var source = NaturalWaterProfiles.sampleVariant(2, 1000);
            sample = source.inputLedger();
            var packet = WaterBatchPackets.create(source);
            insert(still.itemHandler(), 0, packet);
            var player = h.makeMockPlayer();
            player.setPos(still.getBlockPos().getCenter().add(0, 0, 1));
            for (int i = 0; i < 20; i++) {
                int paid = i;
                h.runAfterDelay(1 + i * 4, () -> {
                    h.assertTrue(still.progress() == paid && still.energyStorage().getEnergyStored() == 0,
                            "Purifier must wait for each of the twenty manual strokes");
                    still.manualWork(player);
                });
            }
        }

        void insert(IItemHandler port, int slot, ItemStack item) {
            h.assertTrue(!item.isEmpty() && port.getStackInSlot(slot).isEmpty()
                    && port.insertItem(slot, item.copy(), true).isEmpty() && port.getStackInSlot(slot).isEmpty()
                    && port.insertItem(slot, item, false).isEmpty() && ItemStack.matches(item, port.getStackInSlot(slot)),
                    "Real feed must enter exactly once at " + slot);
        }

        void use(ServerPlayer player, BlockPos pos) {
            var absolute = h.absolutePos(pos);
            var hit = new BlockHitResult(Vec3.atCenterOf(absolute).add(0, 0, .5), Direction.SOUTH, absolute, false);
            h.assertTrue(h.getLevel().getBlockState(absolute).use(h.getLevel(), player, InteractionHand.MAIN_HAND, hit)
                    .consumesAction(), "Unrecognized scale interaction at " + pos);
        }

        Cut cut(int clicks, MeteringProgram mode, ItemStack feed, long ug) {
            var expected = read(feed).partition(ug);
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                player.setPos(scale.getBlockPos().getCenter().add(0, 0, 1));
                for (int i = 0; i < clicks; i++) use(player, SCALE.above());
                h.assertTrue(scale.saveWithoutMetadata().getCompound("ProcessScale").getString("Program").equals(mode.name()),
                        "Unexpected metering stop after " + clicks + " clicks, expected " + mode);
                player.setItemInHand(InteractionHand.MAIN_HAND, feed);
                use(player, SCALE);
                h.assertTrue(player.getMainHandItem().isEmpty() && scale.signal() == 15, "Load one actual scale feed " + mode);
                use(player, SCALE);
                var saved = scale.saveWithFullMetadata();
                var old = scale.items(Direction.DOWN);
                scale.load(saved.copy());
                h.assertTrue(scale.operational() && old.extractItem(1, 1, false).isEmpty()
                        && scale.saveWithoutMetadata().getCompound("ProcessScale").equals(saved.getCompound("ProcessScale")),
                        "Preserve the selected stop, dose and tail through a scale reload");
                var outlet = scale.items(Direction.DOWN);
                var preview = outlet.extractItem(1, 1, true);
                var dose = outlet.extractItem(1, 1, false);
                h.assertTrue(ItemStack.matches(preview, dose) && read(dose).equals(expected.portion())
                        && outlet.extractItem(1, 1, false).isEmpty(), "Wrong dose at " + mode);
                player.setShiftKeyDown(true);
                use(player, SCALE);
                ItemStack tail = ItemStack.EMPTY;
                for (int i = 0; i < player.getInventory().items.size(); i++) {
                    if (player.getInventory().getItem(i).isEmpty()) continue;
                    h.assertTrue(tail.isEmpty(), "Only the original complementary tail should be collected");
                    tail = player.getInventory().removeItemNoUpdate(i);
                }
                h.assertTrue(read(tail).equals(expected.remainder()) && scale.items(null).getStackInSlot(0).isEmpty(),
                        "Unrecognized or stranded metering tail " + mode);
                return new Cut(dose, tail);
            }
        }

        void meterFuel() {
            var batch = cut(19, MeteringProgram.CHARCOAL_40, new ItemStack(Items.CHARCOAL), 87_040_000L);
            fuel = batch.dose();
            retained = read(batch.rest());
            h.assertTrue(retained.totalMicrograms() == 407_912_960_000L && SteamEngineProcess.acceptsFuel(fuel),
                    "One calibrated charcoal leaves a usable complementary remainder");
        }

        void meterBrineWater() {
            var distilled = still.itemHandler().extractItem(1, 1, false);
            var cake = read(still.itemHandler().extractItem(3, 1, false));
            var residual = read(still.itemHandler().extractItem(4, 1, false));
            h.assertTrue(still.inputMillibuckets() == 0 && still.progress() == 0 && still.energyStorage().getEnergyStored() == 0
                    && read(distilled).totalMicrograms() == 997_211_790L && cake.totalMicrograms() == 300_000L
                    && residual.totalMicrograms() == 996_210L, "One spring packet must yield all four purification products");
            retained = retained.plus(cake).plus(residual);
            var batch = cut(2, MeteringProgram.BRINE, distilled, 666_000L);
            waterTail = batch.rest();
            solvent = read(batch.dose());
            insert(mixer.items(), 1, batch.dose());
        }

        void meterBoilerWater() {
            var batch = cut(1, MeteringProgram.STEAM, waterTail, 7_200_000L);
            boilerWater = batch.dose();
            retained = retained.plus(read(batch.rest()));
            h.assertTrue(read(batch.rest()).totalMicrograms() == 989_345_790L, "Retain the unmetered distillate");
        }

        void meterSalt() {
            var batch = cut(2, MeteringProgram.SALT, still.itemHandler().extractItem(2, 1, false), 234_000L);
            salt = read(batch.dose());
            retained = retained.plus(read(batch.rest()));
            h.assertTrue(read(batch.rest()).totalMicrograms() == 117_000L, "Retain unused spring salt");
            insert(mixer.items(), 0, batch.dose());
            brine = ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE, salt.plus(solvent));
        }

        void startBoiler() {
            paid(0);
            // Reference all forty complementary ash splits. Multiplying one default lot would lose rounding tails.
            var remaining = fuel.copy();
            for (int i = 0; i < 40; i++) {
                if (i == 39) lastFuel = read(remaining);
                var plan = SteamEngineProcess.prepare(remaining, boilerWater);
                h.assertTrue(plan != null && plan.internalWater().equals(read(boilerWater)) && plan.waterRemainder().isEmpty(),
                        "The metered stock must fund charge " + (i + 1));
                flue.add(read(plan.flue()));
                ash.add(read(plan.ash()));
                remaining = plan.fuelRemainder();
            }
            h.assertTrue(remaining.isEmpty() && lastFuel.totalMicrograms() == 2_176_000L, "Exactly forty complete charges");
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                var pos = engine.getBlockPos();
                player.setPos(pos.getCenter().add(-2, 0, 0));
                player.setShiftKeyDown(true);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEVER));
                var hit = new BlockHitResult(pos.getCenter().add(-.5, 0, 0), Direction.WEST, pos, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                        .consumesAction() && engine.autoReturn() && engine.exhaustHood(), "Enable the closed return valve");
            }
            insert(engine.items(), 0, fuel);
            insert(engine.items(), 1, boilerWater);
        }

        List<ItemStack> cargo(BlockPos machine) {
            HopperBlockEntity hopper = TestStackData.getBlockEntity(h, machine.below());
            ChestBlockEntity chest = TestStackData.getBlockEntity(h, machine.below().south());
            h.assertTrue(hopper.isEmpty() && h.getBlockState(machine.below()).getValue(HopperBlock.ENABLED),
                    "A real unlocked bottom hopper must have delivered the entire shipment");
            var cargo = new ArrayList<ItemStack>();
            for (int i = 0; i < chest.getContainerSize(); i++) {
                var stack = chest.getItem(i);
                if (stack.isEmpty()) continue;
                h.assertTrue(stack.getCount() == 1, "One non-stackable process packet per chest slot");
                cargo.add(stack);
            }
            return cargo;
        }

        void paid(int count) {
            var bottom = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, cell.getBlockPos(), Direction.DOWN);
            HopperBlockEntity intake = TestStackData.getBlockEntity(h, CELL.above());
            h.assertTrue(bottom != null && bottom.extractItem(0, 1, true).isEmpty() && bottom.extractItem(0, 1, false).isEmpty()
                    && intake.isEmpty() && cargo(CELL).isEmpty() && ElectrochemistryProcess.read(cell.items().getStackInSlot(0)).equals(brine)
                    && cell.energyStorage().getEnergyStored() == 0 && cell.temperatureMilliKelvin() == 293_150 + 4_000 * Math.min(count, 15)
                    && cell.progress() == 4 * Math.max(0, count - 15),
                    "The actual 900 mg brine must stay in the cold cell until 1,920 FE, paid=" + count * 48
                            + " FE, progress=" + cell.progress() + ", temperature=" + cell.temperatureMilliKelvin());
            for (int i = 0; i < 6; i++) {
                h.assertTrue(mixer.items().getStackInSlot(i).isEmpty(), "Nothing left in mixer " + i);
                if (i > 0) h.assertTrue(cell.items().getStackInSlot(i).isEmpty(), "Premature wet output " + i);
            }
            heat(count);
        }

        void heat(int count) {
            h.assertTrue(engine.chemicalHeatMilliJoules() == count * HEAT && engine.shaftWorkMilliJoules() == count * WORK
                    && engine.rejectedHeatMilliJoules() == count * (HEAT - WORK) && engine.storedWork() == 0
                    && engine.internalWaterLedger().equals(MaterialLedger.EMPTY) && engine.items().getStackInSlot(4).isEmpty()
                    && (count == 0 || ItemStack.matches(engine.items().getStackInSlot(1), boilerWater))
                    && engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(count))
                    && generator.storedEnergy() == 0 && generator.storedWork() == 0,
                    "Wrong heat, air, water or energy reserves after " + count + " steam charges");
        }

        static MaterialLedger sum(List<MaterialLedger> lots, int start, int end) {
            return lots.subList(start, end).stream().reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
        }

        void pauseAt39(int limit) {
            if (engine.chemicalHeatMilliJoules() < 39 * HEAT) {
                h.assertTrue(limit > 0, "The engine stalled before paying for charge 39");
                h.runAfterDelay(1, () -> pauseAt39(limit - 1));
                return;
            }
            h.assertTrue(engine.chemicalHeatMilliJoules() == 39 * HEAT, "Missed the thirty-ninth charge");
            h.setBlock(STOP, Blocks.REDSTONE_BLOCK);
            h.runAfterDelay(12, this::savePartialCell);
        }

        void savePartialCell() {
            paid(39);
            var partial = cargo(ENGINE).stream().map(SteamElectrolysisGameTests::read).toList();
            h.assertTrue(partial.size() == 2 && partial.contains(sum(flue, 0, 32)) && partial.contains(sum(ash, 0, 32))
                    && engine.exhaustCharges() == 7 && read(engine.items().getStackInSlot(0)).equals(lastFuel)
                    && read(engine.items().getStackInSlot(2)).equals(sum(flue, 32, 39))
                    && read(engine.items().getStackInSlot(3)).equals(sum(ash, 32, 39)),
                    "Exactly 32 charges in the chest, seven pending and one measured fuel tail");
            var old = cell.items();
            var state = cell.saveWithFullMetadata();
            cell.load(state.copy());
            h.assertTrue(!cell.quarantined() && old.extractItem(0, 1, false).isEmpty() && cell.saveWithFullMetadata().equals(state),
                    "The ninety-six paid reaction steps and exact brine survive reload");
            h.runAfterDelay(34, () -> {
                paid(39);
                h.setBlock(STOP, Blocks.AIR);
                h.runAfterDelay(96, this::finish);
            });
        }

        MaterialLedger exhaust() {
            var pending = new ArrayList<>(List.of(sum(flue, 0, 32), sum(ash, 0, 32), sum(flue, 32, 40), sum(ash, 32, 40)));
            var products = MaterialLedger.EMPTY;
            for (ItemStack shipment : cargo(ENGINE)) {
                MaterialLedger actual = read(shipment);
                h.assertTrue(pending.remove(actual), "Unexpected, split or repeated steam exhaust");
                products = products.plus(actual);
            }
            h.assertTrue(pending.isEmpty() && engine.exhaustCharges() == 0 && engine.progress() == 0
                    && engine.items().getStackInSlot(0).isEmpty() && engine.items().getStackInSlot(2).isEmpty()
                    && engine.items().getStackInSlot(3).isEmpty() && engine.importedAirLedger().totalMicrograms() == 922_880_000L
                    && sum(flue, 0, 40).totalMicrograms() == 1_003_520_000L && sum(ash, 0, 40).totalMicrograms() == 6_400_000L,
                    "The last eight charges must drain as two complete packets when fuel runs out");
            return products;
        }

        MaterialLedger products() {
            var shipped = cargo(CELL);
            h.assertTrue(shipped.size() == 3, "All three wet-cell outputs must reach the chest");
            // Slot-ordered Forge extraction: alkaline liquor, wet chlorine, wet hydrogen.
            var liquor = ElectrochemistryProcess.read(shipped.get(0));
            var chlorine = WetGasBatchPackets.require(shipped.get(1), Species.CHLORINE);
            var hydrogen = WetGasBatchPackets.require(shipped.get(2), Species.HYDROGEN);
            var chlorineWater = solvent.partition(36_000).remainder().partition(15_822);
            var hydrogenWater = chlorineWater.remainder().partition(15_822);
            var solution = ElectrochemistryMaterials.compoundLedger(ElectrochemistryMaterials.SODIUM_HYDROXIDE, 80_000)
                    .plus(salt.partition(117_000).remainder()).plus(hydrogenWater.remainder());
            var actual = liquor.plus(chlorine.ledger()).plus(hydrogen.ledger());
            h.assertTrue(liquor.totalMicrograms() == 795_356 && liquor.equals(ElectrochemistryMaterials.solution(
                            ElectrochemistryMaterials.CELL_LIQUOR, solution)) && chlorine.gasMicrograms() == 71_000
                    && hydrogen.gasMicrograms() == 2_000 && chlorine.waterLedger().equals(chlorineWater.portion())
                    && hydrogen.waterLedger().equals(hydrogenWater.portion()) && actual.totalMicrograms() == 900_000
                    && actual.elementalComposition().equals(brine.elementalComposition()),
                    "Liquid NaOH, unreacted salt, both gas species and their actual water must close the brine balance");
            return actual;
        }

        void finish() {
            heat(40);
            h.assertTrue(cell.temperatureMilliKelvin() == 353_150 && cell.energyStorage().getEnergyStored() == 0
                    && cell.progress() == 0 && !cell.quarantined(), "Exactly 720 FE preheat and 1,200 FE for one wet pulse");
            for (int i = 0; i < 6; i++) h.assertTrue(cell.items().getStackInSlot(i).isEmpty(), "Stranded cell stock " + i);
            var source = charcoal.plus(sample).plus(engine.importedAirLedger());
            var result = retained.plus(exhaust()).plus(products()).plus(read(engine.items().getStackInSlot(1)));
            h.assertTrue(source.totalMicrograms() == result.totalMicrograms()
                    && source.elementalComposition().equals(result.elementalComposition()),
                    "All charcoal, air and spring-water inputs must reappear in the two chests, returns and feed tails");
            System.out.println("STEAM_ELECTROLYSIS_PASS fuel_ug=87040000 boiler_ug=7200000 charges=40"
                    + " charged_FE=1920 wet_water_ug=31644 liquor_ug=795356 flue_ug=1003520000 ash_ug=6400000");
            h.succeed();
        }
    }
}
