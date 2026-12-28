package org.astratech.content.electrochemistry;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity.Result;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlock;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

import static org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity.STATE_KEY;
import static org.astratech.content.electrochemistry.ElectrochemistryMaterials.compoundLedger;
import static org.astratech.content.electrochemistry.ElectrochemistryProcess.read;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamFlueContactGameTests {
    private static final BlockPos TOWER = new BlockPos(3, 1, 3), HEAD = TOWER.above();
    private static final BlockPos ENGINE = TOWER.west(2), GENERATOR = TOWER.west();
    private static final BlockPos JOINT = HEAD.east(), END = JOINT.south();

    private static ElectrochemistryMachineBlockEntity column(GameTestHelper h, BlockPos pos) {
        h.setBlock(pos.below(), ModContent.KILN_BRICKS.get());
        h.setBlock(pos, ElectrochemistryMachineContent.block(Stage.ABSORB_CARBON_DIOXIDE));
        pipe(h, pos.above());
        return TestStackData.getBlockEntity(h, pos);
    }

    private static void pipe(GameTestHelper h, BlockPos... at) {
        for (var pos : at) h.setBlock(pos, MaterialBlocks.CHEMICAL_MANIFOLD.get());
    }

    private static void filter(GameTestHelper h, BlockPos pos) {
        h.setBlock(pos, MaterialBlocks.FILTER_HOUSING.get());
    }

    private static void clear(GameTestHelper h, BlockPos... at) {
        for (var pos : at) h.setBlock(pos, Blocks.AIR);
    }

    private static void feed(GameTestHelper h, IItemHandler port, int slot, ItemStack stack) {
        h.assertTrue(!stack.isEmpty() && port.isItemValid(slot, stack)
                && port.insertItem(slot, stack.copy(), true).isEmpty() && port.getStackInSlot(slot).isEmpty()
                && port.insertItem(slot, stack.copy(), false).isEmpty() && ItemStack.matches(port.getStackInSlot(slot), stack),
                "Expected actual feed in channel " + slot);
    }

    private static void reject(GameTestHelper h, IItemHandler port, int slot, ItemStack stack) {
        h.assertTrue(!port.isItemValid(slot, stack) && ItemStack.matches(port.insertItem(slot, stack.copy(), true), stack)
                && ItemStack.matches(port.insertItem(slot, stack.copy(), false), stack), "Must refuse channel " + slot);
    }

    private static ItemStack take(GameTestHelper h, IItemHandler port, int slot, ItemStack expected) {
        var peek = port.extractItem(slot, 1, true);
        var taken = port.extractItem(slot, 1, false);
        h.assertTrue(!expected.isEmpty() && ItemStack.matches(peek, expected) && ItemStack.matches(taken, expected)
                && port.extractItem(slot, 1, false).isEmpty(), "Exactly one matching batch at channel " + slot);
        return taken;
    }

    private static CompoundTag state(ElectrochemistryMachineBlockEntity tower) {
        return tower.saveWithoutMetadata().getCompound(STATE_KEY);
    }

    private static void reload(GameTestHelper h, ElectrochemistryMachineBlockEntity tower) {
        var items = tower.items();
        var energy = tower.energyStorage();
        CompoundTag saved = tower.saveWithFullMetadata();
        tower.load(saved.copy());
        h.assertTrue(!tower.quarantined() && saved.getCompound(STATE_KEY).equals(state(tower))
                && items.extractItem(0, 1, false).isEmpty() && items.extractItem(2, 1, false).isEmpty()
                && energy.receiveEnergy(48, false) == 0, "Restore the exact reservation and retire every old lease");
    }

    private static ItemStack water(long amount) {
        return ImpurityMaterials.create(compoundLedger(MaterialCatalog.WATER, amount));
    }

    private static ItemStack liquor() {
        var salt = ImpurityMaterials.create(compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_000));
        var brine = ElectrochemistryProcess.prepareBrine(salt, water(666_000)).product(Port.PREPARED_BRINE);
        return ElectrochemistryProcess.electrolyze(brine, 353_150).product(Port.CELL_LIQUOR);
    }

    private static ItemStack smoke() {
        return SteamEngineProcess.prepare(new ItemStack(Items.CHARCOAL), water(7_200_000)).flue();
    }

    private static ItemStack carbonDioxide() {
        return ImpurityMaterials.create(compoundLedger(MaterialCatalog.CARBON_DIOXIDE, 44_000));
    }

    private static void supply(GameTestHelper h, ElectrochemistryMachineBlockEntity tower, int fe) {
        var before = state(tower);
        h.assertTrue(tower.energyStorage().receiveEnergy(fe, true) == fe && before.equals(state(tower))
                && tower.energyStorage().receiveEnergy(fe, false) == fe, "One bounded transfer of " + fe + " FE");
    }

    /** The actual boiler generates the gas and all the electrical power for two passes through one tower. */
    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 410)
    public static void fiveRealChargesScrubOneExhaustBatchTwiceAndReturnTheSameWater(GameTestHelper h) {
        var tower = column(h, TOWER);
        pipe(h, JOINT);
        filter(h, END);
        h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState().setValue(SteamEngineBlock.FACING, Direction.EAST));
        h.setBlock(GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        SteamEngineBlockEntity boiler = TestStackData.getBlockEntity(h, ENGINE);
        NativePowerBlockEntity generator = TestStackData.getBlockEntity(h, GENERATOR);
        var water = ImpurityMaterials.create(compoundLedger(MaterialCatalog.WATER, 3_600_001)
                .plus(compoundLedger(MaterialCatalog.WATER, 3_599_999)));
        var fuel = new ItemStack(Items.CHARCOAL);
        var liquid = liquor();
        var charges = new ArrayList<SteamEngineProcess.Plan>();
        for (int i = 0; i < 5; i++) {
            var next = SteamEngineProcess.prepare(i == 0 ? fuel : charges.get(i - 1).fuelRemainder(), water);
            h.assertTrue(next != null, "Expected an exact boiler dose");
            charges.add(next);
        }
        var first = SteamFlueContactProcess.prepare(liquid, charges.get(0).flue());
        var second = SteamFlueContactProcess.prepare(liquid, first.tail());
        var recovered = new ArrayList<ItemStack>();
        feed(h, boiler.items(), 0, fuel);
        feed(h, boiler.items(), 1, water);
        feed(h, tower.items(), 0, liquid);
        h.runAfterDelay(31, () -> {
            h.assertTrue(boiler.storedWork() == 4 && tower.energyStorage().getEnergyStored() == 0,
                    "The pure inlet cannot consume the pending steam charge");
            var flue = take(h, boiler.items(), 2, charges.get(0).flue());
            recovered.add(take(h, boiler.items(), 3, charges.get(0).ash()));
            reject(h, tower.items(), 1, flue);
            feed(h, tower.items(), 2, flue);
        });
        int[] waterReturns = {46, 87, 182, 222};
        for (int i = 0; i < 4; i++) {
            int index = i;
            h.runAfterDelay(waterReturns[i], () -> {
                if (index != 0) {
                    recovered.add(take(h, boiler.items(), 2, charges.get(index).flue()));
                    recovered.add(take(h, boiler.items(), 3, charges.get(index).ash()));
                }
                feed(h, boiler.items(), 1, take(h, boiler.items(), 4, water));
            });
        }
        h.runAfterDelay(165, () -> {
            h.assertTrue(tower.progress() == 0 && tower.energyStorage().getEnergyStored() == 0
                    && boiler.storedWork() == 2 && generator.storedEnergy() == 0 && generator.storedWork() == 0,
                    "Spend 120 FE, leaving the third charge half available at the shaft");
            reload(h, tower);
            recovered.add(take(h, tower.items(), 3, first.products().get(0)));
            var tail = take(h, tower.items(), 4, first.tail());
            reject(h, tower.items(), 1, tail);
            feed(h, tower.items(), 0, liquid);
            feed(h, tower.items(), 2, tail);
        });
        h.runAfterDelay(355, () -> {
            recovered.add(take(h, boiler.items(), 2, charges.get(4).flue()));
            recovered.add(take(h, boiler.items(), 3, charges.get(4).ash()));
            recovered.add(take(h, boiler.items(), 4, water));
            recovered.add(take(h, tower.items(), 3, second.products().get(0)));
            recovered.add(take(h, tower.items(), 4, second.tail()));
            var fuelTail = boiler.items().getStackInSlot(0);
            h.assertTrue(ItemStack.matches(fuelTail, charges.get(4).fuelRemainder())
                    && boiler.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(5))
                    && boiler.internalWaterLedger().equals(MaterialLedger.EMPTY)
                    && generator.storedEnergy() == 0 && generator.storedWork() == 0 && boiler.storedWork() == 0
                    && tower.energyStorage().getEnergyStored() == 0 && tower.progress() == 0,
                    "All twenty work units convert to 240 FE and no further charge is possible");
            for (int i = 0; i < 6; i++) h.assertTrue(tower.items().getStackInSlot(i).isEmpty(), "No unpaid batch in slot " + i);
            var before = read(fuel).plus(read(water)).plus(boiler.importedAirLedger()).plus(read(liquid).times(2));
            var after = read(fuelTail);
            for (ItemStack stack : recovered) after = after.plus(read(stack));
            h.assertTrue(before.elementalComposition().equals(after.elementalComposition())
                    && boiler.chemicalHeatMilliJoules() == 5L * 66_124_800L && boiler.shaftWorkMilliJoules() == 5L * 560_000L
                    && boiler.chemicalHeatMilliJoules() == boiler.shaftWorkMilliJoules() + boiler.rejectedHeatMilliJoules(),
                    "Include all five ash lots, the other four exhausts, the actual tail, condensate and every heat term");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 290)
    public static void fullHoodBatchResumesAfterDemisterFailureAndBlocksOnTailAlone(GameTestHelper h) {
        var tower = column(h, TOWER);
        var full = ImpurityMaterials.create(read(smoke()).times(32));
        var liquid = liquor();
        var plan = SteamFlueContactProcess.prepare(liquid, full);
        var nitrogen = compoundLedger(MaterialDefinitions.pureElement("nitrogen"), 566_272_000L);
        var co2 = compoundLedger(MaterialCatalog.CARBON_DIOXIDE, 7_392_000L).times(32).partition(44_000L);
        h.assertTrue(read(plan.tail()).equals(nitrogen.plus(co2.remainder())) && plan.reacted().equals(co2.portion())
                && read(plan.tail()).totalMicrograms() == 802_772_000L && read(plan.products().get(0)).totalMicrograms() == 839_356L,
                "Keep the actual complementary CO2 and nitrogen inventories");
        feed(h, tower.items(), 0, liquid);
        feed(h, tower.items(), 2, full);
        reject(h, tower.items(), 1, carbonDioxide());
        supply(h, tower, 48);
        tower.processTick();
        h.assertTrue(tower.result() == Result.NEEDS_CONTACT && tower.progress() == 0, "A bare gas port cannot separate an exhaust");
        pipe(h, JOINT);
        tower.processTick();
        h.assertTrue(tower.result() == Result.NEEDS_DEMISTER, "Contact must lead into a mist separator");
        filter(h, END);
        h.runAfterDelay(58, () -> {
            h.assertTrue(tower.progress() == 48 && tower.energyStorage().getEnergyStored() == 0, "Pay 48 contact steps");
            clear(h, END);
            supply(h, tower, 48);
        });
        h.runAfterDelay(65, () -> {
            h.assertTrue(tower.result() == Result.NEEDS_DEMISTER && tower.progress() == 48
                    && tower.energyStorage().getEnergyStored() == 48, "Broken line keeps work, flue and buffered power");
            reload(h, tower);
            filter(h, END);
            h.setBlock(END.above(), Blocks.STONE);
            var before = state(tower);
            tower.processTick();
            h.assertTrue(before.equals(state(tower)) && tower.result() == Result.BLOCKED_DEMISTER,
                    "Even a reloaded contactor needs a clear end");
            clear(h, END.above());
            supply(h, tower, 23);
        });
        h.runAfterDelay(154, () -> {
            h.assertTrue(tower.progress() == 119 && tower.energyStorage().getEnergyStored() == 0, "One FE still due");
            clear(h, JOINT);
            supply(h, tower, 1);
            h.assertTrue(tower.energyStorage().receiveEnergy(48, true) == 0
                    && tower.energyStorage().receiveEnergy(48, false) == 0, "Only accept energy owed on this pulse");
        });
        class Checkpoint { CompoundTag paid; }
        var saved = new Checkpoint();
        h.runAfterDelay(161, () -> {
            pipe(h, JOINT);
            tower.processTick();
            h.assertTrue(tower.progress() == 120 && tower.energyStorage().getEnergyStored() == 0,
                    "The fully paid step precedes the atomic delivery");
            saved.paid = state(tower);
            clear(h, JOINT);
        });
        h.runAfterDelay(170, () -> {
            reload(h, tower);
            tower.processTick();
            h.assertTrue(saved.paid.equals(state(tower)) && ItemStack.matches(tower.items().getStackInSlot(0), liquid)
                    && ItemStack.matches(tower.items().getStackInSlot(2), full) && tower.items().getStackInSlot(3).isEmpty()
                    && tower.items().getStackInSlot(4).isEmpty(), "No partial release on a broken path");
            pipe(h, JOINT);
            tower.processTick();
            tower.processTick();
            h.assertTrue(tower.result() == Result.COMPLETED, "Restore the connection and commit without repaying");
            take(h, tower.items(), 3, plan.products().get(0));
            feed(h, tower.items(), 0, liquid);
            feed(h, tower.items(), 2, smoke());
            supply(h, tower, 48);
        });
        h.runAfterDelay(179, () -> {
            h.assertTrue(tower.result() == Result.OUTPUT_BLOCKED && tower.progress() == 0 && tower.energyStorage().getEnergyStored() == 48
                    && tower.items().getStackInSlot(3).isEmpty() && ItemStack.matches(tower.items().getStackInSlot(0), liquid)
                    && ItemStack.matches(tower.items().getStackInSlot(2), smoke()), "A full gas outlet alone stalls both products and payment");
            reload(h, tower);
            take(h, tower.items(), 4, plan.tail());
        });
        h.runAfterDelay(237, () -> {
            h.assertTrue(tower.progress() == 48 && tower.energyStorage().getEnergyStored() == 0, "Resume only after both ports clear");
            var body = state(tower);
            var old = tower.items();
            h.getLevel().destroyBlock(tower.getBlockPos(), true);
            tower.recoverOnRemoval();
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(tower.getBlockPos()).inflate(.9));
            h.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(ElectrochemistryMachineContent.item(Stage.ABSORB_CARBON_DIOXIDE))
                    && body.equals(TestStackData.blockEntityData(drops.get(0).getItem()).getCompound(STATE_KEY))
                    && old.extractItem(2, 1, false).isEmpty(), "Pack one paid contactor, leaving no old access to its flue");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 155)
    public static void existingPureTowerKeepsItsVersionAndRejectsInjectedGas(GameTestHelper h) {
        var tower = column(h, TOWER);
        var original = liquor();
        var pure = carbonDioxide();
        var product = ElectrochemistryProcess.absorbCarbonDioxide(original, pure).product(Port.CARBONATED_CELL_LIQUOR);
        feed(h, tower.items(), 0, original);
        feed(h, tower.items(), 1, pure);
        tower.processTick();
        h.assertTrue(tower.progress() == 1 && !tower.energyStorage().canReceive()
                && tower.energyStorage().receiveEnergy(48, false) == 0, "Ordinary CO2 remains a passive feed");
        h.runAfterDelay(22, () -> {
            var saved = tower.saveWithFullMetadata();
            var legacy = saved.getCompound(STATE_KEY);
            h.assertTrue(legacy.getInt("Version") == 1 && !legacy.contains("Model") && tower.progress() > 0,
                    "Keep existing pure-column state and reservation");
            reject(h, tower.items(), 2, smoke());
            h.assertTrue(state(tower).equals(legacy), "No interleaving with a pure batch already in progress");
            var corrupted = saved.copy();
            var payload = corrupted.getCompound(STATE_KEY);
            var extra = smoke().save(new CompoundTag());
            extra.putInt("Slot", 2);
            payload.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(extra);
            tower.load(corrupted);
            h.assertTrue(tower.quarantined() && state(tower).equals(payload) && tower.items().getStackInSlot(1).isEmpty(),
                    "Seal the complete conflicting inventory; never pick a gas or discard its competitor");
            tower.load(saved);
            h.assertTrue(!tower.quarantined() && state(tower).equals(legacy), "Restore the original pure reservation unchanged");
        });
        h.runAfterDelay(123, () -> {
            take(h, tower.items(), 3, product);
            h.assertTrue(tower.items().getStackInSlot(4).isEmpty() && tower.energyStorage().getEnergyStored() == 0,
                    "An unchanged passive tower cannot mint a tail or consume FE");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void allComplementaryCutsRetainNitrogenAndTheTerminalGasCannotRunAgain(GameTestHelper h) {
        var gas = smoke();
        var liquid = liquor();
        var excess = ImpurityMaterials.create(read(liquid).times(2));
        var oldLiquid = ElectrochemistryProcess.absorbCarbonDioxide(excess, carbonDioxide());
        var mixed = SteamFlueContactProcess.prepare(excess, gas);
        h.assertTrue(ItemStack.matches(oldLiquid.products().get(0), mixed.products().get(0))
                && ItemStack.matches(oldLiquid.remainders().get(0), mixed.remainders().get(0))
                && read(mixed.remainders().get(0)).totalMicrograms() == 795_356L && mixed.remainders().get(1).isEmpty(),
                "Reserve the actual excess solution and send all unreacted gas to its own outlet");
        var nitrogen = compoundLedger(MaterialDefinitions.pureElement("nitrogen"), 17_696_000L);
        var remaining = compoundLedger(MaterialCatalog.CARBON_DIOXIDE, 7_392_000L);
        var original = read(gas).plus(read(liquid).times(168));
        var products = MaterialLedger.EMPTY;
        for (int i = 0; i < 168; i++) {
            var cut = remaining.partition(44_000L);
            var before = gas.copy();
            var plan = SteamFlueContactProcess.prepare(liquid, gas);
            var tail = plan.tail();
            h.assertTrue(ItemStack.matches(before, gas) && plan.reacted().equals(cut.portion())
                    && read(tail).equals(nitrogen.plus(cut.remainder())) && SteamFlueContactProcess.isTail(tail)
                    && SteamFlueContactProcess.accepts(tail) == (i < 167), "Preserve both actual complements at pass " + (i + 1));
            products = products.plus(read(plan.products().get(0)));
            remaining = cut.remainder();
            gas = tail;
        }
        h.assertTrue(read(gas).equals(nitrogen) && original.elementalComposition().equals(products.plus(nitrogen).elementalComposition()),
                "All nitrogen remains collectible, with 168 liquid batches and no discarded elements");
        var tower = column(h, TOWER);
        reject(h, tower.items(), 1, gas);
        reject(h, tower.items(), 2, gas);
        reject(h, tower.items(), 2, carbonDioxide());
        var odd = ImpurityMaterials.create(nitrogen.plus(compoundLedger(MaterialCatalog.CARBON_DIOXIDE, 7_392_001L)));
        reject(h, tower.items(), 2, odd);
        // Same elemental vector and total mass as the first tail, but two half-size sampled lots.
        var rebuilt = ImpurityMaterials.create(nitrogen.plus(compoundLedger(MaterialCatalog.CARBON_DIOXIDE, 3_674_000L).times(2)));
        h.assertTrue(read(rebuilt).elementalComposition().equals(read(SteamFlueContactProcess.prepare(liquid, smoke()).tail()).elementalComposition()),
                "An equal gross assay must not substitute for the actual surviving lot basis");
        reject(h, tower.items(), 2, rebuilt);
        var contaminated = ImpurityMaterials.create(read(smoke()).plus(compoundLedger(MaterialCatalog.WATER, 1)));
        reject(h, tower.items(), 2, contaminated);
        var oversized = ImpurityMaterials.create(read(smoke()).times(33));
        reject(h, tower.items(), 2, oversized);
        var decorated = smoke();
        decorated.getOrCreateTag().putString("Unknown", "surplus data");
        reject(h, tower.items(), 2, decorated);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void mirroredContactRunsRejectShortcutsBranchesAndSharedTowerHeads(GameTestHelper h) {
        var tower = column(h, TOWER);
        var pos = tower.getBlockPos().above();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            var root = HEAD.relative(side);
            filter(h, root);
            h.assertTrue(SteamFlueContactStructure.fault(h.getLevel(), pos) == Result.NEEDS_CONTACT,
                    "A housing directly on the head bypasses the contact section");
            pipe(h, root);
            for (Direction turn : new Direction[]{side.getClockWise(), side.getCounterClockWise()}) {
                var bend = root.relative(turn);
                var last = bend.relative(turn);
                var end = last.relative(side);
                pipe(h, bend, last);
                filter(h, end);
                h.assertTrue(SteamFlueContactStructure.fault(h.getLevel(), pos) == null, "Three contact segments may turn either way");
                pipe(h, root.relative(side));
                h.assertTrue(SteamFlueContactStructure.fault(h.getLevel(), pos) == Result.JOINED_LINES, "No bypass branch");
                clear(h, root.relative(side));
                pipe(h, end);
                h.assertTrue(SteamFlueContactStructure.fault(h.getLevel(), pos) == Result.CONTACT_TOO_LONG, "Limit the active run");
                clear(h, bend, last, end);
            }
            clear(h, root);
        }
        pipe(h, JOINT);
        filter(h, END);
        var other = column(h, TOWER.east(2));
        h.assertTrue(SteamFlueContactStructure.fault(h.getLevel(), pos) == Result.JOINED_LINES
                && SteamFlueContactStructure.fault(h.getLevel(), other.getBlockPos().above()) == Result.JOINED_LINES,
                "Two tower heads cannot share a header and one mist separator");
        clear(h, END);
        h.assertTrue(SteamFlueContactStructure.fault(h.getLevel(), pos) == Result.SHARED_PART
                && SteamFlueContactStructure.fault(h.getLevel(), other.getBlockPos().above()) == Result.SHARED_PART,
                "A straight bridge cannot borrow the next tower head even without a separator");
        h.succeed();
    }
}
