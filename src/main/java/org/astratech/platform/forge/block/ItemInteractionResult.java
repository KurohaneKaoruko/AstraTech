package org.astratech.platform.forge.block;

import net.minecraft.world.InteractionResult;

/** Later-version item/block interaction result expressed in Forge 1.20.1 terms. */
public enum ItemInteractionResult {
    SUCCESS(InteractionResult.SUCCESS, false),
    CONSUME(InteractionResult.CONSUME, false),
    FAIL(InteractionResult.FAIL, false),
    PASS_TO_DEFAULT_BLOCK_INTERACTION(InteractionResult.PASS, true),
    SKIP_DEFAULT_BLOCK_INTERACTION(InteractionResult.PASS, false);

    private final InteractionResult result;
    private final boolean invokeEmptyHandBehavior;

    ItemInteractionResult(InteractionResult result, boolean invokeEmptyHandBehavior) {
        this.result = result;
        this.invokeEmptyHandBehavior = invokeEmptyHandBehavior;
    }

    public static ItemInteractionResult sidedSuccess(boolean clientSide) {
        return clientSide ? SUCCESS : CONSUME;
    }

    InteractionResult result() {
        return result;
    }

    boolean invokesEmptyHandBehavior() {
        return invokeEmptyHandBehavior;
    }
}
