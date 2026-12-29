package org.astratech.content.standardization;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.aluminium.AluminiumProcess;
import org.astratech.content.ceramics.CeramicProcess;
import org.astratech.content.ceramics.CeramicWorkshopBlock;
import org.astratech.content.ceramics.CeramicWorkshopEntity;
import org.astratech.content.ceramics.CeramicsContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.MaterialBlocks;

/** Actual sample selection, mechanical metering and the registered washing trough. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class AluminiumBathGameTests {
    private static final long G = 1_000_000L;
    private static final BlockPos SCALE = new BlockPos(2, 2, 2);
    private static final BlockPos TROUGH = new BlockPos(5, 2, 7);
    private static final String WORKSHOP = CeramicWorkshopEntity.STATE_KEY;
    private AluminiumBathGameTests() { }

    @GameTest(template = "empty", batch = "aluminium_bath_contract")
    public static void newScaleStopsAppendWithoutChangingAnyEstablishedSelectionPosition(GameTestHelper h) {
        var scale = placeScale(h, SCALE);
        List<String> sequence = List.of(
                "ABSORBER", "BRINE", "STEAM", "CHARCOAL", "SALT", "CALCITE", "ELECTRODE", "FLOW_TEST",
                "CERAMIC", "VESSEL", "SOLVENT", "QUARTZ", "CARBON", "MOTHER", "GLASS_QUARTZ", "LINING_QUARTZ",
                "LINING_ALUMINA", "CASTING_COPPER", "CHARCOAL_32", "CHARCOAL_40", "WASH_WATER", "CERAMIC_KAOLINITE",
                "CERAMIC_METAKAOLIN", "CERAMIC_MULLITE", "CERAMIC_SILICA", "PORCELAIN_KAOLIN", "PORCELAIN_QUARTZ",
                "PORCELAIN_FELDSPAR", "PORCELAIN_WATER", "ALUMINIUM_CRYOLITE", "ALUMINIUM_FLUORIDE",
                "ALUMINIUM_ALUMINA", "ALUMINIUM_CASTING", "BATTERY_GRID", "BATTERY_QUARTZ", "BATTERY_OXIDE",
                "BATTERY_PASTE_ACID", "BATTERY_PASTE_WATER", "BATTERY_FILL_ACID", "BATTERY_FILL_WATER");
        h.assertTrue(MeteringProgram.values().length == sequence.size(), "The complete dial retains every established stop and appends all seven battery stops");
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(scale.getBlockPos().getCenter());
            for (String expected : sequence) {
                h.assertTrue(program(scale).equals(expected), "Original mechanical detent remains at its established position before appended stops: " + expected);
                scale.select(player);
            }
            h.assertTrue(program(scale).equals("ABSORBER"), "Forward cycle wraps once after the final appended battery stop");
            player.setShiftKeyDown(true);
            for (int index = sequence.size() - 1; index >= 0; index--) {
                scale.select(player);
                h.assertTrue(program(scale).equals(sequence.get(index)), "Sneaking traverses exactly the same established sequence in reverse");
            }
            h.assertTrue(program(scale).equals("ABSORBER"), "The complete reverse cycle returns to the original stop after wrapping through all battery stops");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "aluminium_bath_contract")
    public static void fourActualSampleProgramsKeepComplementaryLotsAndFeedTheirRealBathIntoTheTrough(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            MaterialLedger cryolite = saltCounterexample(AluminiumProcess.CRYOLITE);
            MaterialLedger fluoride = saltCounterexample(AluminiumProcess.ALUMINIUM_FLUORIDE);
            MaterialLedger[] feeds = {cryolite, fluoride,
                    amount(MaterialCatalog.ALUMINIUM_OXIDE, 11_628 * G),
                    amount(AluminiumProcess.ALUMINIUM, 135 * G)};
            MaterialIdentity[] identities = {AluminiumProcess.CRYOLITE, AluminiumProcess.ALUMINIUM_FLUORIDE,
                    MaterialCatalog.ALUMINIUM_OXIDE, AluminiumProcess.ALUMINIUM};
            long[] doses = {84_000 * G, 16_800 * G, 11_526 * G, 108 * G};
            String[] programs = {"ALUMINIUM_CRYOLITE", "ALUMINIUM_FLUORIDE", "ALUMINIUM_ALUMINA", "ALUMINIUM_CASTING"};
            List<ItemStack> measured = new ArrayList<>();
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                for (int index = 0; index < programs.length; index++) {
                    var scale = placeScale(h, SCALE.east(index * 3));
                    ItemStack feed = ImpurityMaterials.create(feeds[index]);
                    ItemStack original = feed.copy();
                    player.setPos(scale.getBlockPos().getCenter());
                    sampleHead(h, scale, player, feed);
                    h.assertTrue(program(scale).equals(programs[index]) && ItemStack.matches(original, feed),
                            "Actual portioning-head sample selects " + programs[index] + " without consuming or rewriting it");
                    sampleHead(h, scale, player, feed);
                    h.assertTrue(program(scale).equals(programs[index]) && ItemStack.matches(original, feed),
                            "Repeating the unique material sample preserves its selected program and actual lots");
                    var expected = feeds[index].partition(doses[index]);
                    if (index < 2) {
                        h.assertTrue(!expected.portion().elementalComposition().equals(amount(identities[index], doses[index]).elementalComposition()),
                                "Regression fixture retains a non-default integer element vector for " + programs[index]);
                    }
                    CompoundTag empty = scale.saveWithFullMetadata();
                    h.assertTrue(scale.items(Direction.NORTH).insertItem(0, feed.copy(), true).isEmpty()
                                    && scale.saveWithFullMetadata().equals(empty), "Actual feed insertion preview changes no scale state");
                    h.assertTrue(scale.items(Direction.NORTH).insertItem(0, feed.copy(), false).isEmpty() && scale.signal() == 15,
                            "The actual selected scale accepts the complete real material charge");
                    CompoundTag loaded = scale.saveWithFullMetadata();
                    h.assertTrue(scale.receiveWork(9, Direction.SOUTH, true) == 1
                                    && scale.receiveWork(1, Direction.NORTH, false) == 0
                                    && scale.saveWithFullMetadata().equals(loaded), "Meter simulation and the wrong shaft face preserve all state");
                    h.assertTrue(scale.receiveWork(9, Direction.SOUTH, false) == 1, "A real stroke consumes exactly one mechanical work unit");
                    CompoundTag paid = scale.saveWithFullMetadata();
                    h.assertTrue(scale.receiveWork(9, Direction.SOUTH, false) == 0 && scale.saveWithFullMetadata().equals(paid),
                            "Occupied outlets and same-tick repetition cannot duplicate a paid dose");
                    ItemStack simulated = scale.items(Direction.DOWN).extractItem(1, 1, true);
                    h.assertTrue(read(simulated).equals(expected.portion()) && scale.saveWithFullMetadata().equals(paid),
                            "Simulated extraction exposes the actual dose while retaining it");
                    scale.loadCustomOnly(paid, h.getLevel().registryAccess());
                    h.assertTrue(scale.saveWithFullMetadata().equals(paid) && program(scale).equals(programs[index]),
                            "Selected stop, complementary tail, dose and paid stroke survive canonical reload");
                    ItemStack dose = scale.items(Direction.DOWN).extractItem(1, 1, false);
                    ItemStack tail = scale.items(Direction.NORTH).getStackInSlot(0);
                    h.assertTrue(read(dose).equals(expected.portion()) && read(tail).equals(expected.remainder())
                                    && read(dose).totalMicrograms() == doses[index] && !tail.isEmpty(),
                            "Actual portion and nonempty surplus retain the exact original complementary lot vectors");
                    assertClosed(h, feeds[index], List.of(dose, tail));
                    h.assertTrue(scale.items(Direction.NORTH).extractItem(0, 1, false).isEmpty()
                                    && scale.items(Direction.NORTH).getStackInSlot(2).isEmpty() && ItemStack.matches(feed, original),
                            "Automation cannot steal the feed, no coolant is invented and the sample stays unchanged");
                    player.setShiftKeyDown(true);
                    scale.interact(player, ItemStack.EMPTY);
                    player.setShiftKeyDown(false);
                    List<ItemStack> returned = new ArrayList<>();
                    for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
                        ItemStack item = player.getInventory().removeItemNoUpdate(slot);
                        if (!item.isEmpty()) returned.add(item);
                    }
                    h.assertTrue(returned.size() == 1 && ItemStack.matches(returned.get(0), tail) && scale.items(Direction.NORTH).getStackInSlot(0).isEmpty(),
                            "Normal sneaking retrieval returns the sole exact feed tail to the survival player");
                    measured.add(dose);
                }
                var trough = placeTrough(h, Direction.NORTH);
                player.setPos(trough.getBlockPos().getCenter());
                selectBathWithStick(h, trough, player);
                ItemStack cryoliteDose = measured.get(0);
                ItemStack fluorideDose = measured.get(1);
                h.assertTrue(trough.items().insertItem(0, cryoliteDose.copy(), false).isEmpty()
                                && trough.items().insertItem(1, fluorideDose.copy(), false).isEmpty(),
                        "Real trough accepts both actual non-default doses obtained from real scales");
                for (int step = 0; step < 240; step++) {
                    nextTick(h);
                    h.assertTrue(trough.receiveWork(8, Direction.NORTH, false) == 1, "Each of 240 actual bath mixing strokes is paid");
                }
                List<ItemStack> products = collect(trough);
                h.assertTrue(products.size() == 1 && trough.progress() == 0 && trough.result() == ProcessingBatch.TickResult.COMPLETED,
                        "Two exact real scale doses produce one complete bath without surplus salt");
                MaterialLedger actualSalts = read(cryoliteDose).plus(read(fluorideDose));
                MaterialLedger expectedBath = MaterialLedger.of(MaterialLot.mixture(AluminiumProcess.BATH, actualSalts), 100_800 * G);
                h.assertTrue(read(products.get(0)).equals(expectedBath) && AluminiumProcess.accepts(1, products.get(0)),
                        "The actual bath retains both non-default salt histories and is accepted by the electrolysis consumer");
                assertClosed(h, actualSalts, products);
                h.assertTrue(AluminiumProcess.prepare(measured.get(2), products.get(0),
                                new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get())) != null,
                        "The physically produced bath and precisely metered alumina form a usable electrolysis charge");
            }
            h.succeed();
        } finally { restoreTime(h, originalTime); }
    }

    @GameTest(template = "empty", batch = "aluminium_bath_contract")
    public static void rotatedTroughPays240StrokesAndKeepsExactSaltTailsAcrossFullOutputAndStructurePauses(GameTestHelper h) {
        long originalTime = h.getLevel().getGameTime();
        try {
            Direction front = Direction.EAST;
            var trough = placeTrough(h, front);
            try (var players = new GameTestPlayers(h)) {
                var player = players.create(); player.setPos(trough.getBlockPos().getCenter());
                selectBathWithStick(h, trough, player);
            }
            MaterialLedger cryolite = sampled(amount(AluminiumProcess.CRYOLITE, 84_000 * G + 137));
            MaterialLedger fluoride = sampled(amount(AluminiumProcess.ALUMINIUM_FLUORIDE, 16_800 * G + 251));
            ItemStack first = ImpurityMaterials.create(cryolite), second = ImpurityMaterials.create(fluoride);
            h.assertTrue(trough.items().insertItem(0, first.copy(), false).isEmpty()
                            && trough.items().insertItem(1, second.copy(), false).isEmpty(), "Rotated real trough accepts oversized actual salts");
            CompoundTag loaded = trough.saveWithFullMetadata();
            h.assertTrue(trough.receiveWork(1, front.getOpposite(), false) == 0 && trough.receiveWork(1, front, true) == 1
                            && trough.saveWithFullMetadata().equals(loaded), "Only the open front accepts work and simulation is inert");
            int paid = 0;
            for (; paid < 73; paid++) {
                nextTick(h);
                h.assertTrue(trough.receiveWork(4, front, false) == 1, "One work unit per actual mixing step");
            }
            h.assertTrue(trough.progress() == 73 && trough.items().getStackInSlot(3).isEmpty(), "No premature bath after 73 paid strokes");
            List<ItemStack> blockers = fillOutputs(h, trough);
            nextTick(h);
            CompoundTag blocked = trough.saveWithFullMetadata();
            h.assertTrue(trough.receiveWork(4, front, true) == 0 && trough.receiveWork(4, front, false) == 0
                            && trough.saveWithFullMetadata().equals(blocked), "Full outputs refuse work without losing paid progress or actual input");
            trough.loadCustomOnly(blocked, h.getLevel().registryAccess());
            h.assertTrue(!trough.quarantined() && trough.saveWithFullMetadata().equals(blocked), "The complete full-output reservation survives reload");
            clearBlockers(h, trough, blockers);
            BlockPos chute = local(front, -1, 0, 0);
            var previous = h.getBlockState(chute);
            h.setBlock(chute, Blocks.AIR);
            CompoundTag missing = trough.saveWithFullMetadata();
            h.assertTrue(!trough.inspect().formed() && trough.receiveWork(4, front, false) == 0
                            && trough.saveWithFullMetadata().equals(missing), "Missing real fine chute pauses without charging shaft work");
            h.setBlock(chute, previous);
            for (; paid < 239; paid++) {
                nextTick(h);
                h.assertTrue(trough.receiveWork(4, front, false) == 1, "Restored structure resumes the remaining genuine strokes");
                CompoundTag once = trough.saveWithFullMetadata();
                h.assertTrue(trough.receiveWork(4, front, false) == 0 && trough.saveWithFullMetadata().equals(once),
                        "Repeated same-tick calls cannot earn or spend a second work unit");
            }
            h.assertTrue(trough.progress() == 239, "Exactly one paid commit stroke remains");
            blockers = fillOutputs(h, trough); nextTick(h);
            CompoundTag finalPause = trough.saveWithFullMetadata();
            h.assertTrue(trough.receiveWork(4, front, false) == 0 && trough.saveWithFullMetadata().equals(finalPause),
                    "A full output cannot consume the 240th commit stroke");
            clearBlockers(h, trough, blockers);
            h.assertTrue(trough.receiveWork(4, front, false) == 1, "Unblocking permits the sole remaining actual paid commit");
            paid++;
            h.assertTrue(paid == 240 && trough.progress() == 0 && trough.result() == ProcessingBatch.TickResult.COMPLETED,
                    "Complete the actual trough with exactly 240 accepted work units including its commit");
            List<ItemStack> outputs = collect(trough);
            h.assertTrue(outputs.size() == 3, "Output contains one bath and both actual salt surplus packets");
            var cryoliteCut = cryolite.partition(84_000 * G);
            var fluorideCut = fluoride.partition(16_800 * G);
            MaterialLedger salts = cryoliteCut.portion().plus(fluorideCut.portion());
            MaterialLedger bath = MaterialLedger.of(MaterialLot.mixture(AluminiumProcess.BATH, salts), 100_800 * G);
            h.assertTrue(read(outputs.get(0)).equals(bath) && read(outputs.get(1)).equals(cryoliteCut.remainder())
                            && read(outputs.get(2)).equals(fluorideCut.remainder())
                            && read(outputs.get(1)).totalMicrograms() == 137 && read(outputs.get(2)).totalMicrograms() == 251,
                    "The bath and both tiny remainders preserve the actual complementary source lots without default reconstruction");
            assertClosed(h, cryolite.plus(fluoride), outputs);
            h.assertTrue(trough.items().getStackInSlot(0).isEmpty() && trough.items().getStackInSlot(1).isEmpty()
                            && trough.items().getStackInSlot(2).isEmpty() && trough.items().getStackInSlot(11).isEmpty()
                            && trough.items().getStackInSlot(12).isEmpty(), "No input, fuel, invented water, flue or ash remains in this cold mixing route");
            h.assertTrue(trough.receiveWork(4, front, false) == 0 && collect(trough).isEmpty(), "The committed bath cannot be extracted or paid twice");
            h.succeed();
        } finally { restoreTime(h, originalTime); }
    }

    @GameTest(template = "empty", batch = "aluminium_bath_contract")
    public static void actualAluminaMeterStillRejectsOffStoichiometryWhileTheTwoBathSaltsRetainTheirActualVectors(GameTestHelper h) {
        var scale = placeScale(h, SCALE);
        long mass = 11_526 * G;
        // Three legitimate source packets. Their actual pooled vector has one excess Al µg and one missing O µg.
        MaterialLedger pooled = amount(MaterialCatalog.ALUMINIUM_OXIDE, mass - 2)
                .plus(amount(MaterialCatalog.ALUMINIUM_OXIDE, 1).times(2));
        h.assertTrue(pooled.totalMicrograms() == mass
                        && !pooled.elementalComposition().equals(amount(MaterialCatalog.ALUMINIUM_OXIDE, mass).elementalComposition()),
                "The strict-alumina regression fixture is an actual pooled source with a distinct element vector");
        ItemStack feed = ImpurityMaterials.create(pooled), original = feed.copy();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create(); player.setPos(scale.getBlockPos().getCenter());
            sampleHead(h, scale, player, feed);
            h.assertTrue(program(scale).equals("ALUMINIUM_ALUMINA"), "The real sample still identifies alumina");
            CompoundTag before = scale.saveWithFullMetadata();
            h.assertTrue(ItemStack.matches(scale.items(Direction.NORTH).insertItem(0, feed.copy(), true), feed)
                            && ItemStack.matches(scale.items(Direction.NORTH).insertItem(0, feed.copy(), false), feed)
                            && scale.receiveWork(1, Direction.SOUTH, false) == 0 && scale.saveWithFullMetadata().equals(before)
                            && ItemStack.matches(feed, original), "The actual strict alumina stop refuses an off-stoichiometric complete charge without material or work loss");
        }
        h.succeed();
    }

    private static ProcessScaleEntity placeScale(GameTestHelper h, BlockPos pos) {
        h.setBlock(pos.below(), Blocks.STONE);
        h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.NORTH));
        h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        var scale = (ProcessScaleEntity) h.getBlockEntity(pos);
        h.assertTrue(scale != null && scale.operational(), "Registered fitted process scale is live");
        return scale;
    }
    private static void sampleHead(GameTestHelper h, ProcessScaleEntity scale, net.minecraft.server.level.ServerPlayer player, ItemStack sample) {
        BlockPos head = scale.getBlockPos().above();
        var hit = new BlockHitResult(head.getCenter(), Direction.UP, head, false);
        ((PortioningHeadBlock) MaterialBlocks.PORTIONING_UNIT.get()).useItemOn(sample, h.getLevel().getBlockState(head),
                h.getLevel(), head, player, InteractionHand.MAIN_HAND, hit);
    }
    private static String program(ProcessScaleEntity scale) { return scale.saveWithFullMetadata().getCompound("ProcessScale").getString("Program"); }
    private static CeramicWorkshopEntity placeTrough(GameTestHelper h, Direction front) {
        for (int x = -1; x <= 1; x++) for (int depth = 0; depth <= 1; depth++) h.setBlock(local(front, x, -1, depth), Blocks.COBBLESTONE);
        for (int x = -1; x <= 1; x++) h.setBlock(local(front, x, 0, 1), Blocks.BARREL);
        h.setBlock(local(front, -1, 0, 0), MineralProcessingContent.FINE_CHUTE.get());
        h.setBlock(local(front, 1, 0, 0), MineralProcessingContent.COARSE_CHUTE.get());
        h.setBlock(TROUGH.above(), MineralProcessingContent.SIZING_SCREEN.get());
        h.setBlock(TROUGH, CeramicsContent.WASHER.get().defaultBlockState().setValue(CeramicWorkshopBlock.FACING, front));
        var entity = (CeramicWorkshopEntity) h.getBlockEntity(TROUGH);
        h.assertTrue(entity != null && entity.inspect().formed() && entity.operational(), "Independent oriented washing-trough blueprint forms");
        return entity;
    }
    private static BlockPos local(Direction front, int x, int y, int depth) {
        return TROUGH.relative(front.getClockWise(), x).relative(front.getOpposite(), depth).offset(0, y, 0);
    }
    private static void selectBathWithStick(GameTestHelper h, CeramicWorkshopEntity trough, net.minecraft.server.level.ServerPlayer player) {
        List<CeramicProcess.Mode> order = List.of(CeramicProcess.Mode.WASH, CeramicProcess.Mode.MIX,
                CeramicProcess.Mode.PORCELAIN_BLEND, CeramicProcess.Mode.PORCELAIN_FORM, CeramicProcess.Mode.ALUMINIUM_BATH_BLEND);
        ItemStack stick = new ItemStack(Items.STICK);
        for (var expected : order) {
            h.assertTrue(trough.mode() == expected, "Stick cycle retains each existing cold-workshop mode before the new bath mode");
            trough.interact(player, stick);
            h.assertTrue(stick.getCount() == 1 && !stick.hasTag(), "Mode selection never consumes or rewrites the stick");
        }
        h.assertTrue(trough.mode() == CeramicProcess.Mode.WASH, "Cold mode cycle returns to washing after the new bath stop");
        for (int index = 0; index < 4; index++) trough.interact(player, stick);
        h.assertTrue(trough.mode() == CeramicProcess.Mode.ALUMINIUM_BATH_BLEND, "Player selects bath mixing through the real normal interaction");
    }
    private static MaterialLedger saltCounterexample(MaterialIdentity identity) {
        // Ordinary oversized batches retain complementary rounding in the actual dose and tail.
        if (identity.equals(AluminiumProcess.CRYOLITE)) {
            return amount(identity, 84_000 * G + 5);
        }
        if (identity.equals(AluminiumProcess.ALUMINIUM_FLUORIDE)) {
            return amount(identity, 16_800 * G + 1);
        }
        throw new IllegalArgumentException("Expected one of the two bath salts");
    }
    private static List<ItemStack> fillOutputs(GameTestHelper h, CeramicWorkshopEntity trough) {
        ItemStackHandler inventory = new ItemStackHandler(CeramicWorkshopEntity.SLOTS);
        for (int slot = 0; slot < CeramicWorkshopEntity.OUTPUT; slot++) inventory.setStackInSlot(slot, trough.items().getStackInSlot(slot));
        List<ItemStack> blockers = new ArrayList<>();
        for (int slot = 3; slot < 11; slot++) {
            ItemStack blocker = ImpurityMaterials.create(amount(MaterialCatalog.QUARTZ, (slot + 1L) * G));
            inventory.setStackInSlot(slot, blocker); blockers.add(blocker.copy());
        }
        // Canonical state injection is confined to constructing occupied unrelated output slots.
        CompoundTag saved = trough.saveWithFullMetadata(); saved.getCompound(WORKSHOP).put("Inventory", inventory.serializeNBT());
        trough.loadCustomOnly(saved, h.getLevel().registryAccess());
        h.assertTrue(!trough.quarantined(), "Canonical unrelated output packets create a valid blocked fixture");
        return blockers;
    }
    private static void clearBlockers(GameTestHelper h, CeramicWorkshopEntity trough, List<ItemStack> blockers) {
        for (int index = 0; index < blockers.size(); index++) {
            ItemStack returned = trough.items().extractItem(3 + index, 64, false);
            h.assertTrue(ItemStack.matches(returned, blockers.get(index)), "Each occupied-output fixture packet is recovered intact");
        }
    }
    private static List<ItemStack> collect(CeramicWorkshopEntity trough) {
        List<ItemStack> result = new ArrayList<>();
        for (int slot = CeramicWorkshopEntity.OUTPUT; slot < CeramicWorkshopEntity.SLOTS; slot++) {
            ItemStack stack = trough.items().extractItem(slot, 64, false); if (!stack.isEmpty()) result.add(stack);
        }
        return result;
    }
    private static void assertClosed(GameTestHelper h, MaterialLedger source, List<ItemStack> products) {
        MaterialLedger actual = products.stream().map(AluminiumBathGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
        h.assertTrue(actual.totalMicrograms() == source.totalMicrograms() && actual.elementalComposition().equals(source.elementalComposition()),
                "Actual sources, products and complementary tails close every microgram and every element");
    }
    private static MaterialLedger read(ItemStack stack) { return stack.isEmpty() ? MaterialLedger.EMPTY : AluminiumProcess.read(stack); }
    private static MaterialLedger amount(MaterialIdentity identity, long mass) { return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass); }
    private static MaterialLedger sampled(MaterialLedger actual) { var cut = actual.partition(1); return cut.portion().plus(cut.remainder()); }
    private static void nextTick(GameTestHelper h) { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(h.getLevel().getGameTime() + 1); }
    private static void restoreTime(GameTestHelper h, long time) { ((ServerLevelData) h.getLevel().getLevelData()).setGameTime(time); }
}
