package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class BloomeryRouteGameTests {
    private static final BlockPos SITE = new BlockPos(3, 3, 3);

    @GameTest(template = "empty", batch = "first_iron_route")
    public static void assembleShaftFromPotteryAndStoneWithoutMetal(GameTestHelper h) {
        h.setBlock(SITE, Blocks.CRAFTING_TABLE);
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var table = new CraftingMenu(70, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(SITE)));
            player.containerMenu = table;
            var pot = new ItemStack(PrimitiveStartContent.CLAY_RETORT.get());
            var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
            var stone = new ItemStack(PrimitiveStartContent.STONE_FLAKES.get());
            for (int i : List.of(1, 3)) table.getSlot(i).set(pot.copy());
            for (int i : List.of(7, 8, 9)) table.getSlot(i).set(stone.copy());
            var modified = tube.copy();
            modified.getOrCreateTag().putBoolean("edited", true);
            table.getSlot(5).set(modified);
            h.assertTrue(table.getSlot(0).getItem().isEmpty(), "Reject a modified nozzle");
            table.getSlot(5).set(tube.copy());
            table.clicked(0, 0, ClickType.PICKUP, player);
            var output = table.getCarried();
            boolean enabled = PrimitiveStartConfig.enabled();
            if (enabled) {
                var bill = MaterialProfiles.require(pot).times(2).plus(MaterialProfiles.require(tube)).plus(MaterialProfiles.require(stone).times(3));
                h.assertTrue(output.is(PrimitiveStartContent.BLOOMERY_ITEM.get()) && output.getCount() == 1
                        && MaterialProfiles.require(output).equals(bill) && !MaterialProfiles.isRefiningAllowed(output), "Exact pottery and anvil bill");
            } else h.assertTrue(output.isEmpty(), "Disabled opening cannot craft a new shaft");
            for (int i : List.of(1, 3, 5, 7, 8, 9)) h.assertTrue(table.getSlot(i).getItem().isEmpty() == enabled, "Consumption follows rule");
            table.setCarried(ItemStack.EMPTY);
            player.closeContainer();
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 1500, batch = "first_iron_route")
    public static void mineHematiteForgeIronCarburizeAndBuildSteelStructureOrDisabled(GameTestHelper h) {
        h.setBlock(SITE.below(2), Blocks.STONE);
        h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE, PrimitiveStartContent.BLOOMERY.get());
        var pos = h.absolutePos(SITE);
        var furnace = (BloomeryEntity) h.getLevel().getBlockEntity(pos);
        var group = new GameTestPlayers(h);
        var player = group.create();
        var inv = player.getInventory();
        player.teleportTo(h.getLevel(), pos.getX() + .5, pos.getY(), pos.getZ() + 2.5, 180, 25);
        if (!PrimitiveStartConfig.enabled()) {
            try (group) {
                for (var item : List.of(SteelContent.HEMATITE_ORE_ITEM.get(), Items.IRON_INGOT, SteelContent.STEEL_INGOT.get())) {
                    var feed = new ItemStack(item);
                    player.setItemInHand(InteractionHand.MAIN_HAND, feed);
                    h.assertTrue(!furnace.interact(player) && feed.getCount() == 1, "Disabled furnace retains each feed");
                }
                var saved = furnace.saveWithoutMetadata();
                saved.putString("Stage", "PACKED");
                var slots = NonNullList.withSize(8, ItemStack.EMPTY);
                slots.set(0, new ItemStack(Items.IRON_INGOT));
                slots.set(7, new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()));
                ContainerHelper.saveAllItems(saved, slots);
                furnace.load(saved);
                var fuel = new ItemStack(Items.CHARCOAL);
                player.setItemInHand(InteractionHand.MAIN_HAND, fuel);
                furnace.interact(player);
                h.assertTrue(fuel.getCount() == 1, "An old packed charge cannot take new fuel while disabled");
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                furnace.interact(player);
                h.assertTrue(inv.countItem(Items.IRON_INGOT) == 1 && inv.countItem(PrimitiveStartContent.CLAY_RETORT.get()) == 1
                        && furnace.drain().isEmpty(), "Disabling the start rules permits recovery of both the iron and the pot");
            }
            h.succeed();
            return;
        }

        class Route {
            final ItemStack pick = new ItemStack(PrimitiveStartContent.BRONZE_PICK.get());
            final ItemStack stone = new ItemStack(PrimitiveStartContent.STONE_HAMMER.get());
            final ItemStack tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
            final ItemStack fuel = new ItemStack(Items.CHARCOAL, 6);
            ItemStack hammer;

            void at(int time, Runnable action) {
                h.runAfterDelay(time, () -> {
                    try { action.run(); }
                    catch (Error | RuntimeException failure) { group.close(); throw failure; }
                });
            }

            void check(String stage) {
                var tag = furnace.saveWithoutMetadata();
                h.assertTrue(tag.getString("Stage").equals(stage), "Expected " + stage + " got " + tag.getString("Stage")
                        + " progress " + tag.getInt("Progress") + " draft " + tag.getInt("Draft") + " blows " + tag.getInt("Blows"));
            }

            void use(ItemStack stack) {
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), stack, InteractionHand.MAIN_HAND, hit).consumesAction(),
                        "Survival player interacts with the placed bloomery");
            }

            void recover(Item item) {
                check("DONE");
                use(ItemStack.EMPTY);
                check("EMPTY");
                h.assertTrue(inv.countItem(item) == 1, "Expected one recovered " + item);
                if (!player.getMainHandItem().isEmpty()) {
                    int free = inv.getFreeSlot();
                    h.assertTrue(free >= 0, "Need a free slot for recovered material");
                    inv.setItem(free, inv.removeItemNoUpdate(inv.selected));
                }
            }

            ItemStack take(Item item) {
                int slot = inv.findSlotMatchingItem(new ItemStack(item));
                h.assertTrue(slot >= 0, "Missing recovered " + item);
                return inv.removeItemNoUpdate(slot);
            }

            void blow(int start, int count) {
                for (int i = 0; i < count; i++) at(start + i * 66, () -> use(tube));
            }

            void mineAndLoad() {
                player.setItemInHand(InteractionHand.MAIN_HAND, pick);
                var mine = SITE.west();
                h.setBlock(mine, SteelContent.HEMATITE_ORE.get());
                h.assertTrue(player.gameMode.destroyBlock(h.absolutePos(mine)) && pick.getDamageValue() == 1, "Bronze pick mines hematite");
                var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(mine)),
                        e -> e.getItem().is(SteelContent.HEMATITE_ORE_ITEM.get()));
                h.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1, "One real hematite drop");
                var ore = drops.get(0).getItem().copy();
                drops.get(0).discard();
                use(ore);
                check("ORE");
                h.assertTrue(ore.isEmpty(), "Load the actual mined ore");
            }

            void craftHammer() {
                var menu = player.inventoryMenu;
                menu.getSlot(1).set(take(Items.IRON_INGOT));
                menu.getSlot(2).set(new ItemStack(PrimitiveStartContent.PLANT_CORD.get()));
                menu.getSlot(4).set(new ItemStack(Items.STICK));
                menu.clicked(0, 0, ClickType.PICKUP, player);
                hammer = menu.getCarried();
                menu.setCarried(ItemStack.EMPTY);
                h.assertTrue(hammer.is(PrimitiveStartContent.FORGE_HAMMER.get()) && hammer.getCount() == 1
                        && !hammer.isDamaged() && inv.countItem(Items.IRON_INGOT) == 0, "First iron ingot makes a working forge hammer");
                for (int slot : List.of(1, 2, 4)) h.assertTrue(menu.getSlot(slot).getItem().isEmpty(), "Consume hammer ingredient " + slot);
            }

            void assemble() {
                var frame = take(SteelForgingContent.FORGED_STEEL_FRAME.get());
                h.assertTrue(SteelForgingProcess.isProduct(frame), "Hand-forged frame keeps the industrial steel lot");
                var table = SITE.east();
                h.setBlock(table, Blocks.CRAFTING_TABLE);
                var menu = new CraftingMenu(71, inv, ContainerLevelAccess.create(h.getLevel(), h.absolutePos(table)));
                player.containerMenu = menu;
                // Seven other frames stand in for repeated heats. The final slot uses this player's actual frame.
                for (int slot : List.of(1, 2, 3, 4, 6, 7, 8)) menu.getSlot(slot).set(new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get()));
                h.assertTrue(menu.getSlot(0).getItem().isEmpty(), "Seven frames are insufficient");
                var bill = MaterialProfiles.require(frame).times(8);
                menu.getSlot(9).set(frame);
                menu.clicked(0, 0, ClickType.PICKUP, player);
                var block = menu.getCarried();
                h.assertTrue(block.is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get().asItem()) && block.getCount() == 1
                        && MaterialProfiles.require(block).equals(bill) && !MaterialProfiles.isRefiningAllowed(block),
                        "Eight forged frames make one structural block with the full mass of eight calibrated steel frames");
                for (int slot = 1; slot <= 9; slot++) h.assertTrue(menu.getSlot(slot).getItem().isEmpty(), "Consume frame slot " + slot);
                menu.setCarried(ItemStack.EMPTY);
                player.closeContainer();
            }
        }

        var r = new Route();
        r.at(1, r::mineAndLoad);
        r.at(3, () -> { r.use(r.pick); r.check("BROKEN"); });
        r.at(5, () -> { r.use(ItemStack.EMPTY); r.check("SORTED"); });
        r.at(7, () -> {
            r.use(r.fuel); r.check("REDUCE");
            h.assertTrue(r.fuel.getCount() == 3, "One reduction heat costs three charcoal");
        });
        r.blow(12, 8);
        r.at(110, () -> { furnace.load(furnace.saveWithoutMetadata()); r.check("REDUCE"); });
        r.at(541, () -> r.check("HOT"));
        for (int i = 0; i < 6; i++) r.at(542 + 6 * i, () -> r.use(r.stone));
        r.at(576, () -> {
            r.recover(Items.IRON_INGOT);
            h.assertTrue(r.stone.getDamageValue() == 6, "Six stone hammer blows consolidate the bloom");
        });
        r.at(580, r::craftHammer);
        // The second ingot must come from the actual slag-free heel of the mined ore.
        r.at(582, () -> {
            int found = -1;
            for (int i = 0; i < inv.getContainerSize(); i++) if (BloomeryProcess.sponge(inv.getItem(i))) { found = i; break; }
            h.assertTrue(found >= 0, "Recover the actual sponge heel from the first heat");
            r.use(inv.removeItemNoUpdate(found)); r.check("SPONGE");
        });
        r.at(584, () -> { r.use(r.fuel); r.check("HEAT_SPONGE"); h.assertTrue(r.fuel.getCount() == 2, "Pay one more charcoal"); });
        r.blow(588, 2);
        for (int i = 0; i < 6; i++) r.at(720 + 6 * i, () -> r.use(r.stone));
        r.at(754, () -> { r.recover(Items.IRON_INGOT); h.assertTrue(r.stone.getDamageValue() == 12, "Consolidate the second ingot"); });
        r.at(763, () -> { r.use(r.take(Items.IRON_INGOT)); r.check("IRON"); });
        r.at(766, () -> { r.use(new ItemStack(PrimitiveStartContent.CLAY_RETORT.get())); r.check("PACKED"); });
        r.at(769, () -> {
            r.use(r.fuel); r.check("CARBURIZE");
            h.assertTrue(r.fuel.getCount() == 1, "One charcoal paid for carburization");
        });
        r.blow(772, 6);
        r.at(1170, () -> {
            r.recover(SteelContent.STEEL_INGOT.get());
            h.assertTrue(inv.countItem(PrimitiveStartContent.CLAY_RETORT.get()) == 1, "Recover the fired pot");
        });
        r.at(1174, () -> { r.use(r.take(SteelContent.STEEL_INGOT.get())); r.check("STEEL"); });
        r.at(1176, () -> {
            r.use(r.fuel); r.check("HEAT_STEEL");
            h.assertTrue(r.fuel.isEmpty(), "Spend the last charcoal reheating the steel");
        });
        r.blow(1180, 2);
        r.at(1313, () -> r.check("HOT_STEEL"));
        for (int i = 0; i < 6; i++) r.at(1314 + 6 * i, () -> r.use(r.hammer));
        r.at(1348, () -> {
            r.recover(SteelForgingContent.FORGED_STEEL_FRAME.get());
            h.assertTrue(r.hammer.getDamageValue() == 6 && inv.countItem(SteelContent.STEEL_INGOT.get()) == 0,
                    "Six blows with the crafted hammer form a single frame");
        });
        r.at(1352, () -> {
            r.assemble();
            group.close();
            h.succeed();
        });
    }
}
