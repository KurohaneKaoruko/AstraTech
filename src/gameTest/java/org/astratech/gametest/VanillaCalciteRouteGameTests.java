package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.CalciteLimeKilnBlock;
import org.astratech.content.chemistry.CalciteLimeKilnBlockEntity;
import org.astratech.content.chemistry.CalciteLimeKilnStructure;
import org.astratech.content.chemistry.CalciteLimeReaction;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.ContactVeinConfiguration;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMatterComponent;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class VanillaCalciteRouteGameTests {
    private static final long BLOCK_MICROGRAMS = 2_710_000_000_000L;
    private static final BlockPos KILN = new BlockPos(3, 2, 2);
    private static final Direction FRONT = Direction.NORTH;
    private static final ResourceLocation CALCITE_FEATURE = id("calcite_geode_rim_contact_vein");

    private VanillaCalciteRouteGameTests() {
    }

    @GameTest(template = "empty")
    public static void vanillaCalciteHasItsOwnExactPureIdentityAndCountScaledMass(GameTestHelper helper) {
        ItemStack calcite = new ItemStack(Items.CALCITE);
        MaterialLot pure = MaterialLot.fixed(MaterialCatalog.CALCIUM_CARBONATE);
        MaterialLedger expected = MaterialLedger.of(pure, BLOCK_MICROGRAMS);
        helper.assertTrue(GeologyMaterials.VANILLA_CALCITE_DENSITY_KG_PER_CUBIC_METRE == 2_710L
                        && GeologyMaterials.VANILLA_CALCITE_ITEM_MICROGRAMS == BLOCK_MICROGRAMS
                        && MaterialProfiles.require(calcite).totalMicrograms() == BLOCK_MICROGRAMS,
                "One 1 m3 vanilla calcite block must be explicitly calibrated as exactly 2710 kg");
        helper.assertTrue(MaterialProfiles.identity(calcite).orElseThrow().equals(MaterialCatalog.CALCIUM_CARBONATE)
                        && MaterialProfiles.refiningLot(calcite).orElseThrow().equals(pure)
                        && MaterialStackPacking.readCanonicalStack(calcite).equals(expected)
                        && CalciteLimeReaction.isPureCanonicalCalcite(expected),
                "The exact vanilla item ID must resolve to the existing pure CaCO3 lot");
        helper.assertTrue(MaterialStackPacking.readCanonicalStack(calcite.copyWithCount(3)).equals(expected.times(3))
                        && MaterialProfiles.refiningLedger(calcite.copyWithCount(3)).orElseThrow().equals(expected.times(3)),
                "Both canonical readers must scale the declared per-block mass exactly once by stack count");
        ItemStack restored = TestStackData.load(TestStackData.save(calcite));
        helper.assertTrue(ItemStack.matches(calcite, restored)
                        && MaterialStackPacking.readCanonicalStack(restored).equals(expected)
                        && MaterialProfiles.refiningLot(new ItemStack(Items.STONE)).isEmpty(),
                "A normal vanilla save must retain the calibration without granting host stone a material identity");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void retainedFeatureLoadsVanillaCalciteAndDuplicateOreIsNotRegistered(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        var configured = registries.registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(CALCITE_FEATURE).orElseThrow();
        var placed = registries.registryOrThrow(Registries.PLACED_FEATURE).getOptional(CALCITE_FEATURE).orElseThrow();
        helper.assertTrue(configured.feature() == GeologyContent.CONTACT_VEIN_FEATURE.get()
                        && placed.feature().value() == configured
                        && configured.config() instanceof ContactVeinConfiguration,
                "The retained configured and placed feature IDs must still load the real contact-vein implementation");
        ContactVeinConfiguration config = (ContactVeinConfiguration) configured.config();
        helper.assertTrue(config.oreState().is(Blocks.CALCITE)
                        && config.hostTag().equals(id("calcite_hosts"))
                        && config.contactTag().equals(id("calcite_contacts")),
                "The retained geological feature must emit the explicitly calibrated vanilla calcite block");
        helper.assertTrue(BuiltInRegistries.BLOCK.getOptional(id("calcite_ore")).isEmpty()
                        && BuiltInRegistries.ITEM.getOptional(id("calcite_ore")).isEmpty()
                        && !MineralProcessingContent.recipes().containsKey(id("calcite_gravity_beneficiation")),
                "The duplicate calcite block, item and its obsolete beneficiation recipe must be removed from registration");

        CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.getOptional(id("main")).orElseThrow();
        tab.buildContents(new CreativeModeTab.ItemDisplayParameters(
                helper.getLevel().enabledFeatures(), true, registries));
        helper.assertTrue(tab.getDisplayItems().stream().noneMatch(stack ->
                                BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id("calcite_ore")))
                        && tab.getDisplayItems().stream().anyMatch(stack -> stack.is(GeologyContent.QUARTZ_ORE_ITEM.get()))
                        && tab.getDisplayItems().stream().anyMatch(stack -> stack.is(GeologyContent.HALITE_ORE_ITEM.get())),
                "The actual main creative page must retain quartz and halite without the removed duplicate calcite ore");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 520)
    public static void vanillaCalciteWaitsForStructureAndBothFiresThenCommitsEveryReactionProduct(GameTestHelper helper) {
        CalciteLimeKilnBlockEntity kiln = buildKiln(helper);
        IItemHandler inventory = capability(helper, kiln);
        ItemStack feed = new ItemStack(Items.CALCITE);
        insert(helper, inventory, CalciteLimeKilnBlockEntity.FEED_PRIMARY, feed);
        helper.assertTrue(inventory.extractItem(CalciteLimeKilnBlockEntity.FEED_PRIMARY, 1, false).isEmpty(),
                "The real automation capability must reserve calcite feed until atomic completion");
        BlockPos hood = kilnCell(0, 2, 1);
        BlockPos secondFire = kilnCell(1, 0, 1);
        helper.setBlock(hood, Blocks.AIR);

        helper.runAfterDelay(10, () -> {
            helper.assertTrue(kiln.status() == CalciteLimeKilnBlockEntity.Status.INCOMPLETE && kiln.progress() == 0,
                    "Vanilla calcite must not bypass the existing complete player-built kiln structure");
            assertFeedAndEmptyOutputs(helper, inventory, feed);
            helper.setBlock(hood, ChemistryContent.LIME_KILN_GAS_HOOD.get());
            helper.setBlock(secondFire, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        });
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(kiln.inspection().formed()
                            && !CalciteLimeKilnStructure.hasHeat(helper.getLevel(), kiln.getBlockPos(), FRONT)
                            && kiln.status() == CalciteLimeKilnBlockEntity.Status.NEEDS_HEAT && kiln.progress() == 0,
                    "A formed kiln with only one lit fire must retain vanilla calcite without progress");
            assertFeedAndEmptyOutputs(helper, inventory, feed);
            helper.setBlock(secondFire, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
        });
        helper.runAfterDelay(80, () -> {
            helper.assertTrue(kiln.status() == CalciteLimeKilnBlockEntity.Status.RUNNING
                            && kiln.progress() > 0 && kiln.progress() < kiln.duration(),
                    "The heated vanilla block must advance through the actual server-tick batch");
            assertFeedAndEmptyOutputs(helper, inventory, feed);
        });
        helper.runAfterDelay(460, () -> {
            assertFeedEmpty(helper, inventory);
            assertReactionOutputs(helper, inventory, BLOCK_MICROGRAMS, 1_517_600_000_000L, 1_192_400_000_000L);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void blockedSecondProductKeepsVanillaFeedAndSavedProgressThenRetriesAtomically(GameTestHelper helper) {
        CalciteLimeKilnBlockEntity original = buildKiln(helper);
        ItemStack feed = new ItemStack(Items.CALCITE);
        insert(helper, capability(helper, original), CalciteLimeKilnBlockEntity.FEED_PRIMARY, feed);
        original.applyExternalWorkBudget(80);
        helper.assertTrue(original.progress() == 80, "The output-pressure fixture must begin with actual batch work");
        CompoundTag saved = original.saveWithFullMetadata();
        ListTag items = saved.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        ItemStack blocker = new ItemStack(Items.COBBLESTONE, 64);
        for (int slot = CalciteLimeKilnBlockEntity.OUTPUT_START + 1;
             slot < CalciteLimeKilnBlockEntity.OUTPUT_START + CalciteLimeKilnBlockEntity.OUTPUT_SLOTS; slot++) {
            CompoundTag entry = TestStackData.save(blocker);
            entry.putInt("Slot", slot);
            items.add(entry);
        }
        CalciteLimeKilnBlockEntity kiln = restoreKiln(helper, original, saved);
        IItemHandler inventory = capability(helper, kiln);
        List<ItemStack> before = snapshot(inventory);
        helper.assertTrue(kiln.progress() == 80, "A real BE reload must retain the reserved batch and its progress");
        helper.assertTrue(!inventory.isItemValid(CalciteLimeKilnBlockEntity.OUTPUT_START, feed)
                        && ItemStack.matches(feed, inventory.insertItem(CalciteLimeKilnBlockEntity.OUTPUT_START, feed.copy(), false)),
                "External automation must not write into the remaining product slot");

        helper.runAfterDelay(4, () -> {
            helper.assertTrue(kiln.status() == CalciteLimeKilnBlockEntity.Status.OUTPUT_BLOCKED && kiln.progress() == 80,
                    "Space for only CaO must hold the entire reaction when its CO2 coproduct cannot fit");
            assertSnapshot(helper, inventory, before);
            helper.assertTrue(ItemStack.matches(blocker,
                            inventory.extractItem(CalciteLimeKilnBlockEntity.OUTPUT_START + 1, 64, false)),
                    "The real capability must let logistics free the second output slot");
            kiln.applyExternalWorkBudget(kiln.duration() - kiln.progress());
            helper.assertTrue(ItemStack.matches(feed, inventory.getStackInSlot(CalciteLimeKilnBlockEntity.FEED_PRIMARY))
                            && inventory.getStackInSlot(CalciteLimeKilnBlockEntity.OUTPUT_START).isEmpty(),
                    "Reaching the batch duration must retain feed and both products until the commit work unit");
            kiln.applyExternalWorkBudget(1);
            helper.assertTrue(kiln.status() == CalciteLimeKilnBlockEntity.Status.READY && kiln.progress() == 0,
                    "Freeing both product slots must allow the same saved batch to commit once");
            assertFeedEmpty(helper, inventory);
            assertReactionOutputs(helper, inventory, BLOCK_MICROGRAMS, 1_517_600_000_000L, 1_192_400_000_000L);
            for (int slot = CalciteLimeKilnBlockEntity.OUTPUT_START + 2; slot < inventory.getSlots(); slot++) {
                helper.assertTrue(ItemStack.matches(blocker, inventory.getStackInSlot(slot)),
                        "The retry must preserve every unrelated stored output in slot " + slot);
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void exactPacketsCombineWithReadableLegacyCompoundPayloadsAcrossKilnReload(GameTestHelper helper) {
        CalciteLimeKilnBlockEntity original = buildKiln(helper);
        IItemHandler inventory = capability(helper, original);
        MaterialLedger packetContents = calciteLedger(36_000_000L);
        ItemStack packet = ImpurityMaterials.create(packetContents);
        // Saved-payload fixture only: new production must never call a compound gram/kilogram factory.
        ItemStack legacy = new ItemStack(ModContent.MATERIAL_GRAM.get(), 64);
        MaterialStackData.set(legacy, MaterialComponents.STANDARD_MATTER, new StandardMatterComponent(
                MaterialDefinitions.lot(MaterialCatalog.CALCIUM_CARBONATE, 1_000_000L)));
        MaterialStackData.remove(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT);
        ItemStack restoredLegacy = TestStackData.load(TestStackData.save(legacy));
        helper.assertTrue(ItemStack.matches(legacy, restoredLegacy)
                        && !MaterialStackData.has(restoredLegacy, MaterialComponents.STANDARD_PARTICLE_COUNT)
                        && MaterialStackPacking.readCanonicalStack(restoredLegacy).totalMicrograms() == 64_000_000L,
                "Old compound standard-matter payloads must remain readable without producing new standard units");
        insert(helper, inventory, CalciteLimeKilnBlockEntity.FEED_PRIMARY, packet);
        insert(helper, inventory, CalciteLimeKilnBlockEntity.FEED_SECONDARY, restoredLegacy);
        original.applyExternalWorkBudget(original.duration());
        helper.assertTrue(original.progress() == original.duration()
                        && ItemStack.matches(packet, inventory.getStackInSlot(CalciteLimeKilnBlockEntity.FEED_PRIMARY))
                        && ItemStack.matches(legacy, inventory.getStackInSlot(CalciteLimeKilnBlockEntity.FEED_SECONDARY)),
                "The real two-feed plan must combine 36 g packet and 64 legacy gram units into one exact mole");
        CalciteLimeKilnBlockEntity restored = restoreKiln(helper, original,
                original.saveWithFullMetadata());
        IItemHandler restoredInventory = capability(helper, restored);
        restored.applyExternalWorkBudget(1);
        helper.assertTrue(restored.status() == CalciteLimeKilnBlockEntity.Status.READY && restored.progress() == 0,
                "Reloading the exact reserved input components must allow the pending transaction to commit");
        assertFeedEmpty(helper, restoredInventory);
        assertReactionOutputs(helper, restoredInventory, 100_000_000L, 56_000_000L, 44_000_000L);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void mixedCalcitePayloadsRemainReadableButCannotEnterOrRunThePureKiln(GameTestHelper helper) {
        CalciteLimeKilnBlockEntity kiln = buildKiln(helper);
        IItemHandler kilnInventory = capability(helper, kiln);
        MaterialLedger children = MaterialLedger.of(Map.of(
                MaterialLot.fixed(MaterialCatalog.CALCIUM_CARBONATE), 2_168_000_000_000L,
                MaterialLot.fixed(MaterialCatalog.SILICON_DIOXIDE), 542_000_000_000L));
        MaterialLot historicalLot = MaterialDefinitions.defaultLot(MaterialCatalog.CALCITE_ORE).orElseThrow();
        MaterialLedger historicalLedger = MaterialLedger.of(historicalLot, BLOCK_MICROGRAMS);
        ItemStack historicalPacket = ImpurityMaterials.create(historicalLedger);
        ItemStack restoredPacket = TestStackData.load(TestStackData.save(historicalPacket));
        helper.assertTrue(historicalLot.constituents().equals(children)
                        && ItemStack.matches(historicalPacket, restoredPacket)
                        && MaterialStackPacking.readCanonicalStack(restoredPacket).equals(historicalLedger),
                "Internal historical mixture identity and exact payload remain readable without registering a duplicate block or item");
        MaterialLot tailings = GeologyMaterials.calciteTailingsLot();
        for (ItemStack rejected : List.of(restoredPacket, ImpurityMaterials.create(children),
                ImpurityMaterials.create(MaterialLedger.of(tailings, tailings.basisMicrograms())),
                ImpurityMaterials.create(tailings.constituents()))) {
            for (int slot = 0; slot < CalciteLimeKilnBlockEntity.INPUT_SLOTS; slot++) {
                helper.assertTrue(!kilnInventory.isItemValid(slot, rejected)
                                && ItemStack.matches(rejected, kilnInventory.insertItem(slot, rejected.copy(), true))
                                && ItemStack.matches(rejected, kilnInventory.insertItem(slot, rejected.copy(), false))
                                && kilnInventory.getStackInSlot(slot).isEmpty(),
                        "Neither a mixed parent lot nor its silica-bearing constituent packet may enter pure calcite pyrolysis");
            }
        }

        insert(helper, kilnInventory, CalciteLimeKilnBlockEntity.FEED_PRIMARY, new ItemStack(Items.CALCITE));
        CompoundTag saved = kiln.saveWithFullMetadata();
        ListTag items = saved.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        CompoundTag entry = TestStackData.save(restoredPacket);
        entry.putInt("Slot", CalciteLimeKilnBlockEntity.FEED_PRIMARY);
        items.set(0, entry);
        CalciteLimeKilnBlockEntity loaded = restoreKiln(helper, kiln, saved);
        IItemHandler loadedInventory = capability(helper, loaded);
        List<ItemStack> before = snapshot(loadedInventory);
        loaded.applyExternalWorkBudget(1);
        helper.assertTrue(loaded.inspection().formed()
                        && CalciteLimeKilnStructure.hasHeat(helper.getLevel(), loaded.getBlockPos(), FRONT)
                        && loaded.status() == CalciteLimeKilnBlockEntity.Status.INVALID_FEED && loaded.progress() == 0,
                "A real loaded mixed payload must also fail the heated machine's processing plan without writes");
        assertSnapshot(helper, loadedInventory, before);
        helper.succeed();
    }

    private static CalciteLimeKilnBlockEntity buildKiln(GameTestHelper helper) {
        for (int depth = 0; depth <= 2; depth++) {
            for (int right = -1; right <= 1; right++) {
                BlockPos cell = kilnCell(right, 0, depth);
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
                "The test must use the actual complete kiln with its hood and both lit fireboxes");
        return kiln;
    }

    private static BlockPos kilnCell(int right, int up, int depth) {
        return KILN.relative(FRONT.getClockWise(), right).above(up).relative(FRONT.getOpposite(), depth);
    }

    private static IItemHandler capability(GameTestHelper helper, BlockEntity machine) {
        IItemHandler inventory = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), Direction.UP);
        helper.assertTrue(inventory != null, "The placed server machine must expose its registered item-handler capability");
        return inventory;
    }

    private static CalciteLimeKilnBlockEntity restoreKiln(GameTestHelper helper, CalciteLimeKilnBlockEntity original,
                                                        CompoundTag saved) {
        BlockEntity restored = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
        helper.assertTrue(restored instanceof CalciteLimeKilnBlockEntity, "The real kiln BE save must restore its original type");
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        return (CalciteLimeKilnBlockEntity) restored;
    }

    private static MaterialLedger calciteLedger(long mass) {
        return MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.CALCIUM_CARBONATE), mass);
    }

    private static void insert(GameTestHelper helper, IItemHandler inventory, int slot, ItemStack feed) {
        helper.assertTrue(inventory.isItemValid(slot, feed) && inventory.insertItem(slot, feed.copy(), true).isEmpty()
                        && inventory.getStackInSlot(slot).isEmpty() && inventory.insertItem(slot, feed.copy(), false).isEmpty(),
                "The valid feed must enter through the real capability after a side-effect-free simulation");
    }

    private static void assertFeedAndEmptyOutputs(GameTestHelper helper, IItemHandler inventory, ItemStack feed) {
        helper.assertTrue(ItemStack.matches(feed, inventory.getStackInSlot(CalciteLimeKilnBlockEntity.FEED_PRIMARY)),
                "The pending batch must retain the exact input stack until completion");
        for (int slot = CalciteLimeKilnBlockEntity.OUTPUT_START; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(), "A pending reaction must not write partial products");
        }
    }

    private static void assertFeedEmpty(GameTestHelper helper, IItemHandler inventory) {
        for (int slot = 0; slot < CalciteLimeKilnBlockEntity.INPUT_SLOTS; slot++) {
            helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(), "The committed reaction must consume exactly its selected feed");
        }
    }

    private static void assertReactionOutputs(GameTestHelper helper, IItemHandler inventory, long inputMass,
                                               long limeMass, long carbonDioxideMass) {
        List<MaterialLedger> expected = List.of(
                MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.CALCIUM_OXIDE), limeMass),
                MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.CARBON_DIOXIDE), carbonDioxideMass));
        helper.assertTrue(CalciteLimeReaction.batch(calciteLedger(inputMass)).products().equals(expected),
                "The independent expected product masses must agree with the existing balanced reaction ledger");
        MaterialLedger collected = MaterialLedger.EMPTY;
        for (int index = 0; index < expected.size(); index++) {
            ItemStack output = inventory.extractItem(CalciteLimeKilnBlockEntity.OUTPUT_START + index, 64, false);
            helper.assertTrue(output.getCount() == 1 && ImpurityMaterials.contents(output).orElseThrow().equals(expected.get(index))
                            && MaterialStackPacking.readCanonicalStack(output).equals(expected.get(index)),
                    "Each solid/gas product must be one complete exact ledger packet, with no compound g/kg creation");
            collected = collected.plus(MaterialStackPacking.readCanonicalStack(output));
        }
        helper.assertTrue(collected.totalMicrograms() == inputMass
                        && collected.elementalComposition().equals(calciteLedger(inputMass).elementalComposition()),
                "Recovering CaO and captured CO2 through automation must conserve every input microgram and element");
    }

    private static List<ItemStack> snapshot(IItemHandler inventory) {
        List<ItemStack> snapshot = new ArrayList<>(inventory.getSlots());
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            snapshot.add(inventory.getStackInSlot(slot).copy());
        }
        return List.copyOf(snapshot);
    }

    private static void assertSnapshot(GameTestHelper helper, IItemHandler inventory, List<ItemStack> before) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(ItemStack.matches(before.get(slot), inventory.getStackInSlot(slot)),
                    "A blocked complete-output preflight must preserve every component and item in slot " + slot);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
