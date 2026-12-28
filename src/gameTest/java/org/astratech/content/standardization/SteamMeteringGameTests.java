package org.astratech.content.standardization;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamMeteringGameTests {
    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void reverseHeadSelectsThirtyTwoChargesAndOneSavedStroke(GameTestHelper h) {
        var pos = new BlockPos(3, 1, 3);
        h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.EAST));
        h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        ProcessScaleEntity scale = TestStackData.getBlockEntity(h, pos);
        var top = scale.getBlockPos().above();
        var hit = new BlockHitResult(top.getCenter().add(0, 0, -.5), Direction.NORTH, top, false);
        var level = h.getLevel();
        var input = new ItemStack(Items.CHARCOAL, 2);
        var expected = MaterialStackPacking.readCanonicalStack(input.copyWithCount(1)).partition(69_632_000L);
        var side = scale.items(Direction.NORTH);
        var bottom = scale.items(Direction.DOWN);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(top.getCenter().add(0, -1, -2));
            player.setShiftKeyDown(true);
            for (var expectedProgram : new String[]{"CHARCOAL_40", "CHARCOAL_32"}) {
                h.assertTrue(player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction()
                        && scale.saveWithoutMetadata().getCompound("ProcessScale").getString("Program").equals(expectedProgram),
                        "Sneaking with an empty hand steps backwards to " + expectedProgram);
            }
            h.assertTrue(side.insertItem(0, input, true).getCount() == 1 && side.getStackInSlot(0).isEmpty()
                    && !side.insertItem(0, new ItemStack(Items.COAL), false).isEmpty() && scale.signal() == 0
                    && side.insertItem(0, input, false).getCount() == 1 && input.getCount() == 2 && scale.signal() == 15,
                    "Only one calibrated charcoal is taken, never coal or a simulated input");
            scale.select(player);
            h.assertTrue(scale.receiveWork(4, Direction.WEST, true) == 1 && bottom.getStackInSlot(1).isEmpty()
                    && scale.receiveWork(4, Direction.WEST, false) == 1 && scale.receiveWork(1, Direction.WEST, false) == 0,
                    "One metered stroke consumes one work unit without changing programmes");
            scale.select(player);
        }
        var saved = scale.saveWithFullMetadata();
        var restored = (ProcessScaleEntity)BlockEntity.loadStatic(scale.getBlockPos(), scale.getBlockState(), saved);
        level.removeBlockEntity(scale.getBlockPos());
        level.setBlockEntity(restored);
        h.assertTrue(restored.operational() && !scale.operational() && bottom.extractItem(1, 1, false).isEmpty()
                && restored.saveWithoutMetadata().getCompound("ProcessScale").equals(saved.getCompound("ProcessScale"))
                && saved.getCompound("ProcessScale").getString("Program").equals("CHARCOAL_32"), "Reload retains the output, tail and selector");
        var outlet = restored.items(Direction.DOWN);
        var dose = outlet.extractItem(1, 1, true);
        h.assertTrue(ItemStack.matches(dose, outlet.extractItem(1, 1, false)) && outlet.extractItem(1, 1, false).isEmpty()
                && restored.receiveWork(1, Direction.WEST, false) == 0 && restored.signal() == 15
                && ImpurityMaterials.requireContents(dose).equals(expected.portion())
                && ImpurityMaterials.requireContents(restored.items(null).getStackInSlot(0)).equals(expected.remainder()),
                "The real fuel split and rounding tail survive extraction; no second payment on this tick");
        var water = MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, 7_200_000L), 7_200_000L);
        var fuel = dose;
        for (int i = 0; i < 32; i++) {
            var plan = SteamEngineProcess.prepare(fuel, ImpurityMaterials.create(water));
            h.assertTrue(plan != null && water.equals(plan.internalWater()) && plan.waterRemainder().isEmpty(), "Actual fuel charge " + i);
            fuel = plan.fuelRemainder();
        }
        h.assertTrue(fuel.isEmpty(), "No hidden 33rd charge");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void noJoiningUnrelatedCharcoalOrRoundingUpShortFuel(GameTestHelper h) {
        var raw = MaterialStackPacking.readCanonicalStack(new ItemStack(Items.CHARCOAL));
        for (var program : new MeteringProgram[]{MeteringProgram.CHARCOAL, MeteringProgram.CHARCOAL_32, MeteringProgram.CHARCOAL_40}) {
            int charges = program == MeteringProgram.CHARCOAL ? 1 : program == MeteringProgram.CHARCOAL_32 ? 32 : 40;
            var mass = charges * 2_176_000L;
            var shortFuel = ImpurityMaterials.create(raw.partition(mass - 68).portion());
            var exact = ImpurityMaterials.create(raw.partition(mass).portion());
            var cut = program.prepare(exact);
            h.assertTrue(program.prepare(shortFuel) == null && program.accumulate(shortFuel, exact).isEmpty()
                    && cut != null && cut.coolant().isEmpty() && cut.remainder().isEmpty() && ItemStack.matches(cut.dose(), exact)
                    && program.validOutput(exact, 1) && !program.validOutput(exact, 2)
                    && program.step(false).step(true) == program, "Check one actual charcoal wrapper and exact output mass for " + program);
        }
        h.succeed();
    }
}
