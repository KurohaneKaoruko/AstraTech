package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;

/** One physical boiler and dynamo. Move only the empty machines, never the receivers' stored FE. */
abstract class OpticalSteamShop extends FirstComponentShop {
    static final int LIMIT = 150_000;
    static final int INHERITED_HEATS = 461;
    static final BlockPos JAW = new BlockPos(10, 2, 4), SORT = new BlockPos(15, 2, 4);
    static final BlockPos DRY = new BlockPos(15, 2, 10), REDUCE = new BlockPos(5, 2, 10);
    static final BlockPos PULL = FILTER.north(), PRINT = FILTER.south();
    private final List<Port> ports = new ArrayList<>();
    private int additional, charged, moves, orders;
    private BlockPos boiler = ENGINE;
    private long clock;
    private MaterialLedger exhaustAtHandoff, ashAtHandoff;

    OpticalSteamShop(GameTestHelper h, GameTestPlayers players) { super(h, players); }
    @Override final int timeLimit() { return LIMIT; }
    @Override final String templateName() { return "optical_workshop"; }
    abstract void continueShop();

    @Override final void verified() {
        require(engine.chemicalHeatMilliJoules() == INHERITED_HEATS * 66_124_800L && paid == 21_440,
                "The complete, verified first shop must run before the extension");
        checkpoint("optical handoff", true);
        clock = h.getLevel().getGameTime() - h.getTick();
        exhaustAtHandoff = emitted(true);
        ashAtHandoff = emitted(false);
        LOG.info("OPTICAL_BEGIN tick={} heats=461 generated=21888 paid=21840 purifier=32 station=16 fuel={} water={} rinse={}",
                h.getTick(), fuel.totalMicrograms(), feedWater.totalMicrograms(), distilled.totalMicrograms());
        continueShop();
    }

