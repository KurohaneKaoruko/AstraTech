package org.astratech.content.primitive;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.GeologyProspectingDiagnostics;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.content.tinbeneficiation.CassiteritePlacer;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.content.tinbeneficiation.TinBeneficiationProcess;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.tinbronze.TinBronzeMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class CassiteritePlacerGameTests {
    private static final BlockPos SITE = new BlockPos(3, 3, 3);
    private static ItemStack gravel(int count) { return new ItemStack(TinBeneficiationContent.CASSITERITE_GRAVEL_ITEM.get(), count); }
    private static ItemStack water() { return ImpurityMaterials.create(HearthMaterials.dry(new ItemStack(Items.MUD)).orElseThrow().water()); }
    private static ItemStack pot() { return new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()); }
    private static MaterialLedger quartz() { return MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.QUARTZ), 4_521_300_000_000L); }
    private static PotteryHearthEntity place(GameTestHelper h) {
        h.setBlock(SITE.below(2), Blocks.STONE);
        h.setBlock(SITE.below(), Blocks.CAMPFIRE);
        h.setBlock(SITE, PrimitiveStartContent.HEARTH.get());
        return (PotteryHearthEntity) h.getLevel().getBlockEntity(h.absolutePos(SITE));
    }

    @GameTest(template = "empty")
    public static void placerRegistryAssayAndExactCuts(GameTestHelper h) {
        var world = h.getLevel().registryAccess();
        var source = CassiteritePlacer.source();
        var geology = source.worldgenSource().orElseThrow();
        var configured = world.registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(geology.configuredFeatureId()).orElseThrow();
        var placed = world.registryOrThrow(Registries.PLACED_FEATURE).getOptional(geology.placedFeatureId()).orElseThrow();
        var biomes = world.registryOrThrow(Registries.BIOME);
        h.assertTrue(configured.feature() == TinBeneficiationContent.RIVER_PLACER.get() && placed.feature().value() == configured
                && biomes.getHolderOrThrow(Biomes.RIVER).value().getGenerationSettings().hasFeature(placed)
                && biomes.getHolderOrThrow(Biomes.FROZEN_RIVER).value().getGenerationSettings().hasFeature(placed)
                && !biomes.getHolderOrThrow(Biomes.PLAINS).value().getGenerationSettings().hasFeature(placed), "Only river biomes receive this placer");
        var feed = gravel(4);
        var liquid = water();
        var report = GeologyProspectingDiagnostics.inspect(feed);
        h.assertTrue(report.usable() && report.gradeBasisPoints() == 400 && report.totalMicrograms() == 7_535_500_000_000L
                && report.targetMineralMicrograms() == 301_420_000_000L && report.gangueMicrograms() == 7_234_080_000_000L
                && TinBeneficiationMaterials.source().gradeBasisPoints() == 1000 && !HearthBronze.ore(feed)
                && MineralProcessingContent.findRecipe(feed).isEmpty(), "Distinct assay without direct rock crushing");
        var before = feed.copy(); var wet = liquid.copy();
        var washed = CassiteritePlacer.prepare(feed, liquid);
        h.assertTrue(washed != null && ItemStack.matches(before, feed) && ItemStack.matches(wet, liquid)
                && TinBeneficiationProcess.accepts(washed.grit()) && HearthCopper.read(washed.quartz()).equals(quartz())
                && source.childLedger(4).equals(TinBeneficiationMaterials.crushedLot().constituents().plus(quartz())),
                "Dry source keys must close and previews must preserve the inputs");
        var altered = gravel(4); altered.getOrCreateTag().putBoolean("altered", true);
        for (var bad : List.of(gravel(3), gravel(5), gravel(65), altered, new ItemStack(Items.GRAVEL, 4),
                new ItemStack(TinBeneficiationContent.CASSITERITE_ORE_ITEM.get(), 4), ImpurityMaterials.create(source.materialLedger(4)))) {
            h.assertTrue(CassiteritePlacer.prepare(bad, liquid) == null, "Preserve unsupported feed " + bad);
        }
        var edited = water(); edited.getOrCreateTag().putBoolean("extra", true);
        var shortWater = MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.WATER), 305_982_000_000L);
        for (var bad : List.of(edited, liquid.copyWithCount(2), new ItemStack(Items.WATER_BUCKET), ItemStack.EMPTY,
                ImpurityMaterials.create(shortWater), ImpurityMaterials.create(HearthMaterials.flueWater()))) {
            h.assertTrue(CassiteritePlacer.prepare(feed, bad) == null, "Invalid wash fluid accepted");
        }
        System.out.println("RIVER_PASS assay enabled=" + PrimitiveStartConfig.enabled());
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void occupiedSlotWithdrawalDisabledAndBreakOnce(GameTestHelper h) {
        var hearth = place(h);
        var pos = h.absolutePos(SITE);
        try (var group = new GameTestPlayers(h)) {
            var player = group.create();
            var saved = hearth.saveWithoutMetadata();
            saved.putString("Hearth", "PLACER_WET"); saved.putInt("Progress", 7);
            var slots = NonNullList.withSize(9, ItemStack.EMPTY);
            slots.set(0, pot()); slots.set(2, water()); slots.set(3, gravel(4));
            if (!PrimitiveStartConfig.enabled()) {
                var offer = gravel(4);
                player.setItemInHand(InteractionHand.MAIN_HAND, offer);
                h.assertTrue(!hearth.interact(player) && offer.getCount() == 4, "No disabled intake");
            } else {
                for (int index : List.of(1, 4, 5, 6, 7, 8)) {
                    slots.set(index, new ItemStack(Items.FLINT));
                    ContainerHelper.saveAllItems(saved, slots); hearth.load(saved); hearth.interact(player);
                    var after = hearth.saveWithoutMetadata();
                    h.assertTrue(after.getString("Hearth").equals("PLACER_WET") && after.getInt("Progress") == 7
                            && saved.get("Items").equals(after.get("Items")), "Occupied output slot " + index);
                    slots.set(index, ItemStack.EMPTY);
                }
            }
            ContainerHelper.saveAllItems(saved, slots); hearth.load(saved);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setShiftKeyDown(PrimitiveStartConfig.enabled());
            h.assertTrue(hearth.interact(player) && hearth.drain().isEmpty(), "Recover unfinished charge");
            var inventory = player.getInventory();
            h.assertTrue(inventory.countItem(gravel(1).getItem()) == 4 && inventory.countItem(pot().getItem()) == 1
                    && inventory.items.stream().filter(CassiteritePlacer::water).count() == 1, "Pot, original charge and water once");
            inventory.clearContent(); player.setShiftKeyDown(false);
            hearth.load(saved);
            h.setBlock(SITE, Blocks.AIR);
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.4)).stream().map(ItemEntity::getItem).toList();
            h.assertTrue(drops.size() == 3 && drops.stream().anyMatch(s -> ItemStack.matches(s, gravel(4)))
                    && drops.stream().anyMatch(s -> ItemStack.matches(s, pot())) && drops.stream().anyMatch(CassiteritePlacer::water)
                    && hearth.drain().isEmpty() && !hearth.interact(player), "No second repayment after teardown");
        }
        System.out.println("RIVER_PASS recovery enabled=" + PrimitiveStartConfig.enabled());
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 660, batch = "river_mud")
    public static void noSwampGlassBottleToClayAndWashWater(GameTestHelper h) {
        var group = new GameTestPlayers(h);
        var player = group.create();
        var table = h.absolutePos(SITE);
        var kiln = table.east();
        var pond = table.west();
        var soil = pond.south();
        var hand = InteractionHand.MAIN_HAND;
        class Route {
            ItemStack craft(net.minecraft.world.inventory.AbstractContainerMenu menu, ItemStack stock,
                            net.minecraft.world.item.Item output, int count, int... slots) {
                for (int slot : slots) menu.getSlot(slot).set(stock.split(1));
                menu.clicked(0, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
                var result = menu.getCarried(); menu.setCarried(ItemStack.EMPTY);
                h.assertTrue(result.is(output) && result.getCount() == count, "Craft " + output + " from raw supplies");
                for (int slot : slots) h.assertTrue(menu.getSlot(slot).getItem().isEmpty(), "Paid ingredient " + slot);
                return result;
            }
            void place(BlockPos target, ItemStack item) {
                player.setItemInHand(hand, item);
                var hit = new BlockHitResult(Vec3.atBottomCenterOf(target), Direction.UP, target.below(), false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), item, hand, hit).consumesAction() && item.isEmpty(), "Place crafted fixture");
            }
            net.minecraft.world.inventory.CraftingMenu open() {
                player.setItemInHand(hand, ItemStack.EMPTY);
                var hit = new BlockHitResult(Vec3.atCenterOf(table), Direction.UP, table, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), ItemStack.EMPTY, hand, hit).consumesAction()
                        && player.containerMenu instanceof net.minecraft.world.inventory.CraftingMenu, "Open actual workbench");
                return (net.minecraft.world.inventory.CraftingMenu) player.containerMenu;
            }
        }
        var route = new Route();
        try {
            for (var anchor : List.of(SITE, SITE.east(), SITE.west(), SITE.south(), SITE.west().south())) h.setBlock(anchor.below(), Blocks.STONE);
            player.teleportTo(h.getLevel(), table.getX() + .5, table.getY(), table.getZ() + 1.5, 180, 25);
            var logs = new ItemStack(Items.OAK_LOG, 2);
            var boards = route.craft(player.inventoryMenu, logs, Items.OAK_PLANKS, 4, 1);
            route.place(table, route.craft(player.inventoryMenu, boards, Items.CRAFTING_TABLE, 1, 1, 2, 3, 4));
            var fuel = route.craft(player.inventoryMenu, logs, Items.OAK_PLANKS, 4, 1);
            h.assertTrue(logs.isEmpty() && boards.isEmpty(), "Two logs supply table and fuel");
            var hammer = new ItemStack(PrimitiveStartContent.STONE_HAMMER.get());
            player.setItemInHand(hand, hammer);
            var cobble = ItemStack.EMPTY;
            for (int i = 0; i < 8; i++) {
                h.setBlock(SITE.west(), Blocks.STONE);
                h.assertTrue(player.gameMode.destroyBlock(pond), "Stone hammer mines ordinary stone");
                var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pond), e -> e.getItem().is(Items.COBBLESTONE));
                h.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1, "Single cobble drop");
                if (i == 0) cobble = drops.get(0).getItem().copy(); else cobble.grow(1);
                drops.get(0).discard();
            }
            h.assertTrue(hammer.getDamageValue() == 8, "Pay mining wear");
            var furnace = route.craft(route.open(), cobble, Items.FURNACE, 1, 1, 2, 3, 4, 6, 7, 8, 9);
            player.closeContainer(); route.place(kiln, furnace);
            var oven = (net.minecraft.world.level.block.entity.FurnaceBlockEntity) h.getLevel().getBlockEntity(kiln);
            oven.setItem(0, new ItemStack(Items.SAND, 3)); oven.setItem(1, fuel.split(2));
            h.assertTrue(cobble.isEmpty() && fuel.getCount() == 2, "Eight cobble, two planks retained");
            h.runAfterDelay(615, () -> {
                try (group) {
                    var glass = oven.removeItem(2, 3);
                    h.assertTrue(oven.isEmpty() && glass.is(Items.GLASS) && glass.getCount() == 3, "Sand smelts in a vanilla furnace");
                    var bottles = route.craft(route.open(), glass, Items.GLASS_BOTTLE, 3, 1, 3, 5);
                    player.closeContainer();
                    h.setBlock(SITE.west(), Blocks.WATER); h.setBlock(SITE.west().south(), Blocks.DIRT);
                    player.teleportTo(h.getLevel(), pond.getX() + .5, pond.getY() + 1, pond.getZ() + .5, 0, 90);
                    player.setItemInHand(hand, bottles.split(1));
                    h.assertTrue(player.gameMode.useItem(player, h.getLevel(), player.getMainHandItem(), hand).consumesAction()
                            && player.getMainHandItem().is(Items.POTION)
                            && net.minecraft.world.item.alchemy.PotionUtils.getPotion(player.getMainHandItem()) == net.minecraft.world.item.alchemy.Potions.WATER,
                            "Fill a glass bottle from a source block");
                    var hit = new BlockHitResult(Vec3.atCenterOf(soil), Direction.UP, soil, false);
                    h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), hand, hit).consumesAction()
                            && h.getLevel().getBlockState(soil).is(Blocks.MUD) && bottles.getCount() == 2
                            && player.getMainHandItem().is(Items.GLASS_BOTTLE), "Wet dirt and recover the empty bottle");
                    player.setItemInHand(hand, ItemStack.EMPTY);
                    h.assertTrue(player.gameMode.destroyBlock(soil), "Dig mud by hand");
                    var mud = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(soil), e -> e.getItem().is(Items.MUD));
                    h.assertTrue(mud.size() == 1 && mud.get(0).getItem().getCount() == 1, "One actual mud drop");
                    var mix = HearthMaterials.dry(mud.get(0).getItem()).orElseThrow();
                    h.assertTrue(CassiteritePlacer.water(ImpurityMaterials.create(mix.water()))
                            && HearthMaterials.dryBody(ImpurityMaterials.create(mix.body())) && HearthMaterials.sand(ImpurityMaterials.create(mix.sand())),
                            "This mud yields the required clay, water and mould grit");
                }
                System.out.println("RIVER_PASS mud enabled=" + PrimitiveStartConfig.enabled());
                h.succeed();
            });
        } catch (RuntimeException | Error problem) { group.close(); throw problem; }
    }

    @GameTest(template = "empty", timeoutTicks = 450)
    public static void runRecoveredQuartzThroughThePoweredFurnace(GameTestHelper h) {
        var pos = SITE.below();
        for (int up = -1; up <= 1; up++) for (int depth = 0; depth <= 2; depth++) for (int right = -1; right <= 1; right++) {
            var state = up == 0 && depth == 0 && right == 0 ? SiliconContent.FURNACE.get().defaultBlockState()
                    .setValue(SiliconFurnaceBlock.FACING, Direction.NORTH)
                    : up == 0 && depth == 1 && right == 0 ? Blocks.AIR.defaultBlockState()
                    : up == 1 && depth == 1 && right == 0 ? ChemistryContent.LIME_KILN_GAS_HOOD.get().defaultBlockState()
                    : MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get().defaultBlockState();
            h.setBlock(pos.offset(right, up, depth), state);
        }
        var furnace = (SiliconFurnaceBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(pos));
        h.assertTrue(furnace != null && furnace.inspection().formed(), "Silicon furnace must form");
        var batch = CassiteritePlacer.prepare(gravel(4), water());
        var port = furnace.items();
        var fuel = new ItemStack(Items.CHARCOAL);
        h.assertTrue(batch != null && port.insertItem(0, batch.quartz(), true).isEmpty() && port.getStackInSlot(0).isEmpty()
                && port.insertItem(0, batch.quartz(), false).isEmpty() && port.insertItem(1, fuel.copy(), false).isEmpty(), "Return quartz to manufacturing");
        for (int i = 0; i < 25; i++) h.assertTrue(furnace.energyStorage().receiveEnergy(512, false) == 512, "12800 FE input");
        h.runAfterDelay(410, () -> {
            var silicon = MaterialStackPacking.readCanonicalStack(port.extractItem(2, 1, false));
            var gas = MaterialStackPacking.readCanonicalStack(port.extractItem(3, 1, false));
            var tail = MaterialStackPacking.readCanonicalStack(port.extractItem(4, 1, false));
            var ash = MaterialStackPacking.readCanonicalStack(port.extractItem(5, 1, false));
            h.assertTrue(silicon.equals(SiliconReductionProcess.ledger(MaterialDefinitions.pureElement("silicon"), 441_000_000_000L))
                    && gas.equals(SiliconReductionProcess.ledger(SiliconContent.CARBON_MONOXIDE, 882_000_000_000L))
                    && tail.equals(quartz().partition(945_000_000_000L).remainder()) && ash.equals(HearthCopper.ASH)
                    && silicon.plus(gas).plus(tail).plus(ash).elementalComposition().equals(quartz().elementalComposition().plus(MaterialProfiles.require(fuel)))
                    && furnace.energyStorage().getEnergyStored() == 0 && furnace.progress() == 0, "Exact 15750 mol heat with captured CO, quartz and ash");
            for (int i = 0; i < port.getSlots(); i++) h.assertTrue(port.getStackInSlot(i).isEmpty(), "Unaccounted furnace slot " + i);
            System.out.println("RIVER_PASS quartz enabled=" + PrimitiveStartConfig.enabled());
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 1690, batch = "river_bronze")
    public static void mineWashSieveSmeltAndCastOrDisabled(GameTestHelper h) {
        var hearth = place(h);
        var pos = h.absolutePos(SITE);
        var group = new GameTestPlayers(h);
        var player = group.create();
        var inv = player.getInventory();
        player.teleportTo(h.getLevel(), pos.getX() + .5, pos.getY(), pos.getZ() + 2.5, 180, 25);
        if (!PrimitiveStartConfig.enabled()) {
            try (group) {
                player.setItemInHand(InteractionHand.MAIN_HAND, pot());
                h.assertTrue(!hearth.interact(player) && ItemStack.matches(pot(), player.getMainHandItem()), "Disabled pot intake");
            }
            System.out.println("RIVER_PASS disabled enabled=" + PrimitiveStartConfig.enabled());
            h.succeed(); return;
        }
        class Route {
            ItemStack waterBefore, potBefore, mined;
            void at(int tick, Runnable action) {
                h.runAfterDelay(tick, () -> {
                    try { action.run(); } catch (RuntimeException | Error problem) { group.close(); throw problem; }
                });
            }
            void stage(String expected) {
                var tag = hearth.saveWithoutMetadata();
                h.assertTrue(tag.getString("Hearth").equals(expected), expected + " expected, got " + tag.getString("Hearth") + " progress " + tag.getInt("Progress"));
            }
            void use(ItemStack held) {
                if (!player.getMainHandItem().isEmpty()) {
                    int spare = inv.getFreeSlot();
                    h.assertTrue(spare >= 0, "Out of space");
                    inv.setItem(spare, inv.removeItemNoUpdate(inv.selected));
                }
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
                var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), held, InteractionHand.MAIN_HAND, hit).consumesAction(), "Server use");
            }
            ItemStack take(Predicate<ItemStack> wanted) {
                for (int i = 0; i < inv.items.size(); i++) if (!inv.getItem(i).isEmpty() && wanted.test(inv.getItem(i))) return inv.removeItemNoUpdate(i);
                throw new AssertionError("Missing recovered charge");
            }
            void mine() {
                var stone = new ItemStack(PrimitiveStartContent.STONE_HAMMER.get());
                var state = TinBeneficiationContent.CASSITERITE_GRAVEL.get().defaultBlockState();
                h.assertTrue(stone.isCorrectToolForDrops(state) && new ItemStack(PrimitiveStartContent.COPPER_HAMMER.get()).isCorrectToolForDrops(state)
                        && !new ItemStack(Items.WOODEN_PICKAXE).isCorrectToolForDrops(state)
                        && !new ItemStack(Items.STONE_SHOVEL).isCorrectToolForDrops(state), "Stone pick tier required");
                player.setItemInHand(InteractionHand.MAIN_HAND, stone);
                var mine = SITE.west();
                var actual = h.absolutePos(mine);
                h.setBlock(mine.below(), Blocks.STONE);
                h.setBlock(mine.above(), Blocks.WATER);
                for (int i = 0; i < 4; i++) {
                    if (i == 2) stone.enchant(Enchantments.BLOCK_FORTUNE, 3);
                    h.setBlock(mine, state);
                    h.assertTrue(player.gameMode.destroyBlock(actual), "Mine under water");
                    var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(actual), e -> e.getItem().is(gravel(1).getItem()));
                    h.assertTrue(drops.size() == 1 && ItemStack.matches(drops.get(0).getItem(), gravel(1)), "One assayed item even with Fortune");
                    var drop = drops.get(0).getItem().copy(); drops.get(0).discard();
                    if (i == 0) mined = drop; else mined.grow(drop.getCount());
                }
                h.setBlock(mine.above(), Blocks.AIR); h.setBlock(mine, Blocks.AIR);
                h.assertTrue(stone.getDamageValue() == 4 && mined.getCount() == 4, "Pay four mining hits");
            }
        }
        var r = new Route();
        r.at(1, () -> { r.mine(); r.use(new ItemStack(Items.MUD)); });
        r.at(3, () -> { r.use(ItemStack.EMPTY); r.stage("WET_POT"); });
        r.at(210, () -> { r.stage("DRY_POT"); r.use(new ItemStack(Items.OAK_LOG)); r.stage("FIRE_POT"); });
        r.at(580, () -> { r.stage("POT"); r.use(ItemStack.EMPTY); r.stage("EMPTY"); });
        r.at(582, () -> { var stack = r.take(s -> s.is(pot().getItem())); r.potBefore = stack.copy(); r.use(stack); });
        r.at(584, () -> { var ordinary = new ItemStack(Items.GRAVEL, 4); r.use(ordinary); r.stage("LOADED"); h.assertTrue(ordinary.getCount() == 4, "Ordinary gravel stays intact"); });
        r.at(586, () -> { r.use(r.mined); r.stage("PLACER_DRY"); h.assertTrue(r.mined.isEmpty(), "Pay exactly four blocks"); });
        r.at(588, () -> { var logs = new ItemStack(Items.OAK_LOG, 3); r.use(logs); r.stage("PLACER_DRY"); h.assertTrue(logs.getCount() == 3, "No crossing into charring"); });
        r.at(590, () -> { var stack = r.take(CassiteritePlacer::water); r.waterBefore = stack.copy(); r.use(stack); r.stage("PLACER_WET"); });
        for (int i = 0; i < 8; i++) r.at(592 + i * 4, () -> r.use(ItemStack.EMPTY));
        r.at(594, () -> {
            hearth.load(hearth.saveWithoutMetadata()); r.use(ItemStack.EMPTY); r.use(ItemStack.EMPTY);
            h.assertTrue(hearth.saveWithoutMetadata().getInt("Progress") == 1, "Wash cooldown survives reload and repeat use");
        });
        r.at(622, () -> { r.stage("PLACER_DONE"); hearth.load(hearth.saveWithoutMetadata()); r.use(ItemStack.EMPTY); r.stage("EMPTY"); });
        r.at(624, () -> {
            h.assertTrue(inv.items.stream().filter(s -> ItemStack.matches(s, r.waterBefore)).count() == 1
                    && inv.items.stream().filter(s -> ItemStack.matches(s, r.potBefore)).count() == 1
                    && inv.items.stream().filter(s -> HearthCopper.read(s).equals(quartz())).count() == 1, "One pot, settled water and original quartz lot");
            r.use(r.take(TinBeneficiationProcess::accepts)); r.stage("TIN_GRIT");
        });
        for (int i = 0; i < 16; i++) r.at(626 + i * 4, () -> r.use(ItemStack.EMPTY));
        r.at(689, () -> { r.stage("TIN_SORTED"); r.use(r.take(s -> ItemStack.matches(s, r.potBefore))); });
        r.at(691, () -> r.use(r.take(HearthMaterials::sand)));
        r.at(693, () -> { r.use(new ItemStack(Items.CHARCOAL)); r.stage("TIN_FIRE"); });
        var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
        r.at(695, () -> r.use(tube));
        for (int i = 1; i < 5; i++) r.at(695 + 68 * i, () -> r.use(r.take(s -> s.is(tube.getItem()))));
        r.at(1034, () -> { r.stage("TIN_LIQUID"); r.use(new ItemStack(Items.STICK)); });
        r.at(1140, () -> { r.stage("TIN_CAST"); r.use(ItemStack.EMPTY); });
        r.at(1142, () -> {
            h.assertTrue(inv.countItem(TinBronzeContent.TIN_INGOT.get()) == 1
                    && inv.items.stream().anyMatch(s -> HearthCopper.read(s).equals(TinBeneficiationMaterials.tailingsLedger()))
                    && inv.items.stream().anyMatch(s -> HearthCopper.read(s).totalMicrograms() == 45_213_000_000L)
                    && inv.items.stream().anyMatch(s -> HearthCopper.read(s).totalMicrograms() == 66_065_000_000L), "Tin heel, oxide and dry tails");
            r.use(new ItemStack(Items.COPPER_INGOT));
        });
        r.at(1144, () -> r.use(r.take(s -> ItemStack.matches(s, r.potBefore))));
        r.at(1146, () -> r.use(r.take(HearthMaterials::sand)));
        r.at(1148, () -> { r.use(new ItemStack(Items.CHARCOAL)); r.stage("ALLOY_FIRE"); });
        for (int i = 0; i < 4; i++) r.at(1150 + 68 * i, () -> r.use(r.take(s -> s.is(tube.getItem()))));
        r.at(1420, () -> { r.stage("ALLOY_HOT"); r.use(r.take(HearthBronze::tin)); r.stage("ALLOY_MIX"); });
        r.at(1422, () -> r.use(r.take(s -> s.is(tube.getItem()))));
        r.at(1486, () -> { r.stage("ALLOY_LIQUID"); r.use(r.take(s -> s.is(Items.STICK))); });
        r.at(1595, () -> {
            try (group) {
                r.stage("ALLOY_CAST"); r.use(ItemStack.EMPTY); r.stage("EMPTY");
                h.assertTrue(inv.countItem(TinBronzeContent.BRONZE_ROD_BLANK.get()) == 4 && inv.countItem(TinBronzeContent.TIN_INGOT.get()) == 0
                        && inv.items.stream().anyMatch(s -> HearthCopper.read(s).equals(TinBronzeMaterials.bronze(112_000_000_000L)))
                        && inv.items.stream().filter(s -> ItemStack.matches(s, r.waterBefore)).count() == 1
                        && inv.items.stream().filter(s -> ItemStack.matches(s, r.potBefore)).count() == 1,
                        "Smelted river tin becomes four bronze blanks and one measured heel");
            }
            System.out.println("RIVER_PASS bronze enabled=" + PrimitiveStartConfig.enabled());
            h.succeed();
        });
    }
}
