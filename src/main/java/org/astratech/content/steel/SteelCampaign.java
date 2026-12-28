package org.astratech.content.steel;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialProcessRuntime;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.content.processing.ProcessingTransaction;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** A sealed retort campaign. Seven separate reductions and carburizations retain their individual
 * rounding tails. Recast each time loose steel first reaches the ordinary inlet threshold. */
final class SteelCampaign {
    static final ResourceLocation ID = SteelMaterials.id("hematite_steel_campaign");
    static final int CHARGES = 7;
    static final int RECASTS = 4;
    static final int HEATS = 2 * CHARGES + RECASTS;
    static final int RATE = 4;
    static final int FE_PER_TICK = SteelProcess.FE_PER_TICK * RATE;
    static final int STAGE_TICKS = SteelProcess.DURATION / RATE;
    static final int DURATION = HEATS * STAGE_TICKS;
    private static final int FIRST = SteelRetortBlockEntity.OUTPUT_START;
    private final CompoundTag definition;
    private final CompoundTag snapshot;
    private final ProcessingTransaction.Prepared transaction;

    private SteelCampaign(CompoundTag definition, CompoundTag snapshot, ProcessingTransaction.Prepared transaction) {
        this.definition = definition;
        this.snapshot = snapshot;
        this.transaction = transaction;
    }

    static boolean accepts(int slot, ItemStack stack) {
        if (slot < 0 || slot >= FIRST || stack == null || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) {
            return false;
        }
        ItemStack expected = new ItemStack(slot == 0 ? SteelContent.HEMATITE_ORE_ITEM.get() : Items.CHARCOAL,
                stack.getCount());
        return identical(stack, expected) && SteelProcess.accepts(slot, stack);
    }

    static boolean validOutput(int slot, ItemStack stack) {
        if (slot == FIRST || slot >= 8 && slot < SteelRetortBlockEntity.SLOTS) return SteelForgingProcess.accepts(stack)
                && identical(stack, new ItemStack(SteelContent.STEEL_INGOT.get(), stack.getCount()));
        MaterialLedger actual = ImpurityMaterials.requireContents(stack);
        if (actual.amountsMicrograms().size() != 1 || !identical(stack, ImpurityMaterials.create(actual))) return false;
        var lot = actual.amountsMicrograms().keySet().iterator().next();
        return switch (slot - FIRST) {
            case 1 -> lot.equals(MaterialLot.fixed(SiliconContent.CARBON_MONOXIDE));
            case 2 -> lot.identity().equals(SteelMaterials.IRON_TAILINGS);
            case 3 -> lot.equals(SteelMaterials.steelLot());
            case 4 -> lot.equals(SteelMaterials.reducedIronLot());
            case 5 -> lot.equals(MaterialLot.fixed(MaterialDefinitions.pureElement("carbon")));
            default -> false;
        };
    }

    private static boolean identical(ItemStack actual, ItemStack expected) {
        return ItemStack.matches(actual, expected)
                && actual.save(new CompoundTag()).equals(expected.save(new CompoundTag()));
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }

    private static SteelProcess.Plan require(ItemStack feed, ItemStack carbon, SteelProcess.Mode expected, int outputs) {
        var plan = SteelProcess.prepare(feed, carbon);
        if (plan == null || plan.mode() != expected || plan.products().size() != outputs
                || plan.definition().durationTicks() != SteelProcess.DURATION) {
            throw new IllegalArgumentException("Retort subcharge cannot run in the closed campaign");
        }
        MaterialLedger used = read(feed);
        if (!carbon.isEmpty()) used = used.plus(read(carbon));
        if (!used.equals(plan.definition().input())) throw new IllegalArgumentException("Retort subcharge mismatch");
        return plan;
    }

