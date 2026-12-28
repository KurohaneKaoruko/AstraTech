package org.astratech.gametest;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/**
 * Verifies Create Crafts & Additions' real kinetic-to-FE bridge without linking its or Create's classes.
 * The creative FE block is only a finite test fixture: it charges the motor, then is removed before rotation.
 */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CreateAdditionFeFormingInteropGameTests {
    private static final BlockPos CREATIVE_FE = new BlockPos(0, 1, 3);
    private static final BlockPos MOTOR = new BlockPos(1, 1, 3);
    private static final BlockPos ALTERNATOR = new BlockPos(2, 1, 3);
    private static final BlockPos PRESS = new BlockPos(2, 1, 2);
    private static final ResourceLocation CREATIVE_FE_ID = ResourceLocation.parse("createaddition:creative_energy");
    private static final ResourceLocation MOTOR_ID = ResourceLocation.parse("createaddition:electric_motor");
    private static final ResourceLocation ALTERNATOR_ID = ResourceLocation.parse("createaddition:alternator");
    private static final ResourceLocation PLATE_RECIPE = ResourceLocation.parse("astratech:forming/copper_plate");
    private static final ResourceLocation COPPER_PLATE = ResourceLocation.parse("astratech:copper_plate");
    private static final int MOTOR_RESERVE_FE = 5_000;

    private CreateAdditionFeFormingInteropGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void ccAndKineticMotorAlternatorFeedsOneRealFormingBatch(GameTestHelper helper) {
        if (!ModList.get().isLoaded("createaddition")) {
            LogUtils.getLogger().info("ASTRATECH_CREATEADDITION_FE_INTEROP_SKIP: kinetic_motor_alternator_forming_press - Create Crafts & Additions is absent");
            helper.succeed();
            return;
        }

        Block creativeBlock = registeredBlock(helper, CREATIVE_FE_ID);
        Block motorBlock = registeredBlock(helper, MOTOR_ID);
        Block alternatorBlock = registeredBlock(helper, ALTERNATOR_ID);
        if (creativeBlock == null || motorBlock == null || alternatorBlock == null) {
            helper.fail("Create Crafts & Additions is loaded but one of its expected FE/kinetic blocks is missing");
            return;
        }

        helper.setBlock(CREATIVE_FE, creativeBlock.defaultBlockState());
        helper.setBlock(MOTOR, facing(motorBlock, Direction.EAST));
        helper.setBlock(ALTERNATOR, facing(alternatorBlock, Direction.EAST));
        helper.setBlock(PRESS, FormingContent.MANUAL_FORMING_PRESS.get().defaultBlockState());

        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, PRESS);
        helper.assertTrue(press != null, "The downstream AstraTech press is the registered live block entity");
        ItemStack feed = new ItemStack(Items.COPPER_INGOT);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, feed.copy(), false).isEmpty(),
                "The real forming press accepts one vanilla copper ingot");
        Player player = openPress(helper, press);
        selectPlateRecipe(helper, player);

        IEnergyStorage creativeSupply = findStorage(helper, CREATIVE_FE, false);
        IEnergyStorage motorEnergy = findStorage(helper, MOTOR, true);
        IEnergyStorage pressEnergy = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(PRESS), Direction.UP);
        helper.assertTrue(creativeSupply != null && creativeSupply.canExtract(),
                "The placed Create Crafts & Additions creative fixture exposes its real standard FE source");
        helper.assertTrue(motorEnergy != null && motorEnergy.canReceive() && !motorEnergy.canExtract(),
                "The Create Crafts & Additions electric motor exposes a receive-only NeoForge FE capability");
        helper.assertTrue(pressEnergy != null && pressEnergy.canReceive() && !pressEnergy.canExtract(),
                "The AstraTech press exposes its registered receive-only NeoForge FE capability");

        helper.assertTrue(press.progress() == 0 && pressEnergy.getEnergyStored() == 0,
                "The unpowered press has no paid progress or stored FE before the kinetic route starts");
        int simulatedExtract = creativeSupply.extractEnergy(MOTOR_RESERVE_FE, true);
        int simulatedReceive = motorEnergy.receiveEnergy(simulatedExtract, true);
        helper.assertTrue(simulatedExtract == MOTOR_RESERVE_FE && simulatedReceive == MOTOR_RESERVE_FE
                        && motorEnergy.getEnergyStored() == 0 && pressEnergy.getEnergyStored() == 0,
                "Simulated standard-capability transfer leaves both the motor and forming press unchanged");
        int extracted = creativeSupply.extractEnergy(MOTOR_RESERVE_FE, false);
        int received = motorEnergy.receiveEnergy(extracted, false);
        helper.assertTrue(extracted == MOTOR_RESERVE_FE && received == MOTOR_RESERVE_FE
                        && motorEnergy.getEnergyStored() == MOTOR_RESERVE_FE,
                "Exactly 5,000 FE enters the real Create motor buffer through NeoForge capabilities");

        // Prove the kinetic chain runs from the motor's finite reserve, not from a permanently adjacent supply.
        helper.setBlock(CREATIVE_FE, Blocks.AIR);
        helper.assertTrue(helper.getLevel().getBlockEntity(helper.absolutePos(MOTOR)) != null
                        && helper.getLevel().getBlockEntity(helper.absolutePos(ALTERNATOR)) != null,
                "Both Create Crafts & Additions kinetic endpoints remain placed after removing the FE fixture");

        helper.runAfterDelay(20, () -> {
            helper.assertTrue(motorEnergy.getEnergyStored() < MOTOR_RESERVE_FE,
                    "The running Create electric motor consumes its finite stored FE reserve");
            helper.assertTrue(pressEnergy.getEnergyStored() > 0 && press.progress() > 0 && press.progress() < 20,
                    "The real alternator transfers FE into the press and advances only the registered paid recipe");
        });

        helper.runAfterDelay(112, () -> {
            ItemStack output = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
            MaterialComposition inputMass = MaterialProfiles.require(feed);
            ItemStack expected = new ItemStack(BuiltInRegistries.ITEM.getOptional(COPPER_PLATE)
                    .orElseThrow(() -> new IllegalStateException("Missing registered product " + COPPER_PLATE)), 2);
            MaterialComposition outputMass = MaterialProfiles.require(expected).times(expected.getCount());
            helper.assertTrue(press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                            && ItemStack.matches(expected, output)
                            && MaterialProfiles.require(output).times(output.getCount()).equals(inputMass)
                            && outputMass.equals(inputMass),
                    "The actual kinetic motor→alternator→FE→press route commits the existing two-plate mass-conserving batch");
            helper.assertTrue(press.progress() == 0 && pressEnergy.getEnergyStored() > 0
                            && motorEnergy.getEnergyStored() < MOTOR_RESERVE_FE,
                    "The batch completes from converted Create motion, with remaining FE only in the press load");
            LogUtils.getLogger().info("ASTRATECH_CREATEADDITION_FE_INTEROP_PASS: kinetic_motor_alternator_forming_press - after a simulated and actual 5,000 FE charge, the isolated motor drove a live Create alternator that supplied the registered copper-plate press batch through NeoForge capabilities");
            helper.succeed();
        });
    }

    private static Block registeredBlock(GameTestHelper helper, ResourceLocation id) {
        Block block = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
        if (block == null) helper.fail("Missing registered optional Create Crafts & Additions block " + id);
        return block;
    }

    private static BlockState facing(Block block, Direction direction) {
        Property<?> property = block.getStateDefinition().getProperty("facing");
        if (!(property instanceof DirectionProperty directionProperty)) {
            throw new IllegalStateException("Expected a normal facing property on optional registered block "
                    + BuiltInRegistries.BLOCK.getKey(block));
        }
        return block.defaultBlockState().setValue(directionProperty, direction);
    }

    private static IEnergyStorage findStorage(GameTestHelper helper, BlockPos pos, boolean receiving) {
        for (Direction side : Direction.values()) {
            IEnergyStorage storage = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), side);
            if (storage == null) continue;
            if (receiving && storage.canReceive() && storage.receiveEnergy(MOTOR_RESERVE_FE, true) == MOTOR_RESERVE_FE) {
                return storage;
            }
            if (!receiving && storage.canExtract() && storage.extractEnergy(MOTOR_RESERVE_FE, true) == MOTOR_RESERVE_FE) {
                return storage;
            }
        }
        return null;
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
            if (menu.recipes().get(index).id().equals(PLATE_RECIPE)) {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index),
                        "The existing copper-plate recipe is selected through the real forming menu");
                return;
            }
        }
        helper.fail("The existing copper-plate forming recipe is missing");
    }
}
