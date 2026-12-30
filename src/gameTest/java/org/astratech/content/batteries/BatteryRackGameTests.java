package org.astratech.content.batteries;

import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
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
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.util.NonNullConsumer;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.aluminium.AluminiumCellBlock;
import org.astratech.content.aluminium.AluminiumCellEntity;
import org.astratech.content.aluminium.AluminiumContent;
import org.astratech.content.aluminium.AluminiumProcess;
import org.astratech.content.batteries.BatteryRackEntity.Mode;
import org.astratech.content.ceramics.CeramicsContent;
import org.astratech.content.electricgrid.ElectricGridContent;
import org.astratech.content.electricgrid.EnergyLinkBlock;
import org.astratech.content.electricgrid.EnergyLinkEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;

/** Independent real structures, Forge callbacks and a naturally charged cell supplying electrolysis. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BatteryRackGameTests {
    private static final BlockPos POS = new BlockPos(4, 2, 4);
    private static final String STATE = BatteryRackEntity.STATE_KEY;
    private static final long FULL_INPUT = 400_000;
    private static final long CAPACITY = LeadAcidChargeState.CAPACITY_FE;
    private static final long G = 1_000_000L;
    private BatteryRackGameTests() { }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void independentRackBlueprintWorksInFourDirectionsAndStopsImmediatelyWhenBroken(GameTestHelper h) {
        for (Direction front : Direction.Plane.HORIZONTAL) {
            var rack = paidFixture(h, POS, front);
            h.assertTrue(rack.inspect().formed() && rack.setMode(Mode.DISCHARGE), "Independent 3 by 2 by 2 rack forms facing " + front);
            for (BlockPos missing : List.of(at(POS, front, -1, 0, 0), at(POS, front, 0, 0, 1), at(POS, front, 0, 1, 1))) {
                var previous = h.getBlockState(missing);
                h.setBlock(missing, Blocks.AIR);
                var before = state(rack);
                h.assertTrue(!rack.inspect().formed() && port(h, rack, null).extractEnergy(128, false) == 0
                                && port(h, rack, Direction.UP).receiveEnergy(128, false) == 0 && state(rack).equals(before),
                        "Removing the frame, support or cover immediately stops all exchange without consuming contents");
                h.setBlock(missing, previous);
            }
            BlockPos opening = at(POS, front, 0, 1, 0);
            h.setBlock(opening, Blocks.STONE);
            h.assertTrue(!rack.inspect().formed() && port(h, rack, front).extractEnergy(1, false) == 0,
                    "The front operating space must stay open");
            h.setBlock(opening, Blocks.AIR);
            h.assertTrue(rack.inspect().formed() && port(h, rack, front).extractEnergy(37, false) == 37,
                    "Restoring the actual blueprint resumes the original paid cell");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void actualManufacturedCellInstallsAtomicallyAndEverySimulationLeavesTheWholeStateUntouched(GameTestHelper h) {
        var rack = build(h, POS, Direction.NORTH);
        var cell = LeadAcidManufacturingGameTests.manufacturedCell(h);
        var installed = LeadAcidManufacturing.install(cell);
        var before = state(rack);
        var inputLease = rack.items();
        h.assertTrue(inputLease.insertItem(0, cell.copy(), true).isEmpty()
                        && inputLease.extractItem(0, 1, true).isEmpty() && state(rack).equals(before),
                "Simulation of a real manufactured batch leaves all saved fields unchanged");
        var foreign = cell.copy();
        foreign.getOrCreateTag().putString("Foreign", "keep");
        h.assertTrue(ItemStack.matches(inputLease.insertItem(0, foreign, false), foreign)
                        && !rack.items().insertItem(0, new ItemStack(Items.IRON_INGOT), false).isEmpty(),
                "Foreign NBT and a metal item cannot replace the actual assembled cell");
        h.assertTrue(rack.items().insertItem(0, cell.copy(), false).isEmpty(), "Insert one actual production assembly");
        before = state(rack);
        h.assertTrue(ItemStack.matches(rack.items().extractItem(0, 1, true), cell) && state(rack).equals(before),
                "Pending input remains recoverable and simulated extraction is pure");
        rack.processTick();
        h.assertTrue(rack.hasCell() && !rack.formed() && rack.chemicalFe() == 0 && rack.storedFe() == 0
                        && rack.items().getStackInSlot(0).isEmpty() && rack.fixedMaterial().equals(installed.fixed())
                        && rack.activeMaterial().equals(installed.charge().activeMaterial()),
                "One atomic installation preserves the actual original fixed and active lots without free FE");
        assertExpired(h, inputLease, null, cell);
        h.assertTrue(rack.setMode(Mode.CHARGE), "Select charge for the real unformed chemistry");
        before = state(rack);
        for (Direction side : Direction.values()) {
            var capability = port(h, rack, side);
            h.assertTrue(capability.receiveEnergy(128, true) == 128 && capability.extractEnergy(128, true) == 0,
                    "Every side quotes the same unpaid input and refuses unformed output");
            capability.canReceive(); capability.canExtract(); capability.getEnergyStored(); capability.getMaxEnergyStored();
        }
        h.assertTrue(port(h, rack, null).receiveEnergy(128, true) == 128 && state(rack).equals(before),
                "All simulations and queries preserve chemical residues, clocks, budget, inventory and mode");
        h.assertTrue(port(h, rack, Direction.DOWN).receiveEnergy(1, false) == 1 && rack.chemicalFe() == 0
                        && rack.chemistry().pendingFe() == 1 && rack.transferredThisTick() == 1,
                "The first genuine FE remains a paid partial formation step");
        var saved = state(rack);
        reloadSame(h, rack);
        h.assertTrue(state(rack).equals(saved) && rack.chemistry().pendingFe() == 1,
                "Reload preserves the actual partial payment without inventing a chemical step");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void realPlayerUseAndCallerMutationRetainOneWholeManufacturedCell(GameTestHelper h) {
        var rack = build(h, POS, Direction.NORTH);
        var original = LeadAcidManufacturingGameTests.manufacturedCell(h);
        var installation = LeadAcidManufacturing.install(original);
        var caller = original.copy();
        h.assertTrue(rack.items().insertItem(0, caller, false).isEmpty(), "Accept the external caller's cell");
        caller.setCount(0);
        h.assertTrue(ItemStack.matches(rack.items().getStackInSlot(0), original),
                "The stored material owns its copy after the caller updates the accepted input");
        var returned = rack.items().extractItem(0, 1, false);
        h.assertTrue(ItemStack.matches(returned, original) && rack.items().getStackInSlot(0).isEmpty(),
                "Return exactly the actual uninstalled input once");
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(rack.getBlockPos().getCenter().add(0, 0, -2));
            var hit = new BlockHitResult(rack.getBlockPos().getCenter(), Direction.NORTH, rack.getBlockPos(), false);
            player.setItemInHand(InteractionHand.MAIN_HAND, returned);
            h.assertTrue(rack.getBlockState().use(h.getLevel(), player, InteractionHand.MAIN_HAND, hit).consumesAction()
                            && returned.isEmpty() && player.getMainHandItem().isEmpty()
                            && ItemStack.matches(rack.items().getStackInSlot(0), original) && !rack.hasCell(),
                    "Actual block use consumes the hand and retains the complete manufactured material in the input");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT));
            rack.getBlockState().use(h.getLevel(), player, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(player.getMainHandItem().is(Items.IRON_INGOT) && player.getMainHandItem().getCount() == 1
                            && ItemStack.matches(rack.items().getStackInSlot(0), original),
                    "A rejected hand leaves the original cell and the held metal untouched");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            rack.getBlockState().use(h.getLevel(), player, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(rack.items().getStackInSlot(0).isEmpty() && !rack.hasCell()
                            && player.getInventory().items.stream().filter(s -> ItemStack.matches(s, original)).count() == 1,
                    "Actual empty-hand use returns the sole pending cell to the player");
            int returnedSlot = -1;
            for (int slot = 0; slot < player.getInventory().items.size(); slot++)
                if (ItemStack.matches(player.getInventory().getItem(slot), original)) returnedSlot = slot;
            h.assertTrue(returnedSlot >= 0, "The withdrawn cell is present in its real inventory slot");
            player.setItemInHand(InteractionHand.MAIN_HAND, player.getInventory().removeItemNoUpdate(returnedSlot));
            rack.getBlockState().use(h.getLevel(), player, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(player.getMainHandItem().isEmpty()
                            && ItemStack.matches(rack.items().getStackInSlot(0), original),
                    "Reinsertion moves that same recovered cell without erasing or duplicating it");
            rack.processTick();
            h.assertTrue(rack.hasCell() && !rack.formed() && rack.storedFe() == 0
                            && rack.items().getStackInSlot(0).isEmpty()
                            && rack.fixedMaterial().equals(installation.fixed())
                            && rack.activeMaterial().equals(installation.charge().activeMaterial()),
                    "Installation retains every original fixed and active lot after real player transfer");
            rack.getBlockState().use(h.getLevel(), player, InteractionHand.MAIN_HAND, hit);
            h.assertTrue(player.getInventory().items.stream().noneMatch(s -> s.is(original.getItem()))
                            && rack.hasCell() && rack.chemicalFe() == 0,
                    "An installed cell cannot also be withdrawn as an unformed second item");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void inputAndOutputAcrossEverySideAndUnsidedShareOneBudgetThroughModesAndReload(GameTestHelper h) {
        var rack = paidFixture(h, POS, Direction.NORTH);
        h.assertTrue(rack.setMode(Mode.DISCHARGE), "Select output");
        var stale = port(h, rack, Direction.NORTH);
        h.assertTrue(stale.extractEnergy(37, false) == 37, "First face spends 37 FE of the tick");
        h.assertTrue(rack.setMode(Mode.CHARGE) && stale.extractEnergy(1, false) == 0, "Mode change revokes the old lease");
        h.assertTrue(port(h, rack, Direction.SOUTH).receiveEnergy(28, false) == 28, "Another face spends 28 input FE");
        h.assertTrue(rack.setMode(Mode.DISCHARGE) && port(h, rack, null).extractEnergy(63, false) == 63,
                "Unsided output uses exactly the remaining 63 FE");
        h.assertTrue(rack.transferredThisTick() == 128, "Input plus output is the shared 128 FE limit");
        for (Direction side : Direction.values()) h.assertTrue(port(h, rack, side).extractEnergy(128, false) == 0,
                "Querying another face cannot refill the shared budget");
        var before = state(rack);
        var oldItems = rack.items(); var oldPower = port(h, rack, null);
        reloadSame(h, rack);
        assertExpired(h, oldItems, oldPower, LeadAcidManufacturingGameTests.manufacturedCell(h));
        h.assertTrue(state(rack).equals(before) && port(h, rack, null).extractEnergy(1, true) == 0,
                "Canonical same-tick reload retains the spent budget");
        h.assertTrue(rack.setMode(Mode.CHARGE) && port(h, rack, Direction.UP).receiveEnergy(1, false) == 0
                        && rack.setMode(Mode.ISOLATE) && !port(h, rack, null).canReceive() && !port(h, rack, null).canExtract(),
                "Mode cycling cannot bypass payment and isolate is electrically closed");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void rotationUnloadLoadAndActualForgeInvalidationCallbacksRevokeEveryOldLease(GameTestHelper h) {
        var rack = paidFixture(h, POS, Direction.NORTH);
        rack.setMode(Mode.DISCHARGE);
        var oldItems = rack.items(); var oldPower = port(h, rack, null);
        int[] callbacks = {0};
        NonNullConsumer<LazyOptional<IItemHandler>> listener = ignored -> {
            callbacks[0]++;
            h.assertTrue(rack.mode() == Mode.CHARGE && rack.storedFe() == CAPACITY,
                    "Actual Forge listener sees the complete new mode and original chemistry");
            h.assertTrue(rack.power(null).receiveEnergy(128, false) == 0 && rack.power(null).extractEnergy(128, false) == 0
                            && !rack.setMode(Mode.DISCHARGE), "Notification callbacks cannot start a nested exchange or change mode");
            rack.processTick();
            assertExpired(h, oldItems, oldPower, ItemStack.EMPTY);
        };
        rack.getCapability(ForgeCapabilities.ITEM_HANDLER, null).addListener(listener);
        h.assertTrue(rack.setMode(Mode.CHARGE) && callbacks[0] == 1, "Mode change invalidates the real Forge optional once");
        var rotatedItems = rack.items(); var rotatedPower = port(h, rack, null);
        h.setBlock(POS, rack.getBlockState().setValue(BatteryRackBlock.FACING, Direction.EAST));
        assertExpired(h, rotatedItems, rotatedPower, ItemStack.EMPTY);
        h.setBlock(POS, rack.getBlockState().setValue(BatteryRackBlock.FACING, Direction.NORTH));
        var saved = state(rack); var unloadedItems = rack.items(); var unloadedPower = port(h, rack, null);
        rack.onChunkUnloaded();
        assertExpired(h, unloadedItems, unloadedPower, ItemStack.EMPTY);
        rack.onLoad();
        h.assertTrue(!rack.quarantined() && rack.inspect().formed() && state(rack).equals(saved),
                "Chunk lifecycle restores the exact charge, residues and budget with fresh leases");
        Reference.reachabilityFence(listener);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void partialReceiverCannotReenterAndOnlyAcceptedOutputSpendsChemistryAndTickBudget(GameTestHelper h) {
        var rack = paidFixture(h, POS, Direction.NORTH);
        rack.setMode(Mode.DISCHARGE);
        var sink = new Sink(null, () -> {
            h.assertTrue(rack.unconfirmedOutputFe() == 128 && rack.storedFe() == CAPACITY - 128
                            && rack.transferredThisTick() == 128, "External commit observes the fully paid reserve");
            h.assertTrue(rack.power(null).extractEnergy(128, false) == 0 && rack.power(null).receiveEnergy(128, false) == 0
                            && !rack.setMode(Mode.ISOLATE), "External receiver cannot recursively pull, charge or change the source");
            rack.processTick();
        });
        sink.limit = 17;
        attachSink(h, rack, sink);
        rack.processTick();
        h.assertTrue(sink.stored == 17 && rack.storedFe() == CAPACITY - 17 && rack.chemistry().outputFe() == 17
                        && rack.unconfirmedOutputFe() == 0 && rack.transferredThisTick() == 17,
                "Only the actual 17 FE receipt commits chemistry, with no second charge loss");
        h.assertTrue(port(h, rack, Direction.UP).extractEnergy(111, false) == 111 && rack.transferredThisTick() == 128,
                "A passive pull shares exactly the unused 111 FE of the active output budget");
        var before = state(rack);
        rack.processTick();
        h.assertTrue(state(rack).equals(before) && sink.stored == 17, "Repeated same-tick ticker cannot send again");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void exactRegistryReloadDuringOutputSettlesOnceAndAnExpiredDebitCannotRefundAgain(GameTestHelper h) {
        var rack = paidFixture(h, POS, Direction.NORTH);
        rack.setMode(Mode.DISCHARGE);
        var oldItems = rack.items(); var oldPower = port(h, rack, null);
        CompoundTag[] debit = {null};
        BatteryRackEntity[] owner = {rack};
        var sink = new Sink(null, () -> {
            debit[0] = rack.saveWithFullMetadata();
            var decoded = BlockEntity.loadStatic(rack.getBlockPos(), rack.getBlockState(), debit[0].copy());
            h.assertTrue(decoded instanceof BatteryRackEntity, "Actual registry decoder restores the battery rack entity");
            h.getLevel().removeBlockEntity(rack.getBlockPos());
            h.getLevel().setBlockEntity(decoded);
            decoded.onLoad();
            owner[0] = (BatteryRackEntity) decoded;
        });
        sink.limit = 23;
        attachSink(h, rack, sink);
        rack.processTick();
        var restored = owner[0];
        h.assertTrue(restored != rack && !restored.quarantined() && sink.stored == 23
                        && restored.storedFe() == CAPACITY - 23 && restored.transferredThisTick() == 23
                        && restored.unconfirmedOutputFe() == 0, "Only the exact active synchronous debit owns the 105 FE refund");
        assertExpired(h, oldItems, oldPower, ItemStack.EMPTY);
        var settled = restored.power(null);
        restored.loadCustomOnly(debit[0], h.getLevel().registryAccess());
        h.assertTrue(!restored.quarantined() && restored.storedFe() == CAPACITY - 128
                        && restored.unconfirmedOutputFe() == 128 && restored.transferredThisTick() == 128
                        && restored.power(null).extractEnergy(1, false) == 0 && settled.extractEnergy(1, false) == 0,
                "An expired saved debit retains paid unconfirmed output and cannot redeem a second refund");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void previewRotationRevokesTheOfferBeforeAnyChemicalDebit(GameTestHelper h) {
        var rack = paidFixture(h, POS, Direction.NORTH);
        rack.setMode(Mode.DISCHARGE);
        var previous = port(h, rack, null);
        var sink = new Sink(() -> h.setBlock(POS, rack.getBlockState().setValue(BatteryRackBlock.FACING, Direction.EAST)), null);
        attachSink(h, rack, sink);
        rack.processTick();
        h.assertTrue(sink.stored == 0 && rack.storedFe() == CAPACITY && rack.chemistry().outputFe() == 0
                        && rack.unconfirmedOutputFe() == 0 && rack.transferredThisTick() == 0
                        && previous.extractEnergy(1, false) == 0,
                "A preview changing the actual source direction invalidates the offer before payment");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void receiverExceptionKeepsItsPaidOutputExplicitAcrossReload(GameTestHelper h) {
        var rack = paidFixture(h, POS, Direction.NORTH);
        rack.setMode(Mode.DISCHARGE);
        var sink = new Sink(null, () -> { throw new IllegalStateException("intentional battery receiver failure"); });
        attachSink(h, rack, sink);
        rack.processTick();
        h.assertTrue(sink.stored == 0 && rack.storedFe() == CAPACITY - 128 && rack.unconfirmedOutputFe() == 128
                        && rack.chemistry().outputFe() == 128 && rack.transferredThisTick() == 128,
                "An unknown external outcome remains a paid unconfirmed export, without an invented refund");
        var before = state(rack);
        reloadSame(h, rack);
        h.assertTrue(state(rack).equals(before) && rack.unconfirmedOutputFe() == 128
                        && port(h, rack, null).extractEnergy(1, false) == 0,
                "Reload preserves the exact unresolved debit and spent budget");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void removalInsideTheReceiverDropsOneDebitedBodyAndNormalSurvivalPlacementRetainsIt(GameTestHelper h) {
        var rack = paidFixture(h, POS, Direction.NORTH);
        rack.setMode(Mode.DISCHARGE);
        var oldItems = rack.items(); var oldPower = port(h, rack, null);
        var sink = new Sink(null, () -> h.getLevel().destroyBlock(rack.getBlockPos(), true));
        sink.limit = 13;
        attachSink(h, rack, sink);
        rack.processTick();
        rack.recover(); rack.recover();
        var drops = drops(h, rack.getBlockPos());
        h.assertTrue(sink.stored == 13 && drops.size() == 1, "A receiver dismantling its source gets one paid body and no duplicate shell");
        var body = drops.get(0).getItem().copy();
        var saved = TestStackData.blockEntityData(body).getCompound(STATE);
        h.assertTrue(saved.getLong("UnconfirmedOutputFe") == 128
                        && saved.getCompound("Charge").getLong("OutputFe") == 128,
                "The detached body retains the complete paid reserve and identifies its unconfirmed destination");
        assertExpired(h, oldItems, oldPower, ItemStack.EMPTY);
        drops.get(0).discard();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var support = rack.getBlockPos().below();
            player.setPos(support.getX() + .5, support.getY() + 1, support.getZ() - 2.5);
            player.setYRot(0);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
            h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit))
                            .consumesAction() && body.isEmpty(), "Ordinary survival placement consumes the sole saved body");
        }
        BatteryRackEntity placed = TestStackData.getBlockEntity(h, POS);
        h.assertTrue(placed != null && placed != rack && !placed.quarantined() && placed.inspect().formed()
                        && placed.storedFe() == CAPACITY - 128 && placed.unconfirmedOutputFe() == 128
                        && placed.transferredThisTick() == 128 && port(h, placed, null).extractEnergy(1, false) == 0,
                "Expired delivery metadata cannot refund the moved paid body or reset the tick");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_contract")
    public static void malformedNestedStateAndFutureClocksArePreservedAsOpaqueRecoverableQuarantine(GameTestHelper h) {
        var rack = paidFixture(h, POS, Direction.NORTH);
        var original = rack.saveWithFullMetadata();
        long now = h.getLevel().getGameTime();
        var mutations = List.<Consumer<CompoundTag>>of(
                d -> d.putInt("Version", -1), d -> d.putString("Model", "foreign"), d -> d.putString("Mode", "FREE"),
                d -> d.putByte("HasCell", (byte) 2), d -> d.remove("Input"),
                d -> d.put("Input", new ItemStack(Items.STONE).save(new CompoundTag())),
                d -> d.putInt("UsedThisTick", 129), d -> d.putByte("UsedThisTick", (byte) 0),
                d -> d.putLong("BudgetTick", now + 1), d -> d.putLong("LastTick", now + 1),
                d -> d.putLong("UnconfirmedOutputFe", -1), d -> d.putLong("UnconfirmedOutputFe", 1),
                d -> d.getCompound("Charge").putString("Unknown", "keep"),
                d -> d.getCompound("Charge").putLong("ChemicalFe", LeadAcidChargeState.CHEMICAL_CAPACITY_FE + 1),
                d -> d.put("Fixed", new ListTag()), d -> d.putBoolean("HasCell", false),
                d -> d.putBoolean("Released", true), d -> d.putUUID("Delivery", java.util.UUID.randomUUID()),
                d -> d.putString("Unknown", "preserve me"));
        for (var mutation : mutations) {
            var corrupt = original.copy();
            mutation.accept(corrupt.getCompound(STATE));
            var oldPower = rack.power(null);
            rack.loadCustomOnly(corrupt, h.getLevel().registryAccess());
            h.assertTrue(rack.quarantined() && rack.power(null).receiveEnergy(128, false) == 0
                            && rack.power(null).extractEnergy(128, false) == 0 && oldPower.getEnergyStored() == 0
                            && rack.saveWithFullMetadata().get(STATE).equals(corrupt.get(STATE)),
                    "Each malformed account remains exact, inert and recoverable");
            rack.loadCustomOnly(original.copy(), h.getLevel().registryAccess());
            h.assertTrue(!rack.quarantined() && rack.storedFe() == CAPACITY, "The independent valid fixture still decodes without weakened checks");
        }
        var wrongType = original.copy();
        wrongType.put(STATE, StringTag.valueOf("opaque malformed state"));
        rack.loadCustomOnly(wrongType, h.getLevel().registryAccess());
        rack.recover(); rack.recover();
        var drops = drops(h, rack.getBlockPos());
        h.assertTrue(drops.size() == 1 && TestStackData.blockEntityData(drops.get(0).getItem()).get(STATE).equals(wrongType.get(STATE)),
                "Even a wrong-type outer payload survives in exactly one recovered body");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "battery_rack_natural", timeoutTicks = 6_500)
    public static void naturalFormationThenOneActualConduitFundsAll2400AluminiumSteps(GameTestHelper h) {
        BlockPos rackPos = new BlockPos(4, 2, 3), cellPos = new BlockPos(5, 2, 4);
        var rack = build(h, rackPos, Direction.SOUTH);
        var material = LeadAcidManufacturingGameTests.manufacturedCell(h);
        var installation = LeadAcidManufacturing.install(material);
        h.assertTrue(rack.items().insertItem(0, material.copy(), false).isEmpty() && rack.setMode(Mode.CHARGE),
                "Queue the actual manufactured cell and enable charging without a manual rack tick");
        var cell = aluminium(h, cellPos);
        EnergyLinkEntity line = TestStackData.getBlockEntity(h, cellPos.west());
        h.assertTrue(line != null && line.getBlockPos().equals(rack.getBlockPos().south()),
                "The rack directly feeds the electrolysis pot's real west terminal");
        ItemStack feed = packet(MaterialCatalog.ALUMINIUM_OXIDE, 11_628 * G);
        var bathPlan = AluminiumProcess.createBath(packet(AluminiumProcess.CRYOLITE, 84_000 * G),
                packet(AluminiumProcess.ALUMINIUM_FLUORIDE, 16_800 * G));
        h.assertTrue(bathPlan != null && bathPlan.products().size() == 1, "Produce the actual salt-bath plan");
        var bath = bathPlan.products().get(0);
        var anode = new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get());
        ItemStack[] inputs = {feed, bath, anode};
        MaterialLedger original = MaterialLedger.EMPTY;
        for (int slot = 0; slot < inputs.length; slot++) {
            h.assertTrue(cell.items().insertItem(slot, inputs[slot].copy(), false).isEmpty(), "Insert actual electrolysis material " + slot);
            original = original.plus(AluminiumProcess.read(inputs[slot]));
        }
        final MaterialLedger originalMaterials = original;
        class Circuit {
            long supplied, delivered, heat, firstInputTick = Long.MIN_VALUE, lastInputTick;
            long observedBudget = Long.MIN_VALUE;
            int packets, seenSent, seenHeat;
            boolean formationObserved, isolated;

            void observe() {
                var account = line.saveWithoutMetadata().getCompound(EnergyLinkEntity.STATE);
                long budget = account.getLong("BudgetTick");
                if (budget != observedBudget) { observedBudget = budget; seenSent = seenHeat = 0; }
                int sentNow = account.getInt("Sent"), heatNow = account.getInt("Heat");
                h.assertTrue(sentNow >= seenSent && heatNow >= seenHeat, "Observed live line counters never retreat");
                delivered += sentNow - seenSent; heat += heatNow - seenHeat;
                seenSent = sentNow; seenHeat = heatNow;
                if (!rack.hasCell()) return;
                h.assertTrue(!rack.quarantined() && !line.quarantined() && !cell.quarantined()
                                && rack.fixedMaterial().equals(installation.fixed())
                                && rack.activeMaterial().totalMicrograms() + rack.fixedMaterial().totalMicrograms() == LeadAcidMaterials.CELL_MASS,
                        "All naturally ticking machines preserve the actual cell material account");
                var chemistry = rack.chemistry();
                h.assertTrue(chemistry.inputFe() == supplied
                                && supplied == chemistry.outputFe() + chemistry.chemicalFe() + chemistry.pendingFe() + chemistry.heatFe()
                                && chemistry.outputFe() == line.stored() + delivered + heat && rack.unconfirmedOutputFe() == 0,
                        "Paid source energy closes into chemistry, line reserve, actual delivery and explicit heat");
                boolean products = !cell.items().getStackInSlot(3).isEmpty();
                long paid = (products ? AluminiumCellEntity.TICKS : cell.progress()) * (long) AluminiumCellEntity.FE_PER_TICK;
                h.assertTrue(delivered == cell.power().getEnergyStored() + paid && heat == delivered / 32
                                && line.lossRemainder() == delivered % 32,
                        "Every delivered FE remains in consumer reserve or one of its actual paid electrolysis steps");
            }

            void tick() {
                observe();
                if (!rack.hasCell()) return;
                if (supplied < FULL_INPUT) {
                    int accepted = port(h, rack, Direction.NORTH).receiveEnergy((int) Math.min(128, FULL_INPUT - supplied), false);
                    h.assertTrue(accepted == 128, "One genuine server tick accepts exactly one 128 FE formation pulse");
                    if (firstInputTick == Long.MIN_VALUE) firstInputTick = h.getLevel().getGameTime();
                    lastInputTick = h.getLevel().getGameTime(); supplied += accepted; packets++;
                    if (supplied == FULL_INPUT) {
                        h.assertTrue(packets == 3_125 && lastInputTick - firstInputTick == 3_124 && rack.formed()
                                        && rack.chemicalFe() == LeadAcidChargeState.CHEMICAL_CAPACITY_FE && rack.storedFe() == CAPACITY
                                        && rack.chemistry().heatFe() == 80_000,
                                "Exactly 3125 natural tick payments perform first formation and retain the paid chemical reserve");
                        formationObserved = true;
                        h.assertTrue(rack.setMode(Mode.DISCHARGE), "The fully formed source now supplies its real adjacent conductor");
                    }
                    return;
                }
                if (!isolated && rack.chemistry().outputFe() >= 237_600) {
                    h.assertTrue(rack.setMode(Mode.ISOLATE), "Stop the finite source after enough real conduit input for all work");
                    isolated = true;
                }
                if (cell.items().getStackInSlot(3).isEmpty()) return;
                h.assertTrue(formationObserved && isolated && supplied == FULL_INPUT
                                && rack.chemistry().outputFe() == 237_696 && rack.storedFe() == 50_304
                                && delivered == 230_494 && heat == 7_202 && line.stored() == 0
                                && line.lossRemainder() == 30 && cell.power().getEnergyStored() == 94 && cell.progress() == 0,
                        "Natural 128 FE pulses supply 237696 FE, close all line heat and leave the honest 94 FE consumer surplus");
                var products = new ArrayList<MaterialLedger>();
                for (int slot = 0; slot < 3; slot++) h.assertTrue(cell.items().getStackInSlot(slot).isEmpty(), "The actual recipe consumes every reserved input");
                for (int slot = 3; slot < AluminiumCellEntity.SLOTS; slot++) {
                    var product = cell.items().getStackInSlot(slot);
                    if (!product.isEmpty()) products.add(AluminiumProcess.read(product));
                }
                h.assertTrue(products.size() == 5 && products.get(0).equals(LeadAcidMaterials.amount(AluminiumProcess.ALUMINIUM, 6_102 * G)),
                        "The real consumer creates aluminium and all four actual coproduct or return ledgers");
                MaterialProcessAudit.requireConserved(originalMaterials, products, MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
                h.succeed();
            }
        }
        var circuit = new Circuit();
        // Actual registered block tickers do all installation, transfer, work and commit. No world-clock changes.
        h.onEachTick(circuit::tick);
    }

    /** Independent blueprint, deliberately not generated from BatteryRackStructure.requirements(). */
    private static BatteryRackEntity build(GameTestHelper h, BlockPos center, Direction front) {
        for (int x = -2; x <= 2; x++) for (int y = -1; y <= 2; y++) for (int z = -2; z <= 2; z++)
            h.setBlock(center.offset(x, y, z), Blocks.AIR);
        for (var drop : h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(center)).inflate(3))) drop.discard();
        h.setBlock(center.below(), Blocks.STONE);
        for (int x : new int[] {-1, 1}) for (int y = 0; y <= 1; y++) for (int z = 0; z <= 1; z++)
            h.setBlock(at(center, front, x, y, z), Blocks.IRON_BARS);
        h.setBlock(at(center, front, 0, 0, 1), CeramicsContent.MULLITE_BRICKS.get());
        h.setBlock(at(center, front, 0, 1, 1), Blocks.GLASS);
        h.setBlock(at(center, front, 0, 1, 0), Blocks.AIR);
        h.setBlock(center, BatteryRackContent.RACK.get().defaultBlockState().setValue(BatteryRackBlock.FACING, front));
        BatteryRackEntity rack = TestStackData.getBlockEntity(h, center);
        h.assertTrue(rack != null && rack.inspect().formed() && rack.mode() == Mode.ISOLATE, "A real registered empty rack forms and starts isolated");
        return rack;
    }

    /** Boundary fixture from actual production plans and real state payments, not natural rack charging. */
    private static BatteryRackEntity paidFixture(GameTestHelper h, BlockPos center, Direction front) {
        var rack = build(h, center, front);
        var installation = LeadAcidManufacturing.install(LeadAcidManufacturingGameTests.manufacturedCell(h));
        h.assertTrue(installation != null && installation.charge().receiveEnergy(FULL_INPUT, false) == FULL_INPUT,
                "Construct an explicitly paid chemistry fixture from the actual manufactured batch");
        var payload = rack.saveWithFullMetadata();
        var data = payload.getCompound(STATE);
        data.putBoolean("HasCell", true);
        data.put("Charge", installation.charge().save());
        data.put("Fixed", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, installation.fixed()).result().orElseThrow());
        data.putLong("BudgetTick", h.getLevel().getGameTime());
        rack.loadCustomOnly(payload, h.getLevel().registryAccess());
        h.assertTrue(!rack.quarantined() && rack.formed() && rack.storedFe() == CAPACITY && rack.transferredThisTick() == 0,
                "The explicit boundary fixture has canonical material, paid state and a fresh transfer window");
        return rack;
    }

    private static BlockPos at(BlockPos origin, Direction front, int right, int up, int depth) {
        return origin.relative(front.getClockWise(), right).above(up).relative(front.getOpposite(), depth);
    }

    private static CompoundTag state(BatteryRackEntity rack) { return rack.saveWithFullMetadata().getCompound(STATE).copy(); }
    private static void reloadSame(GameTestHelper h, BatteryRackEntity rack) {
        rack.loadCustomOnly(rack.saveWithFullMetadata(), h.getLevel().registryAccess());
        h.assertTrue(!rack.quarantined(), "Canonical battery rack state reloads without changing the contract");
    }
    private static IEnergyStorage port(GameTestHelper h, BatteryRackEntity rack, Direction side) {
        IEnergyStorage capability = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, rack.getBlockPos(), side);
        h.assertTrue(capability != null && capability == rack.power(side), "Use the actual registered Forge energy lease");
        return capability;
    }
    private static void assertExpired(GameTestHelper h, IItemHandler items, IEnergyStorage power, ItemStack probe) {
        if (items != null) h.assertTrue(items.getStackInSlot(0).isEmpty() && items.extractItem(0, 1, false).isEmpty()
                        && ItemStack.matches(items.insertItem(0, probe.copy(), false), probe), "Expired item lease cannot read or mutate contents");
        if (power != null) h.assertTrue(power.getEnergyStored() == 0 && power.receiveEnergy(128, false) == 0
                        && power.extractEnergy(128, false) == 0 && !power.canReceive() && !power.canExtract(),
                "Expired energy lease cannot expose or exchange energy");
    }
    private static void attachSink(GameTestHelper h, BatteryRackEntity rack, IEnergyStorage sink) {
        var front = rack.getBlockState().getValue(BatteryRackBlock.FACING);
        TestStackData.setEnergyCapability(h.getLevel(), rack.getBlockPos().relative(front), sink);
    }
    private static List<ItemEntity> drops(GameTestHelper h, BlockPos absolute) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(absolute).inflate(.75), e -> e.getItem().is(BatteryRackContent.RACK_ITEM.get()));
    }
    private static ItemStack packet(MaterialIdentity identity, long mass) { return ImpurityMaterials.create(LeadAcidMaterials.amount(identity, mass)); }

    /** Independent north-facing pot blueprint with the actual directional copper terminals. */
    private static AluminiumCellEntity aluminium(GameTestHelper h, BlockPos center) {
        Direction front = Direction.NORTH;
        for (int x = -2; x <= 2; x++) for (int z = 0; z <= 2; z++) {
            h.setBlock(at(center, front, x, -1, z), z == 1 && Math.abs(x) < 2
                    ? AluminiumContent.CATHODE_LINING.get() : CeramicsContent.MULLITE_BRICKS.get());
            if (x == 0 && z == 0 || z == 1 && Math.abs(x) < 2) continue;
            if (z == 0 && Math.abs(x) == 1) {
                h.setBlock(at(center, front, x, 0, z), ElectricGridContent.CONDUIT.get().defaultBlockState()
                        .setValue(EnergyLinkBlock.FACING, x < 0 ? Direction.EAST : Direction.WEST));
            } else h.setBlock(at(center, front, x, 0, z), CeramicsContent.MULLITE_BRICKS.get());
        }
        for (int x = -1; x <= 1; x++) h.setBlock(at(center, front, x, 0, 1), Blocks.AIR);
        h.setBlock(at(center, front, 0, 1, 1), AluminiumContent.HOOD.get());
        h.setBlock(at(center, front, 0, 2, 1), Blocks.AIR);
        h.setBlock(center, AluminiumContent.CELL.get().defaultBlockState().setValue(AluminiumCellBlock.FACING, front));
        AluminiumCellEntity cell = TestStackData.getBlockEntity(h, center);
        h.assertTrue(cell != null && cell.inspect().formed(), "Independent real aluminium pot forms beside the battery rack");
        return cell;
    }

    private static final class Sink implements IEnergyStorage {
        private Runnable preview;
        private Runnable commit;
        private int stored;
        private int limit = 1024;
        private Sink(Runnable preview, Runnable commit) { this.preview = preview; this.commit = commit; }
        @Override public int receiveEnergy(int maximum, boolean simulate) {
            if (simulate && preview != null) { var action = preview; preview = null; action.run(); }
            if (!simulate && commit != null) { var action = commit; commit = null; action.run(); }
            int amount = Math.min(Math.max(0, maximum), simulate ? 1024 : Math.min(limit, 1024 - stored));
            if (!simulate) stored += amount;
            return amount;
        }
        @Override public int extractEnergy(int maximum, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return stored; }
        @Override public int getMaxEnergyStored() { return 1024; }
        @Override public boolean canReceive() { return true; }
        @Override public boolean canExtract() { return false; }
    }
}
