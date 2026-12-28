package org.astratech.content.processing;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.material.MaterialCanisterItem;
import org.astratech.material.ImpurityMaterials;

/** The two barrels belong to the player. The line only moves inventory, never creates work. */
public final class WorkshopLine {
    private long lastAttempt = Long.MIN_VALUE;
    private boolean moving;

    public boolean moving() {
        return moving;
    }

    public void press(Level level, BlockPos pos, FormingBlockEntity press) {
        if (!due(level, pos) || !press.operational() || !pressFrame(level, pos, press.facing())) return;
        transfer(level, press, press.facing(), press.automationInventory(), FormingBlockEntity.OUTPUT);
    }

    public void scale(Level level, BlockPos pos, StandardizationBlockEntity scale) {
        if (!due(level, pos) || !scale.operational()) return;
        BlockState hopper = level.getBlockState(pos.above());
        if (!hopper.is(Blocks.HOPPER) || hopper.getValue(HopperBlock.FACING) != Direction.DOWN
                || !hopper.getValue(HopperBlock.ENABLED)) return;
        transfer(level, scale, scale.facing(), scale.automationInventory(), StandardizationBlockEntity.INPUT_SLOTS);
    }

    private boolean due(Level level, BlockPos pos) {
        long now = level.getGameTime();
        if (level.isClientSide || moving || now == lastAttempt || ((now + pos.hashCode()) & 7) != 0) return false;
        lastAttempt = now;
        return true;
    }

    private static boolean pressFrame(Level level, BlockPos pos, Direction front) {
        BlockState head = level.getBlockState(pos.above());
        if (!head.is(Blocks.PISTON_HEAD) || head.getValue(PistonHeadBlock.FACING) != Direction.DOWN) return false;
        BlockState ram = level.getBlockState(pos.above(2));
        if (!ram.is(Blocks.PISTON) || ram.getValue(PistonBaseBlock.FACING) != Direction.DOWN
                || !ram.getValue(PistonBaseBlock.EXTENDED)) return false;
        return post(level, pos.relative(front.getClockWise())) && post(level, pos.relative(front.getCounterClockWise()));
    }

    private static boolean post(Level level, BlockPos foot) {
        return level.hasChunkAt(foot) && level.getBlockState(foot.above()).is(BlockTags.WOODEN_FENCES)
                && level.getBlockState(foot.above(2)).is(BlockTags.LOGS);
    }

    private static BarrelBlockEntity barrel(Level level, BlockPos pos, Direction front) {
        if (!level.hasChunkAt(pos)) return null;
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.BARREL) || state.getValue(BarrelBlock.FACING) != front) return null;
        if (!(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel) || barrel.isRemoved()
                || barrel.saveWithoutMetadata().contains("LootTable", net.minecraft.nbt.Tag.TAG_STRING)) return null;
        return barrel;
    }

    private void transfer(Level level, BlockEntity machine, Direction front, IItemHandler inventory, int firstOutput) {
        BlockPos pos = machine.getBlockPos();
        BarrelBlockEntity input = barrel(level, pos.relative(front.getClockWise()), front);
        BarrelBlockEntity output = barrel(level, pos.relative(front.getCounterClockWise()), front);
        if (input == null || output == null) return;
        // The machine defers its comparator callback until both inventories hold their final stacks.
        // Vanilla barrel.setItem writes the slot before notifying its own neighbours.
        boolean changed;
        moving = true;
        try {
            changed = moveOne(machine, inventory, firstOutput, input, output);
        } finally {
            moving = false;
        }
        if (changed && !machine.isRemoved() && level.getBlockEntity(pos) == machine) machine.setChanged();
    }

    private static boolean moveOne(BlockEntity machine, IItemHandler inventory, int firstOutput,
                                   BarrelBlockEntity input, BarrelBlockEntity output) {
        // One move per cycle. Even a blocked output has priority over loading more feed.
        for (int slot = firstOutput; slot < inventory.getSlots(); slot++) {
            ItemStack product = inventory.extractItem(slot, 64, true);
            if (product.isEmpty()) continue;
            return deliver(inventory, slot, product, output);
        }
        if (!hasEmptySlot(output)) return false;
        // Respect all manually or externally queued feed. A waiting shell may be supplied from above.
        for (int i = 0; i < firstOutput - 1; i++) {
            if (!inventory.getStackInSlot(i).isEmpty()) return false;
        }
        ItemStack last = inventory.getStackInSlot(firstOutput - 1);
        boolean packing = machine instanceof StandardizationBlockEntity && last.getItem() instanceof MaterialCanisterItem
                && !last.hasTag() && last.getCount() == 1;
        if (!last.isEmpty() && !packing && !(machine instanceof StandardizationBlockEntity scale && scale.hasBindingBuffer())) return false;
        for (int slot = 0; slot < input.getContainerSize(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) continue;
            if (ImpurityMaterials.contents(stack).filter(load -> load.totalMicrograms() == 0).isPresent()) continue;
            int count = machine instanceof FormingBlockEntity press ? press.lineInputCount(stack) : 1;
            if (packing) {
                var fill = MaterialCanisterItem.prepareFill(last, stack);
                if (fill.isEmpty()) continue;
                count = stack.getCount() - fill.get().material().getCount();
            }
            if (count < 1 || !inventory.insertItem(0, stack.copyWithCount(count), true).isEmpty()) continue;
            ItemStack rest = inventory.insertItem(0, stack.copyWithCount(count), false);
            int moved = count - rest.getCount();
            if (moved == 0) return false;
            input.setItem(slot, stack.copyWithCount(stack.getCount() - moved));
            return true;
        }
        return false;
    }

    private static boolean hasEmptySlot(BarrelBlockEntity barrel) {
        for (int slot = 0; slot < barrel.getContainerSize(); slot++) {
            if (barrel.getItem(slot).isEmpty()) return true;
        }
        return false;
    }

    private static boolean deliver(IItemHandler inventory, int source, ItemStack product, BarrelBlockEntity barrel) {
        int limit = Math.min(barrel.getMaxStackSize(), product.getMaxStackSize());
        int remaining = product.getCount();
        if (remaining > limit) return false;
        int empty = -1;
        for (int slot = 0; slot < barrel.getContainerSize() && remaining > 0; slot++) {
            ItemStack current = barrel.getItem(slot);
            if (current.isEmpty()) {
                if (empty < 0) empty = slot;
            } else if (ItemStack.isSameItemSameTags(current, product)) {
                remaining -= Math.max(0, limit - current.getCount());
            }
        }
        if (remaining > 0 && empty < 0) return false;
        ItemStack moved = inventory.extractItem(source, product.getCount(), false);
        if (moved.isEmpty()) return false;
        for (int slot = 0; slot < barrel.getContainerSize() && !moved.isEmpty(); slot++) {
            ItemStack current = barrel.getItem(slot);
            if (current.isEmpty() || !ItemStack.isSameItemSameTags(current, moved)) continue;
            int transfer = Math.min(moved.getCount(), limit - current.getCount());
            if (transfer <= 0) continue;
            current.grow(transfer);
            moved.shrink(transfer);
        }
        if (moved.isEmpty()) barrel.setChanged();
        else barrel.setItem(empty, moved);
        return true;
    }
}
