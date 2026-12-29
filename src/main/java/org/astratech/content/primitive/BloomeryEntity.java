package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialProfiles;

/** A hand-loaded shaft and stone anvil. Only the server can change the charge or spend heat. */
public final class BloomeryEntity extends BlockEntity {
    private static final int STOCK = 0, TAILS = 1, CARBON = 2, GAS = 3, ASH = 4, SLAG = 5, PRODUCT = 6, POT = 7;
    private static final int BLAST = 60, HOT_TICKS = 400, STRIKE_INTERVAL = 5;
    private final NonNullList<ItemStack> slots = NonNullList.withSize(8, ItemStack.EMPTY);
    private enum Stage {
        EMPTY, ORE, BROKEN, SORTED, REDUCE, HOT, DONE, COLD, REHEAT, REHEATED,
        IRON, PACKED, CARBURIZE, STEEL, HEAT_STEEL, HOT_STEEL, RECOVER,
        SPONGE, HEAT_SPONGE, HOT_SPONGE, SMALL_IRON, HEAT_SMALL_IRON, HOT_SMALL_IRON, COLD_SMALL_IRON;
        int duration() {
            return switch (this) {
                case REDUCE -> 8 * BLAST;
                case CARBURIZE -> 6 * BLAST;
                case REHEAT, HEAT_STEEL, HEAT_SPONGE, HEAT_SMALL_IRON -> 2 * BLAST;
                default -> 0;
            };
        }
        boolean hot() { return this == HOT || this == REHEATED || this == HOT_STEEL || this == HOT_SPONGE || this == HOT_SMALL_IRON; }
        boolean ready() { return this == DONE || this == RECOVER; }
    }
    private Stage stage = Stage.EMPTY;
    private int progress, draft, blows;
    private long lastTick = Long.MIN_VALUE, lastUse = Long.MIN_VALUE, lastStrike = Long.MIN_VALUE, hotUntil;
    private boolean mechanicalMutation, displayPending;

    BloomeryEntity(BlockPos pos, BlockState state) { super(PrimitiveStartContent.BLOOMERY_ENTITY.get(), pos, state); }
    private boolean live() {
        return level instanceof ServerLevel && !isRemoved() && level.getBlockEntity(worldPosition) == this;
    }
    private boolean lit() {
        var fire = level.getBlockState(worldPosition.below());
        return fire.is(Blocks.CAMPFIRE) && fire.getValue(CampfireBlock.LIT) && !fire.getValue(CampfireBlock.WATERLOGGED);
    }
    private boolean vent() { return level.isEmptyBlock(worldPosition.above()) && !level.isRainingAt(worldPosition.above()); }
    private boolean free(int... indices) {
        for (int i : indices) if (!slots.get(i).isEmpty()) return false;
        return true;
    }
    private static boolean single(ItemStack stack, net.minecraft.world.item.Item item) {
        return stack.is(item) && stack.getCount() == 1 && MaterialProfiles.isUnmodifiedFeed(stack);
    }
    private boolean pot() { return single(slots.get(POT), PrimitiveStartContent.CLAY_RETORT.get()); }
    private boolean paid() { return HearthBronze.paid(slots.get(CARBON), slots.get(GAS), slots.get(ASH)); }
    private boolean bloom() { return BloomeryProcess.validBloom(slots.get(STOCK), slots.get(SLAG), blows); }
    private boolean steel() { return slots.get(STOCK).getCount() == 1 && SteelForgingProcess.accepts(slots.get(STOCK)); }

