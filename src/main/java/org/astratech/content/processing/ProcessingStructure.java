package org.astratech.content.processing;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.structure.StructuralMaterialRatings;

/** Shared local-coordinate multiblock inspection. It never loads neighboring chunks. */
public final class ProcessingStructure {
    private ProcessingStructure() {
    }

    /** right is controller-local clockwise, depth extends behind the outward-facing controller. */
    public record Offset(int right, int up, int depth) {
    }

    /**
     * An optional capability gate for a structure cell.
     *
     * <p>The values are game-process limits, not FE values and not a physical simulation. The
     * actual block must have an explicit entry in {@link StructuralMaterialRatings}; an unknown
     * block therefore fails a rated requirement rather than passing by name or by block tags.</p>
    */
    public record RatingRequirement(double temperatureCelsius, double pressureKPa) {
        public RatingRequirement {
            if (!Double.isFinite(temperatureCelsius) || temperatureCelsius < 0
                    || !Double.isFinite(pressureKPa) || pressureKPa < 0) {
                throw new IllegalArgumentException("Structural temperature and pressure requirements must be finite and non-negative");
            }
        }

        public boolean supports(BlockState state) {
            return StructuralMaterialRatings.supports(state, temperatureCelsius, pressureKPa);
        }

        /** A player-facing explanation for a failed capability check. */
        public Component diagnostic(BlockState state) {
            String actual = StructuralMaterialRatings.find(state)
                    .map(tier -> "registered " + tier + " ("
                            + tier.maxTemperatureCelsius() + " C / " + tier.maxPressureKPa() + " kPa)")
                    .orElse("no registered structural rating");
            return Component.literal("Requires " + temperatureCelsius + " C / " + pressureKPa
                    + " kPa structural capacity; " + actual + ".");
        }
    }

    public record Requirement(Offset offset, Predicate<BlockState> matcher, Component expected,
                              Optional<RatingRequirement> rating) {
        public Requirement(Offset offset, Predicate<BlockState> matcher, Component expected) {
            this(offset, matcher, expected, Optional.empty());
        }

        public Requirement(Offset offset, Predicate<BlockState> matcher, Component expected,
                           RatingRequirement rating) {
            this(offset, matcher, expected, Optional.ofNullable(rating));
        }

        public Requirement {
            Objects.requireNonNull(offset, "offset");
            Objects.requireNonNull(matcher, "matcher");
            Objects.requireNonNull(expected, "expected");
            Objects.requireNonNull(rating, "rating");
        }

        public static Requirement block(int right, int up, int depth, net.minecraft.world.level.block.Block block,
                                        Component expected) {
            return new Requirement(new Offset(right, up, depth), state -> state.is(block), expected);
        }

        public static Requirement block(int right, int up, int depth, net.minecraft.world.level.block.Block block,
                                        Component expected, double temperatureCelsius, double pressureKPa) {
            return blockRated(right, up, depth, block, expected, temperatureCelsius, pressureKPa);
        }

        public static Requirement blockRated(int right, int up, int depth,
                                             net.minecraft.world.level.block.Block block, Component expected,
                                             double temperatureCelsius, double pressureKPa) {
            return new Requirement(new Offset(right, up, depth), state -> state.is(block), expected,
                    new RatingRequirement(temperatureCelsius, pressureKPa));
        }

        public static Requirement tag(int right, int up, int depth, net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> tag,
                                      Component expected) {
            return new Requirement(new Offset(right, up, depth), state -> state.is(tag), expected);
        }

        public static Requirement tag(int right, int up, int depth,
                                      net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> tag,
                                      Component expected, double temperatureCelsius, double pressureKPa) {
            return tagRated(right, up, depth, tag, expected, temperatureCelsius, pressureKPa);
        }

        public static Requirement tagRated(int right, int up, int depth,
                                           net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> tag,
                                           Component expected, double temperatureCelsius, double pressureKPa) {
            return new Requirement(new Offset(right, up, depth), state -> state.is(tag), expected,
                    new RatingRequirement(temperatureCelsius, pressureKPa));
        }

        /** Adds a capability gate without changing the existing matcher or expected component. */
        public Requirement withRating(double temperatureCelsius, double pressureKPa) {
            return new Requirement(offset, matcher, expected,
                    new RatingRequirement(temperatureCelsius, pressureKPa));
        }

        /** Returns the diagnostic expected component used when the matcher passes but rating fails. */
        public Component ratingDiagnostic(BlockState state) {
            return rating.map(value -> value.diagnostic(state)).orElse(expected);
        }

        public static Requirement air(int right, int up, int depth) {
            return new Requirement(new Offset(right, up, depth), BlockState::isAir,
                    Component.translatable("message.astratech.processing.structure.expected_air"));
        }
    }

    public static Inspection inspect(Level level, BlockPos controller, Direction outwardFacing,
                                     List<Requirement> requirements) {
        if (level == null || controller == null || outwardFacing == null || !outwardFacing.getAxis().isHorizontal()) {
            return new Inspection(Failure.INVALID_CONTROLLER, controller == null ? BlockPos.ZERO : controller,
                    Component.translatable("message.astratech.processing.structure.invalid_controller"));
        }
        Direction right = outwardFacing.getClockWise();
        Direction inward = outwardFacing.getOpposite();
        for (Requirement requirement : requirements) {
            Offset offset = requirement.offset();
            BlockPos pos = controller.relative(right, offset.right()).above(offset.up()).relative(inward, offset.depth());
            if (!level.hasChunkAt(pos)) {
                return new Inspection(Failure.UNLOADED, pos, requirement.expected());
            }
            BlockState state = level.getBlockState(pos);
            if (!requirement.matcher().test(state)) {
                return new Inspection(Failure.MISSING_COMPONENT, pos, requirement.expected());
            }
            if (requirement.rating().isPresent() && !requirement.rating().get().supports(state)) {
                return new Inspection(Failure.MISSING_COMPONENT, pos, requirement.ratingDiagnostic(state));
            }
        }
        return new Inspection(Failure.FORMED, controller, Component.empty());
    }

    public enum Failure {
        FORMED,
        MISSING_COMPONENT,
        UNLOADED,
        INVALID_CONTROLLER
    }

    public record Inspection(Failure failure, BlockPos position, Component expected) {
        public Inspection {
            Objects.requireNonNull(failure, "failure");
            position = Objects.requireNonNull(position, "position").immutable();
            Objects.requireNonNull(expected, "expected");
        }

        public boolean formed() {
            return failure == Failure.FORMED;
        }

        public Component message() {
            return switch (failure) {
                case FORMED -> Component.translatable("message.astratech.processing.structure.formed");
                case MISSING_COMPONENT -> Component.translatable("message.astratech.processing.structure.missing",
                        expected, position.getX(), position.getY(), position.getZ());
                case UNLOADED -> Component.translatable("message.astratech.processing.structure.unloaded",
                        position.getX(), position.getY(), position.getZ());
                case INVALID_CONTROLLER -> Component.translatable("message.astratech.processing.structure.invalid_controller");
            };
        }
    }
}
