package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PhotoRelayBlock;
import org.astratech.content.precision.PhotoRelayEntity;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.precision.PrecisionStation;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Finite metalworking stock, one shop, three harvested deposits and a working photo relay. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OpticalRouteGameTests {
    private OpticalRouteGameTests() { }

    @GameTest(template = "optical_workshop", batch = "survival_optical_route", timeoutTicks = OpticalSteamShop.LIMIT)
    public static void steamWorkshopThroughThreeOresToWorkingPhotoRelay(GameTestHelper h) {
        var players = new GameTestPlayers(h);
        try {
            var route = new Route(h, players);
            FirstComponentShop.schedule(route);
            route.start();
        } catch (RuntimeException | Error failure) { players.close(); throw failure; }
    }

    private static MaterialLedger amount(String id, long ug) { return MineralDeposits.amount(id, ug); }
    private static MaterialLedger enclose(MaterialIdentity id, MaterialLedger children) {
        return MaterialLedger.of(MaterialLot.mixture(id, children), children.totalMicrograms());
    }
    private static MineralDeposits.Deposit deposit(String name) {
        return MineralDeposits.deposits().stream().filter(d -> d.key().equals(name)).findFirst().orElseThrow();
    }

    private static final class Route extends OpticalSteamShop {
        static final BlockPos QUARRY = new BlockPos(4, 2, 6), OVEN = new BlockPos(3, 2, 7);
        static final BlockPos SCALE = new BlockPos(7, 2, 4), EYE = new BlockPos(2, 2, 9);
        final Item iron = Items.IRON_INGOT, copper = Items.COPPER_INGOT, gold = Items.GOLD_INGOT;
        final Item goldRod = EngineeringItems.GOLD_ROD.get(), goldWire = EngineeringItems.GOLD_WIRE.get();
        final Item saw = EngineeringItems.IRON_WIRE.get(), glass = EngineeringComponentContent.GLASS_BLANK.get();
        final Item formed = EngineeringComponentContent.FORMED_COOLER.get(), cooler = EngineeringComponentContent.GLASS_COOLER.get();
        final Item green = EngineeringComponentContent.GREEN_CARBON.get(), carbon = EngineeringComponentContent.BAKED_CARBON_ANODE.get();
        final Item binder = EngineeringComponentContent.SUGAR_BINDER.get();
        final Item refractory = MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get().asItem();
        final Item steel = MaterialBlocks.STEEL_STRUCTURE_BLOCK.get().asItem();
        final Item shell = MineralProcessingContent.CRUSHER_FRAME.get().asItem(), jaw = MineralProcessingContent.CRUSHER_JAW.get().asItem();
        final Item mill = MineralProcessingContent.HAND_JAW_CRUSHER.get().asItem();
        final Item bench = MaterialBlocks.RESIDUE_SORTING_BENCH.get().asItem();
        final Item kiln = MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().asItem(), smelter = SiliconContent.FURNACE.get().asItem();
        final Item puller = PrecisionContent.CRYSTAL_PULLER.get().asItem(), aligner = PrecisionContent.CONTACT_ALIGNER.get().asItem();
        final Item relay = PrecisionContent.PHOTO_RELAY.get().asItem();
        final Item scale = MaterialBlocks.PROCESS_SCALE.get().asItem(), head = MaterialBlocks.PORTIONING_UNIT.get().asItem();
        final MineralDeposits.Deposit blue = deposit("chalcanthite"), oxide = deposit("rutile");
        final MaterialLedger quartz = GeologyMaterials.quartzOreSourceBatch().materialLedger(1);
        final List<MaterialLedger> tails = new ArrayList<>();
        ItemStack fixture, mask, printed, planks;
        MaterialLedger electrodeWater, flowWater, bulkQuartz, measured, concentrate, salt, water, copperLot, glassLot, anode, film, substrate;
        MaterialComposition sandBill;
        FurnaceBlockEntity oven;
        long glassStart;
        int samples;
        final List<Item> ores = new ArrayList<>();

        Route(GameTestHelper h, GameTestPlayers players) { super(h, players); }

        @Override void continueShop() {
            inputs();
            charcoal();
            parts();
            line(9);
            furnace();
            supplyPower(PURIFIER, "components", Direction.SOUTH, 467, 22_400);
            tooling();
            ore("quartz_granite_contact_vein", Blocks.GRANITE, quartz);
            ore("lode/chalcanthite", Blocks.SANDSTONE, enclose(blue.ore(), blue.minerals()));
            ore("lode/rutile", Blocks.CLAY, enclose(oxide.ore(), oxide.minerals()));
            after(4, this::assemble);
            after(4, this::build);
            supplyPower(JAW, "crusher", Direction.SOUTH, 62, 2_940);
            crush();
            after(4, this::weigh);
            glassBlank();
            supplyPower(SORT, "sorter", Direction.SOUTH, 67, 3_200);
            sort();
            supplyPower(DRY, "calciner", Direction.SOUTH, 134, 6_400);
            dry();
            supplyPower(REDUCE, "silicon", Direction.SOUTH, 267, 12_800);
            reduce();
            supplyPower(PULL, "puller", Direction.SOUTH, 360, 17_280);
            grow();
            supplyPower(PRINT, "aligner", Direction.NORTH, 300, 14_400);
            expose();
            lamp();
            after(6, this::finishRoute);
        }

        private void supply(Item item, int count) {
            var real = new ItemStack(item, count);
            credit(real);
            keep(real);
        }
        private MaterialLedger pureWater(long ug) {
            var result = lots(s -> ImpurityMaterials.contents(s).filter(v -> v.totalMicrograms() == ug
                    && v.amountsMicrograms().keySet().stream().allMatch(k -> k.identity().equals(MaterialCatalog.WATER))).isPresent());
            require(result.totalMicrograms() == ug, "One original water packet of " + ug);
            return result;
        }
        private void inputs() {
            after(4, () -> {
                phase("finite optical stock");
                for (int x = 0; x < 20; ++x) for (int z = 0; z < 14; ++z)
                    if (x > 6 || z > 6) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                exact(iron, 0); exact(copper, 0); exact(Items.CHARCOAL, 0); exact(carrier, 1);
                electrodeWater = pureWater(18_000_000_000L);
                flowWater = pureWater(72_000_000_000L);
                supply(iron, 18); supply(copper, 6); supply(gold, 1); supply(frame, 12);
                supply(Items.SUGAR, 2); supply(Items.DIAMOND, 1); supply(Items.OAK_LOG, 4);
                stand(QUARRY.west());
                checkpoint("finite optical metal stock", true);
            });
            for (int i = 0; i < 10; ++i) quarry(Blocks.STONE, pick, Items.COBBLESTONE, 1);
            for (int i = 0; i < 5; ++i) quarry(Blocks.CLAY, null, Items.CLAY_BALL, 4);
            for (int i = 0; i < 15; ++i) quarry(Blocks.SAND, null, Items.SAND, 1);
            foodBreak();
        }
        private void quarry(Block source, Item tool, Item item, int count) {
            after(3, () -> {
                require(h.getBlockState(QUARRY).isAir(), "One new source block");
                h.setBlock(QUARRY, source);
                dig(QUARRY, tool, item, count, true);
            });
        }
        private void charcoal() {
            after(4, () -> {
                phase("second charcoal for reduction");
                stand(STAND);
                place(WORK, hearth);
                spend(WORK, take(pot));
            });
            after(4, () -> spend(WORK, sand()));
            after(4, () -> {
                spend(WORK, take(Items.OAK_LOG, 3));
                atmosphere(HearthMaterials.oxygen());
            });
            for (int i = 0; i < 4; ++i) after(i == 0 ? 4 : 64, () -> tool(WORK, tube, 0));
            after(64, () -> {
                require(collect(WORK, false).stream().anyMatch(HearthCopper::fuel)
                        && lots(HearthMaterials::sand).equals(sandDose.times(40)), "One new retort batch from the original temper");
                exact(Items.CHARCOAL, 1); exact(pot, 1); exact(tube, 1); exact(Items.OAK_LOG, 1);
                checkpoint("one intact reduction charcoal", true);
            });
            dismantle(WORK, pick, hearth);
        }
        private void parts() {
            for (int i = 0; i < 4; i++) form("iron_plate", iron, 20, ironPlate, 2);
            form("iron_rod", iron, 10, ironRod, 4);
            form("iron_wire", ironRod, 10, saw, 2);
            form("copper_plate", copper, 20, copperPlate, 2);
            for (int i = 0; i < 2; ++i) form("copper_rod", copper, 10, rod, 4);
            for (int i = 0; i < 7; ++i) form("copper_wire", rod, 10, wire, 2);
            form("gold_rod", gold, 10, goldRod, 4);
            form("gold_wire", goldRod, 10, goldWire, 2);
            after(4, () -> {
                phase("press parts and first refractory assembly");
                require(handSteps == 310, "230 new strokes on the inherited hand press");
                exact(ironPlate, 8); exact(wire, 14); exact(ironRod, 5); exact(copperPlate, 2);
                table(kiln, brick, wire, brick, iron, iron, iron, null, wire);
                exact(brick, 0);
                checkpoint("calciner made with the two inherited bricks", true);
            });
        }

        private FurnaceMenu openFurnace() {
            stand(OVEN.west());
            click(OVEN);
            require(player.containerMenu instanceof FurnaceMenu && player.containerMenu.stillValid(player)
                    && player.containerMenu.getCarried().isEmpty(), "Use the real furnace");
            return (FurnaceMenu) player.containerMenu;
        }
        private void fill(FurnaceMenu menu, int index, ItemStack stock) {
            var expected = stock.copy();
            require(!menu.getSlot(index).hasItem() && menu.getSlot(index).mayPlace(stock), "Available furnace input");
            menu.setCarried(stock);
            menu.clicked(index, 0, ClickType.PICKUP, player);
            require(menu.getCarried().isEmpty() && ItemStack.matches(oven.getItem(index), expected), "Paid charge at " + index);
        }
        private void furnace() {
            after(4, () -> {
                phase("six sand glass blanks");
                var c = Items.COBBLESTONE;
                table(Items.FURNACE, c, c, c, c, null, c, c, c, c);
                hand(Items.OAK_PLANKS, 4, Items.OAK_LOG);
                stand(OVEN.west());
                place(OVEN, Items.FURNACE);
                oven = TestStackData.getBlockEntity(h, OVEN);
                var furnace = openFurnace();
                var sand = take(Items.SAND, 6);
                var wood = take(Items.OAK_PLANKS, 4);
                sandBill = mass(sand);
                planks = wood.copy();
                fill(furnace, 0, sand);
                fill(furnace, 1, wood);
                player.closeContainer();
                glassStart = h.getTick();
            });
            for (int j = 1; j <= 1201; ++j) {
                int tick = j;
                after(1, () -> {
                    int done = tick / 200, burn = tick > 1200 ? 0 : 300 - (tick - 1) % 300;
                    var saved = oven.saveWithoutMetadata();
                    require(h.getTick() - glassStart == tick && saved.getInt("BurnTime") == burn
                            && saved.getInt("CookTime") == (done == 6 ? 0 : tick % 200)
                            && h.getBlockState(OVEN).getValue(FurnaceBlock.LIT) == (burn > 0)
                            && oven.getItem(0).getCount() == 6 - done && oven.getItem(1).getCount() == Math.max(0, 3 - (tick - 1) / 300)
                            && oven.getItem(2).getCount() == done, "Actual smelting and fuel at " + tick);
                });
            }
            after(1, () -> {
                var furnace = openFurnace();
                furnace.clicked(2, 0, ClickType.PICKUP, player);
                var batch = furnace.getCarried();
                furnace.setCarried(ItemStack.EMPTY);
                require(batch.is(Items.GLASS) && batch.getCount() == 6 && mass(batch).equals(sandBill)
                        && oven.isEmpty() && mass(planks).totalMicrograms() == 700_000_000_000L, "One cooled six-sand melt");
                player.closeContainer();
                keep(batch);
                accountOpticalFurnaceFuel(planks);
                for (int i = 0; i < 6; ++i) hand(glass, 1, Items.GLASS);
                for (int i = 0; i < 2; ++i) hand(binder, 1, Items.SUGAR);
                stand(STAND);
                checkpoint("six glass blanks", true);
                LOG.info("OPTICAL_GLASS tick={} sand=6 planks=4 blanks=6 charge={} exported={}", h.getTick(),
                        sandBill.totalMicrograms(), mass(planks).totalMicrograms());
            });
        }

        private void select(Mode mode) {
            stand(STAND);
            for (int i = 0; i < Mode.values().length && station.mode() != mode; ++i) {
                var next = station.mode().next();
                require(collect(PURIFIER, true).isEmpty() && station.mode() == next, "Manual selection of " + next);
            }
            require(station.mode() == mode && station.progress() == 0, "Idle workstation ready for " + mode);
        }
        private void component(Mode mode, String name, Input input, Output output) {
            job(PURIFIER, name, p -> { select(mode); return input.load(p); }, output, new Stage(mode.name(), mode.ticks, 16));
        }
        private void tooling() {
            for (int i = 1; i <= 2; ++i) {
                component(Mode.CARBON_PRESS, "press_" + i, p -> feed(lot(fuel), take(binder), lot(electrodeWater)), p -> {
                    fuel = fuel.partition(2_040_000_000L).remainder();
                    electrodeWater = electrodeWater.partition(18_000_000L).remainder();
                    keep(p.product(3, fuel));
                    p.receive(4, green);
                    keep(p.product(5, electrodeWater));
                });
                component(Mode.CARBON_BAKE, "bake_" + i, p -> feed(take(green)), p -> {
                    p.receive(3, carbon);
                    keep(p.product(4, amount("water", 216_000_000L)));
                });
                component(Mode.COOLER_FORM, "shape_" + i, p -> feed(take(glass)), p -> p.receive(3, formed));
                component(Mode.COOLER_WATER, "flow_" + i, p -> feed(take(formed), ItemStack.EMPTY, lot(flowWater)), p -> {
                    p.receive(3, cooler);
                    keep(p.product(4, flowWater));
                });
            }
        }

        private BlockPos sampleAt;
        private Item harvested;
        private void ore(String key, Block host, MaterialLedger expected) {
            after(5, () -> {
                phase("harvest " + key);
                var world = h.getLevel();
                var centre = pos(STAND);
                boolean placer = host == Blocks.CLAY;
                var site = new BlockPos((centre.getX() & ~15) + 8, placer ? 82 : 48, (centre.getZ() & ~15) + 8);
                sampleAt = site.subtract(pos(BlockPos.ZERO));
                require(pos(sampleAt).equals(site) && world.dimension() == Level.OVERWORLD && site.getY() > centre.getY() + 12,
                        "Use an isolated, unrotated overworld fixture");
                for (var cell : sampleCells()) require(h.getBlockState(cell).isAir(), "Unoccupied high deposit fixture");
                var feature = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                        .getOptional(ResourceLocation.fromNamespaceAndPath("astratech", key)).orElseThrow();
                world.setBlock(site, host.defaultBlockState(), 2);
                if (host == Blocks.GRANITE) world.setBlock(site.above(), Blocks.STONE.defaultBlockState(), 2);
                if (placer) require(world.getHeight(Heightmap.Types.OCEAN_FLOOR, site.getX(), site.getZ()) == site.getY() + 1,
                        "Surface rutile placer in clay");
                require(feature.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), placer ? site.below(16) : site),
                        "The registered feature places " + key);
                harvested = world.getBlockState(site).getBlock().asItem();
                require(harvested != host.asItem() && (host != Blocks.GRANITE || harvested == GeologyContent.QUARTZ_ORE_ITEM.get()),
                        "Generate one pit on the requested host");
                if (host == Blocks.GRANITE) world.setBlock(site.above(), Blocks.AIR.defaultBlockState(), 2);
                // The isolated shelf catches the actual drop during its normal pickup delay.
                for (int x = -1; x <= 1; ++x) for (int z = -1; z <= 1; ++z)
                    world.setBlock(site.offset(x, -1, z), Blocks.STONE.defaultBlockState(), 2);
                stand(sampleAt.south());
                dig(sampleAt, pick, harvested, 1, true);
            });
            after(3, () -> {
                var rock = take(harvested);
                require(read(rock).equals(expected) && h.getBlockState(sampleAt).isAir()
                        && h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos(sampleAt)).inflate(2)).isEmpty(),
                        "The survival drop carries the exact deposit lot for " + key);
                ores.add(harvested);
                keep(rock);
                stand(STAND);
                for (var cell : sampleCells()) {
                    if (cell.getY() == sampleAt.getY() - 1) h.getLevel().setBlock(pos(cell), Blocks.AIR.defaultBlockState(), 2);
                    require(h.getBlockState(cell).isAir(), "Restore the empty high fixture");
                }
                LOG.info("OPTICAL_ORE tick={} sample={} key={} ug={}", h.getTick(), ++samples, key, expected.totalMicrograms());
                checkpoint("ore " + key, false);
            });
        }
        private List<BlockPos> sampleCells() {
            var cells = new ArrayList<>(List.of(sampleAt, sampleAt.above(), sampleAt.south(), sampleAt.south().above()));
            for (int x = -1; x <= 1; ++x) for (int z = -1; z <= 1; ++z) cells.add(sampleAt.offset(x, -1, z));
            return cells;
        }

        private void assemble() {
            phase("finite assembly");
            for (int i = 0; i < 2; i++) hand(shell, 1, Items.COBBLESTONE);
            hand(jaw, 2, shell);
            table(mill, null, jaw, null, iron, shell, iron, null, copperPlate);
            table(bench, ironPlate, wire, ironPlate, iron, ironRod, iron, null, wire);
            table(smelter, ironPlate, brick, ironPlate, iron, wire, iron, null, iron);
            table(scale, ironPlate, ironPlate, ironPlate, null, ironRod, null, wire, copperPlate, wire);
            table(head, iron, iron, copper, copper, wire, glass);
            table(puller, frame, cooler, frame, wire, glass, wire, saw, Items.DIAMOND, saw);
            table(aligner, carbon, glass, carbon, wire, cooler, wire, frame, goldWire, frame);
            table(relay, null, glass, null, null, goldWire, null, wire, ironPlate, wire);
            table(steel, frame, frame, frame, frame, null, frame, frame, frame, frame);
            table(refractory, brick, brick, brick, brick, iron, brick, brick, brick, brick);
            exact(iron, 0); exact(copper, 1); exact(gold, 0); exact(rod, 1); exact(ironRod, 3);
            exact(goldRod, 3); exact(jaw, 1); exact(glass, 0); exact(brick, 0); exact(wire, 0);
            checkpoint("optical controllers and bases", true);
        }

        private void build() {
            phase("installed equipment and inspected civil works");
            // External plant consists only of fixed parts. All powered controllers and the scale are crafted above.
            String[][] layers = {{"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
                    {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"}, {".....", ".FhF.", ".....", ".....", "....."}};
            int frameCount = 0;
            for (int back = 0; back < 5; ++back) for (int right = -2; right <= 2; ++right) {
                var at = JAW.east(right).south(back);
                h.setBlock(at.below(), Blocks.COBBLESTONE);
                for (int up = 0; up < 3; ++up) {
                    char c = layers[up][4 - back].charAt(right + 2);
                    require(h.getBlockState(at.above(up)).isAir(), "Vacant crusher plot");
                    if (c == '.' || c == 'C') continue;
                    if (c == 'F') ++frameCount;
                    var state = switch (c) {
                        case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get().defaultBlockState();
                        case 'J' -> MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState()
                                .setValue(CrusherJawBlock.FACING, right < 0 ? Direction.EAST : Direction.WEST);
                        case 'S' -> MineralProcessingContent.SIZING_SCREEN.get().defaultBlockState();
                        case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
                        case 'h' -> MineralProcessingContent.FEED_HOPPER.get().defaultBlockState();
                        case 'f' -> MineralProcessingContent.FINE_CHUTE.get().defaultBlockState();
                        case 'c' -> MineralProcessingContent.COARSE_CHUTE.get().defaultBlockState();
                        default -> throw new IllegalStateException("Unknown part " + c);
                    };
                    h.setBlock(at.above(up), state);
                }
            }
            stand(JAW.north());
            mount(JAW, mill, Direction.NORTH);
            JawCrusherBlockEntity crusher = TestStackData.getBlockEntity(h, JAW);
            require(crusher.structureInspection().formed(), "Complete jaw crusher");
            stand(SORT.north());
            mount(SORT, bench, Direction.NORTH);
            h.setBlock(SORT.west(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(SORT.east(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(SORT.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(SORT.south(), Blocks.IRON_BLOCK);
            MineralPlantEntity screen = TestStackData.getBlockEntity(h, SORT);
            require(screen.inspect().formed(), "Complete sorting bench");
            chamber(REDUCE, false);
            chamber(DRY, true);
            stand(SCALE.south());
            mount(SCALE, scale, Direction.NORTH);
            mount(SCALE.above(), head, Direction.NORTH);
            require(h.getBlockState(FILTER).is(MaterialBlocks.FILTER_HOUSING.get()) && h.getBlockState(FILTER.above()).isAir(),
                    "Original pressure-tested filter between both benches");
            stand(PULL.east());
            placeBase(PULL, refractory);
            mount(PULL, puller, Direction.NORTH);
            stand(PRINT.east());
            placeBase(PRINT, steel);
            mount(PRINT, aligner, Direction.SOUTH);
            require(PrecisionStation.CRYSTAL.inspect(h.getLevel(), pos(PULL), Direction.NORTH) == PrecisionStation.Fault.READY
                    && PrecisionStation.ALIGNER.inspect(h.getLevel(), pos(PRINT), Direction.SOUTH) == PrecisionStation.Fault.READY,
                    "Both benches draw through the one original filter");
            stand(EYE.east());
            mount(EYE, relay, Direction.NORTH);
            h.setBlock(EYE.north(), Blocks.GLOWSTONE);
            h.setBlock(EYE.south(), Blocks.REDSTONE_LAMP);
            checkLamp(false, false);
            LOG.info("OPTICAL_BUILD tick={} controllers=7 scale=1 relay=1 filter=1 frames={} jaws=2 bed=25 screens=2 pairs=2 "
                    + "hopper=1 drive=1 iron_block=1 kiln=24 refractory=24 hoods=2", h.getTick(), frameCount);
            checkpoint("assembled plant", true);
        }
        private void placeBase(BlockPos at, Item body) {
            var site = at.below();
            require(h.getBlockState(site).is(Blocks.STONE) && h.getBlockState(site.east()).is(Blocks.STONE), "Existing support");
            h.setBlock(site, Blocks.AIR);
            place(site, body, new BlockHitResult(pos(site).getCenter().add(.5,0,0), Direction.WEST, pos(site.east()), false), true);
        }
        private void chamber(BlockPos at, boolean base) {
            var centre = at.south().above(base ? 1 : 0);
            Block lining = base ? ModContent.KILN_BRICKS.get() : MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get();
            int count = 0;
            for (var p : BlockPos.betweenClosed(centre.offset(-1, -1, -1), centre.offset(1, 1, 1))) {
                if (p.equals(at) || p.equals(centre)) continue;
                if (p.equals(centre.above())) h.setBlock(p, ChemistryContent.LIME_KILN_GAS_HOOD.get());
                else { h.setBlock(p, lining); ++count; }
            }
            require(count == 24 && h.getBlockState(centre).isAir(), "Sealed single-cell chamber");
            stand(at.north());
            mount(at, base ? kiln : smelter, Direction.NORTH);
            if (base) {
                MineralPlantEntity plant = TestStackData.getBlockEntity(h, at);
                require(plant.inspect().formed(), "Complete calciner");
            } else {
                SiliconFurnaceBlockEntity silicon = TestStackData.getBlockEntity(h, at);
                require(silicon.inspection().formed(), "Complete rated reduction furnace");
            }
        }

        private void retain(ItemStack original, String label) {
            var actual = read(original);
            require(original.getCount() == 1 && ImpurityMaterials.requireContents(original).equals(actual), "Intact tail packet " + label);
            tails.add(actual);
            String hash;
            try {
                var data = original.save(new CompoundTag()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
            } catch (java.security.NoSuchAlgorithmException missing) { throw new IllegalStateException(missing); }
            LOG.info("OPTICAL_LOT index={} name={} ug={} roots={} snbt_sha256={}", tails.size(), label, actual.totalMicrograms(),
                    actual.amountsMicrograms().size(), hash);
            keep(original);
        }
        private void crush() {
            job(JAW, "jaw_quartz", p -> feed(take(ores.get(0))), p -> {
                bulkQuartz = amount("silicon_dioxide", 2_120_000_000_000L);
                keep(p.product(1, bulkQuartz));
                retain(p.product(2, amount("calcium_carbonate", 530_000_000_000L)), "calcite");
            }, new Stage("jaw", 49, 20));
            job(JAW, "jaw_chalcanthite", p -> feed(take(ores.get(1))),
                    p -> keep(p.product(1, enclose(blue.crushed(), blue.minerals()))), new Stage("jaw", 49, 20));
            job(JAW, "jaw_rutile", p -> feed(take(ores.get(2))),
                    p -> keep(p.product(1, enclose(oxide.crushed(), oxide.minerals()))), new Stage("jaw", 49, 20));
        }
        private void weigh() {
            phase("hand metering on the built scale");
            stand(SCALE.south());
            for (int i = 0; i < MeteringProgram.QUARTZ.ordinal(); ++i) click(SCALE.above());
            var expected = bulkQuartz.partition(60_000_000L);
            spend(SCALE, lot(bulkQuartz));
            ProcessScaleEntity instrument = TestStackData.getBlockEntity(h, SCALE);
            require(instrument.signal() == 15, "Metered head accepts actual jaw output");
            click(SCALE);
            var output = items(SCALE, Direction.DOWN);
            var dose = output.extractItem(1, 1, false);
            measured = read(dose);
            require(measured.equals(expected.portion()) && output.extractItem(1, 1, false).isEmpty(), "Exactly one 60 g cut");
            keep(dose);
            var tail = collect(SCALE, true);
            bulkQuartz = expected.remainder();
            require(tail.size() == 1 && read(tail.get(0)).equals(bulkQuartz)
                    && items(SCALE, Direction.NORTH).getStackInSlot(0).isEmpty(), "Return the physical glass feed");
            checkpoint("quartz cut", true);
        }
        private void glassBlank() {
            component(Mode.QUARTZ_GLASS, "quartz_glass", p -> feed(lot(bulkQuartz)), p -> {
                var expected = bulkQuartz.partition(1_620_000_000_000L);
                var cut = p.takeOutput(3);
                glassLot = read(cut);
                require(cut.is(glass) && glassLot.totalMicrograms() == 1_620_000_000_000L
                        && glassLot.elementalComposition().equals(expected.portion().elementalComposition()), "The mask blank comes from the actual quartz remainder");
                keep(cut);
                retain(p.product(4, expected.remainder()), "glass_feed");
            });
        }
        private void sort() {
            job(SORT, "sort_chalcanthite", p -> feed(lot(enclose(blue.crushed(), blue.minerals()))), p -> {
                concentrate = amount("chalcanthite", 110_500_000_000L);
                var waste = amount("chalcanthite", 19_500_000_000L).plus(amount("silicon_dioxide", 2_508_000_000_000L));
                require(concentrate.plus(waste).equals(blue.minerals()), "Optical losses preserve the original deposit");
                keep(p.product(1, concentrate));
                retain(p.product(2, enclose(MineralDeposits.TAILINGS, waste)), "blue_tail");
            }, new Stage("optical", 120, 16));
            job(SORT, "sort_rutile", p -> feed(lot(enclose(oxide.crushed(), oxide.minerals()))), p -> {
                film = amount("rutile", 79_068_330_000L);
                var waste = amount("rutile", 8_785_370_000L).plus(amount("silicon_dioxide", 2_100_000_000_000L));
                require(film.plus(waste).equals(oxide.minerals()), "Gravity losses preserve the original placer");
                keep(p.product(1, film));
                retain(p.product(2, enclose(MineralDeposits.TAILINGS, waste)), "rutile_tail");
            }, new Stage("gravity", 80, 16));
        }
        private void dry() {
            job(DRY, "dehydrate", p -> feed(lot(concentrate)), p -> {
                salt = amount("copper_sulfate", 70_720_000_000L);
                water = amount("water", 39_780_000_000L);
                keep(p.product(2, salt));
                keep(p.product(3, water));
            }, new Stage("dry", 200, 32));
        }
        private void reduce() {
            job(REDUCE, "reduction", p -> {
                var residue = lot(fuel);
                require(ItemStack.matches(residue, p.inlet.insertItem(1, residue.copy(), true))
                        && ItemStack.matches(residue, p.inlet.insertItem(1, residue.copy(), false))
                        && p.inlet.getStackInSlot(1).isEmpty(), "The split boiler tail cannot replace the intact reduction charcoal");
                keep(residue);
                var fresh = take(Items.CHARCOAL);
                require(HearthCopper.fuel(fresh), "Only the intact second retort charge enters the reduction furnace");
                return feed(lot(measured), fresh);
            }, p -> {
                keep(p.product(2, amount("silicon", 28_000_000L)));
                retain(p.product(3, amount("carbon_monoxide", 56_000_000L)), "co");
                retain(p.product(4, amount("carbon", 377_976_000_000L)), "carbon");
                retain(p.product(5, amount("silicon_dioxide", 30_000_000_000L)), "ash");
            }, new Stage("reduction", 400, 32));
        }

        private void grow() {
            job(PULL, "crystal", p -> {
                var original = take(carrier);
                fixture = original.copy();
                var wash = lot(distilled);
                require(read(wash).equals(distilled) && distilled.totalMicrograms() == 997_211_790L,
                        "Use the original spring distillate");
                return feed(lot(amount("silicon", 28_000_000L)), wash, original);
            }, p -> {
                var loaded = p.takeOutput(6);
                substrate = CrystalProcess.requireSubstrate(loaded);
                require(substrate.equals(amount("silicon", 20_000_000L))
                        && mass(loaded).equals(mass(fixture).plus(substrate.elementalComposition())), "Mounted paid silicon");
                keep(loaded);
                var wash = distilled.partition(18_000_000L);
                retain(p.product(7, amount("silicon", 4_000_000L)), "trimmings");
                retain(p.product(8, amount("silicon", 4_000_000L).plus(wash.portion())), "slurry");
                retain(p.product(9, wash.remainder()), "distillate");
            }, new Stage("float_zone", 160, 32), new Stage("directional_growth", 200, 32),
                    new Stage("wire_saw", 100, 32), new Stage("lapping", 80, 32));
        }
        private void expose() {
            job(PRINT, "mask", p -> {
                var stock = take(copper);
                copperLot = read(stock);
                var pane = take(glass);
                require(read(pane).equals(glassLot), "The single quartz-melt blank");
                return feed(pane, stock, ItemStack.EMPTY, ItemStack.EMPTY, lot(water));
            }, p -> {
                var window = glassLot.partition(120_000_000L);
                var rim = copperLot.partition(40_000_000L);
                var original = p.takeOutput(6);
                require(OpticsProcess.isMask(original) && OpticsProcess.maskLedger(original).equals(window.portion().plus(rim.portion())),
                        "The machined mask retains the physical glass and copper cuts");
                mask = original.copy();
                keep(original);
                anode = rim.remainder();
                keep(p.product(7, anode));
                retain(p.product(8, window.remainder()), "window");
                keep(p.product(9, water));
            }, new Stage("glass_lap", 100, 16), new Stage("mask_rule", 120, 24), new Stage("mask_clean", 40, 8));
            job(PRINT, "print", p -> feed(take(PrecisionContent.LOADED_CARRIER.get()), take(PrecisionContent.CONTACT_MASK.get()),
                    lot(film), lot(salt), lot(water), lot(anode)), p -> {
                var coating = film.partition(79_867L);
                var finger = anode.partition(64_000L);
                var solute = salt.partition(8_000_000L);
                var solvent = water.partition(72_000_000L);
                var array = p.takeOutput(6);
                var returned = p.takeOutput(7);
                var tool = p.takeOutput(8);
                var actual = OpticsProcess.arrayLedger(array);
                require(OpticsProcess.isArray(array) && actual.equals(substrate.plus(coating.portion()).plus(finger.portion()))
                        && actual.totalMicrograms() == 20_143_867L && mass(array).equals(actual.elementalComposition())
                        && ItemStack.matches(fixture, returned) && ItemStack.matches(mask, tool), "Array and original empty carrier and mask");
                printed = array.copy();
                keep(array); keep(returned); keep(tool);
                retain(p.product(9, solute.portion().plus(solvent.portion())), "bath");
                retain(p.product(10, coating.remainder()), "titania");
                retain(p.product(11, finger.remainder()), "anode");
                retain(p.product(12, solute.remainder()), "salt");
                retain(p.product(13, solvent.remainder()), "solvent");
                LOG.info("OPTICAL_ARRAY tick={} total={} silicon={} film={} copper={} fixture=1 mask=1 tails={}", h.getTick(),
                        actual.totalMicrograms(), substrate.totalMicrograms(), coating.portion().totalMicrograms(),
                        finger.portion().totalMicrograms(), tails.size());
            }, new Stage("titania_film", 120, 24), new Stage("mask_align", 40, 12), new Stage("uv_expose", 80, 32),
                    new Stage("copper_develop", 160, 20), new Stage("carrier_release", 40, 12));
        }

        private void checkLamp(boolean installed, boolean on) {
            var relayState = h.getBlockState(EYE);
            PhotoRelayEntity sensor = TestStackData.getBlockEntity(h, EYE);
            require(relayState.getValue(PhotoRelayBlock.FACING) == Direction.NORTH
                    && relayState.getValue(PhotoRelayBlock.INSTALLED) == installed
                    && relayState.getValue(PhotoRelayBlock.POWER) == (on ? 15 : 0)
                    && h.getBlockState(EYE.south()).getValue(BlockStateProperties.LIT) == on
                    && (installed ? ItemStack.matches(sensor.array(), printed) : sensor.array().isEmpty()),
                    "Only the actual fitted array can switch the rear lamp at " + h.getTick());
        }
        private void lamp() {
            after(4, () -> {
                phase("working relay");
                stand(EYE.east());
                checkLamp(false, false);
                var original = take(PrecisionContent.PHOTO_ARRAY.get());
                require(ItemStack.matches(original, printed), "Use the freshly printed array");
                spend(EYE, original);
                checkLamp(true, true);
                h.setBlock(EYE.north(), Blocks.STONE);
            });
            after(10, () -> {
                checkLamp(true, false);
                h.setBlock(EYE.north(), Blocks.SEA_LANTERN);
            });
            after(10, () -> {
                checkLamp(true, true);
                var out = collect(EYE, true);
                require(out.size() == 1 && ItemStack.matches(printed, out.get(0)) && collect(EYE, true).isEmpty(),
                        "Eject the fitted array exactly once");
            });
            after(10, () -> {
                checkLamp(false, false);
                LOG.info("OPTICAL_RELAY tick={} power=0,15,0,15,0 installed=0,1,1,1,0 copies=1", h.getTick());
            });
        }
        private void finishRoute() {
            phase("one shop from pottery to optical control");
            finishPower();
            MineralSpringBlockEntity spring = TestStackData.getBlockEntity(h, SPRING);
            require(spring.remainingMillibuckets() == 63_000 && inventoryLot(distilled).equals(MaterialLedger.EMPTY)
                    && pureWater(216_000_000_000L).totalMicrograms() == 216_000_000_000L
                    && pureWater(72_000_000_000L).equals(flowWater) && pureWater(17_964_000_000L).equals(electrodeWater)
                    && inventoryLot(amount("water", 216_000_000L)).totalMicrograms() == 432_000_000L,
                    "One spring draw, both flow tests, both electrode cuts and two condensed water packets");
            require(samples == 3 && tails.size() == 16 && lots(HearthMaterials::sand).equals(sandDose.times(40)),
                    "All measured deposits, side streams and unused temper");
            for (var tail : tails) require(inventoryLot(tail).equals(tail), "Retain each exact downstream packet once " + tail);
            for (var ore : ores) { exact(ore, 0); sourceCount(ore, 1); }
            sourceCount(iron, 33); sourceCount(copper, 13); sourceCount(gold, 1); sourceCount(frame, 14);
            sourceCount(Items.SUGAR, 2); sourceCount(Items.DIAMOND, 1); sourceCount(Items.OAK_LOG, 13);
            sourceCount(Items.SAND, 31); sourceCount(Items.CLAY_BALL, 52); sourceCount(Items.COBBLESTONE, 11);
            for (var item : List.of(iron, copper, gold, saw, glass, formed, cooler, green, carbon, binder, goldWire, frame,
                    ironPlate, copperPlate, wire, shell, brick, mill, bench, smelter, kiln, relay, scale, head, steel, refractory,
                    aligner, puller, engineItem, generatorItem, Items.OAK_LOG, Items.OAK_PLANKS, Items.GLASS, Items.SAND,
                    Items.COBBLESTONE, Items.CHARCOAL, Items.DIAMOND, Items.SUGAR, PrecisionContent.LOADED_CARRIER.get())) exact(item, 0);
            exact(carrier, 1); exact(PrecisionContent.CONTACT_MASK.get(), 1); exact(PrecisionContent.PHOTO_ARRAY.get(), 1);
            exact(rod, 1); exact(ironRod, 3); exact(goldRod, 3); exact(jaw, 1); exact(mix, 2); exact(Items.CLAY_BALL, 2);
            wear(pick, 57); wear(drill, 1);
            require(h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos(BlockPos.ZERO.above()),
                    pos(new BlockPos(20, 7, 14)))).isEmpty(), "No loose drops anywhere on the larger test plot");
            checkpoint("relay unloaded", true);
            LOG.info("OPTICAL_ROUTE tick={} ores=3 iron=18 copper=6 gold=1 frames=12 sugar=2 diamond=1 logs=4 clay=20 sand=15 "
                    + "cobble=10 charcoal=1 strokes=230 pick=57 water={} wet={} baked=432000000 tails={} array={} external_FE=0",
                    h.getTick(), feedWater.totalMicrograms(), electrodeWater.totalMicrograms(), tails.size(),
                    OpticsProcess.arrayLedger(printed).totalMicrograms());
            finish(HearthMaterials.oxygen().times(4).plus(engine.importedAirLedger()));
        }
    }
}
