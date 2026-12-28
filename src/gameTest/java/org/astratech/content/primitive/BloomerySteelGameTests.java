package org.astratech.content.primitive;

import java.util.List;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BloomerySteelGameTests {
    private static ItemStack carbon() { return ImpurityMaterials.create(HearthCopper.REDUCTANT); }
    private static ItemStack flue() { return ImpurityMaterials.create(HearthCopper.FLUE); }
    private static ItemStack ash() { return ImpurityMaterials.create(HearthCopper.ASH); }
    private static MaterialLedger residues(BloomerySteel.Plan plan) {
        return plan.ironTail().plus(plan.carbon()).plus(plan.gas()).plus(plan.ash());
    }

    @GameTest(template = "empty")
    public static void ironToSteelFrameClosesBothCharcoalHeats(GameTestHelper h) {
        var iron = new ItemStack(Items.IRON_INGOT);
        var fuel = new ItemStack(Items.CHARCOAL);
        h.assertTrue(HearthCopper.fuel(fuel), "The heat must come from an assayed charcoal charge");
        var first = BloomerySteel.carburize(iron, carbon(), flue(), ash());
        h.assertTrue(first != null && first.product().getCount() == 1 && first.product().is(SteelContent.STEEL_INGOT.get())
                && SteelForgingProcess.accepts(first.product()), "One standard steel ingot");
        var ingot = MaterialStackPacking.readCanonicalStack(first.product());
        h.assertTrue(ingot.elementalComposition().elements().equals(Map.of("iron", SteelMaterials.IRON_PER_INGOT, "carbon", SteelMaterials.CARBON_PER_INGOT))
                && first.ironTail().equals(MaterialStackPacking.readCanonicalStack(iron).partition(SteelMaterials.IRON_PER_INGOT).remainder())
                && first.carbon().equals(HearthCopper.REDUCTANT.partition(SteelMaterials.CARBON_PER_INGOT).remainder())
                && first.gas().equals(HearthCopper.FLUE) && first.ash().equals(HearthCopper.ASH), "0.8% carbon plus all process residues");
        var heat = MaterialProfiles.require(fuel).plus(HearthCopper.AIR.elementalComposition());
        var source = MaterialProfiles.require(iron).plus(heat);
        h.assertTrue(source.equals(ingot.plus(residues(first)).elementalComposition()), "Carburization closes on every element");

        var second = BloomerySteel.forge(first.product(), carbon(), flue(), ash());
        h.assertTrue(second != null && second.product().getCount() == 1 && second.product().is(SteelForgingContent.FORGED_STEEL_FRAME.get())
                && second.ironTail().equals(MaterialLedger.EMPTY) && second.carbon().equals(HearthCopper.REDUCTANT)
                && second.gas().equals(HearthCopper.FLUE) && second.ash().equals(HearthCopper.ASH), "Forging uses heat without adding more carbon");
        var frame = MaterialStackPacking.readCanonicalStack(second.product());
        h.assertTrue(frame.equals(ingot) && source.plus(heat).equals(frame.plus(residues(first)).plus(residues(second)).elementalComposition()),
                "Both charcoal charges, air and iron close on the forged frame and the recovered lots");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void steelRejectsWrongWorkpiecesAndPartialPayments(GameTestHelper h) {
        var iron = new ItemStack(Items.IRON_INGOT);
        var steel = new ItemStack(SteelContent.STEEL_INGOT.get());
        var editedIron = iron.copy(); editedIron.getOrCreateTag().putBoolean("edited", true);
        var editedSteel = steel.copy(); editedSteel.getOrCreateTag().putBoolean("edited", true);
        for (var item : List.of(ItemStack.EMPTY, steel, new ItemStack(Items.COPPER_INGOT), iron.copyWithCount(2), editedIron)) {
            h.assertTrue(BloomerySteel.carburize(item, carbon(), flue(), ash()) == null, "Reject invalid iron charge");
        }
        for (var item : List.of(ItemStack.EMPTY, iron, new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get()), steel.copyWithCount(2), editedSteel)) {
            h.assertTrue(BloomerySteel.forge(item, carbon(), flue(), ash()) == null, "Reject invalid forging stock");
        }
        var shortCarbon = ImpurityMaterials.create(HearthCopper.REDUCTANT.partition(1).remainder());
        var edited = carbon(); edited.getOrCreateTag().putBoolean("edited", true);
        for (var bad : List.of(ItemStack.EMPTY, shortCarbon, carbon().copyWithCount(2), edited, ash())) {
            h.assertTrue(BloomerySteel.carburize(iron, bad, flue(), ash()) == null && BloomerySteel.forge(steel, bad, flue(), ash()) == null,
                    "Both operations require the full unmodified carbon charge");
        }
        for (var bad : List.of(ItemStack.EMPTY, carbon(), ImpurityMaterials.create(HearthCopper.AIR))) {
            h.assertTrue(BloomerySteel.carburize(iron, carbon(), bad, ash()) == null && BloomerySteel.forge(steel, carbon(), bad, ash()) == null
                    && BloomerySteel.carburize(iron, carbon(), flue(), bad) == null && BloomerySteel.forge(steel, carbon(), flue(), bad) == null,
                    "No missing or substituted ash or flue gas");
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void steelPreviewsPreserveAllInputsAndIsolateProducts(GameTestHelper h) {
        var iron = new ItemStack(Items.IRON_INGOT);
        var carbon = carbon(); var flue = flue(); var ash = ash();
        var first = BloomerySteel.carburize(iron, carbon, flue, ash);
        var steel = first.product();
        var second = BloomerySteel.forge(steel, carbon, flue, ash);
        first.product().shrink(1);
        second.product().getOrCreateTag().putBoolean("edited", true);
        var firstAgain = BloomerySteel.carburize(iron, carbon, flue, ash);
        var secondAgain = BloomerySteel.forge(steel, carbon, flue, ash);
        h.assertTrue(ItemStack.matches(iron, new ItemStack(Items.IRON_INGOT)) && ItemStack.matches(steel, new ItemStack(SteelContent.STEEL_INGOT.get()))
                && ItemStack.matches(carbon, carbon()) && ItemStack.matches(flue, flue()) && ItemStack.matches(ash, ash()), "Previews cannot mutate inputs");
        h.assertTrue(ItemStack.matches(first.product(), firstAgain.product()) && ItemStack.matches(second.product(), secondAgain.product())
                && residues(first).equals(residues(firstAgain)) && residues(second).equals(residues(secondAgain)), "Readback cannot mutate a plan");
        h.succeed();
    }
}
