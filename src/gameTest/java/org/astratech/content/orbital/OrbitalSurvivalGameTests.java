package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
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
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.world.ForgeBiomeModifiers;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherStructure;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.registry.MaterialBlocks;

/** Actual station recipes, silver harvest, separation, water distillation and paid mirror fabrication.
 * Construction parts, upstream plants, the titanium charge, glass, frame and FE are fixtures. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OrbitalSurvivalGameTests {
    private static final BlockPos PROCESS = new BlockPos(3, 2, 6), BENCH = new BlockPos(3, 2, 3);
    private static final BlockPos SPRING = new BlockPos(6, 2, 1), PURIFIER = new BlockPos(6, 2, 3);
    private static final long COATING = 107_868_200L, TITANIUM = 47_867_000L, COOLANT = 720_000_000L;

    @GameTest(template = "empty", batch = "orbital_survival", timeoutTicks = 780)
    public static void craftStationsAndCoatDishFromNativeSilver(GameTestHelper h) {
        Line line = new Line(h);
        line.start();
        long start = h.getLevel().getGameTime();
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "Wait for the first machine tick"))
                .thenExecuteFor(716, line::tick).thenExecute(line::finish).thenSucceed();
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
        private final MineralDeposits.Deposit silver = deposit("native_silver");
        private final ItemStack glass = new ItemStack(EngineeringComponentContent.GLASS_BLANK.get());
        private final ItemStack frame = new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get());
        private final ItemStack titanium = ImpurityMaterials.create(mass("titanium", TITANIUM));
        private ItemStack controller, launcher, receiver, distillate, tails;
        private MaterialComposition source;
        private MaterialLedger rinse, expectedDish, purificationWaste;
        private Ports crusher, sorter, purification, bench;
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
                total = total.plus(MaterialProfiles.require(part));
            }
            var grid = CraftingInput.of(3, 3, cells);
            for (int i = 0; i < 9; ++i) {
                var missing = grid.removeItem(i, 1);
                h.assertTrue(!missing.isEmpty() && !recipe.matches(grid, h.getLevel()), "Require component " + i + " for " + name);
                grid.setItem(i, missing);
            }
            h.assertTrue(recipe instanceof MassAuditableRecipe && recipe.matches(grid, h.getLevel())
                    && recipe.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty), "Loaded assembly pattern for " + name);
            var built = recipe.assemble(grid, h.getLevel().registryAccess());
            h.assertTrue(ItemStack.matches(built, new ItemStack(output)) && MaterialProfiles.require(built).equals(total),
                    "Exactly one calibrated assembly for " + name);
            for (int i = 0; i < 9; ++i) grid.removeItem(i, 1);
            h.assertTrue(grid.isEmpty() && !recipe.matches(grid, h.getLevel()), "Spend every component once for " + name);
            ++assemblies;
            return built;
        }

        void start() {
            var f = SteelForgingContent.FORGED_STEEL_FRAME.get();
            var r = EngineeringItems.IRON_ROD.get();
            var w = EngineeringItems.COPPER_WIRE.get();
            var c = EngineeringComponentContent.GLASS_COOLER.get();
            var p = EngineeringItems.IRON_PLATE.get();
            var g = EngineeringItems.GOLD_WIRE.get();
            var b = EngineeringComponentContent.GLASS_BLANK.get();
            controller = assemble("orbital_workbench", OrbitalContent.ORBITAL_WORKBENCH.get(), f,r,f, w,c,w, p,g,p);
            launcher = assemble("launch_controller", OrbitalContent.LAUNCH_CONTROLLER.get(), r,b,r, w,g,w, f,c,f);
            receiver = assemble("rectenna", OrbitalContent.RECTENNA.get(), w,g,w, r,w,r, p,b,p);
            ItemStack ore;
            try (var group = new GameTestPlayers(h)) {
                var player = group.create();
                var pick = new ItemStack(Items.STONE_PICKAXE);
                player.setItemInHand(InteractionHand.MAIN_HAND, pick);
                ore = mine(player);
                h.assertTrue(pick.getDamageValue() == 1, "One survival harvest for the silver lode");
            }
            h.assertTrue(ItemStack.matches(ore, silver.stack()) && read(ore).equals(enclose(silver.ore(), silver.minerals()))
                    && silver.minerals().equals(mass("silver", 2_157_364_000L).plus(mass("silicon_dioxide", 2_640_000_000_000L))),
                    "The pick must recover the silver and all of its gangue");
            source = read(ore).plus(read(glass)).plus(read(frame)).plus(read(titanium)).elementalComposition();
            h.setBlock(SPRING.below(), Blocks.STONE);
            h.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
            h.setBlock(PURIFIER.below(), Blocks.STONE);
            h.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            MineralSpringBlockEntity spring = TestStackData.getBlockEntity(h, SPRING);
            var raw = items(SPRING, Direction.UP).extractItem(0, 1, false);
            var sample = WaterBatchPackets.require(raw);
            source = source.plus(sample.inputLedger().elementalComposition());
            h.assertTrue(sample.inputMillibuckets() == 1000 && spring.remainingMillibuckets() == 63_000,
                    "Spend one physical spring draw, not a bucket of ordinary water");
            var distillation = sample.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
            rinse = distillation.pureWater();
            purification = new Ports(PURIFIER);
            purification.insert(0, raw);
            purification.pay(200);
            buildCrusher();
            crusher = new Ports(PROCESS);
            crusher.insert(0, ore);
            crusher.pay(980);
        }

        void tick() {
            long now = h.getLevel().getGameTime();
            if (time > 0) h.assertTrue(now == lastTick + 1, "World tick gap during silver processing");
            time++;
            lastTick = now;
            switch (time) {
                case 1 -> purification.pay(200);
                case 55 -> separate();
                case 110 -> {
                    distillate = purification.take(1, rinse);
                    purificationWaste = read(purification.take(2)).plus(read(purification.take(3))).plus(read(purification.take(4)));
                    purification.empty();
                }
                case 145 -> coat();
                case 711 -> {
                    PrecisionMachineEntity machine = TestStackData.getBlockEntity(h, BENCH);
                    h.assertTrue(machine.status() == PrecisionMachineEntity.Status.POWER && machine.progress() == 559
                            && machine.paid() == 14_060 && bench.battery.getEnergyStored() == 19 && paid == 16_739
                            && read(bench.in.getStackInSlot(1)).equals(mass("silver", 18 * COATING)),
                            "A missing final FE must hold all eighteen coatings in the input");
                    for (int i = 6; i < bench.out.getSlots(); ++i) {
                        h.assertTrue(bench.out.getStackInSlot(i).isEmpty() && bench.out.extractItem(i, 1, false).isEmpty(),
                                "No mirror or complement may leave an unpaid machine");
                    }
                    bench.pay(1);
                }
            }
            if (time >= 145 && time < 172) bench.pay(512);
            if (time == 172) bench.pay(255);
        }

        private void separate() {
            var crushed = crusher.take(1, enclose(silver.crushed(), silver.minerals()));
            crusher.empty();
            h.setBlock(PROCESS, Blocks.AIR);
            h.setBlock(PROCESS, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(PROCESS.east(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(PROCESS.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(PROCESS.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(PROCESS.north(), Blocks.IRON_BLOCK);
            MineralPlantEntity bench = TestStackData.getBlockEntity(h, PROCESS);
            h.assertTrue(bench.inspect().formed(), "Form the powered sorting bench");
            sorter = new Ports(PROCESS);
            sorter.insert(0, crushed);
            sorter.pay(1_280);
        }

        private void coat() {
            var coating = sorter.take(1, mass("silver", 1_941_627_600L));
            var loss = mass("silver", 215_736_400L).plus(mass("silicon_dioxide", 2_640_000_000_000L));
            tails = sorter.take(2, enclose(MineralDeposits.TAILINGS, loss));
            h.assertTrue(read(coating).plus(loss).equals(silver.minerals()), "Recover 90 percent silver with all tailings present");
            sorter.empty();
            expectedDish = read(glass).plus(read(frame)).plus(mass("silver", COATING)).plus(read(titanium))
                    .plus(rinse.partition(COOLANT).portion());
            h.setBlock(BENCH.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(BENCH, Blocks.AIR);
            h.setBlock(BENCH.above(), Blocks.AIR);
            h.setBlock(BENCH.south().above(), Blocks.AIR);
            h.setBlock(BENCH.south(), MaterialBlocks.FILTER_HOUSING.get());
            try (var group = new GameTestPlayers(h)) {
                var player = group.create();
                var body = ((BlockItem) controller.getItem()).getBlock();
                var foundation = h.absolutePos(BENCH.below());
                player.setPos(foundation.getCenter().add(0, 2.5, -1.5));
                player.setYRot(0);
                player.setItemInHand(InteractionHand.MAIN_HAND, controller);
                var hit = new BlockHitResult(foundation.getCenter().add(0, .5, 0), Direction.UP, foundation, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), controller, InteractionHand.MAIN_HAND, hit).consumesAction()
                        && player.getMainHandItem().isEmpty() && h.getBlockState(BENCH).is(body), "Place the assembled controller at " + BENCH);
            }
            bench = new Ports(BENCH);
            bench.insert(0, glass);
            bench.insert(1, coating);
            bench.insert(2, titanium);
            bench.insert(3, distillate);
            bench.insert(4, frame);
        }

        void finish() {
            var dish = OrbitalFabrication.requireDish(bench.take(6));
            var silverLeft = bench.take(7, mass("silver", 1_833_759_400L));
            var waterLeft = bench.take(8, rinse.partition(COOLANT).remainder());
            bench.empty();
            h.assertTrue(dish.equals(expectedDish) && dish.totalMicrograms() == 2_495_875_735_200L
                    && dish.plus(read(silverLeft)).plus(read(waterLeft)).plus(read(tails)).plus(purificationWaste)
                            .elementalComposition().equals(source), "Retain the actual film, water, silver, silica and spring residue");
            h.assertTrue(assemblies == 3 && controller.isEmpty() && launcher.getCount() == 1 && receiver.getCount() == 1
                    && paid == 16_740, "Three crafted stations, one installed workbench and four exact FE charges");
            System.out.println("ORBITAL_SURVIVAL_PASS assemblies=" + assemblies + " mined=1 silver_ug=1941627600 film_ug=" + COATING
                    + " silver_left_ug=" + read(silverLeft).totalMicrograms() + " dish_ug=" + dish.totalMicrograms()
                    + " FE=" + paid + " spring_mB=1000 tailings_ug=" + read(tails).totalMicrograms());
        }

        private ItemStack mine(ServerPlayer player) {
            var world = h.getLevel();
            var center = h.absolutePos(new BlockPos(3, 0, 3));
            var p = new BlockPos((center.getX() & ~15) + 8, 48, (center.getZ() & ~15) + 8);
            var old = world.getBlockState(p);
            h.assertTrue(world.dimension() == Level.OVERWORLD && old.isAir() && p.getY() > center.getY() + 12,
                    "Require an empty overworld fixture above this isolated test");
            var key = id("lode/native_silver");
            var access = world.registryAccess();
            var configured = access.registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(key).orElseThrow();
            var placed = access.registryOrThrow(Registries.PLACED_FEATURE).getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, key));
            var modifier = (ForgeBiomeModifiers.AddFeaturesBiomeModifier) access.registryOrThrow(ForgeRegistries.Keys.BIOME_MODIFIERS)
                    .getOptional(key).orElseThrow();
            h.assertTrue(modifier.features().contains(placed) && modifier.step() == GenerationStep.Decoration.UNDERGROUND_ORES
                    && modifier.biomes().size() > 0 && placed.value().feature().value() == configured
                    && modifier.biomes().stream().allMatch(b -> b.value().getGenerationSettings().hasFeature(placed.value())),
                    "Link silver generation to real overworld biomes");
            try {
                world.setBlock(p, Blocks.STONE.defaultBlockState(), 2);
                h.assertTrue(configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), p),
                        "Generate native silver in its registered stone host");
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
