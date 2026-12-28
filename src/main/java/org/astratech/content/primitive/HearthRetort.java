package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.ModContent;

/** The lidded retort never sees combustion air. All combustion products remain in separate slots. */
final class HearthRetort {
    static final int CHARS = 8, CHARGE = 2 * CHARS, FUEL = 4;
    static final int HEAT = 960, COOL = 120, END = HEAT + COOL;
    private static final long KG = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;
    private static final long MJ = 1_000_000_000L; // mJ per MJ
    private static final MaterialIdentity CO = MaterialDefinitions.identity("carbon_monoxide", MaterialKind.COMPOUND, "standard");
    private static final MaterialIdentity H = MaterialDefinitions.pureElement("hydrogen");
    private static final MaterialIdentity N = MaterialDefinitions.pureElement("nitrogen");
    private static final MaterialIdentity O = MaterialDefinitions.pureElement("oxygen");
    private static final MaterialLedger GAS_PACKET = HearthMaterials.woodGas().times(CHARS / 2);
    // Game heat model in mJ. One timber unit carries 625 kg dry matter and 75 kg water.
    private static final long DRY_WOOD = 18 * MJ, EVAPORATE = 2_620_000_000L, PYROLYZE = 1_600_000_000L;
    private static final long LOG_HEAT = 625 * DRY_WOOD - 75 * EVAPORATE;
    private static final long DUTY = CHARGE * (625 * PYROLYZE + 75 * EVAPORATE) + 1_000 * MJ;
    private static final Fire WOOD_FIRE = timberFire();
    private static final Fire GAS_FIRE = gasFire(GAS_PACKET);

    private HearthRetort() { }

    enum Mode {
        SINGLE, LINED, GAS_LOADED, BURNING_WOOD, BURNING_GAS, FINISHED, RECOVER;
        boolean burning() { return this == BURNING_WOOD || this == BURNING_GAS; }
        boolean loading() { return this == LINED || this == GAS_LOADED; }
        Fire fire() {
            return switch (this) {
                case BURNING_WOOD -> WOOD_FIRE;
                case BURNING_GAS -> GAS_FIRE;
                default -> throw new IllegalStateException("No paid fire in " + this);
            };
        }
    }

    /** Rejected heat also includes unused heat vented when a paid run is interrupted. */
    record Fire(MaterialLedger air, MaterialLedger flue, MaterialLedger water, long chemical) {
        Fire {
            if (chemical <= 0 || Math.multiplyExact(chemical, 48L) / 100 < DUTY)
                throw new IllegalArgumentException("Insufficient external heat");
        }
        long useful(int ticks) {
            if (ticks < 0 || ticks > END) throw new IllegalArgumentException("Invalid heating progress");
            return Math.multiplyExact(DUTY, Math.min(ticks, HEAT)) / HEAT;
        }
        long available(int ticks) { return DUTY - useful(ticks); }
        long rejected() { return chemical - DUTY; }
        long ventOnCancel(int ticks) { return rejected() + available(ticks); }
        boolean paid(ItemStack stack, ItemStack condensate) {
            return exact(stack, flue) && exact(condensate, water);
        }
    }

    record Batch(ItemStack charcoal, ItemStack sand, ItemStack fines, ItemStack water,
                 ItemStack firstGas, ItemStack secondGas) { }
    record TopUp(ItemStack loaded, ItemStack hand) { }

