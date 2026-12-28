package org.astratech.content.electrochemistry;


import org.astratech.material.MaterialStackData;
import java.math.BigInteger;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialForms.Seal;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;

/** Strict cooling-water packets for the controlled HCl absorber; generic water readers reject this sidecar. */
public final class ThermalWaterPackets {
    public static final int VERSION = 1;
    public static final String MODEL = "controlled_hcl_absorption_cooling_v1";
    public static final ResourceLocation PRODUCER = ElectrochemistryMaterials.id("hydrogen_chlorine_synthesis_absorption");
    public static final long COOLANT_MICROGRAMS = 1_500_000L;
    public static final int INLET_TEMPERATURE_MILLIKELVIN = 293_150;
    public static final int OUTLET_TEMPERATURE_MILLIKELVIN = 345_402;
    public static final long SPECIFIC_HEAT_JOULES_PER_KILOGRAM_KELVIN = 4_180L;
    public static final long HEAT_ABSORBED_MILLIJOULES = 327_620L;
    private static final BigInteger HEAT_DENOMINATOR = BigInteger.valueOf(1_000_000_000L);

    private ThermalWaterPackets() { }

    /** Validates one ordinary, unheated actual-water packet without accepting any custom sidecar. */
    public static MaterialLedger requireColdWater(ItemStack packet) {
        if (packet == null || packet.isEmpty() || packet.getCount() != 1
                || MaterialStackData.hasCustomData(packet) || isPacket(packet)) {
            throw new IllegalArgumentException("Expected one ordinary cold-water material packet");
        }
        MaterialLedger ledger = MaterialStackPacking.readCanonicalStack(packet);
        if (ledger.amountsMicrograms().isEmpty()
                || ledger.amountsMicrograms().keySet().stream()
                        .anyMatch(lot -> !lot.identity().equals(MaterialCatalog.WATER))) {
            throw new IllegalArgumentException("Cooling feed must contain actual pure water");
        }
        return ledger;
    }

    /** Splits a fixed coolant dose from its exact source lots and returns the untouched mass as a ledger packet. */
    public static CoolantSplit splitCoolant(ItemStack coldWater) {
        MaterialLedger source = requireColdWater(coldWater);
        if (source.totalMicrograms() < COOLANT_MICROGRAMS) {
            throw new IllegalArgumentException("Cooling feed must contain at least one full coolant dose");
        }
        MaterialLedger.Partition split = source.partition(COOLANT_MICROGRAMS);
        ItemStack remainder = split.remainder().amountsMicrograms().isEmpty()
                ? ItemStack.EMPTY : ImpurityMaterials.create(split.remainder());
        return new CoolantSplit(split.portion(), remainder);
    }

    /** Builds the one supported warm-water output; arbitrary heat, temperature and mass are not representable. */
    public static ItemStack createWarmWater(MaterialLedger exactSourceWater) {
        Batch batch = new Batch(exactSourceWater, INLET_TEMPERATURE_MILLIKELVIN,
                OUTLET_TEMPERATURE_MILLIKELVIN, HEAT_ABSORBED_MILLIJOULES);
        ItemStack packet = ImpurityMaterials.create(batch.sourceLedger(), Seal.WARM_WATER);
        MaterialStackData.setCustomData(packet, sidecar(batch));
        return packet;
    }

    /** Recognizes even malformed thermal envelopes so callers cannot downgrade them to ordinary water. */
    public static boolean isPacket(ItemStack packet) {
        if (packet == null || packet.isEmpty() || !MaterialStackData.hasCustomData(packet)) return false;
        CompoundTag data = MaterialStackData.customData(packet);
        return data.contains("ThermalWaterPacketVersion") || data.contains("ThermalWaterBatch");
    }

