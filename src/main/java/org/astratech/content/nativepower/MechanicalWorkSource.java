package org.astratech.content.nativepower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/**
 * A live server-owned mechanical output. Implementations account for their actual energy source;
 * work units are gameplay units, separate from FE and physical joules. Queries must not reserve work.
 */
public interface MechanicalWorkSource {
    boolean operational();

    /** Mechanical accessors deliberately do not reuse vanilla BlockEntity method names. */
    Level mechanicalLevel();

    BlockPos mechanicalPosition();

    Direction facing();

    /** Work currently funded by the source, with no offline accumulation implied by this interface. */
    int availableWork();

    /** The unspent output allowance for this server tick. Preview calls must leave it unchanged. */
    int remainingWorkOutput();

    /** Called on the server only after a downstream generator accepts this amount. */
    void commitWorkOutput(int accepted);
}
