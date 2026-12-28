package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.precision.PrecisionPlan;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.material.AssemblyProfiles;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;

/** A foldable solar concentrator and a complete tracked, closed-loop thermal collector. */
public final class OrbitalFabrication {
    public static final long SILVER_MICROGRAMS = 107_868_200L;
    public static final long TITANIUM_MICROGRAMS = 47_867_000L;
    public static final long WATER_MICROGRAMS = 100 * SteamEngineProcess.WATER_PER_CHARGE;
    private static final MaterialIdentity SILVER = MaterialDefinitions.pureElement("silver");
    private static final MaterialIdentity TITANIUM = MaterialDefinitions.pureElement("titanium");
    private static final MaterialIdentity WATER = MaterialCatalog.WATER;
    private static final String DISH = "collector_dish", SATELLITE = "collector_satellite";
    private static final List<PrecisionPlan.Step> OPTICAL = List.of(
            new PrecisionPlan.Step("mirror_polish", 240, 24),
            new PrecisionPlan.Step("reflector_coat", 160, 32),
            new PrecisionPlan.Step("loop_seal", 160, 20));
    private static final List<PrecisionPlan.Step> ORBITAL = List.of(
            new PrecisionPlan.Step("tracker_align", 120, 32),
            new PrecisionPlan.Step("heat_engine_fit", 200, 32),
            new PrecisionPlan.Step("downlink_wire", 200, 32),
            new PrecisionPlan.Step("vacuum_cycle", 280, 32));

    private OrbitalFabrication() { }

    public static String[] stageIds() {
        return Stream.concat(OPTICAL.stream(), ORBITAL.stream()).map(PrecisionPlan.Step::id).toArray(String[]::new);
    }

    /** No item holder is resolved during construction. Machine BOMs remain structural, not refinery inputs. */
    public static void registerProfiles() {
        var mirror = AssemblyProfiles.parts("silica_glass_blank", "forged_steel_frame")
                .plus(element(SILVER, SILVER_MICROGRAMS).elementalComposition())
                .plus(element(TITANIUM, TITANIUM_MICROGRAMS).elementalComposition())
                .plus(referenceWater().elementalComposition());
        MaterialProfiles.registerItem("astratech:" + DISH, mirror);
        MaterialProfiles.registerItem("astratech:" + SATELLITE,
                mirror.plus(AssemblyProfiles.parts("photo_array")).plus(powertrain()));
    }

    private static MaterialComposition powertrain() {
        return AssemblyProfiles.parts("low_pressure_steam_engine", "mechanical_generator", "gold_wire", "copper_wire");
    }

    /** Distinct slot types let a hopper route ingredients in any order. A partial Ti gram stack can grow. */
    public static boolean accepts(int slot, ItemStack stack) {
        if (!validCount(stack)) return false;
        try {
            return switch (slot) {
                case 0 -> isDish(stack) || validBlank(stack);
                case 1 -> OpticsProcess.isArray(stack) || metal(stack, SILVER).value().totalMicrograms() >= SILVER_MICROGRAMS;
                case 2 -> ordinary(stack, LowPressureSteamEngineContent.ENGINE_ITEM.get())
                        || metal(stack, TITANIUM).value().totalMicrograms() >= TITANIUM_MICROGRAMS;
                case 3 -> ordinary(stack, NativePowerContent.MECHANICAL_GENERATOR.get().asItem())
                        || waterCut(water(stack)) != null;
                case 4 -> ordinary(stack, EngineeringItems.GOLD_WIRE.get()) || validFrame(stack);
                case 5 -> ordinary(stack, EngineeringItems.COPPER_WIRE.get());
                default -> false;
            };
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            return false;
        }
    }

    public static PrecisionPlan prepare(List<ItemStack> inputs) {
        if (inputs == null || inputs.size() != PrecisionPlan.INPUTS || inputs.stream().anyMatch(Objects::isNull)) return null;
        try {
            if (inputs.get(0).is(EngineeringComponentContent.GLASS_BLANK.get())) return mirror(inputs);
            if (inputs.get(0).is(OrbitalContent.COLLECTOR_DISH.get())) return integrate(inputs);
            return null;
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            return null;
        }
    }

