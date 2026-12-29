package org.astratech.content.electrochemistry;


import org.astratech.material.MaterialStackData;
import java.math.BigInteger;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialForms.Seal;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** Strict dry-gas evidence on the existing tare-free ledger packet; does not relax generic packet parsing. */
public final class GasBatchPackets {
    public static final int VERSION = 1;
    public static final int REFERENCE_TEMPERATURE_MILLIKELVIN = 293_150;
    public static final long REFERENCE_PRESSURE_PASCALS = 101_325L;
    public static final ResourceLocation ELECTROLYSIS = id("diaphragm_brine_electrolysis");
    public static final ResourceLocation CALCITE_ACID_DIGESTION = id("calcite_hydrochloric_acid_digestion");
    public static final ResourceLocation SILICON_CHLORINATION = id("silicon_chlorosilane_chlorination");
    public static final ResourceLocation SILICON_DEPOSITION = id("silicon_trichlorosilane_deposition");
    public static final ResourceLocation MOLTEN_ALUMINIUM_ELECTROLYSIS = id("molten_aluminium_electrolysis");

    private GasBatchPackets() { }

    public enum Species {
        HYDROGEN("H2", MaterialDefinitions.pureElement("hydrogen"), 2_000_000L, Map.of("hydrogen", 2_000_000L)),
        CHLORINE("Cl2", MaterialDefinitions.pureElement("chlorine"), 71_000_000L, Map.of("chlorine", 71_000_000L)),
        HYDROGEN_CHLORIDE("HCl", new MaterialIdentity(id("hydrogen_chloride"), MaterialKind.COMPOUND, "standard"),
                36_500_000L, Map.of("hydrogen", 1_000_000L, "chlorine", 35_500_000L)),
        CARBON_DIOXIDE("CO2", MaterialCatalog.CARBON_DIOXIDE, 44_000_000L,
                Map.of("carbon", 12_000_000L, "oxygen", 32_000_000L));

        private final String formula;
        private final MaterialIdentity identity;
        private final long microgramsPerMole;
        private final Map<String, Long> elementBasis;
        Species(String formula, MaterialIdentity identity, long microgramsPerMole, Map<String, Long> elementBasis) {
            this.formula = formula; this.identity = identity; this.microgramsPerMole = microgramsPerMole;
            this.elementBasis = elementBasis;
        }
        public String formula() { return formula; }
        public MaterialIdentity identity() { return identity; }
        public long microgramsPerMole() { return microgramsPerMole; }
    }

    /** Exact rational mol, including 1 µg tails; the reference state is bookkeeping, never a fluid-volume mapping. */
    public record Batch(Species species, ResourceLocation producer, MaterialLedger ledger) {
        public Batch {
            if (species == null || producer == null || ledger == null || !approvedProducer(species, producer)
                    || ledger.amountsMicrograms().size() != 1 || ledger.amountsMicrograms().keySet().stream()
                            .anyMatch(lot -> !lot.identity().equals(species.identity()))) {
                throw new IllegalArgumentException("Unknown gas species, producer or mixed gas payload");
            }
            long mass = ledger.totalMicrograms();
            Map<String, Long> actual = ledger.elementalComposition().elements();
            if (mass <= 0 || !species.elementBasis.keySet().containsAll(actual.keySet())) {
                throw new IllegalArgumentException("Gas contains an undeclared element");
            }
            for (var element : species.elementBasis.entrySet()) {
                BigInteger[] amount = BigInteger.valueOf(mass).multiply(BigInteger.valueOf(element.getValue()))
                        .divideAndRemainder(BigInteger.valueOf(species.microgramsPerMole()));
                long floor = amount[0].longValueExact();
                long value = actual.getOrDefault(element.getKey(), 0L);
                if (value < floor || value > Math.addExact(floor, amount[1].signum() == 0 ? 0L : 1L)) {
                    throw new IllegalArgumentException("Gas formula and actual element ledger disagree");
                }
            }
        }
        public long massMicrograms() { return ledger.totalMicrograms(); }
        public long molesNumerator() { return massMicrograms() / gcd(massMicrograms(), species.microgramsPerMole()); }
        public long molesDenominator() { return species.microgramsPerMole() / gcd(massMicrograms(), species.microgramsPerMole()); }
    }

    public static ItemStack createFromMass(Species species, long micrograms, ResourceLocation producer) {
        if (species == null || micrograms <= 0) throw new IllegalArgumentException("Gas mass must be positive");
        return create(species, MaterialLedger.of(MaterialDefinitions.lot(species.identity(), micrograms), micrograms), producer);
    }

    /** Keeps the supplied actual lot; complementary sampled tails must never be rebuilt from a default profile. */
    public static ItemStack create(Species species, MaterialLedger actual, ResourceLocation producer) {
        Batch batch = new Batch(species, producer, actual);
        ItemStack packet = ImpurityMaterials.create(actual, Seal.DRY_GAS);
        MaterialStackData.setCustomData(packet, sidecar(batch));
        return packet;
    }

