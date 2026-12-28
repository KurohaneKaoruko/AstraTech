package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestBatch;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.GasBatchPackets.Species;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Independent wet-model, actual-solvent and preserved-paid-state acceptance. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = "astratech")
public final class WetElectrolysisGameTests {
    private static final String MODEL = "binary_wet_diaphragm_80c_v2";
    private static final String STATE = ElectrochemistryMachineBlockEntity.STATE_KEY;
    private static final BlockPos POS = new BlockPos(3, 1, 3);
    private WetElectrolysisGameTests() { }

    /** Optional one-test selection for debugging real capability invalidation callbacks. */
    @SubscribeEvent
    public static void selectCapabilityInvalidationTest(ServerAboutToStartEvent event) {
        if (!Boolean.getBoolean("astratech.capabilityInvalidationTestOnly")
                || !(event.getServer() instanceof GameTestServer)) return;
        String selected = "actualcapabilityinvalidationcallbackscannotspendorrecoverpartlyloadedpaidstate";
        try {
            var field = GameTestServer.class.getDeclaredField("testBatches");
            if (!field.trySetAccessible()) throw new IllegalStateException("Cannot apply capability invalidation test selection");
            @SuppressWarnings("unchecked") var batches = (List<GameTestBatch>) field.get(event.getServer());
            List<GameTestBatch> selectedBatches = new ArrayList<>();
            for (GameTestBatch batch : batches) {
                List<net.minecraft.gametest.framework.TestFunction> functions = batch.getTestFunctions().stream()
                        .filter(test -> test.getTestName().equalsIgnoreCase(selected)).toList();
                if (!functions.isEmpty()) {
                    selectedBatches.add(new GameTestBatch(batch.getName(), functions,
                            batch::runBeforeBatchFunction, batch::runAfterBatchFunction));
                }
            }
            if (selectedBatches.stream().mapToInt(batch -> batch.getTestFunctions().size()).sum() != 1) {
                throw new IllegalStateException("Capability invalidation test is not registered exactly once");
            }
            batches.clear();
            batches.addAll(selectedBatches);
            com.mojang.logging.LogUtils.getLogger().info("ASTRATECH_CAPABILITY_INVALIDATION_SELECTION: {}", selected);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot apply capability invalidation test selection", failure);
        }
    }

