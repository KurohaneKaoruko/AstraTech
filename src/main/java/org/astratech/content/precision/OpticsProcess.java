package org.astratech.content.precision;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;

/** Contact printing followed by biased copper growth on a photosensitive titania film. */
public final class OpticsProcess {
    private static final long G = StandardMaterials.GRAM_MICROGRAMS;
    private static final long WINDOW = 120 * G, FRAME = 40 * G, SUBSTRATE = 20 * G;
    private static final long TITANIA = 79_867L, FINGERS = 64_000L;
    private static final long SALT = 8 * G, WATER = 72 * G;
    private static final MaterialIdentity COPPER = MaterialDefinitions.pureElement("copper");
    private static final MaterialIdentity SILICON = MaterialDefinitions.pureElement("silicon");
    private static final MaterialIdentity ANATASE = MineralDeposits.phase("anatase");
    private static final MaterialIdentity RUTILE = MineralDeposits.phase("rutile");
    private static final MaterialIdentity SULFATE = MineralDeposits.phase("copper_sulfate");
    private static final MaterialIdentity QUARTZ = MaterialCatalog.QUARTZ;
    private static final MaterialIdentity H2O = MaterialCatalog.WATER;
    private static final String MASK = "contact_mask", ARRAY = "photo_array";
    private static final List<PrecisionPlan.Step> TOOLING = List.of(
            new PrecisionPlan.Step("glass_lap", 100, 16),
            new PrecisionPlan.Step("mask_rule", 120, 24),
            new PrecisionPlan.Step("mask_clean", 40, 8));
    private static final List<PrecisionPlan.Step> PRINT = List.of(
            new PrecisionPlan.Step("titania_film", 120, 24),
            new PrecisionPlan.Step("mask_align", 40, 12),
            new PrecisionPlan.Step("uv_expose", 80, 32),
            new PrecisionPlan.Step("copper_develop", 160, 20),
            new PrecisionPlan.Step("carrier_release", 40, 12));

    private OpticsProcess() { }

    /** Register after mineral definitions. Neither form receives a refining identity. */
    public static void registerProfiles() {
        MaterialProfiles.registerItem("astratech:" + MASK, maskReference().elementalComposition());
        MaterialProfiles.registerItem("astratech:" + ARRAY, arrayReference().elementalComposition());
    }

    public static boolean accepts(int slot, ItemStack stack) {
        if (!validCount(stack)) return false;
        try {
            return switch (slot) {
                case 0 -> stack.is(EngineeringComponentContent.GLASS_BLANK.get())
                        ? blank(stack).totalMicrograms() >= WINDOW
                        : CrystalProcess.requireSubstrate(stack).totalMicrograms() == SUBSTRATE;
                case 1 -> stack.is(Items.COPPER_INGOT) ? ingot(stack).totalMicrograms() >= FRAME : isMask(stack);
                case 2 -> filmCut(packet(stack)) != null;
                case 3 -> {
                    MaterialLedger value = packet(stack);
                    yield bath(value) || pure(value, SULFATE, SALT);
                }
                case 4 -> water(stack).totalMicrograms() >= WATER;
                case 5 -> pure(packet(stack), COPPER, FINGERS);
                default -> false;
            };
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            return false;
        }
    }

    /** All stages are previews. The machine reserves the original stacks and commits the complete list together. */
    public static PrecisionPlan prepare(List<ItemStack> inputs) {
        if (inputs == null || inputs.size() != PrecisionPlan.INPUTS || inputs.stream().anyMatch(Objects::isNull)) return null;
        try {
            if (inputs.get(0).is(EngineeringComponentContent.GLASS_BLANK.get())) return ruleMask(inputs);
            if (inputs.get(0).is(PrecisionContent.LOADED_CARRIER.get())) return print(inputs);
            return null;
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            return null;
        }
    }

