package org.astratech.content.geology.ores;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.ProcessingStructure.Failure;
import org.astratech.gametest.TestStackData;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MineralChamberGameTests {
    private static final BlockPos CENTER = new BlockPos(3, 2, 3);
    private static final BlockPos FIRST = CENTER.north().west();
    private static final BlockPos LAST = CENTER.south().east();
    private static Block lining() { return ModContent.KILN_BRICKS.get(); }
    private static Block hood() { return ChemistryContent.LIME_KILN_GAS_HOOD.get(); }
    private static Block furnace() { return MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get(); }

    private static MineralPlantEntity build(GameTestHelper h, Direction front, List<BlockPos> cells, BlockPos hoodCell) {
        var shell = new LinkedHashSet<BlockPos>();
        for (var cell : cells) {
            for (var p : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) shell.add(p.immutable());
        }
        var body = cells.get(0).below().relative(front);
        for (var p : shell) {
            h.assertTrue(p.getX() >= 0 && p.getX() <= 6 && p.getZ() >= 0 && p.getZ() <= 6
                    && p.getY() >= 0 && p.getY() <= 4, "Keep shell inside the fixture");
            if (!p.equals(body)) h.setBlock(p, cells.contains(p) ? Blocks.AIR : p.equals(hoodCell.above()) ? hood() : lining());
        }
        h.setBlock(body, furnace().defaultBlockState().setValue(MineralPlantBlock.FACING, front));
        return TestStackData.getBlockEntity(h, body);
    }

    private static MineralPlantEntity bent(GameTestHelper h) {
        var result = build(h, Direction.NORTH, List.of(FIRST, FIRST.east(), CENTER, CENTER.south(), LAST), LAST);
        h.assertTrue(result.inspect().formed() && result.cost() == 32, "A five-cell gas passage can turn twice");
        return result;
    }

    private static void fault(GameTestHelper h, MineralPlantEntity plant, BlockPos pos) {
        var status = plant.inspect();
        h.assertTrue(status.failure() == Failure.MISSING_COMPONENT && status.position().equals(h.absolutePos(pos)),
                "Expected a fault at " + pos + ", got " + status);
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void baseControllerAndAllTwentyFourKilnBricksStillMatter(GameTestHelper h) {
        for (var front : Direction.Plane.HORIZONTAL) {
            var plant = build(h, front, List.of(CENTER), CENTER);
            h.assertTrue(plant.inspect().formed(), "The previous 3x3x3 build must work facing " + front);
            int checked = 0;
            for (var it : BlockPos.betweenClosed(CENTER.offset(-1, -1, -1), CENTER.offset(1, 1, 1))) {
                var p = it.immutable();
                if (!h.getBlockState(p).is(lining())) continue;
                h.setBlock(p, Blocks.BRICKS);
                fault(h, plant, p);
                h.setBlock(p, lining());
                checked++;
            }
            h.setBlock(CENTER, Blocks.WATER);
            fault(h, plant, CENTER);
            h.setBlock(CENTER, Blocks.CAVE_AIR);
            h.assertTrue(checked == 24 && plant.inspect().formed(), "The core admits air, and the shell is continuous");
            h.setBlock(CENTER.relative(front).below(), Blocks.AIR);
            h.assertTrue(plant.inspect().failure() == Failure.INVALID_CONTROLLER, "A removed base cannot claim a chamber");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void elbowsRotateAndMirrorButNeedOneConnectedRoofOutlet(GameTestHelper h) {
        for (var front : Direction.Plane.HORIZONTAL) for (int mirror : new int[]{-1, 1}) {
            var inlet = CENTER.relative(front);
            var end = CENTER.relative(front.getClockWise(), mirror);
            var plant = build(h, front, List.of(inlet, CENTER, end), end);
            h.assertTrue(plant.inspect().formed(), "Elbow " + front + " " + mirror);
            h.setBlock(CENTER, lining());
            h.assertTrue(!plant.inspect().formed(), "A diagonal gap must not reach the far hood");
            h.setBlock(CENTER, Blocks.AIR);
            h.setBlock(inlet.above(), hood());
            h.assertTrue(!plant.inspect().formed(), "Two hoods cannot collect the same gas");
            h.setBlock(inlet.above(), lining());
            h.setBlock(end.above(), Blocks.AIR);
            fault(h, plant, end.above());
            h.setBlock(end.above(), hood());
            for (var p : List.of(inlet.relative(front), end.below(), end.relative(front.getOpposite()).above())) {
                h.setBlock(p, Blocks.AIR);
                fault(h, plant, p);
                h.setBlock(p, lining());
            }
            h.assertTrue(plant.inspect().formed(), "Repair the port cover, hearth and roof edge");
            h.setBlock(inlet.relative(front).below(), Blocks.AIR);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void sealedNineCellBedStopsBeforeATenthCellOrABypass(GameTestHelper h) {
        var cells = new ArrayList<BlockPos>();
        cells.add(CENTER.north());
        for (int x = 2; x <= 4; x++) for (int z = 2; z <= 4; z++) {
            var p = new BlockPos(x, 2, z);
            if (!cells.contains(p)) cells.add(p);
        }
        var tenth = CENTER.east(2);
        cells.add(tenth);
        var plant = build(h, Direction.NORTH, cells, LAST);
        h.assertTrue(!plant.inspect().formed(), "Even a sealed tenth cell exceeds the bed limit");
        h.setBlock(tenth, lining());
        h.assertTrue(plant.inspect().formed(), "A complete nine-cell bed may vent from a corner");
        h.setBlock(FIRST, lining());
        var bypass = CENTER.north(2).east();
        for (var p : BlockPos.betweenClosed(bypass.north().west().below(), bypass.north().east().above())) h.setBlock(p, lining());
        h.setBlock(bypass, Blocks.AIR);
        fault(h, plant, bypass);
        h.setBlock(bypass, lining());
        h.assertTrue(plant.inspect().formed(), "Seal the passage wrapped around the port");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void partitionIsSharedButHoodsAndControllersStayIndependent(GameTestHelper h) {
        var left = CENTER.west();
        var right = CENTER.east();
        var a = build(h, Direction.NORTH, List.of(left), left);
        var b = build(h, Direction.NORTH, List.of(right), right);
        h.assertTrue(a.inspect().formed() && b.inspect().formed(), "Two shells may share an intact wall");
        h.setBlock(CENTER, Blocks.AIR);
        h.assertTrue(!a.inspect().formed() && !b.inspect().formed(), "Breaching the wall joins the gas streams");
        h.setBlock(right.above(), lining());
        h.assertTrue(!a.inspect().formed() && !b.inspect().formed(), "A second controller also invalidates a single-hood chamber");
        h.setBlock(CENTER, lining());
        h.assertTrue(a.inspect().formed() && !b.inspect().formed(), "A hood fault must stay isolated");
        h.setBlock(right.above(), hood());
        h.assertTrue(a.inspect().formed() && b.inspect().formed(), "Both controllers recover without replacing the wall twice");
        h.succeed();
    }

    private static ItemStack charge(GameTestHelper h, MineralPlantEntity plant) {
        var rock = MineralDeposits.deposits().stream().filter(d -> d.key().equals("malachite")).findFirst().orElseThrow();
        var crushed = MineralProcessingContent.findRecipe(rock.stack()).orElseThrow().products().get(0);
        var feed = MineralProcesses.sort(crushed).products().get(0);
        h.assertTrue(MineralProcesses.read(feed).totalMicrograms() == 359_640_000_000L
                && plant.items().insertItem(0, feed.copy(), true).isEmpty() && plant.items().getStackInSlot(0).isEmpty()
                && plant.items().insertItem(0, feed.copy(), false).isEmpty(), "Take the exact sorted malachite concentrate once");
        h.assertTrue(plant.power().receiveEnergy(6400, true) == 2000 && plant.power().getEnergyStored() == 0
                && plant.power().receiveEnergy(6400, false) == 2000 && plant.power().receiveEnergy(1, false) == 0,
                "Simulations and repeated requests cannot overfill the transfer budget");
        return feed;
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 260)
    public static void bentFurnaceHoldsItsLastPaymentUntilRepairedAndRevented(GameTestHelper h) {
        var old = bent(h);
        var feed = charge(h, old);
        for (int delay = 1; delay <= 3; delay++) {
            int amount = delay == 3 ? 399 : 2000;
            h.runAfterDelay(delay, () -> h.assertTrue(old.power().receiveEnergy(amount, false) == amount, "Fund every step but one FE"));
        }
        h.runAfterDelay(207, () -> {
            h.assertTrue(old.progress() == 199 && old.power().getEnergyStored() == 31, "The 200th paid step is the commit");
            h.setBlock(CENTER, lining());
            h.assertTrue(!old.inspect().formed() && old.power().receiveEnergy(1, false) == 1, "A blocked passage cuts off the hood");
            var saved = old.saveWithFullMetadata();
            var pos = old.getBlockPos();
            var loaded = (MineralPlantEntity) BlockEntity.loadStatic(pos, old.getBlockState(), saved.copy());
            h.assertTrue(loaded != null, "Decode the interrupted batch");
            h.getLevel().removeBlockEntity(pos);
            h.getLevel().setBlockEntity(loaded);
            h.assertTrue(!old.power().canReceive() && old.power().receiveEnergy(1, false) == 0 && old.items().getStackInSlot(0).isEmpty()
                    && !loaded.inspect().formed() && loaded.power().receiveEnergy(2000, true) == 1999,
                    "Retire the old references and retain the current tick's incoming FE budget");
            h.runAfterDelay(5, () -> {
                var now = loaded.saveWithoutMetadata();
                h.assertTrue(now.getCompound("Batch").equals(saved.getCompound("Batch"))
                        && now.getCompound("Inventory").equals(saved.getCompound("Inventory"))
                        && loaded.progress() == 199 && loaded.power().getEnergyStored() == 32
                        && ItemStack.matches(feed, loaded.items().getStackInSlot(0)), "No output or debit until the gas path is sealed");
                h.setBlock(CENTER, Blocks.AIR);
                h.setBlock(LAST.above(), lining());
                h.setBlock(FIRST.above(), hood());
                h.assertTrue(loaded.inspect().formed(), "Move the hood upstream without disturbing the batch");
                MineralPlantEntity.tick(h.getLevel(), pos, loaded.getBlockState(), loaded);
                h.assertTrue(loaded.progress() == 199 && loaded.power().getEnergyStored() == 32,
                        "Repair cannot retry a blocked step in the same tick");
                h.runAfterDelay(1, () -> {
                    var slots = loaded.items();
                    h.assertTrue(loaded.progress() == 0 && loaded.power().getEnergyStored() == 0 && slots.getStackInSlot(0).isEmpty()
                            && loaded.saveWithoutMetadata().getCompound("Batch").isEmpty(), "Exactly 6400 FE commits one charge");
                    var oxide = MineralProcesses.read(slots.extractItem(2, 1, false));
                    var gas = MineralProcesses.read(slots.extractItem(3, 1, false));
                    var water = MineralProcesses.read(slots.extractItem(4, 1, false));
                    h.assertTrue(oxide.equals(MineralDeposits.amount("copper_oxide", 259_200_000_000L))
                            && gas.equals(MineralDeposits.amount("carbon_dioxide", 71_280_000_000L))
                            && water.equals(MineralDeposits.amount("water", 29_160_000_000L))
                            && oxide.plus(gas).plus(water).elementalComposition().equals(MineralProcesses.read(feed).elementalComposition()),
                            "Retain every element in the oxide, collected gas and water");
                    MineralPlantEntity.tick(h.getLevel(), pos, loaded.getBlockState(), loaded);
                    for (int i = 0; i < slots.getSlots(); i++) h.assertTrue(slots.getStackInSlot(i).isEmpty(), "No duplicate product " + i);
                    System.out.println("MINERAL_CHAMBER_PASS cells=5 FE=6400 feed_ug=359640000000 oxide_ug=259200000000 CO2_ug=71280000000 water_ug=29160000000");
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 50)
    public static void liveReloadRenewsBothForgePortsWithoutRepayingTheBatch(GameTestHelper h) {
        var plant = bent(h);
        var feed = charge(h, plant);
        h.runAfterDelay(10, () -> {
            var pos = plant.getBlockPos();
            var oldItems = plant.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH);
            var oldEnergy = plant.getCapability(ForgeCapabilities.ENERGY, Direction.DOWN);
            var handler = oldItems.orElseThrow(IllegalStateException::new);
            var power = oldEnergy.orElseThrow(IllegalStateException::new);
            var view = handler.getStackInSlot(0);
            h.assertTrue(ItemStack.matches(view, feed), "The loaded batch is visible before renewal");
            view.shrink(1);
            h.assertTrue(ItemStack.matches(handler.getStackInSlot(0), feed), "An inspected stack must not modify the reservation");
            int progress = plant.progress();
            int stored = power.getEnergyStored();
            h.assertTrue(progress > 0 && stored == 2000 - progress * 32 && power.receiveEnergy(41, false) == 41,
                    "A partly paid roast has an active incoming transfer budget");
            var saved = plant.saveWithFullMetadata();
            plant.loadCustomOnly(saved.copy(), h.getLevel().registryAccess());
            h.assertTrue(!oldItems.isPresent() && !oldEnergy.isPresent() && !power.canReceive()
                    && power.getEnergyStored() == 0 && power.receiveEnergy(1, false) == 0
                    && handler.getStackInSlot(0).isEmpty() && !handler.isItemValid(0, feed)
                    && ItemStack.matches(handler.insertItem(0, feed.copy(), false), feed), "Stale references cannot read, charge or refill a new batch");
            var resumed = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, pos, Direction.NORTH);
            var supply = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, pos, Direction.DOWN);
            MineralPlantEntity.tick(h.getLevel(), pos, plant.getBlockState(), plant);
            h.assertTrue(resumed != null && supply != null && supply.receiveEnergy(2000, true) == 1959
                    && supply.getEnergyStored() == stored + 41 && ItemStack.matches(resumed.getStackInSlot(0), feed)
                    && plant.progress() == progress && saved.equals(plant.saveWithFullMetadata()), "Reader, payment and last work tick survive renewal");
            h.runAfterDelay(1, () -> {
                h.assertTrue(plant.progress() == progress + 1 && supply.getEnergyStored() == stored + 9
                        && supply.receiveEnergy(2000, true) == 2000 && ItemStack.matches(resumed.getStackInSlot(0), feed),
                        "Exactly one new paid tick after renewal");
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 60)
    public static void withdrawingAStoppedChargeCancelsOnlyItsPaidProgress(GameTestHelper h) {
        var plant = bent(h);
        var feed = charge(h, plant);
        h.runAfterDelay(16, () -> {
            int progress = plant.progress();
            int energy = plant.power().getEnergyStored();
            h.assertTrue(progress > 0 && energy == 2000 - progress * 32, "Fund a partial run");
            h.setBlock(LAST.above(), Blocks.AIR);
            h.runAfterDelay(4, () -> {
                var player = h.makeMockPlayer();
                var pos = plant.getBlockPos();
                player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() - .5);
                plant.interact(player, ItemStack.EMPTY);
                h.assertTrue(!plant.inspect().formed() && plant.progress() == progress && plant.power().getEnergyStored() == energy
                        && plant.items().extractItem(0, 1, false).isEmpty() && ItemStack.matches(feed, plant.items().getStackInSlot(0)),
                        "Automation and ordinary collection leave a stopped input reserved");
                player.setShiftKeyDown(true);
                plant.interact(player, ItemStack.EMPTY);
                var recovered = player.getInventory().removeItemNoUpdate(0);
                h.assertTrue(ItemStack.matches(recovered, feed) && plant.items().getStackInSlot(0).isEmpty() && plant.progress() == 0
                        && plant.saveWithoutMetadata().getCompound("Batch").isEmpty() && plant.power().getEnergyStored() == energy,
                        "Sneak-collect returns the exact input without restoring spent energy");
                h.assertTrue(plant.items().insertItem(0, recovered, false).isEmpty(), "Reload the same charge");
                h.setBlock(LAST.above(), hood());
                h.runAfterDelay(4, () -> {
                    h.assertTrue(plant.progress() > 0 && plant.progress() < progress && plant.power().getEnergyStored() == energy - plant.progress() * 32,
                            "A withdrawn charge restarts from cold");
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 45)
    public static void removingAColdPortDropsTheStoppedChargeOnlyOnce(GameTestHelper h) {
        var plant = bent(h);
        var feed = charge(h, plant);
        h.runAfterDelay(12, () -> {
            var pos = plant.getBlockPos();
            h.setBlock(CENTER.below(), Blocks.AIR);
            h.assertTrue(!plant.inspect().formed() && plant.progress() > 0, "The hearth has a hole during heating");
            h.setBlock(FIRST.north().below(), Blocks.AIR);
            plant.drop();
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.6));
            h.assertTrue(drops.size() == 1 && ItemStack.matches(drops.get(0).getItem(), feed) && plant.progress() == 0
                    && !plant.power().canReceive() && plant.power().receiveEnergy(1, false) == 0
                    && ItemStack.matches(feed, plant.items().insertItem(0, feed.copy(), false)), "No stale port or duplicate drop");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 100)
    public static void anUnloadedWallCannotBeUsedOrForcedIntoMemory(GameTestHelper h) {
        var level = h.getLevel();
        var body = new BlockPos(1_344_014, 100, 1_344_008);
        var core = body.east().above();
        var edge = core.east();
        level.getChunkAt(body);
        h.assertTrue(!level.hasChunkAt(edge), "The adjacent chunk must start unloaded");
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        var edit = List.of(body, body.above(), core.above(), core.below(), core.north(), core.south());
        for (var p : edit) h.assertTrue(level.getBlockState(p).isAir(), "Keep remote setup in clear air");
        h.assertTrue(level.getBlockState(core).isAir(), "The test chamber starts empty");
        try {
            level.setBlock(body, furnace().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.WEST), flags);
            level.setBlock(core.above(), hood().defaultBlockState(), flags);
            for (var p : List.of(body.above(), core.below(), core.north(), core.south())) level.setBlock(p, lining().defaultBlockState(), flags);
            var plant = (MineralPlantEntity) level.getBlockEntity(body);
            int count = level.getChunkSource().getLoadedChunksCount();
            for (int i = 0; i < 8; i++) {
                var fault = plant.inspect();
                h.assertTrue(fault.failure() == Failure.UNLOADED && fault.position().equals(edge), "Report the very first unloaded wall");
            }
            h.assertTrue(!level.hasChunkAt(edge) && level.getChunkSource().getLoadedChunksCount() == count,
                    "The scanner must not load the remote wall");
        } finally {
            level.removeBlockEntity(body);
            for (var p : edit) level.setBlock(p, Blocks.AIR.defaultBlockState(), flags);
        }
        h.succeed();
    }
}
