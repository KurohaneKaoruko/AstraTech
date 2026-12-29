package org.astratech.content.primitive;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.chemistry.CalciteLimeKilnBlock;
import org.astratech.content.chemistry.CalciteLimeKilnBlockEntity;
import org.astratech.content.chemistry.CalciteLimeKilnStructure;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.electrochemistry.engineering.RecoveredCopperCastingProcess;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;
import static org.astratech.content.geology.ores.MineralDeposits.amount;
import static org.astratech.material.ImpurityMaterials.create;

/** The primitive hearth's saved tailings enter the existing paid separator and its actual consumers. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CupriteReclaimGameTests {
    private static final BlockPos SORTER = new BlockPos(2, 2, 4);
    private static final ItemStack EMPTY = ItemStack.EMPTY;

    private static MineralDeposits.Deposit ore(String key) {
        return MineralDeposits.deposits().stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow();
    }

    private static MaterialLedger wrap(MaterialLedger contents) {
        return MaterialLedger.of(MaterialLot.mixture(MineralDeposits.TAILINGS, contents), contents.totalMicrograms());
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }

    private static MaterialLedger sum(List<ItemStack> stacks) {
        return stacks.stream().map(CupriteReclaimGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
    }

    private static boolean hint(ItemStack stack) {
        var lines = new ArrayList<Component>();
        MineralDeposits.hint(stack, lines);
        return lines.stream().anyMatch(line -> line.getContents() instanceof TranslatableContents t
                && t.getKey().equals("mineral.astratech.scavenge"));
    }

    private static void reject(GameTestHelper h, MineralPlantEntity sorter, ItemStack stack) {
        var before = TestStackData.save(stack);
        var saved = sorter.saveWithFullMetadata();
        var port = sorter.items();
        h.assertTrue(MineralProcesses.sort(stack) == null && !hint(stack) && !port.isItemValid(0, stack)
                && ItemStack.matches(stack, port.insertItem(0, stack, true))
                && ItemStack.matches(stack, port.insertItem(0, stack, false))
                && before.equals(TestStackData.save(stack)) && saved.equals(sorter.saveWithFullMetadata()),
                "Refuse and preserve non-primary tailings and unrelated data");
    }

    @GameTest(template = "empty", batch = "cuprite_reclaim_contract")
    public static void calibratedPrimaryTailingsOnly(GameTestHelper h) {
        var sorter = plant(h, SORTER, true);
        var rock = ore("cuprite");
        var crushed = MineralProcessingContent.findRecipe(rock.stack()).orElseThrow().products().get(0);
        var first = MineralProcesses.sort(crushed);
        h.assertTrue(first != null && first.method().equals("gravity") && first.ticks() == 80
                && first.definition().id().getPath().equals("mineral/cuprite_separation")
                && first.definition().outputs().equals(List.of(amount("cuprite", 194_400_000_000L),
                wrap(amount("cuprite", 21_600_000_000L).plus(amount("calcium_carbonate", 2_400_000_000_000L))))),
                "Keep the original calibrated initial recovery and saved recipe");
        var primary = first.products().get(1);
        for (int tenths : List.of(1, 2, 3, 4, 10)) {
            var portion = rock.minerals().times(tenths).divideExact(10);
            var broken = MaterialLedger.of(MaterialLot.mixture(rock.crushed(), portion), portion.totalMicrograms());
            var packet = MineralProcesses.sort(create(broken)).products().get(1);
            var saved = TestStackData.save(packet);
            var pass = MineralProcesses.sort(packet);
            h.assertTrue(pass != null && hint(packet) && sorter.items().isItemValid(0, packet)
                    && pass.ticks() == 80 && pass.definition().durationTicks() == 79
                    && pass.definition().id().getPath().equals("mineral/cuprite_scavenging")
                    && pass.definition().input().equals(read(packet)) && saved.equals(TestStackData.save(packet)),
                    "Use only an assayed whole or tagged primary lot, including " + tenths + "/10");
            var oxide = amount("cuprite", 1_728_000_000L * tenths);
            var carbonate = amount("calcium_carbonate", 216_000_000_000L * tenths);
            var last = amount("cuprite", 432_000_000L * tenths).plus(amount("calcium_carbonate", 24_000_000_000L * tenths));
            h.assertTrue(pass.definition().outputs().equals(List.of(oxide, carbonate, wrap(last)))
                    && sum(pass.products()).elementalComposition().equals(read(packet).elementalComposition())
                    && oxide.plus(carbonate).plus(last).equals(read(packet).amountsMicrograms().keySet().iterator().next().constituents()),
                    "The three products reconstruct both saved mineral phases");
            reject(h, sorter, pass.products().get(2));
        }
        var oxide = amount("cuprite", 21_600_000_000L);
        var host = amount("calcium_carbonate", 2_400_000_000_000L);
        var actual = read(primary);
        var altered = primary.copy();
        altered.getOrCreateTag().putInt("Unrelated", 1);
        var nested = primary.copy();
        nested.getOrCreateTag().getList(MaterialComponents.IMPURITY_CONTENTS.name(), Tag.TAG_COMPOUND)
                .getCompound(0).putString("Unexpected", "data");
        var legacy = TestStackData.transmuteCopy(primary, ModContent.IMPURITY.get());
        var sameFormula = MaterialLot.mixture(MineralDeposits.phase("cuprite"),
                amount("copper", 128_000_000L).plus(amount("oxygen", 16_000_000L)));
        var other = MineralProcessingContent.findRecipe(ore("native_copper").stack()).orElseThrow().products().get(0);
        for (var invalid : List.of(altered, nested, legacy, primary.copyWithCount(2), create(actual.times(7)),
                create(wrap(oxide.plus(host).divideExact(2))), create(wrap(oxide.plus(host).times(6))),
                create(wrap(oxide.plus(host).plus(amount("carbon", 1)))), create(wrap(oxide.times(2).plus(host))),
                create(wrap(MaterialLedger.of(sameFormula, oxide.totalMicrograms()).plus(host))),
                create(wrap(oxide)), create(oxide.plus(host)), create(actual.plus(oxide)),
                MineralProcesses.sort(other).products().get(1), first.products().get(0))) reject(h, sorter, invalid);
        LogUtils.getLogger().info("IT_CUPRITE_RECLAIM_CONTRACT fractions=5 rejects=20");
        h.succeed();
    }

    private static MineralPlantEntity plant(GameTestHelper h, BlockPos pos, boolean sorter) {
        if (sorter) {
            h.setBlock(pos, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(pos.east(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(pos.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(pos.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(pos.north(), Blocks.IRON_BLOCK);
        } else {
            for (var cell : BlockPos.betweenClosed(pos.offset(-1, 0, -2), pos.offset(1, 2, 0))) h.setBlock(cell, ModContent.KILN_BRICKS.get());
            h.setBlock(pos, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(pos.north().above(), Blocks.AIR);
            h.setBlock(pos.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        }
        MineralPlantEntity machine = TestStackData.getBlockEntity(h, pos);
        h.assertTrue(machine.inspect().formed() && machine.cost() == (sorter ? 16 : 32), "Assemble the actual mineral machine");
        return machine;
    }

    private static void tick(GameTestHelper h, MineralPlantEntity machine) {
        MineralPlantEntity.tick(h.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
    }

    private static void advance(GameTestHelper h) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
    }

    private static void deposit(GameTestHelper h, IItemHandler items, int slot, ItemStack stack) {
        var before = items.getStackInSlot(slot).copy();
        h.assertTrue(items.insertItem(slot, stack, true).isEmpty() && ItemStack.matches(items.getStackInSlot(slot), before)
                && items.insertItem(slot, stack, false).isEmpty(), "Preview preserves inventory and real insertion accepts the upstream lot");
    }

    private static List<ItemStack> drain(IItemHandler inventory, int first) {
        var products = new ArrayList<ItemStack>();
        for (int slot = first; slot < inventory.getSlots(); slot++) {
            var item = inventory.extractItem(slot, 64, false);
            if (!item.isEmpty()) products.add(item);
        }
        return products;
    }

    private static HearthCopper.Sorted hearth(GameTestHelper h) {
        var ore = ore("cuprite").stack().copyWithCount(6);
        var load = HearthCopper.load(ore);
        h.assertTrue(load != null && load.pieces() == 6, "Use the six-ore hearth recipe");
        var sorted = HearthCopper.sort(create(load.broken()));
        h.assertTrue(sorted != null && sorted.rejects().totalMicrograms() == 14_529_600_000_000L
                && read(ore).elementalComposition().equals(sorted.rejects().plus(sorted.concentrate()).elementalComposition()),
                "Retain the actual six-unit rejects from the hearth");
        return sorted;
    }

    @GameTest(template = "empty", batch = "cuprite_reclaim_paid")
    public static void blockedFinalSlotAndSavedWork(GameTestHelper h) {
        long start = h.getLevel().getGameTime();
        try {
            var machine = plant(h, SORTER, true);
            var input = TestStackData.load(TestStackData.save(create(hearth(h).rejects())));
            var plan = MineralProcesses.sort(input);
            h.assertTrue(hint(input) && plan != null && plan.ticks() == 480 && plan.definition().durationTicks() == 479,
                    "The last of the six times eighty paid ticks commits all three packets");
            deposit(h, machine.items(), 0, input);
            var power = machine.power();
            for (int i = 0; i < 479; i++) {
                advance(h);
                h.assertTrue(power.receiveEnergy(16, true) == 16 && power.getEnergyStored() == 0
                        && power.receiveEnergy(16, false) == 16, "Only a real payment supplies each step");
                tick(h, machine);
                h.assertTrue(machine.progress() == i + 1 && power.getEnergyStored() == 0, "Every progress step costs 16 FE");
            }
            advance(h);
            h.assertTrue(power.receiveEnergy(15, false) == 15, "Supply all but the last FE");
            tick(h, machine);
            h.assertTrue(machine.progress() == 479 && power.getEnergyStored() == 15
                    && ItemStack.matches(input, machine.items().getStackInSlot(0)) && drain(machine.items(), 1).isEmpty(),
                    "No early output on a short payment");
            var saved = machine.saveWithFullMetadata();
            var old = machine.items();
            var slots = new ItemStackHandler(old.getSlots());
            slots.deserializeNBT(saved.getCompound("Inventory"));
            var filler = new ItemStack(Items.COBBLESTONE, 64);
            for (int slot = 3; slot < slots.getSlots(); slot++) slots.setStackInSlot(slot, filler.copy());
            saved.put("Inventory", slots.serializeNBT());
            machine.loadCustomOnly(saved, h.getLevel().registryAccess());
            h.assertTrue(power.receiveEnergy(1, false) == 0 && !power.canReceive() && old.getStackInSlot(0).isEmpty()
                    && old.extractItem(3, 64, false).isEmpty() && machine.power().receiveEnergy(1, false) == 1,
                    "Old automation handles expire as the saved reservation reattaches");
            advance(h);
            tick(h, machine);
            var held = machine.saveWithFullMetadata();
            h.assertTrue(machine.power().getEnergyStored() == 16 && machine.progress() == 479
                    && saved.getCompound("Batch").equals(held.getCompound("Batch"))
                    && saved.getCompound("Inventory").equals(held.getCompound("Inventory")),
                    "The missing reject slot blocks the whole commit and final debit");
            machine.loadCustomOnly(held, h.getLevel().registryAccess());
            h.assertTrue(ItemStack.matches(filler, machine.items().extractItem(3, 64, false)), "Free the third output slot");
            tick(h, machine);
            h.assertTrue(machine.progress() == 479 && machine.power().getEnergyStored() == 16, "No same-tick retry after reload");
            advance(h);
            tick(h, machine);
            h.assertTrue(machine.progress() == 0 && machine.power().getEnergyStored() == 0
                    && machine.items().getStackInSlot(0).isEmpty(), "Exactly 7680 FE pays once");
            for (int slot = 1; slot <= 3; slot++) h.assertTrue(ItemStack.matches(plan.products().get(slot - 1),
                    machine.items().extractItem(slot, 1, false)), "Saved output " + slot);
            for (int slot = 4; slot < slots.getSlots(); slot++) h.assertTrue(ItemStack.matches(filler,
                    machine.items().extractItem(slot, 64, false)), "Keep every unrelated stack");
            tick(h, machine);
            h.assertTrue(drain(machine.items(), 1).isEmpty(), "No duplicate products");
            // Dismantling uses the mineral machine's existing cancellation rule. Only paid input remains.
            deposit(h, machine.items(), 0, input);
            advance(h);
            var oldItems = machine.items();
            var oldPower = machine.power();
            h.assertTrue(oldPower.receiveEnergy(16, false) == 16, "Fund one step of a fresh charge");
            tick(h, machine);
            h.assertTrue(machine.progress() == 1, "Fresh batch starts from zero");
            var area = new net.minecraft.world.phys.AABB(machine.getBlockPos()).inflate(1);
            h.getLevel().destroyBlock(machine.getBlockPos(), true);
            var drops = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, area);
            h.assertTrue(drops.stream().filter(e -> ItemStack.matches(e.getItem(), input)).count() == 1
                    && drops.stream().filter(e -> ImpurityMaterials.isImpurity(e.getItem().getItem())).count() == 1
                    && oldPower.receiveEnergy(16, false) == 0 && oldItems.getStackInSlot(0).isEmpty()
                    && ItemStack.matches(input, oldItems.insertItem(0, input, false)), "Dismantle returns exactly one reserved input and retires both ports");
            drops.forEach(net.minecraft.world.entity.item.ItemEntity::discard);
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(start); }
        LogUtils.getLogger().info("IT_CUPRITE_RECLAIM_PAID steps=480 fe=7680 dismantlePaidFE=16");
        h.succeed();
    }

    private static List<ItemStack> runPlant(GameTestHelper h, MineralPlantEntity machine, ItemStack feed,
                                            ItemStack reagent, int ticks) {
        deposit(h, machine.items(), 0, feed);
        var input = read(feed);
        if (!reagent.isEmpty()) {
            deposit(h, machine.items(), 1, reagent);
            input = input.plus(read(reagent));
        }
        for (int i = 0; i < ticks; i++) {
            advance(h);
            h.assertTrue(machine.power().receiveEnergy(machine.cost(), false) == machine.cost(), "Pay a mineral process step");
            tick(h, machine);
        }
        var products = drain(machine.items(), machine.items().getSlots() - 8);
        h.assertTrue(machine.progress() == 0 && machine.power().getEnergyStored() == 0
                && machine.items().getStackInSlot(0).isEmpty() && machine.items().getStackInSlot(1).isEmpty()
                && sum(products).elementalComposition().equals(input.elementalComposition()), "Every batch pays in full and retains every element");
        return products;
    }

    private static CalciteLimeKilnBlockEntity kiln(GameTestHelper h) {
        var pos = new BlockPos(6, 2, 9);
        for (int depth = 0; depth < 3; depth++) for (int lateral = -1; lateral <= 1; lateral++) {
            var cell = pos.north(depth).east(lateral);
            boolean flue = depth == 1 && lateral == 0;
            h.setBlock(cell.below(), Blocks.COBBLESTONE);
            h.setBlock(cell, flue ? Blocks.AIR.defaultBlockState() : depth == 1
                    ? Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true) : Blocks.COBBLESTONE.defaultBlockState());
            h.setBlock(cell.above(), flue ? Blocks.AIR : ModContent.KILN_BRICKS.get());
            h.setBlock(cell.above(2), flue ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : Blocks.COBBLESTONE);
        }
        h.setBlock(pos, ChemistryContent.CALCITE_LIME_KILN.get().defaultBlockState().setValue(CalciteLimeKilnBlock.FACING, Direction.SOUTH));
        CalciteLimeKilnBlockEntity kiln = TestStackData.getBlockEntity(h, pos);
        h.assertTrue(kiln.inspection().formed() && CalciteLimeKilnStructure.hasHeat(h.getLevel(), kiln.getBlockPos(), Direction.SOUTH),
                "Use a complete kiln with two lit fireboxes");
        return kiln;
    }

    private static MaterialLedger calcine(GameTestHelper h, CalciteLimeKilnBlockEntity kiln, ItemStack limestone) {
        var inv = kiln.automationInventory();
        deposit(h, inv, 0, limestone);
        kiln.applyExternalWorkBudget(200);
        h.assertTrue(kiln.progress() == 200 && ItemStack.matches(limestone, inv.getStackInSlot(0)), "The kiln still owes its commit");
        kiln.applyExternalWorkBudget(1);
        var products = drain(inv, 2);
        var result = sum(products);
        h.assertTrue(products.size() == 2 && inv.getStackInSlot(0).isEmpty() && kiln.progress() == 0
                && result.equals(amount("calcium_oxide", 7_257_600_000_000L).plus(amount("carbon_dioxide", 5_702_400_000_000L)))
                && result.elementalComposition().equals(read(limestone).elementalComposition()), "The recovered calcite gives lime and captured CO2");
        return result;
    }

    private static MaterialLedger cast(GameTestHelper h, List<ItemStack> scraps, List<ItemStack> recovered) {
        var pos = new BlockPos(1, 1, 8);
        h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get());
        h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        ProcessScaleEntity scale = TestStackData.getBlockEntity(h, pos);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(scale.getBlockPos().getCenter().add(0, 0, 2));
            for (int mode = 0; mode < MeteringProgram.CASTING_COPPER.ordinal(); mode++) scale.select(player);
            deposit(h, scale.items(null), 0, recovered.get(0));
            h.assertTrue(scale.signal() == 15, "One actual recovered lot already exceeds the current casting charge");
            var ready = scale.saveWithFullMetadata();
            var extra = recovered.get(1);
            h.assertTrue(ItemStack.matches(extra, scale.items(null).insertItem(0, extra, true))
                    && ItemStack.matches(extra, scale.items(null).insertItem(0, extra, false))
                    && ready.equals(scale.saveWithFullMetadata()), "Ready scale retains further lots outside until its current charge is used");
        }
        var held = sum(scraps).plus(sum(recovered.subList(1, recovered.size())));
        var combined = read(scale.items(null).getStackInSlot(0)).plus(held);
        h.assertTrue(combined.equals(sum(scraps).plus(sum(recovered)))
                && combined.totalMicrograms() == 9 * (1_036_800_000_000L - RecoveredCopperCastingProcess.CHARGE_MICROGRAMS) + 829_440_000_000L,
                "Retain all nine current-calibration casting returns and 829.44 kg of actual recovered copper");
        advance(h);
        var side = scale.facing().getOpposite();
        var snapshot = scale.saveWithFullMetadata();
        h.assertTrue(scale.receiveWork(1, side, true) == 1 && snapshot.equals(scale.saveWithFullMetadata())
                && scale.receiveWork(1, side, false) == 1 && scale.receiveWork(1, side, false) == 0,
                "One effective rear-shaft stroke cuts one charge");
        var dose = scale.items(Direction.DOWN).extractItem(1, 1, false);
        var rest = read(scale.items(null).getStackInSlot(0)).plus(held);
        h.assertTrue(read(dose).equals(amount("copper", RecoveredCopperCastingProcess.CHARGE_MICROGRAMS))
                && rest.equals(amount("copper", combined.totalMicrograms() - RecoveredCopperCastingProcess.CHARGE_MICROGRAMS))
                && read(dose).plus(rest).equals(combined), "Preserve the entire remainder in the scale");
        var station = new BlockPos(6, 1, 1);
        h.setBlock(station, EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        ComponentWorkstationBlockEntity machine = TestStackData.getBlockEntity(h, station);
        h.assertTrue(machine.selectMode(Mode.COPPER_CAST), "Select the standard copper casting program");
        deposit(h, machine.items(), 0, dose);
        for (int i = 0; i < 5; i++) h.assertTrue(machine.energyStorage().receiveEnergy(512, false) == 512, "Supply 2560 FE");
        for (int i = 0; i < 161; i++) { advance(h); machine.processTick(); }
        var output = drain(machine.items(), 3);
        h.assertTrue(output.size() == 1 && ItemStack.matches(output.get(0), new ItemStack(Items.COPPER_INGOT))
                && machine.energyStorage().getEnergyStored() == 0 && machine.items().getStackInSlot(0).isEmpty()
                && read(output.get(0)).plus(rest).equals(combined), "Cast one vanilla ingot from the actual metered lot");
        return read(output.get(0)).plus(rest);
    }

    @GameTest(template = "empty", batch = "cuprite_reclaim_chain", timeoutTicks = 8000)
    public static void nineHearthReturnsFeedLimeAndOneMoreIngot(GameTestHelper h) {
        long start = h.getLevel().getGameTime();
        try {
            var sorter = plant(h, SORTER, true);
            var furnace = plant(h, new BlockPos(10, 2, 4), false);
            var kiln = kiln(h);
            var scraps = new ArrayList<ItemStack>();
            var recovered = new ArrayList<ItemStack>();
            var retained = MaterialLedger.EMPTY;
            var fuel = new ItemStack(Items.CHARCOAL);
            h.assertTrue(HearthCopper.fuel(fuel), "Use the complete charcoal lot");
            for (int i = 0; i < 9; i++) {
                var sorted = hearth(h);
                var melt = HearthCopper.melt(create(sorted.concentrate()), create(HearthCopper.REDUCTANT),
                        create(HearthCopper.FLUE), create(HearthCopper.ASH));
                var poured = RecoveredCopperCastingProcess.prepare(create(melt.metal()));
                h.assertTrue(poured != null && melt.metal().equals(amount("copper", 1_036_800_000_000L))
                        && poured.remainder().equals(amount("copper", 1_036_800_000_000L - RecoveredCopperCastingProcess.CHARGE_MICROGRAMS))
                        && melt.carbon().equals(amount("carbon", 28_800_000_000L)), "Use the actual poured copper and reduction carbon remnants");
                scraps.add(create(poured.remainder()));
                retained = retained.plus(melt.gas()).plus(HearthCopper.ASH).plus(read(new ItemStack(Items.COPPER_INGOT)));
                var second = runPlant(h, sorter, create(sorted.rejects()), EMPTY, 480);
                var last = wrap(amount("cuprite", 25_920_000_000L).plus(amount("calcium_carbonate", 1_440_000_000_000L)));
                h.assertTrue(second.size() == 3 && read(second.get(0)).equals(amount("cuprite", 103_680_000_000L))
                        && read(second.get(1)).equals(amount("calcium_carbonate", 12_960_000_000_000L))
                        && read(second.get(2)).equals(last), "Both clean phases and the exact terminal rejects leave the separator");
                reject(h, sorter, second.get(2));
                retained = retained.plus(read(second.get(2))).plus(calcine(h, kiln, second.get(1)));
                var reduction = runPlant(h, furnace, second.get(0), create(melt.carbon()), 240);
                h.assertTrue(reduction.size() == 3 && read(reduction.get(0)).equals(amount("copper", 92_160_000_000L))
                        && read(reduction.get(1)).equals(amount("carbon_monoxide", 20_160_000_000L))
                        && read(reduction.get(2)).equals(amount("carbon", 20_160_000_000L)),
                        "Reduce with the same heat's leftover carbon and collect the gas plus unused carbon");
                recovered.add(reduction.get(0));
                retained = retained.plus(read(reduction.get(1))).plus(read(reduction.get(2)));
            }
            var total = retained.plus(cast(h, scraps, recovered));
            var inputs = MaterialProfiles.refiningLedger(ore("cuprite").stack().copyWithCount(54)).orElseThrow()
                    .plus(HearthCopper.AIR.times(9)).elementalComposition().plus(MaterialProfiles.require(fuel).times(9));
            h.assertTrue(total.elementalComposition().equals(inputs), "Close all 54 ores, air and charcoal against ten ingots and every returned lot");
            LogUtils.getLogger().info("IT_CUPRITE_RECLAIM_CHAIN heats=9 sortingFE=69120 furnaceFE=69120 castingFE=2560 shaft=1 limeLots=9 extraCuIngot=1 remainingCuUg={} inputUg={}",
                    sum(recovered).plus(sum(scraps)).totalMicrograms() - RecoveredCopperCastingProcess.CHARGE_MICROGRAMS, inputs.totalMicrograms());
        } finally { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(start); }
        h.succeed();
    }
}
