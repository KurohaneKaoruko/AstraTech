package org.astratech.gametest;

import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.util.NonNullConsumer;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.aluminium.AluminiumCellBlock;
import org.astratech.content.aluminium.AluminiumCellEntity;
import org.astratech.content.aluminium.AluminiumContent;
import org.astratech.content.aluminium.AluminiumProcess;
import org.astratech.content.ceramics.CeramicsContent;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electricgrid.ElectricGridContent;
import org.astratech.content.electricgrid.EnergyLinkBlock;
import org.astratech.content.electricgrid.EnergyLinkEntity;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Real blocks, paid work, original lots and Forge capability lifecycle acceptance. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class AluminiumCellGameTests {
    private static final BlockPos POS = new BlockPos(4, 2, 4);
    private static final String STATE = AluminiumCellEntity.STATE_KEY;
    private static final int TICKS = 2_400;
    private static final int RATE = 96;
    private static final int TOTAL_FE = 230_400;
    private static final long G = 1_000_000L;
    private AluminiumCellGameTests() { }

    @GameTest(template = "empty", batch = "aluminium_cell_contract")
    public static void independentFiveByThreePotRotatesAndItsFrontTerminalsActuallySupplyPower(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            for (Direction front : Direction.Plane.HORIZONTAL) {
                var cell = build(h, front);
                Charge charge = charge();
                insert(h, cell, charge);
                h.assertTrue(cell.inspect().formed(), "Independent complete 5 by 3 pot forms facing " + front);
                BlockPos[] missing = {at(front, 0, -1, 1), at(front, 0, 1, 1), at(front, -1, 0, 0)};
                for (BlockPos pos : missing) {
                    var previous = h.getBlockState(pos);
                    h.setBlock(pos, Blocks.AIR);
                    h.assertTrue(!cell.inspect().formed(), "Missing real cathode, hood or front terminal prevents formation");
                    h.setBlock(pos, previous);
                }
                for (BlockPos pos : List.of(at(front, 0, 0, 1), at(front, 0, 2, 1))) {
                    h.setBlock(pos, Blocks.STONE);
                    h.assertTrue(!cell.inspect().formed(), "The bath chamber and exhaust must remain open");
                    h.setBlock(pos, Blocks.AIR);
                }
                BlockPos terminalPos = at(front, -1, 0, 0);
                var terminalState = h.getBlockState(terminalPos);
                h.setBlock(terminalPos, terminalState.setValue(EnergyLinkBlock.FACING, front));
                h.assertTrue(!cell.inspect().formed(), "A terminal pointing away from the controller is invalid");
                h.setBlock(terminalPos, terminalState);
                var terminal = (EnergyLinkEntity) h.getBlockEntity(terminalPos);
                nextTick(h);
                var actualPort = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY,
                        h.absolutePos(terminalPos), Direction.DOWN);
                h.assertTrue(actualPort != null && actualPort.receiveEnergy(128, false) == 128,
                        "Real registered front conduit receives the source pulse");
                terminal.tick();
                int delivered = terminal.deliveredThisTick();
                h.assertTrue(delivered >= RATE && delivered + terminal.stored() + terminal.dissipatedThisTick() == 128
                                && cell.power().getEnergyStored() == delivered,
                        "The adjacent directional conduit actually transfers FE into the controller and accounts for heating");
                cell.processTick();
                h.assertTrue(cell.progress() == 1 && state(cell).getInt("PaidFe") == RATE
                                && cell.power().getEnergyStored() == delivered - RATE,
                        "Conduit-delivered FE funds a real electrolysis step facing " + front);
                // Empty recovered conduit bodies from fixture damage are outside the material assertion.
                discardNearbyDrops(h);
            }
            h.succeed();
        } finally {
            // Manual machine steps must never advance another GameTest deadline.
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }

    @GameTest(template = "empty", batch = "aluminium_cell_natural", timeoutTicks = 4_000)
    public static void naturalTickerPaysAll2400StepsBeforeOneFreeConservingCommit(GameTestHelper h) {
        var cell = build(h, Direction.NORTH);
        Charge charge = charge();
        insert(h, cell, charge);
        int[] supplied = {0};
        boolean[] sawPaidReservation = {false};
        long start = h.getLevel().getGameTime();
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First natural server tick"))
                .thenExecuteFor(TICKS + 5, () -> {
                    if (supplied[0] < TOTAL_FE) {
                        h.assertTrue(cell.power().receiveEnergy(RATE, false) == RATE, "One natural tick receives 96 FE");
                        supplied[0] += RATE;
                    }
                    CompoundTag current = state(cell);
                    if (!cell.items().getStackInSlot(0).isEmpty()) {
                        h.assertTrue(current.getInt("PaidFe") + cell.power().getEnergyStored() == supplied[0],
                                "Every supplied FE remains either stored or paid while the charge is reserved");
                        assertNoOutputs(h, cell);
                        h.assertTrue(current.getInt("PaidFe") == cell.progress() * RATE, "Actual paid progress is exact");
                        if (cell.progress() == TICKS) {
                            sawPaidReservation[0] = true;
                            h.assertTrue(supplied[0] == TOTAL_FE && cell.power().getEnergyStored() == 0,
                                    "All 2400 steps are paid before the separate free commit");
                        }
                    }
                })
                .thenExecute(() -> {
                    h.assertTrue(supplied[0] == TOTAL_FE && sawPaidReservation[0], "Natural ticker exposed the complete paid reservation");
                    assertCompleted(h, cell, charge);
                }).thenSucceed();
    }

    @GameTest(template = "empty", batch = "aluminium_cell_contract")
    public static void noPowerMissingHoodAndFullOutputsPreservePaidProgressThroughReload(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            var cell = build(h, Direction.NORTH);
            Charge charge = charge();
            insert(h, cell, charge);
            paidSteps(h, cell, 17);
            nextTick(h);
            CompoundTag before = state(cell);
            cell.processTick();
            h.assertTrue(cell.result() == AluminiumCellEntity.Result.NEEDS_FE && state(cell).equals(before),
                    "Power loss keeps the exact reserved charge, clocks and 17 paid steps");
            h.setBlock(at(Direction.NORTH, 0, 1, 1), Blocks.AIR);
            h.assertTrue(cell.power().receiveEnergy(RATE, false) == RATE, "Funding can wait safely while hood is missing");
            before = state(cell);
            cell.processTick();
            h.assertTrue(cell.result() == AluminiumCellEntity.Result.NEEDS_STRUCTURE && state(cell).equals(before),
                    "Missing hood neither consumes stored FE nor deletes paid progress");
            reloadSame(h, cell);
            h.assertTrue(state(cell).equals(before), "Reload preserves a structurally paused paid charge");
            h.setBlock(at(Direction.NORTH, 0, 1, 1), AluminiumContent.HOOD.get());
            cell.processTick();
            h.assertTrue(cell.progress() == 18, "Restored hood resumes the already funded next step");
            fillOutputs(h, cell);
            nextTick(h);
            h.assertTrue(cell.power().receiveEnergy(RATE, false) == RATE, "The paused output fixture has a genuine next payment");
            before = state(cell);
            cell.processTick();
            h.assertTrue(cell.result() == AluminiumCellEntity.Result.OUTPUT_BLOCKED && state(cell).equals(before),
                    "All eight occupied output slots preserve exact inputs and paid work");
            reloadSame(h, cell);
            h.assertTrue(state(cell).equals(before), "Full-output pause survives real entity load");
            clearOutputs(h, cell);
            paidSteps(h, cell, TICKS - 18);
            h.assertTrue(cell.progress() == TICKS && cell.power().getEnergyStored() == 0, "Only the remaining paid steps were charged");
            assertNoOutputs(h, cell);
            nextTick(h);
            cell.processTick();
            assertCompleted(h, cell, charge);
            CompoundTag completed = state(cell);
            cell.processTick();
            h.assertTrue(state(cell).equals(completed), "Same-tick completion cannot deliver a second product set");
            h.succeed();
        } finally {
            // Manual machine steps must never advance another GameTest deadline.
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }

    @GameTest(template = "empty", batch = "aluminium_cell_contract")
    public static void ordinarySurvivalDismantleAndPlacementKeepExactLotEnergyAndPaidWork(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            var cell = build(h, Direction.NORTH);
            Charge charge = charge();
            insert(h, cell, charge);
            paidSteps(h, cell, 137);
            h.assertTrue(cell.power().receiveEnergy(211, false) == 211, "The saved body also contains real unspent FE");
            CompoundTag saved = cell.saveWithFullMetadata();
            var oldItems = cell.items();
            var oldPower = cell.power();
            BlockEntity decoded = BlockEntity.loadStatic(cell.getBlockPos(), cell.getBlockState(), saved.copy());
            h.assertTrue(decoded instanceof AluminiumCellEntity, "Real registry decoder restores the cell entity type");
            h.getLevel().removeBlockEntity(cell.getBlockPos());
            h.getLevel().setBlockEntity(decoded);
            decoded.onLoad();
            assertExpired(h, oldItems, oldPower);
            var restored = (AluminiumCellEntity) decoded;
            h.assertTrue(state(restored).equals(saved.getCompound(STATE)), "Decoded entity preserves every saved material and payment field");
            restored.processTick();
            h.assertTrue(state(restored).equals(saved.getCompound(STATE)), "Save/reload cannot replay the last paid world tick");
            oldItems = restored.items();
            oldPower = restored.power();
            h.getLevel().destroyBlock(restored.getBlockPos(), true);
            restored.recover();
            var dropped = drops(h, restored);
            h.assertTrue(dropped.size() == 1, "Ordinary destruction yields exactly one full saved controller body");
            ItemStack body = dropped.get(0).getItem().copy();
            h.assertTrue(TestStackData.blockEntityData(body).get(STATE).equals(saved.get(STATE)),
                    "The normal block drop carries the exact paid state");
            dropped.get(0).discard();
            assertExpired(h, oldItems, oldPower);
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                BlockPos support = restored.getBlockPos().below();
                player.setPos(support.getX() + .5, support.getY() + 1, support.getZ() - 2.5);
                player.setYRot(0);
                player.setItemInHand(InteractionHand.MAIN_HAND, body);
                var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
                h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit))
                                .consumesAction() && body.isEmpty(), "Normal survival placement consumes the sole saved body");
            }
            AluminiumCellEntity placed = TestStackData.getBlockEntity(h, POS);
            h.assertTrue(placed != restored && !placed.quarantined() && placed.inspect().formed()
                            && state(placed).equals(saved.getCompound(STATE)), "Survival replacement restores the actual material, salt and FE");
            placed.processTick();
            h.assertTrue(state(placed).equals(saved.getCompound(STATE)), "Placement in the same tick cannot replay paid progress");
            // Spend the 211 stored FE first, then supply precisely the remaining total.
            paidSteps(h, placed, TICKS - 137);
            h.assertTrue(placed.power().getEnergyStored() == 0, "All 211 stored FE contribute to the exact remaining step payments");
            fillOutputs(h, placed);
            nextTick(h);
            CompoundTag fullyPaid = state(placed);
            placed.processTick();
            h.assertTrue(placed.result() == AluminiumCellEntity.Result.OUTPUT_BLOCKED && state(placed).equals(fullyPaid),
                    "A completely paid batch can wait for output space without another charge");
            reloadSame(h, placed);
            h.assertTrue(state(placed).equals(fullyPaid), "The 2400-step blocked commit reservation survives reload");
            clearOutputs(h, placed);
            placed.processTick();
            assertCompleted(h, placed, charge);
            h.succeed();
        } finally {
            // Manual machine steps must never advance another GameTest deadline.
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }

    @GameTest(template = "empty", batch = "aluminium_cell_contract")
    public static void simulationShared512BudgetSameTickAndLifecycleLeasesStayExact(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            var cell = build(h, Direction.NORTH);
            Charge charge = charge();
            CompoundTag empty = state(cell);
            h.assertTrue(cell.items().insertItem(0, charge.feed().copy(), true).isEmpty()
                            && cell.power().receiveEnergy(512, true) == 512
                            && cell.items().extractItem(3, 64, true).isEmpty() && state(cell).equals(empty),
                    "Simulated insertion, receipt and extraction leave every saved field unchanged");
            insert(h, cell, charge);
            var fromNorth = capability(h, cell, Direction.NORTH);
            var fromSouth = capability(h, cell, Direction.SOUTH);
            var unsided = capability(h, cell, null);
            h.assertTrue(fromNorth.receiveEnergy(73, false) == 73 && fromSouth.receiveEnergy(139, false) == 139
                            && unsided.receiveEnergy(300, false) == 300, "All queried sides share exactly 512 FE for the world tick");
            for (Direction side : Direction.values()) {
                h.assertTrue(capability(h, cell, side).receiveEnergy(512, false) == 0, "Repeated side queries cannot reset receipt budget");
            }
            h.assertTrue(capability(h, cell, null).receiveEnergy(1, true) == 0 && cell.power().extractEnergy(1, false) == 0,
                    "Unsided simulation cannot evade the budget or recover already stored work FE");
            var oldItems = cell.items();
            var oldPower = cell.power();
            CompoundTag funded = state(cell);
            reloadSame(h, cell);
            assertExpired(h, oldItems, oldPower);
            h.assertTrue(state(cell).equals(funded) && capability(h, cell, Direction.UP).receiveEnergy(1, false) == 0,
                    "Reload preserves the shared same-tick receive budget");
            cell.processTick();
            h.assertTrue(cell.progress() == 1 && cell.power().getEnergyStored() == 416, "One real step spends exactly 96 FE");
            CompoundTag paid = state(cell);
            for (int i = 0; i < 7; i++) {
                cell.processTick();
                AluminiumCellEntity.tick(h.getLevel(), cell.getBlockPos(), cell.getBlockState(), cell);
            }
            h.assertTrue(state(cell).equals(paid), "Mixed direct and registered ticker calls advance once per world tick");
            oldItems = cell.items(); oldPower = cell.power();
            h.setBlock(POS, cell.getBlockState().setValue(AluminiumCellBlock.FACING, Direction.EAST));
            assertExpired(h, oldItems, oldPower);
            oldItems = cell.items(); oldPower = cell.power();
            h.setBlock(POS, cell.getBlockState().setValue(AluminiumCellBlock.FACING, Direction.NORTH));
            assertExpired(h, oldItems, oldPower);
            oldItems = cell.items(); oldPower = cell.power();
            cell.onChunkUnloaded();
            assertExpired(h, oldItems, oldPower);
            cell.onLoad();
            assertExpired(h, oldItems, oldPower);
            h.assertTrue(state(cell).equals(paid), "Rotation and unload/load preserve paid state while expiring old handles");
            oldItems = cell.items(); oldPower = cell.power();
            cell.setRemoved();
            assertExpired(h, oldItems, oldPower);
            h.succeed();
        } finally {
            // Manual machine steps must never advance another GameTest deadline.
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }

    @GameTest(template = "empty", batch = "aluminium_cell_contract")
    public static void malformedStateRemainsOpaqueWithExactRawPayloadAndOneRecoveryBody(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            var cell = build(h, Direction.NORTH);
            insert(h, cell, charge());
            paidSteps(h, cell, 3);
            CompoundTag good = cell.saveWithFullMetadata();
            Tag last = null;
            for (int variant = 0; variant < 23; variant++) {
                CompoundTag saved = good.copy();
                CompoundTag value = saved.getCompound(STATE);
                CompoundTag inv = value.getCompound("Inventory");
                ListTag entries = inv.getList("Items", Tag.TAG_COMPOUND);
                switch (variant) {
                    case 0 -> value.putString("FutureState", "preserve");
                    case 1 -> value.putInt("Version", 99);
                    case 2 -> value.putString("Model", "future_model");
                    case 3 -> value.putInt("ProgramCelsius", 959);
                    case 4 -> value.putInt("WorkTicks", 2_399);
                    case 5 -> value.putInt("FePerTick", 95);
                    case 6 -> value.putInt("Energy", 64_001);
                    case 7 -> value.putInt("PaidFe", 3 * RATE + 1);
                    case 8 -> value.putInt("ReceivedThisTick", 513);
                    case 9 -> value.putLong("LastProcessTick", h.getLevel().getGameTime() + 100);
                    case 10 -> value.putLong("ReceiveTick", h.getLevel().getGameTime() + 100);
                    case 11 -> value.putLong("ReceiveTick", Long.MIN_VALUE);
                    case 12 -> value.putLong("LastProcessTick", Long.MIN_VALUE);
                    case 13 -> inv.putInt("Size", 12);
                    case 14 -> entries.getCompound(0).putInt("Slot", 11);
                    case 15 -> entries.add(entries.getCompound(0).copy());
                    case 16 -> entries.getCompound(0).putString("FutureItemField", "retain");
                    case 17 -> {
                        CompoundTag illegal = new ItemStack(Items.DIAMOND).save(new CompoundTag());
                        illegal.putInt("Slot", 3); entries.add(illegal);
                    }
                    case 18 -> value.getCompound("Batch").getCompound("Definition").putString("Changed", "retain");
                    case 19 -> value.getCompound("Batch").getCompound("InputSnapshot").putString("Changed", "retain");
                    case 20 -> value.getCompound("Batch").putString("FutureWork", "retain");
                    case 21 -> { ListTag bad = new ListTag(); bad.add(StringTag.valueOf("future")); inv.put("Items", bad); }
                    case 22 -> saved.put(STATE, StringTag.valueOf("opaque future aluminium state"));
                    default -> throw new AssertionError();
                }
                last = saved.get(STATE).copy();
                var oldItems = cell.items(); var oldPower = cell.power();
                cell.loadCustomOnly(saved, h.getLevel().registryAccess());
                cell.processTick();
                assertExpired(h, oldItems, oldPower);
                h.assertTrue(cell.quarantined() && cell.progress() == 0 && cell.power().receiveEnergy(512, false) == 0
                                && cell.items().insertItem(0, charge().feed(), false).getCount() == 1
                                && cell.saveWithFullMetadata().get(STATE).equals(last),
                        "Malformed variant " + variant + " remains powerless and preserves the original raw tag");
                for (int slot = 0; slot < 11; slot++) h.assertTrue(cell.items().getStackInSlot(slot).isEmpty(), "No quarantined material escapes");
            }
            h.getLevel().destroyBlock(cell.getBlockPos(), true);
            cell.recover();
            var bodies = drops(h, cell);
            h.assertTrue(bodies.size() == 1 && TestStackData.blockEntityData(bodies.get(0).getItem()).get(STATE).equals(last),
                    "One ordinary recovery body preserves even non-compound opaque state verbatim");
            h.succeed();
        } finally {
            // Manual machine steps must never advance another GameTest deadline.
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }

    @GameTest(template = "empty", batch = "aluminium_cell_contract")
    public static void realForgeInvalidationCallbacksCannotSpendPartialLoadOrRecoverTwice(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            var cell = build(h, Direction.NORTH);
            insert(h, cell, charge());
            paidSteps(h, cell, 19);
            CompoundTag saved = cell.saveWithFullMetadata();
            var staleItems = cell.items(); var stalePower = cell.power();
            int[] callbacks = {0};
            NonNullConsumer<LazyOptional<IItemHandler>> listener = ignored -> {
                callbacks[0]++;
                h.assertTrue(cell.saveWithFullMetadata().get(STATE).equals(saved.get(STATE)) && cell.progress() == 19,
                        "Real invalidation observer sees the complete reloaded paid state");
                cell.processTick();
                assertExpired(h, staleItems, stalePower);
            };
            cell.getCapability(ForgeCapabilities.ITEM_HANDLER, null).addListener(listener);
            cell.loadCustomOnly(saved, h.getLevel().registryAccess());
            h.assertTrue(callbacks[0] == 1 && drops(h, cell).isEmpty()
                            && cell.saveWithFullMetadata().get(STATE).equals(saved.get(STATE)),
                    "Actual Forge load notification causes no premature work or body");
            var recoveryItems = cell.items(); var recoveryPower = cell.power();
            int[] recoverCallbacks = {0};
            NonNullConsumer<LazyOptional<IItemHandler>> recoveryListener = ignored -> {
                recoverCallbacks[0]++;
                h.assertTrue(cell.saveWithFullMetadata().get(STATE).equals(saved.get(STATE)), "Recovery observer first sees coherent paid state");
                cell.processTick(); cell.recover(); cell.recover();
                assertExpired(h, recoveryItems, recoveryPower);
            };
            cell.getCapability(ForgeCapabilities.ITEM_HANDLER, null).addListener(recoveryListener);
            h.assertTrue(recoverCallbacks[0] == 0, "The new listener attaches to a live optional");
            cell.loadCustomOnly(saved, h.getLevel().registryAccess());
            h.assertTrue(recoverCallbacks[0] == 1 && drops(h, cell).size() == 1, "Reentrant recovery produces exactly one paid body");
            h.assertTrue(TestStackData.blockEntityData(drops(h, cell).get(0).getItem()).get(STATE).equals(saved.get(STATE)),
                    "Callback recovery retains all original inputs, bath and paid work");
            CompoundTag released = cell.saveWithFullMetadata();
            h.assertTrue(released.getCompound(STATE).getBoolean("Released"), "Recovered old entity persists its released marker");
            cell.loadCustomOnly(released, h.getLevel().registryAccess());
            cell.recover();
            h.getLevel().destroyBlock(cell.getBlockPos(), true);
            cell.recover();
            h.assertTrue(drops(h, cell).size() == 1, "Reloading a released old block cannot recover a second paid body");
            Reference.reachabilityFence(listener);
            Reference.reachabilityFence(recoveryListener);
            h.succeed();
        } finally {
            // Manual machine steps must never advance another GameTest deadline.
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }

    @GameTest(template = "empty", batch = "aluminium_cell_contract")
    public static void genericFurnaceOnlyFinishesFaithfulReservedLegacyAluminiumAndNeverStartsAnother(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            MineralPlantEntity furnace = buildFurnace(h);
            ItemStack feed = packet(MaterialCatalog.ALUMINIUM_OXIDE, 204 * G);
            ItemStack carbon = packet(MaterialDefinitions.pureElement("carbon"), 36 * G);
            var plan = MineralProcesses.react(feed, carbon);
            h.assertTrue(plan != null && plan.definition().id().equals(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("astratech", "mineral/aluminium_oxide"))
                            && plan.ticks() == 600 && plan.definition().durationTicks() == 599,
                    "The compatibility fixture uses the actual historical 600-payment recipe");
            furnace.items().insertItem(0, feed.copy(), false);
            furnace.items().insertItem(1, carbon.copy(), false);
            h.assertTrue(furnace.power().receiveEnergy(1_000, false) == 1_000, "New-run refusal has real available power");
            nextTick(h);
            MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            h.assertTrue(furnace.progress() == 0 && furnace.power().getEnergyStored() == 1_000,
                    "A new generic-furnace aluminium run cannot begin");
            // Constructed compatibility fixture from the old recipe fingerprint, actual inputs and 100 paid steps.
            // It is deliberately identified as a fixture instead of being represented as a historical world save.
            ItemStackHandler inventory = new ItemStackHandler(10);
            inventory.setStackInSlot(0, feed.copy()); inventory.setStackInSlot(1, carbon.copy());
            CompoundTag snapshot = new CompoundTag();
            snapshot.put("Input0", feed.save(new CompoundTag())); snapshot.put("Input1", carbon.save(new CompoundTag()));
            ProcessingBatch legacyBatch = new ProcessingBatch();
            for (int i = 0; i < 100; i++) {
                h.assertTrue(legacyBatch.tickSnapshot(plan.definition().id(), plan.definition().fingerprint(), snapshot, 599,
                                true, true, true, () -> { throw new AssertionError("Legacy fixture must not commit"); })
                                == ProcessingBatch.TickResult.PROGRESSED, "Constructed legacy reservation contains 100 paid steps");
            }
            CompoundTag legacy = furnace.saveWithFullMetadata();
            legacy.put("Inventory", inventory.serializeNBT()); legacy.put("Batch", legacyBatch.save(h.getLevel().registryAccess()));
            legacy.putInt("Energy", 16_000); legacy.putInt("ProcessMode", 0); legacy.putInt("Received", 0);
            legacy.putLong("ReceivedAt", h.getLevel().getGameTime()); legacy.putLong("WorkedAt", h.getLevel().getGameTime());
            furnace.loadCustomOnly(legacy, h.getLevel().registryAccess());
            MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            h.assertTrue(furnace.progress() == 100 && furnace.power().getEnergyStored() == 16_000, "Saved WorkedAt blocks replay on load");
            for (int i = 0; i < 500; i++) {
                nextTick(h);
                MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            }
            h.assertTrue(furnace.progress() == 0 && furnace.power().getEnergyStored() == 0
                            && furnace.items().getStackInSlot(0).isEmpty() && furnace.items().getStackInSlot(1).isEmpty(),
                    "The exact reserved legacy batch finishes once using only its remaining 16000 FE");
            List<ItemStack> products = new ArrayList<>();
            for (int slot = 2; slot < 10; slot++) {
                ItemStack result = furnace.items().extractItem(slot, 64, false);
                if (!result.isEmpty()) products.add(result);
            }
            h.assertTrue(products.size() == 2 && AluminiumProcess.read(products.get(0)).equals(amount(AluminiumProcess.ALUMINIUM, 108 * G))
                            && AluminiumProcess.read(products.get(1)).equals(amount(MaterialCatalog.CARBON_DIOXIDE, 132 * G)),
                    "Legacy compatibility emits its original exact aluminium and carbon-dioxide lots");
            CompoundTag queued = furnace.saveWithFullMetadata();
            queued.put("Inventory", inventory.serializeNBT()); queued.put("Batch", new CompoundTag()); queued.putInt("Energy", 1_024);
            queued.putLong("WorkedAt", h.getLevel().getGameTime());
            furnace.loadCustomOnly(queued, h.getLevel().registryAccess());
            for (int i = 0; i < 3; i++) { nextTick(h); MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace); }
            h.assertTrue(furnace.progress() == 0 && furnace.power().getEnergyStored() == 1_024
                            && ItemStack.matches(furnace.items().getStackInSlot(0), feed)
                            && ItemStack.matches(furnace.items().getStackInSlot(1), carbon),
                    "After finishing legacy work, a fresh unreserved queued aluminium charge is also refused without losses");
            h.succeed();
        } finally {
            // Manual machine steps must never advance another GameTest deadline.
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(originalTime);
        }
    }

    /** Independent blueprint. Never generates its placement from the implementation requirements list. */
    private static AluminiumCellEntity build(GameTestHelper h, Direction front) {
        for (int x = 0; x <= 8; x++) for (int y = 1; y <= 5; y++) for (int z = 0; z <= 8; z++)
            h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        discardNearbyDrops(h);
        for (int x = -2; x <= 2; x++) for (int z = 0; z <= 2; z++) {
            h.setBlock(at(front, x, -1, z), z == 1 && Math.abs(x) < 2
                    ? AluminiumContent.CATHODE_LINING.get() : CeramicsContent.MULLITE_BRICKS.get());
            if (x == 0 && z == 0 || z == 1 && Math.abs(x) < 2) continue;
            if (z == 0 && Math.abs(x) == 1) {
                Direction output = x < 0 ? front.getClockWise() : front.getCounterClockWise();
                h.setBlock(at(front, x, 0, z), ElectricGridContent.CONDUIT.get().defaultBlockState().setValue(EnergyLinkBlock.FACING, output));
            } else h.setBlock(at(front, x, 0, z), CeramicsContent.MULLITE_BRICKS.get());
        }
        h.setBlock(at(front, 0, 1, 1), AluminiumContent.HOOD.get());
        h.setBlock(POS, AluminiumContent.CELL.get().defaultBlockState().setValue(AluminiumCellBlock.FACING, front));
        AluminiumCellEntity cell = TestStackData.getBlockEntity(h, POS);
        h.assertTrue(cell != null && cell.inspect().formed() && cell.items().getSlots() == 11, "Real registered cell and complete independent structure");
        return cell;
    }

    private static MineralPlantEntity buildFurnace(GameTestHelper h) {
        for (int x = -1; x <= 1; x++) for (int y = 0; y <= 2; y++) for (int z = -2; z <= 0; z++)
            h.setBlock(POS.offset(x, y, z), ModContent.KILN_BRICKS.get());
        h.setBlock(POS.north().above(), Blocks.AIR);
        h.setBlock(POS.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        h.setBlock(POS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        MineralPlantEntity result = TestStackData.getBlockEntity(h, POS);
        h.assertTrue(result != null && result.inspect().formed(), "Independent historical generic-furnace blueprint forms");
        return result;
    }

    private static BlockPos at(Direction front, int x, int y, int depth) {
        return POS.relative(front.getClockWise(), x).relative(front.getOpposite(), depth).offset(0, y, 0);
    }

    private static Charge charge() {
        MaterialLedger cryolite = sampled(amount(AluminiumProcess.CRYOLITE, 84_000 * G));
        MaterialLedger fluoride = sampled(amount(AluminiumProcess.ALUMINIUM_FLUORIDE, 16_800 * G));
        var blend = AluminiumProcess.createBath(ImpurityMaterials.create(cryolite), ImpurityMaterials.create(fluoride));
        if (blend == null || blend.products().size() != 1) throw new AssertionError("Sampled bath fixture failed");
        ItemStack bath = blend.products().get(0);
        var defaultBath = AluminiumProcess.createBath(packet(AluminiumProcess.CRYOLITE, 84_000 * G),
                packet(AluminiumProcess.ALUMINIUM_FLUORIDE, 16_800 * G));
        if (defaultBath == null || ItemStack.matches(bath, defaultBath.products().get(0)))
            throw new AssertionError("Bath fixture must contain real non-default salt child lots");
        return new Charge(ImpurityMaterials.create(sampled(amount(MaterialCatalog.ALUMINIUM_OXIDE, 11_628 * G))), bath,
                new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get()));
    }

    private static void insert(GameTestHelper h, AluminiumCellEntity cell, Charge charge) {
        ItemStack[] inputs = {charge.feed(), charge.bath(), charge.anode()};
        for (int slot = 0; slot < 3; slot++) {
            h.assertTrue(cell.items().insertItem(slot, inputs[slot].copy(), false).isEmpty()
                            && cell.items().extractItem(slot, 64, false).isEmpty(), "Actual input is accepted and reserved against automation");
        }
    }

    private static void paidSteps(GameTestHelper h, AluminiumCellEntity cell, int count) {
        for (int i = 0; i < count; i++) {
            int progress = cell.progress();
            nextTick(h);
            int missing = Math.max(0, RATE - cell.power().getEnergyStored());
            if (missing > 0) h.assertTrue(cell.power().receiveEnergy(missing, false) == missing, "Fund only missing FE for next paid step");
            int energy = cell.power().getEnergyStored();
            cell.processTick();
            h.assertTrue(cell.result() == AluminiumCellEntity.Result.PROGRESSED && cell.progress() == progress + 1
                            && cell.power().getEnergyStored() == energy - RATE && state(cell).getInt("PaidFe") == (progress + 1) * RATE,
                    "A genuine world tick pays 96 FE and advances exactly one step");
        }
    }

    private static CompoundTag state(AluminiumCellEntity cell) { return cell.saveWithFullMetadata().getCompound(STATE).copy(); }
    private static void reloadSame(GameTestHelper h, AluminiumCellEntity cell) {
        cell.loadCustomOnly(cell.saveWithFullMetadata(), h.getLevel().registryAccess());
        h.assertTrue(!cell.quarantined(), "Canonical paid state reloads without quarantine");
    }
    private static void nextTick(GameTestHelper h) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
    }
    private static IEnergyStorage capability(GameTestHelper h, AluminiumCellEntity cell, Direction side) {
        IEnergyStorage power = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, cell.getBlockPos(), side);
        h.assertTrue(power != null, "Registered energy capability exists on queried side");
        return power;
    }
    private static void assertExpired(GameTestHelper h, IItemHandler items, IEnergyStorage power) {
        h.assertTrue(items.getStackInSlot(0).isEmpty() && items.extractItem(3, 64, false).isEmpty()
                        && items.insertItem(0, packet(MaterialCatalog.ALUMINIUM_OXIDE, 11_526 * G), false).getCount() == 1
                        && power.getEnergyStored() == 0 && power.receiveEnergy(512, false) == 0 && !power.canReceive(),
                "Expired raw item and FE handles cannot read, mutate, receive or extract released state");
    }
    private static void assertNoOutputs(GameTestHelper h, AluminiumCellEntity cell) {
        for (int slot = 3; slot < 11; slot++) h.assertTrue(cell.items().getStackInSlot(slot).isEmpty(), "No early electrolysis product in slot " + slot);
    }
    private static void fillOutputs(GameTestHelper h, AluminiumCellEntity cell) {
        // Canonical loaded inventory is used only to construct an otherwise unreachable all-outputs-full fixture.
        ItemStackHandler inv = new ItemStackHandler(11);
        for (int slot = 0; slot < 3; slot++) inv.setStackInSlot(slot, cell.items().getStackInSlot(slot));
        for (int slot = 3; slot < 11; slot++) inv.setStackInSlot(slot, packet(MaterialCatalog.QUARTZ, (slot + 1L) * G));
        CompoundTag saved = cell.saveWithFullMetadata();
        saved.getCompound(STATE).put("Inventory", inv.serializeNBT());
        cell.loadCustomOnly(saved, h.getLevel().registryAccess());
        h.assertTrue(!cell.quarantined(), "Valid unrelated quartz outputs create a canonical full-output fixture");
    }
    private static void clearOutputs(GameTestHelper h, AluminiumCellEntity cell) {
        for (int slot = 3; slot < 11; slot++) h.assertTrue(!cell.items().extractItem(slot, 64, false).isEmpty(), "Each blocker remains recoverable");
    }
    private static void assertCompleted(GameTestHelper h, AluminiumCellEntity cell, Charge charge) { assertCompleted(h, cell, charge, 0); }
    private static void assertCompleted(GameTestHelper h, AluminiumCellEntity cell, Charge charge, int remainingFe) {
        h.assertTrue(cell.progress() == 0 && state(cell).getInt("PaidFe") == 0 && cell.power().getEnergyStored() == remainingFe,
                "Atomic commit clears paid reservation while retaining exact surplus FE");
        for (int slot = 0; slot < 3; slot++) h.assertTrue(cell.items().getStackInSlot(slot).isEmpty(), "One actual unit of each input is consumed");
        List<ItemStack> outputs = new ArrayList<>();
        for (int slot = 3; slot < 11; slot++) {
            ItemStack output = cell.items().getStackInSlot(slot);
            if (!output.isEmpty()) outputs.add(output);
        }
        h.assertTrue(outputs.size() == 5, "Five real outputs retain metal, gas, anode silica, original bath and excess alumina");
        h.assertTrue(AluminiumProcess.read(outputs.get(0)).equals(amount(AluminiumProcess.ALUMINIUM, 6_102 * G)), "Exactly 6.102 kg aluminium");
        var gas = GasBatchPackets.require(outputs.get(1), GasBatchPackets.Species.CARBON_DIOXIDE);
        h.assertTrue(gas.producer().equals(GasBatchPackets.MOLTEN_ALUMINIUM_ELECTROLYSIS)
                        && gas.ledger().equals(amount(MaterialCatalog.CARBON_DIOXIDE, 7_458 * G)), "Exactly 7.458 kg sealed producer-validated carbon dioxide");
        MaterialLedger silica = MaterialLedger.EMPTY;
        for (var root : AluminiumProcess.read(charge.anode()).amountsMicrograms().keySet()) {
            for (var term : root.constituents().amountsMicrograms().entrySet())
                if (term.getKey().identity().equals(MaterialCatalog.QUARTZ)) silica = silica.plus(MaterialLedger.of(term.getKey(), term.getValue()));
        }
        h.assertTrue(silica.totalMicrograms() == 150 * G && AluminiumProcess.read(outputs.get(2)).equals(silica), "All original anode silica lots remain actual recoverable material");
        h.assertTrue(ItemStack.matches(outputs.get(3), charge.bath()), "The exact original non-default molten-salt bath is returned");
        h.assertTrue(AluminiumProcess.read(outputs.get(4)).equals(AluminiumProcess.read(charge.feed()).partition(11_526 * G).remainder())
                        && AluminiumProcess.read(outputs.get(4)).totalMicrograms() == 102 * G, "The actual complementary 102 g alumina lot is retained");
        MaterialLedger input = AluminiumProcess.read(charge.feed()).plus(AluminiumProcess.read(charge.bath())).plus(AluminiumProcess.read(charge.anode()));
        MaterialLedger output = outputs.stream().map(AluminiumProcess::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
        h.assertTrue(input.totalMicrograms() == output.totalMicrograms() && input.elementalComposition().equals(output.elementalComposition()),
                "Every input microgram and every element is accounted for across actual outputs");
    }
    private static List<ItemEntity> drops(GameTestHelper h, AluminiumCellEntity cell) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(cell.getBlockPos()).inflate(.9));
    }
    private static void discardNearbyDrops(GameTestHelper h) {
        for (ItemEntity item : h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(POS)).inflate(6))) item.discard();
    }
    private static ItemStack packet(MaterialIdentity identity, long mass) { return ImpurityMaterials.create(amount(identity, mass)); }
    private static MaterialLedger amount(MaterialIdentity identity, long mass) { return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass); }
    private static MaterialLedger sampled(MaterialLedger source) { var parts = source.partition(1); return parts.portion().plus(parts.remainder()); }
    private record Charge(ItemStack feed, ItemStack bath, ItemStack anode) { }
}
