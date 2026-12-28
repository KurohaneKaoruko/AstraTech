package org.astratech.content.electrochemistry;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.material.MaterialLedger;

/** Controlled, independently cooled machine contract layered over the unchanged pure absorption calculation. */
public final class ControlledAbsorptionProcess {
    public static final int VERSION = 2;
    public static final String MODEL = "controlled_hcl_absorption_dwell_v2";
    public static final int PREPARATION_TICKS = 100;
    public static final int CONTROL_FE = 12;
    public static final long HEAT_ABSORBED_MILLIJOULES = ThermalWaterPackets.HEAT_ABSORBED_MILLIJOULES;
    public static final List<Integer> INPUT_CHANNELS = List.of(0, 1, 2, 4);
    public static final List<Integer> PRODUCT_CHANNELS = List.of(3, 5);

    private ControlledAbsorptionProcess() { }

    /** H2, Cl2, optional solvent water, and independent cold coolant in that order. */
    public static Plan synthesizeAndAbsorb(ItemStack hydrogen, ItemStack chlorine,
                                           ItemStack absorptionWater, ItemStack coldCoolant) {
        if (hydrogen == null || chlorine == null || absorptionWater == null || coldCoolant == null) {
            throw new IllegalArgumentException("All four controlled absorber input channels must be explicit");
        }
        ElectrochemistryProcess.Plan chemistry = ElectrochemistryProcess.synthesizeAndAbsorb(
                hydrogen, chlorine, absorptionWater);
        ThermalWaterPackets.CoolantSplit coolant = ThermalWaterPackets.splitCoolant(coldCoolant);
        ItemStack warmWater = ThermalWaterPackets.createWarmWater(coolant.portion());
        List<ItemStack> inputs = List.of(hydrogen.copy(), chlorine.copy(), absorptionWater.copy(), coldCoolant.copy());
        List<ItemStack> products = List.of(chemistry.products().get(0), warmWater);
        List<ItemStack> remainders = List.of(chemistry.remainders().get(0), chemistry.remainders().get(1),
                chemistry.remainders().get(2), coolant.remainder());
        return new Plan(inputs, products, remainders);
    }

    private static MaterialLedger read(ItemStack stack) {
        if (ThermalWaterPackets.isPacket(stack)) return ThermalWaterPackets.ledger(stack);
        return ElectrochemistryProcess.read(stack);
    }

    public enum ProductPort { HYDROCHLORIC_ACID_SOLUTION, WARM_WATER }

    public static final class Plan {
        private final List<ItemStack> inputs;
        private final List<ItemStack> products;
        private final List<ItemStack> remainders;
        private final MaterialProcessDefinition definition;

        private Plan(List<ItemStack> inputs, List<ItemStack> products, List<ItemStack> remainders) {
            this.inputs = inputs.stream().map(ItemStack::copy).toList();
            this.products = products.stream().map(ItemStack::copy).toList();
            this.remainders = remainders.stream().map(ItemStack::copy).toList();
            if (this.inputs.size() != 4 || this.products.size() != 2 || this.remainders.size() != 4) {
                throw new IllegalArgumentException("Controlled absorber requires four inputs and two products");
            }
            MaterialLedger inputLedger = this.inputs.stream().filter(stack -> !stack.isEmpty())
                    .map(ControlledAbsorptionProcess::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
            List<MaterialLedger> allOutputs = new ArrayList<>();
            this.products.stream().map(ControlledAbsorptionProcess::read).forEach(allOutputs::add);
            this.remainders.stream().filter(stack -> !stack.isEmpty())
                    .map(ControlledAbsorptionProcess::read).forEach(allOutputs::add);
            this.definition = new MaterialProcessDefinition(ElectrochemistryMaterials.id(
                    "hydrogen_chlorine_synthesis_absorption"), inputLedger, allOutputs,
                    MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, PREPARATION_TICKS);
        }

        public List<ItemStack> inputs() { return inputs.stream().map(ItemStack::copy).toList(); }
        public List<ItemStack> products() { return products.stream().map(ItemStack::copy).toList(); }
        /** Same channel order as inputs: wet H2, wet Cl2, absorption water, cold coolant. */
        public List<ItemStack> remainders() { return remainders.stream().map(ItemStack::copy).toList(); }
        public List<ProductPort> productPorts() { return List.of(ProductPort.HYDROCHLORIC_ACID_SOLUTION, ProductPort.WARM_WATER); }
        public ItemStack product(ProductPort port) {
            return switch (port) {
                case HYDROCHLORIC_ACID_SOLUTION -> products.get(0).copy();
                case WARM_WATER -> products.get(1).copy();
            };
        }
        public MaterialProcessDefinition definition() { return definition; }
        public int workTicks() { return PREPARATION_TICKS; }
        public int controlFe() { return CONTROL_FE; }
        public long heatAbsorbedMilliJoules() { return HEAT_ABSORBED_MILLIJOULES; }

        /** Exact new absorber snapshot; other reactive stages continue using their existing schemas. */
        public CompoundTag snapshot(RegistryAccess registries) {
            CompoundTag saved = new CompoundTag();
            saved.putInt("ProcessVersion", VERSION);
            saved.putString("Model", MODEL);
            saved.put("Definition", definition.fingerprint());
            saved.putInt("Duration", PREPARATION_TICKS);
            saved.putInt("RequiredControlFe", CONTROL_FE);
            saved.putLong("HeatAbsorbedMilliJoules", HEAT_ABSORBED_MILLIJOULES);
            saved.put("Inputs", saveStacks(inputs, registries));
            saved.put("Products", saveStacks(products, registries));
            ListTag savedRemainders = new ListTag();
            for (int index = 0; index < remainders.size(); index++) {
                ItemStack stack = remainders.get(index);
                if (!stack.isEmpty()) {
                    CompoundTag entry = (CompoundTag) stack.save(new net.minecraft.nbt.CompoundTag());
                    entry.putInt("InputChannel", INPUT_CHANNELS.get(index));
                    savedRemainders.add(entry);
                }
            }
            saved.put("Remainders", savedRemainders);
            return saved;
        }

        private static ListTag saveStacks(List<ItemStack> stacks, RegistryAccess registries) {
            ListTag saved = new ListTag();
            for (ItemStack stack : stacks) saved.add(stack.save(new net.minecraft.nbt.CompoundTag()));
            return saved;
        }
    }
}
