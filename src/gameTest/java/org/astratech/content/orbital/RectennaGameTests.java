package org.astratech.content.orbital;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterBatchTankBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.content.waterpurification.WaterPurificationMaterials;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;

/** All temporary orbital accounts are removed before returning control to the server tick loop. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class RectennaGameTests {
    private static final BlockPos SITE = new BlockPos(2, 2, 2);
    private static final BlockPos PURIFIER = SITE.east();
    private static final BlockPos SECOND = PURIFIER.east();
    private static final String KEY = RectennaEntity.DATA_KEY;

    private RectennaGameTests() { }

    @GameTest(template = "empty", batch = "orbital_receiver")
    public static void steelSupportAndClearColumnAreRequiredEvenUnderGlass(GameTestHelper h) {
        withFleet(h, 256, ledger -> {
            var level = h.getLevel();
            var station = install(h, SITE);
            var pos = station.getBlockPos();
            h.setBlock(SITE.below(), Blocks.STONE);
            tick(h, station);
            h.assertTrue(status(station, "base") && station.storedEnergy() == 0 && ledger.delivered(level) == 0
                            && !level.getBlockState(pos).getValue(RectennaBlock.ACTIVE), "Stone replaced a structural steel support");
            h.setBlock(SITE.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(SITE.above(2), Blocks.GLASS);
            station = install(h, SITE);
            tick(h, station);
            h.assertTrue(status(station, "sky") && !OrbitalLedger.openSky(level, pos) && station.storedEnergy() == 0
                            && ledger.delivered(level) == 0, "A transparent roof admitted power");
            h.setBlock(SITE.above(2), Blocks.AIR);
            station = install(h, SITE);
            tick(h, station);
            h.assertTrue(status(station, "ready") && station.receivedThisTick() == 256 && station.storedEnergy() == 256
                            && ledger.delivered(level) == 256 && level.getBlockState(pos).getValue(RectennaBlock.ACTIVE)
                            && level.getBlockState(pos).getAnalogOutputSignal(level, pos) == 1,
                    "An uncovered, steel-supported station failed to charge, light or signal the comparator");
        }, SITE);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_receiver")
    public static void simulatedAndMultiFacePullsShareThePersistedOutputLimit(GameTestHelper h) {
        withFleet(h, 512, ledger -> {
            var level = h.getLevel();
            var station = install(h, SITE);
            // A prior, fully accounted 256 FE allows us to distinguish throughput from an empty buffer.
            var prior = state(station);
            var record = prior.getCompound(KEY);
            record.putLong("Tick", level.getGameTime() - 1);
            record.putBoolean("Served", true);
            record.putInt("Received", 256);
            record.putInt("Stored", 256);
            station.load(prior);
            var first = fe(h, station, Direction.NORTH);
            var before = state(station);
            h.assertTrue(!station.getCapability(ForgeCapabilities.ENERGY, Direction.UP).isPresent()
                            && !first.canReceive() && first.receiveEnergy(-1, false) == 0 && first.receiveEnergy(640, false) == 0
                            && first.receiveEnergy(Integer.MAX_VALUE, true) == 0 && first.extractEnergy(Integer.MIN_VALUE, false) == 0
                            && first.extractEnergy(0, false) == 0 && first.extractEnergy(Integer.MAX_VALUE, true) == 256
                            && before.equals(state(station)), "Feed-in, negative requests or simulation changed the account");
            h.assertTrue(first.extractEnergy(70, false) == 70, "Pre-ticker pull did not debit the opening buffer");
            tick(h, station);
            h.assertTrue(station.receivedThisTick() == 256 && station.storedEnergy() == 442 && station.sentThisTick() == 70
                            && fe(h, station, Direction.SOUTH).extractEnergy(42, false) == 42,
                    "Charging reset the output quota already used earlier in the same tick");
            var snapshot = state(station);
            var old = station.getCapability(ForgeCapabilities.ENERGY, Direction.EAST);
            var oldPort = old.orElseThrow(IllegalStateException::new);
            station.load(snapshot.copy());
            tick(h, station);
            h.assertTrue(!old.isPresent() && !oldPort.canExtract() && oldPort.getEnergyStored() == 0
                            && oldPort.extractEnergy(1, false) == 0 && !first.canExtract() && snapshot.equals(state(station))
                            && ledger.delivered(level) == 256, "Reload revived stale ports or paid the receiver twice");
            h.assertTrue(fe(h, station, Direction.WEST).extractEnergy(50, false) == 50
                            && fe(h, station, Direction.EAST).extractEnergy(60, false) == 60
                            && fe(h, station, Direction.DOWN).extractEnergy(Integer.MAX_VALUE, false) == 34
                            && fe(h, station, null).extractEnergy(64, false) == 0
                            && station.sentThisTick() == 256 && station.storedEnergy() == 256,
                    "Multiple faces, an unsided port or a reload bypassed the common 256 FE allowance");
            station.load(state(station));
            tick(h, station);
            h.assertTrue(!fe(h, station, Direction.NORTH).canExtract() && station.sentThisTick() == 256
                            && station.storedEnergy() == 256 && ledger.delivered(level) == 256,
                    "An exhausted output allowance refilled after reloading");
        }, SITE);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_receiver")
    public static void unloadingAndReplacementRevokePortsAndKeepTheSiteDebit(GameTestHelper h) {
        withFleet(h, 512, ledger -> {
            var level = h.getLevel();
            var station = install(h, SITE);
            tick(h, station);
            var first = fe(h, station, Direction.SOUTH);
            h.assertTrue(first.extractEnergy(1, false) == 1, "Receiver did not prime");
            var saved = state(station);
            station.onChunkUnloaded();
            h.assertTrue(!first.canExtract() && first.extractEnergy(64, false) == 0
                            && station.energyStorage(Direction.EAST) == null && saved.equals(state(station)),
                    "An unloaded station leaked FE or lost buffered power");
            station.onLoad();
            var resumed = fe(h, station, Direction.SOUTH);
            tick(h, station);
            h.assertTrue(!first.canExtract() && first.getEnergyStored() == 0 && resumed != first
                            && resumed.getEnergyStored() == 255 && resumed.extractEnergy(1, false) == 1
                            && station.sentThisTick() == 2 && ledger.delivered(level) == 256,
                    "Reload failed to retain a live buffer, revoke an old reference or preserve the payment");
            var replacement = install(h, SITE);
            tick(h, replacement);
            h.assertTrue(station.isRemoved() && !resumed.canExtract() && resumed.extractEnergy(254, false) == 0
                            && station.storedEnergy() == 0 && replacement.storedEnergy() == 0
                            && ledger.delivered(level) == 256 && ledger.capacity(level) >= 512,
                    "Dismantling leaked the old charge or refunded the same site's downlink allowance");
        }, SITE);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_receiver")
    public static void corruptedOrMissingStateCannotReenterService(GameTestHelper h) {
        withFleet(h, 256, ledger -> {
            var station = install(h, SITE);
            var untouched = state(station);
            var old = fe(h, station, Direction.SOUTH);
            for (String field : List.of("Version", "Tick", "Served", "Opening", "Received", "Stored", "Sent", "Cursor")) {
                var invalid = untouched.copy();
                invalid.getCompound(KEY).remove(field);
                assertIsolated(h, station, invalid);
            }
            for (String field : List.of("Opening", "Stored", "Received", "Sent", "Cursor")) {
                var invalid = untouched.copy();
                invalid.getCompound(KEY).putInt(field, -1);
                assertIsolated(h, station, invalid);
            }
            for (int value : new int[] {257, 30_001, Integer.MAX_VALUE}) {
                var invalid = untouched.copy();
                var record = invalid.getCompound(KEY);
                record.putLong("Tick", h.getLevel().getGameTime());
                record.putBoolean("Served", true);
                record.putInt("Received", value);
                record.putInt("Stored", value);
                assertIsolated(h, station, invalid);
            }
            var stale = untouched.copy();
            stale.getCompound(KEY).putLong("Tick", h.getLevel().getGameTime() + 1);
            station.load(stale);
            tick(h, station);
            h.assertTrue(status(station, "clock") && !fe(h, station, Direction.DOWN).canExtract()
                            && stale.equals(state(station)), "Time reversal generated free energy or destroyed a later account");
            var extra = untouched.copy();
            extra.getCompound(KEY).putString("LaterVersion", "retain");
            assertIsolated(h, station, extra);
            var wrongType = untouched.copy();
            wrongType.putString(KEY, "not a charge");
            assertIsolated(h, station, wrongType);
            var missing = untouched.copy();
            missing.remove(KEY);
            assertIsolated(h, station, missing);
            assertIsolated(h, station, untouched.getCompound(KEY).copy());
            h.assertTrue(!old.canExtract() && ledger.delivered(h.getLevel()) == 0, "An invalid receiver drew power");
            station.load(untouched.copy());
            tick(h, station);
            h.assertTrue(!station.quarantined() && station.storedEnergy() == 256 && !old.canExtract(),
                    "Valid state restoration failed to resume or resurrected a previously issued port");
        }, SITE);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_receiver")
    public static void aNearlyFullBufferRequestsOnlyPhysicalSpace(GameTestHelper h) {
        withFleet(h, 256, ledger -> {
            var station = install(h, SITE);
            var saved = state(station);
            var record = saved.getCompound(KEY);
            record.putLong("Tick", h.getLevel().getGameTime() - 1);
            record.putBoolean("Served", true);
            record.putInt("Opening", 29_993);
            record.putInt("Stored", 29_993);
            station.load(saved);
            tick(h, station);
            h.assertTrue(station.storedEnergy() == 30_000 && station.receivedThisTick() == 7
                            && ledger.delivered(h.getLevel()) == 7 && status(station, "full")
                            && station.comparatorSignal() == 15, "Charging overflowed or claimed more than the remaining space");
            var port = fe(h, station, Direction.EAST);
            h.assertTrue(port.extractEnergy(35, false) == 35, "A full buffer failed to discharge");
            tick(h, station);
            h.assertTrue(ledger.delivered(h.getLevel()) == 7 && station.storedEnergy() == 29_965,
                    "A second tick call recharged a freshly drained buffer");
        }, SITE);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_receiver")
    public static void aFullReceiverSharesOneQuotaAcrossPushAndPullWithoutRefilling(GameTestHelper h) {
        h.setBlock(PURIFIER.below(), Blocks.STONE);
        h.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        var meter = fe(h, h.getLevel().getBlockEntity(h.absolutePos(PURIFIER)), Direction.WEST);
        withFleet(h, 256, ledger -> {
            var station = install(h, SITE);
            var saved = state(station);
            var record = saved.getCompound(KEY);
            record.putLong("Tick", h.getLevel().getGameTime() - 1);
            record.putBoolean("Served", true);
            record.putInt("Opening", 30_000);
            record.putInt("Stored", 30_000);
            station.load(saved);
            tick(h, station);
            var output = fe(h, station, Direction.WEST);
            h.assertTrue(ledger.delivered(h.getLevel()) == 0 && station.receivedThisTick() == 0
                            && station.storedEnergy() == 29_800 && station.sentThisTick() == 200
                            && meter.getEnergyStored() == 200 && output.extractEnergy(Integer.MAX_VALUE, true) == 56,
                    "A full receiver claimed a grant or failed to count its automatic push");
            station.load(state(station));
            tick(h, station);
            h.assertTrue(output.extractEnergy(1, false) == 0 && fe(h, station, Direction.SOUTH).extractEnergy(257, false) == 56
                            && station.storedEnergy() == 29_744 && station.sentThisTick() == 256
                            && meter.getEnergyStored() == 200 && ledger.delivered(h.getLevel()) == 0,
                    "Push, pull or reloading bypassed the same 256 FE limit with energy still in storage");
        }, SITE);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_receiver", timeoutTicks = 140)
    public static void twoDownlinksPayAnEntireSpringDistillationAndAllFourProducts(GameTestHelper h) {
        var springPos = SITE.south(2);
        var tankPos = springPos.east();
        h.setBlock(springPos.below(), Blocks.STONE);
        h.setBlock(springPos, WaterPurificationContent.MINERAL_SPRING.get());
        h.setBlock(tankPos.below(), Blocks.STONE);
        h.setBlock(tankPos, MaterialBlocks.FLUID_TANK.get());
        h.setBlock(PURIFIER.below(), Blocks.STONE);
        h.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        var level = h.getLevel();
        var spring = (MineralSpringBlockEntity) level.getBlockEntity(h.absolutePos(springPos));
        var tank = (WaterBatchTankBlockEntity) level.getBlockEntity(h.absolutePos(tankPos));
        var machine = (WaterPurificationBlockEntity) level.getBlockEntity(h.absolutePos(PURIFIER));
        h.assertTrue(tank.pullFromSpring(spring, false), "The real spring could not transfer its measured batch");
        var packet = items(tank).extractItem(1, 1, false);
        var batch = WaterBatchPackets.require(packet);
        var plan = batch.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
        var input = batch.inputLedger();
        var handler = items(machine);
        var meter = fe(h, machine, Direction.WEST);
        h.assertTrue(batch.inputMillibuckets() == 1000 && plan.productMillibuckets() == 999
                        && spring.remainingMillibuckets() == 63_000 && tank.storedMillibuckets() == 0
                        && handler.insertItem(WaterPurificationBlockEntity.INPUT, packet, false).isEmpty()
                        && input.equals(machine.inputLedger()) && meter.canReceive() && !meter.canExtract()
                        && meter.getEnergyStored() == 0, "The empty purifier did not receive exactly one metered source batch");
        withFleet(h, 512, ledger -> {
            int paid = 0;
            for (var site : List.of(SITE, SECOND)) {
                var station = install(h, site);
                tick(h, station);
                tick(h, station);
                paid += 200;
                h.assertTrue(station.receivedThisTick() == 256 && station.sentThisTick() == 200
                                && station.storedEnergy() == 56 && meter.getEnergyStored() == paid,
                        "A live FE push failed to debit just the purifier's accepted 200 FE at " + site);
                var outlet = fe(h, station, Direction.NORTH);
                h.assertTrue(outlet.extractEnergy(256, true) == 56 && outlet.extractEnergy(256, false) == 56
                                && station.sentThisTick() == 256 && station.storedEnergy() == 0,
                        "Pushing FE and pulling the rest disagreed on the shared meter");
            }
            h.assertTrue(ledger.delivered(level) == 512 && meter.getEnergyStored() == 400 && machine.progress() == 0,
                    "Two independent downlinks did not pay the one complete 400 FE batch");
        }, SITE, SECOND);
        // The original ledger has already been restored and both receivers physically disconnected.
        h.runAfterDelay(86, () -> {
            h.assertTrue(spring.remainingMillibuckets() == 63_000 && tank.storedMillibuckets() == 0
                            && meter.getEnergyStored() == 0 && machine.inputMillibuckets() == 0 && machine.progress() == 0
                            && machine.status() == WaterPurificationBlockEntity.Status.COMPLETE,
                    "The finite 400 FE supply did not complete precisely one batch");
            var water = product(h, handler, WaterPurificationBlockEntity.DISTILLATE, WaterPurificationMaterials.WATER);
            var salt = product(h, handler, WaterPurificationBlockEntity.SALT, WaterPurificationMaterials.HALITE);
            var cake = product(h, handler, WaterPurificationBlockEntity.CAKE, WaterPurificationMaterials.CALCITE);
            var rest = product(h, handler, WaterPurificationBlockEntity.RESIDUAL, WaterPurificationMaterials.WATER);
            var remainder = salt.plus(cake).plus(rest);
            var total = water.plus(remainder);
            h.assertTrue(water.equals(plan.pureWater()) && remainder.equals(plan.residual())
                            && total.totalMicrograms() == input.totalMicrograms()
                            && total.elementalComposition().equals(input.elementalComposition()),
                    "The finite spring's distillate, salt, filter cake and leftover water lost a lot, element or microgram");
            System.out.println("RECTENNA_PURIFIER_PASS receivers=2 downlink_FE=512 purifier_FE=400 extracted_FE=112"
                    + " distillate_mB=999 products=4 input_ug=" + input.totalMicrograms());
            h.succeed();
        });
    }

    private static void withFleet(GameTestHelper h, int required, Consumer<OrbitalLedger> test, BlockPos... sites) {
        var level = h.getLevel();
        var original = OrbitalLedger.get(level);
        var storage = level.getDataStorage();
        try {
            storage.set(OrbitalLedger.DATA_NAME, new OrbitalLedger());
            var ledger = OrbitalLedger.get(level);
            var satellite = OrbitalFabrication.exampleSatellite();
            int rate = OrbitalPower.rate(level.getDayTime(), level.isRaining(), level.isThundering());
            for (int i = 0; i * rate < required; i++) {
                h.assertTrue(ledger.deploy(new UUID(917, i), satellite, false), "Cannot provision metered collector " + i);
            }
            h.assertTrue(ledger.capacity(level) >= required && ledger.delivered(level) == 0,
                    "Fixture does not have the required weather-adjusted power");
            test.accept(ledger);
        } finally {
            try {
                for (var site : sites) {
                    if (level.getBlockState(h.absolutePos(site)).is(OrbitalContent.RECTENNA.get())) h.setBlock(site, Blocks.AIR);
                }
            } finally {
                storage.set(OrbitalLedger.DATA_NAME, original);
            }
        }
        h.assertTrue(OrbitalLedger.get(level) == original, "The temporary receiver network escaped the test");
    }

    private static RectennaEntity install(GameTestHelper h, BlockPos site) {
        h.setBlock(site, Blocks.AIR);
        h.setBlock(site.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        h.setBlock(site, OrbitalContent.RECTENNA.get());
        var be = h.getLevel().getBlockEntity(h.absolutePos(site));
        h.assertTrue(be instanceof RectennaEntity, "Missing registered rectenna entity at " + site);
        return (RectennaEntity) be;
    }

    private static void tick(GameTestHelper h, RectennaEntity station) {
        var state = h.getLevel().getBlockState(station.getBlockPos());
        var ticker = state.getTicker(h.getLevel(), OrbitalContent.RECTENNA_ENTITY.get());
        h.assertTrue(ticker != null, "No registered server ticker for the receiver");
        ticker.tick(h.getLevel(), station.getBlockPos(), state, station);
    }

    private static boolean status(RectennaEntity station, String suffix) {
        return station.diagnosis().getContents() instanceof TranslatableContents message
                && message.getKey().equals("message.astratech.rectenna." + suffix);
    }

    private static CompoundTag state(RectennaEntity station) { return station.saveWithFullMetadata(); }

    private static void assertIsolated(GameTestHelper h, RectennaEntity station, CompoundTag raw) {
        var original = raw.copy();
        var missing = new CompoundTag();
        missing.put("MissingRectennaEnvelope", original);
        var protectedBody = raw.contains(KEY) ? original.get(KEY) : missing;
        station.load(raw);
        tick(h, station);
        var blocked = fe(h, station, Direction.WEST);
        h.assertTrue(station.quarantined() && status(station, "data") && !blocked.canExtract()
                        && blocked.extractEnergy(Integer.MAX_VALUE, false) == 0 && blocked.receiveEnergy(1, false) == 0
                        && blocked.getEnergyStored() == 0 && station.storedEnergy() == 0
                        && protectedBody.equals(state(station).get(KEY)) && original.equals(raw),
                "Malformed receiver data was spent, interpreted or rewritten");
        station.load(state(station));
        h.assertTrue(station.quarantined() && protectedBody.equals(state(station).get(KEY)),
                "A second load normalized the quarantined record");
    }

    private static IEnergyStorage fe(GameTestHelper h, BlockEntity machine, Direction face) {
        var result = machine.getCapability(ForgeCapabilities.ENERGY, face);
        h.assertTrue(result.isPresent(), "Missing registered FE capability on " + face + " at " + machine.getBlockPos());
        return result.orElseThrow(IllegalStateException::new);
    }

    private static IItemHandler items(BlockEntity machine) {
        return machine.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP).orElseThrow(IllegalStateException::new);
    }

    private static MaterialLedger product(GameTestHelper h, IItemHandler handler, int slot, MaterialIdentity expected) {
        var preview = handler.extractItem(slot, 1, true);
        var packet = handler.extractItem(slot, 1, false);
        h.assertTrue(packet.getCount() == 1 && packet.save(new CompoundTag()).equals(preview.save(new CompoundTag()))
                        && handler.extractItem(slot, 1, false).isEmpty(), "Missing or duplicate purifier product " + slot);
        var contents = ImpurityMaterials.requireContents(packet);
        h.assertTrue(contents.totalMicrograms() > 0 && contents.amountsMicrograms().keySet().stream()
                        .allMatch(lot -> lot.identity().equals(expected)), "Wrong measured product in slot " + slot);
        return contents;
    }
}
