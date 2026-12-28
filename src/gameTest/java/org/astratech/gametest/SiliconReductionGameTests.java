package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.content.structure.StructuralMaterialRatings;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SiliconReductionGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");
    private static final MaterialIdentity SILICON = MaterialDefinitions.pureElement("silicon");
    private static final int BATCH_FE = 12_800;

    private SiliconReductionGameTests() { }

    @GameTest(template = "empty")
    public static void oneMoleMakesSiliconAndCapturedCoWithEveryMicrogramTail(GameTestHelper helper) {
        ItemStack silica = packet(MaterialCatalog.QUARTZ, 60_000_007L);
        ItemStack carbon = packet(CARBON, 24_000_009L);
        var plan = SiliconReductionProcess.prepare(silica, carbon);
        helper.assertTrue(plan != null && plan.moles() == 1 && plan.products().size() == 4,
                "One whole mole must return Si, two CO and both separate sub-mole tails");
        MaterialLedger actual = sum(plan.products());
        MaterialLedger sourceSilica = MaterialStackPacking.readCanonicalStack(silica);
        MaterialLedger sourceCarbon = MaterialStackPacking.readCanonicalStack(carbon);
        MaterialLedger expected = ledger(SILICON, 28_000_000L)
                .plus(ledger(SiliconContent.CARBON_MONOXIDE, 56_000_000L))
                .plus(sourceSilica.partition(60_000_000L).remainder())
                .plus(sourceCarbon.partition(24_000_000L).remainder());
        helper.assertTrue(actual.equals(expected) && actual.totalMicrograms() == 84_000_016L
                        && actual.elementalComposition().equals(sum(List.of(silica, carbon)).elementalComposition()),
                "SiO2 + 2 C -> Si + 2 CO must conserve every element and every microgram of excess feed");
        helper.assertTrue(SiliconReductionProcess.accepts(0, plan.products().get(2))
                        && SiliconReductionProcess.accepts(1, plan.products().get(3)),
                "Unreacted quartz and carbon remain canonical reusable input packets");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void charcoalRouteReturnsAshExcessCarbonAndQuartzInsteadOfBurningThemAway(GameTestHelper helper) {
        ItemStack silica = packet(MaterialCatalog.QUARTZ, 600_000_000_007L);
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        var plan = SiliconReductionProcess.prepare(silica, charcoal);
        helper.assertTrue(plan != null && plan.moles() == 10_000 && plan.products().size() == 5,
                "A reviewed charcoal lot must retain both silicon forms, captured gas, quartz tail, unused carbon and ash");
        MaterialLedger expected = ledger(SILICON, 280_000_000_000L)
                .plus(ledger(SiliconContent.CARBON_MONOXIDE, 560_000_000_000L))
                .plus(ledger(CARBON, 138_000_000_000L))
                .plus(ledger(MaterialCatalog.QUARTZ, 30_000_000_000L))
                .plus(MaterialStackPacking.readCanonicalStack(silica).partition(600_000_000_000L).remainder());
        MaterialLedger actual = sum(plan.products());
        helper.assertTrue(actual.equals(expected) && actual.totalMicrograms() == 1_008_000_000_007L
                         && actual.elementalComposition().equals(sum(List.of(silica, charcoal)).elementalComposition())
                         && ImpurityMaterials.isImpurity(plan.products().get(0).getItem()),
                "The existing charcoal source yields an internal silicon ledger, all ash and excess carbon");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void oversizedSinglePacketsCapAt16000MolesAndReturnEveryExcessLot(GameTestHelper helper) {
        ItemStack silica = packet(MaterialCatalog.QUARTZ, 3_600_000_000_015L);
        ItemStack carbon = packet(CARBON, 1_200_000_000_009L);
        ItemStack originalSilica = silica.copy();
        ItemStack originalCarbon = carbon.copy();
        MaterialLedger sourceSilica = MaterialStackPacking.readCanonicalStack(silica);
        MaterialLedger sourceCarbon = MaterialStackPacking.readCanonicalStack(carbon);
        var plan = SiliconReductionProcess.prepare(silica, carbon);
        helper.assertTrue(plan != null && plan.moles() == 16_000 && plan.products().size() == 4
                        && plan.products().size() <= SiliconFurnaceBlockEntity.SLOTS - SiliconFurnaceBlockEntity.OUTPUT_START,
                "One oversized quartz packet and one oversized carbon packet must stop at 16,000 mol and fit the actual six output slots");
        helper.assertTrue(ImpurityMaterials.isImpurity(plan.products().get(0).getItem())
                        && MaterialStackPacking.readCanonicalStack(plan.products().get(0)).equals(ledger(SILICON, 448_000_000_000L))
                        && MaterialStackPacking.readCanonicalStack(plan.products().get(1))
                                .equals(ledger(SiliconContent.CARBON_MONOXIDE, 896_000_000_000L))
                        && plan.products().stream().allMatch(stack -> stack.getCount() == 1),
                "The capped batch emits one exact 448 kg silicon ledger packet and all 896 kg captured CO");
        MaterialLedger expected = ledger(SILICON, 448_000_000_000L)
                .plus(ledger(SiliconContent.CARBON_MONOXIDE, 896_000_000_000L))
                .plus(sourceSilica.partition(960_000_000_000L).remainder())
                .plus(sourceCarbon.partition(384_000_000_000L).remainder());
        MaterialLedger actual = sum(plan.products());
        MaterialLedger source = sourceSilica.plus(sourceCarbon);
        helper.assertTrue(actual.equals(expected) && actual.totalMicrograms() == 4_800_000_000_024L
                        && actual.totalMicrograms() == source.totalMicrograms()
                        && actual.elementalComposition().equals(source.elementalComposition())
                        && ItemStack.matches(originalSilica, silica) && ItemStack.matches(originalCarbon, carbon),
                "Capping a preview must neither consume inputs nor discard, round or reidentify any of the oversized source tails");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 450)
    public static void actualCharcoalBatchFitsAllSixOutputsAndPreservesEverySourceLot(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        ItemStack silica = packet(MaterialCatalog.QUARTZ, 600_000_000_007L);
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        insert(helper, items(helper), 0, silica);
        insert(helper, items(helper), 1, charcoal);
        charge(helper, energy(helper), BATCH_FE);
        helper.runAfterDelay(410, () -> {
            MaterialLedger expected = ledger(SILICON, 280_000_000_000L)
                    .plus(ledger(SiliconContent.CARBON_MONOXIDE, 560_000_000_000L))
                    .plus(ledger(CARBON, 138_000_000_000L))
                    .plus(ledger(MaterialCatalog.QUARTZ, 30_000_000_000L))
                    .plus(MaterialStackPacking.readCanonicalStack(silica).partition(600_000_000_000L).remainder());
            MaterialLedger actual = sumOutputs(items(helper));
            int occupied = 0;
            for (int slot = 2; slot < 8; slot++) if (!items(helper).getStackInSlot(slot).isEmpty()) occupied++;
        helper.assertTrue(occupied == 5 && actual.equals(expected) && furnace.progress() == 0
                            && energy(helper).getEnergyStored() == 0 && items(helper).getStackInSlot(0).isEmpty()
                            && items(helper).getStackInSlot(1).isEmpty()
                            && actual.elementalComposition().equals(sum(List.of(silica, charcoal)).elementalComposition()),
                    "The real ticker commits all six distinct solid/gas/tail/ash stacks atomically without losing a source microgram");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void canonicalIdentitiesCannotBeReplacedByNamesProfilesOrMatchingElementVectors(GameTestHelper helper) {
        ItemStack silica = packet(MaterialCatalog.QUARTZ, 60_000_000L);
        ItemStack carbon = packet(CARBON, 24_000_000L);
        ItemStack fake = new ItemStack(Items.STONE);
        MaterialStackData.set(fake, MaterialComponents.COMPOSITION, MaterialProfiles.require(silica));
        ItemStack separateElements = ImpurityMaterials.create(ledger(SILICON, 28_000_000L)
                .plus(ledger(MaterialDefinitions.pureElement("oxygen"), 32_000_000L)));
        ItemStack alteredCharcoal = new ItemStack(Items.CHARCOAL);
        MaterialStackData.set(alteredCharcoal, MaterialComponents.COMPOSITION, MaterialProfiles.require(alteredCharcoal));
        helper.assertTrue(!SiliconReductionProcess.accepts(0, fake)
                        && !SiliconReductionProcess.accepts(0, separateElements)
                        && !SiliconReductionProcess.accepts(0, new ItemStack(Items.SAND))
                        && !SiliconReductionProcess.accepts(1, alteredCharcoal)
                        && !SiliconReductionProcess.accepts(1, packet(SiliconContent.CARBON_MONOXIDE, 28_000_000L))
                        && SiliconReductionProcess.prepare(silica, packet(CARBON, 23_999_999L)) == null
                        && SiliconReductionProcess.prepare(packet(MaterialCatalog.QUARTZ, 59_999_999L), carbon) == null,
                "A profile override, loose Si/O, structural sand, modified charcoal, CO and insufficient reactants cannot counterfeit this route");
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        helper.assertTrue(!furnace.items().insertItem(0, fake, false).isEmpty()
                        && !furnace.items().insertItem(0, separateElements, false).isEmpty()
                        && !furnace.items().insertItem(1, alteredCharcoal, false).isEmpty()
                        && furnace.items().getStackInSlot(0).isEmpty() && furnace.items().getStackInSlot(1).isEmpty(),
                "The live automation entrance enforces the same canonical feed contract");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void realThreeByThreeFurnaceFormsInAllFourDirectionsAndNamesBrokenCells(GameTestHelper helper) {
        for (Direction front : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            SiliconFurnaceBlockEntity furnace = build(helper, front);
            BlockPos hood = local(front, 0, 1, 1);
            helper.setBlock(hood, Blocks.AIR);
            helper.assertTrue(!furnace.inspection().formed()
                            && furnace.inspection().position().equals(helper.absolutePos(hood)),
                    "Missing captured-gas hood is diagnosed at the actual cell for " + front);
            helper.setBlock(hood, ChemistryContent.LIME_KILN_GAS_HOOD.get());
            BlockPos chamber = local(front, 0, 0, 1);
            helper.setBlock(chamber, Blocks.COBBLESTONE);
            helper.assertTrue(!furnace.inspection().formed()
                            && furnace.inspection().position().equals(helper.absolutePos(chamber)),
                    "The reaction cavity must be empty for " + front);
            helper.setBlock(chamber, Blocks.AIR);
            BlockPos hotFace = local(front, -1, 0, 1);
            helper.setBlock(hotFace, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            helper.assertTrue(!StructuralMaterialRatings.supports(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get().defaultBlockState(),
                            2_000, 100) && !furnace.inspection().formed()
                            && furnace.inspection().position().equals(helper.absolutePos(hotFace)),
                    "A lower-temperature steel shell cannot replace the registered hot-face block for " + front);
            helper.setBlock(hotFace, MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            helper.assertTrue(furnace.inspection().formed(), "Repair restores the real rotated furnace for " + front);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 460)
    public static void missingGasHoodCannotSpendHeatOrReleaseUncapturedCarbonMonoxide(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        charge(helper, energy(helper), BATCH_FE);
        BlockPos hood = local(Direction.NORTH, 0, 1, 1);
        helper.setBlock(hood, Blocks.AIR);
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(furnace.result() == MaterialProcessRuntime.Result.NEEDS_STRUCTURE && furnace.progress() == 0
                            && energy(helper).getEnergyStored() == BATCH_FE
                            && sumOutputs(items(helper)).equals(MaterialLedger.EMPTY)
                            && ItemStack.matches(items(helper).getStackInSlot(0), packet(MaterialCatalog.QUARTZ, 600_000_000_000L))
                            && ItemStack.matches(items(helper).getStackInSlot(1), packet(CARBON, 240_000_000_000L)),
                    "A real missing gas hood blocks the entire reaction, preserves feed and consumes no electric heat");
            helper.setBlock(hood, ChemistryContent.LIME_KILN_GAS_HOOD.get());
            helper.runAfterDelay(410, () -> {
                assertCompleted(helper, furnace);
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 460)
    public static void registeredWorldTickerUsesExactly12800FeAndFeedsTheActualStandardizer(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        IEnergyStorage energy = energy(helper);
        helper.assertTrue(energy.receiveEnergy(1_000, true) == 512 && energy.getEnergyStored() == 0
                        && energy.extractEnergy(512, false) == 0,
                "The registered FE capability simulates its actual 512 FE receive limit and does not export stored heat");
        charge(helper, energy, BATCH_FE);
        IItemHandler inventory = items(helper);
        helper.assertTrue(inventory.extractItem(0, 1, false).isEmpty()
                        && inventory.insertItem(2, new ItemStack(Items.DIRT), false).is(Items.DIRT),
                "Automation reserves feed and exposes its six product slots only for extraction");
        ItemStack observed = inventory.getStackInSlot(0);
        observed.setCount(0);
        helper.assertTrue(!inventory.getStackInSlot(0).isEmpty(), "Capability reads cannot mutate the private source stack");
        helper.runAfterDelay(410, () -> {
            assertCompleted(helper, furnace);
            ItemStack silicon = inventory.extractItem(2, 1, false);
            helper.assertTrue(ImpurityMaterials.isImpurity(silicon.getItem())
                            && MaterialStackPacking.readCanonicalStack(silicon).equals(ledger(SILICON, 280_000_000_000L)),
                    "The process emits the exact 280 kg internal silicon ledger batch");
            BlockPos benchPos = POS.north(2);
            helper.setBlock(benchPos, StandardizationContent.STANDARDIZATION_MACHINE.get());
            StandardizationBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, benchPos);
            insert(helper, bench.automationInventory(), 0, silicon);
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                var player = players.create();
                player.setPos(bench.getBlockPos().getX() + 0.5, bench.getBlockPos().getY(), bench.getBlockPos().getZ() - 1.5);
                bench.operate(player);
                helper.assertTrue(bench.status() == StandardizationBlockEntity.Status.READY
                                && bench.automationInventory().getStackInSlot(0).isEmpty(),
                        "One real server-player operation accepts and consumes the furnace's silicon source");
                MaterialLedger standardized = MaterialLedger.EMPTY;
                int kilograms = 0;
                for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < bench.automationInventory().getSlots(); slot++) {
                    ItemStack stack = bench.automationInventory().getStackInSlot(slot);
                    if (stack.isEmpty()) continue;
                    helper.assertTrue(StandardMaterials.isKilogramItem(stack.getItem())
                                    && StandardMaterials.requireIdentity(stack).equals(SILICON),
                            "Every standardizer product is an actual elemental silicon kilogram unit");
                    kilograms += stack.getCount();
                    standardized = standardized.plus(MaterialStackPacking.readCanonicalStack(stack));
                }
            helper.assertTrue(kilograms == 280
                                && standardized.equals(ledger(SILICON, 280_000_000_000L)),
                    "The standardizer returns all 280 kg as elemental silicon without converting CO or tails");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 460)
    public static void missingPowerPausesAndRepeatedCallsCannotSpendMoreThanOneTickBudget(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        IEnergyStorage energy = energy(helper);
        charge(helper, energy, 64);
        furnace.processTick();
        int firstProgress = furnace.progress();
        int firstEnergy = energy.getEnergyStored();
        for (int call = 0; call < 8; call++) furnace.processTick();
        helper.assertTrue(firstProgress == 1 && firstEnergy == 32
                        && furnace.progress() == firstProgress && energy.getEnergyStored() == firstEnergy,
                "Repeated callers in one actual world tick cannot multiply work or FE charges");
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(furnace.progress() == 2 && energy.getEnergyStored() == 0
                            && furnace.result() == MaterialProcessRuntime.Result.NEEDS_HEAT
                            && !items(helper).getStackInSlot(0).isEmpty() && !items(helper).getStackInSlot(1).isEmpty()
                            && sumOutputs(items(helper)).equals(MaterialLedger.EMPTY),
                    "Two powered ticks retain both full feeds, then hold unpaid progress with no premature outputs");
            charge(helper, energy, BATCH_FE - 64);
            helper.runAfterDelay(410, () -> {
                assertCompleted(helper, furnace);
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 460)
    public static void fullProductSlotsPauseWithoutDebitingFeThenCommitAllProductsOnce(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        charge(helper, energy(helper), BATCH_FE);
        CompoundTag saved = furnace.saveWithFullMetadata();
        var entries = saved.getCompound("SiliconState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        for (int slot = 2; slot < 8; slot++) {
            CompoundTag stack = TestStackData.save(new ItemStack(Items.DIRT, 64));
            stack.putInt("Slot", slot);
            entries.add(stack);
        }
        SiliconFurnaceBlockEntity restored = reloadSavedTag(helper, furnace, saved);
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(!restored.quarantined() && restored.progress() == 0
                            && restored.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED
                            && energy(helper).getEnergyStored() == BATCH_FE
                            && !items(helper).getStackInSlot(0).isEmpty() && !items(helper).getStackInSlot(1).isEmpty(),
                    "A loaded full product inventory blocks heat spending and leaves both exact reactants untouched");
            for (int slot = 2; slot < 8; slot++) {
                ItemStack extracted = items(helper).extractItem(slot, 64, false);
                helper.assertTrue(extracted.is(Items.DIRT) && extracted.getCount() == 64,
                        "Every blocked output is recoverable unchanged through the actual extraction capability");
            }
            helper.runAfterDelay(410, () -> {
                assertCompleted(helper, restored);
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 510)
    public static void liveSaveReloadResumesPaidWorkAndCompletedSaveDoesNotRepeatReaction(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        charge(helper, energy(helper), BATCH_FE);
        helper.runAfterDelay(55, () -> {
            int progress = furnace.progress();
            int storedFe = energy(helper).getEnergyStored();
            helper.assertTrue(progress > 0 && progress < 400 && storedFe == BATCH_FE - progress * 32,
                    "The real ticker saves its exact reaction extent together with already-paid electric heat");
            IItemHandler staleItems = items(helper);
            IEnergyStorage staleEnergy = energy(helper);
            SiliconFurnaceBlockEntity restored = reload(helper, furnace);
            helper.assertTrue(restored.progress() == progress && energy(helper).getEnergyStored() == storedFe
                            && staleEnergy.receiveEnergy(32, false) == 0
                            && !staleItems.insertItem(1, packet(CARBON, 24_000_000L), false).isEmpty(),
                    "Only the installed restored entity owns the paid work and live capabilities");
            helper.runAfterDelay(410, () -> {
                assertCompleted(helper, restored);
                SiliconFurnaceBlockEntity completed = reload(helper, restored);
                helper.runAfterDelay(10, () -> {
                    assertCompleted(helper, completed);
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 470)
    public static void gramCarbonWaitsForAWholeChargeAndPinsPaidQuantityAcrossTopUp(GameTestHelper helper) {
        var furnace = build(helper, Direction.NORTH);
        var grams = StandardMaterials.gram(CARBON);
        var silica = packet(MaterialCatalog.QUARTZ, 120_000_000L);
        var altered = grams.copyWithCount(24);
        MaterialStackData.set(altered, MaterialComponents.STANDARD_PARTICLE_COUNT,
                MaterialStackData.get(StandardMaterials.gram(SILICON), MaterialComponents.STANDARD_PARTICLE_COUNT));
        helper.assertTrue(!items(helper).isItemValid(1, altered)
                        && SiliconReductionProcess.prepare(silica, grams.copyWithCount(23)) == null
                        && SiliconReductionProcess.prepare(silica, grams.copyWithCount(64)).moles() == 2,
                "Only whole 24 g increments from valid gram stacks can be reserved");
        insert(helper, items(helper), 0, silica);
        insert(helper, items(helper), 1, grams.copyWithCount(23));
        charge(helper, energy(helper), BATCH_FE);
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(furnace.progress() == 0 && energy(helper).getEnergyStored() == BATCH_FE
                            && furnace.result() == MaterialProcessRuntime.Result.INVALID_INPUT
                            && items(helper).insertItem(1, grams.copy(), false).isEmpty(),
                    "An underweight charge waits without paying until the 24th gram enters");
        });
        helper.runAfterDelay(12, () -> {
            int paid = furnace.progress();
            helper.assertTrue(paid > 0 && items(helper).insertItem(1, grams.copyWithCount(40), false).isEmpty(),
                    "Top up after the first dose has been paid");
            var restored = reload(helper, furnace);
            helper.assertTrue(restored.progress() == paid && energy(helper).getEnergyStored() == BATCH_FE - 32 * paid,
                    "Reload must retain the original 24 g reservation even with a full carbon slot");
        });
        helper.runAfterDelay(420, () -> {
            var port = items(helper);
            var expected = ledger(SILICON, 28_000_000L).plus(ledger(SiliconContent.CARBON_MONOXIDE, 56_000_000L))
                    .plus(MaterialStackPacking.readCanonicalStack(silica).partition(60_000_000L).remainder());
            helper.assertTrue(port.getStackInSlot(0).isEmpty() && ItemStack.matches(port.getStackInSlot(1), grams.copyWithCount(40))
                            && sumOutputs(port).equals(expected) && energy(helper).getEnergyStored() == 0,
                    "A top-up cannot increase the paid dose, lose work or strip the remaining standard units");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 1340)
    public static void crushedQuartzFeedsThreeBufferedBatchesAndTheRealStandardizer(GameTestHelper helper) {
        var crusher = JawCrusherModuleGameTests.buildCrusher(helper, new BlockPos(3, 2, 6), Direction.SOUTH);
        var ore = GeologyContent.QUARTZ_ORE_ITEM.toStack();
        var input = MaterialStackPacking.readCanonicalStack(ore)
                .plus(MaterialStackPacking.readCanonicalStack(new ItemStack(Items.CHARCOAL, 3)));
        insert(helper, crusher.automationInventory(), 0, ore);
        helper.assertTrue(crusher.energyStorage().receiveEnergy(980, false) == 980, "Power the actual jaw crusher");
        var retained = new ArrayList<ItemStack>();
        var sequence = helper.startSequence();
        sequence.thenExecuteAfter(55, () -> {
            var quartz = crusher.automationInventory().extractItem(1, 1, false);
            var calcite = crusher.automationInventory().extractItem(2, 1, false);
            helper.assertTrue(!quartz.isEmpty() && !calcite.isEmpty(), "Crusher outputs missing: " + quartz + ", " + calcite
                    + ", charge=" + crusher.energyStorage().getEnergyStored() + ", progress=" + crusher.progress()
                    + ", status=" + crusher.status());
            helper.assertTrue(crusher.energyStorage().getEnergyStored() == 0
                            && crusher.automationInventory().getStackInSlot(0).isEmpty()
                            && MaterialStackPacking.readCanonicalStack(quartz).totalMicrograms() == 2_120_000_000_000L
                            && MaterialStackPacking.readCanonicalStack(calcite).equals(ledger(MaterialCatalog.CALCITE, 530_000_000_000L)),
                    "One ore must supply both the large quartz lot and the complete calcite coproduct");
            System.out.println("SILICON_CRUSHER quartz=" + ImpurityMaterials.requireContents(quartz).totalMicrograms()
                    + " calcite=" + ImpurityMaterials.requireContents(calcite).totalMicrograms() + " FE=980");
            build(helper, Direction.NORTH);
            helper.setBlock(POS.north(), NativePowerContent.POWER_BUFFER.get().defaultBlockState()
                    .setValue(NativePowerBlock.FACING, Direction.SOUTH));
            helper.setBlock(POS.north(2), StandardizationContent.STANDARDIZATION_MACHINE.get());
            retained.add(calcite);
            insert(helper, items(helper), 0, quartz);
        });
        for (int step = 1; step <= 3; step++) {
            int pass = step;
            sequence.thenExecute(() -> insert(helper, items(helper), 1, new ItemStack(Items.CHARCOAL)))
                    .thenExecuteFor(50, () -> helper.assertTrue(buffer(helper).receiveEnergy(256, false) == 256,
                            "Supply 256 FE per tick through the buffer input port"))
                    .thenExecuteAfter(360, () -> collectQuartzPass(helper, retained, pass));
        }
        sequence.thenExecute(() -> helper.assertTrue(sum(retained).totalMicrograms() == 3_874_000_000_000L
                        && sum(retained).elementalComposition().equals(input.elementalComposition()),
                "One ore and three charcoal close through all packed Si, CO, calcite, ash, carbon and the last 20 g"))
                .thenSucceed();
    }

    private static IEnergyStorage buffer(GameTestHelper helper) {
        return org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(POS.north()), Direction.UP);
    }

    private static void collectQuartzPass(GameTestHelper helper, List<ItemStack> retained, int pass) {
        SiliconFurnaceBlockEntity furnace = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
        var port = items(helper);
        helper.assertTrue(buffer(helper).getEnergyStored() == 0 && energy(helper).getEnergyStored() == 0
                        && furnace.progress() == 0 && port.getStackInSlot(0).isEmpty() && port.getStackInSlot(1).isEmpty(),
                "Buffered 12800 FE must finish pass " + pass + " exactly once, status=" + furnace.result());
        var silicon = port.extractItem(2, 1, false);
        var gas = port.extractItem(3, 1, false);
        var tail = port.extractItem(4, 1, false);
        var carbon = pass == 3 ? port.extractItem(5, 1, false) : ItemStack.EMPTY;
        var ash = port.extractItem(pass == 3 ? 6 : 5, 1, false);
        helper.assertTrue(!silicon.isEmpty() && !gas.isEmpty() && !ash.isEmpty() && !tail.isEmpty(),
                "Missing products on pass " + pass + " Si=" + silicon + " CO=" + gas + " ash=" + ash + " tail=" + tail);
        var lot = MaterialStackPacking.readCanonicalStack(silicon);
        var tailLot = MaterialStackPacking.readCanonicalStack(tail);
        long extent = pass == 3 ? 3833 : 15750;
        var expectedTail = ledger(MaterialCatalog.QUARTZ, 2_120_000_000_000L);
        for (int i = 1; i <= pass; i++) expectedTail = expectedTail.partition((i == 3 ? 3833L : 15750L) * 60_000_000L).remainder();
        helper.assertTrue(lot.equals(ledger(SILICON, extent * 28_000_000L))
                        && MaterialStackPacking.readCanonicalStack(gas).equals(ledger(SiliconContent.CARBON_MONOXIDE, extent * 56_000_000L))
                        && tailLot.equals(expectedTail)
                        && MaterialStackPacking.readCanonicalStack(ash).equals(ledger(MaterialCatalog.QUARTZ, 30_000_000_000L))
                        && sumOutputs(port).equals(MaterialLedger.EMPTY), "Recover every actual product of pass " + pass);
        retained.add(gas);
        retained.add(ash);
        packSilicon(helper, silicon, retained);
        System.out.println("SILICON_ORE_PASS " + pass + " Si=" + lot.totalMicrograms() + " quartz=" + tailLot.totalMicrograms()
                + " gas=" + ImpurityMaterials.requireContents(gas).totalMicrograms() + " FE=12800");
        if (pass < 3) {
            insert(helper, port, 0, tail);
            return;
        }
        retained.add(tail);
        retained.add(carbon);
        helper.assertTrue(tailLot.totalMicrograms() == 20_000_000L
                        && MaterialStackPacking.readCanonicalStack(carbon).equals(ledger(CARBON, 286_008_000_000L)),
                "The last batch returns 20 g quartz and 286.008 kg carbon");
    }

    private static void packSilicon(GameTestHelper helper, ItemStack silicon, List<ItemStack> retained) {
        StandardizationBlockEntity bench = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS.north(2));
        var bins = bench.automationInventory();
        insert(helper, bins, 0, silicon);
        try (var players = new GameTestPlayers(helper)) {
            var player = players.create();
            player.setPos(bench.getBlockPos().getCenter().add(0, 0, -1));
            bench.operate(player);
        }
        MaterialLedger packed = MaterialLedger.EMPTY;
        int wrappers = 0;
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < bins.getSlots(); slot++) {
            ItemStack stack = bins.extractItem(slot, 64, false);
            if (stack.isEmpty()) continue;
            if (ItemStack.matches(stack, ImpurityMaterials.emptyPacket())) wrappers++;
            else {
                helper.assertTrue(StandardMaterials.requireIdentity(stack).equals(SILICON), "Only silicon is packed");
                retained.add(stack);
                packed = packed.plus(MaterialStackPacking.readCanonicalStack(stack));
            }
        }
        helper.assertTrue(wrappers == 0 && bins.getStackInSlot(0).isEmpty()
                        && packed.equals(MaterialStackPacking.readCanonicalStack(silicon)),
                "Each physical batch must return the exact silicon lot without an invented wrapper");
    }

    @GameTest(template = "empty")
    public static void sameTickReloadCannotChargeTheFurnaceTwice(GameTestHelper helper) {
        var furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        charge(helper, energy(helper), 96);
        furnace.processTick();
        var restored = reload(helper, furnace);
        restored.processTick();
        helper.assertTrue(restored.progress() == 1 && energy(helper).getEnergyStored() == 64,
                "One game tick pays once across entity replacement, progress=" + restored.progress()
                        + ", FE=" + energy(helper).getEnergyStored());
        var registries = helper.getLevel().registryAccess();
        restored.loadCustomOnly(restored.saveWithoutMetadata(), registries);
        restored.processTick();
        helper.assertTrue(restored.progress() == 1 && energy(helper).getEnergyStored() == 64,
                "Loading the same live controller cannot spend the tick again");
        helper.runAfterDelay(1, () -> {
            restored.processTick();
            helper.assertTrue(restored.progress() == 2 && energy(helper).getEnergyStored() == 32,
                    "The next distinct game tick must still advance exactly once");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void replacedControllerCannotReleaseAnotherLoadedBody(GameTestHelper helper) {
        var original = build(helper, Direction.NORTH);
        feed(helper, original);
        charge(helper, energy(helper), 96);
        original.processTick();
        var stalePower = energy(helper);
        var staleItems = items(helper);
        var staleMenu = original.playerInventory();
        var restored = reload(helper, original);
        var area = new AABB(original.getBlockPos()).inflate(0.9);
        original.recoverOnRemoval();
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, area).isEmpty(),
                "A detached furnace must never drop a copy of a loaded controller");
        helper.assertTrue(stalePower.getEnergyStored() == 0 && !stalePower.canReceive()
                        && stalePower.receiveEnergy(32, false) == 0 && staleItems.getStackInSlot(0).isEmpty()
                        && staleMenu.getStackInSlot(1).isEmpty() && staleMenu.extractItem(1, 1, false).isEmpty()
                        && restored.progress() == 1 && energy(helper).getEnergyStored() == 64,
                "Only the installed controller can expose the input stacks and FE");
        helper.getLevel().destroyBlock(restored.getBlockPos(), true);
        var bodies = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(bodies.size() == 1 && TestStackData.hasBlockEntityData(bodies.get(0).getItem()),
                "Actual dismantling must still recover the one live body");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void invalidPacketCountsAndWithdrawalsCannotAlterFurnaceLots(GameTestHelper helper) {
        var furnace = build(helper, Direction.NORTH);
        var inventory = items(helper);
        var silica = packet(MaterialCatalog.QUARTZ, 60_000_000L);
        var illegal = silica.copyWithCount(2);
        helper.assertTrue(!inventory.isItemValid(0, illegal)
                        && ItemStack.matches(inventory.insertItem(0, illegal, true), illegal)
                        && ItemStack.matches(inventory.insertItem(0, illegal, false), illegal)
                        && inventory.getStackInSlot(0).isEmpty(),
                "A doubled nonstackable packet cannot be split into apparently valid feed");
        var offered = silica.copy();
        helper.assertTrue(inventory.insertItem(0, offered, false).isEmpty(), "The valid packet must enter");
        offered.setCount(0);
        helper.assertTrue(ItemStack.matches(silica, inventory.getStackInSlot(0)),
                "Changing a transfer buffer cannot erase the furnace's accepted input");
        var carbon = new ItemStack(Items.CHARCOAL, 64);
        insert(helper, inventory, 1, carbon);
        var menu = furnace.playerInventory();
        helper.assertTrue(menu.extractItem(1, -1, false).isEmpty() && ItemStack.matches(carbon, inventory.getStackInSlot(1)),
                "Invalid extraction must leave a full charcoal stack unchanged");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void paidBatchMustMatchTheSavedAllocationAndClock(GameTestHelper helper) {
        var furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        charge(helper, energy(helper), 96);
        furnace.processTick();
        var registries = helper.getLevel().registryAccess();
        var valid = furnace.saveWithFullMetadata();
        var changed = valid.copy();
        changed.getCompound("SiliconState").getCompound("Batch").getCompound("InputSnapshot").putString("Carbon", "changed");
        var wrongType = valid.copy();
        wrongType.getCompound("SiliconState").putInt("LastProcessTick", 0);
        var future = valid.copy();
        future.getCompound("SiliconState").putLong("LastProcessTick", helper.getLevel().getGameTime() + 100);
        var unknown = valid.copy();
        unknown.getCompound("SiliconState").getCompound("Inventory").putString("Extra", "retain");
        for (var bad : List.of(changed, wrongType, future, unknown)) {
            furnace.loadCustomOnly(bad, registries);
            helper.assertTrue(furnace.quarantined() && !energy(helper).canReceive() && items(helper).getStackInSlot(0).isEmpty()
                            && furnace.saveWithoutMetadata().get("SiliconState").equals(bad.get("SiliconState")),
                    "Invalid work, clock or inventory data must be retained intact outside the live slots");
        }
        var legacy = valid.getCompound("SiliconState");
        legacy.putInt("Version", 1);
        legacy.remove("LastProcessTick");
        var migrated = reloadSavedTag(helper, furnace, valid);
        helper.assertTrue(migrated.progress() == 1 && energy(helper).getEnergyStored() == 64,
                "Existing v1 paid work must survive migration without another charge");
        helper.runAfterDelay(1, () -> {
            migrated.processTick();
            var resumed = reload(helper, migrated);
            resumed.processTick();
            helper.assertTrue(resumed.progress() == 2 && energy(helper).getEnergyStored() == 32,
                    "A migrated batch gains the same tick protection after its first live step");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void malformedBatchDuplicateSlotsAndUnknownComponentsKeepTheirOriginalQuarantinedPayload(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        charge(helper, energy(helper), BATCH_FE);
        furnace.processTick();
        CompoundTag valid = furnace.saveWithFullMetadata();
        List<CompoundTag> rejected = new ArrayList<>();
        CompoundTag invalidBatch = valid.copy();
        invalidBatch.getCompound("SiliconState").getCompound("Batch").putInt("Progress", 401);
        rejected.add(invalidBatch);
        CompoundTag duplicateSlot = valid.copy();
        var entries = duplicateSlot.getCompound("SiliconState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        entries.add(entries.getCompound(0).copy());
        rejected.add(duplicateSlot);
        CompoundTag unknownComponent = valid.copy();
        var unknownEntries = unknownComponent.getCompound("SiliconState").getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        helper.assertTrue(unknownEntries.getCompound(0).contains("tag", Tag.TAG_COMPOUND),
                "The unknown-component fixture must alter a real serialized material packet");
        unknownEntries.getCompound(0).getCompound("tag").putString(AstraTech.MOD_ID + ":unknown_silicon_test_component", "retain exactly");
        rejected.add(unknownComponent);
        for (CompoundTag malformed : rejected) {
            Tag original = malformed.get("SiliconState").copy();
            furnace.loadCustomOnly(malformed, helper.getLevel().registryAccess());
            furnace.processTick();
            helper.assertTrue(furnace.quarantined() && furnace.progress() == 0
                            && energy(helper).getEnergyStored() == 0 && energy(helper).receiveEnergy(32, false) == 0
                            && !items(helper).insertItem(1, packet(CARBON, 24_000_000L), false).isEmpty()
                            && furnace.saveWithoutMetadata().get("SiliconState").equals(original),
                    "A corrupt reaction extent, duplicate slot or unknown component is opaque quarantine and retains every original NBT value");
            for (int slot = 0; slot < 8; slot++) helper.assertTrue(items(helper).getStackInSlot(slot).isEmpty(),
                    "No partial inventory escapes quarantine through slot " + slot);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 480)
    public static void dismantlingEmitsOneBodyAndNormalSurvivalPlacementRestoresPaidBatch(GameTestHelper helper) {
        SiliconFurnaceBlockEntity furnace = build(helper, Direction.NORTH);
        feed(helper, furnace);
        charge(helper, energy(helper), BATCH_FE);
        helper.runAfterDelay(20, () -> {
            int progress = furnace.progress();
            int storedFe = energy(helper).getEnergyStored();
            IItemHandler staleItems = items(helper);
            IEnergyStorage staleEnergy = energy(helper);
            helper.assertTrue(progress > 0 && storedFe == BATCH_FE - progress * 32
                            && Block.getDrops(furnace.getBlockState(), helper.getLevel(), furnace.getBlockPos(), furnace).isEmpty(),
                    "Dismantling starts with real paid partial work and ordinary loot cannot add a second body");
            AABB area = new AABB(furnace.getBlockPos()).inflate(0.9);
            helper.getLevel().destroyBlock(furnace.getBlockPos(), true);
            furnace.recoverOnRemoval();
            List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
            helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(SiliconContent.FURNACE.get().asItem())
                            && drops.get(0).getItem().getCount() == 1
                            && TestStackData.hasBlockEntityData(drops.get(0).getItem())
                            && staleItems.getStackInSlot(0).isEmpty() && staleEnergy.getEnergyStored() == 0
                            && staleEnergy.receiveEnergy(512, false) == 0
                            && !staleItems.insertItem(0, packet(MaterialCatalog.QUARTZ, 60_000_000L), false).isEmpty(),
                    "Exactly one saved body owns all inputs and paid work; removed capabilities cannot recreate either");
            ItemStack body = drops.get(0).getItem().copy();
            drops.get(0).discard();
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                var player = players.create();
                BlockPos support = furnace.getBlockPos().below();
                player.setPos(support.getX() + 0.5, support.getY() + 1.0, support.getZ() - 2.5);
                player.setYRot(0.0F);
                player.setItemInHand(InteractionHand.MAIN_HAND, body);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
                helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player,
                                InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                        "Normal survival BlockItem placement consumes the one saved furnace body");
            }
            SiliconFurnaceBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
            helper.assertTrue(restored != furnace && restored.inspection().formed() && restored.progress() == progress
                            && energy(helper).getEnergyStored() == storedFe
                            && ItemStack.matches(items(helper).getStackInSlot(0), packet(MaterialCatalog.QUARTZ, 600_000_000_000L))
                            && ItemStack.matches(items(helper).getStackInSlot(1), packet(CARBON, 240_000_000_000L)),
                    "The normal component-loading path restores the same paid progress, energy, feeds and facing");
            helper.runAfterDelay(410, () -> {
                assertCompleted(helper, restored);
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty")
    public static void actualMassShapedConstructionUsesReviewedBomAndRejectsChangedPlateMass(GameTestHelper helper) {
        List<ItemStack> grid = new ArrayList<>(List.of(new ItemStack(EngineeringItems.IRON_PLATE.get()),
                new ItemStack(ModContent.KILN_BRICKS.get()), new ItemStack(EngineeringItems.IRON_PLATE.get()),
                new ItemStack(Items.IRON_INGOT), new ItemStack(EngineeringItems.COPPER_WIRE.get()),
                new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY, new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY));
        @SuppressWarnings("unchecked") Recipe<CraftingInput> recipe = (Recipe<CraftingInput>) helper.getLevel()
                .getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, "silicon_reduction_furnace")).orElseThrow();
        CraftingInput input = CraftingInput.of(3, 3, grid);
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        MaterialComposition expected = new MaterialComposition(Map.of("iron", 3_492_000_000_000L,
                "copper", 126_000_000_000L, "aluminium", 216_000_000_000L,
                "silicon", 980_000_000_000L, "oxygen", 1_312_000_000_000L));
        helper.assertTrue(recipe.matches(input, helper.getLevel()) && result.is(SiliconContent.FURNACE.get().asItem())
                        && result.getCount() == 1 && MaterialProfiles.require(result).equals(expected),
                "The loaded crafting recipe consumes two iron plates, three ingots, copper wire and kiln brick at their reviewed masses");
        MaterialStackData.set(grid.get(0), MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("iron", 1L)));
        CraftingInput altered = CraftingInput.of(3, 3, grid);
        helper.assertTrue(!recipe.matches(altered, helper.getLevel())
                        && recipe.assemble(altered, helper.getLevel().registryAccess()).isEmpty(),
                "Matching item IDs cannot make a furnace from a plate whose component carries the wrong mass");
        helper.succeed();
    }

    static SiliconFurnaceBlockEntity build(GameTestHelper helper, Direction front) {
        // Build actual world cells independently of SiliconFurnaceStructure.pattern().
        for (int up = -1; up <= 1; up++) {
            for (int depth = 0; depth <= 2; depth++) {
                for (int right = -1; right <= 1; right++) {
                    Block block = up == 0 && depth == 0 && right == 0 ? SiliconContent.FURNACE.get()
                            : up == 0 && depth == 1 && right == 0 ? Blocks.AIR
                            : up == 1 && depth == 1 && right == 0 ? ChemistryContent.LIME_KILN_GAS_HOOD.get()
                            : MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get();
                    var state = block.defaultBlockState();
                    if (block == SiliconContent.FURNACE.get()) state = state.setValue(SiliconFurnaceBlock.FACING, front);
                    helper.setBlock(local(front, right, up, depth), state);
                }
            }
        }
        SiliconFurnaceBlockEntity furnace = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
        helper.assertTrue(furnace != null && furnace.inspection().formed(),
                "The actual controller must recognize its 24 rated hot-face blocks, hood and reaction cavity");
        return furnace;
    }

    private static BlockPos local(Direction front, int right, int up, int depth) {
        return POS.relative(front.getClockWise(), right).above(up).relative(front.getOpposite(), depth);
    }

    private static void feed(GameTestHelper helper, SiliconFurnaceBlockEntity furnace) {
        insert(helper, items(helper), 0, packet(MaterialCatalog.QUARTZ, 600_000_000_000L));
        insert(helper, items(helper), 1, packet(CARBON, 240_000_000_000L));
        helper.assertTrue(furnace.progress() == 0, "Inserting feed alone never supplies electric process work");
    }

    private static void insert(GameTestHelper helper, IItemHandler inventory, int slot, ItemStack stack) {
        helper.assertTrue(inventory != null && inventory.insertItem(slot, stack.copy(), true).isEmpty()
                        && inventory.getStackInSlot(slot).isEmpty(), "Simulated feed insertion must not mutate the machine");
        helper.assertTrue(inventory.insertItem(slot, stack.copy(), false).isEmpty(), "Canonical process feed must enter the real inventory");
    }

    private static IItemHandler items(GameTestHelper helper) {
        IItemHandler items = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(POS), Direction.UP);
        helper.assertTrue(items != null && items.getSlots() == 8, "The registered controller exposes two feed and six product slots");
        return items;
    }

    private static IEnergyStorage energy(GameTestHelper helper) {
        IEnergyStorage energy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(POS), Direction.NORTH);
        helper.assertTrue(energy != null && energy.getMaxEnergyStored() == 32_000,
                "The registered furnace has its actual bounded FE buffer");
        return energy;
    }

    private static void charge(GameTestHelper helper, IEnergyStorage energy, int amount) {
        int initial = energy.getEnergyStored();
        int remaining = amount;
        while (remaining > 0) {
            int received = energy.receiveEnergy(remaining, false);
            helper.assertTrue(received > 0 && received <= 512 && received <= remaining,
                    "Every real FE transfer respects the controller's receive limit");
            remaining -= received;
        }
        helper.assertTrue(energy.getEnergyStored() == initial + amount, "Received FE is stored exactly once");
    }

    private static SiliconFurnaceBlockEntity reload(GameTestHelper helper, SiliconFurnaceBlockEntity original) {
        CompoundTag saved = original.saveWithFullMetadata();
        return reloadSavedTag(helper, original, saved);
    }

    private static SiliconFurnaceBlockEntity reloadSavedTag(GameTestHelper helper, SiliconFurnaceBlockEntity original,
                                                            CompoundTag saved) {
        BlockEntity decoded = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
        helper.assertTrue(decoded instanceof SiliconFurnaceBlockEntity, "The real full-metadata save must decode as the registered furnace");
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(decoded);
        SiliconFurnaceBlockEntity restored = (SiliconFurnaceBlockEntity) decoded;
        helper.assertTrue(!restored.quarantined() && restored.inspection().formed(), "Valid saves restore a live formed machine");
        return restored;
    }

    private static void assertCompleted(GameTestHelper helper, SiliconFurnaceBlockEntity furnace) {
        MaterialLedger expected = ledger(SILICON, 280_000_000_000L)
                .plus(ledger(SiliconContent.CARBON_MONOXIDE, 560_000_000_000L));
        helper.assertTrue(furnace.progress() == 0 && energy(helper).getEnergyStored() == 0
                        && items(helper).getStackInSlot(0).isEmpty() && items(helper).getStackInSlot(1).isEmpty()
                        && sumOutputs(items(helper)).equals(expected),
                "One real 400 tick batch spends exactly 12,800 FE and atomically yields all 280 kg Si and 560 kg captured CO");
        helper.assertTrue(expected.elementalComposition().equals(ledger(MaterialCatalog.QUARTZ, 600_000_000_000L)
                        .plus(ledger(CARBON, 240_000_000_000L)).elementalComposition()),
                "The real machine's complete solid/gas product inventory reconstructs all input elements and mass");
    }

    private static ItemStack packet(MaterialIdentity identity, long mass) {
        return ImpurityMaterials.create(ledger(identity, mass));
    }

    private static MaterialLedger ledger(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }

    private static MaterialLedger sum(List<ItemStack> stacks) {
        MaterialLedger result = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) result = result.plus(MaterialStackPacking.readCanonicalStack(stack));
        return result;
    }

    private static MaterialLedger sumOutputs(IItemHandler inventory) {
        List<ItemStack> products = new ArrayList<>();
        for (int slot = 2; slot < 8; slot++) if (!inventory.getStackInSlot(slot).isEmpty()) products.add(inventory.getStackInSlot(slot));
        return sum(products);
    }
}
