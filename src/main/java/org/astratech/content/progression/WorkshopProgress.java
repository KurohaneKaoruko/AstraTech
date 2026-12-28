package org.astratech.content.progression;

import java.util.function.Predicate;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.astratech.content.kiln.KilnBlock;
import org.astratech.content.kiln.KilnBlockEntity;
import org.astratech.content.kiln.KilnMenu;
import org.astratech.content.kiln.KilnStructure;

/** Server operation hooks. Inventory discovery is handled entirely by advancement JSON. */
public final class WorkshopProgress {
    private static final ResourceLocation FORM_KILN = id("form_kiln");
    private static final ResourceLocation FIRST_REDUCTION = id("first_reduction");
    private static final ResourceLocation CRANK_ASSISTED = id("crank_assisted");

    private WorkshopProgress() {
    }

    /** Call when a server player successfully opens this controller's menu. */
    public static void onKilnOpened(ServerPlayer player, KilnBlockEntity kiln) {
        ServerLevel level = player.serverLevel();
        BlockPos controller = kiln.getBlockPos();
        if (kiln.getLevel() != level || kiln.isRemoved() || !level.hasChunkAt(controller)
                || level.getBlockEntity(controller) != kiln || !withinReach(player, controller)) {
            return;
        }
        if (KilnStructure.inspect(level, controller, kiln.getBlockState().getValue(KilnBlock.FACING)).formed()) {
            award(player, FORM_KILN, "formed");
        }
    }

    /**
     * Call only after the server commits inputs, both outputs and atmospheric emissions for a batch.
     * The predicate must match the player's current server menu to this exact controller position;
     * it must not use a client-supplied position or an inventory/product test. The hook additionally
     * checks that each matched player still has a valid kiln menu open within interaction range.
     */
    public static void onKilnCompleted(ServerLevel level, BlockPos controller,
                                       Predicate<ServerPlayer> isUsingThisKiln) {
        if (!level.hasChunkAt(controller)
                || !(level.getBlockEntity(controller) instanceof KilnBlockEntity kiln) || kiln.isRemoved()) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (player.serverLevel() == level && withinReach(player, controller)
                    && player.containerMenu instanceof KilnMenu menu && menu.stillValid(player)
                    && isUsingThisKiln.test(player)) {
                award(player, FIRST_REDUCTION, "completed");
            }
        }
    }

    /**
     * Call only after a validated server forming action actually advances two strokes with a valid
     * offhand crank. Holding a crank, rejected requests and a final stroke capped to +1 do not qualify.
     */
    public static void onCrankUsed(ServerPlayer player) {
        award(player, CRANK_ASSISTED, "assisted_stroke");
    }

    private static boolean withinReach(ServerPlayer player, BlockPos pos) {
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }

    private static void award(ServerPlayer player, ResourceLocation id, String criterion) {
        Advancement advancement = player.serverLevel().getServer().getAdvancements().getAdvancement(id);
        if (advancement != null) {
            player.getAdvancements().award(advancement, criterion);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
