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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.WetElectrolysisContent;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.registry.ModContent;

/** Actual component manufacture, normal crafting/placement, mined brine and authenticated hand-generated FE. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class WetElectrolysisSurvivalGameTests {
    private static final BlockPos FACTORY = new BlockPos(6, 1, 1);
    private static final BlockPos TABLE = new BlockPos(2, 1, 1);
    // Reuse the mined-out west column. The crusher's foundation occupies x=1..5, z=2..6.
    static final BlockPos CELL = new BlockPos(0, 1, 5);
    private static final BlockPos GENERATOR = CELL.above();
    private static final BlockPos SHAFT = CELL.above(2);
    private static final BlockPos DRIVE = CELL.above(3);

    @GameTest(template = "empty", batch = "wet_electrolysis_survival", timeoutTicks = 620)
    public static void fabricatedCellUsesActualMinedBrineAndFortyHandActionsWithoutDryGas(GameTestHelper h) {
        runPhysicalCellChain(h, (station, products) -> h.succeed());
    }

    static void runPhysicalCellChain(GameTestHelper h,
            java.util.function.BiConsumer<ElectrochemistryMachineBlockEntity, CellProducts> continuation) {
        BrineSurvivalChainGameTests.runPhysicalChain(h, station -> continuation.accept(station, runDownstream(h, station)));
    }

    record CellProducts(ItemStack liquor, ItemStack chlorine, ItemStack hydrogen) { }

    private static CellProducts runDownstream(GameTestHelper h, ElectrochemistryMachineBlockEntity station) {
        ComponentWorkstationBlockEntity factory = org.astratech.gametest.TestStackData.getBlockEntity(h, FACTORY);
        Fabrication fabrication = new Fabrication();
        h.setBlock(TABLE, Blocks.CRAFTING_TABLE);
        ItemStack vessel = ceramic(h, factory, fabrication, Mode.VESSEL_PRESS, Mode.VESSEL_FIRE, Mode.VESSEL_WATER,
                EngineeringComponentContent.GREEN_VESSEL.get(), EngineeringComponentContent.FIRED_VESSEL.get(),
                EngineeringComponentContent.CERAMIC_VESSEL.get(), 4);
        ItemStack diaphragm = ceramic(h, factory, fabrication, Mode.DIAPHRAGM_PRESS, Mode.DIAPHRAGM_FIRE, Mode.DIAPHRAGM_FLOW,
                EngineeringComponentContent.GREEN_DIAPHRAGM.get(), EngineeringComponentContent.FIRED_DIAPHRAGM.get(),
                EngineeringComponentContent.CERAMIC_DIAPHRAGM.get(), 1);
        ItemStack gasA = ceramic(h, factory, fabrication, Mode.GAS_PATH_PRESS, Mode.GAS_PATH_FIRE, Mode.GAS_PATH_WATER,
                EngineeringComponentContent.GREEN_GAS_PATH.get(), EngineeringComponentContent.FIRED_GAS_PATH.get(),
                EngineeringComponentContent.CERAMIC_GAS_PATH.get(), 1);
        ItemStack gasB = ceramic(h, factory, fabrication, Mode.GAS_PATH_PRESS, Mode.GAS_PATH_FIRE, Mode.GAS_PATH_WATER,
                EngineeringComponentContent.GREEN_GAS_PATH.get(), EngineeringComponentContent.FIRED_GAS_PATH.get(),
                EngineeringComponentContent.CERAMIC_GAS_PATH.get(), 1);
        ItemStack sugar = new ItemStack(Items.SUGAR);
        ItemStack binder = craft(h, "electrode_sugar_binder", EngineeringComponentContent.SUGAR_BINDER.get(),
                List.of(sugar, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY,
                        ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
        ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        ItemStack carbonWater = water(18_000_000L);
        fabrication.source = fabrication.source.plus(MaterialProfiles.require(sugar))
                .plus(read(charcoal).plus(read(carbonWater)).elementalComposition());
        List<ItemStack> carbonPress = program(h, factory, fabrication, Mode.CARBON_PRESS, charcoal, binder, carbonWater);
        ItemStack greenCarbon = take(carbonPress, EngineeringComponentContent.GREEN_CARBON.get());
        fabrication.retained.addAll(carbonPress);
        List<ItemStack> bake = program(h, factory, fabrication, Mode.CARBON_BAKE, greenCarbon, ItemStack.EMPTY, ItemStack.EMPTY);
        ItemStack anode = take(bake, EngineeringComponentContent.BAKED_CARBON_ANODE.get());
        fabrication.retained.addAll(bake);
        ItemStack cathodeFeed = new ItemStack(EngineeringItems.IRON_PLATE.get());
        fabrication.source = fabrication.source.plus(MaterialProfiles.require(cathodeFeed));
        List<ItemStack> formedCathode = program(h, factory, fabrication, Mode.CATHODE_FORM,
                cathodeFeed, ItemStack.EMPTY, ItemStack.EMPTY);
        ItemStack cathode = take(formedCathode, EngineeringComponentContent.IRON_CATHODE.get());
        fabrication.retained.addAll(formedCathode);
        h.assertTrue(fabrication.fe == 30_400 && factory.energyStorage().getEnergyStored() == 0,
                "Every vessel, diaphragm, gas path and electrode was manufactured for exactly 30400 finite fixture FE");

        ItemStack core = craft(h, "diaphragm_cell_core", WetElectrolysisContent.CELL_CORE.get(),
                List.of(gasA, anode, gasB, ItemStack.EMPTY, diaphragm, ItemStack.EMPTY, ItemStack.EMPTY, cathode, ItemStack.EMPTY));
        ItemStack plate = new ItemStack(EngineeringItems.IRON_PLATE.get());
        ItemStack wire = new ItemStack(EngineeringItems.COPPER_WIRE.get());
        fabrication.source = fabrication.source.plus(MaterialProfiles.require(plate).times(4))
                .plus(MaterialProfiles.require(wire).times(2));
        ItemStack body = craft(h, "diaphragm_electrolyzer", ElectrochemistryMachineContent.item(ElectrochemistryProcess.Stage.ELECTROLYZE),
                List.of(plate.copy(), wire.copy(), plate.copy(), plate.copy(), vessel, plate.copy(), wire.copy(), core, ItemStack.EMPTY));
        MaterialComposition terminal = MaterialProfiles.require(body);
        for (ItemStack returned : fabrication.retained) terminal = terminal.plus(read(returned).elementalComposition());
        // 7 ceramic units at 627 kg, 5 half-ingot iron plates, 2 eighth-ingot copper wires,
        // and the separately manufactured 2.184 kg carbon anode.
        h.assertTrue(terminal.equals(fabrication.source) && MaterialProfiles.require(body).totalMicrograms() == 4_440_515_250_000L
                        && !MaterialProfiles.isRefiningAllowed(body),
                "All raw fabrication inputs equal the 4440.51525 kg machine plus exact charcoal, forming-water and test-water returns");
        place(h, body);
        ElectrochemistryFixtures.gasLines(h, CELL, Direction.NORTH, Direction.SOUTH);
        ElectrochemistryMachineBlockEntity cell = org.astratech.gametest.TestStackData.getBlockEntity(h, CELL);
        ItemStack actualBrine = station.items().extractItem(3, 1, false);
        MaterialLedger source = ElectrochemistryProcess.read(actualBrine);
        h.assertTrue(!cell.quarantined() && cell.items().insertItem(0, actualBrine, false).isEmpty(),
                "The normally placed cell consumes the upstream fixture's actual mined-halite and finite-spring brine");

        nativeBlock(h, GENERATOR, NativePowerContent.MECHANICAL_GENERATOR.get());
        nativeBlock(h, SHAFT, NativePowerContent.NATIVE_SHAFT.get());
        nativeBlock(h, DRIVE, NativePowerContent.HAND_DRIVE.get());
        NativePowerBlockEntity drive = org.astratech.gametest.TestStackData.getBlockEntity(h, DRIVE), generator = org.astratech.gametest.TestStackData.getBlockEntity(h, GENERATOR);
        int cranks = 0;
        try (GameTestPlayers players = new GameTestPlayers(h)) {
            var player = players.create();
            BlockPos absolute = h.absolutePos(CELL.north(2));
            player.setPos(absolute.getX() + .5, absolute.getY(), absolute.getZ() + .5);
            for (int tick = 0; tick < 500 && cell.items().getStackInSlot(3).isEmpty(); tick++) {
                advance(h);
                if (cranks < 40 && drive.crank(player)) cranks++;
                NativePowerBlockEntity.serverTick(h.getLevel(), drive.getBlockPos(), drive.getBlockState(), drive);
                NativePowerBlockEntity.serverTick(h.getLevel(), generator.getBlockPos(), generator.getBlockState(), generator);
                cell.processTick();
            }
        }
        int reserves = cell.energyStorage().getEnergyStored() + generator.storedEnergy()
                + 12 * (drive.storedWork() + generator.storedWork());
        h.assertTrue(cranks == 40 && cranks * 4 * 12 == 1_920 + reserves && reserves == 0
                        && cell.temperatureMilliKelvin() == 353_150 && cell.progress() == 0,
                "Forty actual authenticated hand actions cover 720 FE preheat and 1200 FE reaction, including every remaining reserve");
        ItemStack liquor = cell.items().extractItem(3, 1, false);
        ItemStack chlorine = cell.items().extractItem(4, 1, false);
        ItemStack hydrogen = cell.items().extractItem(5, 1, false);
        var wetCl = WetGasBatchPackets.require(chlorine, GasBatchPackets.Species.CHLORINE);
        var wetH = WetGasBatchPackets.require(hydrogen, GasBatchPackets.Species.HYDROGEN);
        List<net.minecraft.network.chat.Component> tooltip = new ArrayList<>();
        org.astratech.material.MaterialTooltips.append(chlorine, tooltip);
        h.assertTrue(tooltip.size() == 2 && tooltip.get(0).getContents()
                        instanceof net.minecraft.network.chat.contents.TranslatableContents title
                        && title.getKey().equals("tooltip.astratech.wet_electrolysis.summary"),
                "Wet gas summary must be compact");
        tooltip.clear();
        org.astratech.material.MaterialTooltips.append(chlorine, tooltip, true);
        h.assertTrue(tooltip.size() == 4 && tooltip.get(0).getContents()
                        instanceof net.minecraft.network.chat.contents.TranslatableContents text
                        && text.getKey().equals("tooltip.astratech.wet_electrolysis.gas"),
                "The player's actual wet product identifies its carrier, carried water and total mass");
        h.assertTrue(ElectrochemistryProcess.read(liquor).totalMicrograms() == 795_356
                        && wetCl.gasMicrograms() == 71_000 && wetH.gasMicrograms() == 2_000
                        && wetCl.waterMicrograms() == 15_822 && wetH.waterMicrograms() == 15_822
                        && source.elementalComposition().equals(ElectrochemistryProcess.read(liquor)
                                .plus(wetCl.ledger()).plus(wetH.ledger()).elementalComposition())
                        && cell.items().getStackInSlot(0).isEmpty(),
                "All actual upstream brine closes against salty alkaline liquor and two independently collected wet-gas outlets");
        return new CellProducts(liquor, chlorine, hydrogen);
    }

    static ItemStack ceramic(GameTestHelper h, ComponentWorkstationBlockEntity factory, Fabrication fabrication,
            Mode press, Mode fire, Mode check, Item greenItem, Item firedItem, Item checkedItem, int liningCount) {
        ItemStack lining = new ItemStack(ModContent.LINING_MIX.get(), liningCount);
        ItemStack formingWater = water(18_000_000_000L * liningCount), checkWater = water(1_000_000_000L);
        fabrication.source = fabrication.source.plus(read(lining).plus(read(formingWater)).plus(read(checkWater)).elementalComposition());
        List<ItemStack> pressed = program(h, factory, fabrication, press, lining, ItemStack.EMPTY, formingWater);
        ItemStack green = take(pressed, greenItem);
        fabrication.retained.addAll(pressed);
        List<ItemStack> fired = program(h, factory, fabrication, fire, green, ItemStack.EMPTY, ItemStack.EMPTY);
        ItemStack firedBody = take(fired, firedItem);
        h.assertTrue(fired.size() == 1 && read(fired.get(0)).equals(read(formingWater)),
                "Actual ceramic firing returns its complete original forming-water lot");
        fabrication.retained.addAll(fired);
        List<ItemStack> checked = program(h, factory, fabrication, check, firedBody, ItemStack.EMPTY, checkWater);
        ItemStack product = take(checked, checkedItem);
        h.assertTrue(checked.size() == 1 && read(checked.get(0)).equals(read(checkWater)),
                "Each independent ceramic check returns its exact original water lot");
        fabrication.retained.addAll(checked);
        return product;
    }

    static List<ItemStack> program(GameTestHelper h, ComponentWorkstationBlockEntity factory, Fabrication fabrication,
            Mode mode, ItemStack solid, ItemStack binder, ItemStack water) {
        MaterialComposition source = solid.is(EngineeringItems.IRON_PLATE.get())
                ? MaterialProfiles.require(solid).times(solid.getCount())
                : read(solid).elementalComposition();
        source = source.plus(readOrEmpty(binder).plus(readOrEmpty(water)).elementalComposition());
        h.assertTrue(factory.selectMode(mode) && factory.items().insertItem(0, solid.copy(), false).isEmpty()
                        && (binder.isEmpty() || factory.items().insertItem(1, binder.copy(), false).isEmpty())
                        && (water.isEmpty() || factory.items().insertItem(2, water.copy(), false).isEmpty()),
                "Load the exact actual next component program: " + mode);
        int energy = mode.ticks * EngineeringComponentProcess.FE_PER_TICK;
        fabrication.fe += energy;
        while (energy > 0) {
            int accepted = factory.energyStorage().receiveEnergy(energy, false);
            h.assertTrue(accepted > 0, "The real factory receives its finite prescribed FE budget");
            energy -= accepted;
        }
        for (int tick = 0; tick <= mode.ticks; tick++) { advance(h); factory.processTick(); }
        List<ItemStack> products = new ArrayList<>();
        MaterialComposition output = MaterialComposition.ZERO;
        for (int slot = 0; slot < 7; slot++) {
            ItemStack stack = factory.items().extractItem(slot, 64, false);
            if (!stack.isEmpty()) { products.add(stack); output = output.plus(read(stack).elementalComposition()); }
        }
        h.assertTrue(factory.progress() == 0 && factory.energyStorage().getEnergyStored() == 0
                        && !products.isEmpty() && source.equals(output),
                "Each actual paid program preserves every input atom and tail: " + mode);
        return products;
    }

    static ItemStack craft(GameTestHelper h, String recipePath, Item resultItem, List<ItemStack> grid) {
        var recipe = h.getLevel().getRecipeManager().byKey(EngineeringComponentMaterials.id(recipePath)).orElseThrow();
        MaterialRecipeAudit.auditRecipe(recipe, h.getLevel().registryAccess());
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var menu = new CraftingMenu(45, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(TABLE)));
            player.containerMenu = menu;
            for (int slot = 0; slot < 9; slot++) menu.getSlot(slot + 1).set(grid.get(slot).copy());
            h.assertTrue(menu.getSlot(0).getItem().is(resultItem), "The loaded crafting manager selects the actual assembly: " + recipePath);
            ItemStack result = menu.getSlot(0).remove(1);
            menu.getSlot(0).onTake(player, result);
            for (int slot = 1; slot <= 9; slot++) h.assertTrue(menu.getSlot(slot).getItem().isEmpty(),
                    "Real crafting consumes every manufactured component once: " + recipePath);
            return result;
        }
    }

    private static void place(GameTestHelper h, ItemStack body) {
        h.setBlock(CELL.below(), Blocks.STONE);
        h.assertTrue(h.getBlockState(CELL).isAir(), "The previous mining step must free the cell site");
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            BlockPos support = h.absolutePos(CELL.below());
            player.setPos(support.getX() + .5, support.getY() + 1, support.getZ() - 2.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body,
                    new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false));
            h.assertTrue(!player.getAbilities().instabuild && context.getClickedPos().equals(h.absolutePos(CELL))
                            && ((BlockItem) body.getItem()).place(context).consumesAction() && body.isEmpty(),
                    "Ordinary survival BlockItem placement consumes the actually crafted electrolyzer");
        }
    }

    private static void nativeBlock(GameTestHelper h, BlockPos pos, Block block) {
        h.assertTrue(h.getBlockState(pos).isAir(), "Keep the upstream machinery intact at " + pos);
        h.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, Direction.DOWN));
    }
    static ItemStack take(List<ItemStack> products, Item item) {
        for (int i = 0; i < products.size(); i++) if (products.get(i).is(item)) return products.remove(i);
        throw new IllegalStateException("Actual manufacturing did not produce " + item);
    }
    static void advance(GameTestHelper h) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
    }
    private static ItemStack water(long mass) { return ImpurityMaterials.create(EngineeringComponentMaterials.water(mass)); }
    private static MaterialLedger read(ItemStack stack) { return EngineeringComponentProcess.read(stack); }
    private static MaterialLedger readOrEmpty(ItemStack stack) { return stack.isEmpty() ? MaterialLedger.EMPTY : read(stack); }
    static final class Fabrication {
        MaterialComposition source = MaterialComposition.ZERO;
        final List<ItemStack> retained = new ArrayList<>();
        int fe;
    }
}
