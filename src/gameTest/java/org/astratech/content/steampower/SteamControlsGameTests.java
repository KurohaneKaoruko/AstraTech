package org.astratech.content.steampower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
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

import static org.astratech.content.steampower.SteamEngineBlockEntity.*;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamControlsGameTests {
    private static final BlockPos ENGINE = new BlockPos(2, 2, 3);
    private static final BlockPos SIGNAL = ENGINE.north();
    private static final long DOSE = SteamEngineProcess.WATER_PER_CHARGE;
    private static final long HEAT = SteamEngineProcess.CHEMICAL_HEAT_PER_WORK_MJ * SteamEngineProcess.WORK_PER_CHARGE;
    private static final long SHAFT = SteamEngineProcess.SHAFT_PER_WORK_MJ * SteamEngineProcess.WORK_PER_CHARGE;

    private static SteamEngineBlockEntity install(GameTestHelper h, long waterMass) {
        h.setBlock(ENGINE.below(), Blocks.STONE);
        h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState().setValue(SteamEngineBlock.FACING, Direction.EAST));
        org.astratech.gametest.TestStackData.buildSteamBoiler(h, ENGINE, Direction.EAST);
        SteamEngineBlockEntity engine = TestStackData.getBlockEntity(h, ENGINE);
        var water = MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, waterMass), waterMass);
        h.assertTrue(engine.items().insertItem(FUEL, new ItemStack(Items.CHARCOAL), false).isEmpty()
                && engine.items().insertItem(WATER, ImpurityMaterials.create(water), false).isEmpty(), "Load real boiler inputs");
        return engine;
    }

    private static NativePowerBlockEntity connect(GameTestHelper h) {
        h.setBlock(ENGINE.east(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        h.setBlock(ENGINE.east(2), NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        h.setBlock(ENGINE.east(3), NativePowerContent.POWER_BUFFER.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        return TestStackData.getBlockEntity(h, ENGINE.east(3));
    }

    private static SteamEngineBlockEntity reload(GameTestHelper h, SteamEngineBlockEntity old) {
        var saved = old.saveWithFullMetadata();
        var next = (SteamEngineBlockEntity) BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        h.assertTrue(next != null && !next.quarantined(), "Reload the registered engine type and its actual state");
        h.getLevel().removeBlockEntity(old.getBlockPos());
        h.getLevel().setBlockEntity(next);
        h.assertTrue(!old.operational() && next.operational(), "Only the replacement engine is live");
        return next;
    }

    private static CompoundTag state(SteamEngineBlockEntity engine) {
        return engine.saveWithoutMetadata().getCompound(STATE_KEY);
    }

    private static ItemStack stack(SteamEngineBlockEntity engine, int slot) { return engine.items().getStackInSlot(slot); }

    private static void lever(GameTestHelper h, SteamEngineBlockEntity engine) {
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var pos = engine.getBlockPos();
            player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + 2.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LEVER));
            engine.interact(player, player.getMainHandItem());
            var once = state(engine);
            engine.interact(player, player.getMainHandItem());
            h.assertTrue(ItemStack.matches(player.getMainHandItem(), new ItemStack(Items.LEVER)) && once.equals(state(engine)),
                    "The lever remains in hand and a repeated interaction cannot return the same water twice");
        }
    }

    @GameTest(template = "empty", timeoutTicks = 110)
    public static void redstoneHoldsUnpaidSteamReservationButAllowsPaidShaftOutput(GameTestHelper h) {
        var original = install(h, DOSE);
        h.runAfterDelay(6, () -> {
            int progress = original.progress();
            var before = state(original);
            h.assertTrue(progress > 0 && progress < SteamEngineProcess.HEATING_TICKS && !before.getCompound("HeatingSnapshot").isEmpty(),
                    "Start with a real unpaid reservation");
            h.setBlock(SIGNAL, Blocks.REDSTONE_BLOCK);
            h.assertTrue(h.getLevel().hasNeighborSignal(original.getBlockPos()), "Signal reaches the boiler");
            var stale = original.items();
            var paused = reload(h, original);
            h.runAfterDelay(28, () -> {
                paused.processTick();
                var held = state(paused);
                h.assertTrue(paused.progress() == progress && held.getCompound("HeatingSnapshot").equals(before.getCompound("HeatingSnapshot"))
                        && held.getCompound("Inventory").equals(before.getCompound("Inventory")) && paused.storedWork() == 0
                        && paused.chemicalHeatMilliJoules() == 0 && paused.importedAirLedger().equals(MaterialLedger.EMPTY)
                        && stale.getStackInSlot(WATER).isEmpty(), "A full heating interval under signal costs no fuel or air and retains every tick");
                h.setBlock(SIGNAL, Blocks.AIR);
                paused.processTick();
                paused.processTick();
                h.assertTrue(paused.progress() == progress + 1, "Signal removal resumes immediately and at most once per tick");
                h.runAfterDelay(SteamEngineProcess.HEATING_TICKS - progress + 1, () -> {
                    h.assertTrue(paused.storedWork() == 4 && paused.chemicalHeatMilliJoules() == HEAT
                            && paused.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge()),
                            "Only the missing heating ticks are needed to pay the reserved batch");
                    h.setBlock(SIGNAL, Blocks.REDSTONE_BLOCK);
                    var paid = reload(h, paused);
                    var buffer = connect(h);
                    h.runAfterDelay(16, () -> {
                        h.assertTrue(buffer.storedEnergy() == 48 && paid.storedWork() == 0 && paid.shaftWorkMilliJoules() == SHAFT
                                && paid.rejectedHeatMilliJoules() + SHAFT == HEAT && SteamEngineProcess.isCondensate(stack(paid, CONDENSATE)),
                                "Redstone cannot freeze or refund a paid charge driving a real shaft, generator and buffer");
                        h.succeed();
                    });
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 210)
    public static void paidIdleSteamExpiresUnderSignalThenLeverReturnsOnlyWaterAndDismantlesOnce(GameTestHelper h) {
        var old = install(h, DOSE + 1);
        h.runAfterDelay(25, () -> {
            h.assertTrue(old.storedWork() == 4 && old.internalWaterLedger().totalMicrograms() == DOSE, "Actual idle charge");
            h.setBlock(SIGNAL, Blocks.REDSTONE_BLOCK);
            var before = state(old);
            lever(h, old);
            h.assertTrue(before.equals(state(old)), "Cannot pump still-hot water from the steam reserve");
            h.runAfterDelay(SteamEngineProcess.MAX_HOT_TICKS + 2, () -> {
                var stale = old.items();
                var current = reload(h, old);
                var tail = SteamEngineProcess.readSteamWater(stack(current, WATER));
                var dose = SteamEngineProcess.readSteamWater(stack(current, CONDENSATE));
                h.assertTrue(tail.totalMicrograms() == 1 && dose.totalMicrograms() == DOSE && current.storedWork() == 0
                        && current.internalWaterLedger().equals(MaterialLedger.EMPTY) && current.rejectedHeatMilliJoules() == HEAT
                        && current.shaftWorkMilliJoules() == 0, "No offline work or indefinite steam storage under signal");
                var fuel = stack(current, FUEL);
                var ash = stack(current, ASH);
                var flue = stack(current, FLUE);
                var full = state(current);
                var extra = stack(current, CONDENSATE);
                h.assertTrue(ItemStack.matches(current.items().insertItem(WATER, extra, false), extra)
                        && stale.extractItem(CONDENSATE, 1, false).isEmpty(), "Full feed rejects ordinary insertion and stale capability cannot extract water");
                lever(h, old);
                h.assertTrue(full.equals(state(current)), "Detached engine cannot operate the new inventory");
                lever(h, current);
                h.assertTrue(stack(current, CONDENSATE).isEmpty() && SteamEngineProcess.readSteamWater(stack(current, WATER)).equals(tail.plus(dose))
                        && ItemStack.matches(fuel, stack(current, FUEL)) && ItemStack.matches(ash, stack(current, ASH))
                        && ItemStack.matches(flue, stack(current, FLUE)) && SteamEngineProcess.isAsh(ash) && SteamEngineProcess.isFlue(flue),
                        "Lever returns all measured water without collecting the combustion products");
                h.setBlock(SIGNAL, Blocks.AIR);
                h.runAfterDelay(25, () -> {
                    h.assertTrue(current.progress() == 0 && current.chemicalHeatMilliJoules() == HEAT && ItemStack.matches(fuel, stack(current, FUEL)),
                            "Uncollected flue and ash still block a second heat after return");
                    var saved = state(current);
                    var lease = current.items();
                    var pos = current.getBlockPos();
                    h.assertTrue(h.getLevel().destroyBlock(pos, true), "Dismantle the actual boiler");
                    current.recoverOnRemoval();
                    var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.7));
                    h.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(LowPressureSteamEngineContent.ENGINE_ITEM.get())
                            && lease.extractItem(FLUE, 1, false).isEmpty(), "No loose water, duplicate body or stale product extraction");
                    var body = drops.get(0).getItem().copy();
                    drops.get(0).discard();
                    h.assertTrue(body.getCount() == 1 && TestStackData.blockEntityData(body).getCompound(STATE_KEY).equals(saved),
                            "One physical engine retains the exact returned water, residue, heat and air history");
                    try (var group = new GameTestPlayers(h)) {
                        var player = group.create();
                        var support = pos.below();
                        player.setPos(pos.getX() - 2, pos.getY() + .1, pos.getZ() + .5);
                        player.setYRot(-90);
                        player.setItemInHand(InteractionHand.MAIN_HAND, body);
                        var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
                        h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit))
                                .consumesAction() && body.isEmpty(), "Replacing the engine consumes the body once");
                    }
                    SteamEngineBlockEntity placed = TestStackData.getBlockEntity(h, ENGINE);
                    h.assertTrue(!placed.quarantined() && state(placed).equals(saved), "Replacement preserves the entire closed cycle");
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void leverReturnsEmptyFeedAndSecondChargePaysFuelAgain(GameTestHelper h) {
        var engine = install(h, DOSE);
        var buffer = connect(h);
        h.runAfterDelay(35, () -> {
            var first = stack(engine, CONDENSATE);
            var fuel = stack(engine, FUEL);
            h.assertTrue(buffer.storedEnergy() == 48 && stack(engine, WATER).isEmpty() && SteamEngineProcess.isCondensate(first),
                    "A single dose fully leaves the feed before its first return");
            lever(h, engine);
            var returned = reload(h, engine);
            h.assertTrue(stack(returned, CONDENSATE).isEmpty() && ItemStack.matches(first, stack(returned, WATER))
                    && ItemStack.matches(fuel, stack(returned, FUEL)) && returned.storedWork() == 0,
                    "An empty feed receives the original batch, with no fuel refund or new mechanical work");
            var plan = SteamEngineProcess.prepare(fuel, first);
            h.assertTrue(plan != null && SteamEngineProcess.isFlue(returned.items().extractItem(FLUE, 1, false))
                    && SteamEngineProcess.isAsh(returned.items().extractItem(ASH, 1, false)), "Collect both independent outlets to resume");
            h.runAfterDelay(35, () -> {
                h.assertTrue(buffer.storedEnergy() == 96 && returned.shaftWorkMilliJoules() == 2 * SHAFT
                        && returned.chemicalHeatMilliJoules() == 2 * HEAT && returned.importedAirLedger().equals(plan.importedAir().times(2))
                        && ItemStack.matches(stack(returned, FUEL), plan.fuelRemainder()) && ItemStack.matches(stack(returned, CONDENSATE), first)
                        && stack(returned, WATER).isEmpty(), "Two paid heats deliver 96 FE using the same single water dose");
                h.succeed();
            });
        });
    }
}
