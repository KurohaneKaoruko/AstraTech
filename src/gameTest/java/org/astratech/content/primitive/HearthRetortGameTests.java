package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.primitive.HearthRetort.Mode;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class HearthRetortGameTests {
    private static final BlockPos POS = new BlockPos(3, 3, 3), ENGINE = new BlockPos(1, 3, 1);
    private static final long KG = MaterialProfiles.MICROGRAMS_PER_KILOGRAM;
    private static final long GAS = 2_609_000_000_024L, WATER = 2_957_999_999_952L, DUTY = 20_144_000_000_000L;
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;

    private static ItemStack wood(int count) { return new ItemStack(Items.OAK_LOG, count); }
    private static ItemStack pot() { return new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()); }
    private static ItemStack tuyere() { return new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get()); }
    private static ItemStack grit(int cuts) {
        var actual = HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().sand();
        return ImpurityMaterials.create(actual.divideExact(21).times(cuts));
    }
    private static MaterialLedger read(ItemStack item) { return ImpurityMaterials.requireContents(item); }
    private static MaterialComposition mass(ItemStack item) {
        return item.isEmpty() ? MaterialComposition.ZERO : MaterialProfiles.require(item).times(item.getCount());
    }
    private static MaterialComposition sum(List<ItemStack> items) {
        var result = MaterialComposition.ZERO;
        for (var item : items) result = result.plus(mass(item));
        return result;
    }
    private static NonNullList<ItemStack> inventory(CompoundTag state) {
        var result = NonNullList.withSize(9, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(state, result);
        return result;
    }
    private static CompoundTag replace(CompoundTag source, int slot, ItemStack item) {
        var copy = source.copy();
        var contents = inventory(copy);
        contents.set(slot, item);
        ContainerHelper.saveAllItems(copy, contents);
        return copy;
    }
    private static void log(String what) {
        System.out.println("HEARTH_RETORT_" + what + " enabled=" + PrimitiveStartConfig.enabled());
    }

    @GameTest(template = "empty", batch = "hearth_retort")
    public static void timberAndGasCloseEveryElementAndEnergyStep(GameTestHelper h) {
        var gas = HearthRetort.prepare(wood(16), grit(21)).firstGas();
        h.assertTrue(HearthRetort.gas(gas) && read(gas).totalMicrograms() == GAS, "One exact dry gas dose");
        var before = gas.copy();
        var first = HearthRetort.fire(Mode.LINED, ItemStack.EMPTY);
        var second = HearthRetort.fire(Mode.GAS_LOADED, gas);
        h.assertTrue(ItemStack.matches(before, gas) && first.equals(Mode.BURNING_WOOD.fire())
                && second.equals(Mode.BURNING_GAS.fire()) && HearthRetort.fire(Mode.LINED, gas) == null
                && HearthRetort.fire(Mode.GAS_LOADED, ItemStack.EMPTY) == null, "Exact previews do not burn or mix fuels");
        h.assertTrue(first.air().totalMicrograms() == 14_734_722_222_628L && second.air().totalMicrograms() == 12_165_444_445_222L
                && first.chemical() == 44_214_000_000_000L && second.chemical() == 45_772_800_002_720L
                && first.flue().totalMicrograms() == 15_884_722_222_532L && second.flue().totalMicrograms() == 12_953_444_445_042L
                && first.water().totalMicrograms() == 1_650_000_000_096L && second.water().totalMicrograms() == 1_821_000_000_204L,
                "Fuel, air, heat and flue calibration including integer tails");
        for (var cut : read(gas).amountsMicrograms().entrySet()) {
            if (cut.getKey().identity().equals(MaterialCatalog.CARBON_DIOXIDE)) {
                h.assertTrue(second.flue().amountsMicrograms().get(cut.getKey()).equals(cut.getValue()), "Inert carbon dioxide lot survives");
            }
        }
        int heatChecks = 0;
        for (var fire : List.of(first, second)) {
            var input = fire == first ? mass(wood(4)) : mass(gas);
            h.assertTrue(input.plus(fire.air().elementalComposition()).equals(fire.flue().plus(fire.water()).elementalComposition()),
                    "Independent combustion boundary");
            for (int i = 0; i <= HearthRetort.END; i++) {
                h.assertTrue(fire.useful(i) == DUTY * Math.min(960, i) / 960 && fire.chemical() == fire.useful(i) + fire.ventOnCancel(i)
                        && fire.available(i) == DUTY - fire.useful(i) && fire.rejected() == fire.chemical() - DUTY,
                        "Heat conserved on cancellation at " + i);
                heatChecks++;
            }
        }
        for (int i = 1; i <= 21; i++) {
            var sand = grit(i);
            var prior = sand.copy();
            var charge = wood(16);
            var batch = HearthRetort.prepare(charge, sand);
            h.assertTrue((batch != null) == (i >= 8) && ItemStack.matches(prior, sand) && ItemStack.matches(charge, wood(16)),
                    "Preview every legal grit count without spending inputs");
            if (batch == null) continue;
            var all = List.of(batch.charcoal(), batch.firstGas(), batch.secondGas(), batch.water(), batch.sand(), batch.fines());
            h.assertTrue(batch.charcoal().is(Items.CHARCOAL) && batch.charcoal().getCount() == 8 && BloomeryProcess.fuel(batch.charcoal())
                    && HearthRetort.cuts(batch.sand()) == i - 8 && batch.sand().isEmpty() == (i == 8)
                    && read(batch.fines()).totalMicrograms() == 32 * KG && read(batch.water()).totalMicrograms() == WATER
                    && batch.firstGas() != batch.secondGas() && ItemStack.matches(batch.firstGas(), gas) && ItemStack.matches(batch.secondGas(), gas)
                    && sum(all).equals(mass(charge).plus(mass(sand))), "Whole sealed charge " + i);
        }
        int fills = 0;
        for (int i = 1; i < 8; i++) for (int j = 1; j <= 21; j++) {
            var left = grit(i);
            var offered = grit(j);
            var fill = HearthRetort.topUp(left, offered);
            h.assertTrue(HearthRetort.cuts(fill.loaded()) == Math.min(8, i + j) && HearthRetort.cuts(fill.hand()) == Math.max(0, i + j - 8)
                    && mass(fill.loaded()).plus(mass(fill.hand())).equals(mass(left).plus(mass(offered)))
                    && ItemStack.matches(left, grit(i)) && ItemStack.matches(offered, grit(j)), "No lost or borrowed grit");
            fills++;
        }
        int woods = 0;
        for (var type : List.of(Items.OAK_LOG, Items.SPRUCE_LOG, Items.BIRCH_LOG, Items.JUNGLE_LOG, Items.ACACIA_LOG,
                Items.DARK_OAK_LOG, Items.MANGROVE_LOG, Items.CHERRY_LOG, Items.STRIPPED_OAK_LOG, Items.STRIPPED_SPRUCE_LOG,
                Items.STRIPPED_BIRCH_LOG, Items.STRIPPED_JUNGLE_LOG, Items.STRIPPED_ACACIA_LOG, Items.STRIPPED_DARK_OAK_LOG,
                Items.STRIPPED_MANGROVE_LOG, Items.STRIPPED_CHERRY_LOG)) {
            h.assertTrue(HearthRetort.prepare(new ItemStack(type, 16), grit(8)) != null, "Calibrated timber " + type);
            woods++;
        }
        var extra = gas.copy();
        extra.getOrCreateTag().putInt("alien", 1);
        var fake = wood(16);
        fake.getOrCreateTag().putInt("alien", 1);
        h.assertTrue(HearthRetort.prepare(wood(15), grit(8)) == null && HearthRetort.prepare(wood(17), grit(8)) == null
                && HearthRetort.prepare(fake, grit(8)) == null && HearthRetort.prepare(new ItemStack(Items.OAK_PLANKS, 16), grit(8)) == null
                && HearthRetort.prepare(wood(16), grit(8).copyWithCount(2)) == null && !HearthRetort.gas(extra)
                && !HearthRetort.gas(gas.copyWithCount(2)) && !HearthRetort.gas(ImpurityMaterials.create(read(gas).times(2)))
                && !HearthRetort.gas(ImpurityMaterials.create(HearthMaterials.charWood(grit(1)).gas()))
                && !HearthRetort.gas(ImpurityMaterials.create(second.flue())), "Malformed feeds and spent gas rejected");
        log("ASSAY woods=" + woods + " grit=21 topups=" + fills + " heat=" + heatChecks + " gas_ug=" + read(gas).totalMicrograms());
        h.succeed();
    }

    private static final class Rig implements AutoCloseable {
        final GameTestHelper h;
        final GameTestPlayers players;
        final ServerPlayer p;
        final PotteryHearthEntity hearth;
        final List<ItemStack> stock = new ArrayList<>();
        CompoundTag pause;
        SteamEngineBlockEntity engine;
        boolean closed;

        Rig(GameTestHelper h) {
            this.h = h;
            h.setBlock(POS.below(2), Blocks.STONE);
            fire(true);
            h.setBlock(POS, PrimitiveStartContent.HEARTH.get());
            h.setBlock(POS.above(3), Blocks.STONE);
            for (Direction side : Direction.Plane.HORIZONTAL) h.setBlock(POS.relative(side), ModContent.KILN_BRICKS.get());
            hearth = (PotteryHearthEntity) h.getLevel().getBlockEntity(h.absolutePos(POS));
            players = new GameTestPlayers(h);
            p = players.create();
            var absolute = h.absolutePos(POS.south());
            p.teleportTo(h.getLevel(), absolute.getX() + .5, absolute.getY() + 1, absolute.getZ() + .5, 180, 55);
            h.assertTrue(p.getInventory().isEmpty() && HearthRetort.lined(h.getLevel(), h.absolutePos(POS)), "Fresh survival rig");
        }
        void at(int tick, Runnable action) {
            h.runAfterDelay(tick, () -> {
                try { action.run(); }
                catch (RuntimeException | Error failed) { close(); throw failed; }
            });
        }
        @Override public void close() {
            if (!closed) { closed = true; players.close(); }
        }
        void done() { close(); h.succeed(); }
        void fire(boolean lit) { h.setBlock(POS.below(), Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, lit)); }
        void wall(boolean present) { h.setBlock(POS.west(), present ? ModContent.KILN_BRICKS.get() : Blocks.AIR); }
        CompoundTag state() { return hearth.saveWithoutMetadata(); }
        void status(String stage, Mode mode) {
            var tag = state();
            String key = mode == Mode.SINGLE ? "" : mode.name();
            h.assertTrue(stage.equals(tag.getString("Hearth")) && key.equals(tag.getString("RetortMode")),
                    "Expected " + stage + " " + mode + ", got " + tag.getString("Hearth") + " " + tag.getString("RetortMode")
                            + " at " + tag.getInt("Progress"));
        }
        void click(ItemStack held) {
            h.assertTrue(p.getMainHandItem().isEmpty(), "Hand free before use");
            p.setItemInHand(HAND, held);
            var at = h.absolutePos(POS);
            var hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false);
            h.assertTrue(p.gameMode.useItemOn(p, h.getLevel(), held, HAND, hit).consumesAction(), "Server-side hearth click");
        }
        void stash() {
            var inventory = p.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                if (!inventory.getItem(i).isEmpty()) stock.add(inventory.removeItemNoUpdate(i));
            }
        }
        void use(ItemStack held) { click(held); stash(); }
        ItemStack take(Predicate<ItemStack> wanted) {
            for (int i = 0; i < stock.size(); ++i) if (wanted.test(stock.get(i))) return stock.remove(i);
            throw new AssertionError("No matching retort product: " + stock);
        }
        void blow() { use(take(HearthRetort::tuyere)); }
        void cancel() {
            p.setShiftKeyDown(true);
            try { use(ItemStack.EMPTY); }
            finally { p.setShiftKeyDown(false); }
        }
        void frozen(String message) {
            var now = state();
            for (String key : List.of("Progress", "Draft", "RetortHeatMJ", "Items", "LastTick", "RetortMode"))
                h.assertTrue(java.util.Objects.equals(now.get(key), pause.get(key)), message + " changed " + key);
        }
        void reload() {
            var tag = state();
            hearth.load(tag.copy());
            h.assertTrue(tag.equals(state()), "Every retort slot and paid mark must round-trip");
        }
        void replay() {
            hearth.tick();
            var one = state();
            hearth.tick();
            h.assertTrue(one.equals(state()), "No extra progress within a server tick");
        }
        void reject(ItemStack held) {
            var prior = held.copy();
            var slots = inventory(state());
            click(held);
            h.assertTrue(ItemStack.matches(prior, p.getMainHandItem()), "Invalid offer changed");
            var after = inventory(state());
            for (int i = 0; i < slots.size(); i++) h.assertTrue(ItemStack.matches(slots.get(i), after.get(i)), "Rejected item changed " + i);
            stash();
        }
    }

    /** Fault injection only. The separate continuous route below does not install any charges from NBT. */
    private static CompoundTag paid(Rig r, Mode mode, int progress) {
        var values = NonNullList.withSize(9, ItemStack.EMPTY);
        values.set(0, pot());
        values.set(1, grit(21));
        values.set(3, wood(16));
        values.set(4, ImpurityMaterials.create(mode.fire().flue()));
        values.set(5, ImpurityMaterials.create(mode.fire().water()));
        var tag = r.state();
        ContainerHelper.saveAllItems(tag, values);
        tag.putString("Hearth", "CHAR");
        tag.putString("RetortMode", mode.name());
        tag.putInt("Progress", progress);
        tag.putInt("Draft", 0);
        tag.putLong("RetortHeatMJ", mode.fire().available(progress));
        tag.putLong("LastTick", r.h.getLevel().getGameTime() - 1);
        tag.putLong("LastUse", r.h.getLevel().getGameTime() - 1);
        return tag;
    }

    /** A pre-batch seven-slot pot can still pay three logs inside four walls and finish exactly once. */
    private static void legacySingle(Rig r, CompoundTag empty) {
        var h = r.h;
        var original = NonNullList.withSize(7, ItemStack.EMPTY);
        original.set(0, pot());
        original.set(1, grit(2));
        var loaded = empty.copy();
        ContainerHelper.saveAllItems(loaded, original);
        loaded.putString("Hearth", "LOADED");
        r.hearth.load(loaded.copy());
        r.reload();
        r.status("LOADED", Mode.SINGLE);
        boolean enabled = PrimitiveStartConfig.enabled();
        var offer = wood(4);
        if (enabled) {
            r.click(offer);
            r.status("CHAR", Mode.SINGLE);
            h.assertTrue(offer.getCount() == 1 && !r.state().contains("RetortHeatMJ"), "A lined pot still defaults to single firing");
        } else {
            r.p.setItemInHand(HAND, offer);
            h.assertTrue(!r.hearth.interact(r.p) && offer.getCount() == 4 && loaded.equals(r.state()), "Disabled legacy intake");
        }
        r.p.setItemInHand(HAND, ItemStack.EMPTY);
        original.set(3, wood(2));
        original.set(4, ImpurityMaterials.create(HearthMaterials.flue()));
        original.set(5, ImpurityMaterials.create(HearthMaterials.flueWater()));
        var paid = loaded.copy();
        ContainerHelper.saveAllItems(paid, original);
        if (enabled) h.assertTrue(paid.get("Items").equals(r.state().get("Items")), "Single-log fuel leaves the old exact receipts");
        paid.putString("Hearth", "CHAR");
        paid.putLong("LastUse", h.getLevel().getGameTime() - 1);
        paid.putLong("LastTick", h.getLevel().getGameTime() - 1);
        paid.putInt("Progress", 479);
        r.hearth.load(paid.copy());
        h.assertTrue(r.state().equals(paid), "Read the last unpaid step without batch metadata");
        r.replay();
        r.reload();
        var complete = r.state();
        if (enabled) {
            r.status("COOLED", Mode.SINGLE);
            var out = inventory(complete);
            h.assertTrue(ItemStack.matches(out.get(3), new ItemStack(Items.CHARCOAL)) && ItemStack.matches(out.get(1), grit(1))
                    && !complete.contains("RetortHeatMJ") && !HearthRetort.gas(out.get(4)), "One old charcoal, one unspent portion and mixed exhaust");
        } else h.assertTrue(complete.equals(paid), "A disabled legacy charge keeps both unburnt logs and all receipts");
        int start = r.stock.size();
        r.use(ItemStack.EMPTY);
        var actual = r.stock.subList(start, r.stock.size());
        h.assertTrue(actual.size() == (enabled ? 6 : 5) && sum(actual).equals(sum(original))
                && actual.stream().anyMatch(s -> ItemStack.matches(s, enabled ? new ItemStack(Items.CHARCOAL) : wood(2)))
                && r.hearth.drain().isEmpty(), "Legacy contents returned once without loss or extra fuel");
    }

    @GameTest(template = "empty", batch = "hearth_retort")
    public static void blockedReservationsAndMalformedChargesAreRecoverable(GameTestHelper h) {
        try (var r = new Rig(h)) {
            var old = r.state();
            h.assertTrue(!old.contains("RetortMode") && !old.contains("RetortHeatMJ"), "Unchanged legacy NBT");
            var normal = paid(r, Mode.BURNING_WOOD, 1079);
            var reference = normal.copy();
            var invalid = new ArrayList<CompoundTag>();
            for (int output : List.of(2, 6, 7, 8)) invalid.add(replace(normal, output, new ItemStack(Items.GRAVEL)));
            invalid.add(replace(normal, 0, tuyere()));
            invalid.add(replace(normal, 1, grit(7)));
            invalid.add(replace(normal, 3, wood(15)));
            invalid.add(replace(normal, 3, wood(17)));
            invalid.add(replace(normal, 4, ItemStack.EMPTY));
            invalid.add(replace(normal, 5, ImpurityMaterials.create(Mode.BURNING_GAS.fire().water())));
            // ItemStack.of keeps the nested tag by reference. Only corrupt the negative fixture.
            var tagged = inventory(normal).get(4).copy();
            tagged.getOrCreateTag().putInt("extra", 1);
            invalid.add(replace(normal, 4, tagged));
            var heat = normal.copy(); heat.putLong("RetortHeatMJ", 1); invalid.add(heat);
            var clock = normal.copy(); clock.putInt("Progress", 1080); invalid.add(clock);
            var label = normal.copy(); label.putString("RetortMode", "obsolete"); invalid.add(label);
            var shortTag = normal.copy(); shortTag.remove("RetortHeatMJ"); invalid.add(shortTag);
            var draft = normal.copy(); draft.putInt("Draft", 1); invalid.add(draft);
            for (String key : List.of("RetortMode", "Hearth", "LastUse", "LastTick", "Progress", "Draft")) {
                var missing = normal.copy(); missing.remove(key); invalid.add(missing);
            }
            var wrongType = normal.copy(); wrongType.putInt("RetortHeatMJ", 0); invalid.add(wrongType);
            var negative = normal.copy(); negative.putInt("Progress", -1); invalid.add(negative);
            var excess = paid(r, Mode.BURNING_GAS, 959); excess.putInt("Draft", 61); invalid.add(excess);
            var mismatch = normal.copy(); mismatch.putString("RetortMode", Mode.BURNING_GAS.name()); invalid.add(mismatch);
            var legacy = normal.copy(); legacy.remove("RetortMode"); legacy.remove("RetortHeatMJ");
            r.hearth.load(legacy);
            r.hearth.tick();
            h.assertTrue(!r.state().contains("RetortMode") && ItemStack.matches(inventory(r.state()).get(3), wood(16)),
                    "A missing mode cannot divert a 16-log charge to single-pot output");
            int blocked = 0;
            for (var tag : invalid) {
                r.hearth.load(tag.copy());
                var loaded = r.state();
                r.hearth.tick();
                r.hearth.tick();
                h.assertTrue(loaded.equals(r.state()) && tag.get("Items").equals(loaded.get("Items")),
                        "Invalid state advanced or lost actual inventory " + blocked);
                r.reload();
                blocked++;
            }
            var blockedTag = invalid.get(0);
            r.hearth.load(blockedTag);
            r.cancel();
            h.assertTrue(r.stock.size() == 6 && sum(r.stock).equals(sum(inventory(blockedTag)))
                    && r.stock.stream().noneMatch(s -> s.is(Items.CHARCOAL)) && r.hearth.drain().isEmpty(),
                    "Recover the foreign obstruction and all inputs, once");
            h.assertTrue(normal.equals(reference),
                    "Malformed cases must not modify the paid reference charge");
            r.hearth.load(normal);
            r.hearth.tick();
            if (PrimitiveStartConfig.enabled()) {
                r.status("COOLED", Mode.FINISHED);
                var done = r.state();
                r.hearth.tick();
                r.reload();
                h.assertTrue(done.equals(r.state()) && inventory(done).get(3).getCount() == 8, "A repaired last step commits once");
            } else {
                h.assertTrue(r.state().equals(normal), "Disabled paid charge paused on the very last step");
            }
            legacySingle(r, old);
            log("GUARD malformed=" + blocked + " occupied=4 recovered=6 legacy_slots=7 legacy_step=479");
        }
        h.succeed();
    }

    private static boolean disabled(GameTestHelper h, String trial, Mode mode, int steps) {
        if (PrimitiveStartConfig.enabled()) return false;
        try (var r = new Rig(h)) {
            var before = paid(r, mode, steps);
            r.hearth.load(before);
            for (var supply : List.of(tuyere(), wood(20), grit(8))) {
                var prior = supply.copy();
                r.p.setItemInHand(HAND, supply);
                h.assertTrue(!r.hearth.interact(r.p) && ItemStack.matches(supply, prior), "No disabled intake " + trial);
                r.p.setItemInHand(HAND, ItemStack.EMPTY);
            }
            r.hearth.tick();
            r.reload();
            h.assertTrue(before.equals(r.state()), "Disabled world retains energy and all lots");
            r.use(ItemStack.EMPTY);
            r.status("EMPTY", Mode.SINGLE);
            h.assertTrue(r.stock.size() == 5 && sum(r.stock).equals(sum(inventory(before))) && r.hearth.drain().isEmpty(),
                    "Empty-hand disabled recovery returns no fuel and duplicates no charge");
            log("DISABLED trial=" + trial + " progress=" + steps + " stacks=" + r.stock.size());
        }
        h.succeed();
        return true;
    }

    @GameTest(template = "empty", batch = "hearth_retort", timeoutTicks = 110)
    public static void manualTopUpHeatInterruptionsAndDisassembly(GameTestHelper h) {
        if (disabled(h, "teardown", Mode.BURNING_WOOD, 402)) return;
        var r = new Rig(h);
        r.at(1, () -> {
            r.p.setGameMode(GameType.ADVENTURE);
            var offer = tuyere();
            r.p.setItemInHand(HAND, offer);
            var target = h.absolutePos(POS);
            var hit = new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false);
            var result = h.getLevel().getBlockState(target).use(h.getLevel(), r.p, HAND, hit);
            h.assertTrue(!result.consumesAction() && ItemStack.matches(offer, tuyere()), "Adventure permissions respected");
            r.p.setItemInHand(HAND, ItemStack.EMPTY);
            r.p.setGameMode(GameType.SURVIVAL);
            r.use(pot());
        });
        r.at(3, () -> { r.use(grit(5)); r.wall(false); });
        r.at(5, () -> { r.reject(tuyere()); r.status("LOADED", Mode.SINGLE); r.wall(true); });
        r.at(7, () -> { r.blow(); r.status("LOADED", Mode.LINED); });
        r.at(9, () -> { r.blow(); r.status("LOADED", Mode.SINGLE); });
        r.at(11, () -> { r.blow(); r.status("LOADED", Mode.LINED); });
        r.at(13, () -> r.reject(wood(20)));
        r.at(15, () -> {
            var bad = grit(21);
            bad.getOrCreateTag().putBoolean("named", true);
            r.reject(bad);
        });
        r.at(17, () -> {
            r.use(grit(21));
            var extra = r.take(s -> HearthRetort.cuts(s) == 18);
            h.assertTrue(ItemStack.matches(extra, grit(18)) && ItemStack.matches(inventory(r.state()).get(1), grit(8)),
                    "Top up exactly 3 cuts from an actual 21-cut packet, keep 18 in hand");
            r.reload();
        });
        r.at(19, () -> r.reject(wood(19)));
        r.at(21, () -> {
            var named = wood(20);
            named.getOrCreateTag().putBoolean("foreign", true);
            r.reject(named);
            r.fire(false);
        });
        r.at(23, () -> { r.reject(wood(20)); r.fire(true); });
        r.at(25, () -> { r.wall(false); r.reject(wood(20)); r.wall(true); });
        r.at(27, () -> { h.setBlock(POS.above(), Blocks.STONE); r.reject(wood(20)); h.setBlock(POS.above(), Blocks.AIR); });
        r.at(29, () -> {
            var stack = wood(21);
            r.use(stack);
            r.status("CHAR", Mode.BURNING_WOOD);
            h.assertTrue(stack.getCount() == 1 && inventory(r.state()).get(3).getCount() == 16, "Pay exactly four logs, reserve sixteen");
            var before = r.state();
            r.click(wood(20));
            h.assertTrue(before.equals(r.state()) && r.p.getMainHandItem().getCount() == 20, "No repeat payment in one tick");
            r.stash();
            r.replay();
        });
        r.at(32, () -> {
            r.blow();
            r.replay();
            r.reload();
            r.replay();
            r.wall(false);
            r.pause = r.state();
            h.assertTrue(r.pause.getInt("Draft") >= 59 && r.pause.getInt("Draft") <= 60, "Draft charged once");
        });
        r.at(41, () -> { r.frozen("Removed lining"); r.wall(true); r.fire(false); });
        r.at(50, () -> { r.frozen("No fire"); r.fire(true); h.setBlock(POS.above(), Blocks.STONE); });
        r.at(59, () -> { r.frozen("No vent"); h.setBlock(POS.above(), Blocks.AIR); });
        r.at(68, () -> {
            h.assertTrue(r.state().getInt("Progress") > r.pause.getInt("Progress") && r.state().getLong("RetortHeatMJ") < r.pause.getLong("RetortHeatMJ"),
                    "Restored heat and lining resume the paid load");
            var expected = inventory(r.state());
            var position = h.absolutePos(POS);
            h.setBlock(POS, Blocks.AIR);
            var recovered = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(position).inflate(0.3))
                    .stream().map(ItemEntity::getItem).toList();
            h.assertTrue(recovered.size() == 5 && sum(recovered).equals(sum(expected))
                    && recovered.stream().filter(s -> s.is(Items.OAK_LOG)).mapToInt(ItemStack::getCount).sum() == 16
                    && recovered.stream().noneMatch(s -> s.is(Items.CHARCOAL)), "Disassembly returns charge, not fuel");
            for (var item : expected) if (!item.isEmpty()) h.assertTrue(recovered.stream().anyMatch(s -> ItemStack.matches(s, item)), "Actual paid lot");
            var feed = wood(20);
            r.p.setItemInHand(HAND, feed);
            r.hearth.tick();
            h.assertTrue(!r.hearth.interact(r.p) && feed.getCount() == 20 && r.hearth.drain().isEmpty(), "Removed hearth stays inert");
            log("TEARDOWN topup=3 returned=18 wood=16 paid=4 stacks=" + recovered.size());
            r.done();
        });
    }

    @GameTest(template = "empty", batch = "hearth_retort", timeoutTicks = 75)
    public static void unburnedGasReturnsButCommittedGasDoesNot(GameTestHelper h) {
        if (disabled(h, "cancel", Mode.BURNING_GAS, 870)) return;
        var r = new Rig(h);
        var sample = HearthRetort.prepare(wood(16), grit(8)).firstGas();
        var gas = sample.copy();
        r.at(1, () -> r.use(pot()));
        r.at(3, () -> r.use(grit(8)));
        r.at(5, () -> r.use(tuyere()));
        r.at(7, () -> r.reject(ImpurityMaterials.create(HearthMaterials.charWood(grit(1)).gas())));
        r.at(9, () -> {
            var named = gas.copy();
            named.getOrCreateTag().putInt("foreign", 7);
            r.reject(named);
        });
        r.at(11, () -> {
            r.use(gas);
            r.reload();
            r.status("LOADED", Mode.GAS_LOADED);
            h.assertTrue(gas.isEmpty() && ItemStack.matches(inventory(r.state()).get(2), sample), "Unpaid gas stays in original vessel");
        });
        r.at(13, () -> r.reject(wood(15)));
        r.at(15, () -> {
            r.cancel();
            r.status("EMPTY", Mode.SINGLE);
            h.assertTrue(r.stock.stream().filter(HearthRetort::gas).count() == 1, "Exactly one valid packet recovered");
        });
        r.at(17, () -> r.use(r.take(s -> ItemStack.matches(s, pot()))));
        r.at(19, () -> r.use(r.take(s -> HearthRetort.cuts(s) == 8)));
        r.at(21, r::blow);
        r.at(23, () -> r.use(r.take(HearthRetort::gas)));
        r.at(25, () -> r.reject(sample.copy()));
        r.at(27, () -> {
            r.take(HearthRetort::gas); // Remove the deliberately rejected fixture before checking recovery.
            r.use(wood(16));
            r.status("CHAR", Mode.BURNING_GAS);
            r.reload();
            var state = inventory(r.state());
            h.assertTrue(state.get(2).isEmpty() && Mode.BURNING_GAS.fire().paid(state.get(4), state.get(5)), "Exactly one packet burned");
        });
        r.at(32, () -> {
            var expected = inventory(r.state());
            int size = r.stock.size();
            r.cancel();
            var recovered = r.stock.subList(size, r.stock.size());
            h.assertTrue(recovered.size() == 5 && recovered.stream().noneMatch(HearthRetort::gas) && sum(recovered).equals(sum(expected))
                    && recovered.stream().anyMatch(s -> ItemStack.matches(s, wood(16))) && r.hearth.drain().isEmpty(),
                    "Spent gas is not refundable, raw charge remains whole");
            log("CANCEL before=1 after=0 logs=16 stacks=" + recovered.size());
            r.done();
        });
    }

    @GameTest(template = "empty", batch = "hearth_retort", timeoutTicks = 2860)
    public static void fromMudToTwoLoadsAndAnActualSteamCharge(GameTestHelper h) {
        if (disabled(h, "route", Mode.BURNING_GAS, 1020)) return;
        var r = new Rig(h);
        var mud = new ItemStack(Items.MUD);
        var logs = wood(37);
        var incoming = mass(mud).plus(mass(logs)).plus(HearthMaterials.oxygen().elementalComposition())
                .plus(Mode.BURNING_WOOD.fire().air().elementalComposition()).plus(Mode.BURNING_GAS.fire().air().elementalComposition());
        r.stock.add(tuyere());
        r.at(1, () -> r.use(mud));
        r.at(3, () -> r.use(ItemStack.EMPTY));
        r.at(210, () -> { r.status("DRY_POT", Mode.SINGLE); r.use(logs.split(1)); });
        r.at(580, () -> { r.status("POT", Mode.SINGLE); r.use(ItemStack.EMPTY); });
        r.at(582, () -> r.use(r.take(s -> ItemStack.matches(s, pot()))));
        r.at(584, () -> r.use(r.take(s -> HearthRetort.cuts(s) == 21)));
        r.at(586, r::blow);
        r.at(588, () -> {
            r.use(logs.split(20));
            r.status("CHAR", Mode.BURNING_WOOD);
            r.replay();
            r.reload();
            r.replay();
            h.assertTrue(logs.getCount() == 16 && inventory(r.state()).get(3).getCount() == 16, "First heat uses twenty logs");
        });
        r.at(601, r::blow);
        r.at(625, () -> {
            int prior = r.state().getInt("Draft");
            r.blow();
            h.assertTrue(prior > 0 && prior < 60 && r.state().getInt("Draft") == prior, "Overlapping drafts cannot stack");
        });
        r.at(1510, () -> {
            r.status("CHAR", Mode.BURNING_WOOD);
            r.reload();
            h.assertTrue(r.state().getInt("Progress") >= 960 && r.state().getLong("RetortHeatMJ") == 0
                    && inventory(r.state()).get(3).is(Items.OAK_LOG), "No charcoal until closed cooling finishes");
        });
        r.at(1620, () -> {
            r.status("COOLED", Mode.FINISHED);
            r.reload();
            r.reject(logs.split(1));
            logs.grow(r.take(s -> ItemStack.matches(s, wood(1))).getCount());
            r.pause = r.state();
        });
        r.at(1622, () -> {
            var inv = r.p.getInventory();
            for (int i = 0; i < inv.items.size(); ++i) if (i != inv.selected) inv.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
            r.click(ItemStack.EMPTY);
            r.frozen("Full player inventory");
            h.assertTrue(r.p.getMainHandItem().isEmpty() && inv.countItem(Items.CHARCOAL) == 0,
                    "Cannot partially drain a batch into one free slot");
            for (int i = 0; i < inv.items.size(); ++i) if (i != inv.selected) {
                h.assertTrue(ItemStack.matches(inv.removeItemNoUpdate(i), new ItemStack(Items.COBBLESTONE, 64)), "Inventory fixture unchanged");
            }
        });
        r.at(1624, () -> {
            r.use(ItemStack.EMPTY);
            r.status("EMPTY", Mode.SINGLE);
            h.assertTrue(r.stock.stream().filter(HearthRetort::gas).count() == 2
                    && r.stock.stream().anyMatch(s -> ItemStack.matches(s, new ItemStack(Items.CHARCOAL, 8)))
                    && r.stock.stream().anyMatch(s -> HearthRetort.cuts(s) == 13), "First eight and two independent gas packets");
            log("FIRST wood=20 charcoal=8 gas=2 grit=13 heat_mJ=" + Mode.BURNING_WOOD.fire().chemical());
        });
        r.at(1626, () -> r.use(r.take(s -> ItemStack.matches(s, pot()))));
        r.at(1628, () -> r.use(r.take(s -> HearthRetort.cuts(s) == 13)));
        r.at(1630, r::blow);
        r.at(1632, () -> { r.use(r.take(HearthRetort::gas)); r.status("LOADED", Mode.GAS_LOADED); r.reload(); });
        r.at(1634, () -> {
            r.use(logs);
            r.status("CHAR", Mode.BURNING_GAS);
            h.assertTrue(logs.isEmpty() && mud.isEmpty() && inventory(r.state()).get(2).isEmpty(), "All finite inputs accounted for");
        });
        r.at(1720, () -> { r.replay(); r.reload(); r.replay(); });
        r.at(2610, () -> {
            r.status("CHAR", Mode.BURNING_GAS);
            h.assertTrue(r.state().getInt("Progress") >= 960 && r.state().getInt("Progress") < 1080,
                    "Unassisted recovered-gas firing enters cooling on time");
            r.fire(false);
            r.reload();
        });
        r.at(2720, () -> {
            r.status("COOLED", Mode.FINISHED);
            r.use(ItemStack.EMPTY);
            h.assertTrue(ItemStack.matches(r.take(HearthRetort::tuyere), tuyere()), "Return the reusable tuyere");
            long charcoal = r.stock.stream().filter(s -> s.is(Items.CHARCOAL)).mapToInt(ItemStack::getCount).sum();
            h.assertTrue(charcoal == 16 && r.stock.stream().filter(HearthRetort::gas).count() == 3
                    && r.stock.stream().filter(s -> HearthRetort.cuts(s) == 5).count() == 1
                    && r.stock.stream().filter(s -> ItemStack.matches(s, pot())).count() == 1
                    && sum(r.stock).equals(incoming) && incoming.totalMicrograms() == 55_464_500_001_207L,
                    "Mud, 37 logs, imported oxygen/air, pot, unused grit, all solids, liquids, gas packets and flues");
            log("SECOND wood=16 charcoal=" + charcoal + " gas=3 grit=5 heat_mJ=" + Mode.BURNING_GAS.fire().chemical()
                    + " total_ug=" + sum(r.stock).totalMicrograms());
            h.setBlock(ENGINE.below(), Blocks.STONE);
            h.setBlock(ENGINE, LowPressureSteamEngineContent.ENGINE.get());
            h.setBlock(ENGINE.south().below(), ModContent.KILN_BRICKS.get());
            h.setBlock(ENGINE.south(2).below(), ModContent.KILN_BRICKS.get());
            h.setBlock(ENGINE.south(), org.astratech.registry.MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(ENGINE.south().above(), ModContent.KILN_BRICKS.get());
            h.setBlock(ENGINE.south(2), Blocks.CAULDRON);
            h.setBlock(ENGINE.south(2).above(), Blocks.AIR);
            r.engine = (SteamEngineBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(ENGINE));
        });
        r.at(2724, () -> {
            var remainder = r.take(s -> s.is(Items.CHARCOAL));
            var fuel = remainder.split(1);
            r.stock.add(remainder);
            var water = r.take(s -> ImpurityMaterials.contents(s).filter(Mode.BURNING_GAS.fire().water()::equals).isPresent());
            var handler = r.engine.items();
            h.assertTrue(handler.insertItem(SteamEngineBlockEntity.FUEL, fuel, true).isEmpty()
                    && handler.insertItem(SteamEngineBlockEntity.WATER, water, true).isEmpty()
                    && handler.getStackInSlot(0).isEmpty() && handler.getStackInSlot(1).isEmpty(), "Simulated boiler intake is read-only");
            h.assertTrue(handler.insertItem(SteamEngineBlockEntity.FUEL, fuel, false).isEmpty()
                    && handler.insertItem(SteamEngineBlockEntity.WATER, water, false).isEmpty(), "Actual retort charcoal and collected combustion water");
        });
        r.at(2756, () -> {
            var boiler = r.engine;
            var actual = new ArrayList<>(r.stock);
            for (int i = 0; i < boiler.items().getSlots(); i++) actual.add(boiler.items().getStackInSlot(i));
            var total = sum(actual).plus(boiler.internalWaterLedger().elementalComposition());
            long charcoalLeft = r.stock.stream().filter(s -> s.is(Items.CHARCOAL)).mapToInt(ItemStack::getCount).sum();
            long fuelLeft = read(boiler.items().getStackInSlot(SteamEngineBlockEntity.FUEL)).totalMicrograms();
            long waterLeft = read(boiler.items().getStackInSlot(SteamEngineBlockEntity.WATER)).totalMicrograms();
            h.assertTrue(boiler.storedWork() == 4 && boiler.chemicalHeatMilliJoules() == 66_124_800L
                    && charcoalLeft == 15 && fuelLeft == 407_997_824_000L && waterLeft == 1_820_992_800_204L
                    && boiler.importedAirLedger().totalMicrograms() == 23_072_000L
                    && boiler.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge())
                    && SteamEngineProcess.isFlue(boiler.items().getStackInSlot(SteamEngineBlockEntity.FLUE))
                    && SteamEngineProcess.isAsh(boiler.items().getStackInSlot(SteamEngineBlockEntity.ASH))
                    && boiler.internalWaterLedger().totalMicrograms() == 7_200_000L
                    && incoming.plus(boiler.importedAirLedger().elementalComposition()).equals(total)
                    && total.totalMicrograms() == 55_464_523_073_207L && r.hearth.drain().isEmpty(), "One paid low-pressure charge with all tails retained");
            log("STEAM logs=37 charcoal_left=" + charcoalLeft + " work=" + boiler.storedWork() + " total_ug=" + total.totalMicrograms()
                    + " air_ug=" + boiler.importedAirLedger().totalMicrograms() + " fuel_ug=" + fuelLeft + " water_ug=" + waterLeft);
            r.done();
        });
    }
}
