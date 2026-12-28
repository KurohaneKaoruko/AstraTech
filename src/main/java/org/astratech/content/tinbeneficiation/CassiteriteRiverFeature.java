package org.astratech.content.tinbeneficiation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import static org.astratech.content.tinbeneficiation.TinBeneficiationMaterials.id;

/** One exposed, connected patch in a shallow river. No replacement below the top gravel layer. */
public final class CassiteriteRiverFeature extends Feature<NoneFeatureConfiguration> {
    private static final TagKey<Biome> RIVERS = TagKey.create(Registries.BIOME, id("cassiterite_rivers"));
    private static final TagKey<Block> HOST = BlockTags.create(id("cassiterite_gravel_hosts"));
    private static final TagKey<Block> CONTACT = BlockTags.create(id("cassiterite_gravel_contacts"));
    private static final int MAX_SIZE = 8;

    public CassiteriteRiverFeature() { super(NoneFeatureConfiguration.CODEC); }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        var world = context.level();
        int x0 = context.origin().getX() & ~15, z0 = context.origin().getZ() & ~15;
        int offset = context.random().nextInt(256);
        int stride = 2 * context.random().nextInt(128) + 1;
        var bed = new BlockPos[256];
        for (int i = 0; i < 256; i++) bed[i] = exposedBed(world, x0 + (i & 15), z0 + (i >> 4));
        // An odd stride visits every column exactly once even at negative chunk coordinates.
        var seen = new boolean[256];
        for (int step = 0; step < 256; step++) {
            int start = (offset + step * stride) & 255;
            if (bed[start] == null || seen[start]) continue;
            int limit = CassiteritePlacer.BLOCKS + context.random().nextInt(MAX_SIZE - CassiteritePlacer.BLOCKS + 1);
            var patch = new ArrayList<BlockPos>(limit);
            var next = new ArrayDeque<Integer>();
            next.add(start);
            seen[start] = true;
            while (!next.isEmpty() && patch.size() < limit) {
                int index = next.removeFirst();
                var pos = bed[index];
                patch.add(pos);
                for (var direction : Direction.Plane.HORIZONTAL) {
                    int x = (index & 15) + direction.getStepX(), z = (index >> 4) + direction.getStepZ();
                    if (x < 0 || x > 15 || z < 0 || z > 15) continue;
                    int column = x + 16 * z;
                    if (!seen[column] && bed[column] != null && Math.abs(bed[column].getY() - pos.getY()) <= 1) {
                        seen[column] = true;
                        next.addLast(column);
                    }
                }
            }
            if (patch.size() < CassiteritePlacer.BLOCKS) continue;
            var ore = TinBeneficiationContent.CASSITERITE_GRAVEL.get().defaultBlockState();
            for (int i = 0; i < patch.size(); i++) {
                if (!world.setBlock(patch.get(i), ore, 2)) {
                    for (int j = 0; j < i; j++) world.setBlock(patch.get(j), Blocks.GRAVEL.defaultBlockState(), 2);
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static BlockPos exposedBed(WorldGenLevel world, int x, int z) {
        int surface = world.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1;
        if (surface != world.getSeaLevel() - 1 || surface <= CassiteritePlacer.MIN_Y) return null;
        for (int depth = 0; depth <= 7; depth++) {
            var pos = new BlockPos(x, surface - depth, z);
            if (pos.getY() < CassiteritePlacer.MIN_Y) break;
            var state = world.getBlockState(pos);
            if (state.is(Blocks.WATER) && state.is(CONTACT) && state.getFluidState().isSource()) continue;
            if (depth == 0 || pos.getY() > CassiteritePlacer.MAX_Y || !state.is(Blocks.GRAVEL)
                    || !state.is(HOST) || !world.getBiome(pos).is(RIVERS) || !world.ensureCanWrite(pos)
                    || !world.getBlockState(pos.below()).isFaceSturdy(world, pos.below(), Direction.UP)) return null;
            return pos;
        }
        return null;
    }
}
