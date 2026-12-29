package org.astratech.content.processing;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.ProcessingStructure.Failure;
import org.astratech.content.processing.ProcessingStructure.Inspection;
import org.astratech.content.processing.ProcessingStructure.RatingRequirement;

/** A single horizontal gas space bounded by a lined shell, one front port and one roof hood. */
public record SealedFurnaceChamber(Supplier<? extends Block> machine, Port port,
                                   Supplier<? extends Block> lining, Optional<RatingRequirement> rating) {
    public enum Port { SIDE, BASE }
    private static final int MAX_CELLS = 9;
    private static final String HOOD = "block.astratech.lime_kiln_gas_hood";
    private static final String AIR = "message.astratech.processing.structure.expected_air";

    public Inspection inspect(Level level, BlockPos controller, Direction front) {
        if (level == null || controller == null || front == null || !front.getAxis().isHorizontal()) {
            return invalidController(controller == null ? BlockPos.ZERO : controller);
        }
        if (!level.hasChunkAt(controller)) return unloaded(controller, machine.get().getDescriptionId());
        BlockState body = level.getBlockState(controller);
        if (!body.is(machine.get()) || body.getValue(BlockStateProperties.HORIZONTAL_FACING) != front) {
            return invalidController(controller);
        }
        // The feed port is either level with the chamber or one block lower, in the base.
        BlockPos face = port == Port.BASE ? controller.above() : controller;
        BlockPos start = face.relative(front.getOpposite());
        if (!level.hasChunkAt(start)) return unloaded(start, AIR);
        if (!level.getBlockState(start).isAir()) return missing(start, AIR);
        if (level.isOutsideBuildHeight(start.below())) return missing(start.below(), lining.get().getDescriptionId());
        if (level.isOutsideBuildHeight(start.above())) return missing(start.above(), HOOD);

        // Only face-adjacent air carries gas. A second controller cannot claim this space, but
        // independent chambers may use opposite faces of a shared refractory wall.
        List<BlockPos> chamber = new ArrayList<>(MAX_CELLS);
        chamber.add(start);
        BlockPos hood = null;
        for (int head = 0; head < chamber.size(); head++) {
            BlockPos cell = chamber.get(head);
            // The floor and roof are in the same already loaded column as the cell.
            Inspection floor = checkLining(level, cell.below());
            if (floor != null) return floor;
            BlockPos roof = cell.above();
            BlockState cover = level.getBlockState(roof);
            if (cover.is(ChemistryContent.LIME_KILN_GAS_HOOD.get())) {
                if (hood != null) return missing(roof, lining.get().getDescriptionId());
                hood = roof;
            } else if (cover.isAir()) {
                return missing(roof, hood == null ? HOOD : lining.get().getDescriptionId());
            } else {
                Inspection fault = checkLining(cover, roof);
                if (fault != null) return fault;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = cell.relative(side);
                if (next.equals(face)) {
                    if (!cell.equals(start)) return missing(cell, lining.get().getDescriptionId());
                    continue;
                }
                if (chamber.contains(next)) continue;
                if (!level.hasChunkAt(next)) return unloaded(next, lining.get().getDescriptionId());
                if (!level.getBlockState(next).isAir()) continue;
                if (chamber.size() == MAX_CELLS) return missing(next, lining.get().getDescriptionId());
                // A missing side brick opens onto an unlined exterior. Point to the breach,
                // not the air outside it. Never follow the opening into the open world.
                if (level.getBlockState(next.below()).isAir() && level.getBlockState(next.above()).isAir()) {
                    return missing(cell.equals(start) ? next : cell, lining.get().getDescriptionId());
                }
                chamber.add(next);
            }
        }

        // Include all edge and corner blocks. The smallest valid envelope retains all 24
        // lining blocks of the original build. Each exterior column is tested only once.
        Set<BlockPos> visited = new HashSet<>(chamber);
        for (BlockPos cell : chamber) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos wall = cell.offset(dx, 0, dz);
                if (!visited.add(wall)) continue;
                if (!level.hasChunkAt(wall)) return unloaded(wall, lining.get().getDescriptionId());
                if (!wall.equals(controller)) {
                    Inspection fault = checkLining(level, wall);
                    if (fault != null) return fault;
                }
                if (!wall.below().equals(controller)) {
                    Inspection floor = checkLining(level, wall.below());
                    if (floor != null) return floor;
                }
                Inspection roof = checkLining(level, wall.above());
                if (roof != null) return roof;
            }
        }
        return hood == null ? missing(start.above(), HOOD) : new Inspection(Failure.FORMED, controller, Component.empty());
    }

    private Inspection checkLining(Level level, BlockPos pos) {
        return checkLining(level.getBlockState(pos), pos);
    }

    private Inspection checkLining(BlockState state, BlockPos pos) {
        if (!state.is(lining.get()) && !(lining.get() == org.astratech.registry.ModContent.KILN_BRICKS.get()
                && state.is(org.astratech.content.ceramics.CeramicsContent.MULLITE_BRICKS.get())))
            return missing(pos, lining.get().getDescriptionId());
        if (rating.isPresent() && !rating.get().supports(state)) {
            return new Inspection(Failure.MISSING_COMPONENT, pos, rating.get().diagnostic(state));
        }
        return null;
    }

    private static Inspection missing(BlockPos pos, String expected) {
        return new Inspection(Failure.MISSING_COMPONENT, pos, Component.translatable(expected));
    }

    private static Inspection unloaded(BlockPos pos, String expected) {
        return new Inspection(Failure.UNLOADED, pos, Component.translatable(expected));
    }

    private Inspection invalidController(BlockPos pos) {
        return new Inspection(Failure.INVALID_CONTROLLER, pos, Component.translatable(machine.get().getDescriptionId()));
    }
}
