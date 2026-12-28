package org.astratech.content.precision;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;

/** One mounted substrate. The work history records operations, never an inferred chemical assay. */
public final class CrystalProcess {
    private static final long G = StandardMaterials.GRAM_MICROGRAMS;
    private static final int CHARGE_GRAMS = 28;
    private static final long WATER = 18 * G;
    private static final MaterialIdentity SILICON = MaterialDefinitions.pureElement("silicon");
    private static final List<PrecisionPlan.Step> STEPS = List.of(
            new PrecisionPlan.Step("float_zone", 160, 32),
            new PrecisionPlan.Step("directional_growth", 200, 32),
            new PrecisionPlan.Step("wire_saw", 100, 32),
            new PrecisionPlan.Step("lapping", 80, 32));
    private static final int MAKEUP_GRAMS = 24;
    private static final List<PrecisionPlan.Step> RECLAIM = java.util.stream.Stream.concat(
            java.util.stream.Stream.of(new PrecisionPlan.Step("slurry_filter", 60, 16)), STEPS.stream()).toList();

    private CrystalProcess() { }

    /** A hopper can build up the charge one gram at a time. A sealed packet is always used whole. */
    public static boolean accepts(int slot, ItemStack stack) {
        if (!validCount(stack)) return false;
        try {
            return switch (slot) {
                case 0 -> siliconUnit(stack).totalMicrograms() > 0;
                case 1 -> rinse(stack).water().totalMicrograms() >= WATER;
                case 2 -> plainCarrier(stack);
                default -> false;
            };
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            return false;
        }
    }

    /** A pure preview. The controller reserves the exact inputs, pays all stages and commits every outlet together. */
    public static PrecisionPlan prepare(List<ItemStack> inputs) {
        if (inputs == null || inputs.size() != PrecisionPlan.INPUTS || inputs.stream().anyMatch(java.util.Objects::isNull)
                || !inputs.subList(3, inputs.size()).stream().allMatch(ItemStack::isEmpty) || !plainCarrier(inputs.get(2))) return null;
        ItemStack feed = inputs.get(0), rinse = inputs.get(1);
        if (!validCount(feed) || !validCount(rinse)) return null;
        try {
            Rinse source = rinse(rinse);
            if (!source.fines().equals(MaterialLedger.EMPTY)) return reclaim(feed, source);
            int count = StandardMaterials.isGramItem(feed.getItem()) ? CHARGE_GRAMS : 1;
            if (feed.getCount() < count) return null;
            Cuts cuts = cut(siliconUnit(feed).times(count));
            MaterialLedger sourceWater = source.water();
            if (sourceWater.totalMicrograms() < WATER) return null;
            MaterialLedger.Partition split = sourceWater.partition(WATER);
            MaterialLedger slurry = cuts.kerf().plus(cuts.lap()).plus(split.portion());
            List<ItemStack> products = new ArrayList<>();
            products.add(mount(cuts));
            products.add(ImpurityMaterials.create(cuts.tail().plus(cuts.head())));
            products.add(ImpurityMaterials.create(slurry));
            if (!split.remainder().equals(MaterialLedger.EMPTY)) products.add(ImpurityMaterials.create(split.remainder()));
            // Splitting a sampled H2O lot can give complementary keys with distinct integer H/O remainders.
            MaterialProcessAudit.requireConserved(cuts.charge().plus(sourceWater),
                    List.of(cuts.substrate(), cuts.tail().plus(cuts.head()), slurry, split.remainder()),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            return new PrecisionPlan("crystal", STEPS, List.of(count, 1, 1, 0, 0, 0), products);
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            return null;
        }
    }

    /** Only a complete mount with the matching original charge and four recorded cuts may go downstream. */
    public static MaterialLedger requireSubstrate(ItemStack stack) {
        if (!validCount(stack) || stack.getCount() != 1 || !stack.is(PrecisionContent.LOADED_CARRIER.get())) {
            throw new IllegalArgumentException("Expected one mounted substrate");
        }
        CompoundTag data = MaterialStackData.customData(stack);
        if (data == null || !data.contains("Charge", Tag.TAG_LIST)) throw new IllegalArgumentException("Missing charge");
        MaterialLedger charge = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, data.get("Charge")).result()
                .orElseThrow(() -> new IllegalArgumentException("Invalid charge"));
        Cuts cuts = cut(charge);
        requireSame(stack, mount(cuts));
        return cuts.substrate();
    }

