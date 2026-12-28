package org.astratech.content.precision;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;

/** The same component, separation, mineral-reaction, crystal and print planners as the machines use. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OpticsGameTests {
    private static final ItemStack NONE = ItemStack.EMPTY;
    private static final long G = 1_000_000L;

    private OpticsGameTests() { }

    @GameTest(template = "empty", batch = "contact_optics")
    public static void opticalMaskUsesActualBlankCopperAndRinse(GameTestHelper h) {
        var quartz = packet("silicon_dioxide", QuartzGlassProcess.CHARGE_MICROGRAMS);
        var glass = EngineeringComponentProcess.prepare(EngineeringComponentProcess.Mode.QUARTZ_GLASS,
                quartz, NONE, NONE, h.getLevel().registryAccess()).products().get(0);
        var water = packet("water", 72 * G + 11);
        var inputs = List.of(glass.copyWithCount(2), new ItemStack(Items.COPPER_INGOT, 3), NONE, NONE, water, NONE);
        var plan = verifyPreview(h, inputs, List.of(1, 1, 0, 0, 1, 0), "contact_mask", 260, 4_800);
        var out = plan.outputs();
        var mask = OpticsProcess.maskLedger(out.get(0));
        MaterialLedger glassFeed = MaterialStackPacking.readCanonicalStack(glass);
        MaterialLedger copper = MaterialStackPacking.readCanonicalStack(inputs.get(1).copyWithCount(1));
        h.assertTrue(out.size() == 4 && OpticsProcess.isMask(out.get(0))
                && mask.equals(glassFeed.partition(120 * G).portion().plus(copper.partition(40 * G).portion()))
                && read(out.get(1)).equals(copper.partition(40 * G).remainder())
                && read(out.get(2)).equals(glassFeed.partition(120 * G).remainder())
                && saved(out.get(3)).equals(saved(water)), "Mask ruling lost the copper, kerf, original water or exact workpiece");
        h.assertTrue(mask.elementalComposition().equals(new MaterialComposition(Map.of("silicon", 56 * G,
                "oxygen", 64 * G, "copper", 40 * G))) && !MaterialProfiles.isRefiningAllowed(out.get(0)),
                "Mask must retain the precise optical BOM without becoming refinery feed");
        h.assertTrue(plan.at(99).id().equals("glass_lap") && plan.at(100).id().equals("mask_rule")
                && plan.at(220).id().equals("mask_clean") && plan.paidThrough(220) == 4_480,
                "Mask FE or work changed at a tooling boundary");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "contact_optics")
    public static void chalcanthiteAndAnataseFeedTwoContiguousPrints(GameTestHelper h) {
        var dehydration = MineralProcesses.react(concentrate("chalcanthite"), NONE);
        var sulfate = dehydration.products().get(0);
        var water = dehydration.products().get(1);
        var film = concentrate("anatase");
        h.assertTrue(read(sulfate).totalMicrograms() == 70_720_000_000L && read(water).totalMicrograms() == 39_780_000_000L
                && read(film).totalMicrograms() == 61_098_255_000L, "Unexpected mineral assays or recovery");
        var tooling = OpticsProcess.prepare(maskInputs(water));
        var tools = tooling.outputs();
        var carrier = grownCarrier();
        var first = List.of(carrier, tools.get(0), film, sulfate, tools.get(3), tools.get(1));
        var fresh = verifyPreview(h, first, List.of(1, 1, 1, 1, 1, 1), "photo_array", 440, 9_600);
        var out = fresh.outputs();
        h.assertTrue(out.size() == 8 && OpticsProcess.isArray(out.get(0))
                        && OpticsProcess.arrayLedger(out.get(0)).equals(CrystalProcess.requireSubstrate(carrier)
                            .plus(read(film).partition(79_867).portion()).plus(read(tools.get(1)).partition(64_000).portion()))
                        && saved(out.get(1)).equals(saved(CrystalProcess.releaseCarrier(carrier)))
                        && saved(out.get(2)).equals(saved(tools.get(0)))
                        && read(out.get(3)).equals(read(sulfate).partition(8 * G).portion().plus(read(water).partition(72 * G).portion()))
                        && read(out.get(4)).equals(read(film).partition(79_867).remainder())
                        && read(out.get(5)).equals(read(tools.get(1)).partition(64_000).remainder())
                        && read(out.get(6)).equals(read(sulfate).partition(8 * G).remainder())
                        && read(out.get(7)).equals(read(water).partition(72 * G).remainder()),
                "Fresh-bath output lost a fixture or a complementary lot");
        h.assertTrue(fresh.at(120).id().equals("mask_align") && fresh.at(160).id().equals("uv_expose")
                && fresh.at(240).id().equals("copper_develop") && fresh.at(400).id().equals("carrier_release")
                && fresh.paidThrough(160) == 3_360 && fresh.paidThrough(240) == 5_920
                && fresh.paidThrough(400) == 9_120, "Lithography must pay for light, alignment and biased metal growth");
        var second = List.of(grownCarrier(), out.get(2), out.get(4), out.get(3), NONE, out.get(5));
        var reuse = verifyPreview(h, second, List.of(1, 1, 1, 1, 0, 1), "photo_array", 440, 9_600);
        var recycled = reuse.outputs();
        h.assertTrue(recycled.size() == 6 && saved(recycled.get(2)).equals(saved(tools.get(0)))
                        && saved(recycled.get(3)).equals(saved(out.get(3)))
                        && read(recycled.get(4)).equals(read(out.get(4)).partition(79_867).remainder())
                        && read(recycled.get(5)).totalMicrograms() == MaterialProfiles.COPPER_INGOT_MICROGRAMS - 40 * G - 128_000L,
                "Recycled bath doubled the electrolyte or copper");
        var expected = new MaterialComposition(Map.of("silicon", 20 * G, "titanium", 47_867L, "oxygen", 32_000L, "copper", 64_000L));
        for (var result : List.of(out.get(0), recycled.get(0))) {
            h.assertTrue(OpticsProcess.arrayLedger(result).elementalComposition().equals(expected)
                            && MaterialProfiles.require(result).equals(expected) && !MaterialProfiles.isRefiningAllowed(result),
                    "Array material or refinery access changed");
        }
        var actual = OpticsProcess.arrayLedger(out.get(0)).plus(OpticsProcess.arrayLedger(recycled.get(0)))
                .plus(read(recycled.get(3))).plus(read(recycled.get(4))).plus(read(recycled.get(5)))
                .plus(read(out.get(6))).plus(read(out.get(7)));
        var start = CrystalProcess.requireSubstrate(carrier).times(2).plus(read(film)).plus(read(sulfate))
                .plus(read(water)).plus(read(tools.get(1)));
        h.assertTrue(actual.elementalComposition().equals(start.elementalComposition()), "Two consecutive print runs are not balanced");
        System.out.println("OPTICS_WORKSHOP_PASS arrays=2 bath_ug=" + read(recycled.get(3)).totalMicrograms()
                + " anode_transfer_ug=128000 film_ug=159734 optical_FE=" + (tooling.cost() + fresh.cost() + reuse.cost()));
        h.succeed();
    }

    @GameTest(template = "empty", batch = "contact_optics")
    public static void exactDosesAndSampledRutileDoNotLoseRemainders(GameTestHelper h) {
        var exact = minimumCharge();
        var plan = OpticsProcess.prepare(exact);
        h.assertTrue(plan != null && plan.outputs().size() == 4 && OpticsProcess.isArray(plan.outputs().get(0))
                        && read(plan.outputs().get(3)).totalMicrograms() == 80 * G,
                "A fully used charge must not add empty output packets");
        var offered = new ArrayList<>(exact);
        // Non-round amounts put measured stragglers in all three compound tails and the metal tail.
        offered.set(2, packet("rutile", 79_867 + 37));
        offered.set(3, packet("copper_sulfate", 8 * G + 23));
        offered.set(4, packet("water", 72 * G + 5));
        offered.set(5, packet("copper", 64_001));
        var measured = OpticsProcess.prepare(offered);
        h.assertTrue(measured != null && measured.outputs().size() == 8, "Sampled charge was rejected");
        var out = measured.outputs();
        var lot = OpticsProcess.arrayLedger(out.get(0));
        var rutile = read(offered.get(2)).partition(79_867);
        h.assertTrue(lot.equals(CrystalProcess.requireSubstrate(offered.get(0)).plus(rutile.portion())
                        .plus(read(offered.get(5)).partition(64_000).portion()))
                        && read(out.get(4)).equals(rutile.remainder()) && read(out.get(5)).equals(read(offered.get(5)).partition(64_000).remainder())
                        && read(out.get(6)).equals(read(offered.get(3)).partition(8 * G).remainder())
                        && read(out.get(7)).equals(read(offered.get(4)).partition(72 * G).remainder()),
                "Equivalent TiO2 phases must retain their actual identity and sampled quantities");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "contact_optics")
    public static void rejectedFeedsAndPartialBathsStayIntact(GameTestHelper h) {
        var charge = minimumCharge();
        var fresh = OpticsProcess.prepare(charge).outputs();
        for (int i = 0; i < charge.size(); i++) {
            refuse(h, charge, i, NONE);
            refuse(h, charge, i, charge.get(i).copyWithCount(2));
            ItemStack decorated = charge.get(i).copy();
            decorated.setHoverName(Component.literal("Held back"));
            refuse(h, charge, i, decorated);
        }
        refuse(h, charge, 0, packet("silicon", 20 * G));
        refuse(h, charge, 1, new ItemStack(PrecisionContent.CONTACT_MASK.get()));
        refuse(h, charge, 2, packet("rutile", 79_866));
        refuse(h, charge, 2, packet("copper_sulfate", 79_867));
        refuse(h, charge, 2, ImpurityMaterials.create(read(charge.get(2)).plus(read(packet("anatase", 79_867)))));
        // Both aliquots are within the formula bounds. Together their titanium exceeds the contact by one µg.
        var phase = MineralDeposits.phase("rutile");
        var small = MaterialLedger.of(new MaterialLot(phase, read(packet("titanium", 1))), 1);
        var rest = MaterialLedger.of(new MaterialLot(phase, read(packet("titanium", 47_867))
                .plus(read(packet("oxygen", 31_999)))), 79_866);
        var incompatible = ImpurityMaterials.create(small.plus(rest));
        h.assertTrue(!OpticsProcess.accepts(2, incompatible), "A nonmatching film must stay in the input hopper");
        refuse(h, charge, 2, incompatible);
        refuse(h, charge, 3, packet("copper_sulfate", 8 * G - 1));
        refuse(h, charge, 3, fresh.get(3)); // Do not accept both the closed bath and additional water.
        refuse(h, charge, 4, packet("water", 72 * G - 1));
        refuse(h, charge, 4, ThermalWaterPackets.createWarmWater(read(packet("water", ThermalWaterPackets.COOLANT_MICROGRAMS))));
        refuse(h, charge, 5, packet("copper", 63_999));
        refuse(h, charge, 5, new ItemStack(EngineeringItems.COPPER_PLATE.get()));
        var recycled = new ArrayList<>(charge);
        recycled.set(3, fresh.get(3)); recycled.set(4, NONE);
        refuse(h, recycled, 3, ImpurityMaterials.create(read(fresh.get(3)).plus(read(packet("copper", 1)))));
        refuse(h, recycled, 3, ImpurityMaterials.create(read(packet("copper_sulfate", 8 * G - 1)).plus(read(packet("water", 72 * G + 1)))));
        var tools = maskInputs(charge.get(4));
        refuse(h, tools, 0, new ItemStack(Items.GLASS));
        refuse(h, tools, 1, new ItemStack(EngineeringItems.COPPER_PLATE.get()));
        refuse(h, tools, 1, charge.get(5));
        for (int slot : new int[]{2, 3, 5}) refuse(h, tools, slot, charge.get(slot));
        h.assertTrue(OpticsProcess.prepare(null) == null && OpticsProcess.prepare(charge.subList(1, 6)) == null
                        && !OpticsProcess.accepts(6, charge.get(3)) && !OpticsProcess.accepts(-1, charge.get(0))
                        && !OpticsProcess.accepts(2, null), "Invalid inlet or charge size accepted");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "contact_optics")
    public static void bareAlteredAndRepackedWorkpiecesNeverActivate(GameTestHelper h) {
        var charge = minimumCharge();
        var forged = OpticsProcess.exampleMask();
        var expected = OpticsProcess.exampleArray();
        h.assertTrue(OpticsProcess.isMask(forged) && OpticsProcess.isArray(expected)
                        && !OpticsProcess.isMask(expected) && !OpticsProcess.isArray(forged)
                        && !OpticsProcess.isArray(new ItemStack(PrecisionContent.PHOTO_ARRAY.get())),
                "Creative examples must require the same validated material as survival");
        var data = MaterialStackData.customData(forged);
        data.putString("Pattern", "plain");
        MaterialStackData.setCustomData(forged, data);
        refuse(h, charge, 1, forged);
        var tampered = charge.get(0).copy();
        var saved = MaterialStackData.customData(tampered);
        saved.remove("Cuts");
        MaterialStackData.setCustomData(tampered, saved);
        refuse(h, charge, 0, tampered);
        var wrong = OpticsProcess.exampleArray();
        var fields = MaterialStackData.customData(wrong);
        // Equal elemental mass without an oxide film is not the processed array.
        MaterialLedger loose = read(packet("titanium", 47_867)).plus(read(packet("oxygen", 32_000)))
                .plus(read(packet("silicon", 20 * G))).plus(read(packet("copper", 64_000)));
        h.assertTrue(loose.elementalComposition().equals(OpticsProcess.arrayLedger(expected).elementalComposition()),
                "Test must use equal elemental composition");
        fields.put("Material", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, loose).result().orElseThrow());
        MaterialStackData.setCustomData(wrong, fields);
        h.assertTrue(!OpticsProcess.isArray(wrong) && !OpticsProcess.isMask(forged) && !OpticsProcess.isArray(expected.copyWithCount(2)),
                "A forged pattern or elemental substitution passed device input checks");
        var extra = charge.get(3).copy();
        extra.getOrCreateTag().getList("astratech:impurity_contents", 10).getCompound(0).putString("Other", "do not delete");
        refuse(h, charge, 3, extra);
        h.succeed();
    }

    private static ItemStack concentrate(String key) {
        var ore = MineralDeposits.deposits().stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow();
        var broken = MineralProcessingContent.findRecipe(ore.stack()).orElseThrow().products().get(0);
        return MineralProcesses.sort(broken).products().get(0);
    }

    private static ItemStack grownCarrier() {
        var silicon = SiliconReductionProcess.prepare(packet("silicon_dioxide", 60 * G), packet("carbon", 24 * G));
        return CrystalProcess.prepare(List.of(silicon.products().get(0), packet("water", 18 * G),
                new ItemStack(PrecisionContent.EMPTY_CARRIER.get()), NONE, NONE, NONE)).outputs().get(0);
    }

    private static List<ItemStack> minimumCharge() {
        return List.of(CrystalProcess.exampleCarrier(), OpticsProcess.exampleMask(), packet("rutile", 79_867),
                packet("copper_sulfate", 8 * G), packet("water", 72 * G), packet("copper", 64_000));
    }

    private static List<ItemStack> maskInputs(ItemStack rinse) {
        return List.of(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()),
                new ItemStack(Items.COPPER_INGOT), NONE, NONE, rinse, NONE);
    }

    private static ItemStack packet(String key, long mass) {
        MaterialIdentity identity = MineralDeposits.phase(key);
        return ImpurityMaterials.create(MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass));
    }

    private static MaterialLedger read(ItemStack stack) { return ImpurityMaterials.requireContents(stack); }
    private static CompoundTag saved(ItemStack stack) { return stack.save(new CompoundTag()); }

    private static PrecisionPlan verifyPreview(GameTestHelper h, List<ItemStack> inputs, List<Integer> counts,
                                                String name, int duration, int energy) {
        var before = inputs.stream().map(OpticsGameTests::saved).toList();
        for (int i = 0; i < inputs.size(); i++) if (!inputs.get(i).isEmpty()) {
            for (int slot = 0; slot < PrecisionPlan.INPUTS; slot++) {
                h.assertTrue(OpticsProcess.accepts(slot, inputs.get(i)) == (slot == i), "Ambiguous inlet " + i + " / " + slot);
            }
        }
        var plan = OpticsProcess.prepare(inputs);
        h.assertTrue(plan != null && plan.id().equals(name) && plan.counts().equals(counts)
                && plan.duration() == duration && plan.cost() == energy, "Wrong precision route, bill or work");
        int paid = 0;
        for (int tick = 0; tick < duration; tick++) {
            h.assertTrue(plan.paidThrough(tick) == paid, "Incorrect paid checkpoint " + tick);
            paid += plan.at(tick).fePerTick();
        }
        h.assertTrue(paid == energy && plan.paidThrough(duration) == energy, "Incorrect final FE");
        var probe = plan.outputs().get(0);
        probe.setCount(0);
        h.assertTrue(!plan.outputs().get(0).isEmpty() && inputs.stream().map(OpticsGameTests::saved).toList().equals(before),
                "Preview leaked a mutable output or rewrote a source");
        return plan;
    }

    private static void refuse(GameTestHelper h, List<ItemStack> source, int slot, ItemStack stack) {
        var inputs = new ArrayList<>(source);
        inputs.set(slot, stack);
        var before = inputs.stream().map(OpticsGameTests::saved).toList();
        h.assertTrue(OpticsProcess.prepare(inputs) == null && before.equals(inputs.stream().map(OpticsGameTests::saved).toList()),
                "Unexpected order or mutated rejected stack in slot " + slot + ": " + stack);
    }
}
