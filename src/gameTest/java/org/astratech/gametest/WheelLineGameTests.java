package org.astratech.gametest;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelRetortBlock;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.content.waterpower.WaterPowerContent;
import org.astratech.content.waterpower.WaterWheelBlock;
import org.astratech.content.waterpower.WaterWheelBlockEntity;
import org.astratech.content.waterpower.WaterWheelFlow;
import org.astratech.material.MassShapedRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.registry.ModContent;

/** Independent source payments and loaded, reversible paths through an existing row of hubs. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WheelLineGameTests {
    private static final String BATCH = "coaxial_water";
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private WheelLineGameTests() { }

    @GameTest(template = "empty", batch = BATCH)
    public static void aTwinBankUsesOnlyExistingWorkshopRecipes(GameTestHelper h) {
        var stock = new HashMap<Character, ArrayDeque<ItemStack>>();
        var initial = MaterialComposition.ZERO;
        var totals = Map.of('P', 144, 'I', 105, 'R', 78, 'C', 8, 'W', 9, 'B', 5);
        for (var row : totals.entrySet()) {
            var item = switch (row.getKey()) {
                case 'P' -> Items.OAK_PLANKS;
                case 'I' -> Items.IRON_INGOT;
                case 'R' -> BuiltInRegistries.ITEM.get(id("copper_rod"));
                case 'C' -> BuiltInRegistries.ITEM.get(id("copper_plate"));
                case 'W' -> BuiltInRegistries.ITEM.get(id("copper_wire"));
                case 'B' -> ModContent.KILN_BRICKS.get().asItem();
                default -> throw new IllegalStateException("Unknown part");
            };
            var bin = new ArrayDeque<ItemStack>();
            stock.put(row.getKey(), bin);
            for (int i = 0; i < row.getValue(); i++) {
                var stack = new ItemStack(item);
                initial = initial.plus(MaterialProfiles.require(stack));
                bin.add(stack);
            }
        }
        var shafts = new ArrayDeque<ItemStack>();
        stock.put('S', shafts);
        for (int i = 0; i < 26; i++) shafts.add(assemble(h, stock, "native_shaft", " R IRI R "));
        var finished = new ArrayList<ItemStack>();
        for (int i = 0; i < 24; i++) finished.add(assemble(h, stock, "water_wheel", "PPPISIPPP"));
        for (int i = 0; i < 2; i++) finished.add(assemble(h, stock, "mechanical_generator", "CWCWIWBIB"));
        finished.add(assemble(h, stock, "power_buffer", "CWCWBWCIC"));
        h.assertTrue(shafts.size() == 2, "Keep two actual output shafts");
        finished.add(shafts.removeFirst());
        finished.add(shafts.removeFirst());
        var installed = MaterialComposition.ZERO;
        for (var stack : finished) installed = installed.plus(MaterialProfiles.require(stack));
        h.assertTrue(stock.values().stream().allMatch(ArrayDeque::isEmpty) && installed.equals(initial) && finished.size() == 29,
                "Account for every construction part in both drive rows and the buffer");
        System.out.println("WHEEL_BANK_BOM_PASS planks=144 iron=105 rods=78 plates=8 wires=9 bricks=5 assemblies=29 ug="
                + installed.totalMicrograms());
        h.succeed();
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }

    private static ItemStack assemble(GameTestHelper h, Map<Character, ArrayDeque<ItemStack>> stock, String name, String grid) {
        var recipe = h.getLevel().getRecipeManager().byKey(id(name)).orElseThrow();
        h.assertTrue(recipe instanceof MassShapedRecipe, "Require a calibrated assembly for " + name);
        var rows = new ArrayList<ItemStack>();
        var before = MaterialComposition.ZERO;
        for (char part : grid.toCharArray()) {
            var stack = part == ' ' ? ItemStack.EMPTY : stock.get(part).removeFirst();
            if (!stack.isEmpty()) before = before.plus(MaterialProfiles.require(stack));
            rows.add(stack);
        }
        var input = CraftingInput.of(3, 3, rows);
        var shaped = (MassShapedRecipe) recipe;
        h.assertTrue(shaped.matches(input, h.getLevel()), "The loaded assembly matches " + name);
        var result = shaped.assemble(input, h.getLevel().registryAccess());
        h.assertTrue(result.is(BuiltInRegistries.ITEM.get(id(name))) && result.getCount() == 1
                        && before.equals(MaterialProfiles.require(result)), "Preserve every constituent in " + name);
        return result;
    }

    /** Temporary elevated fixtures own only previously loaded, empty air. No chunk acquisition. */
    public static final class Deck implements AutoCloseable {
        public final GameTestHelper h;
        private final Set<BlockPos> cells = new LinkedHashSet<>();

        public Deck(GameTestHelper h) { this.h = h; }

        void reserve(BlockPos local) {
            var pos = h.absolutePos(local);
            h.assertTrue(h.getLevel().hasChunkAt(pos) && h.getLevel().getBlockState(pos).is(Blocks.AIR)
                    && cells.add(local.immutable()), "Need a loaded, isolated empty cell at " + local);
        }

        void set(BlockPos local, BlockState state) {
            h.assertTrue(cells.contains(local), "Cannot replace an unreserved cell at " + local);
            h.getLevel().setBlock(h.absolutePos(local), state, FLAGS);
        }

        NativePowerBlockEntity machine(BlockPos local, Block block, Direction axis) {
            if (!cells.contains(local)) reserve(local);
            set(local, block.defaultBlockState().setValue(NativePowerBlock.FACING, axis));
            return TestStackData.getBlockEntity(h, local);
        }

        public NativePowerBlockEntity buffer(BlockPos center, Direction axis) {
            return machine(center, NativePowerContent.POWER_BUFFER.get(), axis);
        }

        public Row row(BlockPos center, Direction axis, int count, boolean synchronous) {
            return new Row(this, center, axis, count, synchronous);
        }

        public SteelRetortBlockEntity retort(BlockPos pos) {
            for (int y = -1; y <= 1; y++) for (int z = 0; z < 3; z++) for (int x = -1; x <= 1; x++) {
                var cell = pos.offset(x, y, z);
                reserve(cell);
                if (y == 0 && x == 0 && z <= 1) continue;
                var body = y == 1 && x == 0 && z == 1 ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : ModContent.KILN_BRICKS.get();
                set(cell, body.defaultBlockState());
            }
            set(pos, SteelContent.STEEL_RETORT.get().defaultBlockState().setValue(SteelRetortBlock.FACING, Direction.NORTH));
            SteelRetortBlockEntity result = TestStackData.getBlockEntity(h, pos);
            h.assertTrue(result.inspection().formed() && result.energyStorage().getEnergyStored() == 0,
                    "Assemble a cold retort facing a real FE receiver port");
            return result;
        }

        public void guarded(Runnable action) {
            try { action.run(); }
            catch (RuntimeException | Error e) { close(); throw e; }
        }

        @Override public void close() {
            for (var local : cells) {
                var world = h.absolutePos(local);
                if (!h.getLevel().hasChunkAt(world)) continue;
                h.getLevel().removeBlockEntity(world);
                h.getLevel().setBlock(world, Blocks.AIR.defaultBlockState(), FLAGS);
            }
            cells.clear();
        }
    }

    /** A single spillway with one independent intake and rotor in every axial slice. */
    public static final class Row {
        public final List<WaterWheelBlockEntity> wheels = new ArrayList<>();
        public final NativePowerBlockEntity shaft, generator;
        final Deck deck;
        final Direction axis, up;
        final BlockPos first, center;
        final int[] angle, pulses, lastPulse;
        public int turns;

        Row(Deck deck, BlockPos center, Direction axis, int count, boolean synchronous) {
            this.deck = deck;
            this.axis = axis;
            this.center = center;
            up = axis.getCounterClockWise();
            first = center.relative(axis.getOpposite(), count + 2);
            angle = new int[count];
            pulses = new int[count];
            lastPulse = new int[count];
            for (int i = -1; i <= count; i++) for (int u = -2; u <= 4; u++) for (int y = -2; y <= 2; y++) {
                if (i == count && u == 0 && y == 0) continue;
                var cell = cell(i, u, y);
                deck.reserve(cell);
                if (i == -1 || i == count || u == -2 || u == 4 || y == -2 || y == 2 && (u == 0 || u == 3)
                        || u == 2 && (y == 1 || y == 0)) deck.set(cell, Blocks.STONE.defaultBlockState());
            }
            for (int i = 0; i < count; i++) {
                var hub = cell(i, 0, 0);
                deck.set(hub, WaterPowerContent.WATER_WHEEL.get().defaultBlockState().setValue(WaterWheelBlock.FACING, axis));
                wheels.add(TestStackData.getBlockEntity(deck.h, hub));
            }
            shaft = deck.machine(cell(count, 0, 0), NativePowerContent.NATIVE_SHAFT.get(), axis);
            generator = deck.machine(cell(count + 1, 0, 0), NativePowerContent.MECHANICAL_GENERATOR.get(), axis);
            // Only immediate path tests use authored fluid states. Timed tests rely on source blocks alone.
            for (int i = 0; i < count; i++) {
                deck.h.setBlock(cell(i, 2, 2), Blocks.WATER);
                if (!synchronous) continue;
                deck.set(cell(i, 1, 2), water(1));
                for (int y = -1; y <= 1; y++) deck.set(cell(i, 1, y), water(8));
                deck.set(cell(i, 2, -1), water(1));
                deck.set(cell(i, 3, -1), water(2));
            }
        }

        private BlockState water(int depth) { return Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, depth); }
        BlockPos cell(int i, int u, int y) { return first.relative(axis, i).relative(up, u).above(y); }
        WaterWheelBlockEntity head() { return wheels.get(wheels.size() - 1); }
        WaterWheelBlockEntity tail() { return wheels.get(0); }

        public void gate(boolean closed) {
            for (int i = 0; i < wheels.size(); i++) deck.h.setBlock(cell(i, 1, 2), closed ? Blocks.STONE : Blocks.AIR);
        }

        public void checkFlow(boolean open) {
            for (var wheel : wheels) {
                var status = wheel.flowStatus();
                deck.h.assertTrue((status == WaterWheelFlow.Status.READY) == open,
                        "Unexpected natural water state at " + wheel.getBlockPos() + ": " + status);
            }
        }

        public int sample(int tick) {
            int paid = 0;
            for (int i = 0; i < wheels.size(); i++) {
                var wheel = wheels.get(i);
                int rotation = wheel.getBlockState().getValue(WaterWheelBlock.ROTATION);
                if (rotation == angle[i]) continue;
                deck.h.assertTrue(rotation == (angle[i] + 1) % 4 && (pulses[i] == 0 || tick - lastPulse[i] >= 4),
                        "A hub cannot pay another wheel's share or spend twice at " + wheel.getBlockPos() + " tick " + tick);
                if (pulses[i] > 0) deck.h.assertTrue((tick - lastPulse[i]) % 4 == 0, "Phase changed without a rebuild");
                angle[i] = rotation;
                lastPulse[i] = tick;
                pulses[i]++;
                paid++;
            }
            deck.h.assertTrue(paid <= 4 && generator.storedWork() <= 4 && generator.recentOutputFE() <= 48
                            && shaft.storedWork() == 0 && shaft.storedEnergy() == 0,
                    "The row never exceeds the existing generator or shaft rate at tick " + tick);
            turns += paid;
            return paid;
        }

        public int residual() { return generator.storedWork() * 12 + generator.storedEnergy(); }
    }

    private static Row now(Deck deck, int y, Direction axis, int count) {
        GameTestHelper h = deck.h;
        BlockPos base = new BlockPos(3, y, 3);
        BlockPos tail = h.absolutePos(base.relative(axis.getOpposite(), count + 2));
        int along = tail.getX() * axis.getStepX() + tail.getZ() * axis.getStepZ();
        int shift = Math.floorMod(h.getLevel().getGameTime() - along, 4);
        Row row = deck.row(base.relative(axis, shift), axis, count, true);
        row.checkFlow(true);
        h.assertTrue(row.tail().availableWork() == 1, "The farthest actual wheel has this phase at " + row.first);
        return row;
    }

    private static NativePowerNetwork.Result offer(WaterWheelBlockEntity wheel, boolean preview) {
        return NativePowerNetwork.offer(wheel, Integer.MAX_VALUE, preview);
    }

    private static void tick(NativePowerBlockEntity machine) {
        NativePowerBlockEntity.serverTick(machine.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
    }

    private static void tick(WaterWheelBlockEntity wheel) {
        WaterWheelBlockEntity.serverTick(wheel.getLevel(), wheel.getBlockPos(), wheel.getBlockState(), wheel);
    }

    private static WaterWheelBlockEntity reload(GameTestHelper h, WaterWheelBlockEntity old, CompoundTag tag) {
        var saved = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), tag);
        h.assertTrue(saved instanceof WaterWheelBlockEntity, "Deserialize the registered wheel");
        h.getLevel().removeBlockEntity(old.getBlockPos());
        h.getLevel().setBlockEntity(saved);
        var wheel = (WaterWheelBlockEntity) saved;
        h.assertTrue(wheel.operational() && !old.operational(), "Only the installed hub is live");
        return wheel;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void horizontalBanksKeepOnePayerAcrossPreviewsReplacementAndBreaking(GameTestHelper h) {
        int y = 18;
        for (var axis : Direction.Plane.HORIZONTAL) try (var deck = new Deck(h)) {
            var row = now(deck, y, axis, 4);
            y += 10;
            var buffer = deck.buffer(row.center, axis);
            var machines = new ArrayList<BlockEntity>(row.wheels);
            machines.addAll(List.of(row.shaft, row.generator, buffer));
            var before = machines.stream().map(BlockEntity::saveWithFullMetadata).toList();
            var states = machines.stream().map(BlockEntity::getBlockState).toList();
            for (int i = 0; i < 6; i++) {
                var preview = offer(row.tail(), true);
                h.assertTrue(preview.accepted() == 1 && preview.visited() == 5, "Three hubs, shaft and generator on " + axis);
                for (int j = 1; j < 4; j++) h.assertTrue(offer(row.wheels.get(j), false).accepted() == 0,
                        "Other phases cannot spend early");
            }
            for (int i = 0; i < machines.size(); i++) h.assertTrue(before.get(i).equals(machines.get(i).saveWithFullMetadata())
                            && states.get(i).equals(machines.get(i).getBlockState()), "Preview moved or debited machine " + i);
            tick(row.head());
            h.assertTrue(row.generator.storedWork() == 1 && row.shaft.remainingWorkOutput() == 3 && row.sample(1) == 1
                            && row.pulses[0] == 1, "Only the far rotor paid into the actual generator");
            var restored = reload(h, row.tail(), row.tail().saveWithFullMetadata());
            var replay = reload(h, restored, before.get(0));
            for (var source : List.of(row.tail(), restored, replay)) {
                tick(source);
                h.assertTrue(offer(source, true).accepted() == 0 && offer(source, false).accepted() == 0,
                        "Old references or old NBT cannot refresh this world position");
            }
            var pos = replay.getBlockPos();
            h.assertTrue(h.getLevel().destroyBlock(pos, true), "Dismantle the source in the world");
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(0.8));
            h.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1
                            && drops.get(0).getItem().is(WaterPowerContent.WATER_WHEEL.get().asItem())
                            && TestStackData.isPlain(drops.get(0).getItem()), "Only one ordinary wheel drops without credit");
            drops.forEach(ItemEntity::discard);
            tick(row.generator);
            tick(row.generator);
            h.assertTrue(offer(replay, false).accepted() == 0 && buffer.storedEnergy() == 12 && row.residual() == 0,
                    "The one previously paid stroke remains payable exactly once after dismantling");
        }
        System.out.println("WHEEL_BANK_REPLAY_PASS axes=4 wheels=4 previews=24 paid_FE=48 drops=4");
        h.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockedReversedDryAndOverlongBanksCannotAddPower(GameTestHelper h) {
        try (var deck = new Deck(h)) {
            var row = now(deck, 58, Direction.EAST, 16);
            var buffer = deck.buffer(row.center, Direction.EAST);
            var source = row.tail();
            var path = offer(source, true);
            h.assertTrue(path.accepted() == 1 && path.visited() == 17, "Exactly 15 hubs plus a final shaft fit");
            var hub = row.cell(2, 0, 0);
            var state = h.getBlockState(hub);
            deck.set(hub, state.setValue(WaterWheelBlock.FACING, Direction.WEST));
            h.assertTrue(offer(source, false).status() == NativePowerNetwork.Status.WRONG_DIRECTION,
                    "A reversed hub stops the upstream line");
            deck.set(hub, state);
            deck.set(hub.above(), Blocks.STONE.defaultBlockState());
            h.assertTrue(offer(source, false).status() == NativePowerNetwork.Status.STOPPED,
                    "A stone inside the rotor stops shaft transmission");
            deck.set(hub.above(), Blocks.AIR.defaultBlockState());
            deck.set(row.cell(2, 1, 2), Blocks.STONE.defaultBlockState());
            h.assertTrue(row.wheels.get(2).flowStatus() != WaterWheelFlow.Status.READY && offer(source, true).accepted() == 1,
                    "A dry but unobstructed hub can pass an upstream stroke without funding one");
            deck.set(row.cell(2, 1, 2), row.water(1));
            var shaft = row.cell(16, 0, 0);
            deck.set(shaft, row.shaft.getBlockState().setValue(NativePowerBlock.FACING, Direction.NORTH));
            h.assertTrue(offer(source, false).status() == NativePowerNetwork.Status.WRONG_DIRECTION,
                    "A transverse shaft is not a gearbox");
            deck.set(shaft, row.shaft.getBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            var stale = buffer.energyStorage(Direction.WEST);
            var gen = row.cell(17, 0, 0);
            deck.machine(gen, NativePowerContent.NATIVE_SHAFT.get(), row.axis);
            var farther = deck.machine(row.center, NativePowerContent.MECHANICAL_GENERATOR.get(), row.axis);
            var end = deck.buffer(row.center.east(), row.axis);
            h.assertTrue(offer(source, false).status() == NativePowerNetwork.Status.TOO_LONG && farther.storedWork() == 0
                            && stale.receiveEnergy(10, false) == 0 && !stale.canReceive(),
                    "A second shaft exceeds the shared path budget; the retired FE port is inert");
            deck.set(gen, Blocks.AIR.defaultBlockState());
            h.assertTrue(offer(source, false).accepted() == 0 && end.storedEnergy() == 0 && row.sample(1) == 0,
                    "A missing section neither moves the wheels nor debits the work source");
        }
        System.out.println("WHEEL_BANK_PATH_PASS hubs=15 shafts=1 reverse=true jam=true gap=true long=true stale=true");
        h.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void capabilityPreviewCannotReplaceOrReenterThePayingLine(GameTestHelper h) {
        try (var deck = new Deck(h)) {
            var row = now(deck, 68, Direction.NORTH, 8);
            deck.reserve(row.center);
            final class Sink implements IEnergyStorage {
                Runnable onPreview;
                int stored;
                @Override public int receiveEnergy(int amount, boolean preview) {
                    var callback = onPreview;
                    if (preview && callback != null) { onPreview = null; callback.run(); }
                    int accepted = Math.min(amount, 1000 - stored);
                    if (!preview) stored += accepted;
                    return accepted;
                }
                @Override public int extractEnergy(int amount, boolean simulate) { return 0; }
                @Override public int getEnergyStored() { return stored; }
                @Override public int getMaxEnergyStored() { return 1000; }
                @Override public boolean canReceive() { return true; }
                @Override public boolean canExtract() { return false; }
            }
            var sink = new Sink();
            TestStackData.setEnergyCapability(h.getLevel(), h.absolutePos(row.center), sink);
            var tail = row.tail();
            var middle = row.wheels.get(3);
            var before = row.wheels.stream().map(BlockEntity::saveWithFullMetadata).toList();
            sink.onPreview = () -> tick(row.head());
            h.assertTrue(offer(tail, true).accepted() == 1 && sink.onPreview == null && sink.stored == 0
                            && row.generator.storedWork() == 0 && row.shaft.remainingWorkOutput() == 4
                            && row.wheels.stream().map(BlockEntity::saveWithFullMetadata).toList().equals(before),
                    "A reentrant wheel tick cannot spend or discard any phase during simulation");
            sink.onPreview = () -> {
                h.assertTrue(offer(tail, false).status() == NativePowerNetwork.Status.THROUGHPUT,
                        "No nested source payment during the FE preview");
                var next = reload(h, middle, middle.saveWithFullMetadata());
                row.wheels.set(3, next);
            };
            h.assertTrue(offer(tail, false).accepted() == 0 && !middle.operational() && sink.onPreview == null,
                    "An otherwise identical intermediate replacement revokes the old route");
            sink.onPreview = () -> tail.load(tail.saveWithFullMetadata());
            h.assertTrue(offer(tail, false).accepted() == 0 && sink.onPreview == null,
                    "In-place NBT restore also revokes the paying source");
            var current = row.wheels.get(3);
            sink.onPreview = current::onChunkUnloaded;
            h.assertTrue(offer(tail, false).accepted() == 0 && !current.operational() && sink.stored == 0
                            && row.generator.storedWork() == 0 && row.shaft.remainingWorkOutput() == 4,
                    "Unloaded links cannot carry power and no failed preview spends a pulse");
            row.wheels.set(3, reload(h, current, current.saveWithFullMetadata()));
            h.assertTrue(offer(tail, false).accepted() == 1 && offer(tail, false).accepted() == 0,
                    "After the route is rebuilt one original opportunity is still available");
            tick(row.generator);
            h.assertTrue(sink.stored == 12 && row.residual() == 0 && row.shaft.remainingWorkOutput() == 3,
                    "Only the verified route actually delivered one pulse");
        }
        System.out.println("WHEEL_BANK_LEASE_PASS revoked=3 reentry=blocked preview_tick=blocked delivered_FE=12");
        h.succeed();
    }

    /** One observation per world tick, with cleanup on assertion failure as well as success. */
    public abstract static class Run {
        final GameTestHelper h;
        final Deck deck;
        int tick;
        long last;

        public Run(GameTestHelper h) { this.h = h; deck = new Deck(h); }

        abstract void build();
        abstract void sample();
        abstract void finish();

        private void step() {
            long now = h.getLevel().getGameTime();
            h.assertTrue(now == last + 1, "Missing or repeated server tick " + now + " after " + last);
            last = now;
            tick++;
            sample();
        }

        public void start(int limit) {
            deck.guarded(this::build);
            last = h.getLevel().getGameTime();
            h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > last, "Initial server tick"))
                    .thenExecuteFor(limit - 1, () -> deck.guarded(this::step))
                    .thenExecute(() -> {
                        try { step(); h.assertTrue(tick == limit, "Complete adjacent sample count"); finish(); }
                        finally { deck.close(); }
                    }).thenSucceed();
        }
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 620)
    public static void sixteenIntakesReachTheShaftLimitAndStopAtAFullBuffer(GameTestHelper h) {
        new Run(h) {
            final BlockPos center = new BlockPos(3, 90, 3);
            Row row;
            NativePowerBlockEntity bank;
            int withdrawn;

            @Override void build() { row = deck.row(center, Direction.EAST, 16, false); }

            @Override void sample() {
                int turns = row.sample(tick);
                if (tick <= 65) h.assertTrue(turns == 0, "An open discharge cannot consume shaft power");
                if (tick == 65) {
                    row.checkFlow(true);
                    bank = deck.buffer(center, Direction.SOUTH);
                    var in = bank.getCapability(ForgeCapabilities.ENERGY, Direction.WEST).orElseThrow(IllegalStateException::new);
                    h.assertTrue(in.canReceive() && !in.canExtract() && in.getEnergyStored() == 0,
                            "The generator meets a real side input, starting empty");
                }
                if (tick >= 70 && tick <= 390)
                    h.assertTrue(turns == 4 && row.generator.recentOutputFE() == 48,
                            "Four staggered strokes per tick at full natural flow, got " + turns + " on " + tick);
                if (tick >= 410 && tick <= 426 || tick >= 434 && tick <= 452) {
                    h.assertTrue(turns == 0 && bank.storedEnergy() == 15_996 && row.residual() == 0,
                            "Four empty FE cannot fund another twelve-FE conversion at tick " + tick);
                }
                if (tick == 426 || tick == 452) {
                    var port = bank.getCapability(ForgeCapabilities.ENERGY, Direction.SOUTH).orElseThrow(IllegalStateException::new);
                    h.assertTrue(!port.canReceive() && port.canExtract() && port.extractEnergy(120, true) == 120
                                    && bank.storedEnergy() == 15_996 && port.extractEnergy(120, false) == 120,
                            "Withdraw exactly ten pulses from the real output face");
                    withdrawn += 120;
                }
                if (tick == 437) row.gate(true);
                if (tick > 452 && tick <= 475)
                    h.assertTrue(turns == 0 && bank.storedEnergy() == 15_876, "A closed channel cannot refill the reserve");
                if (tick == 475) { row.checkFlow(false); row.gate(false); }
                int stored = bank == null ? 0 : bank.storedEnergy();
                h.assertTrue(row.turns * 12 == row.residual() + stored + withdrawn,
                        "Every observed wheel stroke reconciles at " + tick + ", paid " + row.turns + ", stored " + stored);
            }

            @Override void finish() {
                row.checkFlow(true);
                h.assertTrue(row.turns == 1353 && withdrawn == 240 && bank.storedEnergy() == 15_996 && row.residual() == 0,
                        "The row recovers after reopening and fills exactly 20 extra payments with no deferred burst");
                System.out.println("WHEEL_BANK_CAP_PASS ticks=" + tick + " wheels=16 turns=" + row.turns
                        + " peak=48 withdrawn_FE=" + withdrawn + " stored_FE=" + bank.storedEnergy() + " emitted_FE=" + (row.turns * 12));
            }
        }.start(550);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 700)
    public static void twoRowsFundOneConservedRetortThroughAnActualWaterOutage(GameTestHelper h) {
        new Run(h) {
            final BlockPos center = new BlockPos(3, 105, 3);
            final ItemStack ore = new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get());
            final ItemStack charcoal = new ItemStack(Items.CHARCOAL);
            final MaterialLedger inputs = read(ore).plus(read(charcoal));
            Row a, b;
            NativePowerBlockEntity bank;
            SteelRetortBlockEntity furnace;
            int paid, previous, charges, outage, fullRate;

            @Override void build() {
                a = deck.row(center, Direction.EAST, 12, false);
                b = deck.row(center, Direction.WEST, 12, false);
                furnace = deck.retort(center.south());
                var input = furnace.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH).orElseThrow(IllegalStateException::new);
                h.assertTrue(input.insertItem(0, ore, false).isEmpty() && input.insertItem(1, charcoal, false).isEmpty(),
                        "Load one real ore and charcoal before connecting the cold bank");
            }

            @Override void sample() {
                int turns = a.sample(tick) + b.sample(tick);
                if (tick <= 65) h.assertTrue(turns == 0, "No hidden power before connecting the load");
                if (tick == 65) {
                    a.checkFlow(true);
                    b.checkFlow(true);
                    bank = deck.buffer(center, Direction.SOUTH);
                }
                if (tick == 121) {
                    h.assertTrue((a.turns + b.turns) * 12 == 4032, "56 loaded ticks supply exactly 4032 FE");
                    a.gate(true);
                    b.gate(true);
                }
                if (tick > 121 && tick <= 360) h.assertTrue(turns == 0, "Stopped water cannot be credited");
                if (tick == 360) {
                    a.checkFlow(false);
                    b.checkFlow(false);
                    h.assertTrue(paid == 252 && previous == paid && furnace.progress() == paid
                                    && furnace.energyStorage().getEnergyStored() == 0 && outage >= 30,
                            "All 4032 FE paid 252 steps, the remaining heat must wait");
                    a.gate(false);
                    b.gate(false);
                }
                if (tick >= 70 && tick <= 121 || tick >= 418) {
                    h.assertTrue(turns == 6 && a.generator.recentOutputFE() == 36 && b.generator.recentOutputFE() == 36,
                            "Two coherent 12-rotor rows must sustain 72 FE/t on tick " + tick);
                    fullRate++;
                }
                int progress = furnace.progress();
                if (furnace.result() == MaterialProcessRuntime.Result.COMPLETED) {
                    h.assertTrue(charges++ == 0 && previous == 400 && progress == 0 && paid == 400,
                            "Exactly one complete heat commits");
                } else {
                    int step = progress - previous;
                    h.assertTrue(step == 0 || step == 1, "No progress reset or double debit");
                    paid += step;
                    if (progress > 0 && furnace.result() == MaterialProcessRuntime.Result.NEEDS_HEAT) outage++;
                }
                previous = progress;
                int balance = (bank == null ? 0 : bank.storedEnergy()) + a.residual() + b.residual()
                        + furnace.energyStorage().getEnergyStored() + paid * 16;
                h.assertTrue((a.turns + b.turns) * 12 == balance,
                        "Account for paid heat, work and FE on every server tick " + tick + " expected " + balance);
            }

            @Override void finish() {
                a.checkFlow(true);
                b.checkFlow(true);
                var port = furnace.items();
                var products = MaterialLedger.EMPTY;
                int count = 0;
                for (int slot = 2; slot < port.getSlots(); slot++) {
                    var stack = port.extractItem(slot, 64, false);
                    if (!stack.isEmpty()) { products = products.plus(read(stack)); count++; }
                }
                h.assertTrue(charges == 1 && paid == 400 && previous == 0 && count == 4 && fullRate == 255
                                && port.getStackInSlot(0).isEmpty() && port.getStackInSlot(1).isEmpty()
                                && products.totalMicrograms() == inputs.totalMicrograms()
                                && products.elementalComposition().equals(inputs.elementalComposition())
                                && products.amountsMicrograms().getOrDefault(SteelMaterials.reducedIronLot(), 0L) == 1_120_000_000_000L,
                        "One conserved hematite reduction delivers sponge, carbon, captured gas and gangue");
                int generated = (a.turns + b.turns) * 12;
                System.out.println("WHEEL_BANK_STEEL_PASS ticks=" + tick + " wheels=24 peak=72 full_ticks=" + fullRate
                        + " outage=" + outage + " paused_at=252 heat_FE=" + paid * 16 + " emitted_FE=" + generated
                        + " reserve_FE=" + (generated - paid * 16) + " products=" + count + " ug=" + products.totalMicrograms());
            }
        }.start(620);
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
}
