package org.astratech.platform.forge.block;

import com.mojang.serialization.MapCodec;
import java.util.function.Function;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** Horizontal-facing block adapter for the removed 1.21 block-codec hook. */
public class HorizontalDirectionalBlock extends net.minecraft.world.level.block.HorizontalDirectionalBlock {
    public HorizontalDirectionalBlock(Properties properties) {
        super(properties);
    }

    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return MapCodec.unit(null);
    }

    protected static <T extends HorizontalDirectionalBlock> MapCodec<T> simpleCodec(
            Function<BlockBehaviour.Properties, T> ignoredFactory) {
        return MapCodec.unit(null);
    }
}
