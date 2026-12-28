package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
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
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;

/** Historical absorber states captured from the real v1 runtime before controlled processing. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ControlledAbsorptionGameTests {
    private static final String STATE = ElectrochemistryMachineBlockEntity.STATE_KEY;
    private static final BlockPos POS = new BlockPos(3, 2, 3);

    private ControlledAbsorptionGameTests() { }

    @GameTest(template = "empty", batch = "controlled_absorption_process")
    public static void controlledPlanPreservesFourFeedLedgersAndStrictFixedThermalPacket(GameTestHelper helper) {
        ItemStack hydrogen = wetHydrogen();
        ItemStack chlorine = wetChlorine();
        ItemStack absorptionWater = pure(MaterialCatalog.WATER, 166_356);
        MaterialLedger coolantSourceLots = coolantSourceLots();
        MaterialLedger.Partition coolantSplit = coolantSourceLots.partition(ThermalWaterPackets.COOLANT_MICROGRAMS);
        ItemStack coldCoolant = ImpurityMaterials.create(coolantSourceLots);
        ControlledAbsorptionProcess.Plan plan = ControlledAbsorptionProcess.synthesizeAndAbsorb(
                hydrogen, chlorine, absorptionWater, coldCoolant);

        List<ItemStack> inputs = plan.inputs();
        List<ItemStack> products = plan.products();
        List<ItemStack> remainders = plan.remainders();
        ItemStack acid = plan.product(ProductPort.HYDROCHLORIC_ACID_SOLUTION);
        ItemStack warmWater = plan.product(ProductPort.WARM_WATER);
        ThermalWaterPackets.Batch thermal = ThermalWaterPackets.require(warmWater);
        CompoundTag thermalFields = MaterialStackData.customData(warmWater)
                .getCompound("ThermalWaterBatch");
        MaterialLedger inputLedger = sum(inputs);
        MaterialLedger accounted = sum(products).plus(sum(remainders));
        CompoundTag snapshot = plan.snapshot(helper.getLevel().registryAccess());
        ListTag savedProducts = snapshot.getList("Products", Tag.TAG_COMPOUND);
        ListTag savedRemainders = snapshot.getList("Remainders", Tag.TAG_COMPOUND);
        ItemStack savedAcid = savedProducts.size() == 2
                ? TestStackData.load(savedProducts.getCompound(0)) : ItemStack.EMPTY;
        ItemStack savedWarmWater = savedProducts.size() == 2
                ? TestStackData.load(savedProducts.getCompound(1)) : ItemStack.EMPTY;
        ElectrochemistryMachineBlockEntity machine = build(helper, POS);

        helper.assertTrue(inputs.size() == 4 && products.size() == 2 && remainders.size() == 4
                        && plan.productPorts().equals(List.of(ProductPort.HYDROCHLORIC_ACID_SOLUTION, ProductPort.WARM_WATER))
                        && plan.workTicks() == ControlledAbsorptionProcess.PREPARATION_TICKS
                        && plan.controlFe() == ControlledAbsorptionProcess.CONTROL_FE
                        && plan.heatAbsorbedMilliJoules() == ThermalWaterPackets.HEAT_ABSORBED_MILLIJOULES
                        && inputLedger.elementalComposition().equals(accounted.elementalComposition()),
                "The four-feed plan conserves every input lot through two products and four input-channel remainders");
        helper.assertTrue(ElectrochemistryProcess.read(acid).totalMicrograms() == 271_000
                        && coolantSourceLots.amountsMicrograms().size() == 2
                        && thermal.sourceLedger().equals(coolantSplit.portion())
                        && thermal.sourceLedger().amountsMicrograms().size() == 2
                        && thermal.inputTemperatureMilliKelvin() == ThermalWaterPackets.INLET_TEMPERATURE_MILLIKELVIN
                        && thermal.outputTemperatureMilliKelvin() == ThermalWaterPackets.OUTLET_TEMPERATURE_MILLIKELVIN
                        && thermal.heatAbsorbedMilliJoules() == ThermalWaterPackets.HEAT_ABSORBED_MILLIJOULES
                        && thermalFields.getString("Model").equals(ThermalWaterPackets.MODEL)
                        && thermalFields.getString("Producer").equals(ThermalWaterPackets.PRODUCER.toString())
                        && thermalFields.getInt("ProcessVersion") == ThermalWaterPackets.VERSION
                        && thermalFields.getLong("SpecificHeatJoulesPerKilogramKelvin")
                                == ThermalWaterPackets.SPECIFIC_HEAT_JOULES_PER_KILOGRAM_KELVIN
                        && thermalFields.getLong("MassMicrograms") == ThermalWaterPackets.COOLANT_MICROGRAMS
                        && machine.items().isItemValid(4, coldCoolant)
                        && !machine.items().isItemValid(4, warmWater)
                        && snapshot.getInt("ProcessVersion") == ControlledAbsorptionProcess.VERSION
                        && snapshot.getString("Model").equals(ControlledAbsorptionProcess.MODEL)
                        && snapshot.getLong("HeatAbsorbedMilliJoules") == ThermalWaterPackets.HEAT_ABSORBED_MILLIJOULES
                        && ItemStack.matches(savedAcid, products.get(0))
                        && ItemStack.matches(savedWarmWater, products.get(1))
                        && savedRemainders.size() == 1 && savedRemainders.getCompound(0).getInt("InputChannel") == 4
                        && ElectrochemistryProcess.read(remainders.get(3)).equals(coolantSplit.remainder())
                        && ElectrochemistryProcess.read(remainders.get(3)).amountsMicrograms().size() == 2,
                "The acid and warm-water packet preserve both source lots, their exact split, fixed heat and saved process state");

        ItemStack alteredHeat = warmWater.copy();
        CompoundTag changedHeatData = MaterialStackData.customData(alteredHeat);
        changedHeatData.getCompound("ThermalWaterBatch").putLong("HeatAbsorbedMilliJoules",
                ThermalWaterPackets.HEAT_ABSORBED_MILLIJOULES + 1);
        MaterialStackData.setCustomData(alteredHeat, changedHeatData);
        ItemStack unknownEnvelope = warmWater.copy();
        CompoundTag changedEnvelope = MaterialStackData.customData(unknownEnvelope);
        changedEnvelope.putString("Unrecognized", "must not downgrade to ordinary water");
        MaterialStackData.setCustomData(unknownEnvelope, changedEnvelope);
        boolean rejectsWarmCoolant = rejects(() -> ControlledAbsorptionProcess.synthesizeAndAbsorb(
                hydrogen, chlorine, absorptionWater, warmWater));
        helper.assertTrue(ThermalWaterPackets.requireColdWater(remainders.get(3)).equals(coolantSplit.remainder())
                        && machine.items().isItemValid(4, remainders.get(3))
                        && rejects(() -> ControlledAbsorptionProcess.synthesizeAndAbsorb(
                                hydrogen, chlorine, absorptionWater, remainders.get(3))),
                "A real sub-dose coolant tail remains valid stored water but cannot start another cooled reaction");
        helper.assertTrue(ThermalWaterPackets.isPacket(alteredHeat)
                        && rejects(() -> ThermalWaterPackets.require(alteredHeat))
                        && ThermalWaterPackets.isPacket(unknownEnvelope)
                        && rejects(() -> ThermalWaterPackets.require(unknownEnvelope))
                        && rejects(() -> ElectrochemistryProcess.read(warmWater.copy()))
                        && rejects(() -> MaterialStackPacking.readCanonicalStack(warmWater.copy()))
                        && rejects(() -> WaterBatchPackets.require(warmWater.copy()))
                        && rejectsWarmCoolant,
                "Tampered or unknown thermal envelopes fail closed and no ordinary water or cold-feed reader accepts them");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "controlled_absorption_legacy")
    public static void realLegacyAbsorberStatesRemainOpaqueThroughReloadAndDismantle(GameTestHelper helper) throws Exception {
        int index = 0;
        for (String evidence : LEGACY_V1) {
            CompoundTag legacy = TagParser.parseTag(evidence);
            CompoundTag raw = legacy.getCompound(STATE).copy();
            long savedClock = Math.max(raw.getLong("LastProcessTick"), raw.getLong("ReceiveTick"));
            ((net.minecraft.world.level.storage.ServerLevelData) helper.getLevel().getLevelData())
                    .setGameTime(Math.max(helper.getLevel().getGameTime(), savedClock) + 1);

            ElectrochemistryMachineBlockEntity absorber = build(helper, POS);
            IItemHandler oldItems = absorber.items();
            IEnergyStorage oldPower = absorber.energyStorage();
            absorber.loadCustomOnly(legacy, helper.getLevel().registryAccess());
            absorber.processTick();
            helper.assertTrue(absorber.quarantined() && absorber.progress() == 0
                            && absorber.items().getStackInSlot(0).isEmpty()
                            && oldItems.getStackInSlot(0).isEmpty()
                            && oldPower.receiveEnergy(12, false) == 0
                            && absorber.saveWithFullMetadata().get(STATE).equals(raw),
                    "Captured v1 absorber state is sealed as its exact raw payload: " + index);

            CompoundTag metadata = absorber.saveWithFullMetadata();
            helper.getLevel().removeBlockEntity(absorber.getBlockPos());
            BlockEntity decoded = BlockEntity.loadStatic(absorber.getBlockPos(), absorber.getBlockState(), metadata);
            helper.assertTrue(decoded instanceof ElectrochemistryMachineBlockEntity,
                    "The registered absorber decoder retains the legacy body");
            helper.getLevel().setBlockEntity(decoded);
            decoded.onLoad();
            ElectrochemistryMachineBlockEntity restored = (ElectrochemistryMachineBlockEntity) decoded;
            AABB area = new AABB(restored.getBlockPos()).inflate(0.9);
            helper.getLevel().destroyBlock(restored.getBlockPos(), true);
            restored.recoverOnRemoval();
            List<ItemEntity> bodies = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
            helper.assertTrue(bodies.size() == 1 && TestStackData.hasBlockEntityData(bodies.get(0).getItem())
                            && TestStackData.blockEntityData(bodies.get(0).getItem()).get(STATE).equals(raw),
                    "The exact opaque historical state survives a real reload and produces one recovery body: " + index);
            bodies.forEach(ItemEntity::discard);
            index++;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 12)
    public static void occupiedWarmWaterOutletPreventsAnyControlPaymentOrInputConsumption(GameTestHelper helper) {
        ItemStack hydrogen = wetHydrogen();
        ItemStack chlorine = wetChlorine();
        ItemStack absorptionWater = pure(MaterialCatalog.WATER, 166_356);
        ItemStack coolant = ImpurityMaterials.create(coolantSourceLots());
        ControlledAbsorptionProcess.Plan plan = ControlledAbsorptionProcess.synthesizeAndAbsorb(
                hydrogen, chlorine, absorptionWater, coolant);
        ItemStack blocker = plan.product(ProductPort.WARM_WATER);
        ElectrochemistryMachineBlockEntity machine = build(helper, POS);
        insert(helper, machine, 0, hydrogen);
        insert(helper, machine, 1, chlorine);
        insert(helper, machine, 2, absorptionWater);
        insert(helper, machine, 4, coolant);

        CompoundTag saved = machine.saveWithFullMetadata();
        putStack(helper, saved, 5, blocker);
        machine.loadCustomOnly(saved, helper.getLevel().registryAccess());
        helper.assertTrue(machine.energyStorage().receiveEnergy(12, false) == 12,
                "The machine accepts its one control allowance before the blocked-start check");

        helper.runAfterDelay(4, () -> {
            helper.assertTrue(machine.result() == ElectrochemistryMachineBlockEntity.Result.OUTPUT_BLOCKED
                            && machine.progress() == 0
                            && machine.energyStorage().getEnergyStored() == 12
                            && ItemStack.matches(machine.items().getStackInSlot(0), hydrogen)
                            && ItemStack.matches(machine.items().getStackInSlot(1), chlorine)
                            && ItemStack.matches(machine.items().getStackInSlot(2), absorptionWater)
                            && ItemStack.matches(machine.items().getStackInSlot(4), coolant)
                            && machine.items().getStackInSlot(3).isEmpty()
                            && ItemStack.matches(machine.items().getStackInSlot(5), blocker),
                    "A warm-water outlet obstruction reserves no inputs, paid progress or control FE");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 150)
    public static void dismantlingAndReplacingAnAbsorberRestoresPaidWorkAndExpiresOldCapabilities(GameTestHelper helper) {
        ItemStack hydrogen = wetHydrogen();
        ItemStack chlorine = wetChlorine();
        ItemStack absorptionWater = pure(MaterialCatalog.WATER, 166_356);
        MaterialLedger coolantLedger = coolantSourceLots();
        ItemStack coolant = ImpurityMaterials.create(coolantLedger);
        MaterialLedger.Partition expectedCoolant = coolantLedger.partition(ThermalWaterPackets.COOLANT_MICROGRAMS);
        ControlledAbsorptionProcess.Plan expected = ControlledAbsorptionProcess.synthesizeAndAbsorb(
                hydrogen, chlorine, absorptionWater, coolant);
        ElectrochemistryMachineBlockEntity absorber = build(helper, POS);
        insert(helper, absorber, 0, hydrogen);
        insert(helper, absorber, 1, chlorine);
        insert(helper, absorber, 2, absorptionWater);
        insert(helper, absorber, 4, coolant);
        helper.assertTrue(absorber.energyStorage().receiveEnergy(12, false) == 12,
                "One absorber control allowance is supplied before paid work begins");

        int[] phase = {0};
        ElectrochemistryMachineBlockEntity[] live = {absorber};
        helper.onEachTick(() -> {
            ElectrochemistryMachineBlockEntity current = live[0];
            if (phase[0] == 0 && current.progress() == 25) {
                IItemHandler retiredItems = current.items();
                IEnergyStorage retiredPower = current.energyStorage();
                BlockPos support = current.getBlockPos().below();
                AABB area = new AABB(current.getBlockPos()).inflate(0.9);
                helper.assertTrue(Block.getDrops(current.getBlockState(), helper.getLevel(), current.getBlockPos(), current).isEmpty(),
                        "Ordinary block loot cannot duplicate the stateful absorber body");
                helper.getLevel().destroyBlock(current.getBlockPos(), true);
                current.recoverOnRemoval();
                List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area);
                helper.assertTrue(drops.size() == 1 && TestStackData.hasBlockEntityData(drops.get(0).getItem()),
                        "Dismantling releases exactly one absorber carrying its complete saved state");
                ItemStack body = drops.get(0).getItem().copy();
                drops.get(0).discard();
                try (GameTestPlayers players = new GameTestPlayers(helper)) {
                    Player player = players.create();
                    player.setPos(support.getX() + 0.5, support.getY() + 1, support.getZ() - 2.5);
                    player.setItemInHand(InteractionHand.MAIN_HAND, body);
                    BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0),
                            Direction.UP, support, false);
                    helper.assertTrue(((BlockItem) body.getItem()).place(
                                    new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit)).consumesAction()
                                    && body.isEmpty(),
                            "Normal survival placement consumes the one recovered absorber body");
                }
                ElectrochemistryMachineBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
                live[0] = restored;
                helper.assertTrue(restored != null && !restored.quarantined() && restored.progress() == 25
                                && restored.energyStorage().getEnergyStored() == 0
                                && ItemStack.matches(restored.items().getStackInSlot(0), hydrogen)
                                && ItemStack.matches(restored.items().getStackInSlot(1), chlorine)
                                && ItemStack.matches(restored.items().getStackInSlot(2), absorptionWater)
                                && ItemStack.matches(restored.items().getStackInSlot(4), coolant)
                                && retiredItems.getStackInSlot(0).isEmpty()
                                && retiredPower.receiveEnergy(12, false) == 0,
                        "Normal placement resumes the paid four-feed batch and invalidates the removed block's capabilities");
                phase[0] = 1;
                return;
            }
            if (phase[0] == 1 && !current.items().getStackInSlot(3).isEmpty()) {
                ThermalWaterPackets.Batch warm = ThermalWaterPackets.require(current.items().getStackInSlot(5));
                helper.assertTrue(current.progress() == 0
                                && warm.sourceLedger().equals(expectedCoolant.portion())
                                && ElectrochemistryProcess.read(current.items().getStackInSlot(4))
                                        .equals(expectedCoolant.remainder())
                                && ItemStack.matches(current.items().getStackInSlot(3), expected.product(ProductPort.HYDROCHLORIC_ACID_SOLUTION))
                                && current.energyStorage().getEnergyStored() == 0,
                        "The restored batch commits both products and keeps the exact complementary source-lot tail");
                phase[0] = 2;
                helper.succeed();
            }
        });
        helper.runAfterDelay(145, () -> helper.assertTrue(phase[0] == 2,
                "The real absorber dismantle, normal placement and resumed process complete within the expected window"));
    }

    private static ElectrochemistryMachineBlockEntity build(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, ElectrochemistryMachineContent.block(Stage.SYNTHESIZE_AND_ABSORB));
        ElectrochemistryMachineBlockEntity absorber = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        helper.assertTrue(absorber != null
                        && org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), Direction.UP) == absorber.items()
                        && org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), Direction.DOWN) == absorber.energyStorage(),
                "The actual fixed absorber exposes its registered capabilities");
        return absorber;
    }

    private static void insert(GameTestHelper helper, ElectrochemistryMachineBlockEntity machine, int slot, ItemStack stack) {
        helper.assertTrue(!stack.isEmpty() && machine.items().insertItem(slot, stack.copy(), true).isEmpty()
                        && machine.items().insertItem(slot, stack.copy(), false).isEmpty(),
                "The complete validated material packet enters its actual absorber feed port");
    }

    private static void putStack(GameTestHelper helper, CompoundTag saved, int slot, ItemStack stack) {
        CompoundTag entry = TestStackData.save(stack);
        entry.putInt("Slot", slot);
        ListTag items = saved.getCompound(STATE).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        int index = 0;
        while (index < items.size() && items.getCompound(index).getInt("Slot") < slot) index++;
        items.add(index, entry);
    }

    private static MaterialLedger sum(List<ItemStack> stacks) {
        MaterialLedger total = MaterialLedger.EMPTY;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                total = total.plus(ThermalWaterPackets.isPacket(stack)
                        ? ThermalWaterPackets.ledger(stack) : ElectrochemistryProcess.read(stack));
            }
        }
        return total;
    }

    private static ItemStack wetHydrogen() {
        return ElectrochemistryProcess.electrolyze(brine(), 353_150).product(Port.CATHODE_HYDROGEN);
    }

    private static ItemStack wetChlorine() {
        return ElectrochemistryProcess.electrolyze(brine(), 353_150).product(Port.ANODE_CHLORINE);
    }

    private static ItemStack brine() {
        return ElectrochemistryProcess.prepareBrine(pure(MaterialCatalog.SODIUM_CHLORIDE, 234_000),
                pure(MaterialCatalog.WATER, 666_000)).product(Port.PREPARED_BRINE);
    }

    private static MaterialLedger coolantSourceLots() {
        return ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 900_000)
                .plus(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, 800_000));
    }

    private static ItemStack pure(MaterialIdentity identity, long mass) {
        return ImpurityMaterials.create(ElectrochemistryMaterials.compoundLedger(identity, mass));
    }

    private static boolean rejects(Runnable reader) {
        try {
            reader.run();
            return false;
        } catch (RuntimeException expected) {
            return true;
        }
    }

    // Actual v1 absorber block-entity saves captured 2026-12-12; manifest records the runtime and hashes.
    // The old implementation consumed zero FE and had no coolant port. These are historical raw states,
    // never synthetic paid-work migration fixtures.
    private static final List<String> LEGACY_V1 = legacyV1();

    private static List<String> legacyV1() {
        return new ArrayList<>(List.of(
                                // idle-v1.snbt SHA256 8bde2b6f0da83dcd138d82a59fabbd8a08431439aec9e808e2ba8491b5aec5b8
                """
                {ElectrochemistryMachineState:{Batch:{},Energy:0,Inventory:{Items:[],Size:6},LastProcessTick:-9223372036854775808L,ReceiveTick:-9223372036854775808L,ReceivedThisTick:0,Stage:"SYNTHESIZE_AND_ABSORB",TemperatureMilliKelvin:293150,Version:1}}
                """,
                                // preparing-v1.snbt SHA256 cf179087bb47e5ae9b147d9277c6845e554c65fe80b8fab05083907167da8e3a
                """
                {ElectrochemistryMachineState:{Batch:{Definition:{Duration:100,Id:"astratech:hydrogen_chlorine_synthesis_absorption",Input:"compound|astratech:water#standard{element|astratech:hydrogen#pure{}=1758;element|astratech:oxygen#pure{}=14064;}=31644;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=18484;element|astratech:oxygen#pure{}=147872;}=166356;element|astratech:chlorine#pure{}=71000;element|astratech:hydrogen#pure{}=2000;",Output0:"mixture|astratech:hydrochloric_acid_solution#process{compound|astratech:hydrogen_chloride#standard{element|astratech:chlorine#pure{}=71000;element|astratech:hydrogen#pure{}=2000;}=73000;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=1758;element|astratech:oxygen#pure{}=14064;}=31644;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=18484;element|astratech:oxygen#pure{}=147872;}=166356;}=271000;",OutputCount:1,Rule:"EXPLICIT_TRANSFORMATION"},Duration:100,InputSnapshot:{Definition:{Duration:100,Id:"astratech:hydrogen_chlorine_synthesis_absorption",Input:"compound|astratech:water#standard{element|astratech:hydrogen#pure{}=1758;element|astratech:oxygen#pure{}=14064;}=31644;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=18484;element|astratech:oxygen#pure{}=147872;}=166356;element|astratech:chlorine#pure{}=71000;element|astratech:hydrogen#pure{}=2000;",Output0:"mixture|astratech:hydrochloric_acid_solution#process{compound|astratech:hydrogen_chloride#standard{element|astratech:chlorine#pure{}=71000;element|astratech:hydrogen#pure{}=2000;}=73000;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=1758;element|astratech:oxygen#pure{}=14064;}=31644;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=18484;element|astratech:oxygen#pure{}=147872;}=166356;}=271000;",OutputCount:1,Rule:"EXPLICIT_TRANSFORMATION"},Inputs:[{components:{"astratech:impurity_contents":[{amount_micrograms:15822L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:2000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}}],"minecraft:custom_data":{WetGasBatch:{GasMassMicrograms:2000L,MassBasis:"project_game_formula_v1",MicrogramsPerMole:2000000L,Model:"binary_wet_diaphragm_80c_v2",MolesDenominator:1000L,MolesNumerator:1L,Phase:"wet_gas",Process:"astratech:diaphragm_brine_electrolysis",ProcessVersion:2,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:353150,Species:"H2",TotalMassMicrograms:17822L,WaterMassMicrograms:15822L},WetGasPacketVersion:2}},count:1,id:"astratech:impurity"},{components:{"astratech:impurity_contents":[{amount_micrograms:15822L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:71000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:chlorine"}}}],"minecraft:custom_data":{WetGasBatch:{GasMassMicrograms:71000L,MassBasis:"project_game_formula_v1",MicrogramsPerMole:71000000L,Model:"binary_wet_diaphragm_80c_v2",MolesDenominator:1000L,MolesNumerator:1L,Phase:"wet_gas",Process:"astratech:diaphragm_brine_electrolysis",ProcessVersion:2,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:353150,Species:"Cl2",TotalMassMicrograms:86822L,WaterMassMicrograms:15822L},WetGasPacketVersion:2}},count:1,id:"astratech:impurity"},{components:{"astratech:impurity_contents":[{amount_micrograms:166356L,lot:{constituents:[{amount_micrograms:18484L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:147872L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}}]},count:1,id:"astratech:impurity"}],Model:"binary_wet_diaphragm_80c_v2",PaidWork:0,ProcessVersion:2,Products:[{components:{"astratech:impurity_contents":[{amount_micrograms:271000L,lot:{constituents:[{amount_micrograms:73000L,lot:{constituents:[{amount_micrograms:71000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:chlorine"}}},{amount_micrograms:2000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:hydrogen_chloride"}}},{amount_micrograms:31644L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:166356L,lot:{constituents:[{amount_micrograms:18484L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:147872L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}}],identity:{grade:"process",kind:"mixture",material_id:"astratech:hydrochloric_acid_solution"}}}]},count:1,id:"astratech:impurity"}],Remainders:[],RequiredFe:0,TemperatureMilliKelvin:0},Progress:25,Recipe:"astratech:hydrogen_chlorine_synthesis_absorption"},Energy:0,Inventory:{Items:[{Slot:0,components:{"astratech:impurity_contents":[{amount_micrograms:15822L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:2000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}}],"minecraft:custom_data":{WetGasBatch:{GasMassMicrograms:2000L,MassBasis:"project_game_formula_v1",MicrogramsPerMole:2000000L,Model:"binary_wet_diaphragm_80c_v2",MolesDenominator:1000L,MolesNumerator:1L,Phase:"wet_gas",Process:"astratech:diaphragm_brine_electrolysis",ProcessVersion:2,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:353150,Species:"H2",TotalMassMicrograms:17822L,WaterMassMicrograms:15822L},WetGasPacketVersion:2}},count:1,id:"astratech:impurity"},{Slot:1,components:{"astratech:impurity_contents":[{amount_micrograms:15822L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:71000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:chlorine"}}}],"minecraft:custom_data":{WetGasBatch:{GasMassMicrograms:71000L,MassBasis:"project_game_formula_v1",MicrogramsPerMole:71000000L,Model:"binary_wet_diaphragm_80c_v2",MolesDenominator:1000L,MolesNumerator:1L,Phase:"wet_gas",Process:"astratech:diaphragm_brine_electrolysis",ProcessVersion:2,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:353150,Species:"Cl2",TotalMassMicrograms:86822L,WaterMassMicrograms:15822L},WetGasPacketVersion:2}},count:1,id:"astratech:impurity"},{Slot:2,components:{"astratech:impurity_contents":[{amount_micrograms:166356L,lot:{constituents:[{amount_micrograms:18484L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:147872L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}}]},count:1,id:"astratech:impurity"}],Size:6},LastProcessTick:80L,ReceiveTick:-9223372036854775808L,ReceivedThisTick:0,Stage:"SYNTHESIZE_AND_ABSORB",TemperatureMilliKelvin:293150,Version:1}}
                """,
                                // ready-v1.snbt SHA256 c13522bacfc9d20add32f5712acf7055bf6acf52d7a4434fc1239e605464cd15
                """
                {ElectrochemistryMachineState:{Batch:{Definition:{Duration:100,Id:"astratech:hydrogen_chlorine_synthesis_absorption",Input:"compound|astratech:water#standard{element|astratech:hydrogen#pure{}=1758;element|astratech:oxygen#pure{}=14064;}=31644;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=18484;element|astratech:oxygen#pure{}=147872;}=166356;element|astratech:chlorine#pure{}=71000;element|astratech:hydrogen#pure{}=2000;",Output0:"mixture|astratech:hydrochloric_acid_solution#process{compound|astratech:hydrogen_chloride#standard{element|astratech:chlorine#pure{}=71000;element|astratech:hydrogen#pure{}=2000;}=73000;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=1758;element|astratech:oxygen#pure{}=14064;}=31644;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=18484;element|astratech:oxygen#pure{}=147872;}=166356;}=271000;",OutputCount:1,Rule:"EXPLICIT_TRANSFORMATION"},Duration:100,InputSnapshot:{Definition:{Duration:100,Id:"astratech:hydrogen_chlorine_synthesis_absorption",Input:"compound|astratech:water#standard{element|astratech:hydrogen#pure{}=1758;element|astratech:oxygen#pure{}=14064;}=31644;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=18484;element|astratech:oxygen#pure{}=147872;}=166356;element|astratech:chlorine#pure{}=71000;element|astratech:hydrogen#pure{}=2000;",Output0:"mixture|astratech:hydrochloric_acid_solution#process{compound|astratech:hydrogen_chloride#standard{element|astratech:chlorine#pure{}=71000;element|astratech:hydrogen#pure{}=2000;}=73000;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=1758;element|astratech:oxygen#pure{}=14064;}=31644;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=18484;element|astratech:oxygen#pure{}=147872;}=166356;}=271000;",OutputCount:1,Rule:"EXPLICIT_TRANSFORMATION"},Inputs:[{components:{"astratech:impurity_contents":[{amount_micrograms:15822L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:2000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}}],"minecraft:custom_data":{WetGasBatch:{GasMassMicrograms:2000L,MassBasis:"project_game_formula_v1",MicrogramsPerMole:2000000L,Model:"binary_wet_diaphragm_80c_v2",MolesDenominator:1000L,MolesNumerator:1L,Phase:"wet_gas",Process:"astratech:diaphragm_brine_electrolysis",ProcessVersion:2,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:353150,Species:"H2",TotalMassMicrograms:17822L,WaterMassMicrograms:15822L},WetGasPacketVersion:2}},count:1,id:"astratech:impurity"},{components:{"astratech:impurity_contents":[{amount_micrograms:15822L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:71000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:chlorine"}}}],"minecraft:custom_data":{WetGasBatch:{GasMassMicrograms:71000L,MassBasis:"project_game_formula_v1",MicrogramsPerMole:71000000L,Model:"binary_wet_diaphragm_80c_v2",MolesDenominator:1000L,MolesNumerator:1L,Phase:"wet_gas",Process:"astratech:diaphragm_brine_electrolysis",ProcessVersion:2,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:353150,Species:"Cl2",TotalMassMicrograms:86822L,WaterMassMicrograms:15822L},WetGasPacketVersion:2}},count:1,id:"astratech:impurity"},{components:{"astratech:impurity_contents":[{amount_micrograms:166356L,lot:{constituents:[{amount_micrograms:18484L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:147872L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}}]},count:1,id:"astratech:impurity"}],Model:"binary_wet_diaphragm_80c_v2",PaidWork:0,ProcessVersion:2,Products:[{components:{"astratech:impurity_contents":[{amount_micrograms:271000L,lot:{constituents:[{amount_micrograms:73000L,lot:{constituents:[{amount_micrograms:71000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:chlorine"}}},{amount_micrograms:2000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:hydrogen_chloride"}}},{amount_micrograms:31644L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:166356L,lot:{constituents:[{amount_micrograms:18484L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:147872L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}}],identity:{grade:"process",kind:"mixture",material_id:"astratech:hydrochloric_acid_solution"}}}]},count:1,id:"astratech:impurity"}],Remainders:[],RequiredFe:0,TemperatureMilliKelvin:0},Progress:100,Recipe:"astratech:hydrogen_chlorine_synthesis_absorption"},Energy:0,Inventory:{Items:[{Slot:0,components:{"astratech:impurity_contents":[{amount_micrograms:15822L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:2000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}}],"minecraft:custom_data":{WetGasBatch:{GasMassMicrograms:2000L,MassBasis:"project_game_formula_v1",MicrogramsPerMole:2000000L,Model:"binary_wet_diaphragm_80c_v2",MolesDenominator:1000L,MolesNumerator:1L,Phase:"wet_gas",Process:"astratech:diaphragm_brine_electrolysis",ProcessVersion:2,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:353150,Species:"H2",TotalMassMicrograms:17822L,WaterMassMicrograms:15822L},WetGasPacketVersion:2}},count:1,id:"astratech:impurity"},{Slot:1,components:{"astratech:impurity_contents":[{amount_micrograms:15822L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:71000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:chlorine"}}}],"minecraft:custom_data":{WetGasBatch:{GasMassMicrograms:71000L,MassBasis:"project_game_formula_v1",MicrogramsPerMole:71000000L,Model:"binary_wet_diaphragm_80c_v2",MolesDenominator:1000L,MolesNumerator:1L,Phase:"wet_gas",Process:"astratech:diaphragm_brine_electrolysis",ProcessVersion:2,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:353150,Species:"Cl2",TotalMassMicrograms:86822L,WaterMassMicrograms:15822L},WetGasPacketVersion:2}},count:1,id:"astratech:impurity"},{Slot:2,components:{"astratech:impurity_contents":[{amount_micrograms:166356L,lot:{constituents:[{amount_micrograms:18484L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:147872L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}}]},count:1,id:"astratech:impurity"}],Size:6},LastProcessTick:155L,ReceiveTick:-9223372036854775808L,ReceivedThisTick:0,Stage:"SYNTHESIZE_AND_ABSORB",TemperatureMilliKelvin:293150,Version:1}}
                """,
                                // completed-v1.snbt SHA256 cbde50bfcee578d774c23e1ef83a778b3d9e99529ff1a3dffdc72d0729435c68
                """
                {ElectrochemistryMachineState:{Batch:{},Energy:0,Inventory:{Items:[{Slot:3,components:{"astratech:impurity_contents":[{amount_micrograms:271000L,lot:{constituents:[{amount_micrograms:73000L,lot:{constituents:[{amount_micrograms:71000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:chlorine"}}},{amount_micrograms:2000L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:hydrogen_chloride"}}},{amount_micrograms:31644L,lot:{constituents:[{amount_micrograms:1758L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:14064L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}},{amount_micrograms:166356L,lot:{constituents:[{amount_micrograms:18484L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:hydrogen"}}},{amount_micrograms:147872L,lot:{identity:{grade:"pure",kind:"element",material_id:"astratech:oxygen"}}}],identity:{grade:"standard",kind:"compound",material_id:"astratech:water"}}}],identity:{grade:"process",kind:"mixture",material_id:"astratech:hydrochloric_acid_solution"}}}]},count:1,id:"astratech:impurity"}],Size:6},LastProcessTick:156L,ReceiveTick:-9223372036854775808L,ReceivedThisTick:0,Stage:"SYNTHESIZE_AND_ABSORB",TemperatureMilliKelvin:293150,Version:1}}
                """
        ));
    }
}
