package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.AstraTech;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.ProcessScaleBlock;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Three real survival drops, one charcoal, a metered FE supply and a closed magnesium loop. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TitaniumWorkshopGameTests {
    private static final BlockPos PLANT = new BlockPos(3, 2, 6);
    private static final BlockPos START = PLANT.north().above();
    private static final BlockPos END = START.east(2).north(2);
    private static final Set<BlockPos> CELLS = Set.of(START, START.east(), START.east().north(),
            START.east().north(2), END);

    @GameTest(template = "empty", batch = "first_mineral_workshop", timeoutTicks = 2520)
    public static void minedRutileConsumesMagnesiumAndReturnsItsOxideForRecovery(GameTestHelper h) {
        new Workshop(h, false).start();
    }

    @GameTest(template = "empty", batch = "first_mineral_workshop", timeoutTicks = 2520)
    public static void twoSampleHeadsSupplyTheSamePaidLineOneChargeAtATime(GameTestHelper h) {
        new Workshop(h, true).start();
    }

    private static MaterialLedger read(ItemStack stack) {
        return MaterialStackPacking.readCanonicalStack(stack);
    }

    private static MaterialLedger amount(String phase, long micrograms) {
        return MineralDeposits.amount(phase, micrograms);
    }

    private static MineralDeposits.Deposit deposit(String key) {
        return MineralDeposits.deposits().stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow();
    }

    private static final class Workshop {
        private final GameTestHelper h;
        private final boolean metered;
        private final MineralDeposits.Deposit carbonate = deposit("magnesite"), placer = deposit("rutile");
        private final ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        private final List<ItemStack> stock = new ArrayList<>();
        private ItemStack quartz, magnesite, rutile, silicon, firstMg, excessMg, recovered, recycleOxide, titanium;
        private MaterialLedger sources, silicaCharge;
        private int supplied;
        private Ports crusher, reduction, plant;
        private MineralPlantEntity furnace;
        private ProcessScaleEntity feedScale, reagentScale;
        private ItemStack savedSilicon;
        private int strokes;

        Workshop(GameTestHelper helper, boolean metered) { h = helper; this.metered = metered; }

        void start() {
            ItemStack quartzOre;
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                var pick = new ItemStack(Items.STONE_PICKAXE);
                player.setItemInHand(InteractionHand.MAIN_HAND, pick);
                quartzOre = mineFeature(player, "quartz_granite_contact_vein", Blocks.GRANITE);
                magnesite = mineFeature(player, "lode/magnesite", Blocks.CALCITE);
                rutile = mineFeature(player, "lode/rutile", Blocks.CLAY);
                h.assertTrue(pick.getDamageValue() == 3, "Spend one point of durability on each of the three ore blocks");
            }
            h.assertTrue(quartzOre.is(GeologyContent.QUARTZ_ORE_ITEM.get())
                            && read(quartzOre).equals(GeologyMaterials.quartzOreSourceBatch().materialLedger(1))
                            && ItemStack.matches(magnesite, carbonate.stack()) && ItemStack.matches(rutile, placer.stack())
                            && read(magnesite).equals(enclose(carbonate.ore(), carbonate.minerals()))
                            && read(rutile).equals(enclose(placer.ore(), placer.minerals())),
                    "The vein, carbonate lode and clay placer must all drop their exact ore lots");
            sources = read(quartzOre).plus(read(magnesite)).plus(read(rutile)).plus(read(charcoal));
            h.assertTrue(sources.totalMicrograms() == 7_981_963_700_000L, "Three ores and one charcoal weigh 7981.9637 kg");
            crusher = ports(JawCrusherModuleGameTests.buildCrusher(h, PLANT, Direction.SOUTH));
            crusher.feed(0, quartzOre);
            crusher.pay(980);
            h.runAfterDelay(55, this::crushMagnesite);
            h.runAfterDelay(110, this::crushRutile);
            h.runAfterDelay(165, this::sortAndReduce);
            for (int i = 0; i < 25; i++) h.runAfterDelay(166 + i, () -> reduction.pay(512));
            h.runAfterDelay(290, this::sortRutile);
            h.runAfterDelay(375, this::collectRutile);
            h.runAfterDelay(580, this::calcine);
            payFurnace(581, 240 * 32);
            h.runAfterDelay(835, this::reduceMagnesium);
            payFurnace(836, 480 * 32);
            h.runAfterDelay(1325, this::reduceTitanium);
            payFurnace(1326, 560 * 32);
            h.runAfterDelay(1895, this::recycleOxide);
            payFurnace(1896, 480 * 32 - 1);
            h.runAfterDelay(2385, this::resumeLastStep);
            h.runAfterDelay(2390, this::collectRecoveredMetal);
            h.runAfterDelay(2394, this::finish);
        }

        private void payFurnace(int tick, int total) {
            for (int remaining = total; remaining > 0; remaining -= 2000) {
                int transfer = Math.min(2000, remaining);
                h.runAfterDelay(tick++, () -> plant.pay(transfer));
            }
        }

        private ItemStack mineFeature(ServerPlayer player, String feature, Block host) {
            var world = h.getLevel();
            var centre = h.absolutePos(new BlockPos(3, 0, 3));
            boolean surface = host == Blocks.CLAY;
            // Keep above the test floor, below the deposit ceilings and off the other ore fixtures at 42 and 57.
            var pos = new BlockPos((centre.getX() & ~15) + 8, surface ? 82 : 48, (centre.getZ() & ~15) + 8);
            var old = world.getBlockState(pos);
            var top = world.getBlockState(pos.above());
            h.assertTrue(world.dimension() == Level.OVERWORLD && old.isAir() && top.isAir() && pos.getY() > centre.getY() + 12,
                    "Clear overworld host required at " + pos);
            var configured = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .getOptional(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, feature)).orElseThrow();
            try {
                world.setBlock(pos, host.defaultBlockState(), 2);
                if (host == Blocks.GRANITE) world.setBlock(pos.above(), Blocks.STONE.defaultBlockState(), 2);
                if (surface) h.assertTrue(world.getHeight(Heightmap.Types.OCEAN_FLOOR, pos.getX(), pos.getZ()) == pos.getY() + 1,
                        "Clay must be the top solid sediment for the rutile placer");
                // A lower origin cannot reach the clay by the underground lode's downward search.
                var origin = surface ? pos.below(16) : pos;
                h.assertTrue(configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), origin),
                        "Configured feature must replace its real host for " + feature);
                return mine(player, pos, feature);
            } finally {
                world.setBlock(pos, old, 2);
                if (host == Blocks.GRANITE) world.setBlock(pos.above(), top, 2);
            }
        }

        private ItemStack mine(ServerPlayer player, BlockPos pos, String name) {
            var world = h.getLevel();
            var state = world.getBlockState(pos);
            var area = new AABB(pos);
            player.setPos(pos.getCenter().add(0, -0.5, 1.5));
            h.assertTrue(world.getEntitiesOfClass(ItemEntity.class, area).isEmpty()
                            && player.getMainHandItem().isCorrectToolForDrops(state),
                    "The survival stone pick must be a valid tool for " + name);
            h.assertTrue(player.gameMode.destroyBlock(pos) && world.getBlockState(pos).isAir(), "Mine " + name);
            var drops = world.getEntitiesOfClass(ItemEntity.class, area);
            h.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1
                            && drops.get(0).getItem().is(state.getBlock().asItem()), "One survival drop for " + name);
            var stack = drops.get(0).getItem().copy();
            drops.get(0).discard();
            return stack;
        }

        private void crushMagnesite() {
            quartz = crusher.take(1, amount("silicon_dioxide", 2_120_000_000_000L));
            silicaCharge = read(quartz);
            stock.add(crusher.take(2, amount("calcium_carbonate", 530_000_000_000L)));
            crusher.drained();
            balance("quartz crushing", 980, quartz, magnesite, rutile, charcoal);
            crusher.feed(0, magnesite);
            crusher.pay(980);
        }

        private void crushRutile() {
            magnesite = crusher.take(1, enclose(carbonate.crushed(), carbonate.minerals()));
            crusher.drained();
            balance("magnesite crushing", 1960, quartz, magnesite, rutile, charcoal);
            crusher.feed(0, rutile);
            crusher.pay(980);
        }

        private void sortAndReduce() {
            rutile = crusher.take(1, enclose(placer.crushed(), placer.minerals()));
            crusher.drained();
            balance("rutile crushing", 2940, quartz, magnesite, rutile, charcoal);
            h.setBlock(PLANT, Blocks.AIR);
            reduction = ports(SiliconReductionGameTests.build(h, Direction.SOUTH));
            reduction.feed(0, quartz);
            reduction.feed(1, charcoal);
            h.setBlock(PLANT, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(PLANT.east(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(PLANT.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(PLANT.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(PLANT.north(), Blocks.IRON_BLOCK);
            MineralPlantEntity sorter = TestStackData.getBlockEntity(h, PLANT);
            h.assertTrue(sorter.inspect().formed(), "Assemble the sorter before feeding crushed magnesite");
            plant = ports(sorter);
            plant.feed(0, magnesite);
            plant.pay(1920);
        }

        private void sortRutile() {
            magnesite = plant.take(1, amount("magnesite", 1_517_499_000_000L));
            var tail = amount("magnesite", 168_611_000_000L).plus(amount("calcium_carbonate", 1_050_000_000_000L));
            stock.add(plant.take(2, enclose(MineralDeposits.TAILINGS, tail)));
            h.assertTrue(read(magnesite).plus(tail).equals(carbonate.minerals()), "Optical sorting must return all gangue and loss");
            plant.drained();
            plant.feed(0, rutile);
            plant.pay(1280);
        }

        private void collectRutile() {
            rutile = plant.take(1, amount("rutile", 79_068_330_000L));
            var tail = amount("rutile", 8_785_370_000L).plus(amount("silicon_dioxide", 2_100_000_000_000L));
            stock.add(plant.take(2, enclose(MineralDeposits.TAILINGS, tail)));
            h.assertTrue(read(rutile).plus(tail).equals(placer.minerals()), "Gravity separation must return all gangue and loss");
            plant.drained();
        }

        private void calcine() {
            silicon = reduction.take(2, amount("silicon", 441_000_000_000L));
            stock.add(reduction.take(3, amount("carbon_monoxide", 882_000_000_000L)));
            stock.add(reduction.take(4, silicaCharge.partition(945_000_000_000L).remainder()));
            stock.add(reduction.take(5, amount("silicon_dioxide", 30_000_000_000L)));
            reduction.drained();
            plant.drained();
            balance("separation and silicon reduction", 18_940, magnesite, rutile, silicon);
            // Reuse both emptied bays for an irregular five-cell chamber with the hood at its far end.
            h.setBlock(new BlockPos(3, 2, 3), Blocks.AIR);
            h.setBlock(PLANT, Blocks.AIR);
            for (var cell : CELLS) {
                for (var part : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
                    h.setBlock(part, CELLS.contains(part) ? Blocks.AIR : ModContent.KILN_BRICKS.get());
                }
            }
            h.setBlock(PLANT, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(END.above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            furnace = TestStackData.getBlockEntity(h, PLANT);
            h.assertTrue(furnace.inspect().formed(), "Bent mineral furnace must reach the offset gas hood");
            if (metered) {
                feedScale = scale(new BlockPos(1, 2, 2));
                reagentScale = scale(new BlockPos(1, 2, 5));
                h.assertTrue(furnace.inspect().formed(), "Two adjacent scales must leave the chamber sealed");
            }
            plant = ports(furnace);
            plant.feed(0, magnesite);
        }

        private ProcessScaleEntity scale(BlockPos pos) {
            h.setBlock(pos.below(), Blocks.STONE);
            h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.WEST));
            h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
            return TestStackData.getBlockEntity(h, pos);
        }

        private void use(ServerPlayer player, BlockPos pos) {
            var hit = new BlockHitResult(pos.getCenter().add(-.5, 0, 0), Direction.WEST, pos, false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                    .consumesAction(), "Use the physical metering head or scale at " + pos);
        }

        private record Cut(ItemStack dose, ItemStack remainder) { }

        private Cut meter(ProcessScaleEntity scale, ItemStack feed, String phase, long mass) {
            var original = read(feed);
            var pos = scale.getBlockPos();
            IItemHandler input = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, pos, Direction.WEST);
            IItemHandler bottom = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, pos, Direction.DOWN);
            h.assertTrue(input != null && bottom != null && input.getStackInSlot(0).isEmpty() && bottom.getStackInSlot(1).isEmpty()
                            && feed.getCount() == 1, "Select from the actual single packet with the previous charge cleared");
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                player.setPos(pos.getCenter().add(-1, -.5, 0));
                player.setItemInHand(InteractionHand.MAIN_HAND, feed);
                use(player, pos.above());
                h.assertTrue(read(player.getMainHandItem()).equals(original) && input.getStackInSlot(0).isEmpty(),
                        "Sample selection leaves the source packet in hand");
                use(player, pos);
                h.assertTrue(player.getMainHandItem().isEmpty() && scale.signal() == 15 && read(input.getStackInSlot(0)).equals(original),
                        "Exactly the sampled lot enters the scale");
                use(player, pos);
                var preview = bottom.extractItem(1, 1, true);
                var dose = bottom.extractItem(1, 1, false);
                h.assertTrue(ItemStack.matches(preview, dose) && read(dose).equals(amount(phase, mass))
                                && bottom.extractItem(1, 1, false).isEmpty() && scale.receiveWork(1, Direction.EAST, false) == 0,
                        "Only a single measured dose can leave this head on the same tick");
                strokes++;
                var remainder = input.getStackInSlot(0);
                if (!remainder.isEmpty()) {
                    player.setShiftKeyDown(true);
                    use(player, pos);
                    var inventory = player.getInventory();
                    int slot = inventory.findSlotMatchingItem(remainder);
                    h.assertTrue(slot >= 0 && ItemStack.matches(inventory.getItem(slot), remainder),
                            "Sneak withdrawal must return the actual unused lot to the player");
                    remainder = inventory.removeItemNoUpdate(slot);
                }
                h.assertTrue(input.getStackInSlot(0).isEmpty() && scale.signal() == 0
                                && read(dose).plus(remainder.isEmpty() ? MaterialLedger.EMPTY : read(remainder)).equals(original),
                        "Together the physical charge and tail reproduce the source lot for " + phase);
                return new Cut(dose, remainder);
            }
        }

        private void reduceMagnesium() {
            var oxide = plant.take(2, amount("magnesium_oxide", 725_499_000_000L));
            stock.add(plant.take(3, amount("carbon_dioxide", 792_000_000_000L)));
            plant.drained();
            balance("calcination", 26_620, oxide, rutile, silicon);
            if (metered) {
                var magnesia = meter(feedScale, oxide, "magnesium_oxide", 80_611_000L);
                var reductant = meter(reagentScale, silicon, "silicon", 28_000_000L);
                oxide = magnesia.dose();
                stock.add(magnesia.remainder());
                silicon = reductant.dose();
                savedSilicon = reductant.remainder();
                balance("first pair of sample heads", 26_620, oxide, rutile, silicon, savedSilicon);
            }
            plant.feed(0, oxide);
            plant.reject(1, rutile);
            plant.feed(1, silicon);
        }

        private void reduceTitanium() {
            if (metered) {
                firstMg = plant.take(2, amount("magnesium", 48_611_000L));
                stock.add(plant.take(3, amount("silicon_dioxide", 60_000_000L)));
                plant.drained();
                silicon = savedSilicon;
                balance("one magnesium charge", 41_980, firstMg, rutile, silicon);
                var concentrate = meter(feedScale, rutile, "rutile", 79_867_000L);
                var metal = meter(reagentScale, firstMg, "magnesium", 48_611_000L);
                h.assertTrue(metal.remainder().isEmpty(), "The first magnesium dose exactly supplies the rutile charge");
                stock.add(concentrate.remainder());
                rutile = concentrate.dose();
                firstMg = metal.dose();
                balance("second pair of sample heads", 41_980, firstMg, rutile, silicon);
            } else {
                reduceBulkMagnesium();
            }
            plant.feed(0, rutile);
            plant.reject(1, silicon);
            plant.feed(1, firstMg);
        }

        private void reduceBulkMagnesium() {
            firstMg = plant.take(2, amount("magnesium", 437_499_000_000L));
            stock.add(plant.take(3, amount("silicon_dioxide", 540_000_000_000L)));
            silicon = plant.take(4, read(silicon).partition(252_000_000_000L).remainder());
            plant.drained();
            balance("magnesium reduction", 41_980, firstMg, rutile, silicon);
        }

        private void recycleOxide() {
            if (metered) {
                titanium = plant.take(2, amount("titanium", 47_867_000L));
                recycleOxide = plant.take(3, amount("magnesium_oxide", 80_611_000L));
                plant.drained();
                stock.add(titanium);
                balance("one titanium charge", 59_900, recycleOxide, silicon);
                var oxide = meter(feedScale, recycleOxide, "magnesium_oxide", 80_611_000L);
                var reductant = meter(reagentScale, silicon, "silicon", 28_000_000L);
                h.assertTrue(oxide.remainder().isEmpty(), "Only recovered oxide enters the last reduction");
                recycleOxide = oxide.dose();
                silicon = reductant.dose();
                savedSilicon = reductant.remainder();
                stock.add(savedSilicon);
                balance("third pair of sample heads", 59_900, recycleOxide, silicon);
            } else {
                reduceBulkTitanium();
            }
            plant.feed(0, recycleOxide);
            plant.reject(1, metered ? firstMg : excessMg);
            plant.feed(1, silicon);
        }

        private void reduceBulkTitanium() {
            titanium = plant.take(2, amount("titanium", 47_388_330_000L));
            recycleOxide = plant.take(3, amount("magnesium_oxide", 79_804_890_000L));
            excessMg = plant.take(4, read(firstMg).partition(48_124_890_000L).remainder());
            plant.drained();
            stock.add(titanium);
            stock.add(excessMg);
            balance("rutile reduction", 59_900, recycleOxide, silicon);
        }

        private void resumeLastStep() {
            var saved = furnace.saveWithFullMetadata();
            var batch = saved.getCompound("Batch");
            h.assertTrue(supplied == 75_259 && batch.getInt("Duration") == 479 && batch.getInt("Progress") == 479,
                    "The final reaction must stop one FE short after 479 paid steps");
            reserved(31);
            reload(saved);
            reserved(31);
            h.setBlock(END.above(), Blocks.AIR);
            plant.pay(1);
            tick();
            reserved(32);
            var stalled = furnace.saveWithFullMetadata();
            h.assertTrue(!furnace.inspect().formed() && stalled.getCompound("Batch").equals(batch),
                    "Loss of the gas hood must freeze the paid reaction and the last 32 FE");
            reload(stalled);
            h.setBlock(END.above(), ModContent.KILN_BRICKS.get());
            h.setBlock(START.east().north().above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.assertTrue(furnace.inspect().formed(), "Relocate the hood before the last step");
            tick();
            reserved(32);
        }

        private void reserved(int energy) {
            h.assertTrue(furnace.progress() == 479 && plant.energy.getEnergyStored() == energy
                            && ItemStack.matches(plant.items.getStackInSlot(0), recycleOxide)
                            && ItemStack.matches(plant.items.getStackInSlot(1), silicon),
                    "Keep both exact reserved lots with " + energy + " FE pending the last step");
            for (int slot = 2; slot < plant.items.getSlots(); slot++) {
                h.assertTrue(plant.items.getStackInSlot(slot).isEmpty(), "No magnesium, silica or tail before commit");
            }
        }

        private void reload(CompoundTag saved) {
            var pos = furnace.getBlockPos();
            var decoded = BlockEntity.loadStatic(pos, furnace.getBlockState(), saved);
            h.assertTrue(decoded instanceof MineralPlantEntity, "Decode a real mineral furnace save");
            h.getLevel().removeBlockEntity(pos);
            h.getLevel().setBlockEntity(decoded);
            h.assertTrue(!plant.energy.canReceive() && plant.energy.receiveEnergy(1, false) == 0
                            && plant.items.getStackInSlot(0).isEmpty() && plant.items.extractItem(2, 1, false).isEmpty(),
                    "Retired item and energy capabilities must not access the reattached machine");
            furnace = (MineralPlantEntity) decoded;
            plant = ports(furnace);
            var restored = furnace.saveWithoutMetadata();
            h.assertTrue(restored.getCompound("Batch").equals(saved.getCompound("Batch"))
                            && restored.getCompound("Inventory").equals(saved.getCompound("Inventory"))
                            && restored.getInt("Energy") == saved.getInt("Energy"),
                    "Save and load must preserve exact item lots and every paid step");
        }

        private void tick() {
            MineralPlantEntity.tick(h.getLevel(), furnace.getBlockPos(), furnace.getBlockState(), furnace);
        }

        private void collectRecoveredMetal() {
            h.assertTrue(furnace.progress() == 0 && furnace.saveWithoutMetadata().getCompound("Batch").isEmpty(),
                    "The final paid step must clear the oxide reservation");
            if (metered) {
                recovered = plant.take(2, amount("magnesium", 48_611_000L));
                h.assertTrue(read(recovered).equals(read(firstMg)), "Recovered magnesium must replace the entire spent charge");
                stock.add(recovered);
                stock.add(plant.take(3, amount("silicon_dioxide", 60_000_000L)));
            } else {
                collectBulkMetal();
            }
            plant.drained();
            reload(furnace.saveWithFullMetadata());
            tick();
        }

        private void collectBulkMetal() {
            recovered = plant.take(2, amount("magnesium", 48_124_890_000L));
            h.assertTrue(read(recovered).plus(read(excessMg)).equals(read(firstMg)),
                    "Recovered and unused magnesium must together restore the first metal lot");
            stock.add(recovered);
            stock.add(plant.take(3, amount("silicon_dioxide", 59_400_000_000L)));
            silicon = plant.take(4, read(silicon).partition(27_720_000_000L).remainder());
            stock.add(silicon);
        }

        private void balance(String stage, int paid, ItemStack... pending) {
            MaterialLedger inventory = MaterialLedger.EMPTY;
            for (var lot : stock) inventory = inventory.plus(read(lot));
            for (var lot : pending) inventory = inventory.plus(read(lot));
            h.assertTrue(supplied == paid && inventory.totalMicrograms() == sources.totalMicrograms()
                            && inventory.elementalComposition().equals(sources.elementalComposition()),
                    "Close all product lots and FE after " + stage + ", got " + inventory.totalMicrograms() + " ug / " + supplied + " FE");
        }

        private void finish() {
            plant.drained();
            balance("magnesium recovery", 75_260);
            if (metered) {
                h.assertTrue(strokes == 6 && stock.size() == 14 && read(savedSilicon).equals(amount("silicon", 440_944_000_000L)),
                        "Six measured strokes, all oxide, rutile and silicon tails plus every gas and solid must be accounted for");
                System.out.println("TITANIUM_METERED_PASS titanium_ug=" + read(titanium).totalMicrograms()
                        + " Mg_recovered_ug=" + read(recovered).totalMicrograms() + " silicon_left_ug=" + read(savedSilicon).totalMicrograms()
                        + " strokes=" + strokes + " total_ug=" + sources.totalMicrograms() + " FE=" + supplied);
                h.succeed();
                return;
            }
            h.assertTrue(stock.size() == 13 && read(silicon).totalMicrograms() == 161_280_000_000L
                            && read(excessMg).totalMicrograms() == 389_374_110_000L,
                    "Count every extracted packet, including both tails, both gases, ash and retained inputs");
            System.out.println("TITANIUM_WORKSHOP_PASS titanium_ug=" + read(titanium).totalMicrograms()
                    + " MgO_recycled_ug=" + read(recycleOxide).totalMicrograms() + " Mg_recovered_ug=" + read(recovered).totalMicrograms()
                    + " silicon_left_ug=" + read(silicon).totalMicrograms() + " total_ug=" + sources.totalMicrograms()
                    + " FE=" + supplied);
            h.succeed();
        }

        private MaterialLedger enclose(org.astratech.material.MaterialIdentity identity, MaterialLedger children) {
            return MaterialLedger.of(MaterialLot.mixture(identity, children), children.totalMicrograms());
        }

        private Ports ports(BlockEntity entity) {
            var pos = entity.getBlockPos();
            var items = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, pos, Direction.UP);
            var energy = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, pos, Direction.NORTH);
            h.assertTrue(items != null && energy != null, "Published item and FE capabilities at " + pos);
            return new Ports(items, energy);
        }

        private final class Ports {
            final IItemHandler items;
            final IEnergyStorage energy;
            Ports(IItemHandler items, IEnergyStorage energy) { this.items = items; this.energy = energy; }

            void pay(int fe) {
                int before = energy.getEnergyStored();
                h.assertTrue(energy.receiveEnergy(fe, true) == fe && energy.getEnergyStored() == before
                                && energy.receiveEnergy(fe, false) == fe && energy.getEnergyStored() == before + fe,
                        "Only a real FE transfer may pay " + fe + " FE");
                supplied += fe;
            }

            void feed(int slot, ItemStack stack) {
                h.assertTrue(!stack.isEmpty() && items.insertItem(slot, stack.copy(), true).isEmpty()
                                && items.getStackInSlot(slot).isEmpty() && items.insertItem(slot, stack, false).isEmpty()
                                && ItemStack.matches(items.getStackInSlot(slot), stack),
                        "Whole upstream lot must enter machine input " + slot + " after a non-mutating preview");
            }

            void reject(int slot, ItemStack stack) {
                h.assertTrue(ItemStack.matches(stack, items.insertItem(slot, stack.copy(), true))
                                && ItemStack.matches(stack, items.insertItem(slot, stack.copy(), false))
                                && items.getStackInSlot(slot).isEmpty(),
                        "An incompatible reagent must be returned whole without changing the input");
            }

            ItemStack take(int slot, MaterialLedger expected) {
                var preview = items.extractItem(slot, 1, true);
                h.assertTrue(!preview.isEmpty() && ItemStack.matches(preview, items.getStackInSlot(slot)),
                        "Preview exactly one complete lot in output " + slot + " for " + expected);
                var product = items.extractItem(slot, 1, false);
                h.assertTrue(ItemStack.matches(preview, product) && items.getStackInSlot(slot).isEmpty()
                                && read(product).equals(expected), "Exact output lot at slot " + slot + " expected " + expected);
                return product;
            }

            void drained() {
                h.assertTrue(energy.getEnergyStored() == 0, "No unspent power remains after the measured charge");
                for (int slot = 0; slot < items.getSlots(); slot++) {
                    h.assertTrue(items.getStackInSlot(slot).isEmpty(), "Unexpected leftover or duplicate at slot " + slot);
                }
            }
        }
    }
}
