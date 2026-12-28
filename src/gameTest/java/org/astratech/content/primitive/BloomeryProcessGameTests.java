package org.astratech.content.primitive;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BloomeryProcessGameTests {
    private static ItemStack ore() { return new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get()); }
    private static ItemStack packet(MaterialLedger ledger) { return ImpurityMaterials.create(ledger); }
    private static ItemStack reload(MaterialLedger ledger) {
        return ItemStack.of(packet(ledger).save(new CompoundTag()));
    }
    private static ItemStack edited(ItemStack stack) {
        var copy = stack.copy();
        copy.getOrCreateTag().putBoolean("edited", true);
        return copy;
    }

    @GameTest(template = "empty")
    public static void bloomeryBalancesRockAirFuelAndEveryStrike(GameTestHelper h) {
        var ore = ore();
        var fuel = new ItemStack(Items.CHARCOAL, 3);
        var load = BloomeryProcess.load(ore);
        h.assertTrue(load != null && load.pieces() == 1 && load.broken().equals(SteelMaterials.source().childLedger(1))
                && BloomeryProcess.fuel(fuel), "One contact-vein ore and three charcoal");
        var broken = reload(load.broken());
        var sorted = BloomeryProcess.sort(broken);
        h.assertTrue(BloomeryProcess.broken(broken) && sorted != null && sorted.concentrate().totalMicrograms() == 1_929_600_000_000L
                && sorted.rejects().totalMicrograms() == 1_840_400_000_000L
                && sorted.rejects().plus(sorted.concentrate()).elementalComposition().equals(MaterialProfiles.require(ore)),
                "Conserve actual ore including quartz and rejected hematite");
        var concentrate = reload(sorted.concentrate());
        var reductant = reload(BloomeryProcess.REDUCTANT);
        var flue = reload(BloomeryProcess.FLUE);
        var ash = reload(BloomeryProcess.ASH);
        var heat = BloomeryProcess.reduce(concentrate, reductant, flue, ash);
        h.assertTrue(heat != null && heat.bloom().totalMicrograms() == 1_449_600_000_000L
                && heat.bloom().amountsMicrograms().getOrDefault(SteelMaterials.reducedIronLot(), 0L) == 1_120_000_000_000L
                && heat.carbon().totalMicrograms() == 18_000_000_000L && BloomeryProcess.ASH.totalMicrograms() == 90_000_000_000L
                && heat.gas().equals(BloomeryProcess.FLUE.plus(MaterialLedger.of(MaterialLot.fixed(SiliconContent.CARBON_MONOXIDE), 840_000_000_000L))),
                "Ten thousand moles reacted, including all exhaust, trapped solids, ash and unused carbon");
        h.assertTrue(heat.equals(BloomeryProcess.reduce(concentrate, reductant, flue, ash))
                && BloomeryProcess.paid(reductant, flue, ash) && BloomeryProcess.concentrate(concentrate)
                && ore.getCount() == 1 && fuel.getCount() == 3, "Preview must not mutate payment or charge");
        var carbon = reload(heat.carbon());
        var gas = reload(heat.gas());
        var bloom = reload(heat.bloom());
        var slag = ItemStack.EMPTY;
        var ingot = ItemStack.EMPTY;
        for (int i = 0; i < 6; i++) {
            var before = HearthCopper.read(bloom).plus(HearthCopper.read(slag));
            h.assertTrue(BloomeryProcess.worked(bloom) == i && BloomeryProcess.validBloom(bloom, slag, i)
                    && !BloomeryProcess.validBloom(bloom, slag, i + 1), "Only the saved strike index may resume " + i);
            var hit = BloomeryProcess.forge(bloom, slag, carbon, gas, ash, i);
            var reheated = BloomeryProcess.hammer(bloom, slag, i);
            h.assertTrue(hit != null && reheated != null && hit.slag().equals(reheated.slag()) && hit.bloom().equals(reheated.bloom())
                    && hit.slag().totalMicrograms() > HearthCopper.read(slag).totalMicrograms()
                    && (i < 5 ? hit.ingot().isEmpty() : hit.ingot().is(Items.IRON_INGOT) && hit.ingot().getCount() == 1),
                    "Every blow expels real slag, only the last yields one bar " + i);
            var after = hit.bloom().plus(hit.slag()).elementalComposition();
            if (!hit.ingot().isEmpty()) after = after.plus(MaterialProfiles.require(hit.ingot()));
            h.assertTrue(before.elementalComposition().equals(after), "Conserve every element on strike " + i);
            bloom = reload(hit.bloom());
            slag = reload(hit.slag());
            ingot = hit.ingot();
        }
        h.assertTrue(BloomeryProcess.worked(bloom) == -1 && BloomeryProcess.hammer(bloom, slag, 5) == null
                && HearthCopper.read(slag).totalMicrograms() == 329_600_000_000L
                && HearthCopper.read(bloom).equals(MaterialLedger.of(SteelMaterials.reducedIronLot(), 1_120_000_000_000L - MaterialProfiles.IRON_INGOT_MICROGRAMS))
                && SteelProcess.accepts(0, bloom), "Slag-free heel requires a separate paid consolidation heat");
        var source = MaterialProfiles.require(ore).plus(MaterialProfiles.require(fuel).times(3)).plus(BloomeryProcess.AIR.elementalComposition());
        var outputs = sorted.rejects().plus(HearthCopper.read(bloom)).plus(HearthCopper.read(slag)).plus(HearthCopper.read(ash))
                .plus(HearthCopper.read(carbon)).plus(HearthCopper.read(gas)).elementalComposition().plus(MaterialProfiles.require(ingot));
        h.assertTrue(source.totalMicrograms() == 7_010_000_000_000L && source.equals(outputs), "Full ore-to-bar balance including air");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void bloomeryPreservesRoundedFractionalQuartz(GameTestHelper h) {
        var whole = SteelMaterials.source().childLedger(1);
        var tenth = whole.divideExact(10);
        var pieces = tenth.times(10);
        var sorted = BloomeryProcess.sort(reload(pieces));
        h.assertTrue(!whole.elementalComposition().equals(pieces.elementalComposition()) && sorted != null
                && BloomeryProcess.concentrate(reload(sorted.concentrate()))
                && sorted.concentrate().plus(sorted.rejects()).elementalComposition().equals(pieces.elementalComposition())
                && BloomeryProcess.sort(packet(tenth.times(9))) == null && BloomeryProcess.sort(packet(tenth.times(11))) == null,
                "Ten independent assays keep their own rounding in rejects and require exactly one full charge");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void bloomeryRejectsSubstitutionsAndUnpaidStages(GameTestHelper h) {
        var fuel = new ItemStack(Items.CHARCOAL, 3);
        h.assertTrue(!BloomeryProcess.fuel(fuel.copyWithCount(2)) && !BloomeryProcess.fuel(fuel.copyWithCount(65))
                && !BloomeryProcess.fuel(edited(fuel)) && !BloomeryProcess.fuel(new ItemStack(Items.COAL, 3))
                && BloomeryProcess.load(edited(ore())) == null && BloomeryProcess.load(ore().copyWithCount(65)) == null
                && BloomeryProcess.load(new ItemStack(Items.RAW_IRON)) == null, "Reject invalid charge or fuel");
        var broken = packet(BloomeryProcess.load(ore()).broken());
        var concentrate = packet(BloomeryProcess.sort(broken).concentrate());
        var carbon = packet(BloomeryProcess.REDUCTANT);
        var gas = packet(BloomeryProcess.FLUE);
        var ash = packet(BloomeryProcess.ASH);
        h.assertTrue(BloomeryProcess.sort(broken.copyWithCount(2)) == null && !BloomeryProcess.broken(edited(broken))
                && BloomeryProcess.reduce(broken, carbon, gas, ash) == null && BloomeryProcess.reduce(edited(concentrate), carbon, gas, ash) == null
                && BloomeryProcess.reduce(concentrate, carbon, gas, ItemStack.EMPTY) == null
                && BloomeryProcess.reduce(concentrate, carbon, edited(gas), ash) == null
                && BloomeryProcess.reduce(concentrate, packet(HearthCopper.REDUCTANT), gas, ash) == null,
                "No shortcut from crushed ore or modified payment");
        var heat = BloomeryProcess.reduce(concentrate, carbon, gas, ash);
        var bloom = packet(heat.bloom());
        var exhaust = packet(heat.gas());
        var excess = packet(heat.carbon());
        var first = BloomeryProcess.hammer(bloom, ItemStack.EMPTY, 0);
        var next = packet(first.bloom());
        var slag = packet(first.slag());
        var fake = packet(MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.QUARTZ), first.slag().totalMicrograms()));
        h.assertTrue(BloomeryProcess.forge(bloom, ItemStack.EMPTY, carbon, exhaust, ash, 0) == null
                && BloomeryProcess.forge(bloom, ItemStack.EMPTY, excess, gas, ash, 0) == null
                && BloomeryProcess.forge(bloom, ItemStack.EMPTY, excess, exhaust, ItemStack.EMPTY, 0) == null
                && BloomeryProcess.hammer(bloom, fake, 0) == null && BloomeryProcess.hammer(bloom, ItemStack.EMPTY, -1) == null
                && BloomeryProcess.hammer(next, slag, 6) == null && BloomeryProcess.hammer(next, ItemStack.EMPTY, 1) == null
                && BloomeryProcess.hammer(next, fake, 1) == null && BloomeryProcess.hammer(next, edited(slag), 1) == null
                && BloomeryProcess.worked(edited(next)) == -1 && BloomeryProcess.worked(next.copyWithCount(2)) == -1
                && BloomeryProcess.validBloom(next, slag, 1), "Reject forged slag, invalid progress and missing paid products without changing inputs");
        h.succeed();
    }
}
