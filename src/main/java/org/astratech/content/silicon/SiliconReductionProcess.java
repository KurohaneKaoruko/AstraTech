package org.astratech.content.silicon;


import org.astratech.material.MaterialStackData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.StandardMaterials;

/** Net SiO2 + 2 C -> Si + 2 CO; source lots, ash and unreacted feed remain exact. */
public final class SiliconReductionProcess {
    public static final int DURATION = 400;
    public static final int FE_PER_TICK = 32;
    public static final long MAX_MOLES = 16_000;
    static final int CARBON_GRAMS = 24;
    static final int SILICON_GRAMS = 28;
    private static final long QUARTZ_PER_MOLE = 60_000_000L;
    private static final long CARBON_PER_MOLE = CARBON_GRAMS * StandardMaterials.GRAM_MICROGRAMS;
    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");
    private static final MaterialIdentity SILICON = MaterialDefinitions.pureElement("silicon");

    private SiliconReductionProcess() { }

    public static boolean accepts(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return false;
        try {
            MaterialLedger unit = MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1));
            var particles = MaterialStackData.get(stack, MaterialComponents.STANDARD_PARTICLE_COUNT);
            if (particles != null && MaterialDefinitions.standardUnitParticleCount(
                    StandardMaterials.requireIdentity(stack), unit.totalMicrograms())
                    .filter(particles.particleCount()::equals).isEmpty()) return false;
            return slot == 0 ? quartzFeed(unit)
                    : slot == 1 && (pure(unit, CARBON) || charcoal(unit) != null);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    public static Plan prepare(ItemStack silicaStack, ItemStack carbonStack) {
        return prepare(silicaStack, carbonStack, 0);
    }

    static Plan prepare(ItemStack silicaStack, ItemStack carbonStack, int reservedGrams) {
        if (!accepts(0, silicaStack) || !accepts(1, carbonStack)) return null;
        MaterialLedger silica = MaterialStackPacking.readCanonicalStack(silicaStack.copyWithCount(1));
        int carbonCount = 1;
        if (StandardMaterials.isGramItem(carbonStack.getItem())) {
            int available = (int) Math.min(silica.totalMicrograms() / QUARTZ_PER_MOLE,
                    carbonStack.getCount() / CARBON_GRAMS) * CARBON_GRAMS;
            carbonCount = reservedGrams == 0 ? available : reservedGrams;
            if (carbonCount <= 0 || carbonCount > available || carbonCount % CARBON_GRAMS != 0) return null;
        }
        MaterialLedger reductant = MaterialStackPacking.readCanonicalStack(carbonStack.copyWithCount(carbonCount));
        MaterialLedger carbon;
        MaterialLedger ash;
        if (pure(reductant, CARBON)) {
            carbon = reductant;
            ash = MaterialLedger.EMPTY;
        } else {
            MaterialLedger constituents = charcoal(reductant);
            if (constituents == null) return null;
            var carbonEntries = constituents.amountsMicrograms().entrySet().stream()
                    .filter(entry -> entry.getKey().identity().equals(CARBON)).toList();
            carbon = MaterialLedger.of(carbonEntries.get(0).getKey(), carbonEntries.get(0).getValue());
            var ashEntry = constituents.amountsMicrograms().entrySet().stream()
                    .filter(entry -> !entry.getKey().identity().equals(CARBON)).findFirst().orElseThrow();
            ash = MaterialLedger.of(ashEntry.getKey(), ashEntry.getValue());
        }
        long moles = Math.min(MAX_MOLES, Math.min(silica.totalMicrograms() / QUARTZ_PER_MOLE,
                carbon.totalMicrograms() / CARBON_PER_MOLE));
        if (moles == 0) return null;
        List<ItemStack> products = new ArrayList<>();
        long siliconMass = Math.multiplyExact(moles, SILICON_GRAMS * StandardMaterials.GRAM_MICROGRAMS);
        // Silicon leaves the furnace as an exact internal batch ledger. The standardization route
        // can portion it later into element-only gram/kilogram units; no standalone silicon item exists.
        products.add(ImpurityMaterials.create(ledger(SILICON, siliconMass)));
        products.add(ImpurityMaterials.create(ledger(SiliconContent.CARBON_MONOXIDE,
                Math.multiplyExact(moles, 56_000_000L))));
        addTail(products, silica.partition(Math.multiplyExact(moles, QUARTZ_PER_MOLE)).remainder());
        addTail(products, carbon.partition(Math.multiplyExact(moles, CARBON_PER_MOLE)).remainder());
        addTail(products, ash);
        List<MaterialLedger> outputs = products.stream().map(MaterialStackPacking::readCanonicalStack).toList();
        // Exact source vectors are audited as well as net formula amounts; an off-formula split may not be rounded away.
        MaterialProcessDefinition definition = new MaterialProcessDefinition(SiliconContent.PROCESS_ID,
                silica.plus(reductant), outputs, MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, DURATION);
        List<MaterialProcessRuntime.SlotInput> inputs = List.of(
                new MaterialProcessRuntime.SlotInput(0, silicaStack, 1),
                new MaterialProcessRuntime.SlotInput(1, carbonStack, carbonCount));
        CompoundTag snapshot = new CompoundTag();
        snapshot.putString("Silica", silicaStack.copyWithCount(1).toString() + silicaStack.getTag());
        if (carbonCount > 1) {
            snapshot.putInt("CarbonGrams", carbonCount);
            snapshot.put("Carbon", carbonStack.getTag() == null
                    ? new CompoundTag() : carbonStack.getTag().copy());
        } else {
            snapshot.putString("Carbon", carbonStack.copyWithCount(1).toString() + carbonStack.getTag());
        }
        return new Plan(definition, inputs, List.copyOf(products), snapshot, moles);
    }

    /** Only the declared charcoal identity and its reviewed C/SiO2 constituent ledger may enter this route. */
    private static MaterialLedger charcoal(MaterialLedger ledger) {
        if (ledger.amountsMicrograms().size() != 1) return null;
        var entry = ledger.amountsMicrograms().entrySet().iterator().next();
        MaterialLot lot = entry.getKey();
        if (!lot.identity().equals(MaterialCatalog.CHARCOAL_MIX)
                || !lot.equals(MaterialDefinitions.defaultLot(MaterialCatalog.CHARCOAL_MIX).orElseThrow())
                || entry.getValue() % lot.basisMicrograms() != 0) return null;
        return lot.constituents().times(entry.getValue() / lot.basisMicrograms());
    }

    // A scale can combine complementary quartz tails. Only a complete, exact single dose needs no further split.
    private static boolean quartzFeed(MaterialLedger feed) {
        if (pure(feed, MaterialCatalog.QUARTZ)) return true;
        return feed.totalMicrograms() == QUARTZ_PER_MOLE
                && feed.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(MaterialCatalog.QUARTZ))
                && feed.elementalComposition().equals(MaterialDefinitions.basisComposition(MaterialCatalog.QUARTZ).orElseThrow());
    }

    private static boolean pure(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().size() == 1
                && ledger.amountsMicrograms().keySet().iterator().next().identity().equals(identity);
    }

    private static void addTail(List<ItemStack> products, MaterialLedger tail) {
        if (!tail.amountsMicrograms().isEmpty()) products.add(ImpurityMaterials.create(tail));
    }

    public static MaterialLedger ledger(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }

    public record Plan(MaterialProcessDefinition definition, List<MaterialProcessRuntime.SlotInput> inputs,
                       List<ItemStack> products, CompoundTag snapshot, long moles) { }
}
