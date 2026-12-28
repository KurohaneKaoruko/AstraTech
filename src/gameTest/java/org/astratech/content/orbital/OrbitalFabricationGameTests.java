package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.QuartzGlassProcess;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.precision.PrecisionPlan;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;

/** Exercise the survival inputs of both work orders using the upstream production planners. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OrbitalFabricationGameTests {
    private static final ItemStack NONE = ItemStack.EMPTY;
    private static final long AG = 107_868_200L, TI = 47_867_000L, WATER = 720_000_000L;
    private static final long G = 1_000_000L;
    private static final List<Integer> MIRROR = List.of(1, 1, 1, 1, 1, 0);
    private static final List<Integer> ORBIT = List.of(1, 1, 1, 1, 1, 1);

    private OrbitalFabricationGameTests() { }

    @GameTest(template = "empty", batch = "orbital_fabrication")
    public static void oreSpringAndPrintedArraySupplyOneCompleteCollector(GameTestHelper h) {
        ItemStack silver = concentrate("native_silver");
        var calcine = MineralProcesses.react(concentrate("magnesite"), NONE).products();
        var magnesium = MineralProcesses.react(calcine.get(0), silicon(990)).products();
        var reduction = MineralProcesses.react(concentrate("rutile"), magnesium.get(0)).products();
        h.assertTrue(read(silver).totalMicrograms() == 18 * AG && calcine.size() == 2
                        && read(calcine.get(0)).equals(lot("magnesium_oxide", 725_499_000_000L))
                        && read(calcine.get(1)).equals(lot("carbon_dioxide", 792_000_000_000L))
                        && magnesium.size() == 3 && read(magnesium.get(0)).equals(lot("magnesium", 48_124_890_000L))
                        && read(magnesium.get(1)).equals(lot("silicon_dioxide", 59_400_000_000L))
                        && read(magnesium.get(2)).totalMicrograms() == 645_694_110_000L
                        && reduction.size() == 2 && read(reduction.get(0)).equals(lot("titanium", 990 * TI))
                        && read(reduction.get(1)).equals(lot("magnesium_oxide", 79_804_890_000L)),
                "Native silver, magnesite or rutile yield changed, including the byproducts");
        var repeat = MineralProcesses.react(reduction.get(1), silicon(990)).products();
        h.assertTrue(repeat.size() == 2 && read(repeat.get(0)).equals(read(magnesium.get(0)))
                        && read(repeat.get(1)).equals(read(magnesium.get(1))),
                "The recovered magnesium oxide must be reusable with fresh silicon");
        var spring = NaturalWaterProfiles.sampleVariant(0, 1000);
        var still = spring.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
        var liquid = still.pureWater();
        h.assertTrue(liquid.totalMicrograms() == 997_211_790L && liquid.elementalComposition()
                        .plus(still.residual().elementalComposition()).equals(spring.inputLedger().elementalComposition()),
                "Spring distillation deleted the dissolved minerals or leftover water");
        var glass = EngineeringComponentProcess.prepare(EngineeringComponentProcess.Mode.QUARTZ_GLASS,
                packet("silicon_dioxide", QuartzGlassProcess.CHARGE_MICROGRAMS), NONE, NONE,
                h.getLevel().registryAccess()).products().get(0);
        var mirrorFeed = List.of(glass, silver, reduction.get(0), ImpurityMaterials.create(liquid), frame(), NONE);
        var mirror = preview(h, mirrorFeed, MIRROR, "collector_dish", 560, 14_080);
        var out = mirror.outputs();
        var dish = OrbitalFabrication.requireDish(out.get(0));
        var water = liquid.partition(WATER);
        var expected = read(glass).plus(SteelForgingProcess.unitLedger()).plus(lot("silver", AG))
                .plus(lot("titanium", TI)).plus(water.portion());
        h.assertTrue(out.size() == 4 && dish.equals(expected) && dish.totalMicrograms() == 2_495_875_735_200L
                        && read(out.get(1)).equals(lot("silver", 17 * AG))
                        && read(out.get(2)).equals(lot("titanium", 989 * TI))
                        && read(out.get(3)).equals(water.remainder()) && water.remainder().totalMicrograms() == 277_211_790L
                        && !MaterialProfiles.isRefiningAllowed(out.get(0)), "A mirror layer, process lot or complement changed");
        h.assertTrue(mirror.at(239).id().equals("mirror_polish") && mirror.at(240).id().equals("reflector_coat")
                        && mirror.at(400).id().equals("loop_seal") && mirror.paidThrough(240) == 5_760
                        && mirror.paidThrough(400) == 10_880, "Wrong reflector work sequence");
        var satelliteFeed = payload(out.get(0), printedTracker());
        var build = preview(h, satelliteFeed, ORBIT, "collector_satellite", 800, 25_600);
        h.assertTrue(build.at(119).id().equals("tracker_align") && build.at(120).id().equals("heat_engine_fit")
                        && build.at(320).id().equals("downlink_wire") && build.at(520).id().equals("vacuum_cycle")
                        && build.paidThrough(520) == 16_640, "Wrong orbital integration work sequence");
        ItemStack satellite = build.outputs().get(0);
        var total = OrbitalFabrication.requireSatellite(ItemStack.of(saved(satellite)));
        var source = satelliteFeed.stream().map(MaterialProfiles::require).reduce(MaterialComposition.ZERO, MaterialComposition::plus);
        h.assertTrue(build.outputs().size() == 1 && total.equals(source) && total.totalMicrograms() == 22_188_895_879_067L
                        && MaterialStackData.customData(satellite).getCompound("Tracker").equals(MaterialStackData.customData(satelliteFeed.get(1)))
                        && MaterialStackData.customData(satellite).get("Mirror").equals(MaterialStackData.customData(out.get(0)).get("Mirror"))
                        && !MaterialProfiles.isRefiningAllowed(satellite) && MaterialProfiles.refiningLot(satellite).isEmpty(),
                "Collector lost the original mirror, printed film or machine parts, or granted refining rights");
        System.out.println("ORBITAL_FABRICATION_PASS silver_ug=" + read(silver).totalMicrograms()
                + " titanium_ug=" + read(reduction.get(0)).totalMicrograms() + " silver_left_ug=" + read(out.get(1)).totalMicrograms()
                + " titanium_left_ug=" + read(out.get(2)).totalMicrograms() + " water_left_ug=" + read(out.get(3)).totalMicrograms()
                + " collector_ug=" + total.totalMicrograms() + " assembly_FE=" + (mirror.cost() + build.cost()));
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_fabrication")
    public static void singleDoseAndRecycledMetalRemaindersWork(GameTestHelper h) {
        var titanium = MineralProcesses.react(packet("rutile", 79_867_000L), packet("magnesium", 48_611_000L)).products();
        h.assertTrue(titanium.size() == 2 && read(titanium.get(0)).equals(lot("titanium", TI))
                        && read(titanium.get(1)).equals(lot("magnesium_oxide", 80_611_000L)), "Single rutile dose lost the oxide");
        var exact = mirror(packet("silver", AG), titanium.get(0), packet("water", WATER));
        var reference = preview(h, exact, MIRROR, "collector_dish", 560, 14_080);
        h.assertTrue(reference.outputs().size() == 1 && OrbitalFabrication.isDish(reference.outputs().get(0)),
                "Empty packets appeared in a stoichiometric batch");
        var silver = MineralProcesses.react(concentrate("iodargyrite"), NONE).products();
        h.assertTrue(silver.size() == 3 && read(silver.get(0)).equals(lot("silver", 4 * AG))
                        && read(silver.get(1)).equals(lot("iodine", 507_617_880L))
                        && read(silver.get(2)).equals(lot("iodargyrite", 234_772_670L)),
                "Electrolysis of recovered silver iodide failed to retain its half reaction charge");
        var metal = silver.get(0);
        for (int i = 4; i > 0; i--) {
            var sheet = OrbitalFabrication.prepare(mirror(metal, exact.get(2), exact.get(3))).outputs();
            h.assertTrue(sheet.size() == (i == 1 ? 1 : 2) && saved(sheet.get(0)).equals(saved(reference.outputs().get(0))),
                    "A recovered silver batch should make the same measured mirror");
            if (i > 1) {
                metal = sheet.get(1);
                h.assertTrue(read(metal).equals(lot("silver", (i - 1) * AG)), "Silver complement mismatch");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_fabrication")
    public static void exactUnitsCanAccumulateAndPreserveSubgramFractions(GameTestHelper h) {
        var silver = StandardMaterials.kilogram(MineralDeposits.phase("silver")).copyWithCount(2);
        var titanium = StandardMaterials.gram(MineralDeposits.phase("titanium"));
        var water = packet("water", WATER + 17);
        h.assertTrue(OrbitalFabrication.accepts(2, titanium) && !OrbitalFabrication.accepts(1,
                        StandardMaterials.gram(MineralDeposits.phase("silver"))),
                "Hoppers can accumulate 48 g titanium, but cannot fit 108 g silver in one slot");
        var feed = mirror(silver, titanium.copyWithCount(53), water);
        refuse(h, feed, 2, titanium.copyWithCount(47));
        var byGram = preview(h, feed, List.of(1, 1, 48, 1, 1, 0), "collector_dish", 560, 14_080).outputs();
        h.assertTrue(byGram.size() == 4 && read(byGram.get(1)).equals(lot("silver", 892_131_800L))
                        && read(byGram.get(2)).equals(lot("titanium", 133_000L))
                        && read(byGram.get(3)).equals(read(water).partition(WATER).remainder()),
                "A subgram complement or a reserved unit was lost");
        var kg = StandardMaterials.kilogram(MineralDeposits.phase("titanium"));
        var byKg = preview(h, mirror(silver, kg, water), MIRROR, "collector_dish", 560, 14_080).outputs();
        h.assertTrue(saved(byGram.get(0)).equals(saved(byKg.get(0)))
                        && read(byKg.get(2)).equals(lot("titanium", 952_133_000L)), "Kilogram feed changed the product");
        var oldUnit = kg.copy();
        MaterialStackData.remove(oldUnit, MaterialComponents.STANDARD_PARTICLE_COUNT);
        h.assertTrue(OrbitalFabrication.accepts(2, oldUnit), "A missing optional legacy particle count blocked a valid unit");
        var changed = kg.copy();
        changed.getOrCreateTag().putString(MaterialComponents.STANDARD_PARTICLE_COUNT.name(), "unreadable");
        refuse(h, feed, 2, changed);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_fabrication")
    public static void invalidFeedOrLiveMachineryIsNeverConsumed(GameTestHelper h) {
        var charge = mirror(packet("silver", AG), packet("titanium", TI), packet("water", WATER));
        var flight = payload(OrbitalFabrication.exampleDish(), OpticsProcess.exampleArray());
        for (var feed : List.of(charge, flight)) {
            for (int i = 0; i < feed.size(); i++) {
                if (feed.get(i).isEmpty()) continue;
                refuse(h, feed, i, NONE);
                ItemStack named = feed.get(i).copy();
                named.setHoverName(Component.literal("Reserved"));
                refuse(h, feed, i, named);
                refuse(h, feed, i, feed.get(i).copyWithCount(feed.get(i).getMaxStackSize() + 1));
            }
        }
        refuse(h, charge, 0, new ItemStack(Items.GLASS));
        refuse(h, charge, 1, packet("silver", AG - 1));
        refuse(h, charge, 1, ImpurityMaterials.create(lot("silver", AG).plus(lot("gold", 1))));
        refuse(h, charge, 2, packet("titanium", TI - 1));
        refuse(h, charge, 2, packet("rutile", 79_867_000L));
        refuse(h, charge, 3, packet("water", WATER - 1));
        refuse(h, charge, 3, WaterBatchPackets.create(NaturalWaterProfiles.sampleVariant(0, 1000)));
        refuse(h, charge, 3, ThermalWaterPackets.createWarmWater(lot("water", ThermalWaterPackets.COOLANT_MICROGRAMS)));
        refuse(h, charge, 4, new ItemStack(SteelContent.STEEL_INGOT.get()));
        refuse(h, charge, 5, new ItemStack(EngineeringItems.COPPER_WIRE.get()));
        refuse(h, flight, 0, new ItemStack(OrbitalContent.COLLECTOR_DISH.get()));
        refuse(h, flight, 1, new ItemStack(PrecisionContent.PHOTO_ARRAY.get()));
        for (int i : new int[]{2, 3}) {
            var used = flight.get(i).copy();
            var state = new CompoundTag();
            state.putInt(i == 2 ? "RemainingWork" : "Energy", 1);
            state.put("StoredItem", saved(charge.get(1)));
            used.getOrCreateTag().put("BlockEntityTag", state);
            h.assertTrue(!OrbitalFabrication.accepts(i, used), "A loaded machine entered the assembly hopper");
            refuse(h, flight, i, used);
        }
        h.assertTrue(OrbitalFabrication.prepare(null) == null && OrbitalFabrication.prepare(flight.subList(0, 5)) == null
                        && !OrbitalFabrication.accepts(6, charge.get(1)) && !OrbitalFabrication.accepts(-1, charge.get(3))
                        && !OrbitalFabrication.accepts(2, null), "Bad orbital input size or inlet");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "orbital_fabrication")
    public static void nestedWaterAndAlteredLaunchLoadsCannotPassAsCanonical(GameTestHelper h) {
        var water = lot("water", WATER);
        var nested = MaterialLedger.of(new MaterialLot(MaterialCatalog.WATER, lot("water", 18 * G)), 18 * G);
        var feed = mirror(packet("silver", AG), packet("titanium", TI), ImpurityMaterials.create(water));
        refuse(h, feed, 3, ImpurityMaterials.create(water.plus(nested)));
        var hydrogen = lot("hydrogen", 1);
        var divergent = MaterialLedger.of(new MaterialLot(MaterialCatalog.WATER, hydrogen), 1).plus(
                MaterialLedger.of(new MaterialLot(MaterialCatalog.WATER, lot("hydrogen", 80 * G)
                        .plus(lot("oxygen", 640 * G - 1))), WATER - 1));
        h.assertTrue(divergent.totalMicrograms() == WATER && !divergent.elementalComposition().equals(water.elementalComposition()),
                "Fixture must have equal gross mass and a one-microgram hydrogen surplus");
        refuse(h, feed, 3, ImpurityMaterials.create(divergent));
        ItemStack dish = OrbitalFabrication.exampleDish(), satellite = OrbitalFabrication.exampleSatellite();
        h.assertTrue(OrbitalFabrication.isDish(dish) && OrbitalFabrication.isSatellite(satellite)
                        && !OrbitalFabrication.isSatellite(dish) && !OrbitalFabrication.isDish(satellite)
                        && !OrbitalFabrication.isSatellite(satellite.copyWithCount(2))
                        && !OrbitalFabrication.isSatellite(new ItemStack(OrbitalContent.COLLECTOR_SATELLITE.get())),
                "Launch requires a complete collector even in the creative catalogue");
        for (String key : List.of("Mirror", "Tracker", "Powertrain", "Product", "OrbitalVersion")) {
            ItemStack partial = satellite.copy();
            var data = MaterialStackData.customData(partial);
            data.remove(key);
            MaterialStackData.setCustomData(partial, data);
            h.assertTrue(!OrbitalFabrication.isSatellite(partial), "Launch accepted missing " + key);
        }
        var tracker = satellite.copy();
        var data = MaterialStackData.customData(tracker);
        data.getCompound("Tracker").putString("Pattern", "plain");
        MaterialStackData.setCustomData(tracker, data);
        h.assertTrue(!OrbitalFabrication.isSatellite(tracker), "Unpatterned tracker retained a launch permit");
        var wrong = OrbitalFabrication.requireDish(dish).plus(lot("silver", 1));
        for (var item : List.of(dish, satellite)) {
            var altered = item.copy();
            var fields = MaterialStackData.customData(altered);
            fields.put("Mirror", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, wrong).result().orElseThrow());
            MaterialStackData.setCustomData(altered, fields);
            h.assertTrue(!OrbitalFabrication.isDish(altered) && !OrbitalFabrication.isSatellite(altered),
                    "An unexpected microgram bypassed launch validation");
        }
        h.succeed();
    }

    private static ItemStack concentrate(String key) {
        var ore = MineralDeposits.deposits().stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow();
        var crushed = MineralProcessingContent.findRecipe(ore.stack()).orElseThrow().products().get(0);
        return MineralProcesses.sort(crushed).products().get(0);
    }

    private static ItemStack silicon(int moles) {
        return SiliconReductionProcess.prepare(packet("silicon_dioxide", 60 * G * moles),
                packet("carbon", 24 * G * moles)).products().get(0);
    }

    private static ItemStack printedTracker() {
        var solution = MineralProcesses.react(concentrate("chalcanthite"), NONE).products();
        var tools = OpticsProcess.prepare(List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                new ItemStack(Items.COPPER_INGOT), NONE, NONE, solution.get(1), NONE)).outputs();
        var substrate = CrystalProcess.prepare(List.of(silicon(1), packet("water", 18 * G),
                new ItemStack(PrecisionContent.EMPTY_CARRIER.get()), NONE, NONE, NONE)).outputs().get(0);
        return OpticsProcess.prepare(List.of(substrate, tools.get(0), concentrate("rutile"),
                solution.get(0), tools.get(3), tools.get(1))).outputs().get(0);
    }

    private static ItemStack frame() {
        return SteelForgingProcess.prepare(new ItemStack(SteelContent.STEEL_INGOT.get())).products().get(0);
    }

    private static List<ItemStack> mirror(ItemStack silver, ItemStack titanium, ItemStack water) {
        return List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()), silver, titanium, water, frame(), NONE);
    }

    private static List<ItemStack> payload(ItemStack dish, ItemStack array) {
        return List.of(dish, array, new ItemStack(LowPressureSteamEngineContent.ENGINE_ITEM.get()),
                new ItemStack(NativePowerContent.MECHANICAL_GENERATOR.get().asItem()),
                new ItemStack(EngineeringItems.GOLD_WIRE.get()), new ItemStack(EngineeringItems.COPPER_WIRE.get()));
    }

    private static MaterialLedger lot(String key, long amount) {
        return MaterialLedger.of(MaterialDefinitions.lot(MineralDeposits.phase(key), amount), amount);
    }
    private static ItemStack packet(String key, long amount) { return ImpurityMaterials.create(lot(key, amount)); }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static CompoundTag saved(ItemStack stack) { return stack.save(new CompoundTag()); }

    private static PrecisionPlan preview(GameTestHelper h, List<ItemStack> inputs, List<Integer> counts,
                                         String id, int ticks, int cost) {
        var before = inputs.stream().map(OrbitalFabricationGameTests::saved).toList();
        for (int i = 0; i < inputs.size(); i++) if (!inputs.get(i).isEmpty()) {
            for (int slot = 0; slot < PrecisionPlan.INPUTS; slot++) {
                h.assertTrue(OrbitalFabrication.accepts(slot, inputs.get(i)) == (slot == i), "Ambiguous inlet " + i + " / " + slot);
            }
        }
        var plan = OrbitalFabrication.prepare(inputs);
        h.assertTrue(plan != null && plan.id().equals(id) && plan.counts().equals(counts) && plan.cost() == cost
                        && plan.duration() == ticks, "Unexpected orbital bill, duration or program");
        int paid = 0;
        for (int tick = 0; tick < ticks; tick++) {
            h.assertTrue(plan.paidThrough(tick) == paid, "Incorrect orbital work checkpoint " + tick);
            paid += plan.at(tick).fePerTick();
        }
        var probe = plan.outputs().get(0);
        probe.getOrCreateTag().putString("MustStayLocal", "probe");
        h.assertTrue(paid == cost && plan.paidThrough(ticks) == cost && !saved(probe).equals(saved(plan.outputs().get(0)))
                        && before.equals(inputs.stream().map(OrbitalFabricationGameTests::saved).toList()),
                "Orbital preview leaked a mutable stack or charged incorrectly");
        return plan;
    }

    private static void refuse(GameTestHelper h, List<ItemStack> feed, int slot, ItemStack wrong) {
        var trial = new ArrayList<>(feed);
        trial.set(slot, wrong);
        var before = trial.stream().map(OrbitalFabricationGameTests::saved).toList();
        h.assertTrue(OrbitalFabrication.prepare(trial) == null
                        && before.equals(trial.stream().map(OrbitalFabricationGameTests::saved).toList()),
                "Orbital fabrication accepted or changed invalid feed in slot " + slot + " " + wrong);
    }
}
