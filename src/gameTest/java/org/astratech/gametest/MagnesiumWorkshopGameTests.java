package org.astratech.gametest;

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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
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
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Survival drops enter real machines. The fixture supplies built structures, one charcoal and metered FE. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MagnesiumWorkshopGameTests {
    private static final BlockPos PLANT = new BlockPos(3, 2, 6);
    private static final BlockPos HOOD = PLANT.north().above(2);

    @GameTest(template = "empty", batch = "first_mineral_workshop", timeoutTicks = 1100)
    public static void minedQuartzAndMagnesiteYieldMagnesiumAcrossFinalPaidReload(GameTestHelper h) {
        new Workshop(h).start();
    }

    private static MaterialLedger read(ItemStack stack) {
        return MaterialStackPacking.readCanonicalStack(stack);
    }

    private static MaterialLedger amount(String phase, long micrograms) {
        return MineralDeposits.amount(phase, micrograms);
    }

    private static final class Workshop {
        private final GameTestHelper h;
        private final MineralDeposits.Deposit rock = MineralDeposits.deposits().stream()
                .filter(d -> d.key().equals("magnesite")).findFirst().orElseThrow();
        private final ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        private ItemStack magnesite, quartz, oxide, silicon;
        private MaterialLedger sources, silicaCharge, retained = MaterialLedger.EMPTY;
        private int supplied;
        private Ports crusher, reduction, plant;
        private MineralPlantEntity furnace;

        Workshop(GameTestHelper helper) { h = helper; }

        void start() {
            ItemStack quartzOre;
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                var pick = new ItemStack(Items.STONE_PICKAXE);
                player.setItemInHand(InteractionHand.MAIN_HAND, pick);
                quartzOre = mineFeature(player, "quartz_granite_contact_vein", true);
                magnesite = mineFeature(player, "lode/magnesite", false);
                // Separate pickaxe regression. Halite is not a reactant in the magnesium balance.
                var salt = new BlockPos(3, 2, 3);
                h.setBlock(salt, GeologyContent.HALITE_ORE.get());
                var halite = mine(player, h.absolutePos(salt), "halite_ore");
                h.assertTrue(halite.is(GeologyContent.HALITE_ORE_ITEM.get()) && pick.getDamageValue() == 3
                                && read(halite).equals(GeologyMaterials.haliteOreSourceBatch().materialLedger(1)),
                        "A survival stone pick must recover all three ore blocks and spend three durability");
            }
            h.assertTrue(quartzOre.is(GeologyContent.QUARTZ_ORE_ITEM.get())
                            && read(quartzOre).equals(GeologyMaterials.quartzOreSourceBatch().materialLedger(1))
                            && ItemStack.matches(magnesite, rock.stack())
                            && read(magnesite).equals(enclose(rock.ore(), rock.minerals())),
                    "Both configured features must give exactly their natural ore lots");
            sources = read(quartzOre).plus(read(magnesite)).plus(read(charcoal));
            h.assertTrue(sources.totalMicrograms() == 5_794_110_000_000L, "Two ores and one charcoal weigh 5794.11 kg");
            var jaw = JawCrusherModuleGameTests.buildCrusher(h, PLANT, Direction.SOUTH);
            crusher = ports(jaw);
            crusher.feed(0, quartzOre);
            crusher.pay(980);
            h.runAfterDelay(55, this::crushMagnesite);
            h.runAfterDelay(110, this::sortAndReduce);
            // The 7 x 5 x 7 template reuses the emptied crusher bay for sorting, then calcination.
            for (int i = 0; i < 25; i++) h.runAfterDelay(111 + i, () -> reduction.pay(512));
            h.runAfterDelay(236, this::calcine);
            for (int i = 0; i < 4; i++) h.runAfterDelay(237 + i, () -> plant.pay(1920));
            h.runAfterDelay(523, this::chargeOxide);
            for (int i = 0; i < 7; i++) h.runAfterDelay(524 + i, () -> plant.pay(2000));
            h.runAfterDelay(531, () -> plant.pay(1359));
            h.runAfterDelay(1015, this::resumeLastStep);
            h.runAfterDelay(1020, this::collectMagnesium);
            h.runAfterDelay(1024, this::finish);
        }

        private ItemStack mineFeature(ServerPlayer player, String feature, boolean quartzVein) {
            var world = h.getLevel();
            var centre = h.absolutePos(new BlockPos(3, 0, 3));
            // Lodes clamp their anchor to the interior of this template's own chunk. Use a clear layer
            // inside both ore height ranges, away from the other mineral fixture at Y=57.
            var pos = new BlockPos((centre.getX() & ~15) + 8, 42, (centre.getZ() & ~15) + 8);
            var old = world.getBlockState(pos);
            var top = world.getBlockState(pos.above());
            h.assertTrue(old.isAir() && top.isAir() && pos.getY() > centre.getY() + 12,
                    "Clear test outcrop required at " + pos);
            var configured = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .getOptional(ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, feature)).orElseThrow();
            try {
                world.setBlock(pos, (quartzVein ? Blocks.GRANITE : Blocks.CALCITE).defaultBlockState(), 2);
                if (quartzVein) world.setBlock(pos.above(), Blocks.STONE.defaultBlockState(), 2);
                h.assertTrue(configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), pos),
                        "Configured feature must replace its real host for " + feature);
                return mine(player, pos, feature);
            } finally {
                world.setBlock(pos, old, 2);
                if (quartzVein) world.setBlock(pos.above(), top, 2);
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
            keep(crusher.take(2, amount("calcium_carbonate", 530_000_000_000L)));
            crusher.drained();
            h.assertTrue(silicaCharge.plus(retained).equals(GeologyMaterials.quartzOreSourceBatch().childLedger(1)),
                    "Crushing must recover the exact two quartz ore constituents");
            crusher.feed(0, magnesite);
            crusher.pay(980);
        }

        private void sortAndReduce() {
            var broken = crusher.take(1, enclose(rock.crushed(), rock.minerals()));
            crusher.drained();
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
            plant.feed(0, broken);
            plant.pay(1920);
        }

        private void calcine() {
            var concentrate = plant.take(1, amount("magnesite", 1_517_499_000_000L));
            var tail = amount("magnesite", 168_611_000_000L).plus(amount("calcium_carbonate", 1_050_000_000_000L));
            keep(plant.take(2, enclose(MineralDeposits.TAILINGS, tail)));
            h.assertTrue(read(concentrate).plus(tail).equals(rock.minerals()), "Return gangue and all 10% unrecovered ore");
            plant.drained();
            for (var part : BlockPos.betweenClosed(PLANT.offset(-1, 0, -2), PLANT.offset(1, 2, 0))) {
                h.setBlock(part, ModContent.KILN_BRICKS.get());
            }
            h.setBlock(PLANT, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(PLANT.north().above(), Blocks.AIR);
            h.setBlock(HOOD, ChemistryContent.LIME_KILN_GAS_HOOD.get());
            furnace = TestStackData.getBlockEntity(h, PLANT);
            h.assertTrue(furnace.inspect().formed(), "Assemble the mineral furnace with a gas hood and a clear chamber");
            plant = ports(furnace);
            plant.feed(0, concentrate);
        }

        private void chargeOxide() {
            silicon = reduction.take(2, amount("silicon", 441_000_000_000L));
            keep(reduction.take(3, amount("carbon_monoxide", 882_000_000_000L)));
            keep(reduction.take(4, silicaCharge.partition(945_000_000_000L).remainder()));
            keep(reduction.take(5, amount("silicon_dioxide", 30_000_000_000L)));
            reduction.drained();
            oxide = plant.take(2, amount("magnesium_oxide", 725_499_000_000L));
            keep(plant.take(3, amount("carbon_dioxide", 792_000_000_000L)));
            plant.drained();
            h.assertTrue(supplied == 24_360 && read(silicon).plus(read(oxide)).plus(retained).elementalComposition()
                            .equals(sources.elementalComposition()), "Close both upstream routes before charging magnesium oxide");
            plant.feed(0, oxide);
            h.assertTrue(!plant.items.insertItem(1, quartz.copy(), true).isEmpty() && plant.items.getStackInSlot(1).isEmpty(),
                    "Do not substitute silica for reduced silicon");
            plant.feed(1, silicon);
        }

        private void resumeLastStep() {
            var saved = furnace.saveWithFullMetadata();
            var batch = saved.getCompound("Batch");
            h.assertTrue(supplied == 39_719 && batch.getInt("Duration") == 479 && batch.getInt("Progress") == 479,
                    "The final reaction must stop one FE short after 479 paid steps");
            reserved(31);
            reload(saved);
            reserved(31);
            h.setBlock(HOOD, Blocks.AIR);
            plant.pay(1);
            tick();
            reserved(32);
            var stalled = furnace.saveWithFullMetadata();
            h.assertTrue(!furnace.inspect().formed() && stalled.getCompound("Batch").equals(batch),
                    "Loss of the gas hood must freeze the paid reaction and the last 32 FE");
            reload(stalled);
            h.setBlock(HOOD, ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.assertTrue(furnace.inspect().formed(), "Refit the hood before the last step");
            tick();
            reserved(32);
        }

        private void reserved(int energy) {
            h.assertTrue(furnace.progress() == 479 && plant.energy.getEnergyStored() == energy
                            && ItemStack.matches(plant.items.getStackInSlot(0), oxide)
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

        private void collectMagnesium() {
            h.assertTrue(furnace.progress() == 0 && furnace.saveWithoutMetadata().getCompound("Batch").isEmpty(),
                    "One paid final step commits once and clears the reservation");
            keep(plant.take(2, amount("magnesium", 437_499_000_000L)));
            keep(plant.take(3, amount("silicon_dioxide", 540_000_000_000L)));
            keep(plant.take(4, read(silicon).partition(252_000_000_000L).remainder()));
            plant.drained();
            reload(furnace.saveWithFullMetadata());
            tick();
        }

        private void finish() {
            plant.drained();
            h.assertTrue(supplied == 39_720 && retained.totalMicrograms() == sources.totalMicrograms()
                            && retained.elementalComposition().equals(sources.elementalComposition()),
                    "Recover all 5794.11 kg including both gases, tailings, ash, unused quartz and 189 kg silicon");
            System.out.println("MAGNESIUM_WORKSHOP_PASS magnesium_ug=437499000000 silica_ug=540000000000"
                    + " silicon_left_ug=189000000000 total_ug=" + retained.totalMicrograms() + " FE=" + supplied);
            h.succeed();
        }

        private void keep(ItemStack product) { retained = retained.plus(read(product)); }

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
