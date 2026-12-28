package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.astratech.content.electrochemistry.engineering.RecoveredCopperCastingProcess;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralImports;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

/** Hand operations use the same assayed lots, reaction and ingot cut as the powered machines. */
final class HearthCopper {
    private static final long KG = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;
    private static final List<MineralDeposits.Deposit> ROCKS = MineralDeposits.deposits().stream()
            .filter(rock -> rock.key().equals("native_copper") || rock.key().equals("cuprite")).toList();
    private static final MaterialLedger BURN = MineralDeposits.amount("carbon", 252 * KG);
    static final MaterialLedger AIR = MineralDeposits.amount("oxygen", 672 * KG);
    static final MaterialLedger FLUE = MineralDeposits.amount("carbon_dioxide", 924 * KG);
    static final MaterialLedger REDUCTANT = MineralDeposits.amount("carbon", 126 * KG);
    static final MaterialLedger ASH = MineralDeposits.amount("silicon_dioxide", 30 * KG);
    private static final MaterialLedger FUEL = BURN.plus(REDUCTANT).plus(ASH);

    record Load(int pieces, MaterialLedger broken) { }
    record Sorted(MaterialLedger concentrate, MaterialLedger rejects) { }
    record Melt(MaterialLedger metal, MaterialLedger gas, MaterialLedger carbon) { }

    private HearthCopper() { }

    static boolean fuel(ItemStack stack) {
        if (!stack.is(Items.CHARCOAL) || !MaterialProfiles.isUnmodifiedFeed(stack)) return false;
        var lot = MaterialProfiles.refiningLot(stack).orElse(null);
        return lot != null && lot.identity().equals(MaterialCatalog.CHARCOAL_MIX) && lot.constituents().equals(FUEL)
                && BURN.plus(AIR).elementalComposition().equals(FLUE.elementalComposition());
    }

    private static int count(MineralDeposits.Deposit rock) { return rock.key().equals("cuprite") ? 6 : 11; }

    // Accept equivalent whole or fractional common-tag assays only when the complete charge fits one stack.
    static Load load(ItemStack input) {
        if (input.isEmpty() || input.getCount() > input.getMaxStackSize() || !MaterialProfiles.isUnmodifiedFeed(input)
                || MineralImports.ambiguousItems().contains(input.getItem())) return null;
        var recipe = MineralProcessingContent.findRecipe(input).orElse(null);
        if (recipe == null || recipe.definition().outputs().size() != 1) return null;
        var unit = recipe.definition().outputs().get(0);
        if (unit.amountsMicrograms().size() != 1) return null;
        var source = unit.amountsMicrograms().keySet().iterator().next();
        for (var rock : ROCKS) {
            if (!source.identity().equals(rock.crushed()) || unit.totalMicrograms() != source.basisMicrograms()) continue;
            var target = rock.minerals().times(count(rock));
            long pieces = target.totalMicrograms() / unit.totalMicrograms();
            if (pieces < 1 || pieces > input.getMaxStackSize() || !source.constituents().times(pieces).equals(target)) return null;
            var actual = source.constituents().times(pieces).divideExact(count(rock));
            var broken = MaterialLot.mixture(rock.crushed(), actual);
            return new Load((int) pieces, MaterialLedger.of(broken, target.totalMicrograms()));
        }
        return null;
    }

    static Sorted sort(ItemStack stack) {
        var batch = read(stack);
        for (var rock : ROCKS) {
            int n = count(rock);
            if (batch.totalMicrograms() != rock.minerals().totalMicrograms() * n || batch.amountsMicrograms().size() != 1) continue;
            var actual = batch.amountsMicrograms().keySet().iterator().next();
            if (!actual.identity().equals(rock.crushed()) || !actual.constituents().equals(rock.minerals())) return null;
            var plan = MineralProcesses.sort(ImpurityMaterials.create(batch.divideExact(n)));
            if (plan == null || !plan.method().equals("gravity")) return null;
            var products = plan.definition().outputs();
            return new Sorted(products.get(0).times(n), products.get(1).times(n));
        }
        return null;
    }

    static MaterialLedger read(ItemStack stack) {
        return stack.getCount() == 1 ? ImpurityMaterials.contents(stack).orElse(MaterialLedger.EMPTY) : MaterialLedger.EMPTY;
    }

    static boolean concentrate(ItemStack stack) {
        var actual = read(stack);
        for (var rock : ROCKS) {
            long mass = rock.targetMass() * count(rock) * rock.recovery() / 100;
            if (actual.equals(MineralDeposits.amount(rock.material(), mass))) return true;
        }
        return false;
    }

    // A reloaded pour must still carry the metal, ash, flue gas and unused carbon from the same heat.
    static boolean settled(ItemStack copper, ItemStack carbon, ItemStack gas, ItemStack ash) {
        if (!read(ash).equals(ASH)) return false;
        var actual = new Melt(read(copper), read(gas), read(carbon));
        for (var rock : ROCKS) {
            long mass = rock.targetMass() * count(rock) * rock.recovery() / 100;
            var feed = ImpurityMaterials.create(MineralDeposits.amount(rock.material(), mass));
            var expected = melt(feed, ImpurityMaterials.create(REDUCTANT), ImpurityMaterials.create(FLUE), ash);
            if (actual.equals(expected)) return true;
        }
        return false;
    }

    static Melt melt(ItemStack input, ItemStack reductant, ItemStack flue, ItemStack ash) {
        if (!concentrate(input) || !read(reductant).equals(REDUCTANT) || !read(flue).equals(FLUE)
                || !read(ash).equals(ASH)) return null;
        var feed = read(input);
        var gas = read(flue);
        var carbon = read(reductant);
        var metal = feed;
        if (!RecoveredCopperCastingProcess.copper(feed)) {
            var plan = MineralProcesses.react(input, reductant);
            if (plan == null || !plan.method().equals("reduce")) return null;
            metal = MaterialLedger.EMPTY;
            carbon = MaterialLedger.EMPTY;
            for (var product : plan.definition().outputs()) {
                if (RecoveredCopperCastingProcess.copper(product)) metal = metal.plus(product);
                else if (product.amountsMicrograms().keySet().stream().allMatch(l -> l.identity().equals(MineralDeposits.phase("carbon_monoxide")))) gas = gas.plus(product);
                else if (product.amountsMicrograms().keySet().stream().allMatch(l -> l.identity().equals(MineralDeposits.phase("carbon")))) carbon = carbon.plus(product);
                else return null;
            }
        }
        if (metal.totalMicrograms() < RecoveredCopperCastingProcess.CHARGE_MICROGRAMS || carbon.totalMicrograms() == 0
                || !feed.plus(FUEL).plus(AIR).elementalComposition().equals(metal.plus(carbon).plus(gas).plus(ASH).elementalComposition())) return null;
        return new Melt(metal, gas, carbon);
    }
}