    public static Batch require(ItemStack packet) {
        if (packet == null || packet.isEmpty() || packet.getCount() != 1 || !MaterialStackData.hasCustomData(packet)) {
            throw new IllegalArgumentException("Expected one thermal-water packet");
        }
        CompoundTag data = MaterialStackData.customData(packet);
        if (!data.getAllKeys().equals(Set.of("ThermalWaterPacketVersion", "ThermalWaterBatch"))
                || !data.contains("ThermalWaterPacketVersion", Tag.TAG_INT)
                || data.getInt("ThermalWaterPacketVersion") != VERSION
                || !data.contains("ThermalWaterBatch", Tag.TAG_COMPOUND)) {
            throw new IllegalArgumentException("Unknown thermal-water envelope");
        }
        CompoundTag stored = data.getCompound("ThermalWaterBatch");
        if (!stored.getAllKeys().equals(Set.of("Model", "Producer", "ProcessVersion", "InputTemperatureMilliKelvin",
                "OutputTemperatureMilliKelvin", "HeatAbsorbedMilliJoules", "SpecificHeatJoulesPerKilogramKelvin",
                "MassMicrograms", "SourceLedger"))
                || !stored.contains("Model", Tag.TAG_STRING) || !stored.contains("Producer", Tag.TAG_STRING)
                || !stored.contains("ProcessVersion", Tag.TAG_INT)
                || !stored.contains("InputTemperatureMilliKelvin", Tag.TAG_INT)
                || !stored.contains("OutputTemperatureMilliKelvin", Tag.TAG_INT)
                || !stored.contains("HeatAbsorbedMilliJoules", Tag.TAG_LONG)
                || !stored.contains("SpecificHeatJoulesPerKilogramKelvin", Tag.TAG_LONG)
                || !stored.contains("MassMicrograms", Tag.TAG_LONG)
                || !stored.contains("SourceLedger", Tag.TAG_LIST)) {
            throw new IllegalArgumentException("Thermal-water fields are missing, mistyped or unknown");
        }
        if (!MODEL.equals(stored.getString("Model")) || VERSION != stored.getInt("ProcessVersion")
                || !PRODUCER.toString().equals(stored.getString("Producer"))) {
            throw new IllegalArgumentException("Unsupported thermal-water producer or model");
        }
        MaterialLedger source = MaterialLedger.CODEC.parse(NbtOps.INSTANCE, stored.get("SourceLedger")).result().orElseThrow();
        MaterialLedger actual = ImpurityMaterials.sealedContents(packet, Seal.WARM_WATER);
        Batch batch = new Batch(source, stored.getInt("InputTemperatureMilliKelvin"),
                stored.getInt("OutputTemperatureMilliKelvin"), stored.getLong("HeatAbsorbedMilliJoules"));
        if (!actual.equals(source) || stored.getLong("MassMicrograms") != source.totalMicrograms()
                || !data.equals(sidecar(batch))) {
            throw new IllegalArgumentException("Thermal-water ledger and heat state disagree");
        }
        return batch;
    }

    /** Strict read. MaterialStackPacking and WaterBatchPackets intentionally do not accept thermal water. */
    public static MaterialLedger ledger(ItemStack packet) {
        return require(packet).sourceLedger();
    }

    public record Batch(MaterialLedger sourceLedger, int inputTemperatureMilliKelvin,
                        int outputTemperatureMilliKelvin, long heatAbsorbedMilliJoules) {
        public Batch {
            if (sourceLedger == null || sourceLedger.totalMicrograms() != COOLANT_MICROGRAMS
                    || sourceLedger.amountsMicrograms().isEmpty()
                    || sourceLedger.amountsMicrograms().keySet().stream()
                            .anyMatch(lot -> !lot.identity().equals(MaterialCatalog.WATER))
                    || inputTemperatureMilliKelvin != INLET_TEMPERATURE_MILLIKELVIN
                    || outputTemperatureMilliKelvin != OUTLET_TEMPERATURE_MILLIKELVIN
                    || heatAbsorbedMilliJoules != HEAT_ABSORBED_MILLIJOULES
                    || roundedHeatMilliJoules(sourceLedger.totalMicrograms(), inputTemperatureMilliKelvin,
                            outputTemperatureMilliKelvin) != heatAbsorbedMilliJoules) {
                throw new IllegalArgumentException("Thermal-water batch is outside the fixed absorber heat model");
            }
        }
    }

    public record CoolantSplit(MaterialLedger portion, ItemStack remainder) {
        public CoolantSplit {
            if (portion == null || portion.totalMicrograms() != COOLANT_MICROGRAMS || remainder == null) {
                throw new IllegalArgumentException("Invalid coolant split");
            }
            remainder = remainder.copy();
        }

        @Override public ItemStack remainder() { return remainder.copy(); }
    }

    private static CompoundTag sidecar(Batch batch) {
        CompoundTag stored = new CompoundTag();
        stored.putString("Model", MODEL);
        stored.putString("Producer", PRODUCER.toString());
        stored.putInt("ProcessVersion", VERSION);
        stored.putInt("InputTemperatureMilliKelvin", batch.inputTemperatureMilliKelvin());
        stored.putInt("OutputTemperatureMilliKelvin", batch.outputTemperatureMilliKelvin());
        stored.putLong("HeatAbsorbedMilliJoules", batch.heatAbsorbedMilliJoules());
        stored.putLong("SpecificHeatJoulesPerKilogramKelvin", SPECIFIC_HEAT_JOULES_PER_KILOGRAM_KELVIN);
        stored.putLong("MassMicrograms", batch.sourceLedger().totalMicrograms());
        stored.put("SourceLedger", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, batch.sourceLedger()).result().orElseThrow());
        CompoundTag data = new CompoundTag();
        data.putInt("ThermalWaterPacketVersion", VERSION);
        data.put("ThermalWaterBatch", stored);
        return data;
    }

    private static long roundedHeatMilliJoules(long massMicrograms, int inletMilliKelvin, int outletMilliKelvin) {
        BigInteger numerator = BigInteger.valueOf(massMicrograms)
                .multiply(BigInteger.valueOf(SPECIFIC_HEAT_JOULES_PER_KILOGRAM_KELVIN))
                .multiply(BigInteger.valueOf(Math.subtractExact((long) outletMilliKelvin, inletMilliKelvin)));
        BigInteger[] quotient = numerator.divideAndRemainder(HEAT_DENOMINATOR);
        BigInteger rounded = quotient[1].shiftLeft(1).compareTo(HEAT_DENOMINATOR) >= 0
                ? quotient[0].add(BigInteger.ONE) : quotient[0];
        return rounded.longValueExact();
    }
}
