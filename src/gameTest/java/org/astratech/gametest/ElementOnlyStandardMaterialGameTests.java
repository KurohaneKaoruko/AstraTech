package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.material.StandardMatterComponent;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class ElementOnlyStandardMaterialGameTests {
    private static final BlockPos BENCH = new BlockPos(2, 2, 2);

    private ElementOnlyStandardMaterialGameTests() {
    }

    @GameTest(template = "empty")
    public static void elementsStillProduceExactGramAndKilogramUnitsAndRetainTheirTail(GameTestHelper helper) {
        MaterialIdentity iron = MaterialDefinitions.pureElement("iron");
        MaterialLot lot = MaterialLot.fixed(iron);
        for (ItemStack gram : List.of(StandardMaterials.gram(iron), StandardMaterials.gram(lot))) {
            helper.assertTrue(StandardMaterials.isGramItem(gram.getItem())
                            && StandardMaterials.requireLot(gram).equals(lot)
                            && StandardMaterials.requireComposition(gram).elements().equals(Map.of("iron", 1_000_000L)),
                    "Both element gram factories must retain the pure identity and exactly one gram");
        }
        for (ItemStack kilogram : List.of(StandardMaterials.kilogram(iron), StandardMaterials.kilogram(lot))) {
            helper.assertTrue(StandardMaterials.isKilogramItem(kilogram.getItem())
                            && StandardMaterials.requireLot(kilogram).equals(lot)
                            && StandardMaterials.requireComposition(kilogram).elements().equals(Map.of("iron", 1_000_000_000L)),
                    "Both element kilogram factories must retain the pure identity and exactly one kilogram");
        }

        MaterialLedger source = MaterialLedger.of(lot, 2_003_000_125L);
        MaterialLedger tail = MaterialLedger.of(lot, 125L);
        var standard = MaterialStackPacking.prepareWholeStandardUnits(source);
        var grams = MaterialStackPacking.prepareWholeGrams(source);
        helper.assertTrue(standard.status() == MaterialStackPacking.PackingStatus.PACKED
                        && standard.remainder().equals(tail) && standard.reassemble().equals(source)
                        && countUnits(standard.stacks(), true) == 2 && countUnits(standard.stacks(), false) == 3,
                "Kilogram-first element packing must still emit two kilograms, three grams and an exact 125 microgram tail");
        helper.assertTrue(grams.status() == MaterialStackPacking.PackingStatus.PACKED
                        && grams.remainder().equals(tail) && grams.reassemble().equals(source)
                        && countUnits(grams.stacks(), true) == 0 && countUnits(grams.stacks(), false) == 2_003,
                "Mineral-processing element packing must retain its gram-only output and exact tail contract");

        List<ItemStack> packed = StandardMaterials.pack(lot, 2_003_000_000L);
        helper.assertTrue(countUnits(packed, true) == 2 && countUnits(packed, false) == 3
                        && packed.stream().allMatch(stack -> StandardMaterials.isStandardItem(stack.getItem()))
                        && readAll(packed).equals(MaterialLedger.of(lot, 2_003_000_000L)),
                "The direct element pack API must still produce exact kilogram and gram items");
        assertPacket(helper, StandardMaterials.pack(lot, 2_003_000_125L), source);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void compoundAndMixtureFactoriesRejectIdentityAndLotOverloads(GameTestHelper helper) {
        for (MaterialIdentity identity : List.of(MaterialCatalog.ALUMINIUM_OXIDE, MaterialCatalog.LINING_MIX)) {
            assertRejects(helper, () -> StandardMaterials.gram(identity),
                    "A non-element identity must not create a gram item");
            assertRejects(helper, () -> StandardMaterials.kilogram(identity),
                    "A non-element identity must not create a kilogram item");
        }
        for (MaterialLot lot : List.of(aluminaGramLot(), sampledWater(900_000L, 100_000L))) {
            assertRejects(helper, () -> StandardMaterials.gram(lot),
                    "An exactly one-gram non-element lot must still be rejected by the gram factory");
            assertRejects(helper, () -> StandardMaterials.kilogram(lot),
                    "A non-element lot that divides a kilogram must still be rejected by the kilogram factory");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void directNonElementPackingRetainsWholeLotsAndRejectsInvalidRescaling(GameTestHelper helper) {
        MaterialLedger source = nonElementBatches();
        for (var entry : source.amountsMicrograms().entrySet()) {
            MaterialLedger expected = MaterialLedger.of(entry.getKey(), entry.getValue());
            assertPacket(helper, StandardMaterials.pack(entry.getKey(), entry.getValue()), expected);
        }
        MaterialLot compound = aluminaGramLot();
        MaterialLot mixture = sampledWater(900_125L, 100_000L);
        assertRejects(helper, () -> StandardMaterials.pack(compound, 1_000_001L),
                "Packet fallback must retain the rejection of a nonintegral sampled-compound enlargement");
        assertRejects(helper, () -> StandardMaterials.pack(mixture, 1_000_126L),
                "Packet fallback must not round up an unrepresentable sampled-mixture enlargement");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void bothPackingPlansMaterializeEveryNonElementIncludingSubgramLots(GameTestHelper helper) {
        MaterialLedger nonElements = nonElementBatches();
        for (var plan : List.of(MaterialStackPacking.prepareWholeGrams(nonElements),
                MaterialStackPacking.prepareWholeStandardUnits(nonElements))) {
            assertNonElementPlan(helper, plan, nonElements);
        }

        MaterialLot iron = MaterialLot.fixed(MaterialDefinitions.pureElement("iron"));
        MaterialLedger source = nonElements.plus(MaterialLedger.of(iron, 1_003_000_125L));
        var standard = MaterialStackPacking.prepareWholeStandardUnits(source);
        var grams = MaterialStackPacking.prepareWholeGrams(source);
        for (var plan : List.of(standard, grams)) {
            helper.assertTrue(plan.ready() && plan.reassemble().equals(source)
                            && plan.remainder().equals(MaterialLedger.of(iron, 125L)),
                    "Only the element tail may remain internal when element and non-element batches share a plan");
            List<ItemStack> packets = new ArrayList<>();
            for (ItemStack stack : plan.stacks()) {
                if (StandardMaterials.isStandardItem(stack.getItem())) {
                    helper.assertTrue(StandardMaterials.requireIdentity(stack).kind() == MaterialKind.ELEMENT
                                    && StandardMaterials.requireLot(stack).equals(iron),
                            "Every new standard output in a mixed plan must retain its original element lot");
                } else {
                    packets.add(stack);
                }
            }
            assertPacket(helper, packets, nonElements);
        }
        helper.assertTrue(countUnits(standard.stacks(), true) == 1 && countUnits(standard.stacks(), false) == 3
                        && countUnits(grams.stacks(), true) == 0 && countUnits(grams.stacks(), false) == 1_003,
                "Non-element packetization must preserve each packing path's element unit sizes");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void packetSeparationKeepsNonElementLotsAndItsExistingEmptyWrapper(GameTestHelper helper) {
        MaterialLot iron = MaterialLot.fixed(MaterialDefinitions.pureElement("iron"));
        MaterialLedger source = nonElementBatches().plus(MaterialLedger.of(iron, 2_003_000_000L));
        ItemStack legacy = TestStackData.transmuteCopy(ImpurityMaterials.create(source), ModContent.IMPURITY.get());
        List<ItemStack> separated = ImpurityMaterials.separate(legacy);
        var loose = ImpurityMaterials.separate(ImpurityMaterials.create(source));
        helper.assertTrue(readAll(loose).equals(source) && loose.size() == separated.size() - 1
                && loose.stream().noneMatch(stack -> stack.is(ModContent.IMPURITY.get())), "Only old packaging returns a wrapper");
        long emptyWrappers = 0;
        MaterialLedger nonElementOutput = MaterialLedger.EMPTY;
        for (ItemStack stack : separated) {
            if (StandardMaterials.isStandardItem(stack.getItem())) {
                helper.assertTrue(StandardMaterials.requireLot(stack).equals(iron),
                        "Separation must create standard units only for the source element lot");
            } else {
                MaterialLedger contents = ImpurityMaterials.requireContents(stack);
                if (contents.amountsMicrograms().isEmpty()) {
                    emptyWrappers += stack.getCount();
                } else {
                    nonElementOutput = nonElementOutput.plus(contents.times(stack.getCount()));
                }
            }
        }
        helper.assertTrue(emptyWrappers == 1 && nonElementOutput.equals(nonElementBatches())
                        && readAll(separated).equals(source)
                        && countUnits(separated, true) == 2 && countUnits(separated, false) == 3,
                "Separation must preserve all original lots and micrograms, plus exactly its existing empty accounting wrapper");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void legacyCompoundAndMixturePayloadsRoundTripAndRecoverInTheLiveStandardizer(GameTestHelper helper) {
        List<ItemStack> legacyStacks = legacyStacks();
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            for (int index = 0; index < legacyStacks.size(); index++) {
                ItemStack legacy = legacyStacks.get(index);
                MaterialLot lot = MaterialStackData.get(legacy, MaterialComponents.STANDARD_MATTER).lot();
                long unitMass = StandardMaterials.isKilogramItem(legacy.getItem()) ? 1_000_000_000L : 1_000_000L;
                MaterialLedger expected = MaterialLedger.of(lot, unitMass);
                helper.assertTrue(!MaterialStackData.has(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT)
                                && StandardMaterials.requireLot(legacy).equals(lot)
                                && StandardMaterials.requireIdentity(legacy).equals(lot.identity())
                                && MaterialProfiles.refiningLot(legacy).orElseThrow().equals(lot)
                                && StandardMaterials.requireComposition(legacy).equals(expected.times(2).elementalComposition())
                                && MaterialStackPacking.readCanonicalStack(legacy).equals(expected.times(2)),
                        "A manually constructed legacy payload must retain its lot, identity, composition and stack quantity");
                ItemStack loaded = assertLegacyRoundTrips(helper, legacy, expected.times(2));
                assertNonElementPlan(helper, MaterialStackPacking.prepareWholeGrams(
                        MaterialStackPacking.readCanonicalStack(loaded)), expected.times(2));

                StandardizationBlockEntity machine = buildBench(helper,
                        new BlockPos(2 + index % 2 * 2, 2, 2 + index / 2 * 2));
                IItemHandler inventory = machine.automationInventory();
                insert(helper, inventory, loaded);
                moveNear(player, machine);
                machine.operate(player);
                helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                                && ItemStack.matches(loaded.copyWithCount(1), inventory.getStackInSlot(0))
                                && savedRemainder(helper, machine).equals(MaterialLedger.EMPTY),
                        "The real standardizer must consume one legacy unit while retaining the other unit and no hidden tail");
                List<ItemStack> outputs = drainOutputs(inventory);
                assertPacket(helper, outputs, expected);
                helper.assertTrue(readAll(outputs).plus(MaterialStackPacking.readCanonicalStack(inventory.getStackInSlot(0)))
                                .equals(expected.times(2)),
                        "Recovered packets and untouched legacy feed must reconstruct the complete original lot ledger");
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void subgramCompoundAndMixtureFeedLeavesNoHiddenMachineRemainder(GameTestHelper helper) {
        MaterialLot compound = MaterialDefinitions.lot(MaterialCatalog.ALUMINIUM_OXIDE, 1_000L);
        MaterialLot mixture = sampledWater(100L, 25L);
        MaterialLedger source = MaterialLedger.of(Map.of(compound, 1_000L, mixture, 125L));
        StandardizationBlockEntity machine = buildBench(helper, BENCH);
        insert(helper, machine.automationInventory(), ImpurityMaterials.create(source));
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            moveNear(player, machine);
            machine.operate(player);
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                            && machine.automationInventory().getStackInSlot(0).isEmpty()
                            && savedRemainder(helper, machine).equals(MaterialLedger.EMPTY),
                    "A subgram non-element feed must complete immediately without waiting for a whole gram");
        }
        List<ItemStack> outputs = drainOutputs(machine.automationInventory());
        assertPacket(helper, outputs, source);
        helper.assertTrue(readAll(outputs).totalMicrograms() == 1125 && !outputs.get(0).is(ModContent.IMPURITY.get()),
                "The complete 1125 microgram batch must leave in one sealed carrier");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fullOutputsKeepNonElementFeedAtomicAndRetryWithPacketAndWrapperTogether(GameTestHelper helper) {
        MaterialLedger source = MaterialLedger.of(Map.of(aluminaGramLot(), 1_000_000L,
                sampledWater(900_125L, 100_000L), 1_000_125L));
        StandardizationBlockEntity machine = buildBench(helper, BENCH);
        ItemStack feed = TestStackData.transmuteCopy(ImpurityMaterials.create(source), ModContent.IMPURITY.get());
        insert(helper, machine.automationInventory(), feed);
        helper.assertTrue(machine.automationInventory().insertItem(1, feed.copy(), false).isEmpty(),
                "The second exact packet must occupy its own legal input slot");
        var saved = machine.saveWithFullMetadata();
        var entries = saved.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        ItemStack blocker = StandardMaterials.gram(MaterialDefinitions.pureElement("iron"));
        blocker.setCount(blocker.getMaxStackSize());
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < machine.automationInventory().getSlots(); slot++) {
            CompoundTag entry = TestStackData.save(blocker);
            entry.putInt("Slot", slot);
            entries.add(entry);
        }
        machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
        IItemHandler inventory = machine.automationInventory();
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            moveNear(player, machine);
            for (int freeSlots = 0; freeSlots < 2; freeSlots++) {
                List<ItemStack> before = snapshot(inventory);
                var beforeSave = machine.saveWithFullMetadata();
                machine.operate(player);
                helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.OUTPUT_BLOCKED,
                        "The non-element packet and empty wrapper must both fit before any feed is consumed");
                assertSnapshot(helper, inventory, before);
                var afterSave = machine.saveWithFullMetadata();
                helper.assertTrue(beforeSave.get("Remainder").equals(afterSave.get("Remainder"))
                                && beforeSave.getLong("LastOperation") == afterSave.getLong("LastOperation"),
                        "A blocked non-element transaction must preserve the hidden ledger and successful-operation time");
                ItemStack extracted = inventory.extractItem(StandardizationBlockEntity.INPUT_SLOTS + freeSlots, 64, false);
                helper.assertTrue(ItemStack.matches(extracted, blocker), "Automation must free one complete output slot");
            }
            machine.operate(player);
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                            && inventory.getStackInSlot(0).isEmpty() && ItemStack.matches(feed, inventory.getStackInSlot(1))
                            && savedRemainder(helper, machine).equals(MaterialLedger.EMPTY),
                    "Clearing both required output slots must allow an immediate retry that consumes exactly one packet");
        }
        ItemStack product = inventory.extractItem(StandardizationBlockEntity.INPUT_SLOTS, 64, false);
        ItemStack wrapper = inventory.extractItem(StandardizationBlockEntity.INPUT_SLOTS + 1, 64, false);
        assertPacket(helper, List.of(product), source);
        helper.assertTrue(ImpurityMaterials.requireContents(wrapper).equals(MaterialLedger.EMPTY) && wrapper.getCount() == 1
                        && MaterialStackPacking.readCanonicalStack(product)
                                .plus(MaterialStackPacking.readCanonicalStack(inventory.getStackInSlot(1))).equals(source.times(2)),
                "The retry must preserve both source batches and return the independent empty wrapper exactly once");
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS + 2; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(ItemStack.matches(blocker, inventory.getStackInSlot(slot)),
                    "A successful retry must retain every unrelated full output stack");
        }
        helper.succeed();
    }

    private static MaterialLedger nonElementBatches() {
        return MaterialLedger.of(Map.of(
                MaterialLot.fixed(MaterialCatalog.ALUMINIUM_OXIDE), 204_000_000L,
                aluminaGramLot(), 3_000_000L,
                MaterialDefinitions.lot(MaterialCatalog.ALUMINIUM_OXIDE, 1_000L), 1_000L,
                sampledWater(900_125L, 100_000L), 3_000_375L,
                sampledWater(100L, 25L), 125L,
                MaterialDefinitions.defaultLot(MaterialCatalog.LINING_MIX).orElseThrow(), 627_000_000_000L));
    }

    private static MaterialLot aluminaGramLot() {
        return new MaterialLot(MaterialCatalog.ALUMINIUM_OXIDE, MaterialLedger.of(Map.of(
                MaterialLot.fixed(MaterialDefinitions.pureElement("aluminium")), 529_412L,
                MaterialLot.fixed(MaterialDefinitions.pureElement("oxygen")), 470_588L)));
    }

    private static MaterialLot sampledWater(long water, long salt) {
        return MaterialLot.mixture(MaterialCatalog.NATURAL_WATER, MaterialLedger.of(Map.of(
                MaterialDefinitions.lot(MaterialCatalog.WATER, water), water,
                MaterialDefinitions.lot(MaterialCatalog.SODIUM_CHLORIDE, salt), salt)));
    }

    private static List<ItemStack> legacyStacks() {
        return List.of(legacyUnit(aluminaGramLot(), false),
                legacyUnit(MaterialDefinitions.lot(MaterialCatalog.ALUMINIUM_OXIDE, 1_000_000_000L), true),
                legacyUnit(sampledWater(900_000L, 100_000L), false),
                legacyUnit(sampledWater(900_000_000L, 100_000_000L), true));
    }

    /** Saved payload fixture deliberately bypassing the factories that now reject non-elements. */
    private static ItemStack legacyUnit(MaterialLot lot, boolean kilogram) {
        ItemStack legacy = new ItemStack(kilogram ? ModContent.MATERIAL_KILOGRAM.get() : ModContent.MATERIAL_GRAM.get(), 2);
        MaterialStackData.set(legacy, MaterialComponents.STANDARD_MATTER, new StandardMatterComponent(lot));
        return legacy;
    }

    private static ItemStack assertLegacyRoundTrips(GameTestHelper helper, ItemStack legacy, MaterialLedger expected) {
        StandardMatterComponent matter = MaterialStackData.get(legacy, MaterialComponents.STANDARD_MATTER);
        var json = StandardMatterComponent.CODEC.encodeStart(JsonOps.INSTANCE, matter).result().orElseThrow();
        helper.assertTrue(StandardMatterComponent.CODEC.parse(JsonOps.INSTANCE, json).result().orElseThrow().equals(matter),
                "The legacy standard matter codec must continue accepting compounds and mixtures");
        var ops = TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE);
        var encoded = ItemStack.CODEC.encodeStart(ops, legacy).result().orElseThrow();
        ItemStack loaded = ItemStack.CODEC.parse(ops, encoded).result().orElseThrow();
        helper.assertTrue(ItemStack.matches(legacy, loaded)
                        && MaterialStackPacking.readCanonicalStack(loaded).equals(expected),
                "Item loading must retain the original non-element item ID, payload and quantity");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeItem(legacy);
            ItemStack received = buffer.readItem();
            helper.assertTrue(ItemStack.matches(legacy, received) && buffer.readableBytes() == 0
                            && MaterialStackPacking.readCanonicalStack(received).equals(expected),
                    "Network serialization must preserve the complete legacy standard matter payload");
        } finally {
            buffer.release();
        }
        return loaded;
    }

    private static void assertNonElementPlan(GameTestHelper helper, MaterialStackPacking.PackingPlan plan,
                                             MaterialLedger expected) {
        helper.assertTrue(plan.status() == MaterialStackPacking.PackingStatus.PRESERVED_AS_LEDGER_PACKET
                        && plan.remainder().equals(MaterialLedger.EMPTY) && plan.reassemble().equals(expected),
                "A non-element packing plan must emit its whole exact ledger with no internal remainder");
        assertPacket(helper, plan.stacks(), expected);
    }

    private static void assertPacket(GameTestHelper helper, List<ItemStack> stacks, MaterialLedger expected) {
        helper.assertTrue(stacks.size() == 1, "A complete exact batch must occupy one ledger packet");
        ItemStack stack = stacks.get(0);
        helper.assertTrue(ImpurityMaterials.isImpurity(stack.getItem()) && stack.getCount() == 1
                        && !StandardMaterials.isStandardItem(stack.getItem())
                        && !MaterialStackData.has(stack, MaterialComponents.STANDARD_MATTER)
                        && ImpurityMaterials.requireContents(stack).equals(expected)
                        && MaterialStackPacking.readCanonicalStack(stack).equals(expected)
                        && StandardMaterials.requireComposition(stack).equals(expected.elementalComposition()),
                "A packet must retain the original lot keys, complete constituent ledger and every microgram");
    }

    private static long countUnits(List<ItemStack> stacks, boolean kilogram) {
        return stacks.stream().filter(stack -> kilogram ? StandardMaterials.isKilogramItem(stack.getItem())
                : StandardMaterials.isGramItem(stack.getItem())).mapToLong(ItemStack::getCount).sum();
    }

    private static MaterialLedger readAll(List<ItemStack> stacks) {
        MaterialLedger result = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) {
            result = result.plus(MaterialStackPacking.readCanonicalStack(stack));
        }
        return result;
    }

    private static StandardizationBlockEntity buildBench(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos.north(2).below(), Blocks.STONE);
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, StandardizationContent.STANDARDIZATION_MACHINE.get());
        StandardizationBlockEntity machine = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        helper.assertTrue(machine != null && machine.automationInventory().getSlots()
                        == StandardizationBlockEntity.INPUT_SLOTS + StandardizationBlockEntity.OUTPUT_SLOTS,
                "Recovery must use the actual registered standardizer and its full automation inventory");
        return machine;
    }

    private static void moveNear(ServerPlayer player, StandardizationBlockEntity machine) {
        BlockPos pos = machine.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() - 1.5);
    }

    private static void insert(GameTestHelper helper, IItemHandler inventory, ItemStack feed) {
        helper.assertTrue(inventory.isItemValid(0, feed) && inventory.insertItem(0, feed.copy(), false).isEmpty(),
                "The real automation handler must accept the complete supported feed");
    }

    private static MaterialLedger savedRemainder(GameTestHelper helper, StandardizationBlockEntity machine) {
        return MaterialLedger.CODEC.parse(TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE),
                machine.saveWithFullMetadata().get("Remainder")).result().orElseThrow();
    }

    private static List<ItemStack> snapshot(IItemHandler inventory) {
        List<ItemStack> result = new ArrayList<>();
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            result.add(inventory.getStackInSlot(slot).copy());
        }
        return List.copyOf(result);
    }

    private static void assertSnapshot(GameTestHelper helper, IItemHandler inventory, List<ItemStack> expected) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(ItemStack.matches(expected.get(slot), inventory.getStackInSlot(slot)),
                    "A blocked non-element batch must leave slot " + slot + " and all its components untouched");
        }
    }

    private static List<ItemStack> drainOutputs(IItemHandler inventory) {
        List<ItemStack> outputs = new ArrayList<>();
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < inventory.getSlots(); slot++) {
            ItemStack output = inventory.extractItem(slot, 64, false);
            if (!output.isEmpty()) {
                outputs.add(output);
            }
        }
        return List.copyOf(outputs);
    }

    private static void assertRejects(GameTestHelper helper, Runnable action, String message) {
        boolean rejected = false;
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        helper.assertTrue(rejected, message);
    }
}