    static boolean lined(Level level, BlockPos center) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos wall = center.relative(side);
            if (!level.hasChunkAt(wall) || !level.getBlockState(wall).is(ModContent.KILN_BRICKS.get())) return false;
        }
        return true;
    }

    static boolean tuyere(ItemStack item) {
        return item.getCount() == 1 && item.is(PrimitiveStartContent.CLAY_TUYERE.get()) && MaterialProfiles.isUnmodifiedFeed(item);
    }

    static boolean gas(ItemStack stack) { return exact(stack, GAS_PACKET); }

    private static boolean exact(ItemStack stack, MaterialLedger required) {
        return stack.getCount() == 1 && ImpurityMaterials.contents(stack).filter(required::equals).isPresent()
                && ItemStack.matches(stack, ImpurityMaterials.create(required));
    }

    static int cuts(ItemStack grit) {
        if (grit.getCount() != 1 || !HearthMaterials.sand(grit)) return 0;
        var actual = ImpurityMaterials.requireContents(grit);
        if (!ItemStack.matches(grit, ImpurityMaterials.create(actual))) return 0;
        return Math.toIntExact(actual.totalMicrograms() / HearthMaterials.gritMass());
    }

    /** One 21-cut mud packet runs two full charges. Top up the last five using only the missing cuts. */
    static TopUp topUp(ItemStack left, ItemStack fresh) {
        int have = cuts(left), in = cuts(fresh);
        if (have < 1 || have >= CHARS || in < 1) return null;
        var original = ImpurityMaterials.requireContents(left);
        var offered = ImpurityMaterials.requireContents(fresh);
        var portion = offered.divideExact(in);
        int use = Math.min(in, CHARS - have);
        var loaded = original.plus(portion.times(use));
        var remaining = portion.times(in - use);
        if (!loaded.plus(remaining).equals(original.plus(offered))) throw new IllegalStateException("Grit transfer changed a lot");
        return new TopUp(packet(loaded), packet(remaining));
    }

    /** Dry feed and returned charcoal use the same unit profiles as the one-pot route. */
    static Batch prepare(ItemStack logs, ItemStack grit) {
        int supply = cuts(grit);
        if (supply < CHARS || logs.getCount() != CHARGE || !HearthMaterials.wood(logs)) return null;
        var input = ImpurityMaterials.requireContents(grit);
        var portion = input.divideExact(supply);
        var charge = portion.times(CHARS);
        var unused = portion.times(supply - CHARS);
        if (!charge.plus(unused).equals(input)) throw new IllegalStateException("Retort changed grit lot");
        // charWood extracts the actual iron-oxide phase, including its lot key, before multiplying it.
        var fines = HearthMaterials.charWood(ImpurityMaterials.create(portion)).fines().times(CHARS);
        var charcoal = new ItemStack(Items.CHARCOAL, CHARS);
        var water = HearthMaterials.condensate().times(CHARS);
        var in = MaterialProfiles.require(logs).times(CHARGE).plus(input.elementalComposition());
        var out = MaterialProfiles.require(charcoal).times(CHARS)
                .plus(unused.plus(fines).plus(water).plus(GAS_PACKET.times(2)).elementalComposition());
        check(in, out);
        return new Batch(charcoal, packet(unused), packet(fines), packet(water), packet(GAS_PACKET), packet(GAS_PACKET));
    }

    /** Preview against the exact packet held in the retort before replacing it by paid exhaust. */
    static Fire fire(Mode selected, ItemStack storedGas) {
        if (selected == Mode.LINED && storedGas.isEmpty()) return WOOD_FIRE;
        if (selected != Mode.GAS_LOADED || !gas(storedGas)) return null;
        var actual = gasFire(ImpurityMaterials.requireContents(storedGas));
        if (!actual.equals(GAS_FIRE)) throw new IllegalStateException("Burner receipt mismatch");
        return actual;
    }

    private static Fire timberFire() {
        var fuel = MaterialProfiles.require(new ItemStack(Items.OAK_LOG)).times(FUEL);
        return burn(fuel, HearthMaterials.oxygen().times(FUEL), HearthMaterials.flue().times(FUEL),
                HearthMaterials.flueWater().times(FUEL), FUEL * LOG_HEAT);
    }

    private static Fire gasFire(MaterialLedger actual) {
        // The half-batch gas packet carries four complete CO + H2 cuts plus four non-reacting CO2 lots.
        if (!actual.equals(GAS_PACKET)) throw new IllegalArgumentException("Expected one half-batch of dry wood gas");
        long co = 0, hydrogen = 0;
        var inert = MaterialLedger.EMPTY;
        for (var entry : actual.amountsMicrograms().entrySet()) {
            var id = entry.getKey().identity();
            if (id.equals(CO)) co = Math.addExact(co, entry.getValue());
            else if (id.equals(H)) hydrogen = Math.addExact(hydrogen, entry.getValue());
            else if (id.equals(MaterialCatalog.CARBON_DIOXIDE)) inert = inert.plus(MaterialLedger.of(entry.getKey(), entry.getValue()));
            else throw new IllegalStateException("Unexpected wood gas phase");
        }
        if (co <= 0 || co % 28 != 0 || co % 10 != 0 || hydrogen <= 0) throw new IllegalStateException("Invalid burner feed");
        long oxygen = Math.addExact(co / 28 * 16, hydrogen * 8);
        var emitted = inert.plus(MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.CARBON_DIOXIDE), co / 28 * 44));
        var water = MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.WATER), hydrogen * 9);
        // CO 10.1 MJ/kg, hydrogen 120 MJ/kg. 1 MJ/kg = 1 mJ/µg.
        long heat = Math.addExact(co / 10 * 101, hydrogen * 120);
        return burn(actual.elementalComposition(), MaterialLedger.of(MaterialLot.fixed(O), oxygen), emitted, water, heat);
    }

    private static Fire burn(MaterialComposition fuel, MaterialLedger oxygen, MaterialLedger carbonDioxide,
                             MaterialLedger water, long heat) {
        // Binary game air, same 21:79 molecular ratio as the boiler. Round N2 down once and return that exact lot.
        long nitrogen = Math.multiplyExact(oxygen.totalMicrograms(), 79L) / 24;
        var carrier = MaterialLedger.of(MaterialLot.fixed(N), nitrogen);
        var air = oxygen.plus(carrier);
        var flue = carbonDioxide.plus(carrier);
        check(fuel.plus(air.elementalComposition()), flue.plus(water).elementalComposition());
        return new Fire(air, flue, water, heat);
    }

    private static void check(MaterialComposition in, MaterialComposition out) {
        if (!in.equals(out)) throw new IllegalStateException("Unbalanced retort " + in + " vs " + out);
    }

    private static ItemStack packet(MaterialLedger contents) {
        return contents.totalMicrograms() == 0 ? ItemStack.EMPTY : ImpurityMaterials.create(contents);
    }

    /** Reserve ordinary inventory room before draining the hearth, even for partial charcoal stacks. */
    static boolean room(Player player, List<ItemStack> contents) {
        var copy = new ArrayList<ItemStack>();
        for (var stored : player.getInventory().items) copy.add(stored.copy());
        for (var incoming : contents) {
            if (incoming.isEmpty()) continue;
            int remaining = incoming.getCount();
            for (var stored : copy) {
                if (remaining == 0) break;
                if (!stored.isEmpty() && stored.isStackable() && ItemStack.isSameItemSameTags(stored, incoming)) {
                    int add = Math.min(remaining, Math.max(0, stored.getMaxStackSize() - stored.getCount()));
                    stored.grow(add);
                    remaining -= add;
                }
            }
            while (remaining > 0) {
                int free = -1;
                for (int i = 0; i < copy.size(); i++) if (copy.get(i).isEmpty()) { free = i; break; }
                if (free < 0) return false;
                int add = Math.min(remaining, incoming.getMaxStackSize());
                if (add <= 0) return false;
                copy.set(free, incoming.copyWithCount(add));
                remaining -= add;
            }
        }
        return true;
    }
}
