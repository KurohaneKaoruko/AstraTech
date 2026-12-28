package org.astratech.content.kiln;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.structure.StructuralMaterialRatings;
import org.astratech.content.structure.StructuralMaterialTier;

public final class KilnStructure {
    public static final TagKey<Block> LININGS = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("astratech", "kiln_linings"));

    /** The reduction kiln's discrete game-process structural contract. */
    public static final double REQUIRED_TEMPERATURE_CELSIUS = 1_400.0;
    public static final double REQUIRED_PRESSURE_KPA = 1_000.0;

    /*
     * Generic blocks are an explicit kiln substitution group, not a global material tag. The
     * rating registry remains authoritative: these expected tiers are used only to describe the
     * contract in diagnostics, and an absent registry entry fails closed.
     */
    private static final Map<ResourceLocation, StructuralMaterialTier> GENERIC_LININGS = Map.of(
            ResourceLocation.fromNamespaceAndPath("astratech", "stone_structure_block"),
            StructuralMaterialTier.STONE,
            ResourceLocation.fromNamespaceAndPath("astratech", "steel_structure_block"),
            StructuralMaterialTier.STEEL,
            ResourceLocation.fromNamespaceAndPath("astratech", "high_strength_structure_block"),
            StructuralMaterialTier.HIGH_STRENGTH);

    private KilnStructure() {
    }

    // Controller: front middle of the middle layer, facing away from the chamber.
    // 9-block floor + 7-block middle ring + 8-block top ring = 24 lining blocks.
    public static boolean isFormed(Level level, BlockPos controller, Direction facing) {
        return inspect(level, controller, facing).formed();
    }

    /** Reports the first invalid cell, bottom to top and then in world X/Z order. */
    public static Inspection inspect(Level level, BlockPos controller, Direction facing) {
        BlockPos center = controller.relative(facing.getOpposite());
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    BlockPos pos = center.offset(x, y, z);
                    CellInspection cell = inspectCell(level, pos, controller, x, y, z);
                    if (cell.failure() != Failure.FORMED) {
                        return new Inspection(cell.failure(), pos, cell.diagnostic());
                    }
                }
            }
        }
        return new Inspection(Failure.FORMED, controller);
    }

    private static CellInspection inspectCell(Level level, BlockPos pos, BlockPos controller,
                                              int x, int y, int z) {
        // Test before reading block states: the kiln never loads neighboring chunks.
        if (!level.hasChunkAt(pos)) {
            return CellInspection.of(Failure.UNLOADED);
        }
        if (pos.equals(controller)) {
            return CellInspection.of(Failure.FORMED);
        }
        BlockState state = level.getBlockState(pos);
        if (x == 0 && z == 0 && y >= 0) {
            return state.isAir() ? CellInspection.of(Failure.FORMED)
                    : CellInspection.of(y == 0 ? Failure.BLOCKED_CHAMBER : Failure.BLOCKED_FLUE);
        }
        Optional<ResourceLocation> key = BuiltInRegistries.BLOCK.getResourceKey(state.getBlock())
                .map(registryKey -> registryKey.location());
        StructuralMaterialTier genericTier = key.map(GENERIC_LININGS::get).orElse(null);
        if (genericTier != null) {
            Optional<StructuralMaterialTier> registered = StructuralMaterialRatings.find(state);
            if (registered.isEmpty() || !StructuralMaterialRatings.supports(
                    state, REQUIRED_TEMPERATURE_CELSIUS, REQUIRED_PRESSURE_KPA)) {
                return CellInspection.capabilityFailure(key.orElseThrow(), genericTier, registered);
            }
            return CellInspection.of(Failure.FORMED);
        }
        // Existing kiln lining behavior is deliberately tag-based and unchanged. In particular,
        // a tag member is not replaced by a similarly named or similarly rated block.
        return state.is(LININGS) ? CellInspection.of(Failure.FORMED)
                : CellInspection.of(Failure.MISSING_LINING);
    }

    private record CellInspection(Failure failure, Component diagnostic) {
        private CellInspection {
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(diagnostic, "diagnostic");
        }

        private static CellInspection of(Failure failure) {
            return new CellInspection(failure, Component.empty());
        }

        private static CellInspection capabilityFailure(ResourceLocation key, StructuralMaterialTier expected,
                                                        Optional<StructuralMaterialTier> registered) {
            String actual = registered.map(tier -> tier + " ("
                    + tier.maxTemperatureCelsius() + " C / " + tier.maxPressureKPa() + " kPa)")
                    .orElse("unregistered");
            return new CellInspection(Failure.MISSING_LINING, Component.literal(
                    "Structural rating for " + key + " is " + actual + "; kiln requires "
                            + REQUIRED_TEMPERATURE_CELSIUS + " C / " + REQUIRED_PRESSURE_KPA
                            + " kPa (declared tier: " + expected + ")."));
        }
    }

    public enum Failure {
        FORMED,
        MISSING_LINING,
        BLOCKED_CHAMBER,
        BLOCKED_FLUE,
        UNLOADED
    }

    public record Inspection(Failure failure, BlockPos position, Component diagnostic) {
        public Inspection(Failure failure, BlockPos position) {
            this(failure, position, Component.empty());
        }

        public Inspection {
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(position, "position");
            position = position.immutable();
            Objects.requireNonNull(diagnostic, "diagnostic");
        }

        public boolean formed() {
            return failure == Failure.FORMED;
        }

        public Component message() {
            String key = switch (failure) {
                case FORMED -> "message.astratech.kiln.structure.formed";
                case MISSING_LINING -> "message.astratech.kiln.structure.missing_lining";
                case BLOCKED_CHAMBER -> "message.astratech.kiln.structure.blocked_chamber";
                case BLOCKED_FLUE -> "message.astratech.kiln.structure.blocked_flue";
                case UNLOADED -> "message.astratech.kiln.structure.unloaded";
            };
            Component base = formed() ? Component.translatable(key)
                    : Component.translatable(key, position.getX(), position.getY(), position.getZ());
            return diagnostic.getString().isEmpty() ? base : base.copy().append(" ").append(diagnostic);
        }
    }
}
