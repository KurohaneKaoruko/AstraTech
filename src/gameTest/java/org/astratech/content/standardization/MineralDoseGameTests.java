package org.astratech.content.standardization;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

import static org.astratech.content.geology.ores.MineralDeposits.amount;
import static org.astratech.content.geology.ores.MineralDeposits.phase;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MineralDoseGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);

    private static ProcessScaleEntity place(GameTestHelper h, BlockPos pos) {
        h.setBlock(pos.below(), Blocks.STONE);
        h.setBlock(pos, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.NORTH));
        h.setBlock(pos.above(), MaterialBlocks.PORTIONING_UNIT.get());
        return TestStackData.getBlockEntity(h, pos);
    }

    private static IItemHandler port(ProcessScaleEntity scale, Direction side) {
        return TestStackData.capability(scale.getLevel(), ForgeCapabilities.ITEM_HANDLER, scale.getBlockPos(), side);
    }

    private static CompoundTag state(ProcessScaleEntity scale) {
        return scale.saveWithoutMetadata().getCompound("ProcessScale");
    }

    private static void click(GameTestHelper h, ServerPlayer player, ProcessScaleEntity scale, boolean top) {
        var pos = top ? scale.getBlockPos().above() : scale.getBlockPos();
        player.setPos(scale.getBlockPos().getCenter().add(0, 0, -2));
        var hit = new BlockHitResult(pos.getCenter().add(0, 0, -.5), Direction.NORTH, pos, false);
        h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                .consumesAction(), "Expected an interaction with the " + (top ? "head" : "scale"));
    }

    private static void select(GameTestHelper h, ServerPlayer player, ProcessScaleEntity scale, ItemStack sample, String expected) {
        var snapshot = sample.copy();
        player.setItemInHand(InteractionHand.MAIN_HAND, sample);
        click(h, player, scale, true);
        h.assertTrue(ItemStack.matches(snapshot, player.getMainHandItem()) && state(scale).getString("Program").equals(expected),
                "Keep the sample and select " + expected);
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }

    private static ItemStack ore(String species) {
        return MineralDeposits.deposits().stream().filter(d -> d.key().equals(species)).findFirst().orElseThrow().stack();
    }

    private static List<ItemStack> sorted(ItemStack ore) {
        var crushed = MineralProcessingContent.findRecipe(ore).orElseThrow().products().get(0);
        return MineralProcesses.sort(crushed).products();
    }

    private static ItemStack meter(GameTestHelper h, ServerPlayer player, ProcessScaleEntity scale,
                                   ItemStack feed, String setting, long mass) {
        var expected = read(feed);
        select(h, player, scale, feed, setting);
        int count = feed.getCount();
        for (int i = 1; i <= count; i++) {
            click(h, player, scale, false);
            h.assertTrue(player.getMainHandItem().getCount() == count-i && scale.signal() == (i==count ? 15 : 3),
                    "One physical item per click on " + setting + " input " + i);
        }
        var bottom = port(scale, Direction.DOWN);
        h.assertTrue(scale.receiveWork(2, Direction.SOUTH, true) == 1 && bottom.extractItem(1,1,true).isEmpty(), "Preview is free");
        click(h, player, scale, false);
        var dose = bottom.extractItem(1,1,true);
        h.assertTrue(scale.signal() == 0 && ImpurityMaterials.requireContents(dose).totalMicrograms() == mass
                && scale.receiveWork(2,Direction.SOUTH,false) == 0 && ItemStack.matches(dose,bottom.extractItem(1,1,false))
                && bottom.extractItem(1,1,false).isEmpty(), "One paid dose of " + setting);
        var tail = port(scale, Direction.WEST).getStackInSlot(0);
        h.assertTrue(read(dose).plus(tail.isEmpty() ? MaterialLedger.EMPTY : read(tail)).equals(expected), "Retain every original lot of " + setting);
        return dose;
    }

    @GameTest(template = "empty", batch = "silicon_meter")
    public static void furnaceGramsAndSortedMineralsSupplyOneMagnesiumAndTitaniumCycle(GameTestHelper h) {
        ItemStack magnesite = ore("magnesite"), rutile = ore("rutile");
        var mg = sorted(magnesite);
        var ti = sorted(rutile);
        var calcined = MineralProcesses.react(mg.get(0), ItemStack.EMPTY);
        var quartz = ImpurityMaterials.create(SiliconReductionProcess.ledger(MaterialCatalog.QUARTZ, 60_000_000L));
        var carbon = StandardMaterials.gram(phase("carbon")).copyWithCount(24);
        var reduction = SiliconReductionProcess.prepare(quartz, carbon);
        h.assertTrue(calcined != null && calcined.products().size() == 2 && reduction != null && reduction.products().size() == 2,
                "The actual mineral and silicon methods must supply both process feeds and gases");
        var packed = MaterialStackPacking.prepareWholeStandardUnits(read(reduction.products().get(0)));
        h.assertTrue(packed.ready() && packed.stacks().size() == 1 && packed.remainder().equals(MaterialLedger.EMPTY), "No fictitious silicon remainder");
        var grams = packed.stacks().get(0);
        var oxide = calcined.products().get(0);
        h.assertTrue(grams.getCount() == 28 && StandardMaterials.isGramItem(grams.getItem()) && MineralProcesses.react(oxide, grams) == null,
                "The mineral inlet must not silently consume 28 separate items as one");
        var siliconScale = place(h, POS);
        var oxideScale = place(h, POS.east(2));
        var oreScale = place(h, POS.south(2));
        var metalScale = place(h, POS.south(2).east(2));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var silicon = meter(h, player, siliconScale, grams, "SILICON", 28_000_000L);
            var magnesia = meter(h, player, oxideScale, oxide, "MAGNESIUM_OXIDE", 80_611_000L);
            var concentrate = meter(h, player, oreScale, ti.get(0), "RUTILE", 79_867_000L);
            var vacuum = MineralProcesses.react(magnesia, silicon);
            h.assertTrue(vacuum != null && vacuum.method().equals("vacuum") && vacuum.products().size() == 2
                    && vacuum.definition().input().equals(read(magnesia).plus(read(silicon)))
                    && read(vacuum.products().get(0)).equals(amount("magnesium",48_611_000L))
                    && read(vacuum.products().get(1)).equals(amount("silicon_dioxide",60_000_000L)), "Exactly one reduction charge");
            var magnesium = meter(h, player, metalScale, vacuum.products().get(0), "MAGNESIUM", 48_611_000L);
            var titanium = MineralProcesses.react(concentrate, magnesium);
            h.assertTrue(titanium != null && titanium.method().equals("magnesium") && titanium.products().size() == 2
                    && titanium.definition().input().equals(read(concentrate).plus(read(magnesium)))
                    && read(titanium.products().get(0)).equals(amount("titanium",47_867_000L))
                    && read(titanium.products().get(1)).equals(read(magnesia)), "Return the whole oxide charge after titanium reduction");
            var source = read(magnesite).plus(read(rutile)).plus(read(quartz)).plus(read(carbon));
            var all = MaterialLedger.EMPTY;
            for (var part : List.of(mg.get(1), ti.get(1), calcined.products().get(1), reduction.products().get(1),
                    port(oxideScale, Direction.WEST).getStackInSlot(0), port(oreScale, Direction.WEST).getStackInSlot(0),
                    vacuum.products().get(1), titanium.products().get(0), titanium.products().get(1))) all = all.plus(read(part));
            h.assertTrue(source.totalMicrograms() == 4_924_047_700_000L && source.totalMicrograms() == all.totalMicrograms()
                    && source.elementalComposition().equals(all.elementalComposition()), "Close both ores, two gases, gangue, feed tails and returned oxide");
            System.out.println("SILICON_METER_PASS Si_g=28 MgO_ug=80611000 rutile_ug=79867000 Mg_ug=48611000 Ti_ug=47867000 balanced_ug=" + all.totalMicrograms());
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "silicon_meter")
    public static void samplesAreReadOnlyAndOldAndCeramicDetentsSurvive(GameTestHelper h) {
        var scale = place(h, POS);
        var original = state(scale);
        var stops = List.of("ABSORBER", "BRINE", "STEAM", "CHARCOAL", "SALT", "CALCITE", "ELECTRODE", "FLOW_TEST", "CERAMIC", "VESSEL",
                "SOLVENT", "QUARTZ", "CARBON", "MOTHER", "GLASS_QUARTZ", "LINING_QUARTZ", "LINING_ALUMINA", "CASTING_COPPER", "CHARCOAL_32", "CHARCOAL_40",
                "WASH_WATER", "CERAMIC_KAOLINITE", "CERAMIC_METAKAOLIN", "CERAMIC_MULLITE", "CERAMIC_SILICA",
                "PORCELAIN_KAOLIN", "PORCELAIN_QUARTZ", "PORCELAIN_FELDSPAR", "PORCELAIN_WATER",
                "ALUMINIUM_CRYOLITE", "ALUMINIUM_FLUORIDE", "ALUMINIUM_ALUMINA", "ALUMINIUM_CASTING",
                "BATTERY_GRID", "BATTERY_QUARTZ", "BATTERY_OXIDE", "BATTERY_PASTE_ACID", "BATTERY_PASTE_WATER",
                "BATTERY_FILL_ACID", "BATTERY_FILL_WATER");
        h.assertTrue(original.getInt("Version")==1 && MeteringProgram.values().length == stops.size(), "Preserve the saved version and all old positions, then append the seven battery stops after aluminium");
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            for (int step : new int[]{1, -1}) {
                player.setShiftKeyDown(step < 0);
                for (int i = 1; i<=stops.size(); i++) {
                    click(h, player, scale, true);
                    var expected = original.copy();
                    expected.putString("Program", stops.get(Math.floorMod(i*step, stops.size())));
                    var saved = scale.saveWithoutMetadata();
                    scale.loadCustomOnly(saved, h.getLevel().registryAccess());
                    h.assertTrue(scale.operational() && state(scale).equals(expected), "Wrong dial stop " + i + " direction " + step);
                }
            }
            player.setShiftKeyDown(false);
            var silicon = StandardMaterials.gram(phase("silicon"));
            select(h, player, scale, silicon.copy(), "SILICON");
            select(h, player, scale, ItemStack.EMPTY, "ABSORBER");
            select(h, player, scale, silicon.copy(), "SILICON");
            player.setShiftKeyDown(true);
            select(h, player, scale, ItemStack.EMPTY, "CHARCOAL_40");
            player.setShiftKeyDown(false);
            select(h, player, scale, silicon.copy(), "SILICON");
            var sealed = ImpurityMaterials.create(amount("silicon",28_000_000));
            MaterialStackData.setCustomData(sealed, new CompoundTag());
            var decorated = silicon.copy();
            decorated.getOrCreateTag().putInt("fixture", 5);
            var inside = silicon.copy();
            inside.getOrCreateTag().getCompound(MaterialComponents.STANDARD_MATTER.name()).putInt("fixture", 5);
            var corrupted = silicon.copy();
            corrupted.getOrCreateTag().putString(MaterialComponents.STANDARD_PARTICLE_COUNT.name(), "unknown");
            var nested = ImpurityMaterials.create(MaterialLedger.of(new MaterialLot(phase("silicon"), amount("silicon", 1_000_000)), 1_000_000));
            var mixed = ImpurityMaterials.create(amount("silicon", 27_000_000).plus(amount("carbon", 1_000_000)));
            var wrapper = TestStackData.transmuteCopy(ImpurityMaterials.create(amount("silicon",28_000_000)), ModContent.IMPURITY.get());
            var input = port(scale, Direction.NORTH);
            for (var bad : List.of(sealed, decorated, inside, corrupted, nested, mixed, wrapper, StandardMaterials.gram(phase("carbon")), new ItemStack(Items.CHARCOAL))) {
                var before = state(scale);
                select(h,player,scale,bad,"SILICON");
                h.assertTrue(MineralDose.fromSample(bad)==null && !input.isItemValid(0,bad) && ItemStack.matches(input.insertItem(0,bad,true),bad)
                        && ItemStack.matches(input.insertItem(0,bad,false),bad) && state(scale).equals(before), "Keep incompatible sample and feed");
            }
            var grams = silicon.copyWithCount(27);
            select(h,player,scale,grams,"SILICON");
            var simulation = input.insertItem(0,grams,true);
            h.assertTrue(simulation.getCount()==26 && input.getStackInSlot(0).isEmpty() && grams.getCount()==27, "Probe one input only");
            for (int i=0; i<27; i++) click(h,player,scale,false);
            var before = state(scale);
            select(h, player, scale, StandardMaterials.gram(phase("magnesium")), "SILICON");
            select(h, player, scale, ItemStack.EMPTY, "SILICON");
            h.assertTrue(state(scale).equals(before) && scale.signal()==3 && scale.receiveWork(1,Direction.SOUTH,true)==0,
                    "No stop change or free stroke with a short feed");
            player.setShiftKeyDown(true);
            click(h,player,scale,false);
            h.assertTrue(input.getStackInSlot(0).isEmpty() && scale.signal()==0 && player.getInventory().items.stream()
                    .filter(s -> !s.isEmpty() && MineralDose.fromSample(s)==MineralDose.SILICON)
                    .map(MineralDoseGameTests::read).reduce(MaterialLedger.EMPTY,MaterialLedger::plus)
                    .equals(amount("silicon",27_000_000)), "Sneak withdrawal returns all twenty-seven grams");
            var malformed = scale.saveWithoutMetadata();
            malformed.getCompound("ProcessScale").put("Feed", sealed.save(new CompoundTag()));
            scale.loadCustomOnly(malformed,h.getLevel().registryAccess());
            h.assertTrue(!scale.operational() && state(scale).equals(malformed.getCompound("ProcessScale"))
                    && port(scale,Direction.NORTH).getStackInSlot(0).isEmpty() && scale.receiveWork(1,Direction.SOUTH,false)==0,
                    "Never silently strip a seal or erase an invalid saved feed");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "silicon_meter")
    public static void magnesiumRemainderBlockedOutletReloadAndBreakPreserveOneOwner(GameTestHelper h) {
        var scale = place(h,POS);
        var kilogram = StandardMaterials.kilogram(phase("magnesium"));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            select(h,player,scale,kilogram,"MAGNESIUM");
            var side = port(scale,Direction.EAST);
            var bottom = port(scale,Direction.DOWN);
            h.assertTrue(ItemStack.matches(bottom.insertItem(0,kilogram,false),kilogram) && side.insertItem(0,kilogram,true).isEmpty()
                    && side.getStackInSlot(0).isEmpty() && side.insertItem(0,kilogram,false).isEmpty(), "Take the one actual kilogram");
            kilogram.shrink(1);
            h.assertTrue(scale.receiveWork(1,Direction.NORTH,false)==0 && scale.receiveWork(4,Direction.SOUTH,true)==1
                    && scale.receiveWork(4,Direction.SOUTH,false)==1 && scale.signal()==0, "Only one stroke is spent");
            var saved = scale.saveWithoutMetadata();
            select(h,player,scale,StandardMaterials.gram(phase("silicon")),"MAGNESIUM");
            h.assertTrue(state(scale).equals(saved.getCompound("ProcessScale")) && side.extractItem(1,1,false).isEmpty()
                    && scale.receiveWork(1,Direction.SOUTH,true)==0 && scale.receiveWork(1,Direction.SOUTH,false)==0, "A full output blocks work and selection");
            scale.loadCustomOnly(saved,h.getLevel().registryAccess());
            h.assertTrue(scale.operational() && state(scale).equals(saved.getCompound("ProcessScale")) && bottom.extractItem(1,1,false).isEmpty()
                    && side.getStackInSlot(0).isEmpty(), "Old ports expire and the paid stroke survives reload");
            var live = port(scale,Direction.DOWN);
            var dose = live.extractItem(1,1,true);
            h.assertTrue(read(dose).equals(amount("magnesium",48_611_000)) && ItemStack.matches(dose,live.extractItem(1,1,false))
                    && live.extractItem(1,1,false).isEmpty() && scale.signal()==15 && scale.receiveWork(1,Direction.SOUTH,false)==0,
                    "Even a cleared output cannot be charged twice on the restored tick");
            var contents = state(scale);
            var inlet = port(scale,Direction.EAST);
            h.assertTrue(read(inlet.getStackInSlot(0)).equals(amount("magnesium",951_389_000)), "Retain the fractional magnesium tail");
            var absolute = scale.getBlockPos();
            h.getLevel().destroyBlock(absolute,true);
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class,new AABB(absolute).inflate(.6));
            h.assertTrue(drops.size()==1 && drops.get(0).getItem().is(MaterialBlocks.PROCESS_SCALE.get().asItem())
                    && TestStackData.blockEntityData(drops.get(0).getItem()).getCompound("ProcessScale").equals(contents)
                    && !scale.operational() && inlet.getStackInSlot(0).isEmpty() && live.extractItem(1,1,false).isEmpty(),
                    "Only the dropped scale owns the remaining charge");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "silicon_meter")
    public static void invalidPaidStateIsPreservedButDoesNotDispense(GameTestHelper h) {
        var scale = place(h, POS);
        var silicon = StandardMaterials.kilogram(phase("silicon"));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            select(h, player, scale, silicon, "SILICON");
            click(h, player, scale, false);
            click(h, player, scale, false);
        }
        var paid = scale.saveWithoutMetadata();
        var expected = paid.getCompound("ProcessScale");
        var oldOutlet = port(scale, Direction.DOWN);
        var output = oldOutlet.extractItem(1, 1, true);
        h.assertTrue(read(output).equals(amount("silicon", 28_000_000))
                        && expected.getLong("LastStroke") == h.getLevel().getGameTime(),
                "Start with one real stroke and its twenty-eight gram output");
        for (String bad : List.of("unpaid", "foreign", "extra", "overstack", "future_program")) {
            var broken = paid.copy();
            var data = broken.getCompound("ProcessScale");
            switch (bad) {
                case "unpaid" -> data.putLong("LastStroke", Long.MIN_VALUE);
                case "foreign" -> data.put("Dose", ImpurityMaterials.create(amount("magnesium", 48_611_000)).save(new CompoundTag()));
                case "extra" -> data.put("Coolant", data.getCompound("Dose").copy());
                case "overstack" -> data.getCompound("Dose").putByte("Count", (byte) 2);
                case "future_program" -> data.putString("Program", "UNKNOWN_SETTING");
            }
            scale.loadCustomOnly(broken, h.getLevel().registryAccess());
            h.assertTrue(!scale.operational() && state(scale).equals(data) && oldOutlet.extractItem(1, 1, false).isEmpty()
                            && port(scale, Direction.DOWN).extractItem(1, 1, false).isEmpty()
                            && port(scale, Direction.NORTH).getStackInSlot(0).isEmpty()
                            && scale.receiveWork(1, Direction.SOUTH, false) == 0,
                    "Keep the exact invalid save without exposing or processing its inventory: " + bad);
        }
        scale.loadCustomOnly(paid, h.getLevel().registryAccess());
        var restoredOutlet = port(scale, Direction.DOWN);
        h.assertTrue(scale.operational() && state(scale).equals(expected) && oldOutlet.extractItem(1, 1, false).isEmpty()
                        && ItemStack.matches(output, restoredOutlet.extractItem(1, 1, false))
                        && restoredOutlet.extractItem(1, 1, false).isEmpty() && scale.receiveWork(1, Direction.SOUTH, false) == 0
                        && read(port(scale, Direction.WEST).getStackInSlot(0)).equals(amount("silicon", 972_000_000)),
                "Only the original paid state may return its dose and exact tail once");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "silicon_meter_hopper", timeoutTicks = 320)
    public static void hoppersFeedTwentyEightSinglesAndCollectOneDose(GameTestHelper h) {
        var scale = place(h, POS);
        var grams = StandardMaterials.gram(phase("silicon")).copyWithCount(28);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            select(h,player,scale,grams,"SILICON");
            player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        }
        h.setBlock(POS.west(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING,Direction.EAST));
        h.setBlock(POS.below(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING,Direction.SOUTH));
        HopperBlockEntity source = TestStackData.getBlockEntity(h, POS.west());
        HopperBlockEntity drain = TestStackData.getBlockEntity(h, POS.below());
        source.setItem(0,grams);
        h.runAfterDelay(60, () -> {
            int waiting = source.getItem(0).getCount();
            var inlet = port(scale,Direction.WEST);
            var partial = inlet.getStackInSlot(0);
            h.assertTrue(waiting>0 && waiting<28 && scale.signal()==3 && drain.isEmpty()
                    && read(partial).totalMicrograms()==(28-waiting)*1_000_000L && scale.receiveWork(1,Direction.SOUTH,false)==0,
                    "Hopper moves individual gram units through the extra inlet");
            var saved = scale.saveWithoutMetadata();
            scale.loadCustomOnly(saved,h.getLevel().registryAccess());
            var one = source.getItem(0).copyWithCount(1);
            h.assertTrue(ItemStack.matches(inlet.insertItem(3,one,false),one) && inlet.getStackInSlot(0).isEmpty()
                    && ItemStack.matches(port(scale,Direction.WEST).getStackInSlot(0),partial), "Expire old inlet and keep every partial unit");
        });
        h.runAfterDelay(245, () -> {
            h.assertTrue(source.isEmpty() && drain.isEmpty() && scale.signal()==15
                    && scale.receiveWork(2,Direction.SOUTH,true)==1 && scale.receiveWork(2,Direction.SOUTH,false)==1
                    && scale.receiveWork(2,Direction.SOUTH,false)==0, "One paid hopper dose");
        });
        h.runAfterDelay(270, () -> {
            var output = drain.getItem(0);
            h.assertTrue(source.isEmpty() && output.getCount()==1 && ImpurityMaterials.requireContents(output).equals(amount("silicon",28_000_000))
                    && port(scale,Direction.WEST).getStackInSlot(0).isEmpty() && port(scale,Direction.DOWN).getStackInSlot(1).isEmpty()
                    && scale.signal()==0 && scale.receiveWork(1,Direction.SOUTH,false)==0,"One output below the head, no duplicate stock");
            System.out.println("MINERAL_HOPPER_PASS singles=28 strokes=1 dose_ug=28000000");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "silicon_meter")
    public static void fractionalOxideAndGramMagnesiumRetainExactTails(GameTestHelper h) {
        var setting = MineralDose.MAGNESIUM_OXIDE;
        var sampled = amount("magnesium_oxide",120_916_500L).partition(80_611_001L).portion();
        var actual = sampled.partition(80_611_000L);
        var cut = setting.prepare(ImpurityMaterials.create(sampled));
        h.assertTrue(cut != null && read(cut.dose()).equals(actual.portion()) && read(cut.remainder()).equals(actual.remainder())
                && actual.remainder().totalMicrograms()==1 && MineralProcesses.react(cut.dose(),ImpurityMaterials.create(amount("silicon",28_000_000L)))!=null,
                "Use the real oxide vector and retain its one-microgram tail");
        var quarter = amount("magnesium_oxide",40_305_500L).partition(10_000_000L).portion();
        var partial = ImpurityMaterials.create(quarter);
        var other = ImpurityMaterials.create(amount("magnesium_oxide",40_305_500L));
        h.assertTrue(setting.accumulate(partial,other).isEmpty() && read(partial).equals(quarter), "Never merge distinct oxide keys into an unusable furnace packet");
        for (String key : List.of("silicon", "magnesium")) {
            var full = StandardMaterials.kilogram(phase(key));
            var selected = MineralDose.fromSample(full);
            var split = selected.prepare(full);
            long target = key.equals("silicon") ? 28_000_000L : 48_611_000L;
            h.assertTrue(split != null && read(split.dose()).equals(amount(key,target))
                    && read(split.remainder()).equals(amount(key,1_000_000_000L-target)),"One kilogram leaves the correct remainder for " + key);
        }
        var mg = StandardMaterials.gram(phase("magnesium"));
        var filled = ItemStack.EMPTY;
        for (int gram=1; gram<=49; gram++) {
            filled = MineralDose.MAGNESIUM.accumulate(filled,mg);
            h.assertTrue(!filled.isEmpty() && read(filled).equals(amount("magnesium",gram*1_000_000L))
                    && (MineralDose.MAGNESIUM.prepare(filled)!=null)==(gram==49),"No rounding up at gram " + gram);
        }
        var charge = MineralDose.MAGNESIUM.prepare(filled);
        h.assertTrue(read(charge.dose()).totalMicrograms()==48_611_000L && read(charge.remainder()).equals(amount("magnesium",389_000L)),
                "Retain 389 mg after loading forty-nine grams");
        h.succeed();
    }
}