    boolean interact(Player player) {
        if (!live() || player.isSpectator() || player.level() != level) return false;
        var held = player.getMainHandItem();
        long now = level.getGameTime();
        if (lastUse == now) return true;
        boolean enabled = PrimitiveStartConfig.enabled();
        if (held.isEmpty() && (!enabled || stage.ready() || player.isShiftKeyDown())) {
            if (slots.stream().allMatch(ItemStack::isEmpty)) return false;
            if ((smallIron() || slots.get(PRODUCT).is(Items.IRON_NUGGET)) && !HearthRetort.room(player, slots)) {
                player.displayClientMessage(Component.translatable("message.astratech.bloomery.room"), true);
                return true;
            }
            lastUse = now;
            var contents = drain();
            change(Stage.EMPTY);
            for (var stack : contents) PrimitiveGathering.give(player, stack);
            return true;
        }
        if (!enabled) return false;
        lastUse = now;
        setChanged();
        cool(now);
        switch (stage) {
            case EMPTY -> {
                if (slots.stream().anyMatch(stack -> !stack.isEmpty()) || held.isEmpty() || held.getCount() > held.getMaxStackSize()) break;
                var load = BloomeryProcess.load(held);
                blows = 0;
                if (load != null) {
                    if (held.getCount() < load.pieces()) {
                        player.displayClientMessage(Component.translatable("message.astratech.hearth.need_ore", load.pieces()), true);
                        return true;
                    }
                    slots.set(STOCK, held.split(load.pieces()));
                    change(Stage.ORE);
                } else {
                    Stage next;
                    if (held.is(Items.IRON_INGOT) && MaterialProfiles.isUnmodifiedFeed(held)) next = Stage.IRON;
                    else if (SteelForgingProcess.accepts(held)) next = Stage.STEEL;
                    else if (BloomeryProcess.broken(held)) next = Stage.BROKEN;
                    else if (BloomeryProcess.concentrate(held)) next = Stage.SORTED;
                    else if (BloomeryProcess.sponge(held)) next = Stage.SPONGE;
                    else if (BloomeryIron.prepare(held) != null) next = Stage.SMALL_IRON;
                    else {
                        int worked = BloomeryProcess.worked(held);
                        if (worked < 0) break;
                        blows = worked;
                        next = Stage.COLD;
                    }
                    slots.set(STOCK, held.split(1));
                    change(next);
                }
            }
            case ORE -> {
                if (!tool(held) || !(held.is(PrimitiveStartContent.BRONZE_PICK.get()) || held.is(PrimitiveStartContent.FORGE_HAMMER.get()))) break;
                var load = BloomeryProcess.load(slots.get(STOCK));
                if (load == null || slots.get(STOCK).getCount() != load.pieces()) break;
                slots.set(STOCK, ImpurityMaterials.create(load.broken()));
                change(Stage.BROKEN);
                wear(player, held, SoundEvents.STONE_BREAK);
            }
            case BROKEN -> {
                if (!held.isEmpty() || !free(TAILS)) break;
                var sorted = BloomeryProcess.sort(slots.get(STOCK));
                if (sorted == null) break;
                var concentrate = ImpurityMaterials.create(sorted.concentrate());
                var rejects = ImpurityMaterials.create(sorted.rejects());
                slots.set(STOCK, concentrate);
                slots.set(TAILS, rejects);
                change(Stage.SORTED);
                player.causeFoodExhaustion(.3F);
                sound(SoundEvents.GRAVEL_BREAK);
            }
            case IRON -> {
                if (held.is(Items.STICK) && MaterialProfiles.isUnmodifiedFeed(held) && free(TAILS, CARBON, GAS, ASH, SLAG, PRODUCT, POT)
                        && BloomeryIron.prepare(slots.get(STOCK)) != null) { change(Stage.SMALL_IRON); break; }
                if (!free(POT) || !single(held, PrimitiveStartContent.CLAY_RETORT.get())) break;
                slots.set(POT, held.split(1));
                change(Stage.PACKED);
            }
            case COLD -> {
                if (free(SLAG) && blows > 0 && BloomeryProcess.validBloom(slots.get(STOCK), held, blows)) {
                    slots.set(SLAG, held.split(1));
                } else if (bloom()) charge(player, held, Stage.REHEAT);
            }
            case SORTED -> { if (free(SLAG, POT) && blows == 0 && BloomeryProcess.concentrate(slots.get(STOCK))) charge(player, held, Stage.REDUCE); }
            case PACKED -> { if (free(SLAG, TAILS) && pot() && single(slots.get(STOCK), Items.IRON_INGOT)) charge(player, held, Stage.CARBURIZE); }
            case STEEL -> { if (free(SLAG, POT, TAILS) && steel()) charge(player, held, Stage.HEAT_STEEL); }
            case SPONGE -> {
                if (held.is(Items.STICK) && MaterialProfiles.isUnmodifiedFeed(held) && free(TAILS, CARBON, GAS, ASH, SLAG, PRODUCT, POT)
                        && BloomeryIron.prepare(slots.get(STOCK)) != null) { change(Stage.SMALL_IRON); break; }
                if (free(SLAG, POT, TAILS) && BloomeryProcess.sponge(slots.get(STOCK))) charge(player, held, Stage.HEAT_SPONGE);
            }
            case SMALL_IRON -> {
                if (!free(TAILS, CARBON, GAS, ASH, SLAG, PRODUCT, POT)) break;
                if (held.is(Items.STICK) && MaterialProfiles.isUnmodifiedFeed(held)) {
                    if (single(slots.get(STOCK), Items.IRON_INGOT)) change(Stage.IRON);
                    else if (BloomeryProcess.sponge(slots.get(STOCK))) change(Stage.SPONGE);
                } else chargeSmallIron(player, held, false);
            }
            case COLD_SMALL_IRON -> chargeSmallIron(player, held, true);
            case REDUCE, REHEAT, CARBURIZE, HEAT_STEEL, HEAT_SPONGE, HEAT_SMALL_IRON -> {
                if (draft != 0 || !single(held, PrimitiveStartContent.CLAY_TUYERE.get()) || !canHeat()) break;
                draft = BLAST;
                player.causeFoodExhaustion(.4F);
                sound(SoundEvents.FIRE_AMBIENT);
                display();
            }
            case HOT, REHEATED, HOT_STEEL, HOT_SPONGE, HOT_SMALL_IRON -> strike(player, held, now);
            default -> { }
        }
        hint(player);
        return true;
    }

