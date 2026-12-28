package org.astratech.content.nativepower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/**
 * A live server-owned process that accepts shaft work through its back face.
 * The network debits the source and every intervening shaft only for returned work.
 * Receivers must not invoke external callbacks while accepting a paid work step;
 * simulation must leave inventories, work, power, clocks and visible motion unchanged.
 */
public interface MechanicalWorkReceiver {
    boolean operational();

    /** Mechanical accessors deliberately do not reuse vanilla BlockEntity method names. */
    Level mechanicalLevel();

    BlockPos mechanicalPosition();

    /** Network travel follows this direction; its opposite is the mechanical input face. */
    Direction facing();

    /** Returns only work consumed by a real process step, never a buffered promise. */
    int receiveWork(int maximum, Direction inputSide, boolean simulate);
}
