package org.astratech.content.batteries;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.StandardMaterials;

import static org.astratech.content.batteries.LeadAcidMaterials.*;

/** Pasted plates, recovered drying water and a flooded cell with separately retained physical parts. */
public final class LeadAcidManufacturing {
    private LeadAcidManufacturing() { }

    public static boolean handles(EngineeringComponentProcess.Mode mode) {
        return mode != null && mode.name().startsWith("LEAD_")
                || mode == EngineeringComponentProcess.Mode.BATTERY_GLASS_FUSE
                || mode == EngineeringComponentProcess.Mode.SILICA_FIBER_DRAW
                || mode == EngineeringComponentProcess.Mode.SILICA_SEPARATOR_FORM
                || mode == EngineeringComponentProcess.Mode.BATTERY_VESSEL_FORM;
    }

    public static boolean accepts(EngineeringComponentProcess.Mode mode, int slot, ItemStack stack) {
        try {
            if (!handles(mode) || slot < 0 || slot > 2) return false;
            var value = readUnit(stack);
            return switch (mode) {
                case LEAD_GRID_CAST -> slot == 0 && pure(value, LEAD, 1);
                case BATTERY_GLASS_FUSE -> slot == 0 && pure(value, MaterialCatalog.QUARTZ, SEPARATOR_MASS + VESSEL_MASS);
                case SILICA_FIBER_DRAW -> slot == 0 && validShapeAtLeast(value, GLASS_PREFORM, MaterialCatalog.QUARTZ, SEPARATOR_MASS);
                case SILICA_SEPARATOR_FORM -> slot == 0 && validShape(value, SILICA_FIBER, MaterialCatalog.QUARTZ, SEPARATOR_MASS);
                case BATTERY_VESSEL_FORM -> slot == 0 && validShapeAtLeast(value, GLASS_PREFORM, MaterialCatalog.QUARTZ, VESSEL_MASS);
                case LEAD_PASTE_MIX -> slot == 0 ? pure(value, LEAD_OXIDE, OXIDE_MASS)
                        : slot == 1 ? pure(value, SULFURIC_ACID, PASTE_ACID_MASS)
                        : pure(value, WATER, PASTE_WATER_MASS);
                case LEAD_PLATE_PASTE -> slot == 0 ? validPaste(value) : validShape(value, GRID, LEAD, GRID_MASS);
                case LEAD_PLATE_CURE -> slot == 0 && validWetPlates(value);
                case LEAD_PLATE_DRY -> slot == 0 && validCuredWetPlates(value);
                case LEAD_CELL_FILL -> slot == 0 ? validCuredPlates(value)
                        : slot == 1 ? pure(value, SULFURIC_ACID, FILL_ACID_MASS)
                        : pure(value, WATER, FILL_WATER_MASS);
                case LEAD_CELL_ASSEMBLE -> slot == 0 ? validFilledPlates(value)
                        : slot == 1 ? validShape(value, SEPARATOR, MaterialCatalog.QUARTZ, SEPARATOR_MASS)
                        : validShape(value, VESSEL, MaterialCatalog.QUARTZ, VESSEL_MASS);
                default -> false;
            };
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static EngineeringComponentProcess.Plan prepare(EngineeringComponentProcess.Mode mode,
            ItemStack feed, ItemStack second, ItemStack third) {
        try {
            if (!handles(mode)) return null;
            var stacks = List.of(feed, second, third);
            for (int slot = 0; slot < stacks.size(); slot++) {
                if (!stacks.get(slot).isEmpty() && !accepts(mode, slot, stacks.get(slot))) return null;
            }
            var uses = new ArrayList<EngineeringComponentProcess.Use>();
            var products = new ArrayList<ItemStack>();
            switch (mode) {
                case LEAD_GRID_CAST, BATTERY_GLASS_FUSE -> {
                    if (!second.isEmpty() || !third.isEmpty()) return null;
                    long mass = mode == EngineeringComponentProcess.Mode.LEAD_GRID_CAST ? GRID_MASS
                            : SEPARATOR_MASS + VESSEL_MASS;
                    var identity = mode == EngineeringComponentProcess.Mode.LEAD_GRID_CAST ? GRID
                            : GLASS_PREFORM;
                    var actual = take(stacks, 0, mass, uses, products);
                    add(products, enclosed(identity, actual));
                }
                case SILICA_FIBER_DRAW, BATTERY_VESSEL_FORM -> {
                    if (!second.isEmpty() || !third.isEmpty()) return null;
                    var preform = unwrap(use(stacks, 0, uses), GLASS_PREFORM);
                    long mass = mode == EngineeringComponentProcess.Mode.SILICA_FIBER_DRAW ? SEPARATOR_MASS : VESSEL_MASS;
                    var cut = preform.partition(mass);
                    add(products, enclosed(mode == EngineeringComponentProcess.Mode.SILICA_FIBER_DRAW ? SILICA_FIBER : VESSEL, cut.portion()));
                    if (!cut.remainder().amountsMicrograms().isEmpty()) add(products, enclosed(GLASS_PREFORM, cut.remainder()));
                }
                case SILICA_SEPARATOR_FORM -> {
                    if (!second.isEmpty() || !third.isEmpty()) return null;
                    var fiber = unwrap(use(stacks, 0, uses), SILICA_FIBER);
                    add(products, enclosed(SEPARATOR, fiber));
                }
                case LEAD_PASTE_MIX -> {
                    var oxide = takeCompound(stacks, 0, LEAD_OXIDE, OXIDE_MASS, uses, products);
                    var acid = takeCompound(stacks, 1, SULFURIC_ACID, PASTE_ACID_MASS, uses, products);
                    var water = take(stacks, 2, PASTE_WATER_MASS, uses, products);
                    requireFormula(oxide, LEAD_OXIDE, OXIDE_MASS);
                    requireFormula(acid, SULFURIC_ACID, PASTE_ACID_MASS);
                    add(products, enclosed(WET_PASTE, oxide.plus(acid).plus(water)));
                }
                case LEAD_PLATE_PASTE -> {
                    var paste = use(stacks, 0, uses);
                    var gridA = use(stacks, 1, uses);
                    var gridB = use(stacks, 2, uses);
                    add(products, enclosed(WET_PLATES, paste.plus(gridA).plus(gridB)));
                }
                case LEAD_PLATE_CURE -> {
                    if (!second.isEmpty() || !third.isEmpty()) return null;
                    var plates = unwrap(use(stacks, 0, uses), WET_PLATES);
                    var wetPaste = unwrap(select(plates, WET_PASTE), WET_PASTE);
                    requireFormula(select(wetPaste, LEAD_OXIDE), LEAD_OXIDE, OXIDE_MASS);
                    requireFormula(select(wetPaste, SULFURIC_ACID), SULFURIC_ACID, PASTE_ACID_MASS);
                    var oxideCut = partitionCompound(select(wetPaste, LEAD_OXIDE), LEAD_OXIDE, OXIDE_MASS / 2);
                    requireFormula(oxideCut.portion(), LEAD_OXIDE, OXIDE_MASS / 2);
                    add(products, enclosed(CURED_WET_PLATES, select(plates, GRID)
                            .plus(amount(TRIBASIC_LEAD_SULFATE, TRIBASIC_MASS / 2))
                            .plus(oxideCut.remainder()).plus(select(wetPaste, WATER))));
                }
                case LEAD_PLATE_DRY -> {
                    if (!second.isEmpty() || !third.isEmpty()) return null;
                    var plates = unwrap(use(stacks, 0, uses), CURED_WET_PLATES);
                    var recoveredWater = select(plates, WATER);
                    add(products, enclosed(CURED_PLATES, select(plates, GRID)
                            .plus(select(plates, TRIBASIC_LEAD_SULFATE)).plus(select(plates, LEAD_OXIDE))));
                    add(products, recoveredWater);
                }
                case LEAD_CELL_FILL -> {
                    var cured = unwrap(use(stacks, 0, uses), CURED_PLATES);
                    var acid = takeCompound(stacks, 1, SULFURIC_ACID, FILL_ACID_MASS, uses, products);
                    var water = take(stacks, 2, FILL_WATER_MASS, uses, products);
                    var acidCut = partitionCompound(acid, SULFURIC_ACID, 343 * G);
                    requireFormula(acidCut.portion(), SULFURIC_ACID, 343 * G);
                    var sulfate = amount(LEAD_SULFATE, ELECTRODE_SULFATE_MASS);
                    var immersed = select(cured, GRID).plus(enclosed(NEGATIVE_PLATE, sulfate))
                            .plus(enclosed(POSITIVE_PLATE, sulfate)).plus(acidCut.remainder()).plus(water).plus(amount(WATER, 72 * G));
                    add(products, enclosed(FILLED_PLATES, immersed));
                }
                case LEAD_CELL_ASSEMBLE -> {
                    var plates = use(stacks, 0, uses);
                    var separator = use(stacks, 1, uses);
                    var vessel = use(stacks, 2, uses);
                    add(products, enclosed(CELL, plates.plus(separator).plus(vessel)));
                }
                default -> { return null; }
            }
            if (products.stream().anyMatch(product -> !isProduct(product))) return null;
            var input = MaterialLedger.EMPTY;
            for (var use : uses) input = input.plus(use.ledger());
            var definition = new MaterialProcessDefinition(ResourceLocation.fromNamespaceAndPath("astratech",
                    "component_" + mode.name().toLowerCase(java.util.Locale.ROOT)), input,
                    products.stream().map(MaterialStackPacking::readCanonicalStack).toList(),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, mode.ticks);
            var snapshot = new CompoundTag();
            snapshot.putString("Mode", mode.name());
            snapshot.putInt("ProgramCelsius", mode.programCelsius);
            for (var use : uses) snapshot.put("Input" + use.slot(), stacks.get(use.slot()).save(new CompoundTag()));
            return new EngineeringComponentProcess.Plan(definition, uses, products, snapshot);
        } catch (IllegalArgumentException | ArithmeticException invalid) { return null; }
    }

    /** Installation preserves the electrode, water and fixed-part ledgers from the completed cell. */
    public static Installation install(ItemStack stack) {
        try {
            var outer = readUnit(stack);
            if (outer.totalMicrograms() != CELL_MASS) return null;
            var cell = unwrap(outer, CELL);
            var plates = select(cell, FILLED_PLATES);
            var separator = select(cell, SEPARATOR);
            var vessel = select(cell, VESSEL);
            if (!cell.equals(plates.plus(separator).plus(vessel)) || !validFilledPlates(plates)
                    || !validShape(separator, SEPARATOR, MaterialCatalog.QUARTZ, SEPARATOR_MASS)
                    || !validShape(vessel, VESSEL, MaterialCatalog.QUARTZ, VESSEL_MASS)) return null;
            var actual = unwrap(plates, FILLED_PLATES);
            var negative = unwrap(select(actual, NEGATIVE_PLATE), NEGATIVE_PLATE);
            var positive = unwrap(select(actual, POSITIVE_PLATE), POSITIVE_PLATE);
            var electrolyte = select(actual, WATER).plus(select(actual, SULFURIC_ACID));
            var fixed = select(actual, GRID).plus(separator).plus(vessel);
            var state = LeadAcidChargeState.discharged(negative, positive, electrolyte);
            MaterialProcessAudit.requireConserved(outer, List.of(negative, positive, electrolyte, fixed),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            return new Installation(state, fixed);
        } catch (IllegalArgumentException | ArithmeticException invalid) { return null; }
    }

    public static boolean validFixed(MaterialLedger fixed) {
        try {
            var grids = select(fixed, GRID);
            var separator = select(fixed, SEPARATOR);
            var vessel = select(fixed, VESSEL);
            return fixed.totalMicrograms() == FIXED_MASS && fixed.equals(grids.plus(separator).plus(vessel))
                    && validGrids(grids) && validShape(separator, SEPARATOR, MaterialCatalog.QUARTZ, SEPARATOR_MASS)
                    && validShape(vessel, VESSEL, MaterialCatalog.QUARTZ, VESSEL_MASS);
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static void hint(ItemStack stack, List<net.minecraft.network.chat.Component> lines) {
        try {
            if (!ImpurityMaterials.isImpurity(stack.getItem())) return;
            var ledger = readUnit(stack);
            if (ledger.amountsMicrograms().size() != 1) return;
            var identity = ledger.amountsMicrograms().keySet().iterator().next().identity();
            if (!identity.grade().equals("battery_form")) return;
            lines.add(net.minecraft.network.chat.Component.translatable("tooltip.astratech.battery.form."
                    + identity.materialId().getPath()));
        } catch (IllegalArgumentException | ArithmeticException invalid) { /* Keep rejected input unchanged. */ }
    }

    public static boolean isProduct(ItemStack stack) {
        try {
            var value = readUnit(stack);
            return validShape(value, GRID, LEAD, GRID_MASS)
                    || validShapeAtLeast(value, GLASS_PREFORM, MaterialCatalog.QUARTZ, 1)
                    || validShape(value, SILICA_FIBER, MaterialCatalog.QUARTZ, SEPARATOR_MASS)
                    || validShape(value, SEPARATOR, MaterialCatalog.QUARTZ, SEPARATOR_MASS)
                    || validShape(value, VESSEL, MaterialCatalog.QUARTZ, VESSEL_MASS)
                    || validPaste(value) || validWetPlates(value) || validCuredWetPlates(value) || validCuredPlates(value) || validFilledPlates(value)
                    || install(stack) != null || pure(value, LEAD, 1) || pure(value, LEAD_OXIDE, 1)
                    || pure(value, SULFURIC_ACID, 1) || pure(value, WATER, 1)
                    || pure(value, MaterialCatalog.QUARTZ, 1);
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static MaterialLedger readUnit(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() < 1 || stack.getCount() > stack.getMaxStackSize())
            throw new IllegalArgumentException("Invalid process input count");
        if (StandardMaterials.isStandardItem(stack.getItem()) && StandardMaterials.identity(stack).filter(LEAD::equals).isPresent())
            return MaterialStackPacking.readCanonicalStack(stack);
        if (stack.getCount() != 1) throw new IllegalArgumentException("Expected one process batch");
        var actual = ImpurityMaterials.contents(stack).orElseThrow(() -> new IllegalArgumentException("Expected a canonical process batch"));
        if (actual.amountsMicrograms().isEmpty() || !ItemStack.matches(stack, ImpurityMaterials.create(actual)))
            throw new IllegalArgumentException("Noncanonical process batch");
        return actual;
    }

    private static MaterialLedger use(List<ItemStack> stacks, int slot, List<EngineeringComponentProcess.Use> uses) {
        var actual = readUnit(stacks.get(slot));
        uses.add(new EngineeringComponentProcess.Use(slot, stacks.get(slot).getCount(), actual));
        return actual;
    }

    private static MaterialLedger take(List<ItemStack> stacks, int slot, long mass,
            List<EngineeringComponentProcess.Use> uses, List<ItemStack> products) {
        var split = use(stacks, slot, uses).partition(mass);
        add(products, split.remainder());
        return split.portion();
    }

    /** Keeps an exact proportional cut or takes whole chemical slices from the actual source lots. */
    private static MaterialLedger.Partition partitionCompound(MaterialLedger source, MaterialIdentity identity, long mass) {
        if (!pure(source, identity, mass)) throw new IllegalArgumentException("Insufficient actual reaction feed");
        try {
            var split = source.partition(mass);
            if (matchesFormula(split.portion(), identity, mass)) return split;
        } catch (IllegalArgumentException unsupportedProportion) {
            // A complementary cut can still exist at whole chemical formula slices.
        }
        long common = 0;
        for (long element : amount(identity, mass).elementalComposition().elements().values()) {
            long next = element;
            while (next != 0) { long remainder = common % next; common = next; next = remainder; }
        }
        if (common <= 0) throw new IllegalArgumentException("Missing reaction formula vector");
        long quantum = mass / common;
        long missing = mass;
        var portion = MaterialLedger.EMPTY;
        var remainder = MaterialLedger.EMPTY;
        for (var entry : source.amountsMicrograms().entrySet()) {
            var actual = MaterialLedger.of(entry.getKey(), entry.getValue());
            long wanted = Math.min(missing, entry.getValue() / quantum * quantum);
            var split = actual.partition(wanted);
            if (wanted > 0) requireFormula(split.portion(), identity, wanted);
            portion = portion.plus(split.portion());
            remainder = remainder.plus(split.remainder());
            missing -= wanted;
        }
        if (missing != 0) throw new IllegalArgumentException("Actual lots cannot supply a complete formula dose");
        requireFormula(portion, identity, mass);
        MaterialProcessAudit.requireConserved(source, List.of(portion, remainder), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        return new MaterialLedger.Partition(portion, remainder);
    }

    private static MaterialLedger takeCompound(List<ItemStack> stacks, int slot, MaterialIdentity identity, long mass,
            List<EngineeringComponentProcess.Use> uses, List<ItemStack> products) {
        var split = partitionCompound(use(stacks, slot, uses), identity, mass);
        add(products, split.remainder());
        return split.portion();
    }

    private static boolean matchesFormula(MaterialLedger value, MaterialIdentity identity, long mass) {
        return value.elementalComposition().equals(amount(identity, mass).elementalComposition());
    }

    private static void add(List<ItemStack> products, MaterialLedger actual) {
        if (!actual.amountsMicrograms().isEmpty()) products.add(ImpurityMaterials.create(actual));
    }

    public static MaterialLedger select(MaterialLedger ledger, MaterialIdentity identity) {
        var selected = MaterialLedger.EMPTY;
        for (var entry : ledger.amountsMicrograms().entrySet()) if (entry.getKey().identity().equals(identity))
            selected = selected.plus(MaterialLedger.of(entry.getKey(), entry.getValue()));
        return selected;
    }

    public static MaterialLedger unwrap(MaterialLedger ledger, MaterialIdentity identity) {
        if (ledger.amountsMicrograms().isEmpty()) throw new IllegalArgumentException("Missing process form");
        var actual = MaterialLedger.EMPTY;
        for (var entry : ledger.amountsMicrograms().entrySet()) {
            MaterialLot lot = entry.getKey();
            if (!lot.identity().equals(identity)) throw new IllegalArgumentException("Incorrect process form");
            long basis = lot.basisMicrograms();
            if (entry.getValue() % basis == 0) actual = actual.plus(lot.constituents().times(entry.getValue() / basis));
            else if (basis % entry.getValue() == 0) actual = actual.plus(lot.constituents().divideExact(basis / entry.getValue()));
            else throw new IllegalArgumentException("Indivisible process form");
        }
        return actual;
    }

    private static boolean validShape(MaterialLedger value, MaterialIdentity shape, MaterialIdentity substance, long mass) {
        return value.totalMicrograms() == mass && validShapeAtLeast(value, shape, substance, mass);
    }
    private static boolean validShapeAtLeast(MaterialLedger value, MaterialIdentity shape, MaterialIdentity substance, long minimum) {
        if (value.totalMicrograms() < minimum || value.amountsMicrograms().isEmpty()
                || value.amountsMicrograms().keySet().stream().anyMatch(l -> !l.identity().equals(shape))) return false;
        return pure(unwrap(value, shape), substance, minimum);
    }
    private static boolean validPaste(MaterialLedger value) {
        if (!rooted(value, WET_PASTE) || value.totalMicrograms() != PASTE_SOLID_MASS + PASTE_WATER_MASS) return false;
        var inside = unwrap(value, WET_PASTE);
        var oxide = select(inside, LEAD_OXIDE);
        var acid = select(inside, SULFURIC_ACID);
        var water = select(inside, WATER);
        return oxide.totalMicrograms() == OXIDE_MASS && acid.totalMicrograms() == PASTE_ACID_MASS
                && water.totalMicrograms() == PASTE_WATER_MASS && inside.equals(oxide.plus(acid).plus(water));
    }
    private static boolean validWetPlates(MaterialLedger value) {
        if (!rooted(value, WET_PLATES) || value.totalMicrograms() != PASTE_SOLID_MASS + PASTE_WATER_MASS + GRID_MASS * 2) return false;
        var inside = unwrap(value, WET_PLATES);
        var paste = select(inside, WET_PASTE);
        var grids = select(inside, GRID);
        return validPaste(paste) && validGrids(grids) && inside.equals(paste.plus(grids));
    }
    private static boolean validCuredPlates(MaterialLedger value) {
        if (!rooted(value, CURED_PLATES) || value.totalMicrograms() != PASTE_SOLID_MASS + GRID_MASS * 2) return false;
        var inside = unwrap(value, CURED_PLATES);
        var solid = select(inside, TRIBASIC_LEAD_SULFATE);
        var grids = select(inside, GRID);
        var oxide = select(inside, LEAD_OXIDE);
        return validGrids(grids) && solid.totalMicrograms() == TRIBASIC_MASS / 2
                && oxide.totalMicrograms() == OXIDE_MASS / 2 && inside.equals(solid.plus(grids).plus(oxide));
    }
    private static boolean validCuredWetPlates(MaterialLedger value) {
        if (!rooted(value, CURED_WET_PLATES) || value.totalMicrograms() != PASTE_SOLID_MASS + PASTE_WATER_MASS + GRID_MASS * 2) return false;
        var inside = unwrap(value, CURED_WET_PLATES);
        var solid = select(inside, TRIBASIC_LEAD_SULFATE);
        var grids = select(inside, GRID);
        var water = select(inside, WATER);
        var oxide = select(inside, LEAD_OXIDE);
        return validGrids(grids) && solid.totalMicrograms() == TRIBASIC_MASS / 2
                && oxide.totalMicrograms() == OXIDE_MASS / 2 && water.totalMicrograms() == PASTE_WATER_MASS
                && inside.equals(solid.plus(grids).plus(oxide).plus(water));
    }
    private static boolean validFilledPlates(MaterialLedger value) {
        if (!rooted(value, FILLED_PLATES) || value.totalMicrograms() != ACTIVE_MASS + GRID_MASS * 2) return false;
        var inside = unwrap(value, FILLED_PLATES);
        var grids = select(inside, GRID);
        var negative = select(inside, NEGATIVE_PLATE);
        var positive = select(inside, POSITIVE_PLATE);
        var water = select(inside, WATER);
        var acid = select(inside, SULFURIC_ACID);
        return validGrids(grids) && validShape(negative, NEGATIVE_PLATE, LEAD_SULFATE, ELECTRODE_SULFATE_MASS)
                && validShape(positive, POSITIVE_PLATE, LEAD_SULFATE, ELECTRODE_SULFATE_MASS)
                && water.totalMicrograms() == DISCHARGED_WATER_MASS
                && acid.totalMicrograms() == RESERVE_ACID_MASS
                && matchesFormula(acid, SULFURIC_ACID, RESERVE_ACID_MASS)
                && inside.equals(grids.plus(negative).plus(positive).plus(water).plus(acid));
    }
    private static boolean validGrids(MaterialLedger grids) {
        return grids.totalMicrograms() == GRID_MASS * 2 && pure(unwrap(grids, GRID), LEAD, GRID_MASS * 2);
    }
    private static boolean rooted(MaterialLedger ledger, MaterialIdentity identity) {
        return !ledger.amountsMicrograms().isEmpty()
                && ledger.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity));
    }
    public static boolean pure(MaterialLedger value, MaterialIdentity identity, long minimum) {
        return value.totalMicrograms() >= minimum && !value.amountsMicrograms().isEmpty()
                && value.amountsMicrograms().keySet().stream().allMatch(l -> l.identity().equals(identity));
    }
    private static void requireFormula(MaterialLedger value, MaterialIdentity identity, long mass) {
        if (!value.elementalComposition().equals(amount(identity, mass).elementalComposition()))
            throw new IllegalArgumentException("Feed does not meet the reaction formula");
    }

    public record Installation(LeadAcidChargeState charge, MaterialLedger fixed) { }
}
