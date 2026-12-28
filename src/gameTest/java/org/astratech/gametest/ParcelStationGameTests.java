package org.astratech.gametest;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.standardization.StandardizationBlock;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationBlockEntity.Mode;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.stockroom.PacketBundleItem;
import org.astratech.content.stockroom.PacketBundleRecipe;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.registry.MaterialItems;

@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ParcelStationGameTests {
    private static final String BATCH = "parcel_station";
    private static final BlockPos BENCH = new BlockPos(3, 2, 3), SHAFT = BENCH.west(), MOTOR = BENCH.west(2);
    private static final int HELD = 8, OUT = 9;
    private static final Direction FRONT = Direction.EAST, BACK = Direction.WEST;
    private static final int COST = 20;
    private static final long STEEL = 254_032_258_000L;

    private ParcelStationGameTests() { }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 430)
    public static void twoHopperFeedsSealSixtyFourAndReturnThePaidTail(GameTestHelper h) {
        var bench = place(h, Mode.BIND);
        var top = hopper(h, BENCH.above(), Direction.DOWN);
        var side = hopper(h, BENCH.south(), Direction.NORTH);
        var a = barrel(h, BENCH.above(2));
        var b = barrel(h, BENCH.south().above());
        var bottom = hopper(h, BENCH.below(), Direction.NORTH);
        var sink = barrel(h, BENCH.below().north());
        var stock = steel();
        for (Container c : List.<Container>of(top, side, a, b)) {
            for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, stock.copy());
        }
        insert(h, port(h), 0, stock);
        var motor = motor(h);
        h.assertTrue(top.getContainerSize() + side.getContainerSize() + a.getContainerSize() + b.getContainerSize() == 64,
                "Two actual hoppers and two barrels supply 64 packets in addition to the first packet");
        // Nothing touches this line after initial stocking and the six real FE deliveries.
        for (int i = 1; i <= 6; i++) h.runAfterDelay(i, () -> power(h, 220));
        h.runAfterDelay(118, () -> {
            int paid = (1320 - motor.storedEnergy()) / COST;
            h.assertTrue(paid >= 20 && paid <= 31 && sink.isEmpty() && bottom.isEmpty()
                    && motor.storedEnergy() + COST * paid == 1320,
                    "The physical input streams must feed one paid stroke per four ticks, without leaking partial output");
            verify(h, port(h).getStackInSlot(HELD), stock, paid);
        });
        h.runAfterDelay(390, () -> {
            h.assertTrue(top.isEmpty() && side.isEmpty() && a.isEmpty() && b.isEmpty() && bottom.isEmpty()
                    && motor.storedEnergy() == 20 && bench.mode() == Mode.BIND, "Exactly 65 motor strokes");
            empty(h, port(h));
            var products = stacks(sink);
            h.assertTrue(products.size() == 2, "Exactly two occupied destination slots");
            verify(h, products.get(0), stock, 64);
            verify(h, products.get(1), stock, 1);
            h.assertTrue(NativePowerNetwork.offer(motor, 4, false).accepted() == 0 && motor.storedEnergy() == 20,
                    "The final intact packet was already paid, with no empty work afterwards");
            noDrops(h);
            pass(h, "hopper_bind packets=65 bundles=1 loose=1 work=65 FE=1300");
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 805)
    public static void fullUnpackInventoryStopsTheMotorAndResumesThroughAHopper(GameTestHelper h) {
        var machine = place(h, Mode.UNBIND);
        var packet = water(1_000_003L);
        var sixtyFour = packet.copy();
        for (int i = 0; i < 3; i++) sixtyFour = crafted(h, sixtyFour, 4);
        verify(h, sixtyFour, packet, 64);
        var input = hopper(h, BENCH.above(), Direction.DOWN);
        input.setItem(0, sixtyFour);
        var motor = motor(h);
        for (int i = 1; i <= 6; i++) h.runAfterDelay(i, () -> power(h, 220));
        var returned = new ArrayList<ItemStack>();
        h.runAfterDelay(185, () -> {
            var old = port(h);
            h.assertTrue(input.isEmpty() && motor.storedEnergy() == 600, "36 paid packets and no blocked strokes");
            verify(h, old.getStackInSlot(HELD), packet, 28);
            for (int i = OUT; i < 45; i++) verify(h, old.extractItem(i, 1, true), packet, 1);
            var snapshot = machine.saveWithFullMetadata();
            for (int i = 0; i < 4; i++) {
                h.assertTrue(NativePowerNetwork.offer(motor, 4, true).accepted() == 0
                        && NativePowerNetwork.offer(motor, 4, false).accepted() == 0
                        && same(old.insertItem(0, crafted(h, packet, 2), false), crafted(h, packet, 2)),
                        "Full storage neither consumes work nor removes another bundle from a hopper");
            }
            h.assertTrue(snapshot.equals(machine.saveWithFullMetadata()) && motor.storedEnergy() == 600,
                    "Blocked simulations and attempts preserve stored balances");
            var live = reload(h, machine, snapshot);
            h.assertTrue(live.mode() == Mode.UNBIND && snapshot.equals(live.saveWithFullMetadata()),
                    "Exact paid balance and cooldown survive a real block entity reload");
            revoked(h, machine, old, crafted(h, packet, 2));
        });
        h.runAfterDelay(210, () -> {
            h.assertTrue(motor.storedEnergy() == 600, "The blocked motor remained stopped after reloading");
            barrel(h, BENCH.below().north());
            hopper(h, BENCH.below(), Direction.NORTH);
        });
        for (int tick : List.of(454, 695, 778)) h.runAfterDelay(tick, () -> {
            BarrelBlockEntity sink = TestStackData.getBlockEntity(h, BENCH.below().north());
            int previous = returned.size();
            for (int i = 0; i < sink.getContainerSize(); i++) {
                ItemStack out = sink.removeItemNoUpdate(i);
                if (out.isEmpty()) continue;
                verify(h, out, packet, 1);
                returned.add(out);
            }
            h.assertTrue(returned.size() - previous == (tick == 778 ? 10 : 27), "Expected 27, 27 and 10 loose packets");
            if (tick != 778) return;
            HopperBlockEntity drain = TestStackData.getBlockEntity(h, BENCH.below());
            h.assertTrue(returned.size() == 64 && motor.storedEnergy() == 40 && drain.isEmpty() && input.isEmpty(),
                    "Every packet, including the final one, cost a separate source work unit");
            empty(h, port(h));
            noDrops(h);
            pass(h, "hopper_unbind packets=64 blocked=36 retained=28 work=64 FE=1280");
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 170)
    public static void pairedBarrelsRetainTheBatchBarrierAndReleaseAnOddLot(GameTestHelper h) {
        place(h, Mode.BIND);
        hopper(h, BENCH.above(), Direction.DOWN);
        var intake = barrel(h, BENCH.south());
        var out = barrel(h, BENCH.north());
        var selected = carbon(true, 41L);
        var other = carbon(false, 41L);
        h.assertTrue(selected.is(other.getItem()) && MaterialProfiles.require(selected).equals(MaterialProfiles.require(other))
                && !ImpurityMaterials.requireContents(selected).equals(ImpurityMaterials.requireContents(other)),
                "Same item and element vector with a different source lot");
        intake.setItem(0, selected.copy());
        intake.setItem(1, other.copy());
        intake.setItem(2, selected.copy());
        var motor = motor(h);
        power(h, 100);
        h.runAfterDelay(30, () -> {
            verify(h, port(h).getStackInSlot(HELD), selected, 2);
            h.assertTrue(out.isEmpty() && motor.storedEnergy() == 60 && intake.getItem(0).isEmpty()
                    && intake.getItem(2).isEmpty() && same(intake.getItem(1), other),
                    "The supply barrel skipped a nonmatching lot while filling the paid balance");
        });
        h.runAfterDelay(150, () -> {
            h.assertTrue(stacks(out).size() == 2 && intake.isEmpty() && motor.storedEnergy() == 40,
                    "The idle seal never consumes a new stroke");
            verify(h, out.getItem(0), selected, 2);
            verify(h, out.getItem(1), other, 1);
            empty(h, port(h));
            noDrops(h);
            pass(h, "barrels packets=3 lots=2 work=3 FE=60");
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 90)
    public static void paymentAndIdleSealSurviveReloadWithoutASecondDebit(GameTestHelper h) {
        var machine = place(h, Mode.BIND);
        var stock = steel();
        var previous = port(h);
        var source = motor(h);
        power(h, 80);
        try (var players = new GameTestPlayers(h)) {
            var p = nearby(h, players);
            p.setItemInHand(InteractionHand.MAIN_HAND, stock.copy());
            h.assertTrue(!machine.insertFromPlayer(p, stock.copy()) && same(p.getMainHandItem(), stock),
                    "An unattached stack is not a survival hand");
            var start = p.position();
            p.setPos(start.add(0, 10, 0));
            h.assertTrue(!machine.insertFromPlayer(p, p.getMainHandItem()) && same(p.getMainHandItem(), stock),
                    "A distant hand must not transfer its stack");
            p.setPos(start);
            empty(h, previous);
            click(h, p, false);
            h.assertTrue(p.getMainHandItem().isEmpty(), "The survival hand supplied the first real packet");
            var offered = stock.copy();
            h.assertTrue(previous.insertItem(1, offered, false).isEmpty(), "Accept the second matching packet");
            offered.setCount(0);
            previous.getStackInSlot(1).setCount(0);
            verify(h, previous.getStackInSlot(1), stock, 1);
            var old = machine.saveWithFullMetadata();
            var oldMotor = source.saveWithFullMetadata();
            var oldShaft = h.getBlockEntity(SHAFT).saveWithFullMetadata();
            click(h, p, false);
            machine.applyExternalWorkBudget(30);
            switchWithString(h, p, machine, Mode.BIND);
            for (int i = 0; i < 7; i++) {
                h.assertTrue(NativePowerNetwork.offer(source, 4, true).accepted() == 1
                        && machine.receiveWork(4, BACK, true) == 1 && machine.receiveWork(4, FRONT, false) == 0
                        && machine.receiveWork(0, BACK, false) == 0, "Only one prospective rear stroke");
            }
            h.assertTrue(old.equals(machine.saveWithFullMetadata()) && oldMotor.equals(source.saveWithFullMetadata())
                    && oldShaft.equals(h.getBlockEntity(SHAFT).saveWithFullMetadata()),
                    "Inspection, changing a busy dial, free work and repeated previews cannot modify any endpoint");
            h.assertTrue(NativePowerNetwork.offer(source, 4, false).accepted() == 1 && source.storedEnergy() == 60,
                    "One real stroke must pay for the retained first packet");
        }
        verify(h, previous.getStackInSlot(HELD), stock, 1);
        var first = machine.saveWithFullMetadata();
        var live = reload(h, machine, first);
        revoked(h, machine, previous, stock);
        var current = port(h);
        h.assertTrue(live.mode() == Mode.BIND && first.equals(live.saveWithFullMetadata())
                && NativePowerNetwork.offer(source, 4, false).accepted() == 0 && source.storedEnergy() == 60,
                "Same-tick reload cannot reset the four-tick throttle");
        h.runAfterDelay(11, () -> {
            verify(h, current.getStackInSlot(HELD), stock, 2);
            current.getStackInSlot(HELD).getOrCreateTag().putInt("Units", 63);
            verify(h, current.getStackInSlot(HELD), stock, 2);
            h.assertTrue(same(current.insertItem(HELD, stock.copy(), false), stock)
                    && current.extractItem(HELD, 1, true).isEmpty() && current.extractItem(HELD, 1, false).isEmpty()
                    && source.storedEnergy() == 40 && live.saveWithFullMetadata().getLong("LastOperation")
                    == first.getLong("LastOperation") + 4, "The unsealed balance was never exposed as an output");
        });
        h.runAfterDelay(41, () -> {
            verify(h, current.getStackInSlot(HELD), stock, 2);
            h.assertTrue(current.getStackInSlot(OUT).isEmpty(), "Wait 40 ticks after the last paid intake");
        });
        h.runAfterDelay(54, () -> {
            var preview = current.extractItem(OUT, 64, true);
            verify(h, preview, stock, 2);
            preview.setCount(0);
            h.assertTrue(current.extractItem(OUT, -1, false).isEmpty() && current.extractItem(OUT, 0, false).isEmpty(),
                    "Invalid extraction amounts cannot change an unlocked stack");
            verify(h, current.extractItem(OUT, 64, false), stock, 2);
            h.assertTrue(source.storedEnergy() == 40 && current.extractItem(OUT, 1, false).isEmpty(),
                    "A seal only unlocks the paid physical stack once");
            empty(h, current);
            pass(h, "payment work=2 FE=40 previews=7 idle=40");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectAlteredPacketsAndRefundAllPhysicalStacksOnce(GameTestHelper h) {
        var bench = place(h, Mode.BIND);
        var stock = carbon(true, 41L);
        var different = carbon(false, 41L);
        var pair = crafted(h, stock, 2);
        var bad = pair.copy();
        bad.getOrCreateTag().putLong("TotalMicrograms", 83L);
        var port = port(h);
        for (var invalid : List.of(ImpurityMaterials.emptyPacket(), new ItemStack(Items.IRON_INGOT),
                new ItemStack(MaterialItems.MATERIAL_CANISTER.get()), StandardMaterials.gram(MaterialDefinitions.pureElement("carbon")),
                stock.copyWithCount(2), stock.copy().setHoverName(Component.literal("retained")), bad, pair,
                carbon(false, Long.MAX_VALUE / 2 + 1), ThermalWaterPackets.createWarmWater(MaterialLedger.of(
                        MaterialDefinitions.lot(MaterialCatalog.WATER, ThermalWaterPackets.COOLANT_MICROGRAMS),
                        ThermalWaterPackets.COOLANT_MICROGRAMS)))) {
            reject(h, bench, port, invalid);
        }
        insert(h, port, 0, stock);
        reject(h, bench, port, different);
        insert(h, port, 1, stock);
        var source = motor(h);
        power(h, 60);
        h.assertTrue(NativePowerNetwork.offer(source, 4, false).accepted() == 1, "One retained packet");
        reject(h, bench, port, different);
        try (var players = new GameTestPlayers(h)) {
            var p = nearby(h, players);
            click(h, p, true);
            empty(h, port);
            selectEmpty(h, p);
            click(h, p, true);
            exact(h, stacks(p.getInventory()), List.of(stock, stock));
            switchWithString(h, p, bench, Mode.UNBIND);
            reject(h, bench, port, stock);
            reject(h, bench, port, bad);
            insert(h, port, 0, pair);
            click(h, p, true);
            exact(h, stacks(p.getInventory()), List.of(stock, stock, pair));
            empty(h, port);
            switchWithString(h, p, bench, Mode.STANDARD);
            reject(h, bench, port, pair);
            h.assertTrue(source.storedEnergy() == 40, "Refund does not restore energy or consume queued feed");
        }
        noDrops(h);
        pass(h, "rejection recovered=4 work=1 FE=20");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void breakingAnActiveUnpackerDropsQueueBalanceAndOutputOnlyOnce(GameTestHelper h) {
        var original = place(h, Mode.UNBIND);
        var packet = water(37L);
        var four = crafted(h, packet, 4);
        var queued = crafted(h, steel(), 2);
        var port = port(h);
        insert(h, port, 0, four);
        insert(h, port, 1, queued);
        var source = motor(h);
        power(h, 60);
        h.assertTrue(NativePowerNetwork.offer(source, 4, false).accepted() == 1, "Pay to unbind one packet");
        var three = crafted(h, packet, 3);
        verify(h, port.getStackInSlot(HELD), packet, 3);
        verify(h, port.getStackInSlot(OUT), packet, 1);
        var body = new ItemStack(StandardizationContent.STANDARDIZATION_MACHINE.get());
        try (var players = new GameTestPlayers(h)) {
            var p = nearby(h, players);
            switchWithString(h, p, original, Mode.UNBIND);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            h.assertTrue(p.gameMode.destroyBlock(original.getBlockPos()), "A survival player breaks the live machine");
            revoked(h, original, port, four);
            original.collectOutputs(p);
            original.dropContents();
            h.assertTrue(source.storedEnergy() == 40 && NativePowerNetwork.offer(source, 4, false).accepted() == 0,
                    "Dismantling cannot refund or repeat the paid stroke");
            exact(h, drops(h), List.of(body, three, queued, packet));
        }
        pass(h, "break bodies=1 packets=6 work=1 FE=20");
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 40)
    public static void defaultPackingAndSubGramTailsSurviveModeRoundTrip(GameTestHelper h) {
        var machine = place(h, Mode.STANDARD);
        h.assertTrue(!machine.saveWithFullMetadata().contains("ParcelMode"), "Legacy saves have no parcel mode");
        var port = port(h);
        var remainder = carbon(false, 125);
        var packet = water(37L);
        var pair = crafted(h, packet, 2);
        try (var players = new GameTestPlayers(h)) {
            var p = nearby(h, players);
            insert(h, port, HELD, remainder);
            switchWithString(h, p, machine, Mode.STANDARD);
            click(h, p, false);
            empty(h, port);
            var tail = machine.saveWithFullMetadata().get("Remainder").copy();
            switchWithString(h, p, machine, Mode.BIND);
            switchWithString(h, p, machine, Mode.UNBIND);
            insert(h, port, 0, pair);
            click(h, p, false);
            machine.applyExternalWorkBudget(10);
            h.assertTrue(same(port.getStackInSlot(0), pair), "Unpacking cannot be made free by hand or generic budget");
            click(h, p, true);
            exact(h, stacks(p.getInventory()), List.of(pair));
            switchWithString(h, p, machine, Mode.STANDARD);
            var snapshot = machine.saveWithFullMetadata();
            h.assertTrue(!snapshot.contains("ParcelMode") && tail.equals(snapshot.get("Remainder")),
                    "The unrelated 125 microgram tail stays out of packet handling");
            insert(h, port, 0, carbon(false, 999_875));
        }
        h.runAfterDelay(6, () -> {
            try (var players = new GameTestPlayers(h)) {
                click(h, nearby(h, players), false);
                h.assertTrue(same(port.extractItem(OUT, 1, false), StandardMaterials.gram(MaterialDefinitions.pureElement("carbon"))),
                        "Ordinary feed and the retained material still make exactly one standard gram");
                empty(h, port);
            }
            pass(h, "default remainder_ug=125 gram_ug=1000000");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void unknownModeAndMalformedBundleRemainRecoverable(GameTestHelper h) {
        var machine = place(h, Mode.UNBIND);
        var stock = water(37L);
        var original = crafted(h, stock, 2);
        var old = port(h);
        insert(h, old, 0, original);
        var tag = machine.saveWithFullMetadata();
        tag.putInt("ParcelMode", 91);
        var unknown = reload(h, machine, tag);
        revoked(h, machine, old, original);
        var before = unknown.saveWithFullMetadata();
        h.assertTrue(unknown.mode() == Mode.RECOVER && before.getInt("ParcelMode") == 91
                && unknown.receiveWork(4, BACK, false) == 0 && before.equals(unknown.saveWithFullMetadata()),
                "Unknown mode data cannot silently switch to ordinary standardization");
        reject(h, unknown, port(h), original);
        var corrupted = original.copy();
        corrupted.getOrCreateTag().putLong("TotalMicrograms", 0L);
        var next = before.copy();
        next.putString("ParcelMode", "UNBIND");
        var savedItem = next.getCompound("Inventory").getList("Items", 10).getCompound(0);
        savedItem.getCompound("tag").putLong("TotalMicrograms", 0L);
        var live = reload(h, unknown, next);
        var stopped = live.saveWithFullMetadata();
        reject(h, live, port(h), original);
        h.assertTrue(live.mode() == Mode.RECOVER && stopped.getString("ParcelMode").equals("UNBIND")
                && same(port(h).getStackInSlot(0), corrupted) && live.receiveWork(4, BACK, true) == 0
                && live.receiveWork(4, BACK, false) == 0 && stopped.equals(live.saveWithFullMetadata()),
                "A damaged bundle stays exactly as saved and is never processed");
        var retry = reload(h, live, stopped);
        h.assertTrue(retry.mode() == Mode.RECOVER && retry.saveWithFullMetadata().equals(stopped),
                "Another reload cannot turn a damaged queue into valid input");
        try (var players = new GameTestPlayers(h)) {
            var p = nearby(h, players);
            click(h, p, true);
            exact(h, stacks(p.getInventory()), List.of(corrupted));
            empty(h, port(h));
            switchWithString(h, p, retry, Mode.STANDARD);
            switchWithString(h, p, retry, Mode.BIND);
            insert(h, port(h), 0, stock);
            insert(h, port(h), 1, stock);
            var mixed = retry.saveWithFullMetadata();
            var foreign = water(38L);
            var stored = mixed.getCompound("Inventory").getList("Items", 10).getCompound(1);
            stored.put("tag", foreign.getTag().copy());
            var different = reload(h, retry, mixed);
            h.assertTrue(different.mode() == Mode.RECOVER && different.receiveWork(1, BACK, false) == 0,
                    "An inconsistent loaded binding queue must stop before charging for its first packet");
            reject(h, different, port(h), stock);
            click(h, p, true);
            exact(h, stacks(p.getInventory()), List.of(corrupted, stock, foreign));
            empty(h, port(h));
        }
        pass(h, "recovery malformed=1 unknown_mode=1 mixed_queue=1 work=0");
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 115)
    public static void realEngineFluePacketsRemainMixedAndCannotBypassTheSeparator(GameTestHelper h) {
        var machine = place(h, Mode.STANDARD);
        var port = port(h);
        var coolant = water(SteamEngineProcess.WATER_PER_CHARGE);
        var actual = SteamEngineProcess.prepare(new ItemStack(Items.CHARCOAL), coolant).flue();
        var another = SteamEngineProcess.prepare(new ItemStack(Items.CHARCOAL), coolant.copy()).flue();
        h.assertTrue(same(actual, another) && org.astratech.material.MaterialForms.containsMixedGases(
                ImpurityMaterials.requireContents(actual)), "Two physical mixed flue packets");
        reject(h, machine, port, actual);
        try (var players = new GameTestPlayers(h)) {
            switchWithString(h, nearby(h, players), machine, Mode.BIND);
        }
        insert(h, port, 0, actual);
        insert(h, port, 1, another);
        var motor = motor(h);
        power(h, 100);
        h.runAfterDelay(58, () -> {
            var stored = port.extractItem(OUT, 1, false);
            verify(h, stored, actual, 2);
            h.assertTrue(motor.storedEnergy() == 60 && !MaterialProfiles.isRefiningAllowed(stored), "No new refining permission");
            empty(h, port);
            try (var players = new GameTestPlayers(h)) {
                switchWithString(h, nearby(h, players), machine, Mode.UNBIND);
            }
            h.assertTrue(port.insertItem(0, stored, false).isEmpty(), "Supply the actual sealed flue bundle");
        });
        h.runAfterDelay(80, () -> {
            var first = port.extractItem(OUT, 1, false);
            var second = port.extractItem(OUT + 1, 1, false);
            verify(h, first, actual, 1);
            verify(h, second, another, 1);
            h.assertTrue(motor.storedEnergy() == 20, "Four paid gas handling operations, no chemical change");
            empty(h, port);
            try (var players = new GameTestPlayers(h)) {
                switchWithString(h, nearby(h, players), machine, Mode.STANDARD);
            }
            reject(h, machine, port, first);
            reject(h, machine, port, second);
            noDrops(h);
            pass(h, "flue packets=2 mixed=2 work=4 FE=80");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fullInventoryRefundsQueueAndPaidBalanceWithoutDuplication(GameTestHelper h) {
        var machine = place(h, Mode.UNBIND);
        var port = port(h);
        var packet = steel();
        var pair = crafted(h, packet, 2);
        var waiting = crafted(h, water(37L), 3);
        insert(h, port, 0, pair);
        insert(h, port, 1, waiting);
        var motor = motor(h);
        power(h, 40);
        h.assertTrue(NativePowerNetwork.offer(motor, 4, false).accepted() == 1, "Pay for the first packet only");
        verify(h, port.getStackInSlot(HELD), packet, 1);
        verify(h, port.getStackInSlot(OUT), packet, 1);
        try (var players = new GameTestPlayers(h)) {
            var p = nearby(h, players);
            var filler = new ItemStack(Items.COBBLESTONE, 64);
            for (int i = 0; i < p.getInventory().items.size(); i++) p.getInventory().setItem(i, filler.copy());
            p.setShiftKeyDown(true);
            machine.collectOutputs(p);
            machine.collectOutputs(p);
            empty(h, port);
            exact(h, drops(h), List.of(packet, packet, waiting));
            h.assertTrue(p.getInventory().items.stream().allMatch(s -> same(filler, s)) && motor.storedEnergy() == 20,
                    "Full inventory, no overwritten items, no repeated return and no energy refund");
            // With an actual survival click the selected hand must be empty. Exercise that exact boundary too.
            var reserved = p.getInventory().removeItemNoUpdate(p.getInventory().selected);
            h.assertTrue(same(filler, reserved) && p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty(),
                    "Leave exactly the main hand available");
            insert(h, port, 0, waiting);
            insert(h, port, 1, pair);
            click(h, p, true);
            h.assertTrue(same(p.getMainHandItem(), waiting) && p.getInventory().items.stream()
                    .filter(s -> same(filler, s)).count() == 35 && motor.storedEnergy() == 20,
                    "A genuine sneak-use fills the only free hand and returns the second whole bundle on the ground");
            exact(h, drops(h), List.of(packet, packet, waiting, pair));
            empty(h, port);
        }
        pass(h, "full_refund loose=2 queued=3 last_slot=1 overflow=1 work=1 FE=20");
    }

    private static StandardizationBlockEntity place(GameTestHelper h, Mode mode) {
        h.setBlock(BENCH, StandardizationContent.STANDARDIZATION_MACHINE.get().defaultBlockState()
                .setValue(StandardizationBlock.FACING, FRONT));
        StandardizationBlockEntity machine = TestStackData.getBlockEntity(h, BENCH);
        h.assertTrue(machine.mode() == Mode.STANDARD && machine.operational(), "Existing default machine ready");
        if (mode != Mode.STANDARD) try (var players = new GameTestPlayers(h)) {
            var p = nearby(h, players);
            switchWithString(h, p, machine, Mode.BIND);
            if (mode == Mode.UNBIND) switchWithString(h, p, machine, Mode.UNBIND);
        }
        h.assertTrue(machine.mode() == mode, "Choose the requested mode by survival interaction");
        return machine;
    }

    private static StandardizationBlockEntity reload(GameTestHelper h, StandardizationBlockEntity old, CompoundTag save) {
        var pos = old.getBlockPos();
        var fresh = BlockEntity.loadStatic(pos, old.getBlockState(), save.copy());
        h.assertTrue(fresh instanceof StandardizationBlockEntity, "Reload the proper controller type");
        h.getLevel().removeBlockEntity(pos);
        h.getLevel().setBlockEntity(fresh);
        return (StandardizationBlockEntity) fresh;
    }

    private static void revoked(GameTestHelper h, StandardizationBlockEntity old, IItemHandler stale, ItemStack candidate) {
        var before = drops(h);
        old.dropContents();
        exact(h, drops(h), before);
        h.assertTrue(!old.operational() && !stale.isItemValid(0, candidate) && stale.getStackInSlot(HELD).isEmpty()
                && stale.getStackInSlot(OUT).isEmpty() && stale.extractItem(OUT, 1, false).isEmpty()
                && same(stale.insertItem(0, candidate.copy(), false), candidate) && old.receiveWork(4, BACK, false) == 0,
                "Detached controllers and item references must stay revoked");
    }

    private static HopperBlockEntity hopper(GameTestHelper h, BlockPos site, Direction direction) {
        h.setBlock(site, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, direction));
        return TestStackData.getBlockEntity(h, site);
    }

    private static BarrelBlockEntity barrel(GameTestHelper h, BlockPos site) {
        h.setBlock(site, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, FRONT));
        return TestStackData.getBlockEntity(h, site);
    }

    private static NativePowerBlockEntity motor(GameTestHelper h) {
        h.setBlock(SHAFT, NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, FRONT));
        h.setBlock(MOTOR, NativePowerContent.ELECTRIC_MOTOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, FRONT));
        h.assertTrue(NativePowerBlockEntity.MOTOR_FE_PER_WORK == COST, "Motor conversion contract");
        return TestStackData.getBlockEntity(h, MOTOR);
    }

    private static void power(GameTestHelper h, int amount) {
        var energy = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, h.absolutePos(MOTOR), BACK);
        h.assertTrue(energy != null && energy.receiveEnergy(amount, true) == amount
                && energy.receiveEnergy(amount, false) == amount, "Source accepts the exact pulse of " + amount + " FE");
    }

    private static IItemHandler port(GameTestHelper h) {
        var items = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(BENCH), Direction.UP);
        h.assertTrue(items != null && items.getSlots() == 45, "Use the existing Forge inventory without adding slots");
        return items;
    }

    private static ServerPlayer nearby(GameTestHelper h, GameTestPlayers players) {
        var p = players.create();
        p.setPos(h.absolutePos(BENCH.east()).getCenter());
        h.assertTrue(p.getInventory().isEmpty() && !p.isCreative(), "Begin with a real empty survival inventory");
        return p;
    }

    private static void selectEmpty(GameTestHelper h, ServerPlayer p) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).isEmpty()) {
            p.getInventory().selected = i;
            return;
        }
        h.fail("Empty hand required without deleting any earlier output");
    }

    private static void click(GameTestHelper h, ServerPlayer p, boolean sneak) {
        p.setShiftKeyDown(sneak);
        var pos = h.absolutePos(BENCH);
        var hit = new BlockHitResult(pos.getCenter(), FRONT, pos, false);
        h.assertTrue(p.gameMode.useItemOn(p, h.getLevel(), p.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction(),
                "Server handles the actual survival block interaction");
        p.setShiftKeyDown(false);
    }

    private static void switchWithString(GameTestHelper h, ServerPlayer p, StandardizationBlockEntity machine, Mode expected) {
        selectEmpty(h, p);
        var selector = new ItemStack(Items.STRING);
        p.setItemInHand(InteractionHand.MAIN_HAND, selector);
        click(h, p, false);
        h.assertTrue(machine.mode() == expected && same(p.getMainHandItem(), new ItemStack(Items.STRING)),
                "A string switches the empty machine only and is not spent: " + expected);
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    private static void insert(GameTestHelper h, IItemHandler port, int slot, ItemStack stack) {
        h.assertTrue(port.getStackInSlot(slot).isEmpty() && port.isItemValid(slot, stack)
                && port.insertItem(slot, stack.copy(), true).isEmpty() && port.getStackInSlot(slot).isEmpty()
                && port.insertItem(slot, stack.copy(), false).isEmpty() && same(port.getStackInSlot(slot), stack),
                "Exactly one supplied input enters slot " + slot);
    }

    private static void reject(GameTestHelper h, StandardizationBlockEntity machine, IItemHandler port, ItemStack stack) {
        var before = machine.saveWithFullMetadata();
        var source = stack.copy();
        for (int i : List.of(0, 2, HELD, OUT)) {
            h.assertTrue(!port.isItemValid(i, stack) && same(port.insertItem(i, stack, true), source)
                    && same(port.insertItem(i, stack, false), source) && same(stack, source),
                    "Preserve a rejected input at " + i + ": " + source);
        }
        h.assertTrue(before.equals(machine.saveWithFullMetadata()), "Rejected inputs do not mutate any slot");
    }

    private static ItemStack steel() {
        return ImpurityMaterials.create(MaterialLedger.of(SteelMaterials.steelLot(), STEEL));
    }

    private static ItemStack water(long mass) {
        return ImpurityMaterials.create(MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, mass), mass));
    }

    private static ItemStack carbon(boolean sampled, long mass) {
        var identity = MaterialDefinitions.pureElement("carbon");
        var fixed = MaterialLot.fixed(identity);
        return ImpurityMaterials.create(MaterialLedger.of(sampled ? new MaterialLot(identity, MaterialLedger.of(fixed, mass)) : fixed, mass));
    }

    private static ItemStack crafted(GameTestHelper h, ItemStack source, int count) {
        var cells = new ArrayList<>(Collections.nCopies(4, ItemStack.EMPTY));
        for (int i = 0; i < count; i++) cells.set(i, source.copy());
        var input = CraftingInput.of(2, 2, cells);
        var recipe = h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel()).orElseThrow();
        h.assertTrue(recipe instanceof PacketBundleRecipe && recipe.getId().equals(ResourceLocation.parse("astratech:packet_bundle"))
                && recipe.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty), "Use the live packet recipe");
        return recipe.assemble(input, h.getLevel().registryAccess());
    }

    private static void verify(GameTestHelper h, ItemStack stack, ItemStack unit, int count) {
        if (count == 1) {
            h.assertTrue(same(stack, unit), "Last packet retains its complete original tag");
            return;
        }
        var result = PacketBundleItem.contents(stack).orElseThrow();
        var actual = ImpurityMaterials.requireContents(unit);
        h.assertTrue(stack.getCount() == 1 && result.units() == count && same(result.packet(), unit)
                && result.unit().equals(actual) && result.total().equals(actual.times(count))
                && result.total().elementalComposition().equals(actual.elementalComposition().times(count))
                && result.total().totalMicrograms() == Math.multiplyExact(actual.totalMicrograms(), count),
                "Exact physical count, original packet, constituent lot and integer masses: " + count);
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return ItemStack.matches(a, b) && a.save(new CompoundTag()).equals(b.save(new CompoundTag()));
    }

    private static List<ItemStack> stacks(Container container) {
        var result = new ArrayList<ItemStack>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            var item = container.getItem(i);
            if (!item.isEmpty()) result.add(item);
        }
        return result;
    }

    private static void exact(GameTestHelper h, List<ItemStack> actual, List<ItemStack> expected) {
        var remaining = new ArrayList<>(actual);
        for (var stack : expected) {
            var match = remaining.stream().filter(item -> same(item, stack)).findFirst();
            h.assertTrue(match.isPresent(), "Missing packet " + stack + " in " + actual);
            remaining.remove(match.orElseThrow());
        }
        h.assertTrue(remaining.isEmpty(), "Extra stacks " + remaining);
    }

    private static List<ItemStack> drops(GameTestHelper h) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(BENCH)).inflate(2))
                .stream().map(ItemEntity::getItem).toList();
    }

    private static void empty(GameTestHelper h, IItemHandler items) {
        for (int i = 0; i < items.getSlots(); i++) h.assertTrue(items.getStackInSlot(i).isEmpty(), "Unexpected slot " + i);
    }

    private static void noDrops(GameTestHelper h) { h.assertTrue(drops(h).isEmpty(), "No overflow drops expected"); }

    private static void pass(GameTestHelper h, String result) {
        LogUtils.getLogger().info("PARCEL_STATION_PASS {}", result);
        h.succeed();
    }
}
