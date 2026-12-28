package org.astratech.content.primitive;

import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialManifest;
import org.astratech.material.MaterialProfiles;

/** The stone hearth accepts the calibrated mud lot and the original timber profile only. */
final class HearthMaterials {
    private static final TagKey<Item> FIREWOOD = ItemTags.create(ResourceLocation.fromNamespaceAndPath("astratech", "primitive_firewood"));
    private static final long KG = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;
    private static final MaterialComposition LOG = MaterialProfiles.require(new ItemStack(Items.OAK_LOG));
    private static final MaterialLedger TEMPER = MineralDeposits.amount("silicon_dioxide", 270 * KG);
    private static final MaterialLedger DRY = MineralDeposits.amount("kaolinite", 516 * KG).plus(TEMPER);
    private static final MaterialLedger FIRED = MineralDeposits.amount("metakaolin", 444 * KG).plus(TEMPER);
    private static final MaterialLedger BOUND_WATER = compound(MaterialCatalog.WATER, 72 * KG);
    private static final MaterialLedger SAND_CUT = MineralDeposits.amount("silicon_dioxide", MaterialManifest.CHARCOAL_SILICA_MICROGRAMS)
            .plus(MineralDeposits.amount("iron_oxide", 4 * KG));
    // Complete external combustion of one structural timber unit. Keep the final micrograms
    // from its C/H/O profile in explicit constituent lots, including combustion water.
    private static final MaterialLedger AIR = element("oxygen", 858_333_333_357L);
    private static final MaterialLedger FLUE = compound(MaterialCatalog.CARBON_DIOXIDE, 1_145_833_333_333L);
    private static final MaterialLedger FLUE_WATER = compound(MaterialCatalog.WATER, 412_500_000_024L);
    // No air enters the two-log charge. The simplified dry wood gas contains CO, CO2 and H2.
    private static final MaterialLedger WOOD_GAS = compound(MaterialDefinitions.identity("carbon_monoxide", MaterialKind.COMPOUND,
            "standard"), 532 * KG).plus(compound(MaterialCatalog.CARBON_DIOXIDE, 69_666_666_667L))
            .plus(element("hydrogen", 50_583_333_339L));
    private static final MaterialLedger CONDENSATE = compound(MaterialCatalog.WATER, 369_749_999_994L);

    record Drying(MaterialLedger body, MaterialLedger sand, MaterialLedger water) { }
    record Firing(ItemStack product, MaterialLedger water, MaterialLedger gas) { }
    record Charring(ItemStack charcoal, MaterialLedger sand, MaterialLedger fines, MaterialLedger water, MaterialLedger gas) { }

    private HearthMaterials() { }

    static void register() {
        check(LOG.plus(AIR.elementalComposition()), FLUE.plus(FLUE_WATER).elementalComposition());
        check(DRY.elementalComposition(), FIRED.plus(BOUND_WATER).elementalComposition());
        check(LOG.times(2).plus(phase(SAND_CUT, MaterialCatalog.SILICON_DIOXIDE).elementalComposition()),
                MaterialProfiles.require(new ItemStack(Items.CHARCOAL)).plus(WOOD_GAS.plus(CONDENSATE).elementalComposition()));
        MaterialProfiles.registerItem("astratech:pottery_hearth", PrimitiveStoneMaterials.flakes().times(2));
        MaterialProfiles.registerItem("astratech:clay_retort", FIRED.elementalComposition());
        MaterialProfiles.registerItem("astratech:clay_bloomery",
                FIRED.elementalComposition().times(3).plus(PrimitiveStoneMaterials.flakes().times(3)));
        MaterialProfiles.registerItem("astratech:clay_tuyere", FIRED.elementalComposition());
    }

    static boolean wood(ItemStack stack) {
        return MaterialProfiles.isUnmodifiedFeed(stack) && stack.is(FIREWOOD)
                && MaterialProfiles.find(stack).filter(LOG::equals).isPresent();
    }