    private boolean smallIron() {
        return stage == Stage.SMALL_IRON || stage == Stage.HEAT_SMALL_IRON
                || stage == Stage.HOT_SMALL_IRON || stage == Stage.COLD_SMALL_IRON;
    }

    private void chargeSmallIron(Player player, ItemStack held, boolean reheat) {
        if (!free(SLAG, POT, PRODUCT) || !vent() || !lit() || !HearthCopper.fuel(held)
                || held.getCount() > held.getMaxStackSize()) return;
        var cut = reheat ? null : BloomeryIron.prepare(slots.get(STOCK));
        if (reheat ? !paid() || BloomeryIron.product(slots.get(STOCK), slots.get(TAILS)) == null
                : cut == null || !free(TAILS, CARBON, GAS, ASH)) return;
        var previous = List.of(slots.get(CARBON), slots.get(GAS), slots.get(ASH));
        if (reheat && !HearthRetort.room(player, previous)) return;
        var carbon = ImpurityMaterials.create(HearthCopper.REDUCTANT);
        var gas = ImpurityMaterials.create(HearthCopper.FLUE);
        var ash = ImpurityMaterials.create(HearthCopper.ASH);
        held.shrink(1);
        if (!reheat) { slots.set(STOCK, cut.hot()); slots.set(TAILS, cut.cold()); }
        slots.set(CARBON, carbon); slots.set(GAS, gas); slots.set(ASH, ash);
        change(Stage.HEAT_SMALL_IRON);
        sound(SoundEvents.FIRECHARGE_USE);
        for (var stack : previous) if (!stack.isEmpty()) PrimitiveGathering.give(player, stack);
    }

