package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingBlock;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.standardization.StandardizationBlock;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialItems;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WorkshopLineGameTests {
    private static final BlockPos CENTER = new BlockPos(3, 1, 3);
    private static final BlockPos POWER = CENTER.above(2).south();
    private static final int OUTPUT = StandardizationBlockEntity.INPUT_SLOTS;

    private WorkshopLineGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 75)
    public static void distributedRoomMustAcceptTheWholeLotBeforeAnyTransfer(GameTestHelper helper) {
        var machine = scale(helper);
        var input = barrel(helper, CENTER.south(), Direction.EAST);
        var output = barrel(helper, CENTER.north(), Direction.EAST);
        var inventory = machine.automationInventory();
        var silicon = MaterialDefinitions.pureElement("silicon");
        var lot = new MaterialLot(silicon, MaterialLedger.of(MaterialLot.fixed(silicon), StandardMaterials.GRAM_MICROGRAMS));
        ItemStack unit = StandardMaterials.kilogram(lot);
        ItemStack different = StandardMaterials.kilogram(silicon);
        ItemStack canister = MaterialCanisterItem.prepareFill(shell(), unit.copyWithCount(11)).orElseThrow().canister();
        helper.assertTrue(inventory.insertItem(0, canister, false).isEmpty()
                        && machine.receiveWork(1, Direction.WEST, false) == 1,
                "Unpack eleven kilograms with one rear pulse");
        fill(output);
        output.setItem(0, different.copy());
        output.setItem(4, unit.copyWithCount(61));
        output.setItem(11, unit.copyWithCount(62));
        output.setItem(26, unit.copyWithCount(59));
        input.setItem(0, new ItemStack(Items.IRON_INGOT));
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(ItemStack.matches(inventory.getStackInSlot(OUTPUT), unit.copyWithCount(11))
                            && ItemStack.matches(inventory.getStackInSlot(OUTPUT + 1), shell())
                            && output.getItem(4).getCount() == 61 && output.getItem(11).getCount() == 62
                            && output.getItem(26).getCount() == 59 && ItemStack.matches(output.getItem(0), different),
                    "One unit short: neither split, mix batches, nor skip ahead to the shell");
            output.setItem(26, unit.copyWithCount(58));
        });
        helper.runAfterDelay(26, () -> {
            for (int index : List.of(4, 11, 26)) {
                helper.assertTrue(ItemStack.matches(output.getItem(index), unit.copyWithCount(64)),
                        "A whole paid stack must fill the three matching slots");
            }
            helper.assertTrue(ItemStack.matches(output.getItem(0), different) && inventory.getStackInSlot(OUTPUT).isEmpty()
                            && ItemStack.matches(inventory.getStackInSlot(OUTPUT + 1), shell())
                            && input.getItem(0).is(Items.IRON_INGOT), "Keep the other lot and queue intact until shell delivery");
            output.setItem(23, ItemStack.EMPTY);
        });
        helper.runAfterDelay(42, () -> {
            helper.assertTrue(ItemStack.matches(output.getItem(23), shell()) && inventory.getStackInSlot(OUTPUT + 1).isEmpty()
                            && input.getItem(0).is(Items.IRON_INGOT), "Return the single shell once without overfeeding");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 45)
    public static void preferMatchingRemaindersBeforeUsingAnEmptyBarrelSlot(GameTestHelper helper) {
        var machine = scale(helper);
        barrel(helper, CENTER.south(), Direction.EAST);
        var output = barrel(helper, CENTER.north(), Direction.EAST);
        var inventory = machine.automationInventory();
        ItemStack unit = StandardMaterials.gram(MaterialDefinitions.pureElement("copper"));
        ItemStack canister = MaterialCanisterItem.prepareFill(shell(), unit.copyWithCount(16)).orElseThrow().canister();
        helper.assertTrue(inventory.insertItem(0, canister, false).isEmpty()
                        && machine.receiveWork(1, Direction.WEST, false) == 1, "Unpack sixteen grams");
        output.setItem(6, unit.copyWithCount(59));
        output.setItem(19, unit.copyWithCount(57));
        helper.runAfterDelay(22, () -> {
            helper.assertTrue(ItemStack.matches(output.getItem(6), unit.copyWithCount(64))
                            && ItemStack.matches(output.getItem(19), unit.copyWithCount(64))
                            && ItemStack.matches(output.getItem(0), unit.copyWithCount(4))
                            && ItemStack.matches(output.getItem(1), shell()),
                    "Fill the two existing stacks first, then leave only four grams and one shell in free slots");
            for (int slot = 0; slot < inventory.getSlots(); slot++) {
                helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(), "No units or shell left behind");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 165)
    public static void extendedPressFeedsOneSelectedBatchAndPaysForEveryStroke(GameTestHelper h) {
        FormingBlockEntity press = press(h);
        var input = barrel(h, CENTER.east(), Direction.NORTH);
        var output = barrel(h, CENTER.west(), Direction.NORTH);
        input.setItem(0, new ItemStack(Items.COPPER_INGOT, 3));
        input.setItem(2, new ItemStack(Items.IRON_NUGGET, 2));
        var inventory = press.automationInventory();
        h.runAfterDelay(11, () -> {
            h.assertTrue(inventory.getStackInSlot(0).isEmpty(), "Retracted ram must disconnect the barrels");
            h.setBlock(POWER, Blocks.REDSTONE_BLOCK);
        });
        h.runAfterDelay(27, () -> {
            h.assertTrue(h.getBlockState(CENTER.above()).is(Blocks.PISTON_HEAD), "The real piston must extend");
            h.assertTrue(input.getItem(0).getCount() == 3 && input.getItem(2).getCount() == 1
                            && ItemStack.matches(inventory.getStackInSlot(0), new ItemStack(Items.IRON_NUGGET))
                            && press.progress() == 0 && output.isEmpty(), "Select one nugget and wait for work");
            h.assertTrue(press.receiveWork(1, Direction.SOUTH, true) == 1 && press.progress() == 0,
                    "Shaft simulation cannot do work");
            h.assertTrue(press.energyStorage().receiveEnergy(180, false) == 180, "Supply nine strokes");
        });
        h.runAfterDelay(73, () -> {
            h.assertTrue(press.progress() == 9 && press.energyStorage().getEnergyStored() == 0 && output.isEmpty()
                            && inventory.getStackInSlot(0).getCount() == 1 && input.getItem(2).getCount() == 1,
                    "Nine paid strokes do not commit or admit a second batch");
            fill(output);
            h.assertTrue(press.energyStorage().receiveEnergy(20, false) == 20, "Supply final stroke");
        });
        h.runAfterDelay(88, () -> {
            h.assertTrue(ItemStack.matches(inventory.getStackInSlot(1), shell()) && press.progress() == 0
                            && press.energyStorage().getEnergyStored() == 0 && input.getItem(2).getCount() == 1,
                    "No room in barrel: finished shell stays in press and no feed advances");
            h.setBlock(CENTER.west().above(), Blocks.AIR);
            output.setItem(7, ItemStack.EMPTY);
        });
        h.runAfterDelay(100, () -> {
            h.assertTrue(output.getItem(7).isEmpty() && ItemStack.matches(inventory.getStackInSlot(1), shell()),
                    "Missing fence stops transfer");
            h.setBlock(CENTER.west().above(), Blocks.OAK_FENCE);
        });
        h.runAfterDelay(120, () -> {
            h.assertTrue(ItemStack.matches(output.getItem(7), shell()) && inventory.getStackInSlot(1).isEmpty()
                            && inventory.getStackInSlot(0).isEmpty() && input.getItem(2).getCount() == 1,
                    "Exactly one collected shell occupies the last free slot");
            h.setBlock(POWER, Blocks.AIR);
        });
        h.runAfterDelay(130, () -> {
            h.assertTrue(h.getBlockState(CENTER.above()).isAir(), "Ram must retract");
            output.setItem(1, ItemStack.EMPTY);
        });
        h.runAfterDelay(144, () -> {
            h.assertTrue(inventory.getStackInSlot(0).isEmpty() && input.getItem(2).getCount() == 1,
                    "Retraction must really disconnect the restored line");
            h.setBlock(CENTER, Blocks.AIR);
            h.assertTrue(!inventory.insertItem(0, new ItemStack(Items.IRON_NUGGET), false).isEmpty()
                            && inventory.extractItem(1, 1, false).isEmpty(), "Removed press rejects retained handlers");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 115)
    public static void rotatedHopperLineUnpacksExactLotAndReturnsShellAfterOutputRecovery(GameTestHelper h) {
        var scale = scale(h);
        var input = barrel(h, CENTER.south(), Direction.NORTH);
        var output = barrel(h, CENTER.north(), Direction.EAST);
        var inv = scale.automationInventory();
        var silicon = MaterialDefinitions.pureElement("silicon");
        var lot = new MaterialLot(silicon, MaterialLedger.of(MaterialLot.fixed(silicon), StandardMaterials.GRAM_MICROGRAMS));
        var payload = MaterialLedger.of(lot, 2_043_000_000L);
        var can = shell();
        MaterialStackData.set(can, MaterialComponents.CONTAINED_MATERIAL, payload);
        MaterialStackData.set(can, MaterialComponents.COMPOSITION, MaterialProfiles.require(shell()).plus(payload.elementalComposition()));
        input.setItem(4, can.copy());
        h.runAfterDelay(10, () -> {
            h.assertTrue(ItemStack.matches(input.getItem(4), can), "A backwards barrel must disconnect the line");
            h.setBlock(CENTER.above(2), Blocks.REDSTONE_BLOCK);
            h.setBlock(CENTER.south(), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.EAST));
        });
        h.runAfterDelay(20, () -> {
            h.assertTrue(!h.getBlockState(CENTER.above()).getValue(HopperBlock.ENABLED)
                    && ItemStack.matches(input.getItem(4), can), "Locked hopper suspends barrel transfers");
            h.setBlock(CENTER.above(2), Blocks.AIR);
            h.setBlock(CENTER.above(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH));
        });
        h.runAfterDelay(30, () -> {
            h.assertTrue(ItemStack.matches(input.getItem(4), can), "Side-facing hopper cannot enable barrel transfers");
            h.setBlock(CENTER.above(), Blocks.HOPPER.defaultBlockState());
        });
        h.runAfterDelay(43, () -> {
            h.assertTrue(input.isEmpty() && ItemStack.matches(inv.getStackInSlot(0), can) && output.isEmpty(),
                    "Operator's left feeds the rotated scale with the real lot");
            var before = scale.saveWithFullMetadata();
            h.assertTrue(scale.receiveWork(4, Direction.WEST, true) == 1
                            && before.equals(scale.saveWithFullMetadata()),
                    "Preview never creates loose units");
            fill(output);
            h.assertTrue(scale.receiveWork(4, Direction.WEST, false) == 1 && scale.receiveWork(4, Direction.WEST, false) == 0,
                    "Only one rear pulse is consumed");
        });
        h.runAfterDelay(54, () -> {
            h.assertTrue(!inv.getStackInSlot(OUTPUT).isEmpty(), "Full barrel preserves actual machine products");
            output.setItem(0, StandardMaterials.kilogram(silicon));
            output.setItem(1, StandardMaterials.kilogram(lot).copyWithCount(62));
            output.setItem(4, ItemStack.EMPTY);
            output.setItem(7, ItemStack.EMPTY);
        });
        h.runAfterDelay(87, () -> {
            h.assertTrue(ItemStack.matches(output.getItem(0), StandardMaterials.kilogram(silicon))
                            && ItemStack.matches(output.getItem(1), StandardMaterials.kilogram(lot).copyWithCount(64))
                            && ItemStack.matches(output.getItem(4), StandardMaterials.gram(lot).copyWithCount(43))
                            && ItemStack.matches(output.getItem(7), shell()),
                    "Only matching lots merge, and 2 kg, 43 g and the original shell must all arrive");
            for (int slot = 0; slot < inv.getSlots(); slot++) h.assertTrue(inv.getStackInSlot(slot).isEmpty(), "No duplicate in scale");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 70)
    public static void realHopperSuppliesShellAndBarrelSkipsIneligibleFeed(GameTestHelper h) {
        var machine = scale(h);
        var input = barrel(h, CENTER.south(), Direction.EAST);
        var output = barrel(h, CENTER.north(), Direction.EAST);
        HopperBlockEntity hopper = org.astratech.gametest.TestStackData.getBlockEntity(h, CENTER.above());
        hopper.setItem(0, shell());
        var identity = MaterialDefinitions.pureElement("copper");
        var lot = new MaterialLot(identity, MaterialLedger.of(MaterialLot.fixed(identity), StandardMaterials.GRAM_MICROGRAMS));
        var units = StandardMaterials.kilogram(lot).copyWithCount(23);
        h.runAfterDelay(13, () -> {
            h.assertTrue(hopper.isEmpty() && ItemStack.matches(machine.automationInventory().getStackInSlot(OUTPUT - 1), shell()),
                    "An ordinary down-facing hopper deposits a shell into the reserved slot");
            input.setItem(0, new ItemStack(Items.IRON_INGOT));
            input.setItem(1, units.copy());
        });
        h.runAfterDelay(27, () -> {
            h.assertTrue(ItemStack.matches(machine.automationInventory().getStackInSlot(0), units)
                            && input.getItem(1).isEmpty() && input.getItem(0).is(Items.IRON_INGOT) && output.isEmpty(),
                    "The shell selects a packable stack and skips the ingot");
            h.assertTrue(machine.receiveWork(1, Direction.WEST, false) == 1, "Spend exactly one shaft unit to fill");
            input.setItem(0, ItemStack.EMPTY);
        });
        h.runAfterDelay(42, () -> {
            var load = MaterialCanisterItem.contents(output.getItem(0)).orElseThrow();
            h.assertTrue(load.equals(MaterialLedger.of(lot, 23 * StandardMaterials.KILOGRAM_MICROGRAMS))
                            && machine.automationInventory().getStackInSlot(OUTPUT - 1).isEmpty()
                            && machine.automationInventory().getStackInSlot(OUTPUT).isEmpty(),
                    "The exact original copper lot leaves in one shell");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 65)
    public static void queuedFeedRetainsPriorityAcrossReloadAndDisassembly(GameTestHelper h) {
        var original = scale(h);
        var input = barrel(h, CENTER.south(), Direction.EAST);
        var output = barrel(h, CENTER.north(), Direction.EAST);
        var queued = StandardMaterials.gram(MaterialDefinitions.pureElement("gold"));
        var next = StandardMaterials.gram(MaterialDefinitions.pureElement("copper")).copyWithCount(5);
        var stale = original.automationInventory();
        h.assertTrue(stale.insertItem(3, queued.copy(), false).isEmpty(), "Preload a non-leading input");
        input.setItem(0, next.copy());
        h.runAfterDelay(13, () -> {
            h.assertTrue(ItemStack.matches(input.getItem(0), next) && stale.getStackInSlot(0).isEmpty(),
                    "Do not jump ahead of occupied input three");
            h.assertTrue(original.receiveWork(1, Direction.WEST, false) == 1, "Process queued gold exactly once");
            var registries = h.getLevel().registryAccess();
            var pos = original.getBlockPos();
            var loaded = BlockEntity.loadStatic(pos, original.getBlockState(), original.saveWithFullMetadata());
            h.getLevel().removeBlockEntity(pos);
            h.getLevel().setBlockEntity(loaded);
            h.assertTrue(stale.extractItem(OUTPUT, 1, false).isEmpty() && !original.operational(), "Old scale cannot duplicate the batch");
            h.setBlock(CENTER.above(), Blocks.AIR);
        });
        h.runAfterDelay(25, () -> {
            h.assertTrue(output.isEmpty() && ItemStack.matches(input.getItem(0), next), "No transfer without hopper");
            h.setBlock(CENTER.above(), Blocks.HOPPER);
        });
        h.runAfterDelay(47, () -> {
            StandardizationBlockEntity loaded = org.astratech.gametest.TestStackData.getBlockEntity(h, CENTER);
            h.assertTrue(ItemStack.matches(output.getItem(0), queued) && input.getItem(0).getCount() == 4
                    && ItemStack.matches(loaded.automationInventory().getStackInSlot(0), next.copyWithCount(1)),
                    "Restored output arrives once, then exactly one new item loads");
            h.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void physicalOpeningsRemainOpenFromEveryDirection(GameTestHelper h) {
        BlockPos pos = h.absolutePos(CENTER);
        var drive = MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
        var shape = drive.getCollisionShape(h.getLevel(), pos);
        var gap = Vec3.atLowerCornerOf(pos).add(.5, .21875, .5);
        h.assertTrue(shape.clip(gap.add(0, 0, -.15), gap.add(0, 0, .15), pos) == null,
                "The space under the shaft is open behind the wheel");
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            var press = FormingContent.MANUAL_FORMING_PRESS.get().defaultBlockState().setValue(FormingBlock.FACING, dir);
            var center = Vec3.atLowerCornerOf(pos).add(.5, 7.0 / 16, .5);
            var side = Vec3.atLowerCornerOf(dir.getClockWise().getNormal());
            var rear = center.subtract(Vec3.atLowerCornerOf(dir.getNormal()).scale(2.0 / 16));
            for (var outline : List.of(press.getShape(h.getLevel(), pos), press.getCollisionShape(h.getLevel(), pos))) {
                h.assertTrue(outline.clip(center.add(side), center.subtract(side), pos) == null,
                        "A ray must cross the die opening when facing " + dir);
                var above = center.add(0, .1, 0);
                var below = center.add(0, -.1, 0);
                var stop = rear.add(0, -.5 / 16, 0);
                h.assertTrue(outline.clip(above.add(side), above.subtract(side), pos) != null
                                && outline.clip(below.add(side), below.subtract(side), pos) != null,
                        "Both die surfaces must still be solid when facing " + dir);
                h.assertTrue(outline.clip(stop.add(side), stop.subtract(side), pos) != null,
                        "The back stops must arrest stock behind the opening when facing " + dir);
            }
        }
        h.succeed();
    }

    private static FormingBlockEntity press(GameTestHelper h) {
        h.setBlock(CENTER, FormingContent.MANUAL_FORMING_PRESS.get());
        for (var foot : List.of(CENTER.east(), CENTER.west())) {
            h.setBlock(foot.above(), Blocks.SPRUCE_FENCE);
            h.setBlock(foot.above(2), Blocks.STRIPPED_OAK_LOG);
        }
        h.setBlock(CENTER.above(2), Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.DOWN));
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(h, CENTER);
        var player = h.makeMockPlayer();
        player.setPos(press.getBlockPos().north().getCenter());
        player.containerMenu = press.createMenu(1, player.getInventory(), player);
        var recipes = press.recipes();
        int index = recipes.indexOf(recipes.stream().filter(r -> r.id().getPath().equals("forming/material_canister")).findFirst().orElseThrow());
        h.assertTrue(press.selectRecipe(player, index), "Choose the shell recipe on the actual press");
        return press;
    }

    private static StandardizationBlockEntity scale(GameTestHelper h) {
        h.setBlock(CENTER, StandardizationContent.STANDARDIZATION_MACHINE.get().defaultBlockState()
                .setValue(StandardizationBlock.FACING, Direction.EAST));
        h.setBlock(CENTER.above(), Blocks.HOPPER);
        return org.astratech.gametest.TestStackData.getBlockEntity(h, CENTER);
    }

    private static BarrelBlockEntity barrel(GameTestHelper h, BlockPos pos, Direction facing) {
        h.setBlock(pos, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, facing));
        return org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
    }

    private static void fill(BarrelBlockEntity output) {
        for (int i = 0; i < output.getContainerSize(); i++) output.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
    }

    private static ItemStack shell() {
        return MaterialItems.MATERIAL_CANISTER.toStack();
    }
}
