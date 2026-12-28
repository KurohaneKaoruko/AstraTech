package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.SteamFlueContactProcess;
import org.astratech.content.impurityseparator.ImpuritySeparatorBlock;
import org.astratech.content.impurityseparator.ImpuritySeparatorBlockEntity;
import org.astratech.content.impurityseparator.ImpuritySeparatorContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.StandardizationBlock;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialForms;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;
import org.astratech.material.StandardMatterComponent;
import org.astratech.registry.ModContent;

import static org.astratech.content.electrochemistry.ElectrochemistryMaterials.compoundLedger;

/** Check both real controllers, including inputs and residual matter from saves predating gas selectivity. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MixedGasSelectivityGameTests {
    private static final BlockPos SIEVE = new BlockPos(2, 1, 1), BENCH = new BlockPos(5, 1, 3);
    private static final int OUTPUT = StandardizationBlockEntity.INPUT_SLOTS;
    private static final Direction INPUT = Direction.WEST;

    private static ImpuritySeparatorBlockEntity separator(GameTestHelper h) {
        h.setBlock(SIEVE.below().south(), Blocks.BARREL);
        h.setBlock(SIEVE.south(), Blocks.OAK_FENCE);
        h.setBlock(SIEVE.below().south(2), Blocks.CAULDRON);
        h.setBlock(SIEVE.below().south(2).west(), Blocks.BARREL);
        h.setBlock(SIEVE.below().south(2).east(), Blocks.BARREL);
        h.setBlock(SIEVE.below().south(3), Blocks.OAK_SLAB);
        h.setBlock(SIEVE, ImpuritySeparatorContent.IMPURITY_SEPARATOR.get().defaultBlockState()
                .setValue(ImpuritySeparatorBlock.FACING, Direction.NORTH));
        ImpuritySeparatorBlockEntity sieve = TestStackData.getBlockEntity(h, SIEVE);
        h.assertTrue(sieve.inspect().formed(), "The real solids separator must be assembled");
        return sieve;
    }

    private static StandardizationBlockEntity bench(GameTestHelper h) {
        h.setBlock(BENCH, StandardizationContent.STANDARDIZATION_MACHINE.get().defaultBlockState()
                .setValue(StandardizationBlock.FACING, Direction.EAST));
        return TestStackData.getBlockEntity(h, BENCH);
    }

    private static IItemHandler port(GameTestHelper h, BlockEntity machine) {
        var port = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), Direction.UP);
        h.assertTrue(port != null, "Expected an exposed item capability");
        return port;
    }

    private static ItemStack flue() {
        var water = ImpurityMaterials.create(compoundLedger(MaterialCatalog.WATER, SteamEngineProcess.WATER_PER_CHARGE));
        return SteamEngineProcess.prepare(new ItemStack(Items.CHARCOAL), water).flue();
    }

    private static void reject(GameTestHelper h, IItemHandler inventory, int slot, ItemStack gas) {
        h.assertTrue(!inventory.isItemValid(slot, gas)
                && ItemStack.matches(gas, inventory.insertItem(slot, gas.copy(), true))
                && ItemStack.matches(gas, inventory.insertItem(slot, gas.copy(), false))
                && inventory.getStackInSlot(slot).isEmpty(), "Gas transferred into input " + slot);
    }

    private static ItemStack legacyGasUnit() {
        var air = SteamEngineProcess.importedAirPerCharge().partition(1_000_000).portion();
        var legacy = new ItemStack(ModContent.MATERIAL_GRAM.get(), 2);
        var lot = MaterialLot.mixture(MaterialCatalog.NATURAL_WATER, air);
        MaterialStackData.set(legacy, MaterialComponents.STANDARD_MATTER, new StandardMatterComponent(lot));
        return legacy;
    }

    private static void use(GameTestHelper h, ServerPlayer player, BlockPos local, boolean recover) {
        var pos = h.absolutePos(local);
        player.setPos(pos.north().getCenter());
        player.setShiftKeyDown(recover);
        if (recover) {
            for (int slot = 0; slot < 9; slot++) {
                if (player.getInventory().getItem(slot).isEmpty()) {
                    player.getInventory().selected = slot;
                    break;
                }
            }
            h.assertTrue(player.getMainHandItem().isEmpty(), "Do not replace previous recoveries");
        }
        var hit = new BlockHitResult(pos.getCenter(), Direction.NORTH, pos, false);
        h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                .consumesAction(), "Expected the real machine interaction");
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void smokeAndPartlyScrubbedGasStayOutOfBothOrdinaryMachines(GameTestHelper h) {
        var sieve = separator(h);
        var bench = bench(h);
        var solid = port(h, sieve);
        var packing = port(h, bench);
        var beforeSieve = sieve.saveWithoutMetadata();
        var beforeBench = bench.saveWithoutMetadata();
        var smoke = flue();
        var gas = ImpurityMaterials.requireContents(smoke);
        var air = SteamEngineProcess.importedAirPerCharge();
        var salt = ImpurityMaterials.create(compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_000));
        var water = compoundLedger(MaterialCatalog.WATER, 666_000);
        var brine = ElectrochemistryProcess.prepareBrine(salt, ImpurityMaterials.create(water)).product(Port.PREPARED_BRINE);
        var liquor = ElectrochemistryProcess.electrolyze(brine, 353_150).product(Port.CELL_LIQUOR);
        var partial = SteamFlueContactProcess.prepare(liquor, smoke).tail();
        h.assertTrue(SteamFlueContactProcess.accepts(partial)
                && ImpurityMaterials.requireContents(partial).totalMicrograms() == gas.totalMicrograms() - 44_000,
                "The real contact process should return a reusable mixed stream");
        // A valid mixture codec can hold an arbitrary child ledger, even under a misleading parent name.
        var nested = MaterialLedger.of(MaterialLot.mixture(MaterialCatalog.NATURAL_WATER, gas), gas.totalMicrograms());
        for (var stack : List.of(smoke, partial, ImpurityMaterials.create(gas.times(32)), ImpurityMaterials.create(air),
                ImpurityMaterials.create(gas.plus(water)), ImpurityMaterials.create(nested),
                TestStackData.transmuteCopy(smoke, ModContent.IMPURITY.get()), legacyGasUnit())) {
            reject(h, solid, 0, stack);
            for (int slot = 0; slot < OUTPUT; slot++) reject(h, packing, slot, stack);
        }
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setItemInHand(InteractionHand.MAIN_HAND, smoke.copy());
            for (BlockPos pos : List.of(SIEVE, BENCH)) {
                use(h, player, pos, false);
                h.assertTrue(ItemStack.matches(smoke, player.getMainHandItem()), "Retain every lot on player rejection");
            }
        }
        h.assertTrue(beforeSieve.equals(sieve.saveWithoutMetadata()) && beforeBench.equals(bench.saveWithoutMetadata()),
                "Neither simulation nor a rejected load may change the machines");
        h.succeed();
    }

    private static void restore(BlockEntity machine, ItemStackHandler inventory, MaterialLedger tail, long last) {
        var saved = machine.saveWithFullMetadata();
        saved.put("Inventory", inventory.serializeNBT());
        saved.putLong("LastOperation", last);
        if (tail != null) saved.put("Remainder", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, tail).result().orElseThrow());
        machine.load(saved.copy());
        machine.load(machine.saveWithFullMetadata());
    }

    private static MaterialLedger tail(StandardizationBlockEntity bench) {
        return MaterialLedger.CODEC.parse(NbtOps.INSTANCE, bench.saveWithoutMetadata().get("Remainder")).result().orElseThrow();
    }

    private static int held(ServerPlayer player, ItemStack expected) {
        int found = 0;
        for (var stack : player.getInventory().items) if (ItemStack.isSameItemSameTags(stack, expected)) found += stack.getCount();
        return found;
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void oldGasInputsAndPaidTailsReturnWholeWithoutAnotherOperation(GameTestHelper h) {
        var sieve = separator(h);
        var bench = bench(h);
        var original = flue();
        var archived = TestStackData.transmuteCopy(original, ModContent.IMPURITY.get());
        var solids = new ItemStackHandler(port(h, sieve).getSlots());
        solids.setStackInSlot(0, archived.copy());
        var packing = new ItemStackHandler(port(h, bench).getSlots());
        packing.setStackInSlot(0, original.copy());
        var oldUnit = legacyGasUnit();
        packing.setStackInSlot(StandardizationBlockEntity.SHELL_SLOT, oldUnit.copy());
        var queued = ImpurityMaterials.create(compoundLedger(MaterialCatalog.QUARTZ, 125));
        packing.setStackInSlot(1, queued.copy());
        long last = h.getLevel().getGameTime() - 25;
        restore(sieve, solids, null, last);
        restore(bench, packing, MaterialLedger.EMPTY, last);
        sieve.applyExternalWorkBudget(1);
        h.assertTrue(bench.receiveWork(1, INPUT, true) == 0 && bench.receiveWork(1, INPUT, false) == 0,
                "Do not charge for a legacy mixed input");
        bench.applyExternalWorkBudget(1);
        h.assertTrue(sieve.saveWithoutMetadata().getCompound("Inventory").equals(solids.serializeNBT())
                && bench.saveWithoutMetadata().getCompound("Inventory").equals(packing.serializeNBT())
                && tail(bench).equals(MaterialLedger.EMPTY), "An old in-place batch must survive an attempted split");
        // Isolate the historical remainder check from the mixed input check.
        var paid = SteamEngineProcess.importedAirPerCharge().partition(832_111).portion();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            use(h, player, SIEVE, true);
            use(h, player, BENCH, true);
            h.assertTrue(held(player, archived) == 1 && held(player, original) == 1 && held(player, oldUnit) == 2,
                    "Recover both original packages and both archived mixture units");
            var intact = new ItemStackHandler(port(h, bench).getSlots());
            intact.setStackInSlot(1, queued.copy());
            h.assertTrue(bench.saveWithoutMetadata().getCompound("Inventory").equals(intact.serializeNBT()),
                    "Never take a valid queued feed during recovery");
            restore(bench, intact, paid, last);
            reject(h, port(h, bench), 2, queued);
            h.assertTrue(bench.receiveWork(1, INPUT, true) == 0 && bench.receiveWork(1, INPUT, false) == 0
                    && tail(bench).equals(paid), "A paid binary tail cannot become two pure outputs or consume the next feed");
            use(h, player, BENCH, true);
            use(h, player, BENCH, true);
            use(h, player, SIEVE, true);
            h.assertTrue(held(player, archived) == 1 && held(player, original) == 1 && held(player, oldUnit) == 2
                    && held(player, ImpurityMaterials.create(paid)) == 1 && tail(bench).equals(MaterialLedger.EMPTY)
                    && bench.saveWithoutMetadata().getCompound("Inventory").equals(intact.serializeNBT())
                    && sieve.saveWithoutMetadata().getLong("LastOperation") == last
                    && bench.saveWithoutMetadata().getLong("LastOperation") == last,
                    "Only one intact residual batch returns, without new work, payment or reset");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void dismantledMachinesReturnAllMixedBatchesAndInvalidatePorts(GameTestHelper h) {
        var sieve = separator(h);
        var bench = bench(h);
        var smoke = flue();
        var paid = SteamEngineProcess.importedAirPerCharge().partition(723_111).portion();
        for (BlockEntity machine : List.of(sieve, bench)) {
            var inventory = new ItemStackHandler(port(h, machine).getSlots());
            inventory.setStackInSlot(0, smoke.copy());
            restore(machine, inventory, machine == bench ? paid : null, h.getLevel().getGameTime());
            var old = port(h, machine);
            var pos = machine.getBlockPos();
            h.getLevel().destroyBlock(pos, true);
            if (machine == bench) bench.dropContents(); else sieve.dropContents();
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.85)).stream()
                    .map(ItemEntity::getItem).filter(stack -> ImpurityMaterials.isImpurity(stack.getItem())).toList();
            h.assertTrue(drops.size() == (machine == bench ? 2 : 1)
                    && drops.stream().filter(stack -> ItemStack.matches(stack, smoke)).count() == 1
                    && (machine != bench || drops.stream().anyMatch(stack -> ItemStack.matches(stack, ImpurityMaterials.create(paid)))),
                    "Retain the whole feed and any separate paid tail exactly once after removal");
            var legal = ImpurityMaterials.create(compoundLedger(MaterialCatalog.CALCITE, 1_000));
            h.assertTrue(old.getStackInSlot(0).isEmpty() && !old.isItemValid(0, legal)
                    && ItemStack.matches(legal, old.insertItem(0, legal.copy(), false)) && old.extractItem(1, 1, false).isEmpty(),
                    "Removed machine must not accept another feed or yield the old one");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void pureNitrogenPacksAndChangingGasReservesSpaceForTheEntireOldTail(GameTestHelper h) {
        var bench = bench(h);
        var inventory = port(h, bench);
        var id = MaterialDefinitions.pureElement("nitrogen");
        var gas = ImpurityMaterials.requireContents(flue());
        var entry = gas.amountsMicrograms().entrySet().stream().filter(e -> e.getKey().identity().equals(id)).findFirst().orElseThrow();
        var nitrogen = MaterialLedger.of(entry.getKey(), entry.getValue());
        h.assertTrue(nitrogen.totalMicrograms() == 17_696_000 && inventory.insertItem(0, ImpurityMaterials.create(nitrogen), false).isEmpty(),
                "A pure lot matching the charge nitrogen must be admissible");
        var before = bench.saveWithoutMetadata();
        h.assertTrue(bench.receiveWork(1, INPUT, true) == 1 && before.equals(bench.saveWithoutMetadata())
                && bench.receiveWork(1, INPUT, false) == 1 && bench.receiveWork(1, INPUT, false) == 0,
                "Preview without charging, then charge just once");
        var grams = inventory.extractItem(OUTPUT, 64, false);
        var oldTail = tail(bench);
        h.assertTrue(grams.getCount() == 17 && StandardMaterials.requireLot(grams).equals(entry.getKey())
                && oldTail.totalMicrograms() == 696_000 && MaterialStackPacking.readCanonicalStack(grams).plus(oldTail).equals(nitrogen),
                "Pack exactly seventeen grams and carry the actual 696000 microgram nitrogen lot");
        var oxygen = compoundLedger(MaterialDefinitions.pureElement("oxygen"), 1_000_125);
        var slots = new ItemStackHandler(inventory.getSlots());
        slots.setStackInSlot(0, ImpurityMaterials.create(oxygen));
        for (int i = OUTPUT + 1; i < slots.getSlots(); i++) slots.setStackInSlot(i, new ItemStack(Items.COBBLESTONE, 64));
        restore(bench, slots, oldTail, h.getLevel().getGameTime());
        h.runAfterDelay(5, () -> {
            var port = port(h, bench);
            var blocked = bench.saveWithoutMetadata();
            h.assertTrue(bench.receiveWork(1, INPUT, true) == 0 && bench.receiveWork(1, INPUT, false) == 0
                    && blocked.equals(bench.saveWithoutMetadata()), "One free slot cannot cover both the new unit and previous gas tail");
            h.assertTrue(port.extractItem(OUTPUT + 1, 64, false).getCount() == 64 && bench.receiveWork(1, INPUT, false) == 1
                    && port.getStackInSlot(0).isEmpty() && bench.receiveWork(1, INPUT, false) == 0, "Retry once with room for both");
            var fresh = port.extractItem(OUTPUT, 64, false);
            var old = port.extractItem(OUTPUT + 1, 64, false);
            h.assertTrue(ItemStack.matches(ImpurityMaterials.create(oldTail), old) && tail(bench).totalMicrograms() == 125
                    && MaterialStackPacking.readCanonicalStack(fresh).plus(tail(bench)).equals(oxygen),
                    "The original nitrogen leaves intact, independently of the oxygen unit and tail");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void mineralSeparationAndSingleSpeciesBatchesStillUseActualLots(GameTestHelper h) {
        var sieve = separator(h);
        var bench = bench(h);
        var solids = port(h, sieve);
        var packing = port(h, bench);
        var minerals = compoundLedger(MaterialCatalog.QUARTZ, 60_000_000).plus(compoundLedger(MaterialCatalog.CALCITE, 100_000_000));
        var co2 = compoundLedger(MaterialCatalog.CARBON_DIOXIDE, 44_001).plus(compoundLedger(MaterialCatalog.CARBON_DIOXIDE, 43_999));
        var water = compoundLedger(MaterialCatalog.WATER, 3_600_001);
        h.assertTrue(co2.amountsMicrograms().size() == 2 && !MaterialForms.containsMixedGases(co2)
                && !MaterialForms.containsMixedGases(water) && solids.isItemValid(0, ImpurityMaterials.create(co2))
                && packing.isItemValid(0, ImpurityMaterials.create(water)),
                "Separate lots of one species and formula-bound atoms must not count as a gas mixture");
        h.assertTrue(solids.insertItem(0, ImpurityMaterials.create(minerals), false).isEmpty(), "Keep mineral feeds open");
        sieve.applyExternalWorkBudget(1);
        var first = ImpurityMaterials.requireContents(solids.extractItem(1, 1, false));
        var second = ImpurityMaterials.requireContents(solids.extractItem(2, 1, false));
        h.assertTrue(first.amountsMicrograms().size() == 1 && second.amountsMicrograms().size() == 1
                && first.plus(second).equals(minerals) && solids.getStackInSlot(0).isEmpty(), "Retain both actual mineral lots");
        h.assertTrue(packing.insertItem(0, ImpurityMaterials.create(co2), false).isEmpty() && bench.receiveWork(1, INPUT, false) == 1
                && ImpurityMaterials.requireContents(packing.extractItem(OUTPUT, 1, false)).equals(co2)
                && tail(bench).equals(MaterialLedger.EMPTY), "Return the complete pure compound batch with both actual sampled lots");
        h.succeed();
    }
}
