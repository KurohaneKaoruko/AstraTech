package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.precision.PrecisionPlan;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Pure work-order preview. The controller owns payment, inventory commit and the world deployment record. */
public final class LaunchProcess {
    private static final String TRIAL = "ground_test", FLIGHT = "launch";
    private static final List<Integer> COUNTS = List.of(1, 1, 1, 0, 0, 0);
    private static final List<PrecisionPlan.Step> TEST = List.of(new PrecisionPlan.Step(TRIAL, 200, 32));
    private static final List<PrecisionPlan.Step> ORBIT = List.of(
            new PrecisionPlan.Step("payload_check", 200, 32),
            new PrecisionPlan.Step("pad_link", 200, 32),
            new PrecisionPlan.Step("orbit_transfer", 200, 32),
            new PrecisionPlan.Step("array_deploy", 200, 32));
    // Multiples of the existing mineral furnace's split work order. One spring draw supplies both jobs.
    private static final int TEST_UNITS = 3, FLIGHT_UNITS = 24;
    private static final long H_UNIT = 4_000_000L, O_UNIT = 32_000_000L;
    private static final MaterialIdentity H = MaterialDefinitions.pureElement("hydrogen");
    private static final MaterialIdentity O = MaterialDefinitions.pureElement("oxygen");

    private LaunchProcess() { }

    public static String[] stageIds() {
        return Stream.concat(TEST.stream(), ORBIT.stream()).map(PrecisionPlan.Step::id).toArray(String[]::new);
    }

    public static boolean isLaunch(PrecisionPlan plan) {
        return plan != null && FLIGHT.equals(plan.id()) && ORBIT.equals(plan.steps()) && COUNTS.equals(plan.counts());
    }

    /** Read from the locked, pre-commit charge. A trial, a missing supply or an invalid collector yields no payload. */
    public static ItemStack payload(List<ItemStack> inputs) {
        return isLaunch(prepare(inputs)) ? inputs.get(0).copy() : ItemStack.EMPTY;
    }

    /** The explicit trial fixture prevents an unloaded pad from starting as gases arrive. */
    public static boolean accepts(int slot, ItemStack stack) {
        return accepts(slot, stack, false);
    }

    /** A gas packet is indivisible at the inlet. Never park a trial charge in a flight-only line. */
    public static boolean acceptsFlight(int slot, ItemStack stack) {
        return accepts(slot, stack, true);
    }

    private static boolean accepts(int slot, ItemStack stack, boolean flightOnly) {
        if (!validCount(stack)) return false;
        int units = flightOnly ? FLIGHT_UNITS : TEST_UNITS;
        try {
            return switch (slot) {
                case 0 -> (!flightOnly && cooler(stack)) || OrbitalFabrication.isSatellite(stack);
                case 1 -> gas(stack, H).totalMicrograms() >= units * H_UNIT;
                case 2 -> gas(stack, O).totalMicrograms() >= units * O_UNIT;
                default -> false;
            };
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            return false;
        }
    }

    public static PrecisionPlan prepare(List<ItemStack> inputs) {
        if (inputs == null || inputs.size() != PrecisionPlan.INPUTS || inputs.stream().anyMatch(Objects::isNull)
                || !inputs.subList(3, inputs.size()).stream().allMatch(ItemStack::isEmpty)) return null;
        try {
            ItemStack load = inputs.get(0);
            boolean trial = cooler(load);
            var cargo = trial ? MaterialProfiles.require(load.copyWithCount(1)) : OrbitalFabrication.requireSatellite(load);
            int units = trial ? TEST_UNITS : FLIGHT_UNITS;
            MaterialLedger hydrogen = gas(inputs.get(1), H), oxygen = gas(inputs.get(2), O);
            if (hydrogen.totalMicrograms() < units * H_UNIT || oxygen.totalMicrograms() < units * O_UNIT) return null;
            var h = hydrogen.partition(units * H_UNIT);
            var o = oxygen.partition(units * O_UNIT);
            // A common measured unit lets the process scale reunite both water returns into a single furnace lot.
            MaterialLedger spent = h.portion().plus(o.portion());
            MaterialLot recovered = new MaterialLot(MaterialCatalog.WATER, spent.divideExact(units));
            MaterialLedger water = MaterialLedger.of(recovered, spent.totalMicrograms());
            MaterialLedger feed = hydrogen.plus(oxygen);
            MaterialProcessAudit.requireConserved(feed, List.of(water, h.remainder(), o.remainder()),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            List<ItemStack> outputs = new ArrayList<>();
            outputs.add(ImpurityMaterials.create(water));
            append(outputs, h.remainder());
            append(outputs, o.remainder());
            if (trial) outputs.add(load.copyWithCount(1));
            // Count the exact satellite once in orbit, or the fixture once on the pad, alongside the physical returns.
            var accounted = trial ? MaterialComposition.ZERO : cargo;
            for (var output : outputs) accounted = accounted.plus(MaterialProfiles.require(output));
            var charge = feed.elementalComposition().plus(cargo);
            if (!charge.equals(accounted) || charge.totalMicrograms() != accounted.totalMicrograms()) return null;
            return new PrecisionPlan(trial ? TRIAL : FLIGHT, trial ? TEST : ORBIT, COUNTS, outputs);
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            return null;
        }
    }

    private static boolean validCount(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize();
    }

    private static boolean cooler(ItemStack load) {
        return validCount(load) && load.is(EngineeringComponentContent.GLASS_COOLER.get())
                && same(load.copyWithCount(1), new ItemStack(EngineeringComponentContent.GLASS_COOLER.get()));
    }

    /** Ordinary single-species furnace lots only. Legacy containers, wet seals and extra payloads stay intact. */
    private static MaterialLedger gas(ItemStack stack, MaterialIdentity expected) {
        if (!validCount(stack) || stack.getCount() != 1) throw new IllegalArgumentException("Expected one gas batch");
        MaterialLedger value = ImpurityMaterials.requireContents(stack);
        if (value.amountsMicrograms().size() != 1 || !value.amountsMicrograms().containsKey(MaterialLot.fixed(expected))
                || !same(stack, ImpurityMaterials.create(value))) {
            throw new IllegalArgumentException("Unexpected gas or carrier");
        }
        return value;
    }

    private static boolean same(ItemStack actual, ItemStack expected) {
        return actual.save(new CompoundTag()).equals(expected.save(new CompoundTag()));
    }

    private static void append(List<ItemStack> outputs, MaterialLedger remainder) {
        if (!remainder.amountsMicrograms().isEmpty()) outputs.add(ImpurityMaterials.create(remainder));
    }
}
