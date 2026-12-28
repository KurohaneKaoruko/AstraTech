package org.astratech.material;

import java.math.BigInteger;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import net.minecraft.resources.ResourceLocation;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;

/** Reviewed material identities and exact composition anchors. IDs are independent of their element vectors. */
public final class MaterialDefinitions {
    // Registry entries include each natural ore and crushed feed. Per-lot limits stay independent.
    public static final int MAX_DEFINITIONS = 1024;
    public static final int MAX_LEDGER_ENTRIES = 256;
    public static final int MAX_LOT_DEPTH = 16;
    public static final long MICROGRAMS_PER_GRAM = 1_000_000L;
    /** Bounds persisted per-unit particle counts while covering all registered gram/kilogram bases. */
    public static final int MAX_STANDARD_PARTICLE_COUNT_BITS = 128;

    private static final Map<MaterialIdentity, Definition> DEFINITIONS = new LinkedHashMap<>();

    static {
        for (Element element : ElementCatalog.all()) {
            registerElement(pureElement(element.materialId()), element.materialId());
        }

        registerFormula("water", "standard", "H2O", "molecule", 18_000_000L,
                Map.of("hydrogen", 2_000_000L, "oxygen", 16_000_000L),
                Map.of("hydrogen", 2L, "oxygen", 1L));
        registerFormula("sodium_chloride", "standard", "NaCl", "formula_unit", 58_500_000L,
                Map.of("sodium", 23_000_000L, "chlorine", 35_500_000L),
                Map.of("sodium", 1L, "chlorine", 1L));
        registerFormula("silicon_dioxide", "standard", "SiO2", "formula_unit", 60_000_000L,
                Map.of("silicon", 28_000_000L, "oxygen", 32_000_000L),
                Map.of("silicon", 1L, "oxygen", 2L));
        registerFormula("calcium_carbonate", "standard", "CaCO3", "formula_unit", 100_000_000L,
                Map.of("calcium", 40_000_000L, "carbon", 12_000_000L, "oxygen", 48_000_000L),
                Map.of("calcium", 1L, "carbon", 1L, "oxygen", 3L));
        registerFormula("copper_oxide", "standard", "CuO", "formula_unit", 80_000_000L,
                Map.of("copper", 64_000_000L, "oxygen", 16_000_000L),
                Map.of("copper", 1L, "oxygen", 1L));
        registerFormula("carbon_dioxide", "standard", "CO2", "molecule", 44_000_000L,
                Map.of("carbon", 12_000_000L, "oxygen", 32_000_000L),
                Map.of("carbon", 1L, "oxygen", 2L));
        registerFormula("carbon_monoxide", "standard", "CO", "molecule", 28_000_000L,
                Map.of("carbon", 12_000_000L, "oxygen", 16_000_000L),
                Map.of("carbon", 1L, "oxygen", 1L));
        registerFormula("iron_oxide", "standard", "Fe2O3", "formula_unit", 160_000_000L,
                Map.of("iron", 112_000_000L, "oxygen", 48_000_000L),
                Map.of("iron", 2L, "oxygen", 3L));
        registerFormula("aluminium_oxide", "standard", "Al2O3", "formula_unit", 102_000_000L,
                Map.of("aluminium", 54_000_000L, "oxygen", 48_000_000L),
                Map.of("aluminium", 2L, "oxygen", 3L));
        registerFormula("calcium_sulfate", "standard", "CaSO4", "formula_unit", 136_000_000L,
                Map.of("calcium", 40_000_000L, "sulfur", 32_000_000L, "oxygen", 64_000_000L),
                Map.of("calcium", 1L, "sulfur", 1L, "oxygen", 4L));
        registerFormula("gypsum", "standard", "CaSO4·2H2O", "formula_unit", 172_000_000L,
                Map.of("calcium", 40_000_000L, "sulfur", 32_000_000L, "oxygen", 96_000_000L,
                        "hydrogen", 4_000_000L),
                Map.of("calcium", 1L, "sulfur", 1L, "oxygen", 6L, "hydrogen", 4L));
        registerFormula("gypsum_hemihydrate", "standard", "2CaSO4·H2O", "formula_unit", 290_000_000L,
                Map.of("calcium", 80_000_000L, "sulfur", 64_000_000L, "oxygen", 144_000_000L,
                        "hydrogen", 2_000_000L),
                Map.of("calcium", 2L, "sulfur", 2L, "oxygen", 9L, "hydrogen", 2L));
        registerFormula("calcium_oxide", "standard", "CaO", "formula_unit", 56_000_000L,
                Map.of("calcium", 40_000_000L, "oxygen", 16_000_000L),
                Map.of("calcium", 1L, "oxygen", 1L));
        registerFormula("calcium_hydroxide", "standard", "Ca(OH)2", "formula_unit", 74_000_000L,
                Map.of("calcium", 40_000_000L, "oxygen", 32_000_000L, "hydrogen", 2_000_000L),
                Map.of("calcium", 1L, "oxygen", 2L, "hydrogen", 2L));

        // Game atomic-mass basis: Cu=64, C=12, H=1, O=16. This one-mole batch balances exactly to 2CuO+CO2+H2O.
        registerFormula("malachite", "pure", "Cu2CO3(OH)2", "formula_unit", 222_000_000L,
                Map.of("copper", 128_000_000L, "carbon", 12_000_000L, "hydrogen", 2_000_000L,
                        "oxygen", 80_000_000L),
                Map.of("copper", 2L, "carbon", 1L, "hydrogen", 2L, "oxygen", 5L));
        // Sn=118.71 uses the CIAAW 2024 standard atomic-weight value; O=16 is the project game convention.
        registerFormula("cassiterite", "pure", "SnO2", "formula_unit", 150_710_000L,
                Map.of("tin", 118_710_000L, "oxygen", 32_000_000L),
                Map.of("tin", 1L, "oxygen", 2L));

        registerMixture(MaterialCatalog.NATURAL_WATER);
        registerFixedMixture(MaterialCatalog.RAW_COPPER_MIX, new MaterialLedger(Map.of(
                MaterialLot.fixed(MaterialCatalog.COPPER_OXIDE), MaterialManifest.RAW_COPPER_OXIDE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.SILICON_DIOXIDE), MaterialManifest.RAW_COPPER_QUARTZ_MICROGRAMS)));
        registerFixedMixture(MaterialCatalog.CHARCOAL_MIX, new MaterialLedger(Map.of(
                MaterialLot.fixed(pureElement("carbon")), MaterialManifest.CHARCOAL_CARBON_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.SILICON_DIOXIDE), MaterialManifest.CHARCOAL_SILICA_MICROGRAMS)));
        registerFixedMixture(MaterialCatalog.COPPER_SLAG, new MaterialLedger(Map.of(
                MaterialLot.fixed(MaterialCatalog.SILICON_DIOXIDE), 390_000_000_000L)));
        registerFixedMixture(MaterialCatalog.CALCITE_TAILINGS,
                new MaterialLedger(Map.of(
                        MaterialLot.fixed(MaterialCatalog.CALCIUM_CARBONATE),
                        216_800_000_000L,
                        MaterialLot.fixed(MaterialCatalog.SILICON_DIOXIDE),
                        542_000_000_000L)));
        MaterialLedger lining = new MaterialLedger(Map.of(
                MaterialLot.fixed(MaterialCatalog.ALUMINIUM_OXIDE), 102_000_000_000L,
                MaterialLot.fixed(MaterialCatalog.SILICON_DIOXIDE), 525_000_000_000L));
        registerFixedMixture(MaterialCatalog.LINING_MIX, lining);
        registerFixedMixture(MaterialCatalog.FIRED_LINING, lining);
        // One cured cubic metre: 1000 kg carbonate binder and 1800 kg quartz aggregate.
        registerFixedMixture(MaterialCatalog.CARBONATED_LIME_MORTAR, new MaterialLedger(Map.of(
                MaterialLot.fixed(MaterialCatalog.CALCIUM_CARBONATE), 1_000_000_000_000L,
                MaterialLot.fixed(MaterialCatalog.SILICON_DIOXIDE), 1_800_000_000_000L)));

        registerFixedMixture(MaterialCatalog.QUARTZ_ORE, new MaterialLedger(Map.of(
                MaterialLot.fixed(MaterialCatalog.QUARTZ), MaterialManifest.QUARTZ_PER_ORE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.CALCITE), MaterialManifest.QUARTZ_GANGUE_PER_ORE_MICROGRAMS)));
        registerFixedMixture(MaterialCatalog.CALCITE_ORE, new MaterialLedger(Map.of(
                MaterialLot.fixed(MaterialCatalog.CALCITE), MaterialManifest.CALCITE_PER_ORE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.QUARTZ), MaterialManifest.CALCITE_GANGUE_PER_ORE_MICROGRAMS)));
        registerFixedMixture(MaterialCatalog.HALITE_ORE, new MaterialLedger(Map.of(
                MaterialLot.fixed(MaterialCatalog.HALITE), MaterialManifest.HALITE_PER_ORE_MICROGRAMS,
                MaterialLot.fixed(MaterialCatalog.GYPSUM), MaterialManifest.HALITE_GANGUE_PER_ORE_MICROGRAMS)));
    }

    private MaterialDefinitions() {
    }

    /** Forces the reviewed built-in catalog to initialize without resolving deferred item/block holders. */
    public static void bootstrap() {
        // Deliberately empty; class initialization installs only pure data definitions.
    }

    public static MaterialIdentity identity(String path, MaterialKind kind, String grade) {
        return identity(path, kind, grade, "astratech");
    }

    public static MaterialIdentity identity(String path, MaterialKind kind, String grade, String namespace) {
        return new MaterialIdentity(ResourceLocation.fromNamespaceAndPath(namespace, path), kind, grade);
    }

    public static MaterialIdentity pureElement(String elementId) {
        if (ElementCatalog.all().stream().noneMatch(element -> element.materialId().equals(elementId))) {
            throw new IllegalArgumentException("Unknown element material ID: " + elementId);
        }
        return identity(elementId, MaterialKind.ELEMENT, "pure");
    }

    public static synchronized void registerElement(MaterialIdentity identity, String elementId) {
        requireKind(identity, MaterialKind.ELEMENT);
        if (ElementCatalog.all().stream().noneMatch(element -> element.materialId().equals(elementId))) {
            throw new IllegalArgumentException("Unknown element material ID: " + elementId);
        }
        register(identity, 1L, pure(elementId, 1L), null, null);
    }

    /** Registers a fixed formula at an exact integer-microgram basis. */
    public static synchronized void registerCompound(MaterialIdentity identity, long basisMicrograms,
                                                     MaterialComposition basisComposition) {
        requireKind(identity, MaterialKind.COMPOUND);
        if (basisComposition == null || basisComposition.totalMicrograms() != basisMicrograms || basisMicrograms <= 0) {
            throw new IllegalArgumentException("A compound needs a positive exact formula mass basis");
        }
        register(identity, basisMicrograms, basisComposition, null, null);
    }

    /** Registers a compound together with its reviewed formula/counting-object and molar-mass basis. */
    static synchronized void registerCompound(MaterialFormulaBasis formulaBasis) {
        if (formulaBasis == null) {
            throw new IllegalArgumentException("A reviewed compound formula basis cannot be null");
        }
        register(formulaBasis.identity(), formulaBasis.microgramsPerMole(), formulaBasis.formulaComposition(),
                null, formulaBasis);
    }

    public static synchronized void registerMixture(MaterialIdentity identity) {
        requireKind(identity, MaterialKind.MIXTURE);
        register(identity, 0L, null, null, null);
    }

    /** Registers a fixed mixture's reviewed constituent lot. The lot may be repacked only without losing identities. */
    public static synchronized void registerFixedMixture(MaterialIdentity identity, MaterialLedger constituents) {
        requireKind(identity, MaterialKind.MIXTURE);
        if (constituents == null || constituents.amountsMicrograms().isEmpty()) {
            throw new IllegalArgumentException("A fixed mixture needs a nonempty constituent ledger");
        }
        register(identity, 0L, null, null, null);
        MaterialLot lot = new MaterialLot(identity, constituents);
        register(identity, 0L, null, lot, null);
    }

    public static synchronized boolean contains(MaterialIdentity identity) {
        return DEFINITIONS.containsKey(identity);
    }

    public static synchronized List<MaterialIdentity> all() {
        return DEFINITIONS.keySet().stream().sorted(Comparator.comparing(MaterialIdentity::key)).toList();
    }

    /** Returns an immutable catalog view without exposing the mutable registration table. */
    public static synchronized Optional<MaterialDefinition> definition(MaterialIdentity identity) {
        Definition definition = DEFINITIONS.get(identity);
        if (identity == null || definition == null) {
            return Optional.empty();
        }
        return Optional.of(new MaterialDefinition(identity, definition.basisMicrograms(),
                Optional.ofNullable(definition.basisComposition()), Optional.ofNullable(definition.defaultLot()),
                definition.formulaBasis() == null ? OptionalLong.empty()
                        : OptionalLong.of(definition.formulaBasis().microgramsPerMole())));
    }

    /** Returns the reviewed formula, count object, molar mass, and one-mole elemental vector. */
    public static synchronized Optional<MaterialFormulaBasis> formulaBasis(MaterialIdentity identity) {
        Definition definition = DEFINITIONS.get(identity);
        return definition == null ? Optional.empty() : Optional.ofNullable(definition.formulaBasis());
    }

    /** Returns the elemental atom vector for an exact number of one identity's counted particles. */
    public static ElementParticleVector elementalParticleVector(MaterialIdentity identity, ParticleCount particles) {
        if (identity == null || particles == null || !contains(identity)) {
            throw new IllegalArgumentException("Unknown material identity or null particle count");
        }
        if (particles.isZero()) {
            return ElementParticleVector.ZERO;
        }
        if (identity.kind() == MaterialKind.ELEMENT) {
            MaterialComposition elementBasis = basisComposition(identity).orElseThrow(() ->
                    new IllegalArgumentException("Element has no registered particle identity: " + identity.key()));
            if (elementBasis.elements().size() != 1 || elementBasis.totalMicrograms() != 1) {
                throw new IllegalArgumentException("Element identity has an invalid registered basis: " + identity.key());
            }
            String elementId = elementBasis.elements().keySet().iterator().next();
            return new ElementParticleVector(Map.of(elementId, particles.toBigInteger()));
        }
        MaterialFormulaBasis basis = formulaBasis(identity).orElseThrow(() ->
                new IllegalArgumentException("Material has no fixed formula particle basis: " + identity.key()));
        return basis.atomsPerCountingUnit().times(particles.toBigInteger());
    }

    public static synchronized Optional<MaterialLot> defaultLot(MaterialIdentity identity) {
        Definition definition = DEFINITIONS.get(identity);
        if (definition == null) {
            return Optional.empty();
        }
        if (definition.defaultLot() != null) {
            return Optional.of(definition.defaultLot());
        }
        return identity.kind() == MaterialKind.MIXTURE ? Optional.empty() : Optional.of(MaterialLot.fixed(identity));
    }

    /** Reviewed compound molar mass in µg/mol; elements and mixtures intentionally have no basis. */
    public static synchronized OptionalLong formulaBasisMicrograms(MaterialIdentity identity) {
        MaterialFormulaBasis basis = formulaBasis(identity).orElse(null);
        return basis == null ? OptionalLong.empty() : OptionalLong.of(basis.microgramsPerMole());
    }

    /**
     * Returns the bounded, nearest-integer particle count for one standard mass unit when the identity
     * has a single registered counting object and molar-mass basis. Exact half-integers round upward.
     */
    public static synchronized Optional<ParticleCount> standardUnitParticleCount(MaterialIdentity identity,
                                                                                   long unitMassMicrograms) {
        if (identity == null || unitMassMicrograms <= 0 || !DEFINITIONS.containsKey(identity)) {
            return Optional.empty();
        }

        BigInteger numerator;
        BigInteger denominator;
        if (identity.kind() == MaterialKind.ELEMENT) {
            MaterialComposition elementBasis = basisComposition(identity).orElse(null);
            if (elementBasis == null || elementBasis.elements().size() != 1
                    || elementBasis.totalMicrograms() != 1) {
                return Optional.empty();
            }
            String elementId = elementBasis.elements().keySet().iterator().next();
            long nanogramsPerMole;
            try {
                nanogramsPerMole = AtomicMassBasis.nanogramsPerMole(elementId);
            } catch (IllegalArgumentException exception) {
                return Optional.empty();
            }
            numerator = BigInteger.valueOf(unitMassMicrograms).multiply(BigInteger.valueOf(1_000L))
                    .multiply(ParticleCount.N_A);
            denominator = BigInteger.valueOf(nanogramsPerMole);
        } else if (identity.kind() == MaterialKind.COMPOUND) {
            MaterialFormulaBasis basis = formulaBasis(identity).orElse(null);
            if (basis == null) {
                return Optional.empty();
            }
            numerator = BigInteger.valueOf(unitMassMicrograms).multiply(ParticleCount.N_A);
            denominator = BigInteger.valueOf(basis.microgramsPerMole());
        } else {
            return Optional.empty();
        }

        return boundedRoundedInteger(numerator, denominator).map(ParticleCount::ofParticles);
    }

    /** Rounds a positive rational half-up and rejects results outside the persisted integer bound. */
    private static Optional<BigInteger> boundedRoundedInteger(BigInteger numerator, BigInteger denominator) {
        if (numerator.signum() <= 0 || denominator.signum() <= 0) {
            return Optional.empty();
        }
        BigInteger[] quotientAndRemainder = numerator.divideAndRemainder(denominator);
        BigInteger rounded = quotientAndRemainder[0];
        if (quotientAndRemainder[1].shiftLeft(1).compareTo(denominator) >= 0) {
            rounded = rounded.add(BigInteger.ONE);
        }
        return rounded.signum() > 0 && rounded.bitLength() <= MAX_STANDARD_PARTICLE_COUNT_BITS
                ? Optional.of(rounded) : Optional.empty();
    }

    /** Smallest exact integer-microgram composition increment for a reviewed compound formula. */
    public static synchronized OptionalLong formulaQuantumMicrograms(MaterialIdentity identity) {
        MaterialFormulaBasis basis = formulaBasis(identity).orElse(null);
        return basis == null ? OptionalLong.empty() : OptionalLong.of(basis.minimumExactMassQuantumMicrograms());
    }

    /** Returns amount of substance for a known fixed compound; mixtures and elements need a more specific basis. */
    public static synchronized Optional<BigDecimal> moles(MaterialLot lot, long amountMicrograms) {
        if (lot == null || amountMicrograms <= 0 || lot.identity().kind() != MaterialKind.COMPOUND) {
            return Optional.empty();
        }
        MaterialFormulaBasis basis = formulaBasis(lot.identity()).orElse(null);
        if (basis == null) {
            return Optional.empty();
        }
        return Optional.of(BigDecimal.valueOf(amountMicrograms)
                .divide(BigDecimal.valueOf(basis.microgramsPerMole()), MathContext.DECIMAL128));
    }

    public static synchronized Optional<MaterialComposition> basisComposition(MaterialIdentity identity) {
        Definition definition = DEFINITIONS.get(identity);
        return definition == null || definition.basisComposition() == null
                ? Optional.empty() : Optional.of(definition.basisComposition());
    }

    public static synchronized Optional<MaterialComposition> findComposition(MaterialIdentity identity,
                                                                               long amountMicrograms) {
        if (identity == null || amountMicrograms < 0) {
            return Optional.empty();
        }
        Definition definition = DEFINITIONS.get(identity);
        if (definition == null || definition.kind() == MaterialKind.MIXTURE || definition.basisComposition() == null) {
            return Optional.empty();
        }
        if (amountMicrograms % definition.basisMicrograms() != 0) {
            return Optional.empty();
        }
        try {
            return Optional.of(definition.basisComposition().times(amountMicrograms / definition.basisMicrograms()));
        } catch (ArithmeticException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    public static MaterialComposition composition(MaterialIdentity identity, long amountMicrograms) {
        return findComposition(identity, amountMicrograms).orElseThrow(() -> new IllegalArgumentException(
                "Unknown identity or quantity has no explicit elemental definition: "
                        + (identity == null ? "null" : identity.key()) + " / " + amountMicrograms + " micrograms"));
    }

    public static MaterialComposition composition(MaterialLot lot, long amountMicrograms) {
        try {
            return composition(lot, amountMicrograms, 0);
        } catch (IllegalArgumentException exception) {
            MaterialLot exact = rescaleLot(lot, amountMicrograms);
            return composition(exact, amountMicrograms, 0);
        }
    }

    /** Alias for a fully specified one-off mixture identity; each actual batch still arrives as a MaterialLot. */
    public static void registerMixture(MaterialIdentity identity, MaterialLedger exactConstituents) {
        registerFixedMixture(identity, exactConstituents);
    }

    public static MaterialIdentity calciteIdentity() {
        // Calcite is the canonical mineral phase of calcium carbonate here; no duplicate chemical identity is registered.
        return MaterialCatalog.CALCIUM_CARBONATE;
    }

    /**
     * Creates a batch lot at one exact mass. Off-formula compound quantities store their apportioned element vector
     * as constituents, so later scaling and repacking never re-apportion the remainder.
     */
    public static MaterialLot lot(MaterialIdentity identity, long amountMicrograms) {
        if (identity == null || amountMicrograms <= 0 || !contains(identity)) {
            throw new IllegalArgumentException("Unknown identity or nonpositive lot amount");
        }
        Definition definition;
        synchronized (MaterialDefinitions.class) {
            definition = DEFINITIONS.get(identity);
        }
        if (definition.kind() == MaterialKind.ELEMENT) {
            return MaterialLot.fixed(identity);
        }
        if (definition.kind() == MaterialKind.MIXTURE) {
            MaterialLot defaultLot = defaultLot(identity).orElseThrow(() ->
                    new IllegalArgumentException("Variable mixture requires its actual batch ledger: " + identity.key()));
            if (defaultLot.constituents().totalMicrograms() == amountMicrograms) {
                return defaultLot;
            }
            return new MaterialLot(identity, apportionLedger(defaultLot.constituents(), amountMicrograms));
        }
        if (amountMicrograms % definition.basisMicrograms() == 0) {
            return MaterialLot.fixed(identity);
        }
        MaterialComposition vector = apportion(definition.basisComposition(), definition.basisMicrograms(), amountMicrograms);
        return new MaterialLot(identity, elementalLedger(vector.elements()));
    }

    /** Re-batches the supplied actual lot to an exact amount while retaining its identity and full constituent vector. */
    public static MaterialLot rescaleLot(MaterialLot source, long amountMicrograms) {
        if (source == null || amountMicrograms <= 0 || !contains(source.identity())) {
            throw new IllegalArgumentException("Unknown material lot or nonpositive amount");
        }
        long sourceBasis = source.basisMicrograms();
        if (amountMicrograms == sourceBasis) {
            return source;
        }
        if (source.identity().kind() == MaterialKind.ELEMENT) {
            return MaterialLot.fixed(source.identity());
        }
        if (source.identity().kind() == MaterialKind.COMPOUND && source.constituents().amountsMicrograms().isEmpty()) {
            return lot(source.identity(), amountMicrograms);
        }
        if (amountMicrograms % sourceBasis == 0) {
            return new MaterialLot(source.identity(), source.constituents().times(amountMicrograms / sourceBasis));
        }
        if (amountMicrograms > sourceBasis) {
            throw new IllegalArgumentException("A sampled material lot can only be enlarged by a whole-batch multiple: "
                    + source.identity().key());
        }
        return partitionLot(source, sourceBasis, amountMicrograms).portion();
    }

    /** A complementary, exact split of an actual lot; neither side is rebuilt from its default profile. */
    static LotPartition partitionLot(MaterialLot source, long sourceAmountMicrograms, long portionMicrograms) {
        if (source == null || sourceAmountMicrograms <= 0 || portionMicrograms <= 0
                || portionMicrograms >= sourceAmountMicrograms) {
            throw new IllegalArgumentException("Lot partition must leave positive amounts on both sides");
        }
        long basis = source.basisMicrograms();
        if (sourceAmountMicrograms % basis != 0) {
            throw new IllegalArgumentException("Actual lot amount is not a multiple of its stored batch basis");
        }
        if (source.identity().kind() == MaterialKind.ELEMENT) {
            return new LotPartition(MaterialLot.fixed(source.identity()), MaterialLot.fixed(source.identity()));
        }

        // A nested compound batch retains its actual sublots through the ledger path below.
        if (source.identity().kind() == MaterialKind.COMPOUND
                && source.constituents().amountsMicrograms().keySet().stream()
                        .allMatch(lot -> lot.identity().kind() == MaterialKind.ELEMENT)) {
            MaterialComposition actual = composition(source, sourceAmountMicrograms);
            MaterialComposition portion = apportionCompoundPartition(source.identity(), actual, portionMicrograms);
            return new LotPartition(
                    new MaterialLot(source.identity(), elementalLedger(portion.elements())),
                    new MaterialLot(source.identity(), elementalLedger(actual.minus(portion).elements())));
        }

        MaterialLedger actualContents;
        if (!source.constituents().amountsMicrograms().isEmpty()) {
            actualContents = source.constituents().times(sourceAmountMicrograms / basis);
        } else {
            MaterialComposition actual = composition(source, sourceAmountMicrograms);
            MaterialComposition portion = apportion(actual, sourceAmountMicrograms, portionMicrograms);
            MaterialComposition remainder = actual.minus(portion);
            return new LotPartition(
                    new MaterialLot(source.identity(), elementalLedger(portion.elements())),
                    new MaterialLot(source.identity(), elementalLedger(remainder.elements())));
        }

        MaterialLedger.Partition contents = actualContents.partition(portionMicrograms);
        if (contents.portion().amountsMicrograms().isEmpty() || contents.remainder().amountsMicrograms().isEmpty()) {
            throw new IllegalStateException("A nonempty mixture partition lost one of its constituent sides");
        }
        return new LotPartition(new MaterialLot(source.identity(), contents.portion()),
                new MaterialLot(source.identity(), contents.remainder()));
    }

    /** Allocates the actual element vector within the formula bounds of both complementary portions. */
    private static MaterialComposition apportionCompoundPartition(MaterialIdentity identity,
                                                                  MaterialComposition actual, long portionMass) {
        Definition definition;
        synchronized (MaterialDefinitions.class) {
            definition = DEFINITIONS.get(identity);
        }
        long sourceMass = actual.totalMicrograms();
        long remainderMass = sourceMass - portionMass;
        BigInteger formulaMass = BigInteger.valueOf(definition.basisMicrograms());
        BigInteger source = BigInteger.valueOf(sourceMass);
        BigInteger target = BigInteger.valueOf(portionMass);
        // These are exactly the existing validConstituents bounds, including exact formula multiples.
        long portionSlack = portionMass % definition.basisMicrograms() == 0 ? 0 : 1;
        long remainderSlack = remainderMass % definition.basisMicrograms() == 0 ? 0 : 1;
        record BoundedElement(String id, long lower, long upper, BigInteger deficit) { }
        List<BoundedElement> elements = new ArrayList<>();
        long allocated = 0;
        for (Map.Entry<String, Long> entry : definition.basisComposition().elements().entrySet()) {
            BigInteger weight = BigInteger.valueOf(entry.getValue());
            long portionFloor = target.multiply(weight).divide(formulaMass).longValueExact();
            long remainderFloor = BigInteger.valueOf(remainderMass).multiply(weight).divide(formulaMass).longValueExact();
            long original = actual.elements().getOrDefault(entry.getKey(), 0L);
            long lower = Math.max(portionFloor, original - Math.addExact(remainderFloor, remainderSlack));
            long upper = Math.min(Math.addExact(portionFloor, portionSlack), original - remainderFloor);
            if (lower > upper) {
                throw new IllegalArgumentException("Compound partition cannot retain both formula bounds: " + identity.key());
            }
            elements.add(new BoundedElement(entry.getKey(), lower, upper,
                    target.multiply(BigInteger.valueOf(original)).subtract(source.multiply(BigInteger.valueOf(lower)))));
            allocated = Math.addExact(allocated, lower);
        }
        long remaining = Math.subtractExact(portionMass, allocated);
        elements.sort(Comparator.comparing(BoundedElement::deficit).reversed().thenComparing(BoundedElement::id));
        Map<String, Long> result = new LinkedHashMap<>();
        for (BoundedElement element : elements) {
            long amount = element.lower();
            if (remaining > 0 && amount < element.upper()) {
                amount++;
                remaining--;
            }
            if (amount > 0) result.put(element.id(), amount);
        }
        if (remaining != 0) {
            throw new IllegalArgumentException("Compound partition has no complementary integer allocation: " + identity.key());
        }
        return new MaterialComposition(result);
    }

    static MaterialComposition composition(MaterialLot lot, long amountMicrograms, int depth) {
        if (depth > MAX_LOT_DEPTH || lot == null || amountMicrograms < 0 || !contains(lot.identity())) {
            throw new IllegalArgumentException("Unknown material lot, invalid amount, or excessive nesting");
        }
        if (!lot.constituents().amountsMicrograms().isEmpty()) {
            long basis = lot.constituents().totalMicrograms();
            if (amountMicrograms % basis != 0) {
                throw new IllegalArgumentException("Material amount is not an exact multiple of lot basis: " + lot.stableKey());
            }
            return lot.constituents().elementalComposition(depth + 1).times(amountMicrograms / basis);
        }
        Definition definition;
        synchronized (MaterialDefinitions.class) {
            definition = DEFINITIONS.get(lot.identity());
        }
        if (definition == null || definition.kind() == MaterialKind.MIXTURE || definition.basisComposition() == null) {
            throw new IllegalArgumentException("Mixture lot must carry explicit constituents: " + lot.identity().key());
        }
        if (amountMicrograms % definition.basisMicrograms() != 0) {
            throw new IllegalArgumentException("A formula identity needs an exact formula-mass multiple or an explicit lot ledger: "
                    + lot.identity().key() + " / " + amountMicrograms);
        }
        return definition.basisComposition().times(amountMicrograms / definition.basisMicrograms());
    }

    /** Builds a one-unit lot by apportioning the fixed formula vector once and retaining that exact ledger. */
    public static MaterialLot standardUnitLot(MaterialIdentity identity, long unitMassMicrograms) {
        return lot(identity, unitMassMicrograms);
    }

    static MaterialLedger apportionLedger(MaterialLedger source, long targetMassMicrograms) {
        long sourceMass = source.totalMicrograms();
        if (sourceMass <= 0 || targetMassMicrograms <= 0) {
            throw new IllegalArgumentException("Cannot apportion an empty material ledger");
        }
        record Part(MaterialLot lot, long amount, BigInteger remainder) { }
        List<Part> parts = new ArrayList<>();
        BigInteger target = BigInteger.valueOf(targetMassMicrograms);
        BigInteger denominator = BigInteger.valueOf(sourceMass);
        long allocated = 0;
        for (Map.Entry<MaterialLot, Long> entry : source.amountsMicrograms().entrySet()) {
            BigInteger numerator = target.multiply(BigInteger.valueOf(entry.getValue()));
            BigInteger[] division = numerator.divideAndRemainder(denominator);
            long amount = division[0].longValueExact();
            parts.add(new Part(entry.getKey(), amount, division[1]));
            allocated = Math.addExact(allocated, amount);
        }
        long remaining = Math.subtractExact(targetMassMicrograms, allocated);
        parts.sort(Comparator.comparing(Part::remainder).reversed().thenComparing(part -> part.lot().stableKey()));
        if (remaining > parts.size()) {
            throw new IllegalStateException("Largest-remainder allocation exceeded its source entries");
        }
        Map<MaterialLot, Long> result = new LinkedHashMap<>();
        for (int index = 0; index < parts.size(); index++) {
            Part part = parts.get(index);
            long amount = part.amount() + (index < remaining ? 1L : 0L);
            if (amount > 0) {
                MaterialLot rebased = rescaleLot(part.lot(), amount);
                result.merge(rebased, amount, Math::addExact);
            }
        }
        return new MaterialLedger(result);
    }

    static long basisMicrograms(MaterialLot lot) {
        if (!lot.constituents().amountsMicrograms().isEmpty()) {
            return lot.constituents().totalMicrograms();
        }
        synchronized (MaterialDefinitions.class) {
            Definition definition = DEFINITIONS.get(lot.identity());
            if (definition == null || definition.kind() == MaterialKind.MIXTURE) {
                throw new IllegalArgumentException("Material lot has no fixed basis: " + lot.identity().key());
            }
            return definition.basisMicrograms();
        }
    }

    static boolean validAmount(MaterialLot lot, long amountMicrograms) {
        if (amountMicrograms <= 0) {
            return false;
        }
        try {
            // Validation must inspect only the lot's stored constituents. The public
            // composition view can rescale an off-formula quantity transiently, which
            // must not make a fixed compound appear canonical inside a persistent ledger.
            composition(lot, amountMicrograms, 0);
            return true;
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return false;
        }
    }

    static MaterialLot canonicalLedgerLot(MaterialLot lot, long amountMicrograms) {
        return validAmount(lot, amountMicrograms) ? lot : rescaleLot(lot, amountMicrograms);
    }

    static boolean validConstituents(MaterialIdentity identity, MaterialLedger constituents) {
        if (constituents.amountsMicrograms().isEmpty()) {
            return identity.kind() != MaterialKind.MIXTURE;
        }
        MaterialComposition actual;
        try {
            actual = constituents.elementalComposition();
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return false;
        }
        long mass = constituents.totalMicrograms();
        if (actual.totalMicrograms() != mass) {
            return false;
        }
        if (identity.kind() == MaterialKind.ELEMENT) {
            return actual.elements().equals(Map.of(identity.materialId().getPath(), mass));
        }
        if (identity.kind() == MaterialKind.MIXTURE) {
            return true;
        }
        Definition definition;
        synchronized (MaterialDefinitions.class) {
            definition = DEFINITIONS.get(identity);
        }
        if (definition == null || definition.basisComposition() == null) {
            return false;
        }
        if (mass % definition.basisMicrograms() == 0) {
            return actual.equals(definition.basisComposition().times(mass / definition.basisMicrograms()));
        }
        // Sub-formula lots may differ by one microgram per element; that remainder is stored in the lot itself.
        for (Map.Entry<String, Long> element : definition.basisComposition().elements().entrySet()) {
            BigInteger[] division = BigInteger.valueOf(mass).multiply(BigInteger.valueOf(element.getValue()))
                    .divideAndRemainder(BigInteger.valueOf(definition.basisMicrograms()));
            long value = actual.elements().getOrDefault(element.getKey(), 0L);
            long floor = division[0].longValueExact();
            if (value != floor && value != Math.addExact(floor, 1L)) {
                return false;
            }
        }
        return actual.elements().keySet().stream().allMatch(definition.basisComposition().elements()::containsKey);
    }

    private static synchronized void register(MaterialIdentity identity, long basisMicrograms,
                                              MaterialComposition basisComposition, MaterialLot defaultLot,
                                              MaterialFormulaBasis formulaBasis) {
        if (identity == null) {
            throw new IllegalArgumentException("Material identity cannot be null");
        }
        if (formulaBasis != null && (!identity.equals(formulaBasis.identity())
                || formulaBasis.microgramsPerMole() != basisMicrograms
                || !formulaBasis.formulaComposition().equals(basisComposition))) {
            throw new IllegalArgumentException("Formula basis does not match its registered definition: " + identity.key());
        }
        Definition definition = new Definition(identity.kind(), basisMicrograms, basisComposition, defaultLot, formulaBasis);
        Definition previous = DEFINITIONS.get(identity);
        if (previous != null) {
            if (previous.kind() != definition.kind() || previous.basisMicrograms() != definition.basisMicrograms()
                    || !java.util.Objects.equals(previous.basisComposition(), definition.basisComposition())
                    || !java.util.Objects.equals(previous.formulaBasis(), definition.formulaBasis())
                    || (previous.defaultLot() != null && defaultLot != null && !previous.defaultLot().equals(defaultLot))) {
                throw new IllegalStateException("Conflicting material definition for " + identity.key());
            }
            if (previous.defaultLot() == null && defaultLot != null) {
                DEFINITIONS.put(identity, definition);
            }
            return;
        }
        if (DEFINITIONS.size() >= MAX_DEFINITIONS) {
            throw new IllegalStateException("Material definition limit reached: " + MAX_DEFINITIONS);
        }
        DEFINITIONS.put(identity, definition);
    }

    private static void registerFormula(String path, String grade, String formula, String countingObject,
                                        long microgramsPerMole, Map<String, Long> elementMassesPerMole,
                                        Map<String, Long> atomsPerCountingUnit) {
        MaterialIdentity identity = identity(path, MaterialKind.COMPOUND, grade);
        MaterialComposition composition = new MaterialComposition(elementMassesPerMole);
        registerCompound(new MaterialFormulaBasis(identity, formula, countingObject, microgramsPerMole,
                composition, atomsPerCountingUnit));
    }

    private static MaterialLedger elementalLedger(Map<String, Long> elements) {
        Map<MaterialLot, Long> lots = new LinkedHashMap<>();
        elements.forEach((element, amount) -> lots.put(MaterialLot.fixed(pureElement(element)), amount));
        return new MaterialLedger(lots);
    }

    private static MaterialComposition pure(String elementId, long mass) {
        return new MaterialComposition(Map.of(elementId, mass));
    }

    public static MaterialIdentity identityFor(String path, MaterialKind kind, String grade) {
        return identity(path, kind, grade);
    }

    private static void requireKind(MaterialIdentity identity, MaterialKind kind) {
        if (identity == null || identity.kind() != kind) {
            throw new IllegalArgumentException("Expected " + kind + " identity, got "
                    + (identity == null ? "null" : identity.key()));
        }
    }

    private static MaterialComposition apportion(MaterialComposition basis, long basisMicrograms, long amountMicrograms) {
        if (amountMicrograms < 0 || basisMicrograms <= 0) {
            throw new IllegalArgumentException("Invalid material mass amount");
        }
        if (amountMicrograms == 0) {
            return MaterialComposition.ZERO;
        }
        Map<String, Long> apportioned = new LinkedHashMap<>();
        List<Remainder> remainders = new ArrayList<>();
        long allocated = 0;
        BigInteger amount = BigInteger.valueOf(amountMicrograms);
        BigInteger denominator = BigInteger.valueOf(basisMicrograms);
        for (Map.Entry<String, Long> entry : basis.elements().entrySet()) {
            BigInteger[] division = amount.multiply(BigInteger.valueOf(entry.getValue())).divideAndRemainder(denominator);
            long whole = division[0].longValueExact();
            apportioned.put(entry.getKey(), whole);
            allocated = Math.addExact(allocated, whole);
            remainders.add(new Remainder(entry.getKey(), division[1]));
        }
        long remainder = amountMicrograms - allocated;
        remainders.sort(Comparator.comparing(Remainder::remainder).reversed().thenComparing(Remainder::elementId));
        if (remainder > remainders.size()) {
            throw new IllegalStateException("Largest-remainder apportionment exceeded its element count");
        }
        for (int index = 0; index < remainder; index++) {
            String element = remainders.get(index).elementId();
            apportioned.put(element, Math.addExact(apportioned.get(element), 1));
        }
        apportioned.entrySet().removeIf(entry -> entry.getValue() == 0);
        return new MaterialComposition(apportioned);
    }

    private record Definition(MaterialKind kind, long basisMicrograms, MaterialComposition basisComposition,
                              MaterialLot defaultLot, MaterialFormulaBasis formulaBasis) {
    }

    record LotPartition(MaterialLot portion, MaterialLot remainder) {
        LotPartition {
            if (portion == null || remainder == null) {
                throw new IllegalArgumentException("Lot partition cannot contain null sides");
            }
        }
    }

    private record Remainder(String elementId, BigInteger remainder) {
    }
}
