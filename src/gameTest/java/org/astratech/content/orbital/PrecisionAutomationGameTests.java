package org.astratech.content.orbital;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.precision.PrecisionMachineBlock;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.precision.PrecisionMenu;
import org.astratech.content.precision.PrecisionStation;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;

/** Forge interaction, slot filtering and real paid production. Nothing is injected into a paid receipt. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrecisionAutomationGameTests {
    private static final String BATCH = "precision_automation", KEY = PrecisionMachineEntity.KEY;
    private static final int OUT = PrecisionMachineEntity.OUTPUT;
    private static final BlockPos P = new BlockPos(3, 2, 3);
    private static final long G = 1_000_000L;

    private PrecisionAutomationGameTests() { }

    private static PrecisionMachineEntity station(GameTestHelper h, BlockPos pos, PrecisionMachineBlock block, Direction front) {
        BlockPos rear = pos.relative(front.getOpposite());
        if (block.station == PrecisionStation.LAUNCH) {
            for (var p : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, -1, 1)))
                h.setBlock(p, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            for (int i = 0; i < 3; ++i) h.setBlock(rear.above(i), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
        } else {
            h.setBlock(pos.below(), block.station == PrecisionStation.CRYSTAL
                    ? MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get() : MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(rear, MaterialBlocks.FILTER_HOUSING.get());
        }
        h.setBlock(pos, block.defaultBlockState().setValue(PrecisionMachineBlock.FACING, front));
        h.assertTrue(block.station.inspect(h.getLevel(), h.absolutePos(pos), front) == PrecisionStation.Fault.READY,
                "Real foundation and fittings at " + pos);
        return TestStackData.getBlockEntity(h, pos);
    }
    private static ItemStack batch(String id, long micrograms) {
        return ImpurityMaterials.create(MineralDeposits.amount(id, micrograms));
    }
    private static ItemStack blank() { return new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()); }
    private static ItemStack cooler() { return new ItemStack(EngineeringComponentContent.GLASS_COOLER.get()); }
    private static IItemHandler port(GameTestHelper h, PrecisionMachineEntity be, Direction side) {
        return TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, be.getBlockPos(), side);
    }
    private static void feed(GameTestHelper h, PrecisionMachineEntity be, int slot, ItemStack stack) {
        var inlet = port(h, be, Direction.WEST);
        var before = be.saveWithoutMetadata();
        h.assertTrue(inlet.insertItem(slot, stack.copy(), true).isEmpty() && before.equals(be.saveWithoutMetadata())
                && inlet.insertItem(slot, stack.copy(), false).isEmpty() && ItemStack.matches(inlet.getStackInSlot(slot), stack),
                "Accept exact stack through horizontal port " + be.automaticProgram() + "/" + slot);
    }
    private static void reject(GameTestHelper h, PrecisionMachineEntity be, int slot, ItemStack stack) {
        var inlet = port(h, be, Direction.EAST);
        var before = be.saveWithoutMetadata();
        h.assertTrue(!inlet.isItemValid(slot, stack) && ItemStack.matches(stack, inlet.insertItem(slot, stack.copy(), true))
                && ItemStack.matches(stack, inlet.insertItem(slot, stack.copy(), false)) && before.equals(be.saveWithoutMetadata()),
                "Incompatible input retained " + be.automaticProgram() + "/" + slot);
    }
    private static void use(GameTestHelper h, ServerPlayer player, PrecisionMachineEntity be, ItemStack hand, boolean sneak) {
        var pos = be.getBlockPos();
        player.setPos(pos.getCenter().add(0, 0, -2.5));
        player.setShiftKeyDown(sneak);
        player.setItemInHand(InteractionHand.MAIN_HAND, hand);
        var hit = new BlockHitResult(pos.getCenter().add(0, 0, -.5), Direction.NORTH, pos, false);
        h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), hand, InteractionHand.MAIN_HAND, hit).consumesAction(),
                "Interact through the server player");
    }
    private static void select(GameTestHelper h, ServerPlayer player, PrecisionMachineEntity be, String expected) {
        var tool = new ItemStack(Items.HOPPER);
        use(h, player, be, tool, false);
        h.assertTrue(be.automaticProgram().equals(expected) && tool.getCount() == 1 && player.containerMenu == player.inventoryMenu,
                "Expected " + expected + ", got " + be.automaticProgram());
    }
    private static void reload(GameTestHelper h, PrecisionMachineEntity be) {
        var before = be.saveWithoutMetadata();
        var previous = port(h, be, Direction.EAST);
        be.load(before.copy());
        be.processTick();
        h.assertTrue(!be.quarantined() && before.equals(be.saveWithoutMetadata()) && previous.getSlotLimit(0) == 0
                && previous.extractItem(OUT, 1, false).isEmpty(), "Same-tick reload cannot pay, move, or revive a cached port");
    }
    private static void corrupt(GameTestHelper h, PrecisionMachineEntity be, String program) {
        var valid = be.saveWithoutMetadata();
        var invalid = valid.copy();
        invalid.getCompound(KEY).putString("Automatic", program);
        be.load(invalid.copy());
        be.processTick();
        h.assertTrue(be.quarantined() && !be.energyStorage().canReceive() && be.items().getSlotLimit(0) == 0
                && be.saveWithoutMetadata().getCompound(KEY).equals(invalid.getCompound(KEY)), "Preserve invalid selection verbatim");
        be.load(valid);
        h.assertTrue(!be.quarantined(), "Restore valid input");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void hopperSelectsCompatibleJobsAndSneakPlacementStillWorks(GameTestHelper h) {
        var be = station(h, P, PrecisionContent.CONTACT_ALIGNER.get(), Direction.NORTH);
        var legacy = be.saveWithoutMetadata();
        be.load(legacy.copy());
        h.assertTrue(!legacy.getCompound(KEY).contains("Automatic") && !be.automatic() && !be.quarantined()
                && legacy.equals(be.saveWithoutMetadata()), "A21 station loads with automatic routing off");
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var old = port(h, be, Direction.WEST);
            var energy = be.energyStorage();
            h.assertTrue(energy.receiveEnergy(512, false) == 512, "Fill this tick's inlet");
            select(h, player, be, "contact_mask");
            h.assertTrue(!energy.canReceive() && old.getSlotLimit(0) == 0 && be.energyStorage().receiveEnergy(1, false) == 0,
                    "Switch retires cached ports without renewing the FE allowance");
            reject(h, be, 0, CrystalProcess.exampleCarrier());
            reject(h, be, 1, OpticsProcess.exampleMask());
            reject(h, be, 2, batch("rutile", 79_867));
            var menu = new PrecisionMenu(5, player.getInventory(), be);
            var mask = OpticsProcess.exampleMask();
            player.getInventory().setItem(9, mask.copy());
            h.assertTrue(menu.stillValid(player) && !menu.getSlot(1).mayPlace(mask) && menu.getSlot(1).mayPlace(new ItemStack(Items.COPPER_INGOT))
                    && menu.quickMoveStack(player, PrecisionMenu.END).isEmpty() && ItemStack.matches(player.getInventory().getItem(9), mask),
                    "Quick move cannot take the other job's input");
            select(h, player, be, "photo_array");
            h.assertTrue(!menu.stillValid(player), "Switch retires the old menu");
            reject(h, be, 0, blank());
            reject(h, be, 1, new ItemStack(Items.COPPER_INGOT));
            var bath = ImpurityMaterials.create(MineralDeposits.amount("water", 72 * G).plus(MineralDeposits.amount("copper_sulfate", 8 * G)));
            feed(h, be, 3, bath);
            reject(h, be, 4, batch("water", 72 * G));
            corrupt(h, be, "contact_mask");
            corrupt(h, be, "unknown_program");
            select(h, player, be, "manual");
            select(h, player, be, "photo_array");
            use(h, player, be, ItemStack.EMPTY, true);
            h.assertTrue(!be.automatic() && be.items().getStackInSlot(3).isEmpty() && player.getInventory().contains(bath),
                    "Empty-hand sneak disables routing and recovers a waiting charge");
            select(h, player, be, "contact_mask");
            select(h, player, be, "photo_array");
            feed(h, be, 4, batch("water", 72 * G));
            reject(h, be, 3, bath);
            var hopper = new ItemStack(Items.HOPPER);
            use(h, player, be, hopper, true);
            h.assertTrue(hopper.isEmpty() && h.getLevel().getBlockState(be.getBlockPos().north()).is(Blocks.HOPPER)
                    && be.automaticProgram().equals("photo_array"), "Sneak use places a real hopper without changing selection");
        }
        h.succeed();
    }

    private static List<ItemStack> dishParts() {
        return List.of(blank(), batch("silver", OrbitalFabrication.SILVER_MICROGRAMS), batch("titanium", OrbitalFabrication.TITANIUM_MICROGRAMS),
                batch("water", OrbitalFabrication.WATER_MICROGRAMS), new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get()));
    }
    private static List<ItemStack> satelliteParts() {
        return List.of(OrbitalFabrication.exampleDish(), OpticsProcess.exampleArray(), new ItemStack(LowPressureSteamEngineContent.ENGINE_ITEM.get()),
                new ItemStack(NativePowerContent.MECHANICAL_GENERATOR.get()), new ItemStack(EngineeringItems.GOLD_WIRE.get()),
                new ItemStack(EngineeringItems.COPPER_WIRE.get()));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void everyAssemblySlotAndBothPropellantThresholdsRespectTheSelection(GameTestHelper h) {
        var bench = station(h, P.west(), OrbitalContent.ORBITAL_WORKBENCH.get(), Direction.NORTH);
        var pad = station(h, P.east(), OrbitalContent.LAUNCH_CONTROLLER.get(), Direction.NORTH);
        var dish = dishParts();
        var satellite = satelliteParts();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            select(h, player, bench, "collector_dish");
            for (int i = 0; i < satellite.size(); ++i) reject(h, bench, i, satellite.get(i));
            select(h, player, bench, "collector_satellite");
            for (int i = 0; i < dish.size(); ++i) reject(h, bench, i, dish.get(i));
            for (int i = satellite.size() - 1; i >= 0; --i) feed(h, bench, i, satellite.get(i));
            corrupt(h, bench, "collector_dish");
            select(h, player, pad, "ground_test");
            reject(h, pad, 0, OrbitalFabrication.exampleSatellite());
            h.assertTrue(pad.items().isItemValid(1, batch("hydrogen", 12 * G)) && pad.items().isItemValid(2, batch("oxygen", 96 * G)),
                    "Trial-sized packets still work for ground tests");
            select(h, player, pad, "launch");
            reject(h, pad, 0, cooler());
            reject(h, pad, 1, batch("hydrogen", 96 * G - 1));
            reject(h, pad, 2, batch("oxygen", 768 * G - 1));
            var tagged = batch("oxygen", 768 * G);
            tagged.getOrCreateTag().putString("Foreign", "keep");
            reject(h, pad, 2, tagged);
            feed(h, pad, 2, batch("oxygen", 768 * G));
            feed(h, pad, 1, batch("hydrogen", 96 * G));
            feed(h, pad, 0, OrbitalFabrication.exampleSatellite());
            pad.energyStorage().receiveEnergy(512, false);
            pad.processTick();
            var snapshot = pad.saveWithoutMetadata().getCompound(KEY);
            select(h, player, pad, "manual");
            select(h, player, pad, "launch");
            reload(h, pad);
            h.assertTrue(snapshot.equals(pad.saveWithoutMetadata().getCompound(KEY)) && pad.paid() == 32 && pad.progress() == 1
                    && pad.energyStorage().getEnergyStored() == 480 && !OrbitalLedger.get(h.getLevel()).contains(snapshot.getUUID("Flight")),
                    "Changing modes must not issue a new ticket or bypass payment");
            corrupt(h, pad, "ground_test");
            use(h, player, pad, ItemStack.EMPTY, true);
            h.assertTrue(!pad.automatic() && pad.progress() == 0 && pad.energyStorage().getEnergyStored() == 480
                    && player.getInventory().contains(OrbitalFabrication.exampleSatellite()), "Cancel returns the payload without a FE refund");
        }
        h.succeed();
    }

    private static HopperBlockEntity hopper(GameTestHelper h, BlockPos pos, Direction front) {
        h.setBlock(pos, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, front));
        return TestStackData.getBlockEntity(h, pos);
    }
    private static int items(HopperBlockEntity hopper) {
        int total = 0;
        for (int slot = 0; slot < hopper.getContainerSize(); ++slot) total += hopper.getItem(slot).getCount();
        return total;
    }
    private static int outputs(PrecisionMachineEntity be) {
        int total = 0;
        for (int slot = OUT; slot < PrecisionMachineEntity.SLOTS; ++slot) total += be.items().getStackInSlot(slot).getCount();
        return total;
    }
    private static ItemStack in(PrecisionMachineEntity machine, int slot) { return machine.items().getStackInSlot(slot); }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 320)
    public static void paidTrialReturnsEnoughGasAndToolingBeforeCheckingTheHopper(GameTestHelper h) {
        var pad = station(h, P, OrbitalContent.LAUNCH_CONTROLLER.get(), Direction.NORTH);
        var bin = hopper(h, P.north(), Direction.SOUTH);
        try (var players = new GameTestPlayers(h)) { select(h, players.create(), pad, "ground_test"); }
        feed(h, pad, 0, cooler());
        feed(h, pad, 1, batch("hydrogen", 24 * G));
        feed(h, pad, 2, batch("oxygen", 191 * G));
        long start = h.getLevel().getGameTime();
        int[] due = {0}, toPay = {6_400 - pad.energyStorage().receiveEnergy(512, false)};
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First server tick"))
                .thenExecuteFor(249, () -> {
                    long now = h.getLevel().getGameTime();
                    int t = Math.toIntExact(now - start);
                    if (toPay[0] > 0) toPay[0] -= pad.energyStorage().receiveEnergy(toPay[0], false);
                    if (t <= 200) {
                        h.assertTrue(pad.paid() == 32 * t && pad.progress() == t && outputs(pad) == 0 && items(bin) == 0,
                                "No early output during paid trial " + t);
                        return;
                    }
                    if (t == 201) {
                        var side = port(h, pad, Direction.WEST);
                        var snapshot = pad.saveWithoutMetadata();
                        h.assertTrue(pad.comparator() == 15 && outputs(pad) == 4 && pad.locked() && toPay[0] == 0
                                && pad.energyStorage().getEnergyStored() == 0 && port(h, pad, Direction.UP).extractItem(OUT, 1, true).isEmpty()
                                && !side.extractItem(OUT, 1, true).isEmpty() && side.extractItem(OUT + 1, 1, false).isEmpty()
                                && side.extractItem(OUT + 3, 1, false).isEmpty() && snapshot.equals(pad.saveWithoutMetadata()),
                                "Keep gas and fixture for reuse while exposing paid products horizontally");
                        corrupt(h, pad, "launch");
                        reload(h, pad);
                    }
                    if (t > 201 && (now & 7L) == 0) {
                        ++due[0];
                        reload(h, pad);
                    }
                    if (t <= 225) {
                        h.assertTrue(items(bin) == 0 && outputs(pad) == 4 - Math.min(2, due[0]),
                                "One internal move per eight ticks, never eject into a return hopper at " + t);
                    }
                    if (t == 225) {
                        h.assertTrue(ItemStack.matches(in(pad, 0), cooler()) && ItemStack.matches(in(pad, 1), batch("hydrogen", 12 * G))
                                && in(pad, 2).isEmpty() && ItemStack.matches(in(pad, OUT + 2), batch("oxygen", 95 * G)),
                                "Only next-charge quantities and the actual ground fixture are reusable");
                        h.setBlock(P.north(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
                        h.setBlock(P.north().west(), Blocks.REDSTONE_BLOCK);
                    }
                    if (t == 233) {
                        h.assertTrue(!bin.getBlockState().getValue(HopperBlock.ENABLED) && items(bin) == 0 && outputs(pad) == 2,
                                "A powered hopper cannot receive the paid products");
                        for (int i = 0; i < bin.getContainerSize(); ++i) bin.setItem(i, new ItemStack(Items.STONE, 64));
                        h.setBlock(P.north().west(), Blocks.AIR);
                    }
                    if (t == 241) {
                        h.assertTrue(bin.getBlockState().getValue(HopperBlock.ENABLED) && items(bin) == 320 && outputs(pad) == 2,
                                "Full hopper preserves the receipt and both outputs");
                        bin.setItem(0, ItemStack.EMPTY);
                    }
                    if (t == 249) {
                        h.assertTrue(items(bin) == 257 && ImpurityMaterials.requireContents(bin.getItem(0)).totalMicrograms() == 108 * G
                                && outputs(pad) == 1 && pad.comparator() == 15, "One newly available slot receives only the returned water");
                        try (var players = new GameTestPlayers(h)) {
                            var player = players.create();
                            var old = port(h, pad, Direction.WEST);
                            select(h, player, pad, "manual");
                            h.assertTrue(old.extractItem(OUT + 2, 1, false).isEmpty()
                                    && port(h, pad, Direction.WEST).extractItem(OUT + 2, 1, false).isEmpty(), "Manual side is input only");
                            select(h, player, pad, "ground_test");
                            use(h, player, pad, ItemStack.EMPTY, true);
                            h.assertTrue(!pad.automatic() && pad.comparator() == 0 && player.getInventory().contains(batch("oxygen", 95 * G))
                                    && outputs(pad) == 0 && ItemStack.matches(in(pad, 0), cooler()), "First withdrawal only takes remaining product");
                        }
                    }
                }).thenSucceed();
    }

    private static MaterialComposition total(List<PrecisionMachineEntity> machines, HopperBlockEntity bin, ItemStack collected) {
        var result = collected.isEmpty() ? MaterialComposition.ZERO : MaterialProfiles.require(collected).times(collected.getCount());
        for (var machine : machines) {
            for (int slot = 0; slot < PrecisionMachineEntity.SLOTS; ++slot) {
                ItemStack stack = in(machine, slot);
                if (!stack.isEmpty()) result = result.plus(MaterialProfiles.require(stack).times(stack.getCount()));
            }
        }
        for (int slot = 0; slot < bin.getContainerSize(); ++slot) {
            ItemStack stack = bin.getItem(slot);
            if (!stack.isEmpty()) result = result.plus(MaterialProfiles.require(stack).times(stack.getCount()));
        }
        return result;
    }
    private static void fund(List<PrecisionMachineEntity> machines, int[] remaining) {
        for (int i = 0; i < machines.size(); ++i) {
            if (remaining[i] > 0) remaining[i] -= machines.get(i).energyStorage().receiveEnergy(remaining[i], false);
        }
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 2300)
    public static void oneFixtureAndOneMaskServeTwoWafersAndConveyACollectorToAnUnfuelledPad(GameTestHelper h) {
        var crystal = station(h, P.west(), PrecisionContent.CRYSTAL_PULLER.get(), Direction.NORTH);
        var tools = station(h, P.north(), PrecisionContent.CONTACT_ALIGNER.get(), Direction.SOUTH);
        var aligner = station(h, P, PrecisionContent.CONTACT_ALIGNER.get(), Direction.NORTH);
        var mirror = station(h, P.north().east(), OrbitalContent.ORBITAL_WORKBENCH.get(), Direction.SOUTH);
        var bench = station(h, P.east(), OrbitalContent.ORBITAL_WORKBENCH.get(), Direction.NORTH);
        var pad = station(h, P.east(2), OrbitalContent.LAUNCH_CONTROLLER.get(), Direction.NORTH);
        var bin = hopper(h, P.west().north(), Direction.DOWN);
        var machines = List.of(crystal, tools, aligner, mirror, bench, pad);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            select(h, player, crystal, "crystal");
            select(h, player, tools, "contact_mask");
            select(h, player, aligner, "contact_mask");
            select(h, player, aligner, "photo_array");
            select(h, player, mirror, "collector_dish");
            select(h, player, bench, "collector_dish");
            select(h, player, bench, "collector_satellite");
            select(h, player, pad, "ground_test");
            select(h, player, pad, "launch");
        }
        var carrier = new ItemStack(PrecisionContent.EMPTY_CARRIER.get());
        var rinse = batch("water", 72 * G + 11);
        var coating = batch("anatase", 61_098_255_000L);
        var salt = batch("copper_sulfate", 8 * G);
        var solvent = batch("water", 72 * G);
        feed(h, crystal, 0, StandardMaterials.gram(MaterialDefinitions.pureElement("silicon")).copyWithCount(56));
        feed(h, crystal, 1, batch("water", 36 * G));
        feed(h, crystal, 2, carrier);
        feed(h, tools, 0, blank());
        feed(h, tools, 1, new ItemStack(Items.COPPER_INGOT));
        feed(h, tools, 4, rinse);
        feed(h, aligner, 2, coating);
        feed(h, aligner, 3, salt);
        feed(h, aligner, 4, solvent);
        var dish = dishParts();
        var parts = satelliteParts();
        for (int i = 0; i < dish.size(); ++i) feed(h, mirror, i, dish.get(i));
        for (int i = 2; i < parts.size(); ++i) feed(h, bench, i, parts.get(i));
        int[] due = {34_560, 4_800, 19_200, 14_080, 25_600, 0};
        ItemStack[] collected = {ItemStack.EMPTY}, mask = {ItemStack.EMPTY};
        var inputs = total(machines, bin, ItemStack.EMPTY);
        long start = h.getLevel().getGameTime();
        fund(machines, due);
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First manufacturing tick"))
                .thenExecuteFor(2150, () -> {
                    int t = Math.toIntExact(h.getLevel().getGameTime() - start);
                    fund(machines, due);
                    if (t == 300) {
                        mask[0] = in(aligner, 1);
                        h.assertTrue(OpticsProcess.isMask(mask[0]) && !in(aligner, 5).isEmpty() && ItemStack.matches(in(tools, 4), rinse)
                                && outputs(tools) == 1 && tools.comparator() == 15, "Mask and anode delivered, rinse kept and glass saved");
                        var side = port(h, tools, Direction.EAST);
                        var before = tools.saveWithoutMetadata();
                        var sample = side.extractItem(OUT + 2, 1, true);
                        h.assertTrue(!sample.isEmpty() && tools.saveWithoutMetadata().equals(before), "Simulating collection does not modify receipt");
                        collected[0] = side.extractItem(OUT + 2, 1, false);
                        h.assertTrue(ItemStack.matches(collected[0], sample) && side.extractItem(OUT + 2, 1, false).isEmpty()
                                && tools.comparator() == 0 && !tools.locked(), "Extract the glass return exactly once over the horizontal capability");
                    }
                    if (t == 565 || t == 1008 || t == 1600) {
                        for (var station : machines) reload(h, station);
                    }
                    if (t == 1100) {
                        h.assertTrue(crystal.progress() > 0 && bench.progress() > 0 && !in(crystal, 2).isEmpty()
                                && ItemStack.matches(mask[0], in(aligner, 1)) && in(aligner, 4).isEmpty()
                                && ImpurityMaterials.requireContents(in(aligner, 3)).totalMicrograms() == 80 * G,
                                "A single returned carrier, mask and bath unlock the second run");
                    }
                }).thenExecute(() -> {
                    for (int i = 0; i < machines.size(); ++i) {
                        var be = machines.get(i);
                        h.assertTrue(due[i] == 0 && be.energyStorage().getEnergyStored() == 0 && be.paid() == 0 && outputs(be) == 0
                                && !be.quarantined() && be.automatic(), "Finish exact FE budget and every return at " + be.automaticProgram());
                    }
                    h.assertTrue(items(bin) == 4 && ItemStack.matches(in(crystal, 2), carrier) && in(crystal, 0).isEmpty()
                            && in(crystal, 1).isEmpty() && ItemStack.matches(in(aligner, 1), mask[0]) && in(aligner, 4).isEmpty(),
                            "A single empty fixture, one original mask and all four silicon returns");
                    h.assertTrue(ImpurityMaterials.requireContents(in(aligner, 2)).equals(ImpurityMaterials.requireContents(coating)
                                    .partition(79_867).remainder().partition(79_867).remainder())
                            && ImpurityMaterials.requireContents(in(aligner, 3)).equals(ImpurityMaterials.requireContents(salt)
                                    .plus(ImpurityMaterials.requireContents(solvent)))
                            && ImpurityMaterials.requireContents(in(aligner, 5)).totalMicrograms() == MaterialProfiles.COPPER_INGOT_MICROGRAMS - 40 * G - 128_000,
                            "Retain exact coating, bath and anode after two paid exposures");
                    h.assertTrue(OrbitalFabrication.isSatellite(in(pad, 0)) && !pad.saveWithoutMetadata().getCompound(KEY).contains("Flight")
                            && OpticsProcess.isArray(in(bench, 1)) && inputs.equals(total(machines, bin, collected[0])),
                            "First array in the unfuelled payload, second in the empty bench, no unpaid launch or lost material");
                    System.out.println("PRECISION_AUTOMATION_PASS FE=98240 wafers=2 arrays=2 satellite=1 returns=4");
                }).thenSucceed();
    }
}
