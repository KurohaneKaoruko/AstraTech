package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity.Result;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BrineRecoveryGameTests {
    private static final BlockPos POS = new BlockPos(2, 2, 2);

    private static ItemStack packet(MaterialIdentity id, long mass) {
        return ImpurityMaterials.create(ElectrochemistryMaterials.compoundLedger(id, mass));
    }

    private static ItemStack solution(MaterialIdentity id, MaterialLedger ledger) {
        return ImpurityMaterials.create(ElectrochemistryMaterials.solution(id, ledger));
    }

    private static ElectrochemistryMachineBlockEntity column(GameTestHelper h, BlockPos pos, Stage stage) {
        h.setBlock(pos.below(), ModContent.KILN_BRICKS.get());
        h.setBlock(pos, ElectrochemistryMachineContent.block(stage));
        h.setBlock(pos.above(), stage == Stage.PRECIPITATE_CALCITE ? MaterialBlocks.FILTER_HOUSING.get()
                : MaterialBlocks.CHEMICAL_MANIFOLD.get());
        h.setBlock(pos.above(2), Blocks.AIR);
        return org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
    }

    private static void feed(GameTestHelper h, ElectrochemistryMachineBlockEntity machine, int slot, ItemStack stack) {
        h.assertTrue(!stack.isEmpty() && machine.items().insertItem(slot, stack.copy(), true).isEmpty()
                        && machine.items().getStackInSlot(slot).isEmpty() && machine.items().insertItem(slot, stack, false).isEmpty(),
                "Actual output must be accepted by " + machine.stage() + " port " + slot);
    }

    private static void tick(GameTestHelper h, ElectrochemistryMachineBlockEntity machine) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
        machine.processTick();
    }

    private static void run(GameTestHelper h, ElectrochemistryMachineBlockEntity machine, int cost, int ticks) {
        int supplied = 0;
        for (int i = 0; i < ticks; i++) {
            supplied += machine.energyStorage().receiveEnergy(Math.min(48, cost - supplied), false);
            tick(h, machine);
            machine.processTick();
            h.assertTrue(machine.items().getStackInSlot(3).isEmpty(), "No early output or second step");
        }
        tick(h, machine);
        h.assertTrue(supplied == cost && machine.energyStorage().getEnergyStored() == 0 && machine.progress() == 0
                        && machine.result() == Result.COMPLETED, machine.stage() + " cost/commit: " + supplied + " " + machine.result());
    }

    @GameTest(template = "empty", batch = "brine_recovery")
    public static void recoveredLiquidActuallyRestartsElectrolysisAndPreservesAllStreams(GameTestHelper h) {
        var cell = column(h, POS, Stage.ELECTROLYZE);
        var absorber = column(h, POS.east(), Stage.SYNTHESIZE_AND_ABSORB);
        var digester = column(h, POS.south(), Stage.ACID_DIGEST_CALCITE);
        var carbonator = column(h, POS.south().east(), Stage.ABSORB_CARBON_DIOXIDE);
        var collector = column(h, POS.south(2), Stage.PRECIPITATE_CALCITE);
        var condenser = column(h, POS.south(2).east(), Stage.CONCENTRATE_BRINE);
        ElectrochemistryFixtures.gasLines(h, POS, Direction.NORTH, Direction.WEST);
        var initial = ElectrochemistryProcess.prepareBrine(packet(MaterialCatalog.SODIUM_CHLORIDE, 234_000), packet(MaterialCatalog.WATER, 666_000));
        var brine = initial.products().get(0);
        var water = packet(MaterialCatalog.WATER, 166_356);
        var cake = packet(MaterialCatalog.CALCIUM_CARBONATE, 100_000);
        var input = ElectrochemistryProcess.read(brine).plus(ElectrochemistryProcess.read(water)).plus(ElectrochemistryProcess.read(cake));
        feed(h, cell, 0, brine);
        run(h, cell, 1920, 160);
        feed(h, absorber, 0, cell.items().extractItem(5, 1, false));
        feed(h, absorber, 1, cell.items().extractItem(4, 1, false));
        feed(h, absorber, 2, water);
        feed(h, absorber, 4, packet(MaterialCatalog.WATER, 1_500_000));
        run(h, absorber, 12, 100);
        feed(h, digester, 0, absorber.items().extractItem(3, 1, false));
        feed(h, digester, 1, cake);
        h.setBlock(POS.south().above(), Blocks.AIR);
        tick(h, digester);
        h.assertTrue(digester.result() == Result.NEEDS_MANIFOLD && digester.progress() == 0, "No open offgas path");
        h.setBlock(POS.south().above(), MaterialBlocks.CHEMICAL_MANIFOLD.get());
        run(h, digester, 0, 100);
        feed(h, carbonator, 0, cell.items().extractItem(3, 1, false));
        feed(h, carbonator, 1, digester.items().extractItem(4, 1, false));
        run(h, carbonator, 0, 100);
        feed(h, collector, 0, digester.items().extractItem(3, 1, false));
        feed(h, collector, 1, carbonator.items().extractItem(3, 1, false));
        run(h, collector, 480, 120);
        var carbonate = collector.items().extractItem(3, 1, false);
        var dilute = collector.items().extractItem(4, 1, false);
        h.assertTrue(ElectrochemistryProcess.read(dilute).totalMicrograms() == 1_066_356L && !cell.items().isItemValid(0, dilute),
                "The filtrate contains both salt sources, but cannot enter the cell yet");
        feed(h, condenser, 0, dilute);
        run(h, condenser, 2400, 200);
        var concentrate = condenser.items().extractItem(3, 1, false);
        var distillate = condenser.items().extractItem(4, 1, false);
        var combined = ElectrochemistryProcess.read(concentrate).plus(ElectrochemistryProcess.read(distillate)).plus(ElectrochemistryProcess.read(carbonate));
        var warm = absorber.items().extractItem(5, 1, false);
        h.assertTrue(combined.elementalComposition().equals(input.elementalComposition())
                        && ElectrochemistryProcess.read(concentrate).totalMicrograms() == 900_000
                        && ElectrochemistryProcess.read(distillate).totalMicrograms() == 166_356
                        && ElectrochemistryProcess.read(carbonate).totalMicrograms() == 100_000
                        && ThermalWaterPackets.ledger(warm).totalMicrograms() == 1_500_000,
                "Recovered streams must balance independently from the cooling circuit");
        feed(h, digester, 1, carbonate);
        feed(h, condenser, 0, warm);
        run(h, condenser, 80, 80);
        var cold = condenser.items().extractItem(4, 1, false);
        h.assertTrue(ThermalWaterPackets.requireColdWater(cold).equals(ThermalWaterPackets.ledger(warm)), "Coolant lot changed during heat rejection");
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(Vec3.atCenterOf(absorber.getBlockPos()).add(0, 0, -2));
            absorber.interact(player, cold);
            absorber.interact(player, distillate);
            h.assertTrue(cold.isEmpty() && distillate.isEmpty() && ThermalWaterPackets.requireColdWater(absorber.items().getStackInSlot(4)).equals(ThermalWaterPackets.ledger(warm))
                    && ElectrochemistryProcess.read(absorber.items().getStackInSlot(2)).totalMicrograms() == 166_356, "Cold return must not displace solvent");
        }
        feed(h, cell, 0, concentrate);
        run(h, cell, 1200, 100);
        h.assertTrue(!cell.items().getStackInSlot(5).isEmpty() && !cell.items().getStackInSlot(4).isEmpty(), "Recovered brine must run the next paid pulse");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "brine_recovery_boundaries")
    public static void condenserRetainsHeatAcrossBlockageAndReloadAndRejectsCrossFeed(GameTestHelper h) {
        var unit = column(h, POS, Stage.CONCENTRATE_BRINE);
        var water = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 1);
        var actual = ElectrochemistryProcess.returnBrineContents();
        for (var bad : List.of(solution(ElectrochemistryMaterials.RETURN_BRINE, actual.plus(water)),
                solution(ElectrochemistryMaterials.PREPARED_BRINE, actual), ImpurityMaterials.create(actual), ImpurityMaterials.emptyPacket())) {
            h.assertTrue(!unit.items().insertItem(0, bad, false).isEmpty(), "Wrong concentration or wrapper must stay outside");
        }
        feed(h, unit, 0, solution(ElectrochemistryMaterials.RETURN_BRINE, actual.times(2)));
        unit.energyStorage().receiveEnergy(48, false);
        h.setBlock(POS.above(2), Blocks.STONE);
        tick(h, unit);
        h.assertTrue(unit.result() == Result.NEEDS_AIR && unit.energyStorage().getEnergyStored() == 48, "Obstructed cooling must stop heat payment");
        h.setBlock(POS.above(2), Blocks.AIR);
        for (int i = 0; i < 5; i++) tick(h, unit);
        h.assertTrue(unit.progress() == 4 && unit.result() == Result.NEEDS_FE, "Four paid heat steps only");
        var old = unit.items();
        var power = unit.energyStorage();
        var registries = h.getLevel().registryAccess();
        unit.loadCustomOnly(unit.saveWithoutMetadata(), registries);
        unit.processTick();
        h.assertTrue(!unit.quarantined() && unit.progress() == 4 && old.extractItem(0, 1, false).isEmpty()
                        && power.receiveEnergy(48, false) == 0, "Reload preserves paid work and expires old ports");
        h.setBlock(POS.below(), Blocks.COBBLESTONE);
        tick(h, unit);
        h.assertTrue(unit.result() == Result.NEEDS_BASE && unit.progress() == 4, "Foundation missing must hold the original liquid");
        h.setBlock(POS.below(), ModContent.KILN_BRICKS.get());
        run(h, unit, 2352, 196);
        unit.items().extractItem(3, 1, false);
        unit.energyStorage().receiveEnergy(48, false);
        tick(h, unit);
        h.assertTrue(unit.result() == Result.OUTPUT_BLOCKED && unit.energyStorage().getEnergyStored() == 48
                && ElectrochemistryProcess.read(unit.items().getStackInSlot(0)).totalMicrograms() == 1_066_356L, "A full water outlet must block a second batch");
        unit.items().extractItem(4, 1, false);
        tick(h, unit);
        h.assertTrue(unit.progress() == 1 && unit.energyStorage().getEnergyStored() == 36, "Clearing both outlets resumes once");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "coolant_recovery")
    public static void coolingRequiresRealWasteHeatAndSurvivesDismantling(GameTestHelper h) {
        var unit = column(h, POS, Stage.CONCENTRATE_BRINE);
        var source = ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 1_000_001)
                .plus(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 499_999));
        var warm = ThermalWaterPackets.createWarmWater(source);
        var altered = warm.copy();
        var data = MaterialStackData.customData(altered);
        data.getCompound("ThermalWaterBatch").putLong("HeatAbsorbedMilliJoules", 0);
        MaterialStackData.setCustomData(altered, data);
        h.assertTrue(!unit.items().isItemValid(0, altered) && !unit.items().isItemValid(0, ImpurityMaterials.create(source)),
                "Only a verified thermal batch may be cooled");
        feed(h, unit, 0, warm);
        unit.energyStorage().receiveEnergy(48, false);
        for (int i = 0; i < 19; i++) tick(h, unit);
        h.setBlock(POS.above(2), Blocks.STONE);
        tick(h, unit);
        h.assertTrue(unit.progress() == 19 && unit.energyStorage().getEnergyStored() == 29, "Cooling must pause without clearance");
        var old = unit.items();
        var oldPos = unit.getBlockPos();
        h.getLevel().destroyBlock(oldPos, true);
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(oldPos).inflate(0.75));
        h.assertTrue(drops.size() == 1 && old.extractItem(0, 1, false).isEmpty(), "All state travels in exactly one saved body");
        var body = drops.get(0).getItem().copy();
        drops.get(0).discard();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(oldPos.getCenter().add(0, 0, -2));
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(oldPos.below().getCenter().add(0, 0.5, 0), Direction.UP, oldPos.below(), false);
            h.assertTrue(body.getMaxStackSize() == 1 && ((BlockItem) body.getItem()).place(new BlockPlaceContext(player,
                    InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(), "Replace the non-stackable filled condenser");
        }
        unit = org.astratech.gametest.TestStackData.getBlockEntity(h, POS);
        h.assertTrue(!unit.quarantined() && unit.progress() == 19 && unit.energyStorage().getEnergyStored() == 29,
                "Cooling progress and stored power must resume together");
        h.setBlock(POS.above(2), Blocks.AIR);
        run(h, unit, 32, 61);
        var registries = h.getLevel().registryAccess();
        unit.loadCustomOnly(unit.saveWithoutMetadata(), registries);
        h.assertTrue(!unit.quarantined() && unit.items().getStackInSlot(3).isEmpty()
                && ThermalWaterPackets.requireColdWater(unit.items().extractItem(4, 1, false)).equals(source),
                "The exact two source lots return after heat rejection and reload");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void repeatedReturnBrinePreservesEveryWaterAndSaltVector(GameTestHelper h) {
        var brine = solution(ElectrochemistryMaterials.PREPARED_BRINE, ElectrochemistryProcess.brineContents());
        var water = packet(MaterialCatalog.WATER, 166_356);
        var cake = packet(MaterialCatalog.CALCIUM_CARBONATE, 100_000);
        var expected = ElectrochemistryProcess.read(brine).plus(ElectrochemistryProcess.read(water)).plus(ElectrochemistryProcess.read(cake));
        for (int cycle = 0; cycle < 12; cycle++) {
            var cell = ElectrochemistryProcess.electrolyze(brine, 353_150).products();
            var acid = ElectrochemistryProcess.synthesizeAndAbsorb(cell.get(2), cell.get(1), water).products().get(0);
            var digest = ElectrochemistryProcess.acidDigestCalcite(acid, cake).products();
            var soda = ElectrochemistryProcess.absorbCarbonDioxide(cell.get(0), digest.get(1)).products().get(0);
            var precipitate = ElectrochemistryProcess.precipitate(digest.get(0), soda).products();
            var condensate = ElectrochemistryProcess.concentrate(precipitate.get(1)).products();
            brine = condensate.get(0);
            water = condensate.get(1);
            cake = precipitate.get(0);
            var actual = ElectrochemistryProcess.read(brine).plus(ElectrochemistryProcess.read(water)).plus(ElectrochemistryProcess.read(cake));
            h.assertTrue(actual.elementalComposition().equals(expected.elementalComposition()) && actual.totalMicrograms() == 1_166_356,
                    "Conservation failed on recycle " + cycle);
        }
        h.succeed();
    }
}
