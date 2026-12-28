package org.astratech.content.primitive;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.steel.SteelForgingProcess;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.content.waterpurification.WaterPurificationMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamWorkshopGameTests {
    private static final BlockPos HEARTH = new BlockPos(1, 3, 2), FORGE = new BlockPos(4, 3, 1);
    private static final BlockPos TABLE = new BlockPos(4, 3, 3), ENGINE = new BlockPos(2, 3, 2), PRESS = ENGINE.south();

    private static final BlockPos GENERATOR = PRESS, PURIFIER = GENERATOR.south(), SPRING = PURIFIER.west();

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 2500)
    public static void handFormAssembleAndDriveFiveSteamChargesWithOrWithoutPrimitiveStart(GameTestHelper h) {
        var players = new GameTestPlayers(h);
        try {
            var workshop = new Workshop(h, players);
            if (PrimitiveStartConfig.enabled()) {
                workshop.potteryAndForging();
                workshop.buildAndRun(1080);
            } else {
                workshop.industrialWater();
                workshop.buildAndRun(120);
            }
        } catch (RuntimeException | Error failure) { players.close(); throw failure; }
    }

    private static ItemStack iron() { return new ItemStack(Items.IRON_INGOT); }
    private static ItemStack copper() { return new ItemStack(Items.COPPER_INGOT); }
    private static ItemStack brick() { return new ItemStack(ModContent.KILN_BRICKS.get()); }
    private static MaterialComposition mass(ItemStack stack) { return MaterialProfiles.require(stack).times(stack.getCount()); }

    private static final class Workshop {
        final GameTestHelper h;
        final GameTestPlayers players;
        final ServerPlayer player;
        final ItemStack[] frames = new ItemStack[2];
        ItemStack water, fuel, pot, sand, ironPlates, copperPlates, rods, wire;
        ItemStack controller, newWire;
        final ItemStack lever = new ItemStack(Items.LEVER);
        NaturalWaterBatch draw;
        MaterialLedger.Partition waterLoop;
        NativePowerBlockEntity generator;
        WaterPurificationBlockEntity purifier;
        FormingBlockEntity press;
        FormingMenu menu;
        SteamEngineBlockEntity engine;
        MaterialLedger feed, remainingWater, remainingFuel, recovered = MaterialLedger.EMPTY;

        Workshop(GameTestHelper h, GameTestPlayers players) {
            this.h = h;
            this.players = players;
            player = players.create();
            var stand = new BlockPos(3, 3, 4);
            for (var pos : List.of(stand, ENGINE, PRESS, PURIFIER)) h.setBlock(pos.below(), Blocks.STONE);
            h.setBlock(TABLE, Blocks.CRAFTING_TABLE);
            var feet = h.absolutePos(stand);
            player.teleportTo(h.getLevel(), feet.getX() + .5, feet.getY(), feet.getZ() + .5, 180, 25);
        }

        void at(int tick, Runnable action) {
            h.runAfterDelay(tick, () -> {
                try { action.run(); }
                catch (RuntimeException | Error failure) { players.close(); throw failure; }
            });
        }

        void use(BlockPos site, ItemStack stack) {
            var pos = h.absolutePos(site);
            h.assertTrue(player.getMainHandItem().isEmpty(), "No previous harvest may be overwritten");
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), stack, InteractionHand.MAIN_HAND, hit).consumesAction(),
                    "Survival interaction with " + site);
            if (!stack.isEmpty() && player.getMainHandItem() == stack) {
                // A reusable tool stays in the caller's custody between blows.
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            } else if (!player.getMainHandItem().isEmpty()) {
                var inv = player.getInventory();
                int slot = inv.getFreeSlot();
                h.assertTrue(slot >= 0, "Space for recovered batch");
                inv.setItem(slot, inv.removeItemNoUpdate(inv.selected));
            }
        }

        void collect(BlockPos pos, boolean all) {
            player.setShiftKeyDown(all);
            try { use(pos, ItemStack.EMPTY); }
            finally { player.setShiftKeyDown(false); }
        }

        ItemStack take(Predicate<ItemStack> matches, String name) {
            var inv = player.getInventory();
            for (int i = 0; i < inv.items.size(); i++) {
                var stack = inv.getItem(i);
                if (!stack.isEmpty() && matches.test(stack)) return inv.removeItemNoUpdate(i);
            }
            throw new AssertionError("Missing actual " + name + " in " + inv.items);
        }

        MaterialLedger collectPackets() {
            var inv = player.getInventory();
            var total = MaterialLedger.EMPTY;
            for (int i = 0; i < inv.items.size(); i++) {
                var packet = inv.getItem(i);
                if (ImpurityMaterials.contents(packet).isPresent()) {
                    total = total.plus(ImpurityMaterials.requireContents(packet).times(packet.getCount()));
                    inv.removeItemNoUpdate(i);
                }
            }
            return total;
        }

        void potteryAndForging() {
            for (var pos : List.of(HEARTH, FORGE)) {
                h.setBlock(pos.below(2), Blocks.STONE);
                h.setBlock(pos.below(), Blocks.CAMPFIRE);
                h.setBlock(pos.above(2), Blocks.STONE);
            }
            h.setBlock(HEARTH, PrimitiveStartContent.HEARTH.get());
            h.setBlock(FORGE, PrimitiveStartContent.BLOOMERY.get());
            var mud = new ItemStack(Items.MUD);
            var drying = HearthMaterials.dry(mud).orElseThrow();
            var burning = mass(new ItemStack(Items.OAK_LOG)).plus(HearthMaterials.oxygen().elementalComposition());
            var potteryInputs = mass(mud).plus(burning);
            at(1, () -> use(HEARTH, mud));
            at(3, () -> use(HEARTH, ItemStack.EMPTY));
            at(210, () -> use(HEARTH, new ItemStack(Items.OAK_LOG)));
            at(578, () -> {
                collect(HEARTH, false);
                pot = take(s -> s.is(PrimitiveStartContent.CLAY_RETORT.get()), "fired pot");
                sand = take(HearthMaterials::sand, "tempering sand");
                water = take(s -> HearthCopper.read(s).equals(drying.water()), "mud water");
                var out = collectPackets().plus(HearthCopper.read(sand)).plus(HearthCopper.read(water));
                h.assertTrue(mud.isEmpty() && drying.water().totalMicrograms() == 306_000_000_000L
                        && potteryInputs.equals(mass(pot).plus(out.elementalComposition())), "Pottery recovers all water and emissions");
            });
            at(580, () -> use(HEARTH, pot));
            at(582, () -> use(HEARTH, sand));
            at(584, () -> use(HEARTH, new ItemStack(Items.OAK_LOG, 3)));
            at(1070, () -> {
                collect(HEARTH, false);
                fuel = take(s -> s.is(Items.CHARCOAL), "retort charcoal");
                var vessel = take(s -> s.is(PrimitiveStartContent.CLAY_RETORT.get()), "returned pot");
                var input = burning.plus(mass(new ItemStack(Items.OAK_LOG, 2))).plus(drying.sand().elementalComposition());
                h.assertTrue(vessel.getCount() == 1 && pot.isEmpty() && sand.isEmpty() && HearthCopper.fuel(fuel)
                        && input.equals(mass(fuel).plus(collectPackets().elementalComposition())), "All charring products and reusable pot");
            });

            // Two incoming steel ingots, charcoal for reheating and reusable tools are workshop stock.
            var hammer = new ItemStack(PrimitiveStartContent.FORGE_HAMMER.get());
            var tube = new ItemStack(PrimitiveStartContent.CLAY_TUYERE.get());
            for (int i = 0; i < 2; i++) {
                int index = i, start = 10 + 220 * i;
                at(start, () -> use(FORGE, new ItemStack(SteelContent.STEEL_INGOT.get())));
                at(start + 2, () -> use(FORGE, new ItemStack(Items.CHARCOAL)));
                at(start + 4, () -> use(FORGE, tube));
                at(start + 70, () -> use(FORGE, tube));
                for (int hit = 0; hit < 6; hit++) at(start + 137 + hit * 6, () -> use(FORGE, hammer));
                at(start + 170, () -> {
                    collect(FORGE, false);
                    frames[index] = take(SteelForgingProcess::isProduct, "hot-forged frame");
                    var heat = mass(new ItemStack(Items.CHARCOAL)).plus(HearthCopper.AIR.elementalComposition());
                    h.assertTrue(hammer.getDamageValue() == (index + 1) * 6 && frames[index].getCount() == 1
                            && heat.equals(collectPackets().elementalComposition()), "Forging residues and hammer wear " + index);
                });
            }
        }

        void industrialWater() {
            h.setBlock(HEARTH, WaterPurificationContent.MINERAL_SPRING.get());
            h.setBlock(FORGE, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            var purifier = (WaterPurificationBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(FORGE));
            // Previously produced industrial stock remains usable even with the opening rules disabled.
            for (int i = 0; i < 2; i++) frames[i] = new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get());
            fuel = new ItemStack(Items.CHARCOAL);
            at(1, () -> {
                collect(HEARTH, false);
                var packet = take(WaterBatchPackets::valid, "spring draw");
                feed = WaterBatchPackets.require(packet).inputLedger();
                use(FORGE, packet);
                h.assertTrue(packet.isEmpty(), "Natural water accepted by purifier");
            });
            for (int i = 0; i < 20; i++) at(4 + i * 5, () -> use(FORGE, ItemStack.EMPTY));
            at(108, () -> {
                var product = purifier.itemHandler().getStackInSlot(WaterPurificationBlockEntity.DISTILLATE).copy();
                collect(FORGE, true);
                water = take(s -> ItemStack.matches(product, s), "purified water");
                h.assertTrue(purifier.energyStorage().getEnergyStored() == 0 && purifier.inputMillibuckets() == 0
                        && feed.elementalComposition().equals(collectPackets().plus(HearthCopper.read(water)).elementalComposition()),
                        "Manual purification preserves distillate, residual water, salts and cake");
            });
        }

        ItemStack craft(Item item, ItemStack... cells) {
            var table = new CraftingMenu(70, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(TABLE)));
            player.containerMenu = table;
            var bill = MaterialComposition.ZERO;
            for (int i = 0; i < cells.length; i++) {
                if (cells[i].isEmpty()) continue;
                h.assertTrue(cells[i].getCount() == 1, "One real part per cell of " + item);
                bill = bill.plus(mass(cells[i]));
                table.getSlot(i + 1).set(cells[i]);
            }
            table.clicked(0, 0, ClickType.PICKUP, player);
            var result = table.getCarried();
            table.setCarried(ItemStack.EMPTY);
            h.assertTrue(result.is(item) && result.getCount() == 1 && mass(result).equals(bill), "Loaded crafting bill for " + item);
            for (int slot = 1; slot <= 9; slot++) h.assertTrue(!table.getSlot(slot).hasItem(), "Consumed crafting slot " + slot);
            player.closeContainer();
            return result;
        }

        void place(BlockPos site, ItemStack body) {
            player.setYRot(180);
            player.setYHeadRot(180);
            player.setXRot(0);
            player.setItemInHand(InteractionHand.MAIN_HAND, body);
            var support = h.absolutePos(site.below());
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
            h.assertTrue(((BlockItem) body.getItem()).place(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, body, hit))
                    .consumesAction() && body.isEmpty(), "Place crafted body once at " + site);
        }

        void loadPress(String mode, ItemStack stack) {
            menu = (FormingMenu) press.createMenu(71, player.getInventory(), player);
            player.containerMenu = menu;
            var recipes = menu.recipes();
            for (int i = 0; i < recipes.size(); i++) {
                if (!recipes.get(i).id().toString().equals("astratech:forming/" + mode)) continue;
                h.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + i), "Select " + mode);
                menu.setCarried(stack);
                menu.clicked(FormingBlockEntity.INPUT, 0, ClickType.PICKUP, player);
                h.assertTrue(menu.getCarried().isEmpty() && menu.status() == FormingMenu.READY && press.progress() == 0,
                        "Loaded " + mode + " through the press menu");
                return;
            }
            throw new AssertionError("Missing forming recipe " + mode);
        }

        ItemStack unloadPress(Item expected, int count) {
            h.assertTrue(press.progress() == 0 && press.energyStorage().getEnergyStored() == 0
                    && !menu.getSlot(FormingBlockEntity.INPUT).hasItem(), "Finished without electrical input");
            menu.clicked(FormingBlockEntity.OUTPUT, 0, ClickType.PICKUP, player);
            var result = menu.getCarried();
            menu.setCarried(ItemStack.EMPTY);
            h.assertTrue(result.is(expected) && result.getCount() == count && !menu.getSlot(FormingBlockEntity.OUTPUT).hasItem(),
                    "Extract " + count + " of " + expected + " once");
            player.closeContainer();
            return result;
        }

        void manual(int start, String mode, Supplier<ItemStack> stock, int strokes, Item expected, int count, Consumer<ItemStack> keep) {
            at(start, () -> loadPress(mode, stock.get()));
            for (int i = 0; i < strokes; i++) {
                int step = i + 1;
                at(start + 1 + i * 5, () -> {
                    h.assertTrue(player.getOffhandItem().isEmpty() && menu.strokeMultiplier() == 1
                            && menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                            && !menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                            && press.progress() == step % strokes, "Single hand stroke " + step + " on " + mode);
                    if (step == strokes) keep.accept(unloadPress(expected, count));
                });
            }
        }

        void buildAndRun(int start) {
            at(start, () -> {
                var body = craft(FormingContent.MANUAL_FORMING_PRESS.get().asItem(),
                        iron(), copper(), iron(), iron(), copper(), iron(), brick(), brick(), brick());
                place(PRESS, body);
                press = (FormingBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(PRESS));
            });
            manual(start + 4, "iron_plate", SteamWorkshopGameTests::iron, 20, EngineeringItems.IRON_PLATE.get(), 2, s -> ironPlates = s);
            manual(start + 104, "copper_plate", SteamWorkshopGameTests::copper, 20, EngineeringItems.COPPER_PLATE.get(), 2, s -> copperPlates = s);
            manual(start + 204, "copper_rod", SteamWorkshopGameTests::copper, 10, EngineeringItems.COPPER_ROD.get(), 4, s -> rods = s);
            at(start + 253, () -> {
                var shaft = craft(NativePowerContent.NATIVE_SHAFT.get().asItem(), ItemStack.EMPTY, rods.split(1), ItemStack.EMPTY,
                        iron(), rods.split(1), iron(), ItemStack.EMPTY, rods.split(1), ItemStack.EMPTY);
                var body = craft(LowPressureSteamEngineContent.ENGINE_ITEM.get(), frames[0], ironPlates.split(1), frames[1],
                        copperPlates.split(1), ironPlates.split(1), copperPlates.split(1), brick(), shaft, brick());
                h.assertTrue(rods.getCount() == 1 && mass(body).equals(LowPressureSteamEngineContent.ENGINE_BOM)
                        && !MaterialProfiles.isRefiningAllowed(body), "Only one shaft goes into the assembled engine");
                place(ENGINE, body);
                engine = (SteamEngineBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(ENGINE));
                h.assertTrue(engine.facing() == press.facing() && engine.getBlockPos().relative(engine.facing()).equals(press.getBlockPos()),
                        "The engine front touches the press rear directly");
            });
            // Prepare the remaining parts of the downstream purifier before starting the boiler.
            manual(start + 260, "copper_wire", () -> rods, 10, EngineeringItems.COPPER_WIRE.get(), 2, s -> wire = s);
            manual(start + 310, "copper_rod", SteamWorkshopGameTests::copper, 10, EngineeringItems.COPPER_ROD.get(), 4, s -> rods = s);
            at(start + 364, () -> {
                loadPress("copper_plate", copper());
                player.closeContainer();
                remainingFuel = MaterialProfiles.refiningLedger(fuel).orElseThrow();
                remainingWater = ImpurityMaterials.requireContents(water);
                feed = remainingFuel.plus(remainingWater);
                use(ENGINE, fuel);
                use(ENGINE, water);
                h.assertTrue(fuel.isEmpty() && water.isEmpty() && engine.storedWork() == 0 && engine.chemicalHeatMilliJoules() == 0,
                        "Intact fuel and whole recovered water accepted before heating");
            });
            for (int i = 1; i <= 5; i++) {
                int charge = i;
                at(start + 364 + 44 * i, () -> recoverCharge(charge));
            }
            at(start + 590, () -> {
                menu = (FormingMenu) press.createMenu(72, player.getInventory(), player);
                player.containerMenu = menu;
                var output = unloadPress(EngineeringItems.COPPER_PLATE.get(), 2);
                h.assertTrue(mass(output).equals(mass(copper())), "One whole ingot is now two plates");
                controller = craft(MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get().asItem(), iron(), brick(), iron(),
                        output.split(1), wire.split(1), output.split(1), rods.split(1), brick(), rods.split(1));
                h.assertTrue(output.isEmpty() && rods.getCount() == 2 && wire.getCount() == 1 && !controller.isEmpty()
                        && engine.progress() == 0 && engine.chemicalHeatMilliJoules() == 330_624_000L,
                        "Actual plates go into a purifier with two rods and one wire left over, no sixth charge");
            });
            manual(start + 594, "copper_plate", SteamWorkshopGameTests::copper, 20, EngineeringItems.COPPER_PLATE.get(), 2, s -> copperPlates = s);
            manual(start + 694, "copper_wire", () -> rods.split(1), 10, EngineeringItems.COPPER_WIRE.get(), 2, s -> newWire = s);
            at(start + 744, this::fitGenerator);
            at(start + 746, this::connectPurifier);
            at(start + 772, this::startGenerating);
            for (int i = 1; i <= 9; i++) {
                int charge = i;
                at(start + 772 + 44 * i - 6, () -> returnWater(charge));
                at(start + 772 + 44 * i, () -> collectExhaust(charge));
            }
            at(start + 1200, this::finishPurification);
        }

        void recoverCharge(int n) {
            var dose = remainingWater.partition(7_200_000L);
            remainingWater = dose.remainder();
            remainingFuel = remainingFuel.partition(2_176_000L).remainder();
            h.assertTrue(engine.progress() == 0 && !engine.quarantined() && engine.storedWork() == 0
                    && engine.internalWaterLedger().equals(MaterialLedger.EMPTY) && press.progress() == (4 * n) % 20
                    && press.energyStorage().getEnergyStored() == 0 && engine.chemicalHeatMilliJoules() == 66_124_800L * n
                    && engine.shaftWorkMilliJoules() == 560_000L * n && engine.rejectedHeatMilliJoules() == 65_564_800L * n,
                    "Four paid direct strokes per heat " + n + ", actual press=" + press.progress() + " heat="
                            + engine.chemicalHeatMilliJoules() + " work=" + engine.storedWork() + " shaft=" + engine.shaftWorkMilliJoules());
            var ports = engine.items();
            h.assertTrue(HearthCopper.read(ports.getStackInSlot(SteamEngineBlockEntity.FUEL)).equals(remainingFuel)
                    && HearthCopper.read(ports.getStackInSlot(SteamEngineBlockEntity.WATER)).equals(remainingWater),
                    "Both unconsumed input lots retained at charge " + n);
            collect(ENGINE, n == 5);
            var flue = take(SteamEngineProcess::isFlue, "flue");
            var ash = take(SteamEngineProcess::isAsh, "ash");
            var condensate = take(SteamEngineProcess::isCondensate, "condensate");
            h.assertTrue(HearthCopper.read(flue).totalMicrograms() == 25_088_000L && HearthCopper.read(ash).totalMicrograms() == 160_000L
                    && HearthCopper.read(condensate).equals(dose.portion()), "Every heat returns its original water lot and combustion products");
            recovered = recovered.plus(HearthCopper.read(flue)).plus(HearthCopper.read(ash)).plus(HearthCopper.read(condensate));
            var air = engine.importedAirLedger();
            h.assertTrue(air.equals(SteamEngineProcess.importedAirPerCharge().times(n)) && air.totalMicrograms() == 23_072_000L * n
                    && feed.plus(air).elementalComposition().equals(recovered.plus(remainingWater).plus(remainingFuel).elementalComposition()),
                    "Fuel, water, imported air, residues and condensate close through heat " + n);
            if (n == 5) {
                takeFeedTails();
                h.assertTrue(remainingFuel.totalMicrograms() == 407_989_120_000L, "Five direct charges paid from stock");
            }
            for (int slot = n == 5 ? 0 : SteamEngineBlockEntity.FLUE; slot < ports.getSlots(); slot++) {
                h.assertTrue(ports.getStackInSlot(slot).isEmpty(), "No second collection from port " + slot);
            }
        }

        void takeFeedTails() {
            fuel = take(s -> HearthCopper.read(s).equals(remainingFuel), "unused charcoal lot");
            water = take(s -> HearthCopper.read(s).equals(remainingWater), "unused boiler water");
            h.assertTrue(HearthCopper.read(fuel).plus(HearthCopper.read(water)).equals(remainingFuel.plus(remainingWater))
                    && collectPackets().equals(MaterialLedger.EMPTY), "Sneak-collect returns both feed tails once");
        }

        IEnergyStorage energy(BlockPos pos, Direction face) {
            return TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, h.absolutePos(pos), face);
        }

        void fitGenerator() {
            var body = craft(NativePowerContent.MECHANICAL_GENERATOR.get().asItem(),
                    copperPlates.split(1), wire.split(1), copperPlates.split(1),
                    newWire.split(1), iron(), newWire.split(1), brick(), iron(), brick());
            h.assertTrue(copperPlates.isEmpty() && wire.isEmpty() && newWire.isEmpty() && rods.getCount() == 1
                    && mass(body).totalMicrograms() == 8_148_000_000_000L
                    && !MaterialProfiles.isRefiningAllowed(body), "Use the spare wire and one spare rod for the generator");
            var oldInput = energy(PRESS, null);
            var pick = new ItemStack(Items.STONE_PICKAXE);
            player.setItemInHand(InteractionHand.MAIN_HAND, pick);
            var pos = h.absolutePos(PRESS);
            h.assertTrue(player.gameMode.destroyBlock(pos) && pick.getDamageValue() == 1 && press.isRemoved()
                    && oldInput != null && oldInput.receiveEnergy(20, false) == 0, "Detached press no longer accepts FE");
            var pressItem = FormingContent.MANUAL_FORMING_PRESS.get().asItem();
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos), e -> e.getItem().is(pressItem));
            h.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1, "Recover one intact press");
            drops.get(0).setPickUpDelay(0);
            drops.get(0).playerTouch(player);
            h.assertTrue(player.getInventory().countItem(pressItem) == 1 && drops.get(0).isRemoved(), "Keep the press in inventory");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            place(GENERATOR, body);
            generator = (NativePowerBlockEntity) h.getLevel().getBlockEntity(pos);
            var out = energy(GENERATOR, Direction.SOUTH);
            h.assertTrue(generator.facing() == engine.facing() && generator.facing() == Direction.SOUTH
                    && energy(GENERATOR, Direction.NORTH) == null && energy(GENERATOR, Direction.UP) == null
                    && out != null && out.canExtract() && !out.canReceive() && out.receiveEnergy(12, false) == 0
                    && generator.receiveWork(1, Direction.NORTH, true) == 0 && generator.storedWork() == 0
                    && generator.storedEnergy() == 0, "An unloaded generator cannot claim shaft work or receive FE, facing=" + generator.facing() + " port=" + out);
        }

        void connectPurifier() {
            place(PURIFIER, controller);
            purifier = (WaterPurificationBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(PURIFIER));
            var input = energy(PURIFIER, Direction.NORTH);
            h.assertTrue(input != null && input.canReceive() && !input.canExtract() && input.receiveEnergy(201, true) == 200
                    && generator.receiveWork(4, Direction.SOUTH, true) == 0 && generator.receiveWork(5, Direction.NORTH, true) == 4
                    && generator.receiveWork(5, Direction.NORTH, true) == 4 && generator.storedEnergy() == 0
                    && generator.storedWork() == 0 && input.getEnergyStored() == 0, "Repeated previews do not spend work or mint FE");

            h.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
            var spring = (MineralSpringBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(SPRING));
            int reserve = spring.remainingMillibuckets();
            var sample = spring.drain(1_000, true);
            collect(SPRING, false);
            var raw = take(WaterBatchPackets::valid, "fresh spring draw for powered distillation");
            draw = WaterBatchPackets.require(raw);
            h.assertTrue(draw.equals(sample) && draw.inputMillibuckets() == 1_000 && reserve == 64_000
                    && spring.remainingMillibuckets() == reserve - 1_000, "Take one actual spring batch after a dry run");
            use(ENGINE, raw);
            h.assertTrue(raw.getCount() == 1 && WaterBatchPackets.require(raw).equals(draw)
                    && engine.items().getStackInSlot(SteamEngineBlockEntity.WATER).isEmpty(), "Boiler refuses unpurified water intact");
            use(PURIFIER, raw);
            h.setBlock(ENGINE.above(), Blocks.REDSTONE_BLOCK);
            use(ENGINE, fuel);
            use(ENGINE, water);
            h.assertTrue(raw.isEmpty() && fuel.isEmpty() && water.isEmpty() && purifier.inputLedger().equals(draw.inputLedger()),
                    "Load the assembled purifier and reuse both actual boiler tails");
        }

        void startGenerating() {
            h.assertTrue(engine.progress() == 0 && engine.chemicalHeatMilliJoules() == 330_624_000L
                    && engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(5))
                    && boilerLot(SteamEngineBlockEntity.FUEL).equals(remainingFuel)
                    && boilerLot(SteamEngineBlockEntity.WATER).equals(remainingWater), "Redstone holds both feeds without payment");
            checkPower(0);
            waterLoop = remainingWater.partition(7_200_000L);
            h.setBlock(ENGINE.above(), Blocks.AIR);
        }

        MaterialLedger boilerLot(int slot) {
            return HearthCopper.read(engine.items().getStackInSlot(slot));
        }

        void checkPower(int n) {
            int heats = 5 + n;
            long shaft = engine.shaftWorkMilliJoules();
            long heat = engine.chemicalHeatMilliJoules();
            long loss = engine.rejectedHeatMilliJoules();
            h.assertTrue(!engine.quarantined() && engine.progress() == 0 && engine.storedWork() == 0
                    && engine.internalWaterLedger().equals(MaterialLedger.EMPTY) && heat == 66_124_800L * heats
                    && shaft == 560_000L * heats && loss == 65_564_800L * heats && heat == shaft + loss,
                    "Heat, mechanical work and losses close after charge " + heats);
            // The first 20 shaft strokes drove the press. Only subsequent strokes reach the generator.
            long electricStrokes = (shaft - 2_800_000L) / 140_000L;
            int paid = Math.min(20, 48 * n / 20);
            var input = energy(PURIFIER, Direction.NORTH);
            int stored = input.getEnergyStored();
            h.assertTrue(generator.operational() && !purifier.quarantined() && generator.storedWork() == 0
                    && generator.storedEnergy() == 0 && electricStrokes == 4L * n && electricStrokes * 12 == 20 * paid + stored
                    && input.extractEnergy(32, false) == 0 && input.getEnergyStored() == stored,
                    "All generated FE paid for distillation or retained at charge " + n + ", stored=" + stored);
            var ports = purifier.itemHandler();
            if (n < 9) {
                h.assertTrue(purifier.progress() == paid && purifier.inputMillibuckets() == 1_000
                        && purifier.inputLedger().equals(draw.inputLedger())
                        && ports.extractItem(WaterPurificationBlockEntity.INPUT, 1, false).isEmpty(),
                        "One source batch remains pinned at step " + paid);
                for (int slot = WaterPurificationBlockEntity.DISTILLATE; slot < ports.getSlots(); slot++) {
                    h.assertTrue(ports.getStackInSlot(slot).isEmpty(), "No partial product in slot " + slot + " at step " + paid);
                }
                if (n == 8) h.assertTrue(purifier.progress() == 19 && stored == 4, "384 FE buys only nineteen steps");
            } else {
                h.assertTrue(purifier.progress() == 0 && purifier.inputMillibuckets() == 0 && stored == 32,
                        "432 FE pays the first 400 FE batch and leaves 32 FE");
            }
        }

        void returnWater(int n) {
            checkPower(n);
            remainingFuel = remainingFuel.partition(2_176_000L).remainder();
            h.assertTrue(boilerLot(SteamEngineBlockEntity.FUEL).equals(remainingFuel)
                    && boilerLot(SteamEngineBlockEntity.WATER).equals(waterLoop.remainder())
                    && boilerLot(SteamEngineBlockEntity.CONDENSATE).equals(waterLoop.portion()),
                    "Recover the same unaltered 7.2 g water dose after electric charge " + n);
            remainingWater = waterLoop.remainder().plus(waterLoop.portion());
            var flue = boilerLot(SteamEngineBlockEntity.FLUE);
            var ash = boilerLot(SteamEngineBlockEntity.ASH);
            for (int attempt = 0; attempt < 2; attempt++) {
                use(ENGINE, lever);
                h.assertTrue(lever.is(Items.LEVER) && lever.getCount() == 1 && boilerLot(SteamEngineBlockEntity.WATER).equals(remainingWater)
                        && engine.items().getStackInSlot(SteamEngineBlockEntity.CONDENSATE).isEmpty()
                        && boilerLot(SteamEngineBlockEntity.FLUE).equals(flue) && boilerLot(SteamEngineBlockEntity.ASH).equals(ash),
                        "Return water once without moving the combustion products, attempt " + attempt);
            }
        }

        void collectExhaust(int n) {
            checkPower(n);
            h.assertTrue(boilerLot(SteamEngineBlockEntity.FUEL).equals(remainingFuel)
                    && boilerLot(SteamEngineBlockEntity.WATER).equals(remainingWater), "Pending exhaust prevents a new charge");
            collect(ENGINE, n == 9);
            var flue = HearthCopper.read(take(SteamEngineProcess::isFlue, "generator flue"));
            var ash = HearthCopper.read(take(SteamEngineProcess::isAsh, "generator ash"));
            recovered = recovered.plus(flue).plus(ash);
            var air = engine.importedAirLedger();
            h.assertTrue(flue.totalMicrograms() == 25_088_000L && ash.totalMicrograms() == 160_000L
                    && air.equals(SteamEngineProcess.importedAirPerCharge().times(5 + n))
                    && air.totalMicrograms() == 23_072_000L * (5 + n)
                    && feed.plus(air).elementalComposition().equals(recovered.plus(remainingWater).plus(remainingFuel).elementalComposition()),
                    "Count the returned water once and retain all emissions after electric charge " + n);
            if (n == 9) takeFeedTails();
            else h.assertTrue(collectPackets().equals(MaterialLedger.EMPTY), "No duplicate water or emissions in inventory");
            for (int slot = n == 9 ? 0 : SteamEngineBlockEntity.FLUE; slot < SteamEngineBlockEntity.SLOTS; slot++) {
                h.assertTrue(engine.items().getStackInSlot(slot).isEmpty(), "Boiler port emptied once " + slot);
            }
        }

        void finishPurification() {
            // Wait longer than a full heat after removing the feed. Do not hand-crank this purifier.
            checkPower(9);
            h.assertTrue(engine.chemicalHeatMilliJoules() == 925_747_200L && engine.shaftWorkMilliJoules() == 7_840_000L
                    && engine.rejectedHeatMilliJoules() == 917_907_200L && engine.importedAirLedger().totalMicrograms() == 323_008_000L
                    && remainingFuel.totalMicrograms() == 407_969_536_000L
                    && remainingWater.totalMicrograms() == (PrimitiveStartConfig.enabled() ? 305_964_000_000L : 961_211_790L),
                    "Five direct and nine generating charges, with no fifteenth fuel payment");
            var plan = draw.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
            var ports = purifier.itemHandler();
            var pure = HearthCopper.read(ports.getStackInSlot(WaterPurificationBlockEntity.DISTILLATE));
            var salt = HearthCopper.read(ports.getStackInSlot(WaterPurificationBlockEntity.SALT));
            var cake = HearthCopper.read(ports.getStackInSlot(WaterPurificationBlockEntity.CAKE));
            var residual = HearthCopper.read(ports.getStackInSlot(WaterPurificationBlockEntity.RESIDUAL));
            h.assertTrue(plan.productMillibuckets() == 999 && pure.equals(plan.pureWater()) && pure.totalMicrograms() == 997_211_790L
                    && residual.totalMicrograms() == 996_210L && salt.plus(cake).plus(residual).equals(plan.residual()),
                    "999 mB of distilled water and every source lot of the residual stream");
            for (var entry : draw.sourceLot().constituents().amountsMicrograms().entrySet()) {
                var expected = MaterialLedger.of(entry.getKey(), entry.getValue());
                var identity = entry.getKey().identity();
                if (identity.equals(WaterPurificationMaterials.HALITE)) h.assertTrue(salt.equals(expected), "All source salt in the salt port");
                else if (identity.equals(WaterPurificationMaterials.CALCITE)) h.assertTrue(cake.equals(expected), "All carbonate in the filter cake");
                else h.assertTrue(identity.equals(WaterPurificationMaterials.WATER)
                        && pure.plus(residual).elementalComposition().equals(expected.elementalComposition()), "Distillate and residual water close");
            }
            collect(PURIFIER, true);
            var products = collectPackets();
            h.assertTrue(products.equals(pure.plus(salt).plus(cake).plus(residual)), "Recover every product in inventory once");
            collect(PURIFIER, true);
            collect(ENGINE, true);
            h.assertTrue(collectPackets().equals(MaterialLedger.EMPTY) && purifier.energyStorage().getEnergyStored() == 32,
                    "Repeated harvest neither creates a second batch nor spends the electrical reserve");
            var inputs = feed.plus(engine.importedAirLedger()).plus(draw.inputLedger());
            var outputs = recovered.plus(HearthCopper.read(fuel)).plus(HearthCopper.read(water)).plus(products);
            h.assertTrue(inputs.elementalComposition().equals(outputs.elementalComposition()),
                    "Boiler feed, air and the mineral spring close against all retained lots and emissions");
            players.close();
            h.succeed();
        }
    }
}
