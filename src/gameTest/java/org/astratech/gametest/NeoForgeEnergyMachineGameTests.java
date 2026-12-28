package org.astratech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class NeoForgeEnergyMachineGameTests {
    private static final BlockPos PRESS = new BlockPos(3, 1, 3);
    private static final BlockPos CRUSHER = new BlockPos(3, 2, 6);
    private static final String[][] CRUSHER_LAYERS = {
            {"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
            {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"},
            {".....", ".FhF.", ".....", ".....", "....."}
    };

    private NeoForgeEnergyMachineGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 110)
    public static void registeredFeCapabilityPowersOnePressBatchAndSimulationIsReadOnly(GameTestHelper helper) {
        FormingBlockEntity press = buildPress(helper, PRESS);
        feedPress(helper, press, new ItemStack(Items.COPPER_INGOT));
        Player player = openPress(helper, press);
        selectPlateRecipe(helper, player);

        IEnergyStorage energy = energyAt(helper, PRESS);
        helper.assertTrue(energy != null && !energy.canExtract(),
                "The registered block energy capability is receive-only on the forming press");
        helper.assertTrue(energy.receiveEnergy(400, true) == 400 && energy.getEnergyStored() == 0,
                "Simulated FE insertion reports capacity without changing the buffer");
        helper.assertTrue(press.progress() == 0, "Simulation cannot advance machine work");
        helper.assertTrue(energy.receiveEnergy(400, false) == 400 && energy.getEnergyStored() == 400,
                "A real capability insertion stores 400 NeoForge FE");

        helper.runAfterDelay(84, () -> {
            assertStack(helper, press, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 0);
            assertStack(helper, press, FormingBlockEntity.OUTPUT, part("copper_plate"), 2);
            helper.assertTrue(press.progress() == 0 && energy.getEnergyStored() == 0,
                    "Twenty validated powered strokes complete exactly one batch for 400 FE");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void pressPowerAndUnfinishedWorkRoundTripWithoutDuplicatingProduct(GameTestHelper helper) {
        FormingBlockEntity press = buildPress(helper, PRESS);
        feedPress(helper, press, new ItemStack(Items.COPPER_INGOT));
        Player player = openPress(helper, press);
        selectPlateRecipe(helper, player);
        IEnergyStorage energy = energyAt(helper, PRESS);
        helper.assertTrue(energy.receiveEnergy(1_000, false) == 1_000,
                "The press accepts the test FE before saving its partial batch");

        helper.runAfterDelay(9, () -> {
            int savedProgress = press.progress();
            int savedEnergy = energy.getEnergyStored();
            helper.assertTrue(savedProgress > 0 && savedProgress < 20 && savedEnergy == 1_000 - savedProgress * 20,
                    "Each stored powered stroke and its FE charge are saved together");
            helper.assertTrue(press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                    "An unfinished save contains no premature product");

            CompoundTag saved = press.saveWithFullMetadata();
            FormingBlockEntity restored = (FormingBlockEntity) net.minecraft.world.level.block.entity.BlockEntity
                    .loadStatic(helper.absolutePos(PRESS), press.getBlockState(), saved);
            helper.getLevel().removeBlockEntity(helper.absolutePos(PRESS));
            helper.getLevel().setBlockEntity(restored);

            IEnergyStorage restoredEnergy = energyAt(helper, PRESS);
            helper.assertTrue(restored.progress() == savedProgress && restoredEnergy.getEnergyStored() == savedEnergy,
                    "Reload retains the exact remaining FE and progress without copying either");
            assertStack(helper, restored, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 1);
            helper.assertTrue(restored.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                    "Reload does not synthesize a product from unpaid progress");

            helper.runAfterDelay(90, () -> {
                assertStack(helper, restored, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 0);
                assertStack(helper, restored, FormingBlockEntity.OUTPUT, part("copper_plate"), 2);
                helper.assertTrue(restored.progress() == 0 && restoredEnergy.getEnergyStored() == 600,
                        "The resumed batch commits once and retains exactly 600 of its original 1,000 FE");
                CompoundTag completedSave = restored.saveWithFullMetadata();
                FormingBlockEntity completedReload = (FormingBlockEntity) net.minecraft.world.level.block.entity.BlockEntity
                        .loadStatic(helper.absolutePos(PRESS), restored.getBlockState(), completedSave);
                helper.getLevel().removeBlockEntity(helper.absolutePos(PRESS));
                helper.getLevel().setBlockEntity(completedReload);
                assertStack(helper, completedReload, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 0);
                assertStack(helper, completedReload, FormingBlockEntity.OUTPUT, part("copper_plate"), 2);
                helper.assertTrue(energyAt(helper, PRESS).getEnergyStored() == 600,
                        "Reload after commit preserves the same single product and remaining FE");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 30)
    public static void blockedPressOutputPreservesInputProgressAndEveryFe(GameTestHelper helper) {
        FormingBlockEntity press = buildPress(helper, PRESS);
        feedPress(helper, press, new ItemStack(Items.COPPER_INGOT));
        Player player = openPress(helper, press);
        selectPlateRecipe(helper, player);
        FormingMenu menu = (FormingMenu) player.containerMenu;
        menu.getSlot(FormingBlockEntity.OUTPUT).set(new ItemStack(part("copper_plate"), 64));
        IEnergyStorage energy = energyAt(helper, PRESS);
        helper.assertTrue(energy.receiveEnergy(200, false) == 200,
                "The blocked-output fixture receives actual FE through the registered capability");

        helper.runAfterDelay(12, () -> {
            helper.assertTrue(press.progress() == 0 && energy.getEnergyStored() == 200,
                    "Full output prevents powered progress and does not debit FE");
            assertStack(helper, press, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 1);
            assertStack(helper, press, FormingBlockEntity.OUTPUT, part("copper_plate"), 64);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void nativeManualPressStillCompletesWithZeroFe(GameTestHelper helper) {
        FormingBlockEntity press = buildPress(helper, PRESS);
        feedPress(helper, press, new ItemStack(Items.COPPER_INGOT));
        Player player = openPress(helper, press);
        selectPlateRecipe(helper, player);
        IEnergyStorage energy = energyAt(helper, PRESS);
        FormingMenu menu = (FormingMenu) player.containerMenu;

        for (int stroke = 0; stroke < 20; stroke++) {
            int expected = stroke + 1;
            helper.runAfterDelay(1 + stroke * FormingBlockEntity.STROKE_INTERVAL, () -> {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                        "A valid original player stroke still works without FE");
                if (expected < 20) {
                    helper.assertTrue(press.progress() == expected,
                            "The original hand-operated progress and interval remain intact");
                }
            });
        }
        helper.runAfterDelay(83, () -> {
            assertStack(helper, press, FormingBlockEntity.OUTPUT, part("copper_plate"), 2);
            helper.assertTrue(energy.getEnergyStored() == 0 && press.progress() == 0,
                    "The native manual route completes the batch without an energy buffer");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 75)
    public static void crusherCapabilityDrivesOnlyItsValidatedMaterialTransaction(GameTestHelper helper) {
        JawCrusherBlockEntity crusher = buildCrusher(helper);
        ItemStack feed = GeologyContent.QUARTZ_ORE_ITEM.toStack();
        helper.assertTrue(crusher.automationInventory().insertItem(JawCrusherBlockEntity.INPUT, feed.copy(), false).isEmpty(),
                "The crusher accepts its registered quartz-plus-calcite run-of-mine feed");
        IEnergyStorage energy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(CRUSHER), Direction.UP);
        helper.assertTrue(energy != null && energy.receiveEnergy(980, true) == 980
                        && energy.getEnergyStored() == 0,
                "The actual controller capability simulates a non-mutating 980 FE receive");
        helper.assertTrue(energy.receiveEnergy(980, false) == 980,
                "The crusher accepts real FE through its registered controller capability");

        helper.runAfterDelay(55, () -> {
            helper.assertTrue(crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT).isEmpty(),
                    "Powered work consumes the feed only when the full material transaction commits");
            helper.assertTrue(energy.getEnergyStored() == 0 && crusher.progress() == 0,
                    "Forty-eight guarded work ticks and one successful commit cost exactly 980 FE");
            assertCrusherProducts(helper, crusher, feed);
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void nativeHandCrankStillCompletesCrusherBatchWithZeroFe(GameTestHelper helper) {
        JawCrusherBlockEntity crusher = buildCrusher(helper);
        ItemStack feed = GeologyContent.QUARTZ_ORE_ITEM.toStack();
        helper.assertTrue(crusher.automationInventory().insertItem(JawCrusherBlockEntity.INPUT, feed.copy(), false).isEmpty(),
                "The hand-operated fixture has the same registered material input as the powered route");
        Player player = helper.makeMockPlayer();
        player.setItemSlot(EquipmentSlot.OFFHAND, FormingTools.FORMING_CRANK.toStack());
        IEnergyStorage energy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(CRUSHER), Direction.UP);

        for (int interaction = 0; interaction < 23; interaction++) {
            crusher.stroke(player);
        }
        helper.assertTrue(crusher.progress() == 46,
                "Twenty-three real hand-crank work calls retain the original two-strokes-per-call behavior");
        crusher.stroke(player);
        helper.assertTrue(crusher.progress() == JawCrusherBlockEntity.STROKES_PER_BATCH,
                "The native crank can finish all 48 unpaid batch strokes");
        crusher.stroke(player);

        helper.assertTrue(energy.getEnergyStored() == 0 && crusher.progress() == 0
                        && crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT).isEmpty(),
                "The original manual crusher route commits without requiring or charging FE");
        assertCrusherProducts(helper, crusher, feed);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 25)
    public static void blockedCrusherOutputKeepsBatchAndDoesNotConsumeFe(GameTestHelper helper) {
        JawCrusherBlockEntity crusher = buildCrusher(helper);
        ItemStack feed = GeologyContent.QUARTZ_ORE_ITEM.toStack();
        helper.assertTrue(crusher.automationInventory().insertItem(JawCrusherBlockEntity.INPUT, feed.copy(), false).isEmpty(),
                "The blocked-output crusher starts with its exact registered feed");
        ItemStack blocker = new ItemStack(Items.COBBLESTONE, 64);
        for (int slot = JawCrusherBlockEntity.OUTPUT_START; slot < JawCrusherBlockEntity.INVENTORY_SLOTS; slot++) {
            crusher.menuInventory().setStackInSlot(slot, blocker.copy());
        }
        IEnergyStorage energy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(CRUSHER), Direction.UP);
        helper.assertTrue(energy.receiveEnergy(200, false) == 200,
                "The blocked-output controller receives actual FE from its registered capability");

        helper.runAfterDelay(12, () -> {
            helper.assertTrue(crusher.progress() == 0 && energy.getEnergyStored() == 200,
                    "An unavailable complete product set prevents progress and consumes no FE");
            helper.assertTrue(ItemStack.matches(feed,
                            crusher.menuInventory().getStackInSlot(JawCrusherBlockEntity.INPUT)),
                    "A blocked transaction keeps the exact feed stack");
            for (int slot = JawCrusherBlockEntity.OUTPUT_START; slot < JawCrusherBlockEntity.INVENTORY_SLOTS; slot++) {
                helper.assertTrue(ItemStack.matches(blocker, crusher.menuInventory().getStackInSlot(slot)),
                        "Failed product preflight leaves blocked slot " + slot + " untouched");
            }
            helper.succeed();
        });
    }

    private static void assertCrusherProducts(GameTestHelper helper, JawCrusherBlockEntity crusher, ItemStack feed) {
        var expected = MineralProcessingContent.findRecipe(feed).orElseThrow().products();
        MaterialLedger actual = MaterialLedger.EMPTY;
        int occupied = 0;
        for (int slot = JawCrusherBlockEntity.OUTPUT_START; slot < JawCrusherBlockEntity.INVENTORY_SLOTS; slot++) {
            ItemStack product = crusher.menuInventory().getStackInSlot(slot);
            if (product.isEmpty()) {
                continue;
            }
            helper.assertTrue(expected.stream().anyMatch(stack -> ItemStack.matches(stack, product))
                            && ImpurityMaterials.isImpurity(product.getItem())
                            && product.getCount() == 1 && product.getMaxStackSize() == 1,
                    "Each mineral/gangue output must be the complete registered process packet, with its exact components");
            actual = actual.plus(MaterialStackPacking.readCanonicalStack(product));
            occupied++;
        }
        MaterialLedger source = MaterialStackPacking.readCanonicalStack(feed);
        helper.assertTrue(occupied == expected.size()
                        && actual.equals(GeologyMaterials.constituents(feed).orElseThrow())
                        && actual.totalMicrograms() == source.totalMicrograms()
                        && actual.elementalComposition().equals(source.elementalComposition()),
                "Powered and manual commits must recover every original quartz/gangue lot and conserve all elements and micrograms");
    }

    private static FormingBlockEntity buildPress(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, FormingContent.MANUAL_FORMING_PRESS.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static void feedPress(GameTestHelper helper, FormingBlockEntity press, ItemStack input) {
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, input, false).isEmpty(),
                "A legal forming input is inserted without modifying its components");
    }

    private static Player openPress(GameTestHelper helper, FormingBlockEntity press) {
        Player player = helper.makeMockPlayer();
        BlockPos pos = press.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
        player.containerMenu = press.createMenu(1, player.getInventory(), player);
        return player;
    }

    private static void selectPlateRecipe(GameTestHelper helper, Player player) {
        FormingMenu menu = (FormingMenu) player.containerMenu;
        for (int index = 0; index < menu.recipes().size(); index++) {
            if (menu.recipes().get(index).id().equals(id("forming/copper_plate"))) {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index),
                        "The registered copper plate recipe can be selected");
                return;
            }
        }
        helper.fail("The registered copper plate forming recipe must be loaded");
    }

    private static IEnergyStorage energyAt(GameTestHelper helper, BlockPos pos) {
        return org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), Direction.NORTH);
    }

    private static JawCrusherBlockEntity buildCrusher(GameTestHelper helper) {
        for (int depth = 0; depth < 5; depth++) {
            for (int right = -2; right <= 2; right++) {
                helper.setBlock(local(CRUSHER, Direction.SOUTH, right, -1, depth), Blocks.COBBLESTONE);
            }
        }
        for (int up = 0; up < CRUSHER_LAYERS.length; up++) {
            for (int row = 0; row < CRUSHER_LAYERS[up].length; row++) {
                int depth = 4 - row;
                for (int column = 0; column < CRUSHER_LAYERS[up][row].length(); column++) {
                    int right = column - 2;
                    helper.setBlock(local(CRUSHER, Direction.SOUTH, right, up, depth),
                            crusherState(CRUSHER_LAYERS[up][row].charAt(column), right));
                }
            }
        }
        JawCrusherBlockEntity crusher = org.astratech.gametest.TestStackData.getBlockEntity(helper, CRUSHER);
        helper.assertTrue(crusher != null && crusher.structureInspection().formed(),
                "The powered controller uses a real formed crusher structure");
        return crusher;
    }

    private static BlockState crusherState(char part, int right) {
        return switch (part) {
            case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get().defaultBlockState();
            case 'J' -> MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState()
                    .setValue(CrusherJawBlock.FACING,
                            right < 0 ? Direction.SOUTH.getClockWise() : Direction.SOUTH.getCounterClockWise());
            case 'S' -> MineralProcessingContent.SIZING_SCREEN.get().defaultBlockState();
            case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
            case 'h' -> MineralProcessingContent.FEED_HOPPER.get().defaultBlockState();
            case 'f' -> MineralProcessingContent.FINE_CHUTE.get().defaultBlockState();
            case 'c' -> MineralProcessingContent.COARSE_CHUTE.get().defaultBlockState();
            case 'C' -> MineralProcessingContent.HAND_JAW_CRUSHER.get().defaultBlockState()
                    .setValue(JawCrusherBlock.FACING, Direction.SOUTH);
            case '.' -> Blocks.AIR.defaultBlockState();
            default -> throw new IllegalArgumentException("Unknown crusher fixture part: " + part);
        };
    }

    private static BlockPos local(BlockPos controller, Direction facing, int right, int up, int depth) {
        return controller.relative(facing.getClockWise(), right).above(up)
                .relative(facing.getOpposite(), depth);
    }

    private static void assertStack(GameTestHelper helper, FormingBlockEntity press, int slot, Item item, int count) {
        ItemStack actual = press.automationInventory().getStackInSlot(slot);
        helper.assertTrue(count == 0 ? actual.isEmpty() : actual.is(item) && actual.getCount() == count,
                "Unexpected press stack at slot " + slot + ": " + actual + " (expected " + count + ")");
    }

    private static Item part(String name) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id(name));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
