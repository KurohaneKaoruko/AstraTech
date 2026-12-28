package org.astratech.content.orbital;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;

/** Launches are the fixture. Actual station inputs, orders, output grants and downstream FE are metered here. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class DysonSwarmGameTests {
    private static final String CONTRACT = "dyson_contract", CHAIN = "dyson_chain";
    private static final BlockPos SITE = new BlockPos(1, 2, 1);
    private static final String KEY = RectennaEntity.DATA_KEY;
    private static final DysonSwarm.Plane E = DysonSwarm.Plane.EQUATOR, I = DysonSwarm.Plane.INCLINED, P = DysonSwarm.Plane.POLAR;
    private static Run ongoing;
    private DysonSwarmGameTests() { }

    @GameTest(template = "empty", batch = CONTRACT)
    public static void fourCompleteSetsUnlockNightRelayWithNoFreeConstruction(GameTestHelper h) {
        var flights = new LinkedHashSet<UUID>();
        for (long i = 0; i < 12; i++) flights.add(new UUID(201, i));
        var swarm = new DysonSwarm();
        int paid = 0;
        long tick = 200;
        for (int set = 1; set <= 4; set++) {
            var orders = new UUID[3];
            for (var plane : DysonSwarm.Plane.values()) {
                var snapshot = swarm.save();
                var order = swarm.assign(tick, flights, plane, true);
                h.assertTrue(order != null && snapshot.equals(swarm.save()) && order.equals(swarm.assign(tick, flights, plane, false))
                                && order.equals(swarm.assign(tick, flights, plane, false)) && swarm.advance(tick, order, plane, 8, false) == 0,
                        "Mount must be idempotent and cannot pay a step before the first tick");
                orders[plane.ordinal()] = order;
            }
            var waiting = swarm.snapshot(12);
            h.assertTrue(waiting.pending() == 3 && waiting.free() == 12 - 3 * set && waiting.sets() == set - 1
                            && waiting.steps(E) == 0 && waiting.steps(I) == 0 && waiting.steps(P) == 0,
                    "The three physical flights must be reserved independently");
            for (int step = 0; step < 240; step++) {
                ++tick;
                int cost = step < 40 ? 8 : step < 200 ? 24 : 16;
                for (var plane : DysonSwarm.Plane.values()) {
                    var flight = orders[plane.ordinal()];
                    h.assertTrue(swarm.advance(tick, flight, plane.next(), cost, false) == 0
                                    && swarm.advance(tick, flight, plane, cost - 1, false) == 0
                                    && swarm.advance(tick, flight, plane, cost, true) == cost && swarm.steps(flight, plane) == step,
                            "An invalid plane, short payment or simulation advanced the work");
                    int actual = swarm.advance(tick, flight, plane, cost, false);
                    h.assertTrue(actual == cost && swarm.advance(tick, flight, plane, cost, false) == 0,
                            "Two stations billed one step twice");
                    paid += actual;
                }
                if (step % 31 == 0 || step == 239) swarm = DysonSwarm.load(swarm.save(), flights);
            }
            var complete = swarm.snapshot(12);
            int pendingNight = (12 - 3 * (set - 1)) * 16 + (set - 1) * 176;
            int night = (12 - 3 * set) * 16 + set * 176 + (set == 4 ? 192 : 0);
            h.assertTrue(complete.sets() == set && complete.pending() == 0 && complete.layers() == set / 4
                            && complete.dayFE() == (12 - 3 * set) * 64 + set * 336 && complete.nightFE() == night
                            && swarm.coverage(tick).budget(12, 16, false) == pendingNight
                            && swarm.coverage(tick + 1).budget(12, 4, false) == night / 4
                            && paid == set * 14_400, "Wrong marginal gains, relay stage, charge or next-tick activation");
        }
        var finalView = swarm.snapshot(12);
        h.assertTrue(finalView.stage() == DysonSwarm.Stage.SPHERE && finalView.dayFE() == 1_344 && finalView.nightFE() == 896
                        && swarm.assign(tick, flights, E, false) == null && !swarm.current(tick - 1),
                "A completed sphere reused a previously launched collector");
        System.out.println("DYSON_LAYER_PASS satellites=12 steps=2880 paid_FE=57600 day_FE=1344 night_FE=896 storm_night_FE=224");
        h.succeed();
    }

    @GameTest(template = "empty", batch = CONTRACT)
    public static void daylightStormAndClearNightUseDifferentBudgetsAndFairShares(GameTestHelper h) {
        var flights = new LinkedHashSet<UUID>();
        for (int k = 0; k < 3; k++) flights.add(new UUID(301, k));
        var s = new DysonSwarm();
        for (var plane : DysonSwarm.Plane.values()) s.assign(0, flights, plane, false);
        for (int t = 1; t <= 240; t++) for (var plane : DysonSwarm.Plane.values()) {
            h.assertTrue(s.advance(t, new UUID(301, plane.ordinal()), plane, 24, false) > 0, "Could not fund beacon");
        }
        var power = new OrbitalPower();
        var formation = s.coverage(241);
        // 16 FE/t is the old single-collector rate for both cases. The formation needs the real phase as well.
        h.assertTrue(power.capacity(241, 3, 16, formation, true) == 84 && power.capacity(241, 3, 16, formation, false) == 176,
                "Daytime storm confused with a clear night");
        int[] totals = new int[13];
        for (int t = 0; t <= 13; t++) {
            long tick = 241 + t;
            for (int i = 0; i < totals.length; i++) {
                int site = t % 2 == 0 ? i : 12 - i;
                int preview = power.receive(tick, 3, 16, site, 256, true, formation, true);
                int grant = power.receive(tick, 3, 16, site, 256, false, formation, true);
                if (i == 4) power = OrbitalPower.load(power.save(), 3, s);
                h.assertTrue(preview == grant && power.capacity(tick, 3, 16, formation, false) == 84
                                && power.receive(tick, 3, 16, site, 256, false, formation, false) == 0,
                        "Simulated, reloaded or nighttime draws refilled the storm frame");
                if (t > 0) totals[site] += grant;
            }
            h.assertTrue(power.delivered(tick) == 84, "Incorrect downlink total");
        }
        for (var grant : totals) h.assertTrue(grant == 84, "Antenna starved in a full rotation");
        h.assertTrue(power.receive(70_000, 3, 16, 0, 256, false, formation, false) == 176
                        && power.receive(69_999, 3, 64, 1, 256, false, formation, true) == 0,
                "Offline catch-up or clock rollback changed the frame");
        h.succeed();
    }

    @GameTest(template = "empty", batch = CONTRACT)
    public static void actualSurvivalHandAndMenuBindOneFlightAndRespectEachOriginalLot(GameTestHelper h) {
        isolated(h, 1, ledger -> {
            var station = place(h, SITE);
            var pos = station.getBlockPos();
            var original = measuredDish();
            var oldData = ledger.save(new CompoundTag());
            var oldStation = station.saveWithFullMetadata();
            h.assertTrue(oldData.getInt("Version") == 1 && oldStation.getCompound(KEY).getInt("Version") == 1
                            && OrbitalLedger.load(oldData.copy()).save(new CompoundTag()).equals(oldData)
                            && !OrbitalLedger.load(oldData.copy()).quarantined(), "Untouched A21 saves lost their exact format");
            var wrong = new ItemStack(OrbitalContent.COLLECTOR_DISH.get());
            h.assertTrue(!station.mount(wrong, false) && wrong.getCount() == 1 && !station.mount(original.copyWithCount(2), false)
                            && station.mount(original, true) && station.trackingMirror().isEmpty() && original.getCount() == 1
                            && oldData.equals(ledger.save(new CompoundTag())) && oldStation.equals(station.saveWithFullMetadata()),
                    "A dry run or invalid mirror created a reservation");
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                player.setPos(pos.getCenter().add(1.5, 0, 0));
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.setShiftKeyDown(true);
                use(h, player, station);
                h.assertTrue(station.plane() == I, "Sneak-use did not select inclined orbit");
                player.setShiftKeyDown(false);
                player.setItemInHand(InteractionHand.MAIN_HAND, original.copy());
                use(h, player, station);
                h.assertTrue(player.getMainHandItem().isEmpty() && same(original, station.trackingMirror())
                                && ledger.swarm().free() == 0 && ledger.swarm().pending() == 1 && ledger.swarm().steps(I) == 0
                                && !station.selectPlane(player, P) && !station.installTracking(player, InteractionHand.MAIN_HAND),
                        "Installation consumed the wrong stack or allowed an active retarget");
                var leaked = station.trackingMirror();
                leaked.setTag(null);
                h.assertTrue(same(original, station.trackingMirror()), "Mutable item reference leaked");
                player.setShiftKeyDown(true);
                use(h, player, station);
                player.setShiftKeyDown(false);
                int slot = player.getInventory().findSlotMatchingItem(original);
                h.assertTrue(slot >= 0 && station.trackingMirror().isEmpty() && !station.removeTracking(player)
                                && station.selectPlane(player, P) && !station.installTrackingSlot(player, slot)
                                && same(original, player.getInventory().getItem(slot)) && station.selectPlane(player, I),
                        "Removing or trying the wrong plane released, copied or lost an existing order");
                player.setPos(pos.getCenter().add(12, 0, 0));
                h.assertTrue(!station.selectPlane(player, P) && !station.installTrackingSlot(player, slot), "Remote interaction bypassed reach");
                player.setPos(pos.getCenter().add(1.5, 0, 0));
                player.setGameMode(GameType.SPECTATOR);
                h.assertTrue(!station.installTrackingSlot(player, slot), "Spectator started a command");
                player.setGameMode(GameType.SURVIVAL);
                h.assertTrue(!station.installTrackingSlot(player, -1) && !station.installTrackingSlot(player, 36)
                                && !station.installTrackingSlot(player, 40) && station.installTrackingSlot(player, slot)
                                && station.guidanceSteps() == 0 && same(original, station.trackingMirror())
                                && player.getInventory().findSlotMatchingItem(original) < 0,
                        "Menu accepted a protected slot or did not bind the original order");
                var snapshot = station.saveWithFullMetadata();
                var capability = output(station);
                station.load(snapshot.copy());
                h.assertTrue(!capability.canExtract() && same(original, station.trackingMirror()) && !station.quarantined()
                                && station.guidanceSteps() == 0 && station.removeTracking(player) && ledger.swarm().pending() == 1,
                        "Saved mirror, command or revoked port did not survive a reload");
            }
        });
        h.succeed();
    }

    @GameTest(template = "empty", batch = CONTRACT)
    public static void damagedTicketsAndMeteredMirrorsStaySealedWithOneBodyOnSurvivalBreak(GameTestHelper h) {
        isolated(h, 2, ledger -> {
            var station = place(h, SITE);
            var original = measuredDish();
            h.assertTrue(station.mount(original.copy(), false), "Fixture failed to install the measured mirror");
            var good = ledger.save(new CompoundTag());
            h.assertTrue(good.getInt("Version") == 2 && !OrbitalLedger.load(good.copy()).quarantined(), "New orders cannot migrate");
            for (String key : List.of("Paid", "Flight", "Steps", "Start", "Last", "Plane")) {
                var bad = good.copy();
                order(bad).remove(key);
                rejected(h, bad);
            }
            var invalid = good.copy();
            order(invalid).putInt("Paid", 8);
            rejected(h, invalid);
            invalid = good.copy();
            order(invalid).putUUID("Flight", new UUID(733, 1));
            rejected(h, invalid);
            invalid = good.copy();
            invalid.remove("Guidance");
            rejected(h, invalid);
            var old = output(station);
            var normal = station.saveWithFullMetadata();
            for (String key : List.of("Mirror", "Target", "Plane", "Guidance")) {
                var bad = normal.copy();
                bad.getCompound(KEY).remove(key);
                station.load(bad.copy());
                tick(h, station);
                h.assertTrue(station.quarantined() && !old.canExtract() && !output(station).canExtract()
                                && station.unmount().isEmpty() && bad.get(KEY).equals(station.saveWithFullMetadata().get(KEY)),
                        "Damaged station regenerated or exposed the mirror in " + key);
            }
            var broken = normal.copy();
            broken.getCompound(KEY).getCompound("Mirror").putString("UnknownRecord", "preserve");
            station.load(broken.copy());
            h.assertTrue(station.quarantined(), "Unrecognised physical lot was accepted");
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                var pos = station.getBlockPos();
                player.setPos(pos.getCenter().add(1.5, 0, 0));
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
                var area = new AABB(pos);
                var world = h.getLevel();
                h.assertTrue(world.getEntitiesOfClass(ItemEntity.class, area).isEmpty() && player.gameMode.destroyBlock(pos),
                        "A survival pick could not remove the protected body");
                station.discardStoredPower();
                var sealed = world.getEntitiesOfClass(ItemEntity.class, area);
                h.assertTrue(sealed.size() == 1 && sealed.get(0).getItem().getCount() == 1
                                && sealed.get(0).getItem().is(OrbitalContent.RECTENNA.get().asItem())
                                && BlockItem.getBlockEntityData(sealed.get(0).getItem()) != null
                                && broken.get(KEY).equals(BlockItem.getBlockEntityData(sealed.get(0).getItem()).get(KEY)),
                        "Damaged station must produce one sealed body, preserving the entire record");
                sealed.get(0).discard();
                var replacement = place(h, SITE);
                h.assertTrue(replacement.mount(original.copy(), false) && player.gameMode.destroyBlock(pos),
                        "A fresh instrument could not resume the abandoned order");
                replacement.discardStoredPower();
                var drops = world.getEntitiesOfClass(ItemEntity.class, area);
                h.assertTrue(drops.size() == 2 && drops.stream().filter(e -> same(e.getItem(), original)).count() == 1
                                && drops.stream().filter(e -> e.getItem().getCount() == 1 && !e.getItem().hasTag()
                                        && e.getItem().is(OrbitalContent.RECTENNA.get().asItem())).count() == 1
                                && ledger.swarm().pending() == 1 && ledger.swarm().free() == 1,
                        "Survival break duplicated the body, changed the mirror lot or released the command");
                drops.forEach(ItemEntity::discard);
            }
        });
        h.succeed();
    }

    @GameTest(template = "empty", batch = CONTRACT)
    public static void weakLinkReservationsDoNotBlockOrdinaryPowerWhenTrackingStops(GameTestHelper h) {
        isolated(h, 1, ledger -> {
            var station = place(h, SITE);
            var world = h.getLevel();
            // A21 opening balance. No satellite transfer has been requested at this site yet.
            var seed = station.saveWithFullMetadata();
            var meter = seed.getCompound(KEY);
            meter.putLong("Tick", world.getGameTime() - 1);
            meter.putBoolean("Served", true);
            meter.putInt("Opening", 7);
            meter.putInt("Stored", 7);
            station.load(seed);
            h.assertTrue(!station.quarantined() && station.mount(measuredDish(), false) && station.guidancePaid() == 0,
                    "Instrument could not adopt an old balance");
            var untouched = station.saveWithFullMetadata();
            var port = output(station);
            h.assertTrue(port.extractEnergy(100, true) == 0 && port.extractEnergy(100, false) == 0
                            && untouched.equals(station.saveWithFullMetadata()), "External pull starved an eight-FE acquisition");
            h.setBlock(SITE.above(2), Blocks.GLASS);
            tick(h, station);
            h.assertTrue(station.guidanceStatus() == RectennaEntity.Guidance.SKY && station.guidanceSteps() == 0
                            && station.guidanceThisTick() == 0 && port.extractEnergy(80, true) == 7
                            && ledger.delivered(world) == 0, "Overhead glass allowed tracking or trapped the opening balance");
            h.setBlock(SITE.above(2), Blocks.AIR);
            h.setBlock(SITE.below(), Blocks.STONE);
            h.assertTrue(station.guidanceStatus() == RectennaEntity.Guidance.BASE && port.extractEnergy(2, false) == 2,
                    "Unsupported instrument kept a guidance reservation");
            h.setBlock(SITE.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(SITE.east(), Blocks.REDSTONE_BLOCK);
            h.assertTrue(station.guidanceStatus() == RectennaEntity.Guidance.PAUSED && port.extractEnergy(2, false) == 2,
                    "Redstone pause blocked normal discharge");
            h.setBlock(SITE.east(), Blocks.AIR);
            h.assertTrue(station.guidanceStatus() == RectennaEntity.Guidance.LOW_POWER && port.extractEnergy(7, false) == 0,
                    "A resumed low-energy command failed to retain its partial balance");
            var saved = station.saveWithFullMetadata();
            station.onChunkUnloaded();
            h.assertTrue(!port.canExtract() && station.unmount().isEmpty() && !station.mount(measuredDish(), false),
                    "Unloaded station accepted equipment or released energy");
            station.onLoad();
            tick(h, station);
            h.assertTrue(!port.canExtract() && station.storedEnergy() == 3 && saved.equals(station.saveWithFullMetadata()),
                    "Loading granted a second tick or lost the pending reservation");
            var nether = world.getServer().getLevel(Level.NETHER);
            var unsupported = OrbitalLedger.get(nether);
            h.assertTrue(!ledger.canGuide(nether) && !unsupported.canGuide(nether) && unsupported.swarm().deployed() == 0
                            && ledger.guide(nether, station, new UUID(733, 0), 24, false) == 0
                            && ledger.swarm().steps(E) == 0 && ledger.delivered(world) == 0,
                    "Another dimension reached the Overworld guidance account");
            station.unmount();
        });
        h.succeed();
    }

    @GameTest(template = "empty", batch = CHAIN, timeoutTicks = 340)
    public static void threeRealPlanesAndAnAssistantPayOnceThenPowerTheContactAligner(GameTestHelper h) {
        var run = new Run(h);
        run.start();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > run.last, "First guidance tick"))
                .thenExecuteFor(268, run::tick).thenExecute(run::finish).thenSucceed();
    }

    @AfterBatch(batch = CHAIN)
    public static void releaseSimulation(ServerLevel world) {
        if (ongoing != null && ongoing.world == world) ongoing.close();
    }
    private static final class Run {
        private final GameTestHelper h;
        private final ServerLevel world;
        private final OrbitalLedger original;
        private final CompoundTag before;
        private final boolean dirty;
        private final BlockPos[] sites = {SITE, SITE.east(3), SITE.south(3), SITE.south(3).east(3),
                SITE.south(5), SITE.east(5), SITE.east(5).south(5)};
        private final RectennaEntity[] stations = new RectennaEntity[sites.length];
        private final BlockPos machine = new BlockPos(3, 2, 3);
        private final ItemStack dish = measuredDish();
        private OrbitalLedger ledger;
        private int time, paid, free, paused, transfer, spentAtReceipt;
        private long last;
        private ItemStack stored;
        private IEnergyStorage consumer;
        private boolean closed;

        Run(GameTestHelper h) {
            this.h = h;
            world = h.getLevel();
            original = OrbitalLedger.get(world);
            before = original.save(new CompoundTag());
            dirty = original.isDirty();
        }
        void start() {
            h.assertTrue(ongoing == null, "Swarm test overlap");
            ongoing = this;
            boolean ok = false;
            try (var group = new GameTestPlayers(h)) {
                // 24 real payload records provide at least 96 FE/t even during a nighttime thunderstorm.
                // The other 21 remain unassigned throughout. The helper station cannot pick up a fourth order.
                ledger = fleet(h, 24);
                var player = group.create();
                for (int k = 0; k < 4; k++) {
                    var station = stations[k] = place(h, sites[k]);
                    player.setPos(station.getBlockPos().getCenter().add(1, 0, 0));
                    player.setItemInHand(InteractionHand.MAIN_HAND, dish.copy());
                    var plane = k == 1 ? I : k == 2 ? P : E;
                    h.assertTrue(station.selectPlane(player, plane) && station.installTracking(player, InteractionHand.MAIN_HAND)
                                    && same(station.trackingMirror(), dish) && player.getMainHandItem().isEmpty()
                                    && station.guidanceSteps() == 0, "Could not bind plane " + plane);
                }
                h.assertTrue(ledger.swarm().pending() == 3 && ledger.swarm().free() == 21, "Helper reserved a second equatorial star");
                for (int k = 0; k < 4; k++) {
                    DysonSwarmGameTests.tick(h, stations[k]);
                    h.assertTrue(stations[k].guidanceThisTick() == 0, "Mounting on an active site charged an early step");
                }
                h.setBlock(machine.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
                h.setBlock(machine.south(), MaterialBlocks.FILTER_HOUSING.get());
                // No direct neighbouring antenna. The final grant is transferred through the machine's FE capability.
                h.setBlock(machine, PrecisionContent.CONTACT_ALIGNER.get());
                consumer = world.getBlockEntity(h.absolutePos(machine)).getCapability(ForgeCapabilities.ENERGY, Direction.WEST)
                        .orElseThrow(IllegalStateException::new);
                h.assertTrue(consumer.canReceive() && consumer.getEnergyStored() == 0, "Expected a cold aligner");
                last = world.getGameTime();
                ok = true;
            } finally { if (!ok) close(); }
        }
        void tick() {
            boolean ok = false;
            try {
                h.assertTrue(world.getGameTime() == last + 1, "A non-contiguous server tick escaped guidance checks");
                last++;
                ++time;
                int charged = 0, received = 0;
                for (var station : stations) {
                    if (station == null) continue;
                    DysonSwarmGameTests.tick(h, station);
                    var first = station.saveWithFullMetadata();
                    DysonSwarmGameTests.tick(h, station);
                    h.assertTrue(first.equals(station.saveWithFullMetadata()), "A repeated ticker altered a station");
                    received += station.receivedThisTick();
                    charged += station.guidanceThisTick();
                    var account = first.getCompound(KEY);
                    h.assertTrue(account.getInt("Opening") + station.receivedThisTick() == station.storedEnergy()
                                    + station.sentThisTick() + station.guidanceThisTick(), "Receiver storage failed to close");
                }
                paid += charged;
                var view = ledger.swarm();
                h.assertTrue(received == ledger.delivered(world) && received <= ledger.capacity(world)
                                && view.free() == 21 && view.pending() + view.complete() == 3
                                && stations[0].guidanceSteps() == stations[3].guidanceSteps()
                                && (stations[0].guidanceThisTick() == 0 || stations[3].guidanceThisTick() == 0),
                        "Flight reuse, duplicate funding or mismatched metering");
                int expected = 0;
                for (var plane : DysonSwarm.Plane.values()) {
                    int n = view.steps(plane);
                    expected += n >= 0 ? DysonSwarm.paid(n) : 4_800;
                }
                h.assertTrue(expected == paid, "Cumulative fees diverged at " + time + ": " + expected + " vs " + paid);
                switch (time) {
                    case 12 -> {
                        paused = stations[2].guidanceSteps();
                        h.setBlock(sites[2].east(), Blocks.REDSTONE_BLOCK);
                    }
                    case 17 -> {
                        h.assertTrue(stations[2].guidanceSteps() == paused && stations[2].guidanceThisTick() == 0
                                        && stations[2].guidanceStatus() == RectennaEntity.Guidance.PAUSED,
                                "A redstone stop consumed a paid step");
                        h.setBlock(sites[2].east(), Blocks.AIR);
                    }
                    case 40, 132, 201, 251 -> reload();
                    case 67 -> {
                        free = stations[1].guidanceSteps();
                        stored = stations[1].unmount();
                        h.assertTrue(same(stored, dish) && view.steps(I) == free, "Unloaded another mirror lot");
                    }
                    case 73 -> {
                        h.assertTrue(stations[1].guidanceSteps() == -1 && view.steps(I) == free && view.free() == 21
                                        && stations[1].mount(stored, false) && stored.isEmpty() && stations[1].guidanceSteps() == free,
                                "Detached plane lost a paid step or advanced by itself");
                    }
                    case 111 -> h.setBlock(sites[1].above(2), Blocks.GLASS);
                    case 115 -> {
                        h.assertTrue(stations[1].receivedThisTick() == 0 && stations[1].guidanceThisTick() == 0
                                        && stations[1].guidanceStatus() == RectennaEntity.Guidance.SKY, "Glass admitted instructions");
                        h.setBlock(sites[1].above(2), Blocks.AIR);
                    }
                    case 253 -> {
                        h.assertTrue(paid == 14_400 && view.pending() == 0 && view.sets() == 1 && view.stage() == DysonSwarm.Stage.RELAY
                                        && view.dayFE() == 1_680 && view.nightFE() == 512,
                                "Triple relay failed to commit through real stations");
                        for (int k = 4; k < sites.length; k++) stations[k] = place(h, sites[k]);
                    }
                    case 260 -> returnPower();
                }
                if (time >= 254) {
                    h.assertTrue(charged == 0 && paid == 14_400 && view.complete() == 3
                                    && stations[0].guidanceStatus() == RectennaEntity.Guidance.COMPLETE
                                    && stations[3].guidanceStatus() == RectennaEntity.Guidance.COMPLETE,
                            "An installed mirror rolled into the next flight without an order");
                }
                // Keep genuine demand at every station, including under the smallest weather-adjusted grant.
                for (var station : stations) if (station != null) output(station).extractEnergy(256, false);
                ok = true;
            } finally { if (!ok) close(); }
        }
        void reload() {
            var old = ledger;
            var data = ledger.save(new CompoundTag());
            int issued = ledger.delivered(world);
            var restored = OrbitalLedger.load(data.copy());
            h.assertTrue(!restored.quarantined() && data.equals(restored.save(new CompoundTag())), "Damaged guidance replay at " + time);
            world.getDataStorage().set(OrbitalLedger.DATA_NAME, restored);
            ledger = OrbitalLedger.get(world);
            for (var station : stations) {
                if (station == null) continue;
                var record = station.saveWithFullMetadata();
                var stale = output(station);
                station.load(record.copy());
                DysonSwarmGameTests.tick(h, station);
                h.assertTrue(!stale.canExtract() && stale.extractEnergy(100, false) == 0 && !station.quarantined()
                                && record.equals(station.saveWithFullMetadata()), "Loading revived an old port or changed the site meter");
            }
            h.assertTrue(!old.canGuide(world) && ledger.delivered(world) == issued && ledger.save(new CompoundTag()).equals(data),
                    "An old reference survived or loading refilled a grant");
        }
        void returnPower() {
            boolean day = Math.floorMod(world.getDayTime(), 24_000L) < 12_000L;
            int factor = world.isThundering() ? 4 : world.isRaining() ? 2 : 1;
            int full = (day ? 1_680 : 512) / factor;
            int baseline = (day ? 1_536 : 384) / factor;
            int gain = full - baseline;
            h.assertTrue(ledger.capacity(world) == full && ledger.delivered(world) == full && gain > 0,
                    "All seven clear receivers must share the new downlink budget");
            for (var station : stations) {
                var port = output(station);
                if (transfer == gain) break;
                int n = port.extractEnergy(gain - transfer, true);
                h.assertTrue(consumer.receiveEnergy(n, true) == n && port.extractEnergy(n, false) == n
                                && consumer.receiveEnergy(n, false) == n, "The contact aligner rejected part of the relay gain");
                transfer += n;
            }
            spentAtReceipt = full;
            h.assertTrue(transfer == gain && consumer.getEnergyStored() == gain && ledger.delivered(world) == full,
                    "The extra output was not delivered to the machine");
        }
        void finish() {
            try {
                h.assertTrue(time == 268 && paid == 14_400 && transfer > 0 && consumer.getEnergyStored() == transfer,
                        "Unexpected final station or machine balance");
                for (int i = 0; i < 4; i++) {
                    h.assertTrue(stations[i].guidancePaid() == 4_800 && same(stations[i].unmount(), dish),
                            "An onsite mirror was consumed or substituted");
                }
            } finally { close(); }
            h.assertTrue(OrbitalLedger.get(world) == original && original.isDirty() == dirty && original.save(new CompoundTag()).equals(before),
                    "Temporary test formation escaped the sandbox");
            System.out.println("DYSON_CHAIN_PASS stations=7 guided=3 assistant=1 mirrors=4 paid_FE=14400 pending=0 unused=21 reloads=4"
                    + " nominal_day_FE=1680 nominal_night_FE=512 received_FE=" + spentAtReceipt + " extra_to_aligner_FE=" + transfer);
        }
        void close() {
            if (closed) return;
            closed = true;
            try {
                for (var station : stations) if (station != null) station.unmount();
                for (var site : sites) if (h.getBlockState(site).is(OrbitalContent.RECTENNA.get())) h.setBlock(site, Blocks.AIR);
            } finally {
                world.getDataStorage().set(OrbitalLedger.DATA_NAME, original);
                ongoing = null;
            }
        }
    }

    private static CompoundTag order(CompoundTag body) {
        return body.getCompound("Guidance").getList("Orders", Tag.TAG_COMPOUND).getCompound(0);
    }
    private static void rejected(GameTestHelper h, CompoundTag body) {
        var original = body.copy();
        var restored = OrbitalLedger.load(body);
        h.assertTrue(restored.quarantined() && restored.capacity(h.getLevel()) == 0 && restored.swarm().deployed() == 0
                        && original.equals(body) && original.equals(restored.save(new CompoundTag())),
                "Invalid guidance data released energy or lost a record");
    }
    private static void use(GameTestHelper h, ServerPlayer player, RectennaEntity station) {
        var p = station.getBlockPos();
        var hit = new BlockHitResult(p.getCenter(), Direction.UP, p, false);
        h.assertTrue(station.getBlockState().use(h.getLevel(), player, InteractionHand.MAIN_HAND, hit).consumesAction(),
                "The registered block did not accept player interaction");
    }
    private static OrbitalLedger fleet(GameTestHelper h, int count) {
        var world = h.getLevel();
        world.getDataStorage().set(OrbitalLedger.DATA_NAME, new OrbitalLedger());
        var ledger = OrbitalLedger.get(world);
        var satellite = OrbitalFabrication.exampleSatellite();
        for (int i = 0; i < count; i++) {
            h.assertTrue(ledger.deploy(new UUID(733, i), satellite, false), "Missing test launch " + i);
        }
        return ledger;
    }
    private static void isolated(GameTestHelper h, int count, Consumer<OrbitalLedger> test) {
        var world = h.getLevel();
        var before = OrbitalLedger.get(world);
        try {
            test.accept(fleet(h, count));
        } finally {
            try {
                if (h.getBlockState(SITE).is(OrbitalContent.RECTENNA.get())) h.setBlock(SITE, Blocks.AIR);
            } finally { world.getDataStorage().set(OrbitalLedger.DATA_NAME, before); }
        }
        h.assertTrue(OrbitalLedger.get(world) == before, "Did not restore original ledger");
    }
    private static RectennaEntity place(GameTestHelper h, BlockPos relative) {
        h.setBlock(relative.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        h.setBlock(relative, OrbitalContent.RECTENNA.get());
        return (RectennaEntity) h.getLevel().getBlockEntity(h.absolutePos(relative));
    }
    private static void tick(GameTestHelper h, RectennaEntity station) {
        var state = station.getBlockState();
        var ticker = state.getTicker(h.getLevel(), OrbitalContent.RECTENNA_ENTITY.get());
        h.assertTrue(ticker != null, "Missing registered rectenna ticker");
        ticker.tick(h.getLevel(), station.getBlockPos(), state, station);
    }
    private static IEnergyStorage output(RectennaEntity station) {
        return station.getCapability(ForgeCapabilities.ENERGY, Direction.DOWN).orElseThrow(IllegalStateException::new);
    }
    private static boolean same(ItemStack a, ItemStack b) {
        return !a.isEmpty() && a.getCount() == 1 && a.save(new CompoundTag()).equals(b.save(new CompoundTag()));
    }
    private static ItemStack measuredDish() {
        var water = NaturalWaterProfiles.sampleVariant(0, 1000).planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
        var steel = SteelForgingProcess.prepare(new ItemStack(SteelContent.STEEL_INGOT.get())).products().get(0);
        return OrbitalFabrication.prepare(List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("silver")),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("titanium")),
                ImpurityMaterials.create(water.pureWater()), steel, ItemStack.EMPTY)).outputs().get(0);
    }
}
