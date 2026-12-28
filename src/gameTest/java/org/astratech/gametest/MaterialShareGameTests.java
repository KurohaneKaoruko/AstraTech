package org.astratech.gametest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.AstraTech;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelProcess;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialTooltips;

/** Normal event tooltips and the Shift detail path must agree with the actual batch. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MaterialShareGameTests {
    private static final String BATCH = "material_share";
    private static final Map<String, String> STEEL = Map.of("Fe", "99.2%", "C", "0.8%");

    private MaterialShareGameTests() { }

    @GameTest(template = "empty", batch = BATCH)
    public static void steelPlansRetainActualIngotAndOffcutShares(GameTestHelper h) {
        var reduction = SteelProcess.prepare(new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get()),
                new ItemStack(Items.CHARCOAL));
        var sponge = packetFrom(h, reduction, SteelMaterials.reducedIronLot(), 1_120_000_000_000L);
        var carbon = packetFrom(h, reduction, element("carbon"), 18_000_000_000L);
        var smelt = SteelProcess.prepare(sponge, carbon);
        var alloy = SteelMaterials.steelLot();
        var offcut = packetFrom(h, smelt, alloy, 254_032_258_000L);
        checkShares(h, offcut, STEEL);
        var four = ImpurityMaterials.requireContents(offcut).times(4);
        var recast = SteelProcess.prepare(ImpurityMaterials.create(four), ItemStack.EMPTY);
        h.assertTrue(recast != null && recast.mode() == SteelProcess.Mode.RECASTING, "Missing recasting plan");
        var tail = packetFrom(h, recast, alloy, 141_129_032_000L);
        var ingot = recast.products().stream().filter(s -> s.is(SteelContent.STEEL_INGOT.get()))
                .findFirst().orElseThrow();
        h.assertTrue(ingot.getCount() == 1 && MaterialProfiles.require(ingot).elements().equals(
                Map.of("iron", 868_000_000_000L, "carbon", 7_000_000_000L)), "Wrong ingot assay");
        h.assertTrue(MaterialProfiles.refiningLedger(ingot).orElseThrow()
                .plus(ImpurityMaterials.requireContents(tail)).equals(four), "Lost recast material");
        checkShares(h, ingot, STEEL);
        checkShares(h, tail, STEEL);
        checkShares(h, ingot.copyWithCount(64), STEEL);
        checkShares(h, new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get()), STEEL);
        var bronze = Map.of("Cu", "90%", "Sn", "10%");
        checkShares(h, new ItemStack(TinBronzeContent.BRONZE_ROD_BLANK.get()), bronze);
        checkShares(h, new ItemStack(TinBronzeContent.BRONZE_ROD.get()), bronze);
        System.out.println("MATERIAL_SHARE_STEEL_PASS Fe=99.2% C=0.8% ingot_ug=875000000000 tail_ug=141129032000 Cu=90% Sn=10%");
        h.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void nestedLotsContributeTheirFullWeight(GameTestHelper h) {
        var inside = MaterialLedger.of(Map.of(SteelMaterials.steelLot(), 250L, element("tin"), 125L));
        var outer = MaterialLot.mixture(SteelMaterials.IRON_TAILINGS, inside);
        var ledger = MaterialLedger.of(Map.of(outer, 5_625L, element("copper"), 1_375L));
        h.assertTrue(ledger.elementalComposition().elements().equals(Map.of(
                "iron", 3_720L, "carbon", 30L, "tin", 1_875L, "copper", 1_375L)), "Unexpected nested assay");
        checkPacket(h, ledger, Map.of("Fe", "53.14%", "C", "0.43%", "Sn", "26.79%", "Cu", "19.64%"));
        // Whole formula batches retain the species on ordinary lines and atoms in the detail view.
        var minerals = MaterialLedger.of(Map.of(MaterialLot.fixed(MaterialCatalog.IRON_OXIDE), 320_000_000L,
                MaterialLot.fixed(MaterialCatalog.QUARTZ), 480_000_000L));
        var gangue = MaterialLot.mixture(SteelMaterials.IRON_TAILINGS, minerals);
        checkPacket(h, MaterialLedger.of(gangue, 2_400_000_000L), Map.of("Fe2O3", "40%", "SiO2", "60%"));
        System.out.println("MATERIAL_SHARE_NESTED_PASS mass_ug=7000 roots=2 leaves=4 formulas=2");
        h.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void sampledLotsUseStoredConstituentsInsteadOfTheDefaultGrade(GameTestHelper h) {
        var original = MaterialLedger.of(SteelMaterials.steelLot(), 125L);
        var split = original.partition(64L);
        h.assertTrue(split.portion().elementalComposition().elements().equals(Map.of("iron", 63L, "carbon", 1L))
                && split.remainder().elementalComposition().elements().equals(Map.of("iron", 61L)),
                "Incorrect allocation for the non-divisible sample");
        checkPacket(h, split.portion().times(3), Map.of("Fe", "98.44%", "C", "1.56%"));
        checkPacket(h, split.remainder(), Map.of("Fe", "100%"));
        checkPacket(h, original, STEEL);
        h.assertTrue(split.portion().plus(split.remainder()).elementalComposition().equals(
                original.elementalComposition()), "Sampling changed the elemental ledger");
        System.out.println("MATERIAL_SHARE_REBATCH_PASS basis_ug=125 portions_ug=64,61 copies=3");
        h.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void nonzeroImpuritiesNeverReadAsAbsentOrPure(GameTestHelper h) {
        checkPacket(h, pair(1_000_000L, 1L), Map.of("Fe", ">99.99%", "C", "<0.01%"));
        checkPacket(h, pair(10_000L, 1L), Map.of("Fe", "99.99%", "C", "0.01%"));
        checkPacket(h, pair(3L, 1L), Map.of("Fe", "66.67%", "C", "33.33%"));
        checkPacket(h, MaterialLedger.of(SteelMaterials.reducedIronLot(), 1_120_000_000_000L),
                Map.of("Fe", "100%"));
        System.out.println("MATERIAL_SHARE_TRACE_PASS trace_ug=1 pure=100% thirds=33.33%");
        h.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void highMassSharesKeepTheHalfUpBoundaryToOneMicrogram(GameTestHelper h) {
        long largestBatch = Long.MAX_VALUE - Long.MAX_VALUE % 125L;
        checkPacket(h, MaterialLedger.of(SteelMaterials.steelLot(), largestBatch), STEEL);
        long total = Long.MAX_VALUE - Long.MAX_VALUE % 20_000L;
        long half = total / 20_000L;
        checkPacket(h, pair(total, half - 1), Map.of("Fe", ">99.99%", "C", "<0.01%"));
        checkPacket(h, pair(total, half), Map.of("Fe", ">99.99%", "C", "0.01%"));
        checkPacket(h, pair(total, half + 1), Map.of("Fe", "99.99%", "C", "0.01%"));
        System.out.println("MATERIAL_SHARE_LARGE_PASS steel_ug=" + largestBatch + " boundary_ug=" + half);
        h.succeed();
    }

    private static MaterialLedger pair(long total, long carbon) {
        return MaterialLedger.of(Map.of(element("iron"), total - carbon, element("carbon"), carbon));
    }

    private static MaterialLot element(String id) {
        return MaterialLot.fixed(MaterialDefinitions.pureElement(id));
    }

    private static ItemStack packetFrom(GameTestHelper h, SteelProcess.Plan plan, MaterialLot lot, long mass) {
        h.assertTrue(plan != null, "Missing steel process plan");
        var target = MaterialLedger.of(lot, mass);
        var products = plan.products().stream()
                .filter(s -> ImpurityMaterials.contents(s).filter(target::equals).isPresent()).toList();
        h.assertTrue(products.size() == 1 && products.get(0).getCount() == 1,
                "Expected one " + mass + " microgram packet of " + lot.identity().key());
        return products.get(0);
    }

    private static void checkPacket(GameTestHelper h, MaterialLedger ledger, Map<String, String> expected) {
        var packet = ImpurityMaterials.create(ledger);
        checkShares(h, packet, expected);
        h.assertTrue(ImpurityMaterials.requireContents(packet).equals(ledger), "Packet lost its actual lots");
    }

    static long readMass(Component value) {
        var amount = (TranslatableContents) value.getContents();
        int scale = switch (amount.getKey()) {
            case "tooltip.astratech.mass.micrograms" -> 0;
            case "tooltip.astratech.mass.milligrams" -> 3;
            case "tooltip.astratech.mass.grams" -> 6;
            case "tooltip.astratech.mass.kilograms" -> 9;
            case "tooltip.astratech.mass.tonnes" -> 12;
            default -> throw new AssertionError("Unknown or rounded detail " + amount);
        };
        return new java.math.BigDecimal((String) amount.getArgs()[0]).movePointRight(scale).longValueExact();
    }

    private static void checkShares(GameTestHelper h, ItemStack stack, Map<String, String> expected) {
        var before = stack.save(new CompoundTag());
        var elements = MaterialProfiles.require(stack).times(stack.getCount()).elements();
        var forms = new HashMap<String, String>();
        for (var line : stack.getTooltipLines(null, TooltipFlag.NORMAL)) {
            h.assertTrue(!(line.getContents() instanceof TranslatableContents text)
                    || !text.getKey().equals("tooltip.astratech.material.form_share"), "Form leaked into compact tooltip");
        }
        var expanded = new ArrayList<Component>();
        MaterialTooltips.append(stack, expanded, true);
        for (var line : expanded) {
            if (!(line.getContents() instanceof TranslatableContents text)) continue;
            h.assertTrue(!text.getKey().equals("tooltip.astratech.mass.overflow"), "Spurious overflow");
            if (!text.getKey().equals("tooltip.astratech.material.form_share")) continue;
            var a = text.getArgs();
            h.assertTrue(a.length == 2 && a[0] instanceof String form && a[1] instanceof String share
                    && forms.put(form, share) == null, "Missing or repeated form in " + stack);
        }
        h.assertTrue(forms.equals(expected), "Expected " + expected + ", got " + forms + " for " + stack);
        var details = new ArrayList<Component>();
        MaterialTooltips.appendElementBreakdown(stack, details);
        var actual = new HashMap<String, Long>();
        String prefix = "element.astratech.";
        for (var line : details) {
            h.assertTrue(line.getContents() instanceof TranslatableContents text
                    && text.getKey().equals("tooltip.astratech.mass.element"), "Invalid mass detail");
            var a = ((TranslatableContents) line.getContents()).getArgs();
            h.assertTrue(a.length == 3 && a[0] instanceof Component label
                    && label.getContents() instanceof TranslatableContents name && name.getKey().startsWith(prefix)
                    && a[2] instanceof Component mass && actual.put(name.getKey().substring(prefix.length()), readMass(mass)) == null,
                    "Missing or repeated mass detail");
        }
        h.assertTrue(actual.equals(elements), "Shift details differ from the exact stack ledger");
        h.assertTrue(before.equals(stack.save(new CompoundTag())), "Tooltip modified stack or batch data");
    }
}
