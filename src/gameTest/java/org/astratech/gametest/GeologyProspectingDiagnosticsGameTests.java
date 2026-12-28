package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.geology.GeologyOreSourceBatch;
import org.astratech.content.geology.GeologyProspectingDiagnostics;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialLot;
import org.astratech.material.StandardMatterComponent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class GeologyProspectingDiagnosticsGameTests {
    private GeologyProspectingDiagnosticsGameTests() {
    }

    @GameTest(template = "empty")
    public static void knownSampleReportsExactGradeAndWorldgenEvidence(GameTestHelper helper) {
        ItemStack samples = new ItemStack(GeologyContent.QUARTZ_ORE_ITEM.get(), 3);
        GeologyOreSourceBatch source = GeologyMaterials.quartzOreSourceBatch();
        GeologyProspectingDiagnostics.Report report = GeologyProspectingDiagnostics.inspect(samples);

        helper.assertTrue(report.status() == GeologyProspectingDiagnostics.Status.KNOWN_SOURCE,
                "A fixed-grade quartz sample must be prospectable");
        helper.assertTrue(report.usable() && report.itemId().orElseThrow().toString().equals("astratech:quartz_ore"),
                "The report must retain the exact registered item ID");
        helper.assertTrue(report.sourceId().orElseThrow().equals(source.oreLot().identity().materialId())
                        && report.targetMineral().orElseThrow().equals(source.targetMineral())
                        && report.gangue().orElseThrow().equals(source.gangue()),
                "The report must retain the exact source and child identities");
        helper.assertTrue(report.sampleCount() == 3 && report.gradeBasisPoints() == 8_000,
                "The report must expose count and reviewed 80% grade");
        helper.assertTrue(report.totalMicrograms() == source.itemMassMicrograms() * 3
                        && report.targetMineralMicrograms() == source.targetMineralMicrograms() * 3
                        && report.gangueMicrograms() == source.gangueMicrograms() * 3
                        && report.totalMicrograms() == report.targetMineralMicrograms() + report.gangueMicrograms(),
                "Prospecting quantities must preserve the exact parent/child mass ledger");
        helper.assertTrue(report.worldgenSource().orElseThrow().equals(source.worldgenSource().orElseThrow()),
                "The report must expose the reviewed worldgen constraints without inventing coordinates");
        helper.assertTrue(report.summary().contains("grade_bp=8000")
                        && report.summary().contains("y=-32..64")
                        && report.summary().contains("rarity=1/24"),
                "The stable summary must include grade, height range, and rarity evidence");
        helper.assertTrue(samples.getCount() == 3,
                "Inspection must not consume or mutate the field sample");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void oreTooltipMakesProspectingEvidenceVisibleWithoutChangingTheSample(GameTestHelper helper) {
        ItemStack samples = new ItemStack(GeologyContent.HALITE_ORE_ITEM.get(), 2);
        ItemStack before = samples.copy();
        List<Component> ordinary = new ArrayList<>();
        List<Component> advanced = new ArrayList<>();
        GeologyProspectingDiagnostics.appendTooltip(samples, ordinary, false);
        GeologyProspectingDiagnostics.appendTooltip(samples, advanced, true);
        helper.assertTrue(ordinary.size() == 2 && ordinary.get(0).getString().contains("80%")
                        && ordinary.get(1).getString().contains("16") && ordinary.get(1).getString().contains("48"),
                "The normal tooltip must expose reviewed grade and practical height range");
        helper.assertTrue(advanced.size() == 4 && advanced.get(2).getString().contains("halite_hosts")
                        && advanced.get(3).getString().contains("1/16"),
                "Advanced diagnostics must expose the actual host/contact/biome constraints and attempt denominator");
        helper.assertTrue(TestStackData.sameItemSameData(samples, before) && samples.getCount() == before.getCount(),
                "Showing field information must leave the entire sample stack unchanged");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void emptyForeignAndAlteredSamplesAreNeverPromotedToSources(GameTestHelper helper) {
        GeologyProspectingDiagnostics.Report empty = GeologyProspectingDiagnostics.inspect(ItemStack.EMPTY);
        GeologyProspectingDiagnostics.Report foreign = GeologyProspectingDiagnostics.inspect(new ItemStack(Items.STONE));
        ItemStack altered = new ItemStack(GeologyContent.QUARTZ_ORE_ITEM.get());
        MaterialStackData.set(altered, MaterialComponents.STANDARD_MATTER,
                new StandardMatterComponent(MaterialLot.fixed(GeologyMaterials.HALITE)));
        GeologyProspectingDiagnostics.Report corrupt = GeologyProspectingDiagnostics.inspect(altered);
        ItemStack missing = new ItemStack(GeologyContent.QUARTZ_ORE_ITEM.get());
        missing.getOrCreateTag().put(MaterialComponents.STANDARD_MATTER.name(), new net.minecraft.nbt.CompoundTag());
        GeologyProspectingDiagnostics.Report removed = GeologyProspectingDiagnostics.inspect(missing);
        ItemStack conflicting = new ItemStack(GeologyContent.QUARTZ_ORE_ITEM.get());
        MaterialStackData.set(conflicting, MaterialComponents.COMPOSITION,
                org.astratech.material.MaterialProfiles.require(conflicting));
        GeologyProspectingDiagnostics.Report conflicted = GeologyProspectingDiagnostics.inspect(conflicting);

        helper.assertTrue(empty.status() == GeologyProspectingDiagnostics.Status.EMPTY_INPUT && !empty.usable(),
                "An empty hand has no prospecting evidence");
        helper.assertTrue(foreign.status() == GeologyProspectingDiagnostics.Status.UNSUPPORTED_ITEM && !foreign.usable(),
                "An unrelated block must not be identified by name or tag");
        helper.assertTrue(corrupt.status() == GeologyProspectingDiagnostics.Status.CORRUPT_LEDGER
                        && !corrupt.usable() && corrupt.totalMicrograms() == 0,
                "A changed source component must be quarantined instead of inferred");
        helper.assertTrue(removed.status() == GeologyProspectingDiagnostics.Status.CORRUPT_LEDGER
                        && conflicted.status() == GeologyProspectingDiagnostics.Status.CORRUPT_LEDGER,
                "An explicit payload with a missing lot or a conflicting composition must not fall back to the registered source");
        helper.succeed();
    }
}
