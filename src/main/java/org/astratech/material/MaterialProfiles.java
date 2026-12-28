package org.astratech.material;

import org.astratech.content.stockroom.PacketBundleItem;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Explicit per-item mass ledger profiles. Structural estimates are separated from refining identities. */
public final class MaterialProfiles {
    public static final long MICROGRAMS_PER_KILOGRAM = MaterialPhysicalProperties.MICROGRAMS_PER_KILOGRAM;
    public static final long REFERENCE_SAMPLE_MICROGRAMS = 1_000_000L;
    public static final long COPPER_BLOCK_MICROGRAMS = MaterialPhysicalProperties.COPPER_BLOCK_MICROGRAMS;
    public static final long IRON_BLOCK_MICROGRAMS = MaterialPhysicalProperties.IRON_BLOCK_MICROGRAMS;
    public static final long GOLD_BLOCK_MICROGRAMS = MaterialPhysicalProperties.GOLD_BLOCK_MICROGRAMS;
    public static final long SILICON_REFERENCE_BLOCK_MICROGRAMS = 2_340_000_000_000L;
    public static final long COPPER_INGOT_MICROGRAMS = MaterialPhysicalProperties.COPPER_INGOT_MICROGRAMS;
    public static final long IRON_INGOT_MICROGRAMS = MaterialPhysicalProperties.IRON_INGOT_MICROGRAMS;
    public static final long GOLD_INGOT_MICROGRAMS = MaterialPhysicalProperties.GOLD_INGOT_MICROGRAMS;
    public static final long SILICON_UNIT_MICROGRAMS = SILICON_REFERENCE_BLOCK_MICROGRAMS / 9;
    public static final long COPPER_NUGGET_MICROGRAMS = MaterialPhysicalProperties.COPPER_NUGGET_EQUIVALENT_MICROGRAMS;
    public static final long IRON_NUGGET_MICROGRAMS = MaterialPhysicalProperties.IRON_NUGGET_MICROGRAMS;
    public static final long GOLD_NUGGET_MICROGRAMS = MaterialPhysicalProperties.GOLD_NUGGET_MICROGRAMS;
    public static final long RAW_COPPER_QUARTZ_OXYGEN_MICROGRAMS = 48_000_000_000L;
    public static final long COPPER_OXIDE_OXYGEN_MICROGRAMS = 252_000_000_000L;

    /** Explicitly calibrated but identity-free profiles remain useful for structure accounting only. */
    private static final Set<ResourceLocation> STRUCTURAL_ONLY = Set.of(
            id("minecraft:sand"), id("minecraft:red_sand"),
            id("minecraft:clay_ball"), id("minecraft:clay"), id("minecraft:cobblestone"),
            id("minecraft:furnace"), id("minecraft:paper"), id("astratech:kiln_bricks"),
            id("astratech:reduction_kiln"));
    private static final Map<ResourceLocation, MaterialComposition> DEFAULTS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, MaterialLot> IDENTITY_ALLOWLIST = new ConcurrentHashMap<>();
    private static final Set<ResourceLocation> UNPROFILED_PROTOTYPES = ConcurrentHashMap.newKeySet();
    private static final Set<ResourceLocation> FUNCTIONAL_EQUIPMENT = ConcurrentHashMap.newKeySet();