    private void charge(Player player, ItemStack held, Stage next) {
        boolean reduction = next == Stage.REDUCE;
        if (!free(PRODUCT) || !vent() || !lit() || (reduction ? !BloomeryProcess.fuel(held)
                : !HearthCopper.fuel(held) || held.getCount() > held.getMaxStackSize())) return;
        // A cold workpiece may still hold the spent batch. Return it intact when a new heat is paid.
        boolean reheat = stage == Stage.COLD || stage == Stage.STEEL || stage == Stage.SPONGE;
        if (!free(CARBON, GAS, ASH) && (!reheat || !(paid() || stage == Stage.COLD &&
                BloomeryProcess.forge(slots.get(STOCK), slots.get(SLAG), slots.get(CARBON), slots.get(GAS), slots.get(ASH), blows) != null))) return;
        var carbon = ImpurityMaterials.create(reduction ? BloomeryProcess.REDUCTANT : HearthCopper.REDUCTANT);
        var gas = ImpurityMaterials.create(reduction ? BloomeryProcess.FLUE : HearthCopper.FLUE);
        var ash = ImpurityMaterials.create(reduction ? BloomeryProcess.ASH : HearthCopper.ASH);
        var previous = List.of(slots.get(CARBON), slots.get(GAS), slots.get(ASH));
        held.shrink(reduction ? BloomeryProcess.CHARCOAL : 1);
        slots.set(CARBON, carbon);
        slots.set(GAS, gas);
        slots.set(ASH, ash);
        change(next);
        sound(SoundEvents.FIRECHARGE_USE);
        for (var stack : previous) if (!stack.isEmpty()) PrimitiveGathering.give(player, stack);
    }

    private boolean canHeat() {
        if (!free(PRODUCT) || !lit() || !vent()) return false;
        return switch (stage) {
            case REDUCE -> free(SLAG, POT) && blows == 0 && BloomeryProcess.concentrate(slots.get(STOCK))
                    && BloomeryProcess.paid(slots.get(CARBON), slots.get(GAS), slots.get(ASH));
            case CARBURIZE -> free(SLAG, TAILS) && pot() && single(slots.get(STOCK), Items.IRON_INGOT) && paid();
            case HEAT_STEEL -> free(SLAG, POT, TAILS) && steel() && paid();
            case HEAT_SPONGE -> free(SLAG, POT, TAILS) && BloomeryProcess.sponge(slots.get(STOCK)) && paid();
            case HEAT_SMALL_IRON -> free(SLAG, POT) && BloomeryIron.product(slots.get(STOCK), slots.get(TAILS)) != null && paid();
            case REHEAT -> free(POT) && bloom() && paid();
            default -> false;
        };
    }

    /** A paid shaft pulse primes the same finite blast used by a hand-operated tuyere. */
    boolean mechanicalDraft(boolean simulate) {
        if (!live() || !PrimitiveStartConfig.enabled() || stage.duration() == 0 || draft != 0 || !canHeat()) return false;
        if (!simulate) { draft = BLAST; displayPending = true; setChanged(); }
        return true;
    }

    boolean mechanicalStrike(ItemStack tool, boolean simulate) {
        if (!live() || !PrimitiveStartConfig.enabled()) return false;
        long now = level.getGameTime();
        if (!stage.hot() || hotUntil <= now || hotUntil - now > HOT_TICKS) return false;
        mechanicalMutation = !simulate;
        try { return applyStrike(tool, now, simulate); }
        finally { mechanicalMutation = false; }
    }

