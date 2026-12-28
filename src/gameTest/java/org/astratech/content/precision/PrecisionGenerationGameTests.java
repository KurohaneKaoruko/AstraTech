package org.astratech.content.precision;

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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlock;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** Upstream lots come from recipe previews. Everything from the five cranks and boiler to the lamp ticks in-world. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrecisionGenerationGameTests {
    private static final BlockPos CRYSTAL = new BlockPos(3, 2, 2), PRINT = new BlockPos(3, 2, 4);
    private static final BlockPos ENGINE = PRINT.south(2), EYE = new BlockPos(6, 2, 3);
    private static final int TICKS = 1_930;

    @GameTest(template = "empty", batch = "precision_generation", timeoutTicks = TICKS + 80)
    public static void intermittentGenerationCarriesARealWaferIntoALightControlledCircuit(GameTestHelper h) {
        var line = new Line(h);
        line.checked(line::build);
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First live tick"))
                .thenExecuteFor(TICKS, () -> line.checked(line::tick))
                .thenExecute(() -> { try { line.finish(); } finally { line.players.close(); } }).thenSucceed();
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }

    private static final class Line {
        final GameTestHelper h;
        final GameTestPlayers players;
        final List<NativePowerBlockEntity> cranks = new ArrayList<>(), generators = new ArrayList<>();
        ServerPlayer operator;
        SteamEngineBlockEntity engine;
        PrecisionMachineEntity crystal, printer;
        IItemHandler cutIn, cutOut, printIn, printOut;
        ItemStack film, sulfate, mask, printed;
        MaterialLedger source = MaterialLedger.EMPTY, retained = MaterialLedger.EMPTY;
        MaterialLedger steamDose, expectedArray;
        int time, turns, charges, spent, darkCrystal, darkPrint, lightAt;
        long previousTick;

        Line(GameTestHelper helper) { h = helper; players = new GameTestPlayers(h); }

        void checked(Runnable action) {
            try { action.run(); }
            catch (RuntimeException | Error failure) { players.close(); throw failure; }
        }

        void build() {
            h.setBlock(CRYSTAL.south(), MaterialBlocks.FILTER_HOUSING.get());
            h.setBlock(CRYSTAL.below(), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            h.setBlock(CRYSTAL, PrecisionContent.CRYSTAL_PULLER.get().defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
            h.setBlock(PRINT.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(PRINT, PrecisionContent.CONTACT_ALIGNER.get().defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.SOUTH));
            crystal = TestStackData.getBlockEntity(h, CRYSTAL);
            printer = TestStackData.getBlockEntity(h, PRINT);
            cutIn = port(CRYSTAL, Direction.UP);
            cutOut = port(CRYSTAL, Direction.DOWN);
            printIn = port(PRINT, Direction.UP);
            printOut = port(PRINT, Direction.DOWN);
            for (var side : List.of(Direction.WEST, Direction.EAST, Direction.NORTH)) handLine(CRYSTAL, side);
            for (var side : List.of(Direction.WEST, Direction.EAST)) handLine(PRINT, side);
            generators.add(machine(PRINT.south(), NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.NORTH));
            h.setBlock(ENGINE.below(), Blocks.STONE);
            h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState().setValue(SteamEngineBlock.FACING, Direction.NORTH));
            engine = TestStackData.getBlockEntity(h, ENGINE);
            h.setBlock(EYE.below(), Blocks.STONE);
            h.setBlock(EYE, PrecisionContent.PHOTO_RELAY.get());
            h.setBlock(EYE.north(), Blocks.GLOWSTONE);
            h.setBlock(EYE.south(), Blocks.REDSTONE_LAMP);
            var stand = CRYSTAL.south().east();
            h.setBlock(stand.below(), Blocks.STONE);
            operator = players.create();
            var p = h.absolutePos(stand);
            operator.teleportTo(h.getLevel(), p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
            operator.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            prime();
            previousTick = h.getLevel().getGameTime();
            balancePower();
        }

        NativePowerBlockEntity machine(BlockPos at, Block block, Direction facing) {
            h.setBlock(at.below(), Blocks.STONE);
            h.setBlock(at, block.defaultBlockState().setValue(NativePowerBlock.FACING, facing));
            return TestStackData.getBlockEntity(h, at);
        }

        void handLine(BlockPos bench, Direction side) {
            cranks.add(machine(bench.relative(side, 2), NativePowerContent.HAND_DRIVE.get(), side.getOpposite()));
            generators.add(machine(bench.relative(side), NativePowerContent.MECHANICAL_GENERATOR.get(), side.getOpposite()));
        }

        IItemHandler port(BlockPos at, Direction side) {
            return TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(at), side);
        }

        void insert(IItemHandler port, int slot, ItemStack stack) {
            h.assertTrue(stack.getCount() == 1 && port.insertItem(slot, stack.copy(), true).isEmpty()
                    && port.getStackInSlot(slot).isEmpty() && port.insertItem(slot, stack.copy(), false).isEmpty()
                    && ItemStack.matches(port.getStackInSlot(slot), stack), "Deliver exactly one lot at inlet " + slot);
            stack.shrink(1);
        }

        ItemStack collect(IItemHandler port, int slot) {
            var preview = port.extractItem(slot, 1, true);
            var result = port.extractItem(slot, 1, false);
            h.assertTrue(!result.isEmpty() && ItemStack.matches(preview, result) && port.extractItem(slot, 1, false).isEmpty(),
                    "Collect once at outlet " + slot + " on tick " + time);
            return result;
        }

        ItemStack concentrate(String id) {
            var ore = MineralDeposits.deposits().stream().filter(d -> d.key().equals(id)).findFirst().orElseThrow().stack();
            source = source.plus(read(ore));
            var crushed = MineralProcessingContent.findRecipe(ore).orElseThrow().products();
            var sorted = MineralProcesses.sort(crushed.get(0)).products();
            retained = retained.plus(read(sorted.get(1)));
            return sorted.get(0);
        }

        // One ore supplies the glass and silicon. Water from the blue mineral feeds all three machines.
        void prime() {
            var quartz = GeologyContent.QUARTZ_ORE_ITEM.toStack();
            var charcoal = new ItemStack(Items.CHARCOAL);
            var copper = new ItemStack(Items.COPPER_INGOT);
            source = read(quartz).plus(read(charcoal).times(2)).plus(read(copper));
            var crushed = MineralProcessingContent.findRecipe(quartz).orElseThrow().products();
            var split = read(crushed.get(0)).partition(60_000_000L);
            var reduced = SiliconReductionProcess.prepare(ImpurityMaterials.create(split.portion()), charcoal).products();
            var glass = EngineeringComponentProcess.prepare(EngineeringComponentProcess.Mode.QUARTZ_GLASS,
                    ImpurityMaterials.create(split.remainder()), ItemStack.EMPTY, ItemStack.EMPTY, h.getLevel().registryAccess()).products();
            retained = read(crushed.get(1)).plus(read(glass.get(1)));
            for (int i = 1; i < reduced.size(); i++) retained = retained.plus(read(reduced.get(i)));
            var dried = MineralProcesses.react(concentrate("chalcanthite"), ItemStack.EMPTY).products();
            sulfate = dried.get(0);
            film = concentrate("rutile");
            var boiler = read(dried.get(1)).partition(SteamEngineProcess.WATER_PER_CHARGE);
            steamDose = boiler.portion();
            var rinse = boiler.remainder().partition(18_000_000L);
            insert(engine.items(), SteamEngineBlockEntity.FUEL, charcoal.copy());
            insert(engine.items(), SteamEngineBlockEntity.WATER, ImpurityMaterials.create(steamDose));
            insert(cutIn, 0, reduced.get(0));
            insert(cutIn, 1, ImpurityMaterials.create(rinse.portion()));
            insert(cutIn, 2, new ItemStack(PrecisionContent.EMPTY_CARRIER.get()));
            insert(printIn, 0, glass.get(0));
            insert(printIn, 1, copper);
            insert(printIn, 4, ImpurityMaterials.create(rinse.remainder()));
        }

        void tick() {
            ++time;
            h.assertTrue(h.getLevel().getGameTime() == ++previousTick, "Lost a live power sample at tick " + time);
            int cycle = (time - 1) / 8, phase = (time - 1) % 8;
            // Three sequential strokes per cycle with a 64-tick break. The other two drives pause between jobs.
            if (phase < 3 && cycle < 128 && (cycle < 24 || cycle >= 32)
                    || phase >= 3 && phase < 5 && (cycle < 40 || cycle >= 144 && cycle < 234)) {
                var drive = cranks.get(phase);
                h.assertTrue(drive.storedWork() == 0 && drive.crank(operator) && !drive.crank(operator)
                        && drive.storedWork() == 4, "One paid survival stroke on drive " + phase + " at tick " + time);
                ++turns;
            }
            if (!engine.items().getStackInSlot(SteamEngineBlockEntity.CONDENSATE).isEmpty()) recycle();
            if (!cutOut.getStackInSlot(6).isEmpty()) expose();
            if (mask != null && printed == null && !printOut.getStackInSlot(6).isEmpty()) install();
            if (crystal.status() == PrecisionMachineEntity.Status.POWER && crystal.progress() > 0 && cycle >= 25 && cycle < 32) {
                h.assertTrue(crystal.progress() == 108 && crystal.paid() == 3_456, "No drift during the planned power cut");
                ++darkCrystal;
            }
            if (mask != null && printer.status() == PrecisionMachineEntity.Status.POWER && cycle < 144) {
                h.assertTrue(printer.progress() == 40 && printer.paid() == 960, "Keep the partially deposited film during a blackout");
                ++darkPrint;
            }
            balancePower();
            if (lightAt > 0 && time == lightAt + 10) {
                checkSignal(false);
                h.setBlock(EYE.north(), Blocks.SEA_LANTERN);
            }
        }

        void recycle() {
            var water = collect(engine.items(), SteamEngineBlockEntity.CONDENSATE);
            var exhaust = collect(engine.items(), SteamEngineBlockEntity.FLUE);
            var ash = collect(engine.items(), SteamEngineBlockEntity.ASH);
            h.assertTrue(++charges <= 40 && read(water).equals(steamDose) && SteamEngineProcess.isFlue(exhaust)
                    && SteamEngineProcess.isAsh(ash), "Original boiler water, flue and ash on charge " + charges);
            retained = retained.plus(read(exhaust)).plus(read(ash));
            if (charges < 40) insert(engine.items(), SteamEngineBlockEntity.WATER, water);
            else retained = retained.plus(read(water)).plus(read(engine.items().getStackInSlot(SteamEngineBlockEntity.FUEL)));
        }

        void expose() {
            var mounted = collect(cutOut, 6);
            var substrate = CrystalProcess.requireSubstrate(mounted);
            retained = retained.plus(read(collect(cutOut, 7))).plus(read(collect(cutOut, 8)));
            mask = collect(printOut, 6);
            var anode = collect(printOut, 7);
            expectedArray = substrate.plus(read(film).partition(79_867).portion()).plus(read(anode).partition(64_000).portion());
            retained = retained.plus(read(collect(printOut, 8)));
            var rinse = collect(printOut, 9);
            spent = 17_280 + 4_800;
            h.assertTrue(charges == 40 && printer.energyStorage().getEnergyStored() == 960 && OpticsProcess.isMask(mask)
                    && substrate.totalMicrograms() == 20_000_000L, "Transfer one real wafer after the last steam stroke");
            insert(printIn, 0, mounted);
            insert(printIn, 1, mask.copy());
            insert(printIn, 2, film);
            insert(printIn, 3, sulfate);
            insert(printIn, 4, rinse);
            insert(printIn, 5, anode);
        }

        void install() {
            var array = collect(printOut, 6);
            h.assertTrue(ItemStack.matches(collect(printOut, 7), new ItemStack(PrecisionContent.EMPTY_CARRIER.get()))
                    && ItemStack.matches(collect(printOut, 8), mask), "Return the reusable holder and the original ruled mask");
            var bath = read(collect(printOut, 9));
            h.assertTrue(bath.totalMicrograms() == 80_000_000L, "Return the entire working bath");
            retained = retained.plus(bath).plus(OpticsProcess.maskLedger(mask));
            for (int i = 10; i <= 13; ++i) retained = retained.plus(read(collect(printOut, i)));
            var chip = OpticsProcess.arrayLedger(array);
            h.assertTrue(chip.totalMicrograms() == 20_143_867L && chip.equals(expectedArray),
                    "The array carries the measured silicon, film and copper");
            retained = retained.plus(chip);
            spent += 9_600;
            printed = array.copy();
            checkSignal(false);
            var pos = h.absolutePos(EYE);
            operator.setItemInHand(InteractionHand.MAIN_HAND, array);
            var hit = new BlockHitResult(pos.getCenter().add(-.5, 0, 0), Direction.WEST, pos, false);
            h.assertTrue(operator.gameMode.useItemOn(operator, h.getLevel(), array, InteractionHand.MAIN_HAND, hit).consumesAction()
                    && operator.getMainHandItem().isEmpty(), "Install the physical array once");
            checkSignal(true);
            lightAt = time;
            h.setBlock(EYE.north(), Blocks.STONE);
        }

        void checkSignal(boolean on) {
            h.assertTrue(h.getBlockState(EYE).getValue(PhotoRelayBlock.POWER) == (on ? 15 : 0)
                    && h.getBlockState(EYE.south()).getValue(BlockStateProperties.LIT) == on, "Light controls the rear lamp at tick " + time);
        }

        void balancePower() {
            long shafts = engine.shaftWorkMilliJoules() / SteamEngineProcess.SHAFT_PER_WORK_MJ;
            int stored = 0;
            for (var crank : cranks) stored += crank.storedWork() * 12;
            for (var generator : generators) stored += generator.storedWork() * 12 + generator.storedEnergy();
            for (var bench : List.of(crystal, printer)) stored += bench.energyStorage().getEnergyStored() + bench.paid();
            // A finished mask can wait in the blocked output until crystal growth catches up.
            if (mask == null && !printOut.getStackInSlot(6).isEmpty()) stored += 4_800;
            h.assertTrue(turns * 48L + shafts * 12 == stored + spent,
                    "Mechanical, electrical and paid work at tick " + time + " / " + (stored + spent) + " FE");
        }

        void finish() {
            h.assertTrue(printed != null && time >= lightAt + 16 && turns == 620 && charges == 40
                    && darkCrystal >= 48 && darkPrint >= 48 && spent == 31_680, "Both brownouts must recover with the exact energy budget");
            checkSignal(true);
            PhotoRelayEntity relay = TestStackData.getBlockEntity(h, EYE);
            h.assertTrue(ItemStack.matches(printed, relay.array()), "The powered lamp must use the actual printed array");
            for (var port : List.of(cutIn, cutOut, printIn, printOut)) for (int i = 0; i < port.getSlots(); ++i)
                h.assertTrue(port.getStackInSlot(i).isEmpty(), "No untracked input or repeated output in slot " + i);
            h.assertTrue(engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(40))
                    && engine.shaftWorkMilliJoules() == 160 * SteamEngineProcess.SHAFT_PER_WORK_MJ
                    && engine.chemicalHeatMilliJoules() == 160 * SteamEngineProcess.CHEMICAL_HEAT_PER_WORK_MJ
                    && engine.chemicalHeatMilliJoules() == engine.shaftWorkMilliJoules() + engine.rejectedHeatMilliJoules()
                    && engine.storedWork() == 0 && engine.internalWaterLedger().equals(MaterialLedger.EMPTY), "Steam heat and shaft ledger");
            var input = source.plus(engine.importedAirLedger());
            h.assertTrue(input.totalMicrograms() == retained.totalMicrograms() && input.elementalComposition().equals(retained.elementalComposition()),
                    "Every ore, tail, boiler stream, copper and silicon lot must be accounted for");
            System.out.println("PRECISION_GENERATION_PASS manual_FE=29760 steam_FE=1920 paid_FE=" + spent + " steam_charges=" + charges
                    + " crystal_outage=" + darkCrystal + " exposure_outage=" + darkPrint + " lamp=0,15,0,15 total_ug=" + retained.totalMicrograms());
        }
    }
}
