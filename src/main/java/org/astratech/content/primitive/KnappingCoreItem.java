package org.astratech.content.primitive;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.astratech.material.MaterialProfiles;

/** A second core is the hammerstone. Only the single blank being worked can carry paid strokes. */
public final class KnappingCoreItem extends Item {
    private static final String STROKES = "AstraTechKnappingStrokes";
    private static final String SINGLE = "AstraTechSingleBlank";
    private static final String LEGACY = "AstraTechKnappingBatch";
    private static final int REQUIRED_STROKES = 4;
    private record Practice(ItemStack held, int strokes) { }
    private final Map<Player, Practice> practice = new WeakHashMap<>();

    public KnappingCoreItem(Properties properties) { super(properties); }

    @Override public int getMaxStackSize(ItemStack stack) {
        return stack.hasTag() && stack.getTag().contains(SINGLE) ? 1 : super.getMaxStackSize(stack);
    }

    // Legacy stacks had a single progress counter for the whole pile. Tag only that exact old shape
    // on deserialization, before a hopper or an inventory click can split it. All fragments share one claim.
    @Override public void verifyTagAfterLoad(CompoundTag tag) {
        super.verifyTagAfterLoad(tag);
        org.astratech.platform.forge.registry.LegacyPayloads.knapping(tag);
        if (tag.size() == 1 && validStrokes(tag)) tag.putUUID(LEGACY, UUID.randomUUID());
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var stack = context.getItemInHand();
        if (!PrimitiveStartConfig.enabled() || player == null || player.isSpectator() || player.level() != context.getLevel()
                || context.getHand() != InteractionHand.MAIN_HAND || stack != player.getMainHandItem()
                || stack == player.getOffhandItem() || !validCore(stack) || !player.getOffhandItem().is(this)
                || player.getOffhandItem().getCount() > player.getOffhandItem().getMaxStackSize()
                || !MaterialProfiles.isUnmodifiedFeed(player.getOffhandItem())
                || !context.getLevel().getBlockState(context.getClickedPos()).is(BlockTags.BASE_STONE_OVERWORLD)
                || !context.getLevel().mayInteract(player, context.getClickedPos())
                || !player.mayUseItemAt(context.getClickedPos(), context.getClickedFace(), stack)) return InteractionResult.PASS;
        if (player.getCooldowns().isOnCooldown(this)) return InteractionResult.FAIL;
        if (!(context.getLevel() instanceof ServerLevel server)) return InteractionResult.SUCCESS;

        boolean creative = player.isCreative();
        UUID batch = !creative && stack.hasTag() && stack.getTag().hasUUID(LEGACY) ? stack.getTag().getUUID(LEGACY) : null;
        LegacyClaims claims = batch == null ? null : LegacyClaims.get(server);
        int previous = stack.hasTag() ? stack.getTag().getInt(STROKES) : 0;
        if (creative) {
            // Creative use restores the clicked stack's count in ServerPlayerGameMode. Never split or
            // write progress onto it, even if the player is practising with a full stack.
            var attempt = practice.get(player);
            previous = attempt != null && attempt.held() == stack ? attempt.strokes() : 0;
        } else {
            practice.remove(player);
            if (claims != null && claims.used(batch)) previous = 0;
        }
        int strokes = previous + 1;
        boolean finished = strokes == REQUIRED_STROKES;
        var inventory = player.getInventory();
        Map<Integer, ItemStack> changes = new HashMap<>();
        // Before charging a stroke, reserve every destination. Keep the hammerstone and armour untouched.
        if (finished && !creative && stack.getCount() == 1) changes.put(inventory.selected, ItemStack.EMPTY);
        if (!finished && !creative && stack.getCount() > 1 && !reserve(inventory, changes, new ItemStack(this, stack.getCount() - 1))
                || finished && (!reserve(inventory, changes, new ItemStack(PrimitiveStartContent.STONE_CUTTING_EDGE.get()))
                        || !reserve(inventory, changes, new ItemStack(PrimitiveStartContent.STONE_FLAKES.get())))) {
            player.displayClientMessage(Component.translatable("message.astratech.primitive.knapping_space"), true);
            return InteractionResult.FAIL;
        }

        if (creative) {
            if (finished) practice.remove(player);
            else practice.put(player, new Practice(stack, strokes));
        } else {
            if (claims != null) claims.redeem(batch);
            if (finished) {
                stack.setTag(null);
                stack.shrink(1);
            } else {
                stack.setCount(1);
                var progress = new CompoundTag();
                progress.putBoolean(SINGLE, true);
                progress.putInt(STROKES, strokes);
                stack.setTag(progress);
            }
        }
        changes.forEach(inventory::setItem);
        inventory.setChanged();
        player.getCooldowns().addCooldown(this, 8);
        server.playSound(null, context.getClickedPos(), SoundEvents.STONE_HIT, SoundSource.PLAYERS, 0.7F, 1.1F);
        if (finished) player.causeFoodExhaustion(0.1F);
        else player.displayClientMessage(progress(strokes), true);
        return InteractionResult.CONSUME;
    }

