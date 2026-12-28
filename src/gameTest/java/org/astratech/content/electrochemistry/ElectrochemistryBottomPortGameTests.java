package org.astratech.content.electrochemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Port;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.brine.BrineSeparationMaterials;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.gametest.ElectrochemistryFixtures;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;

import static org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity.STATE_KEY;
import static org.astratech.content.electrochemistry.ElectrochemistryMaterials.compoundLedger;

/** Forge ports and vanilla hopper ticks, including the absorber's non-contiguous product slots. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class ElectrochemistryBottomPortGameTests {
    private static final BlockPos UNIT = new BlockPos(3, 1, 2), DRAIN = UNIT.below(), CHEST = DRAIN.south();

    private static ItemStack water(long mass) {
        return ImpurityMaterials.create(compoundLedger(MaterialCatalog.WATER, mass));
    }

    private static ItemStack salt() {
        return ImpurityMaterials.create(compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_000));
    }

    private static ElectrochemistryProcess.Plan wetPulse() {
        var brine = ElectrochemistryProcess.prepareBrine(salt(), water(666_000)).product(Port.PREPARED_BRINE);
        return ElectrochemistryProcess.electrolyze(brine, 353_150);
    }

    private static ElectrochemistryMachineBlockEntity place(GameTestHelper h, BlockPos pos, Stage stage) {
        h.setBlock(pos, ElectrochemistryMachineContent.block(stage));
        if (stage == Stage.PREPARE_BRINE) ElectrochemistryFixtures.filter(h, pos, Direction.WEST);
        if (stage == Stage.ELECTROLYZE) ElectrochemistryFixtures.gasLines(h, pos, Direction.NORTH, Direction.EAST);
        return TestStackData.getBlockEntity(h, pos);
    }

    private static void drain(GameTestHelper h) {
        h.setBlock(CHEST, Blocks.CHEST);
        h.setBlock(DRAIN, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.SOUTH));
    }

    private static void shipped(GameTestHelper h, List<ItemStack> expected) {
        HopperBlockEntity hopper = TestStackData.getBlockEntity(h, DRAIN);
        ChestBlockEntity chest = TestStackData.getBlockEntity(h, CHEST);
        var missing = new ArrayList<>(expected);
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack sent = chest.getItem(i);
            if (sent.isEmpty()) continue;
            h.assertTrue(missing.removeIf(s -> ItemStack.matches(s, sent)), "Unexpected or duplicate shipment " + sent);
        }
        h.assertTrue(hopper.isEmpty() && missing.isEmpty(), "Only the exact finished batches should reach the chest, missing=" + missing);
    }

    private static CompoundTag state(ElectrochemistryMachineBlockEntity unit) {
        return unit.saveWithoutMetadata().getCompound(STATE_KEY);
    }

    private static IItemHandler port(GameTestHelper h, ElectrochemistryMachineBlockEntity unit, Direction side) {
        var view = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, unit.getBlockPos(), side);
        h.assertTrue(view != null && view.getSlots() == 6, "Keep the six port addresses on " + unit.stage() + " / " + side);
        return view;
    }

    private static void feed(GameTestHelper h, ElectrochemistryMachineBlockEntity unit, int slot, ItemStack stack) {
        var top = port(h, unit, Direction.UP);
        h.assertTrue(top.isItemValid(slot, stack) && top.insertItem(slot, stack.copy(), true).isEmpty()
                && top.getStackInSlot(slot).isEmpty() && top.insertItem(slot, stack.copy(), false).isEmpty()
                && ItemStack.matches(stack, top.getStackInSlot(slot)), "Accept actual feed on " + unit.stage() + " / " + slot);
    }

    private static void protectedFeed(GameTestHelper h, ElectrochemistryMachineBlockEntity unit, int slot, ItemStack stack) {
        var before = state(unit);
        var down = port(h, unit, Direction.DOWN);
        h.assertTrue(!down.isItemValid(slot, stack) && down.getStackInSlot(slot).isEmpty()
                && ItemStack.matches(stack, down.insertItem(slot, stack.copy(), true))
                && ItemStack.matches(stack, down.insertItem(slot, stack.copy(), false))
                && down.extractItem(slot, 1, true).isEmpty() && down.extractItem(slot, 1, false).isEmpty()
                && ItemStack.matches(stack, unit.items().getStackInSlot(slot)) && before.equals(state(unit)),
                "A bottom transfer must leave the complete feed, payment and clock intact on " + unit.stage() + " / " + slot);
    }

    private static void reload(GameTestHelper h, ElectrochemistryMachineBlockEntity unit) {
        unit.processTick();
        var oldLease = unit.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN);
        var down = port(h, unit, Direction.DOWN);
        var side = port(h, unit, Direction.WEST);
        var power = unit.energyStorage();
        var saved = unit.saveWithFullMetadata();
        unit.load(saved.copy());
        h.assertTrue(!oldLease.isPresent() && down != port(h, unit, Direction.DOWN) && side != unit.items()
                && power.receiveEnergy(48, false) == 0 && side.extractItem(0, 1, false).isEmpty(),
                "Expire the original item and FE references on a live reload");
        for (int i = 0; i < 6; i++) {
            h.assertTrue(down.getStackInSlot(i).isEmpty() && down.extractItem(i, 1, true).isEmpty()
                    && down.extractItem(i, 1, false).isEmpty(), "A stale bottom port cannot claim restored stock");
        }
        unit.processTick();
        h.assertTrue(!unit.quarantined() && saved.getCompound(STATE_KEY).equals(state(unit)),
                "Restore the exact paid state without a second step in the same world tick");
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 530)
    public static void hopperFedCellKeepsBrineAndShipsOneHandPoweredWetPulse(GameTestHelper h) {
        drain(h);
        var cell = place(h, UNIT, Stage.ELECTROLYZE);
        h.setBlock(UNIT.above(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
        HopperBlockEntity intake = TestStackData.getBlockEntity(h, UNIT.above());
        var mixer = place(h, UNIT.above(2), Stage.PREPARE_BRINE);
        var solution = ElectrochemistryProcess.prepareBrine(salt(), water(866_000));
        feed(h, mixer, 0, solution.inputs().get(0));
        feed(h, mixer, 1, solution.inputs().get(1));
        var brine = solution.product(Port.PREPARED_BRINE);
        var expected = ElectrochemistryProcess.electrolyze(brine, 353_150);
        h.setBlock(UNIT.west(), NativePowerContent.MECHANICAL_GENERATOR.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST));
        h.setBlock(UNIT.west(2), NativePowerContent.HAND_DRIVE.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST));
        NativePowerBlockEntity generator = TestStackData.getBlockEntity(h, UNIT.west());
        NativePowerBlockEntity drive = TestStackData.getBlockEntity(h, UNIT.west(2));
        var player = h.makeMockPlayer();
        var pos = drive.getBlockPos();
        player.setPos(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5);
        for (int n = 0; n < 40; n++) {
            int paid = n;
            h.runAfterDelay(32 + 10 * n, () -> {
                if (paid == 0 || paid == 15 || paid == 20 || paid == 39) {
                    shipped(h, List.of());
                    protectedFeed(h, mixer, 1, solution.remainders().get(1));
                    protectedFeed(h, cell, 0, brine);
                    h.assertTrue(intake.isEmpty() && cell.energyStorage().getEnergyStored() == 0
                            && cell.temperatureMilliKelvin() == 293_150 + Math.min(15, paid) * 4_000
                            && cell.progress() == Math.max(0, paid - 15) * 4,
                            "Expected 48 FE per crank, including the first 720 FE of preheat, cranks=" + paid);
                    if (paid == 20) reload(h, cell);
                }
                h.assertTrue(drive.crank(player) && !drive.crank(player), "One paid hand action per interval");
            });
        }
        h.runAfterDelay(486, () -> {
            shipped(h, expected.products());
            protectedFeed(h, mixer, 1, solution.remainders().get(1));
            h.assertTrue(intake.isEmpty() && cell.progress() == 0 && cell.temperatureMilliKelvin() == 353_150
                    && drive.storedWork() == 0 && generator.storedWork() == 0 && generator.storedEnergy() == 0
                    && cell.energyStorage().getEnergyStored() == 0, "Spend exactly 40 cranks on preheat and one pulse");
            for (int i = 0; i < 6; i++) h.assertTrue(cell.items().getStackInSlot(i).isEmpty(), "Nothing left in cell port " + i);
            h.succeed();
        });
    }

    private static void checkPorts(GameTestHelper h, int index, Stage stage, List<ItemStack> inputs) {
        var pos = switch (stage) {
            case PREPARE_BRINE -> new BlockPos(2, 1, 4);
            case ELECTROLYZE -> new BlockPos(5, 1, 4);
            default -> new BlockPos(index % 4 + 1, 1, index / 4 + 1);
        };
        var unit = place(h, pos, stage);
        var down = port(h, unit, Direction.DOWN);
        for (Direction face : Direction.values()) {
            h.assertTrue((face == Direction.DOWN ? down : unit.items()) == port(h, unit, face)
                    && unit.energyStorage() == TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY,
                            unit.getBlockPos(), face), "Preserve all other item faces and the original power ports");
        }
        h.assertTrue(port(h, unit, null) == unit.items(), "Keep unsided access for " + stage);
        for (int i = 0; i < inputs.size(); i++) {
            int slot = stage == Stage.SYNTHESIZE_AND_ABSORB && i == 3 ? 4 : i;
            var stack = inputs.get(i);
            h.assertTrue(ItemStack.matches(down.insertItem(slot, stack.copy(), false), stack)
                    && unit.items().getStackInSlot(slot).isEmpty(), "Even an empty input cannot be fed from below");
            feed(h, unit, slot, stack);
            protectedFeed(h, unit, slot, stack);
            var before = state(unit);
            var preview = port(h, unit, Direction.EAST).extractItem(slot, 1, true);
            h.assertTrue(ItemStack.matches(stack, preview), "Side access still previews the real input");
            preview.shrink(1);
            h.assertTrue(state(unit).equals(before) && ItemStack.matches(stack, port(h, unit, Direction.NORTH).extractItem(slot, 1, false))
                    && port(h, unit, null).getStackInSlot(slot).isEmpty(), "Explicit side recovery stays available");
        }
    }

    @GameTest(template = "empty", batch = "first_steam_workshop")
    public static void everyChemicalStageProtectsActualFeedsIncludingAbsorberSlotFour(GameTestHelper h) {
        var mix = ElectrochemistryProcess.prepareBrine(salt(), water(666_000));
        var cell = ElectrochemistryProcess.electrolyze(mix.product(Port.PREPARED_BRINE), 353_150);
        var absorber = ControlledAbsorptionProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), water(166_356), water(1_500_000));
        var digest = ElectrochemistryProcess.acidDigestCalcite(absorber.products().get(0),
                ImpurityMaterials.create(compoundLedger(MaterialCatalog.CALCIUM_CARBONATE, 100_000)));
        var carbonator = ElectrochemistryProcess.absorbCarbonDioxide(cell.product(Port.CELL_LIQUOR), digest.product(Port.CARBON_DIOXIDE));
        var filter = ElectrochemistryProcess.precipitate(digest.product(Port.CALCIUM_CHLORIDE_SOLUTION),
                carbonator.product(Port.CARBONATED_CELL_LIQUOR));
        checkPorts(h, 0, Stage.PREPARE_BRINE, mix.inputs());
        checkPorts(h, 1, Stage.ELECTROLYZE, cell.inputs());
        checkPorts(h, 2, Stage.SYNTHESIZE_AND_ABSORB, absorber.inputs());
        checkPorts(h, 3, Stage.ACID_DIGEST_CALCITE, digest.inputs());
        checkPorts(h, 4, Stage.ABSORB_CARBON_DIOXIDE, carbonator.inputs());
        checkPorts(h, 5, Stage.PRECIPITATE_CALCITE, filter.inputs());
        checkPorts(h, 6, Stage.CONCENTRATE_BRINE, List.of(filter.product(Port.FILTERED_BRINE)));
        checkPorts(h, 7, Stage.CONCENTRATE_BRINE, List.of(absorber.products().get(1)));
        h.succeed();
    }

    private static ElectrochemistryMachineBlockEntity arm(GameTestHelper h, BlockPos pos, ControlledAbsorptionProcess.Plan plan) {
        var unit = place(h, pos, Stage.SYNTHESIZE_AND_ABSORB);
        for (int i = 0; i < 4; i++) feed(h, unit, ControlledAbsorptionProcess.INPUT_CHANNELS.get(i), plan.inputs().get(i));
        var fe = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, unit.getBlockPos(), Direction.DOWN);
        h.assertTrue(fe != null && fe.receiveEnergy(12, true) == 12 && fe.getEnergyStored() == 0
                && fe.receiveEnergy(12, false) == 12, "Supply one finite 12 FE control payment through the bottom FE face");
        unit.processTick();
        h.assertTrue(fe.getEnergyStored() == 0 && unit.progress() == 1 && state(unit).getBoolean("Armed"), "Consume exactly one control pulse");
        return unit;
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 190)
    public static void cooledAbsorberShipsAcidAndWarmWaterWhileManualUnloadingStillCancelsWork(GameTestHelper h) {
        var cell = wetPulse();
        var plan = ControlledAbsorptionProcess.synthesizeAndAbsorb(cell.product(Port.CATHODE_HYDROGEN),
                cell.product(Port.ANODE_CHLORINE), water(366_356), water(1_700_000));
        drain(h);
        var active = arm(h, UNIT, plan);
        var manual = arm(h, UNIT.east(2), plan);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var pos = manual.getBlockPos();
            player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + 2);
            var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0, .5), Direction.SOUTH, pos, false);
            var before = state(manual);
            h.assertTrue(player.getMainHandItem().isEmpty()
                    && player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction()
                    && state(manual).equals(before), "An empty hand only collects products");
            player.setShiftKeyDown(true);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction()
                    && manual.progress() == 0 && !state(manual).getBoolean("Armed") && manual.energyStorage().getEnergyStored() == 0,
                    "Sneak-unloading deliberately cancels work without refunding control FE");
            for (var input : plan.inputs()) h.assertTrue(player.getInventory().items.stream().filter(s -> ItemStack.matches(s, input)).count() == 1,
                    "Return each actual absorber feed once");
            for (int slot : ControlledAbsorptionProcess.INPUT_CHANNELS) h.assertTrue(manual.items().getStackInSlot(slot).isEmpty(), "Clear the unloaded port");
        }
        h.runAfterDelay(25, () -> {
            shipped(h, List.of());
            h.assertTrue(active.progress() > 1 && state(active).getBoolean("Armed"), "A hopper cannot interrupt a paid dwell");
            for (int i = 0; i < 4; i++) protectedFeed(h, active, ControlledAbsorptionProcess.INPUT_CHANNELS.get(i), plan.inputs().get(i));
            reload(h, active);
        });
        h.runAfterDelay(154, () -> {
            shipped(h, plan.products());
            protectedFeed(h, active, 2, plan.remainders().get(2));
            protectedFeed(h, active, 4, plan.remainders().get(3));
            h.assertTrue(!state(active).getBoolean("Armed") && active.progress() == 0 && active.energyStorage().getEnergyStored() == 0
                    && active.items().getStackInSlot(3).isEmpty() && active.items().getStackInSlot(5).isEmpty(),
                    "Only outlets 3 and 5 ship, preserving both unused water lots");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 50)
    public static void blockedBrineStationShipsEachOutletOnceAndDropsOneSealedBody(GameTestHelper h) {
        var mixer = place(h, UNIT, Stage.PREPARE_BRINE);
        var solid = ImpurityMaterials.create(BrineSeparationMaterials.crushedHalite(
                compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 468_000).plus(compoundLedger(MaterialCatalog.GYPSUM, 117_000))));
        var first = ElectrochemistryProcess.prepareBrine(solid, water(1_332_000));
        var second = ElectrochemistryProcess.prepareBrine(first.remainders().get(0), first.remainders().get(1));
        feed(h, mixer, 0, solid);
        feed(h, mixer, 1, first.inputs().get(1));
        h.runAfterDelay(8, () -> {
            h.assertTrue(mixer.result() == ElectrochemistryMachineBlockEntity.Result.OUTPUT_BLOCKED && mixer.progress() == 0,
                    "A second pulse waits for both non-stackable products to clear");
            for (int i = 0; i < 2; i++) protectedFeed(h, mixer, i, first.remainders().get(i));
            reload(h, mixer);
            var down = port(h, mixer, Direction.DOWN);
            for (int slot : new int[] {3, 4}) {
                var product = first.products().get(slot - 3);
                var before = state(mixer);
                var preview = down.extractItem(slot, 1, true);
                h.assertTrue(ItemStack.matches(preview, product) && ItemStack.matches(down.getStackInSlot(slot), product), "Inspect first pulse");
                preview.shrink(1);
                h.assertTrue(state(mixer).equals(before) && ItemStack.matches(down.extractItem(slot, 1, false), product)
                        && down.extractItem(slot, 1, false).isEmpty(), "A simulated stack cannot mutate inventory or duplicate a withdrawal");
            }
            var waiting = state(mixer);
            mixer.processTick();
            h.assertTrue(waiting.equals(state(mixer)), "Freeing capacity cannot replay a tick already checked before reload");
        });
        h.runAfterDelay(17, () -> {
            var down = port(h, mixer, Direction.DOWN);
            var saved = state(mixer);
            h.assertTrue(ItemStack.matches(down.getStackInSlot(3), second.product(Port.PREPARED_BRINE))
                    && ItemStack.matches(down.getStackInSlot(4), second.product(Port.HALITE_FILTER_CAKE))
                    && mixer.items().getStackInSlot(0).isEmpty() && mixer.items().getStackInSlot(1).isEmpty(), "Commit exactly the second pulse");
            h.getLevel().destroyBlock(mixer.getBlockPos(), true);
            mixer.recoverOnRemoval();
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(mixer.getBlockPos()).inflate(.9));
            h.assertTrue(down.extractItem(3, 1, false).isEmpty() && down.extractItem(4, 1, true).isEmpty()
                    && drops.size() == 1 && drops.get(0).getItem().is(ElectrochemistryMachineContent.item(Stage.PREPARE_BRINE))
                    && drops.get(0).getItem().getCount() == 1 && saved.equals(TestStackData.blockEntityData(drops.get(0).getItem()).getCompound(STATE_KEY)),
                    "Dismantling leaves both products in one recoverable body with no stale access");
            h.succeed();
        });
    }
}
