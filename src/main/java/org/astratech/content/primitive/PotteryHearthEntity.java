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
import org.astratech.content.primitive.HearthRetort.Mode;
import org.astratech.content.tinbeneficiation.CassiteritePlacer;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.tinbeneficiation.TinBeneficiationProcess;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialProfiles;

/** Single hand-loaded batch. No external handler can change a charged vessel or its reserved outputs. */
public final class PotteryHearthEntity extends BlockEntity {
    static final int DRY_TICKS = 200, FIRE_TICKS = 360, CHAR_TICKS = 480;
    private static final int BODY = 0, GRIT = 1, DRIP = 2, CHARGE = 3, GAS = 4, CONDENSATE = 5, FINES = 6;
    // Append only. Existing worlds retain the original seven slots and thirteen stage ids.
    private static final int INGOT = 7, OXIDE = 8, SLOTS = 9;
    private static final int SMELT_TICKS = 240, COOL_TICKS = 100;
    private enum Stage {
        EMPTY, MUD, WET_POT, DRY_POT, WET_TUBE, DRY_TUBE, LOADED, FIRE_POT, FIRE_TUBE, CHAR, POT, TUBE, COOLED,
        ORE, BROKEN, SORTED, CRUCIBLE, MOULD, SMELT, LIQUID, COOL, CAST,
        TIN_ORE, TIN_GRIT, TIN_SORTED, TIN_POT, TIN_MOULD, TIN_FIRE, TIN_LIQUID, TIN_COOL, TIN_CAST,
        ALLOY_CU, ALLOY_POT, ALLOY_MOULD, ALLOY_FIRE, ALLOY_HOT, ALLOY_MIX, ALLOY_LIQUID, ALLOY_COOL, ALLOY_CAST,
        BLANK, ROD, PLACER_DRY, PLACER_WET, PLACER_DONE;
        boolean metal() { return ordinal() >= ORE.ordinal(); }
        boolean drying() { return this == WET_POT || this == WET_TUBE; }
        boolean heating() { return this == FIRE_POT || this == FIRE_TUBE || this == CHAR; }
        boolean ready() { return this == POT || this == TUBE || this == COOLED || this == CAST || this == TIN_CAST || this == ALLOY_CAST || this == ROD || this == PLACER_DONE; }
        boolean melting() { return this == SMELT || this == TIN_FIRE || this == ALLOY_FIRE || this == ALLOY_MIX; }
        boolean cooling() { return this == COOL || this == TIN_COOL || this == ALLOY_COOL; }
        int duration() {
            return switch (this) {
                case ORE, TIN_ORE, BLANK -> 3;
                case TIN_GRIT -> TinBeneficiationProcess.STROKES;
                case PLACER_WET -> CassiteritePlacer.STROKES;
                case ALLOY_MIX -> 60;
                case TIN_FIRE -> 300;
                case SMELT, ALLOY_FIRE -> SMELT_TICKS;
                case COOL, TIN_COOL, ALLOY_COOL -> COOL_TICKS;
                case CHAR -> CHAR_TICKS;
                default -> drying() ? DRY_TICKS : FIRE_TICKS;
            };
        }
    }
    private Stage stage = Stage.EMPTY;
    // Reuse the corresponding metal's rendering states without changing any legacy stage id.
    private HearthRemelt.Metal remelt = HearthRemelt.Metal.NONE;
    // A nonphysical fingerprint of the heated aliquot. Actual material remains in the nine slots.
    private ItemStack reductionCharge = ItemStack.EMPTY;
    private static final List<Stage> COPPER_REMELT = List.of(Stage.SORTED, Stage.CRUCIBLE, Stage.MOULD,
            Stage.SMELT, Stage.LIQUID, Stage.COOL, Stage.CAST);
    private static final List<Stage> TIN_REMELT = List.of(Stage.TIN_SORTED, Stage.TIN_POT, Stage.TIN_MOULD,
            Stage.TIN_FIRE, Stage.TIN_LIQUID, Stage.TIN_COOL, Stage.TIN_CAST);
    private static final List<Stage> BRONZE_REMELT = List.of(Stage.ALLOY_CU, Stage.ALLOY_POT, Stage.ALLOY_MOULD,
            Stage.ALLOY_FIRE, Stage.ALLOY_LIQUID, Stage.ALLOY_COOL, Stage.ALLOY_CAST);
    // Keep all forty-five legacy rendering states, including the placer stages and their original IDs.
    private Mode retort = Mode.SINGLE;
    private long retortHeat;
    private boolean retortVerified;
    private NonNullList<ItemStack> slots = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
    private int progress, draft;
    private String oreIdentity = "";
    private long lastSieve = Long.MIN_VALUE;
    private long lastTick = Long.MIN_VALUE, lastUse = Long.MIN_VALUE;
    private long lastMechanicalStrike = Long.MIN_VALUE;
    private boolean mechanicalMutation, displayPending;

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

    boolean mechanicalDraft(boolean simulate) {
        if (!live() || !PrimitiveStartConfig.enabled() || draft != 0 || !fire() || !vent()) return false;
        boolean accepts;
        if (retort != Mode.SINGLE) {
            accepts = retort.burning() && stage == Stage.CHAR && progress < HearthRetort.HEAT && retortShell()
                    && validInputs(true) && free(DRIP, FINES, INGOT, OXIDE)
                    && retortHeat == retort.fire().available(progress)
                    && retort.fire().paid(slots.get(GAS), slots.get(CONDENSATE))
                    && HearthRetort.prepare(slots.get(CHARGE), slots.get(GRIT)) != null;
        } else if (remelt != HearthRemelt.Metal.NONE) {
            accepts = remeltStages().indexOf(stage) == 3 && remeltValid();
        } else if (stage.melting()) {
            accepts = mould() && free(INGOT, OXIDE) && (stage == Stage.SMELT
                    ? HearthCopper.melt(slots.get(CHARGE), slots.get(CONDENSATE), slots.get(GAS), slots.get(FINES)) != null
                    : bronzePaid());
        } else accepts = stage.heating() && validInputs(stage == Stage.CHAR) && paid();
        if (!accepts) return false;
        if (!simulate) { draft = 60; setChanged(); }
        return true;
    }