    static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    final ItemStack lot(MaterialLedger wanted) {
        return take(s -> ImpurityMaterials.contents(s).filter(wanted::equals).isPresent(), 1, "lot " + wanted);
    }
    final MaterialLedger inventoryLot(MaterialLedger wanted) {
        return lots(s -> ImpurityMaterials.contents(s).filter(wanted::equals).isPresent());
    }
    private MaterialLedger emitted(boolean gas) {
        return lots(s -> gas ? SteamEngineProcess.isFlue(s) : SteamEngineProcess.isAsh(s));
    }
    final IItemHandler items(BlockPos at, Direction face) {
        return TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, pos(at), face);
    }
    final void mount(BlockPos site, Item item, Direction facing) {
        player.setYRot(facing.getOpposite().toYRot());
        player.setYHeadRot(player.getYRot());
        player.setXRot(0);
        place(site, item, new BlockHitResult(Vec3.atBottomCenterOf(pos(site)), Direction.UP, pos(site.below()), false), true);
    }

    private void recovered() {
        int total = INHERITED_HEATS + additional;
        require(h.getLevel().getGameTime() == clock + h.getTick(), "A live world tick for every test tick");
        require(!engine.quarantined() && !engine.autoReturn() && !engine.compoundEnabled()
                && engine.progress() == 0 && engine.storedWork() == 0 && engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                && engine.chemicalHeatMilliJoules() == total * 66_124_800L && engine.shaftWorkMilliJoules() == total * 560_000L
                && engine.rejectedHeatMilliJoules() == total * 65_564_800L
                && engine.chemicalHeatMilliJoules() == engine.shaftWorkMilliJoules() + engine.rejectedHeatMilliJoules()
                && engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(total)),
                "Exact boiler history through heat " + total);
        require(dynamo.operational() && dynamo.storedWork() == 0 && dynamo.storedEnergy() == 0
                && engine.getBlockPos().equals(pos(boiler)) && dynamo.facing() == engine.facing()
                && engine.getBlockPos().relative(engine.facing()).equals(dynamo.getBlockPos()), "Empty coupled shaft and generator");
        require(!clean.quarantined() && clean.energyStorage().getEnergyStored() == 32 && !clean.energyStorage().canExtract()
                && !station.quarantined() && clean == h.getBlockEntity(WATER_AGAIN) && station == h.getBlockEntity(PURIFIER),
                "Retain the original two machines and all isolated purifier energy");
        int held = 32;
        for (var port : ports) {
            port.check();
            held += port.expected;
        }
        require(held + charged + 21_840 == (total - 5) * 48, "Total FE including the five direct press heats");
    }

    private MaterialLedger onboard(int slot) { return read(engine.items().getStackInSlot(slot)); }
    private void heat(Port target, int i, int n) {
        phase("steam " + target.name + " " + i);
        ++additional;
        target.expected += 48;
        recovered();
        var gas = onboard(SteamEngineBlockEntity.FLUE);
        var solid = onboard(SteamEngineBlockEntity.ASH);
        var dose = onboard(SteamEngineBlockEntity.CONDENSATE);
        var air = SteamEngineProcess.importedAirPerCharge();
        var burned = fuel.partition(2_176_000L);
        fuel = burned.remainder();
        require(gas.totalMicrograms() == 25_088_000L && solid.totalMicrograms() == 160_000L
                && gas.plus(solid).elementalComposition().equals(burned.portion().plus(air).elementalComposition())
                && onboard(SteamEngineBlockEntity.FUEL).equals(fuel) && dose.totalMicrograms() == 7_200_000L
                && onboard(SteamEngineBlockEntity.WATER).plus(dose).equals(feedWater), "Paid charge and complete condensation");
        tool(boiler, Items.LEVER, 0);
        require(onboard(SteamEngineBlockEntity.WATER).equals(feedWater)
                && engine.items().getStackInSlot(SteamEngineBlockEntity.CONDENSATE).isEmpty(), "Return the original condensate once");
        boolean last = i == n;
        var recovered = collect(boiler, last);
        var packets = MaterialLedger.EMPTY;
        for (var stack : recovered) packets = packets.plus(read(stack));
        var expected = gas.plus(solid);
        if (last) expected = expected.plus(fuel).plus(feedWater);
        require(packets.equals(expected) && recovered.size() == (last ? 4 : 2)
                && recovered.stream().anyMatch(SteamEngineProcess::isFlue) && recovered.stream().anyMatch(SteamEngineProcess::isAsh),
                "All ash, smoke, water and fuel retained without duplicates");
        atmosphere(air);
        flue = flue.plus(gas);
        ash = ash.plus(solid);
        if (last) {
            for (int slot = 0; slot < engine.items().getSlots(); ++slot)
                require(engine.items().getStackInSlot(slot).isEmpty(), "Steam ports emptied before moving");
            require(inventoryLot(fuel).equals(fuel) && inventoryLot(feedWater).equals(feedWater), "Actual next boiler charge");
            LOG.info("OPTICAL_STEAM tick={} station={} heats={} total={} stored={} fuel={} water={} flue={} ash={} shaft={}",
                    h.getTick(), target.name, n, additional + INHERITED_HEATS, target.expected, fuel.totalMicrograms(),
                    feedWater.totalMicrograms(), flue.totalMicrograms(), ash.totalMicrograms(), engine.shaftWorkMilliJoules());
            checkpoint("optical steam " + target.name, true);
        }
    }

    /** Pre-charge one idle receiver to the least whole number of 48 FE pulses required by its jobs. */
    final void supplyPower(BlockPos site, String name, Direction drive, int heats, int cost) {
        var axle = site.relative(drive.getOpposite());
        var source = axle.relative(drive.getOpposite());
        if (!site.equals(PURIFIER)) {
            after(4, () -> {
                phase("disconnect empty boiler for " + name);
                recovered();
                stand(boiler.east());
                dig(boiler, pick, engineItem, 1, false);
            });
            after(3, () -> {
                require(engine.isRemoved() && dynamo.storedWork() == 0 && dynamo.storedEnergy() == 0, "No buffered work before removal");
                dig(boiler.relative(dynamo.facing()), pick, generatorItem, 1, false);
            });
            after(4, () -> {
                require(dynamo.isRemoved() && !dynamo.operational(), "Removed generator can no longer send work");
                stand(source.east());
                mount(source, engineItem, drive);
                mount(axle, generatorItem, drive);
                engine = TestStackData.getBlockEntity(h, source);
                dynamo = TestStackData.getBlockEntity(h, axle);
                boiler = source;
                ++moves;
                recovered();
            });
        }
        after(4, () -> {
            var target = new Port(name, site, drive.getOpposite());
            require(target.expected + 48 * heats >= cost && target.expected + 48 * (heats - 1) < cost
                    && target.expected + 48 * heats <= target.power.getMaxEnergyStored(), "Smallest whole steam budget for " + name);
            ports.add(target);
            recovered();
            require(dynamo.getBlockPos().relative(dynamo.facing()).equals(pos(site)), "Generator faces " + name);
            stand(source.east());
            spend(boiler, lot(fuel));
            spend(boiler, lot(feedWater));
            require(onboard(0).equals(fuel) && onboard(1).equals(feedWater), "Original unmodified boiler lots");
        });
        for (int i = 1; i <= heats; i++) {
            int cycle = i;
            after(44, () -> heat(port(site), cycle, heats));
        }
        foodBreak();
    }

    final Port port(BlockPos at) { return ports.stream().filter(p -> p.site.equals(at)).findFirst().orElseThrow(); }

    final class Port {
        final BlockPos site;
        final String name;
        final IItemHandler inlet, outlet;
        final IEnergyStorage power;
        final BlockEntity block;
        final int first;
        int expected;
        ItemStack[] reserved;
        long started;
        Port(String name, BlockPos site, Direction face) {
            this.name = name;
            this.site = site;
            block = h.getBlockEntity(site);
            inlet = items(site, Direction.UP);
            outlet = items(site, Direction.DOWN);
            power = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, pos(site), face);
            require(inlet != null && outlet != null && power != null, "Real item and power ports on " + name);
            first = site.equals(PURIFIER) ? 3 : site.equals(JAW) || site.equals(SORT) ? 1
                    : site.equals(DRY) || site.equals(REDUCE) ? 2 : 6;
            expected = site.equals(PURIFIER) ? 16 : 0;
            check();
            empty();
        }
        void check() {
            require(block == h.getBlockEntity(site) && !block.isRemoved() && power.canReceive() && !power.canExtract()
                    && power.getEnergyStored() == expected, "Independent receiver " + name + " expected FE " + expected
                    + " got " + power.getEnergyStored());
        }
        void empty() {
            for (var view : List.of(inlet, outlet)) for (int i = 0; i < view.getSlots(); ++i)
                require(view.getStackInSlot(i).isEmpty(), "Uncollected " + name + " slot " + i);
        }
        void load(ItemStack[] feed) {
            empty();
            started = h.getTick();
            require(feed.length <= first, "Input count for " + name);
            reserved = new ItemStack[first];
            for (int i = 0; i < first; ++i) {
                ItemStack stack = i < feed.length ? feed[i] : ItemStack.EMPTY;
                reserved[i] = stack.copy();
                if (stack.isEmpty()) continue;
                require(stack.getCount() == 1 && inlet.insertItem(i, stack.copy(), true).isEmpty()
                        && inlet.getStackInSlot(i).isEmpty() && inlet.insertItem(i, stack.copy(), false).isEmpty()
                        && ItemStack.matches(stack, inlet.getStackInSlot(i)), "One physical input " + name + " slot " + i);
                stack.shrink(1);
            }
        }
        int progress() {
            if (block instanceof JawCrusherBlockEntity machine) return machine.progress();
            if (block instanceof MineralPlantEntity machine) return machine.progress();
            if (block instanceof SiliconFurnaceBlockEntity machine) return machine.progress();
            if (block instanceof ComponentWorkstationBlockEntity machine) return machine.progress();
            if (block instanceof PrecisionMachineEntity machine) return machine.progress();
            throw new IllegalStateException(name);
        }
        ItemStack takeOutput(int i) {
            var preview = outlet.extractItem(i, 1, true);
            require(!preview.isEmpty() && ItemStack.matches(preview, outlet.getStackInSlot(i)), "One paid result " + name + " slot " + i);
            var product = outlet.extractItem(i, 1, false);
            require(ItemStack.matches(product, preview) && outlet.getStackInSlot(i).isEmpty()
                    && outlet.extractItem(i, 1, false).isEmpty(), "Cannot collect a duplicate on " + name + " slot " + i);
            return product;
        }
        ItemStack product(int i, MaterialLedger ledger) {
            ItemStack result = takeOutput(i);
            require(read(result).equals(ledger), "Actual lot on " + name + " slot " + i + " expected " + ledger + " found " + read(result));
            return result;
        }
        void receive(int i, Item item) {
            var stack = takeOutput(i);
            require(stack.is(item) && stack.getCount() == 1, "Single real " + item);
            keep(stack);
        }
    }

    record Stage(String id, int ticks, int rate) { }
    interface Input { ItemStack[] load(Port p); }
    interface Output { void collect(Port p); }
    static ItemStack[] feed(ItemStack... inputs) { return inputs; }

    /** Check every charged tick against the physical inventory. Some machines commit one tick later. */
    final void job(BlockPos at, String label, Input input, Output output, Stage... stages) {
        boolean deferred = !at.equals(JAW) && !at.equals(SORT) && !at.equals(DRY);
        int duration = 0, cost = 0;
        for (var stage : stages) {
            duration += stage.ticks();
            cost += stage.ticks() * stage.rate();
        }
        int steps = duration, budget = cost;
        after(4, () -> {
            phase(label);
            Port line = port(at);
            recovered();
            require(line.expected >= budget && line.progress() == 0, "Funded idle machine for " + label);
            line.load(input.load(line));
        });
        int elapsed = 0, paidSoFar = 0;
        for (int index = 0; index < stages.length; index++) {
            Stage stage = stages[index];
            for (int j = 1; j <= stage.ticks(); j++) {
                int tick = ++elapsed;
                int debit = paidSoFar += stage.rate();
                var current = stages[j == stage.ticks() && index + 1 < stages.length ? index + 1 : index];
                after(1, () -> {
                    Port p = port(at);
                    p.expected -= stage.rate();
                    charged += stage.rate();
                    p.check();
                    require(h.getTick() - p.started == tick, "Continuous work at " + label);
                    if (tick == steps && !deferred) {
                        require(p.progress() == 0 && !p.outlet.getStackInSlot(p.first).isEmpty(), "Final paid tick commits " + label);
                        for (int i = 0; i < p.first; i++)
                            require(p.inlet.getStackInSlot(i).isEmpty(), "Input consumed on the final paid tick " + label);
                        return;
                    }
                    require(p.progress() == tick, label + " progress " + p.progress() + " expected " + tick);
                    for (int i = 0; i < p.first; i++)
                        require(ItemStack.matches(p.reserved[i], p.inlet.getStackInSlot(i)), "Retain input through payment " + label);
                    for (int i = p.first; i < p.outlet.getSlots(); i++)
                        require(p.outlet.getStackInSlot(i).isEmpty(), "No early output " + label + " slot " + i);
                    if (p.block instanceof PrecisionMachineEntity machine) {
                        var step = machine.step();
                        require(machine.locked() && machine.paid() == debit && machine.duration() == steps
                                && step.id().equals(current.id()) && step.fePerTick() == current.rate() && step.ticks() == current.ticks(),
                                "Optical stage " + current.id() + " at " + tick);
                    }
                });
            }
        }
        after(1, () -> {
            var p = port(at);
            recovered();
            require(p.progress() == 0 && h.getTick() == p.started + steps + 1 && !p.outlet.getStackInSlot(p.first).isEmpty(),
                    "One atomic receipt for " + label);
            for (int i = 0; i < p.first; i++) require(p.inlet.getStackInSlot(i).isEmpty(), "Consumed input " + i + " / " + label);
            if (p.block instanceof PrecisionMachineEntity machine)
                require(machine.comparator() == 15 && machine.status() == PrecisionMachineEntity.Status.COLLECT, "Sealed optical receipt");
            output.collect(p);
            p.empty();
            checkpoint("optical receipt " + label, false);
            LOG.info("OPTICAL_JOB tick={} job={} name={} station={} steps={} stages={} paid={} total={} stored={}",
                    h.getTick(), ++orders, label, p.name, steps, stages.length, budget, charged, p.expected);
        });
    }

    final void finishPower() {
        recovered();
        for (var port : ports) port.empty();
        require(orders == 19 && ports.size() == 7 && moves == 6 && additional == 1_657 && charged == 79_420,
                "All nineteen additional orders on the original generator");
        require(port(PURIFIER).expected == 32 && port(JAW).expected == 36 && port(SORT).expected == 16
                && port(REDUCE).expected == 16 && port(DRY).expected == 32 && port(PULL).expected == 0 && port(PRINT).expected == 0,
                "Residual FE stays with each receiver");
        require(emitted(true).equals(initialFlue.plus(flue)) && emitted(false).equals(initialAsh.plus(ash))
                && emitted(true).totalMicrograms() == exhaustAtHandoff.totalMicrograms() + additional * 25_088_000L
                && emitted(false).totalMicrograms() == ashAtHandoff.totalMicrograms() + additional * 160_000L,
                "All inherited and new ash and exhaust packets still accounted for");
        require(fuel.totalMicrograms() == 406_996_864_000L - 2 * 2_040_000_000L - additional * 2_176_000L
                && inventoryLot(fuel).equals(fuel) && inventoryLot(feedWater).equals(feedWater), "Untouched fuel and closed boiler water");
        LOG.info("OPTICAL_POWER tick={} heats={} generated={} paid={} direct=20 local=164 moves={} flue={} ash={} air={} fuel={} water={}",
                h.getTick(), INHERITED_HEATS + additional, 21_888 + additional * 48, charged + 21_840, moves,
                emitted(true).totalMicrograms(), emitted(false).totalMicrograms(), engine.importedAirLedger().totalMicrograms(),
                fuel.totalMicrograms(), feedWater.totalMicrograms());
    }
}
