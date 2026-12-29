package org.astratech.content.standardization;

import java.util.EnumMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.batteries.LeadAcidManufacturing;
import org.astratech.content.batteries.LeadAcidMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LeadAcidMeteringGameTests {
    private static final BlockPos POS = new BlockPos(2, 2, 2);
    private record Stop(MeteringProgram program, MaterialIdentity identity, long mass) { }
    private static final List<Stop> STOPS = List.of(
            new Stop(MeteringProgram.BATTERY_GRID, LeadAcidMaterials.LEAD, LeadAcidMaterials.GRID_MASS),
            new Stop(MeteringProgram.BATTERY_QUARTZ, MaterialCatalog.QUARTZ, LeadAcidMaterials.SEPARATOR_MASS + LeadAcidMaterials.VESSEL_MASS),
            new Stop(MeteringProgram.BATTERY_OXIDE, LeadAcidMaterials.LEAD_OXIDE, LeadAcidMaterials.OXIDE_MASS),
            new Stop(MeteringProgram.BATTERY_PASTE_ACID, LeadAcidMaterials.SULFURIC_ACID, LeadAcidMaterials.PASTE_ACID_MASS),
            new Stop(MeteringProgram.BATTERY_PASTE_WATER, LeadAcidMaterials.WATER, LeadAcidMaterials.PASTE_WATER_MASS),
            new Stop(MeteringProgram.BATTERY_FILL_ACID, LeadAcidMaterials.SULFURIC_ACID, LeadAcidMaterials.FILL_ACID_MASS),
            new Stop(MeteringProgram.BATTERY_FILL_WATER, LeadAcidMaterials.WATER, LeadAcidMaterials.FILL_WATER_MASS));

    private static MaterialLedger amount(MaterialIdentity identity, long mass) { return LeadAcidMaterials.amount(identity, mass); }
    private static ItemStack packet(MaterialLedger actual) { return ImpurityMaterials.create(actual); }
    private static MaterialLedger read(ItemStack stack) { return stack.isEmpty() ? MaterialLedger.EMPTY : ImpurityMaterials.requireContents(stack); }
    private static CompoundTag body(ProcessScaleEntity scale) { return scale.saveWithoutMetadata().getCompound("ProcessScale"); }
    private static String program(ProcessScaleEntity scale) { return body(scale).getString("Program"); }
    private static void time(GameTestHelper h, long tick) { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(tick); }
    private static void nextStroke(GameTestHelper h) { time(h, h.getLevel().getGameTime() + 4); }
    private static ProcessScaleEntity place(GameTestHelper h) {
        var world = h.getLevel();
        world.removeBlockEntity(h.absolutePos(POS));
        h.setBlock(POS, Blocks.AIR);
        h.setBlock(POS.below(), Blocks.STONE);
        h.setBlock(POS, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.NORTH));
        h.setBlock(POS.above(), MaterialBlocks.PORTIONING_UNIT.get());
        var scale = (ProcessScaleEntity) world.getBlockEntity(h.absolutePos(POS));
        h.assertTrue(scale != null && scale.operational(), "Place a real live metering scale and its portioning head");
        return scale;
    }
    private static ProcessScaleEntity reload(GameTestHelper h, ProcessScaleEntity scale) {
        var saved = scale.saveWithFullMetadata();
        var oldPort = scale.items(Direction.DOWN);
        var restored = (ProcessScaleEntity) BlockEntity.loadStatic(scale.getBlockPos(), scale.getBlockState(), saved);
        h.getLevel().removeBlockEntity(scale.getBlockPos());
        h.getLevel().setBlockEntity(restored);
        h.assertTrue(restored != null && restored.operational() && !scale.operational()
                && oldPort.extractItem(1, 1, false).isEmpty()
                && body(restored).equals(saved.getCompound("ProcessScale")),
                "Actual reload preserves selector, material and stroke clock while invalidating the old port");
        return restored;
    }
    private static void select(GameTestHelper h, ProcessScaleEntity scale, ServerPlayer player, ItemStack sample, MeteringProgram target) {
        player.setPos(scale.getBlockPos().getCenter());
        player.setShiftKeyDown(false);
        var before = sample.copy();
        for (int index = 0; !program(scale).equals(target.name()) && index <= MeteringProgram.values().length; index++)
            scale.select(player, sample);
        h.assertTrue(program(scale).equals(target.name()) && ItemStack.matches(sample, before),
                "Sample selection reaches the actual battery stop without consuming or relabeling its sample");
    }
    private static ItemStack product(GameTestHelper h, EngineeringComponentProcess.Plan plan, MaterialIdentity identity) {
        h.assertTrue(plan != null, "Actual metered materials produce the required manufacturing plan");
        return plan.products().stream().filter(stack -> {
            var actual = read(stack);
            return !actual.amountsMicrograms().isEmpty()
                    && actual.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity));
        }).findFirst().orElseThrow();
    }
    private static EngineeringComponentProcess.Plan plan(GameTestHelper h, EngineeringComponentProcess.Mode mode,
            ItemStack first, ItemStack second, ItemStack third) {
        return EngineeringComponentProcess.prepare(mode, first, second, third, h.getLevel().registryAccess());
    }
    private static EngineeringComponentProcess.Plan one(GameTestHelper h, EngineeringComponentProcess.Mode mode, ItemStack feed) {
        return plan(h, mode, feed, ItemStack.EMPTY, ItemStack.EMPTY);
    }

    @GameTest(template = "empty", batch = "lead_acid_metering")
    public static void repeatedActualSamplesCycleAllSevenBatteryStopsAndReverseWithoutConsumption(GameTestHelper h) {
        var scale = place(h);
        record Group(MaterialIdentity identity, MeteringProgram[] choices) { }
        var groups = List.of(
                new Group(LeadAcidMaterials.LEAD, new MeteringProgram[] {MeteringProgram.BATTERY_GRID}),
                new Group(MaterialCatalog.QUARTZ, new MeteringProgram[] {MeteringProgram.CERAMIC_SILICA,
                        MeteringProgram.PORCELAIN_QUARTZ, MeteringProgram.BATTERY_QUARTZ}),
                new Group(LeadAcidMaterials.LEAD_OXIDE, new MeteringProgram[] {MeteringProgram.BATTERY_OXIDE}),
                new Group(LeadAcidMaterials.SULFURIC_ACID, new MeteringProgram[] {MeteringProgram.BATTERY_PASTE_ACID, MeteringProgram.BATTERY_FILL_ACID}),
                new Group(LeadAcidMaterials.WATER, new MeteringProgram[] {MeteringProgram.WASH_WATER, MeteringProgram.PORCELAIN_WATER,
                        MeteringProgram.BATTERY_PASTE_WATER, MeteringProgram.BATTERY_FILL_WATER}));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(scale.getBlockPos().getCenter());
            for (var group : groups) {
                var sample = packet(amount(group.identity(), 2_000_000_000L));
                var original = sample.copy();
                player.setShiftKeyDown(false);
                for (var expected : group.choices()) {
                    scale.select(player, sample);
                    h.assertTrue(program(scale).equals(expected.name()), "Repeated actual samples select " + expected);
                }
                scale.select(player, sample);
                h.assertTrue(program(scale).equals(group.choices()[0].name()), "Forward sample selection wraps within compatible stops");
                player.setShiftKeyDown(true);
                scale.select(player, sample);
                h.assertTrue(program(scale).equals(group.choices()[group.choices().length - 1].name())
                        && ItemStack.matches(sample, original), "Sneaking reverses the same sample cycle without consuming the sample");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_metering")
    public static void everyBatteryStopMetersActualLotsAndSurvivesSimulationBlockedOutputSameTickAndReload(GameTestHelper h) {
        long originalTick = h.getLevel().getGameTime();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            for (var stop : STOPS) {
                var scale = place(h);
                // Repeated actual dose roots preserve their sampled basis, including the
                // fractional formula rounding in silica and the filled-cell water dose.
                var source = amount(stop.identity(), stop.mass()).times(2);
                var feed = packet(source);
                var expected = source.partition(stop.mass());
                select(h, scale, player, feed, stop.program());
                var inlet = scale.items(Direction.NORTH);
                var beforeInsert = scale.saveWithoutMetadata();
                h.assertTrue(inlet.insertItem(0, feed.copy(), true).isEmpty() && beforeInsert.equals(scale.saveWithoutMetadata()),
                        "Simulated insertion cannot consume or rewrite a real feed");
                h.assertTrue(inlet.insertItem(0, feed.copy(), false).isEmpty() && scale.signal() == 15,
                        "The selected real battery feed primes the physical metering head");
                var loaded = scale.saveWithoutMetadata();
                scale.select(player, feed);
                h.assertTrue(loaded.equals(scale.saveWithoutMetadata()), "A loaded scale cannot switch to another dose");
                scale = reload(h, scale);
                var beforeStroke = scale.saveWithoutMetadata();
                h.assertTrue(scale.receiveWork(0, Direction.SOUTH, false) == 0
                        && scale.receiveWork(1, Direction.NORTH, false) == 0
                        && scale.receiveWork(Integer.MAX_VALUE, Direction.SOUTH, true) == 1
                        && beforeStroke.equals(scale.saveWithoutMetadata()),
                        "Only the correct mechanical side quotes one stroke and simulation remains free");
                h.assertTrue(scale.receiveWork(Integer.MAX_VALUE, Direction.SOUTH, false) == 1, "One real work unit meters one physical dose");
                var paid = scale.saveWithoutMetadata();
                h.assertTrue(scale.receiveWork(1, Direction.SOUTH, false) == 0 && paid.equals(scale.saveWithoutMetadata()),
                        "Same-tick repeats cannot create another product");
                scale = reload(h, scale);
                nextStroke(h);
                var blocked = scale.saveWithoutMetadata();
                h.assertTrue(scale.signal() == 0 && scale.receiveWork(1, Direction.SOUTH, true) == 0
                        && scale.receiveWork(1, Direction.SOUTH, false) == 0 && blocked.equals(scale.saveWithoutMetadata()),
                        "An occupied dose outlet blocks further payment and material conversion even after its interval");
                var bottom = scale.items(Direction.DOWN);
                var beforeExtract = scale.saveWithoutMetadata();
                var quoted = bottom.extractItem(1, 1, true);
                h.assertTrue(!quoted.isEmpty() && beforeExtract.equals(scale.saveWithoutMetadata()), "Simulated output extraction leaves the physical dose intact");
                var dose = bottom.extractItem(1, 1, false);
                var tail = scale.items(null).getStackInSlot(0);
                h.assertTrue(ItemStack.matches(dose, quoted) && bottom.extractItem(1, 1, false).isEmpty()
                        && read(dose).equals(expected.portion()) && read(tail).equals(expected.remainder())
                        && read(dose).plus(read(tail)).elementalComposition().equals(source.elementalComposition())
                        && scale.items(null).getStackInSlot(2).isEmpty(),
                        "The actual dose and original complementary tail close exactly without an invented coolant output");
                h.assertTrue(scale.receiveWork(1, Direction.SOUTH, false) == 1, "Clearing the outlet allows the second already-available dose");
                var afterSecond = scale.saveWithoutMetadata();
                var second = scale.items(Direction.DOWN).extractItem(1, 1, false);
                h.assertTrue(read(second).equals(expected.remainder()) && scale.items(null).getStackInSlot(0).isEmpty()
                        && scale.receiveWork(1, Direction.SOUTH, false) == 0, "A second dose exhausts only the actual remaining material");
                h.assertTrue(afterSecond.getCompound("ProcessScale").getLong("LastStroke") == h.getLevel().getGameTime(),
                        "The second physical stroke records its actual world tick");
            }
        } finally { time(h, originalTick); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lead_acid_metering")
    public static void allSevenPhysicalMeteredDosesEnterTheCompleteRealCellManufacturingRoute(GameTestHelper h) {
        long originalTick = h.getLevel().getGameTime();
        var doses = new EnumMap<MeteringProgram, ItemStack>(MeteringProgram.class);
        ItemStack secondGrid = ItemStack.EMPTY;
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            for (var stop : STOPS) {
                var scale = place(h);
                var feed = packet(amount(stop.identity(), stop.mass()).times(2));
                select(h, scale, player, feed, stop.program());
                h.assertTrue(scale.items(Direction.NORTH).insertItem(0, feed, false).isEmpty()
                        && scale.receiveWork(1, Direction.SOUTH, false) == 1, "Meter actual manufacture feed for " + stop.program());
                doses.put(stop.program(), scale.items(Direction.DOWN).extractItem(1, 1, false));
                if (stop.program() == MeteringProgram.BATTERY_GRID) {
                    nextStroke(h);
                    h.assertTrue(scale.receiveWork(1, Direction.SOUTH, false) == 1, "Meter the second physical lead grid charge");
                    secondGrid = scale.items(Direction.DOWN).extractItem(1, 1, false);
                }
            }
        } finally { time(h, originalTick); }
        var firstGrid = product(h, one(h, EngineeringComponentProcess.Mode.LEAD_GRID_CAST, doses.get(MeteringProgram.BATTERY_GRID)), LeadAcidMaterials.GRID);
        var otherGrid = product(h, one(h, EngineeringComponentProcess.Mode.LEAD_GRID_CAST, secondGrid), LeadAcidMaterials.GRID);
        var preform = product(h, one(h, EngineeringComponentProcess.Mode.BATTERY_GLASS_FUSE, doses.get(MeteringProgram.BATTERY_QUARTZ)), LeadAcidMaterials.GLASS_PREFORM);
        var draw = one(h, EngineeringComponentProcess.Mode.SILICA_FIBER_DRAW, preform);
        var fiber = product(h, draw, LeadAcidMaterials.SILICA_FIBER);
        var separator = product(h, one(h, EngineeringComponentProcess.Mode.SILICA_SEPARATOR_FORM, fiber), LeadAcidMaterials.SEPARATOR);
        var vessel = product(h, one(h, EngineeringComponentProcess.Mode.BATTERY_VESSEL_FORM,
                product(h, draw, LeadAcidMaterials.GLASS_PREFORM)), LeadAcidMaterials.VESSEL);
        var paste = product(h, plan(h, EngineeringComponentProcess.Mode.LEAD_PASTE_MIX, doses.get(MeteringProgram.BATTERY_OXIDE),
                doses.get(MeteringProgram.BATTERY_PASTE_ACID), doses.get(MeteringProgram.BATTERY_PASTE_WATER)), LeadAcidMaterials.WET_PASTE);
        var pasted = product(h, plan(h, EngineeringComponentProcess.Mode.LEAD_PLATE_PASTE, paste, firstGrid, otherGrid), LeadAcidMaterials.WET_PLATES);
        var curedWet = product(h, one(h, EngineeringComponentProcess.Mode.LEAD_PLATE_CURE, pasted), LeadAcidMaterials.CURED_WET_PLATES);
        var dry = one(h, EngineeringComponentProcess.Mode.LEAD_PLATE_DRY, curedWet);
        var cured = product(h, dry, LeadAcidMaterials.CURED_PLATES);
        var recoveredWater = product(h, dry, LeadAcidMaterials.WATER);
        h.assertTrue(read(recoveredWater).equals(read(doses.get(MeteringProgram.BATTERY_PASTE_WATER))),
                "Actual metered forming water returns unchanged through the real drying recipe");
        var filled = product(h, plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_FILL, cured,
                doses.get(MeteringProgram.BATTERY_FILL_ACID), doses.get(MeteringProgram.BATTERY_FILL_WATER)), LeadAcidMaterials.FILLED_PLATES);
        var cell = product(h, plan(h, EngineeringComponentProcess.Mode.LEAD_CELL_ASSEMBLE, filled, separator, vessel), LeadAcidMaterials.CELL);
        var installation = LeadAcidManufacturing.install(cell);
        h.assertTrue(installation != null && LeadAcidManufacturing.validFixed(installation.fixed())
                && EngineeringComponentProcess.isProduct(cell), "All seven real metered feeds become an installable, persistable cell");
        h.assertTrue(installation.charge().receiveEnergy(400_000L, false) == 400_000L && installation.charge().formed(),
                "The cell built from physical scale outputs completes actual paid formation");
        h.succeed();
    }
}
