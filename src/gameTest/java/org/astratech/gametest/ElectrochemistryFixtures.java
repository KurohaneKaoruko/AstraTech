package org.astratech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import org.astratech.content.electrochemistry.ElectrochemistryConnections;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.registry.MaterialBlocks;

/** Fit real side connections without clearing neighboring machines, pipes or outlets. */
public final class ElectrochemistryFixtures {
    private ElectrochemistryFixtures() { }

    public static void filter(GameTestHelper h, BlockPos mixer, Direction side) {
        fit(h, mixer.relative(side), MaterialBlocks.FILTER_HOUSING.get());
        ready(h, mixer, Stage.PREPARE_BRINE);
    }

    public static void gasLines(GameTestHelper h, BlockPos cell, Direction first, Direction second) {
        fit(h, cell.relative(first), MaterialBlocks.CHEMICAL_MANIFOLD.get());
        fit(h, cell.relative(second), MaterialBlocks.CHEMICAL_MANIFOLD.get());
        ready(h, cell, Stage.ELECTROLYZE);
    }

    private static void fit(GameTestHelper h, BlockPos pos, Block part) {
        h.assertTrue(h.getBlockState(pos).isAir(), "Side fitting would replace " + h.getBlockState(pos) + " at " + pos);
        h.setBlock(pos, part);
    }

    private static void ready(GameTestHelper h, BlockPos pos, Stage stage) {
        var status = ElectrochemistryConnections.inspect(h.getLevel(), h.absolutePos(pos), stage);
        h.assertTrue(status == ElectrochemistryConnections.Status.READY, stage + " at " + pos + " has " + status);
    }
}
