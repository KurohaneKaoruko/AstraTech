package org.astratech.content.electrochemistry;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryConnections.Status;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity.Result;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.brine.BrineSeparationMaterials;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.registry.MaterialBlocks;

import static org.astratech.content.electrochemistry.ElectrochemistryMaterials.compoundLedger;

/** Exercise real fittings and controller ticks without changing the world clock or editing saved work. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class ElectrochemistryConnectionGameTests {
    private static final BlockPos UNIT = new BlockPos(3, 1, 3);

    private static ElectrochemistryMachineBlockEntity station(GameTestHelper h, BlockPos pos, Stage stage, Direction facing) {
        h.setBlock(pos, ElectrochemistryMachineContent.block(stage).defaultBlockState()
                .setValue(ElectrochemistryMachineBlock.FACING, facing));
        return TestStackData.getBlockEntity(h, pos);
    }

    private static void pipes(GameTestHelper h, BlockPos... positions) {
        for (BlockPos pos : positions) h.setBlock(pos, MaterialBlocks.CHEMICAL_MANIFOLD.get());
    }

    private static void clear(GameTestHelper h, BlockPos... positions) {
        for (BlockPos pos : positions) h.setBlock(pos, Blocks.AIR);
    }

    private static void expect(GameTestHelper h, ElectrochemistryMachineBlockEntity unit, Status expected) {
        Status actual = ElectrochemistryConnections.inspect(h.getLevel(), unit.getBlockPos(), unit.stage());
        h.assertTrue(actual == expected, unit.stage() + " expected " + expected + ", got " + actual);
    }

    private static CompoundTag state(ElectrochemistryMachineBlockEntity unit) {
        return unit.saveWithoutMetadata().getCompound(ElectrochemistryMachineBlockEntity.STATE_KEY);
    }

    private static void frozen(GameTestHelper h, ElectrochemistryMachineBlockEntity unit, CompoundTag before, Result fault) {
        var inputs = unit.items();
        var power = unit.energyStorage();
        unit.load(unit.saveWithFullMetadata());
        h.assertTrue(!unit.quarantined() && inputs.extractItem(0, 1, false).isEmpty()
                && power.receiveEnergy(48, false) == 0, "Reload must retire old leases and accept the original batch");
        unit.processTick();
        unit.processTick();
        h.assertTrue(unit.result() == fault && before.equals(state(unit)),
                "A broken connection must freeze the whole paid state, expected " + fault + ", got " + unit.result());
    }

    private static void feed(GameTestHelper h, ElectrochemistryMachineBlockEntity unit, int slot, ItemStack stack) {
        h.assertTrue(unit.items().insertItem(slot, stack.copy(), false).isEmpty()
                && ItemStack.matches(unit.items().getStackInSlot(slot), stack), "Insert actual feed in slot " + slot);
    }

    private static void supply(GameTestHelper h, ElectrochemistryMachineBlockEntity unit, int fe) {
        h.assertTrue(unit.energyStorage().receiveEnergy(fe, false) == fe, "Supply precisely " + fe + " FE");
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 40)
    public static void brineCommitWaitsForBentFilterAndKeepsCakeAndWater(GameTestHelper h) {
        var unit = station(h, UNIT, Stage.PREPARE_BRINE, Direction.WEST);
        var salt = ImpurityMaterials.create(BrineSeparationMaterials.crushedHalite(
                compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_000).plus(compoundLedger(MaterialCatalog.GYPSUM, 58_500))));
        var water = ImpurityMaterials.create(compoundLedger(MaterialCatalog.WATER, 866_000));
        var plan = ElectrochemistryProcess.prepareBrine(salt, water);
        feed(h, unit, 0, salt);
        feed(h, unit, 1, water);
        h.setBlock(UNIT.north().east(2), MaterialBlocks.FILTER_HOUSING.get());
        pipes(h, UNIT.east(), UNIT.east().north());
        expect(h, unit, Status.READY);
        unit.processTick();
        h.assertTrue(unit.progress() == 1 && unit.items().getStackInSlot(3).isEmpty(), "One reserved pulse before commit");
        var paid = state(unit);
        clear(h, UNIT.east().north());
        expect(h, unit, Status.NEEDS_SIDE_FILTER);
        h.runAfterDelay(5, () -> {
            frozen(h, unit, paid, Result.NEEDS_SIDE_FILTER);
            // Re-route through the opposite corner, keeping the remote filter in place.
            pipes(h, UNIT.east(2));
            expect(h, unit, Status.READY);
            unit.processTick();
            unit.processTick();
            h.assertTrue(unit.result() == Result.COMPLETED && unit.progress() == 0, "Resume the pending commit once");
        });
        h.runAfterDelay(12, () -> {
            clear(h, UNIT.east(2));
            h.assertTrue(unit.items().getStackInSlot(0).isEmpty()
                    && ItemStack.matches(unit.items().getStackInSlot(1), plan.remainders().get(1)), "Keep the actual excess water");
            for (int slot = 3; slot <= 4; slot++) {
                var down = unit.items(Direction.DOWN);
                h.assertTrue(ItemStack.matches(down.extractItem(slot, 1, false), plan.products().get(slot - 3))
                        && down.extractItem(slot, 1, false).isEmpty(), "Claim each exact product once, even after removing the line");
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 340)
    public static void coldCellPausesAtBlockedOutletBrokenLineAndFullyPaidCommit(GameTestHelper h) {
        var unit = station(h, UNIT, Stage.ELECTROLYZE, Direction.SOUTH);
        var salt = ImpurityMaterials.create(compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_000));
        var water = ImpurityMaterials.create(compoundLedger(MaterialCatalog.WATER, 666_000));
        var brine = ElectrochemistryProcess.prepareBrine(salt, water).product(Port.PREPARED_BRINE);
        var expected = ElectrochemistryProcess.electrolyze(brine, 353_150);
        feed(h, unit, 0, brine);
        pipes(h, UNIT.north(), UNIT.south());
        BlockPos vent = UNIT.north().above();
        h.setBlock(vent, Blocks.STONE);
        supply(h, unit, 48);
        var cold = state(unit);
        h.runAfterDelay(5, () -> {
            frozen(h, unit, cold, Result.BLOCKED_VENT);
            clear(h, vent);
            expect(h, unit, Status.READY);
        });
        // 16 x 48 FE in all, including the first stored pulse. Spend 720 FE to heat and 48 FE on four work ticks.
        for (int i = 1; i < 16; i++) h.runAfterDelay(5 + i * 5, () -> supply(h, unit, 48));
        class Checkpoints { CompoundTag four, hundred; }
        var paid = new Checkpoints();
        h.runAfterDelay(96, () -> {
            h.assertTrue(unit.progress() == 4 && unit.energyStorage().getEnergyStored() == 0
                    && unit.temperatureMilliKelvin() == 353_150, "Preheat and pay exactly four work steps");
            clear(h, UNIT.south());
            supply(h, unit, 48);
            paid.four = state(unit);
        });
        h.runAfterDelay(106, () -> {
            frozen(h, unit, paid.four, Result.NEEDS_GAS_LINES);
            h.assertTrue(ItemStack.matches(unit.items().getStackInSlot(0), brine), "Retain the original reserved solution");
            // Change an opposing pair into a right-angle pair. Cover an intermediate joint, not the new end.
            pipes(h, UNIT.west(), UNIT.west().south(), UNIT.west().south(2));
            h.setBlock(UNIT.west().above(), Blocks.STONE);
            expect(h, unit, Status.READY);
        });
        // 39 full pulses in all, then three individual work ticks, for 1,908 FE before the last payment.
        for (int i = 0; i < 22; i++) h.runAfterDelay(115 + i * 5, () -> supply(h, unit, 48));
        for (int i = 0; i < 3; i++) h.runAfterDelay(230 + i * 5, () -> supply(h, unit, 12));
        h.runAfterDelay(250, () -> {
            h.assertTrue(unit.progress() == 99 && unit.energyStorage().getEnergyStored() == 0, "One 12 FE step remaining");
            h.setBlock(vent, Blocks.STONE);
            supply(h, unit, 12);
        });
        h.runAfterDelay(256, () -> {
            h.assertTrue(unit.progress() == 99 && unit.energyStorage().getEnergyStored() == 12, "Do not spend through a blocked end");
            clear(h, vent);
            unit.processTick();
            h.assertTrue(unit.progress() == 100 && unit.energyStorage().getEnergyStored() == 0, "Final work step must precede commit");
            h.setBlock(vent, Blocks.STONE);
            paid.hundred = state(unit);
        });
        h.runAfterDelay(264, () -> {
            frozen(h, unit, paid.hundred, Result.BLOCKED_VENT);
            for (int slot = 3; slot <= 5; slot++) h.assertTrue(unit.items().getStackInSlot(slot).isEmpty(), "No partial outputs");
            clear(h, vent);
            unit.processTick();
            unit.processTick();
            h.assertTrue(unit.result() == Result.COMPLETED && unit.progress() == 0 && unit.items().getStackInSlot(0).isEmpty()
                    && unit.energyStorage().getEnergyStored() == 0, "Commit the fully paid wet batch without a second charge");
            for (int slot = 3; slot <= 5; slot++) {
                var down = unit.items(Direction.DOWN);
                h.assertTrue(ItemStack.matches(down.extractItem(slot, 1, false), expected.products().get(slot - 3))
                        && down.extractItem(slot, 1, false).isEmpty(), "Separate liquor and both original wet packets at port " + slot);
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void separateRotatedAndMirroredRunsRejectJoinsForksAndLongTails(GameTestHelper h) {
        var unit = station(h, UNIT, Stage.ELECTROLYZE, Direction.EAST);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos root = UNIT.relative(side);
            BlockPos second = UNIT.relative(side.getOpposite());
            pipes(h, root, second);
            expect(h, unit, Status.READY);
            for (Direction turn : new Direction[]{side.getClockWise(), side.getCounterClockWise()}) {
                BlockPos bend = root.relative(turn);
                BlockPos end = bend.relative(turn);
                pipes(h, bend, end);
                expect(h, unit, Status.READY);
                pipes(h, end.relative(side));
                expect(h, unit, Status.LINE_TOO_LONG);
                clear(h, end.relative(side));
                pipes(h, root.relative(side));
                expect(h, unit, Status.JOINED_LINES);
                clear(h, root.relative(side), end, bend);
            }
            clear(h, second);
            BlockPos corner = UNIT.relative(side.getClockWise());
            pipes(h, corner);
            expect(h, unit, Status.READY);
            pipes(h, corner.relative(side));
            expect(h, unit, Status.JOINED_LINES);
            clear(h, corner.relative(side), corner, root);
        }
        pipes(h, UNIT.north(), UNIT.south(), UNIT.east());
        expect(h, unit, Status.JOINED_LINES);
        clear(h, UNIT.east());
        h.setBlock(UNIT.north(2), MaterialBlocks.FILTER_HOUSING.get());
        expect(h, unit, Status.JOINED_LINES);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void rejectRemoteSharingAndKeepExistingColumnHeadsExclusive(GameTestHelper h) {
        var first = station(h, UNIT.west(2), Stage.ELECTROLYZE, Direction.NORTH);
        var second = station(h, UNIT.east(2), Stage.ELECTROLYZE, Direction.SOUTH);
        pipes(h, UNIT.west(3), UNIT.west(), UNIT, UNIT.east(), UNIT.east(3));
        expect(h, first, Status.SHARED_PART);
        expect(h, second, Status.SHARED_PART);
        clear(h, UNIT);
        expect(h, first, Status.READY);
        expect(h, second, Status.READY);
        station(h, UNIT.west().below(), Stage.ACID_DIGEST_CALCITE, Direction.NORTH);
        expect(h, first, Status.SHARED_PART);
        expect(h, second, Status.READY);
        var mixer = station(h, UNIT.above(2), Stage.PREPARE_BRINE, Direction.NORTH);
        h.setBlock(UNIT.above(2).south(), MaterialBlocks.FILTER_HOUSING.get());
        expect(h, mixer, Status.READY);
        station(h, UNIT.above().south(), Stage.PRECIPITATE_CALCITE, Direction.NORTH);
        expect(h, mixer, Status.SHARED_PART);
        clear(h, UNIT.above(2).south());
        h.setBlock(UNIT.above(2).east(), MaterialBlocks.FILTER_HOUSING.get());
        var neighbor = station(h, UNIT.above(2).east(2), Stage.PREPARE_BRINE, Direction.WEST);
        expect(h, neighbor, Status.SHARED_PART);
        expect(h, mixer, Status.SHARED_PART);
        h.succeed();
    }
}
