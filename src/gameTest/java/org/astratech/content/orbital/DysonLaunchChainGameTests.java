package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.precision.PrecisionMachineBlock;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.precision.PrecisionStation;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;

/** The only flights in this isolated ledger come from twelve installed, fully paid controllers. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class DysonLaunchChainGameTests {
    private static final String BATCH = "dyson_launch_chain";
    private static final int FLEET = 12, OUT = PrecisionMachineEntity.OUTPUT;
    private static final long G = 1_000_000L;
    private static Formation running;

    private DysonLaunchChainGameTests() { }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 2900)
    public static void flyTwelveCollectorsGuideFourTriplesAndRunTheGroundTrialsOnTheirOwnDownlink(GameTestHelper h) {
        h.assertTrue(running == null && OrbitalLedger.supported(h.getLevel()), "Require an isolated overworld");
        var formation = new Formation(h);
        running = formation;
        formation.start();
    }

    @AfterBatch(batch = BATCH)
    public static void restoreLedgerOnTimeout(ServerLevel world) {
        if (running != null && running.world == world) running.close();
    }

    private static ItemStack gas(String name, long grams) { return ImpurityMaterials.create(MineralDeposits.amount(name, grams * G)); }
    private static ItemStack cooler() { return new ItemStack(EngineeringComponentContent.GLASS_COOLER.get()); }
    private static boolean same(ItemStack a, ItemStack b) {
        return !a.isEmpty() && a.save(new CompoundTag()).equals(b.save(new CompoundTag()));
    }
    private static int paid(int step) {
        return 8 * Math.min(40, step) + 24 * Math.max(0, Math.min(step, 200) - 40) + 16 * Math.max(0, step - 200);
    }
    private static CompoundTag work(PrecisionMachineEntity machine) {
        return machine.saveWithoutMetadata().getCompound(PrecisionMachineEntity.KEY);
    }

    private static final class Formation {
        final GameTestHelper h;
        final ServerLevel world;
        final OrbitalLedger original;
        final CompoundTag baseline;
        final boolean dirty;
        final PrecisionMachineEntity[] pads = new PrecisionMachineEntity[FLEET];
        final UUID[] ids = new UUID[FLEET];
        final Set<UUID> guided = new HashSet<>();
        final List<RectennaEntity> sites = new ArrayList<>();
        final List<BlockPos> placed = new ArrayList<>();
        final ItemStack payload = OrbitalFabrication.exampleSatellite();
        final ItemStack[] mirrors = new ItemStack[3], hydrogen = new ItemStack[FLEET], oxygen = new ItemStack[FLEET];
        final int[] funding = new int[FLEET];
        final List<ItemStack> recovered = new ArrayList<>();
        final MaterialComposition gases = MaterialProfiles.require(gas("hydrogen", 108)).plus(MaterialProfiles.require(gas("oxygen", 864)));
        OrbitalLedger ledger;
        boolean closed;
        long last;
        int elapsed, launcherFE, guidanceFE, downlinkFE, returnedFE, set, formationTick, fullTicks, reloads;
        int minBudget = Integer.MAX_VALUE, maxBudget;

        Formation(GameTestHelper helper) {
            h = helper;
            world = h.getLevel();
            original = OrbitalLedger.get(world);
            baseline = original.save(new CompoundTag()).copy();
            dirty = original.isDirty();
        }

        void start() {
            boolean ok = false;
            try (var players = new GameTestPlayers(h)) {
                world.getDataStorage().set(OrbitalLedger.DATA_NAME, new OrbitalLedger());
                ledger = OrbitalLedger.get(world);
                h.assertTrue(ledger.count() == 0 && ledger.swarm().complete() == 0 && ledger.capacity(world) == 0,
                        "No synthetic launch or downlink at startup");
                // The 7 x 5 x 7 template fits a common foundation, twelve distinct masts and nine receiver columns.
                for (var p : BlockPos.betweenClosed(0, 1, 0, 6, 1, 6)) h.setBlock(p, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
                var player = players.create();
                for (int i = 0; i < FLEET; ++i) {
                    var p = new BlockPos(1 + i % 4, 2, 1 + 2 * (i / 4));
                    for (int k = 0; k < 3; ++k) h.setBlock(p.south().above(k), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
                    h.setBlock(p, OrbitalContent.LAUNCH_CONTROLLER.get().defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
                    placed.add(p);
                    var pad = pads[i] = TestStackData.getBlockEntity(h, p);
                    insert(pad, 0, payload.copy());
                    insert(pad, 1, gas("hydrogen", 108));
                    insert(pad, 2, gas("oxygen", 864));
                    select(player, pad, "launch");
                }
                for (var pad : pads) {
                    h.assertTrue(PrecisionStation.LAUNCH.inspect(world, pad.getBlockPos(), Direction.NORTH) == PrecisionStation.Fault.READY,
                            "Unobstructed pad at " + pad.getBlockPos());
                }
                last = world.getGameTime();
                fuelLaunch();
                h.onEachTick(this::tick);
                ok = true;
            } finally { if (!ok) close(); }
        }

        void select(ServerPlayer player, PrecisionMachineEntity pad, String expected) {
            var pos = pad.getBlockPos();
            player.setPos(pos.getCenter().add(0, 1.5, 0));
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.HOPPER));
            var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
            h.assertTrue(pad.getBlockState().use(world, player, InteractionHand.MAIN_HAND, hit).consumesAction()
                            && pad.automaticProgram().equals(expected) && player.getMainHandItem().getCount() == 1,
                    "Select the actual job " + expected);
        }
        IItemHandler items(PrecisionMachineEntity pad) {
            return TestStackData.capability(world, ForgeCapabilities.ITEM_HANDLER, pad.getBlockPos(), Direction.EAST);
        }
        IEnergyStorage inlet(PrecisionMachineEntity pad) {
            return TestStackData.capability(world, ForgeCapabilities.ENERGY, pad.getBlockPos(), Direction.EAST);
        }
        IEnergyStorage outlet(RectennaEntity station) {
            return TestStackData.capability(world, ForgeCapabilities.ENERGY, station.getBlockPos(), Direction.WEST);
        }
        void insert(PrecisionMachineEntity pad, int slot, ItemStack stack) {
            var port = items(pad);
            h.assertTrue(port.getStackInSlot(slot).isEmpty() && port.insertItem(slot, stack.copy(), true).isEmpty()
                    && port.getStackInSlot(slot).isEmpty() && port.insertItem(slot, stack.copy(), false).isEmpty()
                    && same(port.getStackInSlot(slot), stack), "Transfer exactly one actual launch input into " + slot);
            stack.shrink(1);
        }
        ItemStack take(PrecisionMachineEntity pad, int slot) {
            var port = items(pad);
            var preview = port.extractItem(slot, 1, true);
            h.assertTrue(same(preview, port.getStackInSlot(slot)), "Preview the actual output " + slot);
            var product = port.extractItem(slot, 1, false);
            h.assertTrue(same(product, preview) && port.extractItem(slot, 1, false).isEmpty(), "Claim each output once");
            return product;
        }
        void water(PrecisionMachineEntity pad, int grams) {
            var returned = take(pad, OUT);
            var ledger = ImpurityMaterials.requireContents(returned);
            h.assertTrue(ledger.totalMicrograms() == grams * G && ledger.amountsMicrograms().keySet().stream()
                    .allMatch(lot -> lot.identity().equals(MaterialCatalog.WATER)), "Recover the stated amount as measured water");
            recovered.add(returned);
        }
        void fuelLaunch() {
            for (int i = 0; i < FLEET; ++i) {
                if (funding[i] == 25_600) continue;
                var port = inlet(pads[i]);
                int n = Math.min(512, 25_600 - funding[i]);
                h.assertTrue(port.receiveEnergy(n, true) == n && port.receiveEnergy(n, false) == n
                        && port.receiveEnergy(1, false) == 0, "One shared 512 FE launch inlet per tick");
                funding[i] += n;
                launcherFE += n;
            }
        }
        void tick() {
            if (closed || world.getGameTime() == last) return;
            boolean ok = false;
            try {
                h.assertTrue(world.getGameTime() == ++last, "Observe every real world tick");
                ++elapsed;
                if (elapsed <= 800) paying();
                else if (elapsed == 801) launched();
                else if (formationTick == 0) guide();
                else serve();
                ok = true;
            } finally { if (!ok) close(); }
        }
        void paying() {
            h.assertTrue(ledger.count() == 0 && ledger.capacity(world) == 0, "A partially paid rocket cannot deliver power");
            for (int i = 0; i < FLEET; ++i) {
                var pad = pads[i];
                h.assertTrue(pad.progress() == elapsed && pad.paid() == 32 * elapsed && inlet(pad).getEnergyStored() == funding[i] - pad.paid()
                        && items(pad).getStackInSlot(OUT).isEmpty(), "Launch meter at " + i + "/" + elapsed);
                if (elapsed == 1) ids[i] = work(pad).getUUID("Flight");
            }
            if (elapsed == 1) h.assertTrue(new HashSet<>(Arrays.asList(ids)).size() == FLEET, "Distinct flight IDs");
            fuelLaunch();
            if (elapsed == 1 || elapsed == 400 || elapsed == 800) reload();
        }

        void launched() {
            h.assertTrue(launcherFE == 307_200 && ledger.count() == FLEET && ledger.swarm().free() == FLEET,
                    "Only full launch payment can open twelve independent slots");
            reload();
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                for (int i = 0; i < FLEET; ++i) {
                    var pad = pads[i];
                    var receipt = work(pad);
                    h.assertTrue(receipt.getUUID("Flight").equals(ids[i]) && receipt.getCompound("Receipt").getUUID("Order").equals(ids[i])
                                    && inlet(pad).getEnergyStored() == 0 && ledger.matches(ids[i], payload)
                                    && same(ledger.satellite(ids[i]), payload) && items(pad).getStackInSlot(0).isEmpty(),
                            "The original, fully assembled payload entered orbit exactly once");
                    water(pad, 864);
                    hydrogen[i] = take(pad, OUT + 1);
                    oxygen[i] = take(pad, OUT + 2);
                    h.assertTrue(same(hydrogen[i], gas("hydrogen", 12)) && same(oxygen[i], gas("oxygen", 96))
                                    && gases.equals(MaterialProfiles.require(recovered.get(i)).plus(MaterialProfiles.require(hydrogen[i]))
                                            .plus(MaterialProfiles.require(oxygen[i]))) && !work(pad).contains("Flight") && pad.comparator() == 0,
                            "Retain both complementary propellant batches and water");
                    select(player, pad, "manual");
                }
                reload();
                for (var plane : DysonSwarm.Plane.values()) {
                    int index = plane.ordinal();
                    var station = place(6, 2 * index);
                    player.setPos(station.getBlockPos().getCenter().add(0, 1.5, 0));
                    h.assertTrue(station.selectPlane(player, plane), "Select " + plane.id());
                    mirrors[index] = OrbitalFabrication.exampleDish();
                }
            }
            bind();
        }
        RectennaEntity place(int x, int z) {
            var p = new BlockPos(x, 2, z);
            h.assertTrue(h.getBlockState(p).isAir() && h.getBlockState(p.below()).is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get()),
                    "Each antenna has a free column and a real base");
            h.setBlock(p, OrbitalContent.RECTENNA.get());
            placed.add(p);
            RectennaEntity station = TestStackData.getBlockEntity(h, p);
            sites.add(station);
            h.assertTrue(OrbitalLedger.openSky(world, station.getBlockPos()), "Only unobstructed receivers");
            return station;
        }
        void bind() {
            ++set;
            for (int i = 0; i < 3; ++i) {
                var station = sites.get(i);
                var mirror = mirrors[i];
                var prior = ledger.save(new CompoundTag());
                h.assertTrue(station.mount(mirror, true) && !mirror.isEmpty() && prior.equals(ledger.save(new CompoundTag()))
                                && station.mount(mirror, false) && mirror.isEmpty() && station.guidanceSteps() == 0
                                && station.plane() == DysonSwarm.Plane.values()[i] && OrbitalFabrication.isDish(station.trackingMirror()),
                        "Bind one held instrument to its own plane");
                var ticket = station.saveWithoutMetadata().getCompound(RectennaEntity.DATA_KEY).getUUID("Target");
                h.assertTrue(ledger.matches(ticket, payload) && guided.add(ticket), "Never guide a launched collector twice");
            }
            var snapshot = ledger.swarm();
            h.assertTrue(snapshot.complete() == (set - 1) * 3 && snapshot.pending() == 3 && snapshot.free() == 12 - 3 * set,
                    "Exactly one new triple was reserved");
        }
        int account() {
            int received = 0, guidance = 0;
            for (var station : sites) {
                h.assertTrue(!station.quarantined() && station.sentThisTick() == 0, "No receiver can reach a pad outside the test transfer");
                received += station.receivedThisTick();
                guidance += station.guidanceThisTick();
            }
            h.assertTrue(ledger.delivered(world) == received && received <= ledger.capacity(world), "Receiver grants close against the world frame");
            downlinkFE += received;
            guidanceFE += guidance;
            return received;
        }
        void balance() {
            int held = 0;
            for (var station : sites) held += station.storedEnergy();
            h.assertTrue(downlinkFE == held + guidanceFE + returnedFE, "No duplicated guidance or downlink after reload at " + elapsed);
        }
        void guide() {
            account();
            balance();
            int expected = (set - 1) * 14_400;
            for (var station : sites) {
                int steps = station.guidanceSteps();
                h.assertTrue(steps >= 0 && steps <= 240 && station.guidancePaid() == paid(steps), "Three-stage guidance charge");
                expected += paid(steps);
            }
            var view = ledger.swarm();
            h.assertTrue(expected == guidanceFE && view.complete() + view.pending() == 3 * set && view.free() == 12 - 3 * set,
                    "Every paid step belongs to one of the actual launched collectors");
            if (elapsed == 841 || elapsed == 1001 || elapsed == 1401) reload();
            if (view.pending() != 0) return;
            h.assertTrue(view.equator() == set && view.inclined() == set && view.polar() == set && view.sets() == set
                            && view.layers() == set / 4 && guidanceFE == set * 14_400, "A complete, independently funded group");
            reload();
            for (int i = 0; i < 3; ++i) {
                var station = sites.get(i);
                var held = station.trackingMirror();
                mirrors[i] = station.unmount();
                h.assertTrue(same(mirrors[i], held) && same(held, OrbitalFabrication.exampleDish()) && station.unmount().isEmpty()
                                && station.guidanceSteps() == -1, "One original mirror recovered from each completed command");
            }
            if (set < 4) {
                bind();
                return;
            }
            h.assertTrue(guided.equals(new HashSet<>(Arrays.asList(ids))) && view.stage() == DysonSwarm.Stage.SPHERE
                            && view.dayFE() == 1_344 && view.nightFE() == 896 && guidanceFE == 57_600,
                    "All twelve real flights form one commissioned layer");
            for (int i = 0; i < 3; ++i) {
                h.assertTrue(!sites.get(i).mount(mirrors[i], false) && !mirrors[i].isEmpty(), "No thirteenth flight");
            }
            formationTick = elapsed;
            // Even if all three guidance buffers are full, six new sites can accept the largest clear-day budget.
            // The x=0 group is opposite mast columns, never adjacent to an energy input.
            for (int z : new int[]{0, 2, 4, 6}) place(0, z);
            place(6, 1);
            place(6, 3);
            Arrays.fill(funding, 0);
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                for (int i = 0; i < FLEET; ++i) {
                    var pad = pads[i];
                    h.assertTrue(inlet(pad).getEnergyStored() == 0, "No starter FE for the ground trial");
                    insert(pad, 0, cooler());
                    insert(pad, 1, hydrogen[i]);
                    insert(pad, 2, oxygen[i]);
                    h.assertTrue(hydrogen[i].isEmpty() && oxygen[i].isEmpty(), "The actual launch remainders left external storage");
                    select(player, pad, "ground_test");
                }
            }
        }

        void serve() {
            int received = account();
            boolean day = Math.floorMod(world.getDayTime(), 24_000L) < 12_000L;
            int divisor = world.isThundering() ? 4 : world.isRaining() ? 2 : 1;
            int expected = (day ? 1_344 : 896) / divisor;
            h.assertTrue(ledger.capacity(world) == expected && ledger.count() == 12 && ledger.swarm().layers() == 1
                            && guidanceFE == 57_600, "The layer activates the tick after the last link, with current weather");
            if (elapsed == formationTick + 1 || elapsed == formationTick + 92) reload();
            int before = returnedFE;
            int[] thisTick = new int[FLEET];
            for (var site : sites) {
                // Consume at most this tick's newly delivered FE. Pre-commissioning charge remains in local storage.
                int available = site.receivedThisTick();
                var port = outlet(site);
                while (available > 0 && returnedFE < 76_800) {
                    int index = -1;
                    for (int i = 0; i < FLEET; ++i) {
                        if (thisTick[i] < 512 && funding[i] < 6_400 && (index < 0 || funding[i] < funding[index])) index = i;
                    }
                    if (index < 0) break;
                    int amount = Math.min(available, Math.min(512 - thisTick[index], 6_400 - funding[index]));
                    var sink = inlet(pads[index]);
                    h.assertTrue(port.extractEnergy(amount, true) == amount && sink.receiveEnergy(amount, true) == amount
                            && port.extractEnergy(amount, false) == amount && sink.receiveEnergy(amount, false) == amount,
                            "Transfer a current-frame grant over the live FE capabilities");
                    available -= amount;
                    thisTick[index] += amount;
                    funding[index] += amount;
                    returnedFE += amount;
                }
            }
            if (elapsed <= formationTick + 16) {
                h.assertTrue(received == expected && returnedFE - before == expected && expected > (day ? 768 : 192) / divisor,
                        "The complete layer's entire weather-adjusted grant must reach the original launch sites");
                ++fullTicks;
                minBudget = Math.min(minBudget, received);
                maxBudget = Math.max(maxBudget, received);
            }
            balance();
            int finished = 0;
            for (int i = 0; i < FLEET; ++i) {
                var pad = pads[i];
                if (pad.comparator() == 15) {
                    h.assertTrue(funding[i] == 6_400 && inlet(pad).getEnergyStored() == 0 && pad.paid() == 0,
                            "Only fully paid ground-test products may be released");
                    if (items(pad).getStackInSlot(0).is(EngineeringComponentContent.GLASS_COOLER.get())) ++finished;
                } else {
                    h.assertTrue(pad.paid() == 32 * pad.progress() && pad.paid() + inlet(pad).getEnergyStored() == funding[i],
                            "Close every partial ground-test payment");
                }
            }
            if (finished == FLEET) finish();
        }

        void reload() {
            var saved = ledger.save(new CompoundTag());
            var old = ledger;
            int delivered = old.delivered(world);
            var copy = OrbitalLedger.load(saved.copy());
            h.assertTrue(!copy.quarantined() && copy.save(new CompoundTag()).equals(saved), "Canonical world account at " + elapsed);
            world.getDataStorage().set(OrbitalLedger.DATA_NAME, copy);
            ledger = OrbitalLedger.get(world);
            for (int i = 0; i < FLEET; ++i) {
                var pad = pads[i];
                var prior = pad.saveWithoutMetadata();
                var staleItems = items(pad);
                var stalePower = inlet(pad);
                pad.load(prior.copy());
                pad.processTick();
                h.assertTrue(!pad.quarantined() && !stalePower.canReceive() && staleItems.getSlotLimit(0) == 0
                                && staleItems.extractItem(OUT, 1, false).isEmpty() && pad.saveWithoutMetadata().equals(prior),
                        "Same-tick controller reload changed payment or returns at " + i);
                if (elapsed <= 800) h.assertTrue(work(pad).getUUID("Flight").equals(ids[i]), "Ticket changed mid-launch");
                else h.assertTrue(ledger.matches(ids[i], payload), "Original flight lost on reload");
            }
            for (var station : sites) {
                var prior = station.saveWithoutMetadata();
                var oldPower = outlet(station);
                station.load(prior.copy());
                RectennaEntity.serverTick(world, station.getBlockPos(), station.getBlockState(), station);
                h.assertTrue(!station.quarantined() && prior.equals(station.saveWithoutMetadata()) && !oldPower.canExtract()
                                && oldPower.extractEnergy(256, false) == 0, "Same-tick rebind cannot duplicate mirror, guidance or receipt");
            }
            h.assertTrue(!old.canGuide(world) && ledger.delivered(world) == delivered && ledger.save(new CompoundTag()).equals(saved),
                    "Reload cannot repeat an order or refresh a grant");
            ++reloads;
        }

        void finish() {
            reload();
            for (var pad : pads) {
                water(pad, 108);
                h.assertTrue(same(items(pad).getStackInSlot(0), cooler()) && items(pad).getStackInSlot(1).isEmpty()
                                && items(pad).getStackInSlot(2).isEmpty() && pad.comparator() == 0 && !work(pad).contains("Flight"),
                        "One returned cooler per pad, no leftover propellant or additional flight");
            }
            var water = ImpurityMaterials.mergeContents(recovered);
            h.assertTrue(water.totalMicrograms() == 11_664 * G && water.elementalComposition().equals(gases.times(12))
                            && recovered.size() == 24 && launcherFE == 307_200 && guidanceFE == 57_600 && returnedFE == 76_800
                            && fullTicks == 16 && ledger.count() == FLEET && ledger.swarm().free() == 0 && ledger.swarm().pending() == 0,
                    "Propellant, paid work, orbital membership, and the twelve new ground trials must close");
            var orders = ledger.save(new CompoundTag()).getCompound("Guidance").getList("Orders", Tag.TAG_COMPOUND);
            var restored = new HashSet<UUID>();
            for (int i = 0; i < orders.size(); ++i) {
                var row = orders.getCompound(i);
                h.assertTrue(row.getInt("Steps") == 240 && row.getInt("Paid") == 4_800 && restored.add(row.getUUID("Flight")),
                        "One fully paid guidance record for each unique launch");
            }
            h.assertTrue(restored.equals(guided) && Arrays.stream(mirrors).allMatch(OrbitalFabrication::isDish)
                    && sites.stream().allMatch(site -> site.trackingMirror().isEmpty()), "Recover exactly three physical mirrors");
            balance();
            close();
            h.assertTrue(OrbitalLedger.get(world) == original && original.isDirty() == dirty && baseline.equals(original.save(new CompoundTag())),
                    "Restore the untouched pre-test world ledger and dirty flag");
            System.out.println("DYSON_LAUNCH_CHAIN_PASS launches=12 launch_FE=307200 sets=4 layers=1 mirrors=3 guidance_FE=57600"
                    + " trials=12 trial_FE=76800 water_ug=" + water.totalMicrograms() + " receipts=24 reloads=" + reloads
                    + " full_ticks=" + fullTicks + " min_FE=" + minBudget + " max_FE=" + maxBudget
                    + " generated_FE=" + downlinkFE + " elapsed=" + elapsed + " restored=true");
            h.succeed();
        }
        void close() {
            if (closed) return;
            closed = true;
            try {
                for (var site : sites) site.unmount();
                // Disconnect the temporary stations and pending controllers before restoring the real ledger.
                for (int i = placed.size() - 1; i >= 0; --i) {
                    var p = placed.get(i);
                    if (h.getBlockState(p).is(OrbitalContent.RECTENNA.get()) || h.getBlockState(p).is(OrbitalContent.LAUNCH_CONTROLLER.get()))
                        h.setBlock(p, Blocks.AIR);
                }
            } finally {
                world.getDataStorage().set(OrbitalLedger.DATA_NAME, original);
                running = null;
            }
        }
    }
}
