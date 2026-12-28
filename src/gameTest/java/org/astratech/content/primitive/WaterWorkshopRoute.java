package org.astratech.content.primitive;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.content.waterpower.WaterPowerContent;
import org.astratech.content.waterpower.WaterWheelBlock;
import org.astratech.content.waterpower.WaterWheelBlockEntity;
import org.astratech.content.waterpower.WaterWheelFlow;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** The original mountain route and its river variant share all downstream orders and accounting. */
class WaterWorkshopRoute extends BootstrapPower {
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

    WaterWorkshopRoute(GameTestHelper h, GameTestPlayers players) { super(h, players); }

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
        for (int i = 0; i < 11; i++) natural(Blocks.GRASS, fibre, 2);
        for (int i = 0; i < 14; i++) natural(Blocks.OAK_LEAVES, Items.STICK, 1);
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
            phase("three stone axes");
            handle(edge, axe);
            handle(edge, axe);
            handle(edge, axe);
            handle(core, stone);
            hand(hearth, 1, flakes, flakes);
            hand(drill, 1, Items.STICK, null, null, Items.STICK);
            checkpoint("stone tools", true);
            dig(SOURCE, axe, Items.OAK_LOG, 1, true);
        });
        for (int i = 1; i < 224; i++) mine(Blocks.OAK_LOG, axe, Items.OAK_LOG, 1);
        soilAndClay();
        for (int i = 0; i < 2; i++) mine(Blocks.CLAY, null, Items.CLAY_BALL, 4);
        for (int i = 0; i < 14; i++) mine(Blocks.SAND, null, Items.SAND, 1);
        mine(Blocks.STONE, stone, Items.COBBLESTONE, 1);
        after(4, () -> {
            phase("campfire");
            wear(axe, 74, 75, 75);
            exact(Items.OAK_LOG, 224);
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
        prepareSoil();
        for (int i = 1; i <= 10; i++) {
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
                checkpoint("lining " + batch, batch == 10);
            });
        }
        after(4, () -> {
            exact(Items.CLAY_BALL, 8);
            exact(Items.SAND, 4);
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
            exact(Items.OAK_LOG, 213 + reserveLogs());
            table(furnace, pot, null, pot, null, tube, null, flakes, flakes, flakes);
            exact(pot, 1);
            exact(tube, 1);
            checkpoint("clay bloomery", true);
        });
        makeCharcoal();
    }

    // Defaults retain the original 71 individual firings for both legacy routes.
    int charcoalYield() { return 71; }
    int woodLeft() { return 0; }
    int expectedHeatDrafts() { return 71 * 4; }
    MaterialLedger retortAir() { return HearthMaterials.oxygen().times(71); }
    void makeCharcoal() {
        for (int i = 1; i <= 71; i++) {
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
                exact(Items.OAK_LOG, (71 - batch) * 3 + reserveLogs());
                require(lots(HearthMaterials::sand).equals(sandUnit.times(105 - batch)), "Pay one mixed-sand cut per retort");
                checkpoint("charcoal " + batch, batch % 10 == 0 || batch == 71);
            });
            if (i % 7 == 0 || i == 71) foodBreak();
        }
    }

    void burn(int amount, String stage) { spend(WORK, take(Items.CHARCOAL, amount)); }

    void mould(String prefix, String loaded, String filled, String burning) {
        load(pot, 1, loaded);
        after(4, () -> {
            var actual = sand();
            mould = ImpurityMaterials.requireContents(actual);
            spend(WORK, actual);
            stage(filled);
        });
        after(4, () -> {
            burn(1, burning);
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
            require(out.stream().anyMatch(s -> HearthCopper.read(s).equals(mould)) && lots(HearthMaterials::sand).equals(sandUnit.times(105 - charcoalYield())),
                    "Keep the original sand mould and temper reserve");
            exact(pot, 1);
            exact(tube, 1);
            checkpoint(prefix + "casting", true);
        });
    }

    void copperTinAndBronze() {
        for (int i = 1; i <= 8; i++) {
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
                exact(Items.CHARCOAL, charcoalYield() - batch);
                wear(copperHammer, (batch - 1) * 7);
            });
            if (i % 3 == 0) foodBreak();
        }
        loadTinGrit();
        for (int i = 0; i < 16; i++) {
            int n = i;
            after(5, () -> {
                require(stage("TIN_GRIT").getInt("Progress") == n && collect(WORK, false).isEmpty(), "Tin sieve stroke " + n);
                observeSieve(n + 1);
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
            exact(Items.COPPER_INGOT, 6);
            exact(Items.CHARCOAL, charcoalYield() - 10);
            wear(copperHammer, copperWear());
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
            burn(amount, heating);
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
        for (int i = 1; i <= 19; i++) {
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
                exact(Items.CHARCOAL, charcoalYield() - 10 - 3 * n);
                checkpoint("iron " + n, n == 1 || n % 4 == 0 || n == 19);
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
                exact(Items.CHARCOAL, charcoalYield() - 67 - 2 * n);
                wear(forge, 108 + 6 * n);
                checkpoint("forged frame " + n, true);
            });
        }
        foodBreak();
        after(4, () -> {
            exact(Items.IRON_INGOT, 16);
            exact(Items.COPPER_INGOT, 6);
            exact(frame, 2);
            exact(Items.CHARCOAL, charcoalYield() - 71);
            exact(brick, 10);
            exact(Items.STICK, 1);
            exact(pot, 1);
            exact(tube, 1);
            require(drafts == 8 * 4 + 5 + 5 + 19 * 8 + 2 * 8 && heatDrafts == expectedHeatDrafts(),
                    "Tuyere covers all hot stages, charcoal=" + heatDrafts + " metals=" + drafts);
            checkpoint("workshop handoff", true);
        });
    }

    private static final BlockPos HUB = new BlockPos(2, 3, 1), DRIVE = HUB.south(), SINK = DRIVE.south();
    private static final BlockPos FILTER = new BlockPos(5, 2, 4), RESERVE = new BlockPos(2, 2, 5);
    private static final int DIRECT = 150, DISTILL = 34, WORKSHOP = 1787, PAYMENT = 21_440;
    private final Item wheelItem = WaterPowerContent.WATER_WHEEL.get().asItem();
    final Item ironRod = EngineeringItems.IRON_ROD.get();
    final Item workstation = EngineeringComponentContent.COMPONENT_WORKSTATION.get().asItem();
    final Item greenD = EngineeringComponentContent.GREEN_DIAPHRAGM.get(), greenV = EngineeringComponentContent.GREEN_VESSEL.get();
    final Item firedD = EngineeringComponentContent.FIRED_DIAPHRAGM.get(), firedV = EngineeringComponentContent.FIRED_VESSEL.get();
    final Item checkedD = EngineeringComponentContent.CERAMIC_DIAPHRAGM.get(), checkedV = EngineeringComponentContent.CERAMIC_VESSEL.get();
    final Item filter = MaterialBlocks.FILTER_HOUSING.get().asItem(), carrier = PrecisionContent.EMPTY_CARRIER.get();
    private FormingBlockEntity press;
    private FormingMenu menu;
    private MaterialComposition formingInput;
    private int handStrokes, pulses, paid, advances;
    private WaterWheelBlockEntity wheel;
    private long last = Long.MIN_VALUE, clock;
    private boolean blocked;
    private NativePowerBlockEntity generator;
    private WaterPurificationBlockEntity purifier;
    private ComponentWorkstationBlockEntity station;
    private NaturalWaterBatch draw;
    private IEnergyStorage oldInput;
    private MaterialLedger distilled;

    // Same menu path as BootstrapPower. Each mechanical load is a real input stack.
    private void openPress() {
        click(DRIVE);
        require(player.containerMenu instanceof FormingMenu, "Open the actual player-facing forming menu");
        menu = (FormingMenu) player.containerMenu;
        require(menu.press() == press && menu.stillValid(player) && menu.getCarried().isEmpty(), "Live forming menu");
    }

    private void loadPress(String mode, Item source, int units) {
        openPress();
        var recipes = menu.recipes();
        for (int i = 0; i < recipes.size(); i++) {
            if (!recipes.get(i).id().toString().equals("astratech:forming/" + mode)) continue;
            require(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + i), "Select " + mode);
            var stock = take(source, units);
            formingInput = mass(stock);
            menu.setCarried(stock);
            menu.clicked(FormingBlockEntity.INPUT, 0, ClickType.PICKUP, player);
            require(menu.getCarried().isEmpty() && menu.status() == FormingMenu.READY && press.progress() == 0,
                    "Load actual stock for " + mode);
            return;
        }
        throw new IllegalStateException("Missing forming recipe " + mode);
    }

    private void extract(Item expected, int count) {
        require(press.progress() == 0 && press.energyStorage().getEnergyStored() == 0
                && !menu.getSlot(FormingBlockEntity.INPUT).hasItem(), "Forming was fully paid without electricity");
        menu.clicked(FormingBlockEntity.OUTPUT, 0, ClickType.PICKUP, player);
        var product = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        require(product.is(expected) && product.getCount() == count && mass(product).equals(formingInput)
                && !menu.getSlot(FormingBlockEntity.OUTPUT).hasItem(), "Exact forming yield of " + expected);
        player.closeContainer();
        keep(product);
        formingInput = null;
    }

    private void manual(String mode, Item source, int strokes, Item result, int count) {
        after(5, () -> {
            phase("manual " + mode);
            loadPress(mode, source, 1);
        });
        for (int i = 1; i <= strokes; i++) {
            int n = i;
            after(5, () -> {
                require(player.getOffhandItem().isEmpty() && menu.strokeMultiplier() == 1
                        && menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                        && !menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                        && press.progress() == n % strokes, "Single manual stroke " + n + " on " + mode);
                handStrokes++;
                if (n == strokes) {
                    extract(result, count);
                    checkpoint("manual " + mode, false);
                }
            });
        }
    }

    private IEnergyStorage energy(BlockPos site, Direction face) {
        return TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, pos(site), face);
    }

    private void terrain(BlockPos at) {
        require(h.getBlockState(at).isAir(), "Obstructed test terrain " + at);
        h.setBlock(at, Blocks.STONE);
    }

    // Dry, enclosed stone channel on the existing floor. No supplied work, fixture items or copied flow states.
    private void channel() {
        phase("bank and manual forming press");
        for (int x = 1; x <= 5; x++) for (int z : new int[]{0, 2}) {
            terrain(new BlockPos(x, 2, z));
            if (x == 3 || x == 4) for (int y = 3; y <= 5; y++) terrain(new BlockPos(x, y, z));
        }
        terrain(new BlockPos(0, 2, 1));
        terrain(new BlockPos(6, 2, 1));
        terrain(HUB.above(2));
        terrain(HUB.east(3).above(2));
        terrain(HUB.east(2).above());
        terrain(HUB.east(2));
        terrain(HUB.below());
        terrain(SINK.below());
        table(pressItem, Items.IRON_INGOT, Items.COPPER_INGOT, Items.IRON_INGOT,
                Items.IRON_INGOT, Items.COPPER_INGOT, Items.IRON_INGOT, brick, brick, brick);
        place(DRIVE, pressItem);
        press = TestStackData.getBlockEntity(h, DRIVE);
        require(press.facing() == Direction.SOUTH, "Press rear must touch the wheel");
        checkpoint("manual forming press", true);
    }

    private void installWheel() {
        phase("overshot wheel");
        Item plank = Items.OAK_PLANKS, iron = Items.IRON_INGOT;
        beforeWheel();
        table(shaft, null, rod, null, iron, rod, iron, null, rod, null);
        table(wheelItem, plank, plank, plank, iron, shaft, iron, plank, plank, plank);
        place(HUB, wheelItem);
        wheel = TestStackData.getBlockEntity(h, HUB);
        require(wheel.facing() == Direction.SOUTH && handStrokes == 10 && wheel.operational()
                && wheel.flowStatus() == WaterWheelFlow.Status.BLOCKED_WHEEL && energy(HUB, null) == null,
                "No direct electricity or power through an obstructed rim");
        h.setBlock(HUB.below(), Blocks.AIR);
        require(wheel.flowStatus() == WaterWheelFlow.Status.NO_HEAD, "Dry channel");
        h.setBlock(HUB.east(2).above(2), Blocks.WATER);
        exact(rod, 1);
        exact(Items.OAK_PLANKS, reservePlanks());
        checkpoint("wheel and one source", true);
    }

    private void gate(boolean stop) {
        require(blocked != stop && (stop ? h.getBlockState(HUB.west()).isAir() : h.getBlockState(HUB.west()).is(Blocks.STONE)),
                "Use the dry inspection point only");
        h.setBlock(HUB.west(), stop ? Blocks.STONE : Blocks.AIR);
        blocked = stop;
        require(wheel.flowStatus() == (blocked ? WaterWheelFlow.Status.BLOCKED_WHEEL : WaterWheelFlow.Status.READY),
                "Expected the still-flowing channel to respond immediately to the rim obstruction");
    }

    private long outputTick() {
        var saved = wheel.saveWithoutMetadata().getCompound("WaterWheel");
        require(saved.contains("LastOutputTick", 4) && wheel.operational(), "Live wheel output clock");
        return saved.getLong("LastOutputTick");
    }

    private void watch() {
        require(outputTick() == last && wheel.flowStatus() == WaterWheelFlow.Status.READY && !blocked,
                "No work in the preceding unloaded or obstructed interval");
        clock = h.getLevel().getGameTime();
    }

    private void sample() {
        long now = h.getLevel().getGameTime(), latest = outputTick();
        require(now == clock + 1, "Missed a wheel sample");
        clock = now;
        if (latest != last) {
            require(!blocked && latest <= now && latest >= now - 1 && (last == Long.MIN_VALUE || latest - last >= 4),
                    "No burst, future work or payment while blocked");
            last = latest;
            pulses++;
        }
        require(h.getBlockState(HUB).getValue(WaterWheelBlock.ROTATION) == pulses % 4,
                "Visible movement must correspond to accepted work");
    }

    private void follow(int ticks, Runnable action) {
        for (int i = 0; i < ticks; i++) after(1, () -> { sample(); action.run(); });
    }

    private int startPulse;
    private void mechanical(String id, Item input, int units, int strokes, Item product, int yield) {
        after(5, () -> {
            phase("water forming " + id);
            watch();
            startPulse = pulses;
            loadPress(id, input, units);
            player.closeContainer();
        });
        follow(4 * units * strokes + 6, () -> {
            int applied = pulses - startPulse, completed = applied / strokes;
            var inv = press.automationInventory();
            require(applied <= units * strokes && press.progress() == applied % strokes
                    && inv.getStackInSlot(FormingBlockEntity.INPUT).getCount() == units - completed
                    && inv.getStackInSlot(FormingBlockEntity.OUTPUT).getCount() == completed * yield
                    && press.energyStorage().getEnergyStored() == 0, "Every stroke and completed part paid once for " + id);
        });
        after(1, () -> {
            require(pulses == startPulse + units * strokes && outputTick() == last, "Fully driven " + id);
            openPress();
            extract(product, units * yield);
            checkpoint("driven " + id, false);
        });
    }

    void directDrive() {
        after(4, this::channel);
        manual("copper_rod", Items.COPPER_INGOT, 10, rod, 4);
        after(5, this::installWheel);
        after(64, () -> {
            watch();
            require(press.progress() == 0 && pulses == 0 && last == Long.MIN_VALUE, "Natural flow with no demand pays nothing");
        });
        mechanical("copper_rod", Items.COPPER_INGOT, 1, 10, rod, 4);
        mechanical("copper_plate", Items.COPPER_INGOT, 2, 20, copperPlate, 2);
        mechanical("copper_wire", rod, 3, 10, wire, 2);
        mechanical("iron_plate", Items.IRON_INGOT, 3, 20, ironPlate, 2);
        mechanical("iron_rod", Items.IRON_INGOT, 1, 10, ironRod, 4);
        after(4, () -> {
            phase("reconfigure the shaft line");
            require(pulses == DIRECT && outputTick() == last && handStrokes == 10, "Ten manual and 150 hydraulic strokes");
            gate(true);
            Item iron = Items.IRON_INGOT;
            table(purifierItem, iron, brick, iron, copperPlate, wire, copperPlate, rod, brick, rod);
            table(generatorItem, copperPlate, wire, copperPlate, wire, iron, wire, brick, iron, brick);
            table(workstation, ironPlate, ironPlate, ironPlate, wire, brick, wire, ironPlate, brick, brick);
            for (int i = 0; i < 4; i++) hand(mix, 4, Items.CLAY_BALL, Items.CLAY_BALL, Items.SAND);
            exact(ironPlate, 2);
            exact(ironRod, 4);
            exact(mix, 16);
            oldInput = energy(DRIVE, null);
            checkpoint("purifier generator workstation", true);
        });
        dismantle(DRIVE, pick, pressItem);
    }


    private int buffer() {
        require(generator.operational() && generator.facing() == Direction.SOUTH, "Live mechanical generator");
        return generator.storedEnergy() + 12 * generator.storedWork();
    }

    private void connect() {
        phase("hydraulic distillation");
        require(press.isRemoved() && oldInput != null && oldInput.receiveEnergy(20, false) == 0, "Removed press rejects stale FE calls");
        exact(pressItem, 1);
        place(DRIVE, generatorItem);
        generator = (NativePowerBlockEntity) h.getLevel().getBlockEntity(pos(DRIVE));
        var out = energy(DRIVE, Direction.SOUTH);
        require(generator.facing() == wheel.facing() && out != null && out.canExtract() && !out.canReceive()
                && energy(DRIVE, Direction.NORTH) == null && generator.receiveWork(1, Direction.NORTH, true) == 0,
                "Unloaded generator rejects work");
        place(SINK, purifierItem);
        purifier = (WaterPurificationBlockEntity) h.getLevel().getBlockEntity(pos(SINK));
        var inlet = energy(SINK, Direction.NORTH);
        require(inlet != null && inlet.canReceive() && !inlet.canExtract() && generator.receiveWork(5, Direction.NORTH, true) == 4
                && generator.receiveWork(5, Direction.NORTH, true) == 4 && generator.storedWork() == 0 && generator.storedEnergy() == 0
                && inlet.getEnergyStored() == 0, "Mechanical and electrical connections, no energy from simulation");
        checkpoint("connected generator and purifier", true);
        var spring = (MineralSpringBlockEntity) h.getLevel().getBlockEntity(pos(SPRING));
        var preview = spring.drain(1_000, true);
        require(spring.remainingMillibuckets() == 64_000, "Preview retained spring reserve");
        var sample = collect(SPRING, false);
        require(sample.size() == 1 && WaterBatchPackets.valid(sample.get(0)) && spring.remainingMillibuckets() == 63_000,
                "Exactly one natural water sample");
        var raw = take(WaterBatchPackets::valid, 1, "fresh mineral spring sample");
        draw = WaterBatchPackets.require(raw);
        require(draw.equals(preview) && draw.inputMillibuckets() == 1_000, "Keep source provenance");
        spring(draw.inputLedger());
        spend(SINK, raw);
        oldInput = inlet;
        require(purifier.inputLedger().equals(draw.inputLedger()) && purifier.progress() == 0,
                "Use one actual spring sample with no hand-driven distillation");
        gate(false);
        watch();
    }

    private void watchStill() {
        int work = pulses - DIRECT;
        if (!blocked && work == DISTILL) gate(true);
        int progress = purifier.progress();
        boolean done = purifier.inputMillibuckets() == 0;
        require(!purifier.quarantined() && work <= DISTILL
                && work * 12 == buffer() + purifier.energyStorage().getEnergyStored() + (done ? 400 : progress * 20),
                "Distillation payment and generator residual work at pulse " + work);
        if (done) {
            require(progress == 0 && work == DISTILL, "Distillation only after full payment");
        } else {
            require(purifier.inputMillibuckets() == 1000 && purifier.inputLedger().equals(draw.inputLedger()),
                    "Keep the actual mineral spring lot until payment completes");
            var ports = purifier.itemHandler();
            require(ports.extractItem(0, 1, false).isEmpty(), "No withdrawal of a committed spring lot");
            for (int s = 1; s < ports.getSlots(); s++) require(ports.getStackInSlot(s).isEmpty(), "No early distillate");
        }
    }

    private MaterialLedger packets(List<ItemStack> actual) {
        var lots = MaterialLedger.EMPTY;
        for (var stack : actual) lots = lots.plus(ImpurityMaterials.requireContents(stack).times(stack.getCount()));
        return lots;
    }

    private void harvest() {
        require(blocked && outputTick() == last && buffer() == 0 && purifier.inputMillibuckets() == 0,
                "Thirty-four pulses pay exactly one purification batch and leave eight FE");
        var plan = draw.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
        var ports = purifier.itemHandler();
        var distillate = HearthCopper.read(ports.getStackInSlot(WaterPurificationBlockEntity.DISTILLATE));
        var salt = HearthCopper.read(ports.getStackInSlot(WaterPurificationBlockEntity.SALT));
        var cake = HearthCopper.read(ports.getStackInSlot(WaterPurificationBlockEntity.CAKE));
        var residual = HearthCopper.read(ports.getStackInSlot(WaterPurificationBlockEntity.RESIDUAL));
        var products = distillate.plus(salt).plus(cake).plus(residual);
        require(plan.productMillibuckets() == 999 && distillate.equals(plan.pureWater()) && distillate.totalMicrograms() == 997_211_790L
                && residual.totalMicrograms() == 996_210L && salt.totalMicrograms() > 0 && cake.totalMicrograms() > 0
                && salt.plus(cake).plus(residual).equals(plan.residual()) && draw.inputLedger().elementalComposition().equals(products.elementalComposition()),
                "Recover 999 mB distillate, salt, cake and remaining water");
        var removed = collect(SINK, true);
        require(removed.size() == 4 && packets(removed).equals(products) && collect(SINK, true).isEmpty()
                && purifier.energyStorage().getEnergyStored() == 8 && residual.totalMicrograms() == 996_210L,
                "Collect all four actual product lots once");
        distilled = distillate;
        LOG.info("WATER_WORKSHOP spring_mB=1000 water_ug={} salt_ug={} cake_ug={} residual_ug={} generated_FE=408 paid_FE=400",
                distilled.totalMicrograms(), salt.totalMicrograms(), cake.totalMicrograms(), residual.totalMicrograms());
        checkpoint("distillate and residues", true);
    }

    void purification() {
        after(4, this::connect);
        follow(152, this::watchStill);
        after(4, this::harvest);
        dismantle(SINK, pick, purifierItem);
        after(4, () -> {
            phase("retain the purifier and connect the ceramic workshop");
            require(purifier.isRemoved() && oldInput.receiveEnergy(20, false) == 0, "Removed purifier rejects stale FE");
            place(RESERVE, purifierItem);
            purifier = TestStackData.getBlockEntity(h, RESERVE);
            place(SINK, workstation);
            station = TestStackData.getBlockEntity(h, SINK);
            var inlet = energy(SINK, Direction.NORTH);
            require(station.mode() == Mode.CARBON_PRESS && inlet != null && inlet.canReceive() && !inlet.canExtract()
                    && inlet.getEnergyStored() == 0 && generator.getBlockPos().south().equals(station.getBlockPos())
                    && purifier.energyStorage().getEnergyStored() == 8 && !purifier.quarantined()
                    && purifier.energyStorage().extractEnergy(8, false) == 0, "Only the workstation can take new FE");
            checkpoint("reinstalled 8 FE purifier", true);
        });
    }


    private boolean pure(ItemStack stack, long ug) {
        return ImpurityMaterials.contents(stack).filter(x -> x.totalMicrograms() == ug
                && x.amountsMicrograms().keySet().stream().allMatch(k -> k.identity().equals(MaterialCatalog.WATER))).isPresent();
    }
    private MaterialLedger waterLots(long ug) { return lots(s -> pure(s, ug)); }
    private ItemStack packet(MaterialLedger ledger) {
        return take(s -> ImpurityMaterials.contents(s).filter(ledger::equals).isPresent(), 1, "measured " + ledger.totalMicrograms());
    }

    // Jobs consume the same amounts as FirstComponents. Group identical modes before advancing.
    private static final long KG = 1_000_000_000L;
    private record Job(Mode mode, Item feed, int units, long waterKg, Item product, int yield, long returnedKg) { }
    private final List<Job> jobs = List.of(
            new Job(Mode.DIAPHRAGM_PRESS, mix, 1, 306, greenD, 1, 288),
            new Job(Mode.DIAPHRAGM_PRESS, mix, 1, 288, greenD, 1, 270),
            new Job(Mode.DIAPHRAGM_FIRE, greenD, 1, 0, firedD, 1, 18),
            new Job(Mode.DIAPHRAGM_FIRE, greenD, 1, 0, firedD, 1, 18),
            new Job(Mode.DIAPHRAGM_FLOW, firedD, 1, 18, checkedD, 1, 18),
            new Job(Mode.VESSEL_PRESS, mix, 4, 270, greenV, 1, 198),
            new Job(Mode.VESSEL_FIRE, greenV, 1, 0, firedV, 1, 72),
            new Job(Mode.VESSEL_WATER, firedV, 1, 72, checkedV, 1, 72),
            new Job(Mode.LINING_FIRE, mix, 8, 0, fired, 8, 0));
    private int step, progress, delay, outage;
    private boolean loaded, restarted;
    private ItemStack solid, liquid;
    private MaterialComposition charge;
    private MaterialLedger water, returned;
    private final List<MaterialLedger> embedded = new ArrayList<>();

    private void advance(Job job) {
        if (delay > 0) { delay--; return; }
        phase("water workshop " + job.mode + " job " + step);
        require(station.progress() == 0 && !station.quarantined(), "Idle workstation");
        if (station.mode() != job.mode) {
            var next = station.mode().next();
            require(collect(SINK, true).isEmpty() && station.mode() == next && ++advances <= 17,
                    "One forward choice by sneaking with an empty hand");
            delay = 3;
            return;
        }
        var feed = take(job.feed, job.units);
        var packet = job.waterKg == 0 ? ItemStack.EMPTY : take(s -> pure(s, job.waterKg * KG), 1, "one measured water packet");
        solid = feed.copy();
        liquid = packet.copy();
        water = liquid.isEmpty() ? MaterialLedger.EMPTY : ImpurityMaterials.requireContents(liquid);
        charge = EngineeringComponentProcess.read(feed).plus(water).elementalComposition();
        if (job.mode == Mode.DIAPHRAGM_FLOW) {
            var rinse = packet(distilled);
            require(EngineeringComponentProcess.prepare(job.mode, feed, ItemStack.EMPTY, rinse, h.getLevel().registryAccess()) == null
                    && ImpurityMaterials.requireContents(rinse).equals(distilled), "Spring distillate is below the 1 kg flow test minimum");
            keep(rinse);
        }
        if (job.returnedKg == 0) returned = MaterialLedger.EMPTY;
        else if (job.waterKg == 0) returned = embedded.remove(0);
        else if (job.waterKg == job.returnedKg) returned = water;
        else {
            var split = water.partition((job.waterKg - job.returnedKg) * KG);
            embedded.add(split.portion());
            returned = split.remainder();
        }
        require(returned.totalMicrograms() == job.returnedKg * KG, "Expected actual forming or test water");
        spend(SINK, feed);
        if (!packet.isEmpty()) spend(SINK, packet);
        loaded = true;
        progress = 0;
        intact();
    }

    private void intact() {
        var ports = station.items();
        require(ItemStack.matches(solid, ports.getStackInSlot(0)) && ports.getStackInSlot(1).isEmpty()
                && ItemStack.matches(liquid, ports.getStackInSlot(2)), "Inputs remain exact until the final commit");
        for (int i = 3; i < ports.getSlots(); i++) require(ports.getStackInSlot(i).isEmpty(), "No early product " + i);
    }

    private void harvest(Job job) {
        require(progress == job.mode.ticks && station.progress() == 0, "One atomic commit after all paid ticks");
        var outputs = collect(SINK, false);
        require(outputs.size() == (job.returnedKg == 0 ? 1 : 2)
                && outputs.stream().filter(s -> s.is(job.product)).mapToInt(ItemStack::getCount).sum() == job.yield,
                "Collect registered outputs once for " + job.mode);
        var actual = MaterialComposition.ZERO;
        for (var stack : outputs) actual = actual.plus(EngineeringComponentProcess.read(stack).elementalComposition());
        require(actual.equals(charge), "Elemental balance at workstation job " + step);
        if (job.returnedKg > 0) {
            var output = outputs.stream().filter(s -> pure(s, job.returnedKg * KG)).findFirst().orElseThrow();
            require(ImpurityMaterials.requireContents(output).equals(returned), "Recover the actual water split, including its lot");
            if (job.waterKg == job.returnedKg) require(ItemStack.matches(output, liquid), "Inspection returns the original packet");
        }
        for (int i = 0; i < station.items().getSlots(); i++) require(station.items().getStackInSlot(i).isEmpty(), "Clear port " + i);
        checkpoint(job.mode.name(), false);
        LOG.info("WATER_WORKSHOP tick={} complete={} mode={} paid_FE={} water_returned_ug={}",
                h.getTick(), step + 1, job.mode, paid, returned.totalMicrograms());
        step++;
        loaded = false;
        delay = 3;
    }

    private void watchWorkshop() {
        int work = pulses - DIRECT - DISTILL;
        if (step < jobs.size()) {
            var job = jobs.get(step);
            if (!loaded) advance(job);
            else if (progress == job.mode.ticks) harvest(job);
            else {
                int next = station.progress();
                require(station.mode() == job.mode && !station.quarantined() && (next == progress || next == progress + 1),
                        "At most one paid step per tick without loss or rewind");
                paid += 16 * (next - progress);
                progress = next;
                intact();
            }
        }
        int stored = station.energyStorage().getEnergyStored();
        require(work >= 0 && work <= WORKSHOP && work * 12 == buffer() + stored + paid
                && purifier.energyStorage().getEnergyStored() == 8, "Track every generated FE at work pulse " + work);
        if (!restarted && work == 30) {
            if (!blocked) gate(true);
            if (++outage >= 5) require(buffer() == 0 && stored == 8 && paid == 352 && loaded && step == 0
                    && station.progress() == 22, "Insufficient FE stops the first press with its original paid inputs");
            if (outage == 25) {
                require(wheel.availableWork() == 0 && wheel.flowStatus() == WaterWheelFlow.Status.BLOCKED_WHEEL,
                        "Obstructed wheel offers no work");
                gate(false);
                restarted = true;
                LOG.info("WATER_WORKSHOP outage_ticks=24 retained_progress={} retained_FE={}", progress, stored);
            }
        }
        if (work == WORKSHOP && !blocked) gate(true);
    }

    void ceramics() {
        after(4, () -> {
            gate(false);
            watch();
        });
        follow(WORKSHOP * 4 + 64, this::watchWorkshop);
        after(4, () -> {
            phase("assemble the filter and carrier");
            require(restarted && blocked && outputTick() == last && step == 9 && advances == 17 && embedded.isEmpty()
                    && !loaded && paid == PAYMENT && buffer() == 0 && station.energyStorage().getEnergyStored() == 4,
                    "Nine jobs and 17 forward choices, no residual work or double payment");
            hand(brick, 1, fired, fired, fired, fired);
            hand(brick, 1, fired, fired, fired, fired);
            table(filter, ironPlate, checkedD, ironPlate, null, checkedV);
            exact(checkedD, 0);
            exact(checkedV, 0);
            place(FILTER, filter);
            require(h.getBlockState(FILTER.above()).isAir(), "Unobstructed filter vent");
            checkpoint("water-powered filter", true);
            phase("crystal tooling");
            table(carrier, ironRod, firedD, ironRod);
            var fixture = take(carrier);
            var rinse = packet(distilled);
            require(CrystalProcess.accepts(2, fixture) && CrystalProcess.accepts(1, rinse)
                    && !CrystalProcess.accepts(0, fixture) && !CrystalProcess.accepts(2, rinse),
                    "The actual untested ceramic fixture and distillate are valid for the puller ports");
            keep(fixture);
            keep(rinse);
        });
    }


    void verify() {
        phase("water workshop final stock");
        sourceCount(core, 8);
        sourceCount(fibre, 22);
        sourceCount(Items.STICK, 14);
        sourceCount(Items.OAK_LOG, 224);
        sourceCount(Items.CLAY_BALL, 28);
        verifyDeposits();
        sourceCount(ironOre, 19);
        exact(Items.OAK_LOG, woodLeft());
        exact(Items.CHARCOAL, charcoalYield() - 71);
        for (var item : List.of(Items.COBBLESTONE, Items.MUD, Items.CLAY_BALL, Items.SAND, cuprite, tinOre,
                ironOre, Items.IRON_INGOT, Items.COPPER_INGOT, tin, bronze, steel, cord, flakes, fired,
                ironPlate, copperPlate, wire, furnace, shaft, rod, wheelItem, generatorItem, purifierItem, workstation,
                filter, greenD, greenV, firedD, firedV, checkedD, checkedV)) exact(item, 0);
        exact(fibre, 1);
        exact(Items.OAK_PLANKS, reservePlanks());
        exact(Items.STICK, 1);
        exact(Items.LEVER, 1);
        exact(hearth, 1);
        exact(pressItem, 1);
        exact(pot, 1);
        exact(tube, 1);
        exact(edge, 2);
        exact(core, 2);
        exact(blank, 3);
        exact(frame, 2);
        exact(ironRod, 2);
        exact(brick, 2);
        exact(mix, 2);
        exact(carrier, 1);
        wear(drill, 1);
        wear(axe, 74, 75, 75);
        wear(stone, stoneWear());
        wear(copperHammer, copperWear());
        wear(pick, 41);
        wear(forge, 120);
        require(lit() && stage("EMPTY").getList("Items", 10).isEmpty(), "Reusable lit campfire and shaft furnace");
        require(lots(HearthMaterials::sand).equals(sandUnit.times(105 - charcoalYield())), "Retain all unspent mixed sand");
        MineralSpringBlockEntity spring = TestStackData.getBlockEntity(h, SPRING);
        var processWater = waterLots(198 * KG).plus(waterLots(72 * KG)).plus(waterLots(18 * KG));
        require(spring.remainingMillibuckets() == 63_000 && waterLots(997_211_790L).equals(distilled)
                && waterLots(306 * KG).equals(boilerWater.times(4)) && processWater.totalMicrograms() == 306 * KG
                && processWater.elementalComposition().equals(boilerWater.elementalComposition()),
                "One draw, intact rinse, four mud lots and all original ceramic water");
        require(pulses == DIRECT + DISTILL + WORKSHOP && last == outputTick() && buffer() == 0
                && (pulses - DIRECT) * 12 == paid + 400 + station.energyStorage().getEnergyStored()
                + purifier.energyStorage().getEnergyStored(), "All direct and generated work accounted separately");
        LOG.info("WATER_WORKSHOP tick={} axes=3 wood=224 charcoal={} heat_drafts={} metal_drafts={} hand={} direct={} "
                + "pulses={} generated_FE={} paid_FE={} purifier_FE=8 station_FE=4 choices={} jobs={} filter=1 carrier=1",
                h.getTick(), charcoalYield(), heatDrafts, drafts, handStrokes, DIRECT, pulses, (pulses - DIRECT) * 12, paid + 400, advances, step);
        finish(HearthMaterials.oxygen().times(5).plus(retortAir()).plus(HearthCopper.AIR.times(71)));
    }

    void soilAndClay() {
        for (int i = 0; i < 5; i++) {
            mine(Blocks.MUD, null, Items.MUD, 1);
            mine(Blocks.CLAY, null, Items.CLAY_BALL, 4);
        }
    }

    void loadTinGrit() {
        after(2, () -> phase("cassiterite"));
        mine(TinBeneficiationContent.CASSITERITE_ORE.get(), copperHammer, tinOre, 1);
        load(tinOre, 1, "TIN_ORE");
        after(4, () -> tool(WORK, copperHammer, 1));
    }

    void beforeWheel() {
        for (int i = 0; i < 2; i++) hand(Items.OAK_PLANKS, 4, Items.OAK_LOG);
    }

    void verifyDeposits() {
        sourceCount(Items.SAND, 14);
        sourceCount(Items.MUD, 5);
        sourceCount(Items.COBBLESTONE, 1);
        sourceCount(cuprite, 48);
        sourceCount(tinOre, 1);
    }

    void prepareSoil() { }
    void observeSieve(int n) { }
    int reserveLogs() { return 2; }
    int reservePlanks() { return 2; }
    int copperWear() { return 54; }
    int stoneWear() { return 16; }
}