    /** Built from the actual canonical charge. The controller invalidates this snapshot on every slot write. */
    static SteelCampaign prepare(ItemStackHandler inventory) {
        ItemStack ore = inventory.getStackInSlot(0);
        ItemStack fuel = inventory.getStackInSlot(1);
        if (ore.getCount() < CHARGES || fuel.getCount() < CHARGES) return null;
        if (!accepts(0, ore) || !accepts(1, fuel)) throw new IllegalArgumentException("Invalid retort charge");
        MaterialLedger input = read(ore.copyWithCount(CHARGES)).plus(read(fuel.copyWithCount(CHARGES)));
        var reduction = require(ore.copyWithCount(1), fuel.copyWithCount(1), SteelProcess.Mode.REDUCTION, 4);
        var reduced = reduction.products();
        var carburizing = require(reduced.get(0), reduced.get(3), SteelProcess.Mode.CARBURIZING, 4);
        var alloy = carburizing.products();
        if (!SteelForgingProcess.accepts(alloy.get(0)) || alloy.get(0).getCount() < 1
                || !reduction.definition().input().times(CHARGES).equals(input)) {
            throw new IllegalArgumentException("Unexpected campaign basis");
        }
        CompoundTag snapshot = new CompoundTag();
        snapshot.putInt("Charges", CHARGES);
        snapshot.putInt("StepFE", FE_PER_TICK);
        snapshot.put("Reduction", reduction.snapshot());
        snapshot.put("Carburizing", carburizing.snapshot());
        MaterialLedger portion = SteelProcess.looseSteel(alloy.get(1));
        ItemStack charge = ItemStack.EMPTY;
        int ingots = Math.multiplyExact(CHARGES, alloy.get(0).getCount()), castCount = 0;
        for (int index = 0; index < CHARGES; index++) {
            charge = SteelProcess.combineSteel(charge, portion);
            if (charge.isEmpty()) throw new IllegalArgumentException("Alloy inlet cannot combine loose steel");
            if (SteelProcess.looseSteel(charge).totalMicrograms() >= SteelMaterials.STEEL_INGOT_MICROGRAMS) {
                var cast = require(charge, ItemStack.EMPTY, SteelProcess.Mode.RECASTING, 2);
                var products = cast.products();
                if (!SteelForgingProcess.accepts(products.get(0)) || products.get(0).getCount() != 1) {
                    throw new IllegalArgumentException("Unexpected recast size");
                }
                snapshot.put("Recast" + (++castCount), cast.snapshot());
                ingots += products.get(0).getCount();
                charge = products.get(1);
            }
        }
        if (castCount != RECASTS || SteelProcess.DURATION != STAGE_TICKS * RATE
                || !read(alloy.get(0).copyWithCount(1)).times(ingots).plus(SteelProcess.looseSteel(charge))
                        .equals(read(alloy.get(0)).plus(portion).times(CHARGES))) {
            throw new IllegalArgumentException("Campaign recasting or heating imbalance");
        }
        // Original packet positions stay stable. Extra ingot stacks use the extension ports.
        List<ItemStack> packets = List.of(
                ImpurityMaterials.create(read(reduced.get(1)).times(CHARGES)),
                ImpurityMaterials.create(read(reduced.get(2)).times(CHARGES)), charge,
                ImpurityMaterials.create(read(alloy.get(2)).times(CHARGES)),
                ImpurityMaterials.create(read(alloy.get(3)).times(CHARGES)));
        List<ItemStack> output = new ArrayList<>();
        int remainingIngots = ingots;
        for (int slot = 0; slot < 7; slot++) {
            int count = Math.min(remainingIngots, alloy.get(0).getMaxStackSize());
            output.add(alloy.get(0).copyWithCount(count));
            remainingIngots -= count;
        }
        if (remainingIngots != 0) throw new IllegalArgumentException("Campaign ingot buffer too small");
        output.addAll(packets);
        var definition = new MaterialProcessDefinition(ID, input, output.stream().map(SteelCampaign::read).toList(),
                MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION, DURATION);
        return new SteelCampaign(definition.fingerprint(), snapshot, planOutput(inventory, output));
    }

    /** Prior packets are not process inputs. Reserve them only for an identity-preserving merge at commit. */
    private static ProcessingTransaction.Prepared planOutput(ItemStackHandler inventory, List<ItemStack> output) {
        var inputs = new ArrayList<ProcessingTransaction.Consumption>();
        var products = new ArrayList<ProcessingTransaction.Production>();
        for (int slot = 0; slot < FIRST; slot++) {
            inputs.add(new ProcessingTransaction.Consumption(slot, inventory.getStackInSlot(slot), CHARGES));
        }
        for (int index = 0; index < 7; index++) {
            if (!output.get(index).isEmpty()) products.add(new ProcessingTransaction.Production(
                    index == 0 ? FIRST : 7 + index, output.get(index)));
        }
        for (int i = 7; i < output.size(); i++) {
            int slot = FIRST + 1 + i - 7;
            ItemStack current = inventory.getStackInSlot(slot), added = output.get(i);
            if (!current.isEmpty()) {
                try {
                    MaterialLedger held = ImpurityMaterials.requireContents(current);
                    MaterialLedger incoming = ImpurityMaterials.requireContents(added);
                    if (!identical(current, ImpurityMaterials.create(held))
                            || !held.amountsMicrograms().keySet().equals(incoming.amountsMicrograms().keySet())) return null;
                    MaterialLedger joined = held.plus(incoming);
                    added = ImpurityMaterials.create(joined);
                    if (!read(added).equals(joined)) return null;
                    inputs.add(new ProcessingTransaction.Consumption(slot, current, 1));
                } catch (IllegalArgumentException | ArithmeticException blocked) {
                    return null;
                }
            }
            products.add(new ProcessingTransaction.Production(slot, added));
        }
        return ProcessingTransaction.prepare(inventory, inputs, products, slot -> slot >= FIRST);
    }

    boolean matches(CompoundTag stored) {
        return stored.getInt("Duration") == DURATION && stored.getString("Recipe").equals(ID.toString())
                && definition.equals(stored.getCompound("Definition")) && snapshot.equals(stored.getCompound("InputSnapshot"));
    }

    CompoundTag definition() { return definition.copy(); }
    CompoundTag snapshot() { return snapshot.copy(); }

    MaterialProcessRuntime.Result tick(ServerLevel level, BlockPos pos, ProcessingBatch batch, int energy) {
        if (transaction == null || !transaction.ready()) return MaterialProcessRuntime.Result.OUTPUT_BLOCKED;
        var step = batch.tickSnapshotTransactional(ID, definition, snapshot, DURATION, true,
                batch.progress() == DURATION || energy >= FE_PER_TICK, true,
                () -> ProcessingTransaction.commitDetailed(transaction));
        if (step == ProcessingBatch.TickResult.COMPLETED) {
            MaterialProcessRuntime.onAtomicCommit(level, pos, ProcessingTransaction.Result.COMMITTED);
        }
        return MaterialProcessRuntime.Result.valueOf(step.name());
    }
}
