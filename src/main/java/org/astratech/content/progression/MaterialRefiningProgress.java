package org.astratech.content.progression;

import net.minecraft.advancements.Advancement;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Shared progression hook for every material-processing category. Call only after an atomic batch commit. */
public final class MaterialRefiningProgress {
    private static final ResourceLocation MASS_CONSERVATION =
            ResourceLocation.fromNamespaceAndPath("astratech", "mass_conservation");
    private static final String COMPLETED = "completed";
    private static final double OBSERVER_RANGE_SQUARED = 64.0;

    private MaterialRefiningProgress() {
    }

    /** Awards the one global first-refining advancement to players present at the committed controller. */
    public static void onCompleted(ServerLevel level, BlockPos controller) {
        if (level == null || controller == null || !level.hasChunkAt(controller)) {
            return;
        }
        Advancement advancement = level.getServer().getAdvancements().getAdvancement(MASS_CONSERVATION);
        if (advancement == null) {
            return;
        }
        double x = controller.getX() + 0.5;
        double y = controller.getY() + 0.5;
        double z = controller.getZ() + 0.5;
        for (ServerPlayer player : level.players()) {
            if (player.serverLevel() == level && player.distanceToSqr(x, y, z) <= OBSERVER_RANGE_SQUARED) {
                player.getAdvancements().award(advancement, COMPLETED);
            }
        }
    }
}
