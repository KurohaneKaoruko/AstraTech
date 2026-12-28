package org.astratech.content.geology;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;

/** Finite, nearly horizontal beds, with tapered elliptical rims and intact host interbeds. */
public final class EvaporiteLensFeature extends Feature<EvaporiteLensConfiguration> {
    private static final int MAX_SCAN_VOLUME = 7_000;
    private static final int MIN_SEDIMENTARY_CONTACT_CELLS = 4;

    public EvaporiteLensFeature() {
        super(EvaporiteLensConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<EvaporiteLensConfiguration> context) {
        EvaporiteLensConfiguration config = context.config();
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        if (!level.hasChunk(chunkX, chunkZ)) {
            return false;
        }

        // Move edge attempts inward, so even the burial/contact envelope stays in the origin chunk.
        int minChunkX = chunkX << 4;
        int minChunkZ = chunkZ << 4;
        BlockPos center = new BlockPos(
                Mth.clamp(origin.getX(), minChunkX + config.radiusX() + 1, minChunkX + 14 - config.radiusX()),
                origin.getY(),
                Mth.clamp(origin.getZ(), minChunkZ + config.radiusZ() + 1, minChunkZ + 14 - config.radiusZ()));
        BlockPos minimum = center.offset(-config.radiusX() - 1, config.minimumYOffset(), -config.radiusZ() - 1);
        BlockPos maximum = center.offset(config.radiusX() + 1, config.maximumYOffset(), config.radiusZ() + 1);
        int volume = (2 * config.radiusX() + 3) * (2 * config.radiusZ() + 3)
                * (config.maximumYOffset() - config.minimumYOffset() + 1);
        if (volume > MAX_SCAN_VOLUME || minimum.getY() < level.getMinBuildHeight()
                || maximum.getY() >= level.getMaxBuildHeight()) {
            return false;
        }

        // Validate before any write. A cave, fluid, foreign rock, BE or unavailable cell rejects the package.
        if (!isBuriedHostPackage(level, minimum, maximum, config)) {
            return false;
        }
        Set<BlockPos> replacements = planLenses(center, config, context.random());
        if (!hasSedimentaryContact(level, replacements, config)) {
            return false;
        }

        int placed = 0;
        for (BlockPos position : replacements) {
            if (level.setBlock(position, config.oreState(), 2)) {
                placed++;
            }
        }
        return placed > 0;
    }

    private static boolean isBuriedHostPackage(WorldGenLevel level, BlockPos minimum, BlockPos maximum,
                                               EvaporiteLensConfiguration config) {
        var hosts = config.hostTagKey();
        for (BlockPos position : BlockPos.betweenClosed(minimum, maximum)) {
            if (!level.ensureCanWrite(position)) {
                return false;
            }
            BlockState state = level.getBlockState(position);
            if (state.isAir() || !state.getFluidState().isEmpty() || state.is(Blocks.BEDROCK)
                    || state.hasBlockEntity() || !state.is(hosts) || level.getBlockEntity(position) != null) {
                return false;
            }
        }
        return true;
    }

    private static Set<BlockPos> planLenses(BlockPos center, EvaporiteLensConfiguration config, RandomSource random) {
        Set<BlockPos> replacements = new LinkedHashSet<>();
        for (int layer = 0; layer < config.layers(); layer++) {
            double radiusX = config.radiusX() * (0.85 + 0.15 * random.nextDouble());
            double radiusZ = config.radiusZ() * (0.85 + 0.15 * random.nextDouble());
            int tiltX = random.nextBoolean() ? 1 : -1;
            int tiltZ = random.nextBoolean() ? 1 : -1;
            for (int x = -config.radiusX(); x <= config.radiusX(); x++) {
                for (int z = -config.radiusZ(); z <= config.radiusZ(); z++) {
                    double normalizedX = x / radiusX;
                    double normalizedZ = z / radiusZ;
                    double radialDistance = normalizedX * normalizedX + normalizedZ * normalizedZ;
                    if (radialDistance > 1.0) {
                        continue;
                    }
                    int drift = (int) Math.round(config.drift() * (normalizedX * tiltX + normalizedZ * tiltZ) / 2.0);
                    int thickness = radialDistance <= 0.5 ? config.thickness() : 1;
                    BlockPos bottom = center.offset(x, layer * config.layerSpacing() + drift, z);
                    for (int height = 0; height < thickness; height++) {
                        replacements.add(bottom.above(height));
                    }
                }
            }
        }
        return replacements;
    }

    private static boolean hasSedimentaryContact(WorldGenLevel level, Set<BlockPos> replacements,
                                                 EvaporiteLensConfiguration config) {
        Set<BlockPos> contacts = new HashSet<>();
        var contactTag = config.contactTagKey();
        for (BlockPos position : replacements) {
            for (Direction direction : Direction.Plane.VERTICAL) {
                BlockPos adjacent = position.relative(direction);
                if (!replacements.contains(adjacent) && level.getBlockState(adjacent).is(contactTag)) {
                    contacts.add(adjacent);
                    if (contacts.size() >= MIN_SEDIMENTARY_CONTACT_CELLS) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
