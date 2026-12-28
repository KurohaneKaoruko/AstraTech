package org.astratech.content.orbital;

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
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryConnections;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PrecisionMachineBlock;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.precision.PrecisionMachineEntity.Status;
import org.astratech.content.precision.PrecisionMenu;
import org.astratech.content.precision.PrecisionStation;
import org.astratech.content.precision.PrecisionStation.Fault;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OrbitalMachineGameTests {
    private static final BlockPos A = new BlockPos(2, 2, 2), B = new BlockPos(5, 2, 2), BENCH = new BlockPos(2, 2, 5);
    private static final String KEY = PrecisionMachineEntity.KEY, TRIAL = "orbital_launchers";
    private static final ItemStack NONE = ItemStack.EMPTY;
    private static final long G = 1_000_000L;
    private static Run active;

    private OrbitalMachineGameTests() { }

    private static PrecisionMachineEntity pad(GameTestHelper h, BlockPos p) {
        for (var tile : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, -1, 1)))
            h.setBlock(tile, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        tower(h, p.south(), true);
        h.setBlock(p, OrbitalContent.LAUNCH_CONTROLLER.get().defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
        return TestStackData.getBlockEntity(h, p);
    }
    private static void tower(GameTestHelper h, BlockPos p, boolean present) {
        for (int i = 0; i < 3; ++i) h.setBlock(p.above(i), present ? MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get() : Blocks.AIR);
    }
    private static PrecisionMachineEntity assembly(GameTestHelper h) {
        h.setBlock(BENCH.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        h.setBlock(BENCH.south(), MaterialBlocks.FILTER_HOUSING.get());
        h.setBlock(BENCH, OrbitalContent.ORBITAL_WORKBENCH.get().defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
        return TestStackData.getBlockEntity(h, BENCH);
    }
    private static Fault fault(GameTestHelper h, Direction facing) {
        return PrecisionStation.LAUNCH.inspect(h.getLevel(), h.absolutePos(A), facing);
    }
    private static ItemStack batch(String substance, long grams) {
        return ImpurityMaterials.create(MineralDeposits.amount(substance, grams * G));
    }
    private static ItemStack fixture() { return new ItemStack(EngineeringComponentContent.GLASS_COOLER.get()); }
    private static List<ItemStack> charge(ItemStack payload, long hydrogen, long oxygen) {
        return List.of(payload, batch("hydrogen", hydrogen), batch("oxygen", oxygen), NONE, NONE, NONE);
    }
    private static void fill(GameTestHelper h, PrecisionMachineEntity machine, List<ItemStack> charge) {
        var port = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), Direction.UP);
        for (int i = 0; i < charge.size(); ++i) {
            var stack = charge.get(i);
            if (stack.isEmpty()) continue;
            h.assertTrue(port.insertItem(i, stack.copy(), true).isEmpty() && port.getStackInSlot(i).isEmpty()
                    && port.insertItem(i, stack.copy(), false).isEmpty() && ItemStack.matches(port.getStackInSlot(i), stack),
                    "Real input and simulation must agree for " + machine.station() + " slot " + i);
        }
    }
    private static ItemStack take(GameTestHelper h, PrecisionMachineEntity be, int i, ItemStack expected) {
        var out = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, be.getBlockPos(), Direction.DOWN);
        var saved = be.saveWithoutMetadata();
        h.assertTrue(ItemStack.matches(out.extractItem(i, 64, true), expected) && be.saveWithoutMetadata().equals(saved),
                "Output simulation consumed a lot in slot " + i);
        var actual = out.extractItem(i, 64, false);
        h.assertTrue(ItemStack.matches(expected, actual) && out.extractItem(i, 64, false).isEmpty(), "Claim exactly once in slot " + i);
        return actual;
    }
    private static CompoundTag work(PrecisionMachineEntity be) { return be.saveWithoutMetadata().getCompound(KEY); }
    private static ServerPlayer player(GameTestHelper h, GameTestPlayers players) {
        var player = players.create();
        player.setPos(h.absolutePos(A).getCenter().add(0, 0, -1.5));
        player.setYRot(0);
        player.getInventory().clearContent();
        return player;
    }
    private static void withdraw(GameTestHelper h, ServerPlayer user) {
        var pos = h.absolutePos(A);
        var hit = new BlockHitResult(pos.getCenter(), Direction.NORTH, pos, false);
        user.setShiftKeyDown(true);
        h.assertTrue(user.gameMode.useItemOn(user, h.getLevel(), user.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                .consumesAction(), "Server sneak-use on the controller");
    }

    @GameTest(template = "empty", batch = "orbital_machine")
    public static void inspectAllMastOrientationsSlabCellsAndSkyAndDoNotRenderAFalsePipe(GameTestHelper h) {
        var pad = pad(h, A);
        var bench = assembly(h);
        tower(h, A.south(), false);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var rear = A.relative(facing.getOpposite());
            h.assertTrue(fault(h, facing) == Fault.TOWER, "No implied mast");
            tower(h, rear, true);
            h.assertTrue(fault(h, facing) == Fault.READY && fault(h, facing.getOpposite()) == Fault.TOWER,
                    "Only the actual rear accepts a mast for " + facing);
            for (int i = 0; i < 3; ++i) {
                h.setBlock(rear.above(i), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
                h.assertTrue(fault(h, facing) == Fault.TOWER, "Every mast segment must be refractory " + i);
                h.setBlock(rear.above(i), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            }
            for (var fitting : List.of(MaterialBlocks.FILTER_HOUSING.get(), MaterialBlocks.CHEMICAL_MANIFOLD.get())) {
                for (var side : Direction.values()) {
                    h.assertTrue(!ElectrochemistryConnections.connects(fitting.defaultBlockState(), side,
                            pad.getBlockState().setValue(PrecisionMachineBlock.FACING, facing)), "A mast cannot take a rinse line");
                    h.assertTrue(ElectrochemistryConnections.connects(fitting.defaultBlockState(), side,
                            bench.getBlockState().setValue(PrecisionMachineBlock.FACING, facing)) == (side == facing), "Rear filter only");
                }
            }
            tower(h, rear, false);
        }
        tower(h, A.south(), true);
        for (var p : BlockPos.betweenClosed(A.offset(-1,-1,-1), A.offset(1,-1,1))) {
            h.setBlock(p, Blocks.STONE);
            h.assertTrue(fault(h, Direction.NORTH) == Fault.BASE, "Missing steel foundation tile " + p);
            h.setBlock(p, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        }
        for (var roof : List.of(Blocks.GLASS, Blocks.WATER, Blocks.STONE)) {
            h.setBlock(A.above(3), roof);
            h.assertTrue(fault(h, Direction.NORTH) == Fault.SKY, "Clear the whole column including " + roof);
            h.setBlock(A.above(3), Blocks.AIR);
        }
        var nether = h.getLevel().getServer().getLevel(Level.NETHER);
        h.assertTrue(fault(h, Direction.NORTH) == Fault.READY && PrecisionStation.LAUNCH.inspect(nether, h.absolutePos(A), Direction.NORTH)
                == Fault.OVERWORLD, "A matching coordinate in the Nether is not another launch site");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_machine")
    public static void aPaidControllerTravelsAsOneBlockAndCanCancelOnlyItsPhysicalInputs(GameTestHelper h) {
        var first = pad(h, A);
        var charge = charge(OrbitalFabrication.exampleSatellite(), 96, 768);
        fill(h, first, charge);
        var input = first.items();
        var power = first.energyStorage();
        h.assertTrue(power.receiveEnergy(512, true) == 512 && !work(first).contains("Flight") && power.receiveEnergy(512, false) == 512,
                "Simulation cannot issue a flight");
        first.processTick();
        var saved = work(first);
        var id = saved.getUUID("Flight");
        h.assertTrue(first.progress() == 1 && saved.getCompound("Work").getUUID("Order").equals(id)
                && !OrbitalLedger.get(h.getLevel()).contains(id), "One paid tick is not a completed launch");
        try (var players = new GameTestPlayers(h)) {
            var user = player(h, players);
            var menu = new PrecisionMenu(1, user.getInventory(), first);
            menu.clicked(0, 0, ClickType.PICKUP, user);
            menu.clicked(1, 0, ClickType.QUICK_MOVE, user);
            h.assertTrue(menu.locked() && menu.getSlot(2).isActive() && !menu.getSlot(3).isActive() && menu.getCarried().isEmpty()
                    && user.getInventory().isEmpty() && menu.duration() == 800 && menu.paid() == 32,
                    "Only three input slots, locked from hand and shift operations");
            h.setBlock(A, Blocks.AIR);
            first.release();
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(A)).inflate(.1));
            h.assertTrue(drops.size() == 1 && !menu.stillValid(user) && !power.canReceive() && input.getStackInSlot(0).isEmpty(),
                    "Only the sealed controller may carry a paid load");
            var body = drops.get(0).getItem().copy();
            drops.get(0).discard();
            user.setItemInHand(InteractionHand.MAIN_HAND, body);
            var floor = h.absolutePos(A.below());
            var hit = new BlockHitResult(floor.getCenter().add(0, .5, 0), Direction.UP, floor, false);
            h.assertTrue(user.gameMode.useItemOn(user, h.getLevel(), body, InteractionHand.MAIN_HAND, hit).consumesAction()
                    && body.isEmpty(), "Place a carried pad");
            PrecisionMachineEntity restored = TestStackData.getBlockEntity(h, A);
            restored.processTick();
            h.assertTrue(saved.equals(work(restored)) && !restored.quarantined() && !menu.stillValid(user)
                    && restored.energyStorage().receiveEnergy(32, false) == 0, "No free progress or renewed inlet after transfer");
            withdraw(h, user);
            for (int i = 0; i < 3; ++i) h.assertTrue(user.getInventory().findSlotMatchingItem(charge.get(i)) >= 0
                    && restored.items().getStackInSlot(i).isEmpty(), "Return only the original stacks " + i);
            h.assertTrue(restored.progress() == 0 && restored.energyStorage().getEnergyStored() == 480 && !work(restored).contains("Flight")
                    && !OrbitalLedger.get(h.getLevel()).contains(id), "Cancel drops the order but never refunds spent FE");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_machine")
    public static void unloadingRevokesResolvedPortsAndMenusEvenWhenTheSameControllerReturns(GameTestHelper h) {
        var be = pad(h, A);
        var payload = OrbitalFabrication.exampleSatellite();
        var inlet = be.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.EAST);
        var supply = be.getCapability(ForgeCapabilities.ENERGY, Direction.WEST);
        var oldItems = inlet.orElseThrow(AssertionError::new);
        var oldEnergy = supply.orElseThrow(AssertionError::new);
        h.assertTrue(oldItems.insertItem(0, payload.copy(), false).isEmpty() && oldEnergy.receiveEnergy(300, false) == 300,
                "Acquire and use actual attached ports before unload");
        var hydrogen = batch("hydrogen", 96);
        try (var players = new GameTestPlayers(h)) {
            var user = player(h, players);
            var menu = new PrecisionMenu(1, user.getInventory(), be);
            h.assertTrue(menu.stillValid(user), "Menu initially live");
            var before = work(be);
            be.onChunkUnloaded();
            be.processTick();
            be.release();
            menu.clicked(0, 0, ClickType.QUICK_MOVE, user);
            h.assertTrue(!menu.stillValid(user) && user.getInventory().isEmpty() && !be.canUse(user)
                    && oldItems.getStackInSlot(0).isEmpty() && !oldEnergy.canReceive()
                    && oldEnergy.receiveEnergy(100, false) == 0 && !oldItems.insertItem(1, hydrogen.copy(), false).isEmpty()
                    && before.equals(work(be)), "Unloaded but still attached cannot tick, drop, move items or charge");
            be.onLoad();
            var freshItems = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, be.getBlockPos(), Direction.EAST);
            var freshEnergy = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, be.getBlockPos(), Direction.WEST);
            h.assertTrue(!inlet.isPresent() && !supply.isPresent() && !menu.stillValid(user) && be.canUse(user)
                    && oldItems.getStackInSlot(0).isEmpty() && !oldItems.insertItem(1, hydrogen.copy(), false).isEmpty()
                    && oldEnergy.receiveEnergy(100, false) == 0 && ItemStack.matches(freshItems.getStackInSlot(0), payload)
                    && freshEnergy.receiveEnergy(512, true) == 212 && before.equals(work(be)), "Only new leases see the restored inventory");
            h.assertTrue(freshEnergy.receiveEnergy(512, false) == 212 && freshItems.insertItem(1, hydrogen.copy(), false).isEmpty()
                    && freshItems.insertItem(2, batch("oxygen", 768), false).isEmpty(), "Same-tick inlet budget survives reload");
            be.processTick();
            var paid = be.saveWithoutMetadata();
            be.onChunkUnloaded();
            be.loadCustomOnly(paid, h.getLevel().registryAccess());
            var asleep = be.energyStorage();
            var hidden = be.items();
            h.assertTrue(!asleep.canReceive() && hidden.getStackInSlot(0).isEmpty(), "Loading NBT cannot reopen unloaded ports");
            be.onLoad();
            be.processTick();
            h.assertTrue(!freshEnergy.canReceive() && !asleep.canReceive() && hidden.getStackInSlot(0).isEmpty()
                    && freshItems.getStackInSlot(0).isEmpty() && be.energyStorage().getEnergyStored() == 480
                    && be.energyStorage().receiveEnergy(512, false) == 0 && be.progress() == 1 && be.paid() == 32
                    && paid.getCompound(KEY).equals(work(be)), "Reload cannot reopen a stale lease or issue a second paid tick");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_machine")
    public static void malformedFlightProofLocksAllPortsAndSurvivesSaving(GameTestHelper h) {
        var be = pad(h, A);
        var raw = new ItemStack(OrbitalContent.COLLECTOR_SATELLITE.get());
        h.assertTrue(ItemStack.matches(be.items().insertItem(0, raw, false), raw) && !be.items().isItemValid(3, fixture()),
                "Do not accept a blank payload or hidden slot");
        fill(h, be, charge(OrbitalFabrication.exampleSatellite(), 96, 768));
        be.energyStorage().receiveEnergy(32, false);
        be.processTick();
        var original = be.saveWithoutMetadata();
        var lease = be.items();
        List<Consumer<CompoundTag>> invalid = List.of(
                n -> n.remove("Flight"), n -> n.getCompound("Work").remove("Order"),
                n -> n.getCompound("Work").putUUID("Order", UUID.randomUUID()),
                n -> n.putUUID("Flight", UUID.randomUUID()),
                n -> { n.putUUID("Flight", new UUID(0,0)); n.getCompound("Work").putUUID("Order", new UUID(0,0)); },
                n -> n.putInt("Paid", 31), n -> n.putInt("Progress", 800),
                n -> n.getCompound("Work").getList("Charge", Tag.TAG_COMPOUND).getCompound(0).remove("tag"));
        for (var mutation : invalid) {
            var damaged = original.copy();
            mutation.accept(damaged.getCompound(KEY));
            be.load(damaged.copy());
            be.processTick();
            h.assertTrue(be.quarantined() && !be.energyStorage().canReceive() && be.items().getStackInSlot(0).isEmpty()
                    && be.comparator() == 0 && be.saveWithoutMetadata().equals(damaged), "Preserve the original damaged ticket");
        }
        be.load(original);
        h.assertTrue(!be.quarantined() && lease.getStackInSlot(0).isEmpty() && be.progress() == 1
                && be.saveWithoutMetadata().equals(original), "A stale reference cannot reach a restored launch");
        h.succeed();
    }

    @GameTest(template = "empty", batch = TRIAL, timeoutTicks = 1100)
    public static void groundTestFeedsSecondFlightAlongsideTheMirrorAndTwoRecoverableLaunches(GameTestHelper h) {
        var run = new Run(h);
        run.start();
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First world tick"))
                .thenExecuteFor(1014, run::tick).thenExecute(run::finish).thenSucceed();
    }

    @AfterBatch(batch = TRIAL)
    public static void restoreOrbitalState(ServerLevel world) {
        if (active != null && active.world == world) active.restore();
    }

    /** A single isolated ledger for two independent launch pads. No stamped or synthetic payment state. */
    private static final class Run {
        final GameTestHelper h;
        final ServerLevel world;
        final List<ItemStack> first = charge(OrbitalFabrication.exampleSatellite(), 96, 768);
        final List<ItemStack> trial = charge(fixture(), 108, 864);
        final List<ItemStack> mirror = List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                StandardMaterials.kilogram(MaterialDefinitions.pureElement("silver")),
                StandardMaterials.gram(MaterialDefinitions.pureElement("titanium")).copyWithCount(48),
                ImpurityMaterials.create(NaturalWaterProfiles.sampleVariant(0, 1000)
                        .planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING).pureWater()),
                new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get()), NONE);
        final List<ItemStack> testOutputs = LaunchProcess.prepare(trial).outputs();
        final List<ItemStack> launchOutputs = LaunchProcess.prepare(first).outputs();
        final List<ItemStack> mirrorOutputs = OrbitalFabrication.prepare(mirror).outputs();
        PrecisionMachineEntity a, b, bench;
        OrbitalLedger original, ledger;
        boolean originalDirty;
        CompoundTag originalData, beforeCommit;
        ItemStack measured;
        UUID one, two;
        int time, fundedA, fundedB, fundedBench;
        long last;

        Run(GameTestHelper helper) { h = helper; world = h.getLevel(); }

        void start() {
            h.assertTrue(active == null && OrbitalLedger.supported(world), "Need a standalone Overworld ledger");
            original = OrbitalLedger.get(world);
            originalDirty = original.isDirty();
            originalData = original.save(new CompoundTag()).copy();
            active = this;
            boolean ok = false;
            try {
                ledger = install(new OrbitalLedger());
                a = pad(h, A);
                b = pad(h, B);
                bench = assembly(h);
                fill(h, a, first);
                fill(h, b, trial);
                fill(h, bench, List.of(mirror.get(0), mirror.get(1), mirror.get(2).copyWithCount(47), mirror.get(3), mirror.get(4)));
                a.processTick(); b.processTick(); bench.processTick();
                h.assertTrue(a.status() == Status.POWER && b.status() == Status.POWER && bench.status() == Status.INPUT
                        && !work(a).contains("Flight") && !work(b).contains("Flight") && ledger.count() == 0,
                        "A preview cannot allocate a launch or accept 47 g titanium");
                h.assertTrue(bench.items().insertItem(2, mirror.get(2).copyWithCount(1), false).isEmpty()
                        && ItemStack.matches(bench.items().getStackInSlot(2), mirror.get(2)), "Add the 48th titanium unit");
                fund();
                last = world.getGameTime();
                ok = true;
            } finally { if (!ok) restore(); }
        }
        OrbitalLedger install(OrbitalLedger replacement) {
            world.getDataStorage().set(OrbitalLedger.DATA_NAME, replacement);
            return OrbitalLedger.get(world);
        }
        int supply(PrecisionMachineEntity machine, int amount) {
            if (amount == 0) return 0;
            var energy = TestStackData.capability(world, ForgeCapabilities.ENERGY, machine.getBlockPos(), Direction.WEST);
            int n = Math.min(512, amount);
            h.assertTrue(energy.receiveEnergy(n, true) == n && energy.receiveEnergy(n, false) == n,
                    "FE simulation and payment must match at " + time);
            return n;
        }
        void fund() {
            fundedA += supply(a, 25_600 - fundedA);
            fundedB += supply(b, (time < 201 ? 6_400 : 32_000) - fundedB);
            fundedBench += supply(bench, 14_080 - fundedBench);
        }
        void tick() {
            boolean ok = false;
            try {
                ++time;
                h.assertTrue(world.getGameTime() == ++last, "Every server tick must be observed");
                // Observe this tick before changing any structure or feed for the next tick.
                a.processTick(); b.processTick(); bench.processTick();
                observeA();
                observeB();
                observeMirror();
                switch (time) {
                    case 200 -> h.setBlock(A.above(3), Blocks.GLASS);
                    case 202 -> h.setBlock(A.above(3), Blocks.AIR);
                    case 400 -> h.setBlock(A.south().above(), Blocks.AIR);
                    case 402 -> h.setBlock(A.south().above(), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
                    case 412 -> reloadInPlace();
                    case 600 -> h.setBlock(A.west().north().below(), Blocks.AIR);
                    case 602 -> h.setBlock(A.west().north().below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
                    case 701 -> conflict();
                    case 806 -> beforeCommit = a.saveWithoutMetadata().copy();
                    case 807 -> replayAcrossFiles();
                    case 808 -> finishFirst();
                    case 1013 -> finishSecond();
                }
                fund();
                ok = true;
            } finally { if (!ok || time == 1014) restore(); }
        }
        private static int stopped(int t, int change) { return Math.max(0, Math.min(2, t - change)); }
        void observeA() {
            if (time > 806) return;
            int ticks = time - stopped(time, 200) - stopped(time, 400) - stopped(time, 600);
            Fault reason = time == 201 || time == 202 ? Fault.SKY : time == 401 || time == 402 ? Fault.TOWER
                    : time == 601 || time == 602 ? Fault.BASE : Fault.READY;
            if (time == 1) one = work(a).getUUID("Flight");
            h.assertTrue(a.progress() == ticks && a.paid() == 32 * ticks && a.paid() + a.energyStorage().getEnergyStored() == fundedA
                    && a.duration() == 800 && a.locked() && a.status() == (reason == Fault.READY ? Status.RUNNING : Status.STRUCTURE)
                    && a.fault() == reason && a.items().getStackInSlot(6).isEmpty() && ledger.count() == 0,
                    "First stage, tower and sky payment at " + time + " got " + a.progress() + " / " + a.fault());
            if (time == 806) h.assertTrue(work(a).getUUID("Flight").equals(one) && a.energyStorage().getEnergyStored() == 0
                    && ItemStack.matches(first.get(0), a.items().getStackInSlot(0)), "Pay 25,600 FE before the satellite leaves");
        }
        void observeB() {
            if (time <= 200) {
                h.assertTrue(b.progress() == time && b.program().equals("ground_test") && b.paid() == 32 * time
                        && b.paid() + b.energyStorage().getEnergyStored() == fundedB && !work(b).contains("Flight"),
                        "A ground test cannot schedule an orbit at " + time);
            } else if (time == 201) {
                h.assertTrue(testOutputs.size() == 4 && b.comparator() == 15 && b.status() == Status.COLLECT
                        && b.energyStorage().getEnergyStored() == 0 && ledger.count() == 0 && !work(b).contains("Flight"),
                        "Complete a trial without recording an orbit");
                var water = take(h, b, 6, testOutputs.get(0));
                var hydrogen = take(h, b, 7, first.get(1));
                var oxygen = take(h, b, 8, first.get(2));
                h.assertTrue(ImpurityMaterials.requireContents(water).totalMicrograms() == 108 * G,
                        "Return 108 g of water with enough of both gases for flight");
                fill(h, b, List.of(first.get(0).copy(), hydrogen, oxygen));
            } else if (time <= 212) {
                h.assertTrue(b.status() == Status.COLLECT && b.progress() == 0 && b.paid() == 0 && b.comparator() == 15
                        && !work(b).contains("Flight") && b.energyStorage().getEnergyStored() == fundedB - 6400,
                        "One returned fixture must prevent any next charge at " + time);
                if (time == 212) {
                    var receipt = b.saveWithoutMetadata();
                    b.load(receipt.copy());
                    h.assertTrue(!b.quarantined() && receipt.equals(b.saveWithoutMetadata()), "Keep the new charge and old receipt separate");
                    take(h, b, 9, fixture());
                }
            } else if (time <= 1012) {
                if (time == 213) two = work(b).getUUID("Flight");
                h.assertTrue(!one.equals(two) && b.progress() == time - 212 && b.paid() == 32 * b.progress()
                        && b.paid() + b.energyStorage().getEnergyStored() == fundedB - 6400 && b.items().getStackInSlot(6).isEmpty()
                        && !ledger.contains(two), "Independent second flight at " + time);
            }
        }
        void observeMirror() {
            if (time <= 560) {
                int cost = 24 * Math.min(time, 240) + 32 * Math.max(0, Math.min(160, time - 240)) + 20 * Math.max(0, time - 400);
                h.assertTrue(bench.status() == Status.RUNNING && bench.progress() == time && bench.paid() == cost
                        && cost + bench.energyStorage().getEnergyStored() == fundedBench && bench.items().getStackInSlot(6).isEmpty(),
                        "Mirror stage meter at " + time);
            } else if (time == 561) {
                h.assertTrue(mirrorOutputs.size() == 4 && bench.status() == Status.COLLECT && bench.energyStorage().getEnergyStored() == 0,
                        "Return all three remainders with the finished mirror");
                var dish = take(h, bench, 6, mirrorOutputs.get(0));
                take(h, bench, 7, mirrorOutputs.get(1));
                var titanium = take(h, bench, 8, mirrorOutputs.get(2));
                take(h, bench, 9, mirrorOutputs.get(3));
                h.assertTrue(ImpurityMaterials.requireContents(titanium).totalMicrograms() == 133_000L, "Retain the last 133 mg");
                measured = OrbitalFabrication.prepare(List.of(dish, OpticsProcess.exampleArray(),
                        new ItemStack(LowPressureSteamEngineContent.ENGINE_ITEM.get()), new ItemStack(NativePowerContent.MECHANICAL_GENERATOR.get()),
                        new ItemStack(EngineeringItems.GOLD_WIRE.get()), new ItemStack(EngineeringItems.COPPER_WIRE.get()))).outputs().get(0);
                h.assertTrue(!ItemStack.matches(first.get(0), measured), "The real spring lot must differ from the reference mirror");
            }
        }
        void reloadInPlace() {
            var meter = a.energyStorage();
            var inlet = a.items();
            var state = a.saveWithoutMetadata();
            a.load(state.copy());
            a.processTick();
            h.assertTrue(!a.quarantined() && !meter.canReceive() && inlet.getStackInSlot(0).isEmpty() && state.equals(a.saveWithoutMetadata())
                    && work(a).getUUID("Flight").equals(one) && a.progress() == 408, "A reloaded controller cannot pay twice or change its order");
        }
        void conflict() {
            var state = a.saveWithoutMetadata();
            try {
                var other = install(new OrbitalLedger());
                h.assertTrue(other.deploy(one, measured, false) && !other.matches(one, first.get(0)), "Same ID, different actual batch");
                var foreign = other.save(new CompoundTag());
                a.processTick();
                h.assertTrue(a.quarantined() && a.comparator() == 0 && a.items().getStackInSlot(0).isEmpty()
                        && !a.energyStorage().canReceive() && a.saveWithoutMetadata().equals(state) && foreign.equals(other.save(new CompoundTag())),
                        "Never overwrite an existing, different payload");
                var damaged = install(OrbitalLedger.load(new CompoundTag()));
                h.assertTrue(damaged.quarantined() && a.quarantined() && a.saveWithoutMetadata().equals(state),
                        "A broken manifest must preserve the controller input and meter");
            } finally { install(ledger); }
            h.assertTrue(!a.quarantined() && state.equals(a.saveWithoutMetadata()), "World record recovery must reopen the same order");
        }
        void replayAcrossFiles() {
            var after = a.saveWithoutMetadata();
            var manifest = ledger.save(new CompoundTag());
            h.assertTrue(a.comparator() == 15 && work(a).getCompound("Receipt").getUUID("Order").equals(one)
                    && ledger.count() == 1 && ledger.matches(one, first.get(0)) && launchOutputs.size() == 1,
                    "Exactly one matching satellite and one water return");
            var old = a.items();
            // Save boundary 1. The independent manifest persisted, but the chunk still holds the last paid charge.
            a.load(beforeCommit.copy());
            try (var players = new GameTestPlayers(h)) {
                var user = player(h, players);
                withdraw(h, user);
                h.assertTrue(user.getInventory().isEmpty() && a.saveWithoutMetadata().equals(beforeCommit),
                        "A deployed payload cannot also be withdrawn before recovery");
            }
            a.processTick();
            a.processTick();
            h.assertTrue(a.saveWithoutMetadata().equals(after) && ledger.save(new CompoundTag()).equals(manifest)
                    && old.extractItem(6, 1, false).isEmpty(), "Finish the physical transaction without adding another satellite");
            // Save boundary 2. An exact verified chunk receipt persisted but its manifest write did not.
            ledger = install(new OrbitalLedger());
            a.load(after.copy());
            h.assertTrue(a.quarantined() && a.items().extractItem(6, 1, false).isEmpty() && ledger.count() == 0
                    && after.equals(a.saveWithoutMetadata()), "A read or load cannot deploy or release materials before reconciliation");
        }
        void finishFirst() {
            h.assertTrue(!a.quarantined() && ledger.count() == 1 && ledger.matches(one, first.get(0)) && a.comparator() == 15,
                    "Reconcile an earlier world save from the verified receipt");
            var liquid = take(h, a, 6, launchOutputs.get(0));
            h.assertTrue(ImpurityMaterials.requireContents(liquid).totalMicrograms() == 864 * G
                    && !work(a).contains("Flight") && a.comparator() == 0 && a.energyStorage().getEnergyStored() == 0,
                    "One actual water lot, no duplicated flight and no retained gas");
        }
        void finishSecond() {
            h.assertTrue(ledger.stage() == OrbitalLedger.Stage.ARRAY && ledger.count() == 2 && ledger.matches(one, first.get(0))
                    && ledger.matches(two, first.get(0)) && !one.equals(two) && b.comparator() == 15
                    && b.energyStorage().getEnergyStored() == 0 && b.paid() == 0, "Two independently paid launches must count twice");
            var saved = b.saveWithoutMetadata();
            var staleOutput = b.items();
            b.load(saved.copy());
            b.processTick();
            h.assertTrue(saved.equals(b.saveWithoutMetadata()) && staleOutput.extractItem(6, 64, false).isEmpty(),
                    "A second same-tick receipt load cannot renew old output access");
            take(h, b, 6, launchOutputs.get(0));
        }
        void restore() {
            if (active != this) return;
            try {
                for (var p : List.of(A, B, BENCH)) if (h.getBlockState(p).getBlock() instanceof PrecisionMachineBlock)
                    h.setBlock(p, Blocks.AIR);
            } finally {
                world.getDataStorage().set(OrbitalLedger.DATA_NAME, original);
                active = null;
            }
        }
        void finish() {
            h.assertTrue(time == 1014 && active == null && fundedA == 25_600 && fundedB == 32_000 && fundedBench == 14_080
                    && ledger.count() == 2 && OrbitalLedger.get(world) == original && originalDirty == original.isDirty()
                    && originalData.equals(original.save(new CompoundTag())), "All FE metered, original world untouched");
            System.out.println("ORBITAL_MACHINES_PASS launches=2 trial=1 launches_FE=51200 trial_FE=6400 mirror_FE=14080"
                    + " titanium_left_ug=133000 water_ug=1836000000 stops=6 blocked_ticks=11 recovered=2 restored=true");
        }
    }
}
