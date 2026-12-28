package org.astratech.content.steampower;

import java.math.BigInteger;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialManifest;

/**
 * One finite, calibrated charcoal-fired steam charge. Water changes phase, never material identity;
 * the complete actual water lot stays inside the machine until one independent condensation commit.
 */
public final class SteamEngineProcess {
    public static final int WORK_PER_CHARGE = 4;
    public static final int HEATING_TICKS = 20;
    public static final int MAX_HOT_TICKS = 100;
    public static final long WATER_PER_WORK = 1_800_000L;
    public static final long FUEL_PER_WORK = 544_000L;
    public static final long CARBON_PER_WORK = 504_000L;
    public static final long ASH_PER_WORK = 40_000L;
    public static final long OXYGEN_PER_WORK = 1_344_000L;
    public static final long NITROGEN_PER_WORK = 4_424_000L;
    public static final long CARBON_DIOXIDE_PER_WORK = 1_848_000L;
    public static final long WATER_PER_CHARGE = WATER_PER_WORK * WORK_PER_CHARGE;
    public static final long FUEL_PER_CHARGE = FUEL_PER_WORK * WORK_PER_CHARGE;
    public static final long ASH_PER_CHARGE = ASH_PER_WORK * WORK_PER_CHARGE;

    // Game calibration: carbon 32.8 MJ/kg; feed water 20 C to saturated steam 120 C / 200 kPa.
    // All heat/work values are mJ. They are a finite game model, not equipment certification.
    public static final long CHEMICAL_HEAT_PER_WORK_MJ = 16_531_200L;
    public static final long STEAM_HEAT_PER_WORK_MJ = 4_716_000L;
    public static final long BOILER_REJECT_PER_WORK_MJ = 11_815_200L;
    public static final long SHAFT_PER_WORK_MJ = 140_000L;
    public static final long CONDENSER_REJECT_PER_WORK_MJ = 4_576_000L;

    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");
    private static final MaterialIdentity OXYGEN = MaterialDefinitions.pureElement("oxygen");
    private static final MaterialIdentity NITROGEN = MaterialDefinitions.pureElement("nitrogen");
    /** Dry binary air: O2:N2 = 21:79 molar, stored by elemental mass; no argon or humidity. */
    private static final MaterialLedger IMPORTED_AIR = compound(OXYGEN, OXYGEN_PER_WORK * WORK_PER_CHARGE)
            .plus(compound(NITROGEN, NITROGEN_PER_WORK * WORK_PER_CHARGE));
    private static final MaterialLedger FLUE = compound(MaterialCatalog.CARBON_DIOXIDE,
            CARBON_DIOXIDE_PER_WORK * WORK_PER_CHARGE)
            .plus(compound(NITROGEN, NITROGEN_PER_WORK * WORK_PER_CHARGE));
    private static final Energy ENERGY = new Energy(CHEMICAL_HEAT_PER_WORK_MJ * WORK_PER_CHARGE,
            STEAM_HEAT_PER_WORK_MJ * WORK_PER_CHARGE, BOILER_REJECT_PER_WORK_MJ * WORK_PER_CHARGE,
            SHAFT_PER_WORK_MJ * WORK_PER_CHARGE, CONDENSER_REJECT_PER_WORK_MJ * WORK_PER_CHARGE);

    private SteamEngineProcess() { }

    /** Preview only: the caller imports this environmental air exactly once on combustion commit. */
    public static MaterialLedger importedAirPerCharge() { return IMPORTED_AIR; }