    void tick() {
        if (displayPending && live()) { displayPending = false; display(); }
        if (!stage.hot() && stage.duration() == 0 || !live() || !PrimitiveStartConfig.enabled()) return;
        long now = level.getGameTime();
        if (stage.hot()) { cool(now); return; }
        if (lastTick == now || draft == 0 || !canHeat()) return;
        lastTick = now;
        draft--;
        progress++;
        setChanged();
        if (progress % 6 == 0) ((ServerLevel) level).sendParticles(ParticleTypes.FLAME,
                worldPosition.getX() + .375, worldPosition.getY() + 1.02, worldPosition.getZ() + .5625, 3, .10, .05, .10, .02);
        if (progress < stage.duration()) {
            if (draft == 0) sound(SoundEvents.FIRE_EXTINGUISH);
            return;
        }
        switch (stage) {
            case REDUCE -> {
                var heat = BloomeryProcess.reduce(slots.get(STOCK), slots.get(CARBON), slots.get(GAS), slots.get(ASH));
                if (heat == null) { change(Stage.RECOVER); return; }
                var metal = ImpurityMaterials.create(heat.bloom());
                var carbon = ImpurityMaterials.create(heat.carbon());
                var gas = ImpurityMaterials.create(heat.gas());
                slots.set(STOCK, metal);
                slots.set(CARBON, carbon);
                slots.set(GAS, gas);
                change(Stage.HOT);
            }
            case CARBURIZE -> {
                var plan = BloomerySteel.carburize(slots.get(STOCK), slots.get(CARBON), slots.get(GAS), slots.get(ASH));
                if (plan == null) { change(Stage.RECOVER); return; }
                var iron = ImpurityMaterials.create(plan.ironTail());
                var carbon = ImpurityMaterials.create(plan.carbon());
                slots.set(STOCK, iron);
                slots.set(CARBON, carbon);
                slots.set(PRODUCT, plan.product());
                change(Stage.DONE);
            }
            case HEAT_STEEL -> change(Stage.HOT_STEEL);
            case HEAT_SPONGE -> change(Stage.HOT_SPONGE);
            case HEAT_SMALL_IRON -> change(Stage.HOT_SMALL_IRON);
            case REHEAT -> change(Stage.REHEATED);
            default -> throw new IllegalStateException("Not heating");
        }
        sound(SoundEvents.METAL_PLACE);
    }

    private void cool(long now) {
        if (stage.hot() && (hotUntil <= now || hotUntil - now > HOT_TICKS)) {
            change(stage == Stage.HOT_STEEL ? Stage.STEEL : stage == Stage.HOT_SPONGE ? Stage.SPONGE
                    : stage == Stage.HOT_SMALL_IRON ? Stage.COLD_SMALL_IRON : Stage.COLD);
            sound(SoundEvents.FIRE_EXTINGUISH);
        }
    }