    private static PrecisionPlan ruleMask(List<ItemStack> inputs) {
        if (!inputs.get(2).isEmpty() || !inputs.get(3).isEmpty() || !inputs.get(5).isEmpty()) return null;
        MaterialLedger glass = blank(inputs.get(0));
        MaterialLedger metal = ingot(inputs.get(1));
        MaterialLedger rinse = water(inputs.get(4));
        if (rinse.totalMicrograms() < WATER) return null;
        var plate = glass.partition(WINDOW);
        var bars = metal.partition(FRAME);
        ItemStack mask = workpiece(PrecisionContent.CONTACT_MASK.get(), MASK, plate.portion().plus(bars.portion()));
        List<ItemStack> outputs = new ArrayList<>();
        outputs.add(mask);
        add(outputs, bars.remainder());
        add(outputs, plate.remainder());
        // The filter retains the cuttings. The complete, closed rinse loop goes back to the player.
        outputs.add(inputs.get(4).copy());
        MaterialProcessAudit.requireConserved(glass.plus(metal).plus(rinse), List.of(maskLedger(mask),
                bars.remainder(), plate.remainder(), rinse), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        return new PrecisionPlan(MASK, TOOLING, List.of(1, 1, 0, 0, 1, 0), outputs);
    }

    private static PrecisionPlan print(List<ItemStack> inputs) {
        MaterialLedger substrate = CrystalProcess.requireSubstrate(inputs.get(0));
        MaterialLedger mask = maskLedger(inputs.get(1));
        MaterialLedger film = packet(inputs.get(2));
        MaterialLedger feed = packet(inputs.get(3));
        MaterialLedger copper = packet(inputs.get(5));
        var coating = filmCut(film);
        if (coating == null || !pure(copper, COPPER, FINGERS)) return null;
        boolean recycled = bath(feed);
        if (recycled != inputs.get(4).isEmpty()) return null;
        MaterialLedger liquid = MaterialLedger.EMPTY;
        MaterialLedger sulfateTail = MaterialLedger.EMPTY, waterTail = MaterialLedger.EMPTY;
        ItemStack electrolyte;
        if (recycled) {
            electrolyte = inputs.get(3).copy();
        } else {
            liquid = water(inputs.get(4));
            if (!pure(feed, SULFATE, SALT) || liquid.totalMicrograms() < WATER) return null;
            var salt = feed.partition(SALT);
            var solvent = liquid.partition(WATER);
            sulfateTail = salt.remainder();
            waterTail = solvent.remainder();
            electrolyte = ImpurityMaterials.create(salt.portion().plus(solvent.portion()));
        }
        // Net soluble-anode process: Cu(s) -> Cu2+ + 2 e- at the anode and the reverse at the lit pattern.
        // The bath transports the ions. Only the measured anode loses copper, and growth still costs FE.
        var grid = copper.partition(FINGERS);
        ItemStack array = workpiece(PrecisionContent.PHOTO_ARRAY.get(), ARRAY,
                substrate.plus(coating.portion()).plus(grid.portion()));
        List<ItemStack> outputs = new ArrayList<>();
        outputs.add(array);
        outputs.add(CrystalProcess.releaseCarrier(inputs.get(0)));
        outputs.add(inputs.get(1).copy());
        outputs.add(electrolyte);
        add(outputs, coating.remainder());
        add(outputs, grid.remainder());
        add(outputs, sulfateTail);
        add(outputs, waterTail);
        // The fixture itself is returned by CrystalProcess. Only its substrate enters the balance.
        MaterialProcessAudit.requireConserved(substrate.plus(mask).plus(film).plus(feed).plus(liquid).plus(copper),
                List.of(arrayLedger(array), maskLedger(outputs.get(2)), packet(electrolyte), coating.remainder(),
                        grid.remainder(), sulfateTail, waterTail), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        return new PrecisionPlan(ARRAY, PRINT, List.of(1, 1, 1, 1, recycled ? 0 : 1, 1), outputs);
    }

    private static void add(List<ItemStack> outputs, MaterialLedger ledger) {
        if (!ledger.amountsMicrograms().isEmpty()) outputs.add(ImpurityMaterials.create(ledger));
    }

    private static boolean validCount(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    private static MaterialLedger blank(ItemStack stack) {
        return ordinary(stack, EngineeringComponentContent.GLASS_BLANK.get(), QUARTZ);
    }

    private static MaterialLedger ingot(ItemStack stack) {
        return ordinary(stack, Items.COPPER_INGOT, COPPER);
    }

    private static MaterialLedger ordinary(ItemStack stack, Item item, MaterialIdentity identity) {
        if (!validCount(stack) || !stack.is(item)) throw new IllegalArgumentException("Missing optical feed");
        ItemStack one = stack.copyWithCount(1);
        requireSame(one, new ItemStack(item));
        MaterialLedger lot = MaterialStackPacking.readCanonicalStack(one);
        if (!pure(lot, identity, 1)) throw new IllegalArgumentException("Wrong optical feed identity");
        return lot;
    }

    private static MaterialLedger water(ItemStack stack) {
        MaterialLedger liquid = ThermalWaterPackets.requireColdWater(stack);
        if (!packet(stack).equals(liquid)) throw new IllegalArgumentException("Wrong water packet");
        return liquid;
    }

    /** Only exact dry or solution lots. Exotic nested species must never be flattened by a split. */
    private static MaterialLedger packet(ItemStack stack) {
        if (!validCount(stack) || stack.getCount() != 1) throw new IllegalArgumentException("Expected one process batch");
        MaterialLedger value = ImpurityMaterials.requireContents(stack);
        requireOrdinaryLots(value);
        requireSame(stack, ImpurityMaterials.create(value));
        return value;
    }

    private static void requireOrdinaryLots(MaterialLedger value) {
        for (MaterialLot root : value.amountsMicrograms().keySet()) {
            if (root.identity().kind() == MaterialKind.MIXTURE
                    || (root.identity().kind() == MaterialKind.ELEMENT && !root.constituents().equals(MaterialLedger.EMPTY))
                    || root.constituents().amountsMicrograms().keySet().stream().anyMatch(part ->
                        part.identity().kind() != MaterialKind.ELEMENT || !part.constituents().equals(MaterialLedger.EMPTY))) {
                throw new IllegalArgumentException("Unsupported lot in optical work order");
            }
        }
    }

    private static void requireSame(ItemStack actual, ItemStack expected) {
        if (!actual.save(new CompoundTag()).equals(expected.save(new CompoundTag()))) {
            throw new IllegalArgumentException("Noncanonical optical workpiece or feed");
        }
    }

    private static long mass(MaterialLedger value, MaterialIdentity id) {
        return value.amountsMicrograms().entrySet().stream().filter(entry -> entry.getKey().identity().equals(id))
                .mapToLong(Map.Entry::getValue).sum();
    }

    private static boolean pure(MaterialLedger value, MaterialIdentity id, long minimum) {
        return value.totalMicrograms() >= minimum && mass(value, id) == value.totalMicrograms();
    }

    private static MaterialLedger.Partition filmCut(MaterialLedger value) {
        if (!pure(value, ANATASE, TITANIA) && !pure(value, RUTILE, TITANIA)) return null;
        var cut = value.partition(TITANIA);
        // A sum of separately sampled lots can carry a one-microgram excess. Never flatten it to the fixed BOM.
        return cut.portion().elementalComposition().equals(reference(ANATASE, TITANIA).elementalComposition())
                ? cut : null;
    }

    private static boolean bath(MaterialLedger value) {
        return value.totalMicrograms() == SALT + WATER && mass(value, SULFATE) == SALT && mass(value, H2O) == WATER;
    }

    private static ItemStack workpiece(Item item, String program, MaterialLedger value) {
        CompoundTag data = new CompoundTag();
        data.putInt("OpticsVersion", 1);
        data.putString("Producer", "astratech:" + program);
        data.putString("Pattern", "interdigitated");
        data.put("Material", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, value).result()
                .orElseThrow(() -> new IllegalArgumentException("Cannot store optical material")));
        ItemStack stack = new ItemStack(item);
        MaterialStackData.setCustomData(stack, data);
        return stack;
    }

    private static MaterialLedger readWorkpiece(ItemStack stack, Item item, String program) {
        if (!validCount(stack) || stack.getCount() != 1 || !stack.is(item)) throw new IllegalArgumentException("Wrong workpiece");
        CompoundTag data = MaterialStackData.customData(stack);
        if (data == null || !data.contains("Material", Tag.TAG_LIST)) throw new IllegalArgumentException("Missing optical lot");
        MaterialLedger value = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, data.get("Material")).result()
                .orElseThrow(() -> new IllegalArgumentException("Invalid optical lot"));
        requireOrdinaryLots(value);
        requireSame(stack, workpiece(item, program, value));
        if (!MaterialProfiles.require(stack).equals(value.elementalComposition())) {
            throw new IllegalArgumentException("Optical lot differs from the component profile");
        }
        return value;
    }

    public static MaterialLedger maskLedger(ItemStack stack) {
        MaterialLedger value = readWorkpiece(stack, PrecisionContent.CONTACT_MASK.get(), MASK);
        if (mass(value, QUARTZ) != WINDOW || mass(value, COPPER) != FRAME || value.totalMicrograms() != WINDOW + FRAME) {
            throw new IllegalArgumentException("Expected a ruled optical mask");
        }
        return value;
    }

    public static MaterialLedger arrayLedger(ItemStack stack) {
        MaterialLedger value = readWorkpiece(stack, PrecisionContent.PHOTO_ARRAY.get(), ARRAY);
        if (mass(value, SILICON) != SUBSTRATE || mass(value, COPPER) != FINGERS
                || (mass(value, ANATASE) != TITANIA && mass(value, RUTILE) != TITANIA)
                || value.totalMicrograms() != SUBSTRATE + FINGERS + TITANIA) {
            throw new IllegalArgumentException("Expected a patterned photo array");
        }
        return value;
    }

    public static boolean isMask(ItemStack stack) {
        try { maskLedger(stack); return true; }
        catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) { return false; }
    }

    public static boolean isArray(ItemStack stack) {
        try { arrayLedger(stack); return true; }
        catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) { return false; }
    }

    // Reference lots are used only for profile registration and the creative catalogue.
    private static MaterialLedger reference(MaterialIdentity identity, long micrograms) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, micrograms), micrograms);
    }

    private static MaterialLedger maskReference() {
        return reference(QUARTZ, WINDOW).plus(reference(COPPER, FRAME));
    }

    private static MaterialLedger arrayReference() {
        return reference(SILICON, SUBSTRATE).plus(reference(ANATASE, TITANIA)).plus(reference(COPPER, FINGERS));
    }

    public static ItemStack exampleMask() { return workpiece(PrecisionContent.CONTACT_MASK.get(), MASK, maskReference()); }
    public static ItemStack exampleArray() { return workpiece(PrecisionContent.PHOTO_ARRAY.get(), ARRAY, arrayReference()); }
}
