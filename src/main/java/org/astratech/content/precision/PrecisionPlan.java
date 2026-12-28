package org.astratech.content.precision;

import java.util.List;
import net.minecraft.world.item.ItemStack;

/** An immutable work order. The machine retains the original stacks until all steps have been paid. */
public record PrecisionPlan(String id, List<Step> steps, List<Integer> counts, List<ItemStack> outputs) {
    public static final int INPUTS = 6;
    public static final int OUTPUTS = 9;

    public PrecisionPlan {
        if (!validId(id) || steps.isEmpty() || steps.size() > 16 || counts.size() != INPUTS
                || counts.stream().anyMatch(n -> n < 0 || n > 64) || counts.stream().noneMatch(n -> n > 0)
                || outputs.isEmpty() || outputs.size() > OUTPUTS || outputs.stream().anyMatch(s -> s.isEmpty()
                        || s.getCount() > s.getMaxStackSize())) throw new IllegalArgumentException("Invalid precision work order");
        steps = List.copyOf(steps);
        counts = List.copyOf(counts);
        outputs = outputs.stream().map(ItemStack::copy).toList();
    }

    @Override public List<ItemStack> outputs() { return outputs.stream().map(ItemStack::copy).toList(); }
    public int duration() { return steps.stream().mapToInt(Step::ticks).sum(); }
    public int cost() { return steps.stream().mapToInt(s -> s.ticks * s.fePerTick).reduce(0, Math::addExact); }
    public Step at(int progress) {
        if (progress >= 0) for (Step step : steps) {
            if (progress < step.ticks) return step;
            progress -= step.ticks;
        }
        throw new IllegalArgumentException("Step outside work order");
    }
    public int paidThrough(int progress) {
        if (progress < 0 || progress > duration()) throw new IllegalArgumentException("Invalid progress");
        int paid = 0;
        for (Step step : steps) {
            int ticks = Math.min(step.ticks, progress);
            paid = Math.addExact(paid, ticks * step.fePerTick);
            progress -= ticks;
        }
        return paid;
    }
    private static boolean validId(String name) { return name != null && name.matches("[a-z][a-z0-9_]{0,47}"); }
    public record Step(String id, int ticks, int fePerTick) {
        public Step {
            if (!validId(id) || ticks < 1 || ticks > 72000 || fePerTick < 1 || fePerTick > 1024)
                throw new IllegalArgumentException("Invalid process step");
        }
    }
}
