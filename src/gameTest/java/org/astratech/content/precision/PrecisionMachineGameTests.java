package org.astratech.content.precision;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryConnections;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrecisionMachineGameTests {
    private static final BlockPos P = new BlockPos(2, 2, 1);
    private static final String KEY = PrecisionMachineEntity.KEY;
    private static ItemStack silicon() {
        return ImpurityMaterials.create(MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement("silicon")), 28_000_000L));
    }
    private static ItemStack water() {
        return ImpurityMaterials.create(SiliconReductionProcess.ledger(MaterialCatalog.WATER, 90_000_000L));
    }
    private static ItemStack carrier() { return new ItemStack(PrecisionContent.EMPTY_CARRIER.get()); }
    private static PrecisionMachineEntity build(GameTestHelper h) {
        h.setBlock(P.below(), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
        h.setBlock(P.south(), MaterialBlocks.FILTER_HOUSING.get());
        h.setBlock(P, PrecisionContent.CRYSTAL_PULLER.get());
        PrecisionMachineEntity machine = TestStackData.getBlockEntity(h, P);
        h.assertTrue(fault(h) == PrecisionStation.Fault.READY, "Missing filter or base");
        return machine;
    }
    private static PrecisionStation.Fault fault(GameTestHelper h) {
        return PrecisionStation.CRYSTAL.inspect(h.getLevel(), h.absolutePos(P), Direction.NORTH);
    }
    private static void fill(GameTestHelper h, PrecisionMachineEntity unit) {
        var feed = unit.items(Direction.UP);
        int i = 0;
        for (var stack : List.of(silicon(), water(), carrier())) {
            h.assertTrue(feed.insertItem(i, stack, true).isEmpty() && feed.getStackInSlot(i).isEmpty(), "Insert preview " + i);
            h.assertTrue(feed.insertItem(i, stack, false).isEmpty() && ItemStack.matches(feed.getStackInSlot(i), stack), "Insert " + i++);
        }
    }
    private static ServerPlayer player(GameTestHelper h, GameTestPlayers group) {
        var player = group.create();
        player.setPos(h.absolutePos(P).getCenter().add(0, 0, -1.5));
        player.setYRot(0);
        player.getInventory().clearContent();
        return player;
    }
    private static void use(GameTestHelper h, ServerPlayer player) {
        var pos = h.absolutePos(P);
        var hit = new BlockHitResult(pos.getCenter(), Direction.NORTH, pos, false);
        h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                .consumesAction(), "Server hand interaction");
    }
    private static List<ItemEntity> dropped(GameTestHelper h) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(P)).inflate(.1));
    }
    private static CompoundTag save(PrecisionMachineEntity machine) { return machine.saveWithoutMetadata(); }

    @GameTest(template="empty", batch="precision_machine")
    public static void bendRequiresOneClearOutletAndConnectsBehindEachFacing(GameTestHelper h) {
        var machine = build(h);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var state = machine.getBlockState().setValue(PrecisionMachineBlock.FACING, facing);
            for (Direction side : Direction.values()) for (var source : List.of(MaterialBlocks.CHEMICAL_MANIFOLD.get(), MaterialBlocks.FILTER_HOUSING.get()))
                h.assertTrue(ElectrochemistryConnections.connects(source.defaultBlockState(), side, state) == (side == facing), "Rear joint only");
        }
        var pipe = MaterialBlocks.CHEMICAL_MANIFOLD.get();
        var filter = MaterialBlocks.FILTER_HOUSING.get();
        var corner = P.south().east();
        h.setBlock(P.south(), pipe);
        h.assertTrue(fault(h) == PrecisionStation.Fault.FILTER, "A blind pipe cannot filter");
        h.setBlock(corner, pipe);
        h.setBlock(corner.south(), pipe);
        h.setBlock(corner.south().west(), filter);
        h.assertTrue(fault(h) == PrecisionStation.Fault.BRANCH, "A loop cannot bypass the corner");
        h.setBlock(corner.south().west(), Blocks.AIR);
        h.setBlock(corner.south(2), filter);
        h.assertTrue(fault(h) == PrecisionStation.Fault.READY, "Three connected tubes with one bend");
        h.setBlock(corner.south(2).above(), Blocks.STONE);
        h.assertTrue(fault(h) == PrecisionStation.Fault.VENT, "Keep filter top free");
        h.setBlock(corner.south(2).above(), Blocks.AIR);
        h.setBlock(corner.south(2), pipe);
        h.assertTrue(fault(h) == PrecisionStation.Fault.TOO_LONG, "A fourth pipe must fail");
        h.setBlock(P.above(), Blocks.STONE);
        h.assertTrue(fault(h) == PrecisionStation.Fault.HEADROOM, "Cooler access missing");
        h.setBlock(P.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
        h.assertTrue(fault(h) == PrecisionStation.Fault.BASE, "Do not swap the two bases");
        h.succeed();
    }

    @GameTest(template="empty", batch="precision_machine")
    public static void paidStepAndInputSnapshotSurviveSameTickReload(GameTestHelper h) {
        var machine = build(h);
        var inlet = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), Direction.UP);
        var outlet = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), Direction.DOWN);
        var power = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, machine.getBlockPos(), Direction.EAST);
        var before = save(machine);
        h.assertTrue(!inlet.insertItem(0, new ItemStack(Items.DIAMOND), false).isEmpty()
                && !outlet.insertItem(0, silicon(), false).isEmpty() && !inlet.insertItem(6, carrier(), false).isEmpty()
                && power.receiveEnergy(8192, true) == 512 && power.receiveEnergy(-1, false) == 0 && save(machine).equals(before), "Sided simulation");
        fill(h, machine);
        inlet.getStackInSlot(0).setCount(0);
        h.assertTrue(ItemStack.matches(inlet.getStackInSlot(0), silicon()) && inlet.extractItem(0, 1, false).isEmpty(), "Input view leaked a stack");
        h.assertTrue(power.receiveEnergy(300, false) == 300 && machine.energyStorage().receiveEnergy(300, false) == 212, "One shared 512 FE limit");
        machine.processTick();
        var work = save(machine);
        machine.processTick();
        h.assertTrue(machine.paid() == 32 && machine.progress() == 1 && power.getEnergyStored() == 480 && work.equals(save(machine)), "No duplicate work");
        machine.load(work.copy());
        machine.processTick();
        var fresh = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, machine.getBlockPos(), Direction.EAST);
        h.assertTrue(!machine.quarantined() && machine.locked() && !power.canReceive() && fresh.canReceive() && fresh.getEnergyStored() == 480
                && fresh.receiveEnergy(9, false) == 0 && inlet.getStackInSlot(0).isEmpty() && !machine.items().insertItem(2, carrier(), false).isEmpty()
                && save(machine).equals(work), "Retire old views without renewing the tick budget");
        h.succeed();
    }

    @GameTest(template="empty", batch="precision_machine")
    public static void badChargeCannotRunOrDisappearOnTransport(GameTestHelper h) {
        var be = build(h);
        fill(h, be);
        be.energyStorage().receiveEnergy(512, false);
        be.processTick();
        var valid = save(be);
        List<Consumer<CompoundTag>> errors = List.of(
                n -> n.putInt("Energy", 30001), n -> n.putInt("Received", 513), n -> n.putInt("Progress", 0),
                n -> n.getCompound("Work").putInt("Cost", 1), n -> n.putLong("LastTick", h.getLevel().getGameTime() + 1),
                n -> n.putString("Station", "contact_aligner"), n -> n.remove("Work"), n -> n.putInt("Paid", 33),
                n -> n.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).getCompound(1).putInt("Slot", 0),
                n -> n.getCompound("Work").getList("Charge", Tag.TAG_COMPOUND).remove(1));
        for (int i = 0; i < errors.size(); i++) {
            var damaged = valid.copy();
            errors.get(i).accept(damaged.getCompound(KEY));
            be.load(damaged.copy());
            be.processTick();
            h.assertTrue(be.quarantined() && !be.energyStorage().canReceive() && be.comparator() == 0 && be.items().getStackInSlot(0).isEmpty()
                    && save(be).equals(damaged), "Quarantine #" + i);
        }
        var sealed = save(be);
        h.setBlock(P, Blocks.AIR);
        var bodies = dropped(h);
        h.assertTrue(bodies.size() == 1 && bodies.get(0).getItem().getTag().getCompound("BlockEntityTag").getCompound(KEY).equals(sealed.getCompound(KEY)), "Keep original invalid payload on one body");
        h.succeed();
    }

    @GameTest(template="empty", batch="precision_machine")
    public static void survivalMenuGuardsPaidInputsAndRefundsOnlyPhysicalFeed(GameTestHelper h) {
        var be = build(h);
        try (var players = new GameTestPlayers(h)) {
            var user = player(h, players);
            user.setItemInHand(InteractionHand.MAIN_HAND, silicon());
            use(h, user);
            h.assertTrue(user.getMainHandItem().isEmpty() && ItemStack.matches(be.items().getStackInSlot(0), silicon()), "Hand loading");
            use(h, user);
            h.assertTrue(user.containerMenu instanceof PrecisionMenu, "An empty hand must open the actual menu");
            var menu = (PrecisionMenu) user.containerMenu;
            user.getInventory().setItem(9, water());
            menu.clicked(15, 0, ClickType.QUICK_MOVE, user);
            menu.setCarried(carrier());
            menu.clicked(2, 0, ClickType.PICKUP, user);
            h.assertTrue(menu.getCarried().isEmpty() && !menu.getSlot(3).isActive() && menu.slots.size() == 51
                    && ItemStack.matches(menu.getSlot(1).getItem(), water()) && ItemStack.matches(menu.getSlot(2).getItem(), carrier()), "Input slot mapping");
            be.energyStorage().receiveEnergy(64, false);
            be.processTick();
            menu.broadcastChanges();
            menu.clicked(1, 0, ClickType.PICKUP, user);
            menu.clicked(2, 0, ClickType.QUICK_MOVE, user);
            menu.clicked(0, 0, ClickType.SWAP, user);
            h.assertTrue(menu.locked() && menu.progress() == 1 && menu.paid() == 32 && menu.energy() == 32 && menu.duration() == 540
                    && menu.getCarried().isEmpty() && user.getInventory().isEmpty() && be.comparator() == 1, "A paid reservation cannot be edited");
            user.closeContainer();
            user.setShiftKeyDown(true);
            use(h, user);
            h.assertTrue(!be.locked() && be.progress() == 0 && be.energyStorage().getEnergyStored() == 32 && be.comparator() == 0, "No FE refund");
            for (var stack : List.of(silicon(), water(), carrier())) h.assertTrue(user.getInventory().findSlotMatchingItem(stack) >= 0, "Recover original " + stack);
            for (int i = 0; i < 15; i++) h.assertTrue(be.items().getStackInSlot(i).isEmpty(), "No second copy");
        }
        h.succeed();
    }
    @GameTest(template="empty", batch="precision_machine")
    public static void movingAnActiveMachineRestoresOneChargeAndRetiresOldViews(GameTestHelper h) {
        var original = build(h);
        fill(h, original);
        var inlet = original.items();
        var power = original.energyStorage();
        power.receiveEnergy(512, false);
        original.processTick();
        var initial = save(original);
        try (var players = new GameTestPlayers(h)) {
            var user = player(h, players);
            var menu = new PrecisionMenu(1, user.getInventory(), original);
            h.assertTrue(menu.stillValid(user), "Menu initially available");
            h.setBlock(P, Blocks.AIR);
            original.release();
            var drops = dropped(h);
            h.assertTrue(drops.size() == 1 && !menu.stillValid(user) && !power.canReceive() && inlet.getStackInSlot(1).isEmpty(), "Detached machine is inert");
            var drop = drops.get(0);
            var stack = drop.getItem().copy();
            drop.discard();
            user.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var floor = h.absolutePos(P.below());
            var hit = new BlockHitResult(floor.getCenter().add(0, .5, 0), Direction.UP, floor, false);
            h.assertTrue(user.gameMode.useItemOn(user, h.getLevel(), stack, InteractionHand.MAIN_HAND, hit).consumesAction() && stack.isEmpty(), "Place sealed controller");
            PrecisionMachineEntity restored = TestStackData.getBlockEntity(h, P);
            restored.processTick();
            h.assertTrue(restored != original && !menu.stillValid(user) && save(restored).getCompound(KEY).equals(initial.getCompound(KEY))
                    && restored.progress() == 1 && restored.energyStorage().getEnergyStored() == 480 && restored.energyStorage().receiveEnergy(512, false) == 0
                    && ItemStack.matches(restored.items().getStackInSlot(1), water()) && !restored.quarantined(), "Transport retains paid tick, meter and exact charge");
        }
        h.succeed();
    }

    @GameTest(template="empty", batch="precision_machine", timeoutTicks=680)
    public static void filterAndPowerInterruptionsPreserveACompletePhysicalOrder(GameTestHelper h) {
        var be = build(h);
        fill(h, be);
        // Installed machines tick before this callback. Supply the next cycle after inspecting
        // this one, including the initial charge before the first server tick.
        var cost = new int[] { be.energyStorage().receiveEnergy(32, false) };
        var tick = new int[1];
        var expected = CrystalProcess.prepare(List.of(silicon(), water(), carrier(), ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)).outputs();
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "Next server tick"))
                .thenExecuteFor(547, () -> {
                    int n = tick[0]++;
                    h.assertTrue(h.getLevel().getGameTime() == start + n + 1, "Observe consecutive server ticks");
                    int work = Math.min(540, n < 15 ? n + 1 : Math.max(15, n - 2));
                    if (n <= 542) {
                        h.assertTrue(be.progress() == work && be.paid() == work * 32 && be.energyStorage().getEnergyStored() == cost[0] - work * 32,
                                "Paid work at " + n + ": progress=" + be.progress() + " FE=" + be.paid() + " state=" + be.status());
                    }
                    if (n >= 15 && n < 18) h.assertTrue(be.progress() == 15 && be.status() == PrecisionMachineEntity.Status.STRUCTURE, "Filter pause at " + n);
                    int next = n + 1;
                    if (next == 15) h.setBlock(P.south(), Blocks.AIR);
                    if (next == 18) h.setBlock(P.south(), MaterialBlocks.FILTER_HOUSING.get());
                    if (next < 15 || next >= 17 && next < 544) {
                        int pay = next == 17 ? 31 : next == 18 ? 1 : 32;
                        int accepted = be.energyStorage().receiveEnergy(pay, false);
                        h.assertTrue(accepted == pay, "Accept the next charge once");
                        cost[0] += accepted;
                    }
                    if (n == 14 || n == 17 || n == 542) {
                        var before = save(be);
                        be.processTick();
                        h.assertTrue(before.equals(save(be)), "Do not advance a second time after a filter or energy change");
                    }
                    if (n == 19) h.assertTrue(be.progress() == 17 && be.paid() == 544, "Repaired filter resumes");
                    if (n == 131) {
                        var stamp = save(be);
                        be.load(stamp);
                        be.processTick();
                        h.assertTrue(stamp.equals(save(be)) && be.progress() == 129, "Continue a valid order once per tick");
                    }
                    if (n == 542) h.assertTrue(be.progress() == 540 && be.paid() == 17280 && be.items().getStackInSlot(6).isEmpty(), "No unpaid or early output");
                    if (n == 543) {
                        h.assertTrue(be.comparator() == 15 && be.status() == PrecisionMachineEntity.Status.COLLECT, "Full tray signal");
                        fill(h, be);
                    }
                }).thenExecute(() -> {
                    h.assertTrue(cost[0] == 17312 && be.progress() == 0 && be.paid() == 0 && be.energyStorage().getEnergyStored() == 32,
                            "No extra work while any paid output remains");
                    var ready = save(be);
                    var unpaid = ready.copy();
                    unpaid.getCompound(KEY).remove("Receipt");
                    be.load(unpaid);
                    h.assertTrue(be.quarantined() && be.items().extractItem(6, 1, false).isEmpty(), "Unpaid output cannot be collected");
                    be.load(ready);
                    var bottom = be.items(Direction.DOWN);
                    h.assertTrue(!be.quarantined() && ItemStack.matches(bottom.extractItem(6, 1, true), expected.get(0)) && save(be).equals(ready)
                            && be.items(Direction.UP).extractItem(6, 1, false).isEmpty() && bottom.getStackInSlot(0).isEmpty(), "Side and simulation");
                    try (var players = new GameTestPlayers(h)) {
                        var user = player(h, players);
                        var menu = new PrecisionMenu(2, user.getInventory(), be);
                        menu.clicked(6, 0, ClickType.QUICK_MOVE, user);
                        h.assertTrue(menu.getSlot(6).getItem().isEmpty() && user.getInventory().findSlotMatchingItem(expected.get(0)) >= 0,
                                "Shift click must collect a paid workpiece");
                        var partial = save(be);
                        be.load(partial);
                        h.assertTrue(!be.quarantined() && bottom.getStackInSlot(7).isEmpty() && be.comparator() == 15 && !menu.stillValid(user), "Resume partial collection");
                        var rest = be.items(Direction.DOWN);
                        for (int i = 1; i < expected.size(); i++) h.assertTrue(ItemStack.matches(rest.extractItem(6 + i, 64, false), expected.get(i)), "Collect coproduct " + i);
                        h.assertTrue(be.comparator() == 0 && !save(be).getCompound(KEY).contains("Receipt") && ItemStack.matches(be.items().getStackInSlot(2), carrier()), "Second feed still intact");
                    }
                    System.out.println("PRECISION_MACHINE_PASS paid_FE=17280 stored_FE=32 progress=540 stalls=3 receipt_reloads=2");
                }).thenSucceed();
    }

    @GameTest(template="empty", batch="precision_machine")
    public static void oneFeShortDoesNotStartOrRetainAStalePreview(GameTestHelper h) {
        var unit = build(h);
        fill(h, unit);
        unit.energyStorage().receiveEnergy(31, false);
        unit.processTick();
        h.assertTrue(!unit.locked() && unit.status() == PrecisionMachineEntity.Status.POWER && unit.progress() == 0
                && unit.energyStorage().getEnergyStored() == 31, "Insufficient energy");
        try (var players = new GameTestPlayers(h)) {
            var user = player(h, players);
            var menu = new PrecisionMenu(4, user.getInventory(), unit);
            menu.clicked(2, 0, ClickType.PICKUP, user);
            h.assertTrue(ItemStack.matches(menu.getCarried(), carrier()) && unit.items().getStackInSlot(2).isEmpty(), "Unpaid charge must remain editable");
            menu.clicked(15, 0, ClickType.PICKUP, user);
        }
        unit.energyStorage().receiveEnergy(1, false);
        h.runAfterDelay(3, () -> {
            h.assertTrue(unit.progress() == 0 && unit.duration() == 0 && unit.energyStorage().getEnergyStored() == 32
                    && unit.status() == PrecisionMachineEntity.Status.INPUT, "Removed fixture invalidates preview");
            h.succeed();
        });
    }

    @GameTest(template="empty", batch="precision_relay")
    public static void relayRecipeSocketAndRearContactDriveAVanillaLamp(GameTestHelper h) {
        var glass = new ItemStack(EngineeringComponentContent.GLASS_BLANK.get());
        var gold = new ItemStack(EngineeringItems.GOLD_WIRE.get());
        var wire = new ItemStack(EngineeringItems.COPPER_WIRE.get());
        var plate = new ItemStack(EngineeringItems.IRON_PLATE.get());
        var cells = List.of(ItemStack.EMPTY, glass, ItemStack.EMPTY, ItemStack.EMPTY, gold, ItemStack.EMPTY, wire, plate, wire.copy());
        var grid = CraftingInput.of(3, 3, cells);
        var recipe = (CraftingRecipe) h.getLevel().getRecipeManager().byKey(new ResourceLocation("astratech:photo_relay")).orElseThrow();
        var base = recipe.assemble(grid, h.getLevel().registryAccess());
        var structure = MaterialComposition.ZERO;
        for (var cell : cells) if (!cell.isEmpty()) structure = structure.plus(MaterialProfiles.require(cell));
        h.assertTrue(recipe.matches(grid, h.getLevel()) && base.is(PrecisionContent.PHOTO_RELAY.get().asItem())
                && structure.equals(MaterialProfiles.require(base)) && !MaterialProfiles.isRefiningAllowed(base), "Relay assembly and isolation");
        h.setBlock(P.below(), Blocks.STONE);
        h.setBlock(P, PrecisionContent.PHOTO_RELAY.get());
        h.setBlock(P.north(), Blocks.GLOWSTONE);
        h.setBlock(P.south(), Blocks.REDSTONE_LAMP);
        PhotoRelayEntity relay = TestStackData.getBlockEntity(h, P);
        var fake = new ItemStack(PrecisionContent.PHOTO_ARRAY.get());
        var original = OpticsProcess.exampleArray();
        h.assertTrue(!relay.install(fake) && !fake.isEmpty() && !h.getBlockState(P.south()).getValue(BlockStateProperties.LIT), "Bare ID cannot switch a lamp");
        try (var players = new GameTestPlayers(h)) {
            var user = player(h, players);
            user.setItemInHand(InteractionHand.MAIN_HAND, original.copy());
            use(h, user);
            h.assertTrue(ItemStack.matches(original, relay.array()) && user.getMainHandItem().isEmpty() && !relay.install(original.copy()), "Exactly one array");
        }
        var state = h.getBlockState(P);
        h.assertTrue(state.getValue(PhotoRelayBlock.POWER) == 15 && h.getBlockState(P.south()).getValue(BlockStateProperties.LIT), "Lamp connected to rear contact");
        for (var d : Direction.values()) h.assertTrue(h.getLevel().getSignal(h.absolutePos(P), d) == (d == Direction.NORTH ? 15 : 0), "Signal direction " + d);
        var saved = relay.saveWithoutMetadata();
        relay.load(saved);
        relay.sample();
        h.assertTrue(ItemStack.matches(original, relay.array()), "Restore actual array");
        h.setBlock(P.north(), Blocks.STONE);
        h.runAfterDelay(11, () -> {
            h.assertTrue(h.getBlockState(P).getValue(PhotoRelayBlock.POWER) == 0 && !h.getBlockState(P.south()).getValue(BlockStateProperties.LIT), "Solid cover turns lamp off");
            h.setBlock(P.north(), Blocks.SEA_LANTERN);
            relay.sample();
            h.assertTrue(h.getBlockState(P.south()).getValue(BlockStateProperties.LIT), "Lamp must relight");
            try (var players = new GameTestPlayers(h)) {
                var user = player(h, players);
                user.setShiftKeyDown(true);
                use(h, user);
                h.assertTrue(user.getInventory().findSlotMatchingItem(original) >= 0 && relay.eject().isEmpty()
                        && h.getBlockState(P).getValue(PhotoRelayBlock.POWER) == 0, "Eject intact and only once");
            }
            System.out.println("PHOTO_RELAY_PASS signal=15,0,15,0 outputs=1 lamp=true persisted=true");
            h.succeed();
        });
    }

    @GameTest(template="empty", batch="precision_relay")
    public static void dismantlingReturnsTheMountedArrayExactlyOnce(GameTestHelper h) {
        h.setBlock(P, PrecisionContent.PHOTO_RELAY.get());
        PhotoRelayEntity relay = TestStackData.getBlockEntity(h, P);
        var stack = OpticsProcess.exampleArray();
        h.assertTrue(relay.install(stack.copy()), "Install reference array");
        for (var d : Direction.Plane.HORIZONTAL) {
            var s = h.getBlockState(P).setValue(PhotoRelayBlock.FACING, d);
            h.getLevel().setBlock(h.absolutePos(P), s, 3);
            h.setBlock(P.relative(d), Blocks.GLOWSTONE);
            relay.sample();
            h.assertTrue(h.getLevel().getSignal(h.absolutePos(P), d) == 15 && !relay.array().isEmpty(), "Keep installed during rotation");
            h.setBlock(P.relative(d), Blocks.AIR);
        }
        h.setBlock(P, Blocks.AIR);
        relay.release();
        var drops = dropped(h);
        h.assertTrue(drops.size() == 2 && relay.eject().isEmpty() && !relay.install(stack.copy())
                && drops.stream().filter(e -> ItemStack.matches(e.getItem(), stack)).count() == 1
                && drops.stream().filter(e -> e.getItem().is(PrecisionContent.PHOTO_RELAY.get().asItem())).count() == 1,
                "Exactly one device and one physical array, no live old socket");
        h.succeed();
    }
}
