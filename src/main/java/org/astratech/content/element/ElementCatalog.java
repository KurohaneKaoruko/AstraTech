package org.astratech.content.element;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The single source for the 118 element identities. Reviewed 2026-12-08.
 * Sources and conservative phase decisions: docs/research/elements-sources.md.
 * The module's dev/tools/element_assets.py reads this table; the reference screen does not read resources.
 */
public final class ElementCatalog {
    public static final int ELEMENT_COUNT = 118;
    public static final int REFERENCE_TEMPERATURE_CELSIUS = 20;
    public static final double REFERENCE_PRESSURE_KPA = 101.325;

    // Z | symbol | IUPAC English name | Chinese name | phase | occurrence | art RGB | appearance | optional form
    // Omitted form means REFERENCE. Only Fe/Cu/Au use vanilla ingots; silicon uses standard gram/kilogram units.
    // The art RGB is an approximate display palette, never a physical colour measurement.
    // At and Fr are predicted; Fm..Og have no established bulk phase in this implementation.
    private static final String DATA = """
            1|H|Hydrogen|氢|GAS|NATURAL|BBCBD0|COLOURLESS_GAS
            2|He|Helium|氦|GAS|NATURAL|C7C9B1|COLOURLESS_GAS
            3|Li|Lithium|锂|SOLID|NATURAL|C1C6CE|METALLIC
            4|Be|Beryllium|铍|SOLID|NATURAL|A4ACB4|METALLIC
            5|B|Boron|硼|SOLID|NATURAL|69564B|SOLID
            6|C|Carbon|碳|SOLID|NATURAL|3F454A|GRAPHITE
            7|N|Nitrogen|氮|GAS|NATURAL|A8B8CB|COLOURLESS_GAS
            8|O|Oxygen|氧|GAS|NATURAL|B1C6C9|COLOURLESS_GAS
            9|F|Fluorine|氟|GAS|NATURAL|D6D796|COLOURED_GAS
            10|Ne|Neon|氖|GAS|NATURAL|C2B2A4|COLOURLESS_GAS
            11|Na|Sodium|钠|SOLID|NATURAL|C3C5C9|METALLIC
            12|Mg|Magnesium|镁|SOLID|NATURAL|C6CBCB|METALLIC
            13|Al|Aluminium|铝|SOLID|NATURAL|B7C1CB|METALLIC
            14|Si|Silicon|硅|SOLID|NATURAL|69717E|SOLID|GENERAL_SILICON
            15|P|Phosphorus|磷|SOLID|NATURAL|AB4E3C|RED_PHOSPHORUS
            16|S|Sulfur|硫|SOLID|NATURAL|DCC14D|SOLID
            17|Cl|Chlorine|氯|GAS|NATURAL|B6C15E|COLOURED_GAS
            18|Ar|Argon|氩|GAS|NATURAL|A6BCBB|COLOURLESS_GAS
            19|K|Potassium|钾|SOLID|NATURAL|B9BFC9|METALLIC
            20|Ca|Calcium|钙|SOLID|NATURAL|B6BDBA|METALLIC
            21|Sc|Scandium|钪|SOLID|NATURAL|BCC5C9|METALLIC
            22|Ti|Titanium|钛|SOLID|NATURAL|929DA8|METALLIC
            23|V|Vanadium|钒|SOLID|NATURAL|A2A9B1|METALLIC
            24|Cr|Chromium|铬|SOLID|NATURAL|BBC3CE|METALLIC
            25|Mn|Manganese|锰|SOLID|NATURAL|9398A0|METALLIC
            26|Fe|Iron|铁|SOLID|NATURAL|A4ADB5|METALLIC|INGOT_UNIT
            27|Co|Cobalt|钴|SOLID|NATURAL|9BA4B1|METALLIC
            28|Ni|Nickel|镍|SOLID|NATURAL|B1B2A5|METALLIC
            29|Cu|Copper|铜|SOLID|NATURAL|C58057|METALLIC|INGOT_UNIT
            30|Zn|Zinc|锌|SOLID|NATURAL|A5B0BE|METALLIC
            31|Ga|Gallium|镓|SOLID|NATURAL|B9BEC9|METALLIC
            32|Ge|Germanium|锗|SOLID|NATURAL|858D99|SOLID
            33|As|Arsenic|砷|SOLID|NATURAL|83858B|SOLID
            34|Se|Selenium|硒|SOLID|NATURAL|67676D|SOLID
            35|Br|Bromine|溴|LIQUID|NATURAL|8D3F2D|LIQUID
            36|Kr|Krypton|氪|GAS|NATURAL|B0AFC3|COLOURLESS_GAS
            37|Rb|Rubidium|铷|SOLID|NATURAL|BAC1C9|METALLIC
            38|Sr|Strontium|锶|SOLID|NATURAL|B8BCB1|METALLIC
            39|Y|Yttrium|钇|SOLID|NATURAL|B5BEC4|METALLIC
            40|Zr|Zirconium|锆|SOLID|NATURAL|A7B2BC|METALLIC
            41|Nb|Niobium|铌|SOLID|NATURAL|9FA5AF|METALLIC
            42|Mo|Molybdenum|钼|SOLID|NATURAL|9CA7B2|METALLIC
            43|Tc|Technetium|锝|SOLID|MAINLY_SYNTHETIC|A9B2BA|METALLIC
            44|Ru|Ruthenium|钌|SOLID|NATURAL|B0B5BC|METALLIC
            45|Rh|Rhodium|铑|SOLID|NATURAL|C1C4CB|METALLIC
            46|Pd|Palladium|钯|SOLID|NATURAL|BCC0C6|METALLIC
            47|Ag|Silver|银|SOLID|NATURAL|D3D8DD|METALLIC
            48|Cd|Cadmium|镉|SOLID|NATURAL|B9BEC4|METALLIC
            49|In|Indium|铟|SOLID|NATURAL|C0C5CD|METALLIC
            50|Sn|Tin|锡|SOLID|NATURAL|B7C1C4|METALLIC
            51|Sb|Antimony|锑|SOLID|NATURAL|9BA1AC|SOLID
            52|Te|Tellurium|碲|SOLID|NATURAL|9FA6AA|SOLID
            53|I|Iodine|碘|SOLID|NATURAL|554B60|SOLID
            54|Xe|Xenon|氙|GAS|NATURAL|A9B3C2|COLOURLESS_GAS
            55|Cs|Caesium|铯|SOLID|NATURAL|C7BD8B|METALLIC
            56|Ba|Barium|钡|SOLID|NATURAL|B6B9AD|METALLIC
            57|La|Lanthanum|镧|SOLID|NATURAL|B1B9C2|METALLIC
            58|Ce|Cerium|铈|SOLID|NATURAL|AFB6BB|METALLIC
            59|Pr|Praseodymium|镨|SOLID|NATURAL|B0B9B5|METALLIC
            60|Nd|Neodymium|钕|SOLID|NATURAL|ADB5BD|METALLIC
            61|Pm|Promethium|钷|SOLID|MAINLY_SYNTHETIC|A8B2B9|METALLIC
            62|Sm|Samarium|钐|SOLID|NATURAL|B8BBB2|METALLIC
            63|Eu|Europium|铕|SOLID|NATURAL|B7BEC5|METALLIC
            64|Gd|Gadolinium|钆|SOLID|NATURAL|B3BDC2|METALLIC
            65|Tb|Terbium|铽|SOLID|NATURAL|AFB7BD|METALLIC
            66|Dy|Dysprosium|镝|SOLID|NATURAL|B9BFC2|METALLIC
            67|Ho|Holmium|钬|SOLID|NATURAL|B8BBB4|METALLIC
            68|Er|Erbium|铒|SOLID|NATURAL|BABDC4|METALLIC
            69|Tm|Thulium|铥|SOLID|NATURAL|B0B9C0|METALLIC
            70|Yb|Ytterbium|镱|SOLID|NATURAL|BEC5CC|METALLIC
            71|Lu|Lutetium|镥|SOLID|NATURAL|B6BEC3|METALLIC
            72|Hf|Hafnium|铪|SOLID|NATURAL|A6AEB9|METALLIC
            73|Ta|Tantalum|钽|SOLID|NATURAL|8C96A6|METALLIC
            74|W|Tungsten|钨|SOLID|NATURAL|969DA6|METALLIC
            75|Re|Rhenium|铼|SOLID|NATURAL|B0B5BD|METALLIC
            76|Os|Osmium|锇|SOLID|NATURAL|8E9CAB|METALLIC
            77|Ir|Iridium|铱|SOLID|NATURAL|B5BCC6|METALLIC
            78|Pt|Platinum|铂|SOLID|NATURAL|C3C5C3|METALLIC
            79|Au|Gold|金|SOLID|NATURAL|DFB950|METALLIC|INGOT_UNIT
            80|Hg|Mercury|汞|LIQUID|NATURAL|B8C2CE|LIQUID
            81|Tl|Thallium|铊|SOLID|NATURAL|A9AFB5|METALLIC
            82|Pb|Lead|铅|SOLID|NATURAL|818A9A|METALLIC
            83|Bi|Bismuth|铋|SOLID|NATURAL|B8AEB2|METALLIC
            84|Po|Polonium|钋|SOLID|NATURAL_TRACE|B4BDC5|METALLIC
            85|At|Astatine|砹|PREDICTED_SOLID|NATURAL_TRACE|8B8390|PROTOTYPE
            86|Rn|Radon|氡|GAS|NATURAL_TRACE|A9ADBB|COLOURLESS_GAS
            87|Fr|Francium|钫|PREDICTED_SOLID|NATURAL_TRACE|8E8997|PROTOTYPE
            88|Ra|Radium|镭|SOLID|NATURAL_TRACE|BBC1C6|METALLIC
            89|Ac|Actinium|锕|SOLID|NATURAL_TRACE|B7BFC8|METALLIC
            90|Th|Thorium|钍|SOLID|NATURAL|ADB6C1|METALLIC
            91|Pa|Protactinium|镤|SOLID|NATURAL_TRACE|B8BEC8|METALLIC
            92|U|Uranium|铀|SOLID|NATURAL|929CA7|METALLIC
            93|Np|Neptunium|镎|SOLID|MAINLY_SYNTHETIC|A3ADB8|METALLIC
            94|Pu|Plutonium|钚|SOLID|MAINLY_SYNTHETIC|ADB1B8|METALLIC
            95|Am|Americium|镅|SOLID|SYNTHETIC|BBC0C7|METALLIC
            96|Cm|Curium|锔|SOLID|SYNTHETIC|B4BCC6|METALLIC
            97|Bk|Berkelium|锫|SOLID|SYNTHETIC|AAB4BF|METALLIC
            98|Cf|Californium|锎|SOLID|SYNTHETIC|B4BAC3|METALLIC
            99|Es|Einsteinium|锿|SOLID|SYNTHETIC|ADB6BF|METALLIC
            100|Fm|Fermium|镄|UNKNOWN|SYNTHETIC|8A8898|PROTOTYPE
            101|Md|Mendelevium|钔|UNKNOWN|SYNTHETIC|898C9A|PROTOTYPE
            102|No|Nobelium|锘|UNKNOWN|SYNTHETIC|8E889A|PROTOTYPE
            103|Lr|Lawrencium|铹|UNKNOWN|SYNTHETIC|878F99|PROTOTYPE
            104|Rf|Rutherfordium|𬬻|UNKNOWN|SYNTHETIC|8B8A9B|PROTOTYPE
            105|Db|Dubnium|𬭊|UNKNOWN|SYNTHETIC|8B8F98|PROTOTYPE
            106|Sg|Seaborgium|𬭳|UNKNOWN|SYNTHETIC|8F8998|PROTOTYPE
            107|Bh|Bohrium|𬭛|UNKNOWN|SYNTHETIC|898C96|PROTOTYPE
            108|Hs|Hassium|𬭶|UNKNOWN|SYNTHETIC|8B8795|PROTOTYPE
            109|Mt|Meitnerium|鿏|UNKNOWN|SYNTHETIC|898E9C|PROTOTYPE
            110|Ds|Darmstadtium|𫟼|UNKNOWN|SYNTHETIC|8F8C98|PROTOTYPE
            111|Rg|Roentgenium|𬬭|UNKNOWN|SYNTHETIC|888B98|PROTOTYPE
            112|Cn|Copernicium|鿔|UNKNOWN|SYNTHETIC|8C909B|PROTOTYPE
            113|Nh|Nihonium|鿭|UNKNOWN|SYNTHETIC|8E8896|PROTOTYPE
            114|Fl|Flerovium|𫓧|UNKNOWN|SYNTHETIC|8A8D9C|PROTOTYPE
            115|Mc|Moscovium|镆|UNKNOWN|SYNTHETIC|8C8A98|PROTOTYPE
            116|Lv|Livermorium|𫟷|UNKNOWN|SYNTHETIC|898F9A|PROTOTYPE
            117|Ts|Tennessine|鿬|UNKNOWN|SYNTHETIC|8C8799|PROTOTYPE
            118|Og|Oganesson|鿫|UNKNOWN|SYNTHETIC|888D9B|PROTOTYPE
            """;

