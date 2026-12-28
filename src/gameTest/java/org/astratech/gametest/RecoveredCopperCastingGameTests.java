package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.electrochemistry.engineering.RecoveredCopperCastingProcess;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class RecoveredCopperCastingGameTests {
    private static final BlockPos FACTORY = new BlockPos(5, 1, 1);
    private static final ItemStack EMPTY = ItemStack.EMPTY;
    private static final long KG = EngineeringComponentMaterials.KG;
    private static final long INGOT = RecoveredCopperCastingProcess.CHARGE_MICROGRAMS;

    private RecoveredCopperCastingGameTests() { }

    @GameTest(template = "empty", batch = "copper_cast_contract")
    public static void separatedCopperCastsOnlyVanillaIngotAndKeepsActualMicrogramTail(GameTestHelper h) {
        var source = copper(INGOT + 1);
        var plan = EngineeringComponentProcess.prepare(Mode.COPPER_CAST, source, EMPTY, EMPTY, h.getLevel().registryAccess());
        h.assertTrue(plan != null && plan.uses().size() == 1 && plan.products().size() == 2
                        && plan.products().get(0).is(Items.COPPER_INGOT) && plan.products().get(0).getCount() == 1
                        && !plan.products().get(0).hasTag()
                        && read(plan.products().get(1)).equals(read(source).partition(INGOT).remainder())
                        && sum(plan.products()).equals(read(source)),
                "Form change uses the vanilla instance and preserves the actual elemental lot and 1 ug tail");
        var altered = source.copy(); altered.getOrCreateTag().putBoolean("Unknown", true);
        for (var invalid : List.of(altered, copper(INGOT - 1), source.copyWithCount(2), new ItemStack(Items.COPPER_INGOT),
                new ItemStack(Items.RAW_COPPER), packet(MaterialCatalog.COPPER_OXIDE, INGOT),
                ImpurityMaterials.create(read(source).plus(EngineeringComponentMaterials.water(1))))) {
            var before = TestStackData.save(invalid);
            h.assertTrue(EngineeringComponentProcess.prepare(Mode.COPPER_CAST, invalid, EMPTY, EMPTY, h.getLevel().registryAccess()) == null
                    && before.equals(TestStackData.save(invalid)), "Unqualified or insufficient copper stays untouched");
        }
        h.assertTrue(EngineeringComponentProcess.prepare(Mode.COPPER_CAST, source,
                new ItemStack(EngineeringComponentContent.SUGAR_BINDER.get()), EMPTY, h.getLevel().registryAccess()) == null
                && EngineeringComponentProcess.prepare(Mode.COPPER_CAST, source, EMPTY,
                packet(MaterialCatalog.WATER, KG), h.getLevel().registryAccess()) == null, "Casting does not accept an unused binder or solvent");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "copper_cast_paid")
    public static void blockedTailSimulationAndSameTickReloadPreserveEveryPaidStep(GameTestHelper h) {
        var machine = factory(h); var source = copper(INGOT + 1);
        h.assertTrue(machine.selectMode(Mode.COPPER_CAST), "Select copper casting");
        var before = machine.saveWithFullMetadata();
        h.assertTrue(machine.items().insertItem(0, source, true).isEmpty() && before.equals(machine.saveWithFullMetadata()), "Casting simulation cannot reserve material");
        machine.items().insertItem(0, source, false); fund(h, machine);
        var full = machine.saveWithFullMetadata();
        for (int slot = 3; slot < 7; slot++) {
            var entry = TestStackData.save(new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get(), 64));
            entry.putInt("Slot", slot); full.getCompound(ComponentWorkstationBlockEntity.STATE_KEY).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(entry);
        }
        machine.loadCustomOnly(full, h.getLevel().registryAccess()); machine.items().extractItem(3, 64, false); advance(h, machine, 1);
        h.assertTrue(machine.progress() == 0 && machine.energyStorage().getEnergyStored() == 2560, "One free slot cannot discard the copper tail or pay work");
        machine.items().extractItem(4, 64, false); advance(h, machine, 37);
        var old = machine.items(); var power = machine.energyStorage();
        machine.loadCustomOnly(machine.saveWithFullMetadata(), h.getLevel().registryAccess()); machine.processTick();
        h.assertTrue(!machine.quarantined() && machine.progress() == 37 && machine.energyStorage().getEnergyStored() == 1968
                        && old.getStackInSlot(0).isEmpty() && power.receiveEnergy(512, false) == 0,
                "Saved casting expires old leases and cannot repay work in the same tick");
        advance(h, machine, 124); machine.loadCustomOnly(machine.saveWithFullMetadata(), h.getLevel().registryAccess());
        var products = drain(machine.items(), 3).stream().filter(stack -> !stack.is(EngineeringComponentContent.BAKED_CARBON_ANODE.get())).toList();
        h.assertTrue(!machine.quarantined() && products.size() == 2 && machine.energyStorage().getEnergyStored() == 0
                && products.stream().anyMatch(stack -> stack.is(Items.COPPER_INGOT)) && sum(products).equals(read(source)), "Exactly 2560 FE makes one ingot plus its actual tail, also after output reload");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "copper_cast_removal")
    public static void normalDismantlingAndSurvivalPlacementRetainCopperAndPaidCasting(GameTestHelper h) {
        var machine = factory(h); var source = copper(INGOT + 1);
        machine.selectMode(Mode.COPPER_CAST); machine.items().insertItem(0, source, false); fund(h, machine); advance(h, machine, 31);
        var old = machine.items(); var power = machine.energyStorage();
        var area = new net.minecraft.world.phys.AABB(machine.getBlockPos()).inflate(.9);
        h.getLevel().destroyBlock(machine.getBlockPos(), true); machine.recoverOnRemoval();
        var drops = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, area);
        h.assertTrue(drops.size() == 1 && old.getStackInSlot(0).isEmpty() && !old.insertItem(0, source, false).isEmpty()
                && power.receiveEnergy(512, false) == 0, "Dismantling drops only the funded saved body and expires its ports");
        var body = drops.get(0).getItem().copy(); drops.get(0).discard();
        try (var players = new GameTestPlayers(h)) { place(h, players.create(), FACTORY, body); }
        ComponentWorkstationBlockEntity restored = TestStackData.getBlockEntity(h, FACTORY);
        h.assertTrue(!restored.quarantined() && restored.mode() == Mode.COPPER_CAST && restored.progress() == 31
                && restored.energyStorage().getEnergyStored() == 2064 && ItemStack.matches(restored.items().getStackInSlot(0), source), "Normal replacement restores precisely the unpaid copper and remaining FE");
        advance(h, restored, 130);
        h.assertTrue(sum(drain(restored.items(), 3)).equals(read(source)) && restored.energyStorage().getEnergyStored() == 0, "The restored batch completes once without extra funding"); h.succeed();
    }

    @GameTest(template = "empty", batch = "copper_cast_chain")
    public static void sixCupriteOresBecomeVanillaCopperAndAWorkingNativeShaft(GameTestHelper h) {
        var rock = MineralDeposits.deposits().stream().filter(deposit -> deposit.key().equals("cuprite")).findFirst().orElseThrow();
        var crusher = JawCrusherModuleGameTests.buildCrusher(h, new BlockPos(3, 8, 6), Direction.SOUTH);
        var sorter = plant(h, new BlockPos(2, 2, 4), true); var furnace = plant(h, new BlockPos(10, 2, 4), false);
        var recovered = new ArrayList<ItemStack>(); var retained = new ArrayList<ItemStack>();
        for (int batch = 0; batch < 6; batch++) {
            h.assertTrue(crusher.automationInventory().insertItem(0, rock.stack(), false).isEmpty(), "Cuprite ore enters its real crusher");
            crusher.applyExternalWorkBudget(48); crusher.applyExternalWorkBudget(1);
            var sorted = runPlant(h, sorter, crusher.automationInventory().extractItem(1, 1, false), EMPTY, 80);
            var reduced = runPlant(h, furnace, sorted.remove(0), new ItemStack(Items.CHARCOAL), 240); retained.addAll(sorted);
            var copper = reduced.remove(0); recovered.add(copper); retained.addAll(reduced);
            h.assertTrue(read(copper).totalMicrograms() == 172_800_000_000L, "Actual cuprite reduction returns 172.8 kg copper per ore");
        }
        BlockPos scalePos = new BlockPos(0, 1, 0); h.setBlock(scalePos, MaterialBlocks.PROCESS_SCALE.get()); h.setBlock(scalePos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        ProcessScaleEntity scale = TestStackData.getBlockEntity(h, scalePos);
        var machine = factory(h); ItemStack ingot;
        try (var players = new GameTestPlayers(h)) {
            var player = players.create(); player.setPos(scale.getBlockPos().getCenter().add(0, 0, 2));
            for (int mode = 0; mode < MeteringProgram.CASTING_COPPER.ordinal(); mode++) scale.select(player);
            for (int batch = 0; batch < recovered.size(); batch++) {
                var before = scale.saveWithFullMetadata();
                h.assertTrue(scale.items(null).insertItem(0, recovered.get(batch), true).isEmpty() && before.equals(scale.saveWithFullMetadata())
                        && scale.items(null).insertItem(0, recovered.get(batch), false).isEmpty(), "The real scale accumulates each actual copper lot, not simulated copies");
                h.assertTrue(scale.signal() == (batch == 5 ? 15 : 3), "Only six recovered lots can fund the existing ingot mass");
            }
            var original = read(scale.items(null).getStackInSlot(0)); var old = scale.items(null);
            scale.loadCustomOnly(scale.saveWithFullMetadata(), h.getLevel().registryAccess());
            h.assertTrue(old.getStackInSlot(0).isEmpty() && scale.signal() == 15, "Accumulated copper survives reload and expires its prior lease");
            WetElectrolysisSurvivalGameTests.advance(h); scale.interact(player, EMPTY);
            var dose = scale.items(Direction.DOWN).extractItem(1, 1, false);
            h.assertTrue(read(dose).equals(original.partition(INGOT).portion()), "The casting dose is cut from actual copper");
            player.setShiftKeyDown(true); scale.interact(player, EMPTY); player.setShiftKeyDown(false);
            var tail = read(scale.items(null).getStackInSlot(0)); h.assertTrue(tail.amountsMicrograms().isEmpty(), "Sneak unload removes the sole copper tail");
            var expected = original.partition(INGOT).remainder(); boolean found = false;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                var candidate = player.getInventory().getItem(slot);
                if (!candidate.isEmpty() && ImpurityMaterials.contents(candidate).isPresent() && read(candidate).equals(expected)) {
                    retained.add(player.getInventory().removeItem(slot, 1)); found = true; break;
                }
            }
            h.assertTrue(found && expected.totalMicrograms() == 28_800_000_000L, "Player recovers the actual 28.8 kg excess copper");
            var fabrication = new WetElectrolysisSurvivalGameTests.Fabrication();
            var products = WetElectrolysisSurvivalGameTests.program(h, machine, fabrication, Mode.COPPER_CAST, dose, EMPTY, EMPTY);
            ingot = WetElectrolysisSurvivalGameTests.take(products, Items.COPPER_INGOT);
            h.assertTrue(products.isEmpty() && fabrication.fe == 2560, "One actual metered charge casts one vanilla ingot");
            h.assertTrue(read(ingot).plus(sum(retained)).elementalComposition().equals(read(rock.stack().copyWithCount(6))
                    .plus(read(new ItemStack(Items.CHARCOAL, 6))).elementalComposition()), "Every gas, mineral tail, ash and excess carbon/copper remains");
            var pressPos = new BlockPos(1, 1, 7); h.setBlock(pressPos, FormingContent.MANUAL_FORMING_PRESS.get());
            FormingBlockEntity press = TestStackData.getBlockEntity(h, pressPos);
            h.assertTrue(press.automationInventory().insertItem(0, ingot, false).isEmpty(), "Real forming accepts the exact vanilla output");
            player.setPos(press.getBlockPos().getCenter().add(0, 0, 2)); player.containerMenu = press.createMenu(25, player.getInventory(), player);
            var recipes = press.recipes(); int rodRecipe = -1;
            for (int i = 0; i < recipes.size(); i++) if (recipes.get(i).id().getPath().equals("forming/copper_rod")) rodRecipe = i;
            h.assertTrue(rodRecipe >= 0 && press.selectRecipe(player, rodRecipe), "Select the loaded rod recipe");
            for (int stroke = 0; stroke < 10; stroke++) {
                for (int wait = 0; wait < FormingBlockEntity.STROKE_INTERVAL; wait++) WetElectrolysisSurvivalGameTests.advance(h);
                h.assertTrue(((FormingMenu) player.containerMenu).clickMenuButton(player, FormingMenu.APPLY_STROKE), "Explicit real manual stroke works the recovered copper");
            }
            var rods = press.automationInventory().extractItem(1, 4, false); player.containerMenu = player.inventoryMenu;
            h.assertTrue(rods.is(EngineeringItems.COPPER_ROD.get()) && rods.getCount() == 4
                    && MaterialProfiles.require(rods).times(rods.getCount()).equals(read(ingot).elementalComposition())
                    && !MaterialProfiles.isRefiningAllowed(rods), "Casting output becomes four mass-preserving structural rods without granting a refining identity");
            var iron = new ItemStack(Items.IRON_INGOT);
            var shaft = WetElectrolysisSurvivalGameTests.craft(h, "native_shaft", NativePowerContent.NATIVE_SHAFT.get().asItem(),
                    List.of(EMPTY, rods.split(1), EMPTY, iron, rods.split(1), iron, EMPTY, rods.split(1), EMPTY));
            h.assertTrue(rods.getCount() == 1 && MaterialProfiles.require(rods).totalMicrograms() == 252 * KG
                    && MaterialProfiles.require(shaft).plus(MaterialProfiles.require(rods)).equals(
                            read(ingot).elementalComposition().plus(MaterialProfiles.require(iron).times(2)))
                    && !MaterialProfiles.isRefiningAllowed(shaft), "Actual shaft and retained fourth rod conserve all copper and both iron ingots");
            var sourcePos = new BlockPos(6, 1, 8); var shaftPos = sourcePos.east();
            place(h, player, shaftPos, shaft);
            h.assertTrue(h.getBlockState(shaftPos).getValue(NativePowerBlock.FACING) == Direction.EAST, "Actual survival shaft faces the route");
            h.setBlock(sourcePos, NativePowerContent.HAND_DRIVE.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            h.setBlock(sourcePos.east(2), NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            h.setBlock(sourcePos.east(3), NativePowerContent.POWER_BUFFER.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            NativePowerBlockEntity hand = TestStackData.getBlockEntity(h, sourcePos), generator = TestStackData.getBlockEntity(h, sourcePos.east(2)),
                    buffer = TestStackData.getBlockEntity(h, sourcePos.east(3)); player.setPos(hand.getBlockPos().getCenter().add(0, 0, 2));
            h.assertTrue(hand.crank(player), "Real player funds exactly four work units");
            for (int tick = 0; tick < 3; tick++) { WetElectrolysisSurvivalGameTests.advance(h);
                for (var endpoint : List.of(hand, generator, buffer)) NativePowerBlockEntity.serverTick(h.getLevel(), endpoint.getBlockPos(), endpoint.getBlockState(), endpoint); }
            h.assertTrue(buffer.storedEnergy() == 48 && hand.storedWork() == 0 && generator.storedWork() == 0, "The mineral-copper shaft actually transfers four units into 48 FE");
        }
        System.out.println("RECOVERED_COPPER_CHAIN_PASS cuprite=6 copper_kg=1036.8 vanilla_ingot=1 tail_copper_kg=28.8 casting_FE=2560 shaft_generated_FE=48"); h.succeed();
    }

    private static MineralPlantEntity plant(GameTestHelper h, BlockPos pos, boolean sorter) {
        if (sorter) {
            h.setBlock(pos, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(pos.east(), MineralProcessingContent.FINE_CHUTE.get()); h.setBlock(pos.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(pos.above(), MineralProcessingContent.SIZING_SCREEN.get()); h.setBlock(pos.north(), Blocks.IRON_BLOCK);
        } else {
            for (var part : BlockPos.betweenClosed(pos.offset(-1, 0, -2), pos.offset(1, 2, 0))) h.setBlock(part, ModContent.KILN_BRICKS.get());
            h.setBlock(pos, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(pos.north().above(), Blocks.AIR); h.setBlock(pos.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        }
        MineralPlantEntity result = TestStackData.getBlockEntity(h, pos); h.assertTrue(result.inspect().formed(), "Mineral production structure formed"); return result;
    }
    private static List<ItemStack> runPlant(GameTestHelper h, MineralPlantEntity machine, ItemStack feed, ItemStack reagent, int ticks) {
        h.assertTrue(machine.items().insertItem(0, feed, false).isEmpty()
                && (reagent.isEmpty() || machine.items().insertItem(1, reagent, false).isEmpty()), "Actual mineral inputs accepted");
        for (int tick = 0; tick < ticks; tick++) { WetElectrolysisSurvivalGameTests.advance(h);
            h.assertTrue(machine.power().receiveEnergy(machine.cost(), false) == machine.cost(), "Pay each mineral work step");
            MineralPlantEntity.tick(h.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine); }
        var products = drain(machine.items(), machine.items().getSlots() - 8);
        h.assertTrue(machine.progress() == 0 && machine.power().getEnergyStored() == 0 && !products.isEmpty()
                && sum(products).elementalComposition().equals(read(feed).plus(read(reagent)).elementalComposition()), "Mineral devices retain every actual output and consume only funded work"); return products;
    }
    private static void place(GameTestHelper h, net.minecraft.server.level.ServerPlayer player, BlockPos pos, ItemStack body) {
        h.setBlock(pos.below(), Blocks.STONE); var support = h.absolutePos(pos.below());
        player.setPos(support.getCenter().add(2, 1, 0)); player.setYRot(90); player.setYHeadRot(90); player.setXRot(0); player.setItemInHand(InteractionHand.MAIN_HAND, body);
        var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
        h.assertTrue(!player.getAbilities().instabuild && ((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit))
                .consumesAction() && body.isEmpty(), "Normal survival placement consumes the actual crafted or recovered body");
    }
    private static ComponentWorkstationBlockEntity factory(GameTestHelper h) { h.setBlock(FACTORY, EngineeringComponentContent.COMPONENT_WORKSTATION.get()); return TestStackData.getBlockEntity(h, FACTORY); }
    private static void fund(GameTestHelper h, ComponentWorkstationBlockEntity machine) { for (int i = 0; i < 5; i++) h.assertTrue(machine.energyStorage().receiveEnergy(512, false) == 512, "Fund exactly 2560 FE"); }
    private static void advance(GameTestHelper h, ComponentWorkstationBlockEntity machine, int ticks) {
        for (int tick = 0; tick < ticks; tick++) { WetElectrolysisSurvivalGameTests.advance(h); machine.processTick();
            int progress = machine.progress(), energy = machine.energyStorage().getEnergyStored(); machine.processTick();
            h.assertTrue(machine.progress() == progress && machine.energyStorage().getEnergyStored() == energy, "Duplicate same-tick casting is inert"); }
    }
    private static List<ItemStack> drain(IItemHandler inventory, int start) { var result = new ArrayList<ItemStack>();
        for (int slot = start; slot < inventory.getSlots(); slot++) { var stack = inventory.extractItem(slot, 64, false); if (!stack.isEmpty()) result.add(stack); } return result; }
    private static MaterialLedger read(ItemStack stack) { return stack.isEmpty() ? MaterialLedger.EMPTY : EngineeringComponentProcess.read(stack); }
    private static MaterialLedger sum(List<ItemStack> stacks) { return stacks.stream().map(RecoveredCopperCastingGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus); }
    private static ItemStack copper(long mass) { return packet(RecoveredCopperCastingProcess.COPPER, mass); }
    private static ItemStack packet(org.astratech.material.MaterialIdentity identity, long mass) { return ImpurityMaterials.create(EngineeringComponentMaterials.ledger(identity, mass)); }
}
