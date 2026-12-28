package org.astratech.content.precision;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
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
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.impurityseparator.ImpuritySeparatorBlock;
import org.astratech.content.impurityseparator.ImpuritySeparatorBlockEntity;
import org.astratech.content.impurityseparator.ImpuritySeparatorContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CrystalProcessGameTests {
    private static final long G = StandardMaterials.GRAM_MICROGRAMS;

    private static MaterialLedger element(String name, long ug) {
        return MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement(name)), ug);
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static ItemStack silicon(long ug) { return ImpurityMaterials.create(element("silicon", ug)); }
    private static ItemStack water(long ug) {
        return ImpurityMaterials.create(SiliconReductionProcess.ledger(MaterialCatalog.WATER, ug));
    }
    private static ItemStack fixture() { return new ItemStack(PrecisionContent.EMPTY_CARRIER.get()); }
    private static List<ItemStack> input(ItemStack feed, ItemStack water) {
        return new ArrayList<>(List.of(feed, water, fixture(), ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
    }
    private static IItemHandler port(GameTestHelper h, BlockPos position) {
        return TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(position), Direction.UP);
    }

    @GameTest(template = "empty", batch = "crystal_process", timeoutTicks = 140)
    public static void reductionAndActualDistillateSupplyAMountAndRecyclableSwarf(GameTestHelper h) {
        BlockPos spring = new BlockPos(1, 2, 1), purifier = new BlockPos(3, 2, 1);
        h.setBlock(spring.below(), Blocks.STONE);
        h.setBlock(spring, WaterPurificationContent.MINERAL_SPRING.get());
        h.setBlock(purifier.below(), Blocks.STONE);
        h.setBlock(purifier, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        MineralSpringBlockEntity source = TestStackData.getBlockEntity(h, spring);
        IItemHandler sourcePort = port(h, spring), inlet = port(h, purifier);
        IEnergyStorage energy = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, h.absolutePos(purifier), Direction.UP);
        var raw = sourcePort.extractItem(0, 1, false);
        var original = WaterBatchPackets.require(raw);
        h.assertTrue(source.remainingMillibuckets() == 63_000 && !CrystalProcess.accepts(1, raw)
                && inlet.insertItem(0, raw, false).isEmpty() && energy.receiveEnergy(400, false) == 200
                && energy.receiveEnergy(200, false) == 200, "Charge 400 FE and one non-interchangeable spring batch");
        h.runAfterDelay(86, () -> {
            var distillate = inlet.extractItem(WaterPurificationBlockEntity.DISTILLATE, 1, false);
            var salt = inlet.extractItem(WaterPurificationBlockEntity.SALT, 1, false);
            var cake = inlet.extractItem(WaterPurificationBlockEntity.CAKE, 1, false);
            var residual = inlet.extractItem(WaterPurificationBlockEntity.RESIDUAL, 1, false);
            h.assertTrue(energy.getEnergyStored() == 0 && read(distillate).totalMicrograms() == 997_211_790L
                    && CrystalProcess.accepts(1, distillate) && !CrystalProcess.accepts(1, residual), "Use actual distillate, never bleed water");
            var quartz = ImpurityMaterials.create(SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 60 * G));
            var carbon = StandardMaterials.gram(MaterialDefinitions.pureElement("carbon")).copyWithCount(24);
            var reduction = SiliconReductionProcess.prepare(quartz, carbon);
            h.assertTrue(reduction != null && reduction.products().size() == 2, "One exact quartz and carbon reduction");
            var si = reduction.products().get(0);
            var gas = reduction.products().get(1);
            List<ItemStack> inputs = input(si, distillate);
            var unchanged = inputs.stream().map(ItemStack::copy).toList();
            var plan = CrystalProcess.prepare(inputs);
            h.assertTrue(plan != null && plan.outputs().size() == 4 && plan.counts().equals(List.of(1, 1, 1, 0, 0, 0)), "One of each input");
            var products = plan.outputs();
            var substrate = CrystalProcess.requireSubstrate(products.get(0));
            var crop = read(products.get(1));
            var slurry = read(products.get(2));
            var left = read(products.get(3));
            var split = read(distillate).partition(18 * G);
            h.assertTrue(substrate.equals(element("silicon", 20 * G)) && crop.equals(element("silicon", 4 * G))
                    && slurry.equals(element("silicon", 4 * G).plus(split.portion())) && left.equals(split.remainder())
                    && left.totalMicrograms() == 979_211_790L && CrystalProcess.accepts(1, products.get(3))
                    && ItemStack.matches(CrystalProcess.releaseCarrier(products.get(0)), fixture()), "Keep all four outlets and one fixture");
            assertUnchanged(h, inputs, unchanged);
            var separated = recoverWetSilicon(h, products.get(2));
            h.assertTrue(separated.equals(slurry), "Physical separator returns all captured water and silicon");
            var feed = read(quartz).plus(read(carbon)).plus(original.inputLedger());
            var outputs = read(gas).plus(substrate).plus(crop).plus(separated).plus(left)
                    .plus(read(salt)).plus(read(cake)).plus(read(residual));
            h.assertTrue(feed.totalMicrograms() == outputs.totalMicrograms() && feed.elementalComposition().equals(outputs.elementalComposition()),
                    "Close CO, every salt and solid, the water left in the purifier, kerf and substrate");
            System.out.println("CRYSTAL_PROCESS_PASS charge_ug=" + read(si).totalMicrograms() + " substrate_ug=" + substrate.totalMicrograms()
                    + " crop_ug=" + crop.totalMicrograms() + " slurry_ug=" + slurry.totalMicrograms() + " water_left_ug=" + left.totalMicrograms()
                    + " purifier_FE=400 planned_FE=" + plan.cost());
            h.succeed();
        });
    }

    private static MaterialLedger recoverWetSilicon(GameTestHelper h, ItemStack slurry) {
        var p = new BlockPos(5, 2, 2);
        h.setBlock(p.below(), Blocks.STONE);
        h.setBlock(p, ImpuritySeparatorContent.IMPURITY_SEPARATOR.get().defaultBlockState().setValue(ImpuritySeparatorBlock.FACING, Direction.NORTH));
        h.setBlock(p.south().below(), Blocks.BARREL);
        h.setBlock(p.south(), Blocks.OAK_FENCE);
        h.setBlock(p.south(2).below(), Blocks.CAULDRON);
        h.setBlock(p.south(2).west().below(), Blocks.BARREL);
        h.setBlock(p.south(2).east().below(), Blocks.BARREL);
        h.setBlock(p.south(3).below(), Blocks.OAK_SLAB);
        ImpuritySeparatorBlockEntity separator = TestStackData.getBlockEntity(h, p);
        IItemHandler channel = port(h, p);
        h.assertTrue(separator.inspect().formed() && channel.insertItem(0, slurry, true).isEmpty()
                && channel.getStackInSlot(0).isEmpty() && channel.insertItem(0, slurry, false).isEmpty(), "Form the real separator and insert once");
        try (var players = new GameTestPlayers(h)) {
            var operator = players.create();
            BlockPos pos = h.absolutePos(p);
            operator.setPos(pos.getCenter().add(0, 0, -1.5));
            operator.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var hit = new BlockHitResult(pos.getCenter().add(0, 0, -.5), Direction.NORTH, pos, false);
            h.assertTrue(operator.gameMode.useItemOn(operator, h.getLevel(), operator.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                    .consumesAction() && channel.getStackInSlot(0).isEmpty(), "Empty hand separates the slurry in survival");
        }
        MaterialLedger total = MaterialLedger.EMPTY;
        int grams = 0, water = 0;
        for (int i = 1; i < channel.getSlots(); i++) {
            var actual = channel.extractItem(i, 64, false);
            if (actual.isEmpty()) continue;
            total = total.plus(read(actual));
            if (StandardMaterials.isGramItem(actual.getItem()) && CrystalProcess.accepts(0, actual)) grams += actual.getCount();
            if (CrystalProcess.accepts(1, actual)) water++;
        }
        h.assertTrue(grams == 4 && water == 1, "Return four silicon grams and one reusable 18 g water charge");
        return total;
    }

    @GameTest(template = "empty", batch = "crystal_process")
    public static void partialGramDeliveryKeepsSurplusAndAllPaidStepBoundaries(GameTestHelper h) {
        var grams = StandardMaterials.gram(MaterialDefinitions.pureElement("silicon"));
        for (int i = 1; i < 28; i++) {
            var feed = grams.copyWithCount(i);
            h.assertTrue(CrystalProcess.accepts(0, feed) && CrystalProcess.prepare(input(feed, water(18 * G))) == null,
                    "Automation may top up an incomplete charge without triggering production");
        }
        var inputs = input(grams.copyWithCount(57), water(18 * G));
        var plan = CrystalProcess.prepare(inputs);
        h.assertTrue(plan != null && plan.id().equals("crystal") && plan.counts().equals(List.of(28, 1, 1, 0, 0, 0))
                && plan.outputs().size() == 3 && plan.duration() == 540 && plan.cost() == 17_280, "Take 28 grams and one rinse, leaving 29 grams");
        for (int tick = 0; tick < 540; tick++) {
            String stage = tick < 160 ? "float_zone" : tick < 360 ? "directional_growth" : tick < 460 ? "wire_saw" : "lapping";
            h.assertTrue(plan.at(tick).id().equals(stage) && plan.paidThrough(tick) == tick * 32
                    && plan.paidThrough(tick + 1) - plan.paidThrough(tick) == plan.at(tick).fePerTick(), "Contiguous work history at " + tick);
        }
        var inventory = inventory(inputs);
        var prepared = transaction(inventory, plan);
        h.assertTrue(prepared.ready() && inventory.getStackInSlot(0).getCount() == 57
                && ProcessingTransaction.commit(prepared) == ProcessingTransaction.Result.COMMITTED
                && inventory.getStackInSlot(0).getCount() == 29 && inventory.getStackInSlot(1).isEmpty()
                && inventory.getStackInSlot(2).isEmpty() && inventory.getStackInSlot(9).isEmpty()
                && ProcessingTransaction.commit(prepared) != ProcessingTransaction.Result.COMMITTED, "Exactly one charge, no empty water packet or second commit");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "crystal_process")
    public static void blockedRemainderAndReplacedInletPreserveEveryStack(GameTestHelper h) {
        var inputs = input(silicon(28 * G), water(45 * G));
        var plan = CrystalProcess.prepare(inputs);
        h.assertTrue(plan != null && plan.outputs().size() == 4, "Remainder is a real fourth output");
        var inventory = inventory(inputs);
        inventory.setStackInSlot(9, new ItemStack(Items.STONE, 64));
        var original = inventory.serializeNBT().copy();
        var blocked = transaction(inventory, plan);
        h.assertTrue(blocked.result() == ProcessingTransaction.Result.OUTPUT_BLOCKED
                && ProcessingTransaction.commit(blocked) != ProcessingTransaction.Result.COMMITTED
                && inventory.serializeNBT().equals(original), "Do not drop the last water outlet when blocked");
        inventory.setStackInSlot(9, ItemStack.EMPTY);
        var stale = transaction(inventory, plan);
        inventory.setStackInSlot(1, water(46 * G));
        var replaced = inventory.serializeNBT().copy();
        h.assertTrue(stale.ready() && ProcessingTransaction.commit(stale) != ProcessingTransaction.Result.COMMITTED
                && inventory.serializeNBT().equals(replaced), "A paid order cannot claim a different water lot");
        var preview = plan.outputs();
        preview.forEach(stack -> stack.setCount(0));
        h.assertTrue(plan.outputs().stream().noneMatch(ItemStack::isEmpty), "Previews must not alias a staged result");
        h.succeed();
    }

    private static ItemStackHandler inventory(List<ItemStack> inputs) {
        var inventory = new ItemStackHandler(10);
        for (int i = 0; i < inputs.size(); i++) inventory.setStackInSlot(i, inputs.get(i).copy());
        return inventory;
    }

    private static ProcessingTransaction.Prepared transaction(ItemStackHandler inventory, PrecisionPlan plan) {
        List<ProcessingTransaction.Consumption> claims = new ArrayList<>();
        for (int i = 0; i < plan.counts().size(); i++) if (plan.counts().get(i) > 0) {
            claims.add(new ProcessingTransaction.Consumption(i, inventory.getStackInSlot(i), plan.counts().get(i)));
        }
        return ProcessingTransaction.prepareProducts(inventory, claims, plan.outputs(), slot -> slot >= 6);
    }

    @GameTest(template = "empty", batch = "crystal_process")
    public static void oneMicrogramComplementFollowsTheActualWaterVector(GameTestHelper h) {
        // Deliberately put the final microgram on H rather than the default remainder on O.
        var atoms = element("hydrogen", 2 * G + 1).plus(element("oxygen", 16 * G));
        var measured = MaterialLedger.of(new MaterialLot(MaterialCatalog.WATER, atoms), 18 * G + 1);
        var order = CrystalProcess.prepare(input(silicon(28 * G), ImpurityMaterials.create(measured)));
        h.assertTrue(order != null && order.outputs().size() == 4, "Keep a single microgram of water");
        var slurry = read(order.outputs().get(2));
        var tail = read(order.outputs().get(3));
        h.assertTrue(tail.totalMicrograms() == 1 && tail.elementalComposition().equals(element("hydrogen", 1).elementalComposition())
                && !tail.equals(read(water(1))) && slurry.plus(tail).elementalComposition().equals(measured.plus(element("silicon", 4 * G)).elementalComposition()),
                "The measured complementary lot is never replaced by a fresh default sample");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "crystal_process")
    public static void rejectUnmeteredFeedWetOrHotPacketsAndDecoratedInputs(GameTestHelper h) {
        var si = silicon(28 * G);
        var grams = StandardMaterials.gram(MaterialDefinitions.pureElement("silicon")).copyWithCount(28);
        var badCount = grams.copy();
        badCount.getOrCreateTag().putString(MaterialComponents.STANDARD_PARTICLE_COUNT.name(), "bad");
        var nested = si.copy();
        nested.getTag().getList(MaterialComponents.IMPURITY_CONTENTS.name(), Tag.TAG_COMPOUND).getCompound(0).putInt("Unexpected", 1);
        var mixed = ImpurityMaterials.create(element("silicon", 28 * G - 1).plus(element("iron", 1)));
        for (var bad : List.of(silicon(28 * G - 1), silicon(28 * G + 1), mixed, badCount, nested,
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("silicon")), new ItemStack(Items.QUARTZ),
                grams.copyWithCount(grams.getMaxStackSize() + 1), new ItemStack(Items.IRON_INGOT))) reject(h, 0, bad);
        var warm = ThermalWaterPackets.createWarmWater(read(water(ThermalWaterPackets.COOLANT_MICROGRAMS)));
        for (var bad : List.of(warm, water(18 * G - 1), new ItemStack(Items.WATER_BUCKET),
                WaterBatchPackets.create(NaturalWaterProfiles.sampleVariant(1, 1_000)),
                ImpurityMaterials.create(read(water(18 * G)).plus(element("iron", 1))))) reject(h, 1, bad);
        reject(h, 2, CrystalProcess.exampleCarrier());
        reject(h, 2, fixture().copyWithCount(2));
        for (int slot = 0; slot < 3; slot++) {
            var decorated = input(si, water(18 * G)).get(slot).copy();
            decorated.getOrCreateTag().putInt("othermod:field", 8);
            reject(h, slot, decorated);
        }
        for (int slot = 3; slot < 6; slot++) reject(h, slot, new ItemStack(Items.STICK));
        h.assertTrue(!CrystalProcess.accepts(-1, si) && !CrystalProcess.accepts(6, si) && !CrystalProcess.accepts(0, null)
                && CrystalProcess.prepare(List.of(si, water(18 * G), fixture())) == null, "No fallback slots or short inventories");
        h.succeed();
    }

    private static void reject(GameTestHelper h, int slot, ItemStack item) {
        var inputs = input(silicon(28 * G), water(18 * G));
        inputs.set(slot, item);
        var original = inputs.stream().map(ItemStack::copy).toList();
        h.assertTrue(!CrystalProcess.accepts(slot, item) && CrystalProcess.prepare(inputs) == null, "Reject unsupported slot " + slot + " " + item.getTag());
        assertUnchanged(h, inputs, original);
    }

    private static void assertUnchanged(GameTestHelper h, List<ItemStack> inputs, List<ItemStack> original) {
        for (int i = 0; i < inputs.size(); i++) h.assertTrue(ItemStack.matches(inputs.get(i), original.get(i)), "Edited slot " + i);
    }

    @GameTest(template = "empty", batch = "crystal_process")
    public static void carrierHistoryMustSurviveStorageAndRejectEveryEditedCut(GameTestHelper h) {
        var plan = CrystalProcess.prepare(input(silicon(28 * G), water(18 * G)));
        var mount = plan.outputs().get(0);
        var restored = ItemStack.of(mount.save(new CompoundTag()));
        var frame = MaterialProfiles.require(new ItemStack(EngineeringItems.IRON_ROD.get())).times(2)
                .plus(MaterialProfiles.require(new ItemStack(EngineeringComponentContent.FIRED_DIAPHRAGM.get())));
        h.assertTrue(MaterialProfiles.require(fixture()).equals(frame)
                && MaterialProfiles.require(restored).equals(frame.plus(element("silicon", 20 * G).elementalComposition()))
                && !MaterialProfiles.isRefiningAllowed(fixture()) && !MaterialProfiles.isRefiningAllowed(restored),
                "The two rods, ceramic and substrate retain their structural mass without a refining identity");
        h.assertTrue(ItemStack.matches(mount, restored) && ItemStack.matches(restored, CrystalProcess.exampleCarrier())
                && CrystalProcess.requireSubstrate(restored).equals(element("silicon", 20 * G))
                && ItemStack.matches(CrystalProcess.releaseCarrier(restored), fixture()), "A saved mount must retain its only fixture and substrate");
        rejectMount(h, fixture());
        rejectMount(h, new ItemStack(PrecisionContent.LOADED_CARRIER.get()));
        rejectMount(h, mount.copyWithCount(2));
        var named = mount.copy();
        named.getOrCreateTag().putString("extra", "unrecognized");
        rejectMount(h, named);
        corrupt(h, mount, tag -> tag.putString("Producer", "other:process"));
        corrupt(h, mount, tag -> tag.putLong("CrystalVersion", 1L));
        corrupt(h, mount, tag -> tag.putLong("RinseMicrograms", 18 * G - 1));
        corrupt(h, mount, tag -> tag.remove("Charge"));
        corrupt(h, mount, tag -> tag.getList("Charge", Tag.TAG_COMPOUND).getCompound(0).putLong("amount_micrograms", 29 * G));
        corrupt(h, mount, tag -> tag.getList("Substrate", Tag.TAG_COMPOUND).getCompound(0).putLong("amount_micrograms", 21 * G));
        corrupt(h, mount, tag -> tag.getList("Cuts", Tag.TAG_COMPOUND).remove(0));
        for (int i = 0; i < 4; i++) {
            final int index = i;
            corrupt(h, mount, tag -> tag.getList("Cuts", Tag.TAG_COMPOUND).getCompound(index).putLong("RemovedMicrograms", 0));
            corrupt(h, mount, tag -> tag.getList("Cuts", Tag.TAG_COMPOUND).getCompound(index).putString("Operation", "bypass"));
        }
        h.succeed();
    }

    private static void corrupt(GameTestHelper h, ItemStack source, Consumer<CompoundTag> change) {
        var copy = source.copy();
        var state = MaterialStackData.customData(copy);
        change.accept(state);
        MaterialStackData.setCustomData(copy, state);
        rejectMount(h, copy);
    }

    private static void rejectMount(GameTestHelper h, ItemStack mount) {
        var original = mount.copy();
        boolean invalidSubstrate = false, invalidFixture = false;
        try { CrystalProcess.requireSubstrate(mount); } catch (IllegalArgumentException expected) { invalidSubstrate = true; }
        try { CrystalProcess.releaseCarrier(mount); } catch (IllegalArgumentException expected) { invalidFixture = true; }
        h.assertTrue(invalidSubstrate && invalidFixture && ItemStack.matches(original, mount), "No substrate or empty fixture from an invalid mount");
    }
}