    private static final List<Element> ELEMENTS = parse();

    private ElementCatalog() {
    }

    public static List<Element> all() {
        return ELEMENTS;
    }

    public static Element byAtomicNumber(int atomicNumber) {
        if (atomicNumber < 1 || atomicNumber > ELEMENT_COUNT) {
            throw new IllegalArgumentException("Atomic number outside 1..118: " + atomicNumber);
        }
        return ELEMENTS.get(atomicNumber - 1);
    }

    private static List<Element> parse() {
        List<Element> elements = new ArrayList<>(ELEMENT_COUNT);
        Set<String> symbols = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (String line : DATA.lines().toList()) {
            String[] cells = line.strip().split("\\|", -1);
            if (cells.length < 8 || cells.length > 9) {
                throw new IllegalStateException("Expected 8 element columns plus optional form: " + line);
            }
            Element element = new Element(Integer.parseInt(cells[0]), cells[1], cells[2], cells[3],
                    ElementPhase.valueOf(cells[4]), ElementOccurrence.valueOf(cells[5]),
                    Integer.parseInt(cells[6], 16), ElementAppearance.valueOf(cells[7]),
                    cells.length == 9 ? ElementForm.valueOf(cells[8]) : ElementForm.REFERENCE);
            if (element.atomicNumber() != elements.size() + 1 || !symbols.add(element.symbol())
                    || !ids.add(element.materialId())) {
                throw new IllegalStateException("Element sequence or identity collision: " + line);
            }
            if (element.phase().hasMeasuredBulkPhase() == (element.appearance() == ElementAppearance.PROTOTYPE)) {
                throw new IllegalStateException("Measured / prototype appearance mismatch: " + line);
            }
            elements.add(element);
        }
        if (elements.size() != ELEMENT_COUNT) {
            throw new IllegalStateException("Expected 118 elements, got " + elements.size());
        }
        return List.copyOf(elements);
    }
}
