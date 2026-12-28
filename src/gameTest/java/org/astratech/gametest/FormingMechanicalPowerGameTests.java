package org.astratech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingBlock;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;

/** Real native shaft work entering the existing forming press; no mirrored process fixture. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class FormingMechanicalPowerGameTests {
    private static final BlockPos SOURCE = new BlockPos(1, 1, 1);
    private static final BlockPos SHAFT = SOURCE.east();
    private static final BlockPos PRESS = SOURCE.east(2);

    private FormingMechanicalPowerGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 105)
    public static void realHandDriveAndShaftCompleteOneCopperPlateBatch(GameTestHelper helper) {
        NativePowerBlockEntity hand = placeNative(helper, SOURCE, NativePowerContent.HAND_DRIVE.get(), Direction.EAST);
        placeNative(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
        FormingBlockEntity press = placePress(helper, Direction.EAST);
        Player player = playerAt(helper, hand);

        for (int crank = 0; crank < 5; crank++) {
            helper.runAfterDelay(1L + crank * NativePowerBlockEntity.HAND_INTERVAL,
                    () -> helper.assertTrue(hand.crank(player), "A real hand action funds the native forming source"));
        }
        helper.runAfterDelay(95, () -> {
            ItemStack output = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
            helper.assertTrue(press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                            && output.is(BuiltInRegistries.ITEM.get(id("copper_plate")))
                            && output.getCount() == 2 && press.progress() == 0,
                    "The placed native shaft path consumes one vanilla copper ingot and commits two plates");
            helper.assertTrue(press.energyStorage().getEnergyStored() == 0 && hand.storedWork() == 0,
                    "Direct shaft forming consumes native work without requiring or creating FE");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void simulationAndSameTickFeAndMechanicalWorkDoNotDoubleAdvance(GameTestHelper helper) {
        NativePowerBlockEntity hand = placeNative(helper, SOURCE, NativePowerContent.HAND_DRIVE.get(), Direction.EAST);
        placeNative(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
        FormingBlockEntity press = placePress(helper, Direction.EAST);
        IEnergyStorage pressEnergy = capability(helper, PRESS, Direction.NORTH);
        helper.assertTrue(hand.crank(playerAt(helper, hand)), "The real source owns one finite four-work reserve");

        CompoundTag beforeHand = save(helper, hand);
        CompoundTag beforePress = save(helper, press);
        BlockState beforePressState = press.getBlockState();
        for (int attempt = 0; attempt < 10; attempt++) {
            helper.assertTrue(NativePowerNetwork.offer(hand, 4, true).accepted() == 1,
                    "Repeated network previews see one eligible native forming stroke");
            helper.assertTrue(press.receiveWork(1, Direction.WEST, true) == 1,
                    "Direct receiver previews remain positive without reserving the press");
        }
        helper.assertTrue(beforeHand.equals(save(helper, hand)) && beforePress.equals(save(helper, press))
                        && beforePressState.equals(press.getBlockState()),
                "Repeated native previews preserve source, press, inventory, recipe, clocks and visible state");

        helper.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 1
                        && press.progress() == 1 && hand.storedWork() == 3
                        && pressEnergy.getEnergyStored() == 0,
                "One actual native pulse advances one forming stroke and debits only one source unit");
        helper.setBlock(SHAFT, Blocks.AIR);
        helper.assertTrue(pressEnergy.receiveEnergy(FormingBlockEntity.FE_PER_POWERED_STROKE, false)
                        == FormingBlockEntity.FE_PER_POWERED_STROKE,
                "The real press capability accepts a separate FE budget in the same server tick");
        FormingBlockEntity.serverTick(helper.getLevel(), press.getBlockPos(), press.getBlockState(), press);
        helper.assertTrue(press.progress() == 1 && pressEnergy.getEnergyStored() == FormingBlockEntity.FE_PER_POWERED_STROKE
                        && hand.storedWork() == 3,
                "A mechanical pulse prevents the FE ticker from advancing or charging the same press tick");

        helper.runAfterDelay(FormingBlockEntity.STROKE_INTERVAL + 1, () -> {
            FormingBlockEntity.serverTick(helper.getLevel(), press.getBlockPos(), press.getBlockState(), press);
            helper.assertTrue(press.progress() == 2 && pressEnergy.getEnergyStored() == 0,
                    "The retained FE budget is consumed exactly once on a later eligible tick");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void feFirstThenMechanicalWorkStillPaysOnlyOneStroke(GameTestHelper helper) {
        NativePowerBlockEntity hand = placeNative(helper, SOURCE, NativePowerContent.HAND_DRIVE.get(), Direction.EAST);
        placeNative(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
        FormingBlockEntity press = placePress(helper, Direction.EAST);
        IEnergyStorage pressEnergy = capability(helper, PRESS, Direction.NORTH);
        helper.assertTrue(pressEnergy.receiveEnergy(FormingBlockEntity.FE_PER_POWERED_STROKE, false)
                        == FormingBlockEntity.FE_PER_POWERED_STROKE,
                "The real press begins with one FE-powered stroke budget");

        FormingBlockEntity.serverTick(helper.getLevel(), press.getBlockPos(), press.getBlockState(), press);
        helper.assertTrue(press.progress() == 1 && pressEnergy.getEnergyStored() == 0,
                "The FE callback advances exactly one real forming stroke first");
        helper.assertTrue(hand.crank(playerAt(helper, hand)), "A real source obtains native work after the FE stroke");
        helper.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0
                        && press.progress() == 1 && hand.storedWork() == 4,
                "A later mechanical callback in the same tick cannot advance or debit a second stroke");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void wrongDirectionAndFullOutputPreserveNativeWorkAndFe(GameTestHelper helper) {
        NativePowerBlockEntity hand = placeNative(helper, SOURCE, NativePowerContent.HAND_DRIVE.get(), Direction.EAST);
        placeNative(helper, SHAFT, NativePowerContent.NATIVE_SHAFT.get(), Direction.EAST);
        FormingBlockEntity press = placePress(helper, Direction.WEST);
        Player player = playerAt(helper, hand);
        helper.assertTrue(hand.crank(player), "The source has real work before the direction failure");
        helper.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0
                        && NativePowerNetwork.offer(hand, 4, false).status() == NativePowerNetwork.Status.WRONG_DIRECTION
                        && hand.storedWork() == 4,
                "A reversed forming face rejects the native route without debiting its source");

        helper.setBlock(PRESS, press.getBlockState().setValue(FormingBlock.FACING, Direction.EAST));
        menu(helper, press).getSlot(FormingBlockEntity.OUTPUT).set(
                new ItemStack(BuiltInRegistries.ITEM.get(id("copper_plate")), 64));
        IEnergyStorage pressEnergy = capability(helper, PRESS, Direction.NORTH);
        helper.assertTrue(pressEnergy.receiveEnergy(FormingBlockEntity.FE_PER_POWERED_STROKE, false)
                        == FormingBlockEntity.FE_PER_POWERED_STROKE,
                "The real FE endpoint stores the test stroke budget");
        ItemStack beforeInput = press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).copy();
        helper.assertTrue(NativePowerNetwork.offer(hand, 4, false).accepted() == 0 && hand.storedWork() == 4,
                "A full output slot blocks direct native work before source payment");
        FormingBlockEntity.serverTick(helper.getLevel(), press.getBlockPos(), press.getBlockState(), press);
        helper.assertTrue(press.progress() == 0 && pressEnergy.getEnergyStored() == FormingBlockEntity.FE_PER_POWERED_STROKE
                        && hand.storedWork() == 4
                        && ItemStack.matches(beforeInput, press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT))
                        && press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).getCount() == 64,
                "Full output preserves the native reserve, FE, input and existing product stack");
        helper.succeed();
    }

    private static FormingBlockEntity placePress(GameTestHelper helper, Direction facing) {
        helper.setBlock(PRESS, FormingContent.MANUAL_FORMING_PRESS.get().defaultBlockState()
                .setValue(FormingBlock.FACING, facing));
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, PRESS);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT,
                        new ItemStack(Items.COPPER_INGOT), false).isEmpty(),
                "The real press accepts one vanilla copper ingot");
        menu(helper, press);
        return press;
    }

    private static FormingMenu menu(GameTestHelper helper, FormingBlockEntity press) {
        Player player = playerAt(helper, press);
        FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        for (int index = 0; index < menu.recipes().size(); index++) {
            if (menu.recipes().get(index).id().equals(id("forming/copper_plate"))) {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index),
                        "The loaded copper plate recipe is selected through the real menu");
                return menu;
            }
        }
        throw new IllegalStateException("Missing loaded copper plate forming recipe");
    }

    private static NativePowerBlockEntity placeNative(GameTestHelper helper, BlockPos pos, Block block,
                                                       Direction facing) {
        helper.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, facing));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static Player playerAt(GameTestHelper helper, BlockEntity machine) {
        Player player = helper.makeMockPlayer();
        BlockPos pos = machine.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
        return player;
    }

    private static IEnergyStorage capability(GameTestHelper helper, BlockPos pos, Direction side) {
        return org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), side);
    }

    private static CompoundTag save(GameTestHelper helper, BlockEntity entity) {
        return entity.saveWithFullMetadata();
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
