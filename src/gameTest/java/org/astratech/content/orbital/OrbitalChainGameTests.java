package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.precision.PrecisionMachineBlock;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Real controllers and FE capabilities. Stations, their parts, calibrated feeds and initial power are fixtures. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OrbitalChainGameTests {
    private static final String BATCH = "orbital_chain";
    private static final long G = 1_000_000L;
    private static final BlockPos SPRING = new BlockPos(3, 2, 1), STILL = new BlockPos(3, 2, 2);
    private static final BlockPos PLANT = new BlockPos(2, 2, 5), CRYSTAL = new BlockPos(4, 2, 1);
    private static final BlockPos OPTICS = new BlockPos(5, 2, 1), BENCH = new BlockPos(6, 2, 1);
    private static final BlockPos PAD = new BlockPos(5, 2, 5), ANTENNA = new BlockPos(1, 2, 1);
    private static Line inFlight;

    private OrbitalChainGameTests() { }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 2900)
    public static void purifyGrowPrintIntegrateLaunchAndReturnPowerToTheAligner(GameTestHelper h) {
        var line = new Line(h);
        line.start();
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First world tick"))
                .thenExecuteFor(2833, line::tick).thenExecute(line::verifyRestored).thenSucceed();
    }

    /** Also release the isolated test ledger if the test runner cancels a sequence at its timeout. */
    @AfterBatch(batch = BATCH)
    public static void releaseTestWorld(ServerLevel level) {
        if (inFlight != null && inFlight.world == level) inFlight.close();
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger mass(String key, long ug) { return MineralDeposits.amount(key, ug); }
    private static ItemStack batch(String key, long ug) { return ImpurityMaterials.create(mass(key, ug)); }

    private static final class Line {
        final GameTestHelper h;
        final ServerLevel world;
        final List<Ports> machines = new ArrayList<>();
        final List<ItemStack> retained = new ArrayList<>();
        final ItemStack glass = new ItemStack(EngineeringComponentContent.GLASS_BLANK.get());
        final ItemStack copper = new ItemStack(Items.COPPER_INGOT);
        final ItemStack carrier = new ItemStack(PrecisionContent.EMPTY_CARRIER.get());
        final MaterialLedger blank = read(glass), metal = read(copper);
        final MaterialLedger.Partition window = blank.partition(120 * G), frame = metal.partition(40 * G);
        final MaterialLedger.Partition fingers = frame.remainder().partition(64_000);
        // Full upstream lots, so no pre-cut mirror feed or bath dose has to be invented for this line.
        final MaterialLedger.Partition liquid = mass("water", 39_780 * G).partition(18 * G);
        final MaterialLedger.Partition solvent = liquid.remainder().partition(72 * G);
        final MaterialLedger.Partition salt = mass("copper_sulfate", 70_720 * G).partition(8 * G);
        final MaterialLedger oxide = mass("rutile", 79_068_330_000L);
        final MaterialLedger.Partition coating = oxide.partition(79_867);
        final MaterialLedger silver = mass("silver", 1_941_627_600L), titanium = mass("titanium", 47_388_330_000L);
        final MaterialLedger.Partition film = silver.partition(107_868_200), bond = titanium.partition(47_867_000);
        MaterialComposition source = MaterialComposition.ZERO, returnedTools, payload;
        MaterialLedger springLot, distillate, firstWater, reflector;
        ItemStack sulfate, mask, anode, dish, hydrogen, oxygen, satellite;
        CompoundTag pattern, originalData;
        Tag mirrorData;
        boolean originalDirty;
        Ports still, plant, crystal, aligner, bench, pad;
        OrbitalLedger original, active;
        int time, paid, recovered;
        long lastTick;

        Line(GameTestHelper helper) { h = helper; world = h.getLevel(); }

        void start() {
            h.assertTrue(inFlight == null && OrbitalLedger.supported(world), "Require an isolated overworld test");
            h.setBlock(SPRING.below(), Blocks.STONE);
            h.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
            h.setBlock(STILL.below(), Blocks.STONE);
            h.setBlock(STILL, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            still = new Ports(STILL);
            draw(1);
            var cell = PLANT.north().above();
            for (var p : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
                h.setBlock(p, p.equals(cell) ? Blocks.AIR : ModContent.KILN_BRICKS.get());
            }
            h.setBlock(cell.above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(PLANT, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            MineralPlantEntity kiln = TestStackData.getBlockEntity(h, PLANT);
            h.assertTrue(kiln.inspect().formed() && kiln.cost() == 32, "Form the sealed mineral furnace");
            plant = new Ports(PLANT);
            var hydrate = batch("chalcanthite", 110_500 * G);
            source = source.plus(read(hydrate).elementalComposition());
            plant.insert(0, hydrate);
            plant.fund(6_400);
            crystal = station(CRYSTAL, PrecisionContent.CRYSTAL_PULLER.get(), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            aligner = station(OPTICS, PrecisionContent.CONTACT_ALIGNER.get(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            bench = station(BENCH, OrbitalContent.ORBITAL_WORKBENCH.get(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        }

        private Ports station(BlockPos pos, PrecisionMachineBlock block, Block base) {
            h.setBlock(pos.below(), base);
            h.setBlock(pos.south(), MaterialBlocks.FILTER_HOUSING.get());
            h.setBlock(pos, block.defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
            return new Ports(pos);
        }

        void tick() {
            boolean ok = false;
            try {
                long now = world.getGameTime();
                h.assertTrue(time == 0 || now == lastTick + 1, "Continuous machine ticks");
                lastTick = now;
                switch (++time) {
                    case 90 -> ruleMask();
                    case 180 -> polishMirror();
                    case 210 -> growSilicon();
                    case 360 -> splitWater();
                    case 690 -> collectGases();
                    case 750 -> collectDish();
                    case 760 -> print();
                    case 1210 -> assemble();
                    case 2020 -> launch();
                    case 2830 -> lastUnit();
                    case 2831 -> paidInFull();
                    case 2832 -> collectFlight();
                    case 2833 -> powerAligner();
                }
                if (active != null && time < 2832) {
                    h.assertTrue(active.count() == 0 && active.capacity(world) == 0 && !active.isDirty(),
                            "A waiting or partly paid launch cannot add a satellite or power");
                }
                for (var machine : machines) machine.pay();
                ok = true;
            } finally {
                if (!ok || time == 2833) close();
            }
        }

        private void draw(int index) {
            MineralSpringBlockEntity spring = TestStackData.getBlockEntity(h, SPRING);
            var port = items(SPRING, Direction.UP);
            ItemStack preview = port.extractItem(0, 1, true);
            var raw = port.extractItem(0, 1, false);
            var sample = WaterBatchPackets.require(raw);
            springLot = sample.inputLedger();
            distillate = sample.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING).pureWater();
            h.assertTrue(ItemStack.matches(preview, raw) && sample.inputMillibuckets() == 1_000
                    && spring.remainingMillibuckets() == 64_000 - index * 1_000 && distillate.totalMicrograms() == 997_211_790L,
                    "Spend only one measured spring draw per distillation");
            source = source.plus(springLot.elementalComposition());
            still.insert(0, raw);
            still.fund(400);
        }

        private ItemStack distill() {
            var water = still.take(1, distillate);
            var combined = distillate;
            for (int slot = 2; slot <= 4; slot++) {
                var coProduct = still.take(slot);
                retained.add(coProduct);
                combined = combined.plus(read(coProduct));
            }
            h.assertTrue(combined.elementalComposition().equals(springLot.elementalComposition()),
                    "Keep the actual spring salt, filter cake and residual water");
            still.empty();
            return water;
        }

        private void ruleMask() {
            var rinse = distill();
            firstWater = read(rinse);
            source = source.plus(blank.elementalComposition()).plus(metal.elementalComposition());
            aligner.insert(0, glass);
            aligner.insert(1, copper);
            aligner.insert(4, rinse);
            aligner.fund(4_800);
            draw(2);
        }

        private void polishMirror() {
            var water = distill();
            var substrate = new ItemStack(EngineeringComponentContent.GLASS_BLANK.get());
            var steel = new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get());
            var parts = read(substrate).plus(read(steel));
            source = source.plus(parts.plus(silver).plus(titanium).elementalComposition());
            reflector = parts.plus(film.portion()).plus(bond.portion()).plus(read(water).partition(720 * G).portion());
            bench.insert(0, substrate);
            bench.insert(1, ImpurityMaterials.create(silver));
            bench.insert(2, ImpurityMaterials.create(titanium));
            bench.insert(3, water);
            bench.insert(4, steel);
            bench.fund(14_080);
        }

        private void growSilicon() {
            sulfate = plant.take(2, mass("copper_sulfate", 70_720 * G));
            var condensate = plant.take(3, mass("water", 39_780 * G));
            plant.empty();
            var charge = batch("silicon", 28 * G);
            source = source.plus(read(charge).elementalComposition()).plus(MaterialProfiles.require(carrier));
            crystal.insert(0, charge);
            crystal.insert(1, condensate);
            crystal.insert(2, carrier.copy());
            crystal.fund(17_280);
        }

        private void splitWater() {
            mask = aligner.take(6);
            h.assertTrue(OpticsProcess.maskLedger(mask).equals(window.portion().plus(frame.portion())), "Rule the actual mask");
            anode = aligner.take(7, frame.remainder());
            retained.add(aligner.take(8, window.remainder()));
            var rinse = aligner.take(9, firstWater);
            aligner.empty();
            plant.insert(0, rinse);
            plant.fund(10_240);
        }

        private void collectGases() {
            hydrogen = plant.take(2, mass("hydrogen", 108 * G));
            oxygen = plant.take(3, mass("oxygen", 864 * G));
            retained.add(plant.take(4, firstWater.partition(972 * G).remainder()));
            plant.empty();
        }

        private void collectDish() {
            dish = bench.take(6);
            h.assertTrue(OrbitalFabrication.requireDish(dish).equals(reflector) && reflector.totalMicrograms() == 2_495_875_735_200L,
                    "Seal the measured coating, frame and water in one dish");
            mirrorData = MaterialStackData.customData(dish).get("Mirror").copy();
            retained.add(bench.take(7, film.remainder()));
            retained.add(bench.take(8, bond.remainder()));
            retained.add(bench.take(9, distillate.partition(720 * G).remainder()));
            bench.empty();
        }

        private void print() {
            var loaded = crystal.take(6);
            h.assertTrue(CrystalProcess.requireSubstrate(loaded).equals(mass("silicon", 20 * G)), "Use the mounted silicon");
            retained.add(crystal.take(7, mass("silicon", 4 * G)));
            retained.add(crystal.take(8, mass("silicon", 4 * G).plus(liquid.portion())));
            var water = crystal.take(9, liquid.remainder());
            crystal.empty();
            source = source.plus(oxide.elementalComposition());
            aligner.insert(0, loaded);
            aligner.insert(1, mask.copy());
            aligner.insert(2, ImpurityMaterials.create(oxide));
            aligner.insert(3, sulfate);
            aligner.insert(4, water);
            aligner.insert(5, anode);
            aligner.fund(9_600);
        }

        private void assemble() {
            var array = aligner.take(6);
            var fixture = aligner.take(7);
            var tool = aligner.take(8);
            var deposited = OpticsProcess.arrayLedger(array);
            h.assertTrue(deposited.equals(mass("silicon", 20 * G).plus(coating.portion()).plus(fingers.portion()))
                    && deposited.totalMicrograms() == 20_143_867 && ItemStack.matches(fixture, carrier) && ItemStack.matches(tool, mask),
                    "Transfer the printed rutile array, recover the tooling");
            pattern = MaterialStackData.customData(array).copy();
            returnedTools = MaterialProfiles.require(fixture).plus(OpticsProcess.maskLedger(tool).elementalComposition());
            retained.add(aligner.take(9, salt.portion().plus(solvent.portion())));
            retained.add(aligner.take(10, coating.remainder()));
            retained.add(aligner.take(11, fingers.remainder()));
            retained.add(aligner.take(12, salt.remainder()));
            retained.add(aligner.take(13, solvent.remainder()));
            aligner.empty();
            var parts = List.of(new ItemStack(LowPressureSteamEngineContent.ENGINE_ITEM.get()),
                    new ItemStack(NativePowerContent.MECHANICAL_GENERATOR.get()), new ItemStack(EngineeringItems.GOLD_WIRE.get()),
                    new ItemStack(EngineeringItems.COPPER_WIRE.get()));
            payload = reflector.elementalComposition().plus(deposited.elementalComposition());
            bench.insert(0, dish);
            bench.insert(1, array);
            for (int i = 0; i < parts.size(); i++) {
                var part = parts.get(i);
                source = source.plus(MaterialProfiles.require(part));
                payload = payload.plus(MaterialProfiles.require(part));
                bench.insert(2 + i, part);
            }
            bench.fund(25_600);
        }

        private void launch() {
            satellite = bench.take(6);
            bench.empty();
            h.assertTrue(paid == 88_800 && OrbitalFabrication.requireSatellite(satellite).equals(payload)
                    && payload.totalMicrograms() == 22_188_895_879_067L
                    && mirrorData.equals(MaterialStackData.customData(satellite).get("Mirror"))
                    && MaterialStackData.customData(satellite).getCompound("Tracker").equals(pattern),
                    "Use the complete measured satellite and the exact patterned array");
            balance(payload.plus(read(hydrogen).elementalComposition()).plus(read(oxygen).elementalComposition()));
            // Isolate before placing the pad so even an accidentally early commit cannot touch the world ledger.
            original = OrbitalLedger.get(world);
            originalDirty = original.isDirty();
            originalData = original.save(new CompoundTag()).copy();
            inFlight = this;
            world.getDataStorage().set(OrbitalLedger.DATA_NAME, new OrbitalLedger());
            active = OrbitalLedger.get(world);
            h.assertTrue(active.stage() == OrbitalLedger.Stage.NONE && active.count() == 0 && active.capacity(world) == 0,
                    "Start with a separate empty orbit");
            for (var p : BlockPos.betweenClosed(PAD.offset(-1, -1, -1), PAD.offset(1, -1, 1))) {
                h.setBlock(p, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            }
            for (int up = 0; up < 3; ++up) h.setBlock(PAD.south().above(up), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            h.setBlock(PAD, OrbitalContent.LAUNCH_CONTROLLER.get().defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
            h.assertTrue(OrbitalLedger.openSky(world, h.absolutePos(PAD)), "Exposed pad in the overworld");
            pad = new Ports(PAD);
            pad.insert(0, satellite.copy());
            pad.insert(1, hydrogen);
            pad.insert(2, oxygen);
            pad.fund(25_599);
        }

        private void reserved(int ticks, int buffer) {
            PrecisionMachineEntity machine = TestStackData.getBlockEntity(h, PAD);
            h.assertTrue(machine.locked() && machine.program().equals("launch") && machine.progress() == ticks
                    && machine.paid() == 32 * ticks && machine.duration() == 800 && pad.power.getEnergyStored() == buffer
                    && ItemStack.matches(satellite, pad.in.getStackInSlot(0))
                    && read(pad.in.getStackInSlot(1)).equals(mass("hydrogen", 108 * G))
                    && read(pad.in.getStackInSlot(2)).equals(mass("oxygen", 864 * G)),
                    "Hold the three original packets through paid tick " + ticks + ", actual=" + machine.progress()
                            + ", paid=" + machine.paid() + ", status=" + machine.status() + ", fault=" + machine.fault());
            for (int i = 6; i < pad.out.getSlots(); ++i) {
                h.assertTrue(pad.out.getStackInSlot(i).isEmpty() && pad.out.extractItem(i, 1, false).isEmpty(), "No early pad returns");
            }
        }

        private void lastUnit() {
            reserved(799, 31);
            PrecisionMachineEntity machine = TestStackData.getBlockEntity(h, PAD);
            h.assertTrue(paid == 114_399 && machine.status() == PrecisionMachineEntity.Status.POWER
                    && inFlight == this && active == OrbitalLedger.get(world), "Withhold exactly one FE before the last stage completes");
            pad.fund(1);
        }

        private void paidInFull() {
            reserved(800, 0);
            h.assertTrue(paid == 114_400 && active.count() == 0 && active.capacity(world) == 0,
                    "Payment alone must not deploy the payload or generate energy");
        }

        private void collectFlight() {
            PrecisionMachineEntity machine = TestStackData.getBlockEntity(h, PAD);
            h.assertTrue(machine.comparator() == 15 && machine.status() == PrecisionMachineEntity.Status.COLLECT
                    && active.count() == 1 && active.stage() == OrbitalLedger.Stage.SINGLE,
                    "Only the controller commit installs the first orbital collector");
            var data = active.save(new CompoundTag());
            var orders = data.getList("Flights", Tag.TAG_COMPOUND);
            h.assertTrue(orders.size() == 1 && orders.getCompound(0).hasUUID("Order"), "Exactly one persisted controller order");
            var id = orders.getCompound(0).getUUID("Order");
            var saved = OrbitalLedger.load(data);
            var orbiting = saved.satellite(id);
            h.assertTrue(!saved.quarantined() && saved.matches(id, satellite) && active.matches(id, satellite)
                    && ItemStack.matches(orbiting, satellite) && !saved.deploy(id, orbiting, false) && saved.count() == 1,
                    "Preserve the exact paid payload across serialization, reject a second deployment");
            var water = pad.take(6);
            var recoveredWater = ThermalWaterPackets.requireColdWater(water);
            h.assertTrue(recoveredWater.totalMicrograms() == 864 * G
                    && recoveredWater.elementalComposition().equals(mass("water", 864 * G).elementalComposition()),
                    "The pad must collect the exact spent water");
            retained.add(water);
            retained.add(pad.take(7, mass("hydrogen", 12 * G)));
            retained.add(pad.take(8, mass("oxygen", 96 * G)));
            pad.empty();
            h.assertTrue(retained.size() == 21, "Keep all by-products independently of the two returned tools");
            balance(OrbitalFabrication.requireSatellite(orbiting));
            h.setBlock(ANTENNA.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(ANTENNA, OrbitalContent.RECTENNA.get());
            h.assertTrue(OrbitalLedger.openSky(world, h.absolutePos(ANTENNA)) && active.delivered(world) == 0,
                    "No receiver has spent this site's first downlink");
        }

        private void powerAligner() {
            var pos = h.absolutePos(ANTENNA);
            RectennaEntity station = TestStackData.getBlockEntity(h, ANTENNA);
            IEnergyStorage outlet = TestStackData.capability(world, ForgeCapabilities.ENERGY, pos, Direction.EAST);
            int expected = OrbitalPower.rate(world.getDayTime(), world.isRaining(), world.isThundering());
            h.assertTrue(active.capacity(world) == expected && active.delivered(world) == expected && expected > 0
                    && station.receivedThisTick() == expected && station.storedEnergy() == expected && station.sentThisTick() == 0
                    && outlet.extractEnergy(256, true) == expected && outlet.getEnergyStored() == expected
                    && aligner.power.receiveEnergy(expected, true) == expected && aligner.power.getEnergyStored() == 0,
                    "The exposed antenna must receive exactly one weather-adjusted share");
            recovered = outlet.extractEnergy(expected, false);
            h.assertTrue(recovered == expected && aligner.power.receiveEnergy(recovered, false) == recovered
                    && aligner.power.getEnergyStored() == expected && station.storedEnergy() == 0 && station.sentThisTick() == recovered,
                    "Supply the actual contact aligner from the orbiting tracker's first transmission");
            RectennaEntity.serverTick(world, pos, world.getBlockState(pos), station);
            h.assertTrue(outlet.extractEnergy(256, false) == 0 && active.delivered(world) == recovered && active.count() == 1,
                    "Repeating the receiver tick cannot mint a second delivery");
            pad.empty();
        }

        private void balance(MaterialComposition inventory) {
            var actual = inventory.plus(returnedTools);
            for (ItemStack stack : retained) actual = actual.plus(read(stack).elementalComposition());
            h.assertTrue(source.equals(actual) && source.totalMicrograms() == actual.totalMicrograms(),
                    "Close all elements and mass through tick " + time + ": " + source + " / " + actual);
        }

        private void close() {
            if (inFlight != this) return;
            try {
                if (h.getBlockState(ANTENNA).is(OrbitalContent.RECTENNA.get())) h.setBlock(ANTENNA, Blocks.AIR);
                if (h.getBlockState(PAD).is(OrbitalContent.LAUNCH_CONTROLLER.get())) h.setBlock(PAD, Blocks.AIR);
            } finally {
                world.getDataStorage().set(OrbitalLedger.DATA_NAME, original);
                inFlight = null;
            }
        }

        private void verifyRestored() {
            h.assertTrue(time == 2833 && recovered > 0 && inFlight == null && OrbitalLedger.get(world) == original
                    && originalDirty == original.isDirty() && originalData.equals(original.save(new CompoundTag())) && active.capacity(world) == 0,
                    "Return the original world ledger unchanged and disconnect the temporary orbit");
            System.out.println("ORBITAL_CHAIN_PASS spring_mB=2000 silicon_ug=28000000 array_ug=20143867 dish_ug="
                    + reflector.totalMicrograms() + " satellite_ug=" + payload.totalMicrograms() + " retained=" + retained.size()
                    + " tools=2 total_ug=" + source.totalMicrograms() + " FE=" + paid + " aligner_return_FE=" + recovered
                    + " launched=" + active.count() + " ticks=" + time + " restored=true");
        }

        private IItemHandler items(BlockPos p, Direction side) {
            return TestStackData.capability(world, ForgeCapabilities.ITEM_HANDLER, h.absolutePos(p), side);
        }

        private final class Ports {
            final BlockPos pos;
            final IItemHandler in, out;
            final IEnergyStorage power;
            int remaining;

            Ports(BlockPos p) {
                pos = p;
                in = items(p, Direction.UP);
                out = items(p, Direction.DOWN);
                power = TestStackData.capability(world, ForgeCapabilities.ENERGY, h.absolutePos(p), Direction.EAST);
                h.assertTrue(in != null && out != null && power != null, "Published ports on " + p);
                machines.add(this);
            }

            void fund(int fe) {
                h.assertTrue(fe > 0 && remaining == 0, "One metered payment schedule per machine");
                remaining = fe;
            }

            void pay() {
                if (remaining == 0) return;
                int amount = Math.min(remaining, pos.equals(STILL) ? 200 : 512);
                int before = power.getEnergyStored();
                h.assertTrue(power.receiveEnergy(amount, true) == amount && power.getEnergyStored() == before
                        && power.receiveEnergy(amount, false) == amount && power.getEnergyStored() == before + amount,
                        "Meter " + amount + " FE on " + pos + " at tick " + time);
                remaining -= amount;
                paid += amount;
            }

            void insert(int slot, ItemStack stack) {
                h.assertTrue(!stack.isEmpty() && stack.getCount() == 1 && in.insertItem(slot, stack.copy(), true).isEmpty()
                        && in.getStackInSlot(slot).isEmpty() && in.insertItem(slot, stack.copy(), false).isEmpty()
                        && ItemStack.matches(in.getStackInSlot(slot), stack), "Transfer one actual lot into " + pos + " / " + slot);
                stack.shrink(1);
            }

            ItemStack take(int slot, MaterialLedger expected) {
                ItemStack result = take(slot);
                h.assertTrue(read(result).equals(expected), "Unexpected lot on " + pos + " / " + slot + ": " + read(result) + " vs " + expected);
                return result;
            }

            ItemStack take(int slot) {
                var preview = out.extractItem(slot, 1, true);
                h.assertTrue(!preview.isEmpty() && ItemStack.matches(preview, out.getStackInSlot(slot)),
                        "Preview one result on " + pos + " / " + slot + " at tick " + time + ", FE=" + power.getEnergyStored());
                var result = out.extractItem(slot, 1, false);
                h.assertTrue(ItemStack.matches(preview, result) && out.getStackInSlot(slot).isEmpty()
                        && out.extractItem(slot, 1, false).isEmpty(), "Only one result on " + pos + " / " + slot);
                return result;
            }

            void empty() {
                h.assertTrue(remaining == 0 && power.getEnergyStored() == 0, "All supplied FE spent on " + pos);
                for (var port : List.of(in, out)) for (int i = 0; i < port.getSlots(); ++i) {
                    h.assertTrue(port.getStackInSlot(i).isEmpty(), "Unclaimed inputs or outputs on " + pos + " / " + i);
                }
            }
        }
    }
}