    private static PrecisionPlan mirror(List<ItemStack> inputs) {
        if (!validBlank(inputs.get(0)) || !validFrame(inputs.get(4)) || !inputs.get(5).isEmpty()) return null;
        Metal silver = metal(inputs.get(1), SILVER);
        Metal titanium = metal(inputs.get(2), TITANIUM);
        if (inputs.get(1).getCount() < silver.count() || inputs.get(2).getCount() < titanium.count()) return null;
        MaterialLedger coolant = water(inputs.get(3));
        var charge = waterCut(coolant);
        if (charge == null) return null;
        var coating = silver.value().partition(SILVER_MICROGRAMS);
        var adhesion = titanium.value().partition(TITANIUM_MICROGRAMS);
        MaterialLedger structure = unitLedger(inputs.get(0)).plus(unitLedger(inputs.get(4)));
        MaterialLedger actual = structure.plus(coating.portion()).plus(adhesion.portion()).plus(charge.portion());
        List<ItemStack> outputs = new ArrayList<>();
        outputs.add(dish(actual));
        add(outputs, coating.remainder());
        add(outputs, adhesion.remainder());
        add(outputs, charge.remainder());
        MaterialProcessAudit.requireConserved(structure.plus(silver.value()).plus(titanium.value()).plus(coolant),
                List.of(requireDish(outputs.get(0)), coating.remainder(), adhesion.remainder(), charge.remainder()),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        return new PrecisionPlan(DISH, OPTICAL, List.of(1, silver.count(), titanium.count(), 1, 1, 0), outputs);
    }

    private static PrecisionPlan integrate(List<ItemStack> inputs) {
        MaterialLedger mirror = requireDish(inputs.get(0));
        MaterialLedger tracker = OpticsProcess.arrayLedger(inputs.get(1));
        if (!ordinary(inputs.get(2), LowPressureSteamEngineContent.ENGINE_ITEM.get())
                || !ordinary(inputs.get(3), NativePowerContent.MECHANICAL_GENERATOR.get().asItem())
                || !ordinary(inputs.get(4), EngineeringItems.GOLD_WIRE.get())
                || !ordinary(inputs.get(5), EngineeringItems.COPPER_WIRE.get())) return null;
        MaterialComposition parts = MaterialComposition.ZERO;
        for (int slot = 2; slot < PrecisionPlan.INPUTS; slot++) {
            parts = parts.plus(MaterialProfiles.require(inputs.get(slot).copyWithCount(1)));
        }
        if (!parts.equals(powertrain())) return null;
        var satellite = satellite(mirror, inputs.get(1), parts);
        MaterialComposition source = mirror.elementalComposition().plus(tracker.elementalComposition()).plus(parts);
        if (!source.equals(requireSatellite(satellite))) return null;
        return new PrecisionPlan(SATELLITE, ORBITAL, List.of(1, 1, 1, 1, 1, 1), List.of(satellite));
    }

    private static void add(List<ItemStack> outputs, MaterialLedger value) {
        if (!value.amountsMicrograms().isEmpty()) outputs.add(ImpurityMaterials.create(value));
    }

    private static boolean validCount(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    /** Includes Forge's serialized capability state, block contents, energy, display and custom data. */
    private static boolean ordinary(ItemStack stack, Item expected) {
        return validCount(stack) && stack.is(expected) && stack.getTag() == null
                && stack.copyWithCount(1).save(new CompoundTag()).equals(new ItemStack(expected).save(new CompoundTag()));
    }

    private static boolean validFrame(ItemStack stack) {
        return ordinary(stack, SteelForgingContent.FORGED_STEEL_FRAME.get()) && SteelForgingProcess.isProduct(stack);
    }

    private static boolean validBlank(ItemStack stack) {
        return ordinary(stack, EngineeringComponentContent.GLASS_BLANK.get())
                && unitLedger(stack).equals(glassReference());
    }

    private static MaterialLedger unitLedger(ItemStack stack) {
        return MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1));
    }

