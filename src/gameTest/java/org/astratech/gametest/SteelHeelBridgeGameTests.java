package org.astratech.gametest;

import static org.astratech.gametest.SteelCampaignGameTests.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.AstraTech;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.primitive.PrimitiveStartConfig;
import org.astratech.content.primitive.PrimitiveStartContent;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingBlockEntity;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.steel.SteelMaterials;
import org.astratech.content.steel.SteelProcess;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.ModContent;

/** Enabled opening only. Seven real bloomery heels and one seven-charge retort, with the front blocked.
 * Keep all nine industrial ingots. Forge only the two additional ingots and spend those on a working engine. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SteelHeelBridgeGameTests {
    private static final String GROUP = "steel_heel_bridge";
    private static final long HEEL = 247_000_000_000L, UNIT = 1_991_935_483L, PORTION = 248_991_935_375L;
    private static final long EXTRA = 21_169_353_625L, SPARE = 62_774_193_552L;
    private static final BlockPos BLOOM = new BlockPos(1, 3, 1), FORGE = new BlockPos(5, 2, 3);
    private static final BlockPos ENGINE = new BlockPos(1, 2, 4), PRESS = ENGINE.south(), TABLE = PRESS.west();

    private static MaterialLedger sponge(long amount) { return MaterialLedger.of(SteelMaterials.reducedIronLot(), amount); }
    private static MaterialLedger element(String key, long amount) {
        return MaterialLedger.of(MaterialLot.fixed(MaterialDefinitions.pureElement(key)), amount);
    }
    private static MaterialLedger carbon(long amount) { return element("carbon", amount); }
    private static ItemStack packet(MaterialLedger lot) { return ImpurityMaterials.create(lot); }
    private static boolean exact(ItemStack stack, MaterialLedger lot) {
        return ItemStack.matches(stack, packet(lot)) && read(stack).equals(lot);
    }
    private static MaterialComposition mass(ItemStack stack) { return MaterialProfiles.require(stack).times(stack.getCount()); }
    private static List<ItemStack> inventory(ServerPlayer player) {
        var inv = player.getInventory();
        List<ItemStack> collected = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); ++i) {
            if (!inv.getItem(i).isEmpty()) collected.add(inv.removeItemNoUpdate(i));
        }
        return collected;
    }
    private static ItemStack remove(List<ItemStack> stacks, Predicate<ItemStack> condition) {
        for (int i = 0; i < stacks.size(); ++i) if (condition.test(stacks.get(i))) return stacks.remove(i);
        throw new AssertionError("Required original product absent from " + stacks);
    }
    private static MaterialLedger sum(List<ItemStack> stacks) {
        var all = MaterialLedger.EMPTY;
        for (var item : stacks) all = all.plus(read(item));
        return all;
    }

    @GameTest(template = "empty", batch = GROUP, timeoutTicks = 80)
    public static void topChecksBothSlotsPermissionsAndBlockedChargesWithoutLoss(GameTestHelper h) {
        var r = build(h);
        h.setBlock(FRONT.north(), Blocks.STONE);
        var roof = h.getLevel().getBlockState(h.absolutePos(HOOD));
        try (var players = new GameTestPlayers(h)) {
            var p = players.create();
            faceHood(h, p);
            var alloy = packet(metal(OFFCUT));
            var iron = packet(sponge(HEEL));
            var c = packet(carbon(SPARE));
            List<ItemStack> invalid = List.of(new ItemStack(Items.STICK), new ItemStack(Items.COAL), ingots(1),
                    packet(element("copper", 1)), iron.copyWithCount(2),
                    iron.copy().setHoverName(Component.literal("marked sponge")),
                    c.copy().setHoverName(Component.literal("marked carbon")),
                    alloy.copy().setHoverName(Component.literal("marked steel")));
            for (var stack : invalid) {
                var before = state(r);
                var held = stack.copy();
                p.setItemInHand(InteractionHand.MAIN_HAND, stack);
                h.assertTrue(!SteelProcess.accepts(0, stack) && !SteelProcess.accepts(1, stack)
                                && !roof.use(h.getLevel(), p, InteractionHand.MAIN_HAND, top(h)).consumesAction()
                                && before.equals(state(r)) && ItemStack.matches(held, p.getMainHandItem()),
                        "Pass through unrelated ingredients and preserve rejected packets");
            }
            p.setItemInHand(InteractionHand.MAIN_HAND, iron);
            p.setGameMode(GameType.ADVENTURE);
            var before = state(r);
            h.assertTrue(!roof.use(h.getLevel(), p, InteractionHand.MAIN_HAND, top(h)).consumesAction()
                            && exact(iron, sponge(HEEL)) && before.equals(state(r)), "Respect adventure use restrictions");
            p.setGameMode(GameType.SURVIVAL);
            load(h, p, alloy);
            h.assertTrue(alloy.isEmpty() && exact(port(r).getStackInSlot(0), metal(OFFCUT)), "Exact first recast portion");
            before = state(r);
            for (var extra : List.of(iron, c, new ItemStack(Items.IRON_INGOT))) {
                var copy = extra.copy();
                load(h, p, extra);
                h.assertTrue(ItemStack.matches(extra, copy) && before.equals(state(r)), "Do not mix alloy with iron or fuel");
            }
            p.setShiftKeyDown(true);
            load(h, p, ItemStack.EMPTY);
            p.setShiftKeyDown(false);
            var returned = inventory(p);
            h.assertTrue(returned.size() == 1 && exact(returned.get(0), metal(OFFCUT)), "Return the original recast portion once");
            toggle(h, p, r, true);
            before = state(r);
            for (var extra : List.of(iron, c, returned.get(0))) {
                var copy = extra.copy();
                load(h, p, extra);
                h.assertTrue(ItemStack.matches(extra, copy) && before.equals(state(r)), "No ordinary feed crosses into a campaign");
            }
            toggle(h, p, r, false);
            load(h, p, iron);
            load(h, p, c);
            var valid = state(r);
            var denied = returned.get(0);
            load(h, p, denied);
            h.assertTrue(iron.isEmpty() && c.isEmpty() && exact(denied, metal(OFFCUT)) && valid.equals(state(r))
                            && exact(port(r).getStackInSlot(0), sponge(HEEL)) && exact(port(r).getStackInSlot(1), carbon(SPARE)),
                    "A loose portion cannot replace either admitted packet");
            p.setShiftKeyDown(true);
            load(h, p, ItemStack.EMPTY);
            returned = inventory(p);
            h.assertTrue(returned.size() == 2 && sum(returned).equals(sponge(HEEL).plus(carbon(SPARE)))
                            && port(r).getStackInSlot(0).isEmpty() && port(r).getStackInSlot(1).isEmpty(),
                    "Take each original packet once without any heating");
        }
        System.out.println("STEEL_HEEL_GUARD_PASS invalid=8 adventure=1 mixed=4 wrong_mode=3 returned=3 FE=0");
        h.succeed();
    }

    @GameTest(template = "empty", batch = GROUP, timeoutTicks = 10_000)
    public static void sevenBloomeryHeelsAndAnIndustrialOffcutDriveASteamPress(GameTestHelper h) {
        h.assertTrue(PrimitiveStartConfig.enabled(), "Run this bridge on the enabled-opening server");
        var players = new GameTestPlayers(h);
        try { new Route(h, players).schedule(); }
        catch (RuntimeException | Error failure) { players.close(); throw failure; }
    }

    private static final class Route {
        final GameTestHelper h;
        final GameTestPlayers players;
        final ServerPlayer p;
        final SteelRetortBlockEntity r;
        final List<ItemStack> iron = new ArrayList<>(), heels = new ArrayList<>(), portions = new ArrayList<>();
        final List<ItemStack> stock = new ArrayList<>(), steam = new ArrayList<>();
        final ItemStack oreStock = ore(7), fuelStock = fuel(21);
        final ItemStack pick = new ItemStack(PrimitiveStartContent.BRONZE_PICK.get());
        final ItemStack hammer = new ItemStack(PrimitiveStartContent.FORGE_HAMMER.get());
        final ItemStack tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
        final MaterialLedger eachBloom = read(ore(1)).plus(read(fuel(3))).plus(element("oxygen", 2_016_000_000_000L));
        final MaterialLedger ironLine = eachBloom.times(7).plus(read(ore(7))).plus(read(fuel(7)));
        final ItemStack copper = new ItemStack(Items.COPPER_INGOT, 2), bricks = new ItemStack(ModContent.KILN_BRICKS.get(), 2);
        final ItemStack boilerFuel = fuel(1), boilerWater = packet(MaterialLedger.of(MaterialLot.fixed(MaterialCatalog.WATER), 72_000_000L));
        final MaterialLedger boiler = read(boilerFuel).plus(read(boilerWater));
        final MaterialComposition incoming = ironLine.elementalComposition().plus(mass(copper)).plus(mass(bricks))
                .plus(boiler.elementalComposition()).plus(SteamEngineProcess.importedAirPerCharge().times(5).elementalComposition());
        MaterialLedger spareFuel = read(boilerFuel), spareWater = read(boilerWater);
        ItemStack unused, offcut, castOne, carry, frames, platesFe, platesCu, rods;
        SteelForgingBlockEntity forge;
        FormingBlockEntity press;
        FormingMenu menu;
        SteamEngineBlockEntity engine;
        int supplied, forgedFE, buttons;

        Route(GameTestHelper h, GameTestPlayers players) {
            this.h = h;
            this.players = players;
            r = start(h, 7);
            p = players.create();
        }
        void at(int time, Runnable action) {
            h.runAfterDelay(time, () -> {
                try { action.run(); }
                catch (RuntimeException | Error failure) { players.close(); throw failure; }
            });
        }
        void stand(BlockPos feet) {
            var pos = h.absolutePos(feet);
            p.teleportTo(h.getLevel(), pos.getX() + .5, pos.getY(), pos.getZ() + .5, 180, 25);
        }
        void use(BlockPos site, ItemStack stack) {
            var pos = h.absolutePos(site);
            h.assertTrue(p.getInventory().isEmpty(), "Do not overwrite previously recovered items");
            p.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var hit = new BlockHitResult(pos.getCenter().add(0, .5, 0), Direction.UP, pos, false);
            h.assertTrue(p.gameMode.useItemOn(p, h.getLevel(), stack, InteractionHand.MAIN_HAND, hit).consumesAction(),
                    "Real player interaction with " + site);
            if (p.getMainHandItem() == stack && !stack.isEmpty()) p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
        void schedule() {
            h.setBlock(BLOOM.below(2), Blocks.STONE);
            h.setBlock(BLOOM.below(), Blocks.CAMPFIRE);
            h.setBlock(BLOOM, PrimitiveStartContent.BLOOMERY.get());
            h.setBlock(BLOOM.above(2), Blocks.STONE);
            h.setBlock(BLOOM.south(2).below(), Blocks.STONE);
            stand(BLOOM.south(2));
            supplied += supply(h, power(r), 32_000);
            for (int t : List.of(510, 1020, 1530)) at(t, () -> {
                h.assertTrue(power(r).getEnergyStored() == 0 && r.progress() * 64 == supplied, "One charge, finite power");
                supplied += supply(h, power(r), Math.min(32_000, COST - supplied));
            });
            for (int i = 0; i < 7; ++i) bloom(590 * i, i + 1);
            at(4160, this::collectBatch);
            for (int i = 0; i < 7; ++i) {
                int n = i + 1;
                at(4170 + i * 420, () -> carburize(n));
                at(4580 + i * 420, () -> collectPortion(n));
            }
            at(7120, this::firstCast);
            at(7530, this::secondCharge);
            at(7570, this::finishCharge);
            at(7980, this::heatForge);
            at(8800, this::collectFrames);
            at(8810, this::installPress);
            manual(8820, "iron_plate", () -> iron.remove(0), 20, EngineeringItems.IRON_PLATE.get(), 2, s -> platesFe = s);
            manual(8920, "copper_plate", () -> copper.split(1), 20, EngineeringItems.COPPER_PLATE.get(), 2, s -> platesCu = s);
            manual(9020, "copper_rod", () -> copper.split(1), 10, EngineeringItems.COPPER_ROD.get(), 4, s -> rods = s);
            at(9080, this::makeEngine);
            at(9090, this::startSteam);
            for (int i = 1; i <= 5; ++i) {
                int n = i;
                at(9090 + 44 * i, () -> recoverSteam(n));
            }
            at(9320, this::finish);
        }

        void stage(String expected) {
            var save = h.getLevel().getBlockEntity(h.absolutePos(BLOOM)).saveWithoutMetadata();
            h.assertTrue(save.getString("Stage").equals(expected), "Expected " + expected + " in the bloomery");
        }
        void bloom(int start, int n) {
            at(start + 1, () -> { use(BLOOM, oreStock.split(1)); stage("ORE"); });
            at(start + 3, () -> { use(BLOOM, pick); stage("BROKEN"); });
            at(start + 5, () -> { use(BLOOM, ItemStack.EMPTY); stage("SORTED"); });
            at(start + 7, () -> { use(BLOOM, fuelStock.split(3)); stage("REDUCE"); });
            for (int i = 0; i < 8; ++i) at(start + 12 + 66 * i, () -> use(BLOOM, tube));
            at(start + 541, () -> stage("HOT"));
            for (int i = 0; i < 6; ++i) at(start + 542 + 6 * i, () -> use(BLOOM, hammer));
            at(start + 576, () -> {
                stage("DONE");
                use(BLOOM, ItemStack.EMPTY);
                stage("EMPTY");
                var out = inventory(p);
                h.assertTrue(out.size() == 7 && sum(out).elementalComposition().equals(eachBloom.elementalComposition())
                                && pick.getDamageValue() == n && hammer.getDamageValue() == 6 * n && !tube.isDamaged()
                                && oreStock.getCount() == 7 - n && fuelStock.getCount() == 3 * (7 - n),
                        "Each bloom pays for the air, iron, slag and six strikes");
                iron.add(remove(out, s -> ItemStack.matches(s, new ItemStack(Items.IRON_INGOT))));
                heels.add(remove(out, s -> exact(s, sponge(HEEL))));
                h.assertTrue(out.stream().anyMatch(s -> exact(s, carbon(18_000_000_000L))), "Keep the hearth carbon separately");
                stock.addAll(out);
                System.out.println("STEEL_HEEL_BLOOM n=" + n + " iron=" + iron.size() + " sponge_ug=" + sum(heels).totalMicrograms()
                        + " packets=" + stock.size() + " blows=" + hammer.getDamageValue());
            });
        }
        List<ItemStack> drain(int expected) {
            h.assertTrue(p.getInventory().isEmpty() && r.progress() == 0 && power(r).getEnergyStored() == 0
                            && port(r).getStackInSlot(0).isEmpty() && port(r).getStackInSlot(1).isEmpty()
                            && h.getLevel().getBlockState(h.absolutePos(FRONT.north())).is(Blocks.STONE),
                    "Only the hood is accessible, and the complete charge is paid");
            List<ItemStack> preview = new ArrayList<>();
            for (int i = 2; i < 8; i++) {
                var stack = port(r).extractItem(i, 64, true);
                if (!stack.isEmpty()) preview.add(stack);
            }
            load(h, p, ItemStack.EMPTY);
            var out = inventory(p);
            h.assertTrue(out.size() == expected && preview.size() == expected, "Every output is in the player's inventory");
            for (var product : out) remove(preview, s -> ItemStack.matches(s, product));
            for (int i = 0; i < 8; i++) h.assertTrue(port(r).getStackInSlot(i).isEmpty(), "No duplicate in slot " + i);
            return out;
        }
        void insert(ItemStack stack) {
            h.assertTrue(!stack.isEmpty() && p.getInventory().isEmpty(), "Move an actual packet exactly once");
            load(h, p, stack);
            h.assertTrue(stack.isEmpty() && p.getInventory().isEmpty(), "The complete packet enters through the hood");
        }
        void collectBatch() {
            h.assertTrue(oreStock.isEmpty() && fuelStock.isEmpty() && supplied == COST && heels.size() == 7, "Finite inputs used");
            stand(FRONT.above(2));
            faceHood(h, p);
            expectProducts(h, r, 1);
            var out = drain(6);
            offcut = remove(out, s -> exact(s, metal(OFFCUT)));
            unused = remove(out, s -> exact(s, carbon(SPARE)));
            h.assertTrue(out.stream().anyMatch(s -> ItemStack.matches(s, ingots(9)))
                            && out.stream().anyMatch(s -> exact(s, sponge(448))), "Keep all 9 ingots and the primary iron tail");
            stock.addAll(out);
            var items = port(r);
            var energy = power(r);
            toggle(h, p, r, false);
            stale(h, items, energy);
            System.out.println("STEEL_HEEL_BATCH reserved=9 retained_steel_ug=" + read(offcut).totalMicrograms()
                    + " retained_carbon_ug=" + read(unused).totalMicrograms() + " paid_FE=" + supplied);
        }
        void carburize(int n) {
            var heel = heels.remove(0);
            var original = read(heel);
            var fuel = read(unused);
            insert(heel);
            insert(unused);
            h.assertTrue(!r.campaignMode() && exact(port(r).getStackInSlot(0), original)
                            && exact(port(r).getStackInSlot(1), fuel) && fuel.equals(carbon(SPARE - (n - 1) * UNIT)),
                    "Keep each original lot and the exact preceding carbon tail");
            supplied += supply(h, power(r), 6400);
        }
        void collectPortion(int n) {
            var out = drain(3);
            h.assertTrue(sum(out).elementalComposition().equals(sponge(HEEL).plus(carbon(SPARE - (n - 1) * UNIT)).elementalComposition()),
                    "No element loss through the ordinary steel process");
            portions.add(remove(out, s -> exact(s, metal(PORTION))));
            unused = remove(out, s -> exact(s, carbon(SPARE - n * UNIT)));
            h.assertTrue(out.size() == 1 && exact(out.get(0), sponge(108)), "Keep each 108 microgram iron remainder");
            stock.addAll(out);
            System.out.println("STEEL_HEEL_ALLOY n=" + n + " steel_ug=" + sum(portions).totalMicrograms()
                    + " carbon_ug=" + read(unused).totalMicrograms() + " iron_ug=" + 108 * n + " paid_FE=" + supplied);
        }
        void firstCast() {
            h.assertTrue(heels.isEmpty() && portions.size() == 7 && exact(unused, carbon(48_830_645_171L)), "All heels converted");
            stock.add(unused);
            for (int n = 1; n <= 4; ++n) {
                insert(portions.remove(0));
                h.assertTrue(exact(port(r).getStackInSlot(0), metal(PORTION * n)), "Keep every measured alloy portion");
            }
            supplied += supply(h, power(r), 6400);
        }
        void secondCharge() {
            var out = drain(2);
            castOne = remove(out, s -> ItemStack.matches(s, ingots(1)));
            carry = remove(out, s -> exact(s, metal(120_967_741_500L)));
            insert(carry);
            while (!portions.isEmpty()) insert(portions.remove(0));
            supplied += supply(h, power(r), 6400);
        }
        void finishCharge() {
            h.assertTrue(r.progress() == 0 && power(r).getEnergyStored() == 6400 && state(r).getCompound("Batch").isEmpty()
                            && exact(port(r).getStackInSlot(0), metal(INGOT - 7_056_452_375L)) && port(r).getStackInSlot(2).isEmpty(),
                    "Seven heels alone fall short, even with power available");
            insert(offcut);
            h.assertTrue(exact(port(r).getStackInSlot(0), metal(INGOT + EXTRA)), "Use only the recovered campaign offcut");
            System.out.println("STEEL_HEEL_RECAST short_ug=7056452375 added_ug=28225806000 final_charge_ug="
                    + read(port(r).getStackInSlot(0)).totalMicrograms() + " paid_FE=" + (supplied - power(r).getEnergyStored()));
        }
        void heatForge() {
            var out = drain(2);
            var castTwo = remove(out, s -> ItemStack.matches(s, ingots(1)));
            h.assertTrue(out.size() == 1 && exact(out.get(0), metal(EXTRA)) && supplied == 160_000, "Second cast leaves exactly 21.169353625 kg");
            stock.addAll(out);
            h.setBlock(FORGE.below(), Blocks.STONE);
            h.setBlock(FORGE.north().below(), Blocks.STONE);
            h.setBlock(FORGE, SteelForgingContent.FURNACE.get());
            forge = TestStackData.getBlockEntity(h, FORGE);
            stand(FORGE.north());
            use(FORGE, castOne);
            use(FORGE, castTwo);
            var feed = forge.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP).orElseThrow(IllegalStateException::new);
            var input = forge.getCapability(ForgeCapabilities.ENERGY, Direction.EAST).orElseThrow(IllegalStateException::new);
            h.assertTrue(castOne.isEmpty() && castTwo.isEmpty() && !forge.hasMechanicalDrive()
                            && ItemStack.matches(feed.getStackInSlot(0), ingots(2)), "Only the two recast ingots feed the hot forge");
            forgedFE = supply(h, input, 12_800);
        }
        void collectFrames() {
            use(FORGE, ItemStack.EMPTY);
            var out = inventory(p);
            frames = remove(out, s -> SteelForgingProcess.isProduct(s) && s.getCount() == 2);
            var items = forge.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP).orElseThrow(IllegalStateException::new);
            var total = sum(stock).plus(read(frames)).plus(sum(iron));
            h.assertTrue(out.isEmpty() && stock.size() == 48 && read(frames).equals(metal(2 * INGOT))
                            && forge.progress() == 0 && forge.energyStorage().getEnergyStored() == 0 && forgedFE == 12_800
                            && items.getStackInSlot(0).isEmpty() && items.getStackInSlot(1).isEmpty()
                            && total.equals(sum(stock).plus(metal(2 * INGOT)).plus(sum(iron)))
                            && total.totalMicrograms() == 78_316_000_000_000L && ironLine.elementalComposition().equals(total.elementalComposition()),
                    "Close all 14 ores, 28 charcoal, bloomery oxygen, nine original ingots and two extra frames");
            System.out.println("STEEL_HEEL_FORGE extra=2 reserved=9 loose_ug=" + EXTRA + " iron_ug=1204 carbon_ug=48830645171"
                    + " retort_FE=" + supplied + " forge_FE=" + forgedFE + " total_ug=" + total.totalMicrograms());
        }

        void place(BlockPos site, ItemStack body) {
            p.setYRot(180);
            p.setYHeadRot(180);
            p.setXRot(0);
            p.setItemInHand(InteractionHand.MAIN_HAND, body);
            var support = h.absolutePos(site.below());
            var hit = new BlockHitResult(support.getCenter().add(0, .5, 0), Direction.UP, support, false);
            h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(p, InteractionHand.MAIN_HAND, body, hit))
                    .consumesAction() && body.isEmpty(), "Place one actual machine at " + site);
        }
        void installPress() {
            for (var pos : List.of(ENGINE, PRESS, PRESS.south())) h.setBlock(pos.below(), Blocks.STONE);
            h.setBlock(TABLE, Blocks.CRAFTING_TABLE);
            stand(PRESS.south());
            place(PRESS, new ItemStack(FormingContent.MANUAL_FORMING_PRESS.get()));
            press = TestStackData.getBlockEntity(h, PRESS);
        }
        void enter(String name, ItemStack actual) {
            menu = (FormingMenu) press.createMenu(72, p.getInventory(), p);
            p.containerMenu = menu;
            var recipes = menu.recipes();
            for (int i = 0; i < recipes.size(); i++) {
                if (!recipes.get(i).id().toString().equals("astratech:forming/" + name)) continue;
                h.assertTrue(menu.clickMenuButton(p, FormingMenu.SELECT_RECIPE_BASE + i), "Select " + name);
                menu.setCarried(actual);
                menu.clicked(FormingBlockEntity.INPUT, 0, ClickType.PICKUP, p);
                h.assertTrue(menu.getCarried().isEmpty() && menu.status() == FormingMenu.READY && press.progress() == 0,
                        "Transfer the whole real ingot to " + name);
                return;
            }
            throw new AssertionError("Missing forming recipe " + name);
        }
        ItemStack exit(Item product, int count) {
            h.assertTrue(press.progress() == 0 && press.energyStorage().getEnergyStored() == 0
                    && !menu.getSlot(FormingBlockEntity.INPUT).hasItem(), "No FE assistance and no leftover feed");
            menu.clicked(FormingBlockEntity.OUTPUT, 0, ClickType.PICKUP, p);
            var actual = menu.getCarried();
            menu.setCarried(ItemStack.EMPTY);
            h.assertTrue(actual.is(product) && actual.getCount() == count && !menu.getSlot(FormingBlockEntity.OUTPUT).hasItem(),
                    "Take the formed parts once");
            p.closeContainer();
            return actual;
        }
        void manual(int start, String id, Supplier<ItemStack> take, int strokes, Item product, int count, Consumer<ItemStack> store) {
            at(start, () -> enter(id, take.get()));
            for (int i = 0; i < strokes; ++i) {
                int n = i + 1;
                at(start + 1 + i * 5, () -> {
                    h.assertTrue(menu.strokeMultiplier() == 1 && menu.clickMenuButton(p, FormingMenu.APPLY_STROKE)
                                    && !menu.clickMenuButton(p, FormingMenu.APPLY_STROKE) && press.progress() == n % strokes,
                            "Exactly one hand stroke " + n + " for " + id);
                    ++buttons;
                    if (n == strokes) store.accept(exit(product, count));
                });
            }
        }
        ItemStack craft(Item target, ItemStack... cells) {
            var table = new CraftingMenu(73, p.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(TABLE)));
            p.containerMenu = table;
            var bill = MaterialComposition.ZERO;
            for (int i = 0; i < cells.length; i++) {
                if (cells[i].isEmpty()) continue;
                h.assertTrue(cells[i].getCount() == 1, "One real ingredient per cell");
                bill = bill.plus(mass(cells[i]));
                table.getSlot(i + 1).set(cells[i]);
            }
            table.clicked(0, 0, ClickType.PICKUP, p);
            var result = table.getCarried();
            table.setCarried(ItemStack.EMPTY);
            h.assertTrue(result.is(target) && result.getCount() == 1 && mass(result).equals(bill), "Exact crafting bill for " + target);
            for (int i = 1; i <= 9; ++i) h.assertTrue(!table.getSlot(i).hasItem(), "Exact ingredient consumption at " + i);
            p.closeContainer();
            return result;
        }
        void makeEngine() {
            var shaft = craft(NativePowerContent.NATIVE_SHAFT.get().asItem(), ItemStack.EMPTY, rods.split(1), ItemStack.EMPTY,
                    iron.remove(0), rods.split(1), iron.remove(0), ItemStack.EMPTY, rods.split(1), ItemStack.EMPTY);
            var actual = craft(LowPressureSteamEngineContent.ENGINE_ITEM.get(), frames.split(1), platesFe.split(1), frames.split(1),
                    platesCu.split(1), platesFe.split(1), platesCu.split(1), bricks.split(1), shaft, bricks.split(1));
            h.assertTrue(buttons == 50 && frames.isEmpty() && iron.size() == 4 && platesFe.isEmpty() && platesCu.isEmpty()
                            && rods.getCount() == 1 && copper.isEmpty() && bricks.isEmpty()
                            && mass(actual).equals(LowPressureSteamEngineContent.ENGINE_BOM) && !MaterialProfiles.isRefiningAllowed(actual),
                    "Use exactly two recovered frames and keep one copper rod");
            place(ENGINE, actual);
            engine = TestStackData.getBlockEntity(h, ENGINE);
            h.assertTrue(engine.facing() == Direction.SOUTH && engine.facing() == press.facing()
                            && engine.getBlockPos().relative(engine.facing()).equals(press.getBlockPos()),
                    "The same press now receives shaft power from the assembled engine");
        }
        void startSteam() {
            enter("iron_plate", iron.remove(0));
            p.closeContainer();
            use(ENGINE, boilerFuel);
            use(ENGINE, boilerWater);
            h.assertTrue(boilerFuel.isEmpty() && boilerWater.isEmpty() && engine.chemicalHeatMilliJoules() == 0,
                    "One additional charcoal and 72 grams of boiler water");
        }
        void recoverSteam(int n) {
            var draw = spareWater.partition(7_200_000L);
            spareWater = draw.remainder();
            spareFuel = spareFuel.partition(2_176_000L).remainder();
            h.assertTrue(engine.progress() == 0 && !engine.quarantined() && engine.storedWork() == 0
                            && engine.internalWaterLedger().equals(MaterialLedger.EMPTY) && press.progress() == (4 * n) % 20
                            && press.energyStorage().getEnergyStored() == 0 && engine.chemicalHeatMilliJoules() == 66_124_800L * n
                            && engine.shaftWorkMilliJoules() == 560_000L * n && engine.rejectedHeatMilliJoules() == 65_564_800L * n,
                    "Four shaft strokes per fired charge " + n);
            var slots = engine.items();
            h.assertTrue(read(slots.getStackInSlot(SteamEngineBlockEntity.FUEL)).equals(spareFuel)
                            && read(slots.getStackInSlot(SteamEngineBlockEntity.WATER)).equals(spareWater),
                    "Preserve both actual feed remainders");
            p.setShiftKeyDown(n == 5);
            try { use(ENGINE, ItemStack.EMPTY); }
            finally { p.setShiftKeyDown(false); }
            var out = inventory(p);
            var flue = remove(out, SteamEngineProcess::isFlue);
            var ash = remove(out, SteamEngineProcess::isAsh);
            var condensate = remove(out, SteamEngineProcess::isCondensate);
            h.assertTrue(read(flue).totalMicrograms() == 25_088_000L && read(ash).totalMicrograms() == 160_000L
                            && read(condensate).equals(draw.portion()), "Capture the actual condensate and both boiler products");
            steam.addAll(List.of(flue, ash, condensate));
            var air = engine.importedAirLedger();
            h.assertTrue(air.equals(SteamEngineProcess.importedAirPerCharge().times(n)) && air.totalMicrograms() == 23_072_000L * n
                            && boiler.plus(air).elementalComposition().equals(sum(steam).plus(spareWater).plus(spareFuel).elementalComposition()),
                    "Fuel, water, air and residues close after charge " + n);
            if (n == 5) {
                h.assertTrue(out.size() == 2 && sum(out).equals(spareWater.plus(spareFuel)), "Exact unburned packets");
                steam.addAll(out);
            } else h.assertTrue(out.isEmpty(), "Only the three outputs may leave during operation");
            System.out.println("STEEL_HEEL_STEAM n=" + n + " work=" + n * 4 + " fuel_ug=" + spareFuel.totalMicrograms()
                    + " water_ug=" + spareWater.totalMicrograms() + " shaft_mJ=" + engine.shaftWorkMilliJoules());
        }
        void finish() {
            menu = (FormingMenu) press.createMenu(74, p.getInventory(), p);
            p.containerMenu = menu;
            var result = exit(EngineeringItems.IRON_PLATE.get(), 2);
            var total = sum(stock).plus(sum(steam)).plus(sum(iron)).elementalComposition()
                    .plus(mass(rods)).plus(mass(result)).plus(LowPressureSteamEngineContent.ENGINE_BOM);
            h.assertTrue(iron.size() == 3 && steam.size() == 17 && buttons == 50 && p.getInventory().isEmpty()
                            && engine.chemicalHeatMilliJoules() == 330_624_000L && engine.progress() == 0
                            && engine.storedWork() == 0 && total.equals(incoming) && total.totalMicrograms() == 85_756_187_360_000L,
                    "Close the seven blooms, one campaign, two additional frames, complete engine and steam-driven press");
            for (int slot = 0; slot < engine.items().getSlots(); ++slot) {
                h.assertTrue(engine.items().getStackInSlot(slot).isEmpty(), "No second recovery at steam port " + slot);
            }
            players.close();
            System.out.println("STEEL_HEEL_BRIDGE_PASS hematite=14 charcoal=29 copper=2 bricks=2 furnace_batches=1"
                    + " heels=7 recasts=2 frames=2 engine=1 kept_ingots=9 kept_iron=3 rods=1 plates=2"
                    + " hand=50 steam=20 packets=17 total_FE=" + (supplied + forgedFE) + " total_ug=" + total.totalMicrograms());
            h.succeed();
        }
    }
}
