package org.astratech.content.aluminium;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;

/** Exact salt blending and a complete carbon-anode aluminium electrolysis charge. */
public final class AluminiumProcess {
    public static final long G = 1_000_000L;
    public static final long WIRE_MASS = 27 * G;
    public static final long WIRE_ROD_MASS = 108 * G;
    public static final long CRYOLITE_MASS = 84_000 * G;
    public static final long FLUORIDE_MASS = 16_800 * G;
    public static final long BATH_MASS = CRYOLITE_MASS + FLUORIDE_MASS;
    public static final long ALUMINA_MASS = 11_526 * G;
    public static final long ALUMINIUM_MASS = 6_102 * G;
    public static final long ANODE_CARBON_MASS = 2_034 * G;
    public static final long ANODE_SILICA_MASS = 150 * G;
    public static final long CARBON_DIOXIDE_MASS = 7_458 * G;
    public static final int TICKS = 2_400;
    public static final int FE_PER_TICK = 96;
    public static final int TEMPERATURE_CELSIUS = 960;
    public static final MaterialIdentity ALUMINIUM = MaterialDefinitions.pureElement("aluminium");
    public static final MaterialIdentity CRYOLITE = compound("cryolite");
    public static final MaterialIdentity ALUMINIUM_FLUORIDE = compound("aluminium_fluoride");
    public static final MaterialIdentity BATH = MaterialDefinitions.identity("cryolite_electrolyte",
            MaterialKind.MIXTURE, "aluminium_bath");

    private AluminiumProcess() { }

    public static void register() {
        MaterialDefinitions.registerMixture(BATH);
        MaterialProfiles.registerIdentity("astratech:aluminium_wire_rod", ALUMINIUM, WIRE_ROD_MASS);
        MaterialProfiles.registerIdentity("astratech:aluminium_wire", ALUMINIUM, WIRE_MASS);
    }

