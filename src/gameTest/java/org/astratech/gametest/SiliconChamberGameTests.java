package org.astratech.gametest;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingStructure.Failure;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.silicon.SiliconFurnaceStructure;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** Physical chambers, not generated from the detector's traversal or example pattern. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SiliconChamberGameTests {
    private static final BlockPos CENTER = new BlockPos(3, 2, 3);
    private static final int COST = SiliconReductionProcess.DURATION * SiliconReductionProcess.FE_PER_TICK;
    private static Block lining() { return MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get(); }
    private static Block hood() { return ChemistryContent.LIME_KILN_GAS_HOOD.get(); }

    private static SiliconFurnaceBlockEntity build(GameTestHelper h, BlockPos controller, Direction front,
                                                  List<BlockPos> cells, BlockPos capture) {
        Set<BlockPos> volume = new LinkedHashSet<>();
        for (BlockPos cell : cells) {
            for (BlockPos p : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
                volume.add(p.immutable());
            }
        }
        for (BlockPos pos : volume) {
            h.assertTrue(pos.getX() >= 0 && pos.getX() <= 6 && pos.getZ() >= 0 && pos.getZ() <= 6
                    && pos.getY() >= 0 && pos.getY() <= 4, "Keep test cells inside the empty template");
            if (!pos.equals(controller)) h.setBlock(pos, cells.contains(pos) ? Blocks.AIR
                    : pos.equals(capture.above()) ? hood() : lining());
        }
        h.setBlock(controller, SiliconContent.FURNACE.get().defaultBlockState().setValue(SiliconFurnaceBlock.FACING, front));
        return TestStackData.getBlockEntity(h, controller);
    }

    private static void fault(GameTestHelper h, SiliconFurnaceBlockEntity furnace, BlockPos local) {
        var inspection = furnace.inspection();
        h.assertTrue(inspection.failure() == Failure.MISSING_COMPONENT && inspection.position().equals(h.absolutePos(local)),
                "Expected a fault at " + local + ", observed " + inspection);
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void originalCubeRequiresAllTwentyFourRatedBlocksAndActualAir(GameTestHelper h) {
        for (Direction front : Direction.Plane.HORIZONTAL) {
            BlockPos body = CENTER.relative(front);
            var furnace = build(h, body, front, List.of(CENTER), CENTER);
            h.assertTrue(furnace.inspection().formed(), "Original cube facing " + front);
            int count = 0;
            for (BlockPos it : BlockPos.betweenClosed(CENTER.offset(-1, -1, -1), CENTER.offset(1, 1, 1))) {
                BlockPos p = it.immutable();
                if (!h.getBlockState(p).is(lining())) continue;
                count++;
                h.setBlock(p, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
                fault(h, furnace, p);
                h.setBlock(p, lining());
            }
            h.assertTrue(count == 24 && furnace.inspection().formed(), "Keep every edge and corner at the required rating");
            h.setBlock(CENTER, Blocks.GLASS);
            fault(h, furnace, CENTER);
            h.setBlock(CENTER, Blocks.WATER);
            fault(h, furnace, CENTER);
            h.setBlock(CENTER, Blocks.CAVE_AIR);
            h.assertTrue(furnace.inspection().formed(), "Accept an actual air state");
            h.assertTrue(SiliconFurnaceStructure.inspect(h.getLevel(), furnace.getBlockPos(), front.getOpposite()).failure()
                    == Failure.INVALID_CONTROLLER, "Do not inspect through the controller face");
            h.getLevel().removeBlockEntity(furnace.getBlockPos());
            h.setBlock(body, lining());
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void extendedChamberRequiresOneConnectedHoodAndACompleteEnvelope(GameTestHelper h) {
        var body = new BlockPos(1, 2, 3);
        var end = body.east(4);
        var furnace = build(h, body, Direction.WEST, List.of(body.east(), body.east(2), body.east(3), end), end);
        h.assertTrue(furnace.inspection().formed(), "The far end of a horizontal run can collect the gas");
        h.setBlock(body.east(2), lining());
        h.assertTrue(!furnace.inspection().formed(), "A cap beyond a solid divider cannot collect this chamber's gas");
        h.setBlock(body.east(2), Blocks.AIR);
        h.setBlock(end.above(), Blocks.AIR);
        fault(h, furnace, end.above());
        h.setBlock(end.above(), hood());
        h.setBlock(body.east().above(), hood());
        h.assertTrue(!furnace.inspection().formed(), "A second hood cannot claim the same product");
        h.setBlock(body.east().above(), lining());
        h.setBlock(end.above().north(), hood());
        fault(h, furnace, end.above().north());
        h.setBlock(end.above().north(), lining());
        for (var p : List.of(end.south(), end.below(), end.above().east().south(), body.above(), body.north())) {
            h.setBlock(p, Blocks.AIR);
            fault(h, furnace, p);
            h.setBlock(p, lining());
        }
        h.assertTrue(furnace.inspection().formed(), "Repair side, floor, roof, controller surround and outer corner");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void onlyFaceConnectedAirCountsAndTheTenthCellCannotJoin(GameTestHelper h) {
        var start = CENTER.north().west();
        var body = start.north();
        var disconnected = build(h, body, Direction.NORTH, List.of(start, CENTER), CENTER);
        h.assertTrue(!disconnected.inspection().formed(), "Diagonal contact is not a gas path");
        h.setBlock(start.east(), Blocks.AIR);
        h.assertTrue(!disconnected.inspection().formed(), "Opening a bend without its outer lining is still unsafe");
        var elbow = build(h, body, Direction.NORTH, List.of(start, start.east(), CENTER), CENTER);
        h.assertTrue(elbow.inspection().formed(), "Enclosing the 90 degree bend connects the hood");
        h.setBlock(body.east(), Blocks.AIR);
        h.assertTrue(!elbow.inspection().formed(), "The chamber must not wrap onto a second controller face");
        h.setBlock(body.east(), lining());
        h.setBlock(start.above(), Blocks.AIR);
        fault(h, elbow, start.above());
        h.setBlock(start.above(), lining());
        var cells = new ArrayList<BlockPos>();
        for (int x = 2; x <= 4; x++) for (int z = 2; z <= 4; z++) cells.add(new BlockPos(x, 2, z));
        var tenth = CENTER.east(2).south();
        cells.add(tenth);
        var wide = build(h, body, Direction.NORTH, cells, CENTER.south().east());
        h.assertTrue(!wide.inspection().formed(), "Even a fully sealed tenth chamber cell exceeds the supported size");
        h.setBlock(tenth, lining());
        h.assertTrue(wide.inspection().formed(), "Nine horizontally connected cells and an offset hood are valid");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void adjacentFurnacesMayShareSolidLiningButNeverAChamber(GameTestHelper h) {
        var west = CENTER.west();
        var east = CENTER.east();
        var a = build(h, west.north(), Direction.NORTH, List.of(west), west);
        var b = build(h, east.north(), Direction.NORTH, List.of(east), east);
        h.assertTrue(a.inspection().formed() && b.inspection().formed(), "Independent sealed chambers share an intact wall");
        h.setBlock(CENTER, Blocks.AIR);
        h.assertTrue(!a.inspection().formed() && !b.inspection().formed(), "Do not merge the two collection spaces");
        h.setBlock(east.above(), lining());
        h.assertTrue(!a.inspection().formed() && !b.inspection().formed(), "One hood cannot serve two controllers");
        h.setBlock(CENTER, lining());
        h.assertTrue(a.inspection().formed() && !b.inspection().formed(), "A closed bulkhead isolates a hood fault");
        h.setBlock(east.above(), hood());
        h.assertTrue(a.inspection().formed() && b.inspection().formed(), "Both independent chambers recover");
        h.succeed();
    }

    private static MaterialLedger lot(MaterialIdentity id, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(id, mass), mass);
    }

    private static void charge(GameTestHelper h, SiliconFurnaceBlockEntity furnace) {
        var silica = ImpurityMaterials.create(lot(MaterialCatalog.QUARTZ, 60_000_007));
        var carbon = ImpurityMaterials.create(lot(MaterialDefinitions.pureElement("carbon"), 24_000_009));
        h.assertTrue(furnace.items().insertItem(0, silica, false).isEmpty()
                && furnace.items().insertItem(1, carbon, false).isEmpty(), "Insert real quartz and carbon with their exact tails");
        for (int left = COST; left > 0;) {
            int paid = furnace.energyStorage().receiveEnergy(left, false);
            h.assertTrue(paid > 0 && paid <= 512, "Respect the live transfer limit");
            left -= paid;
        }
    }

    private static void completed(GameTestHelper h, SiliconFurnaceBlockEntity furnace) {
        var silica = lot(MaterialCatalog.QUARTZ, 60_000_007);
        var carbon = lot(MaterialDefinitions.pureElement("carbon"), 24_000_009);
        var expected = lot(MaterialDefinitions.pureElement("silicon"), 28_000_000)
                .plus(lot(SiliconContent.CARBON_MONOXIDE, 56_000_000))
                .plus(silica.partition(60_000_000).remainder()).plus(carbon.partition(24_000_000).remainder());
        var outputs = MaterialLedger.EMPTY;
        for (int i = 2; i < furnace.items().getSlots(); i++) {
            var stack = furnace.items().extractItem(i, 64, false);
            if (!stack.isEmpty()) outputs = outputs.plus(MaterialStackPacking.readCanonicalStack(stack));
        }
        h.assertTrue(furnace.items().getStackInSlot(0).isEmpty() && furnace.items().getStackInSlot(1).isEmpty()
                && furnace.energyStorage().getEnergyStored() == 0 && furnace.progress() == 0 && outputs.equals(expected)
                && outputs.elementalComposition().equals(silica.plus(carbon).elementalComposition()),
                "Exactly 12800 FE must cover a complete silicon batch with captured CO and both original tails");
    }

    private static SiliconFurnaceBlockEntity reloadBroken(GameTestHelper h, SiliconFurnaceBlockEntity old) {
        var saved = old.saveWithFullMetadata();
        var replacement = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        h.assertTrue(replacement instanceof SiliconFurnaceBlockEntity, "A broken chamber must still load the original reservation");
        var furnace = (SiliconFurnaceBlockEntity) replacement;
        h.getLevel().removeBlockEntity(old.getBlockPos());
        h.getLevel().setBlockEntity(furnace);
        h.assertTrue(!furnace.quarantined() && !furnace.inspection().formed() && old.energyStorage().receiveEnergy(32, false) == 0
                && saved.getCompound("SiliconState").equals(furnace.saveWithFullMetadata().getCompound("SiliconState")),
                "Keep committed heat, actual feed and the last paid tick through a cold read with missing lining");
        return furnace;
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 460)
    public static void interruptedBentChamberResumesPaidBatchAfterBrokenStructureReload(GameTestHelper h) {
        var start = CENTER.north().west();
        var end = CENTER.south().east();
        var original = build(h, start.north(), Direction.NORTH,
                List.of(start, start.east(), CENTER, CENTER.south(), end), end);
        h.assertTrue(original.inspection().formed(), "A vent over the end of a winding chamber is connected");
        charge(h, original);
        h.runAfterDelay(15, () -> {
            int paid = original.progress();
            int energy = original.energyStorage().getEnergyStored();
            var state = original.saveWithoutMetadata().getCompound("SiliconState");
            h.assertTrue(paid > 0 && paid < SiliconReductionProcess.DURATION && energy == COST - paid * 32,
                    "Only actual progress was heated before the break");
            h.setBlock(CENTER, lining());
            h.runAfterDelay(4, () -> {
                h.assertTrue(original.result() == MaterialProcessRuntime.Result.NEEDS_STRUCTURE && original.progress() == paid,
                        "A disconnected hood must pause, preserving paid work");
                var restored = reloadBroken(h, original);
                h.runAfterDelay(5, () -> {
                    var current = restored.saveWithoutMetadata().getCompound("SiliconState");
                    h.assertTrue(restored.progress() == paid && restored.energyStorage().getEnergyStored() == energy
                            && restored.result() == MaterialProcessRuntime.Result.NEEDS_STRUCTURE
                            && current.getCompound("Batch").equals(state.getCompound("Batch"))
                            && current.getCompound("Inventory").equals(state.getCompound("Inventory")),
                            "No reheating, lost reservation or early product while disconnected");
                    h.setBlock(CENTER, Blocks.AIR);
                    h.setBlock(end.above(), lining());
                    h.setBlock(start.above(), hood());
                    h.assertTrue(restored.inspection().formed(), "Resume with a different connected hood position");
                    restored.processTick();
                    int once = restored.progress();
                    restored.processTick();
                    h.assertTrue(once >= paid && once <= paid + 1 && restored.progress() == once
                            && restored.energyStorage().getEnergyStored() == COST - once * 32,
                            "Repair cannot process a second stroke in one world tick");
                    h.runAfterDelay(405, () -> {
                        completed(h, restored);
                        h.succeed();
                    });
                });
            });
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 450)
    public static void aFullyPaidBatchWaitsForItsHoodWithoutChargingAgain(GameTestHelper h) {
        var end = CENTER.east(2);
        var furnace = build(h, CENTER.west(), Direction.WEST, List.of(CENTER, CENTER.east(), end), end);
        charge(h, furnace);
        long[] paused = {-1};
        h.onEachTick(() -> {
            if (paused[0] >= 0 || furnace.progress() != SiliconReductionProcess.DURATION) return;
            paused[0] = h.getTick();
            h.setBlock(end.above(), Blocks.AIR);
        });
        h.runAfterDelay(410, () -> {
            h.assertTrue(paused[0] >= 0 && h.getTick() - paused[0] >= 5 && furnace.progress() == 400
                    && furnace.energyStorage().getEnergyStored() == 0
                    && furnace.result() == MaterialProcessRuntime.Result.NEEDS_STRUCTURE
                    && !furnace.items().getStackInSlot(0).isEmpty() && !furnace.items().getStackInSlot(1).isEmpty(),
                    "A missing hood blocks commit even after the last heat payment");
            for (int slot = 2; slot < furnace.items().getSlots(); slot++) {
                h.assertTrue(furnace.items().getStackInSlot(slot).isEmpty(), "Nothing escapes through a broken cap");
            }
            var restored = reloadBroken(h, furnace);
            h.setBlock(end.above(), hood());
            h.runAfterDelay(3, () -> {
                completed(h, restored);
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 70)
    public static void withdrawingFeedWhilePausedCancelsWorkWithoutRefund(GameTestHelper h) {
        var furnace = build(h, CENTER.south(), Direction.SOUTH, List.of(CENTER, CENTER.west()), CENTER.west());
        charge(h, furnace);
        h.runAfterDelay(16, () -> {
            int paid = furnace.progress();
            int remaining = furnace.energyStorage().getEnergyStored();
            h.assertTrue(paid > 0 && remaining == COST - paid * 32, "Heat the reserved feed before breaching the wall");
            h.setBlock(CENTER.north(), Blocks.AIR);
            h.runAfterDelay(4, () -> {
                h.assertTrue(furnace.result() == MaterialProcessRuntime.Result.NEEDS_STRUCTURE
                        && !furnace.playerInventory().extractItem(0, 1, true).isEmpty() && furnace.progress() == paid
                        && furnace.items().extractItem(0, 1, false).isEmpty(), "Only a real player withdrawal may cancel it");
                var feed = furnace.playerInventory().extractItem(0, 1, false);
                h.assertTrue(MaterialStackPacking.readCanonicalStack(feed).equals(lot(MaterialCatalog.QUARTZ, 60_000_007))
                        && furnace.progress() == 0 && furnace.energyStorage().getEnergyStored() == remaining
                        && furnace.saveWithoutMetadata().getCompound("SiliconState").getCompound("Batch").isEmpty(),
                        "The player recovers the exact lot, without an FE refund or a reusable reservation");
                h.assertTrue(furnace.items().insertItem(0, feed, false).isEmpty(), "Replace the identical feed");
                h.setBlock(CENTER.north(), lining());
                h.runAfterDelay(5, () -> {
                    h.assertTrue(furnace.progress() > 0 && furnace.progress() < paid
                            && furnace.energyStorage().getEnergyStored() == remaining - 32 * furnace.progress(),
                            "After withdrawal a repaired chamber must heat the next charge from scratch");
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 100)
    public static void theLoadedChamberStopsBeforeAnUnloadedWall(GameTestHelper h) {
        var level = h.getLevel();
        var body = new BlockPos(1_280_014, 100, 1_280_008);
        var core = body.east();
        var unavailable = core.east();
        level.getChunkAt(body);
        h.assertTrue(!level.hasChunkAt(unavailable), "Only the controller chunk should be loaded");
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        var fixture = List.of(body, core, core.above(), core.below(), core.north(), core.south());
        for (var pos : fixture) h.assertTrue(level.getBlockState(pos).isAir(), "Keep the remote fixture in clear air");
        try {
            level.setBlock(body, SiliconContent.FURNACE.get().defaultBlockState()
                    .setValue(SiliconFurnaceBlock.FACING, Direction.WEST), flags);
            level.setBlock(core.above(), hood().defaultBlockState(), flags);
            for (var pos : List.of(core.below(), core.north(), core.south())) level.setBlock(pos, lining().defaultBlockState(), flags);
            var furnace = (SiliconFurnaceBlockEntity) level.getBlockEntity(body);
            int chunks = level.getChunkSource().getLoadedChunksCount();
            for (int i = 0; i < 8; i++) {
                var result = furnace.inspection();
                h.assertTrue(result.failure() == Failure.UNLOADED && result.position().equals(unavailable),
                        "The first remote wall cannot be assumed to exist");
            }
            h.assertTrue(!level.hasChunkAt(unavailable) && level.getChunkSource().getLoadedChunksCount() == chunks,
                    "Do not request the adjacent chunk when tracing a chamber");
        } finally {
            level.removeBlockEntity(body);
            for (var pos : fixture) if (!pos.equals(core)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), flags);
        }
        h.succeed();
    }
}