    public static ItemStack create(Species species, long molecularMicromoles, ResourceLocation producer) {
        if (species == null || molecularMicromoles <= 0) throw new IllegalArgumentException("Gas quantity must be positive");
        BigInteger[] mass = BigInteger.valueOf(molecularMicromoles).multiply(BigInteger.valueOf(species.microgramsPerMole()))
                .divideAndRemainder(BigInteger.valueOf(1_000_000L));
        if (mass[1].signum() != 0) throw new IllegalArgumentException("Use an exact integer-microgram gas batch");
        return createFromMass(species, mass[0].longValueExact(), producer);
    }

    public static Batch require(ItemStack packet) {
        if (packet == null || packet.isEmpty() || packet.getCount() != 1 || !MaterialStackData.hasCustomData(packet)) {
            throw new IllegalArgumentException("Expected one explicitly collected dry-gas packet");
        }
        CompoundTag data = MaterialStackData.customData(packet);
        if (!data.getAllKeys().equals(Set.of("GasPacketVersion", "GasBatch"))
                || !data.contains("GasPacketVersion", Tag.TAG_INT) || data.getInt("GasPacketVersion") != VERSION
                || !data.contains("GasBatch", Tag.TAG_COMPOUND)) throw new IllegalArgumentException("Unknown gas packet data");
        CompoundTag stored = data.getCompound("GasBatch");
        Species species = null;
        for (Species candidate : Species.values()) {
            if (candidate.formula().equals(stored.getString("Species"))) species = candidate;
        }
        ResourceLocation producer = ResourceLocation.tryParse(stored.getString("Process"));
        Batch batch = new Batch(species, producer, ImpurityMaterials.sealedContents(packet, Seal.DRY_GAS));
        if (!data.equals(sidecar(batch))) throw new IllegalArgumentException("Unknown, wet or inconsistent gas state");
        return batch;
    }

    public static Batch require(ItemStack packet, Species expected) {
        Batch batch = require(packet);
        if (batch.species() != expected) throw new IllegalArgumentException("Wrong gas feed species");
        return batch;
    }

    public static MaterialLedger ledger(ItemStack packet) { return require(packet).ledger(); }

    public static Split partition(ItemStack packet, long portionMicrograms) {
        Batch batch = require(packet);
        if (portionMicrograms <= 0 || portionMicrograms > batch.massMicrograms()) {
            throw new IllegalArgumentException("Gas split must remain inside its source batch");
        }
        MaterialLedger.Partition split = batch.ledger().partition(portionMicrograms);
        return new Split(create(batch.species(), split.portion(), batch.producer()),
                split.remainder().amountsMicrograms().isEmpty() ? ItemStack.EMPTY
                        : create(batch.species(), split.remainder(), batch.producer()));
    }

    public record Split(ItemStack portion, ItemStack remainder) {
        public Split { portion = portion.copy(); remainder = remainder.copy(); }
        @Override public ItemStack portion() { return portion.copy(); }
        @Override public ItemStack remainder() { return remainder.copy(); }
    }

    private static CompoundTag sidecar(Batch batch) {
        CompoundTag gas = new CompoundTag();
        gas.putString("Species", batch.species().formula());
        gas.putString("Phase", "dry_gas");
        gas.putString("MassBasis", "project_game_formula_v1");
        gas.putLong("MassMicrograms", batch.massMicrograms());
        gas.putLong("MicrogramsPerMole", batch.species().microgramsPerMole());
        gas.putLong("MolesNumerator", batch.molesNumerator());
        gas.putLong("MolesDenominator", batch.molesDenominator());
        gas.putInt("ReferenceTemperatureMilliKelvin", REFERENCE_TEMPERATURE_MILLIKELVIN);
        gas.putLong("ReferencePressurePascals", REFERENCE_PRESSURE_PASCALS);
        gas.putString("Process", batch.producer().toString());
        gas.putInt("ProcessVersion", VERSION);
        CompoundTag data = new CompoundTag();
        data.putInt("GasPacketVersion", VERSION);
        data.put("GasBatch", gas);
        return data;
    }

    private static boolean approvedProducer(Species species, ResourceLocation producer) {
        return producer.equals(ELECTROLYSIS) && (species == Species.HYDROGEN || species == Species.CHLORINE)
                || producer.equals(CALCITE_ACID_DIGESTION) && species == Species.CARBON_DIOXIDE
                || producer.equals(MOLTEN_ALUMINIUM_ELECTROLYSIS) && species == Species.CARBON_DIOXIDE
                || producer.equals(SILICON_CHLORINATION) && species == Species.HYDROGEN
                || producer.equals(SILICON_DEPOSITION) && species == Species.HYDROGEN_CHLORIDE;
    }
    private static long gcd(long first, long second) {
        while (second != 0) { long remainder = first % second; first = second; second = remainder; }
        return first;
    }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
}
