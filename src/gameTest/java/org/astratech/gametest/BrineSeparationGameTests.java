package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Plan;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.electrochemistry.brine.BrineSeparation;
import org.astratech.content.electrochemistry.brine.BrineSeparationMaterials;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BrineSeparationGameTests {
    private static final BlockPos MIX = new BlockPos(4, 1, 1), CELL = new BlockPos(6, 1, 3);
    private static final BlockPos CRUSHER = new BlockPos(3, 2, 6);
    private static final String[][] CRUSHER_LAYERS = {
            {"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
            {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"},
            {".....", ".FhF.", ".....", ".....", "....."}
    };

    private BrineSeparationGameTests() { }

    @GameTest(template = "empty")
    public static void namedCrushedLotRetainsSaltGypsumAndBothFullExcessFeeds(GameTestHelper helper) {
        ItemStack crushed = crushed(4), water = pure(MaterialCatalog.WATER, 3_000_000);
        Plan plan = ElectrochemistryProcess.prepareBrine(crushed, water);
        MaterialLedger actualBrine = ElectrochemistryProcess.solutionContents(read(plan.product(Port.PREPARED_BRINE)),
                ElectrochemistryMaterials.PREPARED_BRINE);
        ItemStack cake = plan.product(Port.HALITE_FILTER_CAKE);
        helper.assertTrue(actualBrine.totalMicrograms() == 900_000
                        && actualBrine.elementalComposition().equals(ElectrochemistryProcess.brineContents().elementalComposition())
                        && BrineSeparation.isFilterCake(cake) && read(cake).totalMicrograms() == 58_500
                        && BrineSeparation.isCrushedHalite(plan.remainders().get(0))
                        && read(plan.remainders().get(0)).totalMicrograms() == 877_500
                        && read(plan.remainders().get(1)).totalMicrograms() == 2_334_000,
                "A single actual 80:20 dose gives only model brine and its named gypsum cake; all excess remains physical");
        MaterialProcessAudit.requireConserved(read(crushed).plus(read(water)),
                plan.allOutputs().stream().map(BrineSeparationGameTests::read).toList(), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        helper.assertTrue(plan.survivalEquipmentImplemented() && plan.requirements().isEmpty()
                        && plan.workTicks() == 1 && plan.generatedFe() == 0 && plan.consumedFe() == 0,
                "Only ambient brine preparation has a survival assembly; ideal dissolution needs no FE and generates none");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unnamedMixturesElementsRawOreAndWrongAssaysCannotImpersonateCrushedSalt(GameTestHelper helper) {
        MaterialLedger flat = contents(1);
        ItemStack unnamed = ImpurityMaterials.create(flat);
        MaterialComposition saltElements = compound(MaterialCatalog.SODIUM_CHLORIDE, 234_000).elementalComposition();
        MaterialLedger elements = MaterialLedger.EMPTY;
        for (var entry : saltElements.elements().entrySet()) {
            elements = elements.plus(MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement(entry.getKey())), entry.getValue()));
        }
        ItemStack elementPacket = ImpurityMaterials.create(elements);
        ItemStack wrongAssay = ImpurityMaterials.create(ElectrochemistryMaterials.solution(BrineSeparationMaterials.CRUSHED_HALITE,
                compound(MaterialCatalog.SODIUM_CHLORIDE, 234_000).plus(compound(MaterialCatalog.GYPSUM, 58_501))));
        for (ItemStack rejected : List.of(unnamed, elementPacket, GeologyContent.HALITE_ORE_ITEM.toStack(), wrongAssay,
                pure(MaterialCatalog.GYPSUM, 58_500), ItemStack.EMPTY)) {
            helper.assertTrue(!BrineSeparation.acceptsSaltFeed(rejected),
                    "Only actual pure NaCl or the explicit crushed binary identity may enter the salt port");
        }
        ItemStack badWater = ImpurityMaterials.create(compound(MaterialCatalog.WATER, 666_000).plus(compound(MaterialCatalog.GYPSUM, 1)));
        boolean rejected = false;
        try { BrineSeparation.prepare(crushed(1), badWater); } catch (IllegalArgumentException expected) { rejected = true; }
        helper.assertTrue(rejected && !BrineSeparation.isFilterCake(pure(MaterialCatalog.GYPSUM, 58_500)),
                "Dirty water and an unnamed gypsum packet cannot impersonate process-qualified channels");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 190)
    public static void minedHalitePassesRealCrusherPlayerPreparationAndActualElectrolyzer(GameTestHelper helper) {
        BlockPos sourcePos = new BlockPos(6, 1, 6);
        helper.setBlock(sourcePos, GeologyContent.HALITE_ORE.get());
        GameTestPlayers players = new GameTestPlayers(helper);
        var player = players.create();
        List<ItemStack> drops = Block.getDrops(helper.getBlockState(sourcePos), helper.getLevel(), helper.absolutePos(sourcePos),
                null, player, new ItemStack(Items.IRON_PICKAXE));
        helper.assertTrue(drops.size() == 1 && drops.get(0).is(GeologyContent.HALITE_ORE_ITEM.get()),
                "The mined evaporite source yields its real calibrated ore batch");
        MaterialLedger source = read(drops.get(0)).plus(compound(MaterialCatalog.WATER, 666_000));
        JawCrusherBlockEntity crusher = buildCrusher(helper);
        player.setItemInHand(InteractionHand.MAIN_HAND, drops.get(0).copy());
        player.setItemInHand(InteractionHand.OFF_HAND, FormingTools.FORMING_CRANK.toStack());
        crusher.insertFromPlayer(player, player.getMainHandItem());
        for (int crank = 0; crank < 25; crank++) crusher.stroke(player);
        helper.assertTrue(crusher.progress() == 0 && crusher.menuInventory().getStackInSlot(0).isEmpty(),
                "The actual crusher completes its hand-cranked ore batch");
        crusher.collect(player);
        helper.assertTrue(BrineSeparation.isCrushedHalite(player.getMainHandItem())
                        && read(player.getMainHandItem()).totalMicrograms() == GeologyMaterials.HALITE_ORE_ITEM_MICROGRAMS,
                "Crushing preserves all salt and gypsum in one unsorted named packet");
        ElectrochemistryMachineBlockEntity mix = station(helper, MIX, Stage.PREPARE_BRINE);
        ElectrochemistryMachineBlockEntity cell = station(helper, CELL, Stage.ELECTROLYZE);
        movePlayer(player, mix);
        mix.interact(player, player.getMainHandItem());
        player.setItemInHand(InteractionHand.MAIN_HAND, pure(MaterialCatalog.WATER, 666_000));
        mix.interact(player, player.getMainHandItem());
        helper.assertTrue(player.getMainHandItem().isEmpty(), "Real player loading transfers the mined crushed feed and actual water");
        int[] supplied = {0};
        boolean[] transferred = {false};
        List<ItemStack> tails = new ArrayList<>();
        helper.onEachTick(() -> {
            if (!transferred[0] && !mix.items().getStackInSlot(3).isEmpty()) {
                transferred[0] = true;
                ItemStack brine = mix.items().extractItem(3, 1, false);
                tails.add(mix.items().extractItem(4, 64, false));
                tails.add(mix.items().extractItem(0, 64, false));
                helper.assertTrue(read(tails.get(0)).totalMicrograms() == 58_500
                                && read(tails.get(1)).totalMicrograms() == GeologyMaterials.HALITE_ORE_ITEM_MICROGRAMS - 292_500
                                && mix.items().getStackInSlot(1).isEmpty(),
                        "The first filtered pulse retains every gypsum microgram and the complete unprocessed ore tail");
                movePlayer(player, cell);
                player.setItemInHand(InteractionHand.MAIN_HAND, brine);
                cell.interact(player, player.getMainHandItem());
                helper.assertTrue(player.getMainHandItem().isEmpty(), "The actual model brine is accepted by the existing cell consumer");
            }
            if (!transferred[0]) return;
            if (supplied[0] < 1_920) supplied[0] += cell.energyStorage().receiveEnergy(Math.min(48, 1_920 - supplied[0]), false);
            if (cell.items().getStackInSlot(3).isEmpty()) return;
            List<MaterialLedger> terminal = new ArrayList<>(tails.stream().map(BrineSeparationGameTests::read).toList());
            for (int slot = 0; slot < 6; slot++) if (!cell.items().getStackInSlot(slot).isEmpty()) terminal.add(read(cell.items().getStackInSlot(slot)));
            MaterialProcessAudit.requireConserved(source, terminal, MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            helper.assertTrue(supplied[0] == 1_920 && cell.energyStorage().getEnergyStored() == 0
                            && read(cell.items().getStackInSlot(3)).totalMicrograms() == 795_356
                            && WetGasBatchPackets.require(cell.items().getStackInSlot(4), GasBatchPackets.Species.CHLORINE).gasMicrograms() == 71_000
                            && WetGasBatchPackets.require(cell.items().getStackInSlot(5), GasBatchPackets.Species.HYDROGEN).gasMicrograms() == 2_000
                            && WetGasBatchPackets.require(cell.items().getStackInSlot(4)).waterMicrograms() == 15_822
                            && WetGasBatchPackets.require(cell.items().getStackInSlot(5)).waterMicrograms() == 15_822,
                    "The real model cell spends preheat plus reaction work and retains liquor, both wet gases and every upstream tail");
            players.close();
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void fullGypsumCakeOutputPreventsConsumptionThenCommitsBothProductsTogether(GameTestHelper helper) {
        ElectrochemistryMachineBlockEntity mix = station(helper, MIX, Stage.PREPARE_BRINE);
        ItemStack dry = crushed(1), water = pure(MaterialCatalog.WATER, 666_000);
        insert(helper, mix, 0, dry);
        insert(helper, mix, 1, water);
        ItemStack blocker = ElectrochemistryProcess.prepareBrine(dry, water).product(Port.HALITE_FILTER_CAKE);
        CompoundTag saved = mix.saveWithFullMetadata();
        CompoundTag malformed = saved.copy();
        putStack(helper, malformed, 4, blocker.copyWithCount(2));
        mix.loadCustomOnly(malformed, helper.getLevel().registryAccess());
        helper.assertTrue(mix.quarantined() && mix.saveWithFullMetadata()
                        .get(ElectrochemistryMachineBlockEntity.STATE_KEY).equals(malformed.get(ElectrochemistryMachineBlockEntity.STATE_KEY)),
                "A count-two nonstackable cake is illegal saved inventory and is preserved as one opaque machine state");
        putStack(helper, saved, 4, blocker);
        mix.loadCustomOnly(saved, helper.getLevel().registryAccess());
        helper.assertTrue(!mix.quarantined() && blocker.getMaxStackSize() == 1,
                "One actual nonstackable filter cake is valid persisted inventory and fills its output slot");
        mix.processTick();
        helper.assertTrue(mix.result() == ElectrochemistryMachineBlockEntity.Result.OUTPUT_BLOCKED && mix.progress() == 0
                        && ItemStack.matches(mix.items().getStackInSlot(0), dry) && ItemStack.matches(mix.items().getStackInSlot(1), water)
                        && mix.items().getStackInSlot(3).isEmpty(),
                "A blocked cake outlet reserves neither feed and emits no partial brine");
        helper.assertTrue(mix.items().extractItem(4, 1, false).getCount() == 1, "The player or automation can clear the actual blockage");
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(mix.items().getStackInSlot(0).isEmpty() && mix.items().getStackInSlot(1).isEmpty()
                            && read(mix.items().getStackInSlot(3)).totalMicrograms() == 900_000
                            && BrineSeparation.isFilterCake(mix.items().getStackInSlot(4)),
                    "Clearing capacity permits one complete atomic brine-and-cake commit");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void paidDissolutionWorkReloadPreservesExactSourceAndExpiresOldCapabilities(GameTestHelper helper) {
        ElectrochemistryMachineBlockEntity mix = station(helper, MIX, Stage.PREPARE_BRINE);
        insert(helper, mix, 0, crushed(1));
        insert(helper, mix, 1, pure(MaterialCatalog.WATER, 666_000));
        mix.processTick();
        helper.assertTrue(mix.progress() == 1 && mix.items().getStackInSlot(3).isEmpty(), "One real work step reserves its actual inputs before commit");
        var oldCapability = mix.items();
        ElectrochemistryMachineBlockEntity restored = reload(helper, mix, mix.saveWithFullMetadata());
        helper.assertTrue(restored.progress() == 1 && oldCapability.getStackInSlot(0).isEmpty()
                        && !oldCapability.insertItem(0, crushed(1), false).isEmpty(),
                "Reload retains paid work and the complete batch while expiring the old capability lease");
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(!restored.quarantined() && restored.progress() == 0
                            && read(restored.items().getStackInSlot(3)).totalMicrograms() == 900_000
                            && read(restored.items().getStackInSlot(4)).totalMicrograms() == 58_500,
                    "The restored input snapshot commits exactly once with its saved work");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 30)
    public static void finiteTwoPulseSinglePacketsRequireCollectionAndPureSaltEntryRemainsCompatible(GameTestHelper helper) {
        ElectrochemistryMachineBlockEntity mix = station(helper, MIX, Stage.PREPARE_BRINE);
        ItemStack dry = crushed(2), water = pure(MaterialCatalog.WATER, 1_332_000);
        ItemStack illegalFeed = crushed(1).copyWithCount(2);
        helper.assertTrue(!mix.items().isItemValid(0, illegalFeed)
                        && ItemStack.matches(mix.items().insertItem(0, illegalFeed.copy(), false), illegalFeed)
                        && mix.items().getStackInSlot(0).isEmpty(),
                "Two item-counts cannot bypass the exact nonstackable ledger-packet contract");
        insert(helper, mix, 0, dry);
        insert(helper, mix, 1, water);
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(mix.result() == ElectrochemistryMachineBlockEntity.Result.OUTPUT_BLOCKED && mix.progress() == 0
                            && mix.items().getStackInSlot(3).getCount() == 1 && mix.items().getStackInSlot(4).getCount() == 1
                            && read(mix.items().getStackInSlot(0)).totalMicrograms() == 292_500
                            && read(mix.items().getStackInSlot(1)).totalMicrograms() == 666_000,
                    "One pulse fills both nonstackable output slots and preserves the complete second dose");
            ElectrochemistryMachineBlockEntity restored = reload(helper, mix, mix.saveWithFullMetadata());
            ItemStack retainedDry = restored.items().getStackInSlot(0), retainedWater = restored.items().getStackInSlot(1);
            helper.runAfterDelay(2, () -> {
                helper.assertTrue(restored.result() == ElectrochemistryMachineBlockEntity.Result.OUTPUT_BLOCKED && restored.progress() == 0
                                && ItemStack.matches(retainedDry, restored.items().getStackInSlot(0))
                                && ItemStack.matches(retainedWater, restored.items().getStackInSlot(1)),
                        "Reload preserves both actual products and prevents another pulse before collection");
                ItemStack firstBrine = restored.items().extractItem(3, 1, false);
                ItemStack firstCake = restored.items().extractItem(4, 1, false);
                helper.runAfterDelay(6, () -> {
                    helper.assertTrue(restored.items().getStackInSlot(0).isEmpty() && restored.items().getStackInSlot(1).isEmpty()
                                    && read(restored.items().getStackInSlot(3)).totalMicrograms() == 900_000
                                    && read(restored.items().getStackInSlot(4)).totalMicrograms() == 58_500,
                            "Collecting both first-pulse products permits exactly the remaining second pulse");
                    MaterialProcessAudit.requireConserved(read(dry).plus(read(water)), List.of(read(firstBrine), read(firstCake),
                            read(restored.items().getStackInSlot(3)), read(restored.items().getStackInSlot(4))), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
                    Plan pure = ElectrochemistryProcess.prepareBrine(pure(MaterialCatalog.SODIUM_CHLORIDE, 234_000), pure(MaterialCatalog.WATER, 666_000));
                    helper.assertTrue(pure.productPorts().equals(List.of(Port.PREPARED_BRINE))
                                    && read(pure.product(Port.PREPARED_BRINE)).totalMicrograms() == 900_000,
                            "The established pure NaCl feed remains a one-product preparation without invented gypsum");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 210)
    public static void persistedCellGasOutputsBlockSecondPulseWithoutSpendingFeedOrFE(GameTestHelper helper) {
        ElectrochemistryMachineBlockEntity cell = station(helper, CELL, Stage.ELECTROLYZE);
        ItemStack brine = ImpurityMaterials.create(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE,
                ElectrochemistryProcess.brineContents().times(2)));
        insert(helper, cell, 0, brine);
        int[] supplied = {0};
        boolean[] completed = {false};
        helper.onEachTick(() -> {
            if (completed[0]) return;
            if (supplied[0] < 1_920) supplied[0] += cell.energyStorage().receiveEnergy(Math.min(48, 1_920 - supplied[0]), false);
            if (cell.items().getStackInSlot(3).isEmpty()) return;
            completed[0] = true;
            helper.assertTrue(cell.items().getStackInSlot(4).getCount() == 1 && cell.items().getStackInSlot(5).getCount() == 1
                            && read(cell.items().getStackInSlot(0)).totalMicrograms() == 900_000
                            && cell.energyStorage().getEnergyStored() == 0 && cell.progress() == 0,
                    "One pulse leaves two valid single gas packets and all unspent second-pulse brine");
            ElectrochemistryMachineBlockEntity restored = reload(helper, cell, cell.saveWithFullMetadata());
            ItemStack retainedBrine = restored.items().getStackInSlot(0);
            ItemStack retainedLiquor = restored.items().getStackInSlot(3);
            ItemStack retainedChlorine = restored.items().getStackInSlot(4);
            ItemStack retainedHydrogen = restored.items().getStackInSlot(5);
            helper.runAfterDelay(1, () -> helper.assertTrue(restored.energyStorage().receiveEnergy(48, false) == 48,
                    "A blocked second pulse may retain newly delivered FE without spending it"));
            helper.runAfterDelay(5, () -> {
                helper.assertTrue(restored.result() == ElectrochemistryMachineBlockEntity.Result.OUTPUT_BLOCKED
                                && restored.progress() == 0 && restored.energyStorage().getEnergyStored() == 48
                                && ItemStack.matches(retainedBrine, restored.items().getStackInSlot(0))
                                && ItemStack.matches(retainedLiquor, restored.items().getStackInSlot(3))
                                && ItemStack.matches(retainedChlorine, restored.items().getStackInSlot(4))
                                && ItemStack.matches(retainedHydrogen, restored.items().getStackInSlot(5))
                                && WetGasBatchPackets.require(retainedChlorine, GasBatchPackets.Species.CHLORINE).gasMicrograms() == 71_000
                                && WetGasBatchPackets.require(retainedHydrogen, GasBatchPackets.Species.HYDROGEN).gasMicrograms() == 2_000
                                && WetGasBatchPackets.require(retainedChlorine).waterMicrograms() == 15_822
                                && WetGasBatchPackets.require(retainedHydrogen).waterMicrograms() == 15_822,
                        "Strict single-item gas outputs block a second pulse after reload with no lost brine, extra work or FE charge");
                MaterialProcessAudit.requireConserved(read(brine), List.of(read(retainedBrine), read(retainedLiquor),
                        read(retainedChlorine), read(retainedHydrogen)), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
                helper.succeed();
            });
        });
    }

    private static ItemStack crushed(int pulses) {
        return ImpurityMaterials.create(BrineSeparationMaterials.crushedHalite(contents(pulses)));
    }
    private static MaterialLedger contents(int pulses) {
        return compound(MaterialCatalog.SODIUM_CHLORIDE, 234_000L * pulses)
                .plus(compound(MaterialCatalog.GYPSUM, 58_500L * pulses));
    }
    private static MaterialLedger compound(MaterialIdentity identity, long mass) { return ElectrochemistryMaterials.compoundLedger(identity, mass); }
    private static ItemStack pure(MaterialIdentity identity, long mass) { return ImpurityMaterials.create(compound(identity, mass)); }
    private static MaterialLedger read(ItemStack stack) { return ElectrochemistryProcess.read(stack); }
    private static ElectrochemistryMachineBlockEntity station(GameTestHelper helper, BlockPos position, Stage stage) {
        helper.setBlock(position.below(), Blocks.STONE);
        helper.setBlock(position, ElectrochemistryMachineContent.block(stage));
        if (stage == Stage.PREPARE_BRINE) ElectrochemistryFixtures.filter(helper, position, Direction.NORTH);
        if (stage == Stage.ELECTROLYZE) ElectrochemistryFixtures.gasLines(helper, position, Direction.NORTH, Direction.SOUTH);
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, position);
    }
    private static void insert(GameTestHelper helper, ElectrochemistryMachineBlockEntity machine, int slot, ItemStack stack) {
        helper.assertTrue(machine.items().insertItem(slot, stack.copy(), true).isEmpty()
                        && machine.items().getStackInSlot(slot).isEmpty() && machine.items().insertItem(slot, stack.copy(), false).isEmpty(),
                "Simulation leaves state intact and the real capability accepts the full actual feed");
    }
    private static void movePlayer(net.minecraft.server.level.ServerPlayer player, ElectrochemistryMachineBlockEntity station) {
        BlockPos pos = station.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
    }
    private static void putStack(GameTestHelper helper, CompoundTag saved, int slot, ItemStack stack) {
        CompoundTag entry = TestStackData.save(stack);
        entry.putInt("Slot", slot);
        saved.getCompound(ElectrochemistryMachineBlockEntity.STATE_KEY).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(entry);
    }
    private static ElectrochemistryMachineBlockEntity reload(GameTestHelper helper, ElectrochemistryMachineBlockEntity old, CompoundTag saved) {
        BlockEntity decoded = BlockEntity.loadStatic(old.getBlockPos(), old.getBlockState(), saved);
        helper.assertTrue(decoded instanceof ElectrochemistryMachineBlockEntity, "The real registered station decodes its saved body");
        helper.getLevel().removeBlockEntity(old.getBlockPos());
        helper.getLevel().setBlockEntity(decoded);
        ElectrochemistryMachineBlockEntity restored = (ElectrochemistryMachineBlockEntity) decoded;
        helper.assertTrue(!restored.quarantined(), "Canonical two-product preparation state must reload without quarantine");
        return restored;
    }
    private static JawCrusherBlockEntity buildCrusher(GameTestHelper helper) {
        for (int depth = 0; depth < 5; depth++) for (int right = -2; right <= 2; right++) helper.setBlock(local(right, -1, depth), Blocks.COBBLESTONE);
        for (int up = 0; up < CRUSHER_LAYERS.length; up++) for (int row = 0; row < 5; row++) for (int column = 0; column < 5; column++) {
            int right = column - 2;
            helper.setBlock(local(right, up, 4 - row), crusherPart(CRUSHER_LAYERS[up][row].charAt(column), right));
        }
        JawCrusherBlockEntity crusher = org.astratech.gametest.TestStackData.getBlockEntity(helper, CRUSHER);
        helper.assertTrue(crusher.structureInspection().formed(), "The documented real crusher structure forms");
        return crusher;
    }
    private static BlockPos local(int right, int up, int depth) { return CRUSHER.relative(Direction.WEST, right).above(up).relative(Direction.NORTH, depth); }
    private static BlockState crusherPart(char part, int right) {
        return switch (part) {
            case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get().defaultBlockState();
            case 'J' -> MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState().setValue(CrusherJawBlock.FACING, right < 0 ? Direction.WEST : Direction.EAST);
            case 'S' -> MineralProcessingContent.SIZING_SCREEN.get().defaultBlockState();
            case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
            case 'h' -> MineralProcessingContent.FEED_HOPPER.get().defaultBlockState();
            case 'f' -> MineralProcessingContent.FINE_CHUTE.get().defaultBlockState();
            case 'c' -> MineralProcessingContent.COARSE_CHUTE.get().defaultBlockState();
            case 'C' -> MineralProcessingContent.HAND_JAW_CRUSHER.get().defaultBlockState().setValue(JawCrusherBlock.FACING, Direction.SOUTH);
            case '.' -> Blocks.AIR.defaultBlockState();
            default -> throw new IllegalArgumentException("Unknown crusher part");
        };
    }
}
