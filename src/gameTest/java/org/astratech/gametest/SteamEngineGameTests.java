package org.astratech.gametest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import org.astratech.material.MaterialStackData;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.steampower.SteamEngineBlock;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.material.MassShapedRecipe;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Independent world tests: actual combustion, source payments, finite steam and exact recovered matter. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamEngineGameTests {
    private static final BlockPos ENGINE = new BlockPos(1, 2, 3);
    private static final BlockPos SHAFT = ENGINE.east();
    private static final BlockPos GENERATOR = ENGINE.east(2);
    private static final BlockPos LOAD = ENGINE.east(3);
    private static final int FUEL = 0, WATER = 1, FLUE = 2, ASH = 3, CONDENSATE = 4;
    private static final long FUEL_PER_CHARGE = 2_176_000L, WATER_PER_CHARGE = 7_200_000L;
    private static final Logger LOGGER = LoggerFactory.getLogger(SteamEngineGameTests.class);

    private SteamEngineGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 90)
    public static void actualElectricalPreviewRemovingOrReloadingSourceCannotCreditAnUnpaidGenerator(GameTestHelper helper) {
        SteamEngineBlockEntity original = engine(helper);
        feedCharges(helper, original, 1);
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(original.storedWork() == 4, "The removal callback starts from four genuinely burned work units");
            NativePowerBlockEntity generator = generatorLine(helper, true);
            NativePowerBlockEntity shaft = org.astratech.gametest.TestStackData.getBlockEntity(helper, SHAFT);
            int shaftAllowance = shaft.remainingWorkOutput();
            CompoundTag before = save(helper, original).getCompound("SteamEngineState");
            AABB dropArea = new AABB(original.getBlockPos()).inflate(0.7);
            CallbackSink destructive = new CallbackSink(() -> helper.assertTrue(
                    helper.getLevel().destroyBlock(original.getBlockPos(), true),
                    "The actual FE simulation callback destroys the installed source through the real world path"));
            SinkKey key = installSink(helper, destructive);
            try {
                NativePowerNetwork.Result result = NativePowerNetwork.offer(original, 4, false);
                List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, dropArea);
                helper.assertTrue(destructive.fired && result.accepted() == 0 && generator.storedWork() == 0
                                && generator.storedEnergy() == 0 && destructive.stored == 0
                                && shaft.remainingWorkOutput() == shaftAllowance,
                        "Destroying the source inside the real FE preview aborts generator credit and every shaft debit");
                helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(LowPressureSteamEngineContent.ENGINE_ITEM.get()),
                        "The callback releases exactly one physical engine body");
                ItemStack body = drops.get(0).getItem();
                helper.assertTrue(TestStackData.hasBlockEntityData(body)
                                && TestStackData.blockEntityData(body).getCompound("SteamEngineState").equals(before)
                                && TestStackData.blockEntityData(body).getCompound("SteamEngineState").getInt("WorkReserve") == 4,
                        "All four paid units remain exclusively in the single dropped body, with unchanged water and heat");
                drops.get(0).discard();
            } finally {
                removeSink(helper, key);
            }

            SteamEngineBlockEntity reloadedSource = engine(helper);
            feedCharges(helper, reloadedSource, 1);
            helper.runAfterDelay(25, () -> {
                helper.assertTrue(reloadedSource.storedWork() == 4 && generator.storedWork() == 0,
                        "A second actual firing supplies the independent source-reload callback without fabricated work");
                IItemHandler oldLease = items(helper, ENGINE);
                SteamEngineBlockEntity[] replacement = {null};
                CallbackSink reloading = new CallbackSink(() -> {
                    replacement[0] = reload(helper, reloadedSource, save(helper, reloadedSource));
                    helper.assertTrue(!reloadedSource.operational() && oldLease.extractItem(FLUE, 1, false).isEmpty(),
                            "Reload inside the actual FE preview invalidates the retained source and inventory lease immediately");
                });
                SinkKey secondKey = installSink(helper, reloading);
                boolean settlementScheduled = false;
                try {
                    NativePowerNetwork.Result aborted = NativePowerNetwork.offer(reloadedSource, 4, false);
                    helper.assertTrue(reloading.fired && replacement[0] != null && aborted.accepted() == 0
                                    && replacement[0].storedWork() == 4 && generator.storedWork() == 0 && reloading.stored == 0
                                    && NativePowerNetwork.offer(reloadedSource, 4, false).accepted() == 0,
                            "The old in-flight route cannot credit the generator after same-position source replacement");
                    helper.assertTrue(NativePowerNetwork.offer(replacement[0], 4, false).accepted() == 1
                                    && replacement[0].storedWork() == 3 && generator.storedWork() == 1,
                            "A fresh route from the actual replacement source can pay exactly one genuine work unit");
                    helper.setBlock(SHAFT, Blocks.AIR);
                    assertEnergy(helper, replacement[0], 1, 1, false);
                    helper.runAfterDelay(1, () -> {
                        try {
                            NativePowerBlockEntity.serverTick(helper.getLevel(), generator.getBlockPos(), generator.getBlockState(), generator);
                            helper.assertTrue(reloading.stored == 12 && generator.storedWork() == 0
                                            && replacement[0].storedWork() == 3,
                                    "On the next real tick only the newly paid unit converts to twelve FE, with the source disconnected");
                            assertEnergy(helper, replacement[0], 1, 1, false);
                        } finally {
                            removeSink(helper, secondKey);
                        }
                        helper.succeed();
                    });
                    settlementScheduled = true;
                } finally {
                    if (!settlementScheduled) removeSink(helper, secondKey);
                }
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 500)
    public static void actualSpringPurificationAndNineSteamChargesFormRealCopperPlates(GameTestHelper helper) {
        int[] setupInvocations = {0};
        int[] manualWorkCallbacks = {0};
        BlockPos springPos = new BlockPos(1, 2, 1);
        BlockPos purifierPos = new BlockPos(3, 2, 1);
        helper.setBlock(springPos, WaterPurificationContent.MINERAL_SPRING.get());
        MineralSpringBlockEntity spring = org.astratech.gametest.TestStackData.getBlockEntity(helper, springPos);
        ItemStack naturalPacket = items(helper, springPos).extractItem(0, 1, false);
        NaturalWaterBatch sample = WaterBatchPackets.require(naturalPacket);
        helper.setBlock(purifierPos, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        WaterPurificationBlockEntity purifier = org.astratech.gametest.TestStackData.getBlockEntity(helper, purifierPos);
        helper.assertTrue(purifier.itemHandler().insertItem(0, naturalPacket, false).isEmpty(),
                "The finite spring's actual provenance packet enters the real purifier");
        for (int work = 0; work < 20; work++) {
            helper.runAfterDelay(1L + work * WaterPurificationBlockEntity.WORK_INTERVAL,
                    () -> {
                        manualWorkCallbacks[0]++;
                        manualPurification(helper, purifier);
                    });
        }
        helper.runAfterDelay(82, () -> {
            setupInvocations[0]++;
            ItemStack distillate = purifier.itemHandler().extractItem(WaterPurificationBlockEntity.DISTILLATE, 1, false);
            MaterialLedger pure = ImpurityMaterials.requireContents(distillate);
            List<ItemStack> purificationOutputs = new ArrayList<>(List.of(distillate));
            for (int slot = WaterPurificationBlockEntity.SALT; slot <= WaterPurificationBlockEntity.RESIDUAL; slot++) {
                ItemStack output = purifier.itemHandler().extractItem(slot, 1, false);
                if (!output.isEmpty()) purificationOutputs.add(output);
            }
            assertMatter(helper, sample.inputLedger(), ledger(purificationOutputs));
            MaterialLedger.Partition split = pure.partition(9 * WATER_PER_CHARGE);
            List<MaterialLedger> expectedCondensate = new ArrayList<>();
            MaterialLedger remainingWater = split.portion();
            for (int charge = 0; charge < 9; charge++) {
                MaterialLedger.Partition chargeSplit = remainingWater.partition(WATER_PER_CHARGE);
                expectedCondensate.add(chargeSplit.portion());
                remainingWater = chargeSplit.remainder();
            }
            helper.assertTrue(remainingWater.equals(MaterialLedger.EMPTY),
                    "Nine sequential exact doses exhaust the supplied water without an unaccounted tail");
            ItemStack steamWater = ImpurityMaterials.create(split.portion());
            ItemStack unusedDistillate = ImpurityMaterials.create(split.remainder());
            distillate.shrink(1);
            SteamEngineBlockEntity engine = engine(helper);
            NativePowerBlockEntity generator = generatorLine(helper, true);
            FormingBlockEntity press = press(helper);
            feed(helper, engine, new ItemStack(Items.CHARCOAL), steamWater);
            List<ItemStack> recovered = new ArrayList<>();
            DrainTrace trace = new DrainTrace(helper.getLevel().getGameTime());
            helper.startSequence().thenExecuteFor(300, () -> trace.drain(helper, engine, press, recovered)).thenExecute(() -> {
                trace.drain(helper, engine, press, recovered);
                ItemStack product = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
                String evidence = "setupInvocations=" + setupInvocations[0] + ", manualWorkCallbacks=" + manualWorkCallbacks[0]
                        + ", " + trace.describe(helper)
                        + ", springRemaining=" + spring.remainingMillibuckets()
                        + ", purifierInput=" + purifier.inputMillibuckets() + ", purifierProgress=" + purifier.progress()
                        + ", purifierFE=" + purifier.energyStorage().getEnergyStored() + ", purifierStatus=" + purifier.status()
                        + ", pressProduct=" + product + ", pressInput=" + press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT)
                        + ", pressProgress=" + press.progress() + ", pressFE=" + press.energyStorage().getEnergyStored()
                        + ", pressRecipe=" + press.selectedRecipeId()
                        + ", pressInstalled=" + (helper.getLevel().getBlockEntity(press.getBlockPos()) == press)
                        + ", generatorWork=" + generator.storedWork() + ", generatorFE=" + generator.storedEnergy()
                        + ", engineProgress=" + engine.progress() + ", engineWork=" + engine.storedWork()
                        + ", engineOperational=" + engine.operational() + ", engineQuarantined=" + engine.quarantined()
                        + ", engineChemical=" + engine.chemicalHeatMilliJoules() + ", engineShaft=" + engine.shaftWorkMilliJoules()
                        + ", engineRejected=" + engine.rejectedHeatMilliJoules()
                        + ", engineAir=" + engine.importedAirLedger().totalMicrograms()
                        + ", engineInternalWater=" + engine.internalWaterLedger().totalMicrograms()
                        + ", engineSlots=" + inventoryDiagnostic(engine);
                LOGGER.info("Steam forming chain evidence: {}", evidence);
                String brief = "setup=" + setupInvocations[0] + ", manual=" + manualWorkCallbacks[0]
                        + ", drained=" + recovered.size() + ", pressProgress=" + press.progress()
                        + ", pressFE=" + press.energyStorage().getEnergyStored() + ", engineProgress=" + engine.progress()
                        + ", engineWork=" + engine.storedWork() + ", chemical=" + engine.chemicalHeatMilliJoules()
                        + "; full evidence in server log";
                helper.assertTrue(spring.remainingMillibuckets() == 63_000 && purifier.inputMillibuckets() == 0
                                && product.is(EngineeringItems.COPPER_PLATE.get()) && product.getCount() == 2
                                && press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty(),
                        "Nine real steam charges complete the copper plate batch: " + brief);
                helper.assertTrue(engine.storedWork() == 0 && engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                                && generator.storedWork() == 0 && generator.storedEnergy() == 0
                                && press.progress() == 0 && press.energyStorage().getEnergyStored() == 32,
                        "Thirty-six paid units yield 432 FE: 400 consumed plus 32 recoverable: " + brief);
                assertEnergy(helper, engine, 9, 36, true);
                MaterialLedger charcoal = MaterialProfiles.refiningLedger(new ItemStack(Items.CHARCOAL)).orElseThrow();
                MaterialLedger allInput = charcoal.plus(pure).plus(engine.importedAirLedger());
                MaterialLedger allOutput = ledger(recovered).plus(inventoryLedger(engine)).plus(stackLedger(unusedDistillate));
                assertMatter(helper, allInput, allOutput);
                helper.assertTrue(trace.condensateBatches.size() == 9,
                        "Nine completed charges return exactly nine physical condensate packets");
                MaterialLedger allCondensate = MaterialLedger.EMPTY;
                for (int charge = 0; charge < 9; charge++) {
                    MaterialLedger actual = trace.condensateBatches.get(charge);
                    helper.assertTrue(actual.equals(expectedCondensate.get(charge))
                                    && actual.totalMicrograms() == WATER_PER_CHARGE
                                    && actual.amountsMicrograms().keySet().stream()
                                            .allMatch(lot -> lot.identity().equals(MaterialCatalog.WATER)),
                            "Condensate " + (charge + 1) + " preserves its complete sequentially partitioned input water ledger");
                    allCondensate = allCondensate.plus(actual);
                }
                assertMatter(helper, split.portion(), allCondensate);
                helper.assertTrue(engine.items().getStackInSlot(WATER).isEmpty()
                                && engine.internalWaterLedger().equals(MaterialLedger.EMPTY),
                        "The completed nine-charge chain leaves no supplied water in the feed or internal charge");
            }).thenSucceed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 50)
    public static void wholeVanillaCharcoalLeavesExactTailAndOnePaidFourWorkCharge(GameTestHelper helper) {
        SteamEngineBlockEntity engine = engine(helper);
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        MaterialLedger whole = MaterialProfiles.refiningLedger(charcoal).orElseThrow();
        MaterialLedger water = matter(MaterialCatalog.WATER, WATER_PER_CHARGE);
        feed(helper, engine, charcoal, ImpurityMaterials.create(water));
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(engine.progress() == 0 && engine.storedWork() == 4
                            && engine.internalWaterLedger().equals(water),
                    "Twenty actual heating ticks fund four finite shaft units while the original water remains internal");
            MaterialLedger tail = stackLedger(engine.items().getStackInSlot(FUEL));
            helper.assertTrue(tail.totalMicrograms() == 408_000_000_000L - FUEL_PER_CHARGE
                            && engine.items().getStackInSlot(WATER).isEmpty(),
                    "A whole calibrated 408 kg charcoal item is split into the consumed charge and its exact packet tail");
            helper.assertTrue(engine.importedAirLedger().elementalComposition().equals(new MaterialComposition(
                            Map.of("oxygen", 5_376_000L, "nitrogen", 17_696_000L)))
                            && stackLedger(engine.items().getStackInSlot(FLUE)).totalMicrograms() == 25_088_000L
                            && stackLedger(engine.items().getStackInSlot(ASH)).totalMicrograms() == 160_000L,
                    "The recorded ambient input supplies O2 and unchanged N2; carbon leaves with N2 as mixed flue and SiO2 as ash");
            assertMatter(helper, whole.plus(water).plus(engine.importedAirLedger()),
                    inventoryLedger(engine).plus(engine.internalWaterLedger()));
            assertEnergy(helper, engine, 1, 0, false);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void fourActuallyAcceptedShaftUnitsProduceOnlyFortyEightFeAndOriginalCondensate(GameTestHelper helper) {
        SteamEngineBlockEntity engine = engine(helper);
        NativePowerBlockEntity generator = generatorLine(helper, true);
        FormingBlockEntity press = press(helper, true);
        MaterialLedger water = matter(MaterialCatalog.WATER, WATER_PER_CHARGE);
        feedCharges(helper, engine, 1);
        helper.runAfterDelay(35, () -> {
            helper.assertTrue(press.energyStorage().getEnergyStored() == 48 && press.progress() == 0
                            && press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).getCount() == 1
                            && press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).getCount() == 64
                            && generator.storedEnergy() == 0 && generator.storedWork() == 0
                            && engine.storedWork() == 0 && engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                            && stackLedger(engine.items().getStackInSlot(CONDENSATE)).equals(water),
                    "Four paid units emit 48 FE into the real blocked press without consuming its ingot or advancing its process");
            assertEnergy(helper, engine, 1, 4, true);
            assertMatter(helper, matter(MaterialCatalog.CHARCOAL_MIX, FUEL_PER_CHARGE).plus(water)
                    .plus(engine.importedAirLedger()), inventoryLedger(engine));
            SteamEngineBlockEntity restored = reload(helper, engine, save(helper, engine));
            restored.processTick();
            restored.processTick();
            helper.assertTrue(press.energyStorage().getEnergyStored() == 48 && restored.storedWork() == 0
                            && stackLedger(restored.items().getStackInSlot(CONDENSATE)).equals(water),
                    "Repeated committed tickers and reloads cannot mint FE or a second condensate packet");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void previewsSameTickReloadAndDetachedLeasesCannotDuplicateARealPayment(GameTestHelper helper) {
        SteamEngineBlockEntity original = engine(helper);
        feedCharges(helper, original, 1);
        helper.runAfterDelay(25, () -> {
            NativePowerBlockEntity generator = generatorLine(helper, true);
            NativePowerBlockEntity shaft = org.astratech.gametest.TestStackData.getBlockEntity(helper, SHAFT);
            NativePowerBlockEntity buffer = nativeMachine(helper, LOAD, NativePowerContent.POWER_BUFFER.get(), Direction.EAST);
            List<CompoundTag> before = snapshots(helper, original, shaft, generator, buffer);
            for (int repeat = 0; repeat < 12; repeat++) {
                helper.assertTrue(NativePowerNetwork.offer(original, 4, true).accepted() == 1,
                        "Every preview sees one unpaid per-tick opportunity without reserving it");
            }
            helper.assertTrue(before.equals(snapshots(helper, original, shaft, generator, buffer)),
                    "Previews preserve every inventory, heat ledger, timestamp, rotation and downstream reserve");
            helper.assertTrue(NativePowerNetwork.offer(original, 4, false).accepted() == 1
                            && original.storedWork() == 3 && generator.storedWork() == 1
                            && NativePowerNetwork.offer(original, 4, false).accepted() == 0,
                    "Execution pays exactly one accepted shaft unit and spends the shared tick allowance");
            IItemHandler oldLease = items(helper, ENGINE);
            SteamEngineBlockEntity restored = reload(helper, original, save(helper, original));
            reload(helper, shaft, save(helper, shaft));
            reload(helper, generator, save(helper, generator));
            helper.assertTrue(NativePowerNetwork.offer(restored, 4, false).accepted() == 0
                            && NativePowerNetwork.offer(original, 4, false).accepted() == 0
                            && oldLease.extractItem(FLUE, 1, false).isEmpty(),
                    "Same-tick reload cannot replay payment; a captured old inventory lease and detached source are inert");
            helper.setBlock(SHAFT, Blocks.AIR);
            for (int step = 1; step <= 3; step++) {
                final boolean last = step == 3;
                helper.runAfterDelay(step, () -> {
                    nativeMachine(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
                    helper.assertTrue(NativePowerNetwork.offer(restored, 4, false).accepted() == 1,
                            "Each later logical tick pays exactly one of the three remaining funded units");
                    helper.setBlock(SHAFT, Blocks.AIR);
                    if (last) {
                        helper.assertTrue(restored.storedWork() == 0
                                        && restored.internalWaterLedger().equals(matter(MaterialCatalog.WATER, WATER_PER_CHARGE))
                                        && restored.items().getStackInSlot(CONDENSATE).isEmpty(),
                                "The final accepted payment retains the entire original water internally until a later tick");
                        restored.processTick();
                        helper.assertTrue(restored.items().getStackInSlot(CONDENSATE).isEmpty(),
                                "Even an explicit ticker after the final payment cannot condense water in its commit tick");
                    }
                });
            }
            helper.runAfterDelay(10, () -> {
                helper.assertTrue(buffer.storedEnergy() == 48 && restored.storedWork() == 0,
                        "The three remaining actual work units complete exactly once after the restored tick boundary");
                assertEnergy(helper, restored, 1, 4, true);
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 180)
    public static void reversedShaftAndMissingElectricalDemandSpendNoSteamBeforeFiniteCondensation(GameTestHelper helper) {
        SteamEngineBlockEntity engine = engine(helper);
        generatorLine(helper, false);
        feedCharges(helper, engine, 1);
        helper.runAfterDelay(28, () -> {
            helper.assertTrue(engine.storedWork() == 4 && engine.shaftWorkMilliJoules() == 0,
                    "A reversed real shaft cannot debit funded steam even when the generator exists");
            nativeMachine(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
            helper.assertTrue(NativePowerNetwork.offer(engine, 4, false).accepted() == 0 && engine.storedWork() == 4,
                    "A generator with no electrical consumer presents no real work demand");
            helper.runAfterDelay(110, () -> {
                helper.assertTrue(engine.storedWork() == 0 && engine.shaftWorkMilliJoules() == 0
                                && engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                                && stackLedger(engine.items().getStackInSlot(CONDENSATE))
                                        .equals(matter(MaterialCatalog.WATER, WATER_PER_CHARGE)),
                        "A charge expires in finite world time, rejects its unused heat and returns water without creating shaft work");
                assertEnergy(helper, engine, 1, 0, true);
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void unloadedPaidChargeOnlyCondensesAfterItsDeadlineWithoutOfflineWork(GameTestHelper helper) {
        SteamEngineBlockEntity engine = engine(helper);
        feedCharges(helper, engine, 1);
        helper.runAfterDelay(25, () -> {
            CompoundTag paid = save(helper, engine);
            helper.assertTrue(engine.storedWork() == 4, "The saved body contains a genuinely burned finite steam charge");
            helper.getLevel().removeBlockEntity(engine.getBlockPos());
            helper.runAfterDelay(110, () -> {
                SteamEngineBlockEntity restored = reload(helper, engine, paid);
                NativePowerBlockEntity generator = generatorLine(helper, true);
                NativePowerBlockEntity buffer = nativeMachine(helper, LOAD, NativePowerContent.POWER_BUFFER.get(), Direction.EAST);
                helper.assertTrue(NativePowerNetwork.offer(restored, 4, true).accepted() == 0
                                && NativePowerNetwork.offer(restored, 4, false).accepted() == 0,
                        "An expired saved charge cannot be spent in the load-to-first-ticker window");
                restored.processTick();
                helper.assertTrue(restored.storedWork() == 0 && restored.internalWaterLedger().equals(MaterialLedger.EMPTY)
                                && stackLedger(restored.items().getStackInSlot(CONDENSATE))
                                        .equals(matter(MaterialCatalog.WATER, WATER_PER_CHARGE))
                                && generator.storedWork() == 0 && buffer.storedEnergy() == 0,
                        "Reattachment condenses only the saved water, without simulating unloaded firing or work");
                assertEnergy(helper, restored, 1, 0, true);
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void realFlueAshAndCondensateBackpressurePreflightsTheWholeNextCharge(GameTestHelper helper) {
        SteamEngineBlockEntity engine = engine(helper);
        generatorLine(helper, true);
        nativeMachine(helper, LOAD, NativePowerContent.POWER_BUFFER.get(), Direction.EAST);
        feedCharges(helper, engine, 2);
        helper.runAfterDelay(35, () -> {
            MaterialLedger oneFuel = matter(MaterialCatalog.CHARCOAL_MIX, FUEL_PER_CHARGE);
            MaterialLedger oneWater = matter(MaterialCatalog.WATER, WATER_PER_CHARGE);
            helper.assertTrue(engine.storedWork() == 0 && engine.progress() == 0
                            && stackLedger(engine.items().getStackInSlot(FUEL)).equals(oneFuel)
                            && stackLedger(engine.items().getStackInSlot(WATER)).equals(oneWater),
                    "The first real charge fills all three one-packet outlets and leaves the second charge unpaid");
            engine.processTick();
            helper.assertTrue(engine.progress() == 0 && engine.chemicalHeatMilliJoules() == 66_124_800L,
                    "A blocked complete product set cannot heat or consume a second charge");
            engine.items().extractItem(FLUE, 1, false);
            helper.runAfterDelay(22, () -> {
                helper.assertTrue(engine.progress() == 0 && stackLedger(engine.items().getStackInSlot(FUEL)).equals(oneFuel),
                        "Clearing flue alone cannot bypass ash and condensate backpressure");
                engine.items().extractItem(ASH, 1, false);
                helper.runAfterDelay(22, () -> {
                    helper.assertTrue(engine.progress() == 0 && stackLedger(engine.items().getStackInSlot(WATER)).equals(oneWater),
                            "A full condensate outlet independently prevents another charge and source payment");
                    engine.items().extractItem(CONDENSATE, 1, false);
                    helper.runAfterDelay(30, () -> {
                        helper.assertTrue(engine.items().getStackInSlot(FUEL).isEmpty()
                                        && engine.items().getStackInSlot(WATER).isEmpty()
                                        && engine.chemicalHeatMilliJoules() == 132_249_600L,
                                "Only clearing the entire actual product set allows the next twenty-tick paid firing");
                        helper.succeed();
                    });
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 60)
    public static void itemLeasesRejectStackedPacketsAndRepeatedTickerCallsCannotAccelerateHeating(GameTestHelper helper) {
        SteamEngineBlockEntity engine = engine(helper);
        IItemHandler lease = items(helper, ENGINE);
        ItemStack fuel = packet(MaterialCatalog.CHARCOAL_MIX, FUEL_PER_CHARGE);
        ItemStack water = packet(MaterialCatalog.WATER, WATER_PER_CHARGE);
        for (int slot = 0; slot < 5; slot++) helper.assertTrue(lease.getSlotLimit(slot) == 1,
                "Each physical input and product owns at most one canonical packet");
        ItemStack stacked = fuel.copyWithCount(2);
        helper.assertTrue(ItemStack.matches(lease.insertItem(FUEL, stacked, false), stacked)
                        && !lease.isItemValid(FUEL, stacked) && lease.getStackInSlot(FUEL).isEmpty()
                        && !lease.insertItem(FLUE, water, false).isEmpty()
                        && !lease.insertItem(WATER, new ItemStack(Items.WATER_BUCKET), false).isEmpty(),
                "Stacked ledger packets, product insertion and an unmodelled bucket cannot become boiler inputs");
        ItemStack heldCharcoal = new ItemStack(Items.CHARCOAL, 64);
        ItemStack remainingCharcoal = lease.insertItem(FUEL, heldCharcoal, false);
        helper.assertTrue(remainingCharcoal.is(Items.CHARCOAL) && remainingCharcoal.getCount() == 63
                        && lease.getStackInSlot(FUEL).is(Items.CHARCOAL) && lease.getStackInSlot(FUEL).getCount() == 1
                        && lease.insertItem(WATER, water, false).isEmpty(),
                "A real held stack of sixty-four ordinary charcoal items inserts one and returns the other sixty-three");
        engine.processTick();
        CompoundTag once = save(helper, engine);
        for (int repeat = 0; repeat < 20; repeat++) engine.processTick();
        helper.assertTrue(save(helper, engine).equals(once) && engine.progress() <= 1 && engine.storedWork() == 0,
                "Repeated ticker calls in one actual tick neither accelerate heating nor debit the fuel twice");
        helper.assertTrue(org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, engine.getBlockPos(), Direction.WEST) == null
                        && !engine.getCapability(ForgeCapabilities.FLUID_HANDLER, Direction.WEST).isPresent(),
                "The boiler exposes its exact packet inventory and mechanical source without a hidden FE or fluid reserve");
        BlockPos remotePos = engine.getBlockPos().offset(1_048_576, 0, -1_048_576);
        int loadedChunks = helper.getLevel().getChunkSource().getLoadedChunksCount();
        SteamEngineBlockEntity remote = new SteamEngineBlockEntity(remotePos, engine.getBlockState());
        remote.setLevel(helper.getLevel());
        remote.processTick();
        helper.assertTrue(!helper.getLevel().hasChunkAt(remotePos) && !remote.operational()
                        && NativePowerNetwork.offer(remote, 1, false).accepted() == 0
                        && loadedChunks == helper.getLevel().getChunkSource().getLoadedChunksCount(),
                "An unattached remote source reference cannot request chunk loads or acquire work");
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(engine.storedWork() == 4 && engine.chemicalHeatMilliJoules() == 66_124_800L,
                    "Twenty distinct real heating ticks, rather than repeated calls, fund one charge");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void typedBadAndInitiallyDetachedFutureStateStayOpaqueAndInert(GameTestHelper helper) {
        SteamEngineBlockEntity original = engine(helper);
        feedCharges(helper, original, 1);
        CompoundTag future = save(helper, original);
        CompoundTag raw = future.getCompound("SteamEngineState");
        raw.putLong("LastProcessTick", helper.getLevel().getGameTime() + 1_000_000L);
        BlockEntity decoded = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), future);
        helper.assertTrue(decoded instanceof SteamEngineBlockEntity && decoded.getLevel() == null,
                "The corrupt-clock fixture follows actual loadStatic before a level exists; it is not proof of funded work");
        SteamEngineBlockEntity loaded = attach(helper, original, decoded);
        loaded.onLoad();
        loaded.processTick();
        helper.assertTrue(loaded.quarantined() && loaded.availableWork() == 0
                        && save(helper, loaded).get("SteamEngineState").equals(raw),
                "Attaching a future-clock body quarantines its complete original payload without importing air or heat");
        CompoundTag bad = save(helper, loaded);
        CompoundTag badRaw = bad.getCompound("SteamEngineState");
        badRaw.putString("WorkReserve", "not_paid_work");
        badRaw.putString("UnknownField", "keep_original");
        loaded.loadCustomOnly(bad, helper.getLevel().registryAccess());
        loaded.processTick();
        helper.assertTrue(loaded.quarantined() && loaded.availableWork() == 0
                        && save(helper, loaded).get("SteamEngineState").equals(badRaw)
                        && loaded.items().extractItem(FUEL, 1, false).isEmpty(),
                "Wrong typed and unknown saved fields remain opaque and cannot leak a usable partial machine");
        CompoundTag overpaid = future.copy();
        CompoundTag overpaidRaw = overpaid.getCompound("SteamEngineState");
        long now = helper.getLevel().getGameTime();
        overpaidRaw.putLong("LastProcessTick", now);
        overpaidRaw.putLong("LastOutputTick", now);
        overpaidRaw.putLong("ChemicalHeat", 66_124_800L);
        overpaidRaw.putLong("ShaftEnergy", 14_000_000L);
        overpaidRaw.putLong("RejectedHeat", 52_124_800L);
        MaterialLedger oneAir = matter(MaterialDefinitions.pureElement("oxygen"), 5_376_000L)
                .plus(matter(MaterialDefinitions.pureElement("nitrogen"), 17_696_000L));
        overpaidRaw.put("ImportedAir", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, oneAir).result().orElseThrow());
        loaded.loadCustomOnly(overpaid, helper.getLevel().registryAccess());
        loaded.processTick();
        helper.assertTrue(loaded.quarantined() && loaded.availableWork() == 0
                        && save(helper, loaded).get("SteamEngineState").equals(overpaidRaw),
                "A fabricated heat-balanced save claiming one burned charge but one hundred shaft strokes stays opaque; heat balance alone cannot authorize work");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 70)
    public static void dismantledPaidBodyRestoresOnceAndLoadedAssemblyChecksItsExactMass(GameTestHelper helper) {
        SteamEngineBlockEntity original = engine(helper);
        feedCharges(helper, original, 1);
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(original.storedWork() == 4, "Only an actual burned charge supplies the dismantled body's reserve");
            CompoundTag before = save(helper, original).getCompound("SteamEngineState");
            AABB area = new AABB(original.getBlockPos()).inflate(0.7);
            helper.assertTrue(Block.getDrops(original.getBlockState(), helper.getLevel(), original.getBlockPos(), original).isEmpty(),
                    "Ordinary loot adds no duplicate engine body or loose inventory");
            helper.getLevel().destroyBlock(original.getBlockPos(), true);
            original.recoverOnRemoval();
            List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
            helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(LowPressureSteamEngineContent.ENGINE_ITEM.get())
                            && drops.get(0).getItem().getCount() == 1,
                    "The actual destruction path releases exactly one physical engine body");
            ItemStack body = drops.get(0).getItem().copy();
            drops.get(0).discard();
            helper.assertTrue(TestStackData.hasBlockEntityData(body)
                            && TestStackData.blockEntityData(body).getCompound("SteamEngineState").equals(before),
                    "That single body owns the exact paid steam, water, fuel tail, products and accumulated heat");
            helper.setBlock(ENGINE.below(), Blocks.STONE);
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                var player = players.create();
                BlockPos support = helper.absolutePos(ENGINE.below());
                player.setPos(support.getX() - 2, support.getY() + 1.1, support.getZ() + 0.5);
                player.setYRot(-90);
                player.setItemInHand(InteractionHand.MAIN_HAND, body);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
                helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player,
                                InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                        "Real survival placement consumes the recovered body once");
            }
            SteamEngineBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, ENGINE);
            helper.assertTrue(restored.storedWork() == 4 && original.availableWork() == 0
                            && restored.internalWaterLedger().equals(matter(MaterialCatalog.WATER, WATER_PER_CHARGE)),
                    "Reassembly preserves the paid charge and invalidates the old source");
            assertAssembly(helper);
            helper.succeed();
        });
    }

    private static void assertAssembly(GameTestHelper helper) {
        var raw = helper.getLevel().getRecipeManager().byKey(id("low_pressure_steam_engine")).orElseThrow();
        helper.assertTrue(raw instanceof MassShapedRecipe, "The engine assembly is the loaded mass-shaped recipe");
        MassShapedRecipe recipe = (MassShapedRecipe) raw;
        List<ItemStack> parts = List.of(SteelForgingContent.FORGED_STEEL_FRAME.toStack(), EngineeringItems.IRON_PLATE.toStack(),
                SteelForgingContent.FORGED_STEEL_FRAME.toStack(), EngineeringItems.COPPER_PLATE.toStack(),
                EngineeringItems.IRON_PLATE.toStack(), EngineeringItems.COPPER_PLATE.toStack(),
                new ItemStack(ModContent.KILN_BRICKS.get()), NativePowerContent.NATIVE_SHAFT.toStack(), new ItemStack(ModContent.KILN_BRICKS.get()));
        CraftingInput input = CraftingInput.of(3, 3, parts);
        ItemStack body = recipe.assemble(input, helper.getLevel().registryAccess());
        MaterialComposition sum = MaterialComposition.ZERO;
        for (ItemStack part : parts) sum = sum.plus(MaterialProfiles.require(part));
        MaterialComposition expected = new MaterialComposition(Map.of("iron", 88_365_500_000L,
                "carbon", 284_000_000L, "copper", 35_280_000_000L, "aluminium", 432_000_000_000L,
                "silicon", 1_960_000_000_000L, "oxygen", 2_624_000_000_000L));
        helper.assertTrue(recipe.matches(input, helper.getLevel()) && body.is(LowPressureSteamEngineContent.ENGINE_ITEM.get())
                        && body.getCount() == 1 && expected.equals(sum) && MaterialProfiles.require(body).equals(sum)
                        && !MaterialProfiles.isRefiningAllowed(body),
                "TIT / PIP / BSB assembles one structural engine with exactly its real component mass");
        MaterialRecipeAudit.auditRecipe(recipe, helper.getLevel().registryAccess());
        List<ItemStack> altered = new ArrayList<>(parts.stream().map(ItemStack::copy).toList());
        MaterialStackData.set(altered.get(0), MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("iron", 1L)));
        CraftingInput bad = CraftingInput.of(3, 3, altered);
        helper.assertTrue(!recipe.matches(bad, helper.getLevel()) && recipe.assemble(bad, helper.getLevel().registryAccess()).isEmpty(),
                "A forged frame with altered mass cannot pass merely by matching its item ID");
    }

    private static SteamEngineBlockEntity engine(GameTestHelper helper) {
        helper.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState().setValue(SteamEngineBlock.FACING, Direction.EAST));
        org.astratech.gametest.TestStackData.buildSteamBoiler(helper, ENGINE, Direction.EAST);
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, ENGINE);
    }

    private static NativePowerBlockEntity generatorLine(GameTestHelper helper, boolean aligned) {
        nativeMachine(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get(), aligned ? Direction.EAST : Direction.WEST);
        return nativeMachine(helper, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get(), Direction.EAST);
    }

    private static NativePowerBlockEntity nativeMachine(GameTestHelper helper, BlockPos pos, Block block, Direction facing) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, facing));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static FormingBlockEntity press(GameTestHelper helper) {
        return press(helper, false);
    }

    private static FormingBlockEntity press(GameTestHelper helper, boolean blocked) {
        helper.setBlock(LOAD, FormingContent.MANUAL_FORMING_PRESS.get());
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, LOAD);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, new ItemStack(Items.COPPER_INGOT), false).isEmpty(),
                "The actual press owns one calibrated copper ingot");
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            player.setPos(press.getBlockPos().getX() + 0.5, press.getBlockPos().getY() + 0.5, press.getBlockPos().getZ() + 0.5);
            FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
            player.containerMenu = menu;
            for (int recipe = 0; recipe < menu.recipes().size(); recipe++) {
                if (menu.recipes().get(recipe).id().equals(id("forming/copper_plate"))) {
                    helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + recipe),
                            "An authenticated server menu selects the real copper plate recipe");
                    if (blocked) menu.getSlot(FormingBlockEntity.OUTPUT).set(new ItemStack(EngineeringItems.COPPER_PLATE.get(), 64));
                    return press;
                }
            }
        }
        throw new IllegalStateException("Missing loaded forming/copper_plate recipe");
    }

    private static void manualPurification(GameTestHelper helper, WaterPurificationBlockEntity purifier) {
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            player.setPos(purifier.getBlockPos().getX() + 0.5, purifier.getBlockPos().getY() + 0.5, purifier.getBlockPos().getZ() + 0.5);
            purifier.manualWork(player);
        }
    }

    private static void feedCharges(GameTestHelper helper, SteamEngineBlockEntity engine, int charges) {
        feed(helper, engine, packet(MaterialCatalog.CHARCOAL_MIX, charges * FUEL_PER_CHARGE),
                packet(MaterialCatalog.WATER, charges * WATER_PER_CHARGE));
    }

    private static void feed(GameTestHelper helper, SteamEngineBlockEntity engine, ItemStack fuel, ItemStack water) {
        helper.assertTrue(fuel.getCount() == 1 && water.getCount() == 1
                        && engine.items().insertItem(FUEL, fuel, false).isEmpty()
                        && engine.items().insertItem(WATER, water, false).isEmpty(),
                "Exactly one real fuel item and one exact pure-water packet enter the placed boiler");
    }

    private static MaterialLedger matter(MaterialIdentity identity, long amount) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, amount), amount);
    }

    private static ItemStack packet(MaterialIdentity identity, long amount) { return ImpurityMaterials.create(matter(identity, amount)); }

    private static MaterialLedger stackLedger(ItemStack stack) {
        if (stack.isEmpty()) return MaterialLedger.EMPTY;
        return ImpurityMaterials.contents(stack).map(contents -> contents.times(stack.getCount()))
                .or(() -> MaterialProfiles.refiningLedger(stack)).orElseThrow();
    }

    private static MaterialLedger ledger(List<ItemStack> stacks) {
        MaterialLedger sum = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) sum = sum.plus(stackLedger(stack));
        return sum;
    }

    private static MaterialLedger inventoryLedger(SteamEngineBlockEntity engine) {
        MaterialLedger sum = MaterialLedger.EMPTY;
        for (int slot = 0; slot < 5; slot++) sum = sum.plus(stackLedger(engine.items().getStackInSlot(slot)));
        return sum;
    }

    private static void drainOutputs(SteamEngineBlockEntity engine, List<ItemStack> recovered) {
        for (int slot = FLUE; slot <= CONDENSATE; slot++) {
            ItemStack output = engine.items().extractItem(slot, 1, false);
            if (!output.isEmpty()) recovered.add(output);
        }
    }

    private static String inventoryDiagnostic(SteamEngineBlockEntity engine) {
        List<String> slots = new ArrayList<>();
        for (int slot = 0; slot < 5; slot++) {
            ItemStack stack = engine.items().getStackInSlot(slot);
            slots.add(slot + ":" + stack + ":mass=" + stackLedger(stack).totalMicrograms());
        }
        return slots.toString();
    }

    private static final class DrainTrace {
        private final long setupTick;
        private long firstTick = Long.MIN_VALUE;
        private long lastTick = Long.MIN_VALUE;
        private long maximumGap;
        private int calls;
        private int duplicateTickCalls;
        private int fluePackets;
        private int ashPackets;
        private int condensatePackets;
        private final List<MaterialLedger> condensateBatches = new ArrayList<>();
        private int maximumPressProgress;
        private long maximumChemicalHeat;

        private DrainTrace(long setupTick) { this.setupTick = setupTick; }

        private void drain(GameTestHelper helper, SteamEngineBlockEntity engine, FormingBlockEntity press, List<ItemStack> recovered) {
            long now = helper.getLevel().getGameTime();
            if (firstTick == Long.MIN_VALUE) firstTick = now;
            if (lastTick == now) duplicateTickCalls++;
            if (lastTick != Long.MIN_VALUE) maximumGap = Math.max(maximumGap, now - lastTick);
            lastTick = now;
            calls++;
            maximumPressProgress = Math.max(maximumPressProgress, press.progress());
            maximumChemicalHeat = Math.max(maximumChemicalHeat, engine.chemicalHeatMilliJoules());
            for (int slot = FLUE; slot <= CONDENSATE; slot++) {
                ItemStack output = engine.items().extractItem(slot, 1, false);
                if (!output.isEmpty()) {
                    recovered.add(output);
                    if (slot == FLUE) fluePackets++;
                    else if (slot == ASH) ashPackets++;
                    else {
                        condensatePackets++;
                        condensateBatches.add(stackLedger(output));
                    }
                }
            }
        }

        private String describe(GameTestHelper helper) {
            return "setupTick=" + setupTick + ", elapsed=" + (helper.getLevel().getGameTime() - setupTick)
                    + ", drainCalls=" + calls + ", firstDrain=" + firstTick + ", lastDrain=" + lastTick
                    + ", maxDrainGap=" + maximumGap + ", duplicateTickDrains=" + duplicateTickCalls
                    + ", fluePackets=" + fluePackets + ", ashPackets=" + ashPackets + ", condensatePackets=" + condensatePackets
                    + ", maxPressProgress=" + maximumPressProgress + ", maxChemicalHeat=" + maximumChemicalHeat;
        }
    }

    private static void assertMatter(GameTestHelper helper, MaterialLedger expected, MaterialLedger actual) {
        helper.assertTrue(expected.totalMicrograms() == actual.totalMicrograms()
                        && expected.elementalComposition().equals(actual.elementalComposition()),
                "Every input including ambient air equals all products, internal matter and source tails to the integer microgram");
    }

    private static void assertEnergy(GameTestHelper helper, SteamEngineBlockEntity engine, int charges, int acceptedWork, boolean condensed) {
        long chemical = charges * 66_124_800L;
        long shaft = acceptedWork * 140_000L;
        long remainingSteam = condensed ? 0 : engine.storedWork() * 4_716_000L;
        helper.assertTrue(engine.chemicalHeatMilliJoules() == chemical && engine.shaftWorkMilliJoules() == shaft
                        && engine.rejectedHeatMilliJoules() + shaft + remainingSteam == chemical,
                "Chemical heat closes exactly into paid shaft energy, rejected heat and the finite remaining steam enthalpy");
    }

    private static IItemHandler items(GameTestHelper helper, BlockPos pos) {
        IItemHandler lease = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), Direction.UP);
        helper.assertTrue(lease != null, "The registered actual block exposes its item capability at " + pos);
        return lease;
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity entity) { return entity.saveWithFullMetadata(); }

    private static List<CompoundTag> snapshots(GameTestHelper helper, BlockEntity... entities) {
        return Arrays.stream(entities).map(entity -> save(helper, entity)).toList();
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> T attach(GameTestHelper helper, BlockEntity old, BlockEntity loaded) {
        helper.assertTrue(loaded != null && loaded.getClass().equals(old.getClass()), "The real registered BE type decodes");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        return (T) loaded;
    }

    private static <T extends BlockEntity> T reload(GameTestHelper helper, T old, CompoundTag saved) {
        return attach(helper, old, BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }

    private static SinkKey installSink(GameTestHelper helper, CallbackSink sink) {
        BlockPos sinkPos = helper.absolutePos(LOAD);
        TestStackData.setEnergyCapability(helper.getLevel(), sinkPos, sink);
        SinkKey key = new SinkKey(helper.getLevel(), sinkPos);
        return key;
    }

    private static void removeSink(GameTestHelper helper, SinkKey key) {
        helper.setBlock(LOAD, Blocks.AIR);
    }

    private static final class CallbackSink implements IEnergyStorage {
        private final Runnable firstPreview;
        private boolean fired;
        private int stored;

        private CallbackSink(Runnable firstPreview) { this.firstPreview = firstPreview; }

        @Override public int receiveEnergy(int maximum, boolean simulate) {
            if (simulate && !fired) {
                fired = true;
                firstPreview.run();
            }
            int accepted = Math.min(Math.max(0, maximum), 1_024 - stored);
            if (!simulate) stored += accepted;
            return accepted;
        }
        @Override public int extractEnergy(int maximum, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return stored; }
        @Override public int getMaxEnergyStored() { return 1_024; }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return true; }
    }

    private record SinkKey(Level level, BlockPos pos) { }
}
