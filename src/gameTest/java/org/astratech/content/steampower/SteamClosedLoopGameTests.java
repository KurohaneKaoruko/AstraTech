package org.astratech.content.steampower;

import java.util.HashMap;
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
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

import static org.astratech.content.steampower.SteamEngineBlockEntity.*;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamClosedLoopGameTests {
    private static final BlockPos ENGINE = new BlockPos(2, 2, 3);
    private static final long DOSE = SteamEngineProcess.WATER_PER_CHARGE;
    private static final long HEAT = SteamEngineProcess.CHEMICAL_HEAT_PER_WORK_MJ * SteamEngineProcess.WORK_PER_CHARGE;
    private static final long SHAFT = SteamEngineProcess.SHAFT_PER_WORK_MJ * SteamEngineProcess.WORK_PER_CHARGE;

    private static MaterialLedger water(long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, mass), mass);
    }

    private static SteamEngineBlockEntity install(GameTestHelper h, MaterialLedger feed) {
        h.setBlock(ENGINE.below(), Blocks.STONE);
        h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState().setValue(SteamEngineBlock.FACING, Direction.EAST));
        org.astratech.gametest.TestStackData.buildSteamBoiler(h, ENGINE, Direction.EAST);
        SteamEngineBlockEntity engine = TestStackData.getBlockEntity(h, ENGINE);
        h.assertTrue(!engine.autoReturn() && engine.items().insertItem(FUEL, new ItemStack(Items.CHARCOAL), false).isEmpty()
                && engine.items().insertItem(WATER, ImpurityMaterials.create(feed), false).isEmpty(), "First load defaults to manual return");
        return engine;
    }

    private static NativePowerBlockEntity connect(GameTestHelper h) {
        h.setBlock(ENGINE.east(), NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        h.setBlock(ENGINE.east(2), NativePowerContent.POWER_BUFFER.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        return TestStackData.getBlockEntity(h, ENGINE.east(2));
    }

    private static SteamEngineBlockEntity reload(GameTestHelper h, SteamEngineBlockEntity old) {
        var lease = old.items();
        var next = (SteamEngineBlockEntity) BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), old.saveWithFullMetadata());
        h.assertTrue(next != null && !next.quarantined() && state(next).equals(state(old)), "Canonical water and valve state survive reload");
        h.getLevel().removeBlockEntity(old.getBlockPos());
        h.getLevel().setBlockEntity(next);
        h.assertTrue(!old.operational() && next.operational() && lease.getStackInSlot(FUEL).isEmpty()
                && lease.extractItem(ASH, 1, false).isEmpty() && lease.extractItem(CONDENSATE, 1, false).isEmpty(), "Retire old ports");
        return next;
    }

    private static CompoundTag state(SteamEngineBlockEntity engine) {
        return engine.saveWithoutMetadata().getCompound(STATE_KEY);
    }

    private static ItemStack stack(SteamEngineBlockEntity engine, int slot) { return engine.items().getStackInSlot(slot); }

    private static void lever(GameTestHelper h, boolean sneak) {
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var pos = h.absolutePos(ENGINE);
            player.setPos(pos.getX() + .5, pos.getY() + .1, pos.getZ() + 2);
            player.setShiftKeyDown(sneak);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEVER));
            var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0, .5), Direction.SOUTH, pos, false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction()
                    && ItemStack.matches(player.getMainHandItem(), new ItemStack(Items.LEVER)) && h.getLevel().isEmptyBlock(pos.south()) && h.getLevel().getBlockState(pos.west()).is(org.astratech.registry.MaterialBlocks.STEEL_STRUCTURE_BLOCK.get()),
                    "The server block-use path must select the valve without placing or consuming the lever");
        }
    }

    @GameTest(template = "empty", timeoutTicks = 30)
    public static void valveToggleOnLegacyHeatingIsOncePerTickEvenThroughReload(GameTestHelper h) {
        var initial = install(h, water(DOSE));
        initial.processTick();
        var before = state(initial);
        var old = reload(h, initial);
        h.assertTrue(!before.contains("ReturnValve") && !old.autoReturn() && old.progress() == 1, "A manual-only reservation still loads");
        lever(h, true);
        var once = state(old);
        var unchanged = once.copy();
        unchanged.remove("ReturnValve");
        h.assertTrue(old.autoReturn() && unchanged.equals(before), "Opening the valve changes no heating, material or energy state");
        var edited = old.saveWithFullMetadata();
        edited.getCompound(STATE_KEY).getCompound("ReturnValve").putByte("Enabled", (byte) 2);
        var invalid = (SteamEngineBlockEntity) BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), edited);
        h.assertTrue(invalid != null && invalid.quarantined() && state(invalid).equals(edited.getCompound(STATE_KEY)),
                "A malformed switch preserves its raw data in quarantine");
        var current = reload(h, old);
        lever(h, true);
        current.processTick();
        h.assertTrue(current.autoReturn() && state(current).equals(once), "Repeated control and heating requests cannot advance twice");
        h.runAfterDelay(2, () -> {
            lever(h, true);
            var off = reload(h, current);
            h.assertTrue(!off.autoReturn() && off.progress() > 1 && off.chemicalHeatMilliJoules() == 0
                    && state(off).getCompound("HeatingSnapshot").equals(before.getCompound("HeatingSnapshot")),
                    "Closing the valve leaves the original unpaid reservation active");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void threeAutomaticChargesReuseBothMeasuredLotsAndBlockOnAsh(GameTestHelper h) {
        var samples = water(3_600_001L).plus(water(3_599_999L));
        var engine = install(h, samples);
        var buffer = connect(h);
        lever(h, true);
        runCharge(h, engine, buffer, samples, 1);
    }

    private static void runCharge(GameTestHelper h, SteamEngineBlockEntity engine, NativePowerBlockEntity buffer,
                                  MaterialLedger samples, int number) {
        var plan = SteamEngineProcess.prepare(stack(engine, FUEL), stack(engine, WATER));
        h.assertTrue(plan != null && plan.internalWater().equals(samples) && plan.waterRemainder().isEmpty(), "Whole sampled feed");
        h.runAfterDelay(35, () -> {
            var current = reload(h, engine);
            h.assertTrue(current.autoReturn() && current.internalWaterLedger().equals(MaterialLedger.EMPTY) && current.storedWork() == 0
                    && current.items().extractItem(CONDENSATE, 1, true).isEmpty() && current.items().extractItem(CONDENSATE, 1, false).isEmpty()
                    && current.items().extractItem(WATER, 1, false).isEmpty() && SteamEngineProcess.readSteamWater(stack(current, WATER)).equals(samples)
                    && ItemStack.matches(stack(current, FUEL), plan.fuelRemainder()) && buffer.storedEnergy() == number * 48
                    && current.chemicalHeatMilliJoules() == number * HEAT && current.shaftWorkMilliJoules() == number * SHAFT
                    && current.rejectedHeatMilliJoules() == number * (HEAT - SHAFT)
                    && current.importedAirLedger().equals(plan.importedAir().times(number)), "Paid strokes and exact automatic return " + number);
            var outlet = current.items();
            h.assertTrue(ItemStack.matches(outlet.extractItem(FLUE, 1, true), plan.flue())
                    && ItemStack.matches(outlet.extractItem(FLUE, 1, false), plan.flue()) && outlet.extractItem(FLUE, 1, false).isEmpty()
                    && ItemStack.matches(outlet.extractItem(ASH, 1, true), plan.ash()), "Recover flue once and leave ash in place");
            var held = state(current);
            Runnable removeAsh = () -> {
                h.assertTrue(state(current).equals(held) && ItemStack.matches(outlet.extractItem(ASH, 1, false), plan.ash())
                        && outlet.extractItem(ASH, 1, false).isEmpty(), "Ash alone blocks further combustion until collected");
                if (number == 3) h.succeed();
                else runCharge(h, current, buffer, samples, number + 1);
            };
            if (number == 1) h.runAfterDelay(25, removeAsh);
            else removeAsh.run();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 90)
    public static void fullFeedLedgerKeepsOriginalCondensateAvailableForHandCollection(GameTestHelper h) {
        var engine = install(h, water(DOSE));
        lever(h, true);
        h.runAfterDelay(25, () -> {
            var lots = new HashMap<MaterialLot, Long>();
            for (long i = 1; i <= MaterialDefinitions.MAX_LEDGER_ENTRIES; i++) {
                lots.put(MaterialDefinitions.lot(MaterialCatalog.WATER, i * 9), i * 9);
            }
            var packed = ImpurityMaterials.create(MaterialLedger.of(lots));
            var original = SteamEngineProcess.condensate(engine.internalWaterLedger());
            h.assertTrue(engine.storedWork() == 4 && engine.items().insertItem(WATER, packed.copy(), true).isEmpty()
                    && stack(engine, WATER).isEmpty() && engine.items().insertItem(WATER, packed.copy(), false).isEmpty()
                    && SteamCondensateReturn.prepare(packed, original).isEmpty(), "Refill the cold side to its lot limit during expansion");
            var loaded = reload(h, engine);
            var buffer = connect(h);
            h.runAfterDelay(15, () -> {
                var current = reload(h, loaded);
                var full = state(current);
                lever(h, false);
                h.assertTrue(full.equals(state(current)) && current.autoReturn() && buffer.storedEnergy() == 48
                        && current.internalWaterLedger().equals(MaterialLedger.EMPTY) && ItemStack.matches(stack(current, WATER), packed)
                        && ItemStack.matches(stack(current, CONDENSATE), original), "An impossible merge neither loses water nor refunds steam");
                var fuel = stack(current, FUEL);
                var ash = stack(current, ASH);
                var flue = stack(current, FLUE);
                try (var group = new GameTestPlayers(h)) {
                    var player = group.create();
                    var pos = current.getBlockPos();
                    player.setPos(pos.getX() + .5, pos.getY() + .1, pos.getZ() + 2);
                    var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0, .5), Direction.SOUTH, pos, false);
                    h.assertTrue(player.getMainHandItem().isEmpty() && player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(),
                            InteractionHand.MAIN_HAND, hit).consumesAction(), "Collect the blocked batch by hand");
                    var items = player.getInventory().items;
                    h.assertTrue(items.stream().filter(stack -> ItemStack.matches(stack, original)).count() == 1
                            && items.stream().filter(stack -> ItemStack.matches(stack, ash)).count() == 1
                            && items.stream().filter(stack -> ItemStack.matches(stack, flue)).count() == 1
                            && ItemStack.matches(stack(current, FUEL), fuel) && ItemStack.matches(stack(current, WATER), packed)
                            && stack(current, CONDENSATE).isEmpty() && stack(current, FLUE).isEmpty() && stack(current, ASH).isEmpty(),
                            "All three products go to the player once while the original feed remains untouched");
                }
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 175)
    public static void hotIdleChargeReturnsIntoOneMicrogramTailUnderSignalAndDismantlesOnce(GameTestHelper h) {
        var engine = install(h, water(DOSE + 1));
        h.runAfterDelay(25, () -> {
            h.setBlock(ENGINE.north(), Blocks.REDSTONE_BLOCK);
            var tail = SteamEngineProcess.readSteamWater(stack(engine, WATER));
            var steam = engine.internalWaterLedger();
            lever(h, true);
            var hot = reload(h, engine);
            h.assertTrue(hot.autoReturn() && hot.storedWork() == 4 && hot.internalWaterLedger().equals(steam)
                    && steam.totalMicrograms() == DOSE && tail.totalMicrograms() == 1 && stack(hot, CONDENSATE).isEmpty(),
                    "Switching while hot does not release the internal reserve");
            h.runAfterDelay(SteamEngineProcess.MAX_HOT_TICKS + 2, () -> {
                hot.processTick();
                hot.processTick();
                h.assertTrue(hot.autoReturn() && hot.rejectedHeatMilliJoules() == HEAT && hot.chemicalHeatMilliJoules() == HEAT
                        && hot.shaftWorkMilliJoules() == 0 && hot.storedWork() == 0 && hot.internalWaterLedger().equals(MaterialLedger.EMPTY)
                        && SteamEngineProcess.readSteamWater(stack(hot, WATER)).equals(tail.plus(steam)) && stack(hot, CONDENSATE).isEmpty()
                        && SteamEngineProcess.isAsh(stack(hot, ASH)) && SteamEngineProcess.isFlue(stack(hot, FLUE)),
                        "Idle steam releases heat once and rejoins the measured tail despite redstone");
                var lease = hot.items();
                var saved = state(hot);
                var pos = hot.getBlockPos();
                h.assertTrue(h.getLevel().destroyBlock(pos, true), "Dismantle the closed-loop engine");
                hot.recoverOnRemoval();
                var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.7));
                h.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(LowPressureSteamEngineContent.ENGINE_ITEM.get())
                        && drops.get(0).getItem().getCount() == 1 && TestStackData.blockEntityData(drops.get(0).getItem()).getCompound(STATE_KEY).equals(saved)
                        && lease.getStackInSlot(WATER).isEmpty() && lease.extractItem(ASH, 1, false).isEmpty(),
                        "Only the packed machine retains its valve position, both water lots, ash, flue and heat accounting");
                h.succeed();
            });
        });
    }
}
