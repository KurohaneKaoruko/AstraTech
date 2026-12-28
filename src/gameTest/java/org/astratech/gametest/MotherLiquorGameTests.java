package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationProcess;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

import static org.astratech.content.electrochemistry.ElectrochemistryProcess.read;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MotherLiquorGameTests {
    private static final BlockPos SCALE = new BlockPos(3, 1, 3);

    private static ProcessScaleEntity scale(GameTestHelper h) {
        return scale(h, SCALE, 13);
    }

    private static ProcessScaleEntity scale(GameTestHelper h, BlockPos pos, int clicks) {
        h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get());
        h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        ProcessScaleEntity scale = org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(scale.getBlockPos().north().getCenter());
            for (int i = 0; i < clicks; i++) scale.select(player);
        }
        return scale;
    }

    private static ItemStack brine(MaterialLedger actual) {
        return ImpurityMaterials.create(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE, actual));
    }

    private static MaterialLedger contents(ItemStack packet) {
        return ElectrochemistryProcess.solutionContents(read(packet), ElectrochemistryMaterials.PREPARED_BRINE);
    }

    private static SolarCrystallizationProcess.Plan solar(boolean sampled) {
        var salt = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_000L);
        var water = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 666_000L);
        if (!sampled) return SolarCrystallizationProcess.plan(brine(salt.plus(water)));
        var s = salt.partition(46_800L);
        var w = water.partition(180_000L);
        return SolarCrystallizationProcess.plan(brine(s.portion().plus(s.remainder()).plus(w.portion()).plus(w.remainder())));
    }

    private static void reload(GameTestHelper h, ProcessScaleEntity scale) {
        var access = h.getLevel().registryAccess();
        var saved = scale.saveWithoutMetadata();
        scale.loadCustomOnly(saved, access);
        h.assertTrue(scale.operational() && scale.saveWithoutMetadata().equals(saved), "Restore exact scale state");
    }

    @GameTest(template = "empty", batch = "mother_liquor_cell_clock")
    public static void twoSolarReturnsFeedOnePaidCellWithTheirActualSaltAndWater(GameTestHelper h) {
        var a = solar(false);
        var b = solar(true);
        var first = a.motherLiquor();
        var second = b.motherLiquor();
        var combined = contents(first).plus(contents(second));
        h.assertTrue(!contents(first).equals(contents(second)) && !combined.equals(ElectrochemistryProcess.brineContents()),
                "Different source lots must make a default substitution detectable");
        var scale = scale(h);
        var old = scale.items(null);
        h.assertTrue(old.insertItem(0, first, false).isEmpty() && scale.signal() == 3
                        && scale.receiveWork(1, Direction.SOUTH, false) == 0, "One 450 mg return waits without payment");
        reload(h, scale);
        var input = scale.items(Direction.UP);
        h.assertTrue(ItemStack.matches(old.insertItem(0, second, false), second) && input.insertItem(0, second, true).isEmpty()
                        && scale.signal() == 3 && input.insertItem(0, second, false).isEmpty() && scale.signal() == 15,
                "Preview and stale references cannot deposit a second return");
        reload(h, scale);
        h.assertTrue(scale.receiveWork(1, Direction.SOUTH, true) == 1 && scale.items(null).getStackInSlot(1).isEmpty()
                        && scale.receiveWork(1, Direction.SOUTH, false) == 1 && scale.receiveWork(1, Direction.SOUTH, false) == 0,
                "Exactly one shaft stroke funds one return batch");
        reload(h, scale);
        var output = scale.items(Direction.DOWN).extractItem(1, 1, false);
        h.assertTrue(contents(output).equals(combined) && scale.items(null).getStackInSlot(0).isEmpty()
                        && scale.items(null).getStackInSlot(2).isEmpty() && scale.signal() == 0
                        && SolarCrystallizationProcess.plan(output) != null, "Usable brine with the exact original child lots");
        var pos = SCALE.east(2);
        h.setBlock(pos, ElectrochemistryMachineContent.block(Stage.ELECTROLYZE));
        ElectrochemistryFixtures.gasLines(h, pos, Direction.NORTH, Direction.SOUTH);
        ElectrochemistryMachineBlockEntity cell = org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
        h.assertTrue(cell.items().insertItem(0, output, false).isEmpty(), "Use the scale output directly");
        int received = 0;
        for (int i = 0; i <= 160; i++) {
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
            received += cell.energyStorage().receiveEnergy(1920 - received, false);
            cell.processTick();
        }
        h.assertTrue(received == 1920 && cell.energyStorage().getEnergyStored() == 0 && cell.items().getStackInSlot(0).isEmpty()
                        && cell.result() == ElectrochemistryMachineBlockEntity.Result.COMPLETED, "Run a complete cold cell pulse");
        var streams = read(cell.items().extractItem(3, 1, false)).plus(read(cell.items().extractItem(4, 1, false)))
                .plus(read(cell.items().extractItem(5, 1, false)));
        var all = streams.plus(read(a.crystals())).plus(read(b.crystals())).plus(a.emittedWater()).plus(b.emittedWater());
        h.assertTrue(streams.totalMicrograms() == 900_000L && all.totalMicrograms() == 1_800_000L
                        && all.elementalComposition().equals(read(a.input()).plus(read(b.input())).elementalComposition()),
                "Both trays, both gases, cell liquor, crystal salt and evaporated water close");
        System.out.println("MOTHER_REUSE_PASS input_ug=1800000 salt_ug=234000 vapor_ug=666000 brine_ug=900000 cell_FE=1920");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "metering_hoppers")
    public static void hopperFeedsTwoDistinctReturnsAndMotorPaysOnce(GameTestHelper h) {
        var scale = scale(h);
        var first = solar(false).motherLiquor();
        var second = solar(true).motherLiquor();
        h.setBlock(SCALE.west(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
        h.setBlock(SCALE.south(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.NORTH));
        h.setBlock(SCALE.south(2), NativePowerContent.ELECTRIC_MOTOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.NORTH));
        HopperBlockEntity hopper = org.astratech.gametest.TestStackData.getBlockEntity(h, SCALE.west());
        NativePowerBlockEntity motor = org.astratech.gametest.TestStackData.getBlockEntity(h, SCALE.south(2));
        h.assertTrue(motor.energyStorage(Direction.SOUTH).receiveEnergy(40, false) == 40, "Budget for two strokes");
        hopper.setItem(0, first.copy());
        h.runAfterDelay(12, () -> {
            h.assertTrue(hopper.isEmpty() && scale.signal() == 3 && motor.storedEnergy() == 40, "Wait for the second packet");
            var inlet = scale.items(Direction.WEST);
            h.assertTrue(inlet.insertItem(3, second, true).isEmpty() && inlet.extractItem(3, 1, false).isEmpty()
                            && ItemStack.matches(inlet.getStackInSlot(0), first) && scale.signal() == 3,
                    "Preview cannot consume the second packet or extract the first");
            reload(h, scale);
            h.assertTrue(ItemStack.matches(inlet.insertItem(3, second, false), second), "Old inlet expires on reload");
            hopper.setItem(0, second.copy());
        });
        h.runAfterDelay(36, () -> {
            var output = scale.items(Direction.DOWN).extractItem(1, 1, false);
            h.assertTrue(hopper.isEmpty() && motor.storedEnergy() == 20 && !output.isEmpty()
                            && contents(output).equals(contents(first).plus(contents(second))) && scale.signal() == 0,
                    "Different lots must pass through a real hopper into one paid dose");
        });
        h.runAfterDelay(48, () -> {
            h.assertTrue(motor.storedEnergy() == 20 && scale.items(null).getStackInSlot(1).isEmpty(), "No extra stroke or product");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "metering_hoppers")
    public static void hoppersTopUpWaterAndQuartzAcrossLotBoundaries(GameTestHelper h) {
        var quartz = scale(h, SCALE, 11);
        var water = scale(h, SCALE.south(2), 1);
        var small = SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 20_000_000);
        var large = SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 40_000_000);
        var wet = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 333_001);
        var extra = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 333_011);
        var feeder = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST);
        h.setBlock(SCALE.west(), feeder);
        h.setBlock(SCALE.south(2).west(), feeder);
        HopperBlockEntity dry = org.astratech.gametest.TestStackData.getBlockEntity(h, SCALE.west());
        HopperBlockEntity liquid = org.astratech.gametest.TestStackData.getBlockEntity(h, SCALE.south(2).west());
        dry.setItem(0, ImpurityMaterials.create(small));
        dry.setItem(1, ImpurityMaterials.create(large));
        liquid.setItem(0, ImpurityMaterials.create(wet));
        liquid.setItem(1, ImpurityMaterials.create(extra));
        h.runAfterDelay(32, () -> {
            h.assertTrue(dry.isEmpty() && liquid.isEmpty() && quartz.signal() == 15 && water.signal() == 15,
                    "Both hoppers must deliver both lots");
            h.assertTrue(quartz.receiveWork(1, Direction.SOUTH, false) == 1 && water.receiveWork(1, Direction.SOUTH, false) == 1,
                    "Each charge takes one stroke");
            var measured = read(quartz.items(Direction.DOWN).extractItem(1, 1, false));
            var dose = read(water.items(Direction.DOWN).extractItem(1, 1, false));
            var tail = read(water.items(Direction.WEST).getStackInSlot(0));
            h.assertTrue(measured.equals(small.plus(large)) && dose.totalMicrograms() == 666_000 && tail.totalMicrograms() == 12
                            && dose.plus(tail).elementalComposition().equals(wet.plus(extra).elementalComposition()),
                    "Preserve the quartz lots and every microgram of water");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "mother_liquor")
    public static void playerCanRecoverDistinctReturnsThenCombineAndCollectOnce(GameTestHelper h) {
        var scale = scale(h);
        var first = solar(false).motherLiquor();
        var second = solar(true).motherLiquor();
        var expected = ImpurityMaterials.create(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE,
                contents(first).plus(contents(second))));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(scale.getBlockPos().north().getCenter());
            var items = player.getInventory().items;
            scale.interact(player, first.copy());
            scale.interact(player, ItemStack.EMPTY);
            h.assertTrue(scale.signal() == 3 && items.stream().noneMatch(s -> ItemStack.matches(s, expected)),
                    "An empty hand cannot process a single return");
            scale.interact(player, second.copy());
            reload(h, scale);
            player.setShiftKeyDown(true);
            scale.interact(player, ItemStack.EMPTY);
            player.setShiftKeyDown(false);
            for (var original : List.of(first, second)) {
                var packet = items.stream().filter(s -> ItemStack.matches(s, original)).findFirst().orElseThrow();
                scale.interact(player, packet);
                h.assertTrue(packet.isEmpty(), "Reload each recovered original packet once");
            }
            scale.interact(player, ItemStack.EMPTY);
            reload(h, scale);
            h.assertTrue(ItemStack.matches(scale.items(null).getStackInSlot(1), expected)
                            && items.stream().noneMatch(s -> ItemStack.matches(s, expected)), "Manual work precedes collection");
            scale.interact(player, ItemStack.EMPTY);
            scale.interact(player, ItemStack.EMPTY);
            h.assertTrue(items.stream().filter(s -> ItemStack.matches(s, expected)).count() == 1
                            && scale.signal() == 0 && scale.items(null).extractItem(1, 1, false).isEmpty(),
                    "One collected packet, no second output for the hopper");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mother_liquor")
    public static void invalidLiquidsCannotChangeOrBypassAnUnpaidPair(GameTestHelper h) {
        var scale = scale(h);
        var input = scale.items(null);
        var good = solar(false).motherLiquor();
        var changed = good.copy();
        TestStackData.setCustomName(changed, Component.literal("sample"));
        var wrong = brine(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 117_001L)
                .plus(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 332_999L)));
        var foreign = ImpurityMaterials.create(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.RETURN_BRINE, contents(good)));
        h.assertTrue(input.insertItem(0, good, false).isEmpty(), "The half-dose must enter");
        for (var bad : List.of(wrong, foreign, changed, good.copyWithCount(2), solar(false).input(), ImpurityMaterials.create(contents(good)))) {
            h.assertTrue(!input.isItemValid(0, bad) && ItemStack.matches(input.insertItem(0, bad, false), bad)
                            && ItemStack.matches(input.getStackInSlot(0), good) && scale.signal() == 3, "Reject invalid return intact");
        }
        h.assertTrue(input.insertItem(0, good.copy(), false).isEmpty() && scale.signal() == 15
                        && ItemStack.matches(input.insertItem(0, good.copy(), false), good), "No third return");
        reload(h, scale);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(scale.getBlockPos().north().getCenter());
            player.setShiftKeyDown(true);
            scale.interact(player, ItemStack.EMPTY);
            long returned = player.getInventory().items.stream().filter(s -> ItemStack.matches(s, good)).count();
            h.assertTrue(returned == 2 && scale.signal() == 0 && scale.receiveWork(1, Direction.SOUTH, false) == 0,
                    "Cancel returns two original 450 mg packets without issuing a 900 mg batch");
        }
        h.succeed();
    }
}
