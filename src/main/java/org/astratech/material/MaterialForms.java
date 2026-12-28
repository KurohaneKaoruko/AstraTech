package org.astratech.material;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import org.astratech.platform.forge.registry.DeferredItem;
import org.astratech.platform.forge.registry.DeferredRegister;
import org.astratech.content.electrochemistry.ElectrochemistryMaterials;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;
import org.astratech.content.electrochemistry.solar.SolarCrystallizationProcess;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.registry.ModContent;

/** Physical carriers are selected by registered root identities. Contents always come from the actual lot. */
public final class MaterialForms {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("astratech");
    private static final Map<MaterialIdentity, Units> UNITS = new HashMap<>();
    private static final Map<MaterialIdentity, DeferredItem<BatchItem>> BATCHES = new HashMap<>();
    private static final Map<MaterialIdentity, Phase> PHASES = new HashMap<>();
    private static final Map<MaterialIdentity, DeferredItem<BatchItem>> DRY = new HashMap<>();
    private static final Set<MaterialIdentity> LIQUIDS = Set.of(MaterialCatalog.WATER, MaterialCatalog.NATURAL_WATER,
            MaterialDefinitions.identity("sulfur_trioxide", MaterialKind.COMPOUND, "standard"),
            MaterialDefinitions.identity("sulfuric_acid", MaterialKind.COMPOUND, "standard"),
            MaterialDefinitions.identity("nitric_acid", MaterialKind.COMPOUND, "standard"),
            MaterialDefinitions.identity("phosphoric_acid", MaterialKind.COMPOUND, "standard"),
            ElectrochemistryMaterials.PREPARED_BRINE, ElectrochemistryMaterials.CELL_LIQUOR,
            ElectrochemistryMaterials.HYDROCHLORIC_ACID_SOLUTION, ElectrochemistryMaterials.CARBONATED_CELL_LIQUOR,
            ElectrochemistryMaterials.CALCIUM_CHLORIDE_SOLUTION, ElectrochemistryMaterials.RETURN_BRINE);
    private static final Set<MaterialIdentity> GASES = Set.of(MaterialCatalog.CARBON_DIOXIDE,
            MaterialDefinitions.identity("sulfur_dioxide", MaterialKind.COMPOUND, "standard"),
            MaterialDefinitions.identity("nitrogen_dioxide", MaterialKind.COMPOUND, "standard"),
            MaterialDefinitions.identity("nitric_oxide", MaterialKind.COMPOUND, "standard"),
            MaterialDefinitions.identity("hydrogen_fluoride", MaterialKind.COMPOUND, "standard"),
            MaterialDefinitions.identity("hydrogen_sulfide", MaterialKind.COMPOUND, "standard"),
            GasBatchPackets.Species.HYDROGEN_CHLORIDE.identity(), MaterialDefinitions.identity("carbon_monoxide", MaterialKind.COMPOUND, "standard"));
    private static final DeferredItem<BatchItem> MIXED = batch("mixed_solids", null);
    private static final DeferredItem<BatchItem> MIXED_GAS = batch("mixed_gas", null);
    private static final DeferredItem<BatchItem> SEALED = batch("sealed_mixture", null);
    private static final DeferredItem<BatchItem> HALF_BRINE = batch("half_brine", ElectrochemistryMaterials.PREPARED_BRINE);
    private static final DeferredItem<BatchItem> SPRING = batch("spring_water", MaterialCatalog.NATURAL_WATER);
    private static final DeferredItem<BatchItem> COOLANT = batch("warm_water", MaterialCatalog.WATER);
    private static final DeferredItem<BatchItem> WET_HYDROGEN = batch("wet_hydrogen", null);
    private static final DeferredItem<BatchItem> WET_CHLORINE = batch("wet_chlorine", null);

    private enum Phase { SOLID, LIQUID, GAS, UNKNOWN }
    private record Units(DeferredItem<StandardMaterialItem> gram, DeferredItem<StandardMaterialItem> kilogram) { }
    public enum Seal { ORDINARY, SPRING_WATER, WARM_WATER, WET_GAS, DRY_GAS }

    private MaterialForms() { }

