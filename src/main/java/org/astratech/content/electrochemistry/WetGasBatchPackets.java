package org.astratech.content.electrochemistry;


import org.astratech.material.MaterialStackData;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.GasBatchPackets.Species;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialForms.Seal;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/**
 * Strict binary wet gas; source water remains actual matter and never grants a dry-gas credential.
 * Fresh 1 mmol carrier doses use 47400 Pa reference water vapour at 80°C and 101325 Pa total:
 * 878.998609 µmol water rounds to 879 µmol, or 15822 µg. This ideal model omits water activity,
 * dissolution, mist and contact reactions; it does not measure humidity or grant chemical certification.
 */
public final class WetGasBatchPackets {
    public static final int VERSION = 2;
    public static final String MODEL = "binary_wet_diaphragm_80c_v2";
    public static final long WATER_PER_GAS_DOSE = 15_822L;
    public static final int REFERENCE_TEMPERATURE_MILLIKELVIN = 353_150;
    public static final long REFERENCE_PRESSURE_PASCALS = 101_325L;
    public static final ResourceLocation PRODUCER = GasBatchPackets.ELECTROLYSIS;

    private WetGasBatchPackets() { }

    /** The actual carrying water can vary after complementary integer splits; no default water is substituted. */
    public record Batch(Species species, MaterialLedger gasLedger, MaterialLedger waterLedger) {
        public Batch {
            if (species != Species.HYDROGEN && species != Species.CHLORINE
                    || gasLedger == null || waterLedger == null || gasLedger.amountsMicrograms().isEmpty()
                    || gasLedger.amountsMicrograms().keySet().stream().anyMatch(lot -> !lot.identity().equals(species.identity()))
                    || waterLedger.amountsMicrograms().keySet().stream().anyMatch(lot -> !lot.identity().equals(MaterialCatalog.WATER))) {
                throw new IllegalArgumentException("Expected one binary wet H2 or Cl2 batch with its actual water");
            }
            String element = species == Species.HYDROGEN ? "hydrogen" : "chlorine";
            if (!gasLedger.elementalComposition().elements().equals(Map.of(element, gasLedger.totalMicrograms()))) {
                throw new IllegalArgumentException("Wet gas species and actual formula disagree");
            }
            waterLedger.elementalComposition();
            gasLedger.plus(waterLedger); // Preflight total mass, entry count and nested actual lots.
        }
        public MaterialLedger ledger() { return gasLedger.plus(waterLedger); }
        public long gasMicrograms() { return gasLedger.totalMicrograms(); }
        public long waterMicrograms() { return waterLedger.totalMicrograms(); }
        public long molesNumerator() { return gasMicrograms() / gcd(gasMicrograms(), species.microgramsPerMole()); }
        public long molesDenominator() { return species.microgramsPerMole() / gcd(gasMicrograms(), species.microgramsPerMole()); }
        public ResourceLocation producer() { return PRODUCER; }
    }

    public static ItemStack create(Species species, MaterialLedger actualGas, MaterialLedger actualWater) {
        Batch batch = new Batch(species, actualGas, actualWater);
        ItemStack packet = ImpurityMaterials.create(batch.ledger(), Seal.WET_GAS);
        MaterialStackData.setCustomData(packet, sidecar(batch));
        return packet;
    }

    /** Recognizes the envelope, including malformed envelopes which must be rejected by the strict parser. */
    public static boolean isPacket(ItemStack packet) {
        if (packet == null || packet.isEmpty() || !MaterialStackData.hasCustomData(packet)) return false;
        CompoundTag tag = MaterialStackData.customData(packet);
        return tag.contains("WetGasPacketVersion") || tag.contains("WetGasBatch");
    }