    private static MaterialLedger glassReference() {
        return unitLedger(new ItemStack(EngineeringComponentContent.GLASS_BLANK.get()));
    }

    private static MaterialLedger element(MaterialIdentity id, long amount) {
        return MaterialLedger.of(MaterialLot.fixed(id), amount);
    }

    private static MaterialLedger referenceWater() {
        return MaterialLedger.of(MaterialDefinitions.lot(WATER, WATER_MICROGRAMS), WATER_MICROGRAMS);
    }

    private record Metal(MaterialLedger value, int count) { }

    private static Metal metal(ItemStack stack, MaterialIdentity expected) {
        if (!validCount(stack)) throw new IllegalArgumentException("Missing optical metal");
        ItemStack unit = stack.copyWithCount(1);
        boolean kilogram = StandardMaterials.isKilogramItem(unit.getItem());
        boolean gram = StandardMaterials.isGramItem(unit.getItem()) && TITANIUM.equals(expected);
        MaterialLedger feed = gram || kilogram ? unitLedger(unit) : ImpurityMaterials.requireContents(unit);
        if (feed.amountsMicrograms().isEmpty() || !element(expected, feed.totalMicrograms()).equals(feed)) {
            throw new IllegalArgumentException("Unknown or mixed optical metal");
        }
        ItemStack encoded = kilogram ? StandardMaterials.kilogram(expected)
                : gram ? StandardMaterials.gram(expected) : ImpurityMaterials.create(feed);
        if ((gram || kilogram) && !MaterialStackData.has(unit, MaterialComponents.STANDARD_PARTICLE_COUNT)) {
            MaterialStackData.remove(encoded, MaterialComponents.STANDARD_PARTICLE_COUNT);
        }
        requireSame(unit, encoded);
        int count = gram ? Math.toIntExact((TITANIUM_MICROGRAMS + StandardMaterials.GRAM_MICROGRAMS - 1)
                / StandardMaterials.GRAM_MICROGRAMS) : 1;
        return new Metal(feed.times(count), count);
    }

    private static void requireSame(ItemStack actual, ItemStack expected) {
        if (!actual.save(new CompoundTag()).equals(expected.save(new CompoundTag()))) {
            throw new IllegalArgumentException("Unexpected orbital part data");
        }
    }

    private static MaterialLedger water(ItemStack stack) {
        MaterialLedger water = ThermalWaterPackets.requireColdWater(stack);
        requireSame(stack, ImpurityMaterials.create(water));
        return water;
    }

    private static MaterialLedger.Partition waterCut(MaterialLedger value) {
        if (value.totalMicrograms() < WATER_MICROGRAMS || !plainWater(value)) return null;
        var cut = value.partition(WATER_MICROGRAMS);
        return validCharge(cut.portion()) ? cut : null;
    }

    /** Retain the actual water lot even when it carries a non-default H/O allocation in its complement. */
    private static boolean validCharge(MaterialLedger charge) {
        return charge.totalMicrograms() == WATER_MICROGRAMS
                && charge.elementalComposition().equals(referenceWater().elementalComposition())
                && plainWater(charge);
    }

