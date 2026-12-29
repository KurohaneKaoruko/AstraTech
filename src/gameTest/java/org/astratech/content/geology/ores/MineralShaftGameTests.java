package org.astratech.content.geology.ores;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.chemistry.CalciteLimeKilnBlock;
import org.astratech.content.chemistry.CalciteLimeKilnBlockEntity;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.waterpower.WaterWheelFlow;
import org.astratech.gametest.TestStackData;
import org.astratech.gametest.WaterWheelGameTests;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MineralShaftGameTests {
    private static final BlockPos POS = new BlockPos(4, 3, 4);

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static ItemStack crushed(String key) {
        var ore = MineralDeposits.deposits().stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow();
        return MineralProcessingContent.findRecipe(ore.stack()).orElseThrow().products().get(0);
    }
    private static MineralPlantEntity plant(GameTestHelper h, BlockPos pos, Direction front, boolean stone) {
        // A facing-only block change retains the previous entity and its real inventory.
        h.setBlock(pos, Blocks.AIR);
        h.setBlock(pos, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, front));
        h.setBlock(pos.relative(front.getClockWise(), -1), MineralProcessingContent.FINE_CHUTE.get());
        h.setBlock(pos.relative(front.getClockWise()), MineralProcessingContent.COARSE_CHUTE.get());
        h.setBlock(pos.above(), MineralProcessingContent.SIZING_SCREEN.get());
        h.setBlock(pos.relative(front.getOpposite()), stone ? MineralProcessingContent.CRUSHER_FRAME.get() : Blocks.IRON_BLOCK);
        return TestStackData.getBlockEntity(h, pos);
    }
    private static NativePowerBlockEntity hand(GameTestHelper h, BlockPos pos, Direction axis) {
        h.setBlock(pos, NativePowerContent.HAND_DRIVE.get().defaultBlockState().setValue(NativePowerBlock.FACING, axis));
        return TestStackData.getBlockEntity(h, pos);
    }
    private static Player player(GameTestHelper h, NativePowerBlockEntity hand) {
        var player = h.makeMockPlayer();
        player.setPos(hand.getBlockPos().getCenter());
        return player;
    }
    private static void next(GameTestHelper h) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
    }
    private static List<ItemStack> drain(MineralPlantEntity plant) {
        var all = new ArrayList<ItemStack>();
        for (int slot = 1; slot < plant.items().getSlots(); slot++) {
            var item = plant.items().extractItem(slot, 64, false);
            if (!item.isEmpty()) all.add(item);
        }
        return all;
    }
    private static List<ItemStack> run(GameTestHelper h, MineralPlantEntity plant, NativePowerBlockEntity hand,
                                        Player player, ItemStack feed) {
        var plan = MineralProcesses.sort(feed);
        h.assertTrue(plan != null && plant.items().insertItem(0, feed.copy(), false).isEmpty(), "Real assayed feed enters the sorter");
        int paid = 0;
        for (int i = 0; i < plan.ticks(); i++) {
            next(h);
            if (hand.storedWork() == 0) {
                for (int wait = 0; wait < NativePowerBlockEntity.HAND_INTERVAL; wait++) next(h);
                h.assertTrue(hand.crank(player), "The player's crank supplies finite shaft work");
            }
            int before = hand.storedWork();
            h.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 1
                    && NativePowerNetwork.offer(hand, 4, false).accepted() == 1 && hand.storedWork() == before - 1,
                    "Exactly one real work unit pays each progress or commit step");
            paid++;
            h.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0, "No same-tick second payment");
        }
        var output = drain(plant);
        h.assertTrue(paid == plan.ticks() && plant.progress() == 0 && plant.items().getStackInSlot(0).isEmpty()
                && plant.power().getEnergyStored() == 0 && hand.storedWork() == 0 && output.size() == plan.products().size(),
                "The advertised shaft count includes the atomic commit and leaves no FE or unpaid input");
        var all = MaterialLedger.EMPTY;
        for (int i = 0; i < output.size(); i++) {
            h.assertTrue(ItemStack.matches(output.get(i), plan.products().get(i)), "Retain exact saved lot " + i);
            all = all.plus(read(output.get(i)));
        }
        h.assertTrue(all.elementalComposition().equals(read(feed).elementalComposition()), "Every element leaves in a retained product");
        return output;
    }

    @GameTest(template = "empty", batch = "mineral_shaft_contract")
    public static void handShaftSeparatesCupriteAndScavengesUsefulLimestone(GameTestHelper h) {
        h.assertTrue(org.astratech.content.primitive.PrimitiveStartConfig.enabled()
                == Boolean.parseBoolean(System.getProperty("astratech.test.primitiveExpected", "true")),
                "Verify this world's actual opening-rule setting before exercising the industrial route");
        long time = h.getLevel().getGameTime();
        try {
            var plant = plant(h, POS, Direction.SOUTH, true);
            h.setBlock(POS.south(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.NORTH));
            var hand = hand(h, POS.south(2), Direction.NORTH);
            var player = player(h, hand);
            var feed = crushed("cuprite");
            var first = run(h, plant, hand, player, feed);
            var second = run(h, plant, hand, player, first.get(1));
            h.assertTrue(MineralProcesses.sort(second.get(2)) == null, "Terminal tailings cannot be recycled for more yield");
            var before = read(first.get(0)).plus(read(first.get(1)));
            var after = read(first.get(0));
            for (var item : second) after = after.plus(read(item));
            h.assertTrue(before.elementalComposition().equals(after.elementalComposition()), "Both passes preserve the original rock");
            var pos = new BlockPos(10, 3, 4);
            for (int d = 0; d < 3; d++) for (int x = -1; x <= 1; x++) {
                var cell = pos.north(d).east(x);
                boolean flue = d == 1 && x == 0;
                h.setBlock(cell.below(), Blocks.COBBLESTONE);
                h.setBlock(cell, flue ? Blocks.AIR.defaultBlockState() : d == 1
                        ? Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true) : Blocks.COBBLESTONE.defaultBlockState());
                h.setBlock(cell.above(), flue ? Blocks.AIR : ModContent.KILN_BRICKS.get());
                h.setBlock(cell.above(2), flue ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : Blocks.COBBLESTONE);
            }
            h.setBlock(pos, ChemistryContent.CALCITE_LIME_KILN.get().defaultBlockState().setValue(CalciteLimeKilnBlock.FACING, Direction.SOUTH));
            CalciteLimeKilnBlockEntity kiln = TestStackData.getBlockEntity(h, pos);
            h.assertTrue(kiln.inspection().formed() && kiln.automationInventory().insertItem(0, second.get(1).copy(), false).isEmpty(),
                    "Actual recovered calcite enters the built lime kiln");
            for (int tick = 0; tick < 402; tick++) { next(h); CalciteLimeKilnBlockEntity.tick(h.getLevel(), kiln.getBlockPos(), kiln.getBlockState(), kiln); }
            var lime = kiln.automationInventory().extractItem(2, 1, false);
            var gas = kiln.automationInventory().extractItem(3, 1, false);
            h.assertTrue(!lime.isEmpty() && !gas.isEmpty() && kiln.automationInventory().getStackInSlot(0).isEmpty()
                    && read(lime).plus(read(gas)).elementalComposition().equals(read(second.get(1)).elementalComposition()),
                    "The upstream material becomes usable lime and collected carbon dioxide without electricity");
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_shaft_contract")
    public static void previewsAndReloadShareOneStepWithElectricPower(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            var plant = plant(h, POS, Direction.SOUTH, true);
            var hand = hand(h, POS.south(), Direction.NORTH);
            h.assertTrue(hand.crank(player(h, hand)) && plant.items().insertItem(0, crushed("cuprite"), false).isEmpty(), "Fund source and load feed");
            var saved = plant.saveWithFullMetadata();
            var source = hand.saveWithFullMetadata();
            for (int i = 0; i < 10; i++) h.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 1, "Repeated pure previews");
            h.assertTrue(saved.equals(plant.saveWithFullMetadata()) && source.equals(hand.saveWithFullMetadata()), "Previews preserve both machines and all clocks");
            h.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 1 && plant.progress() == 1 && hand.storedWork() == 3, "Pay first shaft unit");
            h.assertTrue(plant.power().receiveEnergy(16, false) == 16, "Store an independent electric budget");
            MineralPlantEntity.tick(h.getLevel(), plant.getBlockPos(), plant.getBlockState(), plant);
            var oldItems = plant.items();
            var oldPower = plant.power();
            plant.loadCustomOnly(plant.saveWithFullMetadata(), h.getLevel().registryAccess());
            h.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0 && plant.progress() == 1
                    && plant.power().getEnergyStored() == 16 && !oldPower.canReceive() && oldItems.getStackInSlot(0).isEmpty(),
                    "Shaft-first, FE ticker and same-tick reload cannot duplicate progress or preserve old ports");
            next(h);
            MineralPlantEntity.tick(h.getLevel(), plant.getBlockPos(), plant.getBlockState(), plant);
            h.assertTrue(plant.progress() == 2 && plant.power().getEnergyStored() == 0
                    && NativePowerNetwork.offer(hand, 4, false).accepted() == 0 && hand.storedWork() == 3,
                    "Electric-first pays once and leaves the shaft source untouched");
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_shaft_contract")
    public static void blockedFinalProductRetainsAllPaidWorkAndSourceCredit(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            var plant = plant(h, POS, Direction.SOUTH, true);
            var input = MineralProcesses.sort(crushed("cuprite")).products().get(1);
            var plan = MineralProcesses.sort(input);
            h.assertTrue(plant.items().insertItem(0, input.copy(), false).isEmpty(), "Load genuine primary tailings");
            for (int i = 0; i < plan.ticks() - 1; i++) { next(h); h.assertTrue(plant.receiveWork(1, Direction.SOUTH, false) == 1, "Pay progress"); }
            var saved = plant.saveWithFullMetadata();
            var slots = new ItemStackHandler(plant.items().getSlots());
            slots.deserializeNBT(saved.getCompound("Inventory"));
            for (int i = 3; i < slots.getSlots(); i++) slots.setStackInSlot(i, new ItemStack(Items.COBBLESTONE, 64));
            saved.put("Inventory", slots.serializeNBT());
            plant.loadCustomOnly(saved, h.getLevel().registryAccess());
            var hand = hand(h, POS.south(), Direction.NORTH);
            h.assertTrue(hand.crank(player(h, hand)), "Fund final unit");
            next(h);
            var batch = plant.saveWithFullMetadata().getCompound("Batch");
            h.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 0
                    && NativePowerNetwork.offer(hand, 4, false).accepted() == 0 && hand.storedWork() == 4
                    && plant.progress() == plan.ticks() - 1 && ItemStack.matches(input, plant.items().getStackInSlot(0)),
                    "Missing reject slot prevents the whole commit and consumes no source work");
            plant.loadCustomOnly(plant.saveWithFullMetadata(), h.getLevel().registryAccess());
            plant.items().extractItem(3, 64, false);
            h.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0, "Same-tick reload cannot retry blocked work");
            next(h);
            h.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 1
                    && batch.equals(plant.saveWithFullMetadata().getCompound("Batch"))
                    && NativePowerNetwork.offer(hand, 4, false).accepted() == 1 && hand.storedWork() == 3
                    && plant.items().getStackInSlot(0).isEmpty() && plant.progress() == 0, "The final paid step commits exactly once");
            for (int i = 0; i < plan.products().size(); i++) h.assertTrue(ItemStack.matches(plan.products().get(i),
                    plant.items().extractItem(1 + i, 1, false)), "Commit every original lot");
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_shaft_contract")
    public static void stoneCounterweightAndShaftAreLimitedToGravityRoutes(GameTestHelper h) {
        for (var front : Direction.Plane.HORIZONTAL) {
            var plant = plant(h, POS, front, true);
            var input = crushed("cuprite");
            h.assertTrue(plant.items().insertItem(0, input, false).isEmpty() && plant.inspect().formed()
                    && plant.receiveWork(1, front, true) == 1 && plant.receiveWork(1, front.getOpposite(), true) == 0,
                    "Only the open front receives aligned shaft work for " + front);
        }
        var plant = plant(h, POS, Direction.SOUTH, true);
        h.assertTrue(plant.items().insertItem(0, crushed("magnetite"), false).isEmpty() && !plant.inspect().formed()
                && plant.receiveWork(1, Direction.SOUTH, true) == 0 && plant.receiveWork(1, Direction.SOUTH, false) == 0,
                "Magnetic separation cannot use a stone counterweight or a mechanical substitute for FE");
        h.setBlock(POS.north(), Blocks.IRON_BLOCK);
        h.assertTrue(plant.inspect().formed() && plant.receiveWork(1, Direction.SOUTH, false) == 0
                && plant.power().receiveEnergy(16, false) == 16, "Legacy iron structure retains electric magnetic separation");
        MineralPlantEntity.tick(h.getLevel(), plant.getBlockPos(), plant.getBlockState(), plant);
        h.assertTrue(plant.progress() == 1 && plant.power().getEnergyStored() == 0, "Magnetic progress still costs sixteen FE");
        h.setBlock(POS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get());
        MineralPlantEntity furnace = TestStackData.getBlockEntity(h, POS);
        h.assertTrue(!furnace.operational() && furnace.receiveWork(100, Direction.NORTH, false) == 0, "A shaft never supplies electric furnace heat");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_shaft_contract")
    public static void brokenStructureWrongShaftAndRemovedControllerKeepMatterAndCredit(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            var plant = plant(h, POS, Direction.SOUTH, true);
            var input = crushed("cuprite");
            plant.items().insertItem(0, input.copy(), false);
            h.setBlock(POS.south(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.SOUTH));
            var hand = hand(h, POS.south(2), Direction.NORTH);
            h.assertTrue(hand.crank(player(h, hand)) && NativePowerNetwork.offer(hand, 4, false).accepted() == 0
                    && hand.storedWork() == 4 && plant.progress() == 0, "A reversed shaft spends no credit");
            h.setBlock(POS.south(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.NORTH));
            h.setBlock(POS.above(), Blocks.AIR);
            h.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0 && hand.storedWork() == 4, "Missing screen pauses without payment");
            h.setBlock(POS.above(), MineralProcessingContent.SIZING_SCREEN.get());
            next(h);
            h.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 1 && plant.progress() == 1, "Restored assembly accepts real work");
            var items = plant.items();
            var power = plant.power();
            var area = new AABB(plant.getBlockPos()).inflate(1);
            h.getLevel().destroyBlock(plant.getBlockPos(), false);
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, area);
            h.assertTrue(drops.stream().filter(e -> ItemStack.matches(e.getItem(), input)).count() == 1
                    && plant.receiveWork(1, Direction.SOUTH, false) == 0 && !power.canReceive()
                    && items.getStackInSlot(0).isEmpty() && NativePowerNetwork.offer(hand, 4, false).accepted() == 0
                    && hand.storedWork() == 3, "Dismantling drops the original paid input once and retires all old access");
            drops.forEach(ItemEntity::discard);
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_shaft_contract")
    public static void changedInputCannotBorrowSavedShaftProgress(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            var plant = plant(h, POS, Direction.SOUTH, true);
            var input = crushed("cuprite");
            plant.items().insertItem(0, input.copy(), false);
            for (int i = 0; i < 10; i++) { next(h); h.assertTrue(plant.receiveWork(1, Direction.SOUTH, false) == 1, "Pay initial progress"); }
            var saved = plant.saveWithFullMetadata();
            var slots = new ItemStackHandler(plant.items().getSlots());
            slots.deserializeNBT(saved.getCompound("Inventory"));
            var other = crushed("native_copper");
            slots.setStackInSlot(0, other);
            saved.put("Inventory", slots.serializeNBT());
            plant.loadCustomOnly(saved, h.getLevel().registryAccess());
            next(h);
            var before = plant.saveWithFullMetadata();
            h.assertTrue(plant.receiveWork(1, Direction.SOUTH, true) == 0 && before.equals(plant.saveWithFullMetadata())
                    && plant.receiveWork(1, Direction.SOUTH, false) == 0 && plant.progress() == 0
                    && ItemStack.matches(other, plant.items().getStackInSlot(0)) && drain(plant).isEmpty(),
                    "Changed lots invalidate old work without spending a new pulse or creating products");
            next(h);
            h.assertTrue(plant.receiveWork(1, Direction.SOUTH, false) == 1 && plant.progress() == 1, "Replacement batch starts at its own first paid step");
            var bad = other.copy();
            bad.getOrCreateTag().putString("Unexpected", "keep");
            var snapshot = plant.saveWithFullMetadata();
            h.assertTrue(ItemStack.matches(bad, plant.items().insertItem(0, bad, false))
                    && snapshot.equals(plant.saveWithFullMetadata()), "Unrecognized data is refused intact");
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_shaft_contract")
    public static void sixOreTailingsPacketConsumesExactly480ShaftWork(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            var plant = plant(h, POS, Direction.SOUTH, true);
            var hand = hand(h, POS.south(), Direction.NORTH);
            var single = MineralProcesses.sort(crushed("cuprite")).products().get(1);
            // The hearth pools six repetitions of this exact root lot in its saved packet.
            var input = ImpurityMaterials.create(read(single).times(6));
            var plan = MineralProcesses.sort(input);
            h.assertTrue(plan != null && plan.ticks() == 480 && plan.definition().durationTicks() == 479,
                    "The existing six-ore tailings contract retains its original paid duration");
            var products = run(h, plant, hand, player(h, hand), input);
            h.assertTrue(products.size() == 3 && read(products.get(0)).totalMicrograms() == 103_680_000_000L
                    && read(products.get(1)).totalMicrograms() == 12_960_000_000_000L
                    && read(products.get(2)).totalMicrograms() == 1_465_920_000_000L
                    && MineralProcesses.sort(products.get(2)) == null, "Keep the original oxide, carbonate and terminal tail lots");
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_shaft_water", timeoutTicks = 500)
    public static void naturalWaterWheelCompletesARealGravityBatchWithoutFE(GameTestHelper h) {
        var hub = new BlockPos(4, 3, 6);
        var wheel = WaterWheelGameTests.hydraulicFixture(h, hub, Direction.EAST);
        h.runAfterDelay(45, () -> {
            h.assertTrue(wheel.flowStatus() == WaterWheelFlow.Status.READY, "Vanilla water settles into a live channel");
            h.setBlock(hub.east(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            var plant = plant(h, hub.east(2), Direction.WEST, true);
            var feed = crushed("cuprite");
            h.assertTrue(plant.items().insertItem(0, feed.copy(), false).isEmpty(), "Load downstream gravity separator");
            h.runAfterDelay(350, () -> {
                var products = drain(plant);
                var plan = MineralProcesses.sort(feed);
                h.assertTrue(wheel.flowStatus() == WaterWheelFlow.Status.READY && products.size() == 2
                        && plant.items().getStackInSlot(0).isEmpty() && plant.progress() == 0 && plant.power().getEnergyStored() == 0,
                        "Natural water ticks and the actual shaft complete the eighty-work process without FE");
                for (int i = 0; i < products.size(); i++) h.assertTrue(ItemStack.matches(products.get(i), plan.products().get(i)), "Exact wheel-produced lot");
                h.succeed();
            });
        });
    }
}