    public static Batch require(ItemStack packet) {
        if (packet == null || packet.isEmpty() || packet.getCount() != 1 || !MaterialStackData.hasCustomData(packet)) {
            throw new IllegalArgumentException("Expected one explicitly collected wet-gas packet");
        }
        CompoundTag data = MaterialStackData.customData(packet);
        if (!data.getAllKeys().equals(Set.of("WetGasPacketVersion", "WetGasBatch"))
                || !data.contains("WetGasPacketVersion", Tag.TAG_INT) || data.getInt("WetGasPacketVersion") != VERSION
                || !data.contains("WetGasBatch", Tag.TAG_COMPOUND)) {
            throw new IllegalArgumentException("Unknown wet-gas envelope");
        }
        CompoundTag stored = data.getCompound("WetGasBatch");
        Species species = switch (stored.getString("Species")) {
            case "H2" -> Species.HYDROGEN;
            case "Cl2" -> Species.CHLORINE;
            default -> throw new IllegalArgumentException("Unknown wet-gas species");
        };
        MaterialLedger actual = ImpurityMaterials.sealedContents(packet, Seal.WET_GAS);
        Map<MaterialLot, Long> gas = new LinkedHashMap<>();
        Map<MaterialLot, Long> water = new LinkedHashMap<>();
        for (var entry : actual.amountsMicrograms().entrySet()) {
            if (entry.getKey().identity().equals(species.identity())) gas.put(entry.getKey(), entry.getValue());
            else if (entry.getKey().identity().equals(MaterialCatalog.WATER)) water.put(entry.getKey(), entry.getValue());
            else throw new IllegalArgumentException("Wet gas contains an undeclared species");
        }
        Batch batch = new Batch(species, MaterialLedger.of(gas), MaterialLedger.of(water));
        if (!data.equals(sidecar(batch))) throw new IllegalArgumentException("Unknown or inconsistent wet-gas state");
        return batch;
    }

    public static Batch require(ItemStack packet, Species species) {
        Batch batch = require(packet);
        if (batch.species() != species) throw new IllegalArgumentException("Wrong wet-gas feed species");
        return batch;
    }

    public static MaterialLedger ledger(ItemStack packet) { return require(packet).ledger(); }

    /** Split by dry species mass; carrying water uses floor allocation and every complementary microgram stays in the tail. */
    public static Split partition(ItemStack packet, long gasMicrograms) {
        Batch batch = require(packet);
        if (gasMicrograms <= 0 || gasMicrograms > batch.gasMicrograms()) {
            throw new IllegalArgumentException("Wet gas split must remain inside its source gas mass");
        }
        long waterMicrograms = BigInteger.valueOf(batch.waterMicrograms()).multiply(BigInteger.valueOf(gasMicrograms))
                .divide(BigInteger.valueOf(batch.gasMicrograms())).longValueExact();
        MaterialLedger.Partition gas = batch.gasLedger().partition(gasMicrograms);
        MaterialLedger.Partition water = batch.waterLedger().partition(waterMicrograms);
        return new Split(create(batch.species(), gas.portion(), water.portion()),
                gas.remainder().amountsMicrograms().isEmpty() ? ItemStack.EMPTY
                        : create(batch.species(), gas.remainder(), water.remainder()));
    }

    public record Split(ItemStack portion, ItemStack remainder) {
        public Split { portion = portion.copy(); remainder = remainder.copy(); }
        @Override public ItemStack portion() { return portion.copy(); }
        @Override public ItemStack remainder() { return remainder.copy(); }
    }

    private static CompoundTag sidecar(Batch batch) {
        CompoundTag gas = new CompoundTag();
        gas.putString("Species", batch.species().formula());
        gas.putString("Phase", "wet_gas");
        gas.putString("Model", MODEL);
        gas.putString("MassBasis", "project_game_formula_v1");
        gas.putLong("GasMassMicrograms", batch.gasMicrograms());
        gas.putLong("WaterMassMicrograms", batch.waterMicrograms());
        gas.putLong("TotalMassMicrograms", batch.ledger().totalMicrograms());
        gas.putLong("MicrogramsPerMole", batch.species().microgramsPerMole());
        gas.putLong("MolesNumerator", batch.molesNumerator());
        gas.putLong("MolesDenominator", batch.molesDenominator());
        gas.putInt("ReferenceTemperatureMilliKelvin", REFERENCE_TEMPERATURE_MILLIKELVIN);
        gas.putLong("ReferencePressurePascals", REFERENCE_PRESSURE_PASCALS);
        gas.putString("Process", PRODUCER.toString());
        gas.putInt("ProcessVersion", VERSION);
        CompoundTag data = new CompoundTag();
        data.putInt("WetGasPacketVersion", VERSION);
        data.put("WetGasBatch", gas);
        return data;
    }

    private static long gcd(long first, long second) {
        while (second != 0) { long next = first % second; first = second; second = next; }
        return first;
    }
}
