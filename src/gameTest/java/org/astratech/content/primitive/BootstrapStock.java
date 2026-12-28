package org.astratech.content.primitive;

import com.mojang.logging.LogUtils;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.slf4j.Logger;

/** One survival inventory and an off-player store of actual, unedited stacks, including all waste.
 * The store models storage and transport only. No stacks are reconstructed at phase boundaries.
 */
class BootstrapStock {
    static final Logger LOG = LogUtils.getLogger();
    static final int TIMEOUT = 75_000;
    static final BlockPos STAND = new BlockPos(3, 2, 4), FIRE = STAND.north(), WORK = FIRE.above();
    static final BlockPos TABLE = FIRE.east(), ROCK = STAND.east(), SOURCE = ROCK.south();
    static final BlockPos PRESS = FIRE.west(), ENGINE = PRESS.north(), PURIFIER = PRESS.south(), SPRING = PURIFIER.west();
    static final int PROVISIONS = 6;
    private record Step(int delay, Runnable action) { }
    private record Installed(Item item, MaterialComposition bill) { }
    final GameTestHelper h;
    final GameTestPlayers players;
    final ServerPlayer player;
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private final List<ItemStack> store = new ArrayList<>();
    private final Map<BlockPos, Installed> installed = new LinkedHashMap<>();
    private final Map<Item, MaterialComposition> vanillaBills = new HashMap<>();
    private final Map<Item, Integer> sources = new LinkedHashMap<>();
    private MaterialComposition inputs = MaterialComposition.ZERO;
    private MaterialLedger imported = MaterialLedger.EMPTY;
    private long due, lastTick;
    private boolean closed;
    private boolean spawning;
    private String operation = "setup";
    private int meals;

    BootstrapStock(GameTestHelper h, GameTestPlayers players) {
        this.h = h;
        this.players = players;
        player = players.create();
    }

    // Keep only one callback in GameTestInfo. onEachTick would allocate an entry for every future tick.
    final void after(int ticks, Runnable action) {
        if (ticks < 1) throw new IllegalArgumentException("Non-positive delay");
        steps.addLast(new Step(ticks, action));
    }

    int timeLimit() { return TIMEOUT; }
    String templateName() { return "empty"; }

    final void start() {
        require(PrimitiveStartConfig.serverActive() && PrimitiveStartConfig.enabled(), "Requires enabled primitive start");
        require(player.getInventory().isEmpty(), "Expected a new survival inventory");
        // The structure block is at relative zero. The first work area uses 7 x 5 x 7 blocks at y=1 through y=5.
        for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        h.setBlock(WORK.above(2), Blocks.STONE); // Keep an air vent below the rain roof, inside the template.
        h.setBlock(ROCK, Blocks.STONE);
        h.setBlock(SPRING, org.astratech.content.waterpurification.WaterPurificationContent.MINERAL_SPRING.get());
        // The dedicated single-test world measures processing, not combat or mob drops.
        var rule = h.getLevel().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        spawning = rule.get();
        rule.set(false, h.getLevel().getServer());
        stand(STAND);
        lastTick = h.getTick();
        due = lastTick + steps.getFirst().delay();
        LOG.info("BOOTSTRAP begin steps={} initialSlots=0 appleReserve={} template={}", steps.size(), PROVISIONS, templateName());
        // The only provision from outside the plot. Food is tracked in pieces separately from process matter.
        keep(new ItemStack(Items.APPLE, PROVISIONS));
        h.startSequence().thenIdle(1).thenExecuteFor(timeLimit() - 1, this::tick);
    }

    private void releasePlayer() {
        h.getLevel().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(spawning, h.getLevel().getServer());
        players.close();
    }

    private void tick() {
        if (closed) return;
        try {
            require(h.getTick() == lastTick + 1 && h.getTick() < timeLimit() - 1, "Unexpected clock gap or timeout");
            lastTick = h.getTick();
            // Embedded connections have no network tick. Drive the actual player's item-use, food and cooldown tick.
            player.doTick();
            require(player.isAlive() && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                    && player.getFoodData().getFoodLevel() > 0, "Player lost survival status or ran out of food");
            if (lastTick == due) {
                steps.removeFirst().action().run();
                if (closed) return;
                require(!steps.isEmpty(), "No final accounting step");
                due = lastTick + steps.getFirst().delay();
            }
        } catch (RuntimeException | Error failure) {
            closed = true;
            LOG.error("BOOTSTRAP failure tick={} phase={}", h.getTick(), operation, failure);
            try { releasePlayer(); } catch (RuntimeException | Error closeFailure) { failure.addSuppressed(closeFailure); }
            h.fail("Bootstrap " + operation + " at tick " + h.getTick() + ": " + failure);
        }
    }

