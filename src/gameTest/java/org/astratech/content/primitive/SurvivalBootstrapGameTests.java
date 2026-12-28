package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.ModContent;

/** Dedicated enabled-opening run. Each natural block is supplied once at a finite, counted source site. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SurvivalBootstrapGameTests {
    @GameTest(template = "empty", batch = "survival_bootstrap_proof", timeoutTicks = BootstrapStock.TIMEOUT)
    public static void rawMaterialsThroughPoweredDistillation(GameTestHelper h) {
        var players = new GameTestPlayers(h);
        try {
            var route = new Route(h, players);
            route.gatherAndLight();
            route.fireLinings();
            route.potteryAndCharcoal();
            route.copperTinAndBronze();
            route.ironAndSteel();
            route.powerAndWater();
            route.after(2, route::balance);
            route.start();
        } catch (RuntimeException | Error failure) { players.close(); throw failure; }
    }

    private static final class Route extends BootstrapPower {
        final net.minecraft.core.BlockPos PATCH = SOURCE.west();
        final Item core = PrimitiveStartContent.KNAPPING_CORE.get(), edge = PrimitiveStartContent.STONE_CUTTING_EDGE.get();
        final Item flakes = PrimitiveStartContent.STONE_FLAKES.get(), fibre = PrimitiveStartContent.PLANT_FIBRE.get();
        final Item cord = PrimitiveStartContent.PLANT_CORD.get(), axe = PrimitiveStartContent.HAFTED_STONE_AXE.get();
        final Item stone = PrimitiveStartContent.STONE_HAMMER.get(), copperHammer = PrimitiveStartContent.COPPER_HAMMER.get();
        final Item pick = PrimitiveStartContent.BRONZE_PICK.get(), forge = PrimitiveStartContent.FORGE_HAMMER.get();
        final Item drill = PrimitiveStartContent.FIRE_DRILL.get(), pot = PrimitiveStartContent.CLAY_RETORT.get();
        final Item tube = PrimitiveStartContent.CLAY_TUYERE.get(), hearth = PrimitiveStartContent.HEARTH_ITEM.get();
        final Item mix = ModContent.LINING_MIX.get(), fired = ModContent.FIRED_LINING.get();
        final Item cuprite = MineralDeposits.deposits().stream().filter(r -> r.key().equals("cuprite"))
                .findFirst().orElseThrow().stack().getItem();
        final Item tinOre = TinBeneficiationContent.CASSITERITE_ORE_ITEM.get(), tin = TinBronzeContent.TIN_INGOT.get();
        final Item blank = TinBronzeContent.BRONZE_ROD_BLANK.get(), bronze = TinBronzeContent.BRONZE_ROD.get();
        final Item ironOre = SteelContent.HEMATITE_ORE_ITEM.get(), steel = SteelContent.STEEL_INGOT.get();
        final Item furnace = PrimitiveStartContent.BLOOMERY_ITEM.get();
        MaterialLedger sandUnit, mould;
        int drafts, heatDrafts;

        Route(GameTestHelper h, GameTestPlayers players) { super(h, players); }

        void natural(Block source, Item result, int n) {
            after(4, () -> {
                require(h.getBlockState(PATCH).isAir(), "Previous sampling site occupied");
                if (source == Blocks.GRASS) h.setBlock(PATCH.below(), Blocks.DIRT);
                h.setBlock(PATCH, source);
                var reward = collect(PATCH, true);
                require(h.getBlockState(PATCH).isAir() && reward.size() == 1 && reward.get(0).is(result)
                        && reward.get(0).getCount() == n, "Finite natural gathering from " + source);
                credit(reward.get(0));
            });
        }

        void handle(Item head, Item tool) {
            hand(cord, 1, fibre, fibre, null, fibre);
            hand(tool, 1, head, cord, null, Items.STICK);
        }

        void gatherAndLight() {
            after(1, () -> {
                phase("empty hands");
                h.setBlock(SOURCE, Blocks.OAK_LOG);
                require(!player.gameMode.destroyBlock(pos(SOURCE)) && h.getBlockState(SOURCE).is(Blocks.OAK_LOG),
                        "A bare hand cannot supply the first log");
            });
            // Keep the blocked tree in place while gathering from an adjacent natural patch.
            for (int i = 0; i < 2; i++) natural(Blocks.GRAVEL, core, 4);
            for (int i = 0; i < 9; i++) natural(Blocks.GRASS, fibre, 2);
            for (int i = 0; i < 13; i++) natural(Blocks.OAK_LEAVES, Items.STICK, 1);
            for (int i = 1; i <= 5; i++) {
                int piece = i;
                after(10, () -> {
                    phase("knapping " + piece);
                    hold(take(core));
                    player.setItemInHand(InteractionHand.OFF_HAND, take(core));
                    click(ROCK);
                });
                after(10, () -> click(ROCK));
                after(10, () -> click(ROCK));
                after(10, () -> {
                    click(ROCK);
                    require(player.getOffhandItem().is(core) && player.getOffhandItem().getCount() == 1, "Recover hammerstone");
                    unload();
                    exact(core, 8 - piece);
                    exact(flakes, piece);
                    exact(edge, piece);
                    checkpoint("knap " + piece, false);
                });
            }
            after(5, () -> {
                phase("two stone axes");
                handle(edge, axe);
                handle(edge, axe);
                handle(core, stone);
                hand(hearth, 1, flakes, flakes);
                hand(drill, 1, Items.STICK, null, null, Items.STICK);
                checkpoint("stone tools", true);
                dig(SOURCE, axe, Items.OAK_LOG, 1, true);
            });
            for (int i = 1; i < 183; i++) mine(Blocks.OAK_LOG, axe, Items.OAK_LOG, 1);
            for (int i = 0; i < 5; i++) {
                mine(Blocks.MUD, null, Items.MUD, 1);
                mine(Blocks.CLAY, null, Items.CLAY_BALL, 4);
            }
            for (int i = 0; i < 9; i++) mine(Blocks.SAND, null, Items.SAND, 1);
            mine(Blocks.STONE, stone, Items.COBBLESTONE, 1);
            after(4, () -> {
                phase("campfire");
                wear(axe, 91, 92);
                exact(Items.OAK_LOG, 183);
                hand(Items.OAK_PLANKS, 4, Items.OAK_LOG);
                var board = Items.OAK_PLANKS;
                hand(Items.CRAFTING_TABLE, 1, board, board, board, board);
                place(TABLE, Items.CRAFTING_TABLE);
                hand(Items.LEVER, 1, Items.STICK, null, Items.COBBLESTONE);
                table(Items.CAMPFIRE, null, Items.STICK, null, Items.STICK, null, Items.STICK,
                        Items.OAK_LOG, Items.OAK_LOG, Items.OAK_LOG);
                place(FIRE, Items.CAMPFIRE);
                require(!lit(), "Survival placement starts cold");
                checkpoint("before ignition", true);
                hold(take(drill));
                lookAtFire();
                click(FIRE);
                require(player.isUsingItem(), "Start the real held-use fire drill");
            });
            after(99, () -> require(!lit() && player.getMainHandItem().getDamageValue() == 0, "No early ignition"));
            after(12, () -> {
                require(lit() && !player.isUsingItem(), "Ignite once after the full held use");
                unload();
                wear(drill, 1);
                checkpoint("lit campfire", true);
            });
        }

        boolean lit() { return h.getBlockState(FIRE).getValue(CampfireBlock.LIT); }

        void checkFiring(int elapsed) {
            var camp = (CampfireBlockEntity) h.getLevel().getBlockEntity(pos(FIRE));
            require(lit() && camp.getItems().size() == 4, "Lit campfire with four slots");
            var tag = camp.saveWithoutMetadata();
            int[] progress = tag.getIntArray("CookingTimes");
            int[] required = tag.getIntArray("CookingTotalTimes");
            require(progress.length == 4 && java.util.Arrays.equals(required, new int[]{200, 200, 200, 200}),
                    "Each lining must pay 200 ticks, got " + java.util.Arrays.toString(required));
            int expected = 0;
            for (int n = 0; n < 4; n++) {
                int age = elapsed + (3 - n) * 4;
                var item = camp.getItems().get(n);
                require(progress[n] == Math.min(age, 200),
                        "Wrong progress at " + elapsed + " ticks: " + java.util.Arrays.toString(progress));
                require(age >= 200 ? item.isEmpty() : item.is(mix) && item.getCount() == 1,
                        "Lining slot " + n + " disagrees with elapsed time " + age);
                if (age >= 200) expected++;
            }
            var box = new net.minecraft.world.phys.AABB(pos(FIRE)).inflate(2.5);
            var drops = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box,
                    e -> e.getItem().is(fired));
            int produced = drops.stream().mapToInt(e -> e.getItem().getCount()).sum()
                    + player.getInventory().countItem(fired);
            require(produced == expected, "At " + elapsed + " expected " + expected + " fired linings, got " + produced);
        }

        void fireLinings() {
            for (int i = 1; i <= 9; i++) {
                int batch = i;
                after(4, () -> {
                    phase("fired lining " + batch);
                    hand(mix, 4, Items.CLAY_BALL, Items.CLAY_BALL, Items.SAND);
                });
                for (int n = 0; n < 4; n++) after(4, () -> spend(FIRE, take(mix)));
                after(1, () -> checkFiring(1));
                // The first slot is 12 ticks ahead. Check each one just before and at completion.
                for (int n = 0; n < 4; n++) {
                    int elapsed = 188 + 4 * n;
                    after(n == 0 ? 186 : 3, () -> checkFiring(elapsed - 1));
                    after(1, () -> checkFiring(elapsed));
                }
                after(14, () -> {
                    pickup(FIRE, fired, 4, 2.5);
                    unload();
                    hand(brick, 1, fired, fired, fired, fired);
                    exact(brick, batch);
                    exact(mix, 0);
                    exact(fired, 0);
                    LOG.info("LINING_TIMING batch={} ticks=200 spacing=4 slots=4 fired=4 bricks={}", batch, batch);
                    checkpoint("lining " + batch, batch == 9);
                });
            }
            after(4, () -> {
                exact(Items.CLAY_BALL, 2);
                exact(Items.SAND, 0);
                place(WORK, hearth);
                stage("EMPTY");
            });
        }

        CompoundTag stage(String expected) {
            var tag = h.getLevel().getBlockEntity(pos(WORK)).saveWithoutMetadata();
            String actual = tag.getString(tag.contains("Hearth") ? "Hearth" : "Stage");
            require(actual.equals(expected), "Expected " + expected + " got " + actual + " progress=" + tag.getInt("Progress")
                    + " draft=" + tag.getInt("Draft") + " blows=" + tag.getInt("Blows"));
            return tag;
        }

        // The saved copies are evidence only. Every collected unit must have existed in exactly one output slot.
        List<ItemStack> recover(String ready, Item item, int units) {
            var tag = stage(ready);
            var slots = NonNullList.withSize(tag.contains("Hearth") ? 9 : 8, ItemStack.EMPTY);
            ContainerHelper.loadAllItems(tag, slots);
            var pending = new ArrayList<>(slots.stream().filter(s -> !s.isEmpty()).toList());
            var outputs = collect(WORK, false);
            for (var s : outputs) {
                for (int i = 0; i < s.getCount(); i++) {
                    var match = pending.stream().filter(o -> ItemStack.isSameItemSameTags(o, s)).findFirst().orElseThrow();
                    match.shrink(1);
                    if (match.isEmpty()) pending.remove(match);
                }
            }
            require(pending.isEmpty() && stage("EMPTY").getList("Items", 10).isEmpty(), "Transfer all paid lots once");
            require(outputs.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum() == units, "Unexpected yield of " + item);
            return outputs;
        }

        void load(Item item, int count, String target) {
            after(4, () -> {
                spend(WORK, take(item, count));
                stage(target);
            });
        }

        void blast(String active, int times, String target) {
            for (int i = 0; i < times; i++) {
                int n = i;
                after(i == 0 ? 4 : 64, () -> {
                    var before = stage(active);
                    require(before.getInt("Progress") == 60 * n && before.getInt("Draft") == 0, "No passive draft in " + active);
                    tool(WORK, tube, 0);
                    require(stage(active).getInt("Draft") == 60, "One paid tuyere use");
                    drafts++;
                });
            }
            after(64, () -> stage(target));
        }

        void potteryAndCharcoal() {
            for (int i = 1; i <= 5; i++) {
                int batch = i;
                boolean nozzle = i > 3;
                after(4, () -> {
                    phase("pottery " + batch);
                    var mud = take(Items.MUD);
                    var plan = HearthMaterials.dry(mud).orElseThrow();
                    sandUnit = plan.sand().divideExact(21);
                    boilerWater = plan.water();
                    spend(WORK, mud);
                    stage("MUD");
                });
                after(4, () -> {
                    if (nozzle) tool(WORK, Items.STICK, 0); else require(collect(WORK, false).isEmpty(), "Shape an empty pot");
                    stage(nozzle ? "WET_TUBE" : "WET_POT");
                });
                after(196, () -> stage(nozzle ? "WET_TUBE" : "WET_POT"));
                after(8, () -> {
                    stage(nozzle ? "DRY_TUBE" : "DRY_POT");
                    spend(WORK, take(Items.OAK_LOG));
                    atmosphere(HearthMaterials.oxygen());
                    stage(nozzle ? "FIRE_TUBE" : "FIRE_POT");
                });
                after(356, () -> stage(nozzle ? "FIRE_TUBE" : "FIRE_POT"));
                after(8, () -> {
                    var out = recover(nozzle ? "TUBE" : "POT", nozzle ? tube : pot, 1);
                    require(out.stream().anyMatch(s -> HearthCopper.read(s).equals(boilerWater))
                            && out.stream().anyMatch(s -> HearthCopper.read(s).equals(sandUnit.times(21))), "Recover mud water and sand");
                    checkpoint("pottery " + batch, batch == 5);
                });
            }
            after(4, () -> {
                exact(pot, 3);
                exact(tube, 2);
                exact(Items.OAK_LOG, 174);
                table(furnace, pot, null, pot, null, tube, null, flakes, flakes, flakes);
                exact(pot, 1);
                exact(tube, 1);
                checkpoint("clay bloomery", true);
            });
            for (int i = 1; i <= 58; i++) {
                int batch = i;
                after(4, () -> {
                    phase("charcoal " + batch);
                    spend(WORK, take(pot));
                    stage("LOADED");
                });
                after(4, () -> spend(WORK, sand()));
                after(4, () -> {
                    spend(WORK, take(Items.OAK_LOG, 3));
                    atmosphere(HearthMaterials.oxygen());
                    stage("CHAR");
                });
                // Each real draft doubles at most sixty ticks. The fourth finishes the last fraction of the 480-tick job.
                for (int j = 0; j < 4; j++) after(j == 0 ? 4 : 64, () -> {
                    require(stage("CHAR").getInt("Draft") == 0, "Wait for the previous draft");
                    tool(WORK, tube, 0);
                    require(stage("CHAR").getInt("Draft") == 60, "Pay one charcoal draft");
                    heatDrafts++;
                });
                after(64, () -> {
                    var out = recover("COOLED", Items.CHARCOAL, 1);
                    require(out.stream().anyMatch(HearthCopper::fuel), "Unmodified whole charcoal");
                    exact(pot, 1);
                    exact(tube, 1);
                    exact(Items.CHARCOAL, batch);
                    exact(Items.OAK_LOG, (58 - batch) * 3);
                    require(lots(HearthMaterials::sand).equals(sandUnit.times(105 - batch)), "Pay one mixed-sand cut per retort");
                    checkpoint("charcoal " + batch, batch % 10 == 0 || batch == 58);
                });
                if (i % 7 == 0 || i == 58) foodBreak();
            }
        }

        void mould(String prefix, String loaded, String filled, String burning) {
            load(pot, 1, loaded);
            after(4, () -> {
                var actual = sand();
                mould = ImpurityMaterials.requireContents(actual);
                spend(WORK, actual);
                stage(filled);
            });
            after(4, () -> {
                spend(WORK, take(Items.CHARCOAL));
                atmosphere(HearthCopper.AIR);
                stage(burning);
            });
            blast(burning, prefix.equals("TIN_") ? 5 : 4, prefix.equals("ALLOY_") ? "ALLOY_HOT" : prefix + "LIQUID");
            if (prefix.equals("ALLOY_")) {
                load(tin, 1, "ALLOY_MIX");
                blast("ALLOY_MIX", 1, "ALLOY_LIQUID");
            }
            after(4, () -> {
                tool(WORK, Items.STICK, 0);
                stage(prefix + "COOL");
            });
            after(96, () -> stage(prefix + "COOL"));
            after(8, () -> {
                var out = recover(prefix + "CAST", prefix.equals("ALLOY_") ? blank : prefix.equals("TIN_") ? tin : Items.COPPER_INGOT,
                        prefix.equals("ALLOY_") ? 4 : 1);
                require(out.stream().anyMatch(s -> HearthCopper.read(s).equals(mould)) && lots(HearthMaterials::sand).equals(sandUnit.times(47)),
                        "Keep the original sand mould and temper reserve");
                exact(pot, 1);
                exact(tube, 1);
                checkpoint(prefix + "casting", true);
            });
        }

        void copperTinAndBronze() {
            for (int i = 1; i <= 9; i++) {
                int batch = i;
                Item hammer = i == 1 ? stone : copperHammer;
                after(2, () -> phase("cuprite " + batch));
                for (int piece = 0; piece < 6; piece++) mine(((BlockItem) cuprite).getBlock(), hammer, cuprite, 1);
                load(cuprite, 6, "ORE");
                for (int n = 0; n < (i == 1 ? 3 : 1); n++) after(4, () -> tool(WORK, hammer, 1));
                after(4, () -> {
                    stage("BROKEN");
                    require(collect(WORK, false).isEmpty(), "Keep the sorted ore and rejects on the hearth");
                    stage("SORTED");
                });
                mould("", "CRUCIBLE", "MOULD", "SMELT");
                after(4, () -> {
                    if (batch == 1) handle(Items.COPPER_INGOT, copperHammer);
                    exact(Items.COPPER_INGOT, batch - 1);
                    exact(Items.CHARCOAL, 58 - batch);
                    wear(copperHammer, (batch - 1) * 7);
                });
                if (i % 3 == 0) foodBreak();
            }
            after(2, () -> phase("cassiterite"));
            mine(TinBeneficiationContent.CASSITERITE_ORE.get(), copperHammer, tinOre, 1);
            load(tinOre, 1, "TIN_ORE");
            after(4, () -> tool(WORK, copperHammer, 1));
            for (int i = 0; i < 16; i++) {
                int n = i;
                after(5, () -> {
                    require(stage("TIN_GRIT").getInt("Progress") == n && collect(WORK, false).isEmpty(), "Tin sieve stroke " + n);
                });
            }
            after(4, () -> stage("TIN_SORTED"));
            mould("TIN_", "TIN_POT", "TIN_MOULD", "TIN_FIRE");
            after(4, () -> phase("bronze"));
            load(Items.COPPER_INGOT, 1, "ALLOY_CU");
            mould("ALLOY_", "ALLOY_POT", "ALLOY_MOULD", "ALLOY_FIRE");
            load(blank, 1, "BLANK");
            for (int i = 0; i < 3; i++) after(4, () -> tool(WORK, copperHammer, 1));
            after(4, () -> {
                recover("ROD", bronze, 1);
                handle(bronze, pick);
                exact(blank, 3);
                exact(Items.COPPER_INGOT, 7);
                exact(Items.CHARCOAL, 47);
                wear(copperHammer, 61);
                checkpoint("working bronze pick", true);
            });
            foodBreak();
            dismantle(WORK, pick, hearth);
            after(4, () -> {
                exact(hearth, 1);
                require(lit(), "Reuse the lit campfire");
                place(WORK, furnace);
                stage("EMPTY");
                checkpoint("change to shaft furnace", true);
            });
        }

        void fuel(int amount, String heating) {
            after(4, () -> {
                spend(WORK, take(Items.CHARCOAL, amount));
                atmosphere(HearthCopper.AIR.times(amount));
                stage(heating);
            });
        }

        void hammer(Item tool, String target) {
            for (int i = 0; i < 6; i++) {
                int n = i;
                after(6, () -> {
                    require(stage(target).getInt("Blows") == n, "Work the paid heat in order, blow " + n);
                    tool(WORK, tool, 1);
                });
            }
        }

        void ironAndSteel() {
            for (int i = 1; i <= 14; i++) {
                int n = i;
                after(2, () -> phase("hematite " + n));
                mine(SteelContent.HEMATITE_ORE.get(), pick, ironOre, 1);
                load(ironOre, 1, "ORE");
                after(4, () -> {
                    tool(WORK, pick, 1);
                    stage("BROKEN");
                });
                after(4, () -> {
                    require(collect(WORK, false).isEmpty(), "Keep iron concentrate and tailings");
                    stage("SORTED");
                });
                fuel(3, "REDUCE");
                blast("REDUCE", 8, "HOT");
                hammer(i == 1 ? stone : forge, "HOT");
                after(6, () -> {
                    recover("DONE", Items.IRON_INGOT, 1);
                    if (n == 1) handle(Items.IRON_INGOT, forge);
                    wear(forge, 6 * (n - 1));
                    wear(pick, 1 + 2 * n);
                    exact(Items.IRON_INGOT, n - 1);
                    exact(Items.CHARCOAL, 47 - 3 * n);
                    checkpoint("iron " + n, n == 1 || n % 4 == 0 || n == 14);
                });
                if (i % 2 == 0) foodBreak();
            }
            for (int i = 1; i <= 2; i++) {
                int n = i;
                after(2, () -> phase("carburizing " + n));
                load(Items.IRON_INGOT, 1, "IRON");
                load(pot, 1, "PACKED");
                fuel(1, "CARBURIZE");
                blast("CARBURIZE", 6, "DONE");
                after(4, () -> {
                    recover("DONE", steel, 1);
                    exact(pot, 1);
                    exact(steel, 1);
                    checkpoint("steel " + n, true);
                    phase("hot forging " + n);
                });
                load(steel, 1, "STEEL");
                fuel(1, "HEAT_STEEL");
                blast("HEAT_STEEL", 2, "HOT_STEEL");
                hammer(forge, "HOT_STEEL");
                after(6, () -> {
                    var inventory = recover("DONE", frame, 1);
                    require(inventory.stream().anyMatch(SteelForgingProcess::isProduct), "Keep the precise forged steel lot");
                    exact(frame, n);
                    exact(Items.CHARCOAL, 5 - 2 * n);
                    wear(forge, 78 + 6 * n);
                    checkpoint("forged frame " + n, true);
                });
            }
            foodBreak();
            after(4, () -> {
                exact(Items.IRON_INGOT, 11);
                exact(Items.COPPER_INGOT, 7);
                exact(frame, 2);
                exact(Items.CHARCOAL, 1);
                exact(brick, 9);
                exact(Items.STICK, 1);
                exact(pot, 1);
                exact(tube, 1);
                require(drafts == 9 * 4 + 5 + 5 + 14 * 8 + 2 * 8 && heatDrafts == 58 * 4,
                        "Tuyere covers all hot stages, charcoal=" + heatDrafts + " metals=" + drafts);
                checkpoint("workshop handoff", true);
            });
        }

        void balance() {
            phase("final balance");
            sourceCount(core, 8);
            sourceCount(fibre, 18);
            sourceCount(Items.STICK, 13);
            sourceCount(Items.OAK_LOG, 183);
            sourceCount(Items.CLAY_BALL, 20);
            sourceCount(Items.SAND, 9);
            sourceCount(Items.MUD, 5);
            sourceCount(Items.COBBLESTONE, 1);
            sourceCount(cuprite, 54);
            sourceCount(tinOre, 1);
            sourceCount(ironOre, 14);
            for (var item : List.of(Items.OAK_LOG, Items.OAK_PLANKS, Items.COBBLESTONE, Items.MUD, Items.SAND, cuprite,
                    tinOre, ironOre, Items.IRON_INGOT, Items.COPPER_INGOT, Items.CHARCOAL, tin, bronze, steel, frame,
                    fibre, cord, flakes, mix, fired, brick, ironPlate, copperPlate, wire, furnace)) exact(item, 0);
            exact(Items.CLAY_BALL, 2);
            exact(Items.STICK, 1);
            exact(Items.LEVER, 1);
            exact(hearth, 1);
            exact(pressItem, 1);
            exact(rod, 1);
            exact(pot, 1);
            exact(tube, 1);
            exact(edge, 3);
            exact(core, 2);
            exact(blank, 3);
            wear(drill, 1);
            wear(axe, 91, 92);
            wear(stone, 16); // One stone, six cuprite, three crushing blows and the first six bloom blows.
            wear(copperHammer, 61);
            wear(pick, 30); // Hearth, fourteen hematite blocks and fourteen blows, removal of the press.
            wear(forge, 90);
            require(lit() && stage("EMPTY").getList("Items", 10).isEmpty(), "Lit campfire and empty shaft remain reusable");
            require(lots(HearthMaterials::sand).equals(sandUnit.times(47)), "All surplus mixed sand retained");
            require(lots(s -> ImpurityMaterials.contents(s).filter(boilerWater::equals).isPresent()).equals(boilerWater.times(4)),
                    "Four unspent mud water lots remain identical");
            LOG.info("BOOTSTRAP fired=36 bricks=9 pots=3 tubes=2 charcoal=58 mixed_sand_left=47 cu=9 sn=1 fe=14 frames=2 "
                    + "charcoal_drafts={} metal_drafts={} bloom_blows=84 steel_blows=12", heatDrafts, drafts);
            finish(HearthMaterials.oxygen().times(63).plus(HearthCopper.AIR.times(57)).plus(engine.importedAirLedger()));
        }
    }
}