    static {
        defineMetal("copper", COPPER_BLOCK_MICROGRAMS, COPPER_INGOT_MICROGRAMS);
        defineMetal("iron", IRON_BLOCK_MICROGRAMS, IRON_INGOT_MICROGRAMS);
        defineMetal("gold", GOLD_BLOCK_MICROGRAMS, GOLD_INGOT_MICROGRAMS);
        define("minecraft:iron_nugget", pure("iron", IRON_NUGGET_MICROGRAMS));
        define("minecraft:gold_nugget", pure("gold", GOLD_NUGGET_MICROGRAMS));

        // Explicit legacy estimates; raw copper and charcoal receive reviewed process identities below.
        define("minecraft:raw_copper", new MaterialComposition(Map.of(
                "copper", MaterialManifest.RAW_COPPER_OXIDE_MICROGRAMS - COPPER_OXIDE_OXYGEN_MICROGRAMS, "silicon", 42_000_000_000L,
                "oxygen", Math.addExact(COPPER_OXIDE_OXYGEN_MICROGRAMS, RAW_COPPER_QUARTZ_OXYGEN_MICROGRAMS))));
        define("minecraft:charcoal", new MaterialComposition(Map.of(
                "carbon", 378_000_000_000L, "silicon", 14_000_000_000L, "oxygen", 16_000_000_000L)));
        define("astratech:copper_slag", new MaterialComposition(Map.of(
                "silicon", 182_000_000_000L, "oxygen", 208_000_000_000L)));
        MaterialComposition clayBall = new MaterialComposition(Map.of(
                "aluminium", 108_000_000_000L, "silicon", 112_000_000_000L, "oxygen", 224_000_000_000L));
        define("minecraft:clay_ball", clayBall);
        define("minecraft:clay", clayBall.times(4));
        MaterialComposition sand = new MaterialComposition(Map.of("silicon", 756_000_000_000L, "oxygen", 864_000_000_000L));
        define("minecraft:sand", sand);
        define("minecraft:red_sand", sand);
        MaterialComposition cobblestone = new MaterialComposition(Map.of(
                "silicon", 1_232_000_000_000L, "oxygen", 1_408_000_000_000L));
        define("minecraft:cobblestone", cobblestone);
        define("minecraft:furnace", cobblestone.times(8));
        MaterialComposition lining = new MaterialComposition(Map.of(
                "aluminium", 54_000_000_000L, "silicon", 245_000_000_000L, "oxygen", 328_000_000_000L));
        define("astratech:lining_mix", lining);
        define("astratech:fired_lining", lining);
        define("astratech:kiln_bricks", lining.times(4));
        define("astratech:reduction_kiln", lining.times(32).plus(cobblestone.times(8)));
        define("minecraft:paper", new MaterialComposition(Map.of(
                "carbon", 72_000_000L, "hydrogen", 10_000_000L, "oxygen", 80_000_000L)));

        registerPureIdentity("minecraft:copper_ingot", "copper");
        registerPureIdentity("minecraft:copper_block", "copper");
        registerPureIdentity("minecraft:iron_ingot", "iron");
        registerPureIdentity("minecraft:iron_block", "iron");
        registerPureIdentity("minecraft:iron_nugget", "iron");
        registerPureIdentity("minecraft:gold_ingot", "gold");
        registerPureIdentity("minecraft:gold_block", "gold");
        registerPureIdentity("minecraft:gold_nugget", "gold");
        // These two vanilla inputs have project-reviewed mass and constituent-lot contracts used by the existing kiln.
        registerIdentity("minecraft:raw_copper", MaterialDefinitions.defaultLot(MaterialCatalog.RAW_COPPER_MIX)
                .orElseThrow());
        registerIdentity("minecraft:charcoal", MaterialDefinitions.defaultLot(MaterialCatalog.CHARCOAL_MIX)
                .orElseThrow());
        registerIdentity("astratech:copper_slag", MaterialDefinitions.defaultLot(
                MaterialCatalog.COPPER_SLAG).orElseThrow());
        registerIdentity("astratech:lining_mix", MaterialDefinitions.defaultLot(
                MaterialCatalog.LINING_MIX).orElseThrow());
        registerIdentity("astratech:fired_lining", MaterialDefinitions.defaultLot(
                MaterialCatalog.FIRED_LINING).orElseThrow());

        // Item content adapters are deterministic core defaults; none of these entries grants refining permission.
        VanillaMaterialAdapters.registerCoreDefaults();
        VanillaTimberAdapters.registerCoreDefaults();
        VanillaMineralAdapters.registerCoreDefaults();
    }

    private MaterialProfiles() {
    }

    /** Only a newly created default stack is a bare feed, including defaults attached by item hooks. */
    public static boolean isUnmodifiedFeed(ItemStack stack) {
        return !stack.isEmpty() && ItemStack.isSameItemSameTags(stack, new ItemStack(stack.getItem()));
    }