    /** A blend consumes one packet from each input and retains every complementary source lot. */
    public static Blend createBath(ItemStack cryolite, ItemStack fluoride) {
        try {
            if (!acceptsBathBlend(0, cryolite) || !acceptsBathBlend(1, fluoride)) return null;
            var first = packet(cryolite);
            var second = packet(fluoride);
            var cryoliteCut = first.partition(CRYOLITE_MASS);
            var fluorideCut = second.partition(FLUORIDE_MASS);
            var salts = cryoliteCut.portion().plus(fluorideCut.portion());
            var enclosed = MaterialLedger.of(MaterialLot.mixture(BATH, salts), salts.totalMicrograms());
            var products = new ArrayList<ItemStack>();
            products.add(ImpurityMaterials.create(enclosed));
            add(products, cryoliteCut.remainder());
            add(products, fluorideCut.remainder());
            return new Blend(first.plus(second), products);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }

    public static boolean acceptsBathBlend(int slot, ItemStack stack) {
        try {
            var value = packet(stack);
            return slot == 0 ? pure(value, CRYOLITE, CRYOLITE_MASS)
                    : slot == 1 && pure(value, ALUMINIUM_FLUORIDE, FLUORIDE_MASS);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    public static boolean accepts(int slot, ItemStack stack) {
        try {
            return switch (slot) {
                case 0 -> pure(packet(stack), MaterialCatalog.ALUMINIUM_OXIDE, ALUMINA_MASS);
                case 1 -> bathContents(stack) != null;
                case 2 -> ordinaryAnode(stack);
                default -> false;
            };
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    /** Reserves one item per input slot. Every output participates in the same material contract. */
    public static Plan prepare(ItemStack alumina, ItemStack bath, ItemStack anode) {
        try {
            if (!accepts(0, alumina) || !accepts(1, bath) || !accepts(2, anode)) return null;
            var source = packet(alumina);
            var bathLedger = packet(bath);
            var anodeLedger = read(anode.copyWithCount(1));
            var cut = source.partition(ALUMINA_MASS);
            if (!cut.portion().elementalComposition().equals(
                    amount(MaterialCatalog.ALUMINIUM_OXIDE, ALUMINA_MASS).elementalComposition())) return null;
            var anodeLot = anodeLedger.amountsMicrograms().keySet().iterator().next();
            var silica = MaterialLedger.EMPTY;
            for (var term : anodeLot.constituents().amountsMicrograms().entrySet()) {
                if (term.getKey().identity().equals(MaterialCatalog.QUARTZ)) {
                    silica = silica.plus(MaterialLedger.of(term.getKey(), term.getValue()));
                }
            }
            if (silica.totalMicrograms() != ANODE_SILICA_MASS) return null;
            var products = new ArrayList<ItemStack>();
            products.add(ImpurityMaterials.create(amount(ALUMINIUM, ALUMINIUM_MASS)));
            products.add(GasBatchPackets.create(GasBatchPackets.Species.CARBON_DIOXIDE,
                    amount(MaterialCatalog.CARBON_DIOXIDE, CARBON_DIOXIDE_MASS),
                    GasBatchPackets.MOLTEN_ALUMINIUM_ELECTROLYSIS));
            products.add(ImpurityMaterials.create(silica));
            products.add(bath.copy());
            add(products, cut.remainder());
            var input = source.plus(bathLedger).plus(anodeLedger);
            // All 2400 work steps are paid. The completed reservation then commits without another charge.
            var definition = new MaterialProcessDefinition(id("molten_aluminium_electrolysis"), input,
                    products.stream().map(AluminiumProcess::read).toList(),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, TICKS);
            var snapshot = new CompoundTag();
            snapshot.put("Input0", alumina.copyWithCount(1).save(new CompoundTag()));
            snapshot.put("Input1", bath.copyWithCount(1).save(new CompoundTag()));
            snapshot.put("Input2", anode.copyWithCount(1).save(new CompoundTag()));
            return new Plan(definition, snapshot, products);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return null;
        }
    }

    public static boolean isProduct(ItemStack stack) {
        try {
            if (!validCount(stack)) return false;
            if (MaterialStackData.hasCustomData(stack)) {
                var gas = GasBatchPackets.require(stack, GasBatchPackets.Species.CARBON_DIOXIDE);
                return gas.producer().equals(GasBatchPackets.MOLTEN_ALUMINIUM_ELECTROLYSIS);
            }
            if (bathContents(stack) != null) return true;
            var value = packet(stack);
            return pure(value, ALUMINIUM, 1) || pure(value, MaterialCatalog.ALUMINIUM_OXIDE, 1)
                    || pure(value, MaterialCatalog.QUARTZ, 1) || pure(value, CRYOLITE, 1)
                    || pure(value, ALUMINIUM_FLUORIDE, 1);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
    }

    /** Reads complete actual packets, producer-validated sealed gas and identity-calibrated parts. */
    public static MaterialLedger read(ItemStack stack) {
        if (!validCount(stack)) throw new IllegalArgumentException("Invalid material stack count");
        if (MaterialStackData.hasCustomData(stack)) return GasBatchPackets.ledger(stack);
        return MaterialStackPacking.readCanonicalStack(stack);
    }

    private static MaterialLedger packet(ItemStack stack) {
        if (!validCount(stack) || stack.getCount() != 1) return MaterialLedger.EMPTY;
        var value = ImpurityMaterials.contents(stack).orElse(MaterialLedger.EMPTY);
        return !value.amountsMicrograms().isEmpty() && ItemStack.matches(stack, ImpurityMaterials.create(value))
                ? value : MaterialLedger.EMPTY;
    }

    private static MaterialLedger bathContents(ItemStack stack) {
        var value = packet(stack);
        if (value.amountsMicrograms().size() != 1 || value.totalMicrograms() != BATH_MASS) return null;
        var root = value.amountsMicrograms().keySet().iterator().next();
        if (!root.identity().equals(BATH) || root.basisMicrograms() != BATH_MASS) return null;
        var actual = root.constituents();
        long cryolite = 0, fluoride = 0;
        for (var term : actual.amountsMicrograms().entrySet()) {
            if (term.getKey().identity().equals(CRYOLITE)) cryolite = Math.addExact(cryolite, term.getValue());
            else if (term.getKey().identity().equals(ALUMINIUM_FLUORIDE)) fluoride = Math.addExact(fluoride, term.getValue());
            else return null;
        }
        return cryolite == CRYOLITE_MASS && fluoride == FLUORIDE_MASS ? actual : null;
    }

    private static boolean ordinaryAnode(ItemStack stack) {
        return validCount(stack) && !stack.hasTag() && stack.is(EngineeringComponentContent.BAKED_CARBON_ANODE.get())
                && read(stack.copyWithCount(1)).equals(amount(EngineeringComponentMaterials.BAKED_CARBON,
                        ANODE_CARBON_MASS + ANODE_SILICA_MASS));
    }

    private static boolean pure(MaterialLedger ledger, MaterialIdentity identity, long minimum) {
        return !ledger.amountsMicrograms().isEmpty() && ledger.totalMicrograms() >= minimum
                && ledger.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(identity));
    }

    private static boolean validCount(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() >= 1 && stack.getCount() <= stack.getMaxStackSize();
    }

    private static MaterialLedger amount(MaterialIdentity identity, long mass) {
        return MaterialLedger.of(MaterialDefinitions.lot(identity, mass), mass);
    }

    private static void add(List<ItemStack> products, MaterialLedger value) {
        if (!value.amountsMicrograms().isEmpty()) products.add(ImpurityMaterials.create(value));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
    private static MaterialIdentity compound(String path) {
        return MaterialDefinitions.identity(path, MaterialKind.COMPOUND, "standard");
    }

    public record Blend(MaterialLedger input, List<ItemStack> products) {
        public Blend {
            products = products.stream().map(ItemStack::copy).toList();
            MaterialProcessAudit.requireConserved(input, products.stream().map(AluminiumProcess::read).toList(),
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION);
        }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
    }

    public record Plan(MaterialProcessDefinition definition, CompoundTag snapshot, List<ItemStack> products) {
        public Plan {
            snapshot = snapshot.copy();
            products = products.stream().map(ItemStack::copy).toList();
        }
        @Override public CompoundTag snapshot() { return snapshot.copy(); }
        @Override public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
    }
}