    public static boolean acceptsFuel(ItemStack stack) {
        try {
            readFuel(stack);
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static boolean acceptsWater(ItemStack stack) {
        try {
            readSteamWater(stack);
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    /** Reads one actual ordinary pure-water ledger packet; no natural-water or gas sidecar is dropped. */
    public static MaterialLedger readSteamWater(ItemStack stack) {
        MaterialLedger water = readPacket(stack);
        requireOnly(water, MaterialCatalog.WATER);
        return water;
    }

    /** Full water remains through all four work strokes, including work zero while condensation is blocked. */
    public static boolean validateCharge(MaterialLedger water, int remainingWork) {
        if (water == null || remainingWork < 0 || remainingWork > WORK_PER_CHARGE) return false;
        if (water.amountsMicrograms().isEmpty()) return remainingWork == 0;
        try {
            requireWaterDose(water);
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static boolean isFlue(ItemStack stack) {
        try { return readPacket(stack).equals(FLUE); }
        catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static boolean isAsh(ItemStack stack) {
        try {
            MaterialLedger ash = readPacket(stack);
            requireOnly(ash, MaterialCatalog.SILICON_DIOXIDE);
            return ash.totalMicrograms() == ASH_PER_CHARGE;
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    public static boolean isCondensate(ItemStack stack) {
        try {
            requireWaterDose(readSteamWater(stack));
            return true;
        } catch (IllegalArgumentException | ArithmeticException invalid) { return false; }
    }

    /** Materializes the exact held water; it never synthesizes a fresh default compound lot. */
    public static ItemStack condensate(MaterialLedger water) {
        requireWaterDose(water);
        return ImpurityMaterials.create(water);
    }

    /** Invalid or indivisible feeds return null before any inventory or environmental input is changed. */
    public static Plan prepare(ItemStack fuel, ItemStack water) {
        return prepare(fuel, water, false);
    }

    // Old in-flight reservations used a proportional split even when a full dose was present.
    static Plan prepare(ItemStack fuel, ItemStack water, boolean proportional) {
        try {
            MaterialLedger actualFuel = readFuel(fuel);
            MaterialLedger actualWater = readSteamWater(water);
            MaterialLedger.Partition fuelSplit = actualFuel.partition(FUEL_PER_CHARGE);
            MaterialLedger.Partition waterSplit = proportional ? actualWater.partition(WATER_PER_CHARGE)
                    : SteamCondensateReturn.draw(actualWater);
            MaterialLedger burned = requireFuelDose(fuelSplit.portion());
            requireWaterDose(waterSplit.portion());
            MaterialLedger ash = only(burned, MaterialCatalog.SILICON_DIOXIDE);
            // Ash is the source's actual silica lot, including any sampled integer-microgram tail.
            MaterialLedger input = actualFuel.plus(actualWater).plus(IMPORTED_AIR);
            MaterialProcessDefinition definition = new MaterialProcessDefinition(
                    ResourceLocation.fromNamespaceAndPath("astratech", "steam_engine_charge"), input,
                    List.of(fuelSplit.remainder(), waterSplit.remainder(), FLUE, ash, waterSplit.portion()),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, HEATING_TICKS);
            return new Plan(List.of(fuel, water), List.of(packetOrEmpty(fuelSplit.remainder()),
                    packetOrEmpty(waterSplit.remainder())), ImpurityMaterials.create(FLUE),
                    ImpurityMaterials.create(ash), waterSplit.portion(), definition);
        } catch (IllegalArgumentException | ArithmeticException invalid) { return null; }
    }

    private static MaterialLedger readFuel(ItemStack stack) {
        requireSingle(stack);
        MaterialLedger fuel;
        if (stack.is(Items.CHARCOAL)) {
            if (!!stack.hasTag()) throw new IllegalArgumentException("Modified charcoal is not calibrated fuel");
            fuel = MaterialStackPacking.readCanonicalStack(stack);
            long vanillaMass = Math.addExact(MaterialManifest.CHARCOAL_CARBON_MICROGRAMS,
                    MaterialManifest.CHARCOAL_SILICA_MICROGRAMS);
            if (!fuel.equals(MaterialLedger.of(MaterialDefinitions.defaultLot(MaterialCatalog.CHARCOAL_MIX)
                    .orElseThrow(), vanillaMass))) throw new IllegalArgumentException("Unexpected charcoal profile");
        } else {
            fuel = readPacket(stack);
        }
        MaterialLedger contents = charcoalContents(fuel);
        long carbon = only(contents, CARBON).totalMicrograms();
        long ash = only(contents, MaterialCatalog.SILICON_DIOXIDE).totalMicrograms();
        if (contents.amountsMicrograms().keySet().stream().anyMatch(lot -> !lot.identity().equals(CARBON)
                && !lot.identity().equals(MaterialCatalog.SILICON_DIOXIDE))
                || carbon <= 0 || ash <= 0
                || !BigInteger.valueOf(carbon).multiply(BigInteger.valueOf(5))
                .equals(BigInteger.valueOf(ash).multiply(BigInteger.valueOf(63)))) {
            throw new IllegalArgumentException("Fuel requires the reviewed charcoal carbon/silica constituents");
        }
        return fuel;
    }

    private static MaterialLedger requireFuelDose(MaterialLedger dose) {
        MaterialLedger contents = charcoalContents(dose);
        if (dose.totalMicrograms() != FUEL_PER_CHARGE
                || only(contents, CARBON).totalMicrograms() != CARBON_PER_WORK * WORK_PER_CHARGE
                || only(contents, MaterialCatalog.SILICON_DIOXIDE).totalMicrograms() != ASH_PER_CHARGE) {
            throw new IllegalArgumentException("Actual charcoal cannot supply the approved integer charge");
        }
        return contents;
    }

    private static MaterialLedger charcoalContents(MaterialLedger outer) {
        if (outer.amountsMicrograms().size() != 1) throw new IllegalArgumentException("Expected one actual charcoal wrapper lot");
        var entry = outer.amountsMicrograms().entrySet().iterator().next();
        MaterialLot lot = entry.getKey();
        if (!lot.identity().equals(MaterialCatalog.CHARCOAL_MIX) || entry.getValue() % lot.basisMicrograms() != 0) {
            throw new IllegalArgumentException("Fuel must retain its actual charcoal mixture identity");
        }
        return lot.constituents().times(entry.getValue() / lot.basisMicrograms());
    }

    private static void requireWaterDose(MaterialLedger water) {
        if (water == null) throw new IllegalArgumentException("Water ledger is missing");
        requireOnly(water, MaterialCatalog.WATER);
        if (water.totalMicrograms() != WATER_PER_CHARGE || !water.elementalComposition()
                .equals(compound(MaterialCatalog.WATER, WATER_PER_CHARGE).elementalComposition())) {
            throw new IllegalArgumentException("Actual water cannot supply the approved integer charge");
        }
    }

    private static void requireOnly(MaterialLedger contents, MaterialIdentity identity) {
        if (contents.amountsMicrograms().isEmpty() || contents.amountsMicrograms().keySet().stream()
                .anyMatch(lot -> !lot.identity().equals(identity))) {
            throw new IllegalArgumentException("Expected only actual " + identity.key() + " lots");
        }
    }

    private static void requireSingle(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() != 1) {
            throw new IllegalArgumentException("A steam input or product must be one actual stack unit");
        }
    }

    private static MaterialLedger readPacket(ItemStack stack) {
        requireSingle(stack);
        MaterialLedger contents = ImpurityMaterials.requireContents(stack);
        if (contents.amountsMicrograms().isEmpty()) throw new IllegalArgumentException("Empty steam packet");
        return contents;
    }

    private static MaterialLedger only(MaterialLedger source, MaterialIdentity identity) {
        MaterialLedger selected = MaterialLedger.EMPTY;
        for (var entry : source.amountsMicrograms().entrySet()) {
            if (entry.getKey().identity().equals(identity)) selected = selected.plus(MaterialLedger.of(entry.getKey(), entry.getValue()));
        }
        return selected;
    }

    private static MaterialLedger compound(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }

    private static ItemStack packetOrEmpty(MaterialLedger contents) {
        return contents.amountsMicrograms().isEmpty() ? ItemStack.EMPTY : ImpurityMaterials.create(contents);
    }

    public record Energy(long chemicalHeatMilliJoules, long steamHeatMilliJoules, long boilerRejectMilliJoules,
                         long shaftMilliJoules, long condenserRejectMilliJoules) {
        public Energy {
            if (chemicalHeatMilliJoules <= 0 || steamHeatMilliJoules <= 0 || boilerRejectMilliJoules < 0
                    || shaftMilliJoules <= 0 || condenserRejectMilliJoules < 0
                    || chemicalHeatMilliJoules != Math.addExact(steamHeatMilliJoules, boilerRejectMilliJoules)
                    || steamHeatMilliJoules != Math.addExact(shaftMilliJoules, condenserRejectMilliJoules)) {
                throw new IllegalArgumentException("Steam heat and work must balance exactly");
            }
        }
    }

    /** Defensive stack snapshots reserve the two complete inputs, their two tails and both combustion products. */
    public static final class Plan {
        private final List<ItemStack> inputs;
        private final List<ItemStack> remainders;
        private final ItemStack flue;
        private final ItemStack ash;
        private final MaterialLedger internalWater;
        private final MaterialProcessDefinition definition;

        private Plan(List<ItemStack> inputs, List<ItemStack> remainders, ItemStack flue, ItemStack ash,
                     MaterialLedger internalWater, MaterialProcessDefinition definition) {
            this.inputs = copies(inputs);
            this.remainders = copies(remainders);
            this.flue = flue.copy();
            this.ash = ash.copy();
            this.internalWater = internalWater;
            this.definition = definition;
        }

        public List<ItemStack> inputs() { return copies(inputs); }
        public List<ItemStack> remainders() { return copies(remainders); }
        public List<ItemStack> products() { return List.of(flue(), ash()); }
        public ItemStack fuelRemainder() { return remainders.get(0).copy(); }
        public ItemStack waterRemainder() { return remainders.get(1).copy(); }
        public ItemStack flue() { return flue.copy(); }
        public ItemStack ash() { return ash.copy(); }
        public MaterialLedger internalWater() { return internalWater; }
        public MaterialLedger steamWater() { return internalWater; }
        public MaterialLedger importedAir() { return IMPORTED_AIR; }
        public Energy energy() { return ENERGY; }
        public MaterialProcessDefinition definition() { return definition; }

        public CompoundTag snapshot(RegistryAccess registries) {
            CompoundTag tag = new CompoundTag();
            tag.put("InputFuel", inputs.get(0).save(new net.minecraft.nbt.CompoundTag()));
            tag.put("InputWater", inputs.get(1).save(new net.minecraft.nbt.CompoundTag()));
            tag.put("FuelRemainder", remainders.get(0).save(new net.minecraft.nbt.CompoundTag()));
            tag.put("WaterRemainder", remainders.get(1).save(new net.minecraft.nbt.CompoundTag()));
            tag.put("Flue", flue.save(new net.minecraft.nbt.CompoundTag()));
            tag.put("Ash", ash.save(new net.minecraft.nbt.CompoundTag()));
            tag.put("InternalWater", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, internalWater).result().orElseThrow());
            tag.put("ImportedAir", MaterialLedger.CODEC.encodeStart(NbtOps.INSTANCE, IMPORTED_AIR).result().orElseThrow());
            tag.put("Definition", definition.fingerprint());
            tag.putInt("Work", WORK_PER_CHARGE);
            tag.putInt("HeatingTicks", HEATING_TICKS);
            tag.putInt("MaxHotTicks", MAX_HOT_TICKS);
            tag.putLong("ChemicalHeatMilliJoules", ENERGY.chemicalHeatMilliJoules());
            tag.putLong("SteamHeatMilliJoules", ENERGY.steamHeatMilliJoules());
            tag.putLong("BoilerRejectMilliJoules", ENERGY.boilerRejectMilliJoules());
            tag.putLong("ShaftMilliJoules", ENERGY.shaftMilliJoules());
            tag.putLong("CondenserRejectMilliJoules", ENERGY.condenserRejectMilliJoules());
            return tag;
        }

        private static List<ItemStack> copies(List<ItemStack> stacks) { return stacks.stream().map(ItemStack::copy).toList(); }
    }
}
