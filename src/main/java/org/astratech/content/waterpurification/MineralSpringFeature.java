package org.astratech.content.waterpurification;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** A single exposed mountain-rock spring inventory. It places no fluid and modifies only its own origin cell. */
public final class MineralSpringFeature extends Feature<NoneFeatureConfiguration> {
    public MineralSpringFeature() { super(NoneFeatureConfiguration.CODEC); }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        var level = context.level();
        BlockPos pos = context.origin().below();
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) || !level.ensureCanWrite(pos)
                || !level.getBlockState(pos.above()).isAir() || level.getBlockEntity(pos) != null) return false;
        var host = level.getBlockState(pos);
        if (!host.is(Blocks.STONE) && !host.is(Blocks.CALCITE) && !host.is(Blocks.DEEPSLATE)) return false;
        if (!level.setBlock(pos, WaterPurificationContent.MINERAL_SPRING.get().defaultBlockState(), 2)) return false;
        if (level.getBlockEntity(pos) instanceof MineralSpringBlockEntity spring) spring.initialize(level.getSeed());
        return true;
    }
}
