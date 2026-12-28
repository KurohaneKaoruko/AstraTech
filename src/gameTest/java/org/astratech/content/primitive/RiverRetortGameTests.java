package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.primitive.HearthRetort.Mode;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;

/** One player and one finite plot, from bare hands to the powered ceramic filter. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class RiverRetortGameTests {
    private RiverRetortGameTests() { }

    @GameTest(template = "empty", batch = "survival_river_retort", timeoutTicks = BootstrapStock.TIMEOUT)
    public static void riverTinAndReburnedWoodGasToHydraulicCeramics(GameTestHelper h) {
        var players = new GameTestPlayers(h);
        try {
            var route = new Route(h, players);
            route.gatherAndLight();
            route.fireLinings();
            route.potteryAndCharcoal();
            route.copperTinAndBronze();
            route.ironAndSteel();
            route.directDrive();
            route.purification();
            route.ceramics();
            route.after(4, route::verify);
            route.start();
        } catch (RuntimeException | Error failure) { players.close(); throw failure; }
    }

    private static final class Route extends RiverStartRoute {
        private static final List<Direction> SIDES = List.of(Direction.NORTH, Direction.WEST, Direction.EAST, Direction.SOUTH);
        private static final int[] GRIT = {21, 13, 5, 18, 10, 2, 15, 7, 20};
        private static final long DUTY = 20_144_000_000_000L;
        private final MaterialLedger gas = HearthMaterials.woodGas().times(4), water = HearthMaterials.condensate().times(8);
        private final MaterialLedger fines = MineralDeposits.amount("iron_oxide", 32_000_000_000L);
        private final HearthRetort.Fire wood = Mode.BURNING_WOOD.fire(), reburn = Mode.BURNING_GAS.fire();
        private final net.minecraft.server.level.ServerPlayer worker;
        private boolean enclosed;
        private int placed, removed, batches, charged, gasBurnt, topUps, loadedCuts, copper, tinFuel, alloy, reduced, packed, hot;
        private long ignition, chemical, useful, rejected;
        private ItemStack vessel, woodCharge, gasCharge;
        private MaterialComposition inputs;
        private Mode burner;

        Route(GameTestHelper h, GameTestPlayers players) { super(h, players); worker = player; }
        @Override int charcoalYield() { return 72; }
        @Override int woodLeft() { return 65; }
        @Override int expectedHeatDrafts() { return 9 * 8; }
        @Override int stoneWear() { return super.stoneWear() + 4; }
        @Override MaterialLedger retortAir() { return wood.air().plus(reburn.air().times(8)); }

        private BlockHitResult aim(BlockPos at, Vec3 point, Direction face) {
            require(player == worker && player.level() == h.getLevel() && player.isAlive(), "Original survival player");
            player.lookAt(EntityAnchorArgument.Anchor.EYES, point);
            var look = player.pick(4.5, 1, false);
            require(look instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && hit.getBlockPos().equals(pos(at)) && hit.getDirection() == face, "Reach " + at + " " + face + " got " + look);
            return (BlockHitResult) look;
        }
        @Override BlockHitResult target(BlockPos at) {
            if (!enclosed || !at.equals(WORK)) return super.target(at);
            require(HearthRetort.lined(h.getLevel(), pos(WORK)) && h.getBlockState(WORK.above()).isAir() && lit(),
                    "Four paid walls, open vent and one lit campfire");
            return aim(WORK, Vec3.atBottomCenterOf(pos(WORK)).add(0, .125, 0), Direction.UP);
        }
        private void outside(Direction side) {
            // At the east side the earlier glass furnace occupies the floor position.
            var feet = WORK.relative(side, 2);
            if (side != Direction.EAST) feet = feet.below();
            require(h.getBlockState(feet).isAir() && h.getBlockState(feet.above()).isAir()
                    && h.getBlockState(feet.below()).isFaceSturdy(h.getLevel(), pos(feet.below()), Direction.UP), "Wall access " + side);
            stand(feet);
        }
        private void wall(Direction side) {
            phase("line retort " + side);
            exact(brick, 10 - placed); wear(stone, 13);
            outside(side);
            // Target the actual 4/16-high empty stone surface. Shift bypasses the hearth interaction.
            var sidePoint = Vec3.atBottomCenterOf(pos(WORK)).add(.49 * side.getStepX(), .125, .49 * side.getStepZ());
            place(WORK.relative(side), brick, aim(WORK, sidePoint, side), true);
            exact(brick, 10 - ++placed);
            stage("EMPTY");
            require(HearthRetort.lined(h.getLevel(), pos(WORK)) == (placed == 4), "Lining completion order");
            checkpoint("retort wall " + placed, placed == 4);
            if (placed == 4) {
                stand(WORK.south().above());
                enclosed = true;
                target(WORK);
            }
        }
        private void remove(Direction side) {
            phase("recover lining " + side);
            enclosed = false;
            outside(side);
            var wall = WORK.relative(side);
            aim(wall, pos(wall).getCenter().add(.49 * side.getStepX(), 0, .49 * side.getStepZ()), side);
            exact(brick, 6 + removed); wear(stone, 13 + removed);
            dig(wall, stone, brick, 1, false);
        }

        private List<ItemStack> slots(String stage, Mode mode, int occupied) {
            var tag = stage(stage);
            var contents = NonNullList.withSize(9, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(tag, contents);
            require(tag.getString("RetortMode").equals(mode == Mode.SINGLE ? "" : mode.name())
                    && tag.contains("RetortHeatMJ", 4) == (mode != Mode.SINGLE)
                    && contents.stream().filter(s -> !s.isEmpty()).count() == occupied, "Retort mode and reservations " + mode);
            if (!mode.burning()) require(tag.getLong("RetortHeatMJ") == 0 && tag.getInt("Progress") == 0 && tag.getInt("Draft") == 0,
                    "No free heat at " + mode);
            if (occupied > 0) require(ItemStack.matches(contents.get(0), vessel), "Preserve the actual fired pot");
            return contents;
        }
        private void begin(int n) {
            phase("lined charcoal " + n);
            require(enclosed && batches + 1 == n && player.getInventory().isEmpty(), "Ordered batches from one inventory");
            slots("EMPTY", Mode.SINGLE, 0);
            exact(pot, 1); exact(tube, 1); exact(brick, 6); exact(Items.CHARCOAL, 8 * batches); exact(Items.OAK_LOG, 213 - charged);
            require(lots(HearthMaterials::sand).equals(sandUnit.times(105 - 8 * batches)), "Original clay temper inventory");
            var actual = take(pot);
            vessel = actual.copy();
            inputs = mass(actual);
            spend(WORK, actual);
            slots("LOADED", Mode.SINGLE, 1);
        }
        private void grit(int n) {
            var packet = sand();
            loadedCuts = HearthRetort.cuts(packet);
            require(loadedCuts == GRIT[n - 1] && HearthCopper.read(packet).equals(sandUnit.times(loadedCuts)), "Smallest remaining grit packet");
            inputs = inputs.plus(mass(packet));
            spend(WORK, packet);
            require(HearthCopper.read(slots("LOADED", Mode.SINGLE, 2).get(1)).equals(sandUnit.times(loadedCuts)), "Paid temper");
        }
        private void topUp() {
            if (loadedCuts < 8) {
                var offered = sand();
                int change = 21 - (8 - loadedCuts);
                require(HearthCopper.read(offered).equals(sandUnit.times(21)), "Top up from the next actual mud lot");
                hold(offered);
                click(WORK);
                var back = unload();
                require(back.size() == 1 && HearthCopper.read(back.get(0)).equals(sandUnit.times(change)), "Only missing cuts consumed");
                inputs = inputs.plus(sandUnit.times(8 - loadedCuts).elementalComposition());
                loadedCuts = 8;
                topUps++;
            }
            require(HearthCopper.read(slots("LOADED", Mode.LINED, 2).get(1)).equals(sandUnit.times(loadedCuts))
                    && lots(HearthMaterials::sand).equals(sandUnit.times(105 - 8 * batches - loadedCuts)), "No grit lost in the transfer");
        }
        private void recycle(int n) {
            gasCharge = ItemStack.EMPTY;
            if (n == 1) {
                require(lots(HearthRetort::gas).equals(MaterialLedger.EMPTY), "No gas before the first fire");
                return;
            }
            var packet = take(HearthRetort::gas, 1, "one recovered dry wood gas packet");
            gasCharge = packet.copy();
            require(HearthCopper.read(packet).equals(gas), "Reburn one whole prior packet");
            inputs = inputs.plus(mass(packet));
            spend(WORK, packet);
            require(ItemStack.matches(slots("LOADED", Mode.GAS_LOADED, 3).get(2), gasCharge)
                    && lots(HearthRetort::gas).equals(gas.times(batches)), "Exact gas reservation");
            gasBurnt++;
        }
        private void ignite(int n) {
            burner = n == 1 ? Mode.BURNING_WOOD : Mode.BURNING_GAS;
            var fire = burner.fire();
            int logs = n == 1 ? 20 : 16;
            var paid = take(Items.OAK_LOG, logs);
            woodCharge = paid.copyWithCount(16);
            var fuel = n == 1 ? mass(paid.copyWithCount(4)) : mass(gasCharge);
            require(fuel.plus(fire.air().elementalComposition()).equals(fire.flue().plus(fire.water()).elementalComposition())
                    && fire.chemical() == (n == 1 ? 44_214_000_000_000L : 45_772_800_002_720L)
                    && fire.air().totalMicrograms() == (n == 1 ? 14_734_722_222_628L : 12_165_444_445_222L), "Measured external fire");
            inputs = inputs.plus(mass(paid)).plus(fire.air().elementalComposition());
            spend(WORK, paid);
            ignition = h.getTick();
            charged += logs;
            atmosphere(fire.air());
            exact(Items.OAK_LOG, 213 - charged);
            progress(0, 0, 0);
        }
        private void progress(int elapsed, int ticks, int draft) {
            var tag = stage("CHAR");
            var in = slots("CHAR", burner, 5);
            var fire = burner.fire();
            long used = DUTY * Math.min(ticks, 960) / 960;
            require(h.getTick() - ignition == elapsed && tag.getInt("Progress") == ticks && tag.getInt("Draft") == draft
                    && tag.getLong("RetortHeatMJ") == DUTY - used && fire.useful(ticks) == used
                    && fire.chemical() == used + tag.getLong("RetortHeatMJ") + fire.rejected(), "Heat and draft at " + elapsed);
            require(HearthCopper.read(in.get(1)).equals(sandUnit.times(loadedCuts)) && ItemStack.matches(in.get(3), woodCharge)
                    && fire.paid(in.get(4), in.get(5)), "Sealed charge and paid exhaust remain reserved");
        }
        private void blow(int stroke) {
            int elapsed = 4 + 60 * stroke, ticks = 4 + 120 * stroke;
            progress(elapsed, ticks, 0);
            tool(WORK, tube, 0);
            progress(elapsed, ticks, 60);
            heatDrafts++;
        }
        private void ready() {
            int remainder = loadedCuts - 8;
            var out = slots("COOLED", Mode.FINISHED, remainder == 0 ? 8 : 9);
            require(h.getTick() - ignition == 602 && out.get(3).getCount() == 8 && HearthCopper.fuel(out.get(3))
                    && HearthRetort.cuts(out.get(1)) == remainder && out.get(1).isEmpty() == (remainder == 0)
                    && HearthCopper.read(out.get(2)).equals(water) && burner.fire().paid(out.get(4), out.get(5))
                    && HearthCopper.read(out.get(6)).equals(fines) && HearthRetort.gas(out.get(7)) && HearthRetort.gas(out.get(8)),
                    "Eight charcoal, dry gas pair, condensate, fines, flue and actual grit change");
        }
        private void retained(MaterialLedger each, int count) {
            require(lots(s -> HearthCopper.read(s).equals(each)).equals(each.times(count)), "Missing or changed lots for " + each);
        }
        private void residues(int n) {
            retained(gas, n + 1); retained(water, n); retained(fines, n);
            retained(wood.flue(), 1); retained(wood.water(), 1);
            retained(reburn.flue(), n - 1); retained(reburn.water(), n - 1);
            require(lots(HearthMaterials::sand).equals(sandUnit.times(105 - 8 * n)), "Track all unused sand");
        }
        private void collectBatch(int n) {
            var out = recover("COOLED", Items.CHARCOAL, 8);
            var accounted = MaterialComposition.ZERO;
            for (var item : out) accounted = accounted.plus(mass(item));
            require(out.size() == (loadedCuts == 8 ? 8 : 9) && accounted.equals(inputs)
                    && out.stream().filter(HearthRetort::gas).count() == 2 && out.stream().anyMatch(s -> ItemStack.matches(s, vessel))
                    && out.stream().anyMatch(HearthCopper::fuel) && ++batches == n, "Collect the complete original batch once");
            slots("EMPTY", Mode.SINGLE, 0);
            var burn = burner.fire();
            chemical += burn.chemical(); useful += burn.useful(1080); rejected += burn.rejected();
            require(chemical == useful + rejected && useful == DUTY * n && heatDrafts == 8 * n, "All paid heat accounted");
            exact(pot, 1); exact(tube, 1); exact(brick, 6); exact(Items.CHARCOAL, 8 * n); exact(Items.OAK_LOG, 213 - charged);
            residues(n);
            checkpoint("retort batch " + n, true);
            LOG.info("LINED_BATCH tick={} n={} elapsed={} logs={} cuts={} returned={} gas_used={} gas_left={} charcoal={} wood_left={} "
                    + "air_ug={} flue_ug={} fire_water_ug={} water_ug={} fines_ug={} gas_unit_ug={} chemical_mJ={} useful_mJ={} rejected_mJ={} drafts={}",
                    h.getTick(), n, h.getTick() - ignition, charged, GRIT[n - 1], loadedCuts - 8, gasBurnt, n + 1,
                    count(Items.CHARCOAL), count(Items.OAK_LOG), burn.air().totalMicrograms(), burn.flue().totalMicrograms(),
                    burn.water().totalMicrograms(), water.totalMicrograms(), fines.totalMicrograms(), gas.totalMicrograms(),
                    burn.chemical(), burn.useful(1080), burn.rejected(), heatDrafts);
        }
        @Override void makeCharcoal() {
            for (var side : SIDES) after(4, () -> wall(side));
            for (int i = 1; i <= 9; i++) {
                int n = i;
                after(4, () -> begin(n));
                after(4, () -> grit(n));
                after(4, () -> { tool(WORK, tube, 0); slots("LOADED", Mode.LINED, 2); });
                after(4, this::topUp);
                after(4, () -> recycle(n));
                after(4, () -> ignite(n));
                for (int j = 0; j < 8; j++) {
                    int stroke = j;
                    after(j == 0 ? 4 : 60, () -> blow(stroke));
                }
                after(57, () -> progress(481, 958, 3));
                after(1, () -> progress(482, 960, 0));
                after(119, () -> { progress(601, 1079, 0); require(collect(WORK, false).isEmpty(), "No early withdrawal"); });
                after(1, this::ready);
                after(4, () -> collectBatch(n));
                foodBreak();
            }
            for (var side : SIDES) {
                after(4, () -> remove(side));
                after(4, () -> {
                    require(h.getBlockState(WORK.relative(side)).isAir() && !HearthRetort.lined(h.getLevel(), pos(WORK)), "Recover a wall");
                    exact(brick, 6 + ++removed); wear(stone, 13 + removed);
                    checkpoint("lining recovered " + removed, removed == 4);
                });
            }
            after(4, () -> {
                stand(STAND);
                slots("EMPTY", Mode.SINGLE, 0);
                exact(brick, 10); exact(Items.OAK_LOG, 65); exact(Items.CHARCOAL, 72);
                require(placed == 4 && removed == 4 && charged == 148 && batches == 9 && gasBurnt == 8 && topUps == 3,
                        "Recover all construction stock before the first copper firing");
                LOG.info("LINED_RECOVERY tick={} bricks={} hammer=17 wood={} charcoal={} topups={} grit=33 gas=10",
                        h.getTick(), count(brick), count(Items.OAK_LOG), count(Items.CHARCOAL), topUps);
            });
        }

        @Override void burn(int amount, String stage) {
            int before = count(Items.CHARCOAL);
            super.burn(amount, stage);
            stage(stage);
            switch (stage) {
                case "SMELT" -> copper += amount;
                case "TIN_FIRE" -> tinFuel += amount;
                case "ALLOY_FIRE" -> alloy += amount;
                case "REDUCE" -> reduced += amount;
                case "CARBURIZE" -> packed += amount;
                case "HEAT_STEEL" -> hot += amount;
                default -> throw new IllegalStateException("Unexpected paid heat " + stage);
            }
            require(player == worker && amount == (stage.equals("REDUCE") ? 3 : 1) && count(Items.CHARCOAL) == before - amount
                    && count(Items.CHARCOAL) == 72 - copper - tinFuel - alloy - reduced - packed - hot, "Paid metal heat " + stage);
            LOG.info("LINED_SPEND tick={} stage={} cost={} left={}", h.getTick(), stage, amount, count(Items.CHARCOAL));
        }
        @Override void verify() {
            require(player == worker && batches == 9 && copper == 8 && tinFuel == 1 && alloy == 1 && reduced == 57 && packed == 2 && hot == 2,
                    "The same survival player spent 71 retort charcoal on all six metal operations");
            exact(Items.CHARCOAL, 1); exact(Items.OAK_LOG, 65); exact(brick, 2);
            residues(9);
            LOG.info("LINED_FINAL tick={} wood={} logs_used={} charcoal={} grit=33 gas={} air_ug={} chemical_mJ={} useful_mJ={} rejected_mJ={} "
                    + "copper={} tin={} bronze={} iron={} carburize={} forge={}", h.getTick(), count(Items.OAK_LOG), charged,
                    count(Items.CHARCOAL), 18 - gasBurnt, retortAir().totalMicrograms(), chemical, useful, rejected,
                    copper, tinFuel, alloy, reduced, packed, hot);
            super.verify();
        }
    }
}
