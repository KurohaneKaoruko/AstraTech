package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.astratech.content.electrochemistry.engineering.RecoveredCopperCastingProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialProfiles;

/** Single hand-loaded batch. No external handler can change a charged vessel or its reserved outputs. */
public final class PotteryHearthEntity extends BlockEntity {
    static final int DRY_TICKS = 200, FIRE_TICKS = 360, CHAR_TICKS = 480;
    private static final int BODY = 0, GRIT = 1, DRIP = 2, CHARGE = 3, GAS = 4, CONDENSATE = 5, FINES = 6;
    // Append only. Existing worlds retain the original seven slots and thirteen stage ids.
    private static final int INGOT = 7, SLOTS = 8;
    private static final int SMELT_TICKS = 240, COOL_TICKS = 100;
    private enum Stage {
        EMPTY, MUD, WET_POT, DRY_POT, WET_TUBE, DRY_TUBE, LOADED, FIRE_POT, FIRE_TUBE, CHAR, POT, TUBE, COOLED,
        ORE, BROKEN, SORTED, CRUCIBLE, MOULD, SMELT, LIQUID, COOL, CAST;
        boolean copper() { return ordinal() >= ORE.ordinal(); }
        boolean drying() { return this == WET_POT || this == WET_TUBE; }
        boolean heating() { return this == FIRE_POT || this == FIRE_TUBE || this == CHAR; }
        boolean ready() { return this == POT || this == TUBE || this == COOLED || this == CAST; }
        int duration() { return this == ORE ? 3 : this == SMELT ? SMELT_TICKS : this == COOL ? COOL_TICKS : drying() ? DRY_TICKS : this == CHAR ? CHAR_TICKS : FIRE_TICKS; }
    }
    private Stage stage = Stage.EMPTY;
    private NonNullList<ItemStack> slots = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
    private int progress, draft;
    private String oreIdentity = "";
    private long lastTick = Long.MIN_VALUE, lastUse = Long.MIN_VALUE;

    PotteryHearthEntity(BlockPos pos, BlockState state) { super(PrimitiveStartContent.HEARTH_ENTITY.get(), pos, state); }

    private boolean live() {
        return level instanceof ServerLevel && !isRemoved() && level.getBlockEntity(worldPosition) == this;
    }

    private boolean fire() {
        var state = level.getBlockState(worldPosition.below());
        return state.is(Blocks.CAMPFIRE) && state.getValue(CampfireBlock.LIT) && !state.getValue(CampfireBlock.WATERLOGGED);
    }

    private boolean vent() {
        return level.isEmptyBlock(worldPosition.above()) && !level.isRainingAt(worldPosition.above());
    }