    private static boolean tool(ItemStack held) {
        return held.getCount() == 1 && held.getDamageValue() >= 0 && held.getDamageValue() < held.getMaxDamage();
    }
    private void wear(Player player, ItemStack held, SoundEvent sound) {
        held.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(InteractionHand.MAIN_HAND));
        player.causeFoodExhaustion(.18F);
        sound(sound);
    }
    private void strike(Player player, ItemStack held, long now) {
        if (!applyStrike(held, now, false)) return;
        wear(player, held, SoundEvents.ANVIL_USE);
        ((ServerLevel) level).sendParticles(ParticleTypes.LAVA, worldPosition.getX() + .84,
                worldPosition.getY() + .55, worldPosition.getZ() + .16, 2, .05, .02, .05, .025);
    }

    private boolean applyStrike(ItemStack held, long now, boolean simulate) {
        if (!tool(held) || !free(PRODUCT, POT) || lastStrike != Long.MIN_VALUE && now - lastStrike < STRIKE_INTERVAL) return false;
        boolean hammer = held.is(PrimitiveStartContent.FORGE_HAMMER.get());
        if (stage == Stage.HOT_SMALL_IRON) {
            if (!hammer || !free(SLAG) || !paid()) return false;
            var product = BloomeryIron.product(slots.get(STOCK), slots.get(TAILS));
            if (product == null) return false;
            if (simulate) return true;
            if (++blows == BloomeryProcess.BLOWS) {
                slots.set(STOCK, ItemStack.EMPTY);
                slots.set(PRODUCT, product);
                change(Stage.DONE);
            }
        } else if (stage == Stage.HOT_SPONGE) {
            if ((!hammer && !held.is(PrimitiveStartContent.STONE_HAMMER.get())) || !free(SLAG, TAILS) || !paid()) return false;
            var plan = BloomeryProcess.consolidate(slots.get(STOCK));
            if (plan == null) return false;
            if (simulate) return true;
            if (++blows == BloomeryProcess.BLOWS) {
                slots.set(STOCK, plan.remainder().equals(org.astratech.material.MaterialLedger.EMPTY)
                        ? ItemStack.EMPTY : ImpurityMaterials.create(plan.remainder()));
                slots.set(PRODUCT, plan.ingot());
                change(Stage.DONE);
            }
        } else if (stage == Stage.HOT_STEEL) {
            if (!hammer || !free(SLAG, TAILS)) return false;
            var plan = BloomerySteel.forge(slots.get(STOCK), slots.get(CARBON), slots.get(GAS), slots.get(ASH));
            if (plan == null) return false;
            if (simulate) return true;
            if (++blows == BloomeryProcess.BLOWS) {
                slots.set(STOCK, ItemStack.EMPTY);
                slots.set(PRODUCT, plan.product());
                change(Stage.DONE);
            }
        } else {
            if (!hammer && !held.is(PrimitiveStartContent.STONE_HAMMER.get())) return false;
            var hit = stage == Stage.HOT ? BloomeryProcess.forge(slots.get(STOCK), slots.get(SLAG),
                    slots.get(CARBON), slots.get(GAS), slots.get(ASH), blows)
                    : paid() ? BloomeryProcess.hammer(slots.get(STOCK), slots.get(SLAG), blows) : null;
            if (hit == null) return false;
            if (simulate) return true;
            var metal = ImpurityMaterials.create(hit.bloom());
            var expelled = ImpurityMaterials.create(hit.slag());
            slots.set(STOCK, metal);
            slots.set(SLAG, expelled);
            blows++;
            if (!hit.ingot().isEmpty()) {
                slots.set(PRODUCT, hit.ingot());
                change(Stage.DONE);
            } else display();
        }
        lastStrike = now;
        setChanged();
        return true;
    }

    private void sound(SoundEvent sound) {
        level.playSound(null, worldPosition, sound, SoundSource.BLOCKS, .6F, 1.1F);
    }
    private void hint(Player player) {
        String key = switch (stage) {
            case EMPTY -> "load";
            case ORE -> "break";
            case BROKEN -> "sort";
            case IRON -> "pot";
            case SMALL_IRON, COLD_SMALL_IRON -> !vent() ? "vent" : !lit() ? "light" : "small_iron";
            case COLD -> !bloom() ? "slag" : !vent() ? "vent" : !lit() ? "light" : "reheat";
            case SORTED, PACKED, STEEL, SPONGE -> !vent() ? "vent" : !lit() ? "light" : stage == Stage.SORTED ? "fuel" : "coal";
            case REDUCE, CARBURIZE, HEAT_STEEL, REHEAT, HEAT_SPONGE, HEAT_SMALL_IRON -> !vent() ? "vent" : !lit() ? "light" : draft == 0 ? "blow" : "heat";
            case HOT, REHEATED -> "hammer";
            case HOT_SPONGE -> "consolidate";
            case HOT_STEEL -> "forge";
            case HOT_SMALL_IRON -> "small_iron_hammer";
            default -> "collect";
        };
        player.displayClientMessage(Component.translatable("message.astratech.bloomery." + key,
                stage.hot() ? blows : progress * 100 / Math.max(1, stage.duration()), Math.max(0L, hotUntil - level.getGameTime() + 19) / 20), true);
    }
    private void change(Stage next) {
        stage = next;
        progress = draft = 0;
        hotUntil = stage.hot() ? level.getGameTime() + HOT_TICKS : 0;
        display();
    }
    private void display() {
        if (mechanicalMutation) { displayPending = true; setChanged(); return; }
        int model = switch (stage) {
            case EMPTY, RECOVER -> 0;
            case ORE -> 1;
            case BROKEN -> 2;
            case SORTED -> 3;
            case REDUCE -> draft == 0 && progress == 0 ? 4 : 5;
            case REHEAT, HEAT_STEEL, HEAT_SPONGE, HEAT_SMALL_IRON -> 5;
            case HOT, REHEATED -> blows == 0 ? 6 : blows < 4 ? 7 : 8;
            case HOT_SPONGE -> 14;
            case SMALL_IRON, COLD_SMALL_IRON -> 9;
            case HOT_SMALL_IRON -> 14;
            case IRON -> 9;
            case COLD, SPONGE -> 10;
            case PACKED -> 11;
            case CARBURIZE -> 12;
            case STEEL -> 13;
            case HOT_STEEL -> 14;
            case DONE -> slots.get(PRODUCT).is(Items.IRON_INGOT) || slots.get(PRODUCT).is(Items.IRON_NUGGET) ? 9
                    : SteelForgingProcess.isProduct(slots.get(PRODUCT)) ? 15 : 13;
        };
        setChanged();
        var state = getBlockState();
        if (state.getValue(BloomeryBlock.STAGE) != model) level.setBlock(worldPosition, state.setValue(BloomeryBlock.STAGE, model), 3);
    }
    List<ItemStack> drain() {
        var contents = slots.stream().filter(stack -> !stack.isEmpty()).toList();
        slots.clear();
        progress = draft = blows = 0;
        hotUntil = 0;
        stage = Stage.EMPTY;
        setChanged();
        return contents;
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, slots);
        tag.putString("Stage", stage.name());
        tag.putInt("Progress", progress);
        tag.putInt("Draft", draft);
        tag.putInt("Blows", blows);
        tag.putLong("LastTick", lastTick);
        tag.putLong("LastUse", lastUse);
        tag.putLong("LastStrike", lastStrike);
        tag.putLong("HotUntil", hotUntil);
    }
    @Override public void load(CompoundTag tag) {
        tag = org.astratech.platform.forge.registry.LegacyPayloads.read(tag);
        super.load(tag);
        displayPending = true;
        mechanicalMutation = false;
        slots.clear();
        ContainerHelper.loadAllItems(tag, slots);
        try { stage = Stage.valueOf(tag.getString("Stage")); }
        catch (IllegalArgumentException invalid) { stage = Stage.RECOVER; }
        progress = tag.getInt("Progress");
        draft = tag.getInt("Draft");
        blows = tag.getInt("Blows");
        lastTick = tag.contains("LastTick") ? tag.getLong("LastTick") : Long.MIN_VALUE;
        lastUse = tag.contains("LastUse") ? tag.getLong("LastUse") : Long.MIN_VALUE;
        lastStrike = tag.contains("LastStrike") ? tag.getLong("LastStrike") : Long.MIN_VALUE;
        hotUntil = tag.getLong("HotUntil");
        if (blows < 0 || blows > (stage.ready() ? BloomeryProcess.BLOWS : BloomeryProcess.BLOWS - 1)
                || progress < 0 || progress >= Math.max(1, stage.duration()) || draft < 0 || draft > BLAST
                || draft > stage.duration() - progress || draft != 0 && (draft + progress) % BLAST != 0
                || draft == 0 && progress % BLAST != 0 || stage == Stage.EMPTY && slots.stream().anyMatch(stack -> !stack.isEmpty())) {
            stage = Stage.RECOVER;
        }
        if (smallIron() && (stage == Stage.SMALL_IRON
                ? !free(TAILS, CARBON, GAS, ASH, SLAG, PRODUCT, POT) || blows != 0 || BloomeryIron.prepare(slots.get(STOCK)) == null
                : !free(SLAG, PRODUCT, POT) || !paid() || BloomeryIron.product(slots.get(STOCK), slots.get(TAILS)) == null)) {
            stage = Stage.RECOVER;
        }
    }
}
