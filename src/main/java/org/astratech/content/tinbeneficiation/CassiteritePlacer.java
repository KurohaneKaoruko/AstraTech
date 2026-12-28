package org.astratech.content.tinbeneficiation;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.geology.GeologyOreSourceBatch;
import org.astratech.content.geology.ores.MineralImports;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import static org.astratech.content.tinbeneficiation.TinBeneficiationMaterials.id;

/** One enriched river-bed lens. Four 4 wt% lots wash down to one existing 10 wt% dry feed. */
public final class CassiteritePlacer {
    public static final int BLOCKS = 4, STROKES = 8, INTERVAL = 4;
    public static final int MIN_Y = 55, MAX_Y = 61;
    private static final long CASSITERITE = 75_355_000_000L, QUARTZ = 1_808_520_000_000L;
    private static final long MASS = CASSITERITE + QUARTZ;
    private static final MaterialIdentity GRAVEL = new MaterialIdentity(id("cassiterite_gravel"),
            MaterialKind.MIXTURE, "river_placer");
    private static GeologyOreSourceBatch source;

    private CassiteritePlacer() { }

    static synchronized void registerProfiles() {
        if (source != null) return;
        TinBeneficiationMaterials.registerProfiles();
        var solids = MaterialLedger.of(Map.of(MaterialLot.fixed(MaterialCatalog.CASSITERITE), CASSITERITE,
                MaterialLot.fixed(MaterialCatalog.QUARTZ), QUARTZ));
        MaterialDefinitions.registerFixedMixture(GRAVEL, solids);
        var ore = MaterialLot.mixture(GRAVEL, solids);
        var block = GRAVEL.materialId();
        MaterialProfiles.registerIdentity(block.toString(), ore, MASS);
        var feature = id("cassiterite_river_placer");
        source = new GeologyOreSourceBatch(block, block, ore, MASS, MaterialCatalog.CASSITERITE, CASSITERITE,
                MaterialCatalog.QUARTZ, QUARTZ, Optional.of(new GeologyOreSourceBatch.WorldgenSource(feature, feature,
                id("cassiterite_rivers"), id("cassiterite_gravel_hosts"), id("cassiterite_gravel_contacts"), MIN_Y, MAX_Y, 1)));
    }

    public static GeologyOreSourceBatch source() { registerProfiles(); return source; }

    public static boolean feed(ItemStack stack) {
        return stack != null && stack.is(TinBeneficiationContent.CASSITERITE_GRAVEL_ITEM.get())
                && stack.getCount() >= BLOCKS && stack.getCount() <= stack.getMaxStackSize()
                && MaterialProfiles.isUnmodifiedFeed(stack)
                && !MineralImports.ambiguousItems().contains(stack.getItem())
                && MaterialProfiles.refiningLot(stack).filter(source().oreLot()::equals).isPresent();
    }

    /** A full settled-water charge from drying one clay body. Preserve its original carrier in the hearth. */
    public static boolean water(ItemStack stack) {
        return stack != null && stack.getCount() == 1 && ImpurityMaterials.contents(stack)
                .filter(ledger -> ledger.totalMicrograms() == 306_000_000_000L && ledger.amountsMicrograms().size() == 1
                        && ledger.amountsMicrograms().keySet().iterator().next().equals(MaterialLot.fixed(MaterialCatalog.WATER)))
                .isPresent();
    }

    public record Washed(ItemStack grit, ItemStack quartz) { }

    /** Pure preview. Rebag the measured child lots only after proving that both dry cuts and the water balance. */
    public static Washed prepare(ItemStack gravel, ItemStack water) {
        if (!feed(gravel) || gravel.getCount() != BLOCKS || !water(water)) return null;
        var input = MaterialProfiles.refiningLedger(gravel).orElse(null);
        if (input == null || !input.equals(source().materialLedger(BLOCKS))) return null;
        var entry = input.amountsMicrograms().entrySet().iterator().next();
        var parent = entry.getKey();
        if (entry.getValue() % parent.basisMicrograms() != 0) return null;
        var actual = parent.constituents().times(entry.getValue() / parent.basisMicrograms());
        if (!actual.equals(source().childLedger(BLOCKS))) return null;
        var heavy = MaterialLedger.EMPTY;
        var light = MaterialLedger.EMPTY;
        for (var child : actual.amountsMicrograms().entrySet()) {
            var portion = MaterialLedger.of(child.getKey(), child.getValue());
            if (child.getKey().identity().equals(MaterialCatalog.CASSITERITE)) heavy = heavy.plus(portion);
            else if (child.getKey().identity().equals(MaterialCatalog.QUARTZ)) light = light.plus(portion);
            else return null;
        }
        // Each eighth is exactly 15,071 mol. Keep the source lot keys.
        var eighth = light.divideExact(8);
        var grit = heavy.plus(eighth.times(3));
        var quartz = eighth.times(5);
        MaterialProcessAudit.requireConserved(actual, List.of(grit, quartz), MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        var crushed = MaterialLedger.of(MaterialLot.mixture(TinBeneficiationMaterials.CRUSHED, grit), grit.totalMicrograms());
        if (!crushed.equals(TinBeneficiationMaterials.crushedLedger())) return null;
        var liquid = ImpurityMaterials.requireContents(water);
        MaterialProcessAudit.requireConserved(input.plus(liquid), List.of(crushed, quartz, liquid),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        return new Washed(ImpurityMaterials.create(crushed), ImpurityMaterials.create(quartz));
    }
}
