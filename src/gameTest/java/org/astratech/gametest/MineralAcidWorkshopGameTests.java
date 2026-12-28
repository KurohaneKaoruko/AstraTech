package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Three configured ore drops, nine paid operations and one stock of actual products. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MineralAcidWorkshopGameTests {
    private static final BlockPos JAW = new BlockPos(2, 2, 4);
    private static final BlockPos SORT = new BlockPos(5, 2, 5);
    private static final BlockPos FURNACE = new BlockPos(2, 2, 2);

    @GameTest(template = "empty", batch = "first_mineral_workshop", timeoutTicks = 2300)
    public static void brochantiteAndSylviteSupplyTheCalciteLeachAcrossPowerLoss(GameTestHelper h) {
        var line = new Line(h);
        line.start();
        // Register all turn callbacks before the GameTest timer starts iterating scheduled actions.
        for (int i = 0; i < 194; i++) {
            int turn = i;
            h.runAfterDelay(527 + 8 * i, () -> line.fireKiln(turn));
        }
        h.runAfterDelay(182, line::firstOre);
        h.runAfterDelay(358, line::secondOre);
        h.runAfterDelay(526, line::quartzAndKiln);
        h.runAfterDelay(670, line::finishSorting);
        h.runAfterDelay(990, line::hydrate);
        h.runAfterDelay(1214, line::sulfate);
        h.runAfterDelay(1678, line::leach);
        h.runAfterDelay(2126, line::powerLoss);
        h.runAfterDelay(2150, line::restart);
        h.runAfterDelay(2166, line::finish);
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger mass(String phase, long ug) { return MineralDeposits.amount(phase, ug); }
    private static MaterialLedger tails(MaterialLedger minerals) {
        return MaterialLedger.of(MaterialLot.mixture(MineralDeposits.TAILINGS, minerals), minerals.totalMicrograms());
    }

    private static final class Line {
        final GameTestHelper h;
        final List<ItemStack> stock = new ArrayList<>();
        final List<NativePowerBlockEntity> electric = new ArrayList<>();
        final MineralDeposits.Deposit brochantite = deposit("brochantite"), sylvite = deposit("sylvite");
        ItemStack copperOre, saltOre, quartzOre;
        MaterialLedger original, firstConcentrate, saltConcentrate;
        JawCrusherBlockEntity jaw;
        MineralPlantEntity sorter, furnace;
        final List<Operator> kilnCrew = new ArrayList<>();
        record Operator(NativePowerBlockEntity hand, Player player) { }
        int turns;

        Line(GameTestHelper h) { this.h = h; }

        private static MineralDeposits.Deposit deposit(String key) {
            return MineralDeposits.deposits().stream().filter(rock -> rock.key().equals(key)).findFirst().orElseThrow();
        }

        // The only elevated fixture is synchronous. All three features share one isolated host at a valid Y.
        ItemStack generate(String feature, Block expected, boolean quartz) {
            var world = h.getLevel();
            var anchor = h.absolutePos(JAW);
            var pos = new BlockPos((anchor.getX() & ~15) + 8, 57, (anchor.getZ() & ~15) + 8);
            var host = world.getBlockState(pos);
            var contact = world.getBlockState(pos.east());
            h.assertTrue(host.isAir() && contact.isAir() && pos.getY() > anchor.getY() + 24, "Ore fixture must be clear");
            try {
                world.setBlock(pos, (quartz ? Blocks.GRANITE : Blocks.STONE).defaultBlockState(), 2);
                if (quartz) world.setBlock(pos.east(), Blocks.STONE.defaultBlockState(), 2);
                var configured = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                        .getOptional(id(feature)).orElseThrow();
                h.assertTrue(configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), pos)
                        && world.getBlockState(pos).is(expected), "Configured host did not yield " + feature);
                var pick = new ItemStack(Items.IRON_PICKAXE);
                var drops = Block.getDrops(world.getBlockState(pos), world, pos, null, null, pick);
                h.assertTrue(pick.isCorrectToolForDrops(world.getBlockState(pos)) && drops.size() == 1
                        && drops.get(0).is(expected.asItem()) && drops.get(0).getCount() == 1, "Missing survival drop " + feature);
                return drops.get(0);
            } finally {
                world.setBlock(pos, host, 2);
                if (quartz) world.setBlock(pos.east(), contact, 2);
            }
        }

        NativePowerBlockEntity machine(BlockPos pos, NativePowerBlock block, Direction facing) {
            h.setBlock(pos, block.defaultBlockState().setValue(NativePowerBlock.FACING, facing));
            NativePowerBlockEntity machine = TestStackData.getBlockEntity(h, pos);
            electric.add(machine);
            return machine;
        }

        Player operator(BlockEntity target) {
            Player player = h.makeMockPlayer();
            var pos = target.getBlockPos();
            player.setPos(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5);
            return player;
        }

        void crank(NativePowerBlockEntity hand, Player player) {
            h.assertTrue(hand.storedWork() == 0 && hand.crank(player) && !hand.crank(player)
                    && hand.storedWork() == 4, "One mechanical payment per hand crank interval");
            turns++;
        }

        Operator drive(BlockPos load, Direction side) {
            machine(load.relative(side), NativePowerContent.MECHANICAL_GENERATOR.get(), side.getOpposite());
            var hand = machine(load.relative(side, 2), NativePowerContent.HAND_DRIVE.get(), side.getOpposite());
            return new Operator(hand, operator(hand));
        }

        void fireKiln(int turn) {
            // 4 * 193 turns plus one. Hold the last 16 FE of the commit until a further turn after reload.
            for (int index = 0; index < (turn == 193 ? 1 : 4); index++) {
                Operator op = kilnCrew.get(index);
                crank(op.hand(), op.player());
            }
        }

        // Check between turns, after each generator and the furnace buffer have actually emptied.
        void power(int spent) {
            int retained = jaw.energyStorage().getEnergyStored() + sorter.power().getEnergyStored()
                    + (furnace == null ? 0 : furnace.power().getEnergyStored());
            h.assertTrue(electric.stream().allMatch(m -> m.storedWork() == 0 && m.storedEnergy() == 0)
                    && turns * 48 == spent + retained,
                    "Unbalanced generation, turns=" + turns + ", spent=" + spent + ", stored=" + retained);
        }

        IItemHandler port(BlockEntity machine) {
            var result = TestStackData.capability(h.getLevel(), ForgeCapabilities.ITEM_HANDLER,
                    machine.getBlockPos(), Direction.SOUTH);
            h.assertTrue(result != null, "Registered Forge material port");
            return result;
        }

        void insert(BlockEntity machine, int slot, ItemStack actual) {
            var port = port(machine);
            var saved = machine.saveWithoutMetadata();
            h.assertTrue(!actual.isEmpty() && port.insertItem(slot, actual, true).isEmpty()
                    && saved.equals(machine.saveWithoutMetadata()) && port.insertItem(slot, actual, false).isEmpty()
                    && ItemStack.matches(actual, port.getStackInSlot(slot)) && port.extractItem(slot, 1, false).isEmpty(),
                    "Accept and retain the exact input at " + machine.getBlockPos() + " slot " + slot);
        }

        void collect(BlockEntity machine, int first, MaterialLedger... expected) {
            var port = port(machine);
            var missing = new ArrayList<>(List.of(expected));
            for (int slot = 0; slot < first; slot++) h.assertTrue(port.getStackInSlot(slot).isEmpty(), "Unspent feed at " + machine.getBlockPos());
            for (int slot = first; slot < port.getSlots(); slot++) {
                var preview = port.extractItem(slot, 1, true);
                if (preview.isEmpty()) {
                    h.assertTrue(port.getStackInSlot(slot).isEmpty(), "Hidden product at " + slot);
                    continue;
                }
                var actual = port.extractItem(slot, 1, false);
                h.assertTrue(ItemStack.matches(preview, actual) && missing.remove(read(actual))
                        && port.extractItem(slot, 1, false).isEmpty(), "Unexpected or duplicated product " + actual);
                stock.add(actual);
            }
            h.assertTrue(missing.isEmpty(), "Missing product lots at " + machine.getBlockPos() + ": " + missing);
        }

        ItemStack take(MaterialLedger expected) {
            for (int i = 0; i < stock.size(); i++) if (read(stock.get(i)).equals(expected)) return stock.remove(i);
            throw new AssertionError("No such intermediate in stock " + expected);
        }

        void start() {
            copperOre = generate("lode/brochantite", BuiltInRegistries.BLOCK.get(id(brochantite.block())), false);
            saltOre = generate("lode/sylvite", BuiltInRegistries.BLOCK.get(id(sylvite.block())), false);
            quartzOre = generate("quartz_granite_contact_vein", GeologyContent.QUARTZ_ORE.get(), true);
            original = read(copperOre).plus(read(saltOre)).plus(read(quartzOre));
            h.assertTrue(original.totalMicrograms() == 7_237_824_700_000L, "Three measured ore drops");
            jaw = JawCrusherModuleGameTests.buildCrusher(h, JAW, Direction.SOUTH);
            h.setBlock(SORT, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.WEST));
            h.setBlock(SORT.south(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(SORT.north(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(SORT.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(SORT.east(), Blocks.IRON_BLOCK);
            sorter = TestStackData.getBlockEntity(h, SORT);
            Operator crusher = drive(JAW, Direction.SOUTH);
            Operator bench = drive(SORT, Direction.WEST);
            for (int i = 0; i < 80; i++) {
                int turn = i;
                h.runAfterDelay(1 + i * 8, () -> {
                    if (turn < 62) crank(crusher.hand(), crusher.player());
                    crank(bench.hand(), bench.player());
                });
            }
            h.assertTrue(jaw.structureInspection().formed() && sorter.inspect().formed(), "Jaw crusher and optical sorter");
            insert(jaw, 0, copperOre);
        }

        void sort(MineralDeposits.Deposit rock) {
            var lot = MaterialLot.mixture(rock.crushed(), rock.minerals());
            var expected = MaterialLedger.of(lot, rock.minerals().totalMicrograms());
            collect(jaw, 1, expected);
            insert(sorter, 0, take(expected));
        }

        void firstOre() {
            sort(brochantite);
            insert(jaw, 0, saltOre);
            power(980);
        }

        void secondOre() {
            firstConcentrate = mass("brochantite", 138_924_000_000L);
            collect(sorter, 1, firstConcentrate, tails(mass("brochantite", 24_516_000_000L)
                    .plus(mass("silicon_dioxide", 2_466_000_000_000L))));
            sort(sylvite);
            insert(jaw, 0, quartzOre);
            power(3_880);
        }

        void quartzAndKiln() {
            collect(jaw, 1, mass("silicon_dioxide", 2_120_000_000_000L), mass("calcium_carbonate", 530_000_000_000L));
            h.assertTrue(jaw.progress() == 0 && jaw.energyStorage().getEnergyStored() == 36,
                    "62 crank turns pay for three complete 980 FE crushing runs");
            // Reuse the rear of the now empty crusher inside the 7 x 5 x 7 template. Keep its controller and FE.
            for (var p : BlockPos.betweenClosed(FURNACE.offset(-1, 0, -2), FURNACE.offset(1, 2, 0))) {
                h.setBlock(p, ModContent.KILN_BRICKS.get());
            }
            h.setBlock(FURNACE.north().above(), Blocks.AIR);
            h.setBlock(FURNACE.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(FURNACE.south(), Blocks.AIR);
            h.setBlock(FURNACE, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            furnace = TestStackData.getBlockEntity(h, FURNACE);
            var hub = FURNACE.below();
            machine(hub, NativePowerContent.POWER_BUFFER.get(), Direction.UP);
            for (Direction side : Direction.Plane.HORIZONTAL) kilnCrew.add(drive(hub, side));
            h.assertTrue(furnace.inspect().formed() && furnace.power().getEnergyStored() == 0,
                    "Complete lined furnace, no free heat or electricity");
            insert(furnace, 0, take(firstConcentrate));
        }

        void finishSorting() {
            saltConcentrate = mass("sylvite", 604_246_230_000L);
            collect(sorter, 1, saltConcentrate, tails(mass("sylvite", 67_138_470_000L)
                    .plus(mass("sodium_chloride", 1_287_000_000_000L))));
            h.assertTrue(sorter.power().getEnergyStored() == 0 && sorter.progress() == 0 && furnace.progress() > 0,
                    "Optical sorting used all 3,840 FE and the furnace is roasting");
            power(6_780 + 32 * furnace.progress());
        }

        void hydrate() {
            var gas = mass("sulfur_trioxide", 24_480_000_000L);
            var recovered = mass("water", 16_524_000_000L);
            collect(furnace, 2, mass("copper_oxide", 97_920_000_000L), gas, recovered);
            power(17_020);
            insert(furnace, 0, take(gas));
            insert(furnace, 1, take(recovered));
        }

        void sulfate() {
            var acid = mass("sulfuric_acid", 29_988_000_000L);
            collect(furnace, 2, acid, mass("water", 11_016_000_000L));
            power(22_140);
            insert(furnace, 0, take(saltConcentrate));
            var sulfuric = take(acid);
            var player = operator(furnace);
            var selector = new ItemStack(Items.STICK);
            furnace.interact(player, selector);
            h.assertTrue(furnace.selectedProcess() == 1 && ItemStack.matches(sulfuric, port(furnace).insertItem(1, sulfuric, false))
                    && port(furnace).getStackInSlot(1).isEmpty(), "The sodium route rejects the actual acid without loss");
            furnace.interact(player, selector);
            h.assertTrue(furnace.selectedProcess() == 0 && selector.getCount() == 1, "Select sulfate with the stick");
            insert(furnace, 1, sulfuric);
        }

        void leach() {
            var gas = mass("hydrogen_chloride", 22_338_000_000L);
            collect(furnace, 2, mass("potassium_sulfate", 53_304_159_600L), gas, mass("sylvite", 558_592_070_400L));
            power(32_380);
            insert(furnace, 0, take(mass("calcium_carbonate", 530_000_000_000L)));
            var ordinary = take(gas);
            h.assertTrue(ImpurityMaterials.requireContents(ordinary).equals(gas), "The sulfate route produced ordinary HCl");
            insert(furnace, 1, ordinary);
        }

        void unpaidCommit() {
            var inputs = port(furnace);
            h.assertTrue(furnace.progress() == 359 && furnace.power().getEnergyStored() == 16
                    && read(inputs.getStackInSlot(0)).equals(mass("calcium_carbonate", 530_000_000_000L))
                    && read(inputs.getStackInSlot(1)).equals(mass("hydrogen_chloride", 22_338_000_000L))
                    && !furnace.selectNextProcess(), "The last paid step needs another 16 FE and retains both lots");
            for (int i = 2; i < inputs.getSlots(); i++) h.assertTrue(inputs.getStackInSlot(i).isEmpty(), "Premature leach product");
            power(43_868);
        }

        void powerLoss() {
            unpaidCommit();
            var previous = furnace;
            var items = port(previous);
            var power = previous.power();
            var saved = previous.saveWithFullMetadata();
            var pos = previous.getBlockPos();
            furnace = (MineralPlantEntity) BlockEntity.loadStatic(pos, previous.getBlockState(), saved.copy());
            h.assertTrue(furnace != null, "Furnace save should decode");
            h.getLevel().removeBlockEntity(pos);
            h.getLevel().setBlockEntity(furnace);
            h.assertTrue(furnace.saveWithFullMetadata().equals(saved) && furnace.inspect().formed()
                    && items.getStackInSlot(0).isEmpty() && items.extractItem(2, 1, false).isEmpty()
                    && power.receiveEnergy(16, false) == 0, "Exact paid reservation and invalidated old handles");
            unpaidCommit();
        }

        void restart() {
            unpaidCommit();
            Operator op = kilnCrew.get(0);
            crank(op.hand(), op.player());
        }

        void finish() {
            collect(furnace, 2, mass("calcium_chloride", 33_966_000_000L), mass("carbon_dioxide", 13_464_000_000L),
                    mass("water", 5_508_000_000L), mass("calcium_carbonate", 499_400_000_000L));
            power(43_900);
            var products = stock.stream().map(MineralAcidWorkshopGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
            h.assertTrue(turns == 916 && jaw.energyStorage().getEnergyStored() == 36 && sorter.power().getEnergyStored() == 0
                    && furnace.progress() == 0 && furnace.power().getEnergyStored() == 32 && stock.size() == 11
                    && products.totalMicrograms() == original.totalMicrograms()
                    && products.elementalComposition().equals(original.elementalComposition()),
                    "All eleven actual products including both tails must account for the three ore drops");
            System.out.println("MINERAL_ACID_WORKSHOP_PASS generated_FE=43968 spent_FE=43900 left_FE=68"
                    + " HCl_ug=22338000000 CaCl2_ug=33966000000 total_ug=" + products.totalMicrograms());
            h.succeed();
        }
    }
}
