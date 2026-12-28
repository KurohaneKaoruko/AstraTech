package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationBlockEntity;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationContent;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationProcess;
import org.astratech.content.electrochemistry.solar.SolarEvaporationLedger;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Independent loaded-time, exact-source and lifecycle acceptance of the ambient binary model. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SolarCrystallizationGameTests {
    private static final BlockPos POS = new BlockPos(3, 1, 3);
    private static final int WORK = 16_317;
    private static final long HEAT = 815_850L;
    private static final String STATE = SolarCrystallizationBlockEntity.STATE_KEY;
    private static final String LEDGER_ID = SolarEvaporationLedger.DATA_NAME;

    private SolarCrystallizationGameTests() { }

    @GameTest(template = "empty", batch = "solar_crystallization_clock")
    public static void actualComplementarySourceLotsSurviveCrystalsMotherTailAndVaporWithoutDefaultReplacement(GameTestHelper h) {
        ItemStack source = source(2);
        Expected expected = expected(source);
        var plan = SolarCrystallizationProcess.plan(source);
        h.assertTrue(plan != null && SolarCrystallizationProcess.accepts(source)
                        && SolarCrystallizationProcess.WORK_TICKS == WORK
                        && SolarCrystallizationProcess.HEAT_PER_TICK_MILLIJOULES == 50
                        && SolarCrystallizationProcess.HEAT_MILLIJOULES == HEAT
                        && SolarCrystallizationProcess.MODEL.equals("ambient_solar_binary_26pct_v1"),
                "Only the explicit 20 C ideal binary model fixes 16,317 loaded solar steps and 815,850 mJ");
        assertProducts(h, plan.crystals(), plan.motherLiquor(), plan.remainder(), plan.emittedWater(), expected);
        h.assertTrue(ItemStack.matches(plan.input(), source), "The immutable plan retains the full actual source stack");
        plan.input().setCount(64);
        plan.crystals().setCount(64);
        plan.motherLiquor().setCount(64);
        plan.remainder().setCount(64);
        plan.definition().putString("Forged", "not part of the plan");
        plan.snapshot(h.getLevel().registryAccess()).putString("Forged", "not part of the source");
        h.assertTrue(plan.input().getCount() == 1 && plan.crystals().getCount() == 1
                        && plan.motherLiquor().getCount() == 1 && plan.remainder().getCount() == 1
                        && !plan.definition().contains("Forged") && !plan.snapshot(h.getLevel().registryAccess()).contains("Forged"),
                "External previews cannot alter a process product, input reservation or heat definition");

        ItemStack undersized = brine(compound(MaterialCatalog.SODIUM_CHLORIDE, 117_000)
                .plus(compound(MaterialCatalog.WATER, 333_000)));
        h.assertTrue(SolarCrystallizationProcess.accepts(undersized) && SolarCrystallizationProcess.plan(undersized) == null,
                "A valid small actual mother-liquor packet cannot fund a complete crystallization dose");
        ItemStack sidecar = source.copy();
        MaterialStackData.setCustomData(sidecar, new CompoundTag());
        ItemStack wrongAssay = brine(compound(MaterialCatalog.SODIUM_CHLORIDE, 234_001)
                .plus(compound(MaterialCatalog.WATER, 665_999)));
        ItemStack unknownSpecies = brine(compound(MaterialCatalog.SODIUM_CHLORIDE, 234_000)
                .plus(compound(MaterialCatalog.WATER, 666_000)).plus(compound(MaterialCatalog.GYPSUM, 172)));
        ItemStack unnamed = ImpurityMaterials.create(contents(source));
        for (ItemStack rejected : List.of(sidecar, wrongAssay, unknownSpecies, unnamed, source.copyWithCount(2),
                new ItemStack(Items.WATER_BUCKET), ItemStack.EMPTY)) {
            h.assertTrue(!SolarCrystallizationProcess.accepts(rejected) && SolarCrystallizationProcess.plan(rejected) == null,
                    "Wrong assay, foreign matter, sidecars, unnamed mixtures and oversized counts cannot enter the solar model");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "solar_crystallization_clock")
    public static void dimensionLedgerUsesImmutableReceiptsExactWaterStrictPersistenceAndOverflowPreflight(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        MaterialLedger vapor = expected(source(2)).emitted();
        SolarEvaporationLedger ledger = new SolarEvaporationLedger();
        var first = ledger.prepare(vapor, HEAT);
        var stale = ledger.prepare(vapor, HEAT);
        h.assertTrue(first.ready() && stale.ready() && ledger.completedBatches() == 0
                        && ledger.emittedWater().equals(MaterialLedger.EMPTY) && ledger.absorbedHeatMilliJoules() == 0,
                "A dimension emission preflight imports no heat or water before the single commit");
        first.commit();
        h.assertTrue(!first.ready() && !stale.ready() && ledger.completedBatches() == 1
                        && ledger.absorbedHeatMilliJoules() == HEAT && ledger.emittedWater().equals(vapor),
                "One receipt records the exact water sublots and makes every prior receipt stale");
        boolean staleRejected = false;
        try { stale.commit(); } catch (IllegalStateException expected) { staleRejected = true; }
        h.assertTrue(staleRejected && ledger.completedBatches() == 1, "Re-entry cannot emit a second copy using a spent receipt");
        CompoundTag saved = ledger.save(new CompoundTag());
        SolarEvaporationLedger restored = SolarEvaporationLedger.load(saved.copy());
        h.assertTrue(!restored.quarantined() && restored.save(new CompoundTag()).equals(saved)
                        && restored.emittedWater().equals(vapor), "SavedData reload retains every original emitted child lot and the complete heat count");

        long maximumBatches = Long.MAX_VALUE / HEAT;
        CompoundTag full = ledgerState(h, maximumBatches);
        SolarEvaporationLedger fullLedger = SolarEvaporationLedger.load(full.copy());
        h.assertTrue(!fullLedger.quarantined(), "The largest representable complete heat ledger is still a valid state");
        boolean overflowRejected = false;
        try { fullLedger.prepare(vapor, HEAT); } catch (IllegalArgumentException | ArithmeticException expected) { overflowRejected = true; }
        h.assertTrue(overflowRejected && fullLedger.save(new CompoundTag()).equals(full),
                "Emission capacity overflow rejects before mutating water, heat or batch count");

        for (int variant = 0; variant < 7; variant++) {
            CompoundTag bad = saved.copy();
            switch (variant) {
                case 0 -> bad.putString("FutureField", "retain");
                case 1 -> bad.putInt("Version", 2);
                case 2 -> bad.putString("AbsorbedHeatMilliJoules", "unpaid");
                case 3 -> bad.putLong("AbsorbedHeatMilliJoules", HEAT - 1);
                case 4 -> bad.putLong("CompletedBatches", -1);
                case 5 -> bad.putString("Model", "unreviewed_model");
                case 6 -> bad.put("EmittedWater", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE,
                        compound(MaterialCatalog.SODIUM_CHLORIDE, 333_000)).result().orElseThrow());
            }
            SolarEvaporationLedger invalid = SolarEvaporationLedger.load(bad.copy());
            boolean refused = false;
            try { invalid.prepare(vapor, HEAT); } catch (IllegalArgumentException | IllegalStateException expected) { refused = true; }
            h.assertTrue(invalid.quarantined() && refused && invalid.save(new CompoundTag()).equals(bad),
                    "Invalid dimension water/heat records remain opaque and block every new emission: variant " + variant);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "solar_crystallization_payment_clock", timeoutTicks = 200)
    public static void all16317LoadedPaymentsRespectSunCapacityReloadDismantleAndSingleEmission(GameTestHelper h) {
        try (Fixture fixture = new Fixture(h)) {
            SolarCrystallizationBlockEntity machine = fixture.machine();
            ItemStack source = source(2);
            Expected expected = expected(source);
            h.assertTrue(org.astratech.gametest.TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), Direction.UP) == machine.items()
                            && org.astratech.gametest.TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, machine.getBlockPos(), Direction.UP) == null,
                    "The registered open tray exposes its actual item ports and no FE interface");
            var items = machine.items();
            h.assertTrue(items.insertItem(0, source.copy(), true).isEmpty() && items.getStackInSlot(0).isEmpty()
                            && items.insertItem(0, source.copy(), false).isEmpty(), "Simulation is inert and the real tray accepts one complete source packet");
            CompoundTag blocked = save(h, machine);
            put(h, blocked, 1, SolarCrystallizationProcess.plan(source).crystals());
            put(h, blocked, 2, SolarCrystallizationProcess.plan(source).motherLiquor());
            machine.loadCustomOnly(blocked, h.getLevel().registryAccess());
            h.assertTrue(items.getStackInSlot(0).isEmpty() && !items.insertItem(0, source.copy(), false).isEmpty(),
                    "Same-object state restore permanently expires the previous capability lease");
            step(h, machine);
            h.assertTrue(machine.progress() == 0 && machine.absorbedHeatMilliJoules() == 0
                            && fixture.ledger().completedBatches() == 0 && ItemStack.matches(machine.items().getStackInSlot(0), source),
                    "Both blocked product ports preflight before the first solar heat payment or any input debit");
            machine.items().extractItem(1, 1, false);
            step(h, machine);
            h.assertTrue(machine.progress() == 0, "A blocked mother-liquor port alone still prevents every heat payment");
            machine.items().extractItem(2, 1, false);

            fixture.roof(Blocks.STONE.defaultBlockState());
            assertPaused(h, machine, 0, "An opaque roof prevents collection of sunlight");
            fixture.roof(Blocks.GLASS.defaultBlockState());
            assertPaused(h, machine, 0, "A glass roof still violates the explicitly open-tray surface contract");
            fixture.openSky();
            fixture.night();
            assertPaused(h, machine, 0, "Night preserves the complete source and pays no heat");
            fixture.rain();
            assertPaused(h, machine, 0, "Rain pauses evaporation before the first payment");
            fixture.thunder();
            h.assertTrue(h.getLevel().isThundering(), "The thunder fixture establishes an actual thunderstorm");
            assertPaused(h, machine, 0, "A thunderstorm pauses evaporation before work");
            fixture.sun();
            step(h, machine);
            h.assertTrue(machine.progress() == 1 && machine.absorbedHeatMilliJoules() == 50,
                    "Exactly one clear loaded world tick pays the first 50 mJ");
            machine.processTick(); machine.processTick();
            h.assertTrue(machine.progress() == 1 && fixture.ledger().completedBatches() == 0,
                    "Repeated calls within one gameTime cannot buy multiple solar steps or emit vapor");
            h.assertTrue(machine.items().extractItem(0, 1, false).isEmpty()
                            && !machine.items().insertItem(0, source.copy(), false).isEmpty(),
                    "The actual paid feed remains reserved against extraction and replacement");
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                BlockPos position = machine.getBlockPos();
                player.setPos(position.getX() - 2, position.getY() + 0.1, position.getZ() + 0.5);
                player.setShiftKeyDown(true);
                machine.interact(player, ItemStack.EMPTY);
                h.assertTrue(machine.progress() == 1 && ItemStack.matches(machine.items().getStackInSlot(0), source)
                                && player.getInventory().isEmpty(),
                        "Sneak-empty player collection cannot reclaim the paid source or bypass the inventory reservation");
            }
            for (int paid = 2; paid <= 123; paid++) step(h, machine);
            CompoundTag paid = save(h, machine);
            var oldLease = machine.items();
            machine = reload(h, machine, paid);
            h.assertTrue(oldLease.getStackInSlot(0).isEmpty() && oldLease.extractItem(0, 1, false).isEmpty()
                            && machine.progress() == 123 && machine.absorbedHeatMilliJoules() == 6_150,
                    "Actual registered BlockEntity reload retains the paid snapshot and expires the removed instance");
            machine.processTick();
            h.assertTrue(machine.progress() == 123, "Reload preserves same-tick deduplication of the already paid step");
            fixture.ledgerCapacity(ledgerState(h, Long.MAX_VALUE / HEAT));
            assertPaused(h, machine, 123, "A full dimension heat record blocks new solar payments before work");
            CompoundTag invalidLedger = fixture.ledger().save(new CompoundTag());
            invalidLedger.putString("FutureWater", "opaque");
            fixture.ledgerCapacity(invalidLedger);
            assertPaused(h, machine, 123, "An opaque dimension emission record blocks new solar payments");
            fixture.emptyLedger();

            machine = dismantleAndPlace(h, machine, paid.getCompound(STATE));
            h.assertTrue(machine.progress() == 123 && machine.absorbedHeatMilliJoules() == 6_150,
                    "Normal survival re-placement resumes exactly the paid heat and pinned original input");
            // No machine exists during this clock gap; exactly one later loaded call may make one payment.
            CompoundTag offline = save(h, machine);
            var offlineLease = machine.items();
            h.getLevel().removeBlockEntity(machine.getBlockPos());
            clock(h, 50_000);
            machine.processTick();
            h.assertTrue(offlineLease.getStackInSlot(0).isEmpty(), "A detached offline body cannot expose or spend its reserved feed");
            machine = attach(h, machine, offline);
            machine.processTick();
            h.assertTrue(machine.progress() == 124, "Reattaching after 50,000 offline ticks pays one loaded step, with no catch-up");
            for (int payment = 125; payment <= WORK; payment++) {
                step(h, machine);
                h.assertTrue(machine.progress() == payment && machine.absorbedHeatMilliJoules() == payment * 50L,
                        "Each effective loaded tick pays exactly one step: " + payment);
            }
            h.assertTrue(machine.items().getStackInSlot(1).isEmpty() && machine.items().getStackInSlot(2).isEmpty()
                            && fixture.ledger().completedBatches() == 0 && fixture.ledger().emittedWater().equals(MaterialLedger.EMPTY),
                    "All 16,317 genuine payments fund 815,850 mJ but neither output nor water emission occurs before commit");
            fixture.night();
            assertPaused(h, machine, WORK, "A fully paid batch waits through night before releasing vapor");
            fixture.sun(); fixture.roof(Blocks.STONE.defaultBlockState());
            assertPaused(h, machine, WORK, "The paid commit still requires the same open-sky gate");
            fixture.openSky();
            step(h, machine);
            h.assertTrue(machine.progress() == 0 && machine.absorbedHeatMilliJoules() == 0
                            && fixture.ledger().completedBatches() == 1 && fixture.ledger().absorbedHeatMilliJoules() == HEAT,
                    "The next eligible tick atomically transfers paid heat and actual vapor to the sole dimension record");
            assertProducts(h, machine.items().getStackInSlot(1), machine.items().getStackInSlot(2),
                    machine.items().getStackInSlot(0), fixture.ledger().emittedWater(), expected);
            CompoundTag completed = save(h, machine);
            machine.processTick(); step(h, machine);
            h.assertTrue(machine.progress() == 0 && fixture.ledger().completedBatches() == 1,
                    "Commit re-entry and the occupied products cannot spend or emit a second source dose");
            machine = reload(h, machine, completed);
            step(h, machine);
            h.assertTrue(fixture.ledger().completedBatches() == 1 && fixture.ledger().emittedWater().equals(expected.emitted())
                            && fixture.ledger().absorbedHeatMilliJoules() == HEAT,
                    "Persisted outputs preserve one complete emission across reload with no duplicated dimension water");
            checkRemoteChunk(h);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "solar_crystallization_quarantine_clock", timeoutTicks = 100)
    public static void invalidPaidSnapshotsFutureClocksAndUnknownFieldsStayOpaqueInOneRecoverableBody(GameTestHelper h) {
        try (Fixture fixture = new Fixture(h)) {
            SolarCrystallizationBlockEntity machine = fixture.machine();
            h.assertTrue(machine.items().insertItem(0, source(1), false).isEmpty(), "A real packet enters the tray");
            step(h, machine);
            h.assertTrue(machine.progress() == 1, "The corruption fixture first earns one actual loaded solar payment");
            CompoundTag baseline = save(h, machine);
            Tag lastRaw = null;
            for (int variant = 0; variant < 10; variant++) {
                CompoundTag bad = baseline.copy();
                CompoundTag state = bad.getCompound(STATE);
                switch (variant) {
                    case 0 -> state.putString("FutureField", "retain me");
                    case 1 -> state.putInt("Version", 2);
                    case 2 -> state.putString("Progress", "not a paid step");
                    case 3 -> state.putInt("Progress", WORK + 1);
                    case 4 -> state.putLong("LastProcessTick", h.getLevel().getGameTime() + 1_000_000L);
                    case 5 -> state.getCompound("InputSnapshot").putString("FutureInput", "changed");
                    case 6 -> state.getCompound("Definition").putString("FutureHeat", "unpaid");
                    case 7 -> state.getCompound("Inventory").putString("FutureInventory", "retain");
                    case 8 -> {
                        ListTag entries = state.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
                        entries.add(entries.getCompound(0).copy());
                    }
                    case 9 -> state.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND)
                            .getCompound(0).putString("FutureItem", "retain");
                }
                lastRaw = state.copy();
                var oldLease = machine.items();
                machine = reload(h, machine, bad);
                machine.processTick();
                h.assertTrue(machine.quarantined() && machine.progress() == 0 && machine.absorbedHeatMilliJoules() == 0
                                && machine.items().getStackInSlot(0).isEmpty() && oldLease.getStackInSlot(0).isEmpty()
                                && !oldLease.insertItem(0, source(1), false).isEmpty()
                                && save(h, machine).get(STATE).equals(lastRaw) && fixture.ledger().completedBatches() == 0,
                        "Malformed or future paid state remains a complete opaque body and emits nothing: variant " + variant);
            }
            List<ItemEntity> drops = destroy(h, machine);
            h.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(SolarCrystallizationContent.TRAY_ITEM.get())
                            && TestStackData.blockEntityData(drops.get(0).getItem()).get(STATE).equals(lastRaw)
                            && fixture.ledger().completedBatches() == 0,
                    "Dismantling the opaque state yields one recoverable body holding all raw bytes and no emitted water");
            drops.get(0).discard();
        }
        h.succeed();
    }

    private static ItemStack source(int doses) {
        // Non-default complementary compound sublots make replacing source provenance observable.
        MaterialLedger salt = compound(MaterialCatalog.SODIUM_CHLORIDE, 234_000L * doses);
        MaterialLedger water = compound(MaterialCatalog.WATER, 666_000L * doses);
        var saltSplit = salt.partition(1);
        var waterSplit = water.partition(1);
        return brine(saltSplit.portion().plus(saltSplit.remainder()).plus(waterSplit.portion()).plus(waterSplit.remainder()));
    }
    private static ItemStack brine(MaterialLedger contents) {
        return ImpurityMaterials.create(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE, contents));
    }
    private static MaterialLedger compound(MaterialIdentity identity, long mass) {
        return ElectrochemistryMaterials.compoundLedger(identity, mass);
    }
    private static MaterialLedger read(ItemStack stack) { return ElectrochemistryProcess.read(stack); }
    private static MaterialLedger contents(ItemStack source) {
        return ElectrochemistryProcess.solutionContents(read(source), ElectrochemistryMaterials.PREPARED_BRINE);
    }
    private static MaterialLedger only(MaterialLedger source, MaterialIdentity identity) {
        Map<MaterialLot, Long> selected = new TreeMap<>(java.util.Comparator.comparing(MaterialLot::stableKey));
        source.amountsMicrograms().forEach((lot, mass) -> { if (lot.identity().equals(identity)) selected.put(lot, mass); });
        return MaterialLedger.of(selected);
    }
    private record Expected(MaterialLedger input, MaterialLedger crystals, MaterialLedger mother, MaterialLedger tail, MaterialLedger emitted) { }
    private static Expected expected(ItemStack source) {
        MaterialLedger input = contents(source);
        var saltDose = only(input, MaterialCatalog.SODIUM_CHLORIDE).partition(234_000);
        var waterDose = only(input, MaterialCatalog.WATER).partition(666_000);
        var crystal = saltDose.portion().partition(117_000);
        var vapor = waterDose.portion().partition(333_000);
        return new Expected(input, crystal.portion(), crystal.remainder().plus(vapor.remainder()),
                saltDose.remainder().plus(waterDose.remainder()), vapor.portion());
    }
    private static void assertProducts(GameTestHelper h, ItemStack crystals, ItemStack mother, ItemStack tail,
                                       MaterialLedger emitted, Expected expected) {
        MaterialLedger actualCrystals = read(crystals), actualMother = contents(mother);
        MaterialLedger actualTail = tail.isEmpty() ? MaterialLedger.EMPTY : contents(tail);
        h.assertTrue(actualCrystals.equals(expected.crystals()) && actualMother.equals(expected.mother())
                        && actualTail.equals(expected.tail()) && emitted.equals(expected.emitted())
                        && actualCrystals.totalMicrograms() == 117_000 && actualMother.totalMicrograms() == 450_000
                        && emitted.totalMicrograms() == 333_000,
                "Crystal salt, 26% mother liquor, every excess source child and emitted water retain their exact sequential source partitions");
        h.assertTrue(actualCrystals.plus(actualMother).plus(actualTail).plus(emitted).elementalComposition()
                        .equals(expected.input().elementalComposition())
                        && !MaterialStackData.hasCustomData(crystals) && !MaterialStackData.hasCustomData(mother),
                "All original Na/Cl/H/O micrograms close across physical outputs, tails and the sole vapor record without gas sidecars");
    }
    private static CompoundTag ledgerState(GameTestHelper h, long batches) {
        CompoundTag state = new CompoundTag();
        state.putInt("Version", 1);
        state.putString("Model", "ambient_solar_binary_26pct_v1");
        state.put("EmittedWater", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE,
                compound(MaterialCatalog.WATER, Math.multiplyExact(batches, 333_000L))).result().orElseThrow());
        state.putLong("AbsorbedHeatMilliJoules", Math.multiplyExact(batches, HEAT));
        state.putLong("CompletedBatches", batches);
        return state;
    }
    private static CompoundTag save(GameTestHelper h, SolarCrystallizationBlockEntity machine) {
        return machine.saveWithFullMetadata();
    }
    private static void put(GameTestHelper h, CompoundTag saved, int slot, ItemStack stack) {
        CompoundTag entry = TestStackData.save(stack);
        entry.putInt("Slot", slot);
        saved.getCompound(STATE).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(entry);
    }
    private static void clock(GameTestHelper h, long increment) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(Math.addExact(h.getLevel().getGameTime(), increment));
    }
    private static void step(GameTestHelper h, SolarCrystallizationBlockEntity machine) { clock(h, 1); machine.processTick(); }
    private static void assertPaused(GameTestHelper h, SolarCrystallizationBlockEntity machine, int progress, String reason) {
        step(h, machine);
        h.assertTrue(machine.progress() == progress && machine.absorbedHeatMilliJoules() == progress * 50L, reason);
    }
    private static SolarCrystallizationBlockEntity reload(GameTestHelper h, SolarCrystallizationBlockEntity old, CompoundTag saved) {
        h.getLevel().removeBlockEntity(old.getBlockPos());
        return attach(h, old, saved);
    }
    private static SolarCrystallizationBlockEntity attach(GameTestHelper h, SolarCrystallizationBlockEntity old, CompoundTag saved) {
        BlockEntity decoded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        h.assertTrue(decoded instanceof SolarCrystallizationBlockEntity && decoded.getLevel() == null,
                "The real registered tray decodes before its ServerLevel is attached");
        h.getLevel().setBlockEntity(decoded);
        SolarCrystallizationBlockEntity restored = (SolarCrystallizationBlockEntity) decoded;
        restored.onLoad();
        return restored;
    }
    private static List<ItemEntity> destroy(GameTestHelper h, SolarCrystallizationBlockEntity machine) {
        AABB area = new AABB(machine.getBlockPos()).inflate(0.9);
        h.getLevel().destroyBlock(machine.getBlockPos(), true);
        machine.recoverOnRemoval();
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, area);
    }
    private static SolarCrystallizationBlockEntity dismantleAndPlace(GameTestHelper h, SolarCrystallizationBlockEntity machine,
                                                                     CompoundTag expectedPaidState) {
        var oldLease = machine.items();
        List<ItemEntity> drops = destroy(h, machine);
        h.assertTrue(drops.size() == 1 && oldLease.getStackInSlot(0).isEmpty()
                        && oldLease.extractItem(0, 1, false).isEmpty(), "Actual block destruction drops one paid body and expires its previous capability");
        ItemStack body = drops.get(0).getItem().copy();
        drops.get(0).discard();
        h.assertTrue(TestStackData.blockEntityData(body).get(STATE).equals(expectedPaidState),
                "The sole recovered body contains the complete source, paid progress, definition and last payment clock");
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            BlockPos support = h.absolutePos(POS.below());
            player.setPos(support.getX() - 2, support.getY() + 1.1, support.getZ() + 0.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit))
                            .consumesAction() && body.isEmpty(), "Normal survival BlockItem placement consumes the sole actual paid tray body");
        }
        return org.astratech.gametest.TestStackData.getBlockEntity(h, POS);
    }
    private static void checkRemoteChunk(GameTestHelper h) {
        BlockPos remote = new BlockPos(30_000_000 - 64, 100, 30_000_000 - 64);
        h.assertTrue(!h.getLevel().hasChunkAt(remote), "The remote negative fixture begins outside loaded source chunks");
        SolarCrystallizationBlockEntity detached = new SolarCrystallizationBlockEntity(remote,
                SolarCrystallizationContent.TRAY.get().defaultBlockState());
        detached.setLevel(h.getLevel());
        detached.processTick();
        h.assertTrue(detached.progress() == 0 && !h.getLevel().hasChunkAt(remote), "A remote tray call cannot load a chunk or earn offline sunlight");
    }

    /** All weather-sensitive checks run synchronously; gameTime only increases, so other machines never see a future clock. */
    private static final class Fixture implements AutoCloseable {
        private final GameTestHelper h;
        private final ServerLevel level;
        private final ServerLevelData data;
        private final SolarEvaporationLedger originalLedger;
        private final Map<BlockPos, BlockState> sky = new LinkedHashMap<>();
        private final long dayTime;
        private final float rainLevel, oldRainLevel, thunderLevel, oldThunderLevel;
        private final int clearTime, rainTime, thunderTime;
        private final boolean raining, thundering;
        Fixture(GameTestHelper h) {
            this.h = h;
            level = h.getLevel();
            data = (ServerLevelData) level.getLevelData();
            originalLedger = SolarEvaporationLedger.get(level);
            dayTime = level.getDayTime();
            rainLevel = level.rainLevel; oldRainLevel = level.oRainLevel;
            thunderLevel = level.thunderLevel; oldThunderLevel = level.oThunderLevel;
            clearTime = data.getClearWeatherTime(); rainTime = data.getRainTime(); thunderTime = data.getThunderTime();
            raining = data.isRaining(); thundering = data.isThundering();
            try {
                BlockPos absolute = h.absolutePos(POS);
                for (int y = absolute.getY() + 1; y < level.getMaxBuildHeight(); y++) {
                    BlockPos position = new BlockPos(absolute.getX(), y, absolute.getZ());
                    BlockState old = level.getBlockState(position);
                    if (!old.isAir()) { sky.put(position, old); level.setBlockAndUpdate(position, Blocks.AIR.defaultBlockState()); }
                }
                emptyLedger(); sun();
                h.setBlock(POS.below(), Blocks.STONE); h.setBlock(POS, SolarCrystallizationContent.TRAY.get());
                h.assertTrue(level.canSeeSky(absolute.above()) && level.isDay() && !level.isRaining() && !level.isThundering(),
                        "The independent loaded fixture starts under actual clear daylight and an open sky column");
            } catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }
        SolarCrystallizationBlockEntity machine() { return org.astratech.gametest.TestStackData.getBlockEntity(h, POS); }
        SolarEvaporationLedger ledger() { return SolarEvaporationLedger.get(level); }
        void emptyLedger() { level.getDataStorage().set(LEDGER_ID, new SolarEvaporationLedger()); }
        void ledgerCapacity(CompoundTag state) {
            level.getDataStorage().set(LEDGER_ID, SolarEvaporationLedger.load(state));
        }
        void sun() { level.setDayTime(6_000); level.setWeatherParameters(100_000, 0, false, false); level.setRainLevel(0); level.setThunderLevel(0); level.updateSkyBrightness(); }
        void night() { sun(); level.setDayTime(18_000); level.updateSkyBrightness(); }
        void rain() { sun(); level.setWeatherParameters(0, 100_000, true, false); level.setRainLevel(1); level.updateSkyBrightness(); }
        void thunder() { sun(); level.setWeatherParameters(0, 100_000, true, true); level.setRainLevel(1); level.setThunderLevel(1); level.updateSkyBrightness(); }
        void roof(BlockState state) { h.setBlock(POS.above(2), state); }
        void openSky() { h.setBlock(POS.above(2), Blocks.AIR); }
        @Override public void close() {
            h.setBlock(POS, Blocks.AIR);
            for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(POS)).inflate(1))) entity.discard();
            h.setBlock(POS.above(2), Blocks.AIR);
            sky.forEach(level::setBlockAndUpdate);
            level.getDataStorage().set(LEDGER_ID, originalLedger);
            level.setDayTime(dayTime);
            data.setClearWeatherTime(clearTime); data.setRainTime(rainTime); data.setThunderTime(thunderTime);
            data.setRaining(raining); data.setThundering(thundering);
            level.rainLevel = rainLevel; level.oRainLevel = oldRainLevel;
            level.thunderLevel = thunderLevel; level.oThunderLevel = oldThunderLevel;
            level.updateSkyBrightness();
        }
    }
}
