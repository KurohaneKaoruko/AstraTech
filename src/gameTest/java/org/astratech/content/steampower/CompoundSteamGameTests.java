package org.astratech.content.steampower;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.ElectrochemistryConnections;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingBlockEntity;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

import static org.astratech.content.steampower.SteamEngineBlockEntity.*;

/** Live, ticked drives and real consumers. No FE injection or clock rewrites. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CompoundSteamGameTests {
    static final String BATCH = "compound_steam";
    static final BlockPos ENGINE = new BlockPos(2, 1, 2), GEN = ENGINE.east(), BANK = ENGINE.east(2), LOAD = BANK.south();
    static final BlockPos HOPPER = ENGINE.below(), CHEST = HOPPER.east(), STOP = ENGINE.west().north(), VENT = ENGINE.south(2).above();
    static final long HEAT = 66_124_800L, WORK = 140_000L;

    static void stop(GameTestHelper h, boolean enabled) {
        h.setBlock(STOP, enabled ? Blocks.LEVER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.LeverBlock.FACING, Direction.NORTH)
                .setValue(net.minecraft.world.level.block.LeverBlock.POWERED, true) : Blocks.AIR.defaultBlockState());
        h.assertTrue(h.getLevel().hasNeighborSignal(h.absolutePos(ENGINE)) == enabled,
                "A real lever powers the boiler casing without replacing any required cell");
    }

    static ItemStack packet(String phase, long mass) {
        var identity = MineralDeposits.phase(phase);
        return ImpurityMaterials.create(MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass));
    }
    static MaterialLedger read(ItemStack stack) {
        return stack.isEmpty() ? MaterialLedger.EMPTY : MaterialStackPacking.readCanonicalStack(stack);
    }
    static MaterialLedger water(long n) { return MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, n), n); }
    static CompoundTag saved(SteamEngineBlockEntity engine) { return engine.saveWithoutMetadata().getCompound(STATE_KEY); }

    static final class Rig {
        final GameTestHelper h;
        final MaterialLedger feed = water(3_600_001L).plus(water(3_599_999L));
        final MaterialLedger fuel;
        final int charges;
        final boolean transport;
        final NativePowerBlockEntity generator, bank;
        SteamEngineBlockEntity engine;
        long started;

        Rig(GameTestHelper h, int charges, boolean generatorFirst, boolean transport) {
            this.h = h;
            this.charges = charges;
            this.transport = transport;
            fuel = read(new ItemStack(Items.CHARCOAL)).partition(2_176_000L * charges).portion();
            if (transport) {
                h.setBlock(CHEST, Blocks.CHEST);
                h.setBlock(HOPPER, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
            }
            if (generatorFirst) generator();
            h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState().setValue(SteamEngineBlock.FACING, Direction.EAST));
            org.astratech.gametest.TestStackData.buildSteamBoiler(h, ENGINE, Direction.EAST);
            if (!generatorFirst) generator();
            h.setBlock(BANK, NativePowerContent.POWER_BUFFER.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.SOUTH));
            generator = TestStackData.getBlockEntity(h, GEN);
            engine = TestStackData.getBlockEntity(h, ENGINE);
            bank = TestStackData.getBlockEntity(h, BANK);
            for (Direction d : List.of(Direction.NORTH, Direction.SOUTH)) {
                h.setBlock(ENGINE.relative(d).below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
                h.setBlock(ENGINE.relative(d), MaterialBlocks.CHEMICAL_MANIFOLD.get());
                h.setBlock(ENGINE.relative(d, 2), MaterialBlocks.FILTER_HOUSING.get());
                h.setBlock(ENGINE.relative(d, 2).above(), Blocks.AIR);
            }
            for (int n = 1; n <= 2; n++) {
                h.setBlock(ENGINE.above(n), Blocks.AIR);
                for (Direction d : Direction.Plane.HORIZONTAL) h.setBlock(ENGINE.above(n).relative(d), ModContent.KILN_BRICKS.get());
            }
            h.setBlock(ENGINE.above(3), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.assertTrue(h.getBlockState(ENGINE.above(4)).isAir(), "Free hood clearance");
            h.assertTrue(!engine.compoundEnabled() && !engine.autoReturn() && !engine.generatorOnly()
                    && saved(engine).getInt("Version") == 1 && !saved(engine).contains("Compound")
                    && engine.compoundCondition() == CompoundSteamStructure.Condition.READY && engine.exhaustHood()
                    && bank.storedEnergy() == 0 && generator.storedWork() == 0, "Construction alone cannot upgrade a version-one engine");
        }

        void generator() {
            h.setBlock(GEN, NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        }
        void hook() {
            try (var group = new GameTestPlayers(h)) {
                var player = group.create();
                var pos = engine.getBlockPos();
                player.setPos(pos.getCenter().add(-2, 0, 0));
                player.setShiftKeyDown(true);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TRIPWIRE_HOOK));
                var hit = new BlockHitResult(pos.getCenter().add(-.5, 0, 0), Direction.WEST, pos, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                        .consumesAction() && ItemStack.matches(player.getMainHandItem(), new ItemStack(Items.TRIPWIRE_HOOK)),
                        "Use the real survival control without consuming or placing it");
            }
        }
        void feed() {
            var port = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, engine.getBlockPos(), Direction.DOWN);
            var measured = ImpurityMaterials.create(feed);
            var altered = measured.copy();
            altered.getOrCreateTag().putLong("Heat", 1L);
            var fuelPacket = ImpurityMaterials.create(fuel);
            var before = saved(engine);
            h.assertTrue(port != null && !port.insertItem(WATER, altered, false).isEmpty()
                    && !port.insertItem(FUEL, new ItemStack(Items.COAL), false).isEmpty()
                    && port.insertItem(FUEL, fuelPacket, true).isEmpty() && port.insertItem(WATER, measured, true).isEmpty()
                    && before.equals(saved(engine)) && port.insertItem(FUEL, fuelPacket, false).isEmpty()
                    && port.insertItem(WATER, measured, false).isEmpty(), "Filtered and measured feed is atomic");
        }
        void start() {
            var stale = engine.items();
            hook();
            h.assertTrue(engine.compoundEnabled() && engine.autoReturn() && engine.generatorOnly()
                    && !stale.insertItem(FUEL, new ItemStack(Items.CHARCOAL), false).isEmpty(), "Switching retires the old item port");
            feed();
            started = now();
            var snapshot = saved(engine);
            h.assertTrue(NativePowerNetwork.generatorDemand(engine, 100).accepted() == 4
                    && NativePowerNetwork.offer(engine, 4, false).accepted() == 0 && snapshot.equals(saved(engine))
                    && generator.storedWork() == 0 && bank.storedEnergy() == 0, "Cold preview never reserves or supplies energy");
        }
        long now() { return h.getLevel().getGameTime(); }
        ItemStack at(int slot) { return engine.items().getStackInSlot(slot); }
        void heat() {
            h.assertTrue(engine.operational() && engine.chemicalHeatMilliJoules() == engine.shaftWorkMilliJoules()
                    + engine.rejectedHeatMilliJoules() + engine.vaporHeatMilliJoules() + engine.retainedHeatMilliJoules(),
                    "Balance boiler, both cylinders, wet exhaust and jacket at tick " + (now() - started));
        }
        void reload() {
            var old = engine;
            var data = old.saveWithFullMetadata();
            var stale = old.items();
            engine = (SteamEngineBlockEntity) BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), data);
            h.assertTrue(engine != null && !engine.quarantined() && saved(engine).equals(data.getCompound(STATE_KEY)),
                    "Canonical wet or cold state must survive exact decoding");
            h.getLevel().removeBlockEntity(old.getBlockPos());
            h.getLevel().setBlockEntity(engine);
            h.assertTrue(!old.operational() && engine.operational() && stale.getStackInSlot(WATER).isEmpty()
                    && stale.extractItem(ASH, 1, false).isEmpty() && NativePowerNetwork.offer(old, 4, false).accepted() == 0,
                    "Detached engine and old port cannot supply another pulse or item");
            heat();
        }
        void reject(Consumer<CompoundTag> edit) {
            var data = engine.saveWithFullMetadata();
            edit.accept(data.getCompound(STATE_KEY));
            var malformed = (SteamEngineBlockEntity) BlockEntity.loadStatic(engine.getBlockPos(), engine.getBlockState(), data);
            h.assertTrue(malformed != null && malformed.quarantined() && saved(malformed).equals(data.getCompound(STATE_KEY))
                    && malformed.availableWork() == 0 && malformed.items().extractItem(FLUE, 1, false).isEmpty(),
                    "Reject an inconsistent phase, history or envelope without discarding it");
        }
        void closed(int cost, int stored) {
            heat();
            int generated = 192 * charges;
            int actual = bank.storedEnergy() + stored + cost;
            h.assertTrue(engine.chemicalHeatMilliJoules() == charges * HEAT && engine.shaftWorkMilliJoules() == charges * 16 * WORK
                    && engine.internalWaterLedger().equals(MaterialLedger.EMPTY) && read(at(WATER)).equals(feed) && at(FUEL).isEmpty()
                    && at(CONDENSATE).isEmpty() && generator.storedWork() == 0 && generator.storedEnergy() == 0
                    && engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(charges)) && actual == generated,
                    "Paid FE plus every store: expected " + generated + ", got " + actual + " at tick " + (now() - started));
            if (transport) chest();
        }
        void chest() {
            ChestBlockEntity chest = TestStackData.getBlockEntity(h, CHEST);
            HopperBlockEntity hopper = TestStackData.getBlockEntity(h, HOPPER);
            var expected = new ArrayList<MaterialLedger>();
            var fuelStack = ImpurityMaterials.create(fuel);
            var flue = MaterialLedger.EMPTY;
            var ash = MaterialLedger.EMPTY;
            for (int n = 1; n <= charges; ++n) {
                var plan = SteamEngineProcess.prepare(fuelStack, ImpurityMaterials.create(feed));
                h.assertTrue(plan != null, "Individual paid steam charge " + n);
                fuelStack = plan.fuelRemainder();
                flue = flue.plus(read(plan.flue()));
                ash = ash.plus(read(plan.ash()));
                if (n % 32 == 0 || n == charges) {
                    expected.add(flue); expected.add(ash);
                    flue = ash = MaterialLedger.EMPTY;
                }
            }
            var collected = MaterialLedger.EMPTY;
            for (int i = 0; i < chest.getContainerSize(); ++i) {
                var stack = chest.getItem(i);
                if (stack.isEmpty()) continue;
                var batch = read(stack);
                h.assertTrue(stack.getCount() == 1 && expected.remove(batch), "Actual lots only in one complete or tail packet");
                collected = collected.plus(batch);
            }
            h.assertTrue(expected.isEmpty() && fuelStack.isEmpty() && hopper.isEmpty() && engine.exhaustCharges() == 0
                    && collected.elementalComposition().equals(fuel.plus(engine.importedAirLedger()).elementalComposition()),
                    "Unattended hopper and chest retain all carbon, oxygen, nitrogen and separate silica lots");
        }
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 250)
    public static void receiverFirstFeedsBothStagesInTwentyCyclesWithoutSkippingAConversion(GameTestHelper h) {
        cadence(h, true);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 250)
    public static void engineFirstPaysTheSameRatedOutputAndRetainsEveryCondensateLot(GameTestHelper h) {
        cadence(h, false);
    }

    private static void cadence(GameTestHelper h, boolean generatorFirst) {
        var r = new Rig(h, 20, generatorFirst, false);
        r.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(r.engine.chemicalHeatMilliJoules() == 20 * HEAT
                        && r.engine.internalWaterLedger().equals(MaterialLedger.EMPTY) && r.bank.storedEnergy() == 3_840,
                "Waiting for twenty fully paid cycles in either tick order"))
                .thenExecute(() -> {
                    r.closed(0, 0);
                    long elapsed = r.now() - r.started;
                    h.assertTrue(elapsed >= 119 && elapsed <= 122 && r.engine.exhaustCharges() == 20
                            && read(r.at(FLUE)).totalMicrograms() == 20 * 25_088_000L
                            && read(r.at(ASH)).totalMicrograms() == 20 * 160_000L && r.engine.retainedHeatMilliJoules() == 1_000_000,
                            "Twenty cold-start cycles should take 120 ticks, observed " + elapsed);
                    System.out.println("COMPOUND_CADENCE generatorFirst=" + generatorFirst + " elapsed=" + elapsed
                            + " FE=" + r.bank.storedEnergy() + " fuel_ug=" + r.fuel.totalMicrograms()
                            + " shaft_mJ=" + r.engine.shaftWorkMilliJoules());
                    r.reload();
                }).thenExecuteAfter(42, () -> {
                    r.heat();
                    h.assertTrue(r.engine.retainedHeatMilliJoules() == 0 && r.engine.rejectedHeatMilliJoules() == 20 * (HEAT - 16 * WORK),
                            "No reusable heat after the furnace cools");
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 180)
    public static void anUnpaidColdReservationAndEachPaidPressureBandSurviveReload(GameTestHelper h) {
        var r = new Rig(h, 2, false, false);
        r.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(r.engine.progress() == 10, "Cold reservation"))
                .thenExecute(() -> {
                    r.reload();
                    h.assertTrue(r.engine.chemicalHeatMilliJoules() == 0 && read(r.at(FUEL)).equals(r.fuel), "Unpaid warmup");
                    r.reject(t -> t.getCompound("HeatingSnapshot").putInt("Work", 16));
                })
                .thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 16, "First paid charge"))
                .thenExecute(() -> {
                    r.reload();
                    h.assertTrue(r.engine.compoundPressureKPa() == 200 && r.engine.vaporHeatMilliJoules() == 18_864_000
                            && r.engine.internalWaterLedger().equals(r.feed)
                            && !r.engine.items().insertItem(WATER, ImpurityMaterials.create(r.feed), false).isEmpty(),
                            "Keep the full two-lot water dose inside the pressure vessel");
                    r.reject(t -> t.getCompound("Compound").putInt("PressureKPa", 50));
                    r.reject(t -> t.putInt("Version", 1));
                    r.reject(t -> t.getCompound("Compound").putLong("Low", 8));
                    r.reject(t -> t.getCompound("Compound").putLong("Retained", 0));
                    r.hook();
                    h.assertTrue(r.engine.compoundEnabled(), "Cannot downgrade a live parcel");
                }).thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 8, "Interstage"))
                .thenExecute(() -> {
                    r.reload();
                    var tag = saved(r.engine).getCompound("Compound");
                    h.assertTrue(r.engine.compoundPressureKPa() == 50 && r.engine.vaporHeatMilliJoules() == 17_712_000
                            && tag.getLong("High") == 8 && tag.getLong("Low") == 0, "No low-pressure stroke in the first stage");
                    r.reject(t -> { t.getCompound("Compound").putLong("High", 4); t.getCompound("Compound").putLong("Low", 4); });
                    var stale = r.engine.items();
                    r.engine.onChunkUnloaded();
                    h.assertTrue(!r.engine.operational() && stale.extractItem(ASH, 1, false).isEmpty()
                            && NativePowerNetwork.offer(r.engine, 4, false).accepted() == 0, "Unloaded body is inert");
                    r.engine.onLoad();
                    h.assertTrue(stale.getStackInSlot(ASH).isEmpty() && !r.at(ASH).isEmpty(), "Unloaded item lease never revives");
                    r.engine.processTick();
                    var before = saved(r.engine);
                    r.reload();
                    r.engine.processTick();
                    h.assertTrue(NativePowerNetwork.offer(r.engine, 4, false).accepted() == 0 && before.equals(saved(r.engine)),
                            "Same tick reload cannot spend the same low-pressure pulse twice");
                }).thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 0 && r.engine.compoundPressureKPa() == 10, "Wet exhaust"))
                .thenExecute(() -> {
                    r.reload();
                    h.assertTrue(r.engine.vaporHeatMilliJoules() == 16_560_000 && r.engine.internalWaterLedger().equals(r.feed)
                            && r.engine.shaftWorkMilliJoules() == 16 * WORK, "Wet outlet still holds heat and all water");
                }).thenWaitUntil(() -> h.assertTrue(r.bank.storedEnergy() == 384 && r.engine.compoundPressureKPa() == 0, "Two charges"))
                .thenExecute(() -> r.closed(0, 0)).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 240)
    public static void structureBreakAndRedstoneReturnTheActualWaterAndNeverReopenPaidStages(GameTestHelper h) {
        var r = new Rig(h, 3, false, false);
        h.setBlock(VENT, Blocks.STONE);
        r.hook();
        h.assertTrue(!r.engine.compoundEnabled() && r.engine.compoundCondition() == CompoundSteamStructure.Condition.VENT,
                "Blocked cooler cannot commission");
        h.setBlock(VENT, Blocks.AIR);
        h.setBlock(ENGINE.north().west(), MaterialBlocks.CHEMICAL_MANIFOLD.get());
        h.assertTrue(r.engine.compoundCondition() == CompoundSteamStructure.Condition.SHARED, "A joined return is unsafe");
        h.setBlock(ENGINE.north().west(), Blocks.AIR);
        var filter = MaterialBlocks.FILTER_HOUSING.get().defaultBlockState();
        var manifold = MaterialBlocks.CHEMICAL_MANIFOLD.get().defaultBlockState();
        for (Direction d : Direction.values()) {
            h.assertTrue(ElectrochemistryConnections.connects(manifold, d, r.engine.getBlockState()) == (d.getAxis() == Direction.Axis.Z)
                    && !ElectrochemistryConnections.connects(filter, d, r.engine.getBlockState()), "Only two lateral manifold seats");
        }
        r.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 12, "First HP pulse"))
                .thenExecute(() -> {
                    h.setBlock(VENT, Blocks.STONE);
                    var before = saved(r.engine);
                    h.assertTrue(r.engine.availableWork() == 0 && NativePowerNetwork.offer(r.engine, 4, false).accepted() == 0
                            && before.equals(saved(r.engine)), "A lost cooling path forbids another pulse immediately");
                }).thenExecuteAfter(3, () -> {
                    r.reload();
                    h.assertTrue(read(r.at(WATER)).equals(r.feed) && r.engine.shaftWorkMilliJoules() == 4 * WORK
                            && r.engine.rejectedHeatMilliJoules() == HEAT - 4 * WORK && r.engine.retainedHeatMilliJoules() == 0,
                            "HP interruption does not turn its residual energy into work");
                    h.setBlock(VENT, Blocks.AIR);
                }).thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 4, "Second charge at LP"))
                .thenExecute(() -> stop(h, true))
                .thenExecuteAfter(3, () -> {
                    r.reload();
                    var tag = saved(r.engine).getCompound("Compound");
                    h.assertTrue(tag.getLong("LostHigh") == 4 && tag.getLong("LostLow") == 12
                            && r.engine.chemicalHeatMilliJoules() == 2 * HEAT && r.bank.storedEnergy() == 192
                            && read(r.at(WATER)).equals(r.feed), "Both trips preserve exact lost stroke counts and one return");
                    stop(h, false);
                }).thenWaitUntil(() -> h.assertTrue(r.bank.storedEnergy() == 384 && r.engine.compoundPressureKPa() == 0, "Last batch"))
                .thenExecute(() -> {
                    r.reload();
                    h.assertTrue(r.engine.exhaustCharges() == 3 && r.at(FUEL).isEmpty() && read(r.at(WATER)).equals(r.feed),
                            "Three charges burned but two full cycles of energy delivered");
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 240)
    public static void dismantledHotBodyStoresCondensateAndAshButNoTransportablePressure(GameTestHelper h) {
        var r = new Rig(h, 2, true, false);
        r.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 8, "Wait for live receiver"))
                .thenExecute(() -> {
                    var lease = r.engine.items();
                    var position = r.engine.getBlockPos();
                    var state = r.engine.getBlockState();
                    h.setBlock(ENGINE, Blocks.AIR);
                    List<ItemEntity> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(position).inflate(.6),
                            e -> e.getItem().is(LowPressureSteamEngineContent.ENGINE_ITEM.get()));
                    h.assertTrue(drops.size() == 1 && lease.getStackInSlot(FUEL).isEmpty() && !r.engine.operational(), "One sealed body");
                    var body = drops.get(0).getItem().getOrCreateTag().getCompound("BlockEntityTag");
                    var copy = (SteamEngineBlockEntity)BlockEntity.loadStatic(position, state, body);
                    h.assertTrue(copy != null && !copy.quarantined() && copy.compoundEnabled() && copy.compoundPressureKPa() == 0
                            && copy.storedWork() == 0 && copy.retainedHeatMilliJoules() == 0 && copy.exhaustCharges() == 1
                            && copy.rejectedHeatMilliJoules() == HEAT - 8 * WORK && copy.shaftWorkMilliJoules() == 8 * WORK,
                            "Recover the complete sealed body after depressurizing its parcel");
                    drops.get(0).discard();
                    h.setBlock(ENGINE, state);
                    h.getLevel().removeBlockEntity(position);
                    h.getLevel().setBlockEntity(copy);
                    r.engine = copy;
                    h.assertTrue(read(r.at(WATER)).equals(r.feed) && read(r.at(FUEL)).totalMicrograms() == 2_176_000
                            && !r.at(FLUE).isEmpty() && !r.at(ASH).isEmpty(), "One unburnt fuel dose and one paid exhaust pair");
                }).thenWaitUntil(() -> h.assertTrue(r.bank.storedEnergy() == 288 && r.engine.compoundPressureKPa() == 0, "Only one new charge"))
                .thenExecute(() -> { r.heat(); r.reload(); }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void sealedCollectorCannotFundChargeThirtyThreeUntilBothSlotsLeave(GameTestHelper h) {
        var r = new Rig(h, 33, false, false);
        r.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(r.bank.storedEnergy() == 6_144 && r.engine.compoundPressureKPa() == 0,
                "Full 32-charge collection"))
                .thenExecute(() -> {
                    r.reload();
                    var before = saved(r.engine);
                    var preview = r.engine.items().extractItem(FLUE, 1, true);
                    h.assertTrue(read(preview).totalMicrograms() == 802_816_000 && before.equals(saved(r.engine))
                            && ItemStack.matches(preview, r.engine.items().extractItem(FLUE, 1, false)), "Full exhaust preview and commit");
                }).thenExecuteAfter(48, () -> {
                    r.reload();
                    h.assertTrue(r.engine.exhaustCharges() == 32 && r.engine.retainedHeatMilliJoules() == 0 && r.engine.progress() == 0
                            && r.bank.storedEnergy() == 6_144 && read(r.at(FUEL)).totalMicrograms() == 2_176_000
                            && read(r.engine.items().extractItem(ASH, 1, false)).totalMicrograms() == 5_120_000,
                            "One remaining ash packet blocks firing and prevents indefinite hot starts");
                }).thenExecuteAfter(10, () -> h.assertTrue(r.engine.progress() > 0 && r.engine.chemicalHeatMilliJoules() == 32 * HEAT,
                        "A cooled jacket requires a complete ignition"))
                .thenWaitUntil(() -> h.assertTrue(r.bank.storedEnergy() == 6_336 && r.engine.compoundPressureKPa() == 0, "Cold restart"))
                .thenExecute(() -> r.closed(0, 0)).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 300)
    public static void noIgnitionWithoutLoadAndNoColdCatchupAfterSteamExpires(GameTestHelper h) {
        var r = new Rig(h, 2, false, false);
        r.start();
        h.setBlock(BANK, Blocks.AIR);
        h.startSequence().thenExecuteAfter(36, () -> {
            h.assertTrue(r.engine.progress() == 0 && r.engine.chemicalHeatMilliJoules() == 0 && r.engine.importedAirLedger().equals(MaterialLedger.EMPTY)
                    && read(r.at(FUEL)).equals(r.fuel) && r.generator.storedWork() == 0, "No-load governor prevents fire");
            h.setBlock(BANK, NativePowerContent.POWER_BUFFER.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.SOUTH));
        }).thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 16, "Fresh hot steam"))
                .thenExecute(() -> h.setBlock(BANK, Blocks.AIR))
                .thenExecuteAfter(105, () -> {
                    r.reload();
                    h.assertTrue(r.engine.retainedHeatMilliJoules() == 0 && r.engine.rejectedHeatMilliJoules() == HEAT
                            && r.engine.chemicalHeatMilliJoules() == HEAT && r.engine.shaftWorkMilliJoules() == 0
                            && read(r.at(WATER)).equals(r.feed) && r.engine.storedWork() == 0 && r.engine.exhaustCharges() == 1,
                            "One sealed charge cools with no load; a second charge cannot fire offline");
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 230)
    public static void vintageManualEngineRemainsManualUntilColdAndUsesFourStrokesAfterDowngrade(GameTestHelper h) {
        var r = new Rig(h, 3, false, false);
        r.feed();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 4, "Legacy low-pressure parcel"))
                .thenExecute(() -> {
                    r.hook();
                    r.reload();
                    h.assertTrue(!r.engine.compoundEnabled() && saved(r.engine).getInt("Version") == 1 && r.engine.remainingWorkOutput() <= 1,
                            "Do not upgrade a version-one charge in flight");
                }).thenWaitUntil(() -> h.assertTrue(!r.at(CONDENSATE).isEmpty() && r.bank.storedEnergy() == 48, "Manual discharge"))
                .thenExecute(() -> {
                    var i = r.engine.items();
                    var dose = i.extractItem(CONDENSATE, 1, false);
                    h.assertTrue(read(dose).equals(r.feed) && i.insertItem(WATER, dose, false).isEmpty()
                            && !i.extractItem(FLUE, 1, false).isEmpty() && !i.extractItem(ASH, 1, false).isEmpty(), "Clear before upgrade");
                    r.hook();
                    r.reload();
                    h.assertTrue(r.engine.compoundEnabled() && r.engine.autoReturn(), "Opt-in after manual discharge");
                }).thenWaitUntil(() -> h.assertTrue(r.engine.storedWork() == 4 && r.engine.compoundPressureKPa() == 50, "LP stage"))
                .thenExecute(() -> {
                    h.assertTrue(r.engine.autoReturn() && r.engine.storedWork() == 4, "Final LP pulse before servicing");
                    // A reattached engine can tick after its generator. A pulse already paid for must
                    // still reach the same bank. Trip the steam supply, leaving that FE route intact.
                    h.assertTrue(r.bank.storedEnergy() + r.generator.storedEnergy() + 12 * r.generator.storedWork() == 192,
                            "All twelve accepted compound strokes and the first single charge are accounted for");
                    stop(h, true);
                }).thenExecuteAfter(3, () -> {
                    h.assertTrue(r.engine.storedWork() == 0 && r.engine.internalWaterLedger().equals(MaterialLedger.EMPTY), "Tripped after partial work");
                    try (var players = new GameTestPlayers(h)) {
                        var p = players.create();
                        p.setPos(r.engine.getBlockPos().getCenter());
                        r.engine.interact(p, ItemStack.EMPTY);
                    }
                    r.hook();
                    r.reload();
                    h.assertTrue(!r.engine.compoundEnabled() && !r.engine.autoReturn() && r.engine.shaftWorkMilliJoules() == 16 * WORK,
                            "Original manual valve and historical work are preserved separately");
                    h.assertTrue(r.generator.storedWork() == 0 && r.generator.storedEnergy() == 0 && r.bank.storedEnergy() == 192,
                            "A trip rejects unused steam and pays every previously accepted stroke exactly once");
                    stop(h, false);
                }).thenWaitUntil(() -> h.assertTrue(!r.at(CONDENSATE).isEmpty(), "Third charge through the unmodified manual valve"))
                .thenExecute(() -> {
                    r.reload();
                    NativePowerBlockEntity bank = TestStackData.getBlockEntity(h, BANK);
                    h.assertTrue(r.engine.shaftWorkMilliJoules() == 20 * WORK && bank == r.bank && bank.storedEnergy() - 192 == 48
                            && r.generator.storedWork() == 0 && r.generator.storedEnergy() == 0
                            && r.engine.chemicalHeatMilliJoules() == 3 * HEAT && r.engine.retainedHeatMilliJoules() == 0,
                            "Downgrade cannot spend the forfeited four strokes or borrow another LP phase, got "
                                    + bank.storedEnergy() + " FE and " + r.engine.shaftWorkMilliJoules() + " mJ");
                    System.out.println("COMPOUND_DOWNGRADE_PASS initial_FE=48 compound_FE=144 rejected=4 final_FE=48 total_FE=240");
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 220)
    public static void previewCannotReplayAReattachedEngineOrDriveAfterALostPressureSeal(GameTestHelper h) {
        var r = new Rig(h, 1, false, false);
        r.start();
        class Preview extends net.minecraftforge.energy.EnergyStorage {
            boolean coldReload, blocked;
            Preview() { super(1_024); }
            @Override public int receiveEnergy(int amount, boolean simulate) {
                if (simulate && r.engine.progress() == 19 && !coldReload) {
                    coldReload = true;
                    var snapshot = r.engine.saveWithoutMetadata();
                    r.engine.loadCustomOnly(snapshot, h.getLevel().registryAccess());
                    r.engine.processTick();
                    h.assertTrue(NativePowerNetwork.generatorDemand(r.engine, 4).accepted() == 0
                            && r.engine.chemicalHeatMilliJoules() == 0 && r.engine.progress() == 19,
                            "An in-preview reload cannot reburn a reservation or claim capacity recursively");
                } else if (simulate && r.engine.storedWork() == 16 && !blocked) {
                    blocked = true;
                    h.assertTrue(NativePowerNetwork.offer(r.engine, 4, false).accepted() == 0, "Reject nested work");
                    h.setBlock(VENT, Blocks.STONE);
                }
                return super.receiveEnergy(amount, simulate);
            }
        }
        var sink = new Preview();
        TestStackData.setEnergyCapability(h.getLevel(), h.absolutePos(BANK), sink);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(sink.blocked && r.engine.compoundPressureKPa() == 0, "Seal trip"))
                .thenExecute(() -> {
                    r.reload();
                    h.assertTrue(sink.coldReload && r.engine.chemicalHeatMilliJoules() == HEAT
                            && r.engine.rejectedHeatMilliJoules() == HEAT && read(r.at(WATER)).equals(r.feed)
                            && r.generator.storedEnergy() == 0 && r.generator.storedWork() == 0 && sink.getEnergyStored() == 0,
                            "Neither a stale governor preview nor a broken return may deliver work");
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 220)
    public static void generatorKeepsOnlyPaidWorkAndPartialFeAcrossAReloadAndABoilerTrip(GameTestHelper h) {
        var r = new Rig(h, 1, true, false);
        r.start();
        class Fractional extends net.minecraftforge.energy.EnergyStorage {
            boolean open;
            Fractional() { super(1_024); }
            @Override public int receiveEnergy(int amount, boolean simulate) {
                if (!open && getEnergyStored() != 0) return 0;
                return super.receiveEnergy(simulate || open ? amount : Math.min(5, amount), simulate);
            }
        }
        var sink = new Fractional();
        TestStackData.setEnergyCapability(h.getLevel(), h.absolutePos(BANK), sink);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(sink.getEnergyStored() == 5, "First partial FE acceptance"))
                .thenExecute(() -> {
                    h.assertTrue(r.generator.storedWork() == 3 && r.generator.storedEnergy() == 7 && r.engine.storedWork() == 12,
                            "Exactly one paid four-stroke pulse, including seven unclaimed FE");
                    stop(h, true);
                    var old = r.generator;
                    var stale = old.energyStorage(Direction.EAST);
                    var body = (NativePowerBlockEntity)BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), old.saveWithFullMetadata());
                    h.getLevel().removeBlockEntity(old.getBlockPos());
                    h.getLevel().setBlockEntity(body);
                    h.assertTrue(body.storedEnergy() == 7 && body.storedWork() == 3 && stale.extractEnergy(7, false) == 0,
                            "Old generator lease cannot redeem any part of the new body");
                }).thenExecuteAfter(3, () -> {
                    r.reload();
                    h.assertTrue(r.engine.storedWork() == 0 && r.engine.shaftWorkMilliJoules() == 4 * WORK && read(r.at(WATER)).equals(r.feed),
                            "Pressure loss cannot reclaim the generator's already-paid balance");
                    sink.open = true;
                }).thenExecuteAfter(4, () -> {
                    NativePowerBlockEntity body = TestStackData.getBlockEntity(h, GEN);
                    h.assertTrue(body.storedEnergy() == 0 && body.storedWork() == 0 && sink.getEnergyStored() == 48
                            && r.engine.rejectedHeatMilliJoules() == HEAT - 4 * WORK, "Exactly 48 FE delivered including the original five");
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 620)
    public static void aMeasuredSteamRunForgesTheNextSteelFrameAndReturnsEveryResidue(GameTestHelper h) {
        var r = new Rig(h, 34, true, true);
        h.setBlock(LOAD, SteelForgingContent.FURNACE.get());
        SteelForgingBlockEntity furnace = TestStackData.getBlockEntity(h, LOAD);
        h.assertTrue(furnace.energyStorage().getEnergyStored() == 0
                && furnace.items().insertItem(0, new ItemStack(SteelContent.STEEL_INGOT.get()), false).isEmpty(), "Cold steel forging run");
        r.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(SteelForgingProcess.isProduct(furnace.items().getStackInSlot(1)), "Forged frame"))
                .thenExecute(() -> {
                    r.closed(6_400, furnace.energyStorage().getEnergyStored());
                    h.assertTrue(furnace.items().getStackInSlot(0).isEmpty() && !furnace.quarantined()
                            && furnace.energyStorage().getEnergyStored() + r.bank.storedEnergy() == 128, "34 charges fund steel plus 128 FE");
                    System.out.println("COMPOUND_STEEL paid_FE=6400 generated_FE=6528 elapsed=" + (r.now() - r.started));
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 620)
    public static void oneClosedWaterDoseFeedsAFullSiliconFurnaceWithARealTwoPacketHopper(GameTestHelper h) {
        var r = new Rig(h, 67, false, true);
        for (var p : BlockPos.betweenClosed(LOAD.offset(-1, -1, 0), LOAD.offset(1, 1, 2))) {
            if (p.equals(LOAD) || p.equals(LOAD.south())) continue;
            h.setBlock(p.immutable(), p.equals(LOAD.south().above()) ? ChemistryContent.LIME_KILN_GAS_HOOD.get()
                    : MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
        }
        h.setBlock(LOAD, SiliconContent.FURNACE.get().defaultBlockState().setValue(SiliconFurnaceBlock.FACING, Direction.NORTH));
        SiliconFurnaceBlockEntity furnace = TestStackData.getBlockEntity(h, LOAD);
        var quartz = ImpurityMaterials.create(SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 60_000_007));
        var carbon = packet("carbon", 24_000_009);
        var plan = SiliconReductionProcess.prepare(quartz, carbon);
        h.assertTrue(plan != null && furnace.inspection().formed() && furnace.energyStorage().getEnergyStored() == 0
                && furnace.items().insertItem(0, quartz, false).isEmpty() && furnace.items().insertItem(1, carbon, false).isEmpty(),
                "Cold silicon reduction with actual measured tails");
        r.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(!furnace.items().getStackInSlot(2).isEmpty(), "Silicon and gas recovery"))
                .thenExecute(() -> {
                    r.closed(12_800, furnace.energyStorage().getEnergyStored());
                    h.assertTrue(!furnace.quarantined() && furnace.energyStorage().getEnergyStored() + r.bank.storedEnergy() == 64,
                            "67 charges leave 64 FE after the 12,800 FE reduction");
                    for (int n = 0; n < plan.products().size(); ++n)
                        h.assertTrue(ItemStack.matches(furnace.items().getStackInSlot(2 + n), plan.products().get(n)), "Silicon outlet " + n);
                    long elapsed = r.now() - r.started;
                    h.assertTrue(elapsed <= 430, "Cold ignition plus four hundred powered steps; observed " + elapsed);
                    System.out.println("COMPOUND_SILICON paid_FE=12800 generated_FE=12864 elapsed=" + elapsed);
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 620)
    public static void fiftyChargesFundTheFullExposureAndCarrierReleaseWithoutExternalPower(GameTestHelper h) {
        var r = new Rig(h, 50, true, true);
        h.setBlock(LOAD.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        h.setBlock(LOAD.south(), MaterialBlocks.FILTER_HOUSING.get());
        h.setBlock(LOAD, PrecisionContent.CONTACT_ALIGNER.get());
        PrecisionMachineEntity bench = TestStackData.getBlockEntity(h, LOAD);
        var charge = List.of(CrystalProcess.exampleCarrier(), OpticsProcess.exampleMask(), packet("rutile", 79_867),
                packet("copper_sulfate", 8_000_000), packet("water", 72_000_000), packet("copper", 64_000));
        var plan = OpticsProcess.prepare(charge);
        h.assertTrue(plan != null && plan.cost() == 9_600 && bench.energyStorage().getEnergyStored() == 0, "Cold contact aligner");
        for (int n = 0; n < charge.size(); n++) h.assertTrue(bench.items(Direction.UP).insertItem(n, charge.get(n), false).isEmpty(), "Aligner feed " + n);
        r.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(bench.progress() == 240, "Exposure"))
                .thenExecute(() -> h.assertTrue(bench.paid() == 5_920, "Actual UV exposure paid in the correct stage"))
                .thenWaitUntil(() -> h.assertTrue(OpticsProcess.isArray(bench.items().getStackInSlot(PrecisionMachineEntity.OUTPUT)), "Array"))
                .thenExecute(() -> {
                    r.closed(9_600, bench.energyStorage().getEnergyStored());
                    for (int n = 0; n < plan.outputs().size(); ++n)
                        h.assertTrue(ItemStack.matches(bench.items().getStackInSlot(PrecisionMachineEntity.OUTPUT + n), plan.outputs().get(n)),
                                "Array, carrier, mask and bath outlet " + n);
                    System.out.println("COMPOUND_ALIGNER paid_FE=9600 generated_FE=9600 elapsed=" + (r.now() - r.started));
                }).thenSucceed();
    }
}