    boolean interact(Player player) {
        if (!live() || player.isSpectator() || player.level() != level) return false;
        var held = player.getMainHandItem();
        if (lastUse == level.getGameTime()) return true;
        boolean enabled = PrimitiveStartConfig.enabled();
        if (held.isEmpty() && (!enabled || stage.ready() || player.isShiftKeyDown())) {
            if (slots.stream().allMatch(ItemStack::isEmpty)) return false;
            lastUse = level.getGameTime();
            var contents = drain();
            change(Stage.EMPTY);
            for (var stack : contents) PrimitiveGathering.give(player, stack);
            return true;
        }
        if (!enabled) return false;
        lastUse = level.getGameTime();
        if (stage.copper()) {
            workCopper(player, held);
        } else if (stage == Stage.EMPTY && slots.stream().allMatch(ItemStack::isEmpty)) {
            if (HearthMaterials.dry(held).isPresent() || HearthMaterials.dryBody(held)) {
                slots.set(BODY, held.split(1));
                change(Stage.MUD);
            } else if (held.is(PrimitiveStartContent.CLAY_RETORT.get()) && MaterialProfiles.isUnmodifiedFeed(held)) {
                slots.set(BODY, held.split(1));
                change(Stage.LOADED);
            } else if (HearthCopper.sort(held) != null) {
                slots.set(CHARGE, held.split(1));
                change(Stage.BROKEN);
            } else if (HearthCopper.concentrate(held)) {
                slots.set(CHARGE, held.split(1));
                change(Stage.SORTED);
            } else {
                var load = HearthCopper.load(held);
                if (load != null && held.getCount() >= load.pieces()) {
                    oreIdentity = load.broken().amountsMicrograms().keySet().iterator().next().stableKey();
                    slots.set(CHARGE, held.split(load.pieces()));
                    change(Stage.ORE);
                } else if (load != null) {
                    player.displayClientMessage(Component.translatable("message.astratech.hearth.need_ore", load.pieces()), true);
                    return true;
                }
            }
        } else if (stage == Stage.MUD && (held.isEmpty() || held.is(Items.STICK) && MaterialProfiles.isUnmodifiedFeed(held))) {
            boolean dry = HearthMaterials.dryBody(slots.get(BODY));
            if (dry || HearthMaterials.dry(slots.get(BODY)).isPresent()) {
                change(held.isEmpty() ? (dry ? Stage.DRY_POT : Stage.WET_POT) : (dry ? Stage.DRY_TUBE : Stage.WET_TUBE));
                player.causeFoodExhaustion(0.15F);
                sound(SoundEvents.MUD_PLACE);
            }
        } else if (stage == Stage.LOADED && slots.get(GRIT).isEmpty() && HearthMaterials.sand(held)) {
            slots.set(GRIT, held.split(1));
            setChanged();
        } else if ((stage == Stage.DRY_POT || stage == Stage.DRY_TUBE || stage == Stage.LOADED)
                && HearthMaterials.wood(held) && fire() && vent()) {
            boolean retort = stage == Stage.LOADED;
            if (held.getCount() >= (retort ? 3 : 1) && validInputs(retort) && free(CHARGE, GAS, CONDENSATE, FINES)) {
                // Pay the external log exactly once. Cancellation returns combustion products, never this log.
                var gas = ImpurityMaterials.create(HearthMaterials.flue());
                var water = ImpurityMaterials.create(HearthMaterials.flueWater());
                if (retort) slots.set(CHARGE, held.split(2));
                held.shrink(1);
                slots.set(GAS, gas);
                slots.set(CONDENSATE, water);
                change(retort ? Stage.CHAR : stage == Stage.DRY_POT ? Stage.FIRE_POT : Stage.FIRE_TUBE);
                sound(SoundEvents.FIRECHARGE_USE);
            }
        } else if (stage.heating() && held.is(PrimitiveStartContent.CLAY_TUYERE.get())
                && MaterialProfiles.isUnmodifiedFeed(held) && draft == 0 && vent() && fire()) {
            draft = 60;
            player.causeFoodExhaustion(0.4F);
            sound(SoundEvents.FIRE_AMBIENT);
            setChanged();
        }
        hint(player);
        return true;
    }