    private static boolean plainWater(MaterialLedger value) {
        return value.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(WATER)
                    && lot.constituents().amountsMicrograms().keySet().stream().allMatch(atom ->
                        atom.identity().kind() == MaterialKind.ELEMENT && atom.constituents().equals(MaterialLedger.EMPTY)));
    }

    private static CompoundTag header(String product) {
        CompoundTag data = new CompoundTag();
        data.putInt("OrbitalVersion", 1);
        data.putString("Product", "astratech:" + product);
        return data;
    }

    private static ItemStack dish(MaterialLedger mirror) {
        CompoundTag data = header(DISH);
        data.put("Mirror", encode(mirror));
        var result = new ItemStack(OrbitalContent.COLLECTOR_DISH.get());
        MaterialStackData.setCustomData(result, data);
        return result;
    }

    private static ItemStack satellite(MaterialLedger mirror, ItemStack tracker, MaterialComposition parts) {
        CompoundTag data = header(SATELLITE);
        data.put("Mirror", encode(mirror));
        data.put("Tracker", MaterialStackData.customData(tracker));
        data.put("Powertrain", MaterialComposition.CODEC.encodeStart(NbtOps.INSTANCE, parts).result()
                .orElseThrow(() -> new IllegalArgumentException("Unknown satellite components")));
        var result = new ItemStack(OrbitalContent.COLLECTOR_SATELLITE.get());
        MaterialStackData.setCustomData(result, data);
        return result;
    }

    private static Tag encode(MaterialLedger value) {
        return MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, value).result()
                .orElseThrow(() -> new IllegalArgumentException("Invalid collector materials"));
    }

    private static MaterialLedger dryMirror() {
        return glassReference().plus(SteelForgingProcess.unitLedger())
                .plus(element(SILVER, SILVER_MICROGRAMS)).plus(element(TITANIUM, TITANIUM_MICROGRAMS));
    }

    private static MaterialLedger requireMirror(CompoundTag data) {
        if (data == null || !data.contains("Mirror", Tag.TAG_LIST)) throw new IllegalArgumentException("Missing mirror");
        MaterialLedger mirror = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, data.get("Mirror")).result()
                .orElseThrow(() -> new IllegalArgumentException("Invalid mirror"));
        MaterialLedger fluid = MaterialLedger.EMPTY;
        for (var entry : mirror.amountsMicrograms().entrySet()) {
            if (entry.getKey().identity().equals(WATER)) fluid = fluid.plus(MaterialLedger.of(entry.getKey(), entry.getValue()));
        }
        if (!validCharge(fluid) || !dryMirror().plus(fluid).equals(mirror)) {
            throw new IllegalArgumentException("Wrong mirror lot or loop charge");
        }
        return mirror;
    }

    private static CompoundTag workpiece(ItemStack stack, Item expected) {
        if (!validCount(stack) || stack.getCount() != 1 || !stack.is(expected)) throw new IllegalArgumentException("Wrong assembly");
        CompoundTag data = MaterialStackData.customData(stack);
        if (data == null) throw new IllegalArgumentException("Missing assembly data");
        return data;
    }

    public static MaterialLedger requireDish(ItemStack stack) {
        MaterialLedger mirror = requireMirror(workpiece(stack, OrbitalContent.COLLECTOR_DISH.get()));
        requireSame(stack, dish(mirror));
        if (!MaterialProfiles.require(stack).equals(mirror.elementalComposition())) throw new IllegalArgumentException("Invalid mirror profile");
        return mirror;
    }

    /** Validate the full launch load. Bare IDs, renamed items and forged assembly fragments never count. */
    public static MaterialComposition requireSatellite(ItemStack stack) {
        CompoundTag data = workpiece(stack, OrbitalContent.COLLECTOR_SATELLITE.get());
        MaterialLedger mirror = requireMirror(data);
        if (!data.contains("Tracker", Tag.TAG_COMPOUND)) throw new IllegalArgumentException("Missing tracker");
        ItemStack tracker = new ItemStack(PrecisionContent.PHOTO_ARRAY.get());
        MaterialStackData.setCustomData(tracker, data.getCompound("Tracker"));
        MaterialComposition array = OpticsProcess.arrayLedger(tracker).elementalComposition();
        MaterialComposition parts = powertrain();
        requireSame(stack, satellite(mirror, tracker, parts));
        MaterialComposition total = mirror.elementalComposition().plus(array).plus(parts);
        if (!MaterialProfiles.require(stack).equals(total)) throw new IllegalArgumentException("Invalid satellite profile");
        return total;
    }

    public static boolean isDish(ItemStack stack) {
        try { requireDish(stack); return true; }
        catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) { return false; }
    }

    public static boolean isSatellite(ItemStack stack) {
        try { requireSatellite(stack); return true; }
        catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) { return false; }
    }

    /** Reference assemblies for the creative catalogue only. */
    public static ItemStack exampleDish() { return dish(dryMirror().plus(referenceWater())); }
    public static ItemStack exampleSatellite() {
        return satellite(dryMirror().plus(referenceWater()), OpticsProcess.exampleArray(), powertrain());
    }
}
