package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingBlockEntity;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelProcess;
import org.astratech.content.steel.SteelRetortBlock;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.ModContent;

/** Retort recovery, including a physical hand-off to the forging furnace and old-port invalidation. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SteelRecastingGameTests {
    private static final String BATCH = "steel_recasting";
    private static final String STATE = "SteelState";
    private static final long INGOT = SteelMaterials.STEEL_INGOT_MICROGRAMS;
    private static final long OFFCUT = 254_032_258_000L;
    private static final int HEAT = SteelProcess.DURATION * SteelProcess.FE_PER_TICK;
    private static final BlockPos FRONT = new BlockPos(3, 2, 3);

    private SteelRecastingGameTests() { }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1700)
    public static void fourActualChargesYieldAFrameFromOffcuts(GameTestHelper h) {
        new Workshop(h).start();
    }

    /** The four reduction and carburizing runs operate in parallel. No synthetic intermediate packets. */
    private static final class Workshop {
        final GameTestHelper h;
        final List<SteelRetortBlockEntity> stations = new ArrayList<>();
        final List<ItemStack> retained = new ArrayList<>();
        MaterialLedger input = MaterialLedger.EMPTY;
        int supplied;

        Workshop(GameTestHelper h) { this.h = h; }

        void start() {
            for (int x : new int[]{1, 4}) for (int z : new int[]{0, 6}) {
                var retort = build(h, new BlockPos(x, 2, z), z == 0 ? Direction.NORTH : Direction.SOUTH);
                stations.add(retort);
                var ore = new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get());
                var charcoal = new ItemStack(Items.CHARCOAL);
                input = input.plus(read(ore)).plus(read(charcoal));
                put(h, items(retort), 0, ore);
                put(h, items(retort), 1, charcoal);
                supplied += fund(h, power(retort), HEAT);
            }
            h.runAfterDelay(410, this::carburize);
        }

        void carburize() {
            var carbon = MaterialLot.fixed(MaterialDefinitions.pureElement("carbon"));
            for (var retort : stations) {
                var batch = drain(h, retort, 4);
                var sponge = remove(batch, s -> read(s).equals(MaterialLedger.of(SteelMaterials.reducedIronLot(), 1_120_000_000_000L)));
                var unused = remove(batch, s -> read(s).equals(MaterialLedger.of(carbon, 18_000_000_000L)));
                retained.addAll(batch);
                put(h, items(retort), 0, sponge);
                put(h, items(retort), 1, unused);
                supplied += fund(h, power(retort), HEAT);
            }
            h.runAfterDelay(410, this::recast);
        }

        void recast() {
            List<ItemStack> portions = new ArrayList<>();
            for (var retort : stations) {
                var batch = drain(h, retort, 4);
                portions.add(remove(batch, s -> read(s).equals(steel(OFFCUT))));
                retained.addAll(batch);
            }
            h.assertTrue(retained.size() == 20 && retained.stream().filter(s -> s.is(SteelContent.STEEL_INGOT.get()))
                            .mapToInt(ItemStack::getCount).sum() == 4, "Retain all four parent ingots and all non-steel streams");
            var retort = stations.get(0);
            portions = PacketBundleGameTests.roundTripSteel(h, retort, portions);
            long mass = 0;
            for (ItemStack portion : portions) {
                put(h, items(retort), 0, portion);
                mass += OFFCUT;
                h.assertTrue(read(items(retort).getStackInSlot(0)).equals(steel(mass)) && items(retort).getStackInSlot(1).isEmpty(),
                        "Alloy packets add their own lots to the inlet without carbon");
            }
            h.assertTrue(mass == 1_016_129_032_000L, "Four real portions clear the one-ingot threshold");
            supplied += fund(h, power(retort), HEAT);
            h.runAfterDelay(410, this::forge);
        }

        void forge() {
            var batch = drain(h, stations.get(0), 2);
            ItemStack cast = remove(batch, s -> s.is(SteelContent.STEEL_INGOT.get()));
            h.assertTrue(cast.getCount() == 1 && read(batch.get(0)).equals(steel(141_129_032_000L)),
                    "The fifth ingot is a new physical output beside the exact recoverable tail");
            retained.addAll(batch);
            var pos = new BlockPos(6, 2, 3);
            h.setBlock(pos, SteelForgingContent.FURNACE.get().defaultBlockState());
            SteelForgingBlockEntity furnace = TestStackData.getBlockEntity(h, pos);
            var in = furnace.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP).orElseThrow(IllegalStateException::new);
            var fe = furnace.getCapability(ForgeCapabilities.ENERGY, Direction.UP).orElseThrow(IllegalStateException::new);
            put(h, in, 0, cast);
            supplied += fund(h, fe, SteelForgingProcess.BATCH_FE);
            h.runAfterDelay(410, () -> {
                ItemStack frame = in.extractItem(1, 64, false);
                h.assertTrue(SteelForgingProcess.isProduct(frame) && frame.getCount() == 1 && read(frame).equals(steel(INGOT))
                                && in.getStackInSlot(0).isEmpty() && in.getStackInSlot(1).isEmpty() && fe.getEnergyStored() == 0,
                        "Only the recovered steel went to the powered hot forging furnace");
                retained.add(frame);
                MaterialLedger output = MaterialLedger.EMPTY;
                for (ItemStack item : retained) output = output.plus(read(item));
                h.assertTrue(supplied == 64_000 && input.totalMicrograms() == 16_712_000_000_000L
                                && input.totalMicrograms() == output.totalMicrograms()
                                && input.elementalComposition().equals(output.elementalComposition())
                                && retained.size() == 22 && output.amountsMicrograms().get(SteelMaterials.steelLot()) == 4_516_129_032_000L,
                        "All ore, carbon, ash, gangue, CO, leftover reactants, steel and 10 paid heats reconcile");
                System.out.println("STEEL_RECAST_CHAIN_PASS ores=4 charcoal=4 parent_ingots=4 portions=4 recovered_ingots=1 frames=1"
                        + " remainder_ug=141129032000 total_ug=16712000000000 FE=64000 stacks=22");
                h.succeed();
            });
        }
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 890)
    public static void hundredIngotsNeedRoomAndTwoPaidHeats(GameTestHelper h) {
        var first = build(h, FRONT, Direction.NORTH);
        ItemStack large = packet(100 * INGOT);
        put(h, items(first), 0, large);
        fund(h, power(first), HEAT / 2);
        var blocked = first.saveWithFullMetadata();
        blockOutputs(blocked);
        reloadInPlace(h, first, blocked);
        h.runAfterDelay(8, () -> {
            assertBlocked(h, first, 0, HEAT / 2, large);
            clear(h, first, 2);
            h.runAfterDelay(5, () -> {
                // One open slot still cannot hold both products.
                assertBlocked(h, first, 0, HEAT / 2, large);
                for (int i = 3; i < SteelRetortBlockEntity.SLOTS; i++) clear(h, first, i);
                h.runAfterDelay(206, () -> {
                    h.assertTrue(first.progress() == 200 && power(first).getEnergyStored() == 0
                                    && first.result() == MaterialProcessRuntime.Result.NEEDS_HEAT
                                    && ItemStack.matches(items(first).getStackInSlot(0), large),
                            "An underpowered heat halts exactly after 3,200 FE with the charge still reserved");
                    // Close this dry tick before topping up, independent of GameTest vs block-entity tick order.
                    first.processTick();
                    fund(h, power(first), HEAT / 2);
                    h.runAfterDelay(1, () -> {
                        first.processTick();
                        var middle = first.saveWithFullMetadata();
                        int paid = first.progress() * SteelProcess.FE_PER_TICK;
                        h.assertTrue(paid == 3216 && middle.getCompound(STATE).getInt("RecastPaidFE") == paid,
                                "One more paid heat step before the reload");
                        var next = reload(h, first, middle);
                        next.processTick();
                        h.assertTrue(next.saveWithFullMetadata().getCompound(STATE).equals(middle.getCompound(STATE)),
                                "The saved world tick prevents buying the same step twice");
                        h.runAfterDelay(207, () -> {
                            var output = drain(h, next, 2);
                            ItemStack stack = remove(output, s -> s.is(SteelContent.STEEL_INGOT.get()));
                            ItemStack tail = output.get(0);
                            h.assertTrue(stack.getCount() == 64 && read(tail).equals(steel(36 * INGOT))
                                            && read(stack).plus(read(tail)).equals(read(large)),
                                    "One full stack and one reusable 36-ingot lot after 6,400 FE");
                            put(h, items(next), 0, tail);
                            fund(h, power(next), HEAT);
                            h.runAfterDelay(408, () -> {
                                ItemStack second = drain(h, next, 1).get(0);
                                h.assertTrue(second.is(SteelContent.STEEL_INGOT.get()) && second.getCount() == 36
                                                && read(stack).plus(read(second)).equals(read(large)),
                                        "The second heat recovers every remaining unit without another packet");
                                System.out.println("STEEL_RECAST_STACK_PASS first=64 second=36 FE=12800 stopped=200 paid_after_reload=3216");
                                h.succeed();
                            });
                        });
                    });
                });
            });
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 450)
    public static void fullyPaidHeatWaitsForARealCommit(GameTestHelper h) {
        var retort = build(h, FRONT, Direction.NORTH);
        put(h, items(retort), 0, packet(INGOT));
        fund(h, power(retort), HEAT);
        h.runAfterDelay(390, () -> waitForPaid(h, retort));
    }

    private static void waitForPaid(GameTestHelper h, SteelRetortBlockEntity retort) {
        retort.processTick();
        if (retort.progress() < SteelProcess.DURATION) {
            h.runAfterDelay(1, () -> waitForPaid(h, retort));
            return;
        }
        var full = retort.saveWithFullMetadata();
        h.assertTrue(full.getCompound(STATE).getInt("RecastPaidFE") == HEAT && power(retort).getEnergyStored() == 0,
                "All 400 heat steps were funded before output blocking");
        blockOutputs(full);
        reloadInPlace(h, retort, full);
        h.runAfterDelay(8, () -> {
            assertBlocked(h, retort, 400, 0, packet(INGOT));
            for (int i = 2; i < SteelRetortBlockEntity.SLOTS; i++) clear(h, retort, i);
            h.runAfterDelay(3, () -> {
                h.assertTrue(items(retort).getStackInSlot(0).isEmpty() && retort.progress() == 0
                                && !retort.saveWithFullMetadata().getCompound(STATE).contains("RecastPaidFE"),
                        "A paid receipt clears after exactly one inventory commit");
                var restored = reload(h, retort, retort.saveWithFullMetadata());
                h.runAfterDelay(5, () -> {
                    h.assertTrue(ItemStack.matches(drain(h, restored, 1).get(0), new ItemStack(SteelContent.STEEL_INGOT.get())),
                            "Resuming a completed heat cannot issue another ingot");
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void onlyUnmodifiedMatchingLooseAlloyMayAccumulate(GameTestHelper h) {
        var retort = build(h, FRONT, Direction.NORTH);
        ItemStack normal = packet(INGOT);
        MaterialLot otherBasis = SteelMaterials.steelLot().scaleTo(250);
        ItemStack scaled = ImpurityMaterials.create(MaterialLedger.of(otherBasis, INGOT));
        h.assertTrue(!otherBasis.equals(SteelMaterials.steelLot())
                        && read(scaled).elementalComposition().equals(read(normal).elementalComposition()),
                "A second lot can have exactly the same assay and mass");
        ItemStack foreign = normal.copy();
        foreign.getOrCreateTag().getList(MaterialComponents.IMPURITY_CONTENTS.name(), Tag.TAG_COMPOUND)
                .getCompound(0).putBoolean("Unrecognized", true);
        ItemStack mixed = ImpurityMaterials.create(steel(INGOT).plus(MaterialLedger.of(SteelMaterials.reducedIronLot(), 1)));
        for (ItemStack invalid : List.of(scaled, mixed, foreign, normal.copyWithCount(2),
                normal.copy().setHoverName(Component.literal("protected")),
                TestStackData.transmuteCopy(normal, ModContent.IMPURITY.get()), TestStackData.transmuteCopy(normal, Items.STONE),
                new ItemStack(SteelContent.STEEL_INGOT.get()), new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get()))) {
            h.assertTrue(!SteelProcess.accepts(0, invalid) && SteelProcess.prepare(invalid, ItemStack.EMPTY) == null,
                    "Do not cast frames, ingots, substituted carriers, extra tags or a different lot");
            reject(h, retort, 0, invalid);
        }
        put(h, items(retort), 0, packet(125L));
        // A valid incoming lot can overflow the sum. The existing partial packet stays untouched.
        reject(h, retort, 0, packet(Long.MAX_VALUE - Long.MAX_VALUE % 125L));
        reject(h, retort, 0, new ItemStack(Items.IRON_INGOT));
        reject(h, retort, 1, new ItemStack(Items.CHARCOAL));
        h.assertTrue(SteelProcess.prepare(normal, new ItemStack(Items.CHARCOAL)) == null,
                "Carburizing and recasting cannot mix in the same heat");
        put(h, items(retort), 0, packet(INGOT - 125L));
        reject(h, retort, 0, packet(125L));
        h.assertTrue(ItemStack.matches(items(retort).getStackInSlot(0), normal), "An exact threshold locks the charge");
        var carbonFirst = build(h, new BlockPos(3, 2, 2), Direction.SOUTH);
        put(h, items(carbonFirst), 1, new ItemStack(Items.CHARCOAL));
        reject(h, carbonFirst, 0, normal);
        h.succeed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 460)
    public static void survivalWithdrawalUnloadAndReplacementPreservePayment(GameTestHelper h) {
        var retort = build(h, FRONT, Direction.NORTH);
        ItemStack partial = packet(INGOT - 125L);
        put(h, items(retort), 0, partial);
        fund(h, power(retort), HEAT);
        h.runAfterDelay(8, () -> {
            h.assertTrue(retort.progress() == 0 && power(retort).getEnergyStored() == HEAT
                            && retort.saveWithFullMetadata().getCompound(STATE).getCompound("Batch").isEmpty()
                            && items(retort).extractItem(0, 1, false).isEmpty(),
                    "A packet short by one 125 microgram alloy unit spends no energy and stays in the feed slot");
            var old = items(retort);
            var fe = power(retort);
            retort.onChunkUnloaded();
            assertStale(h, old, fe);
            retort.onLoad();
            assertStale(h, old, fe);
            h.assertTrue(ItemStack.matches(items(retort).getStackInSlot(0), partial) && power(retort).getEnergyStored() == HEAT,
                    "Fresh ports expose exactly the held charge after a chunk return");
            try (GameTestPlayers players = new GameTestPlayers(h)) {
                ServerPlayer player = players.create();
                face(player, retort);
                player.setShiftKeyDown(true);
                click(h, player, retort, ItemStack.EMPTY);
                h.assertTrue(items(retort).getStackInSlot(0).isEmpty(), "Sneaking with an empty hand can take back a short charge");
                player.setShiftKeyDown(false);
                int slot = player.getInventory().findSlotMatchingItem(partial);
                h.assertTrue(slot >= 0, "The real player receives the unaltered partial packet");
                ItemStack recovered = player.getInventory().removeItemNoUpdate(slot);
                h.assertTrue(ItemStack.matches(partial, recovered), "Same lot and exact remainder on withdrawal");
                click(h, player, retort, recovered);
                click(h, player, retort, packet(125L));
                h.assertTrue(ItemStack.matches(items(retort).getStackInSlot(0), packet(INGOT)),
                        "Successive survival interactions merge the charge exactly");
            }
            h.runAfterDelay(75, () -> breakAndReplace(h, retort));
        });
    }

    private static void breakAndReplace(GameTestHelper h, SteelRetortBlockEntity first) {
        first.processTick();
        int paid = first.progress() * SteelProcess.FE_PER_TICK;
        var old = items(first);
        var power = power(first);
        var saved = first.saveWithFullMetadata();
        var pos = first.getBlockPos();
        h.assertTrue(paid > 0 && paid < HEAT && power.getEnergyStored() == HEAT - paid, "Break a partially paid heat");
        h.getLevel().destroyBlock(pos, true);
        first.recoverOnRemoval();
        assertStale(h, old, power);
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(0.9));
        h.assertTrue(drops.size() == 1 && drops.get(0).getItem().is(SteelContent.STEEL_RETORT.get().asItem()),
                "Only a single body drops, with no loose feed or duplicate block");
        ItemStack body = drops.get(0).getItem().copy();
        h.assertTrue(TestStackData.blockEntityData(body).getCompound(STATE).equals(saved.getCompound(STATE)),
                "The sole dropped body carries all work and held material");
        drops.get(0).discard();
        try (GameTestPlayers players = new GameTestPlayers(h)) {
            var player = players.create();
            face(player, first);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            BlockPos support = pos.below();
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player,
                            InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(),
                    "Normal placement consumes the one saved retort");
        }
        SteelRetortBlockEntity installed = TestStackData.getBlockEntity(h, FRONT);
        installed.processTick();
        h.assertTrue(installed.inspection().formed() && !installed.quarantined() && installed != first
                        && installed.saveWithFullMetadata().getCompound(STATE).equals(saved.getCompound(STATE)),
                "Same-tick replacement cannot consume the next step or alter the held charge");
        h.runAfterDelay(336, () -> {
            h.assertTrue(ItemStack.matches(drain(h, installed, 1).get(0), new ItemStack(SteelContent.STEEL_INGOT.get())),
                    "All paid steps survive normal removal and placement");
            System.out.println("STEEL_RECAST_RECOVERY_PASS short_ug=125 returned=1 bodies=1 FE=6400 ingots=1");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void invalidSavedCastingWorkIsRecoverableButNeverRunnable(GameTestHelper h) {
        var retort = build(h, FRONT, Direction.NORTH);
        put(h, items(retort), 0, packet(INGOT));
        fund(h, power(retort), HEAT);
        retort.processTick();
        var valid = retort.saveWithFullMetadata();
        h.assertTrue(retort.progress() == 1 && valid.getCompound(STATE).getInt("RecastPaidFE") == 16,
                "Start with a genuine paid casting step");
        for (String change : List.of("payment", "unpaid", "progress", "tick", "clock", "future", "mode", "definition", "recipe", "tag", "fuel", "charge")) {
            var damaged = valid.copy();
            var state = damaged.getCompound(STATE);
            var batch = state.getCompound("Batch");
            var entries = state.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
            switch (change) {
                case "payment" -> state.putInt("RecastPaidFE", 32);
                case "unpaid" -> state.remove("RecastPaidFE");
                case "progress" -> batch.putInt("Progress", 400);
                case "tick" -> state.remove("LastProcessTick");
                case "clock" -> state.putLong("LastProcessTick", -5);
                case "future" -> state.putLong("LastProcessTick", h.getLevel().getGameTime() + 1);
                case "mode" -> batch.getCompound("InputSnapshot").putString("Mode", "CARBURIZING");
                case "definition" -> batch.getCompound("Definition").putInt("Duration", 399);
                case "recipe" -> batch.putString("Recipe", "astratech:other");
                case "tag" -> entries.getCompound(0).putString("Unexpected", "preserve");
                case "fuel" -> {
                    var carbon = TestStackData.save(new ItemStack(Items.CHARCOAL));
                    carbon.putInt("Slot", 1);
                    entries.add(carbon);
                }
                case "charge" -> {
                    var other = TestStackData.save(packet(INGOT + 125));
                    other.putInt("Slot", 0);
                    entries.set(0, other);
                }
            }
            var immutable = state.copy();
            retort.loadCustomOnly(damaged, h.getLevel().registryAccess());
            retort.processTick();
            h.assertTrue(retort.quarantined() && retort.progress() == 0 && power(retort).receiveEnergy(16, false) == 0
                            && items(retort).getStackInSlot(0).isEmpty() && items(retort).extractItem(2, 64, false).isEmpty()
                            && immutable.equals(state) && retort.saveWithFullMetadata().getCompound(STATE).equals(immutable),
                    "Invalid casting state is entirely opaque and remains recoverable after " + change);
        }
        reloadInPlace(h, retort, valid);
        retort.processTick();
        h.assertTrue(valid.getCompound(STATE).equals(retort.saveWithFullMetadata().getCompound(STATE)),
                "The unmodified saved job retains its original single step");
        // Chunk loads first decode a detached entity. Validate its clock as soon as the world is attached.
        var future = valid.copy();
        future.getCompound(STATE).putLong("LastProcessTick", h.getLevel().getGameTime() + 1);
        var pos = retort.getBlockPos();
        var detached = (SteelRetortBlockEntity) BlockEntity.loadStatic(pos, retort.getBlockState(), future);
        h.getLevel().removeBlockEntity(pos);
        h.getLevel().setBlockEntity(detached);
        h.assertTrue(detached.quarantined() && detached.progress() == 0, "Reject future work when the server clock first becomes available");
        h.runAfterDelay(3, () -> {
            h.assertTrue(detached.quarantined() && detached.progress() == 0 && power(detached).receiveEnergy(16, false) == 0
                            && future.getCompound(STATE).equals(detached.saveWithFullMetadata().getCompound(STATE)),
                    "Waiting for the claimed future tick cannot re-enable a damaged heat");
            h.succeed();
        });
    }

    private static void face(ServerPlayer player, SteelRetortBlockEntity retort) {
        BlockPos pos = retort.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() - 2.5);
        player.setYRot(0);
    }

    private static void click(GameTestHelper h, ServerPlayer player, SteelRetortBlockEntity retort, ItemStack held) {
        var pos = retort.getBlockPos();
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0, -0.5), Direction.NORTH, pos, false);
        h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                        .consumesAction() && held.isEmpty(), "Complete the survival retort interaction");
    }

    private static SteelRetortBlockEntity build(GameTestHelper h, BlockPos pos, Direction front) {
        for (int y = -1; y <= 1; y++) for (int d = 0; d <= 2; d++) for (int x = -1; x <= 1; x++) {
            if (y == 0 && d == 0 && x == 0) continue;
            var block = d == 1 && x == 0 && y == 0 ? Blocks.AIR
                    : d == 1 && x == 0 && y == 1 ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : ModContent.KILN_BRICKS.get();
            h.setBlock(pos.offset(x, y, 0).relative(front.getOpposite(), d), block.defaultBlockState());
        }
        h.setBlock(pos, SteelContent.STEEL_RETORT.get().defaultBlockState().setValue(SteelRetortBlock.FACING, front));
        SteelRetortBlockEntity retort = TestStackData.getBlockEntity(h, pos);
        h.assertTrue(retort.inspection().formed(), "The 3 by 3 kiln-brick retort is complete at " + pos);
        return retort;
    }

    private static IItemHandler items(SteelRetortBlockEntity be) {
        return be.getCapability(ForgeCapabilities.ITEM_HANDLER, be.getBlockState().getValue(SteelRetortBlock.FACING))
                .orElseThrow(IllegalStateException::new);
    }

    private static IEnergyStorage power(SteelRetortBlockEntity be) {
        return be.getCapability(ForgeCapabilities.ENERGY, be.getBlockState().getValue(SteelRetortBlock.FACING))
                .orElseThrow(IllegalStateException::new);
    }

    private static void put(GameTestHelper h, IItemHandler port, int slot, ItemStack stack) {
        var before = port.getStackInSlot(slot).copy();
        var copy = stack.copy();
        h.assertTrue(port.isItemValid(slot, stack) && port.insertItem(slot, stack, true).isEmpty()
                        && ItemStack.matches(before, port.getStackInSlot(slot)) && ItemStack.matches(copy, stack),
                "Simulated input preserves both inventory and sender");
        h.assertTrue(port.insertItem(slot, stack, false).isEmpty() && ItemStack.matches(copy, stack),
                "Accept one charge without mutating the sender's argument");
    }

    private static void reject(GameTestHelper h, SteelRetortBlockEntity be, int slot, ItemStack stack) {
        var port = items(be);
        var before = be.saveWithFullMetadata().getCompound(STATE);
        ItemStack copy = stack.copy();
        h.assertTrue(!port.isItemValid(slot, stack)
                        && ItemStack.matches(copy, port.insertItem(slot, stack, true))
                        && ItemStack.matches(copy, port.insertItem(slot, stack, false)) && ItemStack.matches(copy, stack)
                        && before.equals(be.saveWithFullMetadata().getCompound(STATE)),
                "The rejected packet stays with its owner, leaving the retort untouched");
    }

    private static int fund(GameTestHelper h, IEnergyStorage fe, int amount) {
        int left = amount;
        while (left > 0) {
            int before = fe.getEnergyStored();
            int expected = Math.min(left, 512);
            h.assertTrue(fe.receiveEnergy(left, true) == expected && fe.getEnergyStored() == before
                            && fe.receiveEnergy(left, false) == expected && fe.getEnergyStored() == before + expected,
                    "One bounded, paid FE transfer");
            left -= expected;
        }
        return amount;
    }

    private static void blockOutputs(CompoundTag saved) {
        var entries = saved.getCompound(STATE).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        for (int i = 2; i < SteelRetortBlockEntity.SLOTS; i++) {
            var blocker = TestStackData.save(new ItemStack(Items.DIRT, 64));
            blocker.putInt("Slot", i);
            entries.add(blocker);
        }
    }

    private static void clear(GameTestHelper h, SteelRetortBlockEntity be, int slot) {
        h.assertTrue(ItemStack.matches(items(be).extractItem(slot, 64, false), new ItemStack(Items.DIRT, 64)),
                "All blocking items are recoverable");
    }

    private static void assertBlocked(GameTestHelper h, SteelRetortBlockEntity be, int progress, int energy, ItemStack feed) {
        h.assertTrue(be.result() == MaterialProcessRuntime.Result.OUTPUT_BLOCKED && be.progress() == progress
                        && power(be).getEnergyStored() == energy && ItemStack.matches(items(be).getStackInSlot(0), feed),
                "An obstructed transaction holds the complete charge and payment");
    }

    private static void assertStale(GameTestHelper h, IItemHandler port, IEnergyStorage fe) {
        h.assertTrue(!fe.canReceive() && fe.getEnergyStored() == 0 && fe.receiveEnergy(16, false) == 0
                        && !port.insertItem(0, packet(125L), false).isEmpty()
                        && port.getStackInSlot(0).isEmpty() && port.extractItem(2, 64, false).isEmpty(),
                "A previously issued capability cannot change or retrieve retained material or power");
    }

    private static void reloadInPlace(GameTestHelper h, SteelRetortBlockEntity be, CompoundTag tag) {
        var old = items(be);
        var oldPower = power(be);
        var before = tag.copy();
        be.loadCustomOnly(tag, h.getLevel().registryAccess());
        h.assertTrue(!be.quarantined() && tag.equals(before)
                        && be.saveWithFullMetadata().getCompound(STATE).equals(before.getCompound(STATE)),
                "An in-place reload preserves the complete casting state without rewriting its input");
        assertStale(h, old, oldPower);
    }

    private static SteelRetortBlockEntity reload(GameTestHelper h, SteelRetortBlockEntity old, CompoundTag tag) {
        var oldItems = items(old);
        var oldPower = power(old);
        var current = (SteelRetortBlockEntity) BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), tag);
        h.getLevel().removeBlockEntity(old.getBlockPos());
        h.getLevel().setBlockEntity(current);
        h.assertTrue(!current.quarantined() && current.inspection().formed(), "The casting job reloads as an operational retort");
        assertStale(h, oldItems, oldPower);
        return current;
    }

    private static List<ItemStack> drain(GameTestHelper h, SteelRetortBlockEntity retort, int expected) {
        IItemHandler output = items(retort);
        List<ItemStack> result = new ArrayList<>();
        h.assertTrue(output.getStackInSlot(0).isEmpty() && output.getStackInSlot(1).isEmpty()
                        && retort.progress() == 0 && power(retort).getEnergyStored() == 0, "A paid heat leaves no pending work");
        for (int i = 2; i < output.getSlots(); i++) {
            ItemStack preview = output.extractItem(i, 64, true);
            h.assertTrue(ItemStack.matches(preview, output.getStackInSlot(i)), "Preview the complete unchanged stack");
            ItemStack extracted = output.extractItem(i, 64, false);
            h.assertTrue(ItemStack.matches(preview, extracted) && output.getStackInSlot(i).isEmpty(),
                    "Each output can be collected only once");
            if (!extracted.isEmpty()) result.add(extracted);
        }
        h.assertTrue(result.size() == expected, "Expected " + expected + " product stacks but got " + result.size());
        return result;
    }

    private static ItemStack remove(List<ItemStack> batch, Predicate<ItemStack> match) {
        ItemStack found = batch.stream().filter(match).findFirst().orElseThrow();
        batch.remove(found);
        return found;
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger steel(long mass) { return MaterialLedger.of(SteelMaterials.steelLot(), mass); }
    private static ItemStack packet(long mass) { return ImpurityMaterials.create(steel(mass)); }
}
