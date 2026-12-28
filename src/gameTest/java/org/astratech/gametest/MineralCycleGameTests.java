package org.astratech.gametest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Both ore runs start with survival drops, one charcoal and (for pollucite) one vanilla calcite.
 * The third test provides analytic boundary samples only. Every machine uses the real Forge ports and server clock. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MineralCycleGameTests {
    private static final String BATCH = "mineral_cycle";
    private static final BlockPos POS = new BlockPos(3, 2, 6);
    private static final long G = 1_000_000L;
    private MineralCycleGameTests() { }

    private record Product(String bin, MaterialLedger expected) { }
    private record Job(String method, int steps, int rate, String primary, String reagent, List<Product> products) {
        int firstOutput() { return rate == 32 ? 2 : 1; }
        boolean recovery() { return method.equals("sulfide_sulfate_roast") || method.equals("steam_hydrolysis"); }
    }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger mass(String phase, long ug) { return MineralDeposits.amount(phase, ug); }
    private static Product lot(String bin, String phase, long ug) { return new Product(bin, mass(phase, ug)); }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 4276)
    public static void grossularSulfideFiresZirconAndSuppliesAnotherLeach(GameTestHelper h) {
        var line = new Line(h, "lime");
        line.add("fuel", new ItemStack(Items.CHARCOAL));
        line.mine("brochantite", "grossular", "anhydrite", "zircon");
        line.fire("calcine", 320, "brochantite", "",
                lot("cuO", "copper_oxide", 97_920 * G),
                lot("gas", "sulfur_trioxide", 24_480 * G),
                lot("wet", "water", 16_524 * G));
        line.fire("absorb", 160, "gas", "wet",
                lot("acid", "sulfuric_acid", 29_988 * G),
                lot("excessWater", "water", 11_016 * G));
        line.fire("sulfuric_acid_digest", 600, "grossular", "acid",
                lot("sulfate", "calcium_sulfate", 20_808 * G),
                lot("alSalt", "aluminium_sulfate", 17_442 * G),
                lot("silica", "silicon_dioxide", 9_180 * G),
                lot("water", "water", 5_508 * G),
                lot("grossularLeft", "grossular_garnet", 665_550 * G));
        line.fire("reduce", 320, "sulfate", "fuel",
                lot("sulfide", "calcium_sulfide", 11_016 * G),
                lot("monoxide", "carbon_monoxide", 17_136 * G),
                lot("ash", "silicon_dioxide", 30_000 * G),
                lot("carbon", "carbon", 370_656 * G));
        line.fire("sulfide_sulfate_roast", 480, "sulfide", "anhydrite",
                lot("lime", "calcium_oxide", 34_272 * G),
                lot("dioxide", "sulfur_dioxide", 39_168 * G),
                lot("anhydriteLeft", "calcium_sulfate", 2_069_376 * G));
        line.fire("sinter", 380, "zircon", "lime",
                lot("zirconia", "baddeleyite", 43_990_254_000L),
                lot("silicate", "calcium_silicate", 41_412 * G),
                lot("limeLeft", "calcium_oxide", 14_280 * G));
        line.fire("split", 320, "excessWater", "",
                lot("hydrogen", "hydrogen", 1_224 * G),
                lot("oxygen", "oxygen", 9_792 * G));
        line.fire("oxidize", 260, "dioxide", "oxygen",
                lot("recoveredGas", "sulfur_trioxide", 48_960 * G));
        line.fire("absorb", 160, "recoveredGas", "water",
                lot("recoveredAcid", "sulfuric_acid", 29_988 * G),
                lot("gasLeft", "sulfur_trioxide", 24_480 * G));
        line.fire("sulfuric_acid_digest", 600, "grossularLeft", "recoveredAcid",
                lot("sulfate2", "calcium_sulfate", 20_808 * G),
                lot("alSalt2", "aluminium_sulfate", 17_442 * G),
                lot("silica2", "silicon_dioxide", 9_180 * G),
                lot("water2", "water", 5_508 * G),
                lot("fineLeft", "grossular_garnet", 642_600 * G));
        line.run(18, 21, 10_821_393_240_000L, 125_520, 4196);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 5647)
    public static void polluciteSteamRecoversAluminaAndFundsAnotherLeach(GameTestHelper h) {
        var line = new Line(h, "alumina");
        line.add("fuel", new ItemStack(Items.CHARCOAL));
        line.add("calcite", new ItemStack(Items.CALCITE));
        line.mine("chalcanthite", "sylvite", "pollucite");
        line.fire("dehydrate", 200, "chalcanthite", "",
                lot("blueSalt", "copper_sulfate", 70_720 * G),
                lot("moisture", "water", 39_780 * G));
        line.fire("calcine", 300, "blueSalt", "",
                lot("cuO", "copper_oxide", 35_360 * G),
                lot("gas", "sulfur_trioxide", 35_360 * G));
        line.fire("absorb", 160, "gas", "moisture",
                lot("acid", "sulfuric_acid", 43_316 * G),
                lot("unusedWater", "water", 31_824 * G));
        line.fire("sulfate", 320, "sylvite", "acid",
                lot("potash", "potassium_sulfate", 76_994_897_200L),
                lot("hcl", "hydrogen_chloride", 32_266 * G),
                lot("sylviteLeft", "sylvite", 538_301_332_800L));
        line.fire("chloride_leach", 600, "pollucite", "hcl",
                lot("csCl", "caesium_chloride", 25_260_817_800L),
                lot("naCl", "sodium_chloride", 2_340 * G),
                lot("rbCl", "rubidium_chloride", 1_209_678_000L),
                lot("alCl", "aluminium_chloride", 26_700 * G),
                lot("silica", "silicon_dioxide", 24_000 * G),
                lot("water", "water", 10_800 * G),
                lot("initialHCl", "hydrogen_chloride", 3_066 * G),
                lot("polluciteLeft", "pollucite", 2_444_419_832_000L));
        line.fire("steam_hydrolysis", 440, "alCl", "water",
                lot("alumina", "aluminium_oxide", 10_200 * G),
                lot("recycledHCl", "hydrogen_chloride", 21_900 * G),
                lot("waterLeft", "water", 5_400 * G));
        line.fire("electrolysis", 600, "alumina", "fuel",
                lot("aluminium", "aluminium", 5_400 * G),
                lot("co2", "carbon_dioxide", 6_600 * G),
                lot("ash", "silicon_dioxide", 30_000 * G),
                lot("carbon", "carbon", 376_200 * G));
        line.fire("chloride_leach", 600, "polluciteLeft", "recycledHCl",
                lot("csCl2", "caesium_chloride", 12_630_408_900L),
                lot("naCl2", "sodium_chloride", 1_170 * G),
                lot("rbCl2", "rubidium_chloride", 604_839_000L),
                lot("alCl2", "aluminium_chloride", 13_350 * G),
                lot("silica2", "silicon_dioxide", 12_000 * G),
                lot("water2", "water", 5_400 * G),
                lot("hclLeft", "hydrogen_chloride", 7_300 * G),
                lot("concentrate", "pollucite", 2_413_864_584_100L));
        line.fire("acid_leach", 360, "calcite", "hclLeft",
                lot("caCl", "calcium_chloride", 11_100 * G),
                lot("co2Return", "carbon_dioxide", 4_400 * G),
                lot("leachWater", "water", 1_800 * G),
                lot("calciteLeft", "calcium_carbonate", 2_700_000 * G));
        line.fire("molten_salt_electrolysis", 560, "caCl", "",
                lot("calcium", "calcium", 4_000 * G),
                lot("chlorine", "chlorine", 7_100 * G));
        line.fire("calcium_reduction", 480, "csCl", "calcium",
                lot("caesium", "caesium", 19_138_385_088L),
                lot("caClReturn", "calcium_chloride", 7_992 * G),
                lot("excessCa", "calcium", 1_120 * G),
                lot("csClLeft", "caesium_chloride", 1_010_432_712L));
        line.fire("calcium_reduction", 480, "rbCl", "excessCa",
                lot("rubidium", "rubidium", 854_678_000L),
                lot("caClReturn2", "calcium_chloride", 555 * G),
                lot("calciumLeft", "calcium", 920 * G));
        line.run(18, 32, 13_289_909_490_000L, 171_260, 5567);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1000)
    public static void fullExtentsRetainBothActualLotsAndRejectShortCharges(GameTestHelper h) {
        var line = new Line(h, "limits");
        line.limit("sulfide_sulfate_roast", 480, "calcium_sulfide", 72, "sulfur", "calcium_sulfate", 408,
                "calcium_oxide", 224, "sulfur_dioxide", 256);
        line.limit("steam_hydrolysis", 440, "aluminium_chloride", 267, "aluminium", "water", 54,
                "aluminium_oxide", 102, "hydrogen_chloride", 219);
        line.run(2, 8, 25_633_139_999_998L, 29_440, 920);
    }

    // A complementary aliquot can be one microgram short in the lighter constituent.
    // Rounding a new default lot to its total mass would change its elemental fingerprint.
    private static MaterialLedger shortLot(String phase, long wholeDose, String light) {
        Map<MaterialLot, Long> elements = new LinkedHashMap<>();
        mass(phase, wholeDose).elementalComposition().elements().forEach((id, ug) ->
                elements.put(MaterialLot.fixed(MineralDeposits.phase(id)), ug - (id.equals(light) ? 1 : 0)));
        var actual = new MaterialLot(MineralDeposits.phase(phase), MaterialLedger.of(elements));
        return MaterialLedger.of(actual, wholeDose - 1);
    }

    private static final class Line {
        final GameTestHelper h;
        final String name;
        final List<Job> jobs = new ArrayList<>();
        final Map<String, ItemStack> stock = new LinkedHashMap<>();
        final List<Product> parked = new ArrayList<>();
        MaterialLedger original = MaterialLedger.EMPTY;
        BlockEntity controller;
        IItemHandler in, out;
        IEnergyStorage power;
        Job active;
        String phase;
        ItemStack feed, extra;
        CompoundTag reservation;
        long previousTick;
        int index, paid, elapsed, blocked, calls, waits;

        Line(GameTestHelper helper, String line) { h = helper; name = line; }

        void add(String bin, ItemStack stack) {
            h.assertTrue(stack != null && stack.getCount() == 1 && stock.putIfAbsent(bin, stack) == null,
                    "Exactly one actual packet in " + bin);
        }

        void limit(String method, int steps, String primary, long unit, String light, String reagent, long need,
                   String first, long a, String second, long b) {
            var actual = shortLot(primary, 32_002 * unit * G, light);
            var returned = shortLot(primary, 2 * unit * G, light);
            var charge = mass(reagent, 32_001 * need * G);
            var batch = ImpurityMaterials.create(actual);
            var auxiliary = ImpurityMaterials.create(charge);
            var shortFeed = ImpurityMaterials.create(actual.partition(unit * G - 1).portion());
            var shortExtra = ImpurityMaterials.create(charge.partition(need * G - 1).portion());
            var dirty = ImpurityMaterials.create(actual.plus(mass("carbon", 1)));
            h.assertTrue(!returned.equals(mass(primary, returned.totalMicrograms()))
                    && MineralProcesses.react(shortFeed, auxiliary) == null && MineralProcesses.react(batch, shortExtra) == null
                    && MineralProcesses.react(dirty, auxiliary) == null && MineralProcesses.react(batch, batch) == null,
                    "Keep the non-default lot, reject contamination and reject either dose short by one microgram");
            add(primary, batch);
            add(reagent, auxiliary);
            fire(method, steps, primary, reagent, lot(first, first, 32_000 * a * G), lot(second, second, 32_000 * b * G),
                    lot(reagent + "Excess", reagent, need * G), new Product(primary + "Excess", returned));
        }

        void mine(String... keys) {
            var level = h.getLevel();
            var center = h.absolutePos(POS);
            var sorting = new ArrayList<Job>();
            try (var users = new GameTestPlayers(h)) {
                var miner = users.create();
                var pick = new ItemStack(Items.STONE_PICKAXE);
                miner.setItemInHand(InteractionHand.MAIN_HAND, pick);
                for (String key : keys) {
                    var rock = MineralDeposits.deposits().stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow();
                    Block host = switch (rock.environment()) {
                        case "granite" -> Blocks.GRANITE;
                        case "placer" -> Blocks.CLAY;
                        case "metamorphic" -> Blocks.ANDESITE;
                        case "oxidized" -> Blocks.SANDSTONE;
                        case "evaporite" -> Blocks.STONE;
                        default -> throw new IllegalStateException("Unexpected host " + key);
                    };
                    var feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                            .getOptional(ResourceLocation.fromNamespaceAndPath("astratech", "lode/" + key)).orElseThrow();
                    var pos = new BlockPos((center.getX() & ~15) + 8, 57, (center.getZ() & ~15) + 8);
                    var old = level.getBlockState(pos);
                    var area = new AABB(pos);
                    h.assertTrue(old.isAir() && pos.getY() > center.getY() + 12
                            && level.getEntitiesOfClass(ItemEntity.class, area).isEmpty(), "Isolated source at valid Y for " + key);
                    try {
                        level.setBlock(pos, host.defaultBlockState(), 2);
                        h.assertTrue(feature.place(level, level.getChunkSource().getGenerator(), RandomSource.create(12), pos)
                                && level.getBlockState(pos).getBlock().asItem() == rock.stack().getItem(), "Place " + key);
                        miner.setPos(pos.getCenter().add(0, -.5, 1.5));
                        h.assertTrue(pick.isCorrectToolForDrops(level.getBlockState(pos)) && miner.gameMode.destroyBlock(pos)
                                && level.getBlockState(pos).isAir(), "Survival harvest " + key);
                        var drops = level.getEntitiesOfClass(ItemEntity.class, area);
                        h.assertTrue(drops.size() == 1 && ItemStack.matches(rock.stack(), drops.get(0).getItem()), "One drop " + key);
                        add(key + "Ore", drops.get(0).getItem().copy());
                        drops.get(0).discard();
                    } finally { level.setBlock(pos, old, 2); }
                    var minerals = rock.minerals();
                    var broken = MaterialLedger.of(MaterialLot.mixture(rock.crushed(), minerals), minerals.totalMicrograms());
                    jobs.add(new Job("jaw_" + key, 49, 20, key + "Ore", "", List.of(new Product(key + "Crush", broken))));
                    long recovered = rock.targetMass() * rock.recovery() / 100;
                    var lost = mass(rock.material(), rock.targetMass() - recovered).plus(mass(rock.gangue(), rock.gangueMass()));
                    var tails = MaterialLedger.of(MaterialLot.mixture(MineralDeposits.TAILINGS, lost), lost.totalMicrograms());
                    sorting.add(new Job("sort_" + key, rock.method().equals("gravity") ? 80 : 120, 16, key + "Crush", "",
                            List.of(lot(key, rock.material(), recovered), new Product(key + "_tail", tails))));
                }
                h.assertTrue(pick.getDamageValue() == keys.length, "One pick use per ore");
            }
            jobs.addAll(sorting);
        }

        void fire(String method, int steps, String primary, String reagent, Product... products) {
            jobs.add(new Job(method, steps, 32, primary, reagent, List.of(products)));
        }

        void run(int expectedJobs, int expectedLots, long source, int expectedFE, int ticks) {
            original = inventory();
            h.assertTrue(original.totalMicrograms() == source && jobs.size() == expectedJobs
                    && jobs.stream().mapToInt(Job::steps).sum() == ticks
                    && jobs.stream().mapToInt(j -> j.steps() * j.rate()).sum() == expectedFE, "Source and work contract " + name);
            int stalls = name.equals("limits") ? 0 : 3;
            long start = h.getLevel().getGameTime();
            h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First server tick"))
                    .thenExecuteFor(ticks + stalls + 1, this::tick).thenExecute(() -> {
                        h.assertTrue(calls == ticks + stalls + 1 && blocked == stalls && active == null && index == expectedJobs
                                && paid == expectedFE && stock.size() == expectedLots && parked.isEmpty(), "Exact final work " + name);
                        balance();
                        System.out.println("MINERAL_CYCLE_PASS line=" + name + " jobs=" + index + " paid_FE=" + paid
                                + " work=" + ticks + " stalls=" + blocked + " lots=" + stock.size() + " ug=" + source);
                    }).thenSucceed();
        }

        MaterialLedger inventory() {
            return stock.values().stream().map(MineralCycleGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
        }

        void balance() {
            var result = inventory();
            h.assertTrue(result.totalMicrograms() == original.totalMicrograms()
                    && result.elementalComposition().equals(original.elementalComposition()), "All elements in stock after job " + index);
            h.assertTrue(power.getEnergyStored() == 0 && progress() == 0, "No hidden charge or pending operation");
            for (int i = 0; i < out.getSlots(); i++) h.assertTrue(out.getStackInSlot(i).isEmpty(), "Uncollected slot " + i);
        }

        void connect() {
            var world = h.getLevel();
            var pos = h.absolutePos(POS);
            controller = TestStackData.getBlockEntity(h, POS);
            in = TestStackData.capability(world, ForgeCapabilities.ITEM_HANDLER, pos, Direction.UP);
            out = TestStackData.capability(world, ForgeCapabilities.ITEM_HANDLER, pos, Direction.DOWN);
            power = TestStackData.capability(world, ForgeCapabilities.ENERGY, pos, Direction.EAST);
            h.assertTrue(controller != null && in != null && out != null && power != null
                    && (controller instanceof JawCrusherBlockEntity mill ? mill.structureInspection().formed()
                    : ((MineralPlantEntity) controller).inspect().formed()), "Complete structure and live ports");
        }

        void build() {
            if (controller != null) h.setBlock(POS, Blocks.AIR);
            switch (active.rate()) {
                case 20 -> JawCrusherModuleGameTests.buildCrusher(h, POS, Direction.SOUTH);
                case 16 -> {
                    h.setBlock(POS, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState()
                            .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
                    h.setBlock(POS.east(), MineralProcessingContent.FINE_CHUTE.get());
                    h.setBlock(POS.west(), MineralProcessingContent.COARSE_CHUTE.get());
                    h.setBlock(POS.above(), MineralProcessingContent.SIZING_SCREEN.get());
                    h.setBlock(POS.north(), Blocks.IRON_BLOCK);
                }
                case 32 -> {
                    for (var p : BlockPos.betweenClosed(POS.offset(-1, 0, -2), POS.offset(1, 2, 0)))
                        h.setBlock(p, ModContent.KILN_BRICKS.get());
                    h.setBlock(POS.north().above(), Blocks.AIR);
                    h.setBlock(POS.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
                    h.setBlock(POS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                            .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
                }
                default -> throw new IllegalStateException("Unknown machine");
            }
            connect();
        }

        int progress() {
            return controller instanceof JawCrusherBlockEntity mill ? mill.progress() : ((MineralPlantEntity) controller).progress();
        }

        void refuse(int slot, ItemStack stack) {
            var before = controller.saveWithoutMetadata();
            h.assertTrue(!in.isItemValid(slot, stack) && ItemStack.matches(stack, in.insertItem(slot, stack.copy(), true))
                    && ItemStack.matches(stack, in.insertItem(slot, stack.copy(), false))
                    && before.equals(controller.saveWithoutMetadata()), "Reject incorrect charge in slot " + slot);
        }

        void insert(int slot, ItemStack item) {
            var before = controller.saveWithoutMetadata();
            h.assertTrue(item != null && item.getCount() == 1 && in.isItemValid(slot, item)
                    && in.insertItem(slot, item.copy(), true).isEmpty() && controller.saveWithoutMetadata().equals(before)
                    && in.insertItem(slot, item.copy(), false).isEmpty() && ItemStack.matches(item, in.getStackInSlot(slot))
                    && out.extractItem(slot, 1, false).isEmpty(), "Insert one reserved " + active.method() + " lot at " + slot);
        }

        void open() {
            active = jobs.get(index);
            if (index == 0 || jobs.get(index - 1).rate() != active.rate()) build();
            elapsed = waits = 0;
            feed = stock.remove(active.primary());
            extra = active.reagent().isEmpty() ? ItemStack.EMPTY : stock.remove(active.reagent());
            h.assertTrue(feed != null && extra != null, "Upstream stock for " + active.method());
            if (active.recovery()) {
                var choices = MineralProcesses.options(feed);
                var route = choices.get(0);
                phase = route.feed();
                h.assertTrue(choices.size() == 1 && route.method().equals(active.method()) && route.ticks() == active.steps()
                        && MineralProcesses.react(feed, ItemStack.EMPTY) == null && MineralProcesses.react(extra, feed) == null
                        && MineralProcesses.react(feed, extra, 1).definition().id().toString().equals("astratech:mineral/" + phase),
                        "Single recovery route regardless of a saved selector");
                refuse(1, extra);
                refuse(2, feed);
                if (name.equals("limits")) {
                    long dose = route.inputs().get(phase);
                    refuse(0, ImpurityMaterials.create(read(feed).partition(dose - 1).portion()));
                    refuse(0, ImpurityMaterials.create(read(feed).plus(mass("carbon", 1))));
                }
            }
            insert(0, feed);
            if (active.recovery()) {
                refuse(1, feed);
                if (name.equals("limits")) {
                    var route = MineralProcesses.options(feed).get(0);
                    refuse(1, ImpurityMaterials.create(read(extra).partition(route.inputs().get(route.reagent()) - 1).portion()));
                }
                h.assertTrue(!((MineralPlantEntity) controller).selectNextProcess(), "No competing single-input route");
            }
            if (!extra.isEmpty()) insert(1, extra);
            if (active.rate() == 32) {
                var plan = MineralProcesses.react(feed, extra);
                h.assertTrue(plan != null && plan.method().equals(active.method()) && plan.ticks() == active.steps()
                        && plan.definition().durationTicks() == active.steps() - 1, "Verify paid work and atomic last step");
            }
            supply(active.rate());
        }

        void supply(int amount) {
            int old = power.getEnergyStored();
            h.assertTrue(power.receiveEnergy(amount, true) == amount && power.getEnergyStored() == old
                    && power.receiveEnergy(amount, false) == amount && power.getEnergyStored() == old + amount,
                    "Pay exactly " + amount + " FE on " + active.method());
            paid += amount;
        }

        void tick() {
            long now = h.getLevel().getGameTime();
            h.assertTrue(calls == 0 || now == previousTick + 1, "No skipped or repeated world tick");
            previousTick = now;
            calls++;
            if (active == null) { open(); return; }
            if (waits > 0 && waits < 4) { hold(); return; }
            elapsed++;
            h.assertTrue(power.getEnergyStored() == 0 && progress() == (elapsed == active.steps() ? 0 : elapsed),
                    name + " " + active.method() + " progress=" + progress() + " elapsed=" + elapsed + " FE=" + power.getEnergyStored());
            if (elapsed == active.steps()) {
                complete();
                if (index < jobs.size()) open();
                return;
            }
            for (int i = active.firstOutput(); i < out.getSlots(); i++)
                h.assertTrue(out.getStackInSlot(i).isEmpty(), "Premature product on " + active.method());
            if (active.recovery() && !name.equals("limits") && elapsed == active.steps() - 1) blockCommit();
            else supply(active.rate());
        }

        void reload(CompoundTag saved) {
            var pos = controller.getBlockPos();
            var previous = in;
            var oldPower = power;
            var replacement = BlockEntity.loadStatic(pos, controller.getBlockState(), saved.copy());
            h.assertTrue(replacement instanceof MineralPlantEntity, "Registered mineral block entity must reload");
            h.getLevel().removeBlockEntity(pos);
            h.getLevel().setBlockEntity(replacement);
            connect();
            h.assertTrue(controller == replacement && controller.saveWithFullMetadata().equals(saved)
                    && previous.getStackInSlot(0).isEmpty() && previous.extractItem(2, 1, false).isEmpty()
                    && ItemStack.matches(feed, previous.insertItem(0, feed.copy(), false))
                    && !oldPower.canReceive() && oldPower.receiveEnergy(1, false) == 0, "Retire old handles and keep paid NBT");
        }

        void blockCommit() {
            var saved = controller.saveWithFullMetadata();
            reservation = saved.getCompound("Batch").copy();
            h.assertTrue(reservation.getString("Recipe").equals("astratech:mineral/" + phase)
                    && reservation.getInt("Duration") == elapsed && reservation.getInt("Progress") == elapsed
                    && active.products().size() == 3 && stock.size() >= 8 && parked.isEmpty(), "Paid final reservation");
            // Recreate a previously occupied output bank with eight actual, unspent lots from this run.
            var slots = new ItemStackHandler(10);
            slots.deserializeNBT(saved.getCompound("Inventory"));
            for (String bin : new ArrayList<>(stock.keySet()).subList(0, 8)) {
                var item = stock.remove(bin);
                slots.setStackInSlot(2 + parked.size(), item);
                parked.add(new Product(bin, read(item)));
            }
            saved.put("Inventory", slots.serializeNBT());
            reload(saved);
            supply(31);
            waits = 1;
        }

        void hold() {
            h.assertTrue(progress() == elapsed && power.getEnergyStored() == (waits == 1 ? 31 : 32)
                    && controller.saveWithoutMetadata().getCompound("Batch").equals(reservation)
                    && ItemStack.matches(feed, in.getStackInSlot(0)) && ItemStack.matches(extra, in.getStackInSlot(1)),
                    "No payment, early products or changed input while stalled");
            int free = waits == 3 ? 2 : 0;
            for (int i = 0; i < 8; i++) {
                var stack = out.getStackInSlot(i + 2);
                h.assertTrue(i < free ? stack.isEmpty() : read(stack).equals(parked.get(i).expected()), "No partial write at " + i);
            }
            if (waits == 1) supply(1);
            if (waits == 2) {
                extract(2, parked.get(0));
                extract(3, parked.get(1));
            }
            if (waits == 3) {
                reload(controller.saveWithFullMetadata());
                extract(4, parked.get(2));
                var kiln = (MineralPlantEntity) controller;
                MineralPlantEntity.tick(h.getLevel(), kiln.getBlockPos(), kiln.getBlockState(), kiln);
                h.assertTrue(power.getEnergyStored() == 32 && progress() == elapsed && out.getStackInSlot(2).isEmpty(),
                        "A same-tick reload must not commit twice");
            }
            blocked++;
            waits++;
        }

        void extract(int slot, Product product) {
            var preview = out.extractItem(slot, 1, true);
            h.assertTrue(!preview.isEmpty() && ItemStack.matches(preview, out.getStackInSlot(slot)), "Preview " + product.bin());
            var actual = out.extractItem(slot, 1, false);
            h.assertTrue(ItemStack.matches(preview, actual) && read(actual).equals(product.expected())
                    && out.getStackInSlot(slot).isEmpty() && out.extractItem(slot, 1, false).isEmpty()
                    && ItemStack.matches(actual, ItemStack.of(actual.save(new CompoundTag()))), "Exact output " + product.bin());
            add(product.bin(), actual);
        }

        void complete() {
            long consumed = read(feed).totalMicrograms() + (extra.isEmpty() ? 0 : read(extra).totalMicrograms());
            long recovered = 0;
            for (int i = 0; i < active.products().size(); i++) {
                var product = active.products().get(i);
                extract(active.firstOutput() + i, product);
                recovered = Math.addExact(recovered, read(stock.get(product.bin())).totalMicrograms());
            }
            if (!parked.isEmpty()) {
                h.assertTrue(waits == 4 && parked.size() == 8, "Resume the blocked job exactly once");
                for (int i = 3; i < 8; i++) extract(i + 2, parked.get(i));
                parked.clear();
            }
            h.assertTrue(consumed == recovered, "Account for every input, output and excess lot");
            if (active.recovery()) {
                var kiln = (MineralPlantEntity) controller;
                MineralPlantEntity.tick(h.getLevel(), kiln.getBlockPos(), kiln.getBlockState(), kiln);
                h.assertTrue(kiln.saveWithoutMetadata().getCompound("Batch").isEmpty(), "Clear the completed job");
            }
            index++;
            balance();
            System.out.println("MINERAL_CYCLE_JOB line=" + name + " index=" + index + " method=" + active.method()
                    + " steps=" + elapsed + " paid_FE=" + paid + " lots=" + active.products().size() + " ug=" + recovered);
            active = null;
        }
    }
}
