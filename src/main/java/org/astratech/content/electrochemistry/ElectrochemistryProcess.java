package org.astratech.content.electrochemistry;


import org.astratech.material.MaterialStackData;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.astratech.content.electrochemistry.brine.BrineSeparation;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/**
 * Fixed-dose chemistry and recovery plans. Water and spectator salts retain their actual constituent lots.
 * Each plan accounts for the complete supplied inputs, its separate product ports and every excess input.
 * Physical equipment, corrosion resistance, power payment and atomic output capacity remain integration gates.
 */
public final class ElectrochemistryProcess {
    public static final int MIN_CELL_TEMPERATURE_MILLIKELVIN = 353_150;
    public static final int MAX_CELL_TEMPERATURE_MILLIKELVIN = MIN_CELL_TEMPERATURE_MILLIKELVIN;
    public static final int CELL_WORK_TICKS = 100;
    public static final int CELL_FE_PER_WORK = 12;
    public static final int CELL_FE_PER_PULSE = 1_200;
    public static final int CELL_MAX_RECEIVE_FE_PER_TICK = 48;
    public static final int PROCESS_VERSION = 1;
    public static final int REACTIVE_PROCESS_VERSION = 2;

    public enum Port { PREPARED_BRINE, CELL_LIQUOR, ANODE_CHLORINE, CATHODE_HYDROGEN,
        HYDROCHLORIC_ACID_SOLUTION, CALCIUM_CHLORIDE_SOLUTION, CARBON_DIOXIDE, CARBONATED_CELL_LIQUOR,
        HALITE_FILTER_CAKE, PRECIPITATED_CALCITE, FILTERED_BRINE, DISTILLATE }
    public enum Requirement { ENGINEERED_COMPONENTS_NOT_YET_IMPLEMENTED, CORROSION_RESISTANT_VESSEL,
        SEPARATE_GAS_PATHS, CONTROLLED_IGNITION, CLOSED_ABSORBER, EXTERNAL_COOLING, COLLECTED_CARBON_DIOXIDE,
        FILTRATION, HEATED_RETORT }
    public enum Stage {
        PREPARE_BRINE("prepare_electrolysis_brine", 1, 0),
        ELECTROLYZE("diaphragm_brine_electrolysis", 100, CELL_FE_PER_PULSE),
        SYNTHESIZE_AND_ABSORB("hydrogen_chlorine_synthesis_absorption", 100, 0),
        ACID_DIGEST_CALCITE("calcite_hydrochloric_acid_digestion", 100, 0),
        ABSORB_CARBON_DIOXIDE("cell_liquor_carbon_dioxide_absorption", 100, 0),
        PRECIPITATE_CALCITE("carbonate_precipitation", 120, 480),
        CONCENTRATE_BRINE("brine_reconcentration", 200, 2400);
        private final String path;
        private final int duration;
        private final int fe;
        Stage(String path, int duration, int fe) { this.path = path; this.duration = duration; this.fe = fe; }
        int stepCost() { return fe / duration; }
        boolean recovery() { return this == PRECIPITATE_CALCITE || this == CONCENTRATE_BRINE; }
    }

    private ElectrochemistryProcess() { }

    /** 234,000 µg NaCl + 666,000 µg H2O. Both original source lots and the complete excess are retained. */
    public static Plan prepareBrine(ItemStack salt, ItemStack water) {
        if (BrineSeparation.isCrushedHalite(salt)) return BrineSeparation.prepare(salt, water);
        Dose saltDose = takePure(salt, MaterialCatalog.SODIUM_CHLORIDE, 234_000L);
        Dose waterDose = takePure(water, MaterialCatalog.WATER, 666_000L);
        MaterialLedger constituents = saltDose.consumed().plus(waterDose.consumed());
        ItemStack brine = packet(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE, constituents));
        // Wrapping constituents in a named solution changes the outer lot key, but mixing must preserve the exact inner lots.
        MaterialProcessAudit.requireConserved(constituents, List.of(solutionContents(read(brine),
                ElectrochemistryMaterials.PREPARED_BRINE)), MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        return finish(Stage.PREPARE_BRINE, List.of(salt, water), List.of(Port.PREPARED_BRINE), List.of(brine),
                List.of(saltDose.remainder(), waterDose.remainder()), 0);
    }

