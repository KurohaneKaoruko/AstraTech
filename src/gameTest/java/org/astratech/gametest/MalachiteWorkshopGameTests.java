package org.astratech.gametest;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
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
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.standardization.MeteringProgram;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Two neighbouring furnaces run on separate clocks. All five reductions share one physical charcoal. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MalachiteWorkshopGameTests {
    private static final BlockPos JAW = new BlockPos(2, 2, 4);
    private static final BlockPos SORT = new BlockPos(5, 2, 6);
    private static final BlockPos SCALE = new BlockPos(1, 1, 6);
    private static final BlockPos CAST = new BlockPos(3, 1, 6);

    @GameTest(template = "empty", batch = "first_mineral_workshop", timeoutTicks = 2020)
    public static void fiveMalachiteOresUseOneCharcoalAcrossTwoSharedWallFurnaces(GameTestHelper h) {
        new Line(h).start();
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger amount(String key, long mass) { return MineralDeposits.amount(key, mass); }

    private static final class Line {
        final GameTestHelper h;
        final MineralDeposits.Deposit ore = MineralDeposits.deposits().stream()
                .filter(d -> d.key().equals("malachite")).findFirst().orElseThrow();
        final ArrayDeque<ItemStack> mined = new ArrayDeque<>(), crushed = new ArrayDeque<>(),
                concentrates = new ArrayDeque<>(), oxides = new ArrayDeque<>();
        final List<ItemStack> retained = new ArrayList<>();
        ItemStack reductant = new ItemStack(Items.CHARCOAL);
        MaterialLedger original = read(reductant);
        Ports jaw, sorter, roast, reduce, cast;
        ProcessScaleEntity scale;
        int supplied;

        Line(GameTestHelper h) { this.h = h; }

        void start() {
            mine();
            jaw = ports(JawCrusherModuleGameTests.buildCrusher(h, JAW, Direction.SOUTH));
            h.setBlock(SORT, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(SORT.east(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(SORT.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(SORT.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(SORT.north(), Blocks.IRON_BLOCK);
            sorter = ports(h.getBlockEntity(SORT));
            h.setBlock(SCALE, MaterialBlocks.PROCESS_SCALE.get());
            h.setBlock(SCALE.above(), MaterialBlocks.PORTIONING_UNIT.get());
            scale = TestStackData.getBlockEntity(h, SCALE);
            var player = h.makeMockPlayer();
            player.setPos(scale.getBlockPos().getCenter().add(0, 0, -1));
            for (int i = 0; i < MeteringProgram.CASTING_COPPER.ordinal(); i++) scale.select(player);
            h.setBlock(CAST, EngineeringComponentContent.COMPONENT_WORKSTATION.get());
            ComponentWorkstationBlockEntity station = TestStackData.getBlockEntity(h, CAST);
            h.assertTrue(station.selectMode(Mode.COPPER_CAST), "Select the copper casting program");
            cast = ports(station);
            h.runAfterDelay(285, this::fitFurnaces);
            for (int i = 0; i < 5; i++) {
                int index = i;
                h.runAfterDelay(1 + i * 55, () -> { jaw.feed(0, mined.remove()); jaw.pay(980); });
                h.runAfterDelay(54 + i * 55, () -> {
                    crushed.add(jaw.take(1, MaterialLedger.of(MaterialLot.mixture(ore.crushed(), ore.minerals()), ore.minerals().totalMicrograms())));
                    jaw.empty();
                });
                h.runAfterDelay(56 + i * 125, () -> { sorter.feed(0, crushed.remove()); sorter.pay(1920); });
                h.runAfterDelay(179 + i * 125, this::collectSorted);
                int heating = 290 + i * 205;
                h.runAfterDelay(heating, () -> roast.feed(0, concentrates.remove()));
                int smelting = 495 + i * 245;
                h.runAfterDelay(smelting, () -> { reduce.feed(0, oxides.remove()); reduce.feed(1, reductant); });
                for (int step = 0; step < 4; step++) {
                    int dose = step;
                    h.runAfterDelay(heating + step + 1, () -> roast.pay(dose == 3 ? 400 : 2000));
                    h.runAfterDelay(smelting + step + 1, () -> reduce.pay(dose == 3 ? 1680 : 2000));
                }
                h.runAfterDelay(heating + 203, this::collectOxide);
                h.runAfterDelay(smelting + 243, () -> collectCopper(index));
            }
            h.runAfterDelay(1720, this::weigh);
            for (int i = 0; i < 5; i++) h.runAfterDelay(1721 + i, () -> cast.pay(512));
            h.runAfterDelay(1888, this::finish);
        }

        void mine() {
            var world = h.getLevel();
            var anchor = h.absolutePos(JAW);
            var pos = new BlockPos((anchor.getX() & ~15) + 8, 71, (anchor.getZ() & ~15) + 8);
            var host = world.getBlockState(pos);
            var lode = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .getOptional(ResourceLocation.fromNamespaceAndPath("astratech", "lode/malachite")).orElseThrow();
            var area = new AABB(pos);
            h.assertTrue(host.isAir() && pos.getY() > anchor.getY() + 12, "Use a clear isolated stone host");
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                var pick = new ItemStack(Items.STONE_PICKAXE);
                player.setPos(pos.getCenter().add(0, -.5, 1.5));
                player.setItemInHand(InteractionHand.MAIN_HAND, pick);
                for (int i = 0; i < 5; i++) {
                    world.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
                    h.assertTrue(lode.place(world, world.getChunkSource().getGenerator(), RandomSource.create(51 + i), pos)
                            && pick.isCorrectToolForDrops(world.getBlockState(pos)) && player.gameMode.destroyBlock(pos)
                            && world.getBlockState(pos).isAir(), "Mine a naturally configured malachite lens");
                    var drops = world.getEntitiesOfClass(ItemEntity.class, area);
                    h.assertTrue(drops.size() == 1 && ItemStack.matches(ore.stack(), drops.get(0).getItem()), "One full ore drop");
                    var stack = drops.get(0).getItem().copy();
                    drops.get(0).discard();
                    original = original.plus(read(stack));
                    mined.add(stack);
                }
                h.assertTrue(pick.getDamageValue() == 5 && original.totalMicrograms() == 14_406_000_000_000L,
                        "Five mined ores and a single charcoal are the entire material supply");
            } finally { world.setBlock(pos, host, 2); }
        }

        void fitFurnaces() {
            // Reuse the emptied jaw's footprint. Both lined elbows share the partition at x=3.
            jaw.empty();
            h.setBlock(JAW, Blocks.AIR);
            roast = furnace(2, -1);
            reduce = furnace(4, 1);
            h.assertTrue(((MineralPlantEntity) roast.machine).inspect().formed()
                    && ((MineralPlantEntity) reduce.machine).inspect().formed(), "Two sealed gas spaces share one solid wall");
        }

        Ports furnace(int x, int bend) {
            var body = new BlockPos(x, 1, 0);
            var cell = body.south().above();
            var end = cell.south().offset(bend, 0, 0);
            var chamber = List.of(cell, cell.south(), end);
            for (var gas : chamber) {
                for (var pos : BlockPos.betweenClosed(gas.offset(-1, -1, -1), gas.offset(1, 1, 1))) {
                    h.setBlock(pos, chamber.contains(pos) ? Blocks.AIR : pos.equals(end.above())
                            ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : ModContent.KILN_BRICKS.get());
                }
            }
            h.setBlock(body, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.NORTH));
            return ports(h.getBlockEntity(body));
        }

        void collectSorted() {
            concentrates.add(sorter.take(1, amount("malachite", 359_640_000_000L)));
            var waste = amount("malachite", 39_960_000_000L).plus(amount("calcium_carbonate", 2_400_000_000_000L));
            retained.add(sorter.take(2, MaterialLedger.of(MaterialLot.mixture(MineralDeposits.TAILINGS, waste), waste.totalMicrograms())));
            sorter.empty();
        }

        void collectOxide() {
            oxides.add(roast.take(2, amount("copper_oxide", 259_200_000_000L)));
            retained.add(roast.take(3, amount("carbon_dioxide", 71_280_000_000L)));
            retained.add(roast.take(4, amount("water", 29_160_000_000L)));
            roast.empty();
        }

        void collectCopper(int index) {
            var metal = reduce.take(2, amount("copper", 207_360_000_000L));
            retained.add(reduce.take(3, amount("carbon_monoxide", 90_720_000_000L)));
            if (index == 0) retained.add(reduce.take(4, amount("silicon_dioxide", 30_000_000_000L)));
            reductant = reduce.take(index == 0 ? 5 : 4, amount("carbon", 378_000_000_000L - (index + 1) * 38_880_000_000L));
            reduce.empty();
            var inlet = scale.items(Direction.WEST);
            h.assertTrue(inlet.insertItem(0, metal, true).isEmpty() && inlet.insertItem(0, metal, false).isEmpty()
                    && scale.signal() == (index < 4 ? 3 : 15), "Only the fifth actual lot funds a copper ingot");
        }

        void weigh() {
            var player = h.makeMockPlayer();
            player.setPos(scale.getBlockPos().getCenter().add(0, 0, -1));
            scale.interact(player, ItemStack.EMPTY);
            var dose = scale.items(Direction.DOWN).extractItem(1, 1, false);
            h.assertTrue(read(dose).equals(amount("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS)), "Cut the calibrated full casting charge");
            cast.feed(0, dose);
            player.setShiftKeyDown(true);
            scale.interact(player, ItemStack.EMPTY);
            var tail = player.getInventory().removeItemNoUpdate(0);
            h.assertTrue(read(tail).equals(amount("copper", 28_800_000_000L)) && scale.items(null).getStackInSlot(0).isEmpty(),
                    "Sneak unloading returns the overcharge");
            retained.add(tail);
            retained.add(reductant);
        }

        void finish() {
            var ingot = cast.take(3, amount("copper", MaterialProfiles.COPPER_INGOT_MICROGRAMS));
            h.assertTrue(ingot.is(Items.COPPER_INGOT) && !ingot.hasTag() && ingot.getCount() == 1, "Exactly one vanilla copper ingot");
            cast.empty();
            var total = read(ingot);
            for (var stack : retained) total = total.plus(read(stack));
            h.assertTrue(supplied == 87_460 && retained.size() == 23 && mined.isEmpty() && crushed.isEmpty()
                    && concentrates.isEmpty() && oxides.isEmpty() && total.totalMicrograms() == original.totalMicrograms()
                    && total.elementalComposition().equals(original.elementalComposition()), "Retain all gas, water, ash, tailings, carbon and copper");
            System.out.println("MALACHITE_WORKSHOP_PASS ores=5 charcoal=1 vanilla_copper=1 carbon_left_ug=183600000000 copper_left_ug=28800000000 total_ug=14406000000000 FE=87460");
            h.succeed();
        }

        Ports ports(BlockEntity machine) { return new Ports(machine); }

        final class Ports {
            final BlockEntity machine;
            final IEnergyStorage power;
            final IItemHandler items;

            Ports(BlockEntity machine) {
                this.machine = machine;
                var pos = machine.getBlockPos();
                power = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, pos, Direction.NORTH);
                items = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER, pos, Direction.NORTH);
                h.assertTrue(items != null && power != null && power.getEnergyStored() == 0, "Registered Forge ports with empty FE buffer");
            }

            void pay(int amount) {
                int before = power.getEnergyStored();
                h.assertTrue(power.receiveEnergy(amount, true) == amount && power.getEnergyStored() == before
                        && power.receiveEnergy(amount, false) == amount && power.getEnergyStored() == before + amount, "Pay metered FE once");
                supplied += amount;
            }

            void feed(int slot, ItemStack stack) {
                h.assertTrue(!stack.isEmpty() && items.insertItem(slot, stack, true).isEmpty() && items.getStackInSlot(slot).isEmpty()
                        && items.insertItem(slot, stack, false).isEmpty() && ItemStack.matches(items.getStackInSlot(slot), stack), "Accept actual feed at " + machine.getBlockPos());
            }

            ItemStack take(int slot, MaterialLedger expected) {
                var preview = items.extractItem(slot, 1, true);
                var stack = items.extractItem(slot, 1, false);
                h.assertTrue(!stack.isEmpty() && ItemStack.matches(preview, stack) && read(stack).equals(expected)
                        && items.getStackInSlot(slot).isEmpty(), "Exact measured product at " + machine.getBlockPos() + " slot " + slot);
                return stack;
            }

            void empty() {
                for (int slot = 0; slot < items.getSlots(); slot++) h.assertTrue(items.getStackInSlot(slot).isEmpty(), "No uncounted lot in " + slot);
                h.assertTrue(power.getEnergyStored() == 0, "No unspent power at " + machine.getBlockPos());
            }
        }
    }
}
