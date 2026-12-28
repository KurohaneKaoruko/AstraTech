package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.standardization.StandardizationBlock;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialItems;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CanisterPackingGameTests {
    private static final BlockPos BENCH = new BlockPos(4, 2, 3);
    private static final int SHELL_SLOT = 8;
    private static final int OUTPUT = 9;
    private static final long GRAM = StandardMaterials.GRAM_MICROGRAMS;
    private static final long KILOGRAM = StandardMaterials.KILOGRAM_MICROGRAMS;

    private CanisterPackingGameTests() { }

    @GameTest(template = "empty")
    public static void legacyUnitsPackButAlteredUnitsCannotChangeTheLoad(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        MaterialLot iron = sampled("iron");
        ItemStack legacy = TestStackData.transmuteCopy(StandardMaterials.gram(iron), org.astratech.registry.ModContent.MATERIAL_GRAM.get(), 29);
        MaterialStackData.remove(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT);
        ItemStack wrong = StandardMaterials.gram(iron);
        MaterialStackData.set(wrong, MaterialComponents.STANDARD_PARTICLE_COUNT,
                MaterialStackData.get(StandardMaterials.kilogram(iron), MaterialComponents.STANDARD_PARTICLE_COUNT));
        ItemStack renamed = legacy.copy();
        TestStackData.setCustomName(renamed, Component.literal("reserved"));
        ItemStack shell = shell();
        ItemStack original = legacy.copy();
        for (ItemStack invalid : List.of(renamed, wrong, legacy.copyWithCount(65), new ItemStack(Items.IRON_INGOT))) {
            ItemStack before = invalid.copy();
            helper.assertTrue(MaterialCanisterItem.prepareFill(shell, invalid).isEmpty() && ItemStack.matches(before, invalid)
                            && ItemStack.matches(shell, shell()), "Do not normalize an invalid unit or mutate the shell");
        }
        reject(helper, inventory, 0, renamed);
        insert(helper, inventory, SHELL_SLOT, shell);
        reject(helper, inventory, 2, wrong);
        helper.assertTrue(machine.receiveWork(1, Direction.WEST, false) == 0, "Invalid annotation is not a packable gram");
        insert(helper, inventory, 3, legacy);
        var plan = MaterialCanisterItem.prepareFill(shell, legacy).orElseThrow();
        helper.assertTrue(ItemStack.matches(legacy, original) && ItemStack.matches(shell, shell()) && plan.material().isEmpty()
                        && machine.receiveWork(1, Direction.WEST, false) == 1, "Legacy preview preserves its sources");
        assertInputs(helper, inventory, Map.of());
        helper.assertTrue(ItemStack.matches(plan.canister(), takeCanister(helper, inventory, MaterialLedger.of(iron, 29 * GRAM))),
                "Machine and single-stack preview must agree byte for byte");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void packingLeavesTheExactSubgramTailAvailableForLaterFeed(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        MaterialLot copper = MaterialLot.fixed(MaterialDefinitions.pureElement("copper"));
        insert(helper, inventory, 0, ImpurityMaterials.create(MaterialLedger.of(copper, GRAM + 125)));
        helper.assertTrue(machine.receiveWork(1, Direction.WEST, false) == 1, "Separate a real packet with 125 µg left over");
        assertPacketProducts(helper, inventory, copper);
        var registries = helper.getLevel().registryAccess();
        var tail = machine.saveWithFullMetadata().get("Remainder");
        helper.assertTrue(MaterialLedger.CODEC.parse(NbtOps.INSTANCE, tail).result().orElseThrow().equals(MaterialLedger.of(copper, 125)),
                "The original copper tail exists independently of the canister");
        insert(helper, inventory, SHELL_SLOT, shell());
        insert(helper, inventory, 3, StandardMaterials.kilogram(copper));
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(machine.receiveWork(1, Direction.WEST, true) == 1
                            && machine.receiveWork(1, Direction.WEST, false) == 1
                            && tail.equals(machine.saveWithFullMetadata().get("Remainder")),
                    "Filling a canister cannot absorb or replace the machine tail");
            takeCanister(helper, inventory, MaterialLedger.of(copper, KILOGRAM));
            insert(helper, inventory, 0, ImpurityMaterials.create(MaterialLedger.of(copper, GRAM - 125)));
        });
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(machine.receiveWork(1, Direction.WEST, false) == 1, "Reuse all 125 µg in a new gram");
            assertPacketProducts(helper, inventory, copper);
            helper.assertTrue(MaterialLedger.CODEC.parse(NbtOps.INSTANCE, machine.saveWithFullMetadata()
                    .get("Remainder")).result().orElseThrow().equals(MaterialLedger.EMPTY), "No hidden credit after the top-up");
            helper.succeed();
        });
    }

    private static void assertPacketProducts(GameTestHelper helper, IItemHandler inventory, MaterialLot lot) {
        List<ItemStack> products = drain(helper, inventory);
        helper.assertTrue(products.size() == 1 && ItemStack.matches(products.get(0), StandardMaterials.gram(lot)),
                "Loose material yields exactly one original gram without an invented wrapper");
    }

    @GameTest(template = "empty")
    public static void onlyNinthInputAcceptsDefaultShellAndShellAloneCostsNothing(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        MaterialLot iron = sampled("iron");
        ItemStack grams = StandardMaterials.gram(iron).copyWithCount(23);
        ItemStack named = shell();
        TestStackData.setCustomName(named, Component.literal("reserved"));
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(inventory.isItemValid(slot, grams) == (slot < OUTPUT)
                            && inventory.insertItem(slot, grams.copy(), true).isEmpty() == (slot < OUTPUT),
                    "Ordinary feed must still have exactly nine inputs, slot " + slot);
            if (slot != SHELL_SLOT) reject(helper, inventory, slot, shell());
        }
        reject(helper, inventory, SHELL_SLOT, named);
        reject(helper, inventory, SHELL_SLOT, shell().copyWithCount(2));
        helper.assertTrue(inventory.insertItem(SHELL_SLOT, shell(), true).isEmpty()
                        && inventory.getStackInSlot(SHELL_SLOT).isEmpty(), "Preview accepts but does not insert the shell");
        insert(helper, inventory, SHELL_SLOT, shell());
        var registries = helper.getLevel().registryAccess();
        var before = machine.saveWithFullMetadata();
        helper.assertTrue(inventory.extractItem(SHELL_SLOT, 1, false).isEmpty()
                        && inventory.insertItem(1, grams.copy(), true).isEmpty()
                        && machine.receiveWork(4, Direction.WEST, true) == 0
                        && machine.receiveWork(4, Direction.WEST, false) == 0
                        && before.equals(machine.saveWithFullMetadata()),
                "A shell and simulated feed cannot spend work, start cooldown or change any slot");
        insert(helper, inventory, 1, grams);
        insert(helper, inventory, 7, StandardMaterials.kilogram(iron).copyWithCount(2));
        helper.assertTrue(machine.receiveWork(4, Direction.WEST, false) == 1, "Real feed can pack immediately");
        assertInputs(helper, inventory, Map.of());
        takeCanister(helper, inventory, MaterialLedger.of(iron, 2 * KILOGRAM + 23 * GRAM));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void firstStandardLotWinsWithoutSplittingKilogramsOrMixingCopperBatches(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        MaterialLot copper = sampled("copper");
        ItemStack ingot = new ItemStack(Items.COPPER_INGOT);
        ItemStack otherCopper = StandardMaterials.gram(copper.identity()).copyWithCount(12);
        ItemStack otherElement = StandardMaterials.kilogram(sampled("iron")).copyWithCount(3);
        insert(helper, inventory, 0, ingot);
        insert(helper, inventory, 1, StandardMaterials.gram(copper).copyWithCount(17));
        insert(helper, inventory, 2, otherCopper);
        insert(helper, inventory, 3, StandardMaterials.kilogram(sampled("copper")).copyWithCount(64));
        insert(helper, inventory, 5, otherElement);
        insert(helper, inventory, 7, StandardMaterials.gram(copper).copyWithCount(29));
        insert(helper, inventory, SHELL_SLOT, shell());
        helper.assertTrue(machine.receiveWork(4, Direction.WEST, false) == 1, "One offer packs the first eligible lot");
        assertInputs(helper, inventory, Map.of(0, ingot, 2, otherCopper, 3, StandardMaterials.kilogram(copper), 5, otherElement));
        takeCanister(helper, inventory, MaterialLedger.of(copper, 63 * KILOGRAM + 46 * GRAM));
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void fullCanisterAndQueuedRemainderSurviveReloadWithFourTickCooldown(GameTestHelper helper) {
        StandardizationBlockEntity original = place(helper);
        IItemHandler old = capability(helper);
        MaterialLot gold = sampled("gold");
        ItemStack kilograms = StandardMaterials.kilogram(gold);
        ItemStack grams = StandardMaterials.gram(gold).copyWithCount(11);
        insert(helper, old, 0, kilograms.copyWithCount(62));
        insert(helper, old, 2, kilograms.copyWithCount(5));
        insert(helper, old, 4, kilograms.copyWithCount(4));
        insert(helper, old, 7, grams);
        insert(helper, old, SHELL_SLOT, shell());
        helper.assertTrue(original.receiveWork(4, Direction.WEST, false) == 1, "Fill exactly one 64 kg canister");
        insert(helper, old, SHELL_SLOT, shell());
        var pending = Map.of(2, kilograms.copyWithCount(3), 4, kilograms.copyWithCount(4), 7, grams, SHELL_SLOT, shell());
        assertInputs(helper, old, pending);
        var registries = helper.getLevel().registryAccess();
        var saved = original.saveWithFullMetadata();
        helper.assertTrue(original.receiveWork(4, Direction.WEST, false) == 0
                        && saved.equals(original.saveWithFullMetadata()),
                "Replacing the shell must not allow a second paid operation in the same tick");
        var restored = (StandardizationBlockEntity) BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        IItemHandler live = capability(helper);
        helper.assertTrue(!original.operational() && !old.isItemValid(SHELL_SLOT, shell())
                        && ItemStack.matches(grams, old.insertItem(0, grams.copy(), false)),
                "The replaced handler cannot accept another shell or feed");
        for (int slot = OUTPUT; slot < old.getSlots(); slot++) {
            helper.assertTrue(old.extractItem(slot, 1, false).isEmpty(), "Stale output cannot duplicate the load at " + slot);
        }
        assertInputs(helper, live, pending);
        takeCanister(helper, live, MaterialLedger.of(gold, 64 * KILOGRAM));
        var waiting = restored.saveWithFullMetadata();
        helper.assertTrue(restored.receiveWork(4, Direction.WEST, false) == 0
                        && waiting.equals(restored.saveWithFullMetadata()),
                "Reload must not reset the cooldown on the commit tick");
        for (int delay : List.of(1, 2, 3)) {
            helper.runAfterDelay(delay, () -> helper.assertTrue(restored.receiveWork(4, Direction.WEST, true) == 0
                            && restored.receiveWork(4, Direction.WEST, false) == 0
                            && waiting.equals(restored.saveWithFullMetadata()),
                    "The second ready batch must remain untouched at tick +" + delay));
        }
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(original.receiveWork(4, Direction.WEST, false) == 0
                            && restored.receiveWork(4, Direction.WEST, false) == 1,
                    "Only the restored bench can commit the queued batch on tick four");
            assertInputs(helper, live, Map.of());
            takeCanister(helper, live, MaterialLedger.of(gold, 7 * KILOGRAM + 11 * GRAM));
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void fullOutputsAndShaftPreviewsNeverChargeOrPartiallyPack(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        insert(helper, inventory, 0, new ItemStack(Items.GOLD_INGOT));
        insert(helper, inventory, SHELL_SLOT, new ItemStack(Items.IRON_NUGGET));
        helper.assertTrue(machine.receiveWork(1, Direction.WEST, false) == 1, "Gold fills 34 output slots");
        helper.runAfterDelay(4, () -> helper.assertTrue(machine.receiveWork(1, Direction.WEST, false) == 1,
                "Ordinary iron feed in slot eight fills the last two slots"));
        helper.runAfterDelay(8, () -> {
            List<ItemStack> previous = new ArrayList<>();
            for (int slot = OUTPUT; slot < inventory.getSlots(); slot++) {
                ItemStack stack = inventory.getStackInSlot(slot);
                helper.assertTrue(!stack.isEmpty(), "The blocking fixture must occupy output " + slot);
                previous.add(stack.copy());
            }
            MaterialLot copper = sampled("copper");
            insert(helper, inventory, 0, StandardMaterials.kilogram(copper).copyWithCount(5));
            insert(helper, inventory, 6, StandardMaterials.gram(copper).copyWithCount(31));
            insert(helper, inventory, SHELL_SLOT, shell());
            NativePowerBlockEntity drive = crankDrive(helper);
            var registries = helper.getLevel().registryAccess();
            var blocked = machine.saveWithFullMetadata();
            helper.assertTrue(NativePowerNetwork.offer(drive, 4, true).accepted() == 0
                            && NativePowerNetwork.offer(drive, 4, false).accepted() == 0 && drive.storedWork() == 4
                            && blocked.equals(machine.saveWithFullMetadata()),
                    "Blocked packing keeps the shell, all material, prior outputs, cooldown and work intact");
            int last = inventory.getSlots() - 1;
            helper.assertTrue(ItemStack.matches(previous.get(previous.size() - 1), inventory.extractItem(last, 64, false)),
                    "Free only the final output");
            var ready = machine.saveWithFullMetadata();
            helper.assertTrue(NativePowerNetwork.offer(drive, 4, true).accepted() == 1 && drive.storedWork() == 4
                            && ready.equals(machine.saveWithFullMetadata()),
                    "Successful preview must not reserve, consume or pay for the load");
            helper.assertTrue(NativePowerNetwork.offer(drive, 4, false).accepted() == 1 && drive.storedWork() == 3,
                    "The same tick retry pays exactly once");
            assertInputs(helper, inventory, Map.of());
            for (int slot = OUTPUT; slot < last; slot++) {
                helper.assertTrue(ItemStack.matches(previous.get(slot - OUTPUT), inventory.extractItem(slot, 64, false)),
                        "Packing must not overwrite previous output " + slot);
            }
            takeCanister(helper, inventory, MaterialLedger.of(copper, 5 * KILOGRAM + 31 * GRAM));
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void machinePackedSiliconUnloadsToOriginalUnitsAndOneReusableShell(GameTestHelper helper) {
        StandardizationBlockEntity machine = place(helper);
        IItemHandler inventory = capability(helper);
        MaterialLot silicon = sampled("silicon");
        ItemStack kilograms = StandardMaterials.kilogram(silicon).copyWithCount(6);
        ItemStack grams = StandardMaterials.gram(silicon).copyWithCount(43);
        insert(helper, inventory, 0, kilograms);
        insert(helper, inventory, 3, grams);
        insert(helper, inventory, SHELL_SLOT, shell());
        helper.assertTrue(machine.receiveWork(4, Direction.WEST, false) == 1, "Pack the complete silicon lot");
        assertInputs(helper, inventory, Map.of());
        ItemStack filled = takeCanister(helper, inventory, MaterialLedger.of(silicon, 6 * KILOGRAM + 43 * GRAM));
        insert(helper, inventory, 0, filled);
        helper.assertTrue(machine.receiveWork(4, Direction.WEST, false) == 0, "Unloading shares the packing cooldown");
        assertInputs(helper, inventory, Map.of(0, filled));
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(machine.receiveWork(4, Direction.WEST, false) == 1, "Unload the actual machine product");
            assertInputs(helper, inventory, Map.of());
            List<ItemStack> recovered = drain(helper, inventory);
            helper.assertTrue(recovered.size() == 3 && recovered.stream().anyMatch(stack -> ItemStack.matches(stack, kilograms))
                            && recovered.stream().anyMatch(stack -> ItemStack.matches(stack, grams))
                            && recovered.stream().anyMatch(stack -> ItemStack.matches(stack, shell())),
                    "Return both original sampled stacks and exactly one default shell, without converting the tare");
            helper.succeed();
        });
    }

    private static StandardizationBlockEntity place(GameTestHelper helper) {
        helper.setBlock(BENCH, StandardizationContent.STANDARDIZATION_MACHINE.get().defaultBlockState()
                .setValue(StandardizationBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH);
    }

    private static IItemHandler capability(GameTestHelper helper) {
        var inventory = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(BENCH), Direction.UP);
        helper.assertTrue(inventory != null && inventory.getSlots() == 45 && StandardizationBlockEntity.INPUT_SLOTS == OUTPUT
                        && StandardizationBlockEntity.OUTPUT_SLOTS == 36, "The placed bench exposes nine inputs and 36 outputs");
        return inventory;
    }

    private static NativePowerBlockEntity crankDrive(GameTestHelper helper) {
        helper.setBlock(BENCH.west(2), NativePowerContent.HAND_DRIVE.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST));
        helper.setBlock(BENCH.west(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST));
        NativePowerBlockEntity drive = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH.west(2));
        try (var players = new GameTestPlayers(helper)) {
            var player = players.create();
            player.setPos(helper.absolutePos(BENCH.south()).getCenter());
            helper.assertTrue(drive.crank(player) && drive.storedWork() == 4, "Charge the real hand drive");
        }
        return drive;
    }

    private static ItemStack shell() {
        return MaterialItems.MATERIAL_CANISTER.toStack();
    }

    private static MaterialLot sampled(String element) {
        var identity = MaterialDefinitions.pureElement(element);
        return new MaterialLot(identity, MaterialLedger.of(MaterialLot.fixed(identity), GRAM));
    }

    private static void reject(GameTestHelper helper, IItemHandler inventory, int slot, ItemStack stack) {
        helper.assertTrue(!inventory.isItemValid(slot, stack) && ItemStack.matches(stack, inventory.insertItem(slot, stack.copy(), true))
                        && ItemStack.matches(stack, inventory.insertItem(slot, stack.copy(), false)) && inventory.getStackInSlot(slot).isEmpty(),
                "Invalid shell must be rejected intact at slot " + slot);
    }

    private static void insert(GameTestHelper helper, IItemHandler inventory, int slot, ItemStack stack) {
        helper.assertTrue(inventory.isItemValid(slot, stack) && inventory.insertItem(slot, stack.copy(), false).isEmpty()
                        && ItemStack.matches(stack, inventory.getStackInSlot(slot)), "Expected complete insertion into slot " + slot);
    }

    private static void assertInputs(GameTestHelper helper, IItemHandler inventory, Map<Integer, ItemStack> expected) {
        for (int slot = 0; slot < OUTPUT; slot++) {
            helper.assertTrue(ItemStack.matches(expected.getOrDefault(slot, ItemStack.EMPTY), inventory.getStackInSlot(slot)),
                    "Unexpected count, lot or components in input " + slot);
        }
    }

    private static List<ItemStack> drain(GameTestHelper helper, IItemHandler inventory) {
        List<ItemStack> outputs = new ArrayList<>();
        for (int slot = OUTPUT; slot < inventory.getSlots(); slot++) {
            ItemStack expected = inventory.getStackInSlot(slot).copy();
            if (expected.isEmpty()) continue;
            helper.assertTrue(ItemStack.matches(expected, inventory.extractItem(slot, 64, true))
                            && ItemStack.matches(expected, inventory.getStackInSlot(slot)), "Extraction preview changed output " + slot);
            ItemStack product = inventory.extractItem(slot, 64, false);
            helper.assertTrue(ItemStack.matches(expected, product) && inventory.getStackInSlot(slot).isEmpty(),
                    "Extract the complete output once at slot " + slot);
            outputs.add(product);
        }
        return outputs;
    }

    private static ItemStack takeCanister(GameTestHelper helper, IItemHandler inventory, MaterialLedger expected) {
        List<ItemStack> outputs = drain(helper, inventory);
        helper.assertTrue(outputs.size() == 1, "Packing produces just one stack in the original output area");
        ItemStack product = outputs.get(0);
        helper.assertTrue(product.is(MaterialItems.MATERIAL_CANISTER.get()) && MaterialCanisterItem.contents(product).filter(expected::equals).isPresent()
                        && MaterialProfiles.require(product).equals(MaterialProfiles.require(shell()).plus(expected.elementalComposition())),
                "The canister must preserve the exact net lot and add the shell tare only once: " + expected);
        return product;
    }
}