    final void phase(String name) { operation = name; }
    final void require(boolean ok, String message) { h.assertTrue(ok, message); }
    final BlockPos pos(BlockPos local) { return h.absolutePos(local); }
    final void stand(BlockPos local) {
        var feet = pos(local);
        player.teleportTo(h.getLevel(), feet.getX() + .5, feet.getY(), feet.getZ() + .5, 180, 0);
        player.setOnGround(true);
    }

    final void lookAtFire() {
        stand(STAND);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(pos(FIRE)).add(0, -.2, 0));
    }

    final void foodBreak() {
        after(2, () -> {
            if (player.getFoodData().getFoodLevel() > 16 || meals == PROVISIONS) return;
            int before = player.getFoodData().getFoodLevel();
            hold(take(Items.APPLE));
            require(player.gameMode.useItem(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND).consumesAction()
                    && player.isUsingItem(), "Start eating one actual apple");
            meals++;
            steps.addFirst(new Step(34, () -> require(!player.isUsingItem() && player.getFoodData().getFoodLevel() == before + 4,
                    "Actual apple restored four food points")));
        });
        after(36, () -> {
            require(!player.isUsingItem() && player.getInventory().isEmpty(), "No unpaid or partial meal");
            exact(Items.APPLE, PROVISIONS - meals);
        });
    }

    final int count(Item item) { return store.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum(); }
    final void exact(Item item, int n) {
        int have = count(item);
        require(have == n, "Expected " + n + " of " + item + ", have " + have);
    }
    final void wear(Item item, int... wanted) {
        var found = store.stream().filter(s -> s.is(item)).map(ItemStack::getDamageValue).sorted().toList();
        require(found.equals(java.util.Arrays.stream(wanted).sorted().boxed().toList()), "Durability used on " + item + " = " + found);
    }
    final void keep(ItemStack stack) {
        require(!stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize(), "Expected an intact stack");
        if (stack.isStackable()) for (var previous : store) {
            if (!ItemStack.isSameItemSameTags(previous, stack)) continue;
            int n = Math.min(stack.getCount(), previous.getMaxStackSize() - previous.getCount());
            if (n > 0) { previous.grow(n); stack.shrink(n); }
            if (stack.isEmpty()) return;
        }
        store.add(stack);
    }
    final ItemStack take(Item item) { return take(item, 1); }
    final ItemStack take(Item item, int n) { return take(s -> s.is(item), n, item.toString()); }
    final ItemStack take(Predicate<ItemStack> filter, int n, String name) {
        ItemStack selected = ItemStack.EMPTY;
        for (var it = store.iterator(); it.hasNext();) {
            var source = it.next();
            if (!filter.test(source) || !selected.isEmpty() && !ItemStack.isSameItemSameTags(source, selected)) continue;
            int units = Math.min(n - selected.getCount(), source.getCount());
            if (selected.isEmpty()) selected = source.split(units);
            else { source.shrink(units); selected.grow(units); }
            if (source.isEmpty()) it.remove();
            if (selected.getCount() == n) return selected;
        }
        throw new IllegalStateException("Short of " + name + ", requested " + n + ", found " + selected.getCount());
    }
    final ItemStack sand() {
        var smallest = store.stream().filter(HearthMaterials::sand).min(Comparator.comparingLong(
                s -> ImpurityMaterials.requireContents(s).totalMicrograms())).orElseThrow();
        return take(s -> s == smallest, 1, "reusable mixed sand");
    }
    final MaterialLedger lots(Predicate<ItemStack> filter) {
        var result = MaterialLedger.EMPTY;
        for (var s : store) if (filter.test(s)) result = result.plus(ImpurityMaterials.requireContents(s).times(s.getCount()));
        return result;
    }
    final void hold(ItemStack stack) {
        require(player.getMainHandItem().isEmpty(), "Overwrite of held stock");
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
    }
    final List<ItemStack> unload() {
        var result = new ArrayList<ItemStack>();
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).isEmpty()) continue;
            var stack = inv.removeItemNoUpdate(i);
            result.add(stack.copy()); // Observation only. Only the inventory stack can fund the next operation.
            keep(stack);
        }
        require(inv.isEmpty(), "All hand and inventory slots must be empty between operations");
        return result;
    }
    BlockHitResult target(BlockPos at) {
        var location = pos(at);
        return new BlockHitResult(Vec3.atCenterOf(location), Direction.UP, location, false);
    }
    final void click(BlockPos at) {
        var location = pos(at);
        var hit = target(at);
        if (player.distanceToSqr(location.getCenter()) > 4.5 * 4.5)
            h.fail("Out of reach at " + at + " from " + player.position() + " health=" + player.getHealth());
        var action = player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        require(action.consumesAction(), "Use " + at + " result=" + action + " item=" + player.getMainHandItem());
    }
    final List<ItemStack> collect(BlockPos at, boolean sneak) {
        require(player.getInventory().isEmpty(), "Collection with occupied inventory");
        player.setShiftKeyDown(sneak);
        try { click(at); } finally { player.setShiftKeyDown(false); }
        return unload();
    }
    final void spend(BlockPos at, ItemStack stack) {
        var item = stack.getItem();
        hold(stack);
        click(at);
        require(stack.isEmpty() && player.getInventory().isEmpty(), "Unpaid input " + item + " at " + at);
    }
    final void tool(BlockPos at, Item item, int wear) {
        var stack = take(item);
        int before = stack.getDamageValue();
        hold(stack);
        click(at);
        var input = player.getMainHandItem();
        require(input.is(item) && input.getCount() == 1 && input.getDamageValue() == before + wear, "Wear for " + item);
        require(unload().size() == 1, "No unexpected product during tool use");
    }
    final MaterialComposition mass(ItemStack stack) {
        var bill = vanillaBills.get(stack.getItem());
        return (bill != null ? bill : MaterialProfiles.require(stack)).times(stack.getCount());
    }
    final void credit(ItemStack actual) {
        inputs = inputs.plus(mass(actual));
        sources.merge(actual.getItem(), actual.getCount(), Integer::sum);
    }
    final void sourceCount(Item item, int count) {
        require(sources.getOrDefault(item, 0) == count, "Source " + item + " = " + sources.get(item) + ", expected " + count);
    }
    final void atmosphere(MaterialLedger air) { imported = imported.plus(air); }
    final void spring(MaterialLedger water) { inputs = inputs.plus(water.elementalComposition()); }
    // A plain furnace consumes the measured fuel, with no material flue slot. Never re-credit its bill.
    private MaterialComposition furnaceExport = MaterialComposition.ZERO;
    final void accountFurnaceFuel(ItemStack consumed) {
        require(furnaceExport.equals(MaterialComposition.ZERO) && consumed.is(Items.OAK_PLANKS)
                && consumed.getCount() == 2 && !consumed.hasTag(), "Expected the first two unmodified furnace planks");
        furnaceExport = mass(consumed);
    }
    final void accountOpticalFurnaceFuel(ItemStack consumed) {
        require(furnaceExport.equals(MaterialComposition.ZERO) && consumed.is(Items.OAK_PLANKS)
                && consumed.getCount() == 4 && !consumed.hasTag(), "Exactly four new furnace planks");
        furnaceExport = mass(consumed);
    }
    final void bottles() {
        craft(true, Items.GLASS_BOTTLE, 3, Items.GLASS, null, Items.GLASS, null, Items.GLASS);
    }
    // Vanilla hydration changes the actual block. Charge only the incoming water and keep the installed dirt bill.
    final void wetDirt(BlockPos at, MaterialLedger liquid) {
        var dirt = installed.get(at);
        require(dirt != null && dirt.item() == Items.DIRT && h.getBlockState(at).is(Blocks.MUD)
                && liquid.equals(org.astratech.content.geology.ores.MineralDeposits.amount("water", 306_000_000_000L)),
                "Expected a paid dirt block and one calibrated hydration");
        var water = liquid.elementalComposition();
        installed.put(at, new Installed(Items.MUD, dirt.bill().plus(water)));
        inputs = inputs.plus(water);
    }
    final void checkpoint(String label, boolean log) {
        require(player.getInventory().isEmpty() && !player.isUsingItem() && player.containerMenu == player.inventoryMenu
                && player.containerMenu.getCarried().isEmpty(), "Material still on the player or cursor at " + label);
        var out = furnaceExport;
        int packets = 0;
        for (var stack : store) {
            if (stack.is(Items.APPLE)) continue;
            if (ImpurityMaterials.isImpurity(stack.getItem())) {
                require(ImpurityMaterials.requireContents(stack).totalMicrograms() > 0, "Missing lot in storage");
                packets += stack.getCount();
            }
            out = out.plus(mass(stack));
        }
        for (var entry : installed.entrySet()) {
            var body = entry.getValue();
            require(h.getBlockState(entry.getKey()).getBlock().asItem() == body.item(), "Missing installed " + body.item());
            out = out.plus(body.bill());
        }
        var in = inputs.plus(imported.elementalComposition());
        if (!in.equals(out)) throw new IllegalStateException(label + " elemental imbalance in=" + in + " out=" + out);
        if (log) LOG.info("BOOTSTRAP tick={} phase={} accounted_ug={} imported_ug={} packets={} slots={} meals={} food={}",
                h.getTick(), label, out.totalMicrograms(), imported.totalMicrograms(), packets, store.size(), meals,
                player.getFoodData().getFoodLevel());
    }
    final void finish(MaterialLedger expectedImports) {
        require(steps.isEmpty() && imported.equals(expectedImports), "Unfinished route or unexpected air inputs");
        checkpoint("finished", true);
        require(h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos(BlockPos.ZERO.above()), pos(new BlockPos(7, 6, 7)))).isEmpty(),
                "Loose harvest or lost by-product");
        exact(Items.APPLE, PROVISIONS - meals);
        LOG.info("BOOTSTRAP sources={} installed={} elements_ug={}", sources, installed.values().stream().map(Installed::item).toList(),
                inputs.plus(imported.elementalComposition()).elements());
        var stock = new LinkedHashMap<Item, Integer>();
        var damage = new ArrayList<String>();
        var lotTotals = new java.util.TreeMap<String, Long>();
        for (var stack : store) {
            stock.merge(stack.getItem(), stack.getCount(), Integer::sum);
            if (stack.isDamageableItem()) damage.add(stack.getItem() + "=" + stack.getDamageValue() + "/" + stack.getMaxDamage());
            if (ImpurityMaterials.isImpurity(stack.getItem())) ImpurityMaterials.requireContents(stack).times(stack.getCount())
                    .amountsMicrograms().forEach((lot, ug) -> lotTotals.merge(lot.stableKey(), ug, Math::addExact));
        }
        LOG.info("BOOTSTRAP retained={} wear={} apples_eaten={}", stock, damage, meals);
        lotTotals.forEach((id, ug) -> LOG.info("BOOTSTRAP retained_lot={} ug={}", id, ug));
        org.astratech.gametest.StockroomProof.verify(h, player, store);
        checkpoint("stockroom restored", false);
        require(h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos(BlockPos.ZERO.above()), pos(new BlockPos(7, 6, 7)))).isEmpty(),
                "Packing or unpacking dropped inventory");
        closed = true;
        releasePlayer();
        h.succeed();
    }

    final void hand(Item item, int count, Item... grid) { craft(false, item, count, grid); }
    final void table(Item item, Item... grid) { craft(true, item, 1, grid); }
    private void craft(boolean workbench, Item item, int count, Item... grid) {
        require(player.getInventory().isEmpty() && player.containerMenu == player.inventoryMenu, "Work area busy");
        if (workbench) {
            click(TABLE);
            require(player.containerMenu instanceof CraftingMenu && player.containerMenu.stillValid(player), "Open built workbench");
        }
        var menu = player.containerMenu;
        int cells = workbench ? 9 : 4;
        require(grid.length <= cells && menu.getCarried().isEmpty(), "Invalid recipe layout");
        var bill = MaterialComposition.ZERO;
        for (int i = 0; i < cells; i++) {
            require(!menu.getSlot(i + 1).hasItem(), "Occupied ingredient cell");
            if (i >= grid.length || grid[i] == null) continue;
            var source = take(grid[i]);
            if (item == Items.GLASS_BOTTLE) {
                require(workbench && count == 3 && source.is(Items.GLASS), "Exactly three paid glass blocks");
                vanillaBills.putIfAbsent(item, mass(source)); // Three glass blocks make three reusable bottles.
            }
            bill = bill.plus(mass(source));
            menu.getSlot(i + 1).set(source);
        }
        menu.clicked(0, 0, ClickType.PICKUP, player);
        var result = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        require(result.is(item) && result.getCount() == count, "Actual recipe for " + item + " returned " + result);
        for (int i = 1; i <= cells; i++) require(!menu.getSlot(i).hasItem(), "Unspent ingredient " + i);
        // Neither vanilla fixture participates in refining. Keep its actual ingredient bill for this proof only.
        if (item == Items.CRAFTING_TABLE || item == Items.LEVER) vanillaBills.putIfAbsent(item, bill);
        require(mass(result).equals(bill), "Wrong crafting mass for " + item);
        if (workbench) player.closeContainer();
        require(player.getInventory().isEmpty(), "Unexpected container remainder for " + item);
        keep(result);
    }
    final void place(BlockPos site, Item item) {
        player.setYRot(180);
        player.setYHeadRot(180);
        player.setXRot(0);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(pos(site)), Direction.UP, pos(site.below()), false);
        place(site, item, hit, site.equals(WORK));
    }
    final void place(BlockPos site, Item item, BlockHitResult hit, boolean sneaking) {
        require(hit.getBlockPos().relative(hit.getDirection()).equals(pos(site)), "No supporting face at " + site);
        require(!installed.containsKey(site) && h.getBlockState(site).isAir(), "Occupied placement at " + site);
        var actual = take(item);
        var bill = mass(actual);
        hold(actual);
        player.setShiftKeyDown(sneaking);
        try {
            require(player.gameMode.useItemOn(player, h.getLevel(), actual, InteractionHand.MAIN_HAND, hit).consumesAction()
                    && actual.isEmpty() && player.getInventory().isEmpty()
                    && h.getBlockState(site).is(((BlockItem) item).getBlock()), "Survival placement of " + item + " at " + site);
        } finally { player.setShiftKeyDown(false); }
        installed.put(site, new Installed(item, bill));
    }

    final void mine(Block source, Item tool, Item product, int count) {
        after(2, () -> {
            require(h.getBlockState(SOURCE).isAir(), "Remove previous natural source before supplying another");
            h.setBlock(SOURCE, source);
            dig(SOURCE, tool, product, count, true);
        });
    }
    final void dismantle(BlockPos at, Item tool, Item product) {
        after(2, () -> dig(at, tool, product, 1, false));
    }
    final void dig(BlockPos at, Item tool, Item product, int count, boolean raw) {
        if (tool != null) hold(take(tool));
        var old = player.getMainHandItem().getDamageValue();
        var state = h.getBlockState(at);
        var speed = state.getDestroyProgress(player, h.getLevel(), pos(at));
        require(speed > 0 && player.hasCorrectToolForDrops(state), "Cannot harvest " + state + " with " + tool);
        int duration = Math.max(1, (int) Math.ceil(1.0 / speed));
        // Wait the full in-world break time. Only destroyBlock is used to commit damage and actual survival loot.
        steps.addFirst(new Step(duration, () -> {
            require(h.getBlockState(at).equals(state) && player.gameMode.destroyBlock(pos(at)) && h.getBlockState(at).isAir(),
                    "Break " + state + " after " + duration + " ticks");
            if (tool != null) require(player.getMainHandItem().is(tool) && player.getMainHandItem().getDamageValue() == old + 1,
                    "Real mining wear for " + tool);
            // The live world ticks each loose stack through its normal pickup delay.
            steps.addFirst(new Step(12, () -> {
                pickup(at, product, count, 2.0);
                var stacks = unload();
                var result = stacks.stream().filter(s -> s.is(product)).findFirst().orElseThrow();
                require(stacks.size() == (tool == null ? 1 : 2) && result.getCount() == count, "Unexpected mining drops");
                if (raw) credit(result);
                else {
                    var body = installed.remove(at);
                    require(body != null && body.item() == product && body.bill().equals(mass(result)), "Harvest installed body once");
                }
            }));
        }));
    }
    final void pickup(BlockPos at, Item item, int expected, double radius) {
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos(at)).inflate(radius), e -> e.getItem().is(item));
        int all = drops.stream().mapToInt(e -> e.getItem().getCount()).sum() + player.getInventory().countItem(item);
        require(all == expected, "Expected " + expected + " of " + item + " including nearby drops, got " + all);
        for (var drop : drops) {
            require(!drop.hasPickUpDelay(), "Pickup delay has not elapsed for " + item);
            drop.playerTouch(player);
            require(drop.isRemoved(), "Unclaimed " + item);
        }
        require(player.getInventory().countItem(item) == expected, "Failed to pick up " + item);
    }
}
