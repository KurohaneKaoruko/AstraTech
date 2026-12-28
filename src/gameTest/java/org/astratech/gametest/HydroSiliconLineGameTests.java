package org.astratech.gametest;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.waterpower.WaterPowerContent;
import org.astratech.content.waterpower.WaterWheelBlock;
import org.astratech.content.waterpower.WaterWheelBlockEntity;
import org.astratech.content.waterpower.WaterWheelFlow;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** The first charge can run on the bank alone. The second also needs ongoing live generation. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class HydroSiliconLineGameTests {
    private static final BlockPos CRUSHER = new BlockPos(3, 2, 4);
    private static final BlockPos QUARTZ = new BlockPos(1, 2, 5);
    private static final BlockPos CARBON = new BlockPos(5, 2, 5);
    private static final BlockPos BANK = new BlockPos(3, 18, 3);
    private static final BlockPos FURNACE = BANK.south();
    private static final int TICKS = 3_000;

    @GameTest(template = "empty", batch = "hydro_silicon_line", timeoutTicks = TICKS + 80)
    public static void threeWaterfallsStoreAndPayTwoMeasuredSiliconCharges(GameTestHelper h) {
        var line = new Line(h);
        line.guarded(line::build);
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "Wait for the first live tick"))
                .thenExecuteFor(TICKS - 1, () -> line.guarded(line::sample))
                .thenExecute(() -> { try { line.sample(); line.finish(); } finally { line.close(); } }).thenSucceed();
    }

    private static final class Line {
        final GameTestHelper h;
        final Set<BlockPos> upper = new LinkedHashSet<>();
        final List<WaterWheelBlockEntity> wheels = new ArrayList<>();
        final List<NativePowerBlockEntity> generators = new ArrayList<>();
        final int[] angles = new int[3], pulses = new int[3], lastPulse = new int[3];
        final ItemStack ore = GeologyContent.QUARTZ_ORE_ITEM.toStack();
        final ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        final MaterialLedger feed = read(ore).plus(read(charcoal));
        final GameTestPlayers miners;
        ServerPlayer operator;
        NativePowerBlockEntity bank;
        SiliconFurnaceBlockEntity furnace;
        MaterialLedger kept = MaterialLedger.EMPTY;
        ItemStack firstDose;
        int tick, lastProgress, charges, stalls, paidTicks, precharge;
        long lastWorldTick;

        Line(GameTestHelper h) { this.h = h; miners = new GameTestPlayers(h); }

        void guarded(Runnable step) {
            try { step.run(); }
            catch (RuntimeException | Error failure) { close(); throw failure; }
        }

        void close() {
            miners.close();
            // The hydraulic deck is above the shared empty template. Clear only our verified air volume.
            for (var pos : upper) {
                var world = h.absolutePos(pos);
                h.getLevel().removeBlockEntity(world);
                h.getLevel().setBlock(world, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            upper.clear();
        }

        void build() {
            JawCrusherModuleGameTests.buildCrusher(h, CRUSHER, Direction.SOUTH);
            for (var scale : List.of(QUARTZ, CARBON)) {
                h.setBlock(scale.below(), Blocks.STONE);
                h.setBlock(scale, MaterialBlocks.PROCESS_SCALE.get());
                h.setBlock(scale.above(), MaterialBlocks.PORTIONING_UNIT.get());
            }
            h.setBlock(CRUSHER.south().below(), Blocks.STONE);
            operator = stand(miners);
            operator.setItemInHand(InteractionHand.OFF_HAND, FormingTools.FORMING_CRANK.toStack());
            operator.setItemInHand(InteractionHand.MAIN_HAND, ore);
            click(operator, CRUSHER);
            h.assertTrue(ore.isEmpty(), "The hand crusher must take the original ore");
            for (Direction axis : List.of(Direction.EAST, Direction.WEST, Direction.SOUTH)) channel(axis);
            bank = machine(BANK, NativePowerContent.POWER_BUFFER.get(), Direction.SOUTH);
            h.assertTrue(bank.storedEnergy() == 0, "Start with an empty accumulator");
            lastWorldTick = h.getLevel().getGameTime();
        }

        ServerPlayer stand(GameTestPlayers players) {
            var player = players.create();
            var feet = h.absolutePos(CRUSHER.south());
            player.teleportTo(h.getLevel(), feet.getX() + .5, feet.getY(), feet.getZ() + .5, 180, 30);
            return player;
        }

        void click(ServerPlayer player, BlockPos local) {
            var pos = h.absolutePos(local);
            var hit = new BlockHitResult(pos.getCenter(), Direction.SOUTH, pos, false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
                    hit).consumesAction(), "Survival use at " + local);
        }

        void reserve(BlockPos pos) {
            var world = h.absolutePos(pos);
            h.assertTrue(h.getLevel().hasChunkAt(world) && h.getLevel().getBlockState(world).is(Blocks.AIR)
                    && upper.add(pos.immutable()), "Isolated deck must start in loaded clear air at " + pos);
        }

        NativePowerBlockEntity machine(BlockPos pos, Block block, Direction axis) {
            reserve(pos);
            h.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, axis));
            return TestStackData.getBlockEntity(h, pos);
        }

        void channel(Direction axis) {
            var hub = BANK.relative(axis.getOpposite(), 6);
            var up = axis.getCounterClockWise();
            // Closed bed and spillway. Only the head spring is placed, all moving water is vanilla flow.
            for (int a = -1; a <= 1; a++) for (int u = -2; u <= 4; u++) for (int y = -2; y <= 2; y++) {
                if (a == 1 && u == 0 && y == 0) continue; // shaft
                var pos = hub.relative(axis, a).relative(up, u).above(y);
                reserve(pos);
                if (a != 0 || y == -2 || u == -2 || u == 4 || y == 2 && (u == 0 || u == 3)
                        || u == 2 && (y == 0 || y == 1)) h.setBlock(pos, Blocks.STONE);
            }
            h.setBlock(hub, WaterPowerContent.WATER_WHEEL.get().defaultBlockState().setValue(WaterWheelBlock.FACING, axis));
            wheels.add(TestStackData.getBlockEntity(h, hub));
            for (int a = 1; a <= 4; a++) machine(hub.relative(axis, a), NativePowerContent.NATIVE_SHAFT.get(), axis);
            generators.add(machine(hub.relative(axis, 5), NativePowerContent.MECHANICAL_GENERATOR.get(), axis));
            h.setBlock(hub.relative(up, 2).above(2), Blocks.WATER);
        }

        void connectFurnace() {
            precharge = bank.storedEnergy();
            h.assertTrue(precharge >= 12_800 && precharge < 16_000, "One full charge stored before attaching the load: " + precharge);
            for (int x = -1; x <= 1; x++) for (int z = 0; z <= 3; z++) for (int y = -1; y <= 1; y++) {
                var pos = FURNACE.offset(x, y, z);
                reserve(pos);
                if (x == 0 && y == 0 && z < 3) continue;
                h.setBlock(pos, x == 0 && y == 1 && z == 2 ? ChemistryContent.LIME_KILN_GAS_HOOD.get()
                        : MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            }
            h.setBlock(FURNACE, SiliconContent.FURNACE.get().defaultBlockState().setValue(SiliconFurnaceBlock.FACING, Direction.NORTH));
            furnace = TestStackData.getBlockEntity(h, FURNACE);
            h.assertTrue(furnace.inspection().formed() && furnace.energyStorage().getEnergyStored() == 0,
                    "Cold extended chamber collects gas over its far cell");
            load(FURNACE, 0, firstDose);
            load(FURNACE, 1, charcoal);
        }

        IItemHandler bins(BlockPos local, Direction side) {
            var port = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(local), side);
            h.assertTrue(port != null, "Registered item handler at " + local);
            return port;
        }

        void load(BlockPos local, int slot, ItemStack stack) {
            h.assertTrue(stack.getCount() == 1 && bins(local, Direction.UP).insertItem(slot, stack, false).isEmpty(),
                    "The actual recovered lot must enter " + local + " slot " + slot);
            stack.shrink(1);
        }

        ItemStack weigh(ServerPlayer player, BlockPos local, long mass) {
            var before = read(bins(local, Direction.EAST).getStackInSlot(0));
            click(player, local);
            var dose = bins(local, Direction.DOWN).extractItem(1, 1, false);
            var expected = before.partition(mass);
            h.assertTrue(read(dose).equals(expected.portion())
                    && read(bins(local, Direction.EAST).getStackInSlot(0)).equals(expected.remainder()),
                    "A hand stroke must split the actual lot and conserve its remainder at " + local);
            return dose;
        }

        void mill() {
            if (tick <= 25) click(operator, CRUSHER);
            int selection = tick - 25;
            int carbonSelection = selection - MeteringProgram.QUARTZ.ordinal();
            if (selection > 0 && carbonSelection <= 0) click(operator, QUARTZ.above());
            if (carbonSelection > 0 && carbonSelection <= MeteringProgram.CARBON.ordinal()) click(operator, CARBON.above());
            if (carbonSelection == MeteringProgram.CARBON.ordinal() + 1) {
                h.assertTrue(operator.getOffhandItem().is(FormingTools.FORMING_CRANK.get()), "Keep the reusable crank");
                var out = bins(CRUSHER, Direction.DOWN);
                var silica = out.extractItem(1, 1, false);
                kept = read(out.extractItem(2, 1, false));
                h.assertTrue(read(silica).totalMicrograms() == 2_120_000_000_000L
                        && kept.equals(SiliconReductionProcess.ledger(MaterialCatalog.CALCITE, 530_000_000_000L)),
                        "Hand cranking must retain the calcite fraction");
                load(QUARTZ, 0, silica);
                firstDose = weigh(operator, QUARTZ, 60_000_000L);
                miners.close();
                operator = null;
            }
        }

        void collect() {
            var items = bins(FURNACE, Direction.DOWN);
            var silicon = read(items.extractItem(2, 1, false));
            var gas = read(items.extractItem(3, 1, false));
            h.assertTrue(silicon.equals(SiliconReductionProcess.ledger(MaterialDefinitions.pureElement("silicon"), 28_000_000L))
                    && gas.equals(SiliconReductionProcess.ledger(SiliconContent.CARBON_MONOXIDE, 56_000_000L)),
                    "Each paid batch yields 28 g silicon and 56 g captured CO");
            kept = kept.plus(silicon).plus(gas);
            if (charges == 1) {
                var surplus = items.extractItem(4, 1, false);
                var ash = read(items.extractItem(5, 1, false));
                h.assertTrue(read(surplus).equals(SiliconReductionProcess.ledger(MaterialDefinitions.pureElement("carbon"),
                        377_976_000_000L)) && ash.equals(SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 30_000_000_000L)),
                        "Retain the surplus carbon and silica ash from the real charcoal lot");
                kept = kept.plus(ash);
                load(CARBON, 0, surplus);
            }
            for (int slot = 0; slot < items.getSlots(); slot++) h.assertTrue(items.getStackInSlot(slot).isEmpty(),
                    "Only one batch may commit, with no residual feed or duplicate products in slot " + slot);
            if (charges == 1) try (var group = new GameTestPlayers(h)) {
                var player = stand(group);
                load(FURNACE, 0, weigh(player, QUARTZ, 60_000_000L));
                load(FURNACE, 1, weigh(player, CARBON, 24_000_000L));
            }
        }

        void sample() {
            tick++;
            long now = h.getLevel().getGameTime();
            h.assertTrue(now == lastWorldTick + 1, "Missed or repeated game tick at sample " + tick);
            lastWorldTick = now;
            if (operator != null) mill();
            if (tick == 1_500) connectFurnace();
            int accounted = bank.storedEnergy(), emissions = 0;
            for (int i = 0; i < wheels.size(); i++) {
                var wheel = wheels.get(i);
                int angle = wheel.getBlockState().getValue(WaterWheelBlock.ROTATION);
                if (angle != angles[i]) {
                    h.assertTrue(angle == (angles[i] + 1) % 4 && (pulses[i] == 0 || tick - lastPulse[i] == 4),
                            "Each loaded wheel must turn exactly once per four world ticks");
                    angles[i] = angle;
                    lastPulse[i] = tick;
                    pulses[i]++;
                }
                h.assertTrue(tick < 55 || tick - lastPulse[i] < 4, "Water supply stopped at " + i + " on tick " + tick);
                if (tick == 55 || tick == TICKS) {
                    var flow = wheel.flowStatus();
                    h.assertTrue(flow == WaterWheelFlow.Status.READY && pulses[i] > 0,
                            "The natural channel must sustain wheel " + i + ", flow " + flow + ", pulses " + pulses[i]);
                }
                emissions += pulses[i];
                var generator = generators.get(i);
                accounted += generator.storedWork() * 12 + generator.storedEnergy();
            }
            if (furnace != null) {
                int progress = furnace.progress();
                if (furnace.result() == MaterialProcessRuntime.Result.COMPLETED) {
                    h.assertTrue(lastProgress == 400 && progress == 0 && charges < 2 && paidTicks == 400 * (charges + 1),
                            "Only fully heated batches can commit");
                    charges++;
                    collect();
                } else {
                    int step = progress - lastProgress;
                    h.assertTrue(step == 0 || step == 1, "No heat lost or double paid at tick " + tick);
                    paidTicks += step;
                    if (furnace.result() == MaterialProcessRuntime.Result.NEEDS_HEAT) {
                        h.assertTrue(charges == 1 && step == 0, "Only the second charge can wait for the next power pulse");
                        stalls++;
                    }
                }
                lastProgress = progress;
                accounted += furnace.energyStorage().getEnergyStored() + 32 * paidTicks;
            }
            h.assertTrue(emissions * 12 == accounted, "Hydraulic ledger at tick " + tick + ": " + emissions
                    + " wheel turns, " + accounted + " FE in stored work, electricity and heat");
        }

        void finish() {
            var q = read(bins(QUARTZ, Direction.EAST).getStackInSlot(0));
            var c = read(bins(CARBON, Direction.EAST).getStackInSlot(0));
            var all = kept.plus(q).plus(c);
            h.assertTrue(tick == TICKS && charges == 2 && paidTicks == 800 && stalls > 0 && lastProgress == 0,
                    "Finish two batches with 25,600 FE, including a genuine low-power wait and recovery");
            h.assertTrue(q.totalMicrograms() == 2_119_880_000_000L && c.totalMicrograms() == 377_952_000_000L
                    && all.totalMicrograms() == 3_058_000_000_000L && all.elementalComposition().equals(feed.elementalComposition())
                    && all.totalMicrograms() == feed.totalMicrograms(),
                    "Close both silicon batches, captured gas, calcite, fuel ash and measured tails against the ore and charcoal");
            int emitted = (pulses[0] + pulses[1] + pulses[2]) * 12;
            System.out.println("HYDRO_SILICON_PASS ticks=" + tick + " precharge_fe=" + precharge + " emitted_fe=" + emitted
                    + " heat_fe=" + 32 * paidTicks + " retained_fe=" + (emitted - 32 * paidTicks) + " stalls=" + stalls
                    + " Si_g=56 CO_g=112 total_ug=" + all.totalMicrograms());
        }
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
}
