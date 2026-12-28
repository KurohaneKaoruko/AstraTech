package org.astratech.content.steel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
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

/** Fe2O3 + 3C -> 2Fe + 3CO, followed by Fe + C carburization to 0.8 wt% plain-carbon steel. */
public final class SteelProcess {
    public static final int DURATION = 400;
    public static final int FE_PER_TICK = 16;
    static final ResourceLocation RECAST = SteelMaterials.id("plain_carbon_steel_recasting");
    public static final long MAX_REDUCTION_MOLES = 10_000;
    private static final long IRON_OXIDE_PER_MOLE = 160_000_000L;
    private static final long CARBON_PER_REDUCTION_MOLE = 36_000_000L;
    private static final long IRON_PER_REDUCTION_MOLE = 112_000_000L;
    private static final long CARBON_MONOXIDE_PER_MOLE = 84_000_000L;
    private static final long IRON_PARTS_PER_STEEL_BATCH = 124L;
    private static final long STEEL_PARTS_PER_BATCH = 125L;
    private static final MaterialIdentity IRON = MaterialDefinitions.pureElement("iron");
    private static final MaterialIdentity CARBON = MaterialDefinitions.pureElement("carbon");
    private static final MaterialIdentity CARBON_MONOXIDE = SiliconContent.CARBON_MONOXIDE;

    private SteelProcess() { }

