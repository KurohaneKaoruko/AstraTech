package org.astratech.content.tinbronze;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.AstraTech;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialStackData;

/** Electric heat is external work; C reduces SnO2, and is not also silently burned as fuel. */
public final class TinBronzeProcess {
    public static final int DURATION = 400;
    public static final int FE_PER_TICK = 16;
    public static final long MAX_MOLES = 2_000;
    public static final ResourceLocation REDUCTION = id("cassiterite_carbon_reduction");
    public static final ResourceLocation ALLOYING = id("bronze_cu_sn_90_10_alloying");
    public static final ResourceLocation CASTING = id("bronze_rod_blank_casting");
    public static final ResourceLocation ALLOYING_CASTING = id("bronze_alloying_and_casting");
    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");
    private static final long MAX_TIN_ALLOY = TinBronzeMaterials.TIN_INGOT_MICROGRAMS;

    private TinBronzeProcess() { }

    public static boolean accepts(int slot, ItemStack stack) {
        if (stack.isEmpty() || isReferenceTin(stack)) return false;
        if (slot == 0 && MetalCastingProcess.metal(stack) != null) return true;
        try {
            MaterialLedger unit = read(stack);
            return slot == 0 ? pure(unit, MaterialCatalog.CASSITERITE) || pure(unit, TinBronzeMaterials.COPPER)
                    || TinBronzeMaterials.isBronze(unit)
                    : slot == 1 && (pure(unit, CARBON) || charcoal(unit) != null || pure(unit, TinBronzeMaterials.TIN));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    public static Plan prepare(ItemStack feedStack, ItemStack reagentStack) {
        return prepare(feedStack, reagentStack, 0);
    }

    public static Plan prepare(ItemStack feedStack, ItemStack reagentStack, int castingForm) {
        if (reagentStack.isEmpty() && MetalCastingProcess.metal(feedStack) != null) {
            return MetalCastingProcess.prepare(feedStack, reagentStack, castingForm);
        }
        if (!accepts(0, feedStack)) return null;
        MaterialLedger feed = read(feedStack);
        if (TinBronzeMaterials.isBronze(feed)) {
            if (!reagentStack.isEmpty() || feed.totalMicrograms() < TinBronzeMaterials.BRONZE_ROD_MICROGRAMS) return null;
            long castMass = Math.min(feed.totalMicrograms() / TinBronzeMaterials.BRONZE_ROD_MICROGRAMS, 4)
                    * TinBronzeMaterials.BRONZE_ROD_MICROGRAMS;
            List<ItemStack> products = new ArrayList<>();
            products.add(new ItemStack(TinBronzeContent.BRONZE_ROD_BLANK.get(),
                    (int) (castMass / TinBronzeMaterials.BRONZE_ROD_MICROGRAMS)));
            if (feed.totalMicrograms() > castMass) addTail(products, TinBronzeMaterials.bronze(feed.totalMicrograms() - castMass));
            MaterialProcessDefinition casting = definition(CASTING, feed, products,
                    MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
            return plan(casting, List.of(casting), feedStack, ItemStack.EMPTY, products, 0, Mode.CASTING);
        }
        if (!accepts(1, reagentStack)) return null;
        MaterialLedger reagent = read(reagentStack);
        if (pure(feed, MaterialCatalog.CASSITERITE)) return reduction(feedStack, reagentStack, feed, reagent);
        if (pure(feed, TinBronzeMaterials.COPPER) && pure(reagent, TinBronzeMaterials.TIN)) {
            return alloy(feedStack, reagentStack, feed, reagent);
        }
        return null;
    }

    private static Plan reduction(ItemStack feedStack, ItemStack reagentStack, MaterialLedger feed, MaterialLedger reagent) {
        MaterialLedger carbon;
        MaterialLedger ash;
        if (pure(reagent, CARBON)) {
            carbon = reagent;
            ash = MaterialLedger.EMPTY;
        } else {
            MaterialLedger constituents = charcoal(reagent);
            if (constituents == null) return null;
            var carbonEntry = constituents.amountsMicrograms().entrySet().stream()
                    .filter(entry -> entry.getKey().identity().equals(CARBON)).findFirst().orElseThrow();
            carbon = MaterialLedger.of(carbonEntry.getKey(), carbonEntry.getValue());
            var ashEntry = constituents.amountsMicrograms().entrySet().stream()
                    .filter(entry -> !entry.getKey().identity().equals(CARBON)).findFirst().orElseThrow();
            ash = MaterialLedger.of(ashEntry.getKey(), ashEntry.getValue());
        }
        long moles = Math.min(MAX_MOLES, Math.min(feed.totalMicrograms() / 150_710_000L,
                carbon.totalMicrograms() / 24_000_000L));
        if (moles == 0) return null;
        long tinMass = Math.multiplyExact(moles, 118_710_000L);
        int ingots = (int) Math.min(TinBronzeContent.TIN_INGOT.get().getMaxStackSize(),
                tinMass / TinBronzeMaterials.TIN_INGOT_MICROGRAMS);
        List<ItemStack> products = new ArrayList<>();
        if (ingots > 0) products.add(new ItemStack(TinBronzeContent.TIN_INGOT.get(), ingots));
        long tinTail = tinMass - ingots * TinBronzeMaterials.TIN_INGOT_MICROGRAMS;
        if (tinTail > 0) products.add(ImpurityMaterials.create(ledger(TinBronzeMaterials.TIN, tinTail)));
        products.add(ImpurityMaterials.create(ledger(SiliconContent.CARBON_MONOXIDE, Math.multiplyExact(moles, 56_000_000L))));
        addTail(products, feed.partition(Math.multiplyExact(moles, 150_710_000L)).remainder());
        addTail(products, carbon.partition(Math.multiplyExact(moles, 24_000_000L)).remainder());
        addTail(products, ash);
        MaterialProcessDefinition reduction = definition(REDUCTION, feed.plus(reagent), products,
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        return plan(reduction, List.of(reduction), feedStack, reagentStack, products, moles, Mode.REDUCTION);
    }

    private static Plan alloy(ItemStack feedStack, ItemStack reagentStack, MaterialLedger copper, MaterialLedger tin) {
        long tinUsed = Math.min(MAX_TIN_ALLOY, Math.min(copper.totalMicrograms() / 9, tin.totalMicrograms()));
        if (tinUsed == 0) return null;
        long copperUsed = Math.multiplyExact(tinUsed, 9);
        long bronzeMass = Math.multiplyExact(tinUsed, 10);
        MaterialLedger bronze = TinBronzeMaterials.bronze(bronzeMass);
        MaterialLedger copperTail = copper.partition(copperUsed).remainder();
        MaterialLedger tinTail = tin.partition(tinUsed).remainder();
        // First audit proves that real separate metal inputs became the specific alloy identity.
        List<MaterialLedger> alloyOutputs = new ArrayList<>(List.of(bronze));
        if (!copperTail.amountsMicrograms().isEmpty()) alloyOutputs.add(copperTail);
        if (!tinTail.amountsMicrograms().isEmpty()) alloyOutputs.add(tinTail);
        MaterialProcessDefinition alloying = new MaterialProcessDefinition(ALLOYING, copper.plus(tin), alloyOutputs,
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, DURATION);
        int blanks = (int) (bronzeMass / TinBronzeMaterials.BRONZE_ROD_MICROGRAMS);
        List<ItemStack> castProducts = new ArrayList<>();
        if (blanks > 0) castProducts.add(new ItemStack(TinBronzeContent.BRONZE_ROD_BLANK.get(), blanks));
        long heel = bronzeMass - Math.multiplyExact(blanks, TinBronzeMaterials.BRONZE_ROD_MICROGRAMS);
        if (heel > 0) addTail(castProducts, TinBronzeMaterials.bronze(heel));
        // Casting may change item form, but it must preserve the complete alloy lot, including the heel.
        MaterialProcessDefinition casting = definition(CASTING, bronze, castProducts,
                MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        List<ItemStack> products = new ArrayList<>(castProducts);
        addTail(products, copperTail);
        addTail(products, tinTail);
        MaterialProcessDefinition combined = definition(ALLOYING_CASTING, copper.plus(tin), products,
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        return plan(combined, List.of(alloying, casting), feedStack, reagentStack, products, 0, Mode.ALLOYING_CASTING);
    }

    private static Plan plan(MaterialProcessDefinition definition, List<MaterialProcessDefinition> stages,
                              ItemStack feed, ItemStack reagent, List<ItemStack> products, long moles, Mode mode) {
        List<MaterialProcessRuntime.SlotInput> inputs = new ArrayList<>();
        inputs.add(new MaterialProcessRuntime.SlotInput(0, feed, 1));
        if (!reagent.isEmpty()) inputs.add(new MaterialProcessRuntime.SlotInput(1, reagent, 1));
        CompoundTag snapshot = new CompoundTag();
        snapshot.putString("Feed", "1 " + BuiltInRegistries.ITEM.getKey(feed.getItem()) + MaterialStackData.describe(feed));
        snapshot.putString("Reagent", "1 " + BuiltInRegistries.ITEM.getKey(reagent.getItem()) + MaterialStackData.describe(reagent));
        snapshot.putString("Mode", mode.name());
        for (int index = 0; index < stages.size(); index++) snapshot.put("Stage" + index, stages.get(index).fingerprint());
        return new Plan(definition, List.copyOf(stages), List.copyOf(inputs), List.copyOf(products), snapshot, moles, mode);
    }

    private static MaterialProcessDefinition definition(ResourceLocation id, MaterialLedger input, List<ItemStack> products,
                                                          MaterialProcessAudit.Rule rule) {
        return new MaterialProcessDefinition(id, input, products.stream().map(MaterialStackPacking::readCanonicalStack).toList(),
                rule, DURATION);
    }

    private static MaterialLedger charcoal(MaterialLedger ledger) {
        if (ledger.amountsMicrograms().size() != 1) return null;
        var entry = ledger.amountsMicrograms().entrySet().iterator().next();
        MaterialLot lot = entry.getKey();
        if (!lot.identity().equals(MaterialCatalog.CHARCOAL_MIX)
                || !lot.equals(MaterialDefinitions.defaultLot(MaterialCatalog.CHARCOAL_MIX).orElseThrow())
                || entry.getValue() % lot.basisMicrograms() != 0) return null;
        return lot.constituents().times(entry.getValue() / lot.basisMicrograms());
    }

    private static boolean pure(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().size() == 1 && ledger.amountsMicrograms().keySet().iterator().next().identity().equals(identity);
    }

    private static boolean isReferenceTin(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id("tin_sample"));
    }

    private static MaterialLedger read(ItemStack stack) {
        return MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1));
    }

    private static void addTail(List<ItemStack> products, MaterialLedger tail) {
        if (!tail.amountsMicrograms().isEmpty()) products.add(ImpurityMaterials.create(tail));
    }

    public static MaterialLedger ledger(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, path); }
    public enum Mode { REDUCTION, ALLOYING_CASTING, CASTING, METAL_CASTING }
    public record Plan(MaterialProcessDefinition definition, List<MaterialProcessDefinition> stages,
                       List<MaterialProcessRuntime.SlotInput> inputs, List<ItemStack> products,
                       CompoundTag snapshot, long moles, Mode mode) {
        public Plan {
            stages = List.copyOf(stages);
            inputs = List.copyOf(inputs);
            products = products.stream().map(ItemStack::copy).toList();
            snapshot = snapshot.copy();
        }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
        @Override public CompoundTag snapshot() { return snapshot.copy(); }
    }
}
