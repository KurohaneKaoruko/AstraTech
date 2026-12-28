package org.astratech.content.steampower;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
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
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.ModContent;

import static org.astratech.content.steampower.SteamEngineBlockEntity.*;

/** A real downward Forge port, vanilla hopper and chest. No injected FE, work or simulated world clock. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamExhaustGameTests {
    private static final BlockPos ENGINE = new BlockPos(2, 1, 2), CAP = ENGINE.above(2), WALL = ENGINE.above().south();
    private static final BlockPos GENERATOR = ENGINE.east(), BUFFER = ENGINE.east(2), STOP = ENGINE.north();
    private static final BlockPos HOPPER = ENGINE.below(), CHEST = HOPPER.south(), LOCK = HOPPER.north();
    private static final long HEAT = 66_124_800L, SHAFT = 560_000L, FUEL_MASS = 2_176_000L;

    private static MaterialLedger water(long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, mass), mass);
    }

    private static MaterialLedger packet(ItemStack stack) {
        return stack.isEmpty() ? MaterialLedger.EMPTY : MaterialStackPacking.readCanonicalStack(stack);
    }

    private static CompoundTag state(SteamEngineBlockEntity engine) {
        return engine.saveWithoutMetadata().getCompound(STATE_KEY);
    }

    /** Reference individual charge products from real complementary splits, never count * default ash. */
    private static final class Run {
        final GameTestHelper h;
        final MaterialLedger feed = water(3_600_001L).plus(water(3_599_999L));
        final List<MaterialLedger> fuel = new ArrayList<>(), smoke = new ArrayList<>(), dust = new ArrayList<>();
        final NativePowerBlockEntity buffer;
        SteamEngineBlockEntity engine;
        HopperBlockEntity hopper;
        ChestBlockEntity chest;

        Run(GameTestHelper h, int charges, boolean transport) {
            this.h = h;
            var raw = MaterialStackPacking.readCanonicalStack(new ItemStack(Items.CHARCOAL));
            fuel.add(raw.partition(FUEL_MASS * charges).portion());
            var measured = ImpurityMaterials.create(feed);
            for (int n = 0; n < charges; n++) {
                var plan = SteamEngineProcess.prepare(ImpurityMaterials.create(fuel.get(n)), measured);
                h.assertTrue(plan != null && plan.internalWater().equals(feed) && plan.waterRemainder().isEmpty(),
                        "The measured stock must fund charge " + (n + 1));
                smoke.add(packet(plan.flue()));
                dust.add(packet(plan.ash()));
                fuel.add(packet(plan.fuelRemainder()));
            }
            h.assertTrue(fuel.get(charges).equals(MaterialLedger.EMPTY) && feed.amountsMicrograms().size() == 2,
                    "A finite fuel budget and two measured water lots");
            if (transport) {
                h.setBlock(CHEST, Blocks.CHEST);
                h.setBlock(HOPPER, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.SOUTH));
                chest = TestStackData.getBlockEntity(h, CHEST);
                hopper = TestStackData.getBlockEntity(h, HOPPER);
            } else h.setBlock(HOPPER, Blocks.STONE);
            h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState().setValue(SteamEngineBlock.FACING, Direction.EAST));
            org.astratech.gametest.TestStackData.buildSteamBoiler(h, ENGINE, Direction.EAST);
            h.setBlock(GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            h.setBlock(BUFFER, NativePowerContent.POWER_BUFFER.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
            engine = TestStackData.getBlockEntity(h, ENGINE);
            buffer = TestStackData.getBlockEntity(h, BUFFER);
            for (Direction d : Direction.Plane.HORIZONTAL) h.setBlock(ENGINE.above().relative(d), ModContent.KILN_BRICKS.get());
            h.setBlock(CAP, ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(CAP.above(), Blocks.AIR);
            interact(true, true);
            var port = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, engine.getBlockPos(), Direction.DOWN);
            h.assertTrue(engine.autoReturn() && engine.exhaustHood()
                    && engine.exhaustCharges() == 0 && buffer.storedEnergy() == 0
                    && port != null && port.insertItem(FUEL, ImpurityMaterials.create(fuel.get(0)), false).isEmpty()
                    && port.insertItem(WATER, measured, false).isEmpty() && port.extractItem(FUEL, 1, false).isEmpty()
                    && port.extractItem(WATER, 1, true).isEmpty(), "Enable closed return and feed the inspected chamber");
        }

        List<ItemStack> interact(boolean lever, boolean sneak) {
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                var pos = engine.getBlockPos();
                player.setPos(pos.getX() - 2, pos.getY() + .1, pos.getZ() + .5);
                player.setShiftKeyDown(sneak);
                if (lever) player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEVER));
                var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(-.5, 0, 0), Direction.WEST, pos, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                        .consumesAction() && (!lever || ItemStack.matches(player.getMainHandItem(), new ItemStack(Items.LEVER))),
                        "Use the actual side control and retain the lever");
                return player.getInventory().items.stream().filter(s -> !s.isEmpty()).map(ItemStack::copy).toList();
            }
        }

        void reload() {
            var old = engine;
            var stale = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, old.getBlockPos(), Direction.DOWN);
            var saved = state(old);
            engine = (SteamEngineBlockEntity) BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), old.saveWithFullMetadata());
            h.assertTrue(engine != null && !engine.quarantined() && state(engine).equals(saved), "Collector state decodes exactly");
            h.getLevel().removeBlockEntity(old.getBlockPos());
            h.getLevel().setBlockEntity(engine);
            h.assertTrue(!old.operational() && engine.operational() && engine.autoReturn() && stale != null
                    && stale.extractItem(FLUE, 1, true).isEmpty() && stale.extractItem(ASH, 1, false).isEmpty()
                    && stale.getStackInSlot(WATER).isEmpty() && state(engine).equals(saved), "Retire all old outlet leases and keep the paid batch");
        }

        void rejectBrokenCount(int claimed) {
            var altered = engine.saveWithFullMetadata();
            var body = altered.getCompound(STATE_KEY);
            if (claimed == 0) body.remove("Exhaust");
            else body.getCompound("Exhaust").putInt("Charges", claimed);
            var expected = body.copy();
            var invalid = (SteamEngineBlockEntity) BlockEntity.loadStatic(engine.getBlockPos(), engine.getBlockState(), altered);
            h.assertTrue(invalid != null && invalid.quarantined() && state(invalid).equals(expected)
                    && invalid.items().extractItem(FLUE, 1, false).isEmpty() && invalid.items().extractItem(ASH, 1, false).isEmpty(),
                    "Preserve a mismatched collector count without making either product claimable, count=" + claimed);
        }

        ItemStack slot(int i) { return engine.items().getStackInSlot(i); }

        MaterialLedger sum(List<MaterialLedger> source, int start, int end) {
            var result = MaterialLedger.EMPTY;
            for (int i = start; i < end; i++) result = result.plus(source.get(i));
            return result;
        }

        void pending(int count, boolean canDrain) {
            var before = state(engine);
            h.assertTrue(engine.exhaustCharges() == count && packet(slot(FLUE)).equals(sum(smoke, 0, count))
                    && packet(slot(ASH)).equals(sum(dust, 0, count)), "Preserve both actual source lots for " + count + " pending charges");
            for (int outlet : new int[] {FLUE, ASH}) {
                var preview = engine.items().extractItem(outlet, 1, true);
                h.assertTrue(canDrain ? ItemStack.matches(preview, slot(outlet))
                        : preview.isEmpty() && engine.items().extractItem(outlet, 1, false).isEmpty(), "Drain eligibility for outlet " + outlet);
            }
            h.assertTrue(state(engine).equals(before), "Previews and rejected extraction are side-effect free");
        }

        void settled(int count) {
            var air = engine.importedAirLedger();
            NativePowerBlockEntity generator = TestStackData.getBlockEntity(h, GENERATOR);
            h.assertTrue(engine.operational() && engine.storedWork() == 0 && engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                    && packet(slot(WATER)).equals(feed) && slot(CONDENSATE).isEmpty() && packet(slot(FUEL)).equals(fuel.get(count))
                    && air.equals(SteamEngineProcess.importedAirPerCharge().times(count)) && air.totalMicrograms() == 23_072_000L * count
                    && engine.chemicalHeatMilliJoules() == count * HEAT && engine.shaftWorkMilliJoules() == count * SHAFT
                    && engine.rejectedHeatMilliJoules() == count * (HEAT - SHAFT) && generator.storedWork() == 0
                    && generator.storedEnergy() == 0 && buffer.storedEnergy() == count * 48,
                    "Expected " + count + " settled charges, got heat=" + engine.chemicalHeatMilliJoules()
                            + ", shaft=" + engine.shaftWorkMilliJoules() + ", FE=" + buffer.storedEnergy());
        }

        void shipped(int count) {
            settled(count);
            var expected = new ArrayList<>(List.of(sum(smoke, 0, 32), sum(dust, 0, 32), sum(smoke, 32, count), sum(dust, 32, count)));
            h.assertTrue(expected.get(0).totalMicrograms() == 802_816_000L && expected.get(1).totalMicrograms() == 5_120_000L
                    && expected.get(1).amountsMicrograms().size() > 1, "The first batch contains actual distinct silica lots");
            var contents = MaterialLedger.EMPTY;
            for (int i = 0; i < chest.getContainerSize(); i++) {
                var item = chest.getItem(i);
                if (item.isEmpty()) continue;
                var ledger = packet(item);
                h.assertTrue(item.getCount() == 1 && expected.remove(ledger), "Exactly one expected gas or ash packet per chest slot");
                contents = contents.plus(ledger);
            }
            h.assertTrue(expected.isEmpty() && hopper.isEmpty() && slot(ASH).isEmpty() && slot(FLUE).isEmpty()
                    && engine.exhaustCharges() == 0 && engine.progress() == 0 && slot(FUEL).isEmpty()
                    && fuel.get(0).plus(feed).plus(engine.importedAirLedger()).elementalComposition()
                    .equals(contents.plus(packet(slot(WATER))).elementalComposition()),
                    "The real chest contains one pair of full batches and one pair of tails. Only boiler feed water remains");
        }
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 1280)
    public static void liveHopperShipsThirtyTwoAndEightWithoutSiphoningFeedOrWater(GameTestHelper h) {
        var r = new Run(h, 40, true);
        h.runAfterDelay(558, () -> {
            r.settled(22);
            r.pending(22, false);
            h.assertTrue(r.hopper.isEmpty() && r.chest.isEmpty(), "The live bottom hopper leaves the partial collector sealed");
        });
        h.runAfterDelay(1150, () -> {
            r.shipped(40);
            h.assertTrue(r.buffer.storedEnergy() == 1_920 && r.engine.importedAirLedger().totalMicrograms() == 922_880_000L,
                    "Forty actual charges supply one cold electrolysis budget, including the automatic eight-charge tail");
            h.succeed();
        });
    }

    private static void fill(Container container) {
        for (int i = 0; i < container.getContainerSize(); i++) container.setItem(i, new ItemStack(Items.STONE, 64));
        container.setChanged();
    }

    private static void free(GameTestHelper h, Container container, int first) {
        for (int i = first; i < container.getContainerSize(); i++) {
            var filler = container.removeItem(i, 64);
            h.assertTrue(filler.is(Items.STONE) && filler.getCount() == 64, "Only the known capacity fixture may leave slot " + i);
        }
        container.setChanged();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 1150)
    public static void fullHopperAndOneVacancyCannotSpendTheThirtyThirdChargeTwice(GameTestHelper h) {
        var r = new Run(h, 33, true);
        fill(r.hopper);
        fill(r.chest);
        h.runAfterDelay(782, () -> {
            r.settled(31);
            r.pending(31, false);
            for (int claimed : new int[] {0, 30, 32, 33}) r.rejectBrokenCount(claimed);
            r.reload();
            r.pending(31, false);
        });
        h.runAfterDelay(845, () -> {
            r.settled(32);
            r.pending(32, true);
            h.assertTrue(r.engine.progress() == 0, "No new reservation while both outlets are full");
            r.reload();
            h.setBlock(LOCK, Blocks.REDSTONE_BLOCK);
            h.assertTrue(!h.getBlockState(HOPPER).getValue(HopperBlock.ENABLED)
                    && !h.getLevel().hasNeighborSignal(r.engine.getBlockPos()), "Only the hopper is locked");
            var filler = r.hopper.removeItem(0, 64);
            h.assertTrue(filler.is(Items.STONE) && filler.getCount() == 64, "Leave one real hopper slot available");
        });
        h.runAfterDelay(875, () -> {
            r.settled(32);
            r.pending(32, true);
            h.assertTrue(r.hopper.getItem(0).isEmpty(), "A powered hopper does not remove a packet");
            h.setBlock(LOCK, Blocks.AIR);
        });
        h.runAfterDelay(905, () -> {
            r.settled(32);
            h.assertTrue(r.slot(FLUE).isEmpty() && packet(r.hopper.getItem(0)).equals(r.sum(r.smoke, 0, 32))
                    && packet(r.slot(ASH)).equals(r.sum(r.dust, 0, 32)) && r.engine.progress() == 0 && r.engine.exhaustCharges() == 32,
                    "One free slot accepts the entire gas batch, never the second outlet or any fuel");
            r.reload();
            h.assertTrue(ItemStack.matches(r.slot(ASH), r.engine.items().extractItem(ASH, 1, true))
                    && r.engine.items().extractItem(FLUE, 1, false).isEmpty(), "After reload, only the ash remains available");
        });
        h.runAfterDelay(938, () -> {
            r.settled(32);
            h.assertTrue(r.engine.progress() == 0, "A lone ash packet prevents another payment indefinitely");
            free(h, r.hopper, 1);
            free(h, r.chest, 0);
        });
        h.runAfterDelay(1050, () -> {
            r.shipped(33);
            r.reload();
            r.shipped(33);
            h.succeed();
        });
    }

    private static void awaitStep(Run r, int remaining, java.util.function.BooleanSupplier ready, Runnable action) {
        if (ready.getAsBoolean()) { action.run(); return; }
        r.h.assertTrue(remaining > 0, "Missing live transition, pending=" + r.engine.exhaustCharges()
                + ", progress=" + r.engine.progress() + ", work=" + r.engine.storedWork());
        r.h.runAfterDelay(1, () -> awaitStep(r, remaining - 1, ready, action));
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 440)
    public static void blockedRoofMissingBrickAndRemovedHoodNeverDiscardASavedPartialLoad(GameTestHelper h) {
        var r = new Run(h, 8, false);
        h.setBlock(CAP.above(), Blocks.STONE);
        h.runAfterDelay(35, () -> {
            r.settled(0);
            h.assertTrue(r.engine.progress() == 0 && r.slot(ASH).isEmpty() && r.slot(FLUE).isEmpty(),
                    "A blocked outlet must be cleared before heating");
            h.setBlock(CAP.above(), Blocks.AIR);
            awaitStep(r, 90, () -> r.engine.exhaustCharges() == 2 && r.engine.progress() == 19, () -> {
                h.setBlock(STOP, Blocks.REDSTONE_BLOCK);
                r.settled(2);
                r.pending(2, false);
                r.reload();
                h.runAfterDelay(27, () -> testWallAndCap(r));
            });
        });
    }

    private static void testWallAndCap(Run r) {
        var h = r.h;
        r.settled(2);
        h.assertTrue(r.engine.progress() == 19, "Redstone holds the nineteenth unpaid tick across a reload");
        h.setBlock(WALL, Blocks.AIR);
        h.setBlock(STOP, Blocks.AIR);
        h.runAfterDelay(28, () -> {
            r.settled(2);
            r.pending(2, true);
            h.assertTrue(r.engine.progress() == 19, "A broken chamber cannot spend the reserved heat");
            h.setBlock(WALL, ModContent.KILN_BRICKS.get());
            h.setBlock(CAP, Blocks.AIR);
            r.reload();
            h.runAfterDelay(28, () -> {
                r.settled(2);
                r.pending(2, true);
                h.setBlock(CAP, ChemistryContent.LIME_KILN_GAS_HOOD.get());
                awaitStep(r, 40, () -> r.engine.exhaustCharges() == 3 && r.engine.internalWaterLedger().equals(MaterialLedger.EMPTY), () -> {
                    h.setBlock(STOP, Blocks.REDSTONE_BLOCK);
                    h.runAfterDelay(4, () -> handOffAndPack(r));
                });
            });
        });
    }

    private static void handOffAndPack(Run r) {
        var h = r.h;
        r.settled(3);
        r.pending(3, false);
        var flue = r.slot(FLUE);
        var ash = r.slot(ASH);
        var taken = r.interact(false, false);
        h.assertTrue(taken.size() == 2 && taken.stream().anyMatch(stack -> ItemStack.matches(stack, flue))
                && taken.stream().anyMatch(stack -> ItemStack.matches(stack, ash)) && r.slot(FLUE).isEmpty() && r.slot(ASH).isEmpty()
                && r.engine.exhaustCharges() == 0 && r.interact(false, false).isEmpty(), "Hand-collect the three-charge tail once");
        h.setBlock(STOP, Blocks.AIR);
        awaitStep(r, 68, () -> r.engine.exhaustCharges() == 2 && r.engine.internalWaterLedger().equals(MaterialLedger.EMPTY), () -> {
            h.setBlock(STOP, Blocks.REDSTONE_BLOCK);
            h.runAfterDelay(4, () -> {
                r.settled(5);
                h.assertTrue(packet(r.slot(FLUE)).equals(r.sum(r.smoke, 3, 5)) && packet(r.slot(ASH)).equals(r.sum(r.dust, 3, 5)),
                        "The next load contains only charges four and five");
                var saved = state(r.engine);
                var stale = r.engine.items();
                var pos = r.engine.getBlockPos();
                h.assertTrue(h.getLevel().destroyBlock(pos, true), "Dismantle the chamber engine");
                r.engine.recoverOnRemoval();
                var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.7));
                h.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(LowPressureSteamEngineContent.ENGINE_ITEM.get())
                        && drops.get(0).getItem().getCount() == 1
                        && TestStackData.blockEntityData(drops.get(0).getItem()).getCompound(STATE_KEY).equals(saved)
                        && stale.extractItem(ASH, 1, false).isEmpty() && stale.getStackInSlot(FLUE).isEmpty(),
                        "Only the machine body retains the charge history, two actual outlet packets and both remaining feeds");
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 245)
    public static void losingTheLoadAndFailingReturnReleasesAllThreePacketsWithoutAnotherPayment(GameTestHelper h) {
        var r = new Run(h, 3, false);
        awaitStep(r, 28, () -> r.engine.storedWork() == 4, () -> {
            h.setBlock(GENERATOR, Blocks.AIR);
            var lots = new HashMap<MaterialLot, Long>();
            for (long i = 1; i < MaterialDefinitions.MAX_LEDGER_ENTRIES; i++) {
                lots.put(MaterialDefinitions.lot(MaterialCatalog.WATER, 9 * i), 9 * i);
            }
            lots.put(MaterialDefinitions.lot(MaterialCatalog.WATER, 7_200_000L), 7_200_000L);
            var packed = ImpurityMaterials.create(MaterialLedger.of(lots));
            var original = SteamEngineProcess.condensate(r.engine.internalWaterLedger());
            h.assertTrue(lots.size() == MaterialDefinitions.MAX_LEDGER_ENTRIES && r.slot(WATER).isEmpty()
                    && packet(original).equals(r.feed) && SteamCondensateReturn.prepare(packed, original).isEmpty()
                    && r.engine.items().insertItem(WATER, packed.copy(), true).isEmpty() && r.slot(WATER).isEmpty()
                    && r.engine.items().insertItem(WATER, packed.copy(), false).isEmpty(), "Refill to the lot limit during expansion");
            r.reload();
            h.runAfterDelay(SteamEngineProcess.MAX_HOT_TICKS + 8, () -> {
                h.assertTrue(r.engine.storedWork() == 0 && r.engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                        && r.engine.chemicalHeatMilliJoules() == HEAT && r.engine.rejectedHeatMilliJoules() == HEAT
                        && r.engine.shaftWorkMilliJoules() == 0 && r.buffer.storedEnergy() == 0
                        && r.engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge())
                        && ItemStack.matches(r.slot(WATER), packed) && ItemStack.matches(r.slot(CONDENSATE), original)
                        && state(r.engine).getCompound("Exhaust").getBoolean("Drain"),
                        "Unclaimed work dissipates once while a failed return preserves both water batches");
                r.pending(1, true);
                var outlet = r.engine.items();
                h.assertTrue(ItemStack.matches(outlet.extractItem(CONDENSATE, 1, true), original)
                        && ItemStack.matches(outlet.extractItem(CONDENSATE, 1, false), original)
                        && outlet.extractItem(CONDENSATE, 1, false).isEmpty(), "Take only the separate condensate once");
                r.reload();
                h.setBlock(GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState()
                        .setValue(NativePowerBlock.FACING, Direction.EAST));
                h.runAfterDelay(32, () -> {
                    r.pending(1, true);
                    h.assertTrue(state(r.engine).getCompound("Exhaust").getBoolean("Drain") && r.engine.progress() == 0
                            && r.engine.chemicalHeatMilliJoules() == HEAT && r.buffer.storedEnergy() == 0,
                            "Restoring the load and removing condensate cannot strand the flue or recover expired work");
                    var expected = new ArrayList<>(List.of(r.fuel.get(1), packet(packed), r.smoke.get(0), r.dust.get(0)));
                    for (var recovered : r.interact(false, true)) h.assertTrue(expected.remove(packet(recovered)), "Return each exact lot once");
                    h.assertTrue(expected.isEmpty() && r.engine.exhaustCharges() == 0 && !state(r.engine).contains("Exhaust")
                            && r.interact(false, true).isEmpty(), "Full hand recovery clears the collection latch");
                    h.succeed();
                });
            });
        });
    }

    private static BlockPos offsetHood(GameTestHelper h, int rise, Direction turn) {
        for (int y = 1; y <= rise; y++) {
            BlockPos center = ENGINE.above(y);
            h.setBlock(center, Blocks.AIR);
            for (Direction side : Direction.Plane.HORIZONTAL) h.setBlock(center.relative(side), ModContent.KILN_BRICKS.get());
        }
        BlockPos top = ENGINE.above(rise);
        if (turn != null) {
            h.setBlock(top.above(), ModContent.KILN_BRICKS.get());
            top = top.relative(turn);
            h.setBlock(top, Blocks.AIR);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (side != turn.getOpposite()) h.setBlock(top.relative(side), ModContent.KILN_BRICKS.get());
            }
        }
        h.setBlock(top.above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        h.setBlock(top.above(2), Blocks.AIR);
        return top.above();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 280)
    public static void offsetCollectorResumesAcrossRebuildWithoutPayingTwice(GameTestHelper h) {
        var r = new Run(h, 4, false);
        for (int rise = 2; rise <= 4; rise++) {
            BlockPos straight = offsetHood(h, rise, null);
            h.assertTrue(r.engine.exhaustHood(), "Clear vertical shaft of height " + rise);
            h.setBlock(straight, Blocks.AIR);
            for (Direction turn : Direction.Plane.HORIZONTAL) {
                BlockPos cap = offsetHood(h, rise, turn);
                h.assertTrue(r.engine.exhaustHood(), "Offset collector, rise=" + rise + ", bend=" + turn);
                h.setBlock(ENGINE.above(rise + 1), Blocks.AIR);
                h.assertTrue(SteamExhaustBatch.inspect(h.getLevel(), r.engine.getBlockPos()) == SteamExhaustBatch.Chamber.BLOCKED,
                        "A missing elbow roof must pause heating instead of falling back to single-charge output");
                h.setBlock(ENGINE.above(rise + 1), ModContent.KILN_BRICKS.get());
                h.setBlock(cap.below(), Blocks.WATER);
                h.assertTrue(!r.engine.exhaustHood(), "A flooded bend is not an open path");
                h.setBlock(cap, Blocks.AIR);
                h.setBlock(cap.below(), ModContent.KILN_BRICKS.get());
            }
        }
        BlockPos cap = offsetHood(h, 4, Direction.SOUTH);
        awaitStep(r, 90, () -> r.engine.exhaustCharges() == 1 && r.engine.progress() == 19, () -> {
            BlockPos seal = cap.below().east();
            h.setBlock(seal, Blocks.AIR);
            r.reload();
            h.runAfterDelay(25, () -> {
                r.settled(1);
                r.pending(1, true);
                h.assertTrue(r.engine.progress() == 19 && !r.engine.exhaustHood(), "An unlined elbow must pause before payment");
                h.setBlock(seal, ModContent.KILN_BRICKS.get());
                h.setBlock(cap, Blocks.AIR);
                offsetHood(h, 4, Direction.WEST);
                awaitStep(r, 100, () -> r.engine.exhaustCharges() == 4 && r.engine.internalWaterLedger().equals(MaterialLedger.EMPTY), () -> {
                    r.settled(4);
                    r.pending(4, true);
                    h.succeed();
                });
            });
        });
    }
}
