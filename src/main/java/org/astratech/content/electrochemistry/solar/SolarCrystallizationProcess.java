package org.astratech.content.electrochemistry.solar;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.ElectrochemistryProcess;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/**
 * Actual binary brine separation in an isothermal 20°C thin film. The fixed model credits net solar
 * heat, uses 2,450,000 J/kg vaporization, and ignores mixing/crystallization heat and thermal loss.
 */
public final class SolarCrystallizationProcess {
    public static final String MODEL = "ambient_solar_binary_26pct_v1";
    public static final int WORK_TICKS = 16_317;
    public static final int HEAT_PER_TICK_MILLIJOULES = 50;
    public static final long HEAT_MILLIJOULES = 815_850L;
    public static final long DOSE_MICROGRAMS = 900_000L;
    public static final long SALT_MICROGRAMS = 234_000L;
    public static final long WATER_MICROGRAMS = 666_000L;
    public static final long CRYSTALS_MICROGRAMS = 117_000L;
    public static final long EMITTED_WATER_MICROGRAMS = 333_000L;
    private static final int VERSION = 1;

    private SolarCrystallizationProcess() { }

    /** Valid ordinary 26 wt% actual brine, including a packet too small for one complete dose. */
    public static boolean accepts(ItemStack input) {
        try {
            read(input);
            return true;
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return false;
        }
    }

    /** Returns null for an invalid, insufficient or unrepresentable batch; never alters the source stack. */
    public static Plan plan(ItemStack input) {
        try {
            Feed feed = read(input);
            if (feed.actual().totalMicrograms() < DOSE_MICROGRAMS) return null;

            // Split each actual species independently. Splitting the enclosing solution first could round
            // salt into the water allocation and would obscure complementary sampled elemental tails.
            MaterialLedger.Partition saltDose = feed.salt().partition(SALT_MICROGRAMS);
            MaterialLedger.Partition saltProducts = saltDose.portion().partition(CRYSTALS_MICROGRAMS);
            MaterialLedger.Partition waterDose = feed.water().partition(WATER_MICROGRAMS);
            MaterialLedger.Partition waterProducts = waterDose.portion().partition(EMITTED_WATER_MICROGRAMS);
            MaterialLedger mother = solution(saltProducts.remainder().plus(waterProducts.remainder()));
            MaterialLedger tailActual = saltDose.remainder().plus(waterDose.remainder());
            MaterialLedger tail = tailActual.amountsMicrograms().isEmpty() ? MaterialLedger.EMPTY : solution(tailActual);

            MaterialProcessAudit.requireConserved(feed.source(), List.of(saltProducts.portion(), mother,
                    tail, waterProducts.portion()), MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            return new Plan(input, ImpurityMaterials.create(saltProducts.portion()), ImpurityMaterials.create(mother),
                    tail.amountsMicrograms().isEmpty() ? ItemStack.EMPTY : ImpurityMaterials.create(tail),
                    waterProducts.portion());
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return null;
        }
    }

    private static Feed read(ItemStack input) {
        if (input == null || input.isEmpty() || input.getCount() != 1) {
            throw new IllegalArgumentException("Solar crystallization requires one ordinary brine packet");
        }
        MaterialLedger source = ImpurityMaterials.requireContents(input);
        MaterialLedger actual = ElectrochemistryProcess.solutionContents(source, ElectrochemistryMaterials.PREPARED_BRINE);
        Map<MaterialLot, Long> salt = new LinkedHashMap<>();
        Map<MaterialLot, Long> water = new LinkedHashMap<>();
        for (var entry : actual.amountsMicrograms().entrySet()) {
            MaterialIdentity identity = entry.getKey().identity();
            if (identity.equals(MaterialCatalog.SODIUM_CHLORIDE)) salt.put(entry.getKey(), entry.getValue());
            else if (identity.equals(MaterialCatalog.WATER)) water.put(entry.getKey(), entry.getValue());
            else throw new IllegalArgumentException("Solar brine contains an unapproved species");
        }
        MaterialLedger saltLedger = MaterialLedger.of(salt);
        MaterialLedger waterLedger = MaterialLedger.of(water);
        if (saltLedger.amountsMicrograms().isEmpty() || waterLedger.amountsMicrograms().isEmpty()
                || !BigInteger.valueOf(saltLedger.totalMicrograms()).multiply(BigInteger.valueOf(100L))
                .equals(BigInteger.valueOf(actual.totalMicrograms()).multiply(BigInteger.valueOf(26L)))) {
            throw new IllegalArgumentException("Solar brine must contain exactly 26 wt% actual sodium chloride");
        }
        return new Feed(source, actual, saltLedger, waterLedger);
    }

    private static MaterialLedger solution(MaterialLedger actual) {
        return ElectrochemistryMaterials.solution(ElectrochemistryMaterials.PREPARED_BRINE, actual);
    }

    private record Feed(MaterialLedger source, MaterialLedger actual, MaterialLedger salt, MaterialLedger water) { }

    /** Defensive item snapshots with immutable actual water and a pinned, explicit physical approximation. */
    public static final class Plan {
        private final ItemStack input;
        private final ItemStack crystals;
        private final ItemStack motherLiquor;
        private final ItemStack remainder;
        private final MaterialLedger emittedWater;

        private Plan(ItemStack input, ItemStack crystals, ItemStack motherLiquor, ItemStack remainder,
                     MaterialLedger emittedWater) {
            this.input = input.copy();
            this.crystals = crystals.copy();
            this.motherLiquor = motherLiquor.copy();
            this.remainder = remainder.copy();
            this.emittedWater = emittedWater;
        }

        public ItemStack input() { return input.copy(); }
        public ItemStack crystals() { return crystals.copy(); }
        public ItemStack motherLiquor() { return motherLiquor.copy(); }
        public ItemStack remainder() { return remainder.copy(); }
        public MaterialLedger emittedWater() { return emittedWater; }

        public CompoundTag snapshot(RegistryAccess registries) {
            CompoundTag tag = new CompoundTag();
            tag.put("Input", input.save(new net.minecraft.nbt.CompoundTag()));
            tag.put("Crystals", crystals.save(new net.minecraft.nbt.CompoundTag()));
            tag.put("MotherLiquor", motherLiquor.save(new net.minecraft.nbt.CompoundTag()));
            tag.put("Remainder", remainder.save(new net.minecraft.nbt.CompoundTag()));
            tag.put("EmittedWater", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, emittedWater).result().orElseThrow());
            tag.put("Definition", definition());
            return tag;
        }

        public CompoundTag definition() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Version", VERSION);
            tag.putString("Model", MODEL);
            tag.putLong("DoseMicrograms", DOSE_MICROGRAMS);
            tag.putLong("SaltMicrograms", SALT_MICROGRAMS);
            tag.putLong("WaterMicrograms", WATER_MICROGRAMS);
            tag.putLong("CrystalsMicrograms", CRYSTALS_MICROGRAMS);
            tag.putLong("MotherLiquorMicrograms", DOSE_MICROGRAMS / 2L);
            tag.putLong("EmittedWaterMicrograms", EMITTED_WATER_MICROGRAMS);
            tag.putInt("TemperatureMilliKelvin", 293_150);
            tag.putLong("VaporizationJoulesPerKilogram", 2_450_000L);
            tag.putInt("WorkTicks", WORK_TICKS);
            tag.putInt("HeatPerTickMilliJoules", HEAT_PER_TICK_MILLIJOULES);
            tag.putLong("HeatMilliJoules", HEAT_MILLIJOULES);
            return tag;
        }
    }
}
