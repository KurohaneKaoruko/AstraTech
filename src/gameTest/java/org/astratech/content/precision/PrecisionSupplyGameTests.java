package org.astratech.content.precision;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherStructure;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleBlock;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Real survival drops and controllers. Upstream machines, construction components, hosts and power are fixtures. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrecisionSupplyGameTests {
    private static final long G = 1_000_000L;
    private static final BlockPos PROCESS = new BlockPos(3, 2, 6);
    private static final BlockPos SILICON = new BlockPos(3, 2, 3);
    private static final BlockPos SCALE = new BlockPos(1, 2, 3);
    private static final BlockPos GLASS = new BlockPos(1, 2, 1);
    private static final BlockPos SPRING = new BlockPos(6, 2, 1);
    private static final BlockPos PURIFIER = new BlockPos(6, 2, 3);
    private static final BlockPos PULLER = new BlockPos(1, 2, 4);
    private static final BlockPos ALIGNER = new BlockPos(5, 2, 4);

    @GameTest(template = "empty", batch = "precision_supply", timeoutTicks = 1640)
    public static void mineSmeltMeterGrowAndPrintFromThreeNaturalOres(GameTestHelper h) {
        Line line = new Line(h);
        line.start();
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "Wait for the first machine tick"))
                .thenExecuteFor(1599, line::tick).thenExecute(line::finish).thenSucceed();
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger mass(String phase, long ug) { return MineralDeposits.amount(phase, ug); }
    private static MaterialLedger enclose(MaterialIdentity species, MaterialLedger sample) {
        return MaterialLedger.of(MaterialLot.mixture(species, sample), sample.totalMicrograms());
    }
    private static MineralDeposits.Deposit deposit(String name) {
        return MineralDeposits.deposits().stream().filter(d -> d.key().equals(name)).findFirst().orElseThrow();
    }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }

    private static final class Line {
        private final GameTestHelper h;
        private final MineralDeposits.Deposit blue = deposit("chalcanthite"), oxide = deposit("rutile");
        private final List<ItemStack> retained = new ArrayList<>();
        private final ItemStack charcoal = new ItemStack(Items.CHARCOAL), copper = new ItemStack(Items.COPPER_INGOT);
        private ItemStack empty;
        private ItemStack quartz, hydrated, rutile, glass, sulfate, condensate, distillate, mask, anode;
        private FurnaceBlockEntity smelter;
        private Ports crusher, sorter, purification, silicon, drying, crystal, optics;
        private MaterialComposition source;
        private MaterialLedger rinse, glassLot, copperLot, oxideLot, bathSalt, bathWater, anodeLot, patternedSilicon;
        private int paid, time, assemblies;
        private long lastTick;

        Line(GameTestHelper helper) { h = helper; }

        private ItemStack assemble(String name, ItemLike output, ItemLike... components) {
            var recipe = (CraftingRecipe) h.getLevel().getRecipeManager().byKey(id(name)).orElseThrow();
            List<ItemStack> cells = new ArrayList<>(9);
            var total = MaterialComposition.ZERO;
            for (ItemLike component : components) {
                var part = new ItemStack(component);
                cells.add(part);
                if (!part.isEmpty()) total = total.plus(MaterialProfiles.require(part));
            }
            while (cells.size() < 9) cells.add(ItemStack.EMPTY);
            var grid = CraftingInput.of(3, 3, cells);
            var first = grid.removeItem(0, 1);
            h.assertTrue(!first.isEmpty() && !recipe.matches(grid, h.getLevel()), "Require the first component for " + name);
            grid.setItem(0, first);
            h.assertTrue(recipe instanceof MassAuditableRecipe && recipe.matches(grid, h.getLevel())
                    && recipe.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty), "Loaded assembly pattern for " + name);
            var built = recipe.assemble(grid, h.getLevel().registryAccess());
            h.assertTrue(ItemStack.matches(built, new ItemStack(output)) && MaterialProfiles.require(built).equals(total),
                    "Exactly one calibrated assembly for " + name);
            for (int i = 0; i < grid.getContainerSize(); ++i) grid.removeItem(i, 1);
            h.assertTrue(grid.isEmpty() && !recipe.matches(grid, h.getLevel()), "Spend every component once for " + name);
            ++assemblies;
            return built;
        }

        void start() {
            try (var group = new GameTestPlayers(h)) {
                var player = group.create();
                var pick = new ItemStack(Items.STONE_PICKAXE);
                player.setItemInHand(InteractionHand.MAIN_HAND, pick);
                quartz = mine(player, "quartz_granite_contact_vein", Blocks.GRANITE);
                hydrated = mine(player, "lode/chalcanthite", Blocks.SANDSTONE);
                rutile = mine(player, "lode/rutile", Blocks.CLAY);
                h.assertTrue(pick.getDamageValue() == 3, "One survival harvest per deposit");
            }
            h.assertTrue(quartz.is(GeologyContent.QUARTZ_ORE_ITEM.get()) && read(quartz).equals(GeologyMaterials.quartzOreSourceBatch().materialLedger(1))
                    && ItemStack.matches(hydrated, blue.stack()) && read(hydrated).equals(enclose(blue.ore(), blue.minerals()))
                    && ItemStack.matches(rutile, oxide.stack()) && read(rutile).equals(enclose(oxide.ore(), oxide.minerals())),
                    "All three drops must carry the registered ore assay");
            ItemStack sand = new ItemStack(Items.SAND);
            empty = assemble("empty_carrier", PrecisionContent.EMPTY_CARRIER.get(), EngineeringItems.IRON_ROD.get(),
                    EngineeringComponentContent.FIRED_DIAPHRAGM.get(), EngineeringItems.IRON_ROD.get());
            copperLot = read(copper);
            source = read(quartz).plus(read(hydrated)).plus(read(rutile)).plus(read(charcoal)).plus(copperLot)
                    .elementalComposition().plus(MaterialProfiles.require(sand));
            h.assertTrue(source.totalMicrograms() == 10_511_853_700_000L, "Fixed ore, carbon, sand and copper charge before the spring draw");

            h.setBlock(GLASS.below(), Blocks.STONE);
            h.setBlock(GLASS, Blocks.FURNACE);
            smelter = TestStackData.getBlockEntity(h, GLASS);
            smelter.setItem(0, sand);
            // The sandbox's vanilla furnace accounts for two 100-tick sticks independently of the measured charge.
            smelter.setItem(1, new ItemStack(Items.STICK, 2));
            h.setBlock(SPRING.below(), Blocks.STONE);
            h.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
            h.setBlock(PURIFIER.below(), Blocks.STONE);
            h.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            MineralSpringBlockEntity spring = TestStackData.getBlockEntity(h, SPRING);
            var raw = items(SPRING, Direction.UP).extractItem(0, 1, false);
            var sample = WaterBatchPackets.require(raw);
            source = source.plus(sample.inputLedger().elementalComposition()).plus(MaterialProfiles.require(empty));
            h.assertTrue(sample.inputMillibuckets() == 1000 && spring.remainingMillibuckets() == 63_000,
                    "Spend one physical spring draw, not a bucket of ordinary water");
            var distillation = sample.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
            rinse = distillation.pureWater();
            purification = new Ports(PURIFIER);
            purification.insert(0, raw);
            purification.pay(200);
            buildCrusher();
            crusher = new Ports(PROCESS);
            crusher.insert(0, quartz);
            crusher.pay(980);
        }

        void tick() {
            long now = h.getLevel().getGameTime();
            if (time > 0) h.assertTrue(now == lastTick + 1, "World tick gap during the supply line");
            time++;
            lastTick = now;
            switch (time) {
                case 1 -> purification.pay(200);
                case 55 -> {
                    quartz = crusher.take(1, mass("silicon_dioxide", 2_120_000_000_000L));
                    retained.add(crusher.take(2, mass("calcium_carbonate", 530_000_000_000L)));
                    crusher.empty();
                    crusher.insert(0, hydrated);
                    crusher.pay(980);
                }
                case 110 -> {
                    distillate = purification.take(1, rinse);
                    retained.add(purification.take(2));
                    retained.add(purification.take(3));
                    retained.add(purification.take(4));
                    purification.empty();
                    hydrated = crusher.take(1, enclose(blue.crushed(), blue.minerals()));
                    crusher.empty();
                    crusher.insert(0, rutile);
                    crusher.pay(980);
                }
                case 165 -> separateAndFire();
                case 235 -> makeGlassBlank();
                case 290 -> {
                    hydrated = sorter.take(1, mass("chalcanthite", 110_500_000_000L));
                    var loss = mass("chalcanthite", 19_500_000_000L).plus(mass("silicon_dioxide", 2_508_000_000_000L));
                    retained.add(sorter.take(2, enclose(MineralDeposits.TAILINGS, loss)));
                    h.assertTrue(read(hydrated).plus(loss).equals(blue.minerals()), "Retain all optical sorting tailings");
                    sorter.empty();
                    sorter.insert(0, rutile);
                    sorter.pay(1_280);
                }
                case 375 -> dehydrate();
                case 590 -> startPrecision();
                case 860 -> collectMask();
                case 1140 -> expose();
            }
            if (time >= 166 && time < 191) silicon.pay(512);
            if (time >= 376 && time <= 379) drying.pay(time == 379 ? 400 : 2_000);
            int work = time - 591;
            if (work >= 0 && work < 540) crystal.pay(32);
            if (work >= 0 && work < 260) optics.pay(work < 100 ? 16 : work < 220 ? 24 : 8);
            int print = time - 1141;
            if (print >= 0 && print < 440) optics.pay(print < 120 ? 24 : print < 160 ? 12 : print < 240 ? 32 : print < 400 ? 20 : 12);
        }

        private void separateAndFire() {
            rutile = crusher.take(1, enclose(oxide.crushed(), oxide.minerals()));
            crusher.empty();
            h.setBlock(PROCESS, Blocks.AIR);
            buildSiliconFurnace();
            silicon = new Ports(SILICON);
            silicon.insert(0, weighSilica(quartz));
            silicon.insert(1, charcoal);
            h.setBlock(PROCESS, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(PROCESS.east(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(PROCESS.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(PROCESS.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(PROCESS.north(), Blocks.IRON_BLOCK);
            MineralPlantEntity bench = TestStackData.getBlockEntity(h, PROCESS);
            h.assertTrue(bench.inspect().formed(), "Form the powered sorting bench");
            sorter = new Ports(PROCESS);
            sorter.insert(0, hydrated);
            sorter.pay(1_920);
        }

        private void makeGlassBlank() {
            var pane = smelter.removeItem(2, 1);
            h.assertTrue(pane.is(Items.GLASS) && smelter.isEmpty() && !smelter.getBlockState().getValue(net.minecraft.world.level.block.FurnaceBlock.LIT),
                    "One sand and two sticks must be spent in the actual cooled furnace");
            var recipe = (CraftingRecipe) h.getLevel().getRecipeManager().byKey(id("silica_glass_blank")).orElseThrow();
            var grid = CraftingInput.of(2, 2, List.of(pane, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
            h.assertTrue(recipe.matches(grid, h.getLevel()) && recipe.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty),
                    "The loaded glass recipe must consume exactly the one collected block");
            glass = recipe.assemble(grid, h.getLevel().registryAccess());
            glassLot = read(glass);
            h.assertTrue(glass.is(EngineeringComponentContent.GLASS_BLANK.get()) && glass.getCount() == 1
                    && glassLot.elementalComposition().equals(MaterialProfiles.require(pane))
                    && glassLot.totalMicrograms() == 1_620_000_000_000L, "One calibrated glass blank from the actual furnace output");
            grid.removeItem(0, 1);
            h.assertTrue(grid.isEmpty(), "No second glass block remains");
        }

        private void dehydrate() {
            rutile = sorter.take(1, mass("rutile", 79_068_330_000L));
            oxideLot = read(rutile);
            var loss = mass("rutile", 8_785_370_000L).plus(mass("silicon_dioxide", 2_100_000_000_000L));
            retained.add(sorter.take(2, enclose(MineralDeposits.TAILINGS, loss)));
            h.assertTrue(oxideLot.plus(loss).equals(oxide.minerals()), "Retain all gravity separation tailings");
            sorter.empty();
            h.setBlock(PROCESS, Blocks.AIR);
            var cavity = PROCESS.north().above();
            for (var p : BlockPos.betweenClosed(cavity.offset(-1, -1, -1), cavity.offset(1, 1, 1))) {
                h.setBlock(p, p.equals(cavity) ? Blocks.AIR : ModContent.KILN_BRICKS.get());
            }
            h.setBlock(cavity.above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(PROCESS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            MineralPlantEntity furnace = TestStackData.getBlockEntity(h, PROCESS);
            h.assertTrue(furnace.inspect().formed(), "Form a sealed 3x3x3 mineral chamber");
            drying = new Ports(PROCESS);
            drying.insert(0, hydrated);
        }
        private void startPrecision() {
            ItemStack charge = silicon.take(2, mass("silicon", 28 * G));
            retained.add(silicon.take(3, mass("carbon_monoxide", 56 * G)));
            retained.add(silicon.take(4, mass("carbon", 377_976 * G)));
            retained.add(silicon.take(5, mass("silicon_dioxide", 30_000 * G)));
            silicon.empty();
            sulfate = drying.take(2, mass("copper_sulfate", 70_720 * G));
            condensate = drying.take(3, mass("water", 39_780 * G));
            drying.empty();
            bathSalt = read(sulfate);
            bathWater = read(condensate);
            h.assertTrue(paid == 25_740, "All three minerals, reduction and purification paid before printing");
            balance("machined feeds", read(charge).plus(read(glass)).plus(copperLot).plus(rinse)
                    .plus(oxideLot).plus(bathSalt).plus(bathWater), MaterialProfiles.require(empty));
            var frame = SteelForgingContent.FORGED_STEEL_FRAME.get();
            var cooler = EngineeringComponentContent.GLASS_COOLER.get();
            var window = EngineeringComponentContent.GLASS_BLANK.get();
            var winding = EngineeringItems.COPPER_WIRE.get();
            var saw = EngineeringItems.IRON_WIRE.get();
            var carbon = EngineeringComponentContent.BAKED_CARBON_ANODE.get();
            var bricks = ModContent.KILN_BRICKS.get();
            var puller = assemble("crystal_puller", PrecisionContent.CRYSTAL_PULLER.get(),
                    frame, cooler, frame, winding, window, winding, saw, Items.DIAMOND, saw);
            var aligner = assemble("contact_aligner", PrecisionContent.CONTACT_ALIGNER.get(),
                    carbon, window, carbon, winding, cooler, winding, frame, EngineeringItems.GOLD_WIRE.get(), frame);
            var refractory = assemble("structure_high_strength", MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get(),
                    bricks, bricks, bricks, bricks, Items.IRON_INGOT, bricks, bricks, bricks, bricks);
            var steel = assemble("structure_steel", MaterialBlocks.STEEL_STRUCTURE_BLOCK.get(),
                    frame, frame, frame, frame, Items.AIR, frame, frame, frame, frame);
            crystal = station(PULLER, puller, refractory);
            optics = station(ALIGNER, aligner, steel);
            crystal.insert(0, charge);
            crystal.insert(1, distillate);
            crystal.insert(2, empty.copy());
            optics.insert(0, glass);
            optics.insert(1, copper);
            optics.insert(4, condensate);
        }

        private Ports station(BlockPos p, ItemStack controller, ItemStack base) {
            var filter = assemble("filter_housing", MaterialBlocks.FILTER_HOUSING.get(),
                    EngineeringItems.IRON_PLATE.get(), EngineeringComponentContent.CERAMIC_DIAPHRAGM.get(),
                    EngineeringItems.IRON_PLATE.get(), Items.AIR, EngineeringComponentContent.CERAMIC_VESSEL.get(), Items.AIR);
            h.setBlock(p.below(), ((BlockItem) base.getItem()).getBlock());
            base.shrink(1);
            h.setBlock(p, Blocks.AIR);
            h.setBlock(p.above(), Blocks.AIR);
            h.setBlock(p.south().above(), Blocks.AIR);
            h.setBlock(p.south(), ((BlockItem) filter.getItem()).getBlock());
            filter.shrink(1);
            try (var group = new GameTestPlayers(h)) {
                var player = group.create();
                var body = ((BlockItem) controller.getItem()).getBlock();
                var foundation = h.absolutePos(p.below());
                player.setPos(foundation.getCenter().add(0, 2.5, -1.5));
                player.setYRot(0);
                player.setItemInHand(InteractionHand.MAIN_HAND, controller);
                var hit = new BlockHitResult(foundation.getCenter().add(0, .5, 0), Direction.UP, foundation, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), controller, InteractionHand.MAIN_HAND, hit).consumesAction()
                        && player.getMainHandItem().isEmpty() && h.getBlockState(p).is(body), "Place the assembled controller at " + p);
            }
            return new Ports(p);
        }

        private void collectMask() {
            var window = glassLot.partition(120 * G);
            var frame = copperLot.partition(40 * G);
            mask = optics.take(6);
            h.assertTrue(OpticsProcess.maskLedger(mask).equals(window.portion().plus(frame.portion())),
                    "The cut mask carries the source window and copper frame");
            anode = optics.take(7, frame.remainder());
            anodeLot = read(anode);
            retained.add(optics.take(8, window.remainder()));
            condensate = optics.take(9, bathWater);
            optics.empty();
        }

        private void expose() {
            var carrier = crystal.take(6);
            patternedSilicon = CrystalProcess.requireSubstrate(carrier);
            h.assertTrue(patternedSilicon.equals(mass("silicon", 20 * G))
                    && MaterialProfiles.require(carrier).equals(MaterialProfiles.require(empty).plus(patternedSilicon.elementalComposition())),
                    "A real fixture carries only the retained silicon after four paid cuts");
            var coolant = rinse.partition(18 * G);
            retained.add(crystal.take(7, mass("silicon", 4 * G)));
            retained.add(crystal.take(8, mass("silicon", 4 * G).plus(coolant.portion())));
            retained.add(crystal.take(9, coolant.remainder()));
            crystal.empty();
            h.assertTrue(paid == 47_820, "The two stations have paid 17,280 FE and 4,800 FE");
            balance("glass ruling and wafer cutting", OpticsProcess.maskLedger(mask).plus(anodeLot).plus(bathWater)
                    .plus(bathSalt).plus(oxideLot), MaterialProfiles.require(carrier));
            optics.insert(0, carrier);
            optics.insert(1, mask.copy());
            optics.insert(2, rutile);
            optics.insert(3, sulfate);
            optics.insert(4, condensate);
            optics.insert(5, anode);
        }

        void finish() {
            var film = oxideLot.partition(79_867);
            var fingers = anodeLot.partition(64_000);
            var salt = bathSalt.partition(8 * G);
            var solvent = bathWater.partition(72 * G);
            var array = optics.take(6);
            var returned = optics.take(7);
            var tool = optics.take(8);
            var deposit = OpticsProcess.arrayLedger(array);
            h.assertTrue(OpticsProcess.isArray(array) && deposit.equals(patternedSilicon.plus(film.portion()).plus(fingers.portion()))
                    && MaterialProfiles.require(array).equals(deposit.elementalComposition()) && ItemStack.matches(empty, returned)
                    && ItemStack.matches(mask, tool), "The exact patterned array, reusable fixture and unaltered mask must leave together");
            retained.add(optics.take(9, salt.portion().plus(solvent.portion())));
            retained.add(optics.take(10, film.remainder()));
            retained.add(optics.take(11, fingers.remainder()));
            retained.add(optics.take(12, salt.remainder()));
            retained.add(optics.take(13, solvent.remainder()));
            optics.empty();
            h.assertTrue(paid == 57_420 && time == 1_599 && retained.size() == 19 && assemblies == 7,
                    "Keep every side stream, with a measured 57,420 FE. Got " + retained.size() + " retained at tick " + time + ", FE=" + paid);
            balance("photo array and all returns", deposit.plus(OpticsProcess.maskLedger(tool)), MaterialProfiles.require(returned));
            System.out.println("PRECISION_SUPPLY_PASS ores=3 sand=1 sticks=2 silicon_ug=" + patternedSilicon.totalMicrograms()
                    + " film_ug=" + film.portion().totalMicrograms() + " copper_ug=" + fingers.portion().totalMicrograms()
                    + " array_ug=" + deposit.totalMicrograms() + " retained=" + retained.size() + " FE=" + paid
                    + " total_ug=" + source.totalMicrograms() + " assemblies=" + assemblies);
        }

        private void balance(String stage, MaterialLedger feeds, MaterialComposition tooling) {
            var result = feeds.elementalComposition().plus(tooling);
            for (ItemStack part : retained) result = result.plus(read(part).elementalComposition());
            h.assertTrue(source.totalMicrograms() == result.totalMicrograms() && source.equals(result),
                    "Actual mass and every element must close at " + stage + ": " + source + " / " + result);
        }

        private ItemStack weighSilica(ItemStack feed) {
            var split = read(feed).partition(60 * G);
            h.setBlock(SCALE.below(), Blocks.STONE);
            h.setBlock(SCALE, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.WEST));
            h.setBlock(SCALE.above(), MaterialBlocks.PORTIONING_UNIT.get());
            ProcessScaleEntity scale = TestStackData.getBlockEntity(h, SCALE);
            var inlet = items(SCALE, Direction.WEST);
            var down = items(SCALE, Direction.DOWN);
            try (var group = new GameTestPlayers(h)) {
                var player = group.create();
                player.setPos(scale.getBlockPos().getCenter().add(-1.5, -.5, 0));
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                for (int i = 0; i < MeteringProgram.QUARTZ.ordinal(); i++) use(player, scale.getBlockPos().above());
                player.setItemInHand(InteractionHand.MAIN_HAND, feed);
                use(player, scale.getBlockPos());
                h.assertTrue(player.getMainHandItem().isEmpty() && scale.signal() == 15, "The metering head accepts the actual crusher lot");
                use(player, scale.getBlockPos());
                var dose = down.extractItem(1, 1, false);
                var remaining = inlet.getStackInSlot(0).copy();
                h.assertTrue(read(dose).equals(split.portion()) && read(remaining).equals(split.remainder())
                        && down.extractItem(1, 1, false).isEmpty(), "One hand stroke, one measured charge, one actual tail");
                player.setShiftKeyDown(true);
                use(player, scale.getBlockPos());
                int slot = player.getInventory().findSlotMatchingItem(remaining);
                h.assertTrue(slot >= 0 && ItemStack.matches(remaining, player.getInventory().getItem(slot))
                        && inlet.getStackInSlot(0).isEmpty(), "Recover the precise unspent silica batch");
                retained.add(player.getInventory().removeItemNoUpdate(slot));
                return dose;
            }
        }

        private void use(ServerPlayer player, BlockPos pos) {
            var hit = new BlockHitResult(pos.getCenter().add(-.5, 0, 0), Direction.WEST, pos, false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                    .consumesAction(), "Physical scale interaction at " + pos);
        }

        private ItemStack mine(ServerPlayer player, String key, Block host) {
            var world = h.getLevel();
            var center = h.absolutePos(new BlockPos(3, 0, 3));
            boolean surface = host == Blocks.CLAY;
            BlockPos p = new BlockPos((center.getX() & ~15) + 8, surface ? 82 : 48, (center.getZ() & ~15) + 8);
            var old = world.getBlockState(p);
            var top = world.getBlockState(p.above());
            h.assertTrue(world.dimension() == Level.OVERWORLD && old.isAir() && top.isAir() && p.getY() > center.getY() + 12,
                    "Require an empty overworld fixture above this isolated test");
            var configured = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(id(key)).orElseThrow();
            try {
                world.setBlock(p, host.defaultBlockState(), 2);
                if (host == Blocks.GRANITE) world.setBlock(p.above(), Blocks.STONE.defaultBlockState(), 2);
                if (surface) h.assertTrue(world.getHeight(Heightmap.Types.OCEAN_FLOOR, p.getX(), p.getZ()) == p.getY() + 1,
                        "Rutile is a surface placer in clay");
                h.assertTrue(configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), surface ? p.below(16) : p),
                        "Generate a registered " + key + " occurrence on its declared host");
                var state = world.getBlockState(p);
                var area = new AABB(p);
                player.setPos(p.getCenter().add(0, -.5, 1.5));
                h.assertTrue(world.getEntitiesOfClass(ItemEntity.class, area).isEmpty() && player.getMainHandItem().isCorrectToolForDrops(state)
                        && player.gameMode.destroyBlock(p) && world.getBlockState(p).isAir(), "Survival pick must harvest " + key);
                var drops = world.getEntitiesOfClass(ItemEntity.class, area);
                h.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1 && drops.get(0).getItem().is(state.getBlock().asItem()),
                        "One whole ore block from " + key);
                var ore = drops.get(0).getItem().copy();
                drops.get(0).discard();
                return ore;
            } finally {
                world.setBlock(p, old, 2);
                if (host == Blocks.GRANITE) world.setBlock(p.above(), top, 2);
            }
        }
        private void buildCrusher() {
            // Build all three layers independently of the runtime structure scanner, from back to front.
            String[][] layers = {{"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
                    {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"}, {".....", ".FhF.", ".....", ".....", "....."}};
            for (int back = 0; back < 5; back++) for (int right = -2; right <= 2; right++) {
                BlockPos p = PROCESS.west(right).north(back);
                h.setBlock(p.below(), Blocks.COBBLESTONE);
                for (int up = 0; up < layers.length; up++) {
                    var state = switch (layers[up][4 - back].charAt(right + 2)) {
                        case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get().defaultBlockState();
                        case 'J' -> MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState()
                                .setValue(CrusherJawBlock.FACING, right < 0 ? Direction.WEST : Direction.EAST);
                        case 'S' -> MineralProcessingContent.SIZING_SCREEN.get().defaultBlockState();
                        case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
                        case 'h' -> MineralProcessingContent.FEED_HOPPER.get().defaultBlockState();
                        case 'f' -> MineralProcessingContent.FINE_CHUTE.get().defaultBlockState();
                        case 'c' -> MineralProcessingContent.COARSE_CHUTE.get().defaultBlockState();
                        case 'C' -> MineralProcessingContent.HAND_JAW_CRUSHER.get().defaultBlockState().setValue(JawCrusherBlock.FACING, Direction.SOUTH);
                        case '.' -> Blocks.AIR.defaultBlockState();
                        default -> throw new IllegalArgumentException("Unexpected jaw component");
                    };
                    h.setBlock(p.above(up), state);
                }
            }
            h.assertTrue(JawCrusherStructure.inspect(h.getLevel(), h.absolutePos(PROCESS), Direction.SOUTH).formed(), "Assemble the complete jaw mill");
        }

        private void buildSiliconFurnace() {
            BlockPos hot = SILICON.north();
            for (var p : BlockPos.betweenClosed(hot.offset(-1, -1, -1), hot.offset(1, 1, 1))) {
                h.setBlock(p, p.equals(hot) ? Blocks.AIR : MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            }
            h.setBlock(hot.above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(SILICON, SiliconContent.FURNACE.get().defaultBlockState().setValue(SiliconFurnaceBlock.FACING, Direction.SOUTH));
            SiliconFurnaceBlockEntity furnace = TestStackData.getBlockEntity(h, SILICON);
            h.assertTrue(furnace.inspection().formed(), "Use a separate rated silicon chamber and its real gas hood");
        }

        private IItemHandler items(BlockPos p, Direction side) {
            return TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, h.absolutePos(p), side);
        }

        private final class Ports {
            private final BlockPos pos;
            private final IItemHandler in, out;
            private final IEnergyStorage battery;

            Ports(BlockPos p) {
                pos = p;
                in = items(p, Direction.UP);
                out = items(p, Direction.DOWN);
                battery = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, h.absolutePos(p), Direction.EAST);
                h.assertTrue(in != null && out != null && battery != null, "Published ports at " + p);
            }

            void pay(int fe) {
                int before = battery.getEnergyStored();
                h.assertTrue(battery.receiveEnergy(fe, true) == fe && battery.getEnergyStored() == before
                        && battery.receiveEnergy(fe, false) == fe && battery.getEnergyStored() == before + fe,
                        "Meter " + fe + " FE exactly once at " + pos + " tick " + time);
                paid += fe;
            }

            void insert(int slot, ItemStack stack) {
                h.assertTrue(!stack.isEmpty() && stack.getCount() == 1 && in.insertItem(slot, stack.copy(), true).isEmpty()
                        && in.getStackInSlot(slot).isEmpty() && in.insertItem(slot, stack.copy(), false).isEmpty()
                        && ItemStack.matches(in.getStackInSlot(slot), stack), "Transfer a whole upstream lot into " + pos + " / " + slot);
                stack.shrink(1);
            }

            ItemStack take(int slot, MaterialLedger expected) {
                ItemStack actual = take(slot);
                h.assertTrue(read(actual).equals(expected), "Unexpected lot at " + pos + " / " + slot + ": " + read(actual) + " vs " + expected);
                return actual;
            }

            ItemStack take(int slot) {
                var preview = out.extractItem(slot, 1, true);
                h.assertTrue(!preview.isEmpty() && ItemStack.matches(preview, out.getStackInSlot(slot)),
                        "Preview one paid output at " + pos + " / " + slot + " tick " + time + " FE=" + battery.getEnergyStored());
                var actual = out.extractItem(slot, 1, false);
                h.assertTrue(ItemStack.matches(preview, actual) && out.getStackInSlot(slot).isEmpty()
                        && out.extractItem(slot, 1, false).isEmpty(), "One output only at " + pos + " / " + slot);
                return actual;
            }

            void empty() {
                h.assertTrue(battery.getEnergyStored() == 0, "No unspent FE in " + pos);
                for (var view : List.of(in, out)) for (int i = 0; i < view.getSlots(); i++) {
                    h.assertTrue(view.getStackInSlot(i).isEmpty(), "Unaccounted stock in " + pos + " / " + i);
                }
            }
        }
    }
}
