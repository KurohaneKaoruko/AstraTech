package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.CalciteLimeKilnBlock;
import org.astratech.content.chemistry.CalciteLimeKilnBlockEntity;
import org.astratech.content.chemistry.CalciteLimeKilnMaterials;
import org.astratech.content.chemistry.CalciteLimeKilnStructure;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.impurityseparator.ImpuritySeparatorBlock;
import org.astratech.content.impurityseparator.ImpuritySeparatorBlockEntity;
import org.astratech.content.impurityseparator.ImpuritySeparatorContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialParticleCountComponent;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.ParticleCount;
import org.astratech.material.StandardMaterials;
import org.astratech.material.StandardMatterComponent;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CanonicalFeedComponentGameTests {
    private static final BlockPos BENCH = new BlockPos(2, 2, 2);
    private static final BlockPos SEPARATOR = new BlockPos(2, 2, 3);
    private static final BlockPos KILN = new BlockPos(5, 2, 2);
    private static final Direction FRONT = Direction.NORTH;

    private CanonicalFeedComponentGameTests() {
    }

    @GameTest(template = "empty")
    public static void standardizerRejectsUnsupportedPatchesAndRetainsReloadedFeed(GameTestHelper helper) {
        StandardizationBlockEntity machine = buildBench(helper, BENCH);
        ItemStack ingots = new ItemStack(Items.IRON_INGOT, 2);
        List<ItemStack> rejected = new ArrayList<>(unsupportedPatches(helper, ingots));
        rejected.addAll(unsupportedPatches(helper,
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("iron")).copyWithCount(2)));
        ItemStack profileOverride = ingots.copy();
        MaterialStackData.set(profileOverride, MaterialComponents.COMPOSITION, MaterialProfiles.require(ingots));
        rejected.add(profileOverride);
        ItemStack annotatedFixedItem = ingots.copy();
        MaterialStackData.set(annotatedFixedItem, MaterialComponents.STANDARD_PARTICLE_COUNT,
                new MaterialParticleCountComponent(ParticleCount.ONE_PARTICLE));
        rejected.add(annotatedFixedItem);
        ItemStack missingDefaultMatter = StandardMaterials.kilogram(MaterialDefinitions.pureElement("silicon"));
        helper.assertTrue(MaterialStackData.has(missingDefaultMatter, MaterialComponents.STANDARD_MATTER),
                "The removal fixture must start with an actual required standard-material payload");
        MaterialStackData.remove(missingDefaultMatter, MaterialComponents.STANDARD_MATTER);
        rejected.add(missingDefaultMatter);

        insert(helper, machine.automationInventory(), ingots);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            for (ItemStack feed : rejected) {
                assertRejectedAtEntrance(helper, machine, machine.automationInventory(),
                        StandardizationBlockEntity.INPUT_SLOTS, player, machine::insertFromPlayer, feed);
                machine = (StandardizationBlockEntity) reloadWithFeed(helper, machine, feed);
                List<ItemStack> before = snapshot(machine.automationInventory());
                CompoundTag saved = machine.saveWithFullMetadata();
                moveNear(player, machine);
                machine.operate(player);
                helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.INVALID_MATERIAL,
                        "A component-bearing feed already present after load must fail the real operation");
                assertSnapshot(helper, machine.automationInventory(), before);
                CompoundTag after = machine.saveWithFullMetadata();
                helper.assertTrue(saved.get("Remainder").equals(after.get("Remainder"))
                                && saved.getLong("LastOperation") == after.getLong("LastOperation"),
                        "Rejection must retain the exact microgram ledger and last successful-operation time");
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void decoratedCalcitePacketCannotEnterOrRunAnyCanonicalConsumer(GameTestHelper helper) {
        StandardizationBlockEntity machine = buildBench(helper, BENCH);
        ImpuritySeparatorBlockEntity separator = buildSeparator(helper);
        CalciteLimeKilnBlockEntity kiln = buildKiln(helper);
        ItemStack packet = ImpurityMaterials.create(MaterialLedger.of(
                MaterialLot.fixed(CalciteLimeKilnMaterials.CALCIUM_CARBONATE), 100_000_000L));
        List<ItemStack> rejected = new ArrayList<>(unsupportedPatches(helper, packet));
        ItemStack annotatedPacket = packet.copy();
        MaterialStackData.set(annotatedPacket, MaterialComponents.STANDARD_PARTICLE_COUNT,
                new MaterialParticleCountComponent(ParticleCount.ONE_PARTICLE));
        rejected.add(annotatedPacket);

        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            for (ItemStack feed : rejected) {
                helper.assertTrue(ImpurityMaterials.contents(feed).isEmpty(),
                        "An impurity ledger cannot authorize unrelated packet components");
                assertRejectedAtEntrance(helper, machine, machine.automationInventory(),
                        StandardizationBlockEntity.INPUT_SLOTS, player, machine::insertFromPlayer, feed);
                assertRejectedAtEntrance(helper, separator, separator.automationInventory(), 1,
                        player, separator::insertFromPlayer, feed);
                assertRejectedAtEntrance(helper, kiln, kiln.automationInventory(),
                        CalciteLimeKilnBlockEntity.INPUT_SLOTS, player, kiln::insertFromPlayer, feed);
            }

            insert(helper, machine.automationInventory(), packet);
            insert(helper, separator.automationInventory(), packet);
            insert(helper, kiln.automationInventory(), packet);
            ItemStack containingItems = rejected.get(1);
            machine = (StandardizationBlockEntity) reloadWithFeed(helper, machine, containingItems);
            separator = (ImpuritySeparatorBlockEntity) reloadWithFeed(helper, separator, containingItems);
            kiln = (CalciteLimeKilnBlockEntity) reloadWithFeed(helper, kiln, containingItems);
            List<ItemStack> benchBefore = snapshot(machine.automationInventory());
            List<ItemStack> separatorBefore = snapshot(separator.automationInventory());
            moveNear(player, machine);
            machine.operate(player);
            moveNear(player, separator);
            separator.operate(player);
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.INVALID_MATERIAL
                            && separator.status() == ImpuritySeparatorBlockEntity.Status.INVALID_LEDGER,
                    "Both formed manual consumers must reject the loaded container-bearing packet before commit");
            assertSnapshot(helper, machine.automationInventory(), benchBefore);
            assertSnapshot(helper, separator.automationInventory(), separatorBefore);
        }

        CalciteLimeKilnBlockEntity restoredKiln = kiln;
        List<ItemStack> kilnBefore = snapshot(restoredKiln.automationInventory());
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(restoredKiln.inspection().formed()
                            && CalciteLimeKilnStructure.hasHeat(helper.getLevel(), restoredKiln.getBlockPos(), FRONT)
                            && restoredKiln.status() == CalciteLimeKilnBlockEntity.Status.INVALID_FEED
                            && restoredKiln.progress() == 0,
                    "Actual server ticks must reject the loaded packet even with a complete, fully heated kiln");
            assertSnapshot(helper, restoredKiln.automationInventory(), kilnBefore);
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void supportedFeedsStillStandardizeWithExactLegacyLotsAndMicrograms(GameTestHelper helper) {
        MaterialLot iron = MaterialLot.fixed(MaterialDefinitions.pureElement("iron"));
        MaterialLedger ingot = MaterialLedger.of(iron, 873_000_000_000L);
        ItemStack equivalentIngot = new ItemStack(Items.IRON_INGOT, 2);
        MaterialStackData.set(equivalentIngot, MaterialComponents.STANDARD_MATTER, new StandardMatterComponent(iron));
        // Saved compound payload fixture; the current standard-unit factories accept only elements.
        ItemStack legacy = new ItemStack(ModContent.MATERIAL_GRAM.get(), 2);
        MaterialStackData.set(legacy, MaterialComponents.STANDARD_MATTER, new StandardMatterComponent(
                MaterialDefinitions.standardUnitLot(CalciteLimeKilnMaterials.CALCIUM_CARBONATE,
                        StandardMaterials.GRAM_MICROGRAMS)));
        helper.assertTrue(!MaterialStackData.has(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT),
                "The compatibility fixture must really lack the optional particle annotation");
        MaterialLedger packetContents = MaterialLedger.of(iron, 1_000_125L);
        List<FeedCase> cases = List.of(
                new FeedCase(new ItemStack(Items.IRON_INGOT, 2), ingot),
                new FeedCase(equivalentIngot, ingot),
                new FeedCase(legacy, MaterialLedger.of(StandardMaterials.requireLot(legacy), 1_000_000L)),
                new FeedCase(ImpurityMaterials.create(packetContents), packetContents));

        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            for (int index = 0; index < cases.size(); index++) {
                FeedCase test = cases.get(index);
                MaterialLedger originalFeed = MaterialStackPacking.readCanonicalStack(test.feed());
                boolean nonElement = test.unitLedger().amountsMicrograms().keySet().stream()
                        .anyMatch(lot -> lot.identity().kind() != MaterialKind.ELEMENT);
                StandardizationBlockEntity machine = buildBench(helper,
                        new BlockPos(2 + index % 2 * 2, 2, 2 + index / 2 * 2));
                IItemHandler inventory = machine.automationInventory();
                insert(helper, inventory, test.feed());
                moveNear(player, machine);
                machine.operate(player);
                ItemStack expectedInput = test.feed().getCount() == 1
                        ? ItemStack.EMPTY : test.feed().copyWithCount(test.feed().getCount() - 1);
                helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                                && ItemStack.matches(expectedInput, inventory.getStackInSlot(0)),
                        "Default, equivalent fixed, legacy and ledger feeds must each consume exactly one item");
                MaterialLedger output = MaterialLedger.EMPTY;
                for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < inventory.getSlots(); slot++) {
                    ItemStack extracted = inventory.extractItem(slot, 64, false);
                    if (!extracted.isEmpty()) {
                        if (nonElement) {
                            helper.assertTrue(ImpurityMaterials.isImpurity(extracted.getItem())
                                            && extracted.getCount() == 1
                                            && extracted.getMaxStackSize() == 1
                                            && !MaterialStackData.has(extracted, MaterialComponents.STANDARD_MATTER)
                                            && ImpurityMaterials.requireContents(extracted).equals(test.unitLedger()),
                                    "A legacy compound unit must recover as one complete process packet");
                        } else if (StandardMaterials.isStandardItem(extracted.getItem())) {
                            helper.assertTrue(StandardMaterials.requireIdentity(extracted).kind() == MaterialKind.ELEMENT,
                                    "Only element feed may create new standard gram/kilogram products");
                        }
                        output = output.plus(MaterialStackPacking.readCanonicalStack(extracted));
                    }
                }
                MaterialLedger remainder = MaterialLedger.CODEC.parse(
                        TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE),
                        machine.saveWithFullMetadata().get("Remainder")).result().orElseThrow();
                helper.assertTrue(output.plus(remainder).equals(test.unitLedger()),
                        "Physical outputs and the saved microgram tail must retain the complete original lot key");
                helper.assertTrue(!nonElement || remainder.equals(MaterialLedger.EMPTY),
                        "A compound packet must leave no hidden non-element remainder in the standardizer save");
                MaterialLedger unconsumed = expectedInput.isEmpty() ? MaterialLedger.EMPTY
                        : MaterialStackPacking.readCanonicalStack(inventory.getStackInSlot(0));
                MaterialLedger recovered = output.plus(remainder).plus(unconsumed);
                helper.assertTrue(recovered.equals(originalFeed)
                                && recovered.elementalComposition().equals(originalFeed.elementalComposition()),
                        "The committed outputs, saved tail and untouched feed must reconstruct every original lot and element");
            }
        }
        helper.succeed();
    }

    private static List<ItemStack> unsupportedPatches(GameTestHelper helper, ItemStack source) {
        CompoundTag marker = new CompoundTag();
        marker.putString("retained_marker", "canonical_feed_component_test");
        ItemStack customData = source.copy();
        MaterialStackData.setCustomData(customData, marker);
        ItemStack container = source.copy();
        container.getOrCreateTag().putString("astratech:test_container", "diamond:3");
        ItemStack blockEntity = source.copy();
        CompoundTag blockEntityData = marker.copy();
        blockEntityData.putString("id", "minecraft:chest");
        TestStackData.setBlockEntityData(blockEntity, blockEntityData);
        helper.assertTrue(source.getRarity() == net.minecraft.world.item.Rarity.COMMON, "The removal fixture must start with the default rarity");
        ItemStack removedDefault = source.copy();
        removedDefault.getOrCreateTag().putBoolean("astratech:test_removed_default", true);
        ItemStack changedDefault = source.copy();
        changedDefault.getOrCreateTag().putString("astratech:test_changed_default", "epic");
        return List.of(customData, container, blockEntity, removedDefault, changedDefault);
    }

    private static void assertRejectedAtEntrance(GameTestHelper helper, BlockEntity machine, IItemHandler inventory,
                                                 int inputSlots, ServerPlayer player,
                                                 BiPredicate<Player, ItemStack> insertFromPlayer, ItemStack feed) {
        List<ItemStack> before = snapshot(inventory);
        for (int slot = 0; slot < inputSlots; slot++) {
            ItemStack simulated = feed.copy();
            ItemStack actual = feed.copy();
            helper.assertTrue(!inventory.isItemValid(slot, feed)
                            && ItemStack.matches(feed, inventory.insertItem(slot, simulated, true))
                            && ItemStack.matches(feed, inventory.insertItem(slot, actual, false))
                            && ItemStack.matches(feed, simulated) && ItemStack.matches(feed, actual),
                    "Simulated and actual automation must return the entire rejected stack with every component");
        }
        moveNear(player, machine);
        player.setItemInHand(InteractionHand.MAIN_HAND, feed.copy());
        helper.assertTrue(!insertFromPlayer.test(player, player.getMainHandItem())
                        && ItemStack.matches(feed, player.getMainHandItem()),
                "The actual hand insertion path must fail without changing the player's stack");
        assertSnapshot(helper, inventory, before);
    }

    private static BlockEntity reloadWithFeed(GameTestHelper helper, BlockEntity original, ItemStack feed) {
        CompoundTag saved = original.saveWithFullMetadata();
        ListTag items = saved.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        boolean replaced = false;
        for (int index = 0; index < items.size(); index++) {
            if (items.getCompound(index).getInt("Slot") == 0) {
                CompoundTag entry = TestStackData.save(feed);
                entry.putInt("Slot", 0);
                items.set(index, entry);
                replaced = true;
                break;
            }
        }
        helper.assertTrue(replaced, "The injected stack must replace an input from a real populated BE save");
        helper.assertTrue(ItemStack.matches(feed, TestStackData.load(items.getCompound(0))),
                "The injected input must round-trip with its entire component patch before loading the BE");
        BlockEntity restored = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
        helper.assertTrue(restored != null && original.getClass().isInstance(restored),
                "The changed full-metadata save must restore the original controller type");
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        return restored;
    }

    private static StandardizationBlockEntity buildBench(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos.north(2).below(), Blocks.STONE);
        helper.setBlock(pos, StandardizationContent.STANDARDIZATION_MACHINE.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    @GameTest(template = "empty")
    public static void emptyHandOperatesSeparatorAndCollectsBothKilnProducts(GameTestHelper helper) {
        var separator = buildSeparator(helper);
        var kiln = buildKiln(helper);
        var iron = MaterialLot.fixed(MaterialDefinitions.pureElement("iron"));
        insert(helper, separator.automationInventory(), ImpurityMaterials.create(MaterialLedger.of(iron, 3_000_000L)));
        insert(helper, kiln.automationInventory(), new ItemStack(Items.CALCITE));
        kiln.applyExternalWorkBudget(kiln.duration());
        kiln.applyExternalWorkBudget(1);
        var outputs = kiln.automationInventory();
        ItemStack lime = outputs.getStackInSlot(CalciteLimeKilnBlockEntity.OUTPUT_START).copy();
        ItemStack gas = outputs.getStackInSlot(CalciteLimeKilnBlockEntity.OUTPUT_START + 1).copy();
        helper.assertTrue(!lime.isEmpty() && !gas.isEmpty(), "Both products must exist before collecting");
        try (var players = new GameTestPlayers(helper)) {
            var player = players.create();
            clickEmpty(helper, player, separator, false);
            helper.assertTrue(separator.status() == ImpuritySeparatorBlockEntity.Status.READY,
                    "An empty hand operates the assembled separator");
            clickEmpty(helper, player, separator, true);
            helper.assertTrue(player.getInventory().contains(StandardMaterials.gram(iron))
                            && player.getInventory().countItem(StandardMaterials.gram(iron).getItem()) == 3
                            && !player.getInventory().contains(ImpurityMaterials.emptyPacket()),
                    "Sneak-use collects exactly three loose iron grams");
            player.getInventory().selected = 8;
            clickEmpty(helper, player, kiln, true);
            helper.assertTrue(player.getInventory().contains(lime) && player.getInventory().contains(gas)
                            && outputs.getStackInSlot(CalciteLimeKilnBlockEntity.OUTPUT_START).isEmpty()
                            && outputs.getStackInSlot(CalciteLimeKilnBlockEntity.OUTPUT_START + 1).isEmpty(),
                    "Sneak-use collects the complete lime and captured gas packets");
        }
        helper.succeed();
    }

    private static void clickEmpty(GameTestHelper helper, ServerPlayer player, BlockEntity machine, boolean sneak) {
        moveNear(player, machine);
        player.setShiftKeyDown(sneak);
        BlockPos pos = machine.getBlockPos();
        var hit = new BlockHitResult(pos.getCenter(), FRONT, pos, false);
        helper.assertTrue(player.getMainHandItem().isEmpty() && player.gameMode.useItemOn(player, helper.getLevel(),
                player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction(), "Handle empty-hand click");
    }

    @GameTest(template = "empty", timeoutTicks = 50)
    public static void separatorSplitsRootsAndReturnsExactTailOnlyWhenAllOutputsFit(GameTestHelper helper) {
        var separator = buildSeparator(helper);
        var inventory = separator.automationInventory();
        var iron = MaterialLot.fixed(MaterialDefinitions.pureElement("iron"));
        var sampled = new MaterialLot(iron.identity(), MaterialLedger.of(iron, 1L));
        var mix = MaterialDefinitions.defaultLot(MaterialCatalog.LINING_MIX).orElseThrow();
        var mixture = MaterialLedger.of(mix, mix.basisMicrograms());
        var calcite = MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.CALCIUM_CARBONATE), 100_000_000L);
        var source = mixture.plus(calcite).plus(MaterialLedger.of(sampled, 3_027_000_123L));
        var feed = ImpurityMaterials.create(source);
        var first = ImpurityMaterials.create(MaterialLedger.of(iron, 2_160_000_000_000L));
        insert(helper, inventory, first);
        separator.applyExternalWorkBudget(1);
        helper.assertTrue(separator.status() == ImpuritySeparatorBlockEntity.Status.READY,
                "2160 kg must pack as kilogram stacks within 36 slots");
        helper.assertTrue(inventory.insertItem(0, feed.copy(), true).isEmpty() && inventory.getStackInSlot(0).isEmpty(),
                "Simulating a second packet leaves input empty");
        insert(helper, inventory, feed);
        var before = snapshot(inventory);
        separator.applyExternalWorkBudget(1);
        helper.assertTrue(separator.status() == ImpuritySeparatorBlockEntity.Status.RATE_LIMITED, "No second operation this tick");
        helper.runAfterDelay(19, () -> {
            separator.applyExternalWorkBudget(1);
            helper.assertTrue(separator.status() == ImpuritySeparatorBlockEntity.Status.RATE_LIMITED, "Wait the full twenty ticks");
            assertSnapshot(helper, inventory, before);
        });
        helper.runAfterDelay(20, () -> {
            separator.applyExternalWorkBudget(1);
            helper.assertTrue(separator.status() == ImpuritySeparatorBlockEntity.Status.OUTPUT_BLOCKED, "Reserve room for all five products");
            assertSnapshot(helper, inventory, before);
            MaterialLedger prior = MaterialLedger.EMPTY;
            int wrappers = 0;
            for (int slot = 1; slot < inventory.getSlots(); slot++) {
                ItemStack stack = inventory.extractItem(slot, 64, false);
                if (ItemStack.matches(stack, ImpurityMaterials.emptyPacket())) wrappers++;
                else if (!stack.isEmpty()) prior = prior.plus(MaterialStackPacking.readCanonicalStack(stack));
            }
            helper.assertTrue(wrappers == 0 && prior.equals(ImpurityMaterials.requireContents(first)), "The first output survives blockage intact");
            separator.applyExternalWorkBudget(1);
            var expected = new ArrayList<>(List.of(StandardMaterials.kilogram(sampled).copyWithCount(3),
                    StandardMaterials.gram(sampled).copyWithCount(27), ImpurityMaterials.create(mixture), ImpurityMaterials.create(calcite),
                    ImpurityMaterials.create(MaterialLedger.of(sampled, 123L))));
            for (int slot = 1; slot < inventory.getSlots(); slot++) {
                ItemStack stack = inventory.extractItem(slot, 64, false);
                helper.assertTrue(stack.isEmpty() || expected.removeIf(item -> ItemStack.matches(item, stack)), "Unexpected separated stack " + stack);
            }
            helper.assertTrue(expected.isEmpty() && inventory.getStackInSlot(0).isEmpty(),
                    "Same-tick retry preserves both outer lots, the sample key, and exactly 123 micrograms in the wrapper");
            helper.setBlock(SEPARATOR, Blocks.AIR);
            helper.assertTrue(!inventory.isItemValid(0, feed) && ItemStack.matches(feed, inventory.insertItem(0, feed.copy(), false)),
                    "A retained handler cannot swallow a new batch after dismantling");
            helper.succeed();
        });
    }

    private static ImpuritySeparatorBlockEntity buildSeparator(GameTestHelper helper) {
        helper.setBlock(SEPARATOR.below().south(), Blocks.BARREL);
        helper.setBlock(SEPARATOR.south(), Blocks.OAK_FENCE);
        helper.setBlock(SEPARATOR.below().south(2), Blocks.CAULDRON);
        helper.setBlock(SEPARATOR.below().south(2).west(), Blocks.BARREL);
        helper.setBlock(SEPARATOR.below().south(2).east(), Blocks.BARREL);
        helper.setBlock(SEPARATOR.below().south(3), Blocks.OAK_SLAB);
        helper.setBlock(SEPARATOR, ImpuritySeparatorContent.IMPURITY_SEPARATOR.get().defaultBlockState()
                .setValue(ImpuritySeparatorBlock.FACING, FRONT));
        ImpuritySeparatorBlockEntity separator = org.astratech.gametest.TestStackData.getBlockEntity(helper, SEPARATOR);
        helper.assertTrue(separator != null && separator.inspect().formed(),
                "Packet rejection must use a fully formed separator");
        return separator;
    }

    private static CalciteLimeKilnBlockEntity buildKiln(GameTestHelper helper) {
        for (int depth = 0; depth <= 2; depth++) {
            for (int right = -1; right <= 1; right++) {
                BlockPos cell = KILN.east(right).south(depth);
                boolean flue = right == 0 && depth == 1;
                helper.setBlock(cell.below(), Blocks.COBBLESTONE);
                helper.setBlock(cell, flue ? Blocks.AIR.defaultBlockState() : depth == 1
                        ? Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true)
                        : Blocks.COBBLESTONE.defaultBlockState());
                helper.setBlock(cell.above(), flue ? Blocks.AIR : ModContent.KILN_BRICKS.get());
                helper.setBlock(cell.above(2), flue ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : Blocks.COBBLESTONE);
            }
        }
        helper.setBlock(KILN, ChemistryContent.CALCITE_LIME_KILN.get().defaultBlockState()
                .setValue(CalciteLimeKilnBlock.FACING, FRONT));
        CalciteLimeKilnBlockEntity kiln = org.astratech.gametest.TestStackData.getBlockEntity(helper, KILN);
        helper.assertTrue(kiln != null && kiln.inspection().formed()
                        && CalciteLimeKilnStructure.hasHeat(helper.getLevel(), kiln.getBlockPos(), FRONT),
                "Packet rejection must use the actual complete kiln with both heat sources");
        return kiln;
    }

    private static void insert(GameTestHelper helper, IItemHandler inventory, ItemStack feed) {
        helper.assertTrue(inventory.isItemValid(0, feed) && inventory.insertItem(0, feed.copy(), false).isEmpty(),
                "The baseline legal stack must enter the actual input handler");
    }

    private static void moveNear(ServerPlayer player, BlockEntity machine) {
        BlockPos pos = machine.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() - 1.5);
    }

    private static List<ItemStack> snapshot(IItemHandler inventory) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            stacks.add(inventory.getStackInSlot(slot).copy());
        }
        return List.copyOf(stacks);
    }

    private static void assertSnapshot(GameTestHelper helper, IItemHandler inventory, List<ItemStack> expected) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(ItemStack.matches(expected.get(slot), inventory.getStackInSlot(slot)),
                    "A rejected attempt must retain the full stack and data in slot " + slot);
        }
    }

    private record FeedCase(ItemStack feed, MaterialLedger unitLedger) {
    }
}