    /** The binary halite model uses the same complete-input conservation audit as every other plan. */
    public static Plan checkedBrineSeparation(List<ItemStack> inputs, List<ItemStack> products,
                                             List<ItemStack> remainders) {
        if (inputs.size() != 2 || products.size() != 2 || remainders.size() != 2) {
            throw new IllegalArgumentException("Halite preparation needs two feeds, two products and both remainders");
        }
        return finish(Stage.PREPARE_BRINE, inputs, List.of(Port.PREPARED_BRINE, Port.HALITE_FILTER_CAKE),
                products, remainders, 0);
    }

    /** Fixed 80°C binary wet pulse. Ideal inert contacts, no modeled wear, mist, water activity or side reactions. */
    public static Plan electrolyze(ItemStack preparedBrine, int temperatureMilliKelvin) {
        if (temperatureMilliKelvin < MIN_CELL_TEMPERATURE_MILLIKELVIN
                || temperatureMilliKelvin > MAX_CELL_TEMPERATURE_MILLIKELVIN) {
            throw new IllegalArgumentException("Outside the approved diaphragm-cell temperature point");
        }
        Dose brine = takeSolution(preparedBrine, ElectrochemistryMaterials.PREPARED_BRINE, brineContents());
        MaterialLedger actual = solutionContents(brine.consumed(), ElectrochemistryMaterials.PREPARED_BRINE);
        MaterialLedger.Partition salt = reactionSplit(only(actual, MaterialCatalog.SODIUM_CHLORIDE), MaterialCatalog.SODIUM_CHLORIDE, 117_000L);
        MaterialLedger.Partition water = reactionSplit(only(actual, MaterialCatalog.WATER), MaterialCatalog.WATER, 36_000L);
        requireReactionDose(salt.portion(), MaterialCatalog.SODIUM_CHLORIDE, 117_000L);
        requireReactionDose(water.portion(), MaterialCatalog.WATER, 36_000L);
        MaterialLedger.Partition chlorineWater = reactionSplit(water.remainder(), MaterialCatalog.WATER, WetGasBatchPackets.WATER_PER_GAS_DOSE);
        MaterialLedger.Partition hydrogenWater = reactionSplit(chlorineWater.remainder(), MaterialCatalog.WATER, WetGasBatchPackets.WATER_PER_GAS_DOSE);
        MaterialLedger liquorContents = compound(ElectrochemistryMaterials.SODIUM_HYDROXIDE, 80_000L)
                .plus(salt.remainder()).plus(hydrogenWater.remainder());
        ItemStack liquor = packet(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.CELL_LIQUOR, liquorContents));
        ItemStack chlorine = WetGasBatchPackets.create(GasBatchPackets.Species.CHLORINE,
                compound(GasBatchPackets.Species.CHLORINE.identity(), 71_000L), chlorineWater.portion());
        ItemStack hydrogen = WetGasBatchPackets.create(GasBatchPackets.Species.HYDROGEN,
                compound(GasBatchPackets.Species.HYDROGEN.identity(), 2_000L), hydrogenWater.portion());
        return finish(Stage.ELECTROLYZE, List.of(preparedBrine),
                List.of(Port.CELL_LIQUOR, Port.ANODE_CHLORINE, Port.CATHODE_HYDROGEN), List.of(liquor, chlorine, hydrogen),
                List.of(brine.remainder()), temperatureMilliKelvin);
    }

    /** Wet H2 + wet Cl2 plus the actual water deficit form aqueous HCl; no dry intermediate is released. */
    public static Plan synthesizeAndAbsorb(ItemStack hydrogen, ItemStack chlorine, ItemStack water) {
        WetDose hydrogenDose = takeWetGas(hydrogen, GasBatchPackets.Species.HYDROGEN, 2_000L);
        WetDose chlorineDose = takeWetGas(chlorine, GasBatchPackets.Species.CHLORINE, 71_000L);
        MaterialLedger carriedWater = hydrogenDose.water().plus(chlorineDose.water());
        long requiredWater = Math.subtractExact(198_000L, carriedWater.totalMicrograms());
        if (requiredWater < 0) throw new IllegalArgumentException("Wet gases exceed the approved acid solvent mass");
        Dose waterDose = takeSolvent(water, requiredWater);
        MaterialLedger actualAcid = compound(ElectrochemistryMaterials.HYDROGEN_CHLORIDE, 73_000L)
                .plus(carriedWater).plus(waterDose.consumed());
        ItemStack acid = packet(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION,
                actualAcid));
        return finish(Stage.SYNTHESIZE_AND_ABSORB, List.of(hydrogen, chlorine, water),
                List.of(Port.HYDROCHLORIC_ACID_SOLUTION), List.of(acid),
                List.of(hydrogenDose.remainder(), chlorineDose.remainder(), waterDose.remainder()), 0);
    }

    /** 271,000 µg approved acid solution + 100,000 µg CaCO3; all liquid water and the CO2 have actual outputs. */
    public static Plan acidDigestCalcite(ItemStack acid, ItemStack calcite) {
        Dose acidDose = takeSolution(acid, ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION, acidContents());
        Dose calciteDose = takePure(calcite, MaterialCatalog.CALCIUM_CARBONATE, 100_000L);
        MaterialLedger actualAcid = solutionContents(acidDose.consumed(), ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION);
        requireReactionDose(only(actualAcid, ElectrochemistryMaterials.HYDROGEN_CHLORIDE),
                ElectrochemistryMaterials.HYDROGEN_CHLORIDE, 73_000L);
        MaterialLedger liquid = compound(ElectrochemistryMaterials.CALCIUM_CHLORIDE, 111_000L)
                .plus(only(actualAcid, MaterialCatalog.WATER)).plus(compound(MaterialCatalog.WATER, 18_000L));
        ItemStack solution = packet(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION, liquid));
        ItemStack gas = GasBatchPackets.createFromMass(GasBatchPackets.Species.CARBON_DIOXIDE, 44_000L,
                GasBatchPackets.CALCITE_ACID_DIGESTION);
        return finish(Stage.ACID_DIGEST_CALCITE, List.of(acid, calcite),
                List.of(Port.CALCIUM_CHLORIDE_SOLUTION, Port.CARBON_DIOXIDE), List.of(solution, gas),
                List.of(acidDose.remainder(), calciteDose.remainder()), 0);
    }

    /** Stops at Na2CO3. An actual older lime-kiln canonical CO2 packet is also a supported CO2 feed. */
    public static Plan absorbCarbonDioxide(ItemStack liquor, ItemStack carbonDioxide) {
        Dose gasDose = carbonDioxide != null && MaterialStackData.hasCustomData(carbonDioxide)
                ? takeGas(carbonDioxide, GasBatchPackets.Species.CARBON_DIOXIDE, 44_000L)
                : takePure(carbonDioxide, MaterialCatalog.CARBON_DIOXIDE, 44_000L);
        Carbonation reaction = carbonate(liquor, gasDose.consumed());
        return finish(Stage.ABSORB_CARBON_DIOXIDE, List.of(liquor, carbonDioxide),
                List.of(Port.CARBONATED_CELL_LIQUOR), List.of(reaction.solution()),
                List.of(reaction.remainder(), gasDose.remainder()), 0);
    }

    record Carbonation(ItemStack solution, ItemStack remainder) { }

    /** The gas inlet owns its own assay. Share only the liquid reaction with the flue contactor. */
    static Carbonation carbonate(ItemStack liquor, MaterialLedger reactedGas) {
        if (reactedGas.amountsMicrograms().keySet().stream().anyMatch(lot -> !lot.identity().equals(MaterialCatalog.CARBON_DIOXIDE))) {
            throw new IllegalArgumentException("Only carbon dioxide reacts in the carbonate step");
        }
        Dose liquorDose = takeSolution(liquor, ElectrochemistryMaterials.CELL_LIQUOR, cellLiquorContents());
        MaterialLedger actualLiquor = solutionContents(liquorDose.consumed(), ElectrochemistryMaterials.CELL_LIQUOR);
        requireReactionDose(only(actualLiquor, ElectrochemistryMaterials.SODIUM_HYDROXIDE),
                ElectrochemistryMaterials.SODIUM_HYDROXIDE, 80_000L);
        requireReactionDose(reactedGas, MaterialCatalog.CARBON_DIOXIDE, 44_000L);
        MaterialLedger liquid = compound(ElectrochemistryMaterials.SODIUM_CARBONATE, 106_000L)
                .plus(only(actualLiquor, MaterialCatalog.SODIUM_CHLORIDE))
                .plus(only(actualLiquor, MaterialCatalog.WATER)).plus(compound(MaterialCatalog.WATER, 18_000L));
        ItemStack solution = packet(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR, liquid));
        return new Carbonation(solution, liquorDose.remainder());
    }

    public static MaterialLedger calciumLiquorContents() {
        return compound(ElectrochemistryMaterials.CALCIUM_CHLORIDE, 111_000L).plus(compound(MaterialCatalog.WATER, 216_000L));
    }

    public static MaterialLedger returnBrineContents() {
        return compound(MaterialCatalog.SODIUM_CHLORIDE, 234_000L).plus(compound(MaterialCatalog.WATER, 832_356L));
    }

    /** CaCl2 + Na2CO3 -> CaCO3(s) + 2 NaCl. The liquor already contains a second salt dose. */
    public static Plan precipitate(ItemStack calcium, ItemStack carbonate) {
        Dose a = takeSolution(calcium, ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION, calciumLiquorContents());
        Dose b = takeSolution(carbonate, ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR, carbonatedCellLiquorContents());
        MaterialLedger first = solutionContents(a.consumed(), ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION);
        MaterialLedger second = solutionContents(b.consumed(), ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR);
        requireReactionDose(only(first, ElectrochemistryMaterials.CALCIUM_CHLORIDE), ElectrochemistryMaterials.CALCIUM_CHLORIDE, 111_000L);
        requireReactionDose(only(second, ElectrochemistryMaterials.SODIUM_CARBONATE), ElectrochemistryMaterials.SODIUM_CARBONATE, 106_000L);
        MaterialLedger mother = only(first, MaterialCatalog.WATER).plus(only(second, MaterialCatalog.WATER))
                .plus(only(second, MaterialCatalog.SODIUM_CHLORIDE)).plus(compound(MaterialCatalog.SODIUM_CHLORIDE, 117_000L));
        return finish(Stage.PRECIPITATE_CALCITE, List.of(calcium, carbonate), List.of(Port.PRECIPITATED_CALCITE, Port.FILTERED_BRINE),
                List.of(packet(compound(MaterialCatalog.CALCIUM_CARBONATE, 100_000L)),
                        packet(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.RETURN_BRINE, mother))),
                List.of(a.remainder(), b.remainder()), 293_150);
    }

    /** The reflux unit separates only water. Its two streams retain the entire original salt and water vectors. */
    public static Plan concentrate(ItemStack filtrate) {
        Dose dose = takeSolution(filtrate, ElectrochemistryMaterials.RETURN_BRINE, returnBrineContents());
        MaterialLedger source = solutionContents(dose.consumed(), ElectrochemistryMaterials.RETURN_BRINE);
        MaterialLedger.Partition water = reactionSplit(only(source, MaterialCatalog.WATER), MaterialCatalog.WATER, 166_356L);
        MaterialLedger brine = only(source, MaterialCatalog.SODIUM_CHLORIDE).plus(water.remainder());
        return finish(Stage.CONCENTRATE_BRINE, List.of(filtrate), List.of(Port.PREPARED_BRINE, Port.DISTILLATE),
                List.of(packet(ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE, brine)),
                        packet(water.portion())), List.of(dose.remainder()), 293_150);
    }

    static boolean validSolution(ItemStack stack, MaterialIdentity identity, MaterialLedger dose) {
        if (stack.getCount() != 1 || ImpurityMaterials.contents(stack).isEmpty()) return false;
        try {
            checkedSolution(stack, identity, dose);
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static MaterialLedger brineContents() {
        return compound(MaterialCatalog.SODIUM_CHLORIDE, 234_000L).plus(compound(MaterialCatalog.WATER, 666_000L));
    }
    public static MaterialLedger cellLiquorContents() {
        return compound(ElectrochemistryMaterials.SODIUM_HYDROXIDE, 80_000L)
                .plus(compound(MaterialCatalog.SODIUM_CHLORIDE, 117_000L)).plus(compound(MaterialCatalog.WATER, 598_356L));
    }
    public static MaterialLedger acidContents() {
        return compound(ElectrochemistryMaterials.HYDROGEN_CHLORIDE, 73_000L).plus(compound(MaterialCatalog.WATER, 198_000L));
    }
    public static MaterialLedger carbonatedCellLiquorContents() {
        return compound(ElectrochemistryMaterials.SODIUM_CARBONATE, 106_000L)
                .plus(compound(MaterialCatalog.SODIUM_CHLORIDE, 117_000L)).plus(compound(MaterialCatalog.WATER, 616_356L));
    }

    /** Strict module adapter. Generic MaterialStackPacking/ImpurityMaterials continue to reject gas sidecars. */
    public static MaterialLedger read(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) {
            throw new IllegalArgumentException("Missing or oversized process feed");
        }
        return WetGasBatchPackets.isPacket(stack) ? WetGasBatchPackets.ledger(stack)
                : MaterialStackData.hasCustomData(stack) ? GasBatchPackets.ledger(stack)
                : MaterialStackPacking.readCanonicalStack(stack);
    }

    public static MaterialLedger solutionContents(MaterialLedger source, MaterialIdentity expected) {
        if (source.amountsMicrograms().size() != 1) throw new IllegalArgumentException("Expected one actual solution lot");
        var entry = source.amountsMicrograms().entrySet().iterator().next();
        if (!entry.getKey().identity().equals(expected) || entry.getKey().constituents().amountsMicrograms().isEmpty()
                || entry.getValue() % entry.getKey().basisMicrograms() != 0) {
            throw new IllegalArgumentException("Wrong solution identity or partial stored lot");
        }
        return entry.getKey().constituents().times(entry.getValue() / entry.getKey().basisMicrograms());
    }

    private static Dose takePure(ItemStack source, MaterialIdentity expected, long mass) {
        MaterialLedger whole = read(source);
        if (MaterialStackData.hasCustomData(source) || whole.amountsMicrograms().keySet().stream()
                .anyMatch(lot -> !lot.identity().equals(expected))) throw new IllegalArgumentException("Unapproved or mixed reagent");
        MaterialLedger.Partition split = whole.partition(mass);
        if (!split.portion().elementalComposition().equals(compound(expected, mass).elementalComposition())) {
            throw new IllegalArgumentException("Actual sampled reagent does not fit the approved integer reaction dose");
        }
        return new Dose(split.portion(), packetOrEmpty(split.remainder()));
    }

    private static Dose takeGas(ItemStack source, GasBatchPackets.Species species, long mass) {
        GasBatchPackets.require(source, species);
        GasBatchPackets.Split split = GasBatchPackets.partition(source, mass);
        return new Dose(GasBatchPackets.ledger(split.portion()), split.remainder());
    }

    private static WetDose takeWetGas(ItemStack source, GasBatchPackets.Species species, long mass) {
        WetGasBatchPackets.require(source, species);
        WetGasBatchPackets.Split split = WetGasBatchPackets.partition(source, mass);
        WetGasBatchPackets.Batch consumed = WetGasBatchPackets.require(split.portion(), species);
        return new WetDose(consumed.waterLedger(), split.remainder());
    }

    /** Solvent is transferred as actual water, not chemically rebuilt or required to match a default sampled lot. */
    private static Dose takeSolvent(ItemStack source, long mass) {
        if (source == null) throw new IllegalArgumentException("Missing absorber water port");
        if (source.isEmpty()) {
            if (mass == 0) return new Dose(MaterialLedger.EMPTY, ItemStack.EMPTY);
            throw new IllegalArgumentException("Missing actual absorber water");
        }
        if (MaterialStackData.hasCustomData(source)) throw new IllegalArgumentException("Expected ordinary actual water");
        MaterialLedger whole = read(source);
        if (whole.amountsMicrograms().keySet().stream().anyMatch(lot -> !lot.identity().equals(MaterialCatalog.WATER))) {
            throw new IllegalArgumentException("Absorption solvent contains another species");
        }
        MaterialLedger.Partition split = whole.partition(mass);
        return new Dose(split.portion(), packetOrEmpty(split.remainder()));
    }

    private static MaterialLedger checkedSolution(ItemStack source, MaterialIdentity expected, MaterialLedger approvedDose) {
        if (source == null || MaterialStackData.hasCustomData(source)) throw new IllegalArgumentException("Expected an aqueous ledger packet");
        MaterialLedger whole = read(source);
        MaterialLedger actual = solutionContents(whole, expected);
        Set<MaterialIdentity> whitelist = approvedDose.amountsMicrograms().keySet().stream()
                .map(lot -> lot.identity()).collect(java.util.stream.Collectors.toSet());
        if (actual.amountsMicrograms().keySet().stream().anyMatch(lot -> !whitelist.contains(lot.identity()))) {
            throw new IllegalArgumentException("Solution contains an unapproved species");
        }
        for (MaterialIdentity identity : whitelist) {
            BigInteger actualScaled = BigInteger.valueOf(amountOf(actual, identity))
                    .multiply(BigInteger.valueOf(approvedDose.totalMicrograms()));
            BigInteger expectedScaled = BigInteger.valueOf(amountOf(approvedDose, identity))
                    .multiply(BigInteger.valueOf(actual.totalMicrograms()));
            if (!actualScaled.equals(expectedScaled)) throw new IllegalArgumentException("Outside the approved solution concentration");
        }
        return actual;
    }

    private static Dose takeSolution(ItemStack source, MaterialIdentity expected, MaterialLedger approvedDose) {
        MaterialLedger actual = checkedSolution(source, expected, approvedDose);
        MaterialLedger consumed = MaterialLedger.EMPTY;
        MaterialLedger remainder = MaterialLedger.EMPTY;
        for (MaterialIdentity identity : approvedDose.amountsMicrograms().keySet().stream().map(MaterialLot::identity).distinct().toList()) {
            MaterialLedger.Partition split = only(actual, identity).partition(amountOf(approvedDose, identity));
            consumed = consumed.plus(split.portion());
            remainder = remainder.plus(split.remainder());
        }
        return new Dose(ElectrochemistryMaterials.solution(expected, consumed), remainder.amountsMicrograms().isEmpty()
                ? ItemStack.EMPTY : packet(ElectrochemistryMaterials.solution(expected, remainder)));
    }

    private static MaterialLedger only(MaterialLedger source, MaterialIdentity identity) {
        Map<MaterialLot, Long> selected = new TreeMap<>(java.util.Comparator.comparing(MaterialLot::stableKey));
        source.amountsMicrograms().forEach((lot, mass) -> { if (lot.identity().equals(identity)) selected.put(lot, mass); });
        return MaterialLedger.of(selected);
    }

    // Rounding each of several sampled water lots independently can move one microgram of H across
    // the cut. Prefer a whole matching lot, or split one real lot and keep its complementary tail.
    private static MaterialLedger.Partition reactionSplit(MaterialLedger source, MaterialIdentity identity, long mass) {
        if (source.amountsMicrograms().size() == 1) return source.partition(mass);
        var vector = compound(identity, mass).elementalComposition();
        for (var entry : source.amountsMicrograms().entrySet().stream().sorted(Map.Entry.comparingByValue()).toList()) {
            if (entry.getValue() < mass) continue;
            MaterialLedger.Partition cut;
            try {
                cut = MaterialLedger.of(entry.getKey(), entry.getValue()).partition(mass);
            } catch (IllegalArgumentException incompatible) {
                continue;
            }
            if (!cut.portion().elementalComposition().equals(vector)) continue;
            var remaining = new java.util.LinkedHashMap<>(source.amountsMicrograms());
            remaining.remove(entry.getKey());
            return new MaterialLedger.Partition(cut.portion(), MaterialLedger.of(remaining).plus(cut.remainder()));
        }
        return source.partition(mass);
    }

    private static void requireReactionDose(MaterialLedger actual, MaterialIdentity identity, long mass) {
        if (actual.totalMicrograms() != mass
                || !actual.elementalComposition().equals(compound(identity, mass).elementalComposition())) {
            throw new IllegalArgumentException("Actual sampled constituents cannot supply the fixed integer reaction vector");
        }
    }

    private static long amountOf(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().entrySet().stream().filter(entry -> entry.getKey().identity().equals(identity))
                .mapToLong(java.util.Map.Entry::getValue).reduce(0L, Math::addExact);
    }
    private static MaterialLedger compound(MaterialIdentity identity, long mass) {
        return ElectrochemistryMaterials.compoundLedger(identity, mass);
    }
    private static ItemStack packet(MaterialLedger ledger) { return ImpurityMaterials.create(ledger); }
    private static ItemStack packetOrEmpty(MaterialLedger ledger) {
        return ledger.amountsMicrograms().isEmpty() ? ItemStack.EMPTY : packet(ledger);
    }
    private record Dose(MaterialLedger consumed, ItemStack remainder) { }
    private record WetDose(MaterialLedger water, ItemStack remainder) { }

    private static Plan finish(Stage stage, List<ItemStack> inputs, List<Port> ports, List<ItemStack> products,
                               List<ItemStack> remainders, int temperature) {
        return new Plan(stage, inputs, ports, products, remainders, temperature);
    }

    public static final class Plan {
        private final Stage stage;
        private final List<ItemStack> inputs;
        private final List<Port> ports;
        private final List<ItemStack> products;
        private final List<ItemStack> remainders;
        private final MaterialProcessDefinition definition;
        private final int temperature;
        private Plan(Stage stage, List<ItemStack> inputs, List<Port> ports, List<ItemStack> products,
                     List<ItemStack> remainders, int temperature) {
            this.stage = stage;
            this.inputs = inputs.stream().map(ItemStack::copy).toList();
            this.ports = List.copyOf(ports);
            this.products = products.stream().map(ItemStack::copy).toList();
            this.remainders = remainders.stream().map(ItemStack::copy).toList();
            this.temperature = temperature;
            if (ports.size() != products.size() || remainders.size() != inputs.size()) {
                throw new IllegalArgumentException("Process ports do not match the complete input/output contract");
            }
            MaterialLedger allInput = inputs.stream().filter(stack -> !stack.isEmpty()).map(ElectrochemistryProcess::read)
                    .reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
            List<MaterialLedger> allOutput = allOutputs().stream().map(ElectrochemistryProcess::read).toList();
            definition = new MaterialProcessDefinition(ElectrochemistryMaterials.id(stage.path), allInput,
                    allOutput, MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, stage.duration);
        }
        public Stage stage() { return stage; }
        public List<ItemStack> inputs() { return inputs.stream().map(ItemStack::copy).toList(); }
        public List<Port> productPorts() { return ports; }
        public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
        /** Same index as inputs. Empty means fully consumed; nonempty must be retained in that input buffer or returned atomically. */
        public List<ItemStack> remainders() { return remainders.stream().map(ItemStack::copy).toList(); }
        public ItemStack product(Port port) {
            int index = ports.indexOf(port);
            if (index < 0) throw new IllegalArgumentException("No such product port");
            return products.get(index).copy();
        }
        public List<ItemStack> allOutputs() {
            List<ItemStack> all = new ArrayList<>(products());
            for (ItemStack remainder : remainders) if (!remainder.isEmpty()) all.add(remainder.copy());
            return List.copyOf(all);
        }
        /** Element-level machine contract; prepareBrine separately checks exact inner-lot identity preservation. */
        public MaterialProcessDefinition definition() { return definition; }
        public int workTicks() { return stage.duration; }
        public int consumedFe() { return stage.fe; }
        public int generatedFe() { return 0; }
        /** The bare synthesis calculation needs the separate cooled machine contract. */
        public boolean survivalEquipmentImplemented() { return stage != Stage.SYNTHESIZE_AND_ABSORB; }
        public Set<Requirement> requirements() {
            return switch (stage) {
                case PREPARE_BRINE -> Set.of();
                case ELECTROLYZE -> Set.of(Requirement.SEPARATE_GAS_PATHS);
                case SYNTHESIZE_AND_ABSORB -> Set.of(Requirement.CORROSION_RESISTANT_VESSEL, Requirement.SEPARATE_GAS_PATHS,
                        Requirement.CONTROLLED_IGNITION, Requirement.CLOSED_ABSORBER, Requirement.EXTERNAL_COOLING);
                case ACID_DIGEST_CALCITE -> Set.of(Requirement.SEPARATE_GAS_PATHS, Requirement.CLOSED_ABSORBER);
                case ABSORB_CARBON_DIOXIDE -> Set.of(Requirement.CLOSED_ABSORBER, Requirement.COLLECTED_CARBON_DIOXIDE);
                case PRECIPITATE_CALCITE -> Set.of(Requirement.FILTRATION);
                case CONCENTRATE_BRINE -> Set.of(Requirement.EXTERNAL_COOLING, Requirement.HEATED_RETORT);
            };
        }
        /** Full actual stacks and checked gas sidecars, not lossy ItemStack.toString() snapshots. No paid work is claimed here. */
        public CompoundTag snapshot(RegistryAccess registries) {
            CompoundTag saved = new CompoundTag();
            saved.putInt("ProcessVersion", stage == Stage.PREPARE_BRINE ? PROCESS_VERSION : REACTIVE_PROCESS_VERSION);
            if (stage != Stage.PREPARE_BRINE) saved.putString("Model", stage.recovery() ? "filtered_brine_loop_v1" : WetGasBatchPackets.MODEL);
            saved.put("Definition", definition.fingerprint());
            saved.putInt("TemperatureMilliKelvin", temperature);
            saved.putInt("RequiredFe", consumedFe());
            saved.putInt("PaidWork", 0);
            saved.put("Inputs", saveStacks(inputs, registries));
            saved.put("Products", saveStacks(products, registries));
            ListTag remaining = new ListTag();
            for (int index = 0; index < remainders.size(); index++) {
                ItemStack stack = remainders.get(index);
                if (!stack.isEmpty()) {
                    CompoundTag entry = (CompoundTag) stack.save(new net.minecraft.nbt.CompoundTag());
                    entry.putInt("InputChannel", index);
                    remaining.add(entry);
                }
            }
            saved.put("Remainders", remaining);
            return saved;
        }
        private static ListTag saveStacks(List<ItemStack> stacks, RegistryAccess registries) {
            ListTag saved = new ListTag();
            for (ItemStack stack : stacks) saved.add(stack.save(new net.minecraft.nbt.CompoundTag()));
            return saved;
        }
    }
}
