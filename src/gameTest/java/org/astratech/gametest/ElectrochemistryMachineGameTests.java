package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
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
import org.astratech.content.electrochemistry.ControlledAbsorptionProcess;
import org.astratech.content.electrochemistry.ControlledAbsorptionProcess.ProductPort;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity.Result;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** Real registered prototype stations. Direct FE injections are fixtures except for the explicitly mechanical power test. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ElectrochemistryMachineGameTests {
    private static final String STATE = ElectrochemistryMachineBlockEntity.STATE_KEY;
    private static final BlockPos POS = new BlockPos(3, 2, 3);
    private ElectrochemistryMachineGameTests() { }

    @GameTest(template = "empty")
    public static void allFixedStationsExposeCheckedPortsAndBoundedNonExtractableEnergy(GameTestHelper helper) {
        int x = 0;
        for (Stage stage : Stage.values()) {
            BlockPos site = stage == Stage.PREPARE_BRINE ? new BlockPos(1, 1, 5) : new BlockPos(x++, 1, 1);
            ElectrochemistryMachineBlockEntity machine = build(helper, site, stage);
            helper.assertTrue(machine.stage() == stage && machine.items().getSlots() == 6
                            && !machine.items().isItemValid(3, brine())
                            && machine.energyStorage().extractEnergy(100, false) == 0 && !machine.energyStorage().canExtract(),
                    "Each registered station has one fixed stage and refuses external insertion into product ports");
        }
        ElectrochemistryMachineBlockEntity cell = build(helper, POS, Stage.ELECTROLYZE);
        IEnergyStorage power = cell.energyStorage();
        helper.assertTrue(power.receiveEnergy(1000, true) == 48 && power.getEnergyStored() == 0
                        && power.receiveEnergy(30, false) == 30 && power.receiveEnergy(1000, true) == 18
                        && power.receiveEnergy(1000, false) == 18 && power.receiveEnergy(1000, false) == 0
                        && power.getEnergyStored() == 48,
                "All callers share one real 48 FE/world-tick budget; simulation reserves and spends nothing");
        cell.processTick();
        helper.assertTrue(cell.temperatureMilliKelvin() == 293_150 && power.getEnergyStored() == 48,
                "An empty cell does not spend FE preheating");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 220)
    public static void eachCellOutletBlocksTheWholePulseBeforeHeatingOrChargingWork(GameTestHelper helper) {
        var core = ElectrochemistryProcess.electrolyze(brine(), 353_150);
        List<ElectrochemistryMachineBlockEntity> cells = new ArrayList<>();
        for (int output = 0; output < 3; output++) {
            ElectrochemistryMachineBlockEntity cell = build(helper, new BlockPos(1 + 2 * output, 1, 2), Stage.ELECTROLYZE);
            insert(helper, cell, 0, brine());
            cell.energyStorage().receiveEnergy(48, false);
            CompoundTag saved = save(helper, cell);
            putStack(helper, saved, 3 + output, core.products().get(output));
            cell.loadCustomOnly(saved, helper.getLevel().registryAccess());
            cells.add(cell);
        }
        helper.runAfterDelay(8, () -> {
            for (ElectrochemistryMachineBlockEntity cell : cells) {
                helper.assertTrue(!cell.quarantined() && cell.result() == Result.OUTPUT_BLOCKED && cell.progress() == 0
                                && cell.temperatureMilliKelvin() == 293_150 && cell.energyStorage().getEnergyStored() == 48
                                && read(cell.items().getStackInSlot(0)).totalMicrograms() == 900_000,
                        "Any one occupied outlet blocks all liquid/gas products and spends no heat, work, FE or matter");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 240)
    public static void paidPreheatAndWorkSurviveReloadWithoutTickReplayOrStaleCapabilities(GameTestHelper helper) {
        ElectrochemistryMachineBlockEntity cell = build(helper, POS, Stage.ELECTROLYZE);
        insert(helper, cell, 0, brine());
        int[] supplied = {0};
        boolean[] reloaded = {false};
        ElectrochemistryMachineBlockEntity[] live = {cell};
        helper.onEachTick(() -> {
            ElectrochemistryMachineBlockEntity current = live[0];
            if (supplied[0] < 1_920) supplied[0] += current.energyStorage().receiveEnergy(Math.min(48, 1_920 - supplied[0]), false);
            if (reloaded[0] || current.progress() != 25) return;
            reloaded[0] = true;
            current.processTick();
            int paidProgress = current.progress();
            IItemHandler oldItems = current.items();
            IEnergyStorage oldPower = current.energyStorage();
            CompoundTag saved = save(helper, current);
            int energy = current.energyStorage().getEnergyStored();
            ElectrochemistryMachineBlockEntity restored = reload(helper, current, saved);
            live[0] = restored;
            for (int repeat = 0; repeat < 20; repeat++) { current.processTick(); restored.processTick(); }
            helper.assertTrue(restored.progress() == paidProgress && restored.temperatureMilliKelvin() == 353_150
                            && restored.energyStorage().getEnergyStored() == energy
                            && oldItems.getStackInSlot(0).isEmpty() && oldPower.receiveEnergy(48, false) == 0
                            && oldPower.getEnergyStored() == 0 && oldItems.extractItem(0, 1, false).isEmpty(),
                    "Same-tick reload retains all paid heat/work and expires every old capability reference");
            int beforeReceive = restored.energyStorage().getEnergyStored();
            int availableReceive = restored.energyStorage().receiveEnergy(48, true);
            IEnergyStorage sameObjectOldPower = restored.energyStorage();
            restored.loadCustomOnly(save(helper, restored), helper.getLevel().registryAccess());
            helper.assertTrue(restored.energyStorage().getEnergyStored() == beforeReceive
                            && restored.energyStorage().receiveEnergy(48, true) == availableReceive
                            && sameObjectOldPower.receiveEnergy(48, false) == 0,
                    "Loading into the same object preserves the current receive budget and expires its old capability lease");
        });
        helper.runAfterDelay(210, () -> {
            helper.assertTrue(reloaded[0] && supplied[0] == 1_920 && live[0].progress() == 0
                            && live[0].temperatureMilliKelvin() == 353_150 && live[0].energyStorage().getEnergyStored() == 0
                            && live[0].items().getStackInSlot(0).isEmpty(),
                    "Exactly 720 preheat FE plus 1200 paid reaction FE produce one complete pulse");
            assertCellProducts(helper, live[0]);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 240)
    public static void fullyPaidBlockedPulseCommitsLaterWithoutAdditionalEnergy(GameTestHelper helper) {
        ElectrochemistryMachineBlockEntity cell = build(helper, POS, Stage.ELECTROLYZE);
        insert(helper, cell, 0, brine());
        int[] supplied = {0};
        int[] phase = {0};
        long[] phaseTick = {0};
        ElectrochemistryMachineBlockEntity[] live = {cell};
        helper.onEachTick(() -> {
            long now = helper.getLevel().getGameTime();
            if (phase[0] == 0) {
                if (supplied[0] < 1_920) supplied[0] += cell.energyStorage().receiveEnergy(Math.min(48, 1_920 - supplied[0]), false);
                if (cell.progress() != 100) return;
                helper.assertTrue(cell.energyStorage().getEnergyStored() == 0, "One hundred work steps pay exactly 1200 FE after preheat");
                CompoundTag saved = save(helper, cell);
                putStack(helper, saved, 4, ElectrochemistryProcess.electrolyze(brine(), 353_150).product(Port.ANODE_CHLORINE));
                live[0] = reload(helper, cell, saved);
                phase[0] = 1;
                phaseTick[0] = now;
            } else if (phase[0] == 1 && now - phaseTick[0] >= 8) {
                ElectrochemistryMachineBlockEntity paid = live[0];
                helper.assertTrue(paid.progress() == 100 && paid.energyStorage().getEnergyStored() == 0
                                && paid.result() == Result.OUTPUT_BLOCKED && paid.items().getStackInSlot(3).isEmpty()
                                && paid.items().getStackInSlot(5).isEmpty() && !paid.items().getStackInSlot(0).isEmpty(),
                        "A late blocked chlorine outlet holds all other products and fully paid work across reload");
                paid.items().extractItem(4, 1, false);
                phase[0] = 2;
                phaseTick[0] = now;
            } else if (phase[0] == 2 && now - phaseTick[0] >= 3) {
                phase[0] = 3;
                helper.assertTrue(live[0].progress() == 0 && live[0].energyStorage().getEnergyStored() == 0, "Commit retry costs no 101st work payment");
                assertCellProducts(helper, live[0]);
                helper.succeed();
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 180)
    public static void absorberPreflightAndLateAcidBlockPreserveOneControlFeeAndCommitBothProducts(GameTestHelper helper) {
        ItemStack hydrogen = wetHydrogen();
        ItemStack chlorine = wetChlorine();
        ItemStack externalWater = pure(MaterialCatalog.WATER, 166_356);
        ItemStack coolant = pure(MaterialCatalog.WATER, 1_700_000);
        ControlledAbsorptionProcess.Plan expectedPlan = ControlledAbsorptionProcess.synthesizeAndAbsorb(
                hydrogen, chlorine, externalWater, coolant);
        ItemStack acidBlocker = expectedPlan.product(ProductPort.HYDROCHLORIC_ACID_SOLUTION);

        ElectrochemistryMachineBlockEntity absorber = build(helper, POS, Stage.SYNTHESIZE_AND_ABSORB);
        helper.assertTrue(absorber.items().getSlots() == 6
                        && absorber.items().isItemValid(0, hydrogen)
                        && absorber.items().isItemValid(1, chlorine)
                        && absorber.items().isItemValid(2, externalWater)
                        && absorber.items().isItemValid(4, coolant)
                        && !absorber.items().isItemValid(3, acidBlocker)
                        && !absorber.items().isItemValid(5, coolant),
                "The absorber maps wet H2/Cl2/solvent/coolant to 0/1/2/4 and reserves 3/5 for products");
        insert(helper, absorber, 0, hydrogen);
        insert(helper, absorber, 1, chlorine);
        insert(helper, absorber, 2, externalWater);
        insert(helper, absorber, 4, coolant);
        occupyOutput(helper, absorber, 3, acidBlocker);
        IEnergyStorage power = absorber.energyStorage();
        helper.assertTrue(power.receiveEnergy(12, true) == 12 && power.getEnergyStored() == 0
                        && power.receiveEnergy(12, false) == 12 && power.getEnergyStored() == 12,
                "One control budget is available only after all four input lots have been installed");

        ElectrochemistryMachineBlockEntity[] live = {absorber};
        IItemHandler[] retiredItems = {null};
        IEnergyStorage[] retiredPower = {null};
        int[] phase = {0};
        int[] blockedTicks = {0};
        long[] paidReadyTick = {0};
        helper.onEachTick(() -> {
            ElectrochemistryMachineBlockEntity current = live[0];
            if (phase[0] == 0) {
                if (++blockedTicks[0] < 4) return;
                helper.assertTrue(current.result() == Result.OUTPUT_BLOCKED && current.progress() == 0
                                && current.energyStorage().getEnergyStored() == 12
                                && ItemStack.matches(current.items().getStackInSlot(0), hydrogen)
                                && ItemStack.matches(current.items().getStackInSlot(1), chlorine)
                                && ItemStack.matches(current.items().getStackInSlot(2), externalWater)
                                && ItemStack.matches(current.items().getStackInSlot(4), coolant)
                                && current.items().getStackInSlot(5).isEmpty(),
                        "A blocked acid outlet reserves neither inputs nor the once-only control budget");
                current.items().extractItem(3, 1, false);
                phase[0] = 1;
                return;
            }
            if (phase[0] == 1 && current.progress() == 25) {
                helper.assertTrue(current.energyStorage().getEnergyStored() == 0,
                        "The first successfully prepared step consumes exactly the 12 FE control allowance");
                current.processTick();
                int savedProgress = current.progress();
                retiredItems[0] = current.items();
                retiredPower[0] = current.energyStorage();
                CompoundTag saved = save(helper, current);
                CompoundTag savedBatch = saved.getCompound(STATE).getCompound("Batch");
                CompoundTag savedSnapshot = savedBatch.getCompound("InputSnapshot");
                helper.assertTrue(savedBatch.getInt("Progress") == savedProgress
                                && savedSnapshot.getInt("ProcessVersion") == ControlledAbsorptionProcess.VERSION
                                && savedSnapshot.getString("Model").equals(ControlledAbsorptionProcess.MODEL)
                                && savedSnapshot.getInt("Duration") == ControlledAbsorptionProcess.PREPARATION_TICKS
                                && savedSnapshot.getInt("RequiredControlFe") == ControlledAbsorptionProcess.CONTROL_FE
                                && savedSnapshot.getLong("HeatAbsorbedMilliJoules")
                                        == ThermalWaterPackets.HEAT_ABSORBED_MILLIJOULES,
                        "The saved paid batch retains its exact controlled process, duration, fee and thermal snapshot");
                current = reload(helper, current, saved);
                live[0] = current;
                for (int repeat = 0; repeat < 10; repeat++) current.processTick();
                helper.assertTrue(current.progress() == savedProgress && current.energyStorage().getEnergyStored() == 0
                                && save(helper, current).getCompound(STATE).getCompound("Batch")
                                        .getCompound("InputSnapshot").equals(savedSnapshot)
                                && retiredItems[0].getStackInSlot(0).isEmpty()
                                && retiredPower[0].receiveEnergy(12, false) == 0,
                        "Reload keeps real preparation work and the paid control state, and expires both old leases");
                phase[0] = 2;
                return;
            }
            if (phase[0] == 2 && current.progress() == 100) {
                CompoundTag readySave = save(helper, current);
                CompoundTag readySnapshot = readySave.getCompound(STATE).getCompound("Batch")
                        .getCompound("InputSnapshot").copy();
                current = reload(helper, current, readySave);
                live[0] = current;
                helper.assertTrue(current.progress() == 100 && current.energyStorage().getEnergyStored() == 0
                                && save(helper, current).getCompound(STATE).getCompound("Batch")
                                        .getCompound("InputSnapshot").equals(readySnapshot),
                        "A fully prepared ready-to-commit batch reloads with its exact product and thermal snapshots");
                paidReadyTick[0] = helper.getLevel().getGameTime();
                helper.assertTrue(current.energyStorage().getEnergyStored() == 0
                                && current.items().getStackInSlot(3).isEmpty()
                                && current.items().getStackInSlot(5).isEmpty()
                                && !current.items().getStackInSlot(0).isEmpty()
                                && !current.items().getStackInSlot(1).isEmpty()
                                && !current.items().getStackInSlot(4).isEmpty(),
                        "A fully prepared absorber has made no acid, warm water or reaction heat product before commit");
                occupyOutput(helper, current, 3, acidBlocker);
                phase[0] = 3;
                return;
            }
            if (phase[0] == 3 && helper.getLevel().getGameTime() - paidReadyTick[0] >= 4) {
                helper.assertTrue(current.progress() == 100 && current.result() == Result.OUTPUT_BLOCKED
                                && current.energyStorage().getEnergyStored() == 0
                                && current.items().getStackInSlot(5).isEmpty()
                                && !current.items().getStackInSlot(0).isEmpty()
                                && !current.items().getStackInSlot(4).isEmpty(),
                        "A late blocked acid output preserves the ready state without another fee or partial warm-water output");
                current.items().extractItem(3, 1, false);
                phase[0] = 4;
                return;
            }
            if (phase[0] == 4 && !current.items().getStackInSlot(3).isEmpty()) {
                ItemStack acid = current.items().getStackInSlot(3);
                ItemStack warmWater = current.items().getStackInSlot(5);
                ThermalWaterPackets.Batch thermalBatch = ThermalWaterPackets.require(warmWater);
                helper.assertTrue(phase[0] == 4 && current.progress() == 0
                                && ItemStack.matches(acid, acidBlocker)
                                && ImpurityMaterials.requireContents(acid).totalMicrograms() == 271_000
                                && !warmWater.isEmpty()
                                && rejectsOrdinaryMaterialRead(warmWater)
                                && thermalBatch.sourceLedger().equals(ElectrochemistryMaterials.compoundLedger(
                                        MaterialCatalog.WATER, ThermalWaterPackets.COOLANT_MICROGRAMS))
                                && thermalBatch.inputTemperatureMilliKelvin() == ThermalWaterPackets.INLET_TEMPERATURE_MILLIKELVIN
                                && thermalBatch.outputTemperatureMilliKelvin() == ThermalWaterPackets.OUTLET_TEMPERATURE_MILLIKELVIN
                                && thermalBatch.heatAbsorbedMilliJoules() == ThermalWaterPackets.HEAT_ABSORBED_MILLIJOULES
                                && ImpurityMaterials.requireContents(current.items().getStackInSlot(4))
                                        .equals(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 200_000))
                                && ItemStack.matches(current.items().getStackInSlot(4), expectedPlan.remainders().get(3))
                                && current.items().getStackInSlot(0).isEmpty()
                                && current.items().getStackInSlot(1).isEmpty()
                                && current.items().getStackInSlot(2).isEmpty()
                                && current.energyStorage().getEnergyStored() == 0,
                        "Commit emits one aqueous-acid lot and a separate thermal packet while retaining the exact coolant tail");
                ItemStack coolantTail = current.items().getStackInSlot(4);
                IItemHandler completedItems = current.items();
                IEnergyStorage completedPower = current.energyStorage();
                CompoundTag completedSave = save(helper, current);
                current = reload(helper, current, completedSave);
                live[0] = current;
                helper.assertTrue(!current.quarantined()
                                && current.saveWithFullMetadata().get(STATE)
                                        .equals(completedSave.get(STATE))
                                && ItemStack.matches(current.items().getStackInSlot(3), acid)
                                && ItemStack.matches(current.items().getStackInSlot(4), coolantTail)
                                && ItemStack.matches(current.items().getStackInSlot(5), warmWater)
                                && completedItems.getStackInSlot(4).isEmpty()
                                && completedPower.receiveEnergy(12, false) == 0,
                        "A completed absorber reload preserves its sub-dose coolant tail, both products and paid state");
                phase[0] = 5;
                ElectrochemistryMachineBlockEntity committed = current;
                helper.runAfterDelay(3, () -> {
                    helper.assertTrue(ItemStack.matches(committed.items().getStackInSlot(3), acid)
                                    && ItemStack.matches(committed.items().getStackInSlot(5), warmWater)
                                    && committed.energyStorage().getEnergyStored() == 0,
                            "Subsequent ticks cannot replay the same completed material and thermal transaction");
                    helper.succeed();
                });
            }
        });
        helper.runAfterDelay(170, () -> helper.assertTrue(phase[0] == 5,
                "The paid 100-step preparation and separate commit tick complete within the expected window"));
    }

    @GameTest(template = "empty", timeoutTicks = 45)
    public static void extractingAnInputCancelsPreparationWithoutRefundingControlOrCreatingHeatProducts(GameTestHelper helper) {
        ItemStack hydrogen = wetHydrogen();
        ItemStack chlorine = wetChlorine();
        ItemStack externalWater = pure(MaterialCatalog.WATER, 166_356);
        ItemStack coolant = pure(MaterialCatalog.WATER, 1_700_000);
        ElectrochemistryMachineBlockEntity absorber = build(helper, POS, Stage.SYNTHESIZE_AND_ABSORB);
        insert(helper, absorber, 0, hydrogen);
        insert(helper, absorber, 1, chlorine);
        insert(helper, absorber, 2, externalWater);
        insert(helper, absorber, 4, coolant);
        helper.assertTrue(absorber.energyStorage().receiveEnergy(12, false) == 12,
                "The automatic control budget accepts exactly one 12 FE allowance");

        int[] phase = {0};
        helper.onEachTick(() -> {
            if (phase[0] == 0 && absorber.progress() == 25) {
                ItemStack returnedCoolant = absorber.items().extractItem(4, 1, false);
                helper.assertTrue(ItemStack.matches(returnedCoolant, coolant),
                        "The actual coolant input can be withdrawn during preparation");
                phase[0] = 1;
                return;
            }
            if (phase[0] == 1) {
                if (absorber.progress() != 0) return;
                helper.assertTrue(absorber.progress() == 0
                                && absorber.energyStorage().getEnergyStored() == 0
                                && ItemStack.matches(absorber.items().getStackInSlot(0), hydrogen)
                                && ItemStack.matches(absorber.items().getStackInSlot(1), chlorine)
                                && ItemStack.matches(absorber.items().getStackInSlot(2), externalWater)
                                && absorber.items().getStackInSlot(3).isEmpty()
                                && absorber.items().getStackInSlot(5).isEmpty(),
                        "Removing one actual input cancels work on the next process tick without refund or product");
                insert(helper, absorber, 4, coolant);
                phase[0] = 2;
                helper.runAfterDelay(5, () -> {
                    helper.assertTrue(absorber.progress() == 0 && absorber.energyStorage().getEnergyStored() == 0
                                    && absorber.items().getStackInSlot(3).isEmpty()
                                    && absorber.items().getStackInSlot(5).isEmpty(),
                            "Restored inputs cannot restart cancelled preparation without a second control fee");
                    helper.succeed();
                });
            }
        });
        helper.runAfterDelay(40, () -> helper.assertTrue(phase[0] == 2,
                "The actual controlled preparation reached the cancellation checkpoint"));
    }

    @GameTest(template = "empty")
    public static void unknownNestedStateIsSealedAndDismantledAsOneOpaqueBody(GameTestHelper helper) {
        ElectrochemistryMachineBlockEntity cell = build(helper, POS, Stage.ELECTROLYZE);
        insert(helper, cell, 0, brine());
        cell.energyStorage().receiveEnergy(48, false);
        cell.processTick();
        CompoundTag baseline = save(helper, cell);
        Tag lastRaw = null;
        for (int variant = 0; variant < 13; variant++) {
            CompoundTag saved = baseline.copy();
            CompoundTag state = saved.getCompound(STATE);
            CompoundTag inventory = state.getCompound("Inventory");
            switch (variant) {
                case 0 -> state.putString("FutureVersionPayload", "retain exactly");
                case 1 -> { ListTag list = new ListTag(); list.add(StringTag.valueOf("future format")); inventory.put("Items", list); }
                case 2 -> inventory.getList("Items", Tag.TAG_COMPOUND).getCompound(0).putString("FutureItemData", "retain exactly");
                case 3 -> inventory.getList("Items", Tag.TAG_COMPOUND).add(inventory.getList("Items", Tag.TAG_COMPOUND).getCompound(0).copy());
                case 4 -> state.putInt("TemperatureMilliKelvin", 363_151);
                case 5 -> state.putString("Stage", Stage.PREPARE_BRINE.name());
                case 6 -> state.putLong("LastProcessTick", helper.getLevel().getGameTime() + 100);
                case 7 -> state.putInt("ReceivedThisTick", 49);
                case 8 -> state.getCompound("Batch").putInt("Progress", 101);
                case 9 -> putStack(helper, saved, 3, ImpurityMaterials.create(ElectrochemistryMaterials.solution(
                        ElectrochemistryMaterials.CELL_LIQUOR, ElectrochemistryProcess.cellLiquorContents().times(2))));
                case 10 -> putStack(helper, saved, 4, GasBatchPackets.createFromMass(GasBatchPackets.Species.CHLORINE, 71_001,
                        GasBatchPackets.ELECTROLYSIS));
                case 11 -> state.putString("Model", "future_wet_model");
                case 12 -> putStack(helper, saved, 4, GasBatchPackets.createFromMass(GasBatchPackets.Species.CHLORINE, 71_000,
                        GasBatchPackets.ELECTROLYSIS));
                default -> throw new AssertionError();
            }
            lastRaw = saved.get(STATE).copy();
            IItemHandler old = cell.items();
            cell.loadCustomOnly(saved, helper.getLevel().registryAccess());
            cell.processTick();
            helper.assertTrue(cell.quarantined() && cell.progress() == 0 && cell.items().getStackInSlot(0).isEmpty()
                            && old.getStackInSlot(0).isEmpty() && cell.energyStorage().receiveEnergy(48, false) == 0
                            && save(helper, cell).get(STATE).equals(lastRaw),
                    "Unknown/malformed data is preserved opaque, never partly spent: " + variant);
        }
        AABB area = new AABB(cell.getBlockPos()).inflate(0.9);
        helper.getLevel().destroyBlock(cell.getBlockPos(), true);
        cell.recoverOnRemoval();
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        helper.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1
                        && TestStackData.blockEntityData(drops.get(0).getItem()).get(STATE).equals(lastRaw),
                "Only one machine body retains the complete unknown payload");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 240)
    public static void normalDismantlingAndPlacementRetainThermalStateEnergyInputsAndPaidWork(GameTestHelper helper) {
        ElectrochemistryMachineBlockEntity cell = build(helper, POS, Stage.ELECTROLYZE);
        insert(helper, cell, 0, brine());
        int[] supplied = {0};
        boolean[] moved = {false};
        ElectrochemistryMachineBlockEntity[] live = {cell};
        helper.onEachTick(() -> {
            if (supplied[0] < 1_920) supplied[0] += live[0].energyStorage().receiveEnergy(Math.min(48, 1_920 - supplied[0]), false);
            if (moved[0] || live[0].progress() != 25) return;
            moved[0] = true;
            ElectrochemistryMachineBlockEntity old = live[0];
            int energy = old.energyStorage().getEnergyStored();
            helper.assertTrue(Block.getDrops(old.getBlockState(), helper.getLevel(), old.getBlockPos(), old).isEmpty(), "Ordinary loot cannot duplicate the saved machine body");
            AABB area = new AABB(old.getBlockPos()).inflate(0.9);
            helper.getLevel().destroyBlock(old.getBlockPos(), true);
            old.recoverOnRemoval();
            List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
            helper.assertTrue(drops.size() == 1 && TestStackData.hasBlockEntityData(drops.get(0).getItem()), "A single saved body owns all machine contents");
            ItemStack body = drops.get(0).getItem().copy();
            drops.get(0).discard();
            try (GameTestPlayers players = new GameTestPlayers(helper)) {
                var player = players.create();
                BlockPos support = old.getBlockPos().below();
                player.setPos(support.getX() + 0.5, support.getY() + 1, support.getZ() - 2.5);
                player.setItemInHand(InteractionHand.MAIN_HAND, body);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
                helper.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit)).consumesAction()
                                && body.isEmpty(), "Normal placement consumes the sole body with its saved state");
            }
            ElectrochemistryMachineBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
            live[0] = restored;
            helper.assertTrue(!restored.quarantined() && restored.progress() == 25 && restored.temperatureMilliKelvin() == 353_150
                            && restored.energyStorage().getEnergyStored() == energy && !restored.items().getStackInSlot(0).isEmpty(),
                    "Normal block-item loading restores the actual brine, thermal state, FE and paid work");
        });
        helper.runAfterDelay(220, () -> { helper.assertTrue(moved[0], "The real dismantle/placement path ran"); assertCellProducts(helper, live[0]); helper.succeed(); });
    }

    @GameTest(template = "empty", timeoutTicks = 440)
    public static void realHandDriveShaftGeneratorPowersPreheatAndReactionWithNoEnergyInjection(GameTestHelper helper) {
        BlockPos drivePos = new BlockPos(1, 1, 3), shaftPos = new BlockPos(2, 1, 3), generatorPos = new BlockPos(3, 1, 3);
        nativeBlock(helper, drivePos, NativePowerContent.HAND_DRIVE.get());
        nativeBlock(helper, shaftPos, NativePowerContent.NATIVE_SHAFT.get());
        nativeBlock(helper, generatorPos, NativePowerContent.MECHANICAL_GENERATOR.get());
        NativePowerBlockEntity drive = org.astratech.gametest.TestStackData.getBlockEntity(helper, drivePos), generator = org.astratech.gametest.TestStackData.getBlockEntity(helper, generatorPos);
        ElectrochemistryMachineBlockEntity cell = build(helper, new BlockPos(4, 1, 3), Stage.ELECTROLYZE);
        insert(helper, cell, 0, brine());
        GameTestPlayers players = new GameTestPlayers(helper);
        var player = players.create();
        BlockPos absolute = helper.absolutePos(drivePos);
        player.setPos(absolute.getX() + 0.5, absolute.getY() + 1, absolute.getZ() + 0.5);
        int[] cranks = {0};
        boolean[] finished = {false};
        helper.onEachTick(() -> {
            if (finished[0]) return;
            if (cranks[0] < 40 && drive.crank(player)) cranks[0]++;
            if (cranks[0] == 1) {
                int before = drive.storedWork();
                NativePowerNetwork.offer(drive, 4, true);
                helper.assertTrue(drive.storedWork() == before, "Mechanical simulation does not remove hand work");
            }
            if (cell.items().getStackInSlot(3).isEmpty()) return;
            finished[0] = true;
            int remainingFe = cell.energyStorage().getEnergyStored() + generator.storedEnergy()
                    + 12 * (drive.storedWork() + generator.storedWork());
            helper.assertTrue(cranks[0] == 40 && 40 * 4 * 12 == 1_920 + remainingFe && remainingFe == 0
                            && cell.temperatureMilliKelvin() == 353_150 && cell.progress() == 0,
                    "Forty authenticated 4-work hand actions generate exactly 1920 FE: 720 heating + 1200 reaction, counting all reserves");
            assertCellProducts(helper, cell);
            players.close();
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public static void actualSpringPurifiersAndAllFiveReactionStationsCloseEverySourceStream(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(1, 1, 1);
        helper.setBlock(sourcePos, WaterPurificationContent.MINERAL_SPRING.get());
        MineralSpringBlockEntity source = org.astratech.gametest.TestStackData.getBlockEntity(helper, sourcePos);
        CompoundTag saved = source.saveWithoutMetadata();
        saved.getCompound("WaterState").putBoolean("Sampled", true);
        saved.getCompound("WaterState").put("Reserve", NaturalWaterBatch.CODEC.encodeStart(NbtOps.INSTANCE,
                NaturalWaterProfiles.sampleVariant(0, 64_000)).result().orElseThrow());
        source.loadCustomOnly(saved, helper.getLevel().registryAccess());
        List<WaterPurificationBlockEntity> purifiers = new ArrayList<>();
        MaterialLedger[] sourceLedger = {MaterialLedger.EMPTY};
        for (BlockPos position : List.of(new BlockPos(2, 1, 1), new BlockPos(3, 1, 1))) {
            helper.setBlock(position, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            WaterPurificationBlockEntity purifier = org.astratech.gametest.TestStackData.getBlockEntity(helper, position);
            ItemStack drawn = source.itemHandler().extractItem(0, 1, false);
            sourceLedger[0] = sourceLedger[0].plus(WaterBatchPackets.require(drawn).inputLedger());
            helper.assertTrue(purifier.itemHandler().insertItem(0, drawn, false).isEmpty()
                            && purifier.energyStorage().receiveEnergy(200, false) == 200
                            && purifier.energyStorage().receiveEnergy(200, false) == 200,
                    "Two actual finite spring batches enter real purifiers with explicit 400-FE fixtures each");
            purifiers.add(purifier);
        }
        ElectrochemistryMachineBlockEntity mix = build(helper, new BlockPos(1, 1, 3), Stage.PREPARE_BRINE);
        ElectrochemistryMachineBlockEntity cell = build(helper, new BlockPos(2, 1, 3), Stage.ELECTROLYZE);
        ElectrochemistryMachineBlockEntity acid = build(helper, new BlockPos(3, 1, 3), Stage.SYNTHESIZE_AND_ABSORB);
        ElectrochemistryMachineBlockEntity digest = build(helper, new BlockPos(4, 1, 3), Stage.ACID_DIGEST_CALCITE);
        ElectrochemistryMachineBlockEntity carbonate = build(helper, new BlockPos(5, 1, 3), Stage.ABSORB_CARBON_DIOXIDE);
        for (int x : new int[]{4, 5}) {
            helper.setBlock(new BlockPos(x, 0, 3), org.astratech.registry.ModContent.KILN_BRICKS.get());
            helper.setBlock(new BlockPos(x, 2, 3), MaterialBlocks.CHEMICAL_MANIFOLD.get());
        }
        int[] stage = {0}, supplied = {0};
        MaterialLedger[] residual = {MaterialLedger.EMPTY};
        helper.onEachTick(() -> {
            if (stage[0] >= 1 && supplied[0] < 1_920) supplied[0] += cell.energyStorage().receiveEnergy(Math.min(48, 1_920 - supplied[0]), false);
            if (stage[0] == 0 && purifiers.stream().allMatch(p -> p.status() == WaterPurificationBlockEntity.Status.COMPLETE)) {
                MaterialLedger water = MaterialLedger.EMPTY, salt = MaterialLedger.EMPTY, cake = MaterialLedger.EMPTY;
                for (WaterPurificationBlockEntity purifier : purifiers) {
                    water = water.plus(read(purifier.itemHandler().extractItem(WaterPurificationBlockEntity.DISTILLATE, 1, false)));
                    salt = salt.plus(read(purifier.itemHandler().extractItem(WaterPurificationBlockEntity.SALT, 1, false)));
                    cake = cake.plus(read(purifier.itemHandler().extractItem(WaterPurificationBlockEntity.CAKE, 1, false)));
                    residual[0] = residual[0].plus(read(purifier.itemHandler().extractItem(WaterPurificationBlockEntity.RESIDUAL, 1, false)));
                }
                insert(helper, mix, 0, ImpurityMaterials.create(salt));
                insert(helper, mix, 1, ImpurityMaterials.create(water));
                insert(helper, digest, 1, ImpurityMaterials.create(cake));
                stage[0] = 1;
            }
            if (stage[0] == 1 && !mix.items().getStackInSlot(3).isEmpty()) {
                insert(helper, cell, 0, mix.items().extractItem(3, 1, false));
                MaterialLedger waterTail = read(mix.items().extractItem(1, 1, false));
                MaterialLedger.Partition absorptionWater = waterTail.partition(166_356L);
                MaterialLedger.Partition coolant = absorptionWater.remainder().partition(1_700_000L);
                insert(helper, acid, 2, ImpurityMaterials.create(absorptionWater.portion()));
                insert(helper, acid, 4, ImpurityMaterials.create(coolant.portion()));
                if (!coolant.remainder().amountsMicrograms().isEmpty()) {
                    insert(helper, mix, 1, ImpurityMaterials.create(coolant.remainder()));
                }
                stage[0] = 2;
            }
            if (stage[0] == 2 && !cell.items().getStackInSlot(3).isEmpty()) {
                insert(helper, carbonate, 0, cell.items().extractItem(3, 1, false));
                insert(helper, acid, 0, cell.items().extractItem(5, 1, false));
                insert(helper, acid, 1, cell.items().extractItem(4, 1, false));
                helper.assertTrue(acid.energyStorage().receiveEnergy(ControlledAbsorptionProcess.CONTROL_FE, false)
                                == ControlledAbsorptionProcess.CONTROL_FE,
                        "The controlled absorption route receives exactly its one specified 12 FE control allowance");
                stage[0] = 3;
            }
            if (stage[0] == 3 && !acid.items().getStackInSlot(3).isEmpty()) {
                insert(helper, digest, 0, acid.items().extractItem(3, 1, false));
                stage[0] = 4;
            }
            if (stage[0] == 4 && !digest.items().getStackInSlot(4).isEmpty()) {
                insert(helper, carbonate, 1, digest.items().extractItem(4, 1, false));
                stage[0] = 5;
            }
            if (stage[0] == 5 && !carbonate.items().getStackInSlot(3).isEmpty()) {
                stage[0] = 6;
                MaterialLedger finalMatter = residual[0];
                for (ElectrochemistryMachineBlockEntity station : List.of(mix, cell, acid, digest, carbonate)) {
                    for (int slot = 0; slot < 6; slot++) {
                        ItemStack stack = station.items().getStackInSlot(slot);
                        if (!stack.isEmpty()) finalMatter = finalMatter.plus(read(stack));
                    }
                }
                helper.assertTrue(read(carbonate.items().getStackInSlot(3)).totalMicrograms() == 839_356
                                && read(digest.items().getStackInSlot(3)).totalMicrograms() == 327_000
                                && read(digest.items().getStackInSlot(1)).totalMicrograms() == 100_000
                                && acid.items().getStackInSlot(2).isEmpty()
                                && read(acid.items().getStackInSlot(4)).totalMicrograms() == 200_000L
                                && ThermalWaterPackets.ledger(acid.items().getStackInSlot(5)).totalMicrograms() == 1_500_000L
                                && finalMatter.totalMicrograms() == 1_996_850_000L
                                && finalMatter.elementalComposition().equals(sourceLedger[0].elementalComposition())
                                && source.remainingMillibuckets() == 62_000 && supplied[0] == 1_920
                                && cell.energyStorage().getEnergyStored() == 0,
                        "Two real source draws pass through two actual purifiers and all five machines, retaining both salts, all unused water/calcite and residual water");
                helper.succeed();
            }
        });
    }

    private static ElectrochemistryMachineBlockEntity build(GameTestHelper helper, BlockPos pos, Stage stage) {
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, ElectrochemistryMachineContent.block(stage));
        if (stage == Stage.PREPARE_BRINE) ElectrochemistryFixtures.filter(helper, pos, Direction.WEST);
        if (stage == Stage.ELECTROLYZE) ElectrochemistryFixtures.gasLines(helper, pos, Direction.NORTH, Direction.SOUTH);
        ElectrochemistryMachineBlockEntity machine = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        helper.assertTrue(machine != null && org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), Direction.UP) == machine.items()
                        && org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), Direction.DOWN) == machine.energyStorage(),
                "The real registered station owns both public capabilities");
        return machine;
    }
    private static void nativeBlock(GameTestHelper helper, BlockPos pos, NativePowerBlock block) {
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
    }
    private static void insert(GameTestHelper helper, ElectrochemistryMachineBlockEntity machine, int slot, ItemStack stack) {
        helper.assertTrue(!stack.isEmpty() && machine.items().insertItem(slot, stack.copy(), true).isEmpty()
                        && machine.items().getStackInSlot(slot).isEmpty() && machine.items().insertItem(slot, stack.copy(), false).isEmpty(),
                "A complete checked actual stack enters its required feed channel; simulation makes no inventory changes");
    }
    private static CompoundTag save(GameTestHelper helper, ElectrochemistryMachineBlockEntity machine) { return machine.saveWithFullMetadata(); }
    private static void putStack(GameTestHelper helper, CompoundTag saved, int slot, ItemStack stack) {
        CompoundTag entry = TestStackData.save(stack);
        entry.putInt("Slot", slot);
        ListTag items = saved.getCompound(STATE).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        int index = 0;
        while (index < items.size() && items.getCompound(index).getInt("Slot") < slot) index++;
        items.add(index, entry);
    }
    private static ElectrochemistryMachineBlockEntity reload(GameTestHelper helper, ElectrochemistryMachineBlockEntity old, CompoundTag saved) {
        BlockEntity decoded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(decoded instanceof ElectrochemistryMachineBlockEntity, "The registered station type decodes its saved body");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(decoded);
        ElectrochemistryMachineBlockEntity restored = (ElectrochemistryMachineBlockEntity) decoded;
        helper.assertTrue(!restored.quarantined(), "Canonical station state loads without quarantine");
        return restored;
    }
    private static void assertCellProducts(GameTestHelper helper, ElectrochemistryMachineBlockEntity cell) {
        helper.assertTrue(read(cell.items().getStackInSlot(3)).totalMicrograms() == 795_356
                        && WetGasBatchPackets.require(cell.items().getStackInSlot(4), GasBatchPackets.Species.CHLORINE).gasMicrograms() == 71_000
                        && WetGasBatchPackets.require(cell.items().getStackInSlot(5), GasBatchPackets.Species.HYDROGEN).gasMicrograms() == 2_000
                        && WetGasBatchPackets.require(cell.items().getStackInSlot(4)).waterMicrograms() == 15_822
                        && WetGasBatchPackets.require(cell.items().getStackInSlot(5)).waterMicrograms() == 15_822,
                "Separate liquid, wet anode Cl2 and wet cathode H2 ports contain exactly one conserved pulse");
    }
    private static ItemStack brine() {
        return ElectrochemistryProcess.prepareBrine(pure(MaterialCatalog.SODIUM_CHLORIDE, 234_000), pure(MaterialCatalog.WATER, 666_000)).product(Port.PREPARED_BRINE);
    }
    private static ItemStack wetHydrogen() {
        return ElectrochemistryProcess.electrolyze(brine(), 353_150).product(Port.CATHODE_HYDROGEN);
    }
    private static ItemStack wetChlorine() {
        return ElectrochemistryProcess.electrolyze(brine(), 353_150).product(Port.ANODE_CHLORINE);
    }
    private static void occupyOutput(GameTestHelper helper, ElectrochemistryMachineBlockEntity machine, int slot, ItemStack stack) {
        CompoundTag saved = save(helper, machine);
        putStack(helper, saved, slot, stack);
        machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
    }
    private static boolean rejectsOrdinaryMaterialRead(ItemStack stack) {
        try {
            ElectrochemistryProcess.read(stack.copy());
            return false;
        } catch (IllegalArgumentException | ArithmeticException rejected) {
            return true;
        }
    }
    private static ItemStack pure(MaterialIdentity identity, long mass) { return ImpurityMaterials.create(ElectrochemistryMaterials.compoundLedger(identity, mass)); }
    private static MaterialLedger read(ItemStack stack) { return ThermalWaterPackets.isPacket(stack)
            ? ThermalWaterPackets.ledger(stack) : ElectrochemistryProcess.read(stack); }
}
