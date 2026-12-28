package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.CalciteLimeKilnBlock;
import org.astratech.content.chemistry.CalciteLimeKilnBlockEntity;
import org.astratech.content.chemistry.CalciteLimeKilnMaterials;
import org.astratech.content.chemistry.CalciteLimeKilnStructure;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialParticleCountComponent;
import org.astratech.material.ParticleCount;
import org.astratech.material.StandardMaterials;
import org.astratech.material.StandardMatterComponent;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MaterialProductionGameTests {
    private static final BlockPos BENCH = new BlockPos(2, 2, 2);
    private static final BlockPos LIME_KILN = new BlockPos(3, 2, 2);
    private static final Direction KILN_FRONT = Direction.NORTH;

    private MaterialProductionGameTests() {
    }

    @GameTest(template = "empty")
    public static void ironIngotStandardizesTo873KilogramsInTheRealOutputInventory(GameTestHelper helper) {
        assertIngotStandardization(helper, new ItemStack(Items.IRON_INGOT, 2), 873L);
    }

    @GameTest(template = "empty")
    public static void copperIngotStandardizesTo1008KilogramsInTheRealOutputInventory(GameTestHelper helper) {
        assertIngotStandardization(helper, new ItemStack(Items.COPPER_INGOT, 2), 1_008L);
    }

    @GameTest(template = "empty")
    public static void goldIngotStandardizesTo2160KilogramsInTheRealOutputInventory(GameTestHelper helper) {
        assertIngotStandardization(helper, new ItemStack(Items.GOLD_INGOT, 2), 2_160L);
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void blockedStandardizationPreservesFeedAndEveryOutputThenRetriesWithoutLoss(GameTestHelper helper) {
        StandardizationBlockEntity machine = buildBench(helper);
        IItemHandler inventory = machine.automationInventory();
        ItemStack feed = new ItemStack(Items.GOLD_INGOT, 2);
        MaterialLedger oneIngot = MaterialStackPacking.readCanonicalStack(feed.copyWithCount(1));
        insert(helper, inventory, 0, feed);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = operator(helper, players, machine);
            machine.operate(player);
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY,
                    "One gold ingot must fit before the second operation encounters output pressure");
            assertKilogramOutputs(helper, inventory, oneIngot, 2_160L);
            List<ItemStack> beforeCooldown = snapshot(inventory);
            machine.operate(player);
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.RATE_LIMITED,
                    "A second successful operation must wait four server ticks");
            assertSnapshot(helper, inventory, beforeCooldown,
                    "A request inside the four-tick cooldown must leave every slot unchanged");
        }
        List<ItemStack> beforeBlockedAttempt = snapshot(inventory);

        helper.runAfterDelay(4, () -> {
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                ServerPlayer player = operator(helper, players, machine);
                machine.operate(player);
                helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.OUTPUT_BLOCKED,
                        "The second gold ingot cannot fit alongside 2160 kg in the 36 output slots");
                assertSnapshot(helper, inventory, beforeBlockedAttempt,
                        "A failed full-output preflight must preserve the remaining ingot and all prior products");

                MaterialLedger collected = drainOutputs(helper, inventory, StandardizationBlockEntity.INPUT_SLOTS);
                helper.assertTrue(collected.equals(oneIngot), "Automation must recover the complete first ingot ledger");
                machine.operate(player);
                helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                                && inventory.getStackInSlot(0).isEmpty(),
                        "Clearing outputs must let the failed operation retry in the same tick and consume one ingot");
                assertKilogramOutputs(helper, inventory, oneIngot, 2_160L);
                collected = collected.plus(drainOutputs(helper, inventory, StandardizationBlockEntity.INPUT_SLOTS));
                helper.assertTrue(collected.equals(MaterialStackPacking.readCanonicalStack(feed)),
                        "The blocked attempt and retry must recover exactly the original two-ingot source ledger");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void standardizationRetainsSubgramLedgerAcrossSaveAndCombinesItWithLaterFeed(GameTestHelper helper) {
        StandardizationBlockEntity original = buildBench(helper);
        MaterialLot lot = MaterialLot.fixed(MaterialDefinitions.pureElement("copper"));
        MaterialLedger firstFeed = MaterialLedger.of(lot, 1_001_000_125L);
        MaterialLedger topUp = MaterialLedger.of(lot, 999_875L);
        insert(helper, original.automationInventory(), 0, ImpurityMaterials.create(firstFeed));
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            original.operate(operator(helper, players, original));
            helper.assertTrue(original.status() == StandardizationBlockEntity.Status.READY
                            && original.automationInventory().getStackInSlot(0).isEmpty(),
                    "The packet must be consumed once while its 125 microgram tail remains in the machine");
        }
        MaterialLedger firstOutput = drainOutputs(helper, original.automationInventory(),
                StandardizationBlockEntity.INPUT_SLOTS);
        helper.assertTrue(firstOutput.equals(MaterialLedger.of(lot, 1_001_000_000L)),
                "The initial physical outputs must contain only the exact kilogram and whole gram");

        var saved = original.saveWithFullMetadata();
        BlockEntity loaded = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
        helper.assertTrue(loaded instanceof StandardizationBlockEntity, "The real saved standardizer must deserialize");
        StandardizationBlockEntity restored = (StandardizationBlockEntity) loaded;
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        insert(helper, restored.automationInventory(), 0, ImpurityMaterials.create(topUp));

        helper.runAfterDelay(4, () -> {
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                restored.operate(operator(helper, players, restored));
                helper.assertTrue(restored.status() == StandardizationBlockEntity.Status.READY
                                && restored.automationInventory().getStackInSlot(0).isEmpty(),
                        "The restored microgram tail and later packet must combine into one physical gram");
                MaterialLedger laterOutput = drainOutputs(helper, restored.automationInventory(),
                        StandardizationBlockEntity.INPUT_SLOTS);
                helper.assertTrue(laterOutput.equals(MaterialLedger.of(lot, 1_000_000L))
                                && firstOutput.plus(laterOutput).equals(firstFeed.plus(topUp)),
                        "Outputs after reload must reconstruct both exact source ledgers with the same lot key");
            }
        });
        helper.runAfterDelay(8, () -> {
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                restored.operate(operator(helper, players, restored));
                helper.assertTrue(restored.status() == StandardizationBlockEntity.Status.IDLE,
                        "The completed top-up must leave no hidden remainder for an additional operation");
                assertOutputsEmpty(helper, restored.automationInventory(), StandardizationBlockEntity.INPUT_SLOTS);
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void optionalParticleMetadataRoundTripsWhileLegacyMatterStillDefinesMass(GameTestHelper helper) {
        // Saved compound payload fixture: new gram/kilogram factories deliberately reject non-elements.
        ItemStack legacyLime = new ItemStack(ModContent.MATERIAL_GRAM.get(), 56);
        MaterialStackData.set(legacyLime, MaterialComponents.STANDARD_MATTER, new StandardMatterComponent(
                MaterialDefinitions.standardUnitLot(CalciteLimeKilnMaterials.CALCIUM_OXIDE,
                        StandardMaterials.GRAM_MICROGRAMS)));
        MaterialStackData.set(legacyLime, MaterialComponents.STANDARD_PARTICLE_COUNT, new MaterialParticleCountComponent(
                MaterialDefinitions.standardUnitParticleCount(CalciteLimeKilnMaterials.CALCIUM_OXIDE,
                        StandardMaterials.GRAM_MICROGRAMS).orElseThrow()));
        List<ItemStack> stacks = List.of(
                StandardMaterials.gram(MaterialDefinitions.pureElement("iron")).copyWithCount(7),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("copper")).copyWithCount(9),
                legacyLime);
        for (ItemStack stack : stacks) {
            MaterialLedger authoritative = MaterialStackPacking.readCanonicalStack(stack);
            MaterialParticleCountComponent particles = MaterialStackData.get(stack, MaterialComponents.STANDARD_PARTICLE_COUNT);
            helper.assertTrue(particles != null,
                    "Current element units and the annotated legacy compound fixture must carry particle metadata");
            var encoded = MaterialParticleCountComponent.CODEC.encodeStart(JsonOps.INSTANCE, particles).result().orElseThrow();
            helper.assertTrue(MaterialParticleCountComponent.CODEC.parse(JsonOps.INSTANCE, encoded).result().orElseThrow().equals(particles),
                    "The particle component codec must retain the exact integer without a mass projection");
            assertItemRoundTrips(helper, stack, authoritative);

            ItemStack legacy = stack.copy();
            MaterialStackData.remove(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT);
            helper.assertTrue(!MaterialStackData.has(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT)
                            && MaterialStackData.has(legacy, MaterialComponents.STANDARD_MATTER)
                            && MaterialStackPacking.readCanonicalStack(legacy).equals(authoritative)
                            && StandardMaterials.requireComposition(legacy).equals(authoritative.elementalComposition()),
                    "A legacy StandardMatter stack without the optional component must retain its identity and exact mass");
            assertItemRoundTrips(helper, legacy, authoritative);

            ItemStack changedMetadata = stack.copy();
            MaterialStackData.set(changedMetadata, MaterialComponents.STANDARD_PARTICLE_COUNT,
                    new MaterialParticleCountComponent(ParticleCount.ONE_PARTICLE));
            helper.assertTrue(MaterialStackPacking.readCanonicalStack(changedMetadata).equals(authoritative)
                            && StandardMaterials.requireComposition(changedMetadata).equals(authoritative.elementalComposition()),
                    "Particle annotations must never replace the canonical lot and standard unit as mass authority");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 520)
    public static void pureCalcitePacketNeedsBothCampfiresAndProducesAllLimeAndCarbonDioxide(GameTestHelper helper) {
        CalciteLimeKilnBlockEntity kiln = buildLimeKiln(helper);
        IItemHandler inventory = kiln.automationInventory();
        ItemStack quartzOre = GeologyContent.QUARTZ_ORE_ITEM.toStack();
        helper.assertTrue(MaterialStackPacking.readCanonicalStack(quartzOre).equals(MaterialLedger.of(
                        GeologyMaterials.quartzOreLot(), GeologyMaterials.QUARTZ_ORE_ITEM_MICROGRAMS))
                        && GeologyMaterials.quartzOreLot().constituents().amountsMicrograms().size() == 2,
                "The rejection fixture must remain the actual quartz-plus-calcite run-of-mine mixture");
        MaterialLot tailings = GeologyMaterials.calciteTailingsLot();
        List<ItemStack> rejectedFeeds = List.of(
                quartzOre,
                ImpurityMaterials.create(MaterialLedger.of(tailings, tailings.basisMicrograms())),
                ImpurityMaterials.create(tailings.constituents()));
        for (ItemStack rejected : rejectedFeeds) {
            for (int slot = 0; slot < CalciteLimeKilnBlockEntity.INPUT_SLOTS; slot++) {
                helper.assertTrue(!inventory.isItemValid(slot, rejected)
                                && ItemStack.matches(rejected, inventory.insertItem(slot, rejected.copy(), false))
                                && inventory.getStackInSlot(slot).isEmpty(),
                        "Automation must reject run-of-mine ore and silica-bearing tailings without changing the feed slot");
            }
        }

        MaterialLedger reactants = MaterialLedger.of(
                MaterialLot.fixed(CalciteLimeKilnMaterials.CALCIUM_CARBONATE), 100_000_000L);
        ItemStack packet = ImpurityMaterials.create(reactants);
        insert(helper, inventory, CalciteLimeKilnBlockEntity.FEED_PRIMARY, packet);
        helper.assertTrue(inventory.extractItem(CalciteLimeKilnBlockEntity.FEED_PRIMARY, 64, false).isEmpty(),
                "Automation must not extract the kiln's reserved pure calcite feed");
        BlockPos secondFire = localKilnCell(1, 0, 1);
        helper.setBlock(secondFire, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        helper.assertTrue(kiln.inspection().formed()
                        && !CalciteLimeKilnStructure.hasHeat(helper.getLevel(), kiln.getBlockPos(), KILN_FRONT),
                "An unlit side campfire must preserve the full structure while withholding the required heat");

        helper.runAfterDelay(20, () -> {
            helper.assertTrue(kiln.status() == CalciteLimeKilnBlockEntity.Status.NEEDS_HEAT && kiln.progress() == 0
                            && ItemStack.matches(packet, inventory.getStackInSlot(CalciteLimeKilnBlockEntity.FEED_PRIMARY)),
                    "A fully formed kiln with only one lit campfire must not progress or consume the packet");
            assertOutputsEmpty(helper, inventory, CalciteLimeKilnBlockEntity.OUTPUT_START);
            helper.setBlock(secondFire, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
            helper.assertTrue(CalciteLimeKilnStructure.hasHeat(helper.getLevel(), kiln.getBlockPos(), KILN_FRONT),
                    "Lighting the second real campfire must supply the complete heat requirement");
        });
        helper.runAfterDelay(80, () -> {
            helper.assertTrue(kiln.status() == CalciteLimeKilnBlockEntity.Status.RUNNING
                            && kiln.progress() > 0 && kiln.progress() < kiln.duration()
                            && ItemStack.matches(packet, inventory.getStackInSlot(CalciteLimeKilnBlockEntity.FEED_PRIMARY)),
                    "The heated batch must perform real server-tick work while retaining its full input until commit");
            assertOutputsEmpty(helper, inventory, CalciteLimeKilnBlockEntity.OUTPUT_START);
        });
        helper.runAfterDelay(460, () -> {
            for (int slot = 0; slot < CalciteLimeKilnBlockEntity.INPUT_SLOTS; slot++) {
                helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(),
                        "The completed lime batch must consume the feed packet exactly once");
            }
            MaterialLedger lime = MaterialLedger.of(MaterialLot.fixed(CalciteLimeKilnMaterials.CALCIUM_OXIDE),
                    56_000_000L);
            MaterialLedger carbonDioxide = MaterialLedger.of(MaterialLot.fixed(CalciteLimeKilnMaterials.CARBON_DIOXIDE),
                    44_000_000L);
            int packets = 0;
            for (int slot = CalciteLimeKilnBlockEntity.OUTPUT_START; slot < inventory.getSlots(); slot++) {
                ItemStack product = inventory.getStackInSlot(slot);
                if (product.isEmpty()) {
                    continue;
                }
                helper.assertTrue(ImpurityMaterials.isImpurity(product.getItem()) && product.getCount() == 1
                                && product.getMaxStackSize() == 1
                                && !MaterialStackData.has(product, MaterialComponents.STANDARD_MATTER)
                                && !MaterialStackData.has(product, MaterialComponents.STANDARD_PARTICLE_COUNT),
                        "Each real compound product must be one complete process packet");
                MaterialLedger contents = ImpurityMaterials.requireContents(product);
                helper.assertTrue(contents.equals(lime) || contents.equals(carbonDioxide),
                        "A kiln packet must retain the entire canonical solid or gas lot, without rebasing its key");
                assertItemRoundTrips(helper, product, contents);
                packets++;
            }
            MaterialLedger products = drainOutputs(helper, inventory, CalciteLimeKilnBlockEntity.OUTPUT_START);
            helper.assertTrue(packets == 2 && products.equals(lime.plus(carbonDioxide)),
                    "The collected 100 g batch must contain exactly one 56 g CaO packet and one 44 g CO2 packet");
            helper.assertTrue(products.totalMicrograms() == reactants.totalMicrograms()
                            && products.elementalComposition().equals(reactants.elementalComposition()),
                    "Collecting every solid and gas product must recover every input element and all of its mass");
            helper.succeed();
        });
    }

    private static void assertIngotStandardization(GameTestHelper helper, ItemStack feed, long expectedKilograms) {
        StandardizationBlockEntity machine = buildBench(helper);
        IItemHandler inventory = machine.automationInventory();
        ItemStack oneIngot = feed.copyWithCount(1);
        MaterialLedger source = MaterialStackPacking.readCanonicalStack(oneIngot);
        helper.assertTrue(source.totalMicrograms() == Math.multiplyExact(expectedKilograms, StandardMaterials.KILOGRAM_MICROGRAMS),
                "The real ingot profile must retain its calibrated kilogram mass");
        insert(helper, inventory, 0, feed);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            machine.operate(operator(helper, players, machine));
            helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY
                            && ItemStack.matches(oneIngot, inventory.getStackInSlot(0)),
                    "One nearby real-player operation must consume exactly one of the two input ingots");
            assertKilogramOutputs(helper, inventory, source, expectedKilograms);
            MaterialLedger collected = drainOutputs(helper, inventory, StandardizationBlockEntity.INPUT_SLOTS);
            helper.assertTrue(collected.plus(MaterialStackPacking.readCanonicalStack(inventory.getStackInSlot(0)))
                            .equals(MaterialStackPacking.readCanonicalStack(feed)),
                    "Collected standard units plus the unconsumed ingot must reconstruct the complete original source ledger");
        }
        helper.succeed();
    }

    private static void assertKilogramOutputs(GameTestHelper helper, IItemHandler inventory,
                                              MaterialLedger source, long expectedKilograms) {
        MaterialLedger recovered = MaterialLedger.EMPTY;
        MaterialIdentity identity = source.amountsMicrograms().keySet().iterator().next().identity();
        long kilograms = 0;
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < inventory.getSlots(); slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            helper.assertTrue(StandardMaterials.isKilogramItem(stack.getItem())
                            && MaterialStackData.has(stack, MaterialComponents.STANDARD_MATTER)
                            && StandardMaterials.requireIdentity(stack).equals(identity),
                    "Every occupied ingot output slot must contain kilogram units with the original standard matter identity");
            kilograms = Math.addExact(kilograms, stack.getCount());
            recovered = recovered.plus(MaterialStackPacking.readCanonicalStack(stack));
        }
        helper.assertTrue(kilograms == expectedKilograms && recovered.equals(source),
                "The physical output slots must reconstruct the exact ingot source ledger entirely as kilogram items");
    }

    private static StandardizationBlockEntity buildBench(GameTestHelper helper) {
        helper.setBlock(BENCH.north(2).below(), Blocks.STONE);
        helper.setBlock(BENCH, StandardizationContent.STANDARDIZATION_MACHINE.get());
        StandardizationBlockEntity machine = org.astratech.gametest.TestStackData.getBlockEntity(helper, BENCH);
        helper.assertTrue(machine != null && machine.automationInventory().getSlots()
                        == StandardizationBlockEntity.INPUT_SLOTS + 36,
                "The live standardizer must expose its actual 36 output slots through automation");
        return machine;
    }

    private static ServerPlayer operator(GameTestHelper helper, GameTestPlayers players, StandardizationBlockEntity machine) {
        ServerPlayer player = players.create();
        BlockPos pos = machine.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() - 1.5);
        helper.assertTrue(player.serverLevel() == helper.getLevel() && player.isAlive() && !player.isSpectator(),
                "The operator must be a live real server player in the machine's level");
        return player;
    }

    private static CalciteLimeKilnBlockEntity buildLimeKiln(GameTestHelper helper) {
        for (int depth = 0; depth <= 2; depth++) {
            for (int right = -1; right <= 1; right++) {
                BlockPos cell = localKilnCell(right, 0, depth);
                boolean flue = right == 0 && depth == 1;
                helper.setBlock(cell.below(), Blocks.COBBLESTONE);
                if (flue) {
                    helper.setBlock(cell, Blocks.AIR);
                } else if (depth == 1) {
                    helper.setBlock(cell, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
                } else {
                    helper.setBlock(cell, Blocks.COBBLESTONE);
                }
                helper.setBlock(cell.above(), flue ? Blocks.AIR : ModContent.KILN_BRICKS.get());
                helper.setBlock(cell.above(2), flue ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : Blocks.COBBLESTONE);
            }
        }
        helper.setBlock(LIME_KILN, ChemistryContent.CALCITE_LIME_KILN.get().defaultBlockState()
                .setValue(CalciteLimeKilnBlock.FACING, KILN_FRONT));
        CalciteLimeKilnBlockEntity kiln = org.astratech.gametest.TestStackData.getBlockEntity(helper, LIME_KILN);
        helper.assertTrue(kiln != null && kiln.inspection().formed(),
                "The real lime controller must recognize the complete player-built 3x3x4 structure");
        return kiln;
    }

    private static BlockPos localKilnCell(int right, int up, int depth) {
        return LIME_KILN.relative(KILN_FRONT.getClockWise(), right).above(up).relative(KILN_FRONT.getOpposite(), depth);
    }

    private static void insert(GameTestHelper helper, IItemHandler inventory, int slot, ItemStack stack) {
        helper.assertTrue(inventory.isItemValid(slot, stack) && inventory.insertItem(slot, stack.copy(), false).isEmpty(),
                "The entire valid feed stack must enter the actual automation input handler");
    }

    private static List<ItemStack> snapshot(IItemHandler inventory) {
        List<ItemStack> stacks = new ArrayList<>(inventory.getSlots());
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            stacks.add(inventory.getStackInSlot(slot).copy());
        }
        return List.copyOf(stacks);
    }

    private static void assertSnapshot(GameTestHelper helper, IItemHandler inventory,
                                       List<ItemStack> expected, String message) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(ItemStack.matches(expected.get(slot), inventory.getStackInSlot(slot)), message + ": slot " + slot);
        }
    }

    private static MaterialLedger drainOutputs(GameTestHelper helper, IItemHandler inventory, int outputStart) {
        MaterialLedger collected = MaterialLedger.EMPTY;
        for (int slot = outputStart; slot < inventory.getSlots(); slot++) {
            ItemStack extracted = inventory.extractItem(slot, 64, false);
            if (!extracted.isEmpty()) {
                collected = collected.plus(MaterialStackPacking.readCanonicalStack(extracted));
            }
        }
        assertOutputsEmpty(helper, inventory, outputStart);
        return collected;
    }

    private static void assertOutputsEmpty(GameTestHelper helper, IItemHandler inventory, int outputStart) {
        for (int slot = outputStart; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(), "Output slot " + slot + " must be empty");
        }
    }

    private static void assertItemRoundTrips(GameTestHelper helper, ItemStack stack, MaterialLedger expected) {
        var ops = TestStackData.registryOps(helper.getLevel().registryAccess(), NbtOps.INSTANCE);
        var encoded = ItemStack.CODEC.encodeStart(ops, stack).result().orElseThrow();
        ItemStack loaded = ItemStack.CODEC.parse(ops, encoded).result().orElseThrow();
        helper.assertTrue(ItemStack.matches(stack, loaded) && MaterialStackPacking.readCanonicalStack(loaded).equals(expected),
                "Persistent item serialization must retain all components and the authoritative mass ledger");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeItem(stack);
            ItemStack received = buffer.readItem();
            helper.assertTrue(ItemStack.matches(stack, received) && buffer.readableBytes() == 0
                            && MaterialStackPacking.readCanonicalStack(received).equals(expected),
                    "Network item serialization must retain optional particle metadata and exact canonical mass");
        } finally {
            buffer.release();
        }
    }
}
