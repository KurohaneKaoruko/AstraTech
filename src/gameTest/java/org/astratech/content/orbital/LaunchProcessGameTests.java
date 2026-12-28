package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.precision.PrecisionPlan;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleBlock;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** The spring, purifier, mineral furnace and scale tick normally. Pad inventory commits are tested separately from deployment. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LaunchProcessGameTests {
    private static final long G = 1_000_000L;
    private static final ItemStack NONE = ItemStack.EMPTY;
    private static final BlockPos SPRING = new BlockPos(1, 2, 1), STILL = new BlockPos(3, 2, 1);
    private static final BlockPos PLANT = new BlockPos(4, 2, 5), SCALE = new BlockPos(1, 2, 4);

    private LaunchProcessGameTests() { }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger mass(String key, long ug) { return MineralDeposits.amount(key, ug); }
    private static ItemStack batch(String key, long ug) { return ImpurityMaterials.create(mass(key, ug)); }
    private static ItemStack cooler() { return new ItemStack(EngineeringComponentContent.GLASS_COOLER.get()); }
    private static CompoundTag saved(ItemStack stack) { return stack.save(new CompoundTag()); }
    private static List<ItemStack> input(ItemStack load, ItemStack hydrogen, ItemStack oxygen) {
        return new ArrayList<>(List.of(load, hydrogen, oxygen, NONE, NONE, NONE));
    }
    private static List<ItemStack> charge(ItemStack load, long hydrogen, long oxygen) {
        return input(load, batch("hydrogen", hydrogen), batch("oxygen", oxygen));
    }

    /** Deliberately use rutile and a measured mirror water lot, unlike the creative reference collector. */
    private static ItemStack collector() {
        var mounted = CrystalProcess.prepare(input(batch("silicon", 28 * G), batch("water", 18 * G),
                new ItemStack(PrecisionContent.EMPTY_CARRIER.get()))).outputs().get(0);
        var mask = OpticsProcess.prepare(List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                new ItemStack(Items.COPPER_INGOT), NONE, NONE, batch("water", 72 * G), NONE)).outputs();
        var tracker = OpticsProcess.prepare(List.of(mounted, mask.get(0), batch("rutile", 79_867),
                batch("copper_sulfate", 8 * G), mask.get(3), mask.get(1))).outputs().get(0);
        var coolant = new MaterialLot(MaterialCatalog.WATER, mass("hydrogen", 4 * G).plus(mass("oxygen", 32 * G)));
        var optical = OrbitalFabrication.prepare(List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                batch("silver", 107_868_200), batch("titanium", 47_867_000), ImpurityMaterials.create(MaterialLedger.of(coolant, 720 * G)),
                new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get()), NONE)).outputs().get(0);
        return OrbitalFabrication.prepare(List.of(optical, tracker, new ItemStack(LowPressureSteamEngineContent.ENGINE_ITEM.get()),
                new ItemStack(NativePowerContent.MECHANICAL_GENERATOR.get()), new ItemStack(EngineeringItems.GOLD_WIRE.get()),
                new ItemStack(EngineeringItems.COPPER_WIRE.get()))).outputs().get(0);
    }

    @GameTest(template = "empty", batch = "launch_supply", timeoutTicks = 820)
    public static void oneActualSpringDrawSuppliesTrialAndFlightAndTheirWaterRunsAgain(GameTestHelper h) {
        new Loop(h).start();
    }

    private static final class Loop {
        private final GameTestHelper h;
        private IItemHandler still, plant;
        private IEnergyStorage power;
        private MaterialLedger source, distillate, kept = MaterialLedger.EMPTY;
        private int received;

        Loop(GameTestHelper h) { this.h = h; }

        private IItemHandler items(BlockPos p) {
            return TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(p), Direction.UP);
        }
        private IEnergyStorage power(BlockPos p) {
            return TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, h.absolutePos(p), Direction.NORTH);
        }
        private void pay(IEnergyStorage port, int amount) {
            int before = port.getEnergyStored();
            h.assertTrue(port.receiveEnergy(amount, true) == amount && port.getEnergyStored() == before
                    && port.receiveEnergy(amount, false) == amount && port.getEnergyStored() == before + amount,
                    "A simulated payment cannot alter the measured FE");
            received += amount;
        }
        private void payFurnace(int start, int amount) {
            for (int left = amount; left > 0; left -= 2_000) {
                int n = Math.min(2_000, left);
                h.runAfterDelay(start++, () -> pay(power, n));
            }
        }
        private void feed(IItemHandler port, ItemStack stack) {
            h.assertTrue(!stack.isEmpty() && port.insertItem(0, stack.copy(), true).isEmpty() && port.getStackInSlot(0).isEmpty()
                    && port.insertItem(0, stack.copy(), false).isEmpty() && ItemStack.matches(stack, port.getStackInSlot(0)),
                    "Move one actual upstream packet into an empty inlet");
            stack.shrink(1);
        }
        private ItemStack take(IItemHandler port, int slot) {
            ItemStack preview = port.extractItem(slot, 1, true);
            h.assertTrue(!preview.isEmpty() && ItemStack.matches(preview, port.getStackInSlot(slot)), "Missing batch in slot " + slot);
            ItemStack result = port.extractItem(slot, 1, false);
            h.assertTrue(ItemStack.matches(preview, result) && port.extractItem(slot, 1, false).isEmpty(), "One complete delivery per outlet");
            return result;
        }
        private void drained(IItemHandler port, IEnergyStorage energy) {
            for (int i = 0; i < port.getSlots(); ++i) h.assertTrue(port.getStackInSlot(i).isEmpty(), "Unexpected leftover in slot " + i);
            h.assertTrue(energy.getEnergyStored() == 0, "Every supplied FE accounted for");
        }

        void start() {
            h.setBlock(SPRING.below(), Blocks.STONE);
            h.setBlock(STILL.below(), Blocks.STONE);
            h.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
            h.setBlock(STILL, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            MineralSpringBlockEntity spring = TestStackData.getBlockEntity(h, SPRING);
            var raw = items(SPRING).extractItem(0, 1, false);
            var sample = WaterBatchPackets.require(raw);
            source = sample.inputLedger();
            distillate = sample.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING).pureWater();
            h.assertTrue(sample.inputMillibuckets() == 1_000 && spring.remainingMillibuckets() == 63_000
                    && distillate.totalMicrograms() == 997_211_790L, "Use a single measured spring draw");
            still = items(STILL);
            feed(still, raw);
            pay(power(STILL), 200);
            h.runAfterDelay(1, () -> pay(power(STILL), 200));
            h.runAfterDelay(87, this::feedDistillate);
            payFurnace(89, 10_239);
            h.runAfterDelay(419, this::payLastUnit);
            h.runAfterDelay(425, this::runOrders);
            payFurnace(426, 10_240);
            h.runAfterDelay(755, this::finish);
        }

        private void feedDistillate() {
            ItemStack water = take(still, 1);
            for (int i = 2; i <= 4; ++i) kept = kept.plus(read(take(still, i)));
            h.assertTrue(read(water).equals(distillate) && kept.plus(distillate).elementalComposition().equals(source.elementalComposition()),
                    "Retain all salt, filter cake and residual water");
            drained(still, power(STILL));
            var cell = PLANT.north().above();
            for (var p : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
                h.setBlock(p, p.equals(cell) ? Blocks.AIR : ModContent.KILN_BRICKS.get());
            }
            h.setBlock(cell.above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(PLANT, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            MineralPlantEntity furnace = TestStackData.getBlockEntity(h, PLANT);
            h.assertTrue(furnace.inspect().formed() && furnace.cost() == 32, "Form the existing powered mineral furnace");
            plant = items(PLANT);
            power = power(PLANT);
            feed(plant, water);
        }

        private void payLastUnit() {
            MineralPlantEntity furnace = TestStackData.getBlockEntity(h, PLANT);
            h.assertTrue(furnace.progress() == 319 && power.getEnergyStored() == 31 && read(plant.getStackInSlot(0)).equals(distillate),
                    "A single missing FE must keep the entire water draw reserved");
            for (int i = 2; i < plant.getSlots(); ++i) h.assertTrue(plant.extractItem(i, 1, false).isEmpty(), "No unpaid gas");
            pay(power, 1);
        }

        private void runOrders() {
            var hydrogen = take(plant, 2);
            var oxygen = take(plant, 3);
            var tail = take(plant, 4);
            drained(plant, power);
            h.assertTrue(read(hydrogen).equals(mass("hydrogen", 108 * G)) && read(oxygen).equals(mass("oxygen", 864 * G))
                    && read(tail).equals(distillate.partition(972 * G).remainder()) && read(tail).totalMicrograms() == 25_211_790L,
                    "The mineral furnace must supply both orders from one draw and keep its complementary lot");
            kept = kept.plus(read(tail));
            var cut = CrystalProcess.prepare(input(batch("silicon", 28 * G), tail, new ItemStack(PrecisionContent.EMPTY_CARRIER.get())));
            h.assertTrue(cut != null && cut.outputs().size() == 4 && read(cut.outputs().get(3)).totalMicrograms() == 7_211_790L,
                    "The furnace tail can still supply an upstream wafer order");
            var pilot = input(cooler(), hydrogen, oxygen);
            var trial = LaunchProcess.prepare(pilot);
            h.assertTrue(trial != null && trial.cost() == 6_400 && !LaunchProcess.isLaunch(trial) && LaunchProcess.payload(pilot).isEmpty(),
                    "An explicit reusable test fixture cannot deploy anything");
            var check = commit(h, pilot, trial);
            h.assertTrue(check.size() == 4 && water(check.get(0), 108 * G) && ItemStack.matches(check.get(3), cooler())
                    && read(check.get(1)).equals(mass("hydrogen", 96 * G)) && read(check.get(2)).equals(mass("oxygen", 768 * G)),
                    "The checked cooler returns next to both separate, reusable tails");
            var load = input(collector(), check.get(1), check.get(2));
            var flight = LaunchProcess.prepare(load);
            var reserved = LaunchProcess.payload(load);
            h.assertTrue(flight != null && LaunchProcess.isLaunch(flight) && flight.cost() == 25_600
                    && saved(reserved).equals(saved(load.get(0))) && !ItemStack.matches(reserved, OrbitalFabrication.exampleSatellite()),
                    "The exact printed tracker and measured mirror must enter the reservation");
            var landed = commit(h, load, flight);
            h.assertTrue(landed.size() == 1 && water(landed.get(0), 864 * G)
                    && OrbitalFabrication.requireSatellite(reserved).totalMicrograms() == 22_188_895_879_067L,
                    "Only recovered water remains on the pad after the collector leaves");
            ItemStack joined = join(check.get(0), landed.get(0));
            h.assertTrue(read(joined).totalMicrograms() == 972 * G && read(joined).amountsMicrograms().size() == 1
                    && kept.plus(read(joined)).elementalComposition().equals(source.elementalComposition()),
                    "All spring atoms accounted for before the second furnace order");
            feed(plant, joined);
        }

        private ItemStack join(ItemStack first, ItemStack second) {
            MaterialLedger combined = read(first).plus(read(second));
            h.setBlock(SCALE.below(), Blocks.STONE);
            h.setBlock(SCALE, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.WEST));
            h.setBlock(SCALE.above(), MaterialBlocks.PORTIONING_UNIT.get());
            ProcessScaleEntity scale = TestStackData.getBlockEntity(h, SCALE);
            var inlet = items(SCALE);
            try (var group = new GameTestPlayers(h)) {
                var player = group.create();
                player.setPos(scale.getBlockPos().getCenter().add(-1.5, -.5, 0));
                player.setItemInHand(InteractionHand.MAIN_HAND, NONE);
                for (int i = 0; i < MeteringProgram.CERAMIC.ordinal(); ++i) use(player, scale.getBlockPos().above());
                for (ItemStack part : List.of(first, second)) {
                    player.setItemInHand(InteractionHand.MAIN_HAND, part);
                    use(player, scale.getBlockPos());
                    h.assertTrue(player.getMainHandItem().isEmpty() && scale.signal() == 3, "Accumulate below the ceramic stop");
                }
                ItemStack inspected = inlet.getStackInSlot(0).copy();
                h.assertTrue(read(inspected).equals(combined), "Physical scale must preserve the actual return lots");
                player.setShiftKeyDown(true);
                use(player, scale.getBlockPos());
                int slot = player.getInventory().findSlotMatchingItem(inspected);
                h.assertTrue(slot >= 0 && inlet.getStackInSlot(0).isEmpty() && scale.signal() == 0,
                        "Sneaking retrieves the whole accumulated feed without taking a stroke");
                return player.getInventory().removeItemNoUpdate(slot);
            }
        }

        private void use(ServerPlayer player, BlockPos target) {
            var hit = new BlockHitResult(target.getCenter().add(-.5, 0, 0), Direction.WEST, target, false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                    .consumesAction(), "Operate the process scale in survival");
        }

        private void finish() {
            var hydrogen = take(plant, 2);
            var oxygen = take(plant, 3);
            drained(plant, power);
            h.assertTrue(received == 20_880 && read(hydrogen).equals(mass("hydrogen", 108 * G))
                    && read(oxygen).equals(mass("oxygen", 864 * G)) && LaunchProcess.accepts(1, hydrogen)
                    && LaunchProcess.accepts(2, oxygen) && kept.plus(read(hydrogen)).plus(read(oxygen)).elementalComposition()
                    .equals(source.elementalComposition()), "Recover precisely the starting inventory using a second paid mineral order");
            System.out.println("LAUNCH_SUPPLY_PASS spring_mB=1000 trial_water_ug=108000000 launch_water_ug=864000000"
                    + " joined_ug=972000000 tail_ug=25211790 recovered_H_ug=" + read(hydrogen).totalMicrograms()
                    + " recovered_O_ug=" + read(oxygen).totalMicrograms() + " upstream_FE=" + received + " planned_pad_FE=32000");
            h.succeed();
        }
    }

    private static boolean water(ItemStack result, long amount) {
        var liquid = ThermalWaterPackets.requireColdWater(result);
        return amount == liquid.totalMicrograms() && liquid.amountsMicrograms().size() == 1
                && liquid.elementalComposition().equals(mass("water", amount).elementalComposition());
    }

    private static ItemStackHandler slots(List<ItemStack> feed) {
        var slots = new ItemStackHandler(PrecisionPlan.INPUTS + PrecisionPlan.OUTPUTS);
        for (int i = 0; i < feed.size(); ++i) slots.setStackInSlot(i, feed.get(i).copy());
        return slots;
    }

    private static ProcessingTransaction.Prepared reserve(ItemStackHandler inventory, List<ItemStack> feed, PrecisionPlan plan) {
        List<ProcessingTransaction.Consumption> in = new ArrayList<>();
        List<ProcessingTransaction.Production> out = new ArrayList<>();
        for (int i = 0; i < feed.size(); ++i) {
            int count = plan.counts().get(i);
            if (count != 0) in.add(new ProcessingTransaction.Consumption(i, feed.get(i), count));
        }
        var expected = plan.outputs();
        for (int i = 0; i < expected.size(); ++i) out.add(new ProcessingTransaction.Production(PrecisionPlan.INPUTS + i, expected.get(i)));
        return ProcessingTransaction.prepare(inventory, in, out, slot -> slot >= PrecisionPlan.INPUTS && slot < inventory.getSlots());
    }

    private static List<ItemStack> commit(GameTestHelper h, List<ItemStack> feed, PrecisionPlan plan) {
        var inventory = slots(feed);
        var before = inventory.serializeNBT().copy();
        var ready = reserve(inventory, feed, plan);
        h.assertTrue(ready.ready() && inventory.serializeNBT().equals(before) && plan.counts().equals(List.of(1, 1, 1, 0, 0, 0)),
                "Preview may only reserve one tool or payload and both supply packets");
        h.assertTrue(ProcessingTransaction.commit(ready) == ProcessingTransaction.Result.COMMITTED,
                "A complete order must commit all slots together");
        var done = inventory.serializeNBT().copy();
        h.assertTrue(ProcessingTransaction.commit(ready) != ProcessingTransaction.Result.COMMITTED && done.equals(inventory.serializeNBT()),
                "Repeated submission cannot issue a second delivery");
        for (int i = 0; i < PrecisionPlan.INPUTS; ++i) {
            int used = plan.counts().get(i);
            h.assertTrue(inventory.getStackInSlot(i).getCount() == feed.get(i).getCount() - used, "Actual withdrawal in slot " + i);
            if (used > 0) feed.get(i).shrink(used);
        }
        List<ItemStack> result = new ArrayList<>();
        for (int i = PrecisionPlan.INPUTS; i < inventory.getSlots(); ++i) {
            var product = inventory.extractItem(i, 64, false);
            if (!product.isEmpty()) result.add(product);
        }
        h.assertTrue(result.stream().map(LaunchProcessGameTests::saved).toList()
                .equals(plan.outputs().stream().map(LaunchProcessGameTests::saved).toList()), "Result packets differ from preview");
        return result;
    }

    @GameTest(template = "empty", batch = "launch_contract")
    public static void flightFirstReturnsBothTrialFeedsAndRetainsTheMeasuredPayload(GameTestHelper h) {
        var input = charge(collector(), 108 * G, 864 * G);
        var original = input.stream().map(LaunchProcessGameTests::saved).toList();
        var operation = LaunchProcess.prepare(input);
        var stages = new String[] {"ground_test", "payload_check", "pad_link", "orbit_transfer", "array_deploy"};
        h.assertTrue(LaunchProcess.isLaunch(operation) && operation.id().equals("launch") && operation.duration() == 800
                && operation.cost() == 25_600 && Arrays.equals(LaunchProcess.stageIds(), stages), "Each flight has four paid work steps");
        for (int i = 0; i < 800; ++i) {
            var step = operation.at(i);
            h.assertTrue(step.id().equals(stages[1 + i / 200]) && step.fePerTick() == 32 && operation.paidThrough(i) == i * 32,
                    "A resumed flight must have paid its precise prefix");
        }
        ItemStack snapshot = LaunchProcess.payload(input);
        var expected = saved(snapshot);
        snapshot.getOrCreateTag().putBoolean("Decoy", true);
        var outgoing = LaunchProcess.payload(input);
        operation.outputs().forEach(s -> s.setCount(0));
        h.assertTrue(input.stream().map(LaunchProcessGameTests::saved).toList().equals(original) && saved(outgoing).equals(expected)
                && expected.equals(original.get(0)) && operation.paidThrough(800) == 25_600,
                "Rechecking or changing a preview must not mutate the reserved satellite or outputs");
        var ground = commit(h, input, operation);
        h.assertTrue(ground.size() == 3 && water(ground.get(0), 864 * G) && read(ground.get(1)).equals(mass("hydrogen", 12 * G))
                && read(ground.get(2)).equals(mass("oxygen", 96 * G)) && input.stream().allMatch(ItemStack::isEmpty)
                && OrbitalFabrication.isSatellite(outgoing) && saved(outgoing).equals(expected),
                "The one reserved copy survives consumption, with both trial feeds independently available");
        var trial = input(cooler(), ground.get(1), ground.get(2));
        var test = LaunchProcess.prepare(trial);
        h.assertTrue(test != null && test.id().equals("ground_test") && test.duration() == 200 && test.cost() == 6_400
                && test.at(0).id().equals("ground_test") && test.paidThrough(199) == 6_368 && test.paidThrough(200) == 6_400
                && !LaunchProcess.isLaunch(test) && LaunchProcess.payload(trial).isEmpty(), "Trial fixture selects the short work order");
        var trialOutputs = commit(h, trial, test);
        h.assertTrue(trialOutputs.size() == 2 && water(trialOutputs.get(0), 108 * G) && ItemStack.matches(trialOutputs.get(1), cooler()),
                "Spend the last gas lots and recover the real glass cooler");
        var returnedWater = read(ground.get(0)).plus(read(trialOutputs.get(0)));
        var again = MineralProcesses.react(ImpurityMaterials.create(returnedWater), NONE);
        h.assertTrue(again != null && again.products().size() == 2 && read(again.products().get(0)).equals(mass("hydrogen", 108 * G))
                && read(again.products().get(1)).equals(mass("oxygen", 864 * G)), "Both water returns must remain a single furnace-compatible lot");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "launch_contract")
    public static void aOneMicrogramTailStaysInItsOwnCarrierAndShortOrdersCannotDowngrade(GameTestHelper h) {
        for (boolean flight : List.of(true, false)) {
            ItemStack tool = flight ? collector() : cooler();
            long hydrogen = (flight ? 96 : 12) * G, oxygen = (flight ? 768 : 96) * G;
            for (boolean first : List.of(false, true)) {
                var shortOrder = charge(tool.copy(), hydrogen - (first ? 1 : 0), oxygen - (first ? 0 : 1));
                reject(h, shortOrder);
                var charge = charge(tool.copy(), hydrogen + (first ? 1 : 0), oxygen + (first ? 0 : 1));
                var plan = LaunchProcess.prepare(charge);
                h.assertTrue(plan != null && LaunchProcess.isLaunch(plan) == flight, "Do not truncate, round or redirect a selected order");
                var results = commit(h, charge, plan);
                h.assertTrue(results.size() == (flight ? 2 : 3) && water(results.get(0), hydrogen + oxygen)
                        && read(results.get(1)).equals(mass(first ? "hydrogen" : "oxygen", 1))
                        && (flight || ItemStack.matches(tool, results.get(2))), "Keep even the last microgram in an independent outlet");
            }
        }
        reject(h, charge(NONE, 108 * G, 864 * G));
        reject(h, charge(collector(), 12 * G, 96 * G));
        h.succeed();
    }

    @GameTest(template = "empty", batch = "launch_contract")
    public static void blockedOrChangedOrdersKeepTheToolAndBothOriginalGasPackets(GameTestHelper h) {
        for (ItemStack load : List.of(collector(), cooler())) {
            var feed = charge(load, 108 * G, 864 * G);
            var operation = LaunchProcess.prepare(feed);
            var inventory = slots(feed);
            int blocked = PrecisionPlan.INPUTS + operation.outputs().size() - 1;
            inventory.setStackInSlot(blocked, new ItemStack(Items.STONE, 64));
            var before = inventory.serializeNBT().copy();
            var tx = reserve(inventory, feed, operation);
            h.assertTrue(tx.result() == ProcessingTransaction.Result.OUTPUT_BLOCKED
                    && ProcessingTransaction.commit(tx) != ProcessingTransaction.Result.COMMITTED && before.equals(inventory.serializeNBT()),
                    "A blocked last outlet must prevent every withdrawal and every return");
            inventory.setStackInSlot(blocked, NONE);
            var ready = reserve(inventory, feed, operation);
            inventory.setStackInSlot(1, batch("hydrogen", 108 * G + 1));
            var changed = inventory.serializeNBT().copy();
            h.assertTrue(ready.ready() && ProcessingTransaction.commitDetailed(ready) == ProcessingTransaction.CommitStatus.INPUT_CHANGED
                    && changed.equals(inventory.serializeNBT()), "Even a slightly changed supply invalidates the entire original claim");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "launch_contract")
    public static void rejectBareCollectorsSealedGasSubstitutionsAndForgedMass(GameTestHelper h) {
        var original = collector();
        var edited = original.copy();
        var tag = MaterialStackData.customData(edited);
        tag.remove("Tracker");
        MaterialStackData.setCustomData(edited, tag);
        var falseCooler = cooler();
        falseCooler.getOrCreateTag().putString("othermod:charge", "saved");
        for (ItemStack bad : List.of(edited, new ItemStack(OrbitalContent.COLLECTOR_SATELLITE.get()),
                OrbitalFabrication.exampleDish(), new ItemStack(EngineeringComponentContent.FORMED_COOLER.get()),
                falseCooler, original.copyWithCount(2), new ItemStack(Items.DIAMOND))) {
            rejectSlot(h, 0, bad);
        }
        var padded = batch("hydrogen", 108 * G);
        padded.getTag().getList(MaterialComponents.IMPURITY_CONTENTS.name(), Tag.TAG_COMPOUND).getCompound(0).putInt("Extra", 1);
        var legacy = new ItemStack(ModContent.IMPURITY.get());
        MaterialStackData.set(legacy, MaterialComponents.IMPURITY_CONTENTS, mass("hydrogen", 108 * G));
        var nested = MaterialLedger.of(new MaterialLot(MaterialDefinitions.pureElement("hydrogen"), mass("hydrogen", 108 * G)), 108 * G);
        var mixed = ImpurityMaterials.create(mass("hydrogen", 108 * G).plus(mass("oxygen", 1)));
        var wet = WetGasBatchPackets.create(GasBatchPackets.Species.HYDROGEN, mass("hydrogen", 108 * G), mass("water", 18 * G));
        var dry = GasBatchPackets.createFromMass(GasBatchPackets.Species.HYDROGEN, 108 * G, GasBatchPackets.ELECTROLYSIS);
        for (ItemStack bad : List.of(padded, legacy, mixed, wet, dry, ImpurityMaterials.create(nested),
                batch("hydrogen", 108 * G).copyWithCount(2), batch("oxygen", 864 * G), batch("water", 972 * G),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("hydrogen")))) rejectSlot(h, 1, bad);
        var altered = batch("oxygen", 864 * G);
        altered.getOrCreateTag().putBoolean("othermod:state", true);
        for (ItemStack bad : List.of(altered, mixed, batch("hydrogen", 108 * G), new ItemStack(Items.WATER_BUCKET))) rejectSlot(h, 2, bad);
        for (int i = 3; i < PrecisionPlan.INPUTS; ++i) rejectSlot(h, i, new ItemStack(Items.STICK));
        h.assertTrue(!LaunchProcess.accepts(-1, original) && !LaunchProcess.accepts(6, original) && !LaunchProcess.accepts(0, null)
                && !LaunchProcess.isLaunch(null) && LaunchProcess.prepare(null) == null && LaunchProcess.payload(null).isEmpty()
                && LaunchProcess.prepare(List.of(original)) == null, "Invalid input shapes cannot produce an order");
        h.succeed();
    }

    private static void rejectSlot(GameTestHelper h, int slot, ItemStack bad) {
        var invalid = charge(OrbitalFabrication.exampleSatellite(), 108 * G, 864 * G);
        invalid.set(slot, bad);
        h.assertTrue(!LaunchProcess.accepts(slot, bad), "Unexpected intake at " + slot + " for " + bad);
        reject(h, invalid);
    }

    private static void reject(GameTestHelper h, List<ItemStack> inputs) {
        var before = inputs.stream().map(LaunchProcessGameTests::saved).toList();
        h.assertTrue(LaunchProcess.prepare(inputs) == null && LaunchProcess.payload(inputs).isEmpty()
                && before.equals(inputs.stream().map(LaunchProcessGameTests::saved).toList()),
                "Invalid or insufficient input must stay untouched, with no deployable payload");
    }
}