    /** A downstream transaction must consume the validated mount and return this one fixture together. */
    public static ItemStack releaseCarrier(ItemStack stack) {
        requireSubstrate(stack);
        return new ItemStack(PrecisionContent.EMPTY_CARRIER.get());
    }

    /** Creative catalogue only. Survival always partitions the accepted source. */
    public static ItemStack exampleCarrier() {
        return mount(cut(MaterialLedger.of(MaterialLot.fixed(SILICON), CHARGE_GRAMS * G)));
    }

    private static boolean validCount(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    private static boolean plainCarrier(ItemStack stack) {
        return validCount(stack) && stack.getCount() == 1 && stack.is(PrecisionContent.EMPTY_CARRIER.get())
                && stack.getTag() == null && stack.save(new CompoundTag()).equals(new ItemStack(PrecisionContent.EMPTY_CARRIER.get()).save(new CompoundTag()));
    }

    private static MaterialLedger siliconUnit(ItemStack stack) {
        ItemStack unit = stack.copyWithCount(1);
        boolean gram = StandardMaterials.isGramItem(unit.getItem());
        MaterialLedger actual = gram ? MaterialStackPacking.readCanonicalStack(unit) : ImpurityMaterials.requireContents(unit);
        MaterialLot lot = requireSilicon(actual, gram ? G : CHARGE_GRAMS * G);
        ItemStack canonical = gram ? StandardMaterials.gram(lot) : ImpurityMaterials.create(actual);
        if (gram && !MaterialStackData.has(unit, MaterialComponents.STANDARD_PARTICLE_COUNT)) {
            MaterialStackData.remove(canonical, MaterialComponents.STANDARD_PARTICLE_COUNT);
        }
        requireSame(unit, canonical);
        return actual;
    }

    private static MaterialLot requireSilicon(MaterialLedger silicon, long expected) {
        if (silicon.amountsMicrograms().size() != 1 || silicon.totalMicrograms() != expected) {
            throw new IllegalArgumentException("Expected a single silicon lot of the requested mass");
        }
        MaterialLot lot = silicon.amountsMicrograms().keySet().iterator().next();
        if (!lot.identity().equals(SILICON) || !lot.constituents().equals(MaterialLedger.EMPTY)) {
            throw new IllegalArgumentException("Expected plain elemental silicon");
        }
        return lot;
    }

    private record Rinse(MaterialLedger water, MaterialLedger fines) { }

    // A return charge is one complete saw-and-lap cut. Retain every water lot, including its H/O rounding.
    private static Rinse rinse(ItemStack stack) {
        ItemStack unit = stack.copyWithCount(1);
        MaterialLedger raw = ImpurityMaterials.requireContents(unit);
        if (raw.amountsMicrograms().keySet().stream().noneMatch(lot -> lot.identity().equals(SILICON))) {
            return new Rinse(coolant(unit), MaterialLedger.EMPTY);
        }
        requireSame(unit, ImpurityMaterials.create(raw));
        MaterialLedger water = MaterialLedger.EMPTY;
        MaterialLedger fines = MaterialLedger.EMPTY;
        for (var entry : raw.amountsMicrograms().entrySet()) {
            MaterialLedger portion = MaterialLedger.of(entry.getKey(), entry.getValue());
            if (entry.getKey().identity().equals(SILICON)) fines = fines.plus(portion);
            else water = water.plus(portion);
        }
        requireSilicon(fines, (CHARGE_GRAMS - MAKEUP_GRAMS) * G);
        if (water.totalMicrograms() != WATER || !water.equals(coolant(ImpurityMaterials.create(water)))) {
            throw new IllegalArgumentException("Expected one cold rinse with silicon fines");
        }
        MaterialProcessAudit.requireConserved(raw, List.of(fines, water), MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        return new Rinse(water, fines);
    }

    // Recovered silicon passes through the same full four cuts as fresh feed. No purity upgrade is inferred.
    private static PrecisionPlan reclaim(ItemStack feed, Rinse rinse) {
        boolean grams = StandardMaterials.isGramItem(feed.getItem());
        int count = grams ? MAKEUP_GRAMS : 1;
        if (feed.getCount() < count) return null;
        MaterialLedger intake = siliconUnit(feed).times(count);
        var makeup = intake.partition(MAKEUP_GRAMS * G);
        Cuts cuts = cut(makeup.portion().plus(rinse.fines()));
        MaterialLedger slurry = cuts.kerf().plus(cuts.lap()).plus(rinse.water());
        // The fourth outlet reuses the existing rinse route. Keep packet-fed lines free for the next full packet.
        ItemStack first = grams ? gramCut(cuts.tail()) : ImpurityMaterials.create(cuts.tail().plus(cuts.head()));
        ItemStack second = grams ? gramCut(cuts.head()) : ImpurityMaterials.create(makeup.remainder());
        ItemStack returned = ImpurityMaterials.create(slurry);
        MaterialProcessAudit.requireConserved(intake.plus(rinse.fines()).plus(rinse.water()), List.of(cuts.substrate(),
                MaterialStackPacking.readCanonicalStack(first), MaterialStackPacking.readCanonicalStack(second),
                ImpurityMaterials.requireContents(returned)), MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        return new PrecisionPlan("crystal", RECLAIM, List.of(count, 1, 1, 0, 0, 0),
                List.of(mount(cuts), first, second, returned));
    }

    private static ItemStack gramCut(MaterialLedger cut) {
        MaterialLot actual = requireSilicon(cut, 2 * G);
        return StandardMaterials.gram(actual).copyWithCount(2);
    }

    private static MaterialLedger coolant(ItemStack stack) {
        ItemStack unit = stack.copyWithCount(1);
        MaterialLedger water = ThermalWaterPackets.requireColdWater(unit);
        for (MaterialLot lot : water.amountsMicrograms().keySet()) {
            if (!lot.identity().equals(MaterialCatalog.WATER) || lot.constituents().amountsMicrograms().keySet().stream()
                    .anyMatch(atom -> atom.identity().kind() != MaterialKind.ELEMENT || !atom.constituents().equals(MaterialLedger.EMPTY))) {
                throw new IllegalArgumentException("Expected ordinary water with its measured H/O vector");
            }
        }
        requireSame(unit, ImpurityMaterials.create(water));
        return water;
    }

    // A codec may ignore additional fields. Never peel a wrapper, a capability or an unrelated payload.
    private static void requireSame(ItemStack actual, ItemStack expected) {
        if (!actual.save(new CompoundTag()).equals(expected.save(new CompoundTag()))) {
            throw new IllegalArgumentException("Non-canonical crystal process item");
        }
    }

    private record Cuts(MaterialLedger charge, MaterialLedger tail, MaterialLedger head,
                        MaterialLedger kerf, MaterialLedger lap, MaterialLedger substrate) { }

    private static Cuts cut(MaterialLedger charge) {
        requireSilicon(charge, CHARGE_GRAMS * G);
        var zone = charge.partition(2 * G);
        var growth = zone.remainder().partition(2 * G);
        var saw = growth.remainder().partition(3 * G);
        var lap = saw.remainder().partition(G);
        MaterialProcessAudit.requireConserved(charge, List.of(zone.portion(), growth.portion(), saw.portion(),
                lap.portion(), lap.remainder()), MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        return new Cuts(charge, zone.portion(), growth.portion(), saw.portion(), lap.portion(), lap.remainder());
    }

    private static ItemStack mount(Cuts cuts) {
        CompoundTag work = new CompoundTag();
        work.putInt("CrystalVersion", 1);
        work.putString("Producer", "astratech:crystal");
        work.put("Charge", encode(cuts.charge()));
        work.put("Substrate", encode(cuts.substrate()));
        work.putLong("RinseMicrograms", WATER);
        List<MaterialLedger> removed = List.of(cuts.tail(), cuts.head(), cuts.kerf(), cuts.lap());
        ListTag history = new ListTag();
        for (int i = 0; i < STEPS.size(); i++) {
            PrecisionPlan.Step step = STEPS.get(i);
            CompoundTag entry = new CompoundTag();
            entry.putString("Operation", step.id());
            entry.putLong("RemovedMicrograms", removed.get(i).totalMicrograms());
            history.add(entry);
        }
        work.put("Cuts", history);
        ItemStack mount = new ItemStack(PrecisionContent.LOADED_CARRIER.get());
        MaterialStackData.setCustomData(mount, work);
        var fixture = MaterialProfiles.require(new ItemStack(PrecisionContent.EMPTY_CARRIER.get()));
        if (!MaterialProfiles.require(mount).equals(fixture.plus(cuts.substrate().elementalComposition()))) {
            throw new IllegalArgumentException("Inconsistent carrier and substrate mass");
        }
        return mount;
    }

    private static Tag encode(MaterialLedger ledger) {
        return MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, ledger).result()
                .orElseThrow(() -> new IllegalArgumentException("Unencodable crystal lot"));
    }
}
