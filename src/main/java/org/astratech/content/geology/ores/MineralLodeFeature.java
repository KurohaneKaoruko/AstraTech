package org.astratech.content.geology.ores;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;

/** Lenses, tilted bands, narrow fissures, weathered pockets and heavy-mineral gravel bars. */
public final class MineralLodeFeature extends Feature<BlockStateConfiguration> {
    public MineralLodeFeature() { super(BlockStateConfiguration.CODEC); }

    @Override public boolean place(FeaturePlaceContext<BlockStateConfiguration> context) {
        var state = context.config().state;
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!id.getNamespace().equals("astratech")) return false;
        var rock = MineralDeposits.deposit(id.getPath());
        if (rock == null) return false;
        var level = context.level();
        var origin = context.origin();
        var random = context.random();
        var host = TagKey.create(Registries.BLOCK, MineralDeposits.id("host/" + rock.environment()));
        boolean surface = rock.environment().equals("placer") || rock.environment().equals("laterite");
        int x = (origin.getX() & ~15) + Mth.clamp(origin.getX() & 15, 5, 10);
        int z = (origin.getZ() & ~15) + Mth.clamp(origin.getZ() & 15, 5, 10);
        int y = surface ? level.getHeight(level instanceof net.minecraft.server.level.ServerLevel
                ? Heightmap.Types.OCEAN_FLOOR : Heightmap.Types.OCEAN_FLOOR_WG, x, z) - 1 : origin.getY();
        int scan = surface ? 7 : 4;
        for (int dy = 0; dy <= scan; dy++) {
            var anchor = new BlockPos(x, y - dy, z);
            if (!available(level, anchor, host, rock)) continue;
            return deposit(level, anchor, state, host, rock, random);
        }
        return false;
    }

    private static boolean deposit(WorldGenLevel level, BlockPos anchor, BlockState block, TagKey<Block> hosts,
                                   MineralDeposits.Deposit rock, RandomSource random) {
        boolean rotate = random.nextBoolean();
        int dip = random.nextBoolean() ? 1 : -1;
        int length = 3 + random.nextInt(3);
        int drift = 0;
        int placed = 0;
        for (int u = -length; u <= length; u++) {
            if (random.nextInt(3) == 0) drift = Mth.clamp(drift + random.nextInt(3) - 1, -2, 2);
            int width = 1 + (length - Math.abs(u)) / 2;
            for (int v = -width; v <= width; v++) {
                if (u != 0 || v != 0) {
                    int skip = rock.environment().equals("placer") ? 62 : 22;
                    if (random.nextInt(100) < skip) continue;
                }
                BlockPos offset = offset(rock.environment(), u, v, dip, u == 0 ? 0 : drift);
                var pos = rotate ? anchor.offset(offset.getZ(), offset.getY(), offset.getX()) : anchor.offset(offset);
                if (available(level, pos, hosts, rock) && level.setBlock(pos, block, 2)) placed++;
            }
        }
        return placed > 0;
    }

    private static BlockPos offset(String environment, int along, int across, int dip, int drift) {
        return switch (environment) {
            case "placer", "evaporite", "bed" -> new BlockPos(along, drift / 2, across);
            case "banded" -> new BlockPos(along, dip * Math.floorDiv(along, 3) + (across == 0 ? 0 : 2 * Integer.signum(across)), across);
            case "laterite", "oxidized", "fumarole" -> new BlockPos(along, -Math.abs(across) / 2, across + drift);
            case "mafic", "metamorphic" -> new BlockPos(along, dip * along / 2 + drift, across);
            default -> new BlockPos(along, across + dip * along / 2, drift);
        };
    }

    private static boolean available(WorldGenLevel level, BlockPos pos, TagKey<Block> hosts, MineralDeposits.Deposit rock) {
        if (pos.getY() < rock.minY() || pos.getY() > rock.maxY() || level.isOutsideBuildHeight(pos)
                || !level.hasChunkAt(pos) || !level.ensureCanWrite(pos)) return false;
        BlockState state = level.getBlockState(pos);
        return !state.hasBlockEntity() && state.getFluidState().isEmpty() && !state.isAir()
                && !state.is(net.minecraft.world.level.block.Blocks.BEDROCK) && state.is(hosts);
    }
}
