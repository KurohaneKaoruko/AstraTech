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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.forming.FormingRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MekanismPowerInteropGameTests {
    private static final BlockPos SOURCE = new BlockPos(1, 1, 1);
    private static final BlockPos PRESS = new BlockPos(3, 1, 1);
    private static final ResourceLocation MEKANISM_BASIC_ENERGY_CUBE = ResourceLocation.parse("mekanism:basic_energy_cube");
    private static final ResourceLocation COPPER_PLATE_RECIPE = ResourceLocation.parse("astratech:forming/copper_plate");
    private static final ResourceLocation COPPER_PLATE = ResourceLocation.parse("astratech:copper_plate");
    private static final int PLATE_STROKES = 20;
    private static final int BATCH_FE = PLATE_STROKES * FormingBlockEntity.FE_PER_POWERED_STROKE;

    private MekanismPowerInteropGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 110)
    public static void mekanismEnergyCubeFeedsOneMassConservingCopperPlateBatch(GameTestHelper helper) {
        if (!ModList.get().isLoaded("mekanism")) {
            LogUtils.getLogger().info("ASTRATECH_MEKANISM_POWER_INTEROP_SKIP: basic_energy_cube_to_forming_press - Mekanism is absent; optional FE case not evaluated");
            helper.succeed();
            return;
        }

        Block energyCube = BuiltInRegistries.BLOCK.getOptional(MEKANISM_BASIC_ENERGY_CUBE).orElse(null);
        if (energyCube == null) {
            helper.fail("Mekanism is loaded but its registered mekanism:basic_energy_cube endpoint is absent");
            return;
        }

        helper.setBlock(SOURCE, energyCube.defaultBlockState());
        helper.setBlock(PRESS, FormingContent.MANUAL_FORMING_PRESS.get());
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, PRESS);
        helper.assertTrue(press != null, "The forming press must be the registered live receiver block entity");

        ItemStack feed = new ItemStack(Items.COPPER_INGOT);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, feed.copy(), false).isEmpty()
                        && ItemStack.matches(feed, press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT)),
                "The press begins with exactly one vanilla copper ingot and unchanged material identity");
        FormingRecipe recipe = press.recipes().stream()
                .filter(holder -> holder.id().equals(COPPER_PLATE_RECIPE))
                .map(holder -> holder.value())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing loaded forming recipe: " + COPPER_PLATE_RECIPE));
        ItemStack registeredPlate = new ItemStack(BuiltInRegistries.ITEM.getOptional(COPPER_PLATE)
                .orElseThrow(() -> new IllegalStateException("Missing registered forming output: " + COPPER_PLATE)), 2);
        helper.assertTrue(recipe.strokes() == PLATE_STROKES && recipe.inputCount() == 1
                        && ItemStack.matches(recipe.result(), registeredPlate)
                        && recipe.acceptsMaterials(feed),
                "The loaded 20-stroke copper plate recipe accepts the exact ingot and produces its registered two-plate output");

        MaterialComposition inputComposition = MaterialProfiles.require(feed).times(feed.getCount());
        MaterialComposition registeredOutputComposition = MaterialProfiles.require(registeredPlate)
                .times(registeredPlate.getCount());
        helper.assertTrue(inputComposition.equals(registeredOutputComposition)
                        && inputComposition.totalMicrograms() == registeredOutputComposition.totalMicrograms(),
                "The existing registered copper-plate batch conserves the complete input elemental mass composition");

        // Mekanism sets up its per-block-entity capability managers on the first server tick.
        helper.runAfterDelay(1, () -> {
            Player player = openPress(helper, press);
            selectPlateRecipe(helper, player);

            IEnergyStorage receiver = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(PRESS), Direction.NORTH);
            helper.assertTrue(receiver != null && receiver.canReceive() && !receiver.canExtract(),
                    "The live press exposes its registered receive-only NeoForge FE block capability");

            net.minecraft.core.BlockPos sourcePos = helper.absolutePos(SOURCE);
            net.minecraft.world.level.block.entity.BlockEntity sourceEntity = helper.getLevel().getBlockEntity(sourcePos);
            LogUtils.getLogger().info("ASTRATECH_MEKANISM_POWER_INTEROP_SOURCE: block={} entity={}",
                    BuiltInRegistries.BLOCK.getKey(helper.getLevel().getBlockState(sourcePos).getBlock()),
                    sourceEntity == null ? "absent" : sourceEntity.getClass().getName());
            logMekanismCapabilityState(helper, SOURCE);
            configureEnergyCubeTestFaces(helper, sourceEntity);
            logMekanismCapabilityState(helper, SOURCE);
            IEnergyStorage chargingPort = findReceivingPort(helper, SOURCE);
            helper.assertTrue(chargingPort != null,
                    "The loaded Mekanism basic energy cube must expose a real FE endpoint that accepts energy");
            helper.assertTrue(chargingPort.getEnergyStored() == 0 && receiver.getEnergyStored() == 0,
                    "Both real capability endpoints begin with zero stored FE");
            int simulatedCharge = chargingPort.receiveEnergy(BATCH_FE, true);
            helper.assertTrue(simulatedCharge == BATCH_FE && chargingPort.getEnergyStored() == 0
                            && receiver.getEnergyStored() == 0 && press.progress() == 0,
                    "Simulated FE input to Mekanism reports the requested amount without mutating either endpoint or press");
            int charged = chargingPort.receiveEnergy(BATCH_FE, false);
            helper.assertTrue(charged == BATCH_FE && chargingPort.getEnergyStored() == BATCH_FE
                            && receiver.getEnergyStored() == 0,
                    "The Mekanism FE capability stores exactly one complete batch budget");

            IEnergyStorage source = findExtractingPort(helper, SOURCE, BATCH_FE);
            helper.assertTrue(source != null,
                    "The loaded Mekanism basic energy cube must expose a real FE endpoint that extracts stored energy");
            helper.assertTrue(source.getEnergyStored() == BATCH_FE && receiver.getEnergyStored() == 0,
                    "Source and forming-press receiver totals are exact before transfer");

            int simulatedExtract = source.extractEnergy(BATCH_FE, true);
            int simulatedReceive = receiver.receiveEnergy(simulatedExtract, true);
            helper.assertTrue(simulatedExtract == BATCH_FE && simulatedReceive == BATCH_FE
                            && source.getEnergyStored() == BATCH_FE && receiver.getEnergyStored() == 0
                            && press.progress() == 0
                            && ItemStack.matches(feed, press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT))
                            && press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                    "Simulated source extraction and receiver insertion leave both FE totals and all press batch state unchanged");

            int extracted = source.extractEnergy(BATCH_FE, false);
            int received = receiver.receiveEnergy(extracted, false);
            helper.assertTrue(extracted == BATCH_FE && received == BATCH_FE
                            && source.getEnergyStored() == 0 && receiver.getEnergyStored() == BATCH_FE
                            && (long) source.getEnergyStored() + receiver.getEnergyStored() == BATCH_FE,
                    "Actual Mekanism-to-press transfer moves exactly one batch budget with no FE loss or gain");

            helper.runAfterDelay(84, () -> {
                ItemStack output = press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
                helper.assertTrue(press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                                && ItemStack.matches(registeredPlate, output)
                                && MaterialProfiles.require(output).times(output.getCount()).equals(inputComposition)
                                && MaterialProfiles.require(output).times(output.getCount()).totalMicrograms()
                                == inputComposition.totalMicrograms(),
                        "Powered forming consumes one ingot and commits exactly the existing mass-conserving registered plate output");
                helper.assertTrue(press.progress() == 0 && source.getEnergyStored() == 0
                                && receiver.getEnergyStored() == 0,
                        "The completed 20-stroke batch consumes exactly its 400 FE budget and leaves both endpoints empty");
                LogUtils.getLogger().info("ASTRATECH_MEKANISM_POWER_INTEROP_PASS: basic_energy_cube_to_forming_press - 400 FE transferred through NeoForge capabilities; one registered copper plate batch conserved its material composition");
                helper.succeed();
            });
        });
    }

    private static IEnergyStorage findReceivingPort(GameTestHelper helper, BlockPos pos) {
        for (Direction side : Direction.values()) {
            IEnergyStorage storage = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), side);
            int simulated = storage == null ? -1 : storage.receiveEnergy(BATCH_FE, true);
            LogUtils.getLogger().info("ASTRATECH_MEKANISM_POWER_INTEROP_PORT: side={} endpoint={} receive={} extract={} energy={}/{} simulated={}",
                    side, storage == null ? "absent" : storage.getClass().getName(),
                    storage != null && storage.canReceive(), storage != null && storage.canExtract(),
                    storage == null ? -1 : storage.getEnergyStored(), storage == null ? -1 : storage.getMaxEnergyStored(),
                    simulated);
            if (storage != null && storage.canReceive() && simulated == BATCH_FE) {
                return storage;
            }
        }
        IEnergyStorage unsided = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), null);
        int simulated = unsided == null ? -1 : unsided.receiveEnergy(BATCH_FE, true);
        LogUtils.getLogger().info(
                "ASTRATECH_MEKANISM_POWER_INTEROP_PORT: side=unsided endpoint={} receive={} extract={} energy={}/{} simulated={}",
                unsided == null ? "absent" : unsided.getClass().getName(),
                unsided != null && unsided.canReceive(), unsided != null && unsided.canExtract(),
                unsided == null ? -1 : unsided.getEnergyStored(),
                unsided == null ? -1 : unsided.getMaxEnergyStored(), simulated);
        if (unsided != null && unsided.canReceive() && simulated == BATCH_FE) {
            return unsided;
        }
        return null;
    }

    private static void logMekanismCapabilityState(GameTestHelper helper, BlockPos pos) {
        Level level = helper.getLevel();
        BlockPos worldPos = helper.absolutePos(pos);
        net.minecraft.world.level.block.entity.BlockEntity blockEntity = level.getBlockEntity(worldPos);
        LogUtils.getLogger().info(
                "ASTRATECH_MEKANISM_POWER_INTEROP_STATE: modLoaded={} chunkLoaded={} block={} entity={} entityLevelMatches={} entityPosMatches={} removed={}",
                ModList.get().isLoaded("mekanism"), level.hasChunkAt(worldPos),
                BuiltInRegistries.BLOCK.getKey(level.getBlockState(worldPos).getBlock()),
                blockEntity == null ? "absent" : blockEntity.getClass().getName(),
                blockEntity != null && blockEntity.getLevel() == level,
                blockEntity != null && blockEntity.getBlockPos().equals(worldPos),
                blockEntity != null && blockEntity.isRemoved());

        try {
            Class<?> mekanismCapabilities = Class.forName("mekanism.common.capabilities.Capabilities");
            Object strictEnergy = mekanismCapabilities.getField("STRICT_ENERGY").get(null);
            Object forgeEnergy = ForgeCapabilities.ENERGY;
            for (Direction side : Direction.values()) {
                logCapabilityPair(level, worldPos, side, strictEnergy, forgeEnergy);
            }
            logCapabilityPair(level, worldPos, null, strictEnergy, forgeEnergy);

            Class<?> energyCompatUtils = Class.forName("mekanism.common.integration.energy.EnergyCompatUtils");
            Object forgeEnabled = ForgeCapabilities.ENERGY != null;
            Object loadedCapabilities = energyCompatUtils.getMethod("getLoadedEnergyCapabilities").invoke(null);
            LogUtils.getLogger().info(
                    "ASTRATECH_MEKANISM_POWER_INTEROP_COMPAT: forgeCapabilityEnabled={} loadedEnergyCapabilities={}",
                    forgeEnabled, describeCapabilities((java.util.List<?>) loadedCapabilities));
            logPublicEnergyConfig();
            logPublicSideConfiguration(blockEntity);
        } catch (ReflectiveOperationException | ClassCastException exception) {
            LogUtils.getLogger().error("ASTRATECH_MEKANISM_POWER_INTEROP_DIAGNOSTIC_ERROR: {}", exception.toString());
        }
    }

    private static void logCapabilityPair(Level level, BlockPos pos, Direction side,
                                          Object strictEnergy, Object forgeEnergy) {
        Object strict = null;
        if (strictEnergy instanceof Capability<?> capability) {
            strict = level.getBlockEntity(pos).getCapability((Capability<Object>) capability, side).orElse(null);
        }
        Object forge = TestStackData.capability(level, ForgeCapabilities.ENERGY, pos, side);
        LogUtils.getLogger().info(
                "ASTRATECH_MEKANISM_POWER_INTEROP_CAPS: context={} strict={} strictState={} forge={} forgeState={}",
                side == null ? "unsided" : side,
                strict == null ? "absent" : strict.getClass().getName(), describeStrictEnergy(strict),
                forge == null ? "absent" : forge.getClass().getName(), describeForgeEnergy(forge));
    }

    private static String describeStrictEnergy(Object handler) {
        if (handler == null) {
            return "absent";
        }
        try {
            int count = (int) handler.getClass().getMethod("getEnergyContainerCount").invoke(handler);
            long stored = 0;
            long capacity = 0;
            for (int index = 0; index < count; index++) {
                stored += (long) handler.getClass().getMethod("getEnergy", int.class).invoke(handler, index);
                capacity += (long) handler.getClass().getMethod("getMaxEnergy", int.class).invoke(handler, index);
            }
            return "containers=" + count + ",stored=" + stored + ",capacity=" + capacity;
        } catch (ReflectiveOperationException exception) {
            return "unreadable:" + exception.getClass().getSimpleName();
        }
    }

    private static String describeForgeEnergy(Object handler) {
        if (!(handler instanceof IEnergyStorage storage)) {
            return "absent";
        }
        return "stored=" + storage.getEnergyStored() + ",capacity=" + storage.getMaxEnergyStored()
                + ",receive=" + storage.canReceive() + ",extract=" + storage.canExtract();
    }

    private static String describeCapabilities(java.util.List<?> capabilities) {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (Object capability : capabilities) {
            try {
                Object name = capability.getClass().getMethod("name").invoke(capability);
                names.add(String.valueOf(name));
            } catch (ReflectiveOperationException exception) {
                names.add("unreadable:" + capability.getClass().getName());
            }
        }
        return names.toString();
    }

    private static void logPublicEnergyConfig() {
        try {
            Class<?> configClass = Class.forName("mekanism.common.config.MekanismConfig");
            Object general = configClass.getField("general").get(null);
            Object blacklist = general.getClass().getField("blacklistForge").get(general);
            Object blacklistValue = blacklist.getClass().getMethod("get").invoke(blacklist);
            Object common = configClass.getField("common").get(null);
            Object energyUnit = common.getClass().getField("energyUnit").get(common);
            Object energyUnitValue = energyUnit.getClass().getMethod("get").invoke(energyUnit);
            LogUtils.getLogger().info(
                    "ASTRATECH_MEKANISM_POWER_INTEROP_CONFIG: blacklistForge={} energyUnit={}",
                    blacklistValue, energyUnitValue);
        } catch (ReflectiveOperationException exception) {
            LogUtils.getLogger().error("ASTRATECH_MEKANISM_POWER_INTEROP_CONFIG_ERROR: {}", exception.toString());
        }
    }

    private static void logPublicSideConfiguration(net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
        if (blockEntity == null) {
            return;
        }
        try {
            Class<?> sideConfiguration = Class.forName("mekanism.common.tile.interfaces.ISideConfiguration");
            if (!sideConfiguration.isInstance(blockEntity)) {
                LogUtils.getLogger().info("ASTRATECH_MEKANISM_POWER_INTEROP_SIDE_CONFIG: unavailable");
                return;
            }
            Object facing = blockEntity.getClass().getMethod("getDirection").invoke(blockEntity);
            Object config = sideConfiguration.getMethod("getConfig").invoke(blockEntity);
            Class<?> transmissionType = Class.forName("mekanism.common.lib.transmitter.TransmissionType");
            Object energy = transmissionType.getField("ENERGY").get(null);
            Class<?> relativeSide = Class.forName("mekanism.api.RelativeSide");
            java.lang.reflect.Method relativeFor = relativeSide.getMethod("fromDirections", Direction.class, Direction.class);
            java.lang.reflect.Method getDataType = config.getClass().getMethod("getDataType", transmissionType, relativeSide);
            java.util.Map<String, String> modes = new java.util.LinkedHashMap<>();
            for (Direction side : Direction.values()) {
                Object relative = relativeFor.invoke(null, facing, side);
                Object mode = getDataType.invoke(config, energy, relative);
                modes.put(side.getName(), String.valueOf(mode));
            }
            LogUtils.getLogger().info("ASTRATECH_MEKANISM_POWER_INTEROP_SIDE_CONFIG: facing={} energyModes={}",
                    facing, modes);
        } catch (ReflectiveOperationException exception) {
            LogUtils.getLogger().error("ASTRATECH_MEKANISM_POWER_INTEROP_SIDE_CONFIG_ERROR: {}", exception.toString());
        }
    }

    /** Configure only this disposable test block through Mekanism's public side-configuration methods. */
    private static void configureEnergyCubeTestFaces(GameTestHelper helper,
                                                     net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
        try {
            Class<?> sideConfiguration = Class.forName("mekanism.common.tile.interfaces.ISideConfiguration");
            Object facing = sideConfiguration.getMethod("getDirection").invoke(blockEntity);
            Object component = sideConfiguration.getMethod("getConfig").invoke(blockEntity);
            Class<?> transmissionType = Class.forName("mekanism.common.lib.transmitter.TransmissionType");
            Object energy = transmissionType.getField("ENERGY").get(null);
            Class<?> relativeSide = Class.forName("mekanism.api.RelativeSide");
            Class<?> dataType = Class.forName("mekanism.common.tile.component.config.DataType");
            Object input = dataType.getField("INPUT").get(null);
            Object output = dataType.getField("OUTPUT").get(null);
            java.lang.reflect.Method relativeFor = relativeSide.getMethod("fromDirections", Direction.class, Direction.class);
            java.lang.reflect.Method getConfig = component.getClass().getMethod("getConfig", transmissionType);
            Object energyConfig = getConfig.invoke(component, energy);
            java.lang.reflect.Method setDataType = energyConfig.getClass().getMethod("setDataType", dataType, relativeSide);
            java.lang.reflect.Method sideChanged = component.getClass().getMethod("sideChanged", transmissionType, relativeSide);

            setEnergyCubeFace(helper, energyConfig, component, energy, input, relativeFor, setDataType, sideChanged,
                    facing, Direction.UP, "INPUT");
            setEnergyCubeFace(helper, energyConfig, component, energy, output, relativeFor, setDataType, sideChanged,
                    facing, Direction.DOWN, "OUTPUT");
            LogUtils.getLogger().info(
                    "ASTRATECH_MEKANISM_POWER_INTEROP_TEST_FIXTURE: configured world faces up=INPUT and down=OUTPUT via public Mekanism side-config API; profile TOML unchanged");
        } catch (ReflectiveOperationException exception) {
            helper.fail("Could not configure the isolated energy-cube test faces through public Mekanism APIs: "
                    + exception);
        }
    }

    private static void setEnergyCubeFace(GameTestHelper helper, Object energyConfig, Object component,
                                          Object energy, Object dataType, java.lang.reflect.Method relativeFor,
                                          java.lang.reflect.Method setDataType, java.lang.reflect.Method sideChanged,
                                          Object facing, Direction worldSide, String mode)
            throws ReflectiveOperationException {
        Object relative = relativeFor.invoke(null, facing, worldSide);
        helper.assertTrue(Boolean.TRUE.equals(setDataType.invoke(energyConfig, dataType, relative)),
                "Mekanism accepts the " + mode + " mode for the isolated test face " + worldSide);
        sideChanged.invoke(component, energy, relative);
    }

    private static IEnergyStorage findExtractingPort(GameTestHelper helper, BlockPos pos, int amount) {
        for (Direction side : Direction.values()) {
            IEnergyStorage storage = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), side);
            if (storage != null && storage.canExtract() && storage.extractEnergy(amount, true) == amount) {
                return storage;
            }
        }
        IEnergyStorage unsided = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), null);
        if (unsided != null && unsided.canExtract() && unsided.extractEnergy(amount, true) == amount) {
            LogUtils.getLogger().info(
                    "ASTRATECH_MEKANISM_POWER_INTEROP_PORT: side=unsided endpoint={} receive={} extract={} energy={}/{} simulated={}",
                    unsided.getClass().getName(), unsided.canReceive(), unsided.canExtract(),
                    unsided.getEnergyStored(), unsided.getMaxEnergyStored(), amount);
            return unsided;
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
            if (menu.recipes().get(index).id().equals(COPPER_PLATE_RECIPE)) {
                helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index),
                        "The registered copper plate recipe can be selected on the actual forming press");
                return;
            }
        }
        helper.fail("The registered copper plate forming recipe must be selectable");
    }
}