    public static void register(IEventBus bus) {
        for (var element : ElementCatalog.all()) {
            var identity = MaterialDefinitions.pureElement(element.materialId());
            PHASES.put(identity, switch (element.phase()) {
                case GAS -> Phase.GAS;
                case LIQUID -> Phase.LIQUID;
                case SOLID, PREDICTED_SOLID -> Phase.SOLID;
                case UNKNOWN -> Phase.UNKNOWN;
            });
            UNITS.put(identity, new Units(unit(identity, "_gram", StandardMaterials.GRAM_MICROGRAMS),
                    unit(identity, "_kilogram", StandardMaterials.KILOGRAM_MICROGRAMS)));
        }
        for (var identity : MaterialDefinitions.all()) {
            PHASES.putIfAbsent(identity, LIQUIDS.contains(identity) ? Phase.LIQUID : GASES.contains(identity) ? Phase.GAS : Phase.SOLID);
            BATCHES.put(identity, batch(identity.materialId().getPath(), identity));
        }
        for (var species : GasBatchPackets.Species.values()) {
            DRY.put(species.identity(), batch("dry_" + species.identity().materialId().getPath(), species.identity()));
        }
        ITEMS.register(bus);
    }

    private static DeferredItem<StandardMaterialItem> unit(MaterialIdentity identity, String suffix, long mass) {
        return ITEMS.register("standard_" + identity.materialId().getPath() + suffix,
                () -> new StandardMaterialItem(mass, new Item.Properties(), identity));
    }

    private static DeferredItem<BatchItem> batch(String name, MaterialIdentity identity) {
        return ITEMS.register("batch_" + name, () -> new BatchItem(identity));
    }

    static Item unit(MaterialIdentity identity, boolean kilogram) {
        Units units = UNITS.get(identity);
        if (units == null) throw new IllegalArgumentException("Unregistered elemental material: " + identity);
        return (kilogram ? units.kilogram : units.gram).get();
    }

    /** Follow physical mixtures only. Atoms bound in a formula (e.g. H and O in water) are not free gases. */
    public static boolean containsMixedGases(MaterialLedger ledger) {
        return !ledger.amountsMicrograms().isEmpty() && containsMixedGases(ledger, new HashSet<>());
    }

    private static boolean containsMixedGases(MaterialLedger ledger, Set<MaterialIdentity> species) {
        for (MaterialLot lot : ledger.amountsMicrograms().keySet()) {
            MaterialIdentity id = lot.identity();
            if (id.kind() == MaterialKind.MIXTURE) {
                if (containsMixedGases(lot.constituents(), species)) return true;
            } else if (PHASES.get(id) == Phase.GAS && species.add(id) && species.size() > 1) {
                return true;
            }
        }
        return false;
    }

    static Item carrier(MaterialLedger ledger, Seal seal) {
        Set<MaterialIdentity> roots = ledger.amountsMicrograms().keySet().stream().map(MaterialLot::identity).collect(Collectors.toSet());
        if (roots.isEmpty()) return seal == Seal.ORDINARY ? ModContent.IMPURITY.get() : null;
        if (seal == Seal.WET_GAS) {
            // A tiny aliquot can round to zero carried water without becoming a certified dry gas.
            roots.remove(MaterialCatalog.WATER);
            if (roots.equals(Set.of(GasBatchPackets.Species.HYDROGEN.identity()))) return WET_HYDROGEN.get();
            if (roots.equals(Set.of(GasBatchPackets.Species.CHLORINE.identity()))) return WET_CHLORINE.get();
            return null;
        }
        if (roots.size() > 1) {
            if (seal != Seal.ORDINARY) return null;
            if (roots.stream().allMatch(id -> PHASES.get(id) == Phase.GAS)) return MIXED_GAS.get();
            if (roots.stream().allMatch(id -> PHASES.get(id) == Phase.SOLID)) return MIXED.get();
            return SEALED.get();
        }
        MaterialIdentity root = roots.iterator().next();
        return switch (seal) {
            case SPRING_WATER -> root.equals(MaterialCatalog.NATURAL_WATER) ? SPRING.get() : null;
            case WARM_WATER -> root.equals(MaterialCatalog.WATER) ? COOLANT.get() : null;
            case DRY_GAS -> DRY.containsKey(root) ? DRY.get(root).get() : null;
            case ORDINARY -> halfBrine(root, ledger) ? HALF_BRINE.get() : BATCHES.getOrDefault(root, SEALED).get();
            default -> null;
        };
    }

