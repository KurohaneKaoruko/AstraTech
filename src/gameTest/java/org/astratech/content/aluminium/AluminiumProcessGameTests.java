package org.astratech.content.aluminium;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.ceramics.CeramicsContent;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electricgrid.ElectricGridContent;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterialItem;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class AluminiumProcessGameTests {
    private static final long G = AluminiumProcess.G;
    private static final BlockPos POS = new BlockPos(3, 2, 3);

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
    private static ItemStack packet(MaterialLedger value) { return ImpurityMaterials.create(value); }
    private static MaterialLedger amount(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }
    private static MaterialLedger amount(String phase, long mass) { return amount(MineralDeposits.phase(phase), mass); }
    private static void next(GameTestHelper h) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1);
    }
    private static void restoreTime(GameTestHelper h, long time) {
        ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time);
    }
    private static MaterialComposition composition(List<ItemStack> stacks) {
        var total = MaterialComposition.ZERO;
        for (var stack : stacks) if (!stack.isEmpty()) {
            total = total.plus(MaterialStackData.hasCustomData(stack)
                    ? AluminiumProcess.read(stack).elementalComposition()
                    : MaterialProfiles.require(stack).times(stack.getCount()));
        }
        return total;
    }
    private static MaterialLedger ledger(List<ItemStack> stacks) {
        var value = MaterialLedger.EMPTY;
        for (var stack : stacks) if (!stack.isEmpty()) value = value.plus(AluminiumProcess.read(stack));
        return value;
    }
    private static ItemStack batch(List<ItemStack> products, MaterialIdentity identity) {
        return products.stream().filter(stack -> {
            var value = ImpurityMaterials.contents(stack).orElse(MaterialLedger.EMPTY);
            return !value.amountsMicrograms().isEmpty()
                    && value.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity));
        }).findFirst().orElseThrow();
    }
    private static List<ItemStack> drain(IItemHandler items, int first) {
        var result = new ArrayList<ItemStack>();
        for (int slot = first; slot < items.getSlots(); slot++) {
            var stack = items.extractItem(slot, 64, false);
            if (!stack.isEmpty()) result.add(stack);
        }
        return result;
    }
    private static void rejects(GameTestHelper h, Runnable call, String message) {
        boolean rejected = false;
        try { call.run(); } catch (IllegalArgumentException | ArithmeticException expected) { rejected = true; }
        h.assertTrue(rejected, message);
    }
    private static void sameStacks(GameTestHelper h, List<ItemStack> a, List<ItemStack> b, String message) {
        h.assertTrue(a.size() == b.size(), message);
        for (int index = 0; index < a.size(); index++) h.assertTrue(ItemStack.matches(a.get(index), b.get(index)), message);
    }
    private static ItemStack bath() {
        return AluminiumProcess.createBath(packet(amount(AluminiumProcess.CRYOLITE, AluminiumProcess.CRYOLITE_MASS)),
                packet(amount(AluminiumProcess.ALUMINIUM_FLUORIDE, AluminiumProcess.FLUORIDE_MASS))).products().get(0);
    }
    private static AluminiumProcess.Plan electrolysis(long excess) {
        return AluminiumProcess.prepare(packet(amount(MaterialCatalog.ALUMINIUM_OXIDE, AluminiumProcess.ALUMINA_MASS + excess)),
                bath(), new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get()));
    }

    private static MineralPlantEntity plant(GameTestHelper h, boolean sorter) {
        if (sorter) {
            h.setBlock(POS, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(POS.east(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(POS.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(POS.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(POS.north(), Blocks.IRON_BLOCK);
        } else {
            for (var p : BlockPos.betweenClosed(POS.offset(-1, 0, -2), POS.offset(1, 2, 0))) {
                h.setBlock(p, ModContent.KILN_BRICKS.get());
            }
            h.setBlock(POS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(POS.north().above(), Blocks.AIR);
            h.setBlock(POS.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        }
        var result = (MineralPlantEntity) h.getLevel().getBlockEntity(h.absolutePos(POS));
        h.assertTrue(result.inspect().formed(), "Independent mineral-machine fixture forms");
        return result;
    }
    private static List<ItemStack> finishPlant(GameTestHelper h, MineralPlantEntity machine, int ticks) {
        for (int step = 0; step < ticks; step++) {
            next(h);
            h.assertTrue(machine.power().receiveEnergy(machine.cost(), false) == machine.cost(), "Pay each accepted mineral-machine step");
            MineralPlantEntity.tick(h.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
        }
        var products = drain(machine.items(), machine.items().getSlots() - 8);
        h.assertTrue(!products.isEmpty() && machine.progress() == 0 && machine.power().getEnergyStored() == 0
                && machine.items().getStackInSlot(0).isEmpty(), "Real mineral process commits its inputs and exact FE once");
        return products;
    }
    private static int select(GameTestHelper h, MineralPlantEntity machine, ItemStack feed, String method) {
        var routes = MineralProcesses.options(feed);
        int chosen = -1;
        for (int index = 0; index < routes.size(); index++) if (routes.get(index).method().equals(method)) chosen = index;
        h.assertTrue(chosen >= 0, "Requested existing mineral route is registered");
        for (int step = 0; machine.selectedProcess() != chosen && step < routes.size(); step++) {
            h.assertTrue(machine.selectNextProcess(), "Select an actual mineral-furnace process");
        }
        h.assertTrue(machine.selectedProcess() == chosen, "The requested mineral route is selected");
        return chosen;
    }
    private static JawCrusherBlockEntity crusher(GameTestHelper h) {
        var body = new BlockPos(3, 2, 5);
        String[][] layers = {{"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
                {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"},
                {".....", ".FhF.", ".....", ".....", "....."}};
        for (int depth = 0; depth < 5; depth++) for (int right = -2; right <= 2; right++) {
            var base = body.west(right).north(depth);
            h.setBlock(base.below(), Blocks.COBBLESTONE);
            for (int up = 0; up < layers.length; up++) {
                var state = switch (layers[up][4 - depth].charAt(right + 2)) {
                    case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get().defaultBlockState();
                    case 'J' -> MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState()
                            .setValue(CrusherJawBlock.FACING, right < 0 ? Direction.WEST : Direction.EAST);
                    case 'S' -> MineralProcessingContent.SIZING_SCREEN.get().defaultBlockState();
                    case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
                    case 'h' -> MineralProcessingContent.FEED_HOPPER.get().defaultBlockState();
                    case 'f' -> MineralProcessingContent.FINE_CHUTE.get().defaultBlockState();
                    case 'c' -> MineralProcessingContent.COARSE_CHUTE.get().defaultBlockState();
                    case 'C' -> MineralProcessingContent.HAND_JAW_CRUSHER.get().defaultBlockState().setValue(JawCrusherBlock.FACING, Direction.SOUTH);
                    default -> Blocks.AIR.defaultBlockState();
                };
                h.setBlock(base.above(up), state);
            }
        }
        var result = (JawCrusherBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(body));
        h.assertTrue(result.structureInspection().formed(), "Build all crusher layers independently of its scanner");
        return result;
    }
    private static AluminiumCellEntity cell(GameTestHelper h) {
        for (int x = -2; x <= 2; x++) for (int z = 0; z <= 2; z++) {
            boolean middle = z == 1 && Math.abs(x) < 2;
            h.setBlock(POS.offset(x, -1, z), middle ? AluminiumContent.CATHODE_LINING.get() : CeramicsContent.MULLITE_BRICKS.get());
            if (x != 0 || z != 0) h.setBlock(POS.offset(x, 0, z), middle ? Blocks.AIR : CeramicsContent.MULLITE_BRICKS.get());
        }
        h.setBlock(POS.south().above(), AluminiumContent.HOOD.get());
        h.setBlock(POS.west(), ElectricGridContent.CONDUIT.get().defaultBlockState()
                .setValue(org.astratech.content.electricgrid.EnergyLinkBlock.FACING, Direction.EAST));
        h.setBlock(POS.east(), ElectricGridContent.CONDUIT.get().defaultBlockState()
                .setValue(org.astratech.content.electricgrid.EnergyLinkBlock.FACING, Direction.WEST));
        h.setBlock(POS.south().above(2), Blocks.AIR);
        h.setBlock(POS, AluminiumContent.CELL.get().defaultBlockState().setValue(AluminiumCellBlock.FACING, Direction.NORTH));
        var result = (AluminiumCellEntity) h.getLevel().getBlockEntity(h.absolutePos(POS));
        h.assertTrue(result.inspect().formed(), "Carbon floor, refractory pot, conductors, hood and vent form the cell");
        return result;
    }

    @GameTest(template = "empty", batch = "aluminium_process_world")
    public static void registeredCryoliteReallyGeneratesMinesCrushesAndGravitySorts(GameTestHelper h) {
        var world = h.getLevel();
        var near = h.absolutePos(POS);
        var site = new BlockPos((near.getX() & ~15) + 8, 48, (near.getZ() & ~15) + 8);
        h.assertTrue(world.getBlockState(site).isAir(), "Reserve an empty high deposit fixture");
        var before = world.getBlockState(site);
        long time = world.getGameTime();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            world.setBlock(site, Blocks.GRANITE.defaultBlockState(), 2);
            var feature = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .getOptional(id("lode/cryolite")).orElseThrow();
            h.assertTrue(feature.place(world, world.getChunkSource().getGenerator(), RandomSource.create(39), site),
                    "Registered cryolite feature replaces a declared granite host");
            var state = world.getBlockState(site);
            h.assertTrue(BuiltInRegistries.BLOCK.getKey(state.getBlock()).equals(id("cryolite_ore")), "The placed block is cryolite ore");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            player.setPos(site.getCenter().add(0, 0, 1.5));
            h.assertTrue(player.getMainHandItem().isCorrectToolForDrops(state) && player.gameMode.destroyBlock(site),
                    "A survival iron pick harvests the generated occurrence");
            var drops = world.getEntitiesOfClass(ItemEntity.class, new AABB(site).inflate(.6));
            h.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1
                    && drops.get(0).getItem().is(state.getBlock().asItem()), "Mining produces one calibrated whole ore block");
            var ore = drops.get(0).getItem().copy();
            drops.get(0).discard();
            var crusher = crusher(h);
            h.assertTrue(crusher.automationInventory().insertItem(0, ore.copy(), false).isEmpty(), "Load the actual mined ore");
            for (int step = 0; step <= JawCrusherBlockEntity.STROKES_PER_BATCH; step++) {
                next(h);
                h.assertTrue(crusher.energyStorage().receiveEnergy(20, false) == 20, "Pay each real crusher stroke and commit");
                JawCrusherBlockEntity.tick(world, crusher.getBlockPos(), crusher.getBlockState(), crusher);
            }
            var broken = drain(crusher.automationInventory(), JawCrusherBlockEntity.OUTPUT_START);
            h.assertTrue(broken.size() == 1 && crusher.automationInventory().getStackInSlot(0).isEmpty()
                    && crusher.energyStorage().getEnergyStored() == 0
                    && composition(broken).equals(composition(List.of(ore))), "Real crushing preserves the complete ore account");
            // Clear the old crusher volume before constructing its downstream separator.
            for (var p : BlockPos.betweenClosed(new BlockPos(1, 1, 1), new BlockPos(5, 4, 5))) h.setBlock(p, Blocks.AIR);
            var sorter = plant(h, true);
            h.assertTrue(sorter.items().insertItem(0, broken.get(0), false).isEmpty(), "Feed the actual crusher output to gravity separation");
            var expected = MineralProcesses.sort(broken.get(0));
            var separated = finishPlant(h, sorter, expected.ticks());
            var deposit = MineralDeposits.deposits().stream().filter(d -> d.key().equals("cryolite")).findFirst().orElseThrow();
            h.assertTrue(AluminiumProcess.read(batch(separated, AluminiumProcess.CRYOLITE)).totalMicrograms()
                    == deposit.targetMass() * 85 / 100 && composition(separated).equals(composition(List.of(ore)))
                    && separated.stream().anyMatch(s -> ImpurityMaterials.requireContents(s).amountsMicrograms().keySet().stream()
                            .anyMatch(lot -> lot.identity().equals(MineralDeposits.TAILINGS))),
                    "Gravity sorting recovers the assayed 85 percent and retains all gangue and missed cryolite");
        } finally { world.setBlock(site, before, 2); restoreTime(h, time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_process_world")
    public static void exactFluorinationRunsWhileTheOldCarbonShortcutIsClosed(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            h.assertTrue(MaterialDefinitions.formulaBasisMicrograms(AluminiumProcess.CRYOLITE).orElseThrow() == 209_990_418L
                    && MaterialDefinitions.formulaBasisMicrograms(AluminiumProcess.ALUMINIUM_FLUORIDE).orElseThrow() == 83_995_209L,
                    "Fluoride routes retain the established fluorine formula calibration");
            var alumina = packet(amount(MaterialCatalog.ALUMINIUM_OXIDE, 306 * G));
            var acid = packet(amount("hydrogen_fluoride", 139_988_821L));
            var furnace = plant(h, false);
            h.assertTrue(furnace.items().insertItem(0, alumina.copy(), false).isEmpty(), "Load alumina into the existing furnace");
            var carbon = packet(amount("carbon", 36 * G));
            var former = MineralProcesses.react(alumina, carbon, 0);
            h.assertTrue(former != null && former.method().equals("electrolysis"),
                    "Use a charge large enough for the persisted legacy recipe so equipment gating is exercised");
            h.assertTrue(ItemStack.matches(furnace.items().insertItem(1, carbon.copy(), false), carbon),
                    "A fresh ordinary furnace rejects the former carbon-only aluminium shortcut");
            next(h);
            furnace.power().receiveEnergy(32, false);
            MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            h.assertTrue(furnace.progress() == 0 && furnace.power().getEnergyStored() == 32
                    && ItemStack.matches(furnace.items().getStackInSlot(0), alumina), "Rejected shortcut spends no matter or work");
            int chosen = select(h, furnace, alumina, "fluorinate");
            h.assertTrue(furnace.items().insertItem(1, acid.copy(), false).isEmpty(), "The same furnace still accepts actual HF after route selection");
            var plan = MineralProcesses.react(alumina, acid, chosen);
            h.assertTrue(plan != null && plan.ticks() == 400, "The exact fluoride route is executable");
            // Spend the existing 32 FE first, then fund each remaining step once.
            for (int step = 0; step < 400; step++) {
                next(h);
                if (step > 0) h.assertTrue(furnace.power().receiveEnergy(32, false) == 32, "Fund the remaining fluorination work");
                MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
            }
            var products = drain(furnace.items(), 2);
            h.assertTrue(AluminiumProcess.read(batch(products, AluminiumProcess.ALUMINIUM_FLUORIDE)).totalMicrograms() == 167_990_418L
                    && AluminiumProcess.read(batch(products, MaterialCatalog.WATER)).totalMicrograms() == 54 * G
                    && AluminiumProcess.read(batch(products, MaterialCatalog.ALUMINIUM_OXIDE)).totalMicrograms() == 204 * G
                    && AluminiumProcess.read(batch(products, MineralDeposits.phase("hydrogen_fluoride"))).totalMicrograms() == 19_998_403L
                    && composition(products).equals(composition(List.of(alumina, acid)))
                    && furnace.progress() == 0 && furnace.power().getEnergyStored() == 0,
                    "Real fluorination closes every element, excess oxide, excess HF and recovered water");
        } finally { restoreTime(h, time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_process_plans")
    public static void nonDefaultMultipleSaltLotsKeepTheirComplementaryTails(GameTestHelper h) {
        var cryolite = amount(AluminiumProcess.CRYOLITE, 50_000 * G + 101)
                .plus(amount(AluminiumProcess.CRYOLITE, 40_000 * G + 211));
        var fluoride = amount(AluminiumProcess.ALUMINIUM_FLUORIDE, 10_000 * G + 307)
                .plus(amount(AluminiumProcess.ALUMINIUM_FLUORIDE, 9_000 * G + 401));
        h.assertTrue(cryolite.amountsMicrograms().size() == 2 && fluoride.amountsMicrograms().size() == 2,
                "Use two distinct sampled lots for each compound");
        var feed = List.of(packet(cryolite), packet(fluoride));
        var saved = feed.stream().map(ItemStack::copy).toList();
        var blend = AluminiumProcess.createBath(feed.get(0), feed.get(1));
        h.assertTrue(blend != null && blend.input().equals(cryolite.plus(fluoride)) && blend.products().size() == 3,
                "Both actual multiple-lot salt packets are accepted");
        var first = cryolite.partition(AluminiumProcess.CRYOLITE_MASS);
        var second = fluoride.partition(AluminiumProcess.FLUORIDE_MASS);
        var bath = batch(blend.products(), AluminiumProcess.BATH);
        var root = AluminiumProcess.read(bath).amountsMicrograms().keySet().iterator().next();
        h.assertTrue(root.constituents().equals(first.portion().plus(second.portion()))
                && AluminiumProcess.read(batch(blend.products(), AluminiumProcess.CRYOLITE)).equals(first.remainder())
                && AluminiumProcess.read(batch(blend.products(), AluminiumProcess.ALUMINIUM_FLUORIDE)).equals(second.remainder())
                && composition(blend.products()).equals(cryolite.plus(fluoride).elementalComposition())
                && MaterialDefinitions.defaultLot(AluminiumProcess.BATH).isEmpty(),
                "The actual noninteger-mole children and both complementary tails survive without a default bath lot");
        sameStacks(h, feed, saved, "Blending preview keeps both supplied packets unchanged");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_process_plans")
    public static void repeatedBathPreviewsAndReturnedSaltCannotFabricateAnotherBath(GameTestHelper h) {
        var first = packet(amount(AluminiumProcess.CRYOLITE, AluminiumProcess.CRYOLITE_MASS + 103));
        var second = packet(amount(AluminiumProcess.ALUMINIUM_FLUORIDE, AluminiumProcess.FLUORIDE_MASS + 211));
        var source = List.of(first.copy(), second.copy());
        var initial = AluminiumProcess.createBath(first, second);
        h.assertTrue(initial != null, "Preview the real salt blend");
        for (int attempt = 0; attempt < 8; attempt++) {
            var again = AluminiumProcess.createBath(first, second);
            h.assertTrue(again != null && composition(again.products()).equals(composition(source)),
                    "Each independent preview accounts for precisely the same original salt");
            sameStacks(h, again.products(), initial.products(), "Repeated previews produce identical immutable plans");
        }
        var made = batch(initial.products(), AluminiumProcess.BATH);
        var cryoliteTail = batch(initial.products(), AluminiumProcess.CRYOLITE);
        var fluorideTail = batch(initial.products(), AluminiumProcess.ALUMINIUM_FLUORIDE);
        h.assertTrue(AluminiumProcess.createBath(made, second) == null
                && AluminiumProcess.createBath(first, made) == null
                && AluminiumProcess.createBath(cryoliteTail, fluorideTail) == null,
                "A completed bath and sub-dose tails cannot masquerade as a second salt charge");
        var children = AluminiumProcess.read(made).amountsMicrograms().keySet().iterator().next().constituents();
        var atoms = MaterialLedger.EMPTY;
        for (var term : children.elementalComposition().elements().entrySet()) {
            atoms = atoms.plus(amount(MaterialDefinitions.pureElement(term.getKey()), term.getValue()));
        }
        var forged = packet(MaterialLedger.of(MaterialLot.mixture(AluminiumProcess.BATH, atoms), atoms.totalMicrograms()));
        h.assertTrue(!AluminiumProcess.accepts(1, forged), "An equal elemental vector cannot replace the actual salt compound identities");
        sameStacks(h, List.of(first, second), source, "Repeated previews never mutate or replenish their sources");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_process_plans")
    public static void fullAnodeRetainsItsActualSilicaAndProducesSourceSealedCarbonDioxide(GameTestHelper h) {
        var alumina = packet(amount(MaterialCatalog.ALUMINIUM_OXIDE, AluminiumProcess.ALUMINA_MASS + 102 * G));
        var salts = bath();
        var anode = new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get());
        var inputs = List.of(alumina, salts, anode);
        var saved = inputs.stream().map(ItemStack::copy).toList();
        var plan = AluminiumProcess.prepare(alumina, salts, anode);
        h.assertTrue(plan != null && plan.definition().durationTicks() == 2400
                && AluminiumProcess.FE_PER_TICK == 96 && AluminiumProcess.TEMPERATURE_CELSIUS == 960,
                "The complete anode uses the fixed cell operating program");
        var products = plan.products();
        var metal = batch(products, AluminiumProcess.ALUMINIUM);
        var silica = batch(products, MaterialCatalog.QUARTZ);
        var gas = products.stream().filter(MaterialStackData::hasCustomData).findFirst().orElseThrow();
        var actualAnode = AluminiumProcess.read(anode).amountsMicrograms().keySet().iterator().next().constituents();
        var silicaLot = actualAnode.amountsMicrograms().entrySet().stream()
                .filter(e -> e.getKey().identity().equals(MaterialCatalog.QUARTZ)).findFirst().orElseThrow();
        var dry = GasBatchPackets.require(gas, GasBatchPackets.Species.CARBON_DIOXIDE);
        h.assertTrue(AluminiumProcess.read(metal).totalMicrograms() == 6_102 * G
                && AluminiumProcess.read(silica).equals(MaterialLedger.of(silicaLot.getKey(), silicaLot.getValue()))
                && silicaLot.getValue() == 150 * G && dry.massMicrograms() == 7_458 * G
                && dry.producer().equals(GasBatchPackets.MOLTEN_ALUMINIUM_ELECTROLYSIS)
                && AluminiumProcess.read(batch(products, MaterialCatalog.ALUMINIUM_OXIDE)).totalMicrograms() == 102 * G
                && products.stream().anyMatch(s -> ItemStack.matches(s, salts))
                && composition(products).equals(composition(inputs))
                && ledger(products).elementalComposition().equals(plan.definition().input().elementalComposition()),
                "6102 g Al, 7458 g sealed CO2, original 150 g silica, bath and actual oxide surplus close every element");
        h.assertTrue(plan.snapshot().getCompound("Input0").equals(alumina.save(new CompoundTag()))
                && plan.snapshot().getCompound("Input1").equals(salts.save(new CompoundTag()))
                && plan.snapshot().getCompound("Input2").equals(anode.save(new CompoundTag())), "Snapshot pins every consumed actual input");
        sameStacks(h, inputs, saved, "Electrolysis planning is side-effect free");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_process_plans")
    public static void foreignAnodeDataWrongPhasesAndAlteredGasSealsStayRejected(GameTestHelper h) {
        var alumina = packet(amount(MaterialCatalog.ALUMINIUM_OXIDE, AluminiumProcess.ALUMINA_MASS));
        var salts = bath();
        var anode = new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get());
        var decorated = anode.copy(); decorated.getOrCreateTag().putBoolean("foreign", true);
        var wet = packet(amount(MaterialCatalog.ALUMINIUM_OXIDE, AluminiumProcess.ALUMINA_MASS).plus(amount(MaterialCatalog.WATER, G)));
        var shortFeed = packet(amount(MaterialCatalog.ALUMINIUM_OXIDE, AluminiumProcess.ALUMINA_MASS - 1));
        h.assertTrue(AluminiumProcess.prepare(alumina, salts, decorated) == null
                && AluminiumProcess.prepare(wet, salts, anode) == null
                && AluminiumProcess.prepare(shortFeed, salts, anode) == null
                && AluminiumProcess.prepare(alumina, salts, packet(amount("carbon", 2_034 * G))) == null,
                "Foreign anode data, water dilution, under-dose oxide and loose carbon never start a charge");
        var plan = AluminiumProcess.prepare(alumina, salts, anode);
        h.assertTrue(plan != null, "Ordinary registered inputs remain usable");
        var saved = plan.products();
        var quote = plan.products(); quote.get(0).shrink(1);
        var snapshot = plan.snapshot(); snapshot.putBoolean("foreign", true);
        sameStacks(h, plan.products(), saved, "A caller cannot edit retained output stacks through an accessor");
        h.assertTrue(!plan.snapshot().contains("foreign"), "A caller cannot edit the retained input snapshot");
        var gas = saved.stream().filter(MaterialStackData::hasCustomData).findFirst().orElseThrow();
        var unsealed = gas.copy(); MaterialStackData.setCustomData(unsealed, null);
        h.assertTrue(!AluminiumProcess.isProduct(unsealed), "A dry vessel without its producer seal is rejected");
        var altered = gas.copy();
        var data = MaterialStackData.customData(altered); data.getCompound("GasBatch").putString("Phase", "wet_gas");
        MaterialStackData.setCustomData(altered, data);
        rejects(h, () -> GasBatchPackets.require(altered), "A changed gas phase cannot retain the dry-gas evidence");
        var foreign = gas.copy(); foreign.getOrCreateTag().putBoolean("foreign", true);
        rejects(h, () -> AluminiumProcess.read(foreign), "Unrelated NBT cannot ride through a sealed gas read");
        h.succeed();
    }

    private static List<ItemStack> runComponent(GameTestHelper h, ComponentWorkstationBlockEntity machine,
                                               EngineeringComponentProcess.Mode mode, ItemStack feed) {
        h.assertTrue(machine.selectMode(mode) && machine.items().insertItem(0, feed.copy(), false).isEmpty(), "Select and load the actual wire program");
        for (int step = 0; step < mode.ticks; step++) {
            next(h);
            h.assertTrue(machine.energyStorage().receiveEnergy(16, false) == 16, "Pay one actual component-program work step");
            machine.processTick();
        }
        next(h); machine.processTick();
        h.assertTrue(machine.items().getStackInSlot(0).isEmpty() && machine.energyStorage().getEnergyStored() == 0
                && machine.progress() == 0, "The component machine commits its fully paid feed once");
        return drain(machine.items(), ComponentWorkstationBlockEntity.OUTPUT);
    }

    @GameTest(template = "empty", batch = "aluminium_process_world")
    public static void realCastingAndDrawingSupplyTheActualPorcelainConductorBill(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var feed = packet(amount(AluminiumProcess.ALUMINIUM, 108 * G + 13));
            var cast = AluminiumWireProcess.cast(feed);
            h.assertTrue(cast != null && cast.source().equals(AluminiumProcess.read(feed))
                    && cast.products().get(0).is(AluminiumContent.WIRE_ROD.get())
                    && MaterialProfiles.require(cast.products().get(0)).totalMicrograms() == 108 * G, "The casting plan meters a real 108 g elemental-Al rod");
            h.setBlock(POS, EngineeringComponentContent.COMPONENT_WORKSTATION.get());
            var machine = (ComponentWorkstationBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(POS));
            var castOut = runComponent(h, machine, EngineeringComponentProcess.Mode.ALUMINIUM_CAST, feed);
            h.assertTrue(composition(castOut).equals(composition(List.of(feed))), "Actual casting retains the complete 13 microgram surplus");
            var rod = castOut.stream().filter(s -> s.is(AluminiumContent.WIRE_ROD.get())).findFirst().orElseThrow();
            var tail = batch(castOut, AluminiumProcess.ALUMINIUM);
            var draw = AluminiumWireProcess.draw(rod);
            h.assertTrue(draw != null && draw.products().get(0).getCount() == 4
                    && MaterialProfiles.require(draw.products().get(0)).totalMicrograms() == 27 * G, "The drawing plan makes four 27 g wires");
            var drawn = runComponent(h, machine, EngineeringComponentProcess.Mode.ALUMINIUM_DRAW, rod);
            var wires = drawn.stream().filter(s -> s.is(AluminiumContent.WIRE.get())).findFirst().orElseThrow();
            h.assertTrue(wires.getCount() == 4 && composition(drawn).equals(composition(List.of(rod))), "The real drawing station closes the rod mass");
            var tagged = rod.copy(); tagged.getOrCreateTag().putBoolean("foreign", true);
            h.assertTrue(AluminiumWireProcess.draw(tagged) == null
                    && AluminiumWireProcess.cast(packet(amount(MaterialCatalog.ALUMINIUM_OXIDE, 108 * G))) == null,
                    "Tagged rods and compound aluminium cannot bypass the forming contract");
            for (String name : List.of("porcelain_aluminium_conduit", "aluminium_electrolysis_controller",
                    "carbon_cathode_lining", "aluminium_cell_hood")) {
                var recipe = h.getLevel().getRecipeManager().byKey(id(name)).orElseThrow();
                h.assertTrue(recipe instanceof MassAuditableRecipe, "Each new assembly has an auditable complete bill");
                ((MassAuditableRecipe) recipe).audit(h.getLevel().registryAccess());
            }
            h.setBlock(POS.east(), Blocks.CRAFTING_TABLE);
            var menu = new CraftingMenu(39, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(POS.east())));
            player.containerMenu = menu;
            var porcelain = new ItemStack(CeramicsContent.PORCELAIN_INSULATOR.get());
            menu.getSlot(1).set(porcelain.copy()); menu.getSlot(2).set(wires.copyWithCount(1));
            menu.clicked(0, 0, ClickType.PICKUP, player);
            var conductor = menu.getCarried().copy();
            h.assertTrue(conductor.is(ElectricGridContent.ALUMINIUM_CONDUIT.get().asItem()) && conductor.getCount() == 1
                    && !menu.getSlot(1).hasItem() && !menu.getSlot(2).hasItem()
                    && composition(List.of(conductor, tail, wires.copyWithCount(3))).equals(composition(List.of(feed, porcelain))),
                    "Actual crafting consumes one insulator and one drawn wire and closes the entire forming chain");
            menu.setCarried(ItemStack.EMPTY); player.closeContainer();
        } finally { restoreTime(h, time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_process_world")
    public static void actualCellAluminiumFeedsARealManganeseAluminothermicConsumer(GameTestHelper h) {
        long time = h.getLevel().getGameTime();
        try {
            var inputs = List.of(packet(amount(MaterialCatalog.ALUMINIUM_OXIDE, AluminiumProcess.ALUMINA_MASS)),
                    bath(), new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get()));
            var cell = cell(h);
            for (int slot = 0; slot < 3; slot++) h.assertTrue(cell.items().insertItem(slot, inputs.get(slot).copy(), false).isEmpty(), "Load the upstream actual cell charge");
            int paid = 0;
            for (int step = 0; step < 2400; step++) {
                next(h);
                int accepted = cell.power().receiveEnergy(96, false);
                h.assertTrue(accepted == 96, "Fund one electrolysis work step");
                paid += accepted; cell.processTick();
            }
            h.assertTrue(cell.progress() == 2400 && paid == 230_400 && cell.power().getEnergyStored() == 0,
                    "The complete cell charge pays precisely 230400 FE before material commit");
            next(h); cell.processTick();
            var products = drain(cell.items(), AluminiumCellEntity.OUTPUT);
            h.assertTrue(cell.result() == AluminiumCellEntity.Result.COMPLETED && cell.progress() == 0
                    && cell.items().getStackInSlot(0).isEmpty() && cell.items().getStackInSlot(1).isEmpty()
                    && cell.items().getStackInSlot(2).isEmpty() && composition(products).equals(composition(inputs)),
                    "The world cell atomically produces the full closed output set");
            var aluminium = batch(products, AluminiumProcess.ALUMINIUM);
            products.remove(aluminium);
            var oxide = packet(amount("manganese_oxide", 212_814_129L));
            var furnace = plant(h, false);
            h.assertTrue(furnace.items().insertItem(0, oxide.copy(), false).isEmpty(), "Load an actual downstream manganese oxide charge");
            int route = select(h, furnace, oxide, "aluminothermy");
            h.assertTrue(furnace.items().insertItem(1, aluminium.copy(), false).isEmpty(), "Feed metal physically extracted from the completed cell");
            var plan = MineralProcesses.react(oxide, aluminium, route);
            h.assertTrue(plan != null, "Cell aluminium is accepted by an existing actual consumer");
            var reduced = finishPlant(h, furnace, plan.ticks());
            h.assertTrue(AluminiumProcess.read(batch(reduced, MineralDeposits.phase("manganese"))).totalMicrograms() == 164_814_129L
                    && AluminiumProcess.read(batch(reduced, MaterialCatalog.ALUMINIUM_OXIDE)).totalMicrograms() == 102 * G
                    && AluminiumProcess.read(batch(reduced, AluminiumProcess.ALUMINIUM)).totalMicrograms() == 6_048 * G,
                    "Real aluminothermy retains its excess Al and oxide return alongside manganese");
            products.addAll(reduced);
            var allInputs = new ArrayList<>(inputs); allInputs.add(oxide);
            h.assertTrue(composition(products).equals(composition(allInputs)), "Cell, gas, anode residue, reusable bath and downstream furnace close as one chain");
        } finally { restoreTime(h, time); }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_process_plans")
    public static void vanillaMetalCalibrationAndElementOnlyStandardFormsRemainUnchanged(GameTestHelper h) {
        h.assertTrue(MaterialProfiles.require(new ItemStack(Items.IRON_INGOT)).totalMicrograms() == 17_716_500_000L
                && MaterialProfiles.require(new ItemStack(Items.COPPER_INGOT)).totalMicrograms() == 20_160_000_000L
                && MaterialProfiles.require(new ItemStack(Items.GOLD_INGOT)).totalMicrograms() == 43_470_000_000L
                && MaterialProfiles.require(new ItemStack(Items.IRON_BLOCK)).totalMicrograms() == 7_874_000_000_000L
                && MaterialProfiles.require(new ItemStack(Items.COPPER_BLOCK)).totalMicrograms() == 8_960_000_000_000L
                && MaterialProfiles.require(new ItemStack(Items.GOLD_BLOCK)).totalMicrograms() == 19_320_000_000_000L
                && MaterialProfiles.require(new ItemStack(Items.IRON_NUGGET)).totalMicrograms() == 98_425_000L
                && MaterialProfiles.require(new ItemStack(Items.GOLD_NUGGET)).totalMicrograms() == 241_500_000L,
                "Existing vanilla density, cubic-metre blocks, ingot geometry and nugget geometry keep their exact calibrations");
        for (String name : List.of("iron_ingot", "copper_ingot", "gold_ingot", "aluminium_ingot", "silicon")) {
            h.assertTrue(!BuiltInRegistries.ITEM.containsKey(id(name)), "No duplicate metal ingot or separate silicon item is introduced");
        }
        for (var item : BuiltInRegistries.ITEM) if (item instanceof StandardMaterialItem standard && standard.identity() != null) {
            h.assertTrue(standard.identity().kind() == MaterialKind.ELEMENT, "Every bound g/kg item remains an element form");
        }
        var silicon = StandardMaterials.gram(MaterialDefinitions.pureElement("silicon"));
        h.assertTrue(MaterialProfiles.require(silicon).totalMicrograms() == G, "Silicon retains its existing one-gram element carrier");
        for (var phase : List.of(MaterialCatalog.ALUMINIUM_OXIDE, AluminiumProcess.CRYOLITE, AluminiumProcess.ALUMINIUM_FLUORIDE)) {
            rejects(h, () -> StandardMaterials.gram(phase), "Compounds retain exact batch carriers and cannot become standard gram items");
        }
        var plan = electrolysis(0);
        h.assertTrue(plan != null && plan.products().stream().noneMatch(stack -> stack.getItem() instanceof StandardMaterialItem),
                "Electrolysis returns canonical material batches and its actual sealed gas");
        h.succeed();
    }
}
