package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LiningFiringGameTests {
    private static final BlockPos MACHINE = new BlockPos(4, 3, 4), TABLE = new BlockPos(7, 2, 4);
    private static final int COST = 3840;
    private static final ItemStack EMPTY = ItemStack.EMPTY;
    private static final String STATE = ComponentWorkstationBlockEntity.STATE_KEY;
    private LiningFiringGameTests() { }

    @GameTest(template = "empty", batch = "lining_firing_contract")
    public static void sameBricksAsCampfireAndNoSubstituteFeed(GameTestHelper h) {
        String[] previous = ("CARBON_PRESS CARBON_BAKE CATHODE_FORM DIAPHRAGM_PRESS DIAPHRAGM_FIRE DIAPHRAGM_FLOW "
                + "GAS_PATH_PRESS GAS_PATH_FIRE GAS_PATH_WATER VESSEL_PRESS VESSEL_FIRE VESSEL_WATER "
                + "COOLER_FORM COOLER_WATER QUARTZ_GLASS LINING_BLEND COPPER_CAST").split(" ");
        for (int i = 0; i < previous.length; i++) {
            h.assertTrue(Mode.valueOf(previous[i]).ordinal() == i, "Preserve old engineering program " + previous[i]);
        }
        h.assertTrue(Mode.COPPER_CAST.next() == Mode.LINING_FIRE && Mode.LINING_FIRE.ordinal() == previous.length
                && Mode.LINING_FIRE.ticks == 240 && Mode.LINING_FIRE.programCelsius == 1200
                && EngineeringComponentProcess.FE_PER_TICK * Mode.LINING_FIRE.ticks == COST, "New program is appended");
        var inv = new SimpleContainer(mix(1));
        var recipe = h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CAMPFIRE_COOKING, inv, h.getLevel()).orElseThrow();
        var fired = recipe.assemble(inv, h.getLevel().registryAccess());
        h.assertTrue(recipe.getId().equals(EngineeringComponentMaterials.id("fired_lining")) && recipe.getCookingTime() == 200
                && fired.is(ModContent.FIRED_LINING.get()) && fired.getCount() == 1 && !fired.hasTag(), "Keep early campfire route");
        var queued = mix(23);
        var plan = EngineeringComponentProcess.prepare(Mode.LINING_FIRE, queued, EMPTY, EMPTY, h.getLevel().registryAccess());
        var bill = EngineeringComponentProcess.read(mix(8));
        var goods = EngineeringComponentProcess.read(fired.copyWithCount(8));
        h.assertTrue(plan != null && plan.uses().size() == 1 && plan.uses().get(0).slot() == 0 && plan.uses().get(0).count() == 8
                && plan.uses().get(0).ledger().equals(bill) && plan.definition().input().equals(bill)
                && plan.products().size() == 1 && ItemStack.matches(plan.products().get(0), fired.copyWithCount(8))
                && plan.definition().outputs().equals(List.of(goods)) && queued.getCount() == 23
                && bill.totalMicrograms() == 5_016_000_000_000L && bill.elementalComposition().equals(goods.elementalComposition())
                && goods.amountsMicrograms().keySet().stream().allMatch(k -> k.identity().equals(MaterialCatalog.FIRED_LINING)),
                "Reserve exactly eight physical bricks and preserve all 5016 kg as the registered fired material");
        var changed = mix(8);
        changed.getOrCreateTag().putBoolean("Foreign", true);
        var binder = new ItemStack(EngineeringComponentContent.SUGAR_BINDER.get());
        var water = ImpurityMaterials.create(EngineeringComponentMaterials.water(18_000_000_000L));
        for (var invalid : List.of(mix(7), mix(65), changed, fired.copyWithCount(8), new ItemStack(Items.CLAY_BALL, 8),
                new ItemStack(Items.CHARCOAL), new ItemStack(EngineeringComponentContent.GREEN_DIAPHRAGM.get()))) {
            var before = TestStackData.save(invalid);
            h.assertTrue(EngineeringComponentProcess.prepare(Mode.LINING_FIRE, invalid, EMPTY, EMPTY, h.getLevel().registryAccess()) == null
                    && before.equals(TestStackData.save(invalid)), "No substitution, undersized or modified stack");
        }
        h.assertTrue(EngineeringComponentProcess.prepare(Mode.LINING_FIRE, queued, binder, EMPTY, h.getLevel().registryAccess()) == null
                && EngineeringComponentProcess.prepare(Mode.LINING_FIRE, queued, EMPTY, water, h.getLevel().registryAccess()) == null,
                "Dry brick firing must not accept wet ceramics or silently leave secondary inputs");
        var e = station(h);
        var before = e.saveWithFullMetadata();
        h.assertTrue(e.items().insertItem(0, mix(8), true).isEmpty() && !e.items().insertItem(0, changed, false).isEmpty()
                && !e.items().insertItem(0, new ItemStack(Items.CHARCOAL), false).isEmpty()
                && !e.items().insertItem(1, binder, false).isEmpty() && !e.items().insertItem(2, water, false).isEmpty()
                && !e.items().insertItem(3, fired, false).isEmpty() && e.energyStorage().receiveEnergy(512, true) == 512
                && before.equals(e.saveWithFullMetadata()), "Invalid and simulated operations cannot change the station");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lining_firing_paid")
    public static void aBlockedBatchWaitsForAllEightAndPaysOnce(GameTestHelper h) {
        var e = station(h);
        h.assertTrue(e.items().insertItem(0, mix(7), false).isEmpty(), "Accept pending hopper feed");
        fund(h, e, COST - 1);
        advance(h, e, 2);
        h.assertTrue(e.progress() == 0 && energy(e) == COST - 1 && e.items().getStackInSlot(0).getCount() == 7,
                "No heat before the eighth brick");
        h.assertTrue(e.items().insertItem(0, mix(1), false).isEmpty(), "Eighth brick arrives");
        var saved = e.saveWithFullMetadata();
        for (int i = 3; i < 7; i++) {
            var entry = TestStackData.save(new ItemStack(ModContent.FIRED_LINING.get(), 64));
            entry.putInt("Slot", i);
            saved.getCompound(STATE).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).add(entry);
        }
        e.loadCustomOnly(saved, h.getLevel().registryAccess());
        advance(h, e, 1);
        h.assertTrue(!e.quarantined() && e.result() == ProcessingBatch.TickResult.OUTPUT_BLOCKED && e.progress() == 0
                && energy(e) == COST - 1 && output(e) == 256, "Full outputs preserve all FE and ingredients");
        h.assertTrue(e.items().extractItem(3, 7, false).getCount() == 7, "Make seven spaces");
        advance(h, e, 1);
        h.assertTrue(e.result() == ProcessingBatch.TickResult.OUTPUT_BLOCKED && energy(e) == COST - 1 && output(e) == 249,
                "No partial firing with seven free spaces");
        h.assertTrue(e.items().extractItem(3, 1, false).getCount() == 1, "Clear the last required space");
        advance(h, e, 35);
        h.assertTrue(e.items().insertItem(0, mix(3), false).isEmpty() && !e.selectMode(Mode.CARBON_BAKE), "Top up the queue while hot");
        var stale = e.items();
        var oldPower = e.energyStorage();
        saved = e.saveWithFullMetadata();
        e.loadCustomOnly(saved, h.getLevel().registryAccess());
        e.processTick();
        h.assertTrue(!e.quarantined() && e.progress() == 35 && energy(e) == COST - 1 - 35 * 16
                && stale.extractItem(3, 1, false).isEmpty() && !stale.insertItem(0, mix(1), false).isEmpty()
                && oldPower.receiveEnergy(1, false) == 0, "Queued bricks survive reload while stale interfaces expire");
        advance(h, e, 206);
        h.assertTrue(e.progress() == 239 && energy(e) == 15 && output(e) == 248 && e.items().getStackInSlot(0).getCount() == 11,
                "One FE short never consumes the eight reserved bricks");
        fund(h, e, 1);
        advance(h, e, 1);
        h.assertTrue(e.progress() == 240 && output(e) == 248 && energy(e) == 0, "All work paid before atomic commit");
        e.loadCustomOnly(e.saveWithFullMetadata(), h.getLevel().registryAccess());
        e.processTick();
        h.assertTrue(e.progress() == 240 && output(e) == 248, "The same world tick cannot also commit");
        advance(h, e, 2);
        h.assertTrue(!e.quarantined() && output(e) == 256 && e.items().getStackInSlot(0).getCount() == 3 && energy(e) == 0,
                "Exactly one commit, eight additions, three unfired bricks left over");
        try (var users = new GameTestPlayers(h)) {
            var player = users.create();
            player.setPos(e.getBlockPos().getCenter().add(0, 0, 2));
            player.setShiftKeyDown(true);
            e.interact(player, EMPTY);
            h.assertTrue(player.getInventory().countItem(ModContent.LINING_MIX.get()) == 3
                    && player.getInventory().countItem(ModContent.FIRED_LINING.get()) == 256 && output(e) == 0
                    && e.items().getStackInSlot(0).isEmpty(), "A player can retrieve the short queue and every fired brick");
        }
        h.succeed();
    }


    @GameTest(template = "empty", batch = "lining_firing_recovery")
    public static void oneSavedBodyResumesItsPaidQueue(GameTestHelper h) {
        var e = station(h);
        e.items().insertItem(0, mix(10), false);
        fund(h, e, COST);
        advance(h, e, 41);
        var old = e.items();
        var oldPower = e.energyStorage();
        var area = new AABB(e.getBlockPos()).inflate(.9);
        h.getLevel().destroyBlock(e.getBlockPos(), true);
        e.recoverOnRemoval();
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        h.assertTrue(drops.size() == 1 && old.getStackInSlot(0).isEmpty() && oldPower.receiveEnergy(512, false) == 0,
                "Only a sealed workstation body drops, all old interfaces expire");
        var body = drops.get(0).getItem().copy();
        drops.get(0).discard();
        h.setBlock(MACHINE.below(), Blocks.STONE);
        try (var users = new GameTestPlayers(h)) {
            var player = users.create();
            var support = h.absolutePos(MACHINE.below());
            player.setPos(support.getCenter().add(0, 1, 2));
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
            var place = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit);
            h.assertTrue(((BlockItem) body.getItem()).place(place).consumesAction() && body.isEmpty(), "Place the original drop once");
        }
        ComponentWorkstationBlockEntity restored = TestStackData.getBlockEntity(h, MACHINE);
        restored.processTick();
        h.assertTrue(!restored.quarantined() && restored.mode() == Mode.LINING_FIRE && restored.progress() == 41
                && energy(restored) == COST - 41 * 16 && ItemStack.matches(restored.items().getStackInSlot(0), mix(10)),
                "All reserved bricks, queued bricks and prepaid ticks survived removal");
        advance(h, restored, 200);
        h.assertTrue(output(restored) == 8 && energy(restored) == 0 && ItemStack.matches(restored.items().getStackInSlot(0), mix(2)),
                "Only the remaining ticks are charged after placement");
        var saved = restored.saveWithFullMetadata();
        restored.loadCustomOnly(saved, h.getLevel().registryAccess());
        var preview = restored.items().extractItem(3, 64, true);
        h.assertTrue(!restored.quarantined() && preview.getCount() == 8 && preview.is(ModContent.FIRED_LINING.get())
                && saved.equals(restored.saveWithFullMetadata()) && ItemStack.matches(preview, restored.items().extractItem(3, 64, false))
                && output(restored) == 0, "Simulated collection leaves persisted bricks intact and actual collection happens once");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lining_firing_hoppers", timeoutTicks = 730)
    public static void twoBatchesThroughRealHoppersMakeFourLiningBlocks(GameTestHelper h) {
        h.setBlock(TABLE, Blocks.CRAFTING_TABLE);
        var e = station(h);
        var clay = new ItemStack(Items.CLAY_BALL, 8);
        var sand = new ItemStack(Items.SAND, 4);
        var source = MaterialProfiles.require(clay).times(8).plus(MaterialProfiles.require(sand).times(4));
        var hopper = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN);
        h.setBlock(MACHINE.above(), hopper);
        h.setBlock(MACHINE.below(), hopper);
        HopperBlockEntity intake = TestStackData.getBlockEntity(h, MACHINE.above());
        HopperBlockEntity collector = TestStackData.getBlockEntity(h, MACHINE.below());
        try (var users = new GameTestPlayers(h)) {
            var player = users.create();
            var table = open(h, player);
            for (int i = 0; i < 4; i++) {
                table.getSlot(1).set(clay.split(1));
                table.getSlot(2).set(clay.split(1));
                table.getSlot(3).set(sand.split(1));
                var bricks = take(h, player, table);
                h.assertTrue(ItemStack.matches(bricks, mix(4)), "Use the loaded clay and sand crafting recipe");
                intake.setItem(i, bricks);
            }
            player.closeContainer();
            h.assertTrue(clay.isEmpty() && sand.isEmpty() && player.getInventory().isEmpty(), "All raw feed accounted for");
        }
        fund(h, e, 2 * COST);
        h.runAfterDelay(145, () -> {
            h.assertTrue(intake.isEmpty() && collector.isEmpty() && ItemStack.matches(e.items().getStackInSlot(0), mix(16))
                    && e.progress() >= 75 && energy(e) == 2 * COST - e.progress() * 16 && output(e) == 0,
                    "Hopper top-ups during the first paid cycle cannot invalidate earlier work");
        });
        h.runAfterDelay(395, () -> {
            h.assertTrue(collector.getItem(0).is(ModContent.FIRED_LINING.get()) && collector.getItem(0).getCount() == 8
                    && e.items().getStackInSlot(0).getCount() == 8 && output(e) == 0 && e.progress() > 0
                    && energy(e) == COST - e.progress() * 16, "The lower hopper removed the first batch while the second fired");
        });
        h.runAfterDelay(670, () -> {
            h.assertTrue(!e.quarantined() && e.items().getStackInSlot(0).isEmpty() && e.progress() == 0 && energy(e) == 0
                    && output(e) == 0 && intake.isEmpty(), "All sixteen bricks processed with exactly 7680 FE");
            var bricks = collector.removeItem(0, 64);
            h.assertTrue(collector.isEmpty() && bricks.is(ModContent.FIRED_LINING.get()) && bricks.getCount() == 16 && !bricks.hasTag()
                    && EngineeringComponentProcess.read(bricks).elementalComposition().equals(source), "No uncollected material");
            try (var users = new GameTestPlayers(h)) {
                var player = users.create();
                var table = open(h, player);
                for (int i = 0; i < 4; i++) {
                    for (int cell : new int[] {1, 2, 4, 5}) table.getSlot(cell).set(bricks.split(1));
                    var block = take(h, player, table);
                    h.assertTrue(block.is(ModContent.KILN_BRICKS.get().asItem()) && block.getCount() == 1
                            && MaterialProfiles.require(block).times(4).equals(source), "Each 2x2 craft gives one calibrated lining block");
                    h.assertTrue(player.addItem(block), "Collect the actual crafting result");
                }
                player.closeContainer();
                h.assertTrue(bricks.isEmpty() && player.getInventory().countItem(ModContent.KILN_BRICKS.get().asItem()) == 4
                        && player.getInventory().countItem(ModContent.FIRED_LINING.get()) == 0, "Four measured lining blocks, no duplicate output");
            }
            h.succeed();
        });
    }

    private static CraftingMenu open(GameTestHelper h, ServerPlayer player) {
        var pos = h.absolutePos(TABLE);
        player.setPos(pos.getCenter().add(0, 0, 2));
        var hit = new BlockHitResult(pos.getCenter(), Direction.SOUTH, pos, false);
        h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit).consumesAction()
                && player.containerMenu instanceof CraftingMenu && player.containerMenu.stillValid(player), "Open the physical crafting table");
        return (CraftingMenu) player.containerMenu;
    }

    private static ItemStack take(GameTestHelper h, ServerPlayer player, CraftingMenu table) {
        h.assertTrue(table.getCarried().isEmpty() && table.getSlot(0).hasItem(), "Real recipe selected");
        table.clicked(0, 0, ClickType.PICKUP, player);
        var result = table.getCarried();
        table.setCarried(EMPTY);
        for (int i = 0; i < 10; i++) h.assertTrue(!table.getSlot(i).hasItem(), "Consume all ingredients once, slot " + i);
        return result;
    }

    private static ComponentWorkstationBlockEntity station(GameTestHelper h) {
        h.setBlock(MACHINE, EngineeringComponentContent.COMPONENT_WORKSTATION.get());
        ComponentWorkstationBlockEntity e = TestStackData.getBlockEntity(h, MACHINE);
        h.assertTrue(e.selectMode(Mode.LINING_FIRE), "Select the dry firing program while empty");
        return e;
    }

    private static ItemStack mix(int n) { return new ItemStack(ModContent.LINING_MIX.get(), n); }
    private static int energy(ComponentWorkstationBlockEntity e) { return e.energyStorage().getEnergyStored(); }
    private static int output(ComponentWorkstationBlockEntity e) {
        int count = 0;
        for (int slot = 3; slot < 7; slot++) {
            var s = e.items().getStackInSlot(slot);
            if (!s.isEmpty() && (!s.is(ModContent.FIRED_LINING.get()) || s.hasTag())) throw new IllegalStateException("Unexpected output " + s);
            count += s.getCount();
        }
        return count;
    }
    private static void fund(GameTestHelper h, ComponentWorkstationBlockEntity e, int fe) {
        while (fe > 0) {
            int dose = Math.min(512, fe);
            h.assertTrue(e.energyStorage().receiveEnergy(dose, false) == dose, "Accept the exact measured FE dose");
            fe -= dose;
        }
    }
    private static void advance(GameTestHelper h, ComponentWorkstationBlockEntity e, int ticks) {
        for (int i = 0; i < ticks; i++) {
            WetElectrolysisSurvivalGameTests.advance(h);
            e.processTick();
        }
    }
}