    boolean mechanicalStrike(ItemStack tool, boolean simulate) {
        if (!live() || !PrimitiveStartConfig.enabled() || retort != Mode.SINGLE || remelt != HearthRemelt.Metal.NONE
                || lastUse == level.getGameTime() || !WorkshopActuatorEntity.acceptsTool(tool) || lastMechanicalStrike != Long.MIN_VALUE
                && level.getGameTime() - lastMechanicalStrike < WorkshopActuatorEntity.STRIKE_INTERVAL) return false;
        var input = slots.get(CHARGE);
        ItemStack product;
        int nextProgress;
        Stage next;
        if (stage == Stage.ORE) {
            if (!(tool.getItem() instanceof MiningHammerItem hammer)) return false;
            var load = HearthCopper.load(input);
            if (load == null || input.getCount() != load.pieces()
                    || !load.broken().amountsMicrograms().keySet().iterator().next().stableKey().equals(oreIdentity)) return false;
            nextProgress = progress + hammer.strokes();
            product = ImpurityMaterials.create(load.broken());
            next = Stage.BROKEN;
        } else if (stage == Stage.TIN_ORE || stage == Stage.BLANK) {
            if (input.getCount() != 1 || !(tool.is(PrimitiveStartContent.COPPER_HAMMER.get())
                    || tool.is(PrimitiveStartContent.BRONZE_PICK.get()))
                    || !(stage == Stage.TIN_ORE ? HearthBronze.ore(input) : HearthBronze.blank(input))) return false;
            nextProgress = stage == Stage.TIN_ORE ? stage.duration() : progress + 1;
            product = stage == Stage.TIN_ORE ? TinBeneficiationMaterials.crushedPacket() : new ItemStack(TinBronzeContent.BRONZE_ROD.get());
            next = stage == Stage.TIN_ORE ? Stage.TIN_GRIT : Stage.ROD;
        } else return false;
        if (simulate) return true;
        lastMechanicalStrike = level.getGameTime();
        lastUse = lastMechanicalStrike;
        mechanicalMutation = true;
        try {
            if (nextProgress >= stage.duration()) { slots.set(CHARGE, product); change(next); }
            else { progress = nextProgress; setChanged(); }
        } finally { mechanicalMutation = false; }
        return true;
    }

