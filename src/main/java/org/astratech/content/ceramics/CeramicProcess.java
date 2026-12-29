package org.astratech.content.ceramics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.geology.NaturalFeedstockProcessing;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.material.*;

/** Closed wet classification and ceramic heats. A plan never mutates a stack or replaces an assay. */
public final class CeramicProcess {
    public static final long KG = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;
    public static final long WASH_WATER = 1_000 * KG;
    public static final long MAX_CHARGE = 1_200 * KG;
    public static final MaterialIdentity GREEN = mixture("green_mullite_body");
    public static final MaterialIdentity DRY = mixture("dry_mullite_body");
    public static final MaterialIdentity TAILINGS = mixture("ceramic_wash_tailings");
    private static final Set<String> LOW_HEAT = Set.of("kaolinite", "gibbsite", "boehmite", "diaspore",
            "goethite", "lepidocrocite", "smithsonite", "cerussite", "hydrozincite",
            "gypsum", "gypsum_hemihydrate", "trona", "nahcolite", "natron", "borax", "kernite",
            "magnesite", "dolomite", "brucite", "rhodochrosite", "spherocobaltite", "chalcanthite");
    private static final Set<String> HIGH_HEAT = Set.of("metakaolin", "kyanite", "andalusite", "sillimanite");
    public enum Mode {
        WASH(false), MIX(false), CALCINE(true), DRY_BODY(true), FIRE_BRICKS(true),
        PORCELAIN_BLEND(false), PORCELAIN_FORM(false), PORCELAIN_DRY(true), PORCELAIN_FIRE(true), ALUMINIUM_BATH_BLEND(false);
        public final boolean heated;
        Mode(boolean heated) { this.heated = heated; }
        public Mode next() { return switch (this) {
            case WASH -> MIX; case MIX -> PORCELAIN_BLEND;
            case PORCELAIN_BLEND -> PORCELAIN_FORM; case PORCELAIN_FORM -> ALUMINIUM_BATH_BLEND; case ALUMINIUM_BATH_BLEND -> WASH;
            case CALCINE -> DRY_BODY; case DRY_BODY -> FIRE_BRICKS; case FIRE_BRICKS -> PORCELAIN_DRY;
            case PORCELAIN_DRY -> PORCELAIN_FIRE; case PORCELAIN_FIRE -> CALCINE;
        }; }
    }
    public record Plan(Mode mode, int ticks, int celsius, List<Integer> counts, List<ItemStack> products,
                       MaterialProcessDefinition definition, CompoundTag snapshot) {
        public Plan {
            counts = List.copyOf(counts);
            products = products.stream().map(ItemStack::copy).toList();
            snapshot = snapshot.copy();
        }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
        @Override public CompoundTag snapshot() { return snapshot.copy(); }
        public String stage(int progress) {
            if (mode == Mode.WASH) return progress < 80 ? "blunge" : progress < 180 ? "classify"
                    : progress < 280 ? "settle" : "dewater";
            if (!mode.heated) return progress < 80 ? "dose" : "press";
            return progress < 80 ? "warm" : progress < ticks - 120 ? "fire" : "cool";
        }
    }
    private CeramicProcess() { }
    private static MaterialIdentity mixture(String path) {
        return MaterialDefinitions.identity(path, MaterialKind.MIXTURE, "ceramic_body");
    }
    public static void register() {
        MaterialDefinitions.registerMixture(GREEN);
        MaterialDefinitions.registerMixture(DRY);
        MaterialDefinitions.registerMixture(TAILINGS);
        MaterialProfiles.registerItem("astratech:mullite_bricks", solidReference().elementalComposition());
        MaterialProfiles.registerItem("astratech:mullite_firebrick", brickReference().elementalComposition());
    }
    public static MaterialLedger solidReference() {
        return brickReference().times(4);
    }
    public static MaterialLedger brickReference() {
        return MineralDeposits.amount("mullite", 426 * KG).plus(MineralDeposits.amount("silicon_dioxide", 201 * KG));
    }
    public static MaterialLedger water(long amount) { return MineralDeposits.amount("water", amount); }
    public static MaterialLedger flue() { return MineralDeposits.amount("carbon_dioxide", 1_386 * KG); }
    public static MaterialLedger air() { return MineralDeposits.amount("oxygen", 1_008 * KG); }
    public static MaterialLedger ash() { return MineralDeposits.amount("silicon_dioxide", 30 * KG); }
    public static boolean fuel(ItemStack stack) {
        return stack.is(Items.CHARCOAL) && stack.getCount() <= stack.getMaxStackSize()
                && MaterialProfiles.isUnmodifiedFeed(stack)
                && MaterialProfiles.refiningLot(stack).map(lot -> lot.constituents().plus(air()).elementalComposition()
                        .equals(flue().plus(ash()).elementalComposition())).orElse(false);
    }
    public static MaterialLedger packet(ItemStack stack) {
        if (stack == null || stack.getCount() != 1) return MaterialLedger.EMPTY;
        var actual = ImpurityMaterials.contents(stack).orElse(MaterialLedger.EMPTY);
        return !actual.equals(MaterialLedger.EMPTY) && ItemStack.matches(stack, ImpurityMaterials.create(actual))
                ? actual : MaterialLedger.EMPTY;
    }
    public static boolean accepts(Mode mode, int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return false;
        if (slot == 2 && mode.heated) return fuel(stack);
        var value = packet(stack);
        if (value.equals(MaterialLedger.EMPTY)) return false;
        return switch (mode) {
            case WASH -> slot == 0 ? natural(value) : slot == 1 && pure(value, "water", WASH_WATER);
            case MIX -> slot == 0 ? pure(value, "mullite", 426 * KG)
                    : slot == 1 ? pure(value, "silicon_dioxide", 201 * KG)
                    : slot == 2 && pure(value, "water", 18 * KG);
            case CALCINE -> slot == 0 && thermalFeed(stack);
            case DRY_BODY -> slot == 0 && body(value, GREEN) != null;
            case FIRE_BRICKS -> slot == 0 && body(value, DRY) != null;
            case ALUMINIUM_BATH_BLEND -> org.astratech.content.aluminium.AluminiumProcess.acceptsBathBlend(slot, stack);
            default -> PorcelainProcess.accepts(mode, slot, stack);
        };
    }
    private static boolean pure(MaterialLedger value, String phase, long minimum) {
        return value.totalMicrograms() >= minimum && !value.amountsMicrograms().isEmpty()
                && value.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(MineralDeposits.phase(phase)));
    }
    private static boolean natural(MaterialLedger value) {
        return washFeed(value) != null;
    }
    private static MaterialLedger washFeed(MaterialLedger value) {
        if (NaturalFeedstockProcessing.feedstocks().stream().anyMatch(source -> value.equals(source.contents()))) return value;
        if (value.amountsMicrograms().size() != 1) return null;
        var root = value.amountsMicrograms().keySet().iterator().next();
        if (!root.identity().equals(TAILINGS) || value.totalMicrograms() != root.basisMicrograms()) return null;
        var actual = root.constituents();
        if (actual.amountsMicrograms().keySet().stream().anyMatch(lot -> !Set.of("kaolinite", "silicon_dioxide",
                "calcium_carbonate", "iron_oxide", "orthoclase", "water").contains(lot.identity().materialId().getPath()))) return null;
        return actual;
    }
    private static boolean thermalFeed(ItemStack stack) {
        if (pure(packet(stack), "calcium_carbonate", org.astratech.content.chemistry.CalciteLimeReaction.MICROGRAMS_PER_MOLE)) return true;
        return MineralProcesses.options(stack).stream().anyMatch(route -> (LOW_HEAT.contains(route.feed())
                || HIGH_HEAT.contains(route.feed())) && route.reagent().isEmpty()
                && Set.of("calcine", "dehydrate", "sinter").contains(route.method()));
    }
    public static Plan prepare(Mode mode, List<ItemStack> inputs) {
        if (mode == null || inputs == null || inputs.size() != 3 || inputs.stream().anyMatch(java.util.Objects::isNull)) return null;
        try { return switch (mode) {
            case WASH -> wash(inputs);
            case MIX -> mix(inputs);
            case CALCINE -> calcine(inputs);
            case DRY_BODY -> dry(inputs);
            case FIRE_BRICKS -> fire(inputs);
            case ALUMINIUM_BATH_BLEND -> aluminiumBath(inputs);
            default -> PorcelainProcess.prepare(mode, inputs);
        }; } catch (IllegalArgumentException | ArithmeticException incompatible) { return null; }
    }
    private static Plan wash(List<ItemStack> inputs) {
        if (!inputs.get(2).isEmpty()) return null;
        var feed = washFeed(packet(inputs.get(0)));
        var liquid = packet(inputs.get(1));
        if (feed == null || !pure(liquid, "water", WASH_WATER)) return null;
        List<ItemStack> products = new ArrayList<>();
        MaterialLedger rejects = MaterialLedger.EMPTY;
        for (var term : feed.amountsMicrograms().entrySet()) {
            String phase = term.getKey().identity().materialId().getPath();
            // Recovery is a gameplay assay contract. Every unrecovered grain remains in the rejects.
            int percent = switch (phase) { case "kaolinite" -> 85; case "silicon_dioxide" -> 95;
                case "calcium_carbonate", "orthoclase" -> 90; case "water" -> 100; default -> 0; };
            var original = MaterialLedger.of(term.getKey(), term.getValue());
            long recovered = term.getValue() / 100 * percent;
            var split = original.partition(recovered);
            add(products, split.portion());
            rejects = rejects.plus(split.remainder());
        }
        if (products.isEmpty()) return null;
        if (!rejects.equals(MaterialLedger.EMPTY)) add(products, enclose(TAILINGS, rejects));
        // Closed settling and dewatering return the original wash-water lot and carrier unchanged.
        products.add(inputs.get(1).copy());
        return plan(Mode.WASH, 320, 20, inputs, List.of(1, 1, 0), products);
    }
    private static Plan aluminiumBath(List<ItemStack> inputs) {
        if (!inputs.get(2).isEmpty()) return null;
        var blend = org.astratech.content.aluminium.AluminiumProcess.createBath(inputs.get(0), inputs.get(1));
        return blend == null ? null : plan(Mode.ALUMINIUM_BATH_BLEND, 240, 20, inputs, List.of(1, 1, 0), blend.products());
    }
    private static Plan mix(List<ItemStack> inputs) {
        var mullite = packet(inputs.get(0)); var quartz = packet(inputs.get(1)); var liquid = packet(inputs.get(2));
        if (!pure(mullite, "mullite", 426 * KG) || !pure(quartz, "silicon_dioxide", 201 * KG)
                || !pure(liquid, "water", 18 * KG)) return null;
        var first = mullite.partition(426 * KG); var second = quartz.partition(201 * KG); var wet = liquid.partition(18 * KG);
        var solids = first.portion().plus(second.portion());
        // The block has a fixed BOM. An incompatible sampled vector is left untouched.
        if (!solids.elementalComposition().equals(brickReference().elementalComposition())) return null;
        var contents = solids.plus(wet.portion());
        List<ItemStack> products = new ArrayList<>();
        add(products, enclose(GREEN, contents));
        add(products, first.remainder()); add(products, second.remainder()); add(products, wet.remainder());
        return plan(Mode.MIX, 240, 20, inputs, List.of(1, 1, 1), products);
    }
    private static Plan calcine(List<ItemStack> inputs) {
        if (!inputs.get(1).isEmpty()) return null;
        var source = packet(inputs.get(0));
        if (!thermalFeed(inputs.get(0))) return null;
        var split = source.partition(Math.min(MAX_CHARGE, source.totalMicrograms()));
        var hot = ImpurityMaterials.create(split.portion());
        if (pure(split.portion(), "calcium_carbonate", org.astratech.content.chemistry.CalciteLimeReaction.MICROGRAMS_PER_MOLE)) {
            long mole = org.astratech.content.chemistry.CalciteLimeReaction.MICROGRAMS_PER_MOLE;
            var charge = split.portion().partition(split.portion().totalMicrograms() / mole * mole);
            var reaction = org.astratech.content.chemistry.CalciteLimeReaction.batch(charge.portion());
            var products = new ArrayList<ItemStack>();
            reaction.products().forEach(ledger -> add(products, ledger));
            add(products, charge.remainder()); add(products, split.remainder());
            return plan(Mode.CALCINE, 520, 900, inputs, List.of(1, 0, 0), products);
        }
        var options = MineralProcesses.options(hot);
        for (int index = 0; index < options.size(); index++) {
            var route = options.get(index);
            if ((!LOW_HEAT.contains(route.feed()) && !HIGH_HEAT.contains(route.feed())) || !route.reagent().isEmpty()
                    || !Set.of("calcine", "dehydrate", "sinter").contains(route.method())) continue;
            var reaction = MineralProcesses.react(hot, ItemStack.EMPTY, index);
            if (reaction == null) continue;
            List<ItemStack> products = new ArrayList<>(reaction.products());
            add(products, split.remainder());
            return plan(Mode.CALCINE, route.ticks() + 200, HIGH_HEAT.contains(route.feed()) ? 1_400 : 900,
                    inputs, List.of(1, 0, 0), products);
        }
        return null;
    }
    private static MaterialLedger body(MaterialLedger value, MaterialIdentity identity) {
        if (value.amountsMicrograms().size() != 1) return null;
        var root = value.amountsMicrograms().keySet().iterator().next();
        if (!root.identity().equals(identity) || value.totalMicrograms() != root.basisMicrograms()) return null;
        var actual = root.constituents();
        var solids = MaterialLedger.EMPTY; var water = MaterialLedger.EMPTY;
        for (var entry : actual.amountsMicrograms().entrySet()) {
            var id = entry.getKey().identity();
            if (id.equals(MaterialCatalog.WATER)) water = water.plus(MaterialLedger.of(entry.getKey(), entry.getValue()));
            else if (id.equals(MineralDeposits.phase("mullite")) || id.equals(MaterialCatalog.SILICON_DIOXIDE))
                solids = solids.plus(MaterialLedger.of(entry.getKey(), entry.getValue()));
            else return null;
        }
        if (mass(solids, "mullite") != 426 * KG || mass(solids, "silicon_dioxide") != 201 * KG
                || !solids.elementalComposition().equals(brickReference().elementalComposition())
                || water.totalMicrograms() != (identity.equals(GREEN) ? 18 * KG : 0)) return null;
        return actual;
    }
    private static long mass(MaterialLedger ledger, String phase) {
        return ledger.amountsMicrograms().entrySet().stream().filter(e -> e.getKey().identity().equals(MineralDeposits.phase(phase)))
                .mapToLong(Map.Entry::getValue).sum();
    }
    private static Plan dry(List<ItemStack> inputs) {
        if (!inputs.get(1).isEmpty()) return null;
        var actual = body(packet(inputs.get(0)), GREEN);
        if (actual == null) return null;
        var solids = new LinkedHashMap<MaterialLot, Long>(); var water = new LinkedHashMap<MaterialLot, Long>();
        actual.amountsMicrograms().forEach((lot, amount) -> (lot.identity().equals(MaterialCatalog.WATER) ? water : solids).put(lot, amount));
        return plan(Mode.DRY_BODY, 400, 180, inputs, List.of(1, 0, 0),
                List.of(ImpurityMaterials.create(enclose(DRY, MaterialLedger.of(solids))), ImpurityMaterials.create(MaterialLedger.of(water))));
    }
    private static Plan fire(List<ItemStack> inputs) {
        if (!inputs.get(1).isEmpty() || body(packet(inputs.get(0)), DRY) == null) return null;
        return plan(Mode.FIRE_BRICKS, 800, 1_400, inputs, List.of(1, 0, 0),
                List.of(new ItemStack(CeramicsContent.FIREBRICK.get())));
    }
    static Plan plan(Mode mode, int ticks, int celsius, List<ItemStack> inputs, List<Integer> counts, List<ItemStack> products) {
        var input = MaterialLedger.EMPTY; var snapshot = new CompoundTag();
        for (int slot = 0; slot < 3; slot++) {
            if (counts.get(slot) > 0) {
                input = input.plus(packet(inputs.get(slot)));
                snapshot.put("Input" + slot, inputs.get(slot).save(new CompoundTag()));
            }
        }
        var ledgers = products.stream().map(stack -> stack.is(CeramicsContent.FIREBRICK.get())
                ? brickReference().times(stack.getCount()) : stack.is(CeramicsContent.PORCELAIN_INSULATOR.get())
                ? PorcelainProcess.firedReference().times(stack.getCount()) : packet(stack)).toList();
        if (ledgers.stream().anyMatch(MaterialLedger.EMPTY::equals)) throw new IllegalArgumentException("Unknown ceramic product");
        var definition = new MaterialProcessDefinition(CeramicsContent.id("ceramics/" + mode.name().toLowerCase(java.util.Locale.ROOT)),
                input, ledgers, MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, ticks - 1);
        return new Plan(mode, ticks, celsius, counts, products, definition, snapshot);
    }
    private static MaterialLedger enclose(MaterialIdentity id, MaterialLedger contents) {
        return MaterialLedger.of(MaterialLot.mixture(id, contents), contents.totalMicrograms());
    }
    private static void add(List<ItemStack> products, MaterialLedger ledger) {
        if (!ledger.equals(MaterialLedger.EMPTY)) products.add(ImpurityMaterials.create(ledger));
    }
}
