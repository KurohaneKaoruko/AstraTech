package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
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
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterFluids;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterBatchTankBlockEntity;
import org.astratech.content.waterpurification.WaterMachineBoms;
import org.astratech.content.waterpurification.WaterMachineBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.content.waterpurification.WaterPurificationMaterials;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.material.MaterialStackData;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Real registered blocks/capabilities and server interactions; covered by the focused water-power GameTest run. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WaterPurificationMachineGameTests {
    private static final BlockPos SOURCE = new BlockPos(2, 2, 2);
    private static final BlockPos TANK = new BlockPos(3, 2, 2);
    private static final BlockPos PURIFIER = new BlockPos(5, 2, 2);

    private WaterPurificationMachineGameTests() {
    }

    @GameTest(template = "empty")
    public static void finiteSourceSimulationRetriesReloadAndExhaustionUseOneSavedSample(GameTestHelper helper) {
        MineralSpringBlockEntity source = source(helper);
        IItemHandler handler = items(helper, SOURCE);
        CompoundTag before = save(helper, source);
        ItemStack preview = handler.extractItem(0, 64, true);
        NaturalWaterBatch first = WaterBatchPackets.require(preview);
        for (int retry = 0; retry < 4; retry++) {
            helper.assertTrue(ItemStack.matches(preview, handler.extractItem(0, 1, true))
                            && source.remainingMillibuckets() == 64_000 && save(helper, source).equals(before),
                    "Simulating the real spring capability cannot spend reserve or reroll its composition");
        }
        MaterialLedger recovered = MaterialLedger.EMPTY;
        for (int draw = 0; draw < 64; draw++) {
            ItemStack packet = items(helper, SOURCE).extractItem(0, 1, false);
            NaturalWaterBatch batch = WaterBatchPackets.require(packet);
            helper.assertTrue(batch.equals(first), "All equal-volume draws of one spring keep its saved composition");
            recovered = recovered.plus(batch.sourceLot().constituents());
            if (draw == 4) {
                source = reload(helper, source, save(helper, source));
                helper.assertTrue(source.remainingMillibuckets() == 59_000, "The actual BE reload keeps the spent reserve");
            }
        }
        helper.assertTrue(source.remainingMillibuckets() == 0 && items(helper, SOURCE).extractItem(0, 1, false).isEmpty()
                        && recovered.equals(first.sourceLot().constituents().times(64)),
                "All 64,000 mB are recovered exactly once, with all their actual constituent lots");
        source = reload(helper, source, save(helper, source));
        helper.assertTrue(source.remainingMillibuckets() == 0 && items(helper, SOURCE).getStackInSlot(0).isEmpty(),
                "A depleted spring remains depleted across reload");
        helper.assertTrue(!NaturalWaterFluids.enabled()
                        && !source.getCapability(ForgeCapabilities.FLUID_HANDLER, Direction.UP).isPresent(),
                "No generic raw fluid registration/capability is claimed by the batch MVP");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void tankCapabilitySplitsMergesAndReloadsWithoutLosingAnyElement(GameTestHelper helper) {
        MineralSpringBlockEntity source = source(helper);
        WaterBatchTankBlockEntity tank = tank(helper);
        NaturalWaterBatch original = source.drain(2_501, false);
        ItemStack packet = WaterBatchPackets.create(original);
        IItemHandler handler = items(helper, TANK);
        helper.assertTrue(handler.insertItem(0, packet.copy(), true).isEmpty() && tank.storedMillibuckets() == 0,
                "Simulated real tank input is read-only");
        helper.assertTrue(handler.insertItem(0, packet.copy(), false).isEmpty() && tank.storedMillibuckets() == 2_501,
                "The actual tank stores the full sample payload");
        NaturalWaterBatch first = WaterBatchPackets.require(handler.extractItem(1, 1, true));
        helper.assertTrue(first.inputMillibuckets() == 1_000 && tank.storedMillibuckets() == 2_501,
                "Simulated tank output previews one exact 1,000 mB portion");
        first = WaterBatchPackets.require(handler.extractItem(1, 1, false));
        CompoundTag saved = save(helper, tank);
        for (int retry = 0; retry < 3; retry++) tank.loadCustomOnly(saved, helper.getLevel().registryAccess());
        helper.assertTrue(tank.storedMillibuckets() == 1_501, "Repeated loads replace the tank instead of appending copies");
        NaturalWaterBatch second = WaterBatchPackets.require(handler.extractItem(1, 1, false));
        NaturalWaterBatch third = WaterBatchPackets.require(handler.extractItem(1, 1, false));
        helper.assertTrue(third.inputMillibuckets() == 501 && tank.storedMillibuckets() == 0
                        && first.sourceLot().constituents().plus(second.sourceLot().constituents())
                                .plus(third.sourceLot().constituents()).equals(original.sourceLot().constituents()),
                "1,000 + 1,000 + 501 mB retain every stored constituent and element microgram");
        handler.insertItem(0, WaterBatchPackets.create(first), false);
        handler.insertItem(0, WaterBatchPackets.create(second), false);
        helper.assertTrue(tank.batches().size() == 1 && tank.storedMillibuckets() == 2_000,
                "Compatible exact samples merge in the physical tank");
        helper.assertTrue(handler.insertItem(0, new ItemStack(Items.WATER_BUCKET), false).is(Items.WATER_BUCKET)
                        && !handler.insertItem(0, ImpurityMaterials.create(original.inputLedger()), false).isEmpty()
                        && tank.storedMillibuckets() == 2_000,
                "Vanilla water and a bare natural-water ledger without provenance cannot become a known source sample");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void blockedTankNeverDebitsAdjacentFiniteSource(GameTestHelper helper) {
        MineralSpringBlockEntity source = source(helper);
        WaterBatchTankBlockEntity tank = tank(helper);
        helper.assertTrue(tank.pullFromSpring(source, true) && source.remainingMillibuckets() == 64_000
                        && tank.storedMillibuckets() == 0, "Local transfer simulation changes neither participant");
        for (int draw = 0; draw < 16; draw++) helper.assertTrue(tank.pullFromSpring(source, false),
                "Every real adjacent transfer moves one bounded batch");
        CompoundTag sourceBefore = save(helper, source);
        CompoundTag tankBefore = save(helper, tank);
        helper.assertTrue(!tank.pullFromSpring(source, true) && !tank.pullFromSpring(source, false)
                        && source.remainingMillibuckets() == 48_000 && tank.storedMillibuckets() == 16_000
                        && sourceBefore.equals(save(helper, source)) && tankBefore.equals(save(helper, tank)),
                "A full destination refuses both simulation and execution before debiting source");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void realBlockInteractionsCollectInsertAndApplyOnlyOneBoundedManualWork(GameTestHelper helper) {
        MineralSpringBlockEntity source = source(helper);
        WaterBatchTankBlockEntity tank = tank(helper);
        WaterPurificationBlockEntity purifier = purifier(helper);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = operator(players, source);
            useEmpty(helper, source, player);
            ItemStack collected = ItemStack.EMPTY;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                if (WaterBatchPackets.valid(player.getInventory().getItem(slot))) {
                    collected = player.getInventory().removeItemNoUpdate(slot);
                    break;
                }
            }
            helper.assertTrue(!collected.isEmpty() && source.remainingMillibuckets() == 63_000,
                    "The actual source Block interaction returns one real packet and spends reserve");
            moveTo(player, tank);
            player.setItemInHand(InteractionHand.MAIN_HAND, collected);
            tank.getBlockState().use(helper.getLevel(), player, InteractionHand.MAIN_HAND,
                    hit(tank.getBlockPos()));
            helper.assertTrue(collected.isEmpty() && tank.storedMillibuckets() == 1_000,
                    "The real tank item interaction stores the held source packet");
            useEmpty(helper, tank, player);
            collected = ItemStack.EMPTY;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                if (WaterBatchPackets.valid(player.getInventory().getItem(slot))) {
                    collected = player.getInventory().removeItemNoUpdate(slot);
                    break;
                }
            }
            helper.assertTrue(!collected.isEmpty() && tank.storedMillibuckets() == 0,
                    "The real tank empty-hand interaction withdraws that one exact packet");
            moveTo(player, purifier);
            player.setItemInHand(InteractionHand.MAIN_HAND, collected);
            purifier.getBlockState().use(helper.getLevel(), player, InteractionHand.MAIN_HAND,
                    hit(purifier.getBlockPos()));
            helper.assertTrue(collected.isEmpty() && purifier.inputMillibuckets() == 1_000,
                    "The actual controller item interaction transfers the held packet once");
            useEmpty(helper, purifier, player);
            useEmpty(helper, purifier, player);
            helper.assertTrue(purifier.progress() == 1 && purifier.energyStorage().getEnergyStored() == 0
                            && purifier.inputMillibuckets() == 1_000,
                    "Two same-tick empty-hand interactions supply only one work unit without premature input debit");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 110)
    public static void twentyActualManualBlockInteractionsCompleteWithoutFe(GameTestHelper helper) {
        source(helper);
        WaterPurificationBlockEntity purifier = purifier(helper);
        ItemStack packet = items(helper, SOURCE).extractItem(0, 1, false);
        MaterialLedger original = WaterBatchPackets.require(packet).inputLedger();
        items(helper, PURIFIER).insertItem(0, packet, false);
        for (int step = 0; step < WaterPurificationBlockEntity.WORK_PER_BATCH; step++) {
            helper.runAfterDelay(1 + step * WaterPurificationBlockEntity.WORK_INTERVAL, () -> {
                try (GameTestPlayers players = new GameTestPlayers(helper)) {
                    useEmpty(helper, purifier, operator(players, purifier));
                }
            });
        }
        helper.runAfterDelay(84, () -> {
            helper.assertTrue(purifier.progress() == 0 && purifier.inputMillibuckets() == 0
                            && energy(helper).getEnergyStored() == 0
                            && outputs(helper, purifier, false).elementalComposition().equals(original.elementalComposition()),
                    "Twenty real empty-hand block interactions complete one batch and its full ledger with zero FE");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 110)
    public static void feCapabilityCompletesActualDistillationAndAccountsForAllFourOutputs(GameTestHelper helper) {
        source(helper);
        WaterPurificationBlockEntity purifier = purifier(helper);
        ItemStack packet = items(helper, SOURCE).extractItem(0, 1, false);
        NaturalWaterBatch input = WaterBatchPackets.require(packet);
        helper.assertTrue(items(helper, PURIFIER).insertItem(0, packet.copy(), true).isEmpty()
                        && purifier.inputMillibuckets() == 0, "Simulated purifier ingress cannot store the packet");
        helper.assertTrue(items(helper, PURIFIER).insertItem(0, packet, false).isEmpty(), "Real input is accepted");
        IEnergyStorage energy = energy(helper);
        helper.assertTrue(energy.receiveEnergy(400, true) == 200 && energy.getEnergyStored() == 0,
                "The actual receive-only FE capability simulates its 200 FE per-call bound");
        energy.receiveEnergy(200, false);
        energy.receiveEnergy(200, false);
        helper.runAfterDelay(84, () -> {
            helper.assertTrue(purifier.progress() == 0 && purifier.inputMillibuckets() == 0
                            && energy.getEnergyStored() == 0, "Twenty real powered work units spend 400 FE and commit one input");
            NaturalWaterBatch.DistillationPlan expected = input.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
            helper.assertTrue(expected.productMillibuckets() == 999 && expected.residual().totalMicrograms() > 0,
                    "The 998.208/998.210 game mapping leaves a real sub-mB water balance");
            MaterialLedger produced = outputs(helper, purifier, true);
            helper.assertTrue(produced.elementalComposition().equals(input.inputLedger().elementalComposition())
                            && produced.totalMicrograms() == input.inputLedger().totalMicrograms(),
                    "Actual packet outputs conserve all H/O/Na/Cl/Ca/C micrograms");
            assertOnlyIdentity(helper, purifier, WaterPurificationBlockEntity.DISTILLATE, WaterPurificationMaterials.WATER);
            assertOnlyIdentity(helper, purifier, WaterPurificationBlockEntity.SALT, WaterPurificationMaterials.HALITE);
            assertOnlyIdentity(helper, purifier, WaterPurificationBlockEntity.CAKE, WaterPurificationMaterials.CALCITE);
            assertOnlyIdentity(helper, purifier, WaterPurificationBlockEntity.RESIDUAL, WaterPurificationMaterials.WATER);
            helper.assertTrue(outputs(helper, purifier, false).equals(produced)
                            && outputs(helper, purifier, false).amountsMicrograms().isEmpty(),
                    "Real capability extraction returns each output once; simulation created no extra copy");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void blockedActualOutputsDoNotSpendInputProgressOrFe(GameTestHelper helper) {
        source(helper);
        WaterPurificationBlockEntity purifier = purifier(helper);
        ItemStack input = items(helper, SOURCE).extractItem(0, 1, false);
        items(helper, PURIFIER).insertItem(0, input.copy(), false);
        CompoundTag saved = save(helper, purifier);
        ItemStackHandler occupied = new ItemStackHandler(4);
        MaterialLedger blocker = NaturalWaterProfiles.sampleVariant(0, 1).sourceLot().constituents();
        ItemStack blockingPacket = ImpurityMaterials.create(blocker);
        for (int slot = 0; slot < 4; slot++) occupied.setStackInSlot(slot,
                blockingPacket.copyWithCount(Math.min(occupied.getSlotLimit(slot), blockingPacket.getMaxStackSize())));
        saved.getCompound("WaterState").put("Outputs", occupied.serializeNBT());
        purifier = reload(helper, purifier, saved);
        helper.assertTrue(!purifier.quarantined(), "The full output fixture is a valid persisted packet inventory");
        for (int slot = 1; slot <= 4; slot++) {
            helper.assertTrue(ItemStack.matches(items(helper, PURIFIER).getStackInSlot(slot), occupied.getStackInSlot(slot - 1)),
                    "Reload preserves every full output packet at its actual item stack limit");
        }
        energy(helper).receiveEnergy(200, false);
        WaterPurificationBlockEntity running = purifier;
        MaterialLedger before = purifier.inputLedger();
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(running.status() == WaterPurificationBlockEntity.Status.OUTPUT_BLOCKED
                            && running.progress() == 0 && running.inputLedger().equals(before)
                            && running.inputMillibuckets() == 1_000 && energy(helper).getEnergyStored() == 200,
                    "Every powered attempt preflights the complete output set before changing work, input or FE");
            for (int slot = 1; slot <= 4; slot++) {
                helper.assertTrue(ItemStack.matches(items(helper, PURIFIER).getStackInSlot(slot), occupied.getStackInSlot(slot - 1)),
                        "Blocked powered attempts leave every persisted output packet unchanged");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void partialWorkPausesAndRepeatedRealLoadsNeverDuplicateACommittedBatch(GameTestHelper helper) {
        source(helper);
        WaterPurificationBlockEntity purifier = purifier(helper);
        NaturalWaterBatch input = WaterBatchPackets.require(items(helper, SOURCE).extractItem(0, 1, false));
        items(helper, PURIFIER).insertItem(0, WaterBatchPackets.create(input), false);
        energy(helper).receiveEnergy(100, false);
        helper.runAfterDelay(24, () -> {
            helper.assertTrue(purifier.progress() == 5 && purifier.inputMillibuckets() == 1_000
                            && energy(helper).getEnergyStored() == 0 && outputs(helper, purifier, true).totalMicrograms() == 0,
                    "The live BE stops with five paid work units and all unconsumed input when FE runs out");
            CompoundTag saved = save(helper, purifier);
            WaterPurificationBlockEntity restored = reload(helper, purifier, saved);
            for (int retry = 0; retry < 3; retry++) restored.loadCustomOnly(saved, helper.getLevel().registryAccess());
            helper.assertTrue(restored.progress() == 5 && restored.inputMillibuckets() == 1_000,
                    "Repeated load retains one pinned batch and one progress counter");
            energy(helper).receiveEnergy(200, false);
            energy(helper).receiveEnergy(100, false);
            helper.runAfterDelay(68, () -> {
                helper.assertTrue(restored.progress() == 0 && restored.inputMillibuckets() == 0
                                && energy(helper).getEnergyStored() == 0,
                        "The remaining fifteen work units complete one batch for the remaining 300 FE");
                CompoundTag complete = save(helper, restored);
                WaterPurificationBlockEntity completed = reload(helper, restored, complete);
                for (int retry = 0; retry < 3; retry++) completed.loadCustomOnly(complete, helper.getLevel().registryAccess());
                MaterialLedger produced = outputs(helper, completed, false);
                helper.assertTrue(produced.elementalComposition().equals(input.inputLedger().elementalComposition())
                                && outputs(helper, completed, false).totalMicrograms() == 0 && completed.inputMillibuckets() == 0,
                        "Completed reloads retain one product set and no input that could commit a second copy");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty")
    public static void unknownMachineAndSourceVersionsKeepRawDataAndRejectCapabilities(GameTestHelper helper) {
        MineralSpringBlockEntity source = source(helper);
        WaterBatchTankBlockEntity tank = tank(helper);
        WaterPurificationBlockEntity purifier = purifier(helper);
        ItemStack packet = WaterBatchPackets.create(source.drain(1_000, false));
        items(helper, TANK).insertItem(0, packet.copy(), false);
        items(helper, PURIFIER).insertItem(0, packet.copy(), false);
        for (WaterMachineBlockEntity machine : List.of(source, tank, purifier)) {
            CompoundTag saved = save(helper, machine);
            saved.getCompound("WaterState").putInt("Version", 999);
            saved.getCompound("WaterState").putString("UnknownFutureField", "must survive exactly");
            Tag raw = saved.get("WaterState").copy();
            machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
            saved.getCompound("WaterState").putString("UnknownFutureField", "caller mutation");
            helper.assertTrue(machine.quarantined()
                            && save(helper, machine).get("WaterState").equals(raw)
                            && machine.itemHandler().extractItem(0, 1, false).isEmpty()
                            && !machine.itemHandler().insertItem(0, packet.copy(), false).isEmpty(),
                    "Unknown versions stop the actual BE and retain an independent copy of the entire raw state");
            for (int retry = 0; retry < 3; retry++) {
                machine.loadCustomOnly(save(helper, machine), helper.getLevel().registryAccess());
                helper.assertTrue(machine.quarantined() && save(helper, machine).get("WaterState").equals(raw),
                        "Repeated quarantine saves cannot partially decode or discard opaque data");
            }
        }
        helper.assertTrue(energy(helper).receiveEnergy(200, false) == 0, "Quarantine refuses FE and processing");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedBatchPreservesAllRawEntriesInsteadOfLoadingAPartialTank(GameTestHelper helper) {
        WaterBatchTankBlockEntity tank = tank(helper);
        items(helper, TANK).insertItem(0, WaterBatchPackets.create(NaturalWaterProfiles.sampleVariant(1, 701)), false);
        CompoundTag saved = save(helper, tank);
        var batches = saved.getCompound("WaterState").getList("Batches", Tag.TAG_COMPOUND);
        CompoundTag unknown = batches.getCompound(0).copy();
        unknown.putInt("source_profile_version", 9);
        batches.add(unknown);
        Tag raw = saved.get("WaterState").copy();
        tank.loadCustomOnly(saved, helper.getLevel().registryAccess());
        helper.assertTrue(tank.quarantined() && tank.storedMillibuckets() == 0
                        && save(helper, tank).get("WaterState").equals(raw),
                "One invalid entry rejects the whole saved inventory while preserving both valid and invalid raw batches");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void dismantlingAndSurvivalPlacementCarryOneBodyAndOneInventory(GameTestHelper helper) {
        WaterBatchTankBlockEntity tank = tank(helper);
        NaturalWaterBatch batch = NaturalWaterProfiles.sampleVariant(2, 1_501);
        items(helper, TANK).insertItem(0, WaterBatchPackets.create(batch), false);
        assertRecoveryAndPlacement(helper, tank, false);
        WaterBatchTankBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, TANK);
        helper.assertTrue(restored.storedMillibuckets() == 1_501
                        && restored.storedLedger().elementalComposition().equals(batch.inputLedger().elementalComposition()),
                "The normal carried body restores exactly the one saved tank inventory through BlockItem.place");
        CompoundTag invalid = save(helper, restored);
        invalid.getCompound("WaterState").putInt("Version", 900);
        restored.loadCustomOnly(invalid, helper.getLevel().registryAccess());
        Tag raw = save(helper, restored).get("WaterState").copy();
        assertRecoveryAndPlacement(helper, restored, true);
        WaterBatchTankBlockEntity quarantined = org.astratech.gametest.TestStackData.getBlockEntity(helper, TANK);
        helper.assertTrue(quarantined.quarantined() && save(helper, quarantined).get("WaterState").equals(raw),
                "The same one-body dismantling path preserves unknown raw data through real survival placement");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sourceProfilesKeepExactElementsThroughSmallAndUnequalSplits(GameTestHelper helper) {
        WaterBatchTankBlockEntity tank = tank(helper);
        for (int variant = 0; variant < 3; variant++) {
            NaturalWaterBatch original = NaturalWaterProfiles.sampleVariant(variant, 1_017);
            var small = NaturalWaterProfiles.split(original, 2);
            items(helper, TANK).insertItem(0, WaterBatchPackets.create(small.portion()), false);
            items(helper, TANK).insertItem(0, WaterBatchPackets.create(small.remainder()), false);
            helper.assertTrue(tank.batches().size() == 1 && tank.storedMillibuckets() == 1_017,
                    "A 2/1,015 mB split recombines in the real tank without creating a new sample");
            MaterialLedger observed = MaterialLedger.EMPTY;
            while (tank.storedMillibuckets() > 0) {
                NaturalWaterBatch batch = WaterBatchPackets.require(items(helper, TANK).extractItem(1, 1, false));
                var plan = batch.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
                observed = observed.plus(plan.pureWater()).plus(plan.residual());
            }
            helper.assertTrue(observed.elementalComposition().equals(original.inputLedger().elementalComposition()),
                    "All three source samples retain all elements through off-formula and sub-mB water remainders");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void purifierDismantlingCarriesActualOutputsPendingInputProgressAndFeExactlyOnce(GameTestHelper helper) {
        source(helper);
        WaterPurificationBlockEntity purifier = purifier(helper);
        ItemStack first = items(helper, SOURCE).extractItem(0, 1, false);
        MaterialComposition original = WaterBatchPackets.require(first).inputLedger().elementalComposition();
        items(helper, PURIFIER).insertItem(0, first, false);
        energy(helper).receiveEnergy(200, false);
        energy(helper).receiveEnergy(200, false);
        helper.runAfterDelay(84, () -> {
            helper.assertTrue(outputs(helper, purifier, true).elementalComposition().equals(original),
                    "The dismantling fixture contains actual previously produced packet outputs");
            ItemStack second = items(helper, SOURCE).extractItem(0, 1, false);
            NaturalWaterBatch secondBatch = WaterBatchPackets.require(second);
            helper.assertTrue(items(helper, PURIFIER).insertItem(0, second, false).isEmpty()
                            && energy(helper).receiveEnergy(100, false) == 100,
                    "The next real source packet and its FE are queued after the first completed batch");
            helper.runAfterDelay(12, () -> {
                // Process packets are unstackable. Retained first-batch outputs correctly block the next batch.
                helper.assertTrue(purifier.status() == WaterPurificationBlockEntity.Status.OUTPUT_BLOCKED
                                && purifier.progress() == 0 && purifier.inputMillibuckets() == 1_000
                                && purifier.inputLedger().equals(secondBatch.inputLedger())
                                && energy(helper).getEnergyStored() == 100
                                && outputs(helper, purifier, true).elementalComposition().equals(original),
                        "Retained actual outputs block the queued batch without spending its input, progress or FE");
                Tag queuedState = save(helper, purifier).get("WaterState").copy();
                assertRecoveryAndPlacement(helper, purifier, true);
                WaterPurificationBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, PURIFIER);
                helper.assertTrue(!restored.quarantined() && save(helper, restored).get("WaterState").equals(queuedState),
                        "One physically replaced body retains all four actual products, queued input, cooldown and FE exactly once");
                helper.assertTrue(outputs(helper, restored, false).elementalComposition().equals(original)
                                && outputs(helper, restored, true).totalMicrograms() == 0,
                        "Extracting the recovered products clears the output blockage exactly once");
                helper.runAfterDelay(24, () -> {
                    helper.assertTrue(restored.progress() == 5 && restored.inputMillibuckets() == 1_000
                                    && restored.inputLedger().equals(secondBatch.inputLedger())
                                    && energy(helper).getEnergyStored() == 0
                                    && outputs(helper, restored, true).totalMicrograms() == 0,
                            "The restored queue advances five actual powered work units after outputs are collected");
                    helper.assertTrue(energy(helper).receiveEnergy(60, false) == 60,
                            "The unfinished dismantling fixture also contains real unspent FE");
                    CompoundTag activeState = save(helper, restored).getCompound("WaterState").copy();
                    helper.assertTrue(NaturalWaterBatch.CODEC.parse(NbtOps.INSTANCE, activeState.get("ActiveBatch"))
                                    .result().orElseThrow().equals(secondBatch)
                                    && activeState.getLong("LastWorkTick") <= helper.getLevel().getGameTime(),
                            "Unfinished work is pinned to the exact queued input and an actual server work tick");
                    assertRecoveryAndPlacement(helper, restored, true);
                    WaterPurificationBlockEntity unfinished = org.astratech.gametest.TestStackData.getBlockEntity(helper, PURIFIER);
                    helper.assertTrue(!unfinished.quarantined()
                                    && save(helper, unfinished).get("WaterState").equals(activeState),
                            "The second single-body recovery retains pending input, active fingerprint, progress, cooldown and FE exactly once");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty")
    public static void sourceDismantlingRecoversRemainingMatterOnceAndUnknownRawDataStaysOpaque(GameTestHelper helper) {
        MineralSpringBlockEntity source = source(helper);
        NaturalWaterBatch preview = source.drain(64_000, true);
        items(helper, SOURCE).extractItem(0, 1, false);
        MaterialLedger expected = preview.sourceLot().constituents()
                .divideExact(64_000).times(63_000);
        AABB area = new AABB(source.getBlockPos()).inflate(0.9);
        helper.assertTrue(helper.getLevel().destroyBlock(source.getBlockPos(), true), "The real spring can be dismantled");
        source.recoverOnRemoval();
        MaterialLedger recovered = MaterialLedger.EMPTY;
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        for (ItemEntity entity : drops) {
            ItemStack packet = entity.getItem();
            recovered = recovered.plus(WaterBatchPackets.require(packet.copyWithCount(1))
                    .sourceLot().constituents().times(packet.getCount()));
            entity.discard();
        }
        helper.assertTrue(recovered.equals(expected) && !drops.isEmpty(),
                "Spring removal and its repeated callback recover exactly the unspent 63,000 mB, with no renewing source item");
        source = source(helper);
        CompoundTag saved = save(helper, source);
        saved.getCompound("WaterState").putInt("Version", 777);
        source.loadCustomOnly(saved, helper.getLevel().registryAccess());
        Tag raw = save(helper, source).get("WaterState").copy();
        helper.getLevel().destroyBlock(source.getBlockPos(), true);
        source.recoverOnRemoval();
        List<ItemEntity> opaqueDrops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(opaqueDrops.size() == 1 && !WaterBatchPackets.valid(opaqueDrops.get(0).getItem()),
                "Unknown spring data produces one opaque recovery packet and no usable guessed water");
        var custom = MaterialStackData.customData(opaqueDrops.get(0).getItem());
        helper.assertTrue(custom.getCompound("QuarantinedMineralSpring").get("WaterState").equals(raw),
                "The opaque recovery packet retains the full original unknown-version source payload");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void registeredWorldgenFeaturePlacesOneFunctionalNonRenewingSource(GameTestHelper helper) {
        helper.setBlock(SOURCE, Blocks.STONE);
        helper.setBlock(SOURCE.above(), Blocks.AIR);
        var feature = helper.getLevel().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getOptional(id("mineral_spring")).orElseThrow();
        BlockPos origin = helper.absolutePos(SOURCE.above());
        helper.assertTrue(feature.place(helper.getLevel(), helper.getLevel().getChunkSource().getGenerator(),
                        RandomSource.create(19L), origin), "The loaded feature places a real finite source in its exposed rock cell");
        MineralSpringBlockEntity source = org.astratech.gametest.TestStackData.getBlockEntity(helper, SOURCE);
        helper.assertTrue(source != null && source.remainingMillibuckets() == 64_000,
                "Worldgen creates a functional source BE with its pinned reserve");
        items(helper, SOURCE).extractItem(0, 1, false);
        helper.assertTrue(!feature.place(helper.getLevel(), helper.getLevel().getChunkSource().getGenerator(),
                        RandomSource.create(19L), origin) && source.remainingMillibuckets() == 63_000,
                "A second placement attempt cannot replace an existing source with a fresh reserve");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void bothLoadedMassShapedRecipesMatchAssembleAndAgreeWithRegisteredBoms(GameTestHelper helper) {
        ItemStack iron = new ItemStack(Items.IRON_INGOT);
        ItemStack plate = EngineeringItems.COPPER_PLATE.toStack();
        ItemStack rod = EngineeringItems.COPPER_ROD.toStack();
        ItemStack wire = EngineeringItems.COPPER_WIRE.toStack();
        ItemStack brick = ModContent.KILN_BRICKS.toStack();
        helper.assertTrue(MaterialProfiles.require(brick).equals(WaterMachineBoms.KILN_BRICK),
                "The water BOM must reuse the current exact kiln-brick calibration");
        assertAssembly(helper, "water_batch_tank_assembly", List.of(iron, plate, iron, plate, rod, plate, iron, plate, rod),
                MaterialBlocks.FLUID_TANK.get(), WaterMachineBoms.TANK);
        assertAssembly(helper, "water_purification_controller_assembly", List.of(iron, brick, iron, plate, wire, plate, rod, brick, rod),
                MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get(), WaterMachineBoms.PURIFIER);
        helper.succeed();
    }

    private static void assertAssembly(GameTestHelper helper, String id, List<ItemStack> ingredients, Block block,
                                       MaterialComposition bom) {
        CraftingRecipe recipe = (CraftingRecipe) helper.getLevel().getRecipeManager().byKey(id(id)).orElseThrow();
        CraftingInput input = CraftingInput.of(3, 3, ingredients.stream().map(ItemStack::copy).toList());
        helper.assertTrue(recipe.matches(input, helper.getLevel()), "The loaded water mass_shaped recipe must match");
        ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
        helper.assertTrue(result.is(block.asItem()) && result.getCount() == 1
                        && MaterialProfiles.require(result).equals(bom) && !MaterialProfiles.isUnprofiledPrototype(result),
                "The real assembled machine has the exact calibrated BOM and is no longer a prototype");
        MaterialRecipeAudit.auditRecipe(recipe, helper.getLevel().registryAccess());
        List<ItemStack> changed = new java.util.ArrayList<>(ingredients.stream().map(ItemStack::copy).toList());
        MaterialStackData.set(changed.get(0), MaterialComponents.COMPOSITION,
                new MaterialComposition(java.util.Map.of("iron", 1L)));
        CraftingInput invalid = CraftingInput.of(3, 3, changed);
        helper.assertTrue(!recipe.matches(invalid, helper.getLevel())
                        && recipe.assemble(invalid, helper.getLevel().registryAccess()).isEmpty(),
                "An altered-mass ingredient cannot assemble a water machine by matching only item IDs");
    }

    private static void assertRecoveryAndPlacement(GameTestHelper helper, WaterMachineBlockEntity machine, boolean playerBreak) {
        AABB area = new AABB(machine.getBlockPos()).inflate(0.9);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = operator(players, machine);
            helper.assertTrue(Block.getDrops(machine.getBlockState(), helper.getLevel(), machine.getBlockPos(), machine).isEmpty(),
                    "Ordinary loot never supplies a second body alongside saved-inventory recovery");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            boolean removed = playerBreak ? player.gameMode.destroyBlock(machine.getBlockPos())
                    : helper.getLevel().destroyBlock(machine.getBlockPos(), true);
            helper.assertTrue(removed, "The actual destruction path removes the water machine");
            List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
            helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1
                            && drops.get(0).getItem().getItem() instanceof BlockItem,
                    "Dismantling returns exactly one carried body with no loose inventory duplicate");
            machine.recoverOnRemoval();
            helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, area).size() == 1,
                    "A repeated removal callback cannot repeat recovery");
            ItemStack body = drops.get(0).getItem().copy();
            helper.assertTrue(TestStackData.hasBlockEntityData(body), "The one physical body carries its BE payload");
            drops.get(0).discard();
            BlockPos support = machine.getBlockPos().below();
            BlockHitResult placement = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND,
                            body, placement)).consumesAction() && body.isEmpty(),
                    "Normal survival BlockItem placement consumes the single recovered body");
        }
    }

    private static void assertOnlyIdentity(GameTestHelper helper, WaterPurificationBlockEntity machine, int slot,
                                           org.astratech.material.MaterialIdentity identity) {
        MaterialLedger contents = ImpurityMaterials.requireContents(machine.itemHandler().getStackInSlot(slot));
        helper.assertTrue(!contents.amountsMicrograms().isEmpty()
                        && contents.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity)),
                "Actual output slot " + slot + " retains its real compound identity instead of generic grams or elements");
    }

    private static MaterialLedger outputs(GameTestHelper helper, WaterPurificationBlockEntity machine, boolean simulate) {
        MaterialLedger result = MaterialLedger.EMPTY;
        for (int slot = 1; slot <= 4; slot++) {
            ItemStack stack = machine.itemHandler().extractItem(slot, 64, simulate);
            if (!stack.isEmpty()) result = result.plus(ImpurityMaterials.requireContents(stack).times(stack.getCount()));
        }
        return result;
    }

    private static MineralSpringBlockEntity source(GameTestHelper helper) {
        helper.setBlock(SOURCE.below(), Blocks.STONE);
        helper.setBlock(SOURCE, WaterPurificationContent.MINERAL_SPRING.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, SOURCE);
    }

    private static WaterBatchTankBlockEntity tank(GameTestHelper helper) {
        helper.setBlock(TANK.below(), Blocks.STONE);
        helper.setBlock(TANK, MaterialBlocks.FLUID_TANK.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, TANK);
    }

    private static WaterPurificationBlockEntity purifier(GameTestHelper helper) {
        helper.setBlock(PURIFIER.below(), Blocks.STONE);
        helper.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, PURIFIER);
    }

    private static IItemHandler items(GameTestHelper helper, BlockPos pos) {
        IItemHandler handler = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), Direction.UP);
        helper.assertTrue(handler != null, "A real registered item capability must exist at " + pos);
        return handler;
    }

    private static IEnergyStorage energy(GameTestHelper helper) {
        IEnergyStorage energy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(PURIFIER), Direction.UP);
        helper.assertTrue(energy != null && !energy.canExtract(), "The actual controller exposes a receive-only FE capability");
        return energy;
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity entity) {
        return entity.saveWithFullMetadata();
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> T reload(GameTestHelper helper, T original, CompoundTag saved) {
        BlockEntity restored = BlockEntity.loadStatic(original.getBlockPos(), original.getBlockState(), saved);
        helper.assertTrue(restored != null, "The real BE type must support saved-state re-instantiation");
        helper.getLevel().removeBlockEntity(original.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        return (T) restored;
    }

    private static ServerPlayer operator(GameTestPlayers players, BlockEntity machine) {
        ServerPlayer player = players.create();
        moveTo(player, machine);
        return player;
    }

    private static void moveTo(ServerPlayer player, BlockEntity machine) {
        BlockPos pos = machine.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 2.5);
    }

    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
    }

    private static void useEmpty(GameTestHelper helper, BlockEntity machine, ServerPlayer player) {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        machine.getBlockState().use(helper.getLevel(), player, InteractionHand.MAIN_HAND, hit(machine.getBlockPos()));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.parse("astratech:" + path); }
}
