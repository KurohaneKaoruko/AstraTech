package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.electrochemistry.ControlledAbsorptionProcess;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.standardization.ProcessScaleBlock;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class ProcessScaleGameTests {
    private static final BlockPos POS = new BlockPos(4, 2, 4);

    private static ProcessScaleEntity scale(GameTestHelper h, BlockPos pos, int clicks) {
        h.setBlock(pos.below(), Blocks.STONE);
        h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.EAST));
        h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        ProcessScaleEntity machine = org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
        if (clicks > 0) try (var players = new GameTestPlayers(h)) {
            var operator = players.create();
            operator.setPos(machine.getBlockPos().getCenter().add(0, 0, -2));
            BlockPos head = machine.getBlockPos().above();
            var hit = new BlockHitResult(head.getCenter(), Direction.NORTH, head, false);
            for (int i = 0; i < clicks; i++) h.getLevel().getBlockState(head).use(
                    h.getLevel(), operator, InteractionHand.MAIN_HAND, hit);
        }
        return machine;
    }

    private static IItemHandler port(GameTestHelper h, BlockPos pos, Direction side) {
        return org.astratech.gametest.TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(pos), side);
    }

    private static void advance(GameTestHelper h, int ticks) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + ticks);
    }

    private static ItemStack water(long amount) {
        return ImpurityMaterials.create(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.WATER, amount));
    }

    private static void load(GameTestHelper h, IItemHandler handler, ItemStack item) {
        ItemStack before = handler.getStackInSlot(0);
        h.assertTrue(!item.isEmpty() && handler.insertItem(0, item.copy(), true).isEmpty()
                && ItemStack.matches(before, handler.getStackInSlot(0)) && handler.insertItem(0, item, false).isEmpty(),
                "One measured feed must enter without spending it in preview");
    }

    @GameTest(template = "empty", batch = "metering")
    public static void calibratedCraftingAndHonestProfiles(GameTestHelper h) {
        var plate = EngineeringItems.IRON_PLATE.toStack();
        var wire = EngineeringItems.COPPER_WIRE.toStack();
        var base = CraftingInput.of(3, 3, List.of(plate,plate,plate,ItemStack.EMPTY,EngineeringItems.IRON_ROD.toStack(),ItemStack.EMPTY,
                wire,EngineeringItems.COPPER_PLATE.toStack(),wire));
        var head = CraftingInput.of(3, 2, List.of(new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.COPPER_INGOT), new ItemStack(Items.COPPER_INGOT), wire,
                EngineeringComponentContent.GLASS_BLANK.toStack()));
        for (var input : List.of(base, head)) {
            var recipe = h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel()).orElseThrow();
            var result = recipe.assemble(input, h.getLevel().registryAccess());
            var block = input == base ? MaterialBlocks.PROCESS_SCALE : MaterialBlocks.PORTIONING_UNIT;
            long mass = java.util.stream.IntStream.range(0, input.getContainerSize()).mapToObj(input::getItem)
                    .filter(s -> !s.isEmpty()).mapToLong(s -> MaterialProfiles.require(s).totalMicrograms()).sum();
            h.assertTrue(result.is(block.get().asItem()) && result.getCount() == 1 && !MaterialProfiles.isRefiningAllowed(result)
                    && MaterialProfiles.require(result).totalMicrograms() == mass, "Assembly yields one non-refinable part with the exact bill");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "metering_outlets_clock")
    public static void twoOutletsInterlockAndPreserveEveryMicrogram(GameTestHelper h) {
        var machine = scale(h, POS, 0);
        h.setBlock(POS.west(), NativePowerContent.NATIVE_SHAFT.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        h.setBlock(POS.west(2), NativePowerContent.ELECTRIC_MOTOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        NativePowerBlockEntity motor = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.west(2));
        motor.energyStorage(Direction.WEST).receiveEnergy(100, false);
        var input = port(h, POS, Direction.NORTH);
        var bottom = port(h, POS, Direction.DOWN);
        var feed = water(3_332_713L);
        var raw = ThermalWaterPackets.createWarmWater(ImpurityMaterials.requireContents(water(1_500_000)));
        h.assertTrue(!input.insertItem(0, raw, false).isEmpty() && !input.insertItem(0, new ItemStack(Items.CALCITE), false).isEmpty()
                && !bottom.insertItem(0, feed, false).isEmpty(), "Do not strip heat, convert solids or use an output as input");
        load(h, input, feed);
        h.setBlock(POS.above(), Blocks.AIR);
        h.assertTrue(NativePowerNetwork.offer(motor, 4, false).accepted() == 0 && machine.signal() == 0, "Missing head stops both drive and relay");
        h.setBlock(POS.above(), MaterialBlocks.PORTIONING_UNIT.get());
        h.assertTrue(machine.signal() == 15 && NativePowerNetwork.offer(motor, 4, true).accepted() == 1
                && motor.storedEnergy() == 100 && bottom.extractItem(1, 1, true).isEmpty(), "Preview is free and inert");
        MaterialLedger output = MaterialLedger.EMPTY;
        for (int cycle = 0; cycle < 2; cycle++) {
            h.assertTrue(NativePowerNetwork.offer(motor, 4, false).accepted() == 1 && machine.signal() == 0,
                    "Exactly one real shaft stroke fills both outlets");
            ItemStack solvent = bottom.extractItem(1, 1, false);
            advance(h, 4);
            h.assertTrue(bottom.getStackInSlot(2).isEmpty() && bottom.extractItem(2, 1, false).isEmpty()
                    && !input.extractItem(2, 1, true).isEmpty() && NativePowerNetwork.offer(motor, 4, false).accepted() == 0
                    && motor.storedEnergy() == 80 - 20 * cycle, "Blocked coolant stops both outlets and preserves motor energy");
            ItemStack coolant = input.extractItem(2, 1, false);
            var brine = ElectrochemistryProcess.prepareBrine(ImpurityMaterials.create(ElectrochemistryMaterials.compoundLedger(
                    MaterialCatalog.SODIUM_CHLORIDE, 234_000)), water(666_000)).products().get(0);
            var cell = ElectrochemistryProcess.electrolyze(brine, 353_150).products();
            var absorber = ControlledAbsorptionProcess.synthesizeAndAbsorb(cell.get(2), cell.get(1), solvent, coolant);
            h.assertTrue(absorber.remainders().stream().allMatch(ItemStack::isEmpty)
                    && ThermalWaterPackets.ledger(absorber.products().get(1)).equals(ImpurityMaterials.requireContents(coolant)),
                    "Unmodified metered packets must fit the real absorber program exactly");
            output = output.plus(ImpurityMaterials.requireContents(solvent)).plus(ImpurityMaterials.requireContents(coolant));
        }
        MaterialLedger rest = ImpurityMaterials.requireContents(input.getStackInSlot(0));
        h.assertTrue(machine.signal() == 3 && rest.totalMicrograms() == 1 && output.plus(rest).elementalComposition()
                .equals(ImpurityMaterials.requireContents(feed).elementalComposition()), "A one-microgram tail survives two full cycles");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "metering_relay", timeoutTicks = 95)
    public static void comparatorDrivesRealBufferRelayAndRestartsAfterBothOutletsClear(GameTestHelper h) {
        var machine = scale(h, POS, 0);
        h.setBlock(POS.west(), NativePowerContent.ELECTRIC_MOTOR.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        h.setBlock(POS.west(2), NativePowerContent.POWER_BUFFER.get().defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        NativePowerBlockEntity buffer = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.west(2));
        NativePowerBlockEntity motor = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.west());
        try (var players = new GameTestPlayers(h)) {
            var operator = players.create();
            operator.setPos(buffer.getBlockPos().getCenter().add(0, 0, -2));
            operator.setShiftKeyDown(true);
            h.assertTrue(buffer.toggleRedstoneRelay(operator), "Enable relay from the buffer face");
        }
        h.setBlock(POS.south().below(), Blocks.STONE);
        h.setBlock(POS.south(), Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.NORTH));
        for (var pos : List.of(POS.south(2), POS.south(2).west(), POS.south(2).west(2), POS.south().west(2))) {
            h.setBlock(pos.below(), Blocks.STONE);
            h.setBlock(pos, Blocks.REDSTONE_WIRE);
        }
        var bins = machine.items(null);
        ComparatorBlockEntity comparator = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.south());
        buffer.energyStorage(Direction.WEST).receiveEnergy(20, false);
        load(h, bins, water(1_000_000));
        h.runAfterDelay(8, () -> {
            h.assertTrue(comparator.getOutputSignal() == 3 && !buffer.relayAllowsOutput() && buffer.storedEnergy() == 20,
                    "Partial fill remains below the physical relay threshold");
            load(h, bins, water(2_332_712));
        });
        h.runAfterDelay(24, () -> {
            h.assertTrue(buffer.storedEnergy() == 0 && motor.storedEnergy() == 0 && !buffer.relayAllowsOutput()
                    && comparator.getOutputSignal() == 0 && !bins.extractItem(1, 1, false).isEmpty(),
                    "Comparator, wire and real buffer must pay and then stop after one complete stroke");
            buffer.energyStorage(Direction.WEST).receiveEnergy(20, false);
        });
        h.runAfterDelay(34, () -> h.assertTrue(buffer.storedEnergy() == 20 && !bins.extractItem(2,1,false).isEmpty(),
                "The second outlet alone must hold the relay open"));
        h.runAfterDelay(52, () -> {
            h.assertTrue(buffer.storedEnergy() == 0 && motor.storedEnergy() == 0 && bins.getStackInSlot(0).isEmpty()
                    && !bins.getStackInSlot(1).isEmpty() && !bins.getStackInSlot(2).isEmpty(), "Clearing coolant restarts one stroke");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "metering_removal_clock")
    public static void savedStrokeAndUnknownDataSurviveRemoval(GameTestHelper h) {
        var scale = scale(h, POS, 0);
        var old = port(h, POS, null);
        load(h, old, water(4_000_000));
        h.assertTrue(scale.receiveWork(1, Direction.WEST, false) == 1, "First stroke");
        var access = h.getLevel().registryAccess();
        var saved = scale.saveWithoutMetadata();
        scale.loadCustomOnly(saved, access);
        var live = port(h, POS, null);
        h.assertTrue(old.extractItem(1, 1, false).isEmpty() && !live.extractItem(1, 1, false).isEmpty()
                && !live.extractItem(2, 1, false).isEmpty() && scale.receiveWork(1, Direction.WEST, false) == 0,
                "Reload expires old leases and preserves the stroke clock even after collection");
        advance(h, 4);
        h.assertTrue(scale.receiveWork(1, Direction.WEST, false) == 1, "Second paid stroke");
        var contents = scale.saveWithoutMetadata().getCompound("ProcessScale");
        BlockPos absolute = scale.getBlockPos();
        h.getLevel().destroyBlock(absolute, true);
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(absolute).inflate(0.6));
        h.assertTrue(drops.size() == 1 && live.extractItem(2, 1, false).isEmpty(), "One dropped body exclusively owns both outputs");
        var body = drops.get(0).getItem().copy();
        drops.get(0).discard();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(absolute.getCenter().add(0, 0, -2));
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(absolute.below().getCenter().add(0, .5, 0), Direction.UP, absolute.below(), false);
            h.assertTrue(body.getMaxStackSize() == 1 && ((BlockItem)body.getItem()).place(new BlockPlaceContext(player,
                    InteractionHand.MAIN_HAND, body, hit)).consumesAction() && body.isEmpty(), "Survival placement consumes the saved body");
        }
        ProcessScaleEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(h, POS);
        h.assertTrue(restored.operational() && restored.saveWithoutMetadata().getCompound("ProcessScale").equals(contents),
                "All slots and clock restored together");
        var malformed = restored.saveWithoutMetadata();
        malformed.getCompound("ProcessScale").putInt("Version", 99);
        restored.loadCustomOnly(malformed, access);
        h.assertTrue(!restored.operational() && restored.saveWithoutMetadata().getCompound("ProcessScale")
                .equals(malformed.getCompound("ProcessScale")), "Unknown payloads stay sealed byte-for-byte");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "metering")
    public static void separateRoundingTailsStayWithTheFeed(GameTestHelper h) {
        var machine = scale(h, POS, 1);
        var bins = machine.items(null);
        var left = water(333_001L);
        var right = water(333_011L);
        load(h, bins, left);
        load(h, bins, right);
        var combined = ImpurityMaterials.requireContents(left).plus(ImpurityMaterials.requireContents(right));
        h.assertTrue(machine.signal() == 15 && machine.receiveWork(1, Direction.WEST, false) == 1, "One valid brine dose");
        var dose = bins.extractItem(1, 1, false);
        var saltScale = scale(h, POS.north(), 4);
        var salt = ImpurityMaterials.create(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_001));
        load(h, saltScale.items(null), salt);
        h.assertTrue(saltScale.receiveWork(1, Direction.WEST, false) == 1, "Weigh pure salt");
        var brine = ElectrochemistryProcess.prepareBrine(saltScale.items(null).extractItem(1,1,false), dose);
        var products = ElectrochemistryProcess.electrolyze(brine.products().get(0), 353_150).products();
        var tail = ImpurityMaterials.requireContents(bins.getStackInSlot(0));
        h.assertTrue(tail.totalMicrograms() == 12 && combined.elementalComposition().equals(tail.plus(
                ImpurityMaterials.requireContents(dose)).elementalComposition()) && products.size() == 3
                && ImpurityMaterials.requireContents(saltScale.items(null).getStackInSlot(0)).totalMicrograms() == 1,
                "Both measured feeds must run in the real cell without discarding either rounding tail");
        var acid = ControlledAbsorptionProcess.synthesizeAndAbsorb(products.get(2), products.get(1), water(166_356), water(1_500_000));
        var solid = scale(h, POS.south(), 5);
        load(h, solid.items(null), new ItemStack(Items.CALCITE));
        h.assertTrue(solid.receiveWork(1, Direction.WEST, false) == 1 && ElectrochemistryProcess.acidDigestCalcite(
                acid.products().get(0), solid.items(null).extractItem(1,1,false)).remainders().stream().allMatch(ItemStack::isEmpty),
                "A metered vanilla calcite batch must fit the next reactor");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "metering_component_clock")
    public static void invalidDoseCannotSpendWorkAndOversizedFlowReturnsEveryLot(GameTestHelper h) {
        var machine = scale(h, POS, 6);
        var bins = machine.items(null);
        var fragment = water(6_000_000L);
        var incompatible = ImpurityMaterials.create(ImpurityMaterials.requireContents(fragment).times(3));
        h.assertTrue(ItemStack.matches(incompatible, bins.insertItem(0, incompatible, false)) && machine.signal() == 0
                && machine.receiveWork(1, Direction.WEST, false) == 0 && bins.getStackInSlot(0).isEmpty(),
                "Three rounded lots have the right mass but the wrong vector for an anode");
        load(h, bins, water(18_000_000L));
        h.assertTrue(machine.receiveWork(1, Direction.WEST, false) == 1 && EngineeringComponentProcess.prepare(Mode.CARBON_PRESS,
                new ItemStack(Items.CHARCOAL), EngineeringComponentContent.SUGAR_BINDER.toStack(), bins.extractItem(1,1,false),
                h.getLevel().registryAccess()) != null, "Only the qualified dose feeds the anode press");
        var old = EngineeringComponentProcess.prepare(Mode.DIAPHRAGM_FIRE, EngineeringComponentContent.GREEN_DIAPHRAGM.toStack(),
                ItemStack.EMPTY, ItemStack.EMPTY, h.getLevel().registryAccess());
        h.assertTrue(ItemStack.matches(water(18_000_000_000L), old.products().get(1)), "Plain saved compacts keep their established water");
        var supply = ImpurityMaterials.create(ImpurityMaterials.requireContents(water(997_211_790)).plus(
                ImpurityMaterials.requireContents(water(102_788_213))));
        h.setBlock(POS.east(), EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        ComponentWorkstationBlockEntity station = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.east());
        var result = program(h, station, Mode.DIAPHRAGM_FLOW, old.products().get(0), supply);
        h.assertTrue(result.is(EngineeringComponentContent.CERAMIC_DIAPHRAGM.get()) && ItemStack.matches(supply,
                station.items().extractItem(4,1,false)), "An oversized flow sample returns unchanged through save/load");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "metering")
    public static void solventOnlyLeavesCoolingSeparateAndPreservesTheOtherWaterLots(GameTestHelper h) {
        var salt = ImpurityMaterials.create(ElectrochemistryMaterials.compoundLedger(MaterialCatalog.SODIUM_CHLORIDE, 234_000L));
        var brine = ElectrochemistryProcess.prepareBrine(salt, water(666_000L)).products().get(0);
        var gases = ElectrochemistryProcess.electrolyze(brine, 353_150).products();
        var machine = scale(h, POS, 10);
        var bins = machine.items(null);
        var first = water(166_355L);
        var second = water(2L);
        load(h, bins, first);
        h.assertTrue(machine.signal() == 3 && machine.receiveWork(1, Direction.WEST, false) == 0,
                "One missing microgram must not spend a stroke");
        load(h, bins, second);
        var original = ElectrochemistryProcess.read(first).plus(ElectrochemistryProcess.read(second));
        var split = original.partition(166_356L);
        var warm = ThermalWaterPackets.createWarmWater(ElectrochemistryProcess.read(water(1_500_000L)));
        h.assertTrue(!bins.isItemValid(0, warm) && machine.receiveWork(1, Direction.WEST, true) == 1
                        && bins.getStackInSlot(1).isEmpty() && machine.receiveWork(1, Direction.WEST, false) == 1,
                "Only ordinary solvent belongs in this line, with one stroke after preview");
        var access = h.getLevel().registryAccess();
        machine.loadCustomOnly(machine.saveWithoutMetadata(), access);
        var live = machine.items(null);
        var dose = machine.items(Direction.DOWN).extractItem(1, 1, false);
        h.assertTrue(bins.extractItem(1, 1, false).isEmpty() && live.getStackInSlot(2).isEmpty()
                        && ElectrochemistryProcess.read(dose).equals(split.portion())
                        && ElectrochemistryProcess.read(live.getStackInSlot(0)).equals(split.remainder())
                        && split.remainder().totalMicrograms() == 1L && machine.signal() == 3,
                "Reload must retain both original water cuts with no second coolant dose");
        var coolant = water(1_500_000L);
        var plan = ControlledAbsorptionProcess.synthesizeAndAbsorb(gases.get(2), gases.get(1), dose, coolant);
        h.assertTrue(ElectrochemistryProcess.read(plan.products().get(0)).totalMicrograms() == 271_000L
                        && ThermalWaterPackets.ledger(plan.products().get(1)).equals(ElectrochemistryProcess.read(coolant)),
                "Metered solvent and independently supplied cooling water stay on separate lines");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "silicon_metering", timeoutTicks = 890)
    public static void lastQuartzCarbonAndAshFeedOneMoreRealFurnaceBatch(GameTestHelper h) {
        var furnace = SiliconReductionGameTests.build(h, Direction.NORTH);
        var quartz = scale(h, new BlockPos(1, 2, 1), 11);
        var carbon = scale(h, new BlockPos(5, 2, 1), 12);
        var oreTail = ImpurityMaterials.create(SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 230_000_000_000L));
        var input = ElectrochemistryProcess.read(oreTail).plus(ElectrochemistryProcess.read(new ItemStack(Items.CHARCOAL)));
        var port = furnace.items();
        load(h, port, oreTail);
        h.assertTrue(port.insertItem(1, new ItemStack(Items.CHARCOAL), false).isEmpty(), "Third ore pass");
        for (int i = 0; i < 50; i++) h.assertTrue(furnace.energyStorage().receiveEnergy(512, false) == 512, "Two charges");
        var kept = new java.util.ArrayList<MaterialLedger>();
        h.startSequence().thenExecuteAfter(412, () -> {
            h.assertTrue(furnace.energyStorage().getEnergyStored() == 12_800 && furnace.progress() == 0, "First charge paid");
            kept.add(ElectrochemistryProcess.read(port.extractItem(2, 1, false)));
            kept.add(ElectrochemistryProcess.read(port.extractItem(3, 1, false)));
            var silica = port.extractItem(4, 1, false);
            var unused = port.extractItem(5, 1, false);
            var ash = port.extractItem(6, 1, false);
            var q = quartz.items(null);
            var c = carbon.items(null);
            h.assertTrue(ElectrochemistryProcess.read(silica).totalMicrograms() == 20_000_000L
                            && ElectrochemistryProcess.read(unused).totalMicrograms() == 286_008_000_000L
                            && ElectrochemistryProcess.read(ash).totalMicrograms() == 30_000_000_000L
                            && !c.isItemValid(0, new ItemStack(Items.CHARCOAL)) && !q.isItemValid(0, unused),
                    "Only the actual quartz and pure carbon fractions may enter their respective scales");
            load(h, q, silica);
            h.assertTrue(quartz.signal() == 3 && quartz.receiveWork(1, Direction.WEST, false) == 0, "20 g is short");
            load(h, q, ash);
            load(h, c, unused);
            h.assertTrue(quartz.receiveWork(1, Direction.WEST, false) == 1 && carbon.receiveWork(1, Direction.WEST, false) == 1,
                    "Measure both inputs without rewriting the ash or quartz lots");
            var qDose = q.extractItem(1, 1, false);
            var cDose = c.extractItem(1, 1, false);
            var qTail = ElectrochemistryProcess.read(q.getStackInSlot(0));
            var cTail = ElectrochemistryProcess.read(c.getStackInSlot(0));
            h.assertTrue(qTail.totalMicrograms() == 29_960_000_000L && cTail.totalMicrograms() == 285_984_000_000L
                            && ElectrochemistryProcess.read(qDose).totalMicrograms() == 60_000_000L
                            && ElectrochemistryProcess.read(cDose).totalMicrograms() == 24_000_000L
                            && q.getStackInSlot(2).isEmpty() && c.getStackInSlot(2).isEmpty(), "Exact complementary scale balances");
            kept.add(qTail);
            kept.add(cTail);
            load(h, port, qDose);
            h.assertTrue(port.insertItem(1, cDose, false).isEmpty(), "Measured carbon must enter the right slot");
        }).thenExecuteAfter(412, () -> {
            var silicon = ElectrochemistryProcess.read(port.extractItem(2, 1, false));
            var co = ElectrochemistryProcess.read(port.extractItem(3, 1, false));
            var total = kept.stream().reduce(silicon.plus(co), MaterialLedger::plus);
            h.assertTrue(silicon.equals(SiliconReductionProcess.ledger(MaterialDefinitions.pureElement("silicon"), 28_000_000L))
                            && co.equals(SiliconReductionProcess.ledger(SiliconContent.CARBON_MONOXIDE, 56_000_000L))
                            && input.elementalComposition().equals(total.elementalComposition()) && furnace.energyStorage().getEnergyStored() == 0,
                    "The entire ash and residual feed must close through another paid batch");
            for (int i = 0; i < port.getSlots(); i++) h.assertTrue(port.getStackInSlot(i).isEmpty(), "Unexpected residual slot " + i);
            System.out.println("METERED_SILICON_PASS quartz_g=60 carbon_g=24 Si_g=28 CO_g=56 quartz_tail_g=29960 carbon_tail_g=285984 FE=12800");
        }).thenSucceed();
    }

    @GameTest(template = "empty", batch = "metering")
    public static void complementaryQuartzLotsMustWorkWithoutRepackingOrLosingTheirKeys(GameTestHelper h) {
        var machine = scale(h, POS, 11);
        var bins = machine.items(null);
        var first = SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 20_000_000L);
        var second = SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 40_000_000L);
        var offRatio = ImpurityMaterials.create(first.times(3));
        h.assertTrue(ItemStack.matches(offRatio, bins.insertItem(0, offRatio, false)) && machine.signal() == 0,
                "Three equal rounding tails must not pass as one stoichiometric charge");
        load(h, bins, ImpurityMaterials.create(first));
        load(h, bins, ImpurityMaterials.create(second));
        h.assertTrue(machine.receiveWork(1, Direction.WEST, false) == 1, "Two complementary lots should be usable together");
        var access = h.getLevel().registryAccess();
        machine.loadCustomOnly(machine.saveWithoutMetadata(), access);
        var charge = machine.items(null).extractItem(1, 1, false);
        var carbon = ImpurityMaterials.create(SiliconReductionProcess.ledger(MaterialDefinitions.pureElement("carbon"), 24_000_000L));
        h.assertTrue(ElectrochemistryProcess.read(charge).equals(first.plus(second))
                        && SiliconReductionProcess.prepare(charge, carbon) != null,
                "An exact 60 g portion from distinct quartz lots must reach the furnace unchanged");
        var offFormula = first.plus(SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 10_000_000L).times(4));
        h.assertTrue(!SiliconReductionProcess.accepts(0, ImpurityMaterials.create(first.plus(second).times(2)))
                        && !SiliconReductionProcess.accepts(0, ImpurityMaterials.create(offFormula))
                        && !SiliconReductionProcess.accepts(0, ImpurityMaterials.create(first.plus(ElectrochemistryProcess.read(water(40_000_000L))))),
                "Mixed species, off-ratio lots and multi-dose allocations are not a measured furnace charge");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "metering_boiler_clock")
    public static void realBoilerBurnsOneMeteredCharge(GameTestHelper h) {
        var waterScale = scale(h, POS, 2);
        var fuelScale = scale(h, POS.north(), 3);
        var waterPort = waterScale.items(null);
        var fuelPort = fuelScale.items(null);
        load(h, waterPort, water(10_000_000));
        load(h, fuelPort, new ItemStack(Items.CHARCOAL));
        h.assertTrue(waterScale.receiveWork(1,Direction.WEST,false) == 1 && fuelScale.receiveWork(1,Direction.WEST,false) == 1,
                "Both calibrated stops produce a single charge");
        h.setBlock(POS.south(), LowPressureSteamEngineContent.ENGINE.get());
        SteamEngineBlockEntity boiler = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.south());
        var water = waterPort.extractItem(1, 1, false);
        load(h, boiler.items(), fuelPort.extractItem(1, 1, false));
        h.assertTrue(boiler.items().insertItem(1, water, false).isEmpty(), "Metered boiler water accepted");
        for (int i = 0; i < 20; i++) { advance(h, 1); boiler.processTick(); }
        h.assertTrue(boiler.storedWork() == 4 && boiler.internalWaterLedger().equals(ImpurityMaterials.requireContents(water))
                && boiler.items().getStackInSlot(0).isEmpty() && boiler.items().getStackInSlot(1).isEmpty()
                && ImpurityMaterials.requireContents(fuelPort.getStackInSlot(0)).totalMicrograms() == 407_997_824_000L
                && ImpurityMaterials.requireContents(waterPort.getStackInSlot(0)).totalMicrograms() == 2_800_000L,
                "Fuel, steam and both retained balances fit one complete charge");
        h.succeed();
    }

    private static ItemStack purify(GameTestHelper h, MineralSpringBlockEntity spring, WaterPurificationBlockEntity purifier) {
        var sample = spring.itemHandler().extractItem(0, 1, false);
        var raw = WaterBatchPackets.require(sample).inputLedger();
        load(h, purifier.itemHandler(), sample);
        for (int i = 0; i < 20; i++) {
            advance(h, 4);
            h.assertTrue(purifier.energyStorage().receiveEnergy(20, false) == 20, "Pay 20 FE per real purification step");
            WaterPurificationBlockEntity.serverTick(h.getLevel(), purifier.getBlockPos(), purifier.getBlockState(), purifier);
        }
        var water = purifier.itemHandler().extractItem(1, 1, false);
        var products = ImpurityMaterials.requireContents(water);
        for (int slot = 2; slot <= 4; slot++) products = products.plus(ImpurityMaterials.requireContents(purifier.itemHandler().extractItem(slot,1,false)));
        h.assertTrue(raw.elementalComposition().equals(products.elementalComposition()) && purifier.energyStorage().getEnergyStored() == 0,
                "Distillate, salt, cake and water remainder close against the actual spring sample");
        return water;
    }

    private static ItemStack program(GameTestHelper h, ComponentWorkstationBlockEntity station, Mode mode, ItemStack dry, ItemStack water) {
        h.assertTrue(station.selectMode(mode), "Select " + mode);
        load(h, station.items(), dry);
        if (!water.isEmpty()) h.assertTrue(station.items().insertItem(2, water, false).isEmpty(), "Accept sampled processing water");
        for (int tick = 0; tick < mode.ticks; tick++) {
            advance(h, 1);
            h.assertTrue(station.energyStorage().receiveEnergy(16, false) == 16, "Supply one paid step");
            station.processTick();
            h.assertTrue(station.progress() == tick + 1 && station.energyStorage().getEnergyStored() == 0,
                    mode + " must pay every step, got " + station.result());
        }
        advance(h, 1);
        station.processTick();
        var access = h.getLevel().registryAccess();
        station.loadCustomOnly(station.saveWithoutMetadata(), access);
        h.assertTrue(!station.quarantined(), "New and legacy component outputs must reload");
        return station.items().extractItem(3, 1, false);
    }

    @GameTest(template = "empty", batch = "metering_bulk", timeoutTicks = 200)
    public static void twoFiniteSpringsSupplyOneVesselThroughFiringAndFlowCheck(GameTestHelper h) {
        var scale = scale(h, POS, 9);
        h.setBlock(POS.west(), WaterPurificationContent.MINERAL_SPRING.get());
        h.setBlock(POS.west(2), WaterPurificationContent.MINERAL_SPRING.get());
        h.setBlock(POS.north(), MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
        h.setBlock(POS.south(), EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        MineralSpringBlockEntity first = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.west());
        MineralSpringBlockEntity second = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.west(2));
        WaterPurificationBlockEntity purifier = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.north());
        ComponentWorkstationBlockEntity station = org.astratech.gametest.TestStackData.getBlockEntity(h, POS.south());
        MaterialLedger supplied = MaterialLedger.EMPTY;
        for (int i = 0; i < 73; i++) {
            ItemStack water = purify(h, i < 64 ? first : second, purifier);
            supplied = supplied.plus(ImpurityMaterials.requireContents(water));
            load(h, scale.items(null), water);
            h.assertTrue(scale.signal() == (i == 72 ? 15 : 3), "Actual filling threshold after " + (i + 1) + " batches");
        }
        h.assertTrue(first.remainingMillibuckets() == 0 && second.remainingMillibuckets() == 55_000
                && scale.receiveWork(1, Direction.WEST, false) == 1, "Exactly 73 finite draws supply a 72 kg charge");
        var forming = scale.items(null).extractItem(1, 1, false);
        var tail = ImpurityMaterials.requireContents(scale.items(null).getStackInSlot(0));
        h.assertTrue(tail.totalMicrograms() == 796_460_670L && tail.plus(ImpurityMaterials.requireContents(forming))
                .elementalComposition().equals(supplied.elementalComposition()), "Retain the complete sampled tail");
        var green = program(h, station, Mode.VESSEL_PRESS, new ItemStack(ModContent.LINING_MIX.get(), 4), forming);
        h.assertTrue(green.is(EngineeringComponentContent.GREEN_VESSEL.get()) && MaterialStackData.hasCustomData(green),
                "A sampled water lot must travel with the green vessel");
        var altered = green.copy();
        MaterialStackData.setCustomData(altered, new net.minecraft.nbt.CompoundTag());
        h.assertTrue(!EngineeringComponentProcess.accepts(0, altered), "Reject a damaged forming-water envelope");
        var fired = program(h, station, Mode.VESSEL_FIRE, green, ItemStack.EMPTY);
        var recovered = station.items().extractItem(4, 1, false);
        h.assertTrue(ItemStack.matches(forming, recovered), "All 72 kg return as the exact sampled forming batch");
        var flow = scale(h, POS.east(), 7);
        load(h, flow.items(null), recovered);
        h.assertTrue(flow.receiveWork(1, Direction.WEST, false) == 1, "Draw test water from the fired batch");
        var check = flow.items(null).extractItem(1, 1, false);
        var finished = program(h, station, Mode.VESSEL_WATER, fired, check);
        h.assertTrue(finished.is(EngineeringComponentContent.CERAMIC_VESSEL.get()) && ItemStack.matches(check, station.items().extractItem(4,1,false))
                && ImpurityMaterials.requireContents(flow.items(null).getStackInSlot(0)).totalMicrograms() == 71_000_000_000L,
                "Flow check yields a usable vessel, returns the same kilogram and leaves 71 kg available");
        h.succeed();
    }
}