    boolean interact(Player player) {
        if (!live() || player.isSpectator() || player.level() != level) return false;
        var held = player.getMainHandItem();
        if (lastUse == level.getGameTime()) return true;
        boolean enabled = PrimitiveStartConfig.enabled();
        if (held.isEmpty() && (!enabled || stage.ready() || retort == Mode.RECOVER
                || remelt == HearthRemelt.Metal.RECOVER || player.isShiftKeyDown())) {
            if (slots.stream().allMatch(ItemStack::isEmpty) && retort == Mode.SINGLE) return false;
            lastUse = level.getGameTime();
            boolean bulk = retort != Mode.SINGLE || remelt != HearthRemelt.Metal.NONE;
            if (bulk && !HearthRetort.room(player, slots)) {
                retortMessage(player, remelt != HearthRemelt.Metal.NONE ? "remelt_room" : "retort_room", 0);
                return true;
            }
            var contents = drain();
            change(Stage.EMPTY);
            for (var stack : contents) {
                if (!bulk) PrimitiveGathering.give(player, stack);
                else {
                    player.addItem(stack);
                    if (!stack.isEmpty()) player.drop(stack, false);
                }
            }
            return true;
        }
        if (!enabled) return false;
        lastUse = level.getGameTime();
        if (retort != Mode.SINGLE) {
            workRetort(player, held);
            return true;
        }
        if (stage.metal()) {
            workMetal(player, held);
        } else if (stage == Stage.EMPTY && slots.stream().allMatch(ItemStack::isEmpty)) {
            var remelting = HearthRemelt.prepare(held);
            var reducing = HearthReduction.prepare(held);
            if (reducing != null) {
                held.shrink(1);
                slots.set(CHARGE, reducing.hot());
                slots.set(DRIP, reducing.cold());
                reductionCharge = reducing.hot().copy();
                remelt = HearthRemelt.Metal.CUPRITE;
                change(Stage.SORTED);
            } else if (HearthMaterials.dry(held).isPresent() || HearthMaterials.dryBody(held)) {
                slots.set(BODY, held.split(1));
                change(Stage.MUD);
            } else if (held.is(PrimitiveStartContent.CLAY_RETORT.get()) && MaterialProfiles.isUnmodifiedFeed(held)) {
                slots.set(BODY, held.split(1));
                change(Stage.LOADED);
            } else if (HearthBronze.copper(held)) {
                slots.set(CHARGE, held.split(1));
                change(Stage.ALLOY_CU);
            } else if (HearthBronze.blank(held)) {
                slots.set(CHARGE, held.split(1));
                change(Stage.BLANK);
            } else if (HearthBronze.ore(held)) {
                slots.set(CHARGE, held.split(1));
                change(Stage.TIN_ORE);
            } else if (held.getCount() == 1 && TinBeneficiationProcess.accepts(held)) {
                slots.set(CHARGE, held.split(1));
                change(Stage.TIN_GRIT);
            } else if (HearthBronze.concentrate(held)) {
                slots.set(CHARGE, held.split(1));
                change(Stage.TIN_SORTED);
            } else if (HearthCopper.sort(held) != null) {
                slots.set(CHARGE, held.split(1));
                change(Stage.BROKEN);
            } else if (HearthCopper.concentrate(held)) {
                slots.set(CHARGE, held.split(1));
                change(Stage.SORTED);
            } else if (remelting != null) {
                // Partition before paying heat. Only the next pour enters the crucible.
                held.shrink(1);
                slots.set(CHARGE, remelting.hot());
                slots.set(DRIP, remelting.cold());
                remelt = remelting.metal();
                change(remeltStages().get(0));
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
        } else if (stage == Stage.LOADED && placerPot() && free(CHARGE, DRIP) && CassiteritePlacer.feed(held)) {
            slots.set(CHARGE, held.split(CassiteritePlacer.BLOCKS));
            change(Stage.PLACER_DRY);
            sound(SoundEvents.GRAVEL_PLACE);
        } else if (stage == Stage.LOADED && slots.get(GRIT).isEmpty() && HearthMaterials.sand(held)) {
            slots.set(GRIT, held.split(1));
            setChanged();
        } else if (stage == Stage.LOADED && HearthRetort.tuyere(held) && validInputs(true)
                && free(DRIP, CHARGE, GAS, CONDENSATE, FINES, INGOT, OXIDE)) {
            if (!retortShell()) retortMessage(player, "retort_shell", 0);
            else {
                retort = Mode.LINED;
                progress = draft = 0;
                setChanged();
                retortHint(player);
            }
            return true;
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

    private boolean retortShell() { return HearthRetort.lined(level, worldPosition); }

    private void retortMessage(Player player, String id, int value) {
        player.displayClientMessage(Component.translatable("message.astratech.hearth." + id, value), true);
    }

    private void retortHint(Player player) {
        if (retort == Mode.RECOVER) { retortMessage(player, "retort_recover", 0); return; }
        if (retort == Mode.FINISHED) { retortMessage(player, "collect", 0); return; }
        if (!retortShell()) { retortMessage(player, "retort_shell", 0); return; }
        if (retort.loading()) {
            int missing = HearthRetort.CHARS - HearthRetort.cuts(slots.get(GRIT));
            if (missing > 0) { retortMessage(player, "retort_grit", missing); return; }
        }
        if (!vent()) { retortMessage(player, "vent", 0); return; }
        if (retort.burning() && progress >= HearthRetort.HEAT) {
            retortMessage(player, "retort_cool", (progress - HearthRetort.HEAT) * 100 / HearthRetort.COOL);
            return;
        }
        if (!fire()) { retortMessage(player, "light", 0); return; }
        if (retort.loading()) retortMessage(player, retort == Mode.LINED ? "retort_load" : "retort_reburn", 0);
        else retortMessage(player, draft > 0 ? "retort_draft" : "retort_heat", progress * 100 / HearthRetort.HEAT);
    }

    private void workRetort(Player player, ItemStack held) {
        if (retort == Mode.LINED && HearthRetort.tuyere(held)) {
            retort = Mode.SINGLE;
            setChanged();
            hint(player);
            return;
        }
        if (retort.burning()) {
            if (progress < HearthRetort.HEAT && draft == 0 && HearthRetort.tuyere(held)
                    && retortShell() && vent() && fire() && verifyRetort()) {
                draft = 60;
                player.causeFoodExhaustion(0.4F);
                sound(SoundEvents.FIRE_AMBIENT);
                setChanged();
            }
        } else if (retort.loading() && stage == Stage.LOADED && retortShell() && validInputs(true)
                && free(CHARGE, GAS, CONDENSATE, FINES, INGOT, OXIDE)
                && (retort == Mode.LINED ? free(DRIP) : HearthRetort.gas(slots.get(DRIP)))) {
            if (HearthRetort.cuts(slots.get(GRIT)) < HearthRetort.CHARS) {
                var refill = HearthRetort.topUp(slots.get(GRIT), held);
                if (refill != null) {
                    slots.set(GRIT, refill.loaded());
                    player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, refill.hand());
                    setChanged();
                }
            } else if (retort == Mode.LINED && HearthRetort.gas(held)) {
                slots.set(DRIP, held.split(1));
                retort = Mode.GAS_LOADED;
                setChanged();
            } else if (HearthMaterials.wood(held) && held.getCount() <= held.getMaxStackSize() && fire() && vent()) {
                int need = HearthRetort.CHARGE + (retort == Mode.LINED ? HearthRetort.FUEL : 0);
                if (held.getCount() >= need) startRetort(held, need);
            }
        }
        retortHint(player);
    }

    private void startRetort(ItemStack held, int need) {
        var burn = HearthRetort.fire(retort, slots.get(DRIP));
        var charge = held.copyWithCount(HearthRetort.CHARGE);
        if (burn == null || HearthRetort.prepare(charge, slots.get(GRIT)) == null) return;
        var flue = ImpurityMaterials.create(burn.flue());
        var water = ImpurityMaterials.create(burn.water());
        // The sole combustion commit imports the outside air and pays the whole fuel. The sealed
        // charge, pot and grit remain intact until cooling completes. A cancellation vents unused heat.
        held.shrink(need);
        slots.set(DRIP, ItemStack.EMPTY);
        slots.set(CHARGE, charge);
        slots.set(GAS, flue);
        slots.set(CONDENSATE, water);
        retort = retort == Mode.LINED ? Mode.BURNING_WOOD : Mode.BURNING_GAS;
        retortHeat = burn.available(0);
        retortVerified = true;
        change(Stage.CHAR);
        sound(SoundEvents.FIRECHARGE_USE);
    }

    // Only the hearth owns these slots. No capability can mutate them. A load invalidates this cache.
    private boolean verifyRetort() {
        if (!retort.burning() || stage != Stage.CHAR || !free(DRIP, FINES, INGOT, OXIDE)
                || retortHeat != retort.fire().available(progress)) return false;
        if (!retortVerified) {
            retortVerified = validInputs(true) && retort.fire().paid(slots.get(GAS), slots.get(CONDENSATE))
                    && HearthRetort.prepare(slots.get(CHARGE), slots.get(GRIT)) != null;
        }
        return retortVerified;
    }

    private void tickRetort() {
        if (!retort.burning() || !live() || !PrimitiveStartConfig.enabled() || lastTick == level.getGameTime()
                || !retortShell() || !vent() || progress < HearthRetort.HEAT && !fire() || !verifyRetort()) return;
        lastTick = level.getGameTime();
        boolean heating = progress < HearthRetort.HEAT;
        progress = heating ? Math.min(HearthRetort.HEAT, progress + (draft > 0 ? 2 : 1)) : progress + 1;
        retortHeat = retort.fire().available(progress);
        if (draft > 0) draft--;
        if (progress >= HearthRetort.HEAT) draft = 0;
        setChanged();
        if (progress < HearthRetort.END) {
            if (heating && progress % 20 < 2) ((ServerLevel) level).sendParticles(
                    draft > 0 ? ParticleTypes.FLAME : ParticleTypes.SMOKE, worldPosition.getX() + .5,
                    worldPosition.getY() + .9, worldPosition.getZ() + .5, 2, .12, .06, .12, .02);
            return;
        }
        // Re-read every actual lot and every output reservation at the final commit.
        var batch = HearthRetort.prepare(slots.get(CHARGE), slots.get(GRIT));
        if (batch == null || !validInputs(true) || !free(DRIP, FINES, INGOT, OXIDE)
                || !retort.fire().paid(slots.get(GAS), slots.get(CONDENSATE))) {
            retort = Mode.RECOVER;
            return;
        }
        var next = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        next.set(BODY, slots.get(BODY));
        next.set(GRIT, batch.sand());
        next.set(DRIP, batch.water());
        next.set(CHARGE, batch.charcoal());
        next.set(GAS, slots.get(GAS));
        next.set(CONDENSATE, slots.get(CONDENSATE));
        next.set(FINES, batch.fines());
        next.set(INGOT, batch.firstGas());
        next.set(OXIDE, batch.secondGas());
        slots = next;
        retort = Mode.FINISHED;
        retortVerified = false;
        change(Stage.COOLED);
        sound(SoundEvents.DECORATED_POT_PLACE);
    }

    private void readRetort(CompoundTag tag) {
        retortVerified = false;
        retortHeat = 0;
        retort = Mode.SINGLE;
        if (!tag.contains("RetortMode") && !tag.contains("RetortHeatMJ")) return;
        // Unknown or inconsistent batch metadata is recover-only, never a paid legacy run.
        retort = Mode.RECOVER;
        if (!tag.contains("RetortHeatMJ", net.minecraft.nbt.Tag.TAG_LONG)
                || !tag.contains("Progress", net.minecraft.nbt.Tag.TAG_INT) || !tag.contains("Draft", net.minecraft.nbt.Tag.TAG_INT)
                || !tag.contains("LastUse", net.minecraft.nbt.Tag.TAG_LONG) || !tag.contains("LastTick", net.minecraft.nbt.Tag.TAG_LONG)) return;
        Mode mode;
        try { mode = Mode.valueOf(tag.getString("RetortMode")); }
        catch (IllegalArgumentException bad) { return; }
        int steps = tag.getInt("Progress"), boost = tag.getInt("Draft");
        long heat = tag.getLong("RetortHeatMJ");
        if (mode.burning()) {
            if (stage != Stage.CHAR || steps < 0 || steps >= HearthRetort.END || boost < 0 || boost > 60
                    || steps >= HearthRetort.HEAT && boost != 0 || heat != mode.fire().available(steps)) return;
        } else if (!(mode.loading() && stage == Stage.LOADED || mode == Mode.FINISHED && stage == Stage.COOLED)
                || steps != 0 || boost != 0 || heat != 0) return;
        progress = steps;
        draft = boost;
        retortHeat = heat;
        retort = mode;
    }

    private boolean placerPot() {
        var pot = slots.get(BODY);
        return pot.getCount() == 1 && pot.is(PrimitiveStartContent.CLAY_RETORT.get())
                && MaterialProfiles.isUnmodifiedFeed(pot) && free(GRIT, GAS, CONDENSATE, FINES, INGOT, OXIDE);
    }

    private void workMetal(Player player, ItemStack held) {
        if (remelt != HearthRemelt.Metal.NONE) { workRemelt(player, held); return; }
        switch (stage) {
            case PLACER_DRY -> {
                if (!placerPot() || !free(DRIP) || CassiteritePlacer.prepare(slots.get(CHARGE), held) == null) return;
                slots.set(DRIP, held.split(1));
                change(Stage.PLACER_WET);
                sound(SoundEvents.BUCKET_EMPTY);
            }
            case PLACER_WET -> {
                long now = level.getGameTime();
                if (!held.isEmpty() || !placerPot()
                        || lastSieve != Long.MIN_VALUE && now - lastSieve < CassiteritePlacer.INTERVAL) return;
                var wash = CassiteritePlacer.prepare(slots.get(CHARGE), slots.get(DRIP));
                if (wash == null) return;
                lastSieve = now;
                player.causeFoodExhaustion(.06F);
                sound(SoundEvents.PLAYER_SPLASH);
                if (++progress >= stage.duration()) {
                    // Leave the pot and its settled water untouched, including their original stack tags.
                    slots.set(CHARGE, wash.grit());
                    slots.set(FINES, wash.quartz());
                    change(Stage.PLACER_DONE);
                } else setChanged();
            }
            case TIN_ORE, BLANK -> {
                var input = slots.get(CHARGE);
                boolean ore = stage == Stage.TIN_ORE;
                if (input.getCount() != 1 || !(ore ? HearthBronze.ore(input) : HearthBronze.blank(input))
                        || !(held.is(PrimitiveStartContent.COPPER_HAMMER.get()) || held.is(PrimitiveStartContent.BRONZE_PICK.get()))
                        || held.getCount() != 1 || held.getDamageValue() >= held.getMaxDamage()) return;
                held.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(net.minecraft.world.InteractionHand.MAIN_HAND));
                player.causeFoodExhaustion(.15F);
                sound(ore ? SoundEvents.STONE_BREAK : SoundEvents.ANVIL_USE);
                if (ore) {
                    slots.set(CHARGE, TinBeneficiationMaterials.crushedPacket());
                    change(Stage.TIN_GRIT);
                } else if (++progress >= stage.duration()) {
                    slots.set(CHARGE, new ItemStack(TinBronzeContent.BRONZE_ROD.get()));
                    change(Stage.ROD);
                } else setChanged();
            }
            case TIN_GRIT -> {
                var input = slots.get(CHARGE);
                long now = level.getGameTime();
                if (!held.isEmpty() || !free(DRIP) || input.getCount() != 1 || !TinBeneficiationProcess.accepts(input)
                        || lastSieve != Long.MIN_VALUE && now - lastSieve < 4) return;
                lastSieve = now;
                player.causeFoodExhaustion(.04F);
                sound(SoundEvents.GRAVEL_BREAK);
                if (++progress >= stage.duration()) {
                    var sorted = TinBeneficiationProcess.products();
                    slots.set(CHARGE, sorted.get(0));
                    slots.set(DRIP, sorted.get(1));
                    change(Stage.TIN_SORTED);
                } else setChanged();
            }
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
            case SORTED, TIN_SORTED, ALLOY_CU -> {
                if (!held.is(PrimitiveStartContent.CLAY_RETORT.get()) || !MaterialProfiles.isUnmodifiedFeed(held)
                        || !free(BODY) || held.getCount() != 1) return;
                slots.set(BODY, held.split(1));
                change(stage == Stage.SORTED ? Stage.CRUCIBLE : stage == Stage.TIN_SORTED ? Stage.TIN_POT : Stage.ALLOY_POT);
            }
            case CRUCIBLE, TIN_POT, ALLOY_POT -> {
                if (!free(GRIT) || held.getCount() != 1 || !HearthMaterials.sand(held)) return;
                slots.set(GRIT, held.split(1));
                sound(SoundEvents.SAND_PLACE);
                change(stage == Stage.CRUCIBLE ? Stage.MOULD : stage == Stage.TIN_POT ? Stage.TIN_MOULD : Stage.ALLOY_MOULD);
            }
            case MOULD, TIN_MOULD, ALLOY_MOULD -> {
                var feed = slots.get(CHARGE);
                if (!fire() || !vent() || !mould() || !free(GAS, CONDENSATE, FINES, INGOT, OXIDE)
                        || feed.getCount() != 1 || !HearthCopper.fuel(held)) return;
                if (stage == Stage.MOULD && !HearthCopper.concentrate(feed)
                        || stage == Stage.TIN_MOULD && !HearthBronze.concentrate(feed)
                        || stage == Stage.ALLOY_MOULD && (!HearthBronze.copper(feed) || !free(DRIP))) return;
                // Burn the heating fraction once. The separate carbon reserve remains recoverable until reduction.
                var gas = ImpurityMaterials.create(HearthCopper.FLUE);
                var reductant = ImpurityMaterials.create(HearthCopper.REDUCTANT);
                var ash = ImpurityMaterials.create(HearthCopper.ASH);
                held.shrink(1);
                slots.set(GAS, gas);
                slots.set(CONDENSATE, reductant);
                slots.set(FINES, ash);
                change(stage == Stage.MOULD ? Stage.SMELT : stage == Stage.TIN_MOULD ? Stage.TIN_FIRE : Stage.ALLOY_FIRE);
                sound(SoundEvents.FIRECHARGE_USE);
            }
            case ALLOY_HOT -> {
                if (!fire() || !vent() || !mould() || !free(DRIP, INGOT, OXIDE) || !bronzePaid()
                        || !HearthBronze.tin(held) || HearthBronze.alloy(slots.get(CHARGE), held.copyWithCount(1)).totalMicrograms() == 0) return;
                slots.set(DRIP, held.split(1));
                change(Stage.ALLOY_MIX);
                sound(SoundEvents.LAVA_POP);
            }
            case SMELT, TIN_FIRE, ALLOY_FIRE, ALLOY_MIX -> {
                if (draft == 0 && fire() && vent() && held.is(PrimitiveStartContent.CLAY_TUYERE.get())
                        && MaterialProfiles.isUnmodifiedFeed(held) && held.getCount() == 1) {
                    draft = 60;
                    player.causeFoodExhaustion(.4F);
                    sound(SoundEvents.FIRE_AMBIENT);
                    setChanged();
                }
            }
            case TIN_LIQUID, ALLOY_LIQUID -> {
                if (!held.is(Items.STICK) || !MaterialProfiles.isUnmodifiedFeed(held) || !mould() || !free(INGOT)
                        || casting(stage == Stage.ALLOY_LIQUID) == null) return;
                change(stage == Stage.TIN_LIQUID ? Stage.TIN_COOL : Stage.ALLOY_COOL);
                sound(SoundEvents.BUCKET_EMPTY_LAVA);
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

    private boolean bronzePaid() {
        return HearthBronze.paid(slots.get(CONDENSATE), slots.get(GAS), slots.get(FINES));
    }

    private HearthBronze.Casting casting(boolean bronze) {
        if (bronze && !free(DRIP)) return null;
        return HearthBronze.cast(bronze, slots.get(CHARGE), slots.get(CONDENSATE), slots.get(GAS), slots.get(FINES), slots.get(OXIDE));
    }

    private List<Stage> remeltStages() {
        return switch (remelt) {
            case COPPER, CUPRITE -> COPPER_REMELT;
            case TIN -> TIN_REMELT;
            case BRONZE -> BRONZE_REMELT;
            default -> List.of();
        };
    }

    private boolean remeltValid() {
        int step = remeltStages().indexOf(stage);
        if (remelt == HearthRemelt.Metal.CUPRITE) return reductionValid(step);
        if (step < 0 || retort != Mode.SINGLE || !free(OXIDE) || !HearthRemelt.cold(remelt, slots.get(DRIP))) return false;
        if (step >= 1) {
            var pot = slots.get(BODY);
            if (pot.getCount() != 1 || !pot.is(PrimitiveStartContent.CLAY_RETORT.get()) || !MaterialProfiles.isUnmodifiedFeed(pot)) return false;
        } else if (!free(BODY)) return false;
        if (step >= 2 ? !mould() : !free(GRIT)) return false;
        if (step < 3 ? !free(GAS, CONDENSATE, FINES) : !bronzePaid()) return false;
        if (step < 6) return free(INGOT) && HearthRemelt.cast(remelt, slots.get(CHARGE)) != null;
        if (!free(CHARGE)) return false;
        var product = slots.get(INGOT);
        return !product.isEmpty() && MaterialProfiles.isUnmodifiedFeed(product)
                && product.getCount() <= product.getMaxStackSize()
                && switch (remelt) {
                    case COPPER -> product.is(Items.COPPER_INGOT) && product.getCount() == 1;
                    case TIN -> product.is(TinBronzeContent.TIN_INGOT.get()) && product.getCount() == 1;
                    case BRONZE -> product.is(TinBronzeContent.BRONZE_ROD_BLANK.get()) && product.getCount() <= 4;
                    default -> false;
                };
    }

    private boolean reductionValid(int step) {
        if (step < 0 || retort != Mode.SINGLE || !HearthReduction.cold(slots.get(DRIP))) return false;
        var heat = HearthReduction.heat(reductionCharge);
        if (heat == null) return false;
        if (step >= 1) {
            var pot = slots.get(BODY);
            if (pot.getCount() != 1 || !pot.is(PrimitiveStartContent.CLAY_RETORT.get()) || !MaterialProfiles.isUnmodifiedFeed(pot)) return false;
        } else if (!free(BODY)) return false;
        if (step >= 2 ? !mould() : !free(GRIT)) return false;
        if (step < 3) return free(GAS, CONDENSATE, FINES, INGOT, OXIDE) && ItemStack.matches(reductionCharge, slots.get(CHARGE));
        if (step == 3) return free(INGOT, OXIDE) && bronzePaid() && ItemStack.matches(reductionCharge, slots.get(CHARGE));
        if (step < 6) return free(INGOT, OXIDE) && HearthReduction.settled(reductionCharge,
                slots.get(CHARGE), slots.get(CONDENSATE), slots.get(GAS), slots.get(FINES));
        var casting = RecoveredCopperCastingProcess.prepare(ImpurityMaterials.create(heat.copper()));
        return casting != null && free(CHARGE) && slots.get(INGOT).getCount() == 1 && slots.get(INGOT).is(Items.COPPER_INGOT)
                && MaterialProfiles.isUnmodifiedFeed(slots.get(INGOT))
                && HearthCopper.read(slots.get(OXIDE)).equals(casting.remainder())
                && HearthCopper.read(slots.get(CONDENSATE)).equals(heat.carbon())
                && HearthCopper.read(slots.get(GAS)).equals(heat.gas()) && HearthCopper.read(slots.get(FINES)).equals(HearthCopper.ASH);
    }

    private void workRemelt(Player player, ItemStack held) {
        if (!remeltValid()) return;
        int step = remeltStages().indexOf(stage);
        if (step == 0 && held.getCount() == 1 && held.is(PrimitiveStartContent.CLAY_RETORT.get())
                && MaterialProfiles.isUnmodifiedFeed(held)) {
            slots.set(BODY, held.split(1));
            change(remeltStages().get(1));
        } else if (step == 1 && held.getCount() == 1 && HearthMaterials.sand(held)) {
            slots.set(GRIT, held.split(1));
            change(remeltStages().get(2));
            sound(SoundEvents.SAND_PLACE);
        } else if (step == 2 && fire() && vent() && held.getCount() <= held.getMaxStackSize() && HearthCopper.fuel(held)) {
            var gas = ImpurityMaterials.create(HearthCopper.FLUE);
            var carbon = ImpurityMaterials.create(HearthCopper.REDUCTANT);
            var ash = ImpurityMaterials.create(HearthCopper.ASH);
            held.shrink(1);
            slots.set(GAS, gas);
            slots.set(CONDENSATE, carbon);
            slots.set(FINES, ash);
            change(remeltStages().get(3));
            sound(SoundEvents.FIRECHARGE_USE);
        } else if (step == 3 && draft == 0 && fire() && vent() && HearthRetort.tuyere(held)) {
            draft = 60;
            player.causeFoodExhaustion(.4F);
            sound(SoundEvents.FIRE_AMBIENT);
            setChanged();
        } else if (step == 4 && held.is(Items.STICK) && MaterialProfiles.isUnmodifiedFeed(held)) {
            change(remeltStages().get(5));
            sound(SoundEvents.BUCKET_EMPTY_LAVA);
        }
    }

    private void tickRemelt() {
        int step = remeltStages().indexOf(stage);
        if ((step != 3 && step != 5) || !live() || !PrimitiveStartConfig.enabled()
                || lastTick == level.getGameTime() || !remeltValid()) return;
        if (step == 3 && (draft == 0 || !fire() || !vent())) return;
        lastTick = level.getGameTime();
        if (step == 3) draft--;
        progress++;
        setChanged();
        if (progress < (step == 3 ? HearthRemelt.HEAT : HearthRemelt.COOL)) return;
        if (step == 3) {
            if (remelt == HearthRemelt.Metal.CUPRITE) {
                var heat = HearthReduction.heat(reductionCharge);
                if (heat == null) return;
                slots.set(CHARGE, ImpurityMaterials.create(heat.copper()));
                slots.set(CONDENSATE, ImpurityMaterials.create(heat.carbon()));
                slots.set(GAS, ImpurityMaterials.create(heat.gas()));
            }
            change(remeltStages().get(4));
            sound(SoundEvents.LAVA_POP);
        } else {
            var casting = remelt == HearthRemelt.Metal.CUPRITE ? RecoveredCopperCastingProcess.prepare(slots.get(CHARGE)) : null;
            var product = remelt == HearthRemelt.Metal.CUPRITE ? casting == null ? null : new ItemStack(Items.COPPER_INGOT)
                    : HearthRemelt.cast(remelt, slots.get(CHARGE));
            if (product == null) return;
            if (casting != null) slots.set(OXIDE, casting.remainder().totalMicrograms() == 0 ? ItemStack.EMPTY : ImpurityMaterials.create(casting.remainder()));
            slots.set(CHARGE, ItemStack.EMPTY);
            slots.set(INGOT, product);
            change(remeltStages().get(6));
            sound(SoundEvents.METAL_PLACE);
        }
    }

    private void readRemelt(CompoundTag tag) {
        remelt = HearthRemelt.Metal.NONE;
        reductionCharge = ItemStack.EMPTY;
        if (!tag.contains("RemeltMetal")) return;
        remelt = HearthRemelt.Metal.RECOVER;
        if (!tag.contains("RemeltMetal", net.minecraft.nbt.Tag.TAG_STRING)
                || !tag.contains("Progress", net.minecraft.nbt.Tag.TAG_INT)
                || !tag.contains("Draft", net.minecraft.nbt.Tag.TAG_INT)
                || !tag.contains("LastUse", net.minecraft.nbt.Tag.TAG_LONG)
                || !tag.contains("LastTick", net.minecraft.nbt.Tag.TAG_LONG)) return;
        HearthRemelt.Metal selected;
        try { selected = HearthRemelt.Metal.valueOf(tag.getString("RemeltMetal")); }
        catch (IllegalArgumentException invalid) { return; }
        if (selected == HearthRemelt.Metal.NONE || selected == HearthRemelt.Metal.RECOVER) return;
        remelt = selected;
        if (selected == HearthRemelt.Metal.CUPRITE) reductionCharge = ItemStack.of(tag.getCompound("ReductionCharge"));
        int step = remeltStages().indexOf(stage);
        int limit = step == 3 ? HearthRemelt.HEAT : step == 5 ? HearthRemelt.COOL : 0;
        if (!remeltValid() || tag.getInt("Progress") < 0 || tag.getInt("Progress") > limit
                || tag.getInt("Draft") < 0 || tag.getInt("Draft") > (step == 3 ? 60 : 0)) remelt = HearthRemelt.Metal.RECOVER;
    }

    private void tickMetal() {
        if (remelt != HearthRemelt.Metal.NONE) { tickRemelt(); return; }
        if (!stage.melting() && !stage.cooling() || !live() || !PrimitiveStartConfig.enabled()
                || lastTick == level.getGameTime() || !mould() || !free(INGOT)) return;
        if (stage.melting() && (draft == 0 || !vent() || !fire() || !free(OXIDE))) return;
        if ((stage == Stage.ALLOY_FIRE || stage == Stage.ALLOY_MIX || stage == Stage.TIN_FIRE) && !bronzePaid()) return;
        lastTick = level.getGameTime();
        if (stage.melting()) {
            draft--;
            if (progress % 6 == 0) ((ServerLevel) level).sendParticles(ParticleTypes.FLAME, worldPosition.getX() + .5,
                    worldPosition.getY() + .85, worldPosition.getZ() + .5, 3, .11, .04, .11, .014);
        }
        progress = Math.min(progress + 1, stage.duration());
        setChanged();
        if (progress < stage.duration()) return;
        if (stage == Stage.TIN_FIRE) {
            var heat = HearthBronze.reduce(slots.get(CHARGE), slots.get(CONDENSATE), slots.get(GAS), slots.get(FINES));
            if (heat == null) return;
            var metal = ImpurityMaterials.create(heat.liquid());
            var gas = ImpurityMaterials.create(heat.gas());
            var carbon = ImpurityMaterials.create(heat.carbon());
            var oxide = ImpurityMaterials.create(heat.oxide());
            slots.set(CHARGE, metal);
            slots.set(GAS, gas);
            slots.set(CONDENSATE, carbon);
            slots.set(OXIDE, oxide);
            change(Stage.TIN_LIQUID);
            sound(SoundEvents.LAVA_POP);
        } else if (stage == Stage.ALLOY_FIRE) {
            if (!free(DRIP) || !HearthBronze.copper(slots.get(CHARGE)) || slots.get(CHARGE).getCount() != 1) return;
            change(Stage.ALLOY_HOT);
            sound(SoundEvents.LAVA_POP);
        } else if (stage == Stage.ALLOY_MIX) {
            var bronze = HearthBronze.alloy(slots.get(CHARGE), slots.get(DRIP));
            if (bronze.totalMicrograms() == 0) return;
            slots.set(CHARGE, ImpurityMaterials.create(bronze));
            slots.set(DRIP, ItemStack.EMPTY);
            change(Stage.ALLOY_LIQUID);
            sound(SoundEvents.LAVA_POP);
        } else if (stage == Stage.TIN_COOL || stage == Stage.ALLOY_COOL) {
            var cut = casting(stage == Stage.ALLOY_COOL);
            if (cut == null) return;
            slots.set(CHARGE, cut.heel());
            slots.set(INGOT, cut.product());
            change(stage == Stage.TIN_COOL ? Stage.TIN_CAST : Stage.ALLOY_CAST);
            sound(SoundEvents.METAL_PLACE);
        } else if (stage == Stage.SMELT) {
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
        if (remelt != HearthRemelt.Metal.NONE) {
            int step = remeltStages().indexOf(stage);
            String key = !remeltValid() ? "retort_recover"
                    : step == 0 ? "pot" : step == 1 ? (remelt == HearthRemelt.Metal.BRONZE ? "rod_mould" : "mould")
                    : step == 2 || step == 3 ? (!vent() ? "vent" : !fire() ? "light"
                    : step == 2 ? "charcoal" : draft == 0 ? "blow" : "remelt_heat")
                    : step == 4 ? "pour_metal" : step == 5 ? "cool" : "collect";
            int duration = step == 5 ? HearthRemelt.COOL : HearthRemelt.HEAT;
            player.displayClientMessage(Component.translatable("message.astratech.hearth." + key, progress * 100 / duration), true);
            return;
        }
        String key = switch (stage) {
            case EMPTY -> "load";
            case ORE -> "crush";
            case BROKEN -> "sort";
            case TIN_ORE -> "tin_crush";
            case TIN_GRIT -> "sieve";
            case PLACER_DRY -> "placer_water";
            case PLACER_WET -> "placer_wash";
            case PLACER_DONE -> "placer_take";
            case BLANK -> "work_rod";
            case ALLOY_HOT -> !vent() ? "vent" : !fire() ? "light" : "add_tin";
            case TIN_LIQUID, ALLOY_LIQUID -> "pour_metal";
            case SORTED, TIN_SORTED, ALLOY_CU -> "pot";
            case CRUCIBLE, TIN_POT -> "mould";
            case ALLOY_POT -> "rod_mould";
            case MOULD, SMELT, TIN_MOULD, TIN_FIRE, ALLOY_MOULD, ALLOY_FIRE, ALLOY_MIX ->
                    !vent() ? "vent" : !fire() ? "light" : !stage.melting() ? "charcoal"
                    : draft == 0 ? "blow" : "smelt";
            case LIQUID -> "pour";
            case COOL, TIN_COOL, ALLOY_COOL -> "cool";
            case MUD -> "shape";
            case WET_POT, WET_TUBE -> vent() ? "drying" : "vent";
            case LOADED, DRY_POT, DRY_TUBE -> stage == Stage.LOADED && slots.get(GRIT).isEmpty() ? "placer_load"
                    : !vent() ? "vent" : !fire() ? "light" : stage != Stage.LOADED ? "fuel"
                    : retortShell() ? "retort_choice" : "charge";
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
        if (displayPending && live()) {
            displayPending = false;
            level.setBlock(worldPosition, getBlockState().setValue(PotteryHearthBlock.STAGE, stage.ordinal()), 3);
        }
        if (retort != Mode.SINGLE) { tickRetort(); return; }
        if (stage.metal()) { tickMetal(); return; }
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
        if (mechanicalMutation) displayPending = true;
        else level.setBlock(worldPosition, getBlockState().setValue(PotteryHearthBlock.STAGE, stage.ordinal()), 3);
    }

    List<ItemStack> drain() {
        var contents = slots.stream().filter(stack -> !stack.isEmpty()).toList();
        slots.clear();
        progress = draft = 0;
        stage = Stage.EMPTY;
        remelt = HearthRemelt.Metal.NONE;
        reductionCharge = ItemStack.EMPTY;
        retort = Mode.SINGLE;
        retortVerified = false;
        retortHeat = 0;
        oreIdentity = "";
        setChanged();
        return contents;
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        ContainerHelper.saveAllItems(tag, slots);
        tag.putString("Hearth", stage.name());
        if (remelt != HearthRemelt.Metal.NONE) tag.putString("RemeltMetal", remelt.name());
        if (remelt == HearthRemelt.Metal.CUPRITE) tag.put("ReductionCharge", reductionCharge.save(new CompoundTag()));
        if (stage == Stage.ORE) tag.putString("OreIdentity", oreIdentity);
        tag.putInt("Progress", progress);
        tag.putInt("Draft", draft);
        tag.putLong("LastTick", lastTick);
        if (stage == Stage.TIN_GRIT || stage == Stage.PLACER_WET) tag.putLong("LastSieve", lastSieve);
        tag.putLong("LastUse", lastUse);
        tag.putLong("LastMechanicalStrike", lastMechanicalStrike);
        if (retort != Mode.SINGLE) {
            tag.putString("RetortMode", retort.name());
            tag.putLong("RetortHeatMJ", retortHeat);
        }
    }

    @Override public void load(CompoundTag tag) {
        tag = org.astratech.platform.forge.registry.LegacyPayloads.read(tag);
        super.load(tag);
        displayPending = true;
        mechanicalMutation = false;
        slots.clear();
        ContainerHelper.loadAllItems(tag, slots);
        try { stage = Stage.valueOf(tag.getString("Hearth")); }
        catch (IllegalArgumentException ignored) { stage = Stage.EMPTY; }
        progress = Math.max(0, Math.min(tag.getInt("Progress"), stage.duration()));
        oreIdentity = tag.getString("OreIdentity");
        draft = stage.heating() || stage.melting() ? Math.max(0, Math.min(tag.getInt("Draft"), 60)) : 0;
        lastSieve = tag.contains("LastSieve") ? tag.getLong("LastSieve") : Long.MIN_VALUE;
        lastTick = tag.contains("LastTick") ? tag.getLong("LastTick") : Long.MIN_VALUE;
        lastUse = tag.contains("LastUse") ? tag.getLong("LastUse") : Long.MIN_VALUE;
        lastMechanicalStrike = tag.contains("LastMechanicalStrike") ? tag.getLong("LastMechanicalStrike") : Long.MIN_VALUE;
        readRetort(tag);
        readRemelt(tag);
    }
}