    private void workCopper(Player player, ItemStack held) {
        switch (stage) {
            case ORE -> {
                if (!(held.getItem() instanceof MiningHammerItem hammer) || held.getCount() != 1
                        || held.getDamageValue() >= held.getMaxDamage()) return;
                var load = HearthCopper.load(slots.get(CHARGE));
                if (load == null || slots.get(CHARGE).getCount() != load.pieces()
                        || !load.broken().amountsMicrograms().keySet().iterator().next().stableKey().equals(oreIdentity)) return;
                progress += hammer.strokes();
                held.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(net.minecraft.world.InteractionHand.MAIN_HAND));
                player.causeFoodExhaustion(.15F);
                sound(SoundEvents.STONE_BREAK);
                if (progress >= stage.duration()) {
                    slots.set(CHARGE, ImpurityMaterials.create(load.broken()));
                    change(Stage.BROKEN);
                } else setChanged();
            }
            case BROKEN -> {
                if (!held.isEmpty() || !free(DRIP)) return;
                var result = HearthCopper.sort(slots.get(CHARGE));
                if (result == null) return;
                var concentrate = ImpurityMaterials.create(result.concentrate());
                var rejects = ImpurityMaterials.create(result.rejects());
                slots.set(CHARGE, concentrate);
                slots.set(DRIP, rejects);
                player.causeFoodExhaustion(.35F);
                sound(SoundEvents.GRAVEL_BREAK);
                change(Stage.SORTED);
            }
            case SORTED -> {
                if (!held.is(PrimitiveStartContent.CLAY_RETORT.get()) || !MaterialProfiles.isUnmodifiedFeed(held)
                        || !free(BODY) || held.getCount() != 1) return;
                slots.set(BODY, held.split(1));
                change(Stage.CRUCIBLE);
            }
            case CRUCIBLE -> {
                if (!free(GRIT) || held.getCount() != 1 || !HearthMaterials.sand(held)) return;
                slots.set(GRIT, held.split(1));
                sound(SoundEvents.SAND_PLACE);
                change(Stage.MOULD);
            }
            case MOULD -> {
                if (!fire() || !vent() || !mould() || !free(GAS, CONDENSATE, FINES, INGOT)
                        || !HearthCopper.concentrate(slots.get(CHARGE)) || !HearthCopper.fuel(held)) return;
                // Burn the heating fraction once. The separate carbon reserve remains recoverable until reduction.
                var gas = ImpurityMaterials.create(HearthCopper.FLUE);
                var reductant = ImpurityMaterials.create(HearthCopper.REDUCTANT);
                var ash = ImpurityMaterials.create(HearthCopper.ASH);
                held.shrink(1);
                slots.set(GAS, gas);
                slots.set(CONDENSATE, reductant);
                slots.set(FINES, ash);
                change(Stage.SMELT);
                sound(SoundEvents.FIRECHARGE_USE);
            }
            case SMELT -> {
                if (draft == 0 && fire() && vent() && held.is(PrimitiveStartContent.CLAY_TUYERE.get())
                        && MaterialProfiles.isUnmodifiedFeed(held) && held.getCount() == 1) {
                    draft = 60;
                    player.causeFoodExhaustion(.4F);
                    sound(SoundEvents.FIRE_AMBIENT);
                    setChanged();
                }
            }
            case LIQUID -> {
                if (!held.is(Items.STICK) || !MaterialProfiles.isUnmodifiedFeed(held) || !mould() || !free(INGOT) || !settled()) return;
                change(Stage.COOL);
                sound(SoundEvents.BUCKET_EMPTY_LAVA);
            }
            default -> { }
        }
    }

    private boolean mould() {
        var pot = slots.get(BODY);
        return pot.getCount() == 1 && pot.is(PrimitiveStartContent.CLAY_RETORT.get()) && MaterialProfiles.isUnmodifiedFeed(pot)
                && slots.get(GRIT).getCount() == 1 && HearthMaterials.sand(slots.get(GRIT));
    }

    private boolean settled() {
        return HearthCopper.settled(slots.get(CHARGE), slots.get(CONDENSATE), slots.get(GAS), slots.get(FINES));
    }

    private void tickCopper() {
        if (stage != Stage.SMELT && stage != Stage.COOL || !live() || !PrimitiveStartConfig.enabled()
                || lastTick == level.getGameTime() || !mould() || !free(INGOT)) return;
        if (stage == Stage.SMELT && (draft == 0 || !vent() || !fire())) return;
        lastTick = level.getGameTime();
        if (stage == Stage.SMELT) {
            draft--;
            if (progress % 6 == 0) ((ServerLevel) level).sendParticles(ParticleTypes.FLAME, worldPosition.getX() + .5,
                    worldPosition.getY() + .85, worldPosition.getZ() + .5, 3, .11, .04, .11, .014);
        }
        progress = Math.min(progress + 1, stage.duration());
        setChanged();
        if (progress < stage.duration()) return;
        if (stage == Stage.SMELT) {
            var melt = HearthCopper.melt(slots.get(CHARGE), slots.get(CONDENSATE), slots.get(GAS), slots.get(FINES));
            if (melt == null) return;
            var copper = ImpurityMaterials.create(melt.metal());
            var gas = ImpurityMaterials.create(melt.gas());
            var carbon = ImpurityMaterials.create(melt.carbon());
            slots.set(CHARGE, copper);
            slots.set(GAS, gas);
            slots.set(CONDENSATE, carbon);
            change(Stage.LIQUID);
            sound(SoundEvents.LAVA_POP);
        } else {
            if (!settled()) return;
            var cut = RecoveredCopperCastingProcess.prepare(slots.get(CHARGE));
            if (cut == null) return;
            slots.set(CHARGE, cut.remainder().totalMicrograms() == 0 ? ItemStack.EMPTY : ImpurityMaterials.create(cut.remainder()));
            slots.set(INGOT, new ItemStack(Items.COPPER_INGOT));
            change(Stage.CAST);
            sound(SoundEvents.METAL_PLACE);
        }
    }

    private void hint(Player player) {
        String key = switch (stage) {
            case EMPTY -> "load";
            case ORE -> "crush";
            case BROKEN -> "sort";
            case SORTED -> "pot";
            case CRUCIBLE -> "mould";
            case MOULD, SMELT -> !vent() ? "vent" : !fire() ? "light" : stage == Stage.MOULD ? "charcoal"
                    : draft == 0 ? "blow" : "smelt";
            case LIQUID -> "pour";
            case COOL -> "cool";
            case MUD -> "shape";
            case WET_POT, WET_TUBE -> vent() ? "drying" : "vent";
            case LOADED, DRY_POT, DRY_TUBE -> stage == Stage.LOADED && slots.get(GRIT).isEmpty() ? "sand"
                    : !vent() ? "vent" : !fire() ? "light" : stage == Stage.LOADED ? "charge" : "fuel";
            case FIRE_POT, FIRE_TUBE, CHAR -> !vent() ? "vent" : !fire() ? "light" : draft > 0 ? "draft" : "heat";
            default -> "collect";
        };
        player.displayClientMessage(Component.translatable("message.astratech.hearth." + key,
                progress * 100 / stage.duration()), true);
    }

    private boolean validInputs(boolean retort) {
        var body = slots.get(BODY);
        if (body.getCount() != 1) return false;
        return retort ? body.is(PrimitiveStartContent.CLAY_RETORT.get()) && MaterialProfiles.isUnmodifiedFeed(body)
                && slots.get(GRIT).getCount() == 1 && HearthMaterials.sand(slots.get(GRIT)) : HearthMaterials.dryBody(body);
    }

    private boolean free(int... indexes) {
        for (int i : indexes) if (!slots.get(i).isEmpty()) return false;
        return true;
    }

    void tick() {
        if (stage.copper()) { tickCopper(); return; }
        if ((!stage.drying() && !stage.heating()) || !PrimitiveStartConfig.enabled() || !live()
                || lastTick == level.getGameTime() || !vent() || stage.heating() && !fire()) return;
        lastTick = level.getGameTime();
        progress = Math.min(stage.duration(), progress + (draft > 0 ? 2 : 1));
        if (draft > 0) draft--;
        setChanged();
        if (progress < stage.duration()) {
            if (progress % 20 < 2 && stage.heating()) ((ServerLevel) level).sendParticles(
                    draft > 0 ? ParticleTypes.FLAME : ParticleTypes.SMOKE, worldPosition.getX() + .5,
                    worldPosition.getY() + .9, worldPosition.getZ() + .5, 2, .12, .06, .12, .02);
            return;
        }
        var next = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        for (int i = 0; i < SLOTS; i++) next.set(i, slots.get(i));
        Stage result;
        if (stage.drying()) {
            var mix = HearthMaterials.dry(slots.get(BODY)).orElse(null);
            if (mix == null || slots.get(BODY).getCount() != 1 || !free(GRIT, DRIP, CHARGE, GAS, CONDENSATE, FINES)) return;
            next.set(BODY, ImpurityMaterials.create(mix.body()));
            next.set(GRIT, ImpurityMaterials.create(mix.sand()));
            next.set(DRIP, ImpurityMaterials.create(mix.water()));
            result = stage == Stage.WET_POT ? Stage.DRY_POT : Stage.DRY_TUBE;
        } else {
            if (!validInputs(stage == Stage.CHAR) || !free(FINES) || !paid()) return;
            if (stage == Stage.CHAR) {
                if (!HearthMaterials.wood(slots.get(CHARGE)) || slots.get(CHARGE).getCount() != 2) return;
                var batch = HearthMaterials.charWood(slots.get(GRIT));
                next.set(CHARGE, batch.charcoal());
                next.set(GRIT, batch.sand().totalMicrograms() == 0 ? ItemStack.EMPTY : ImpurityMaterials.create(batch.sand()));
                next.set(FINES, ImpurityMaterials.create(batch.fines()));
                next.set(CONDENSATE, ImpurityMaterials.create(batch.water()));
                next.set(GAS, ImpurityMaterials.create(batch.gas()));
                result = Stage.COOLED;
            } else {
                if (!free(CHARGE)) return;
                var batch = HearthMaterials.fire(slots.get(BODY), stage == Stage.FIRE_TUBE);
                next.set(BODY, batch.product());
                next.set(CONDENSATE, ImpurityMaterials.create(batch.water()));
                next.set(GAS, ImpurityMaterials.create(batch.gas()));
                result = stage == Stage.FIRE_TUBE ? Stage.TUBE : Stage.POT;
            }
        }
        slots = next;
        change(result);
        sound(SoundEvents.DECORATED_POT_PLACE);
    }

    private boolean paid() {
        return slots.get(GAS).getCount() == 1 && slots.get(CONDENSATE).getCount() == 1
                && ImpurityMaterials.contents(slots.get(GAS)).filter(HearthMaterials.flue()::equals).isPresent()
                && ImpurityMaterials.contents(slots.get(CONDENSATE)).filter(HearthMaterials.flueWater()::equals).isPresent();
    }

    private void sound(net.minecraft.sounds.SoundEvent sound) {
        level.playSound(null, worldPosition, sound, SoundSource.BLOCKS, 0.65F, 1.0F);
    }

    private void change(Stage next) {
        stage = next;
        if (next != Stage.ORE) oreIdentity = "";
        progress = draft = 0;
        setChanged();
        level.setBlock(worldPosition, getBlockState().setValue(PotteryHearthBlock.STAGE, stage.ordinal()), 3);
    }

    List<ItemStack> drain() {
        var contents = slots.stream().filter(stack -> !stack.isEmpty()).toList();
        slots.clear();
        progress = draft = 0;
        stage = Stage.EMPTY;
        oreIdentity = "";
        setChanged();
        return contents;
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, slots);
        tag.putString("Hearth", stage.name());
        if (stage == Stage.ORE) tag.putString("OreIdentity", oreIdentity);
        tag.putInt("Progress", progress);
        tag.putInt("Draft", draft);
        tag.putLong("LastTick", lastTick);
        tag.putLong("LastUse", lastUse);
    }

    @Override public void load(CompoundTag tag) {
        super.load(tag);
        slots.clear();
        ContainerHelper.loadAllItems(tag, slots);
        try { stage = Stage.valueOf(tag.getString("Hearth")); }
        catch (IllegalArgumentException ignored) { stage = Stage.EMPTY; }
        progress = Math.max(0, Math.min(tag.getInt("Progress"), stage.duration()));
        oreIdentity = tag.getString("OreIdentity");
        draft = stage.heating() || stage == Stage.SMELT ? Math.max(0, Math.min(tag.getInt("Draft"), 60)) : 0;
        lastTick = tag.contains("LastTick") ? tag.getLong("LastTick") : Long.MIN_VALUE;
        lastUse = tag.contains("LastUse") ? tag.getLong("LastUse") : Long.MIN_VALUE;
    }
}