    // A half dose is a size and assay, never evidence of a particular producer.
    private static boolean halfBrine(MaterialIdentity root, MaterialLedger ledger) {
        if (!root.equals(ElectrochemistryMaterials.PREPARED_BRINE) || ledger.amountsMicrograms().size() != 1
                || ledger.totalMicrograms() != SolarCrystallizationProcess.DOSE_MICROGRAMS / 2) return false;
        var lot = ledger.amountsMicrograms().keySet().iterator().next();
        if (lot.basisMicrograms() != ledger.totalMicrograms()) return false;
        long salt = 0;
        for (var child : lot.constituents().amountsMicrograms().entrySet()) {
            var id = child.getKey().identity();
            if (id.equals(MaterialCatalog.SODIUM_CHLORIDE)) salt += child.getValue();
            else if (!id.equals(MaterialCatalog.WATER)) return false;
        }
        return salt == SolarCrystallizationProcess.SALT_MICROGRAMS / 2;
    }

    /** Reconstruct the old output fingerprint from the validated plan. Never rewrite the saved input or its payload. */
    public static boolean matchesReservation(CompoundTag saved, CompoundTag expected) {
        if (saved.equals(expected)) return true;
        CompoundTag old = expected.copy();
        for (String key : List.of("Products", "Remainders")) {
            for (Tag entry : old.getList(key, Tag.TAG_COMPOUND)) legacyOutput((CompoundTag) entry);
        }
        for (String key : List.of("Crystals", "MotherLiquor", "Remainder", "FuelRemainder", "WaterRemainder", "Flue", "Ash")) {
            legacyOutput(old.getCompound(key));
        }
        return saved.equals(old);
    }

    private static void legacyOutput(CompoundTag stack) {
        if (!stack.isEmpty() && BuiltInRegistries.ITEM.get(ResourceLocation.parse(stack.getString("id"))) instanceof BatchItem) {
            stack.putString("id", ImpurityMaterials.ITEM_ID.toString());
        }
    }

    /** Rehouse a held legacy stack in place, with all count, lot, provenance and optional components preserved. */
    public static ItemStack rehouse(ItemStack source) {
        if (source.isEmpty() || source.getCount() > source.getMaxStackSize()) return source;
        if (source.is(ModContent.MATERIAL_GRAM.get()) || source.is(ModContent.MATERIAL_KILOGRAM.get())) {
            return StandardMaterials.identity(source).filter(UNITS::containsKey)
                    .map(id -> transmuteCopy(source, unit(id, StandardMaterials.isKilogramItem(source.getItem())))).orElse(source);
        }
        if (!source.is(ModContent.IMPURITY.get())) return source;
        try {
            if (!MaterialStackData.hasCustomData(source)) return ImpurityMaterials.contents(source)
                    .filter(contents -> !contents.amountsMicrograms().isEmpty()).map(ImpurityMaterials::create).orElse(source);
            if (WaterBatchPackets.valid(source)) return transmuteCopy(source, SPRING.get());
            if (ThermalWaterPackets.isPacket(source)) return transmuteCopy(source, carrier(ThermalWaterPackets.ledger(source), Seal.WARM_WATER));
            if (WetGasBatchPackets.isPacket(source)) return transmuteCopy(source, carrier(WetGasBatchPackets.ledger(source), Seal.WET_GAS));
            return transmuteCopy(source, carrier(GasBatchPackets.ledger(source), Seal.DRY_GAS));
        } catch (RuntimeException invalid) {
            return source;
        }
    }

    private static ItemStack transmuteCopy(ItemStack source, Item target) {
        ItemStack copy = new ItemStack(target, source.getCount());
        if (source.hasTag()) copy.setTag(source.getTag().copy());
        return copy;
    }

    public static final class BatchItem extends Item {
        private final MaterialIdentity identity;

        private BatchItem(MaterialIdentity identity) {
            super(new Properties().stacksTo(1));
            this.identity = identity;
        }

        public MaterialIdentity identity() { return identity; }
    }
}