    /** Explicit profile first, then dynamic lot or an item-ID profile. Unknown and empty stacks are never zero. */
    public static Optional<MaterialComposition> find(ItemStack stack) {
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        if (stack.getItem() instanceof PacketBundleItem) {
            return PacketBundleItem.contents(stack).map(contents -> contents.total().elementalComposition());
        }
        if (stack.getItem() instanceof MaterialCanisterItem) {
            return MaterialCanisterItem.contents(stack).map(MaterialCanisterItem::grossComposition);
        }
        if (MaterialStackData.has(stack, MaterialComponents.CONTAINED_MATERIAL)) {
            return Optional.empty();
        }
        if (StandardMaterials.isStandardItem(stack.getItem())) return StandardMaterials.unitComposition(stack);
        if (ImpurityMaterials.isImpurity(stack.getItem())) return ImpurityMaterials.unitComposition(stack);
        boolean hasComposition = MaterialStackData.has(stack, MaterialComponents.COMPOSITION);
        boolean hasMatter = MaterialStackData.has(stack, MaterialComponents.STANDARD_MATTER);
        boolean hasImpurity = MaterialStackData.has(stack, MaterialComponents.IMPURITY_CONTENTS);
        if ((hasComposition && (hasMatter || hasImpurity)) || (hasMatter && hasImpurity)) {
            return Optional.empty();
        }
        MaterialComposition override = MaterialStackData.get(stack, MaterialComponents.COMPOSITION);
        if (override != null) {
            return override.elements().isEmpty() ? Optional.empty() : Optional.of(override);
        }
        if (hasComposition) return Optional.empty();
        if (hasMatter) {
            return lot(stack).isPresent() ? componentComposition(stack) : Optional.empty();
        }
        if (hasImpurity || ImpurityMaterials.isImpurity(stack.getItem())) {
            return ImpurityMaterials.unitComposition(stack);
        }
        var profile = DEFAULTS.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        if (profile != null) return Optional.of(profile);
        return org.astratech.content.geology.ores.MineralImports.composition(stack);
    }

    public static MaterialComposition require(ItemStack stack) {
        return find(stack).orElseThrow(() -> new IllegalArgumentException(
                "Unknown elemental composition for " + (stack.isEmpty() ? "empty stack"
                        : BuiltInRegistries.ITEM.getKey(stack.getItem()))));
    }