    @GameTest(template = "empty")
    public static void wetPacketsKeepCarrierMolesActualWaterStrictSchemasAndComplementaryTails(GameTestHelper h) {
        MaterialLedger gas = compound(Species.HYDROGEN.identity(), 4_000);
        MaterialLedger sourceWater = sampled(compound(MaterialCatalog.WATER, 31_644));
        ItemStack packet = WetGasBatchPackets.create(Species.HYDROGEN, gas, sourceWater);
        var batch = WetGasBatchPackets.require(packet, Species.HYDROGEN);
        h.assertTrue(MODEL.equals(WetGasBatchPackets.MODEL) && WetGasBatchPackets.WATER_PER_GAS_DOSE == 15_822
                        && WetGasBatchPackets.isPacket(packet) && batch.gasMicrograms() == 4_000
                        && batch.waterMicrograms() == 31_644 && batch.ledger().totalMicrograms() == 35_644
                        && batch.gasLedger().equals(gas) && batch.waterLedger().equals(sourceWater)
                        && batch.molesNumerator() == 1 && batch.molesDenominator() == 500,
                "Wet carrier mol use only actual H2 mass; all original solvent remains independently accounted");
        rejects(h, () -> GasBatchPackets.require(packet));
        rejects(h, () -> ImpurityMaterials.requireContents(packet));
        rejects(h, () -> MaterialStackPacking.readCanonicalStack(packet));
        ItemStack dry = GasBatchPackets.createFromMass(Species.HYDROGEN, 4_000, GasBatchPackets.ELECTROLYSIS);
        rejects(h, () -> WetGasBatchPackets.require(dry));
        rejects(h, () -> WetGasBatchPackets.require(packet, Species.CHLORINE));
        rejects(h, () -> WetGasBatchPackets.require(packet.copyWithCount(2)));
        ItemStack renamed = packet.copy();
        TestStackData.setCustomName(renamed, net.minecraft.network.chat.Component.literal("dry hydrogen"));
        rejects(h, () -> WetGasBatchPackets.require(renamed));
        var split = WetGasBatchPackets.partition(packet, 3_999);
        var tail = WetGasBatchPackets.require(split.remainder(), Species.HYDROGEN);
        long expectedWater = 31_644L * 3_999 / 4_000;
        var waterSplit = sourceWater.partition(expectedWater);
        h.assertTrue(tail.gasMicrograms() == 1 && tail.molesNumerator() == 1 && tail.molesDenominator() == 2_000_000
                        && WetGasBatchPackets.require(split.portion()).waterLedger().equals(waterSplit.portion())
                        && tail.waterLedger().equals(waterSplit.remainder())
                        && WetGasBatchPackets.ledger(split.portion()).plus(tail.ledger()).elementalComposition()
                                .equals(batch.ledger().elementalComposition()),
                "A one-microgram carrier tail retains complementary actual water and exact rational carrier mol");
        split.portion().setCount(64); split.remainder().setCount(64);
        h.assertTrue(split.portion().getCount() == 1 && split.remainder().getCount() == 1,
                "Mutating split previews cannot alter either real wet packet");
        ItemStack restored = ItemStack.CODEC.parse(TestStackData.registryOps(h.getLevel().registryAccess(), NbtOps.INSTANCE),
                packet.save(new CompoundTag())).result().orElseThrow();
        h.assertTrue(WetGasBatchPackets.require(restored).equals(batch), "Actual stack serialization preserves every wet datum and child lot");

        for (int variant = 0; variant < 16; variant++) {
            ItemStack bad = packet.copy();
            CompoundTag data = MaterialStackData.customData(bad);
            CompoundTag wet = data.getCompound("WetGasBatch");
            switch (variant) {
                case 0 -> data.putInt("WetGasPacketVersion", 1);
                case 1 -> data.putString("Future", "retain");
                case 2 -> wet.putString("Phase", "dry_gas");
                case 3 -> wet.putString("Species", "Cl2");
                case 4 -> wet.putString("Model", "unreviewed_humidity");
                case 5 -> wet.putLong("GasMassMicrograms", 4_001);
                case 6 -> wet.putLong("WaterMassMicrograms", 31_643);
                case 7 -> wet.putLong("TotalMassMicrograms", 35_643);
                case 8 -> wet.putLong("MolesNumerator", 35_644);
                case 9 -> wet.putInt("ReferenceTemperatureMilliKelvin", 353_151);
                case 10 -> wet.putLong("ReferencePressurePascals", 101_324);
                case 11 -> wet.putString("Process", GasBatchPackets.SILICON_CHLORINATION.toString());
                case 12 -> wet.putInt("ProcessVersion", 1);
                case 13 -> wet.putString("WaterMassMicrograms", "31644");
                case 14 -> wet.putString("FuturePayload", "retain");
                case 15 -> wet.putString("MassBasis", "atomic_mass_inference");
            }
            MaterialStackData.setCustomData(bad, data);
            ItemStack before = bad.copy();
            rejects(h, () -> WetGasBatchPackets.require(bad));
            h.assertTrue(ItemStack.matches(before, bad), "Rejected wet bytes remain unmodified: " + variant);
        }
        rejects(h, () -> WetGasBatchPackets.create(Species.CARBON_DIOXIDE, compound(MaterialCatalog.CARBON_DIOXIDE, 44_000), sourceWater));
        rejects(h, () -> WetGasBatchPackets.create(Species.HYDROGEN, gas, compound(MaterialCatalog.SODIUM_CHLORIDE, 31_644)));
        rejects(h, () -> WetGasBatchPackets.create(Species.HYDROGEN,
                compound(Species.HYDROGEN.identity(), Long.MAX_VALUE), compound(MaterialCatalog.WATER, 18)));
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void actualOriginalWaterAndSaltSurviveBothOutletsAcidAndCarbonationWithoutDryHcl(GameTestHelper h) {
        ItemStack brine = preparedBrine();
        MaterialLedger original = contents(brine, ElectrochemistryMaterials.PREPARED_BRINE);
        var salt = only(original, MaterialCatalog.SODIUM_CHLORIDE).partition(117_000);
        var reactionWater = only(original, MaterialCatalog.WATER).partition(36_000);
        var chlorineWater = reactionWater.remainder().partition(15_822);
        var hydrogenWater = chlorineWater.remainder().partition(15_822);
        var cell = ElectrochemistryProcess.electrolyze(brine, 353_150);
        var chlorine = WetGasBatchPackets.require(cell.product(Port.ANODE_CHLORINE), Species.CHLORINE);
        var hydrogen = WetGasBatchPackets.require(cell.product(Port.CATHODE_HYDROGEN), Species.HYDROGEN);
        MaterialLedger liquor = contents(cell.product(Port.CELL_LIQUOR), ElectrochemistryMaterials.CELL_LIQUOR);
        h.assertTrue(liquor.totalMicrograms() == 795_356 && chlorine.ledger().totalMicrograms() == 86_822
                        && hydrogen.ledger().totalMicrograms() == 17_822 && cell.remainders().get(0).isEmpty()
                        && only(liquor, MaterialCatalog.WATER).equals(hydrogenWater.remainder())
                        && only(liquor, MaterialCatalog.SODIUM_CHLORIDE).equals(salt.remainder())
                        && chlorine.waterLedger().equals(chlorineWater.portion())
                        && hydrogen.waterLedger().equals(hydrogenWater.portion()),
                "The exact reaction and ordered wet outlets reserve actual original water and unreacted salt children");
        ItemStack external = ImpurityMaterials.create(sampled(compound(MaterialCatalog.WATER, 166_356)));
        var acid = ElectrochemistryProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), external);
        ItemStack aqueous = acid.product(Port.HYDROCHLORIC_ACID_SOLUTION);
        MaterialLedger acidContents = contents(aqueous, ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION);
        h.assertTrue(only(acidContents, MaterialCatalog.WATER).equals(chlorine.waterLedger().plus(hydrogen.waterLedger()).plus(read(external)))
                        && acidContents.totalMicrograms() == 271_000 && !MaterialStackData.hasCustomData(aqueous)
                        && acid.remainders().stream().allMatch(ItemStack::isEmpty),
                "Aqueous HCl retains all three actual solvent feeds; no dry intermediate or source water disappears");
        rejects(h, () -> GasBatchPackets.require(aqueous, Species.HYDROGEN_CHLORIDE));
        rejects(h, () -> WetGasBatchPackets.require(aqueous));
        rejects(h, () -> ElectrochemistryProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), ImpurityMaterials.create(compound(MaterialCatalog.WATER, 166_355))));
        rejects(h, () -> ElectrochemistryProcess.synthesizeAndAbsorb(
                GasBatchPackets.createFromMass(Species.HYDROGEN, 2_000, GasBatchPackets.ELECTROLYSIS),
                cell.product(Port.ANODE_CHLORINE), external));
        var digest = ElectrochemistryProcess.acidDigestCalcite(aqueous,
                ImpurityMaterials.create(compound(MaterialCatalog.CALCIUM_CARBONATE, 100_000)));
        var carbonate = ElectrochemistryProcess.absorbCarbonDioxide(cell.product(Port.CELL_LIQUOR), digest.product(Port.CARBON_DIOXIDE));
        MaterialLedger calcium = contents(digest.product(Port.CALCIUM_CHLORIDE_SOLUTION), ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION);
        MaterialLedger sodium = contents(carbonate.product(Port.CARBONATED_CELL_LIQUOR), ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR);
        MaterialLedger completeInput = original.plus(read(external)).plus(compound(MaterialCatalog.CALCIUM_CARBONATE, 100_000));
        h.assertTrue(calcium.totalMicrograms() == 327_000 && sodium.totalMicrograms() == 839_356
                        && only(sodium, MaterialCatalog.WATER).totalMicrograms() == 616_356
                        && calcium.plus(sodium).totalMicrograms() == 1_166_356
                        && calcium.plus(sodium).elementalComposition().equals(completeInput.elementalComposition())
                        && digest.remainders().stream().allMatch(ItemStack::isEmpty)
                        && carbonate.remainders().stream().allMatch(ItemStack::isEmpty),
                "The complete pure-plan chain closes all 1166356 actual micrograms in the two final liquids");
        // Acid digestion/carbonation may create reaction water, but they must retain every solvent child.
        h.assertTrue(only(calcium, MaterialCatalog.WATER).equals(only(acidContents, MaterialCatalog.WATER).plus(compound(MaterialCatalog.WATER, 18_000)))
                        && only(sodium, MaterialCatalog.WATER).equals(only(liquor, MaterialCatalog.WATER).plus(compound(MaterialCatalog.WATER, 18_000))),
                "Both downstream reactions retain the actual solvent separately from their newly formed reaction water");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void nonstandardCarriedWaterAndOversizedCarrierTailsNeverInventAbsorberWater(GameTestHelper h) {
        ItemStack hydrogen = WetGasBatchPackets.create(Species.HYDROGEN, compound(Species.HYDROGEN.identity(), 4_000),
                sampled(compound(MaterialCatalog.WATER, 180_000)));
        ItemStack chlorine = WetGasBatchPackets.create(Species.CHLORINE, compound(Species.CHLORINE.identity(), 142_000),
                sampled(compound(MaterialCatalog.WATER, 216_000)));
        var hydrogenDose = WetGasBatchPackets.partition(hydrogen, 2_000);
        var chlorineDose = WetGasBatchPackets.partition(chlorine, 71_000);
        var plan = ElectrochemistryProcess.synthesizeAndAbsorb(hydrogen, chlorine, ItemStack.EMPTY);
        MaterialLedger expectedWater = WetGasBatchPackets.require(hydrogenDose.portion()).waterLedger()
                .plus(WetGasBatchPackets.require(chlorineDose.portion()).waterLedger());
        h.assertTrue(expectedWater.totalMicrograms() == 198_000
                        && only(contents(plan.product(Port.HYDROCHLORIC_ACID_SOLUTION), ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION),
                                MaterialCatalog.WATER).equals(expectedWater)
                        && ItemStack.matches(plan.remainders().get(0), hydrogenDose.remainder())
                        && ItemStack.matches(plan.remainders().get(1), chlorineDose.remainder()) && plan.remainders().get(2).isEmpty(),
                "Actual wet-dose solvent alone can fund the aqueous plan; all excess carrier and water stay in their original wet tails");
        ItemStack tooWet = WetGasBatchPackets.create(Species.HYDROGEN, compound(Species.HYDROGEN.identity(), 2_000),
                compound(MaterialCatalog.WATER, 198_001));
        ItemStack normalChlorine = ElectrochemistryProcess.electrolyze(preparedBrine(), 353_150).product(Port.ANODE_CHLORINE);
        ItemStack before = tooWet.copy();
        rejects(h, () -> ElectrochemistryProcess.synthesizeAndAbsorb(tooWet, normalChlorine, ItemStack.EMPTY));
        h.assertTrue(ItemStack.matches(before, tooWet), "Overwet feed cannot silently discard solvent to force the approved acid assay");
        rejects(h, () -> WetGasBatchPackets.partition(hydrogen, 0));
        rejects(h, () -> WetGasBatchPackets.partition(hydrogen, 4_001));
        h.succeed();
    }

    @GameTest(template = "empty", batch = "wet_electrolysis_capability_clock")
    public static void actualCapabilityInvalidationCallbacksCannotSpendOrRecoverPartlyLoadedPaidState(GameTestHelper h) {
        var cell = build(h, POS);
        h.assertTrue(cell.items().insertItem(0, preparedBrine(), false).isEmpty(), "The registered wet cell accepts real plan input");
        for (int tick = 0; tick < 30; tick++) {
            clock(h, h.getLevel().getGameTime() + 1);
            h.assertTrue(cell.energyStorage().receiveEnergy(12, false) == 12, "Actual preheat receives exactly its next payment");
            cell.processTick();
        }
        h.assertTrue(cell.temperatureMilliKelvin() == 323_150 && cell.progress() == 0 && cell.energyStorage().getEnergyStored() == 0,
                "Thirty genuine paid preheat ticks precede the callback lifecycle probe");
        CompoundTag paid = cell.saveWithFullMetadata();
        h.assertTrue(paid.getCompound(STATE).getInt("Version") == 2 && paid.getCompound(STATE).getString("Model").equals(MODEL),
                "New paid cell state explicitly carries Version2 and its exact wet model");
        var oldItems = cell.items(); var oldPower = cell.energyStorage();
        int[] callbacks = {0};
        net.minecraftforge.common.util.NonNullConsumer<LazyOptional<net.minecraftforge.items.IItemHandler>> loadListener = invalidated -> {
            callbacks[0]++;
            h.assertTrue(cell.temperatureMilliKelvin() == 323_150 && cell.progress() == 0
                            && cell.saveWithFullMetadata().get(STATE).equals(paid.get(STATE)),
                    "Actual invalidation observers see the complete paid model, feed, clock and heat after load");
            cell.processTick();
            h.assertTrue(oldPower.receiveEnergy(48, false) == 0 && oldItems.extractItem(0, 1, false).isEmpty(),
                    "A real invalidation callback cannot use stale FE/feed or replay the already paid tick");
        };
        cell.getCapability(ForgeCapabilities.ITEM_HANDLER, null).addListener(loadListener);
        cell.loadCustomOnly(paid, h.getLevel().registryAccess());
        h.assertTrue(callbacks[0] > 0 && !cell.quarantined() && cell.temperatureMilliKelvin() == 323_150
                        && cell.saveWithFullMetadata().get(STATE).equals(paid.get(STATE))
                        && drops(h, cell).isEmpty(),
                "Actual load notification reentry preserves every paid field and creates no premature body");
        var recoveryItems = cell.items(); var recoveryPower = cell.energyStorage();
        int[] recoverCallbacks = {0};
        net.minecraftforge.common.util.NonNullConsumer<LazyOptional<net.minecraftforge.items.IItemHandler>> recoveryListener = invalidated -> {
            recoverCallbacks[0]++;
            h.assertTrue(h.getLevel().getBlockEntity(cell.getBlockPos()) == cell
                            && cell.getBlockState().is(ElectrochemistryMachineContent.block(Stage.ELECTROLYZE)),
                    "The completed loaded instance is installed and available when its recovery observer runs");
            cell.processTick(); cell.recoverOnRemoval();
            h.assertTrue(recoveryItems.getStackInSlot(0).isEmpty() && recoveryPower.receiveEnergy(48, false) == 0,
                    "Recovery invalidation cannot reattach the released capabilities or create another body");
        };
        cell.getCapability(ForgeCapabilities.ITEM_HANDLER, null).addListener(recoveryListener);
        h.assertTrue(recoverCallbacks[0] == 0 && drops(h, cell).isEmpty(),
                "A new live capability listener must wait for a later invalidation instead of firing from a stale optional");
        // This observer dismantles the coherent newly loaded instance during the real notification flush.
        // A subsequent ordinary block removal must not create a second body.
        cell.loadCustomOnly(paid, h.getLevel().registryAccess());
        List<ItemEntity> callbackBodies = drops(h, cell);
        h.assertTrue(recoverCallbacks[0] == 1 && callbackBodies.size() == 1,
                "The actual capability callback must create one body before block removal; callbacks="
                        + recoverCallbacks[0] + ", bodies=" + callbackBodies.size());
        List<ItemStack> ordinaryLoot = net.minecraft.world.level.block.Block.getDrops(
                cell.getBlockState(), (net.minecraft.server.level.ServerLevel) h.getLevel(), cell.getBlockPos(), cell);
        h.assertTrue(ordinaryLoot.isEmpty(), "The machine's normal loot path must not create an untracked plain body");
        h.getLevel().destroyBlock(cell.getBlockPos(), true);
        List<ItemEntity> removalBodies = drops(h, cell);
        h.assertTrue(removalBodies.size() == 1,
                "Ordinary block removal must preserve the callback's sole body; callbacks=" + recoverCallbacks[0]
                        + ", bodies=" + removalBodies.stream().map(entity -> {
                            CompoundTag saved = TestStackData.blockEntityData(entity.getItem()).getCompound(STATE);
                            return "hasBlockEntityData=" + TestStackData.hasBlockEntityData(entity.getItem())
                                    + ", stateMatchesPaid=" + saved.equals(paid.getCompound(STATE))
                                    + ", energy=" + saved.getInt("Energy") + ", keys=" + saved.getAllKeys();
                        }).toList());
        cell.recoverOnRemoval();
        List<ItemEntity> bodies = drops(h, cell);
        h.assertTrue(recoverCallbacks[0] > 0,
                "Real invalidation must notify the recovery observer; callbacks=" + recoverCallbacks[0]);
        h.assertTrue(bodies.size() == 1,
                "Recursive invalidation recovery must create exactly one body; callbacks=" + recoverCallbacks[0]
                        + ", bodies=" + bodies.size());
        h.assertTrue(TestStackData.blockEntityData(bodies.get(0).getItem()).get(STATE).equals(paid.get(STATE)),
                "The sole recursively recovered body must retain the complete paid state");
        bodies.forEach(ItemEntity::discard);
        java.lang.ref.Reference.reachabilityFence(loadListener);
        java.lang.ref.Reference.reachabilityFence(recoveryListener);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "wet_electrolysis_legacy_clock")
    public static void realLegacyHeatingWorkingAndCompletedDryCellsStayOpaqueInExactlyOneBody(GameTestHelper h) throws Exception {
        int index = 0;
        for (String evidence : LEGACY_V1) {
            CompoundTag legacy = TagParser.parseTag(evidence);
            CompoundTag raw = legacy.getCompound(STATE).copy();
            // The old paid clocks are evidence too; move this test's clock forward, never edit or rewind them.
            clock(h, Math.max(h.getLevel().getGameTime(), Math.max(raw.getLong("LastProcessTick"), raw.getLong("ReceiveTick"))) + 1);
            var cell = build(h, new BlockPos(1 + 2 * index++, 1, 3));
            var oldItems = cell.items(); var oldPower = cell.energyStorage();
            cell.loadCustomOnly(legacy, h.getLevel().registryAccess());
            cell.processTick();
            h.assertTrue(cell.quarantined() && cell.progress() == 0 && cell.energyStorage().getEnergyStored() == 0
                            && cell.items().getStackInSlot(0).isEmpty() && oldItems.getStackInSlot(0).isEmpty()
                            && oldPower.receiveEnergy(48, false) == 0 && cell.energyStorage().receiveEnergy(48, false) == 0
                            && cell.saveWithFullMetadata().get(STATE).equals(raw),
                    "Actual old paid preheat/work/dry products remain complete raw evidence without new wet processing");
            CompoundTag metadata = cell.saveWithFullMetadata();
            h.getLevel().removeBlockEntity(cell.getBlockPos());
            var decoded = BlockEntity.loadStatic(cell.getBlockPos(), cell.getBlockState(), metadata);
            h.assertTrue(decoded instanceof ElectrochemistryMachineBlockEntity, "The registered BE decoder retains the opaque machine");
            h.getLevel().setBlockEntity(decoded); decoded.onLoad();
            var restored = (ElectrochemistryMachineBlockEntity) decoded;
            h.getLevel().destroyBlock(restored.getBlockPos(), true); restored.recoverOnRemoval();
            List<ItemEntity> bodies = drops(h, restored);
            h.assertTrue(bodies.size() == 1 && bodies.get(0).getItem().is(ElectrochemistryMachineContent.item(Stage.ELECTROLYZE))
                            && TestStackData.blockEntityData(bodies.get(0).getItem()).get(STATE).equals(raw),
                    "Reload and ordinary destruction preserve all legacy raw in one recoverable body without a wet duplicate");
            bodies.forEach(ItemEntity::discard);
        }
        h.succeed();
    }

    private static ElectrochemistryMachineBlockEntity build(GameTestHelper h, BlockPos position) {
        h.setBlock(position.below(), Blocks.STONE);
        h.setBlock(position, ElectrochemistryMachineContent.block(Stage.ELECTROLYZE));
        ElectrochemistryFixtures.gasLines(h, position, Direction.NORTH, Direction.SOUTH);
        return org.astratech.gametest.TestStackData.getBlockEntity(h, position);
    }
    private static List<ItemEntity> drops(GameTestHelper h, ElectrochemistryMachineBlockEntity cell) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(cell.getBlockPos()).inflate(0.9));
    }
    private static void clock(GameTestHelper h, long now) { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(now); }
    private static MaterialLedger compound(MaterialIdentity identity, long mass) { return ElectrochemistryMaterials.compoundLedger(identity, mass); }
    private static MaterialLedger sampled(MaterialLedger source) {
        var split = source.partition(1);
        return split.portion().plus(split.remainder());
    }
    private static ItemStack preparedBrine() {
        return ElectrochemistryProcess.prepareBrine(ImpurityMaterials.create(sampled(compound(MaterialCatalog.SODIUM_CHLORIDE, 468_000))),
                ImpurityMaterials.create(sampled(compound(MaterialCatalog.WATER, 1_332_000)))).product(Port.PREPARED_BRINE);
    }
    private static MaterialLedger read(ItemStack stack) { return ElectrochemistryProcess.read(stack); }
    private static MaterialLedger contents(ItemStack stack, MaterialIdentity identity) { return ElectrochemistryProcess.solutionContents(read(stack), identity); }
    private static MaterialLedger only(MaterialLedger source, MaterialIdentity identity) {
        Map<MaterialLot, Long> selected = new TreeMap<>(java.util.Comparator.comparing(MaterialLot::stableKey));
        source.amountsMicrograms().forEach((lot, mass) -> { if (lot.identity().equals(identity)) selected.put(lot, mass); });
        return MaterialLedger.of(selected);
    }
    private static void rejects(GameTestHelper h, Runnable operation) {
        boolean rejected = false;
        try { operation.run(); } catch (IllegalArgumentException | ArithmeticException expected) { rejected = true; }
        h.assertTrue(rejected, "Invalid phase, amount, protocol or reaction feed is rejected before mutation");
    }

    // Captured by an actual v1 runtime, 2026-12-12, legacy-capture-20261211-212325-856352 (1/1 passed).
    // Evidence and source hashes: dev/reports/wet-electrolysis-20261212/legacy/manifest.json.
    // Each literal is the unchanged captured full NBT, not new Progress NBT manufactured for a migration test.
    private static final List<String> LEGACY_V1 = List.of(
            // heating-v1.snbt SHA256 28f12678db9f30f0e2555c6baaa9043466f3875115069174c982ef07c1cb2c16
            "{ElectrochemistryMachineState:{Batch:{},Energy:1128,Inventory:{Items:[{Slot:0,components:{\"astratech:impurity_contents\":[{amount_micrograms:900000L,lot:{constituents:[{amount_micrograms:234000L,lot:{constituents:[{amount_micrograms:142000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:chlorine\"}}},{amount_micrograms:92000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:sodium\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:sodium_chloride\"}}},{amount_micrograms:666000L,lot:{constituents:[{amount_micrograms:74000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}},{amount_micrograms:592000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:oxygen\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:water\"}}}],identity:{grade:\"process\",kind:\"mixture\",material_id:\"astratech:prepared_electrolysis_brine\"}}}]},count:1,id:\"astratech:impurity\"}],Size:6},LastProcessTick:106L,ReceiveTick:106L,ReceivedThisTick:48,Stage:\"ELECTROLYZE\",TemperatureMilliKelvin:323150,Version:1}}\n",
            // working-v1.snbt SHA256 9849a59f8fb6a8572724d4e68adada034a47a6bdd19f85900850d2038c99357b
            "{ElectrochemistryMachineState:{Batch:{Definition:{Duration:100,Id:\"astratech:diaphragm_brine_electrolysis\",Input:\"mixture|astratech:prepared_electrolysis_brine#process{compound|astratech:sodium_chloride#standard{element|astratech:chlorine#pure{}=142000;element|astratech:sodium#pure{}=92000;}=234000;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=74000;element|astratech:oxygen#pure{}=592000;}=666000;}=900000;\",Output0:\"mixture|astratech:diaphragm_cell_liquor#process{compound|astratech:sodium_chloride#standard{element|astratech:chlorine#pure{}=71000;element|astratech:sodium#pure{}=46000;}=117000;compound|astratech:sodium_hydroxide#standard{element|astratech:hydrogen#pure{}=2000;element|astratech:oxygen#pure{}=32000;element|astratech:sodium#pure{}=46000;}=80000;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=70000;element|astratech:oxygen#pure{}=560000;}=630000;}=827000;\",Output1:\"element|astratech:chlorine#pure{}=71000;\",Output2:\"element|astratech:hydrogen#pure{}=2000;\",OutputCount:3,Rule:\"EXPLICIT_TRANSFORMATION\"},Duration:100,InputSnapshot:{Definition:{Duration:100,Id:\"astratech:diaphragm_brine_electrolysis\",Input:\"mixture|astratech:prepared_electrolysis_brine#process{compound|astratech:sodium_chloride#standard{element|astratech:chlorine#pure{}=142000;element|astratech:sodium#pure{}=92000;}=234000;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=74000;element|astratech:oxygen#pure{}=592000;}=666000;}=900000;\",Output0:\"mixture|astratech:diaphragm_cell_liquor#process{compound|astratech:sodium_chloride#standard{element|astratech:chlorine#pure{}=71000;element|astratech:sodium#pure{}=46000;}=117000;compound|astratech:sodium_hydroxide#standard{element|astratech:hydrogen#pure{}=2000;element|astratech:oxygen#pure{}=32000;element|astratech:sodium#pure{}=46000;}=80000;compound|astratech:water#standard{element|astratech:hydrogen#pure{}=70000;element|astratech:oxygen#pure{}=560000;}=630000;}=827000;\",Output1:\"element|astratech:chlorine#pure{}=71000;\",Output2:\"element|astratech:hydrogen#pure{}=2000;\",OutputCount:3,Rule:\"EXPLICIT_TRANSFORMATION\"},Inputs:[{components:{\"astratech:impurity_contents\":[{amount_micrograms:900000L,lot:{constituents:[{amount_micrograms:234000L,lot:{constituents:[{amount_micrograms:142000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:chlorine\"}}},{amount_micrograms:92000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:sodium\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:sodium_chloride\"}}},{amount_micrograms:666000L,lot:{constituents:[{amount_micrograms:74000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}},{amount_micrograms:592000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:oxygen\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:water\"}}}],identity:{grade:\"process\",kind:\"mixture\",material_id:\"astratech:prepared_electrolysis_brine\"}}}]},count:1,id:\"astratech:impurity\"}],PaidWork:0,ProcessVersion:1,Products:[{components:{\"astratech:impurity_contents\":[{amount_micrograms:827000L,lot:{constituents:[{amount_micrograms:117000L,lot:{constituents:[{amount_micrograms:71000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:chlorine\"}}},{amount_micrograms:46000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:sodium\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:sodium_chloride\"}}},{amount_micrograms:80000L,lot:{constituents:[{amount_micrograms:2000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}},{amount_micrograms:32000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:oxygen\"}}},{amount_micrograms:46000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:sodium\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:sodium_hydroxide\"}}},{amount_micrograms:630000L,lot:{constituents:[{amount_micrograms:70000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}},{amount_micrograms:560000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:oxygen\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:water\"}}}],identity:{grade:\"process\",kind:\"mixture\",material_id:\"astratech:diaphragm_cell_liquor\"}}}]},count:1,id:\"astratech:impurity\"},{components:{\"astratech:impurity_contents\":[{amount_micrograms:71000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:chlorine\"}}}],\"minecraft:custom_data\":{GasBatch:{MassBasis:\"project_game_formula_v1\",MassMicrograms:71000L,MicrogramsPerMole:71000000L,MolesDenominator:1000L,MolesNumerator:1L,Phase:\"dry_gas\",Process:\"astratech:diaphragm_brine_electrolysis\",ProcessVersion:1,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:293150,Species:\"Cl2\"},GasPacketVersion:1}},count:1,id:\"astratech:impurity\"},{components:{\"astratech:impurity_contents\":[{amount_micrograms:2000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}}],\"minecraft:custom_data\":{GasBatch:{MassBasis:\"project_game_formula_v1\",MassMicrograms:2000L,MicrogramsPerMole:2000000L,MolesDenominator:1000L,MolesNumerator:1L,Phase:\"dry_gas\",Process:\"astratech:diaphragm_brine_electrolysis\",ProcessVersion:1,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:293150,Species:\"H2\"},GasPacketVersion:1}},count:1,id:\"astratech:impurity\"}],Remainders:[],RequiredFe:1200,TemperatureMilliKelvin:353150},Progress:25,Recipe:\"astratech:diaphragm_brine_electrolysis\"},Energy:900,Inventory:{Items:[{Slot:0,components:{\"astratech:impurity_contents\":[{amount_micrograms:900000L,lot:{constituents:[{amount_micrograms:234000L,lot:{constituents:[{amount_micrograms:142000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:chlorine\"}}},{amount_micrograms:92000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:sodium\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:sodium_chloride\"}}},{amount_micrograms:666000L,lot:{constituents:[{amount_micrograms:74000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}},{amount_micrograms:592000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:oxygen\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:water\"}}}],identity:{grade:\"process\",kind:\"mixture\",material_id:\"astratech:prepared_electrolysis_brine\"}}}]},count:1,id:\"astratech:impurity\"}],Size:6},LastProcessTick:161L,ReceiveTick:136L,ReceivedThisTick:12,Stage:\"ELECTROLYZE\",TemperatureMilliKelvin:353150,Version:1}}\n",
            // completed-v1.snbt SHA256 e0a73ec851433ebad41376a728a2a0881e5f59d261c01ad3d6c739e24fbb7116
            "{ElectrochemistryMachineState:{Batch:{},Energy:0,Inventory:{Items:[{Slot:3,components:{\"astratech:impurity_contents\":[{amount_micrograms:827000L,lot:{constituents:[{amount_micrograms:117000L,lot:{constituents:[{amount_micrograms:71000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:chlorine\"}}},{amount_micrograms:46000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:sodium\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:sodium_chloride\"}}},{amount_micrograms:80000L,lot:{constituents:[{amount_micrograms:2000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}},{amount_micrograms:32000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:oxygen\"}}},{amount_micrograms:46000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:sodium\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:sodium_hydroxide\"}}},{amount_micrograms:630000L,lot:{constituents:[{amount_micrograms:70000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}},{amount_micrograms:560000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:oxygen\"}}}],identity:{grade:\"standard\",kind:\"compound\",material_id:\"astratech:water\"}}}],identity:{grade:\"process\",kind:\"mixture\",material_id:\"astratech:diaphragm_cell_liquor\"}}}]},count:1,id:\"astratech:impurity\"},{Slot:4,components:{\"astratech:impurity_contents\":[{amount_micrograms:71000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:chlorine\"}}}],\"minecraft:custom_data\":{GasBatch:{MassBasis:\"project_game_formula_v1\",MassMicrograms:71000L,MicrogramsPerMole:71000000L,MolesDenominator:1000L,MolesNumerator:1L,Phase:\"dry_gas\",Process:\"astratech:diaphragm_brine_electrolysis\",ProcessVersion:1,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:293150,Species:\"Cl2\"},GasPacketVersion:1}},count:1,id:\"astratech:impurity\"},{Slot:5,components:{\"astratech:impurity_contents\":[{amount_micrograms:2000L,lot:{identity:{grade:\"pure\",kind:\"element\",material_id:\"astratech:hydrogen\"}}}],\"minecraft:custom_data\":{GasBatch:{MassBasis:\"project_game_formula_v1\",MassMicrograms:2000L,MicrogramsPerMole:2000000L,MolesDenominator:1000L,MolesNumerator:1L,Phase:\"dry_gas\",Process:\"astratech:diaphragm_brine_electrolysis\",ProcessVersion:1,ReferencePressurePascals:101325L,ReferenceTemperatureMilliKelvin:293150,Species:\"H2\"},GasPacketVersion:1}},count:1,id:\"astratech:impurity\"}],Size:6},LastProcessTick:237L,ReceiveTick:136L,ReceivedThisTick:12,Stage:\"ELECTROLYZE\",TemperatureMilliKelvin:353150,Version:1}}\n"
    );
}
