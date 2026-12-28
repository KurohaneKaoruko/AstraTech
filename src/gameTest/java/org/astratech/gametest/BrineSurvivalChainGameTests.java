package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.MaterialStackData;
import org.astratech.content.electrochemistry.ElectrochemistryMachineBlockEntity;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.brine.BrineSeparation;
import org.astratech.content.electrochemistry.brine.BrineSeparationMaterials;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.engineering.FormingTools;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** One physical chain, including the survival assembly and every upstream and downstream coproduct. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BrineSurvivalChainGameTests {
    private static final BlockPos WORKSTATION = new BlockPos(6, 1, 1);
    private static final BlockPos PURIFIER = new BlockPos(6, 1, 3);
    private static final BlockPos SPRING = new BlockPos(6, 1, 5);
    // The empty template is 7 x 5 x 7; normal placement must stay inside its barrier boundary.
    private static final BlockPos MIX = new BlockPos(4, 1, 1);
    private static final BlockPos TABLE = new BlockPos(2, 1, 1);
    private static final BlockPos CRUSHER = new BlockPos(3, 2, 6);
    private static final String[][] CRUSHER_LAYERS = {
            {"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
            {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"},
            {".....", ".FhF.", ".....", ".....", "....."}
    };
    private static final Logger LOGGER = LoggerFactory.getLogger(BrineSurvivalChainGameTests.class);

    private BrineSurvivalChainGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 620)
    public static void fabricatedVesselAndSurvivalAssemblyPrepareMinedHaliteWithActualSpringDistillate(GameTestHelper h) {
        runPhysicalChain(h, station -> h.succeed());
    }

    /** Reuse the same physical upstream fixture for downstream consumers, after checking its complete ledger. */
    public static void runPhysicalChain(GameTestHelper h,
            java.util.function.Consumer<ElectrochemistryMachineBlockEntity> downstream) {
        ItemStack lining = new ItemStack(ModContent.LINING_MIX.get(), 4);
        ItemStack formingWater = water(72_000_000_000L);
        ItemStack checkWater = water(1_000_000_000L);
        MaterialLedger fabricationSource = read(lining).plus(read(formingWater)).plus(read(checkWater));
        h.setBlock(WORKSTATION.below(), Blocks.STONE);
        h.setBlock(WORKSTATION, EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        ComponentWorkstationBlockEntity workstation = org.astratech.gametest.TestStackData.getBlockEntity(h, WORKSTATION);
        start(h, workstation, Mode.VESSEL_PRESS, lining, formingWater);

        ItemStack crushed;
        MaterialLedger oreSource;
        MaterialLedger oreConstituents;
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            BlockPos orePosition = new BlockPos(0, 1, 5);
            h.setBlock(orePosition, GeologyContent.HALITE_ORE.get());
            List<ItemStack> drops = Block.getDrops(h.getBlockState(orePosition), h.getLevel(), h.absolutePos(orePosition),
                    null, player, new ItemStack(Items.IRON_PICKAXE));
            h.assertTrue(drops.size() == 1 && drops.get(0).is(GeologyContent.HALITE_ORE_ITEM.get()),
                    "The registered halite source supplies its real calibrated ore drop");
            ItemStack ore = drops.get(0);
            oreSource = read(ore);
            oreConstituents = GeologyMaterials.constituents(ore).orElseThrow();
            h.setBlock(orePosition, Blocks.AIR);
            JawCrusherBlockEntity crusher = buildCrusher(h);
            player.setItemInHand(InteractionHand.MAIN_HAND, ore);
            player.setItemInHand(InteractionHand.OFF_HAND, FormingTools.FORMING_CRANK.toStack());
            crusher.insertFromPlayer(player, player.getMainHandItem());
            for (int stroke = 0; stroke < 25; stroke++) crusher.stroke(player);
            h.assertTrue(player.getMainHandItem().isEmpty() && crusher.menuInventory().getStackInSlot(0).isEmpty()
                            && crusher.progress() == 0, "The real assembled crusher consumes its mined ore and completes the hand work");
            crusher.collect(player);
            crushed = player.getMainHandItem().copy();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            h.assertTrue(BrineSeparation.isCrushedHalite(crushed)
                            && unwrap(crushed, BrineSeparationMaterials.CRUSHED_HALITE).equals(oreConstituents),
                    "Actual crushing preserves the entire original salt and gypsum sublots without sorting or substitution");
        }

        h.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
        MineralSpringBlockEntity spring = org.astratech.gametest.TestStackData.getBlockEntity(h, SPRING);
        int initialReserve = spring.remainingMillibuckets();
        ItemStack rawWater = spring.itemHandler().extractItem(0, 1, false);
        var actualDraw = WaterBatchPackets.require(rawWater);
        h.assertTrue(actualDraw.inputMillibuckets() == 1_000 && spring.remainingMillibuckets() == initialReserve - 1_000,
                "One real finite spring draw spends exactly its source volume");
        h.setBlock(PURIFIER.below(), Blocks.STONE);
        h.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        WaterPurificationBlockEntity purifier = org.astratech.gametest.TestStackData.getBlockEntity(h, PURIFIER);
        h.assertTrue(purifier.itemHandler().insertItem(0, rawWater, false).isEmpty(), "Real purifier accepts the provenance-bearing draw");
        for (int left = 400; left > 0;) {
            int accepted = purifier.energyStorage().receiveEnergy(left, false);
            h.assertTrue(accepted > 0, "Purifier receives its actual bounded work budget");
            left -= accepted;
        }

        List<ItemStack> retained = new ArrayList<>();
        ItemStack[] distillate = {ItemStack.EMPTY};
        ElectrochemistryMachineBlockEntity[] mix = {null};
        MaterialComposition[] assemblySource = {MaterialComposition.ZERO};
        MaterialComposition[] stationBody = {MaterialComposition.ZERO};
        int[] phase = {0};
        boolean[] finished = {false};
        h.onEachTick(() -> {
            if (finished[0]) return;
            if (distillate[0].isEmpty() && !purifier.itemHandler().getStackInSlot(1).isEmpty()) {
                h.assertTrue(purifier.progress() == 0 && purifier.inputMillibuckets() == 0
                                && purifier.energyStorage().getEnergyStored() == 0,
                        "Twenty actual purifier work units consume exactly 400 FE and the whole spring draw");
                distillate[0] = purifier.itemHandler().extractItem(1, 64, false);
                for (int slot = 2; slot <= 4; slot++) keep(retained, purifier.itemHandler().extractItem(slot, 64, false));
                h.assertTrue(read(distillate[0]).amountsMicrograms().keySet().stream()
                                .allMatch(lot -> lot.identity().equals(MaterialCatalog.WATER)),
                        "The actual purifier emits pure water; all salt, cake and residual matter are retained");
            }
            if (phase[0] < 3 && !workstation.items().getStackInSlot(3).isEmpty()) {
                List<ItemStack> products = collect(h, workstation);
                if (phase[0] == 0) {
                    h.assertTrue(products.size() == 1 && products.get(0).is(EngineeringComponentContent.GREEN_VESSEL.get()),
                            "Real compaction makes the wet vessel from all four lining batches");
                    start(h, workstation, Mode.VESSEL_FIRE, products.get(0), ItemStack.EMPTY);
                } else if (phase[0] == 1) {
                    ItemStack fired = take(products, EngineeringComponentContent.FIRED_VESSEL.get());
                    h.assertTrue(products.size() == 1 && read(products.get(0)).equals(read(formingWater)),
                            "Real firing returns the full 72 kg forming-water lot alongside the fired vessel");
                    retained.addAll(products);
                    start(h, workstation, Mode.VESSEL_WATER, fired, checkWater);
                } else {
                    ItemStack checked = take(products, EngineeringComponentContent.CERAMIC_VESSEL.get());
                    h.assertTrue(products.size() == 1 && read(products.get(0)).equals(read(checkWater)),
                            "The closed vessel check returns its entire original 1 kg water lot");
                    retained.addAll(products);
                    Assembly assembly = assembleAndPlace(h, checked);
                    mix[0] = assembly.station();
                    assemblySource[0] = assembly.input();
                    stationBody[0] = assembly.body();
                }
                phase[0]++;
            }
            if (phase[0] == 3 && !distillate[0].isEmpty()) {
                var plan = ElectrochemistryProcess.prepareBrine(crushed, distillate[0]);
                h.assertTrue(plan.survivalEquipmentImplemented() && plan.requirements().isEmpty()
                                && plan.workTicks() == 1 && plan.consumedFe() == 0 && plan.generatedFe() == 0,
                        "Only the real ambient preparation contract is survival-available, one bounded tick and no FE");
                h.assertTrue(mix[0].items().insertItem(0, crushed.copy(), false).isEmpty()
                                && mix[0].items().insertItem(1, distillate[0].copy(), false).isEmpty(),
                        "The survival-assembled station receives the actual crusher packet and actual purifier distillate");
                phase[0] = 4;
            }
            if (phase[0] != 4 || mix[0].items().getStackInSlot(3).isEmpty()) return;
            finished[0] = true;
            verifySeparation(h, mix[0], oreConstituents, read(distillate[0]));
            List<MaterialLedger> terminal = new ArrayList<>();
            for (ItemStack stack : retained) terminal.add(read(stack));
            for (int slot = 0; slot < 6; slot++) {
                ItemStack stack = mix[0].items().getStackInSlot(slot);
                if (!stack.isEmpty()) terminal.add(read(stack));
            }
            MaterialComposition source = fabricationSource.plus(oreSource).plus(actualDraw.inputLedger())
                    .elementalComposition().plus(assemblySource[0]);
            MaterialComposition output = stationBody[0];
            for (MaterialLedger ledger : terminal) output = output.plus(ledger.elementalComposition());
            h.assertTrue(source.equals(output) && spring.remainingMillibuckets() == initialReserve - 1_000
                            && workstation.energyStorage().getEnergyStored() == 0 && purifier.energyStorage().getEnergyStored() == 0,
                    "Original engineering inputs, ore and spring water equal the placed station plus every physical product and tail");
            downstream.accept(mix[0]);
        });
    }

    private static void verifySeparation(GameTestHelper h, ElectrochemistryMachineBlockEntity machine,
                                         MaterialLedger sourceOre, MaterialLedger sourceWater) {
        var salt = only(sourceOre, MaterialCatalog.SODIUM_CHLORIDE).partition(234_000);
        var gypsum = only(sourceOre, MaterialCatalog.GYPSUM).partition(58_500);
        var water = sourceWater.partition(666_000);
        ItemStack brine = machine.items().getStackInSlot(3);
        ItemStack cake = machine.items().getStackInSlot(4);
        MaterialLedger brineContents = unwrap(brine, ElectrochemistryMaterials.PREPARED_BRINE);
        h.assertTrue(brineContents.equals(salt.portion().plus(water.portion()))
                        && brineContents.totalMicrograms() == 900_000
                        && only(brineContents, MaterialCatalog.SODIUM_CHLORIDE).totalMicrograms() * 100 == 26 * brineContents.totalMicrograms()
                        && BrineSeparation.isFilterCake(cake)
                        && unwrap(cake, BrineSeparationMaterials.FILTER_CAKE).equals(gypsum.portion()),
                "One real ambient pulse yields exact 26 wt% brine and all 58,500 micrograms of original gypsum in cake");
        h.assertTrue(unwrap(machine.items().getStackInSlot(0), BrineSeparationMaterials.CRUSHED_HALITE)
                                .equals(salt.remainder().plus(gypsum.remainder()))
                        && read(machine.items().getStackInSlot(1)).equals(water.remainder())
                        && machine.items().getStackInSlot(2).isEmpty() && machine.items().getStackInSlot(5).isEmpty()
                        && machine.energyStorage().receiveEnergy(48, false) == 0 && machine.energyStorage().getEnergyStored() == 0,
                "All excess actual salt, gypsum and water remain in their input tails; ambient preparation requires no FE");
    }

    private static Assembly assembleAndPlace(GameTestHelper h, ItemStack vessel) {
        ItemStack plate = new ItemStack(EngineeringItems.IRON_PLATE.get());
        ItemStack wire = new ItemStack(EngineeringItems.COPPER_WIRE.get());
        List<ItemStack> grid = List.of(plate.copy(), wire.copy(), plate.copy(), plate.copy(), vessel.copy(), plate.copy(),
                ItemStack.EMPTY, wire.copy(), ItemStack.EMPTY);
        Recipe<CraftingInput> recipe = recipe(h);
        MaterialRecipeAudit.auditRecipe(recipe, h.getLevel().registryAccess());
        h.assertTrue(recipe.matches(CraftingInput.of(3, 3, grid), h.getLevel()),
                "Loaded survival recipe matches PWP/PVP/ W  with four plates, two wires and the actually checked vessel");
        MaterialComposition fullInput = sumProfiles(grid);
        MaterialComposition chassis = MaterialProfiles.require(plate).times(4).plus(MaterialProfiles.require(wire).times(2));
        h.setBlock(TABLE, Blocks.CRAFTING_TABLE);
        h.setBlock(MIX.below(), Blocks.STONE);
        BlockState previousTarget = h.getBlockState(MIX);
        h.setBlock(MIX, Blocks.AIR);
        h.assertTrue(h.getBlockState(MIX).isAir(), "The survival-placement fixture provides an empty target inside the template");
        MaterialComposition body;
        try (var players = new GameTestPlayers(h)) {
            ServerPlayer player = players.create();
            var menu = new CraftingMenu(37, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(TABLE)));
            player.containerMenu = menu;
            for (int slot = 0; slot < 9; slot++) menu.getSlot(slot + 1).set(grid.get(slot).copy());
            ItemStack preview = menu.getSlot(0).getItem();
            h.assertTrue(preview.is(ElectrochemistryMachineContent.BRINE_PREPARATION_STATION_ITEM.get()) && preview.getCount() == 1,
                    "The real survival crafting result slot exposes exactly one preparation station");
            ItemStack station = menu.getSlot(0).remove(1);
            menu.getSlot(0).onTake(player, station);
            for (int slot = 1; slot <= 9; slot++) h.assertTrue(menu.getSlot(slot).getItem().isEmpty(),
                    "Taking the actual crafting output consumes every plate, wire and manufactured vessel once");
            body = MaterialProfiles.require(station);
            h.assertTrue(body.equals(fullInput) && !MaterialProfiles.isRefiningAllowed(station)
                            && body.equals(new MaterialComposition(Map.of(
                                    "iron", 1_746_000_000_000L, "copper", 252_000_000_000L,
                                    "aluminium", 216_000_000_000L, "silicon", 980_000_000_000L, "oxygen", 1_312_000_000_000L))),
                    "The crafted body contains the independent 4506 kg Fe/Cu/Al/Si/O bill with no lost engineering materials");
            BlockPos support = h.absolutePos(MIX.below());
            player.setPos(support.getX() + 0.5, support.getY() + 1, support.getZ() - 2.5);
            player.setItemInHand(InteractionHand.MAIN_HAND, station);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, station, hit);
            BlockPos target = context.getClickedPos();
            BlockState targetBefore = h.getLevel().getBlockState(target);
            String components = MaterialStackData.describe(station);
            h.assertTrue(target.equals(h.absolutePos(MIX)) && targetBefore.isAir() && context.canPlace(),
                    "The real placement context targets the prepared air cell above the stone support");
            var placement = ((BlockItem) station.getItem()).place(context);
            LOGGER.info("Brine survival placement: result={} target={} fixturePrevious={} before={} after={} remaining={} components={} creative={}",
                    placement, target, previousTarget, targetBefore, h.getLevel().getBlockState(target), station, components,
                    player.getAbilities().instabuild);
            h.assertTrue(placement.consumesAction() && station.isEmpty(),
                    "Normal survival placement consumes the sole actually crafted station: result=" + placement
                            + ", remaining=" + station.getCount() + ", target=" + targetBefore);
        }
        ElectrochemistryMachineBlockEntity station = org.astratech.gametest.TestStackData.getBlockEntity(h, MIX);
        h.assertTrue(station.stage() == ElectrochemistryProcess.Stage.PREPARE_BRINE && !station.quarantined(),
                "Actual block-item placement creates the live preparation machine");
        ElectrochemistryFixtures.filter(h, MIX, Direction.NORTH);
        return new Assembly(station, chassis, body);
    }

    private static void start(GameTestHelper h, ComponentWorkstationBlockEntity machine, Mode mode, ItemStack feed, ItemStack water) {
        h.assertTrue(machine.selectMode(mode) && machine.items().insertItem(0, feed.copy(), false).isEmpty()
                        && (water.isEmpty() || machine.items().insertItem(2, water.copy(), false).isEmpty()),
                "The actual idle engineering machine accepts the next vessel program and its physical feed");
        for (int left = mode.ticks * EngineeringComponentProcess.FE_PER_TICK; left > 0;) {
            int accepted = machine.energyStorage().receiveEnergy(left, false);
            h.assertTrue(accepted > 0, "Vessel fabrication receives only its prescribed work budget");
            left -= accepted;
        }
    }

    private static List<ItemStack> collect(GameTestHelper h, ComponentWorkstationBlockEntity machine) {
        h.assertTrue(machine.progress() == 0 && machine.energyStorage().getEnergyStored() == 0
                        && machine.items().getStackInSlot(0).isEmpty() && machine.items().getStackInSlot(2).isEmpty(),
                "The real vessel program completes with all prescribed inputs and FE spent exactly once");
        List<ItemStack> result = new ArrayList<>();
        for (int slot = 3; slot < 7; slot++) keep(result, machine.items().extractItem(slot, 64, false));
        return result;
    }

    private static ItemStack take(List<ItemStack> products, net.minecraft.world.item.Item item) {
        ItemStack found = products.stream().filter(stack -> stack.is(item)).findFirst().orElseThrow();
        products.remove(found);
        return found;
    }

    private static void keep(List<ItemStack> target, ItemStack stack) { if (!stack.isEmpty()) target.add(stack); }
    private static ItemStack water(long mass) { return ImpurityMaterials.create(EngineeringComponentMaterials.water(mass)); }
    private static MaterialLedger read(ItemStack stack) { return EngineeringComponentProcess.read(stack); }
    private static MaterialLedger unwrap(ItemStack stack, MaterialIdentity identity) {
        return ElectrochemistryProcess.solutionContents(read(stack), identity);
    }
    private static MaterialComposition sumProfiles(List<ItemStack> stacks) {
        MaterialComposition result = MaterialComposition.ZERO;
        for (ItemStack stack : stacks) if (!stack.isEmpty()) result = result.plus(MaterialProfiles.require(stack).times(stack.getCount()));
        return result;
    }
    private static MaterialLedger only(MaterialLedger source, MaterialIdentity identity) {
        Map<MaterialLot, Long> selected = new TreeMap<>(java.util.Comparator.comparing(MaterialLot::stableKey));
        source.amountsMicrograms().forEach((lot, mass) -> { if (lot.identity().equals(identity)) selected.put(lot, mass); });
        return MaterialLedger.of(selected);
    }
    @SuppressWarnings("unchecked")
    private static Recipe<CraftingInput> recipe(GameTestHelper h) {
        return (Recipe<CraftingInput>) h.getLevel().getRecipeManager()
                .byKey(EngineeringComponentMaterials.id("brine_preparation_station")).orElseThrow();
    }
    private record Assembly(ElectrochemistryMachineBlockEntity station, MaterialComposition input, MaterialComposition body) { }

    private static JawCrusherBlockEntity buildCrusher(GameTestHelper h) {
        for (int depth = 0; depth < 5; depth++) for (int right = -2; right <= 2; right++) h.setBlock(local(right, -1, depth), Blocks.COBBLESTONE);
        for (int up = 0; up < CRUSHER_LAYERS.length; up++) for (int row = 0; row < 5; row++) for (int column = 0; column < 5; column++) {
            int right = column - 2;
            h.setBlock(local(right, up, 4 - row), crusherPart(CRUSHER_LAYERS[up][row].charAt(column), right));
        }
        JawCrusherBlockEntity crusher = org.astratech.gametest.TestStackData.getBlockEntity(h, CRUSHER);
        h.assertTrue(crusher.structureInspection().formed(), "The documented physical crusher structure forms");
        return crusher;
    }
    private static BlockPos local(int right, int up, int depth) {
        return CRUSHER.relative(Direction.WEST, right).above(up).relative(Direction.NORTH, depth);
    }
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
