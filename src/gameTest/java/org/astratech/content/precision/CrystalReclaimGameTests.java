package org.astratech.content.precision;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;

/** A fresh charge, its exact wet return, and the two-station production loop. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CrystalReclaimGameTests {
    private static final String BATCH = "crystal_reclaim";
    private static final long G = 1_000_000L;
    private static final ItemStack NONE = ItemStack.EMPTY;
    private static final BlockPos P = new BlockPos(2, 2, 2);

    private CrystalReclaimGameTests() { }

    private static MaterialLedger mass(String id, long amount) { return MineralDeposits.amount(id, amount); }
    private static ItemStack packet(String id, long amount) { return ImpurityMaterials.create(mass(id, amount)); }
    private static ItemStack grams(int count) {
        return StandardMaterials.gram(MaterialDefinitions.pureElement("silicon")).copyWithCount(count);
    }
    private static ItemStack fixture() { return new ItemStack(PrecisionContent.EMPTY_CARRIER.get()); }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static List<ItemStack> load(ItemStack si, ItemStack rinse) { return List.of(si, rinse, fixture(), NONE, NONE, NONE); }
    private static MaterialLedger water() { return mass("water", 6 * G).plus(mass("water", 12 * G)); }
    private static ItemStack silicon() {
        return SiliconReductionProcess.prepare(packet("silicon_dioxide", 60 * G), packet("carbon", 24 * G)).products().get(0);
    }
    private static ItemStack seed(GameTestHelper h) {
        var fresh = CrystalProcess.prepare(load(silicon(), ImpurityMaterials.create(water())));
        h.assertTrue(fresh != null && fresh.at(0).id().equals("float_zone") && fresh.steps().size() == 4
                && fresh.cost() == 17_280 && fresh.duration() == 540 && fresh.outputs().size() == 3
                && fresh.counts().equals(List.of(1, 1, 1, 0, 0, 0)), "Keep the original charge and receipt");
        var out = fresh.outputs();
        h.assertTrue(water().amountsMicrograms().size() == 2 && read(out.get(1)).equals(mass("silicon", 4 * G))
                && read(out.get(2)).equals(water().plus(mass("silicon", 4 * G)))
                && CrystalProcess.requireSubstrate(out.get(0)).equals(mass("silicon", 20 * G)), "Recover both water lots unchanged");
        return out.get(2);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void onlyIntactWetReturnsCanReplaceFourGrams(GameTestHelper h) {
        var wet = seed(h);
        var decorated = wet.copy();
        decorated.getOrCreateTag().putInt("foreign", 7);
        var nested = wet.copy();
        nested.getTag().getList(MaterialComponents.IMPURITY_CONTENTS.name(), Tag.TAG_COMPOUND).getCompound(0).putString("Extra", "x");
        var bad = List.of(decorated, nested, wet.copyWithCount(wet.getMaxStackSize() + 1),
                ImpurityMaterials.create(mass("water", 18 * G + 1).plus(mass("silicon", 4 * G - 1))),
                ImpurityMaterials.create(mass("water", 18 * G - 1).plus(mass("silicon", 4 * G + 1))),
                ImpurityMaterials.create(water().plus(mass("silicon", 4 * G - 1)).plus(mass("iron", 1))),
                ImpurityMaterials.create(read(wet).plus(mass("water", 1))),
                ImpurityMaterials.create(read(wet).plus(mass("silicon", 1))),
                ThermalWaterPackets.createWarmWater(mass("water", ThermalWaterPackets.COOLANT_MICROGRAMS)));
        for (var stack : bad) {
            var prior = stack.copy();
            h.assertTrue(!CrystalProcess.accepts(1, stack) && CrystalProcess.prepare(load(grams(28), stack)) == null
                    && ItemStack.matches(stack, prior), "Reject the whole off-spec or sealed packet");
        }
        h.assertTrue(CrystalProcess.accepts(1, wet) && !CrystalProcess.accepts(0, wet)
                && CrystalProcess.prepare(load(grams(23), wet)) == null
                && CrystalProcess.prepare(load(grams(24), packet("water", 18 * G))) == null
                && CrystalProcess.prepare(load(packet("silicon", 24 * G), wet)) == null,
                "No discount on fresh water or unmetered feed");
        var source = load(grams(44), wet);
        var plan = CrystalProcess.prepare(source);
        h.assertTrue(plan != null && plan.counts().equals(List.of(24, 1, 1, 0, 0, 0))
                && plan.duration() == 600 && plan.cost() == 18_240 && plan.steps().size() == 5
                && plan.at(59).id().equals("slurry_filter") && plan.at(60).id().equals("float_zone")
                && plan.at(220).id().equals("directional_growth") && plan.at(420).id().equals("wire_saw")
                && plan.at(520).id().equals("lapping"), "Keep all four steps after filtration");
        for (int t = 0; t <= 600; ++t) h.assertTrue(plan.paidThrough(t) == 16 * Math.min(t, 60) + 32 * Math.max(0, t - 60),
                "Charge each filter and crystal tick once");
        var products = plan.outputs();
        h.assertTrue(products.size() == 4 && ItemStack.matches(products.get(1), grams(2)) && ItemStack.matches(products.get(2), grams(2))
                && ItemStack.matches(products.get(3), wet) && CrystalProcess.accepts(1, products.get(3))
                && CrystalProcess.requireSubstrate(products.get(0)).equals(mass("silicon", 20 * G))
                && ItemStack.matches(source.get(0), grams(44)) && ItemStack.matches(source.get(1), wet),
                "Do not change the source or flatten the filtered water in a preview");
        System.out.println("CRYSTAL_RECLAIM_CONTRACT_PASS refused=" + bad.size() + " water_lots=2 ticks=600 FE=18240");
        h.succeed();
    }

    private static ProcessingTransaction.Prepared stage(ItemStackHandler inventory, PrecisionPlan plan) {
        List<ProcessingTransaction.Consumption> inputs = new ArrayList<>();
        for (int i = 0; i < 3; i++) inputs.add(new ProcessingTransaction.Consumption(i, inventory.getStackInSlot(i), plan.counts().get(i)));
        List<ProcessingTransaction.Production> outputs = new ArrayList<>();
        var products = plan.outputs();
        for (int i = 0; i < products.size(); i++) outputs.add(new ProcessingTransaction.Production(6 + i, products.get(i)));
        return ProcessingTransaction.prepare(inventory, inputs, outputs, slot -> slot >= 6);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void sealedFeedKeepsTwoReturnsAndBlockedRinseCancelsTheWholeMove(GameTestHelper h) {
        var inputs = load(silicon(), seed(h));
        var plan = CrystalProcess.prepare(inputs);
        h.assertTrue(plan != null && plan.counts().equals(List.of(1, 1, 1, 0, 0, 0)) && plan.outputs().size() == 4,
                "One complete 28 g packet with its 4 g unused portion");
        var inventory = new ItemStackHandler(15);
        for (int i = 0; i < 3; ++i) inventory.setStackInSlot(i, inputs.get(i).copy());
        inventory.setStackInSlot(9, new ItemStack(Items.STONE, 64));
        var prior = inventory.serializeNBT().copy();
        var blocked = stage(inventory, plan);
        h.assertTrue(blocked.result() == ProcessingTransaction.Result.OUTPUT_BLOCKED
                && ProcessingTransaction.commit(blocked) != ProcessingTransaction.Result.COMMITTED && prior.equals(inventory.serializeNBT()),
                "A blocked fourth outlet must preserve all input lots");
        inventory.setStackInSlot(9, NONE);
        var staged = stage(inventory, plan);
        h.assertTrue(staged.ready() && ProcessingTransaction.commit(staged) == ProcessingTransaction.Result.COMMITTED
                && ProcessingTransaction.commit(staged) != ProcessingTransaction.Result.COMMITTED, "Single atomic commit");
        for (int i = 0; i < 3; ++i) h.assertTrue(inventory.getStackInSlot(i).isEmpty(), "Consumed the complete sealed intake");
        var first = inventory.getStackInSlot(7);
        var second = inventory.getStackInSlot(8);
        var slurry = inventory.getStackInSlot(9);
        h.assertTrue(ItemStack.matches(first, packet("silicon", 4 * G)) && ItemStack.matches(second, first)
                && !CrystalProcess.accepts(0, first) && ItemStack.matches(slurry, inputs.get(1))
                && read(inputs.get(0)).plus(read(inputs.get(1))).equals(CrystalProcess.requireSubstrate(inventory.getStackInSlot(6))
                    .plus(read(first)).plus(read(second)).plus(read(slurry))), "No missing offcuts or 4 g makeup remainder");
        System.out.println("CRYSTAL_RECLAIM_SEALED_PASS charge_g=28 crop_g=4 unused_g=4 slurry_g=22 blocked=1 committed=1");
        h.succeed();
    }

    private static PrecisionMachineEntity install(GameTestHelper h, BlockPos pos, PrecisionMachineBlock block, String target) {
        h.setBlock(pos.below(), block.station == PrecisionStation.CRYSTAL
                ? MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get() : MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        h.setBlock(pos.south(), MaterialBlocks.FILTER_HOUSING.get());
        h.setBlock(pos, block.defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
        PrecisionMachineEntity be = TestStackData.getBlockEntity(h, pos);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var at = be.getBlockPos();
            player.setPos(at.getCenter().add(0, 0, -1.5));
            player.setShiftKeyDown(false);
            var tool = new ItemStack(Items.HOPPER);
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
            var hit = new BlockHitResult(at.getCenter().add(0, 0, -.5), Direction.NORTH, at, false);
            for (int i = 0; i < 2 && !be.automaticProgram().equals(target); ++i)
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), tool, InteractionHand.MAIN_HAND, hit).consumesAction(),
                        "Cycle the real program selector");
            h.assertTrue(be.automaticProgram().equals(target) && tool.getCount() == 1, "Selected " + target);
        }
        return be;
    }
    private static IItemHandler port(GameTestHelper h, PrecisionMachineEntity be) {
        return TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, be.getBlockPos(), Direction.WEST);
    }
    private static void feed(GameTestHelper h, PrecisionMachineEntity be, int slot, ItemStack stack) {
        var pipe = port(h, be);
        var prior = be.saveWithoutMetadata();
        h.assertTrue(pipe.insertItem(slot, stack.copy(), true).isEmpty() && prior.equals(be.saveWithoutMetadata())
                && pipe.insertItem(slot, stack.copy(), false).isEmpty() && ItemStack.matches(stack, pipe.getStackInSlot(slot)),
                "One exact side-port insertion in " + slot);
    }
    private static void reload(GameTestHelper h, PrecisionMachineEntity be) {
        var prior = be.saveWithoutMetadata();
        var old = port(h, be);
        var energy = be.energyStorage();
        be.load(prior.copy());
        be.processTick();
        h.assertTrue(!be.quarantined() && be.saveWithoutMetadata().equals(prior) && !energy.canReceive()
                && old.getSlotLimit(0) == 0 && old.extractItem(6, 1, false).isEmpty() && !old.insertItem(0, grams(1), false).isEmpty(),
                "Retire cached ports without a second transfer or debit in the reload tick");
    }
    private static MaterialComposition total(List<PrecisionMachineEntity> machines, List<ItemStack> arrays) {
        var total = MaterialComposition.ZERO;
        for (var be : machines) for (int i = 0; i < PrecisionMachineEntity.SLOTS; i++) {
            var stack = be.items().getStackInSlot(i);
            if (!stack.isEmpty()) total = total.plus(MaterialProfiles.require(stack).times(stack.getCount()));
        }
        for (var array : arrays) total = total.plus(OpticsProcess.arrayLedger(array).elementalComposition());
        return total;
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 2580)
    public static void oneWetReturnAndOneCarrierDriveTwoPaidExposures(GameTestHelper h) {
        var furnace = install(h, P, PrecisionContent.CRYSTAL_PULLER.get(), "crystal");
        var aligner = install(h, P.east(), PrecisionContent.CONTACT_ALIGNER.get(), "photo_array");
        var machines = List.of(furnace, aligner);
        var wet = seed(h);
        var mask = OpticsProcess.prepare(List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                new ItemStack(Items.COPPER_INGOT), NONE, NONE, packet("water", 72 * G), NONE)).outputs().get(0);
        feed(h, furnace, 0, grams(44));
        feed(h, furnace, 1, wet);
        feed(h, furnace, 2, fixture());
        feed(h, aligner, 1, mask);
        var film = mass("anatase", 159_734);
        var coating = film.partition(79_867);
        feed(h, aligner, 2, ImpurityMaterials.create(film));
        feed(h, aligner, 3, packet("copper_sulfate", 8 * G));
        feed(h, aligner, 4, packet("water", 72 * G));
        feed(h, aligner, 5, packet("copper", 128_000));
        List<ItemStack> arrays = new ArrayList<>();
        var initial = total(machines, arrays);
        int[] due = {36_480, 19_200}, turns = {0, 0, 0};
        int first = furnace.energyStorage().receiveEnergy(15, false);
        h.assertTrue(first == 15 && furnace.energyStorage().getEnergyStored() == 15, "One FE short");
        due[0] -= first;
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "Observe server ticks"))
                .thenExecuteFor(2410, () -> {
                    long elapsed = h.getLevel().getGameTime() - start;
                    if (elapsed == 1) {
                        h.assertTrue(furnace.progress() == 0 && furnace.paid() == 0 && furnace.status() == PrecisionMachineEntity.Status.POWER
                                && furnace.energyStorage().getEnergyStored() == 15 && ItemStack.matches(furnace.items().getStackInSlot(1), wet),
                                "Do not consume a short filter payment");
                    }
                    if (elapsed == 11) {
                        h.assertTrue(furnace.progress() == 10 && furnace.paid() == 160 && furnace.step().id().equals("slurry_filter"),
                                "Filter runs before growth");
                        reload(h, furnace);
                        h.setBlock(P.south(), Blocks.AIR);
                    }
                    if (elapsed == 13) {
                        h.assertTrue(furnace.status() == PrecisionMachineEntity.Status.STRUCTURE && furnace.progress() == 10
                                && furnace.paid() == 160, "Filtration stops with the rear filter missing");
                        h.setBlock(P.south(), MaterialBlocks.FILTER_HOUSING.get());
                    }
                    for (int i = 0; i < 2; ++i) if (due[i] > 0) due[i] -= machines.get(i).energyStorage().receiveEnergy(due[i], false);
                    if (furnace.progress() == 60 && furnace.status() == PrecisionMachineEntity.Status.RUNNING) {
                        h.assertTrue(furnace.paid() == 960 && furnace.step().id().equals("float_zone")
                                && furnace.duration() == 600 && furnace.items().getStackInSlot(6).isEmpty(), "Only filtration is paid");
                        ++turns[0];
                    }
                    if (furnace.progress() == 600) {
                        h.assertTrue(furnace.paid() == 18_240 && furnace.items().getStackInSlot(6).isEmpty(), "Full charge before commit");
                        ++turns[1];
                    }
                    if (furnace.items().getStackInSlot(7).getCount() == 1 && turns[2] < turns[1]) {
                        var side = port(h, furnace);
                        var prior = furnace.saveWithoutMetadata();
                        for (int i = 7; i <= 9; ++i) h.assertTrue(side.extractItem(i, 64, true).isEmpty() && side.extractItem(i, 64, false).isEmpty(),
                                "A partial auto-return stays reserved");
                        h.assertTrue(prior.equals(furnace.saveWithoutMetadata()) && furnace.comparator() == 15,
                                "No side extraction of a reserved return");
                        reload(h, furnace);
                        ++turns[2];
                    }
                    if (!aligner.items().getStackInSlot(6).isEmpty()) {
                        var pipe = port(h, aligner);
                        var before = aligner.saveWithoutMetadata();
                        var preview = pipe.extractItem(6, 1, true);
                        h.assertTrue(OpticsProcess.isArray(preview) && before.equals(aligner.saveWithoutMetadata()), "Simulate array collection");
                        var array = pipe.extractItem(6, 1, false);
                        var oxide = arrays.isEmpty() ? coating.portion() : coating.remainder();
                        h.assertTrue(ItemStack.matches(array, preview) && pipe.extractItem(6, 1, false).isEmpty()
                                && OpticsProcess.arrayLedger(array).equals(mass("silicon", 20 * G).plus(oxide)
                                        .plus(mass("copper", 64_000))), "Each exposure takes exactly one recovered substrate");
                        arrays.add(array);
                    }
                }).thenExecute(() -> {
                    h.assertTrue(turns[0] == 2 && turns[1] == 2 && turns[2] == 2 && arrays.size() == 2,
                            "Both coatings, crystal cycles and partial receipts were observed");
                    for (int i = 0; i < 2; i++) {
                        var be = machines.get(i);
                        h.assertTrue(!be.quarantined() && be.automatic() && be.comparator() == 0 && be.progress() == 0 && be.paid() == 0
                                && due[i] == 0 && be.energyStorage().getEnergyStored() == 0, "No unpaid or repeated run");
                        for (int slot = 6; slot < PrecisionMachineEntity.SLOTS; ++slot)
                            h.assertTrue(be.items().getStackInSlot(slot).isEmpty(), "Clear every receipt");
                    }
                    h.assertTrue(ItemStack.matches(furnace.items().getStackInSlot(0), grams(4))
                            && ItemStack.matches(furnace.items().getStackInSlot(1), wet) && ItemStack.matches(furnace.items().getStackInSlot(2), fixture())
                            && ItemStack.matches(aligner.items().getStackInSlot(1), mask)
                            && read(aligner.items().getStackInSlot(3)).equals(mass("copper_sulfate", 8 * G).plus(mass("water", 72 * G)))
                            && initial.equals(total(machines, arrays)), "One wet return, four dry grams, the original tools and one bath");
                    System.out.println("CRYSTAL_RECLAIM_LINE_PASS arrays=2 FE=55680 net_silicon_g=40 returned_g=4 slurry_g=22 bath_g=80 partial_reloads=2");
                }).thenSucceed();
    }
}
