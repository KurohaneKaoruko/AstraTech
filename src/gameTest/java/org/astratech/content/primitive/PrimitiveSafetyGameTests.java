package org.astratech.content.primitive;

import java.util.function.Consumer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrimitiveSafetyGameTests {
    private static final BlockPos SOURCE = new BlockPos(3, 2, 3);

    private PrimitiveSafetyGameTests() { }

    @GameTest(template = "empty")
    public static void collectionHonorsUseDenialsAndCancelledBreakEvents(GameTestHelper h) {
        h.setBlock(SOURCE.below(), Blocks.STONE);
        h.setBlock(SOURCE, Blocks.GRAVEL);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            position(h, player);
            player.setShiftKeyDown(true);
            for (boolean denyBlock : new boolean[] {true, false}) {
                var denied = gatheringEvent(h, player);
                if (denyBlock) denied.setUseBlock(Event.Result.DENY);
                else denied.setUseItem(Event.Result.DENY);
                MinecraftForge.EVENT_BUS.post(denied);
                h.assertTrue(!denied.isCanceled() && h.getBlockState(SOURCE).is(Blocks.GRAVEL)
                                && player.getInventory().isEmpty(),
                        "Collection must preserve another mod's explicit block/item use denial");
            }
            Consumer<BlockEvent.BreakEvent> protection = event -> {
                if (event.getPlayer() == player && event.getPos().equals(h.absolutePos(SOURCE))) event.setCanceled(true);
            };
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, BlockEvent.BreakEvent.class, protection);
            try {
                MinecraftForge.EVENT_BUS.post(gatheringEvent(h, player));
                h.assertTrue(h.getBlockState(SOURCE).is(Blocks.GRAVEL) && player.getInventory().isEmpty(),
                        "A protected source remains intact and never pays a gathering reward");
            } finally {
                MinecraftForge.EVENT_BUS.unregister(protection);
            }
            if (PrimitiveStartConfig.enabled()) {
                MinecraftForge.EVENT_BUS.post(gatheringEvent(h, player));
                h.assertTrue(h.getBlockState(SOURCE).isAir()
                                && player.getInventory().countItem(PrimitiveStartContent.KNAPPING_CORE.get()) == 4,
                        "An allowed finite source pays exactly four stone cores");
                h.assertTrue(player.getMainHandItem().isEmpty(), "A repeat click needs no inventory adjustment");
                MinecraftForge.EVENT_BUS.post(gatheringEvent(h, player));
                h.assertTrue(player.getInventory().countItem(PrimitiveStartContent.KNAPPING_CORE.get()) == 4,
                        "The consumed source cannot be collected twice");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void primitiveCraftingRetainsModifiedInputsInsteadOfErasingTheirData(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var menu = player.inventoryMenu;
            ItemStack changed = new ItemStack(Items.STICK, 2);
            changed.getOrCreateTag().putString("pack:custom_component", "keep this source intact");
            menu.getSlot(1).set(changed);
            menu.getSlot(4).set(new ItemStack(Items.STICK, 2));
            menu.clicked(0, 0, ClickType.PICKUP, player);
            h.assertTrue(menu.getCarried().isEmpty() && menu.getSlot(1).getItem().getCount() == 2
                            && menu.getSlot(4).getItem().getCount() == 2
                            && menu.getSlot(1).getItem().getTag().getString("pack:custom_component").contains("keep"),
                    "A component-bearing input is not silently flattened to the primitive tool's default profile");
            menu.getSlot(1).set(ItemStack.EMPTY);
            menu.getSlot(4).set(ItemStack.EMPTY);
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void lookingAtADifferentCampfireCancelsIgnitionWithoutWear(GameTestHelper h) {
        interruptedHold(h, player -> player.lookAt(EntityAnchorArgument.Anchor.EYES,
                Vec3.atCenterOf(h.absolutePos(SOURCE.east(2)))));
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void losingBuildPermissionCancelsIgnitionWithoutWear(GameTestHelper h) {
        interruptedHold(h, player -> player.getAbilities().mayBuild = false);
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void waterloggingAnActiveTargetCancelsIgnitionWithoutWear(GameTestHelper h) {
        interruptedHold(h, player -> h.setBlock(SOURCE, h.getBlockState(SOURCE).setValue(CampfireBlock.WATERLOGGED, true)));
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void swappingTheHeldDrillCancelsIgnitionWithoutWear(GameTestHelper h) {
        interruptedHold(h, player -> player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK)));
    }

    private static void interruptedHold(GameTestHelper h, Consumer<ServerPlayer> interrupt) {
        h.setBlock(SOURCE, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        h.setBlock(SOURCE.east(2), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        h.setBlock(SOURCE.above(3), Blocks.STONE);
        var players = new GameTestPlayers(h);
        var player = players.create();
        ItemStack drill = new ItemStack(PrimitiveStartContent.FIRE_DRILL.get());
        try {
            position(h, player);
            player.setItemInHand(InteractionHand.MAIN_HAND, drill);
            var result = player.gameMode.useItemOn(player, h.getLevel(), drill, InteractionHand.MAIN_HAND, hit(h));
            if (!PrimitiveStartConfig.enabled()) {
                h.assertTrue(!result.consumesAction() && !player.isUsingItem(), "Disabled drills remain non-intercepting");
                players.close();
                h.succeed();
                return;
            }
            h.assertTrue(result.consumesAction() && player.isUsingItem(), "The safety check begins with genuine held use");
        } catch (RuntimeException | Error problem) {
            players.close();
            throw problem;
        }
        h.onEachTick(() -> { if (player.isUsingItem()) player.doTick(); });
        h.runAfterDelay(40, () -> interrupt.accept(player));
        h.runAfterDelay(120, () -> {
            try {
                PrimitiveStartContent.FIRE_DRILL.get().finishUsingItem(drill, h.getLevel(), player);
                h.assertTrue(!h.getBlockState(SOURCE).getValue(CampfireBlock.LIT)
                                && !h.getBlockState(SOURCE.east(2)).getValue(CampfireBlock.LIT)
                                && drill.getDamageValue() == 0,
                        "An interrupted hold cannot ignite either campfire or charge tool wear, even on duplicate completion");
            } finally {
                players.close();
            }
            h.succeed();
        });
    }

    private static PlayerInteractEvent.RightClickBlock gatheringEvent(GameTestHelper h, ServerPlayer player) {
        return new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, h.absolutePos(SOURCE), hit(h));
    }

    private static BlockHitResult hit(GameTestHelper h) {
        return new BlockHitResult(Vec3.atCenterOf(h.absolutePos(SOURCE)), Direction.UP, h.absolutePos(SOURCE), false);
    }

    private static void position(GameTestHelper h, ServerPlayer player) {
        BlockPos standing = SOURCE.south(2);
        h.setBlock(standing.below(), Blocks.STONE);
        BlockPos absolute = h.absolutePos(standing);
        player.teleportTo(h.getLevel(), absolute.getX() + 0.5, absolute.getY(), absolute.getZ() + 0.5, 180, 25);
        player.setOnGround(true);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(h.absolutePos(SOURCE)).add(0, -0.2, 0));
    }
}
