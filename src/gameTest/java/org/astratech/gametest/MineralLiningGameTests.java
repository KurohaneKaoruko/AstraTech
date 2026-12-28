package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.electrochemistry.engineering.MineralLiningProcess;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MineralLiningGameTests {
    private static final BlockPos FACTORY = new BlockPos(5, 1, 1);
    private static final ItemStack EMPTY = ItemStack.EMPTY;
    private static final long KG = EngineeringComponentMaterials.KG;

    private MineralLiningGameTests() { }

    @GameTest(template = "empty", batch = "mineral_lining_contract")
    public static void separatedOxidesMakeExistingLiningAndKeepBothActualRemainders(GameTestHelper h) {
        var quartz = packet(MaterialCatalog.QUARTZ, 2120 * KG + 1);
        var alumina = packet(MaterialCatalog.ALUMINIUM_OXIDE, 918 * KG + 1);
        var plan = EngineeringComponentProcess.prepare(Mode.LINING_BLEND, quartz, alumina, EMPTY, h.getLevel().registryAccess());
        h.assertTrue(plan != null && plan.products().size() == 3 && plan.products().get(0).is(ModContent.LINING_MIX.get())
                        && !plan.products().get(0).hasTag() && plan.uses().size() == 2
                        && read(plan.products().get(1)).equals(read(quartz).partition(525 * KG).remainder())
                        && read(plan.products().get(2)).equals(read(alumina).partition(102 * KG).remainder())
                        && sum(plan.products()).elementalComposition().equals(read(quartz).plus(read(alumina)).elementalComposition()),
                "Actual complementary mineral tails must not be rebuilt from default recipes");
        var altered = quartz.copy(); altered.getOrCreateTag().putBoolean("Unknown", true);
        for (var invalid : List.of(altered, new ItemStack(Items.SAND), new ItemStack(Items.QUARTZ),
                packet(MaterialCatalog.QUARTZ, 524 * KG),
                ImpurityMaterials.create(read(quartz).plus(EngineeringComponentMaterials.water(18))))) {
            var before = TestStackData.save(invalid);
            h.assertTrue(EngineeringComponentProcess.prepare(Mode.LINING_BLEND, invalid, alumina, EMPTY, h.getLevel().registryAccess()) == null
                            && before.equals(TestStackData.save(invalid)), "Only sufficient separated silica may enter; rejected NBT must remain");
        }
        h.assertTrue(EngineeringComponentProcess.prepare(Mode.LINING_BLEND, quartz,
                        new ItemStack(EngineeringComponentContent.SUGAR_BINDER.get()), EMPTY, h.getLevel().registryAccess()) == null
                        && EngineeringComponentProcess.prepare(Mode.LINING_BLEND, quartz, alumina,
                        packet(MaterialCatalog.WATER, KG), h.getLevel().registryAccess()) == null
                        && !MineralLiningProcess.acceptsAlumina(packet(MaterialCatalog.ALUMINIUM_OXIDE, 101 * KG)),
                "No sugar substitution, unused water, or insufficient alumina");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_lining_paid")
    public static void threeProductPreflightReloadAndSameTickKeepAllPaidBlendWork(GameTestHelper h) {
        var machine = factory(h);
        var quartz = packet(MaterialCatalog.QUARTZ, 2120 * KG);
        var alumina = packet(MaterialCatalog.ALUMINIUM_OXIDE, 918 * KG);
        h.assertTrue(machine.selectMode(Mode.LINING_BLEND), "Select blending");
        var before = machine.saveWithFullMetadata();
        h.assertTrue(machine.items().insertItem(0, quartz, true).isEmpty()
                        && machine.items().insertItem(1, alumina, true).isEmpty() && before.equals(machine.saveWithFullMetadata()),
                "Neither simulated mineral input can mutate the workstation");
        machine.items().insertItem(0, quartz, false); machine.items().insertItem(1, alumina, false);
        for (int i = 0; i < 4; i++) machine.energyStorage().receiveEnergy(400, false);
        var saved = machine.saveWithFullMetadata();
        for (int slot = 3; slot < 7; slot++) {
            var entry = TestStackData.save(new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get(), 64));
            entry.putInt("Slot", slot); saved.getCompound(ComponentWorkstationBlockEntity.STATE_KEY).getCompound("Inventory")
                    .getList("Items", Tag.TAG_COMPOUND).add(entry);
        }
        machine.loadCustomOnly(saved, h.getLevel().registryAccess());
        machine.items().extractItem(3, 64, false); machine.items().extractItem(4, 64, false);
        advance(h, machine, 1);
        h.assertTrue(machine.progress() == 0 && machine.energyStorage().getEnergyStored() == 1600,
                "Two free slots must not lose the third coproduct or pay work");
        machine.items().extractItem(5, 64, false); advance(h, machine, 37);
        var old = machine.items(); var power = machine.energyStorage();
        machine.loadCustomOnly(machine.saveWithFullMetadata(), h.getLevel().registryAccess()); machine.processTick();
        h.assertTrue(!machine.quarantined() && machine.progress() == 37 && machine.energyStorage().getEnergyStored() == 1008
                        && old.getStackInSlot(0).isEmpty() && power.receiveEnergy(512, false) == 0,
                "Same-tick reload keeps paid work and expires both old interfaces");
        advance(h, machine, 64);
        machine.loadCustomOnly(machine.saveWithFullMetadata(), h.getLevel().registryAccess());
        var products = drain(machine.items(), 3).stream().filter(stack -> !stack.is(EngineeringComponentContent.BAKED_CARBON_ANODE.get())).toList();
        h.assertTrue(!machine.quarantined() && products.size() == 3 && machine.energyStorage().getEnergyStored() == 0
                        && products.stream().anyMatch(stack -> read(stack).equals(read(quartz).partition(525 * KG).remainder()))
                        && products.stream().anyMatch(stack -> read(stack).equals(read(alumina).partition(102 * KG).remainder()))
                        && sum(products).elementalComposition().equals(read(quartz).plus(read(alumina)).elementalComposition()),
                "Exactly 1600 FE buys one batch with both original tails surviving output reload");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_lining_removal")
    public static void normalDismantlingRetainsBothMineralFeedsAndPaidBlendProgress(GameTestHelper h) {
        var machine = factory(h);
        var quartz = packet(MaterialCatalog.QUARTZ, 2120 * KG); var alumina = packet(MaterialCatalog.ALUMINIUM_OXIDE, 918 * KG);
        machine.selectMode(Mode.LINING_BLEND); machine.items().insertItem(0, quartz, false); machine.items().insertItem(1, alumina, false);
        for (int index = 0; index < 4; index++) machine.energyStorage().receiveEnergy(400, false);
        advance(h, machine, 31);
        var old = machine.items(); var power = machine.energyStorage();
        var area = new net.minecraft.world.phys.AABB(machine.getBlockPos()).inflate(.9);
        h.getLevel().destroyBlock(machine.getBlockPos(), true); machine.recoverOnRemoval();
        var drops = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, area);
        h.assertTrue(drops.size() == 1 && old.getStackInSlot(0).isEmpty() && old.getStackInSlot(1).isEmpty()
                        && !old.insertItem(1, alumina, false).isEmpty() && power.receiveEnergy(512, false) == 0,
                "A dismantled two-feed batch drops only its saved body and expires both old ports");
        var body = drops.get(0).getItem().copy(); drops.get(0).discard(); h.setBlock(FACTORY.below(), Blocks.STONE);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create(); var support = h.absolutePos(FACTORY.below());
            player.setPos(support.getCenter().add(0, 1, 2)); player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
            h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit))
                    .consumesAction() && body.isEmpty(), "Normal survival placement consumes the saved blend body");
        }
        ComponentWorkstationBlockEntity restored = TestStackData.getBlockEntity(h, FACTORY);
        h.assertTrue(!restored.quarantined() && restored.mode() == Mode.LINING_BLEND && restored.progress() == 31
                        && restored.energyStorage().getEnergyStored() == 1104
                        && ItemStack.matches(restored.items().getStackInSlot(0), quartz)
                        && ItemStack.matches(restored.items().getStackInSlot(1), alumina),
                "Both source packets and exactly the paid FE survive normal placement");
        advance(h, restored, 70); var products = drain(restored.items(), 3);
        h.assertTrue(products.size() == 3 && restored.energyStorage().getEnergyStored() == 0
                        && sum(products).elementalComposition().equals(read(quartz).plus(read(alumina)).elementalComposition()),
                "Restored blending finishes once using only the unspent original budget"); h.succeed();
    }

    @GameTest(template = "empty", batch = "mineral_lining_survival")
    public static void bauxiteAndQuartzOreBecomeAWorkingBrineVesselThroughRealMachines(GameTestHelper h) {
        var bauxite = MineralDeposits.deposits().stream().filter(rock -> rock.key().equals("bauxite")).findFirst().orElseThrow();
        var crusher = JawCrusherModuleGameTests.buildCrusher(h, new BlockPos(3, 8, 6), Direction.SOUTH);
        h.assertTrue(crusher.automationInventory().insertItem(0, bauxite.stack(), false).isEmpty(), "Real bauxite enters the jaw crusher");
        crusher.applyExternalWorkBudget(48); crusher.applyExternalWorkBudget(1);
        var crushed = crusher.automationInventory().extractItem(1, 1, false);
        var sorter = plant(h, new BlockPos(2, 2, 4), true);
        var sorted = runPlant(h, sorter, crushed, 120);
        var gibbsite = sorted.remove(0);
        var retained = new ArrayList<>(sorted);
        var furnace = plant(h, new BlockPos(10, 2, 4), false);
        var calcined = runPlant(h, furnace, gibbsite, 240);
        var alumina = calcined.remove(0); retained.addAll(calcined);
        h.assertTrue(read(alumina).totalMicrograms() == 918 * KG, "Actual gibbsite calcination must recover 918 kg alumina");
        var quartzOre = new ItemStack(GeologyContent.QUARTZ_ORE_ITEM.get());
        h.assertTrue(crusher.automationInventory().insertItem(0, quartzOre, false).isEmpty(), "Real quartz ore enters the same jaw crusher");
        crusher.applyExternalWorkBudget(48); crusher.applyExternalWorkBudget(1);
        var quartz = crusher.automationInventory().extractItem(1, 1, false);
        retained.addAll(drain(crusher.automationInventory(), 1));
        var silicaScale = scale(h, new BlockPos(0, 1, 0), MeteringProgram.LINING_QUARTZ, quartz);
        var aluminaScale = scale(h, new BlockPos(2, 1, 0), MeteringProgram.LINING_ALUMINA, alumina);
        var machine = factory(h); var fabrication = new WetElectrolysisSurvivalGameTests.Fabrication();
        var bricks = new ItemStack(ModContent.LINING_MIX.get(), 0);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            for (int index = 0; index < 4; index++) {
                var silicaDose = dose(h, silicaScale, player); var oxideDose = dose(h, aluminaScale, player);
                var result = WetElectrolysisSurvivalGameTests.program(h, machine, fabrication, Mode.LINING_BLEND, silicaDose, oxideDose, EMPTY);
                var brick = WetElectrolysisSurvivalGameTests.take(result, ModContent.LINING_MIX.get());
                h.assertTrue(result.isEmpty() && brick.getCount() == 1, "Exact metered oxides make one existing lining brick");
                if (bricks.isEmpty()) bricks = brick; else bricks.grow(1);
            }
        }
        retained.addAll(unload(h, silicaScale)); retained.addAll(unload(h, aluminaScale));
        var forming = packet(MaterialCatalog.WATER, 72 * KG); var check = packet(MaterialCatalog.WATER, KG);
        var green = WetElectrolysisSurvivalGameTests.program(h, machine, fabrication, Mode.VESSEL_PRESS, bricks, EMPTY, forming);
        var fired = WetElectrolysisSurvivalGameTests.program(h, machine, fabrication, Mode.VESSEL_FIRE,
                WetElectrolysisSurvivalGameTests.take(green, EngineeringComponentContent.GREEN_VESSEL.get()), EMPTY, EMPTY);
        retained.addAll(green);
        var checked = WetElectrolysisSurvivalGameTests.program(h, machine, fabrication, Mode.VESSEL_WATER,
                WetElectrolysisSurvivalGameTests.take(fired, EngineeringComponentContent.FIRED_VESSEL.get()), EMPTY, check);
        retained.addAll(fired);
        var vessel = WetElectrolysisSurvivalGameTests.take(checked, EngineeringComponentContent.CERAMIC_VESSEL.get()); retained.addAll(checked);
        var source = read(bauxite.stack()).plus(read(quartzOre)).plus(read(forming)).plus(read(check));
        h.assertTrue(fabrication.fe == 14080 && read(vessel).plus(sum(retained)).elementalComposition().equals(source.elementalComposition()),
                "Real ore, all gangue, calcination water, metering tails and vessel close; 6400 FE blend plus 7680 FE vessel");
        var plate = EngineeringItems.IRON_PLATE.toStack(); var wire = EngineeringItems.COPPER_WIRE.toStack();
        var body = WetElectrolysisSurvivalGameTests.craft(h, "brine_preparation_station",
                ElectrochemistryMachineContent.item(ElectrochemistryProcess.Stage.PREPARE_BRINE),
                List.of(plate, wire, plate, plate, vessel, plate, EMPTY, wire, EMPTY));
        h.assertTrue(MaterialProfiles.require(body).totalMicrograms() == 4506 * KG, "The existing brine station keeps its BOM");
        var brinePos = new BlockPos(4, 1, 1);
        h.setBlock(brinePos.below(), Blocks.STONE);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create(); var support = h.absolutePos(brinePos.below());
            player.setPos(support.getCenter().add(0, 1, 2)); player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
            h.assertTrue(!player.getAbilities().instabuild && ((BlockItem) body.getItem()).place(
                    new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                    "Survival placement consumes the actual mineral-vessel brine station");
        }
        ElectrochemistryMachineBlockEntity station = TestStackData.getBlockEntity(h, brinePos);
        ElectrochemistryFixtures.filter(h, brinePos, Direction.NORTH);
        station.items().insertItem(0, packet(MaterialCatalog.SODIUM_CHLORIDE, 234000), false);
        station.items().insertItem(1, packet(MaterialCatalog.WATER, 666000), false);
        WetElectrolysisSurvivalGameTests.advance(h); station.processTick(); WetElectrolysisSurvivalGameTests.advance(h); station.processTick();
        h.assertTrue(ElectrochemistryProcess.read(station.items().getStackInSlot(3)).totalMicrograms() == 900000,
                "The manufactured mineral vessel feeds the working brine station");
        System.out.println("MINERAL_LINING_CHAIN_PASS bauxite=1 quartz_ore=1 lining=4 blend_FE=6400 vessel_FE=7680 sorter_FE=1920 calcine_FE=7680 brine_ug=900000");
        h.succeed();
    }

    private static MineralPlantEntity plant(GameTestHelper h, BlockPos pos, boolean sorter) {
        if (sorter) {
            h.setBlock(pos, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(pos.east(), MineralProcessingContent.FINE_CHUTE.get()); h.setBlock(pos.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(pos.above(), MineralProcessingContent.SIZING_SCREEN.get()); h.setBlock(pos.north(), Blocks.IRON_BLOCK);
        } else {
            for (BlockPos part : BlockPos.betweenClosed(pos.offset(-1, 0, -2), pos.offset(1, 2, 0))) h.setBlock(part, ModContent.KILN_BRICKS.get());
            h.setBlock(pos, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(pos.north().above(), Blocks.AIR); h.setBlock(pos.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        }
        MineralPlantEntity result = TestStackData.getBlockEntity(h, pos); h.assertTrue(result.inspect().formed(), "Mineral machine structure formed"); return result;
    }

    private static List<ItemStack> runPlant(GameTestHelper h, MineralPlantEntity plant, ItemStack input, int ticks) {
        h.assertTrue(plant.items().insertItem(0, input, false).isEmpty(), "Mineral machine accepted actual upstream output");
        int supplied = 0;
        for (int tick = 0; tick < ticks; tick++) {
            WetElectrolysisSurvivalGameTests.advance(h); supplied += plant.power().receiveEnergy(plant.cost(), false);
            MineralPlantEntity.tick(h.getLevel(), plant.getBlockPos(), plant.getBlockState(), plant);
        }
        var products = drain(plant.items(), plant.items().getSlots() - 8);
        h.assertTrue(!products.isEmpty() && plant.progress() == 0 && plant.power().getEnergyStored() == 0
                        && supplied == ticks * plant.cost() && sum(products).elementalComposition().equals(read(input).elementalComposition()),
                "Actual mineral separation/calcination pays every step and conserves input");
        return products;
    }

    private static ProcessScaleEntity scale(GameTestHelper h, BlockPos pos, MeteringProgram mode, ItemStack input) {
        h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get()); h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        ProcessScaleEntity scale = TestStackData.getBlockEntity(h, pos);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create(); player.setPos(scale.getBlockPos().getCenter().add(0, 0, 2));
            for (int index = 0; index < mode.ordinal(); index++) scale.select(player);
        }
        h.assertTrue(scale.items(null).insertItem(0, input, false).isEmpty(), "Actual mineral batch enters its selected scale"); return scale;
    }

    private static ItemStack dose(GameTestHelper h, ProcessScaleEntity scale, net.minecraft.server.level.ServerPlayer player) {
        player.setPos(scale.getBlockPos().getCenter().add(0, 0, 2)); WetElectrolysisSurvivalGameTests.advance(h); scale.interact(player, EMPTY);
        var dose = scale.items(Direction.DOWN).extractItem(1, 1, false); h.assertTrue(!dose.isEmpty(), "Actual scale dispenses the mineral charge"); return dose;
    }

    private static List<ItemStack> unload(GameTestHelper h, ProcessScaleEntity scale) {
        var expected = scale.items(null).getStackInSlot(0); var result = new ArrayList<ItemStack>();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create(); player.setPos(scale.getBlockPos().getCenter().add(0, 0, 2)); player.setShiftKeyDown(true); scale.interact(player, EMPTY);
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                var stack = player.getInventory().getItem(slot); if (!stack.isEmpty() && ItemStack.matches(stack, expected)) result.add(stack.copy());
            }
        }
        h.assertTrue(result.size() == 1 && scale.items(null).getStackInSlot(0).isEmpty(), "Sneak unload returns the only actual mineral remainder"); return result;
    }
    private static ComponentWorkstationBlockEntity factory(GameTestHelper h) {
        h.setBlock(FACTORY, EngineeringComponentContent.COMPONENT_WORKSTATION.get()); return TestStackData.getBlockEntity(h, FACTORY);
    }
    private static void advance(GameTestHelper h, ComponentWorkstationBlockEntity machine, int ticks) {
        for (int index = 0; index < ticks; index++) { WetElectrolysisSurvivalGameTests.advance(h); machine.processTick();
            int p = machine.progress(), fe = machine.energyStorage().getEnergyStored(); machine.processTick();
            h.assertTrue(p == machine.progress() && fe == machine.energyStorage().getEnergyStored(), "Same-tick blending is inert"); }
    }
    private static List<ItemStack> drain(IItemHandler inventory, int start) {
        var result = new ArrayList<ItemStack>(); for (int slot = start; slot < inventory.getSlots(); slot++) {
            var stack = inventory.extractItem(slot, 64, false); if (!stack.isEmpty()) result.add(stack); } return result;
    }
    private static ItemStack packet(org.astratech.material.MaterialIdentity id, long mass) { return ImpurityMaterials.create(EngineeringComponentMaterials.ledger(id, mass)); }
    private static MaterialLedger read(ItemStack stack) { return EngineeringComponentProcess.read(stack); }
    private static MaterialLedger sum(List<ItemStack> stacks) { return stacks.stream().map(MineralLiningGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus); }
}