    private static boolean reserve(Inventory inventory, Map<Integer, ItemStack> changes, ItemStack stack) {
        int left = stack.getCount();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < inventory.items.size(); i++) {
                if (i == inventory.selected && !changes.containsKey(i)) continue;
                var current = changes.getOrDefault(i, inventory.getItem(i));
                if (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameTags(current, stack) : !current.isEmpty()) continue;
                int add = Math.min(left, Math.min(stack.getMaxStackSize(), inventory.getMaxStackSize()) - current.getCount());
                if (add <= 0) continue;
                var target = current.isEmpty() ? stack : current;
                changes.put(i, target.copyWithCount(current.getCount() + add));
                left -= add;
                if (left == 0) return true;
            }
        }
        return false;
    }

    private boolean validCore(ItemStack stack) {
        if (!stack.is(this) || stack.getCount() > stack.getMaxStackSize()) return false;
        if (!stack.hasTag()) return MaterialProfiles.isUnmodifiedFeed(stack);
        var tag = stack.getTag();
        if (!validStrokes(tag) || tag.size() != 2
                || !(tag.contains(SINGLE, Tag.TAG_BYTE) && tag.getByte(SINGLE) == 1 || tag.hasUUID(LEGACY))) return false;
        var bare = stack.copy();
        bare.setTag(null);
        return MaterialProfiles.isUnmodifiedFeed(bare);
    }

    private static boolean validStrokes(CompoundTag tag) {
        return tag.contains(STROKES, Tag.TAG_INT) && tag.getInt(STROKES) > 0 && tag.getInt(STROKES) < REQUIRED_STROKES;
    }

    private static Component progress(int strokes) {
        return Component.translatable("message.astratech.primitive.knapping", strokes, REQUIRED_STROKES);
    }

    @Override public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.astratech.knapping_core"));
        if (stack.hasTag() && stack.getTag().getBoolean(SINGLE) && validStrokes(stack.getTag())) {
            lines.add(progress(stack.getTag().getInt(STROKES)));
        }
    }

    // Only legacy batches need a receipt. The overworld store is shared across dimensions and survives
    // a restart with an unclaimed fragment still in a chest. New blanks never allocate a receipt.
    static final class LegacyClaims extends SavedData {
        private final CompoundTag used;
        private LegacyClaims(CompoundTag used) { this.used = used; }
        static LegacyClaims get(ServerLevel level) {
            return org.astratech.platform.forge.registry.LegacyPayloads.ledger(level.getServer().overworld(), LegacyClaims::load,
                    () -> new LegacyClaims(new CompoundTag()), "astratech_knapping_legacy");
        }
        static LegacyClaims load(CompoundTag tag) { return new LegacyClaims(tag.getCompound("Redeemed").copy()); }
        boolean used(UUID id) { return used.contains(id.toString()); }
        void redeem(UUID id) {
            if (!used(id)) {
                used.putBoolean(id.toString(), true);
                setDirty();
            }
        }
        @Override public CompoundTag save(CompoundTag tag) {
            tag.put("Redeemed", used.copy());
            return tag;
        }
    }
}
