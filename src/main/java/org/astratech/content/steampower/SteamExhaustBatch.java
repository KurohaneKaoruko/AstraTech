package org.astratech.content.steampower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.ModContent;

/** The brick-lined collector groups paid products for dispatch. Neither the hood nor the lining stores items. */
final class SteamExhaustBatch {
    static final int LIMIT = 32;
    enum Chamber { NONE, BLOCKED, READY }
    record Products(ItemStack flue, ItemStack ash) { }

    private SteamExhaustBatch() { }

    private static final int MAX_RISE = 4;

    // A straight flue may end anywhere along the rise. A brick ceiling can turn
    // it into an adjacent, enclosed pocket. Neither layout depends on shaft facing.
    static Chamber inspect(Level level, BlockPos engine) {
        boolean collared = true;
        for (int height = 1; height <= MAX_RISE; height++) {
            BlockPos cap = engine.above(height + 1);
            if (!loaded(level, cap)) return Chamber.NONE;
            if (hood(level, cap)) return lined(level, engine, height, null) ? Chamber.READY : Chamber.BLOCKED;
            if (height < 2) continue;
            // If the top seal breaks, an existing elbow still blocks the next charge.
            // Ordinary open engines have no lower lining and never scan adjacent roofs.
            if (height == 2) {
                BlockPos base = engine.above();
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if (!brick(level, base.relative(side))) { collared = false; break; }
                }
            }
            if (!collared && !brick(level, cap)) continue;
            Direction turn = null;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos outlet = cap.relative(side);
                if (!loaded(level, outlet)) return Chamber.BLOCKED;
                if (!hood(level, outlet)) continue;
                if (turn != null) return Chamber.BLOCKED;
                turn = side;
            }
            if (turn != null) return brick(level, cap) && lined(level, engine, height, turn) ? Chamber.READY : Chamber.BLOCKED;
        }
        return Chamber.NONE;
    }

    private static boolean lined(Level level, BlockPos engine, int height, Direction turn) {
        for (int y = 1; y <= height; y++) {
            BlockPos cell = engine.above(y);
            if (!open(level, cell)) return false;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (y == height && side == turn) continue;
                if (!brick(level, cell.relative(side))) return false;
            }
        }
        BlockPos terminal = engine.above(height);
        if (turn != null) {
            terminal = terminal.relative(turn);
            if (!open(level, terminal) || !brick(level, terminal.below())) return false;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (side != turn.getOpposite() && !brick(level, terminal.relative(side))) return false;
            }
        }
        return open(level, terminal.above(2));
    }

    private static boolean loaded(Level level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.hasChunkAt(pos);
    }

    private static boolean open(Level level, BlockPos pos) {
        return loaded(level, pos) && level.getBlockState(pos).isAir();
    }

    private static boolean hood(Level level, BlockPos pos) {
        return level.getBlockState(pos).is(ChemistryContent.LIME_KILN_GAS_HOOD.get());
    }

    private static boolean brick(Level level, BlockPos pos) {
        return loaded(level, pos) && level.getBlockState(pos).is(ModContent.KILN_BRICKS.get());
    }

    static Products append(int count, ItemStack flue, ItemStack ash, SteamEngineProcess.Plan plan) {
        if (count < 0 || count >= LIMIT || !SteamEngineProcess.isFlue(plan.flue()) || !SteamEngineProcess.isAsh(plan.ash())) {
            throw new IllegalArgumentException("Invalid or full steam collector");
        }
        ItemStack nextFlue = merge(count, flue, plan.flue());
        ItemStack nextAsh = merge(count, ash, plan.ash());
        if (!validFlue(nextFlue, count + 1) || !validAsh(nextAsh, count + 1)) {
            throw new IllegalArgumentException("Invalid combined steam products");
        }
        return new Products(nextFlue, nextAsh);
    }

    private static ItemStack merge(int count, ItemStack accumulated, ItemStack addition) {
        if (count == 0 != accumulated.isEmpty()) throw new IllegalArgumentException("Unpaired steam products");
        MaterialLedger old = count == 0 ? MaterialLedger.EMPTY : read(accumulated);
        MaterialLedger next = read(addition);
        MaterialLedger total = old.plus(next);
        ItemStack packed = ImpurityMaterials.create(total);
        if (!total.equals(read(packed)) || !total.elementalComposition().equals(old.elementalComposition().plus(next.elementalComposition()))) {
            throw new IllegalArgumentException("Steam batch would lose an actual lot");
        }
        return packed;
    }

    private static MaterialLedger read(ItemStack stack) {
        MaterialLedger actual = ImpurityMaterials.requireContents(stack);
        if (stack.getCount() != 1 || !ItemStack.matches(stack, ImpurityMaterials.create(actual))) {
            throw new IllegalArgumentException("Noncanonical collected steam product");
        }
        return actual;
    }

    static boolean validFlue(ItemStack stack, int count) {
        if (count == 0) return SteamEngineProcess.isFlue(stack);
        if (count < 1 || count > LIMIT) return false;
        MaterialLedger total = read(stack);
        // The immutable dry-air recipe has one exact exhaust profile. Division here validates, never produces items.
        MaterialLedger one = total.divideExact(count);
        return one.times(count).equals(total) && SteamEngineProcess.isFlue(ImpurityMaterials.create(one));
    }

    static boolean validAsh(ItemStack stack, int count) {
        if (count == 0) return SteamEngineProcess.isAsh(stack);
        if (count < 1 || count > LIMIT) return false;
        MaterialLedger ash = read(stack);
        // The silica in two successive fuel tails can differ by one microgram of oxygen. Keep both lot keys.
        return ash.totalMicrograms() == Math.multiplyExact(count, SteamEngineProcess.ASH_PER_CHARGE)
                && ash.amountsMicrograms().keySet().stream().allMatch(lot -> lot.identity().equals(MaterialCatalog.SILICON_DIOXIDE)
                        && lot.basisMicrograms() <= SteamEngineProcess.ASH_PER_CHARGE);
    }
}
