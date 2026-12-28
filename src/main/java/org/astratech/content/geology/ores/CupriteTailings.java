package org.astratech.content.geology.ores;

import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import static org.astratech.content.geology.ores.MineralDeposits.*;

/** Dry scavenging of the two assayed phases left by the first cuprite gravity pass. */
record CupriteTailings(MaterialLedger phases, MaterialLot cuprite, MaterialLot calcite, int portions) {
    private static final int MAX_PORTIONS = 6; // One pottery-hearth charge.
    private static final int TICKS_PER_PORTION = 80;

    static CupriteTailings read(ItemStack stack, MaterialLedger feed) {
        var root = MineralProcesses.single(feed);
        if (root == null || !root.identity().equals(TAILINGS) || stack.getCount() != 1
                || root.constituents().amountsMicrograms().size() != 2) return null;
        long mass = feed.totalMicrograms(), unit = root.basisMicrograms();
        long portions = mass / unit;
        if (mass % unit != 0 || portions < 1 || portions > MAX_PORTIONS) return null;

        var rock = deposit("cuprite_ore");
        if (rock == null || !rock.material().equals("cuprite") || !rock.gangue().equals("calcium_carbonate")) return null;
        MaterialLot cuprite = null, calcite = null;
        var children = root.constituents().amountsMicrograms();
        for (var actual : children.keySet()) {
            if (!actual.constituents().amountsMicrograms().isEmpty()) return null;
            if (actual.identity().equals(phase(rock.material()))) cuprite = actual;
            else if (actual.identity().equals(phase(rock.gangue()))) calcite = actual;
            else return null;
        }
        if (cuprite == null || calcite == null) return null;
        long original = MineralImports.oreTargetForGangue(rock, children.get(calcite));
        if (original == 0 || original % cuprite.basisMicrograms() != 0) return null;
        long recovered = MineralProcesses.primaryRecovery(rock, original, cuprite.basisMicrograms());
        if (recovered == 0 || original - recovered != children.get(cuprite)
                || !ItemStack.matches(stack, ImpurityMaterials.create(feed))) return null;
        // Use the saved child keys. The hearth repeats the original root six times in one packet.
        return new CupriteTailings(root.constituents().times(portions), cuprite, calcite, (int) portions);
    }

    int ticks() { return portions * TICKS_PER_PORTION; }

    List<MaterialLedger> products() {
        long oxide = phases.amountsMicrograms().get(cuprite);
        long carbonate = phases.amountsMicrograms().get(calcite);
        long heavy = wholeMoles(oxide, cuprite, 80);
        long light = wholeMoles(carbonate, calcite, 90);
        var concentrate = MaterialLedger.of(cuprite, heavy);
        var limestone = MaterialLedger.of(calcite, light);
        var rejects = MaterialLedger.of(cuprite, oxide - heavy).plus(MaterialLedger.of(calcite, carbonate - light));
        if (!concentrate.plus(limestone).plus(rejects).equals(phases)) {
            throw new IllegalStateException("Cuprite scavenging changed a mineral lot");
        }
        return List.of(concentrate, limestone, enclose(TAILINGS, rejects));
    }

    private static long wholeMoles(long amount, MaterialLot lot, int percent) {
        long basis = lot.basisMicrograms();
        return Math.multiplyExact(amount / basis, percent) / 100 * basis;
    }
}
