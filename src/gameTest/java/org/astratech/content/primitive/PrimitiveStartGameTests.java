package org.astratech.content.primitive;

import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialRecipeAudit;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrimitiveStartGameTests {
    private static final BlockPos FIRE = new BlockPos(3, 2, 3);

    private PrimitiveStartGameTests() { }

    @GameTest(template = "empty")
    public static void actualWorldConfigSelectsOnlyPrimitiveRecipes(GameTestHelper h) {
        boolean expected = Boolean.parseBoolean(System.getProperty("astratech.primitiveExpected", "true"));
        h.assertTrue(PrimitiveStartConfig.serverActive() && PrimitiveStartConfig.enabled() == expected,
                "The world's actual SERVER config must be latched before players and GameTests start");
        var manager = h.getLevel().getRecipeManager();
        long owned = manager.getRecipes().stream().filter(PrimitiveCraftingRecipe.class::isInstance).count();
        h.assertTrue(owned == (expected ? 10 : 0), "The opening recipes must follow the loaded world config: expected="
                + (expected ? 10 : 0) + ", actual=" + owned + ", ids=" + manager.getRecipes().stream()
                        .filter(PrimitiveCraftingRecipe.class::isInstance).map(recipe -> recipe.getId().toString()).toList());
        if (expected) {
            for (String id : List.of("fire_drill", "campfire", "plant_cord", "hafted_stone_axe", "pottery_hearth", "stone_mining_hammer", "copper_mining_hammer", "bronze_mining_pick", "clay_bloomery", "iron_forging_hammer")) {
                h.assertTrue(manager.byKey(new ResourceLocation("astratech", "primitive_start/" + id)).isPresent(),
                        "Enabled opening recipe loaded: " + id);
            }
        }
        h.assertTrue(manager.byKey(new ResourceLocation("minecraft:campfire")).isPresent() != expected,
                "The vanilla coal recipe is replaced only while the primitive route is enabled");
        for (String id : List.of("minecraft:iron_ingot_from_smelting_raw_iron",
                "minecraft:copper_ingot_from_smelting_raw_copper", "astratech:copper_reduction")) {
            h.assertTrue(manager.byKey(new ResourceLocation(id)).isPresent(), "Unrelated recipe retained: " + id);
        }
        var foreign = new ShapedRecipe.Serializer().fromJson(new ResourceLocation("astratech", "primitive_start/pack_override"),
                JsonParser.parseString("{\"pattern\":[\"S\"],\"key\":{\"S\":{\"item\":\"minecraft:stick\"}},"
                        + "\"result\":{\"item\":\"minecraft:stick\"}}").getAsJsonObject());
        List<Recipe<?>> original = new ArrayList<>(manager.getRecipes());
        original.add(foreign);
        var local = new RecipeManager();
        local.replaceRecipes(original);
        PrimitiveStartRecipes.apply(local);
        PrimitiveStartRecipes.apply(local);
        for (Recipe<?> recipe : original) {
            if (!(recipe instanceof PrimitiveCraftingRecipe)
                    && !(expected && recipe.getId().equals(new ResourceLocation("minecraft:campfire")))) {
                h.assertTrue(local.byKey(recipe.getId()).orElseThrow() == recipe,
                        "Repeated selection must preserve exact vanilla, industrial and datapack objects: " + recipe.getId());
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void fireDrillMassAndNetworkRemainValidInEitherMode(GameTestHelper h) {
        var recipe = drillRecipe();
        MaterialRecipeAudit.auditRecipe(recipe, h.getLevel().registryAccess());
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var serializer = new PrimitiveCraftingRecipe.Serializer();
            serializer.toNetwork(buffer, recipe);
            var copy = serializer.fromNetwork(recipe.getId(), buffer);
            MaterialRecipeAudit.auditRecipe(copy, h.getLevel().registryAccess());
            h.assertTrue(copy.getRecipeWidth() == 2 && copy.getRecipeHeight() == 2
                            && copy.getResultItem(h.getLevel().registryAccess()).is(PrimitiveStartContent.FIRE_DRILL.get()),
                    "Network sync must keep the two-by-two handcraft and its stable item ID");
        } finally {
            buffer.release();
        }
        h.assertTrue(MaterialProfiles.require(new ItemStack(PrimitiveStartContent.FIRE_DRILL.get()))
                        .equals(MaterialProfiles.require(new ItemStack(Items.STICK)).times(2)),
                "Manufacture conserves the existing timber calibration without changing it");
        h.assertTrue(!MaterialProfiles.isRefiningAllowed(new ItemStack(PrimitiveStartContent.FIRE_DRILL.get()))
                        && !MaterialProfiles.isUnprofiledPrototype(new ItemStack(PrimitiveStartContent.FIRE_DRILL.get())),
                "The useful hand tool is neither a refinery feed nor an inert audit exemption");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void survivalMenusConsumeExactInputsOrRestoreVanilla(GameTestHelper h) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            h.assertTrue(player.getPersistentData().getBoolean("astratech:primitive_start_tip_seen")
                            == PrimitiveStartConfig.enabled(),
                    "The opening tip is shown once only in an enabled survival world");
            var inventory = player.inventoryMenu;
            inventory.getSlot(1).set(new ItemStack(Items.STICK, 2));
            inventory.getSlot(4).set(new ItemStack(Items.STICK, 2));
            inventory.clicked(0, 0, ClickType.PICKUP, player);
            boolean enabled = PrimitiveStartConfig.enabled();
            h.assertTrue(enabled ? inventory.getCarried().is(PrimitiveStartContent.FIRE_DRILL.get())
                    : inventory.getCarried().isEmpty(), "The actual 2x2 result slot must follow the server rule");
            h.assertTrue(inventory.getSlot(1).getItem().getCount() == (enabled ? 1 : 2)
                            && inventory.getSlot(4).getItem().getCount() == (enabled ? 1 : 2),
                    "Taking the hand drill consumes one stick per ingredient only when enabled");
            inventory.setCarried(ItemStack.EMPTY);
            inventory.getSlot(1).set(ItemStack.EMPTY);
            inventory.getSlot(4).set(ItemStack.EMPTY);
            h.setBlock(FIRE.west(2), Blocks.CRAFTING_TABLE);
            var menu = new CraftingMenu(70, player.getInventory(),
                    ContainerLevelAccess.create(h.getLevel(), h.absolutePos(FIRE.west(2))));
            player.containerMenu = menu;
            for (int slot : List.of(2, 4, 6)) menu.getSlot(slot).set(new ItemStack(Items.STICK, 2));
            for (int slot : List.of(7, 8, 9)) menu.getSlot(slot).set(new ItemStack(Items.SPRUCE_LOG, 2));
            if (!enabled) menu.getSlot(5).set(new ItemStack(Items.COAL, 2));
            menu.clicked(0, 0, ClickType.PICKUP, player);
            h.assertTrue(menu.getCarried().is(Items.CAMPFIRE),
                    "The enabled primitive campfire or disabled vanilla coal recipe must craft in the real menu");
            for (int slot : List.of(2, 4, 6, 7, 8, 9)) {
                h.assertTrue(menu.getSlot(slot).getItem().getCount() == 1,
                        "Actual crafting consumes exactly the paid BOM, slot " + slot);
            }
            h.assertTrue(enabled ? menu.getSlot(5).getItem().isEmpty()
                            : menu.getSlot(5).getItem().getCount() == 1,
                    "The coal slot is unused by the primitive recipe and paid once by vanilla when disabled");
            menu.setCarried(ItemStack.EMPTY);
            player.closeContainer();
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void realPlacementRespectsSurvivalCreativeAndDisabledMode(GameTestHelper h) {
        h.setBlock(FIRE.below(), Blocks.STONE);
        h.setBlock(FIRE.east(2).below(), Blocks.STONE);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            position(h, player);
            place(h, player, FIRE);
            h.assertTrue(h.getBlockState(FIRE).getValue(CampfireBlock.LIT) != PrimitiveStartConfig.enabled(),
                    "Survival placement is unlit only while the primitive start is enabled");
            h.assertTrue(player.getMainHandItem().isEmpty(), "Survival placement consumes the actual campfire");
            player.setGameMode(GameType.CREATIVE);
            place(h, player, FIRE.east(2));
            h.assertTrue(h.getBlockState(FIRE.east(2)).getValue(CampfireBlock.LIT)
                            && player.getMainHandItem().getCount() == 1,
                    "Creative placement remains vanilla and retains the item");
            h.assertTrue(!PrimitiveStartConfig.appliesTo(player), "Creative is exempt from opening restrictions");
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void heldUseActuallyIgnitesOnceAndDisabledToolPassesThrough(GameTestHelper h) {
        h.setBlock(FIRE, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        h.setBlock(FIRE.above(3), Blocks.STONE);
        var players = new GameTestPlayers(h);
        var player = players.create();
        position(h, player);
        ItemStack drill = new ItemStack(PrimitiveStartContent.FIRE_DRILL.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, drill);
        var item = PrimitiveStartContent.FIRE_DRILL.get();
        item.finishUsingItem(drill, h.getLevel(), player);
        h.assertTrue(!h.getBlockState(FIRE).getValue(CampfireBlock.LIT) && drill.getDamageValue() == 0,
                "Calling completion without a paid hold cannot ignite");
        var absoluteFire = h.absolutePos(FIRE);
        h.assertTrue(FireDrillItem.canIgnite(h.getLevel(), absoluteFire),
                "The actual campfire fixture must be dry and unlit before the use check");
        var fireHit = hit(h, FIRE);
        h.assertTrue(player.mayUseItemAt(absoluteFire, fireHit.getDirection(), drill),
                "The real survival player must have build permission at the campfire");
        var result = player.gameMode.useItemOn(player, h.getLevel(), drill, InteractionHand.MAIN_HAND, fireHit);
        if (!PrimitiveStartConfig.enabled()) {
            h.assertTrue(!result.consumesAction() && !player.isUsingItem(), "Disabled legacy drills must not intercept interaction");
            players.close();
            h.succeed();
            return;
        }
        if (!result.consumesAction() || !player.isUsingItem()) {
            players.close();
            h.fail("Use-on starts the real held-use state; result=" + result + "; using=" + player.isUsingItem()
                    + "; held=" + player.getUseItem() + "; main=" + player.getMainHandItem()
                    + "; fire=" + h.getLevel().getBlockState(absoluteFire)
                    + "; wet=" + h.getLevel().getBlockState(absoluteFire).getValue(CampfireBlock.WATERLOGGED)
                    + "; rain=" + h.getLevel().isRainingAt(absoluteFire.above())
                    + "; mayInteract=" + h.getLevel().mayInteract(player, absoluteFire));
        }
        h.onEachTick(() -> {
            if (player.isUsingItem()) player.doTick();
        });
        h.runAfterDelay(40, () -> h.assertTrue(!h.getBlockState(FIRE).getValue(CampfireBlock.LIT)
                && drill.getDamageValue() == 0, "Neither ignition nor durability is paid early"));
        h.runAfterDelay(99, () -> {
            h.assertTrue(!h.getBlockState(FIRE).getValue(CampfireBlock.LIT),
                    "At least 100 full elapsed server ticks are required");
            h.assertTrue(drillProgress(player).equals(List.of("0/5", "1/5", "2/5", "3/5", "4/5")),
                    "No completion before ignition: " + drillProgress(player));
        });
        h.runAfterDelay(115, () -> {
            try {
                h.assertTrue(h.getBlockState(FIRE).getValue(CampfireBlock.LIT) && drill.getDamageValue() == 1,
                        "Five seconds of real use must ignite the campfire and wear the reusable drill once");
                item.finishUsingItem(drill, h.getLevel(), player);
                h.assertTrue(drill.getDamageValue() == 1, "Duplicate completion must not charge twice");
                var progress = drillProgress(player);
                h.assertTrue(progress.equals(List.of("0/5", "1/5", "2/5", "3/5", "4/5", "5/5")),
                        "The action bar must reach 5/5 exactly once: " + progress);
                System.out.println("FIRE_DRILL_PASS progress=" + progress + " lit=true wear=" + drill.getDamageValue());
            } finally {
                players.close();
            }
            h.succeed();
        });
    }

    private static List<String> drillProgress(ServerPlayer player) {
        var channel = (EmbeddedChannel) player.connection.connection.channel();
        List<String> progress = new ArrayList<>();
        for (Object packet : channel.outboundMessages()) {
            if (packet instanceof ClientboundSystemChatPacket chat && chat.overlay()
                    && chat.content().getContents() instanceof TranslatableContents text
                    && text.getKey().equals("message.astratech.fire_drill.progress")) {
                progress.add(text.getArgs()[0] + "/" + text.getArgs()[1]);
            }
        }
        return progress;
    }

    @GameTest(template = "empty")
    public static void wetTargetsAndCancelledHoldsNeverIgniteOrWear(GameTestHelper h) {
        h.setBlock(FIRE, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false)
                .setValue(CampfireBlock.WATERLOGGED, true));
        h.assertTrue(!FireDrillItem.canIgnite(h.getLevel(), h.absolutePos(FIRE)), "Waterlogged fuel cannot ignite");
        h.setBlock(FIRE, Blocks.SOUL_CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        h.assertTrue(!FireDrillItem.canIgnite(h.getLevel(), h.absolutePos(FIRE)), "Wood friction is not a soul-fire source");
        h.setBlock(FIRE, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            position(h, player);
            ItemStack drill = new ItemStack(PrimitiveStartContent.FIRE_DRILL.get());
            player.setItemInHand(InteractionHand.MAIN_HAND, drill);
            var item = PrimitiveStartContent.FIRE_DRILL.get();
            item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit(h, FIRE)));
            player.releaseUsingItem();
            item.finishUsingItem(drill, h.getLevel(), player);
            h.assertTrue(!drillProgress(player).contains("5/5"), "Releasing the drill cannot report a completed ignition");
            h.assertTrue(!h.getBlockState(FIRE).getValue(CampfireBlock.LIT) && drill.getDamageValue() == 0,
                    "Releasing before completion retains the tool and the unlit fire");
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void finiteHandGatheringAndStoneKnappingProduceTheFirstEdge(GameTestHelper h) {
        BlockPos gravel = new BlockPos(3, 2, 3);
        BlockPos grass = gravel.east();
        BlockPos leaves = gravel.west();
        h.setBlock(gravel, Blocks.GRAVEL);
        h.setBlock(grass, Blocks.TALL_GRASS);
        h.setBlock(leaves, Blocks.OAK_LEAVES);
        h.setBlock(grass.below(), Blocks.DIRT);
        h.setBlock(leaves.below(), Blocks.OAK_LOG);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            var playerPos = h.absolutePos(gravel.south(2));
            h.setBlock(gravel.south(2).below(), Blocks.STONE);
            player.teleportTo(h.getLevel(), playerPos.getX() + 0.5, playerPos.getY(), playerPos.getZ() + 0.5,
                    180, 25);
            player.setOnGround(true);
            player.setShiftKeyDown(true);
            for (BlockPos source : List.of(gravel, grass, leaves)) {
                BlockState before = h.getBlockState(source);
                var event = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND,
                        h.absolutePos(source), hit(h, source));
                MinecraftForge.EVENT_BUS.post(event);
                if (!PrimitiveStartConfig.enabled()) {
                    h.assertTrue(!event.isCanceled() && h.getBlockState(source).equals(before),
                            "Disabled primitive collection must not intercept vanilla or other mods");
                    continue;
                }
                h.assertTrue(event.isCanceled() && h.getBlockState(source).isAir(),
                        "One empty-hand gathering action consumes exactly the finite source block: source=" + source
                                + ", canceled=" + event.isCanceled() + ", state=" + h.getBlockState(source)
                                + ", before=" + before
                                + ", hand=" + player.getMainHandItem() + ", mayInteract="
                                + h.getLevel().mayInteract(player, h.absolutePos(source)) + ", mayUse="
                                + player.mayUseItemAt(h.absolutePos(source), event.getFace(), ItemStack.EMPTY));
                h.assertTrue(player.getMainHandItem().isEmpty(), "Gathering keeps the main hand free for the next source");
            }
            if (PrimitiveStartConfig.enabled()) {
                h.assertTrue(player.getInventory().countItem(PrimitiveStartContent.KNAPPING_CORE.get()) == 4
                                && player.getInventory().countItem(PrimitiveStartContent.PLANT_FIBRE.get()) == 2
                                && player.getInventory().countItem(Items.STICK) == 1,
                        "Gravel yields four work blanks, grass yields two fibre units, leaves one stick");
                BlockPos rock = gravel.south();
                h.setBlock(rock, Blocks.STONE);
                ItemStack work = new ItemStack(PrimitiveStartContent.KNAPPING_CORE.get());
                ItemStack hammer = new ItemStack(PrimitiveStartContent.KNAPPING_CORE.get());
                player.setItemInHand(InteractionHand.MAIN_HAND, work);
                player.setItemInHand(InteractionHand.OFF_HAND, hammer);
                var item = PrimitiveStartContent.KNAPPING_CORE.get();
                for (int strike = 0; strike < 4; strike++) {
                    if (strike > 0) for (int tick = 0; tick < 8; tick++) player.getCooldowns().tick();
                    var result = item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit(h, rock)));
                    h.assertTrue(result.consumesAction(), "A deliberate stone-on-stone blow is accepted, strike " + strike);
                    if (strike < 3) {
                        h.assertTrue(player.getInventory().countItem(PrimitiveStartContent.STONE_CUTTING_EDGE.get()) == 0,
                                "No sharp edge is granted before the fourth blow");
                    }
                }
                h.assertTrue(work.isEmpty() && hammer.getCount() == 1
                                && player.getInventory().countItem(PrimitiveStartContent.STONE_CUTTING_EDGE.get()) == 1
                                && player.getInventory().countItem(PrimitiveStartContent.STONE_FLAKES.get()) == 1,
                        "Knapping consumes the worked blank, retains the reusable hammerstone and returns a conserved flake");
                var core = MaterialProfiles.require(new ItemStack(PrimitiveStartContent.KNAPPING_CORE.get()));
                var edge = MaterialProfiles.require(new ItemStack(PrimitiveStartContent.STONE_CUTTING_EDGE.get()));
                var flake = MaterialProfiles.require(new ItemStack(PrimitiveStartContent.STONE_FLAKES.get()));
                h.assertTrue(core.equals(edge.plus(flake)), "The knapped edge and flake close the worked-stone ledger");
                h.assertTrue(MaterialProfiles.require(new ItemStack(Items.GRAVEL)).equals(core.times(4)),
                        "Four knapping blanks carry the exact existing natural gravel assay");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void survivalLogsNeedTheRealHaftedAxeAndDisabledModeRestoresBreaking(GameTestHelper h) {
        BlockPos log = new BlockPos(3, 2, 3);
        h.setBlock(log, Blocks.OAK_LOG);
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var untooled = new BlockEvent.BreakEvent(h.getLevel(), h.absolutePos(log), h.getBlockState(log), player);
            boolean cancelled = MinecraftForge.EVENT_BUS.post(untooled);
            h.assertTrue(cancelled == PrimitiveStartConfig.enabled(),
                    "Bare-handed log breaking is blocked only while the opening progression is active");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveStartContent.HAFTED_STONE_AXE.get()));
            var axed = new BlockEvent.BreakEvent(h.getLevel(), h.absolutePos(log), h.getBlockState(log), player);
            h.assertTrue(!MinecraftForge.EVENT_BUS.post(axed), "The real stone axe is a valid log-working tool");
            h.assertTrue(PrimitiveStartContent.HAFTED_STONE_AXE.get().canPerformAction(player.getMainHandItem(),
                            net.minecraftforge.common.ToolActions.AXE_DIG),
                    "The crafted axe exposes Forge's normal axe harvesting action");
        }
        h.succeed();
    }

    private static PrimitiveCraftingRecipe drillRecipe() {
        return new PrimitiveCraftingRecipe.Serializer().fromJson(new ResourceLocation("astratech", "primitive_start/fire_drill"),
                JsonParser.parseString("{\"pattern\":[\"S \",\" S\"],\"key\":{\"S\":{\"item\":\"minecraft:stick\"}},"
                        + "\"result\":{\"item\":\"astratech:fire_drill\"}}").getAsJsonObject());
    }

    private static void position(GameTestHelper h, ServerPlayer player) {
        var pos = h.absolutePos(FIRE.south(2));
        h.setBlock(FIRE.south(2).below(), Blocks.STONE);
        player.teleportTo(h.getLevel(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180, 25);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(h.absolutePos(FIRE)).add(0, -0.2, 0));
        player.setOnGround(true);
    }

    private static void place(GameTestHelper h, ServerPlayer player, BlockPos pos) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CAMPFIRE));
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(h.absolutePos(pos)), Direction.UP, h.absolutePos(pos.below()), false);
        h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                .consumesAction(), "Place through the actual survival game mode and Forge event path");
    }

    private static BlockHitResult hit(GameTestHelper h, BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(h.absolutePos(pos)), Direction.UP, h.absolutePos(pos), false);
    }
}
