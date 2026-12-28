package org.astratech.content.primitive;

import java.util.List;
import java.util.Map;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;

/** A continuous survival route. Only natural world blocks are supplied by the fixture. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrimitiveBootstrapGameTests {
    private PrimitiveBootstrapGameTests() { }

    @GameTest(template = "empty", batch = "primitive_route", timeoutTicks = 220)
    public static void emptyInventoryReachesLitCampfireOrRestoresVanillaHarvest(GameTestHelper h) {
        var route = new Route(h);
        route.checked(route::start);
    }

    private static final class Route {
        private static final BlockPos GRAVEL = new BlockPos(3, 2, 3);
        private static final BlockPos ROCK = new BlockPos(2, 2, 3);
        private static final BlockPos FIRE = new BlockPos(3, 2, 4);
        private static final BlockPos TABLE = new BlockPos(1, 2, 3);
        private static final BlockPos LOGS = new BlockPos(1, 2, 1);
        private static final List<BlockPos> LEAVES = List.of(new BlockPos(1, 3, 1), new BlockPos(2, 3, 1),
                new BlockPos(3, 3, 1), new BlockPos(4, 3, 1), new BlockPos(5, 3, 1), new BlockPos(5, 3, 2));

        private final GameTestHelper h;
        private final GameTestPlayers players;
        private final ServerPlayer player;
        private boolean closed;
        private ItemStack drill;
        private int strikes;

        Route(GameTestHelper h) {
            this.h = h;
            players = new GameTestPlayers(h);
            player = players.create();
        }

        void start() {
            h.assertTrue(player.getInventory().isEmpty(), "The route starts with a truly empty survival inventory");
            for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            for (BlockPos leaf : LEAVES) {
                h.setBlock(leaf.below(), Blocks.OAK_LOG);
                h.setBlock(leaf, Blocks.OAK_LEAVES);
            }
            standAndLook(GRAVEL);
            if (!PrimitiveStartConfig.enabled()) {
                h.assertTrue(player.gameMode.destroyBlock(h.absolutePos(LOGS)),
                        "Disabled primitive start restores the real bare-hand vanilla log break path");
                h.assertTrue(h.getBlockState(LOGS).isAir(), "Disabled mode removes the harvested vanilla log");
                collectLogDrops(1);
                h.assertTrue(player.getInventory().countItem(Items.OAK_LOG) == 1,
                        "Disabling the module retains the actual vanilla harvest, not only its recipe ID");
                finish();
                return;
            }
            h.assertTrue(!player.gameMode.destroyBlock(h.absolutePos(LOGS)) && h.getBlockState(LOGS).is(Blocks.OAK_LOG),
                    "The enabled route cannot get its first log before making an axe");
            h.setBlock(GRAVEL, Blocks.GRAVEL);
            for (BlockPos grass : List.of(GRAVEL.east(), GRAVEL.east(2))) {
                h.setBlock(grass.below(), Blocks.DIRT);
                h.setBlock(grass, Blocks.GRASS);
            }
            player.setShiftKeyDown(true);
            for (BlockPos source : List.of(GRAVEL, GRAVEL.east(), GRAVEL.east(2))) gather(source);
            for (BlockPos source : LEAVES) gather(source);
            h.assertTrue(count(PrimitiveStartContent.KNAPPING_CORE.get()) == 4
                            && count(PrimitiveStartContent.PLANT_FIBRE.get()) == 4 && count(Items.STICK) == 6,
                    "One gravel, two grass clumps and six leaf blocks supply the finite opening inputs");
            h.setBlock(ROCK, Blocks.STONE);
            ItemStack work = take(PrimitiveStartContent.KNAPPING_CORE.get(), 1);
            ItemStack hammer = take(PrimitiveStartContent.KNAPPING_CORE.get(), 1);
            player.setItemInHand(InteractionHand.MAIN_HAND, work);
            player.setItemInHand(InteractionHand.OFF_HAND, hammer);
            h.onEachTick(() -> checked(() -> {
                if (closed) return;
                player.getCooldowns().tick();
                if (player.isUsingItem()) player.doTick();
            }));
            strike();
            h.assertTrue(!use(ROCK).consumesAction(), "A repeated same-tick blow cannot bypass the knapping cooldown");
            later(10, this::strike);
            later(20, this::strike);
            later(30, () -> { strike(); makeAxeAndHarvest(); });
        }

        private void gather(BlockPos source) {
            h.assertTrue(player.getMainHandItem().isEmpty(), "Collection uses the actual empty main hand");
            h.assertTrue(use(source).consumesAction() && h.getBlockState(source).isAir(),
                    "The normal game-mode/Forge interaction removes one natural source: " + source);
            h.assertTrue(player.getMainHandItem().isEmpty(), "Can gather again without changing slots: " + source);
        }

        private void strike() {
            var result = use(ROCK);
            h.assertTrue(result.consumesAction(), "A real stone-on-stone use pays one knapping blow: strike="
                    + strikes + ", result=" + result + ", main=" + player.getMainHandItem() + ", mainTag="
                    + player.getMainHandItem().getTag() + ", off=" + player.getOffhandItem() + ", offTag="
                    + player.getOffhandItem().getTag() + ", rock=" + h.getBlockState(ROCK) + ", shift="
                    + player.isShiftKeyDown() + ", cooldown="
                    + player.getCooldowns().isOnCooldown(PrimitiveStartContent.KNAPPING_CORE.get()));
            strikes++;
        }

        private void makeAxeAndHarvest() {
            h.assertTrue(count(PrimitiveStartContent.STONE_CUTTING_EDGE.get()) == 1
                            && count(PrimitiveStartContent.STONE_FLAKES.get()) == 1,
                    "The fourth blow creates an edge and retains its flake byproduct");
            stowHand();
            ItemStack hammer = player.getOffhandItem();
            h.assertTrue(hammer.getCount() == 1, "The hammerstone is retained without consumption");
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            keep(hammer);
            keep(craft(player.inventoryMenu, Map.of(1, take(PrimitiveStartContent.PLANT_FIBRE.get(), 1),
                    2, take(PrimitiveStartContent.PLANT_FIBRE.get(), 1), 4, take(PrimitiveStartContent.PLANT_FIBRE.get(), 1)),
                    PrimitiveStartContent.PLANT_CORD.get(), 1, 4));
            ItemStack axe = craft(player.inventoryMenu, Map.of(1, take(PrimitiveStartContent.STONE_CUTTING_EDGE.get(), 1),
                    2, take(PrimitiveStartContent.PLANT_CORD.get(), 1), 4, take(Items.STICK, 1)),
                    PrimitiveStartContent.HAFTED_STONE_AXE.get(), 1, 4);
            stowHand();
            player.setItemInHand(InteractionHand.MAIN_HAND, axe);
            player.setShiftKeyDown(false);
            for (int index = 0; index < 4; index++) {
                BlockPos log = LOGS.east(index);
                h.assertTrue(player.gameMode.destroyBlock(h.absolutePos(log)) && h.getBlockState(log).isAir(),
                        "The genuinely crafted axe harvests a vanilla log: " + index);
            }
            h.assertTrue(axe.getDamageValue() == 4, "Each harvested log wears the actual stone axe once");
            collectLogDrops(4);
            h.assertTrue(count(Items.OAK_LOG) == 4, "All four harvested logs enter the survival inventory");
            stowHand();
            makeWorkbenchAndFire();
        }

        private void makeWorkbenchAndFire() {
            keep(craft(player.inventoryMenu, Map.of(1, take(Items.OAK_LOG, 1)), Items.OAK_PLANKS, 4, 4));
            ItemStack table = craft(player.inventoryMenu, Map.of(1, take(Items.OAK_PLANKS, 1),
                    2, take(Items.OAK_PLANKS, 1), 3, take(Items.OAK_PLANKS, 1), 4, take(Items.OAK_PLANKS, 1)),
                    Items.CRAFTING_TABLE, 1, 4);
            place(TABLE, table);
            drill = craft(player.inventoryMenu, Map.of(1, take(Items.STICK, 1), 4, take(Items.STICK, 1)),
                    PrimitiveStartContent.FIRE_DRILL.get(), 1, 4);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            h.assertTrue(use(TABLE).consumesAction() && player.containerMenu instanceof CraftingMenu,
                    "Opening the survival-crafted workbench creates the real crafting menu");
            var menu = player.containerMenu;
            ItemStack campfire = craft(menu, Map.of(2, take(Items.STICK, 1), 4, take(Items.STICK, 1),
                    6, take(Items.STICK, 1), 7, take(Items.OAK_LOG, 1), 8, take(Items.OAK_LOG, 1), 9, take(Items.OAK_LOG, 1)),
                    Items.CAMPFIRE, 1, 9);
            player.closeContainer();
            place(FIRE, campfire);
            h.assertTrue(!h.getBlockState(FIRE).getValue(CampfireBlock.LIT), "The built campfire is initially unlit");
            player.setItemInHand(InteractionHand.MAIN_HAND, drill);
            standAndLook(FIRE);
            h.assertTrue(use(FIRE).consumesAction() && player.isUsingItem(), "The crafted drill starts normal held-use ignition");
            later(99, () -> h.assertTrue(!h.getBlockState(FIRE).getValue(CampfireBlock.LIT) && drill.getDamageValue() == 0,
                    "No early ignition or wear before 100 full elapsed ticks"));
            later(115, () -> {
                h.assertTrue(h.getBlockState(FIRE).getValue(CampfireBlock.LIT) && drill.getDamageValue() == 1,
                        "The empty-inventory route reaches real fire with one paid ignition");
                h.assertTrue(count(PrimitiveStartContent.KNAPPING_CORE.get()) == 3
                                && count(PrimitiveStartContent.STONE_FLAKES.get()) == 1
                                && count(PrimitiveStartContent.PLANT_FIBRE.get()) == 1 && count(Items.STICK) == 0,
                        "Hammerstone, spare cores, fibre and flakes are retained; every required stick was paid");
                finish();
            });
        }

        private ItemStack craft(AbstractContainerMenu menu, Map<Integer, ItemStack> inputs, Item expected, int count, int slots) {
            h.assertTrue(menu.getCarried().isEmpty(), "The crafting cursor must be empty before moving paid inputs");
            for (int slot = 1; slot <= slots; slot++) h.assertTrue(menu.getSlot(slot).getItem().isEmpty(), "Craft grid starts empty");
            inputs.forEach((slot, stack) -> menu.getSlot(slot).set(stack));
            menu.clicked(0, 0, ClickType.PICKUP, player);
            ItemStack result = menu.getCarried();
            h.assertTrue(result.is(expected) && result.getCount() == count, "Actual result slot crafts " + expected + ": " + result);
            for (int slot = 1; slot <= slots; slot++) h.assertTrue(menu.getSlot(slot).getItem().isEmpty(), "Each input is consumed exactly once");
            menu.setCarried(ItemStack.EMPTY);
            return result;
        }

        private void place(BlockPos pos, ItemStack stack) {
            stowHand();
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var hit = new BlockHitResult(Vec3.atBottomCenterOf(h.absolutePos(pos)), Direction.UP, h.absolutePos(pos.below()), false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), stack, InteractionHand.MAIN_HAND, hit).consumesAction()
                            && player.getMainHandItem().isEmpty(), "Survival placement consumes the crafted block: " + pos);
        }

        private void collectLogDrops(int expected) {
            var area = new AABB(h.absolutePos(LOGS).west().below(), h.absolutePos(LOGS).east(5).south().above(2));
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, area, entity -> entity.getItem().is(Items.OAK_LOG));
            h.assertTrue(drops.stream().mapToInt(entity -> entity.getItem().getCount()).sum() == expected,
                    "The actual survival harvest retains all vanilla item entities");
            for (ItemEntity drop : drops) { drop.setPickUpDelay(0); drop.playerTouch(player); }
        }

        private ItemStack take(Item item, int count) {
            for (int slot = 0; slot < 36; slot++) {
                ItemStack source = player.getInventory().getItem(slot);
                if (source.is(item) && source.getCount() >= count) return source.split(count);
            }
            throw new IllegalStateException("The real inventory lacks " + count + " " + item);
        }

        private int count(Item item) { return player.getInventory().countItem(item); }

        private void stowHand() {
            ItemStack held = player.getMainHandItem();
            if (held.isEmpty()) return;
            for (int slot = 9; slot < 36; slot++) {
                if (!player.getInventory().getItem(slot).isEmpty()) continue;
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.getInventory().setItem(slot, held);
                return;
            }
            throw new IllegalStateException("No free storage slot for gathered material");
        }

        private void keep(ItemStack stack) { h.assertTrue(player.getInventory().add(stack), "The actual product must fit the player's inventory"); }

        private net.minecraft.world.InteractionResult use(BlockPos pos) {
            var hit = new BlockHitResult(Vec3.atCenterOf(h.absolutePos(pos)), Direction.UP, h.absolutePos(pos), false);
            return player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        }

        private void standAndLook(BlockPos target) {
            BlockPos pos = h.absolutePos(new BlockPos(3, 2, 5));
            player.teleportTo(h.getLevel(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180, 25);
            player.setOnGround(true);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(h.absolutePos(target)).add(0, -0.2, 0));
        }

        private void later(int ticks, Runnable step) { h.runAfterDelay(ticks, () -> checked(step)); }

        private void checked(Runnable step) {
            try { step.run(); }
            catch (RuntimeException | Error failure) { closed = true; players.close(); throw failure; }
        }

        private void finish() { closed = true; players.close(); h.succeed(); }
    }
}
