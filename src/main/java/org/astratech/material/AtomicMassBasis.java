package org.astratech.material;

import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Explicit game conversion basis from counted atoms to nanograms per mole.
 *
 * <p>Reviewed 2026-12-09 against CIAAW, <a href="https://ciaaw.org/atomic-weights.htm">
 * Standard Atomic Weights 2024</a>, and CIAAW's <a href="https://ciaaw.org/radioactive-elements.htm">
 * Radioactive Elements</a> compilation of F. G. Kondev et al.,
 * <a href="https://doi.org/10.1088/1674-1137/aebced">The Nubase2026 Evaluation of Fundamental
 * Nuclear Physics Properties</a>, Chinese Physics C 50 (2026) 120001.</p>
 *
 * <p>CIAAW single values use their tabulated decimal value as the game g/mol anchor; stated
 * uncertainties are not represented. CIAAW intervals use their exact midpoint as a game
 * calibration value, not a claim about measured sample composition. For elements without a
 * standard atomic weight, the selected NUBASE 2026 mass number is used as a game g/mol reference.
 * When that page lists competing long-lived candidates, this class records one explicit choice
 * (Tc-97 and Mt-276 resolve the page's stated ties by taking the first-listed candidate). These
 * references carry no isotope identity, half-life, or decay semantics. The project game values
 * for H, C, O, Al, Si, Cu, and Sn override these source-derived values; those are game counting
 * values and do not specify the isotope composition of a sample.</p>
 *
 * <p>Every decimal is parsed from a string and scaled exactly by 10^9, retaining all nine decimal
 * places in the published CIAAW values. A missing catalog basis,
 * duplicate ID, invalid value, or unexpected catalog identity fails explicitly during class
 * initialization; lookup never substitutes zero.</p>
 */
public final class AtomicMassBasis {
    private static final List<Entry> ENTRIES = List.of(
            entry("hydrogen", "1", Source.PROJECT_GAME_RULE),
            entry("helium", "4.002602", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("lithium", "6.9675", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("beryllium", "9.0121831", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("boron", "10.8135", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("carbon", "12", Source.PROJECT_GAME_RULE),
            entry("nitrogen", "14.006855", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("oxygen", "16", Source.PROJECT_GAME_RULE),
            entry("fluorine", "18.998403162", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("neon", "20.1797", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("sodium", "22.98976928", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("magnesium", "24.3055", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("aluminium", "27", Source.PROJECT_GAME_RULE),
            entry("silicon", "28", Source.PROJECT_GAME_RULE),
            entry("phosphorus", "30.973761998", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("sulfur", "32.0675", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("chlorine", "35.4515", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("argon", "39.8775", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("potassium", "39.0983", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("calcium", "40.078", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("scandium", "44.955907", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("titanium", "47.867", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("vanadium", "50.9415", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("chromium", "51.9961", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("manganese", "54.938043", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("iron", "55.845", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("cobalt", "58.933194", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("nickel", "58.6934", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("copper", "64", Source.PROJECT_GAME_RULE),
            entry("zinc", "65.38", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("gallium", "69.723", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("germanium", "72.630", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("arsenic", "74.921595", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("selenium", "78.971", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("bromine", "79.904", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("krypton", "83.798", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("rubidium", "85.4678", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("strontium", "87.62", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("yttrium", "88.905838", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("zirconium", "91.222", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("niobium", "92.90637", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("molybdenum", "95.95", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("technetium", "97", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("ruthenium", "101.07", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("rhodium", "102.90549", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("palladium", "106.42", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("silver", "107.8682", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("cadmium", "112.414", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("indium", "114.818", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("tin", "118.71", Source.PROJECT_GAME_RULE),
            entry("antimony", "121.760", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("tellurium", "127.60", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("iodine", "126.90447", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("xenon", "131.293", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("caesium", "132.90545196", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("barium", "137.327", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("lanthanum", "138.90547", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("cerium", "140.116", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("praseodymium", "140.90766", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("neodymium", "144.242", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("promethium", "145", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("samarium", "150.36", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("europium", "151.964", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("gadolinium", "157.249", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("terbium", "158.925354", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("dysprosium", "162.500", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("holmium", "164.930329", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("erbium", "167.259", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("thulium", "168.934219", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("ytterbium", "173.045", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("lutetium", "174.96669", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("hafnium", "178.486", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("tantalum", "180.94788", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("tungsten", "183.84", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("rhenium", "186.207", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("osmium", "190.23", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("iridium", "192.217", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("platinum", "195.084", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("gold", "196.966570", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("mercury", "200.592", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("thallium", "204.3835", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("lead", "207.04", Source.CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION),
            entry("bismuth", "208.98040", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("polonium", "209", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("astatine", "210", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("radon", "222", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("francium", "223", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("radium", "226", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("actinium", "227", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("thorium", "232.0377", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("protactinium", "231.03588", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("uranium", "238.02891", Source.CIAAW_STANDARD_ATOMIC_WEIGHT_2024),
            entry("neptunium", "237", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("plutonium", "244", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("americium", "243", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("curium", "247", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("berkelium", "247", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("californium", "251", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("einsteinium", "252", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("fermium", "257", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("mendelevium", "258", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("nobelium", "259", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("lawrencium", "266", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("rutherfordium", "267", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("dubnium", "268", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("seaborgium", "269", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("bohrium", "270", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("hassium", "271", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("meitnerium", "276", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("darmstadtium", "282", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("roentgenium", "282", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("copernicium", "286", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("nihonium", "286", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("flerovium", "291", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("moscovium", "286", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("livermorium", "293", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("tennessine", "294", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE),
            entry("oganesson", "295", Source.CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE)
    );

    private static final Map<String, Basis> BASIS_BY_ELEMENT_ID = createBasisMap();

    private AtomicMassBasis() {
    }

    /** Returns the exact integer nanogram-per-mole game basis for a catalog material ID. */
    public static long nanogramsPerMole(String elementId) {
        return basis(elementId).nanogramsPerMole();
    }

    /** Returns the value and provenance for a catalog material ID. */
    public static Basis basis(String elementId) {
        Objects.requireNonNull(elementId, "elementId");
        Basis basis = BASIS_BY_ELEMENT_ID.get(elementId);
        if (basis == null) {
            throw new IllegalArgumentException("No atomic mass basis for element id: " + elementId);
        }
        return basis;
    }

    /** Immutable metadata for one element's particle-conversion anchor. */
    public record Basis(String elementId, long nanogramsPerMole, Source source) {
        public Basis {
            Objects.requireNonNull(elementId, "elementId");
            Objects.requireNonNull(source, "source");
            if (elementId.isBlank() || nanogramsPerMole <= 0) {
                throw new IllegalArgumentException("Invalid atomic mass basis for element: " + elementId);
            }
        }
    }

    /** Provenance and interpretation of the selected numeric anchor. */
    public enum Source {
        PROJECT_GAME_RULE,
        CIAAW_STANDARD_ATOMIC_WEIGHT_2024,
        CIAAW_INTERVAL_MIDPOINT_GAME_CALIBRATION,
        CIAAW_NUBASE_2026_MASS_NUMBER_GAME_REFERENCE
    }

    private static Entry entry(String elementId, String gramsPerMole, Source source) {
        return new Entry(elementId, gramsPerMole, source);
    }

    private static Map<String, Basis> createBasisMap() {
        Set<String> catalogIds = new HashSet<>();
        for (Element element : ElementCatalog.all()) {
            if (!catalogIds.add(element.materialId())) {
                throw new IllegalStateException("Duplicate element catalog material ID: " + element.materialId());
            }
        }
        if (catalogIds.size() != ElementCatalog.ELEMENT_COUNT) {
            throw new IllegalStateException("Expected " + ElementCatalog.ELEMENT_COUNT
                    + " unique catalog material IDs, found " + catalogIds.size());
        }

        Map<String, Basis> bases = new HashMap<>();
        for (Entry entry : ENTRIES) {
            if (!catalogIds.contains(entry.elementId())) {
                throw new IllegalStateException("Atomic mass basis is not in ElementCatalog: " + entry.elementId());
            }
            long nanogramsPerMole;
            try {
                nanogramsPerMole = new BigDecimal(entry.gramsPerMole()).movePointRight(9).longValueExact();
            } catch (ArithmeticException | NumberFormatException exception) {
                throw new IllegalStateException("Invalid exact nanogram atomic mass basis for " + entry.elementId(), exception);
            }
            Basis previous = bases.put(entry.elementId(),
                    new Basis(entry.elementId(), nanogramsPerMole, entry.source()));
            if (previous != null) {
                throw new IllegalStateException("Duplicate atomic mass basis for element ID: " + entry.elementId());
            }
        }

        Set<String> missingIds = new HashSet<>(catalogIds);
        missingIds.removeAll(bases.keySet());
        if (!missingIds.isEmpty() || bases.size() != ElementCatalog.ELEMENT_COUNT) {
            throw new IllegalStateException("Missing atomic mass basis for catalog IDs: " + missingIds);
        }
        return Map.copyOf(bases);
    }

    private record Entry(String elementId, String gramsPerMole, Source source) {
        private Entry {
            Objects.requireNonNull(elementId, "elementId");
            Objects.requireNonNull(gramsPerMole, "gramsPerMole");
            Objects.requireNonNull(source, "source");
            if (elementId.isBlank() || gramsPerMole.isBlank()) {
                throw new IllegalArgumentException("Element ID and decimal mass basis must not be blank");
            }
        }
    }
}
