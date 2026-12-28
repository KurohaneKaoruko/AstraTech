package org.astratech.content.forming;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

/** Fired on the game event bus only after a server player has applied real, validated manual work. */
public final class FormingStrokeEvent extends Event {
    private final ServerPlayer player;
    private final FormingBlockEntity press;
    private final int multiplier;
    private final boolean batchCompleted;

    public FormingStrokeEvent(ServerPlayer player, FormingBlockEntity press, int multiplier, boolean batchCompleted) {
        this.player = player;
        this.press = press;
        this.multiplier = multiplier;
        this.batchCompleted = batchCompleted;
    }

    public ServerPlayer player() {
        return player;
    }

    public FormingBlockEntity press() {
        return press;
    }

    public int multiplier() {
        return multiplier;
    }

    public boolean batchCompleted() {
        return batchCompleted;
    }
}