    /** Returns the canonical lot only for a standard item component or an explicit item allowlist entry. */
    public static Optional<MaterialLot> lot(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem() instanceof PacketBundleItem
                || MaterialStackData.has(stack, MaterialComponents.CONTAINED_MATERIAL)
                || MaterialStackData.has(stack, MaterialComponents.COMPOSITION)
                || MaterialStackData.has(stack, MaterialComponents.IMPURITY_CONTENTS)) {
            return Optional.empty();
        }
        StandardMatterComponent component = MaterialStackData.get(stack, MaterialComponents.STANDARD_MATTER);
        if (component == null && MaterialStackData.has(stack, MaterialComponents.STANDARD_MATTER)) {
            return Optional.empty();
        }
        if (component != null) {
            if (StandardMaterials.isStandardItem(stack.getItem())) {
                return StandardMaterials.lot(stack);
            }
            MaterialLot allowlisted = IDENTITY_ALLOWLIST.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            return component.lot().equals(allowlisted) ? Optional.of(component.lot()) : Optional.empty();
        }
        var known = IDENTITY_ALLOWLIST.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        return known != null ? Optional.of(known) : org.astratech.content.geology.ores.MineralImports.lot(stack);
    }

    public static Optional<MaterialIdentity> identity(ItemStack stack) {
        return lot(stack).filter(lot -> find(stack).isPresent()).map(MaterialLot::identity);
    }

    /** Fixed item IDs with reviewed profiles may be explicitly added by a AstraTech or interop adapter. */
    public static synchronized void registerIdentity(String itemId, MaterialIdentity identity) {
        MaterialLot lot = MaterialDefinitions.defaultLot(identity).orElseThrow(() ->
                new IllegalArgumentException("Identity has no fixed default lot: " + identity.key()));
        registerIdentity(itemId, lot);
    }

    public static synchronized void registerIdentity(String itemId, MaterialLot lot) {
        ResourceLocation id = ResourceLocation.parse(itemId);
        MaterialComposition profile = DEFAULTS.get(id);
        if (profile == null) {
            throw new IllegalArgumentException("Cannot allowlist an item without an explicit mass profile: " + id);
        }
        registerKnownLot(itemId, lot);
        MaterialComposition expected = MaterialDefinitions.composition(lot, profile.totalMicrograms());
        if (!expected.equals(profile)) {
            IDENTITY_ALLOWLIST.remove(id, lot);
            throw new IllegalArgumentException("Item profile differs from its declared lot identity: " + id);
        }
    }

    /** Registers an explicit fixed-grade item profile and its identity at an exact unit mass. */
    public static synchronized void registerIdentity(String itemId, MaterialLot lot, long unitMassMicrograms) {
        if (lot == null || unitMassMicrograms <= 0) {
            throw new IllegalArgumentException("A material item needs a known lot and positive unit mass");
        }
        MaterialComposition profile = MaterialDefinitions.composition(lot, unitMassMicrograms);
        registerItem(itemId, profile);
        registerKnownLot(itemId, lot);
    }

    /**
     * Registers an external item as an exact equivalent of an already calibrated, identity-allowlisted item.
     * This intentionally copies only a reviewed item profile and never infers from item tags or names.
     */
    public static synchronized void registerInteropEquivalent(String itemId, String calibratedItemId) {
        ResourceLocation targetId = ResourceLocation.parse(itemId);
        ResourceLocation sourceId = ResourceLocation.parse(calibratedItemId);
        if (targetId.getNamespace().equals("astratech") || targetId.equals(sourceId)) {
            throw new IllegalArgumentException("Interop target must be a distinct external item: " + targetId);
        }
        MaterialComposition profile = DEFAULTS.get(sourceId);
        MaterialLot lot = IDENTITY_ALLOWLIST.get(sourceId);
        if (profile == null || lot == null
                || !MaterialDefinitions.composition(lot, profile.totalMicrograms()).equals(profile)) {
            throw new IllegalArgumentException("Interop source is not an explicitly calibrated material item: " + sourceId);
        }
        registerIdentity(targetId.toString(), lot, profile.totalMicrograms());
    }

    public static synchronized void registerIdentity(String itemId, MaterialIdentity identity, long unitMassMicrograms) {
        registerIdentity(itemId, MaterialDefinitions.lot(identity, unitMassMicrograms), unitMassMicrograms);
    }

    public static ProfilePurpose purpose(ItemStack stack) {
        if (stack.isEmpty()) {
            return ProfilePurpose.UNKNOWN;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (UNPROFILED_PROTOTYPES.contains(id)) {
            return ProfilePurpose.UNPROFILED_PROTOTYPE;
        }
        if (identity(stack).isPresent()) {
            return ProfilePurpose.TRUSTED_MATERIAL;
        }
        if (STRUCTURAL_ONLY.contains(id)) {
            return ProfilePurpose.STRUCTURAL_ONLY;
        }
        return DEFAULTS.containsKey(id) ? ProfilePurpose.STRUCTURAL_ONLY : ProfilePurpose.UNKNOWN;
    }

    public static boolean isRefiningAllowed(ItemStack stack) {
        return purpose(stack) == ProfilePurpose.TRUSTED_MATERIAL;
    }

    /** A machine should pin this actual lot before starting a batch; tags and names do not grant permission. */
    public static Optional<MaterialLot> refiningLot(ItemStack stack) {
        return isRefiningAllowed(stack) ? lot(stack) : Optional.empty();
    }

    /** The complete, count-scaled identity ledger for an explicitly allowlisted stack. */
    public static Optional<MaterialLedger> refiningLedger(ItemStack stack) {
        Optional<MaterialLot> lot = refiningLot(stack);
        if (lot.isEmpty() || stack.isEmpty()) {
            return Optional.empty();
        }
        try {
            long unitMass = find(stack).orElseThrow().totalMicrograms();
            return Optional.of(MaterialLedger.of(lot.orElseThrow(), Math.multiplyExact(unitMass, stack.getCount())));
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    public static boolean isDynamicMaterialContainer(ItemStack stack) {
        return !stack.isEmpty() && (StandardMaterials.isStandardItem(stack.getItem())
                || ImpurityMaterials.isImpurity(stack.getItem()) || stack.getItem() instanceof PacketBundleItem);
    }

    /** Declares an inert registered prototype that intentionally has no estimated material composition. */
    public static synchronized void registerUnprofiledPrototype(String itemId) {
        ResourceLocation id = ResourceLocation.parse(itemId);
        if (!id.getNamespace().equals("astratech")) {
            throw new IllegalArgumentException("Only AstraTech items can be declared as unprofiled prototypes: " + id);
        }
        if (DEFAULTS.containsKey(id) || IDENTITY_ALLOWLIST.containsKey(id)) {
            throw new IllegalStateException("An unprofiled prototype cannot also have a material profile: " + id);
        }
        UNPROFILED_PROTOTYPES.add(id);
    }

    public static boolean isUnprofiledPrototype(ItemStack stack) {
        return !stack.isEmpty() && UNPROFILED_PROTOTYPES.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static Set<ResourceLocation> unprofiledPrototypes() {
        return Set.copyOf(UNPROFILED_PROTOTYPES);
    }

    /** Optional equipment can declare an uncalibrated functional item without loading addon classes. */
    public static synchronized void registerFunctionalEquipment(String itemId) {
        ResourceLocation id = ResourceLocation.parse(itemId);
        if (DEFAULTS.containsKey(id) || IDENTITY_ALLOWLIST.containsKey(id) || UNPROFILED_PROTOTYPES.contains(id)) {
            throw new IllegalStateException("Functional equipment already has a material contract: " + id);
        }
        FUNCTIONAL_EQUIPMENT.add(id);
    }

    public static boolean isFunctionalEquipment(ItemStack stack) {
        return !stack.isEmpty() && FUNCTIONAL_EQUIPMENT.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static Set<ResourceLocation> functionalEquipment() {
        return Set.copyOf(FUNCTIONAL_EQUIPMENT);
    }

    static Optional<MaterialComposition> findKnownItem(ResourceLocation id) {
        return Optional.ofNullable(DEFAULTS.get(id));
    }

    private static Optional<MaterialComposition> componentComposition(ItemStack stack) {
        StandardMatterComponent component = MaterialStackData.get(stack, MaterialComponents.STANDARD_MATTER);
        if (component == null) {
            return Optional.empty();
        }
        MaterialLot lot = component.lot();
        long unitMass;
        if (StandardMaterials.isStandardItem(stack.getItem())) {
            unitMass = StandardMaterials.unitMass(stack.getItem());
        } else if (!lot.constituents().amountsMicrograms().isEmpty()) {
            unitMass = lot.constituents().totalMicrograms();
        } else {
            MaterialComposition declared = DEFAULTS.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            unitMass = declared == null ? MaterialDefinitions.basisMicrograms(lot) : declared.totalMicrograms();
        }
        try {
            return Optional.of(MaterialDefinitions.composition(lot, unitMass));
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    private static MaterialComposition pure(String elementId, long mass) {
        return new MaterialComposition(Map.of(elementId, mass));
    }

    private static void defineMetal(String elementId, long blockMicrograms, long ingotMicrograms) {
        define("minecraft:" + elementId + "_block", pure(elementId, blockMicrograms));
        define("minecraft:" + elementId + "_ingot", pure(elementId, ingotMicrograms));
    }

    private static void registerPureIdentity(String itemId, String elementId) {
        registerIdentity(itemId, MaterialDefinitions.pureElement(elementId));
    }

    private static void registerKnownLot(String itemId, MaterialLot lot) {
        if (!MaterialDefinitions.contains(lot.identity())) {
            throw new IllegalArgumentException("Unknown identity in item allowlist: " + lot.identity().key());
        }
        ResourceLocation id = ResourceLocation.parse(itemId);
        MaterialLot previous = IDENTITY_ALLOWLIST.putIfAbsent(id, lot);
        if (previous != null && !previous.equals(lot)) {
            throw new IllegalStateException("Conflicting item identity allowlist entry for " + id);
        }
    }

    /** Declares a nonempty structural or material profile without resolving deferred item holders. */
    public static synchronized void registerItem(String itemId, MaterialComposition composition) {
        if (composition == null || composition.elements().isEmpty()) {
            throw new IllegalArgumentException("An item profile must declare nonempty elemental contents: " + itemId);
        }
        ResourceLocation id = ResourceLocation.parse(itemId);
        if (UNPROFILED_PROTOTYPES.contains(id)) {
            throw new IllegalStateException("An unprofiled prototype cannot also have a material profile: " + id);
        }
        MaterialComposition previous = DEFAULTS.putIfAbsent(id, composition);
        if (previous != null && !previous.equals(composition)) {
            throw new IllegalStateException("Conflicting material profiles for " + id);
        }
    }

    private static void define(String itemId, MaterialComposition composition) {
        registerItem(itemId, composition);
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    public enum ProfilePurpose {
        TRUSTED_MATERIAL,
        STRUCTURAL_ONLY,
        UNPROFILED_PROTOTYPE,
        UNKNOWN
    }
}
