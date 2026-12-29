package org.astratech.content.ceramics;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.material.*;

/** Triaxial electrical porcelain. All masses and retained water refer to the actual reserved batch. */
public final class PorcelainProcess {
    public static final long G = 1_000_000L;
    public static final long KAOLIN = 774 * G, QUARTZ = 360 * G, FELDSPAR = 278 * G, WATER = 90 * G;
    public static final MaterialIdentity POWDER = mixture("porcelain_powder");
    public static final MaterialIdentity GREEN = mixture("green_porcelain_body");
    public static final MaterialIdentity DRY = mixture("dry_porcelain_body");
    private PorcelainProcess() { }
    private static MaterialIdentity mixture(String path) {
        return MaterialDefinitions.identity(path, MaterialKind.MIXTURE, "porcelain_body");
    }
    public static void register() {
        for (var id : List.of(POWDER, GREEN, DRY)) MaterialDefinitions.registerMixture(id);
        MaterialProfiles.registerItem("astratech:porcelain_insulator", firedReference().elementalComposition());
    }
    public static MaterialLedger firedReference() {
        // One quarter of 774 g kaolin + 360 g silica + 278 g orthoclase after 108 g structural water leaves.
        return amount("mullite", 426 * G / 4).plus(amount("silicon_dioxide", 600 * G / 4))
                .plus(amount("orthoclase", FELDSPAR / 4));
    }
    public static MaterialLedger dryReference() {
        return amount("kaolinite", KAOLIN).plus(amount("silicon_dioxide", QUARTZ)).plus(amount("orthoclase", FELDSPAR));
    }
    private static MaterialLedger amount(String phase, long mass) { return MineralDeposits.amount(phase, mass); }
    private static boolean pure(MaterialLedger ledger, String phase, long minimum) {
        return ledger.totalMicrograms() >= minimum && !ledger.equals(MaterialLedger.EMPTY)
                && ledger.amountsMicrograms().keySet().stream().allMatch(l -> l.identity().equals(MineralDeposits.phase(phase)));
    }
    private static MaterialLedger unwrap(ItemStack packet, MaterialIdentity id, boolean wet) {
        var outer = CeramicProcess.packet(packet);
        if (outer.amountsMicrograms().size() != 1) return null;
        var root = outer.amountsMicrograms().keySet().iterator().next();
        if (!root.identity().equals(id) || outer.totalMicrograms() != root.basisMicrograms()) return null;
        var value = root.constituents();
        var solids = MaterialLedger.EMPTY; var water = MaterialLedger.EMPTY;
        for (var e : value.amountsMicrograms().entrySet()) {
            String path = e.getKey().identity().materialId().getPath();
            if (path.equals("water")) water = water.plus(MaterialLedger.of(e.getKey(), e.getValue()));
            else if (List.of("kaolinite", "silicon_dioxide", "orthoclase").contains(path))
                solids = solids.plus(MaterialLedger.of(e.getKey(), e.getValue()));
            else return null;
        }
        if (mass(solids, "kaolinite") != KAOLIN || mass(solids, "silicon_dioxide") != QUARTZ
                || mass(solids, "orthoclase") != FELDSPAR || water.totalMicrograms() != (wet ? WATER : 0)
                || !solids.elementalComposition().equals(dryReference().elementalComposition())) return null;
        return value;
    }
    private static long mass(MaterialLedger value, String phase) {
        return value.amountsMicrograms().entrySet().stream().filter(e -> e.getKey().identity().equals(MineralDeposits.phase(phase)))
                .mapToLong(java.util.Map.Entry::getValue).sum();
    }
    public static boolean accepts(CeramicProcess.Mode mode, int slot, ItemStack stack) {
        var value = CeramicProcess.packet(stack);
        return switch (mode) {
            case PORCELAIN_BLEND -> slot == 0 ? pure(value, "kaolinite", KAOLIN)
                    : slot == 1 ? pure(value, "silicon_dioxide", QUARTZ) : slot == 2 && pure(value, "orthoclase", FELDSPAR);
            case PORCELAIN_FORM -> slot == 0 ? unwrap(stack, POWDER, false) != null : slot == 1 && pure(value, "water", WATER);
            case PORCELAIN_DRY -> slot == 0 && unwrap(stack, GREEN, true) != null;
            case PORCELAIN_FIRE -> slot == 0 && unwrap(stack, DRY, false) != null;
            default -> false;
        };
    }
    public static CeramicProcess.Plan prepare(CeramicProcess.Mode mode, List<ItemStack> inputs) {
        var products = new ArrayList<ItemStack>();
        if (mode == CeramicProcess.Mode.PORCELAIN_BLEND) {
            long[] doses = {KAOLIN, QUARTZ, FELDSPAR};
            var joined = MaterialLedger.EMPTY;
            for (int slot = 0; slot < 3; slot++) {
                if (!accepts(mode, slot, inputs.get(slot))) return null;
                var cut = CeramicProcess.packet(inputs.get(slot)).partition(doses[slot]);
                joined = joined.plus(cut.portion()); add(products, cut.remainder());
            }
            if (!joined.elementalComposition().equals(dryReference().elementalComposition())) return null;
            products.add(0, enclose(POWDER, joined));
            return CeramicProcess.plan(mode, 240, 20, inputs, List.of(1, 1, 1), products);
        }
        if (!inputs.get(2).isEmpty() && !mode.heated || !inputs.get(1).isEmpty() && mode.heated) return null;
        if (mode == CeramicProcess.Mode.PORCELAIN_FORM) {
            var solids = unwrap(inputs.get(0), POWDER, false);
            var water = CeramicProcess.packet(inputs.get(1));
            if (solids == null || !pure(water, "water", WATER)) return null;
            var cut = water.partition(WATER);
            products.add(enclose(GREEN, solids.plus(cut.portion()))); add(products, cut.remainder());
            return CeramicProcess.plan(mode, 200, 20, inputs, List.of(1, 1, 0), products);
        }
        if (mode == CeramicProcess.Mode.PORCELAIN_DRY) {
            var wet = unwrap(inputs.get(0), GREEN, true); if (wet == null) return null;
            var solids = MaterialLedger.EMPTY; var water = MaterialLedger.EMPTY;
            for (var e : wet.amountsMicrograms().entrySet()) {
                var original = MaterialLedger.of(e.getKey(), e.getValue());
                if (e.getKey().identity().equals(MaterialCatalog.WATER)) water = water.plus(original); else solids = solids.plus(original);
            }
            products.add(enclose(DRY, solids)); add(products, water);
            return CeramicProcess.plan(mode, 400, 180, inputs, List.of(1, 0, 0), products);
        }
        if (mode == CeramicProcess.Mode.PORCELAIN_FIRE) {
            if (unwrap(inputs.get(0), DRY, false) == null) return null;
            products.add(new ItemStack(CeramicsContent.PORCELAIN_INSULATOR.get(), 4));
            add(products, amount("water", 108 * G));
            return CeramicProcess.plan(mode, 960, 1_300, inputs, List.of(1, 0, 0), products);
        }
        return null;
    }
    private static ItemStack enclose(MaterialIdentity identity, MaterialLedger value) {
        return ImpurityMaterials.create(MaterialLedger.of(MaterialLot.mixture(identity, value), value.totalMicrograms()));
    }
    private static void add(List<ItemStack> outputs, MaterialLedger value) {
        if (!value.equals(MaterialLedger.EMPTY)) outputs.add(ImpurityMaterials.create(value));
    }
}