    static Optional<Drying> dry(ItemStack stack) {
        if (!stack.is(Items.MUD) || !MaterialProfiles.isUnmodifiedFeed(stack)) return Optional.empty();
        var lot = MaterialProfiles.refiningLot(stack).orElse(null);
        if (lot == null) return Optional.empty();
        var actual = lot.constituents();
        var silica = phase(actual, MaterialCatalog.SILICON_DIOXIDE);
        if (silica.totalMicrograms() != 900 * KG) return Optional.empty();
        var unit = silica.divideExact(10);
        var body = phase(actual, MineralDeposits.phase("kaolinite")).plus(unit.times(3));
        var sand = unit.times(7).plus(phase(actual, MineralDeposits.phase("iron_oxide")));
        var water = phase(actual, MaterialCatalog.WATER);
        if (!DRY.equals(body) || !sand.equals(SAND_CUT.times(21)) || water.totalMicrograms() != 306 * KG
                || !body.plus(sand).plus(water).equals(actual)) return Optional.empty();
        return Optional.of(new Drying(body, sand, water));
    }

    static boolean dryBody(ItemStack stack) { return ImpurityMaterials.contents(stack).filter(DRY::equals).isPresent(); }

    static boolean sand(ItemStack stack) {
        return ImpurityMaterials.contents(stack).filter(ledger -> {
            long count = ledger.totalMicrograms() / SAND_CUT.totalMicrograms();
            return count >= 1 && count <= 21 && ledger.equals(SAND_CUT.times(count));
        }).isPresent();
    }

    static Firing fire(ItemStack body, boolean tube) {
        if (!dryBody(body)) throw new IllegalArgumentException("Expected a dry tempered body");
        var item = tube ? PrimitiveStartContent.CLAY_TUYERE.get() : PrimitiveStartContent.CLAY_RETORT.get();
        return new Firing(new ItemStack(item), BOUND_WATER.plus(FLUE_WATER), FLUE);
    }

    static Charring charWood(ItemStack sand) {
        if (!sand(sand)) throw new IllegalArgumentException("Expected sorted hearth sand");
        var actual = ImpurityMaterials.requireContents(sand);
        long portions = actual.totalMicrograms() / SAND_CUT.totalMicrograms();
        var dose = actual.divideExact(portions);
        if (!dose.equals(SAND_CUT)) throw new IllegalStateException("Wrong silica dose");
        var fines = phase(dose, MineralDeposits.phase("iron_oxide"));
        return new Charring(new ItemStack(Items.CHARCOAL), dose.times(portions - 1), fines,
                CONDENSATE.plus(FLUE_WATER), WOOD_GAS.plus(FLUE));
    }

    static MaterialLedger oxygen() { return AIR; }
    static MaterialLedger flue() { return FLUE; }
    static MaterialLedger flueWater() { return FLUE_WATER; }
    static MaterialLedger woodGas() { return WOOD_GAS; }
    static MaterialLedger condensate() { return CONDENSATE; }
    static long gritMass() { return SAND_CUT.totalMicrograms(); }

    private static MaterialLedger phase(MaterialLedger source, MaterialIdentity identity) {
        var result = new java.util.LinkedHashMap<MaterialLot, Long>();
        source.amountsMicrograms().forEach((lot, mass) -> {
            if (lot.identity().equals(identity)) result.put(lot, mass);
        });
        return MaterialLedger.of(result);
    }

    private static MaterialLedger compound(MaterialIdentity id, long mass) {
        return MaterialLedger.of(MaterialDefinitions.defaultLot(id).orElseThrow(), mass);
    }

    private static MaterialLedger element(String name, long mass) {
        return MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement(name)), mass);
    }

    private static void check(MaterialComposition inputs, MaterialComposition outputs) {
        if (!inputs.equals(outputs)) throw new IllegalStateException("Hearth mass imbalance " + inputs + " vs " + outputs);
    }
}