    /** Only the ordinary loose alloy packet is a casting charge. A finished part is never scrap. */
    static MaterialLedger looseSteel(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getCount() != 1 || !ImpurityMaterials.isImpurity(stack.getItem())) {
            return MaterialLedger.EMPTY;
        }
        try {
            MaterialLedger actual = ImpurityMaterials.requireContents(stack);
            if (actual.amountsMicrograms().size() != 1 || !actual.amountsMicrograms().containsKey(SteelMaterials.steelLot())) {
                return MaterialLedger.EMPTY;
            }
            // A permissive NBT codec can ignore extra fields. Never consume any wrapper, label or sidecar.
            return stack.save(new CompoundTag()).equals(ImpurityMaterials.create(actual).save(new CompoundTag()))
                    ? actual : MaterialLedger.EMPTY;
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return MaterialLedger.EMPTY;
        }
    }

    /** Coalesce exact portions at the inlet. Once a full ingot fits, the charge is locked. */
    static ItemStack combineSteel(ItemStack held, MaterialLedger incoming) {
        MaterialLedger current = looseSteel(held);
        if ((!held.isEmpty() && current.equals(MaterialLedger.EMPTY))
                || current.totalMicrograms() >= SteelMaterials.STEEL_INGOT_MICROGRAMS
                || incoming.amountsMicrograms().size() != 1 || !incoming.amountsMicrograms().containsKey(SteelMaterials.steelLot())) {
            return ItemStack.EMPTY;
        }
        try {
            return ImpurityMaterials.create(current.plus(incoming));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return ItemStack.EMPTY;
        }
    }

    public static boolean accepts(int slot, ItemStack stack) {
        if (slot < 0 || slot > 1 || stack == null || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return false;
        try {
            MaterialLedger one = read(stack);
            return slot == 0 ? reductionFeed(one) || spongeIron(one) || pure(one, IRON) || !looseSteel(stack).equals(MaterialLedger.EMPTY)
                    : slot == 1 && (pure(one, CARBON) || charcoal(one) != null);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    public static Plan prepare(ItemStack feedStack, ItemStack carbonStack) {
        if (carbonStack == null) return null;
        if (carbonStack.isEmpty()) {
            MaterialLedger steel = looseSteel(feedStack);
            if (steel.totalMicrograms() < SteelMaterials.STEEL_INGOT_MICROGRAMS) return null;
            List<ItemStack> products = new ArrayList<>();
            long ingots = cast(products, steel);
            return plan(feedStack, ItemStack.EMPTY, steel, products, ingots, Mode.RECASTING);
        }
        if (!accepts(0, feedStack) || !accepts(1, carbonStack)) return null;
        MaterialLedger feed = read(feedStack);
        if (feed.amountsMicrograms().containsKey(SteelMaterials.steelLot())) return null;
        CarbonCharge charge = carbonCharge(read(carbonStack));
        if (reductionFeed(feed)) return reduce(feedStack, carbonStack, feed, charge);
        return carburize(feedStack, carbonStack, feed, charge);
    }

    private static Plan reduce(ItemStack feedStack, ItemStack carbonStack,
                               MaterialLedger feed, CarbonCharge charge) {
        MaterialLedger minerals;
        if (isOre(feed)) {
            MaterialLot ore = feed.amountsMicrograms().keySet().iterator().next();
            minerals = ore.constituents().times(feed.totalMicrograms() / ore.basisMicrograms());
        } else {
            minerals = feed;
        }
        long oxideMass = amountOf(minerals, MaterialCatalog.IRON_OXIDE);
        if (oxideMass == 0) return null;
        MaterialLedger gangue = without(minerals, MaterialCatalog.IRON_OXIDE);
        long moles = Math.min(MAX_REDUCTION_MOLES, Math.min(oxideMass / IRON_OXIDE_PER_MOLE,
                charge.carbon().totalMicrograms() / CARBON_PER_REDUCTION_MOLE));
        if (moles == 0) return null;

        long oxideUsed = Math.multiplyExact(moles, IRON_OXIDE_PER_MOLE);
        long ironProduced = Math.multiplyExact(moles, IRON_PER_REDUCTION_MOLE);
        long gasProduced = Math.multiplyExact(moles, CARBON_MONOXIDE_PER_MOLE);
        long carbonUsed = Math.multiplyExact(moles, CARBON_PER_REDUCTION_MOLE);
        MaterialLedger reducedIron = MaterialLedger.of(SteelMaterials.reducedIronLot(), ironProduced);
        MaterialLedger gas = ledger(CARBON_MONOXIDE, gasProduced);
        MaterialLedger oxideTail = oxideMass == oxideUsed ? MaterialLedger.EMPTY
                : ledger(MaterialCatalog.IRON_OXIDE, oxideMass - oxideUsed);
        MaterialLedger tails = gangue.plus(oxideTail).plus(charge.ash());
        List<ItemStack> products = new ArrayList<>();
        products.add(ImpurityMaterials.create(reducedIron));
        products.add(ImpurityMaterials.create(gas));
        addTailings(products, tails);
        MaterialLedger carbonTail = charge.carbon().partition(carbonUsed).remainder();
        addPacket(products, carbonTail);
        return plan(feedStack, carbonStack, feed.plus(charge.source()), products, moles, Mode.REDUCTION);
    }

    private static Plan carburize(ItemStack feedStack, ItemStack carbonStack,
                                  MaterialLedger feed, CarbonCharge charge) {
        long ironMass = spongeIron(feed) ? feed.totalMicrograms() : pure(feed, IRON) ? feed.totalMicrograms() : 0L;
        if (ironMass == 0) return null;
        long alloyUnits = Math.min(charge.carbon().totalMicrograms(), ironMass / IRON_PARTS_PER_STEEL_BATCH);
        if (alloyUnits == 0) return null;
        long ironUsed = Math.multiplyExact(alloyUnits, IRON_PARTS_PER_STEEL_BATCH);
        long carbonUsed = alloyUnits;
        long steelMass = Math.multiplyExact(alloyUnits, STEEL_PARTS_PER_BATCH);
        MaterialLedger steelInput = feed.plus(charge.source());
        List<ItemStack> products = new ArrayList<>();
        cast(products, MaterialLedger.of(SteelMaterials.steelLot(), steelMass));
        if (ironMass > ironUsed) {
            MaterialLedger ironTail = spongeIron(feed)
                    ? MaterialLedger.of(SteelMaterials.reducedIronLot(), ironMass - ironUsed)
                    : ledger(IRON, ironMass - ironUsed);
            addPacket(products, ironTail);
        }
        addPacket(products, charge.carbon().partition(carbonUsed).remainder().plus(charge.ash()));
        return plan(feedStack, carbonStack, steelInput, products, alloyUnits, Mode.CARBURIZING);
    }

    /** One legal stack per heat. The exact remainder, even above 64 ingots, can feed another heat. */
    private static long cast(List<ItemStack> products, MaterialLedger steel) {
        long steelMass = steel.totalMicrograms();
        long ingots = Math.min(steelMass / SteelMaterials.STEEL_INGOT_MICROGRAMS,
                SteelContent.STEEL_INGOT.get().getMaxStackSize());
        long ingotMass = Math.multiplyExact(ingots, SteelMaterials.STEEL_INGOT_MICROGRAMS);
        if (ingots > 0) products.add(new ItemStack(SteelContent.STEEL_INGOT.get(), Math.toIntExact(ingots)));
        if (steelMass > ingotMass) {
            // Both masses are whole multiples of this lot's 125 µg basis. A sampled split would change the key.
            MaterialLot lot = steel.amountsMicrograms().keySet().iterator().next();
            addPacket(products, MaterialLedger.of(lot, steelMass - ingotMass));
        }
        return ingots;
    }

    private static Plan plan(ItemStack feed, ItemStack carbon, MaterialLedger input,
                             List<ItemStack> products, long extent, Mode mode) {
        if (products.isEmpty() || products.size() > SteelRetortBlockEntity.SLOTS - SteelRetortBlockEntity.OUTPUT_START) {
            throw new IllegalStateException("Steel process output does not fit the retort");
        }
        List<MaterialLedger> outputs = products.stream().map(MaterialStackPacking::readCanonicalStack).toList();
        ResourceIdAndRule process = switch (mode) {
            case REDUCTION -> new ResourceIdAndRule(SteelMaterials.id("hematite_carbothermic_reduction"),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            case CARBURIZING -> new ResourceIdAndRule(SteelMaterials.id("sponge_iron_carburization"),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
            case RECASTING -> new ResourceIdAndRule(RECAST, MaterialProcessAudit.Rule.IDENTITY_PRESERVING);
        };
        MaterialProcessDefinition definition = new MaterialProcessDefinition(process.id(), input, outputs,
                process.rule(), DURATION);
        var primary = new MaterialProcessRuntime.SlotInput(0, feed, 1);
        List<MaterialProcessRuntime.SlotInput> inputs = mode == Mode.RECASTING ? List.of(primary)
                : List.of(primary, new MaterialProcessRuntime.SlotInput(1, carbon, 1));
        CompoundTag snapshot = new CompoundTag();
        snapshot.putString("Feed", "1 " + BuiltInRegistries.ITEM.getKey(feed.getItem()) + MaterialStackData.describe(feed));
        if (mode != Mode.RECASTING) {
            snapshot.putString("Carbon", "1 " + BuiltInRegistries.ITEM.getKey(carbon.getItem()) + MaterialStackData.describe(carbon));
        }
        snapshot.putString("Mode", mode.name());
        snapshot.putString("Definition", definition.fingerprint().toString());
        return new Plan(definition, inputs, List.copyOf(products), snapshot, extent, mode);
    }

    private static CarbonCharge carbonCharge(MaterialLedger source) {
        if (pure(source, CARBON)) return new CarbonCharge(source, MaterialLedger.EMPTY, source);
        MaterialLot lot = source.amountsMicrograms().size() == 1
                ? source.amountsMicrograms().keySet().iterator().next() : null;
        if (lot == null || !lot.identity().equals(MaterialCatalog.CHARCOAL_MIX)
                || !lot.equals(MaterialDefinitions.defaultLot(MaterialCatalog.CHARCOAL_MIX).orElseThrow())
                || source.totalMicrograms() % lot.basisMicrograms() != 0) {
            throw new IllegalArgumentException("Steel reduction requires pure carbon or the reviewed charcoal lot");
        }
        MaterialLedger contents = lot.constituents().times(source.totalMicrograms() / lot.basisMicrograms());
        long carbonMass = amountOf(contents, CARBON);
        MaterialLedger ash = without(contents, CARBON);
        return new CarbonCharge(MaterialLedger.of(MaterialLot.fixed(CARBON), carbonMass), ash, source);
    }

    private static CarbonCharge charcoal(MaterialLedger source) {
        try {
            CarbonCharge charge = carbonCharge(source);
            return pure(source, CARBON) ? null : charge;
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }

    private static boolean reductionFeed(MaterialLedger feed) {
        return isOre(feed) || pure(feed, MaterialCatalog.IRON_OXIDE);
    }

    private static boolean isOre(MaterialLedger feed) {
        if (feed.amountsMicrograms().size() != 1) return false;
        MaterialLot lot = feed.amountsMicrograms().keySet().iterator().next();
        return lot.identity().equals(SteelMaterials.IRON_ORE) && lot.equals(SteelMaterials.oreLot())
                && feed.totalMicrograms() % lot.basisMicrograms() == 0;
    }

    private static boolean spongeIron(MaterialLedger feed) {
        return feed.amountsMicrograms().size() == 1
                && feed.amountsMicrograms().keySet().iterator().next().equals(SteelMaterials.reducedIronLot());
    }

    private static boolean pure(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().size() == 1
                && ledger.amountsMicrograms().containsKey(MaterialLot.fixed(identity));
    }

    private static long amountOf(MaterialLedger ledger, MaterialIdentity identity) {
        return ledger.amountsMicrograms().entrySet().stream()
                .filter(entry -> entry.getKey().identity().equals(identity))
                .mapToLong(Map.Entry::getValue).reduce(0L, Math::addExact);
    }

    private static MaterialLedger without(MaterialLedger source, MaterialIdentity excluded) {
        return MaterialLedger.of(source.amountsMicrograms().entrySet().stream()
                .filter(entry -> !entry.getKey().identity().equals(excluded))
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
    }

    private static MaterialLedger ledger(MaterialIdentity identity, long mass) {
        return mass == 0 ? MaterialLedger.EMPTY : MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }

    private static void addPacket(List<ItemStack> products, MaterialLedger ledger) {
        if (!ledger.amountsMicrograms().isEmpty()) products.add(ImpurityMaterials.create(ledger));
    }

    private static void addTailings(List<ItemStack> products, MaterialLedger contents) {
        if (!contents.amountsMicrograms().isEmpty()) {
            MaterialLot tailings = MaterialLot.mixture(SteelMaterials.IRON_TAILINGS, contents);
            addPacket(products, MaterialLedger.of(tailings, contents.totalMicrograms()));
        }
    }

    private static MaterialLedger read(ItemStack stack) {
        return MaterialStackPacking.readCanonicalStack(stack.copyWithCount(1));
    }

    private record CarbonCharge(MaterialLedger carbon, MaterialLedger ash, MaterialLedger source) { }
    private record ResourceIdAndRule(ResourceLocation id, MaterialProcessAudit.Rule rule) { }
    public enum Mode { REDUCTION, CARBURIZING, RECASTING }
    public record Plan(MaterialProcessDefinition definition, List<MaterialProcessRuntime.SlotInput> inputs,
                       List<ItemStack> products, CompoundTag snapshot, long extent, Mode mode) {
        public Plan {
            inputs = List.copyOf(inputs);
            products = products.stream().map(ItemStack::copy).toList();
            snapshot = snapshot.copy();
        }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
        @Override public CompoundTag snapshot() { return snapshot.copy(); }
    }
}
