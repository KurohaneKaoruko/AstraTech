package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationBlockEntity;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationContent;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationProcess;
import org.astratech.content.electrochemistry.solar.SolarEvaporationLedger;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.registry.ModContent;

/** Real vessel fabrication and crafting/placement consume the previously audited ore/spring brine. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SolarCrystallizationSurvivalGameTests {
    private static final BlockPos FACTORY = new BlockPos(6, 1, 1);
    private static final BlockPos TRAY = new BlockPos(0, 1, 1);
    private static final BlockPos TABLE = new BlockPos(2, 1, 1);
    private SolarCrystallizationSurvivalGameTests() { }

    @GameTest(batch = "solar_crystallization_survival", template = "empty", timeoutTicks = 620)
    public static void manufacturedTrayCrystallizesActualMinedAndSpringBrineWithRecordedVapor(GameTestHelper h) {
        BrineSurvivalChainGameTests.runPhysicalChain(h, brineStation -> completeSolarChain(h, brineStation));
    }

    private static void completeSolarChain(GameTestHelper h, ElectrochemistryMachineBlockEntity brineStation) {
        var level = h.getLevel();
        long dayTime = level.getDayTime();
        float rainLevel = level.rainLevel, oldRainLevel = level.oRainLevel;
        float thunderLevel = level.thunderLevel, oldThunderLevel = level.oThunderLevel;
        ServerLevelData data = (ServerLevelData) level.getLevelData();
        boolean raining = data.isRaining(), thundering = data.isThundering();
        int clearTime = data.getClearWeatherTime(), rainTime = data.getRainTime(), thunderTime = data.getThunderTime();
        var ledger = SolarEvaporationLedger.get(level);
        MaterialLedger priorVapor = ledger.emittedWater();
        long priorHeat = ledger.absorbedHeatMilliJoules(), priorBatches = ledger.completedBatches();
        List<net.minecraft.world.level.block.state.BlockState> sky = new ArrayList<>();
        BlockPos absolute = h.absolutePos(TRAY);
        try {
            level.setDayTime(6_000);
            level.setWeatherParameters(0, 24_000, false, false);
            level.setRainLevel(0);
            level.setThunderLevel(0);
            level.updateSkyBrightness();
            for (int y = absolute.getY() + 1; y < level.getMaxBuildHeight(); y++) {
                BlockPos pos = new BlockPos(absolute.getX(), y, absolute.getZ());
                sky.add(level.getBlockState(pos));
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
            h.assertTrue(level.canSeeSky(absolute.above()), "A genuinely open column supplies daylight");
            ItemStack vessel = manufactureVessel(h);
            var body = craftAndPlace(h, vessel);
            SolarCrystallizationBlockEntity tray = org.astratech.gametest.TestStackData.getBlockEntity(h, TRAY);
            h.assertTrue(!tray.quarantined() && org.astratech.gametest.TestStackData.capability(level, ForgeCapabilities.ENERGY, absolute, null) == null,
                    "The normally placed tray is live and has no FE input");
            ItemStack brine = brineStation.items().extractItem(3, 1, false);
            h.assertTrue(!brine.isEmpty() && SolarCrystallizationProcess.accepts(brine),
                    "Feed is the actual brine made from mined crushed halite and finite spring distillate");
            MaterialLedger source = read(brine);
            h.assertTrue(tray.items().insertItem(0, brine, false).isEmpty(), "The real tray accepts its upstream packet");
            var plan = SolarCrystallizationProcess.plan(brine);
            for (int tick = 0; tick < SolarCrystallizationProcess.WORK_TICKS; tick++) {
                data.setGameTime(level.getGameTime() + 1);
                tray.processTick();
            }
            h.assertTrue(tray.progress() == 16_317 && tray.absorbedHeatMilliJoules() == 815_850
                            && tray.items().getStackInSlot(1).isEmpty() && ledger.emittedWater().equals(priorVapor),
                    "All 16317 actual clear loaded steps pay 815850 mJ before any product or vapor commit");
            data.setGameTime(level.getGameTime() + 1);
            tray.processTick();
            ItemStack salt = tray.items().extractItem(1, 1, false);
            ItemStack mother = tray.items().extractItem(2, 1, false);
            h.assertTrue(read(salt).equals(read(plan.crystals())) && read(mother).equals(read(plan.motherLiquor()))
                            && read(salt).totalMicrograms() == 117_000 && read(mother).totalMicrograms() == 450_000
                            && tray.items().getStackInSlot(0).isEmpty() && tray.progress() == 0,
                    "The actual committed outputs contain ordinary salt and all retained mother liquor");
            MaterialLedger actualMother = ElectrochemistryProcess.solutionContents(read(mother), ElectrochemistryMaterials.PREPARED_BRINE);
            MaterialLedger actualSource = ElectrochemistryProcess.solutionContents(source, ElectrochemistryMaterials.PREPARED_BRINE);
            h.assertTrue(actualSource.elementalComposition().equals(read(salt).plus(actualMother).plus(plan.emittedWater()).elementalComposition())
                            && ledger.emittedWater().equals(priorVapor.plus(plan.emittedWater()))
                            && ledger.absorbedHeatMilliJoules() == priorHeat + 815_850 && ledger.completedBatches() == priorBatches + 1
                            && body.equals(SolarCrystallizationContent.TRAY_BOM),
                    "All actual salt/water atoms close against products and dimension vapor; heat is recorded exactly once");
            tray.processTick();
            h.assertTrue(ledger.completedBatches() == priorBatches + 1 && ledger.absorbedHeatMilliJoules() == priorHeat + 815_850,
                    "Same-tick reentry cannot repeat the vapor or heat receipt");
        } finally {
            h.setBlock(TRAY, Blocks.AIR);
            h.setBlock(FACTORY, Blocks.AIR);
            for (int i = 0; i < sky.size(); i++) level.setBlock(absolute.above(i + 1), sky.get(i), 3);
            level.setDayTime(dayTime);
            data.setClearWeatherTime(clearTime);
            data.setRainTime(rainTime);
            data.setThunderTime(thunderTime);
            data.setRaining(raining);
            data.setThundering(thundering);
            level.rainLevel = rainLevel;
            level.oRainLevel = oldRainLevel;
            level.thunderLevel = thunderLevel;
            level.oThunderLevel = oldThunderLevel;
            level.updateSkyBrightness();
        }
        h.succeed();
    }

    private static ItemStack manufactureVessel(GameTestHelper h) {
        ComponentWorkstationBlockEntity factory = org.astratech.gametest.TestStackData.getBlockEntity(h, FACTORY);
        ItemStack lining = new ItemStack(ModContent.LINING_MIX.get(), 4);
        ItemStack formingWater = ImpurityMaterials.create(EngineeringComponentMaterials.water(72_000_000_000L));
        ItemStack checkWater = ImpurityMaterials.create(EngineeringComponentMaterials.water(1_000_000_000L));
        MaterialComposition input = read(lining).plus(read(formingWater)).plus(read(checkWater)).elementalComposition();
        ItemStack green = program(h, factory, Mode.VESSEL_PRESS, lining, formingWater).get(0);
        List<ItemStack> fired = program(h, factory, Mode.VESSEL_FIRE, green, ItemStack.EMPTY);
        ItemStack vessel = fired.stream().filter(s -> s.is(EngineeringComponentContent.FIRED_VESSEL.get())).findFirst().orElseThrow();
        ItemStack returnedForming = fired.stream().filter(s -> !s.is(EngineeringComponentContent.FIRED_VESSEL.get())).findFirst().orElseThrow();
        List<ItemStack> checked = program(h, factory, Mode.VESSEL_WATER, vessel, checkWater);
        ItemStack product = checked.stream().filter(s -> s.is(EngineeringComponentContent.CERAMIC_VESSEL.get())).findFirst().orElseThrow();
        ItemStack returnedCheck = checked.stream().filter(s -> !s.is(EngineeringComponentContent.CERAMIC_VESSEL.get())).findFirst().orElseThrow();
        h.assertTrue(read(returnedForming).equals(read(formingWater)) && read(returnedCheck).equals(read(checkWater))
                        && input.equals(read(product).plus(read(returnedForming)).plus(read(returnedCheck)).elementalComposition()),
                "The second vessel is actually pressed, fired and checked; all 73 kg source water returns unchanged");
        return product;
    }

    private static List<ItemStack> program(GameTestHelper h, ComponentWorkstationBlockEntity factory, Mode mode,
                                           ItemStack solid, ItemStack water) {
        h.assertTrue(factory.selectMode(mode) && factory.items().insertItem(0, solid, false).isEmpty()
                        && (water.isEmpty() || factory.items().insertItem(2, water, false).isEmpty()), "Load the actual next vessel operation");
        int energy = mode.ticks * EngineeringComponentProcess.FE_PER_TICK;
        while (energy > 0) {
            int accepted = factory.energyStorage().receiveEnergy(energy, false);
            h.assertTrue(accepted > 0, "Each vessel operation has a finite exact FE budget");
            energy -= accepted;
        }
        for (int tick = 0; tick <= mode.ticks; tick++) {
            ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
            factory.processTick();
        }
        List<ItemStack> products = new ArrayList<>();
        for (int slot = 3; slot < 7; slot++) {
            ItemStack stack = factory.items().extractItem(slot, 64, false);
            if (!stack.isEmpty()) products.add(stack);
        }
        h.assertTrue(factory.progress() == 0 && factory.energyStorage().getEnergyStored() == 0 && !products.isEmpty(),
                "Each program completes after paid real steps and one atomic commit");
        return products;
    }

    private static MaterialComposition craftAndPlace(GameTestHelper h, ItemStack vessel) {
        ItemStack plate = new ItemStack(EngineeringItems.IRON_PLATE.get());
        MaterialComposition components = MaterialProfiles.require(vessel).plus(MaterialProfiles.require(plate).times(2));
        var recipe = h.getLevel().getRecipeManager().byKey(EngineeringComponentMaterials.id("solar_crystallization_tray")).orElseThrow();
        MaterialRecipeAudit.auditRecipe(recipe, h.getLevel().registryAccess());
        h.setBlock(TABLE, Blocks.CRAFTING_TABLE);
        h.setBlock(TRAY.below(), Blocks.STONE);
        h.setBlock(TRAY, Blocks.AIR);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var menu = new CraftingMenu(38, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(TABLE)));
            player.containerMenu = menu;
            menu.getSlot(1).set(plate.copy());
            menu.getSlot(3).set(plate.copy());
            menu.getSlot(5).set(vessel);
            h.assertTrue(menu.getSlot(0).getItem().is(SolarCrystallizationContent.TRAY_ITEM.get()), "Real crafting selects the unique tray recipe");
            ItemStack tray = menu.getSlot(0).remove(1);
            menu.getSlot(0).onTake(player, tray);
            for (int slot = 1; slot <= 9; slot++) h.assertTrue(menu.getSlot(slot).getItem().isEmpty(), "Crafting consumes both plates and checked vessel exactly once");
            h.assertTrue(MaterialProfiles.require(tray).equals(components) && !MaterialProfiles.isRefiningAllowed(tray),
                    "All 3381 kg of structure is retained without refining identity");
            BlockPos support = h.absolutePos(TRAY.below());
            player.setPos(support.getX() + 0.5, support.getY() + 1, support.getZ() - 2.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, tray);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, tray, hit);
            h.assertTrue(context.getClickedPos().equals(h.absolutePos(TRAY)) && !player.getAbilities().instabuild
                            && ((BlockItem) tray.getItem()).place(context).consumesAction() && tray.isEmpty(),
                    "Normal survival placement consumes the actually crafted body inside the template");
        }
        return components;
    }
    private static MaterialLedger read(ItemStack stack) { return EngineeringComponentProcess.read(stack); }
}
