package org.astratech.content.steampower;

import java.util.List;
import java.util.function.Predicate;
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
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.electrochemistry.WetElectrolysisContent;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentMaterials;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.processing.ProcessingBatch;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.ModContent;

import static org.astratech.content.steampower.SteamEngineBlockEntity.*;

/** The upstream workshop supplies a press, engine, generator and tested ceramic and carbon parts.
 *  A single engine first drives the rolls and then powers the electrode station through the generator.
 *  The whole run uses normal world ticks, with no injected FE, work pulses or clock changes. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class SteamCathodeGameTests {
    private static final BlockPos ENGINE = new BlockPos(2, 3, 2), DRIVE = ENGINE.south(), BENCH = DRIVE.south();
    private static final BlockPos TABLE = new BlockPos(4, 3, 3), STAND = new BlockPos(3, 3, 4);
    private static final int ROLL_HEATS = 15, POWER_HEATS = 14, INTERVAL = 44;

    @GameTest(template = "empty", batch = "first_steam_workshop", timeoutTicks = 1550)
    public static void steamRolledIronBecomesAPaidCathodeInTheDiaphragmCellCore(GameTestHelper h) {
        var players = new GameTestPlayers(h);
        try { new Run(h, players).start(); }
        catch (RuntimeException | Error problem) { players.close(); throw problem; }
    }

    private static MaterialComposition mass(ItemStack stack) {
        return MaterialProfiles.require(stack).times(stack.getCount());
    }

    private static final class Run {
        final GameTestHelper h;
        final GameTestPlayers players;
        final ServerPlayer player;
        final ItemStack lever = new ItemStack(Items.LEVER);
        final ItemStack rod = new ItemStack(EngineeringItems.COPPER_ROD.get());
        final ItemStack iron = new ItemStack(Items.IRON_INGOT, 3);
        final ItemStack bricks = new ItemStack(ModContent.KILN_BRICKS.get(), 3);
        final ItemStack charcoal = new ItemStack(Items.CHARCOAL);
        final ItemStack anode = new ItemStack(EngineeringComponentContent.BAKED_CARBON_ANODE.get());
        final ItemStack diaphragm = new ItemStack(EngineeringComponentContent.CERAMIC_DIAPHRAGM.get());
        final ItemStack pipes = new ItemStack(EngineeringComponentContent.CERAMIC_GAS_PATH.get(), 2);
        final MaterialComposition rawParts = mass(rod).plus(mass(iron)).plus(mass(bricks))
                .plus(mass(anode)).plus(mass(diaphragm)).plus(mass(pipes));
        // One complete charge made up of two separate lots. A replacement default lot must fail this test.
        final MaterialLedger water = EngineeringComponentMaterials.water(3_600_001L)
                .plus(EngineeringComponentMaterials.water(3_599_999L));
        final MaterialLedger initialFuel = MaterialStackPacking.readCanonicalStack(charcoal);
        MaterialLedger fuel = initialFuel, emissions = MaterialLedger.EMPTY;
        SteamEngineBlockEntity engine;
        FormingBlockEntity press;
        FormingMenu menu;
        NativePowerBlockEntity generator;
        ComponentWorkstationBlockEntity bench;
        ItemStack wires, spare, electrodeFeed, plateSnapshot;
        MaterialComposition benchBill;
        int paid;
        boolean committed;

        Run(GameTestHelper h, GameTestPlayers players) {
            this.h = h;
            this.players = players;
            player = players.create();
        }

        void at(int tick, Runnable task) {
            h.runAfterDelay(tick, () -> {
                try { task.run(); }
                catch (RuntimeException | Error problem) { players.close(); throw problem; }
            });
        }

        void start() {
            for (var site : List.of(STAND, ENGINE, DRIVE, BENCH)) h.setBlock(site.below(), Blocks.STONE);
            h.setBlock(TABLE, Blocks.CRAFTING_TABLE);
            var feet = h.absolutePos(STAND);
            player.teleportTo(h.getLevel(), feet.getX() + .5, feet.getY(), feet.getZ() + .5, 180, 0);
            at(1, () -> {
                place(ENGINE, new ItemStack(LowPressureSteamEngineContent.ENGINE_ITEM.get()));
                place(DRIVE, new ItemStack(FormingContent.MANUAL_FORMING_PRESS.get()));
                engine = TestStackData.getBlockEntity(h, ENGINE);
                press = TestStackData.getBlockEntity(h, DRIVE);
                h.assertTrue(engine.facing() == Direction.SOUTH && press.facing() == engine.facing()
                        && water.amountsMicrograms().size() == 2, "Aligned press and two measured water lots");
                loadPress("copper_wire", rod);
            });
            for (int step = 1; step <= 10; step++) {
                int n = step;
                at(5 * n, () -> h.assertTrue(menu.strokeMultiplier() == 1 && menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                        && press.progress() == n % 10, "Draw the spare copper rod by hand, stroke " + n));
            }
            at(55, () -> {
                wires = unloadPress(EngineeringItems.COPPER_WIRE.get(), 2);
                loadPress("iron_plate", iron);
                player.closeContainer();
                use(ENGINE, charcoal, false);
            });
            int start = 60;
            at(start, () -> use(ENGINE, ImpurityMaterials.create(water), false));
            for (int i = 1; i <= ROLL_HEATS; i++) {
                int heat = i;
                at(start + INTERVAL * i - 5, () -> {
                    var slots = press.automationInventory();
                    h.assertTrue(press.progress() == 4 * heat % 20 && press.energyStorage().getEnergyStored() == 0
                            && slots.getStackInSlot(FormingBlockEntity.INPUT).getCount() == 3 - heat / 5
                            && slots.getStackInSlot(FormingBlockEntity.OUTPUT).getCount() == 2 * (heat / 5),
                            "Four real rolling strokes per charge, two plates per completed ingot at heat " + heat);
                    returnWater(heat);
                });
                // Hold the last exhaust while replacing the empty press. No paid steam is left to expire.
                if (i < ROLL_HEATS) at(start + INTERVAL * i, () -> collectBoiler(heat));
            }
            int switched = start + INTERVAL * ROLL_HEATS;
            at(switched, this::changeDrive);
            at(switched + 4, () -> use(BENCH, ItemStack.EMPTY, true));
            at(switched + 8, () -> use(BENCH, ItemStack.EMPTY, true));
            at(switched + 12, () -> {
                h.assertTrue(bench.mode() == Mode.CATHODE_FORM, "Two sneak-empty actions choose cathode forming");
                plateSnapshot = electrodeFeed.copy();
                use(BENCH, electrodeFeed, false);
            });
            int generation = switched + 36;
            at(generation, () -> {
                h.assertTrue(bench.progress() == 0 && bench.energyStorage().getEnergyStored() == 0
                        && bench.result() == ProcessingBatch.TickResult.NEEDS_HEAT && engine.progress() == 0,
                        "The plate remains unpaid while the last rolling exhaust blocks the boiler");
                collectBoiler(ROLL_HEATS);
            });
            for (int tick = 1; tick <= POWER_HEATS * INTERVAL; tick++) {
                int time = tick;
                at(generation + tick, () -> observeTick(time));
            }
            at(generation + POWER_HEATS * INTERVAL + 32, this::finish);
        }

        void place(BlockPos site, ItemStack stack) {
            h.assertTrue(player.getMainHandItem().isEmpty(), "Keep all collected products before placement");
            // Six-way generator placement follows the view yaw, while horizontal machines use body yaw.
            player.setYRot(180);
            player.setYHeadRot(180);
            player.setXRot(0);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var support = h.absolutePos(site.below());
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, .5, 0), Direction.UP, support, false);
            var placement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit);
            h.assertTrue(placement.getNearestLookingDirection() == Direction.NORTH && placement.getHorizontalDirection() == Direction.NORTH,
                    "Player faces north for both six-way and horizontal placement at " + site);
            h.assertTrue(((BlockItem) stack.getItem()).place(placement)
                    .consumesAction() && stack.isEmpty(), "Place a single body at " + site);
        }

        void use(BlockPos site, ItemStack held, boolean sneak) {
            h.assertTrue(player.getMainHandItem().isEmpty(), "Collect the previous output before using " + site);
            var pos = h.absolutePos(site);
            var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
            player.setShiftKeyDown(sneak);
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
            try {
                h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), held, InteractionHand.MAIN_HAND, hit).consumesAction(),
                        "Survival action at " + site);
            } finally { player.setShiftKeyDown(false); }
            if (held == lever) {
                h.assertTrue(player.getMainHandItem() == lever && lever.is(Items.LEVER) && lever.getCount() == 1, "Keep the lever");
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            } else h.assertTrue(held.isEmpty(), "The machine must accept the complete feed");
        }

        ItemStack take(Predicate<ItemStack> predicate) {
            var inv = player.getInventory();
            for (int i = 0; i < inv.items.size(); i++) {
                var stack = inv.getItem(i);
                if (!stack.isEmpty() && predicate.test(stack)) return inv.removeItemNoUpdate(i);
            }
            throw new AssertionError("Missing recovered item in " + inv.items);
        }

        void openPress() {
            menu = (FormingMenu) press.createMenu(72, player.getInventory(), player);
            player.containerMenu = menu;
        }

        void loadPress(String path, ItemStack input) {
            openPress();
            var recipes = menu.recipes();
            for (int i = 0; i < recipes.size(); i++) {
                if (!recipes.get(i).id().toString().equals("astratech:forming/" + path)) continue;
                h.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + i), "Select " + path);
                menu.setCarried(input);
                menu.clicked(FormingBlockEntity.INPUT, 0, ClickType.PICKUP, player);
                h.assertTrue(menu.getCarried().isEmpty() && menu.status() == FormingMenu.READY, "Feed the press for " + path);
                return;
            }
            throw new AssertionError("Missing forming program " + path);
        }

        ItemStack unloadPress(Item expected, int count) {
            menu.clicked(FormingBlockEntity.OUTPUT, 0, ClickType.PICKUP, player);
            var product = menu.getCarried();
            menu.setCarried(ItemStack.EMPTY);
            h.assertTrue(product.is(expected) && product.getCount() == count && !menu.getSlot(FormingBlockEntity.INPUT).hasItem()
                    && !menu.getSlot(FormingBlockEntity.OUTPUT).hasItem() && press.energyStorage().getEnergyStored() == 0,
                    "Recover the complete formed batch of " + expected);
            player.closeContainer();
            return product;
        }

        void returnWater(int n) {
            var ports = engine.items();
            h.assertTrue(engine.operational() && engine.progress() == 0 && engine.storedWork() == 0
                    && engine.chemicalHeatMilliJoules() == n * 66_124_800L && engine.shaftWorkMilliJoules() == n * 560_000L
                    && engine.rejectedHeatMilliJoules() == n * 65_564_800L && engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                    && ports.getStackInSlot(WATER).isEmpty()
                    && SteamEngineProcess.readSteamWater(ports.getStackInSlot(CONDENSATE)).equals(water),
                    "All four strokes delivered and both measured water lots condensed at heat " + n);
            use(ENGINE, lever, false);
            h.assertTrue(ports.getStackInSlot(CONDENSATE).isEmpty()
                    && SteamEngineProcess.readSteamWater(ports.getStackInSlot(WATER)).equals(water),
                    "The lever returns the two original water lots at heat " + n);
        }

        void collectBoiler(int n) {
            var ports = engine.items();
            boolean last = n == ROLL_HEATS + POWER_HEATS;
            fuel = fuel.partition(2_176_000L).remainder();
            h.assertTrue(ImpurityMaterials.requireContents(ports.getStackInSlot(FUEL)).equals(fuel)
                    && SteamEngineProcess.readSteamWater(ports.getStackInSlot(WATER)).equals(water),
                    "Only one fuel payment while flue and ash wait at heat " + n);
            use(ENGINE, ItemStack.EMPTY, last);
            var flue = MaterialStackPacking.readCanonicalStack(take(SteamEngineProcess::isFlue));
            var ash = MaterialStackPacking.readCanonicalStack(take(SteamEngineProcess::isAsh));
            emissions = emissions.plus(flue).plus(ash);
            var air = engine.importedAirLedger();
            h.assertTrue(flue.totalMicrograms() == 25_088_000L && ash.totalMicrograms() == 160_000L
                    && air.equals(SteamEngineProcess.importedAirPerCharge().times(n))
                    && initialFuel.plus(water).plus(air).elementalComposition()
                    .equals(fuel.plus(water).plus(emissions).elementalComposition()), "Retain every combustion product at heat " + n);
            if (last) {
                var tail = take(SteamEngineProcess::acceptsFuel);
                var recovered = take(SteamEngineProcess::acceptsWater);
                h.assertTrue(MaterialStackPacking.readCanonicalStack(tail).equals(fuel)
                        && SteamEngineProcess.readSteamWater(recovered).equals(water), "Recover all unburned fuel and both water lots");
            }
            for (int i = last ? FUEL : FLUE; i < SLOTS; i++) h.assertTrue(ports.getStackInSlot(i).isEmpty(), "Clear port " + i);
            h.assertTrue(player.getInventory().isEmpty(), "No duplicate products at heat " + n);
        }

        ItemStack craft(Item item, ItemStack... cells) {
            var menu = new CraftingMenu(73, player.getInventory(), ContainerLevelAccess.create(h.getLevel(), h.absolutePos(TABLE)));
            player.containerMenu = menu;
            var total = MaterialComposition.ZERO;
            for (int i = 0; i < cells.length; i++) {
                if (cells[i].isEmpty()) continue;
                h.assertTrue(cells[i].getCount() == 1, "One actual part per occupied slot");
                total = total.plus(mass(cells[i]));
                menu.getSlot(i + 1).set(cells[i]);
            }
            menu.clicked(0, 0, ClickType.PICKUP, player);
            var result = menu.getCarried();
            menu.setCarried(ItemStack.EMPTY);
            h.assertTrue(result.is(item) && result.getCount() == 1 && mass(result).equals(total)
                    && !MaterialProfiles.isRefiningAllowed(result), "Structural assembly consumes its exact bill for " + item);
            for (int i = 1; i <= 9; i++) h.assertTrue(!menu.getSlot(i).hasItem(), "No duplicate component in cell " + i);
            player.closeContainer();
            return result;
        }

        void changeDrive() {
            openPress();
            var plates = unloadPress(EngineeringItems.IRON_PLATE.get(), 6);
            var body = craft(EngineeringComponentContent.COMPONENT_WORKSTATION.get().asItem(),
                    plates.split(1), plates.split(1), plates.split(1), wires.split(1), bricks.split(1), wires.split(1),
                    plates.split(1), bricks.split(1), bricks.split(1));
            benchBill = mass(body);
            electrodeFeed = plates.split(1);
            spare = plates;
            h.assertTrue(benchBill.equals(EngineeringComponentMaterials.WORKSTATION) && spare.getCount() == 1
                    && wires.isEmpty() && bricks.isEmpty(), "Retain one plate beyond the electrode feed and station bill");

            var pick = new ItemStack(Items.STONE_PICKAXE);
            player.setItemInHand(InteractionHand.MAIN_HAND, pick);
            var pos = h.absolutePos(DRIVE);
            h.assertTrue(player.gameMode.destroyBlock(pos) && pick.getDamageValue() == 1 && press.isRemoved(), "Remove the empty press");
            var pressItem = FormingContent.MANUAL_FORMING_PRESS.get().asItem();
            var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos), e -> e.getItem().is(pressItem));
            h.assertTrue(drops.size() == 1, "Recover exactly one press");
            var drop = drops.get(0);
            drop.setPickUpDelay(0);
            drop.playerTouch(player);
            h.assertTrue(drop.isRemoved() && take(s -> s.is(pressItem)).getCount() == 1, "Keep the workshop press");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            place(DRIVE, new ItemStack(NativePowerContent.MECHANICAL_GENERATOR.get()));
            place(BENCH, body);
            generator = TestStackData.getBlockEntity(h, DRIVE);
            bench = TestStackData.getBlockEntity(h, BENCH);
            h.assertTrue(generator.facing() == Direction.SOUTH && generator.storedEnergy() == 0 && generator.storedWork() == 0
                    && bench.energyStorage().getEnergyStored() == 0 && bench.mode() == Mode.CARBON_PRESS,
                    "Generator and freshly crafted station start at zero, facing=" + generator.facing()
                            + ", generator FE=" + generator.storedEnergy() + ", work=" + generator.storedWork()
                            + ", bench FE=" + bench.energyStorage().getEnergyStored() + ", mode=" + bench.mode());
        }

        void observeTick(int tick) {
            var slots = bench.items();
            var output = slots.getStackInSlot(ComponentWorkstationBlockEntity.OUTPUT);
            int step = bench.progress();
            if (output.isEmpty()) {
                h.assertTrue(!committed && (step == paid || step == paid + 1) && step <= 40
                        && ItemStack.matches(slots.getStackInSlot(ComponentWorkstationBlockEntity.INPUT), plateSnapshot),
                        "One step at most and the actual plate stays pinned at tick " + tick);
                paid = step;
            } else {
                h.assertTrue(paid == 40 && step == 0 && output.is(EngineeringComponentContent.IRON_CATHODE.get())
                        && output.getCount() == 1 && slots.getStackInSlot(ComponentWorkstationBlockEntity.INPUT).isEmpty()
                        && (committed || bench.result() == ProcessingBatch.TickResult.COMPLETED),
                        "Only an independent commit after observing all forty paid steps may consume the plate");
                committed = true;
            }
            int stored = bench.energyStorage().getEnergyStored();
            long shaft = engine.shaftWorkMilliJoules() - ROLL_HEATS * 560_000L;
            long retained = generator.storedEnergy() + 12L * generator.storedWork();
            h.assertTrue(!bench.quarantined() && generator.operational() && shaft % 140_000L == 0
                    && shaft / 140_000L * 12L == retained + stored + 16L * paid,
                    "All electric strokes equal retained energy and paid work at tick " + tick + ", step " + paid + ", FE " + stored);
            int n = (tick + INTERVAL - 1) / INTERVAL;
            if (tick == n * INTERVAL - 5) {
                returnWater(ROLL_HEATS + n);
                h.assertTrue(retained == 0 && paid == Math.min(3 * n, 40) && stored == n * 48 - 16 * paid,
                        "Each finished heat delivers 48 FE through the front terminals, heat " + n);
                if (n == 13) reloadUnfinished();
            }
            if (tick == n * INTERVAL) collectBoiler(ROLL_HEATS + n);
        }

        void reloadUnfinished() {
            var oldPower = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, bench.getBlockPos(), Direction.NORTH);
            var oldSlots = bench.items();
            h.assertTrue(oldPower != null && oldPower.canReceive() && oldPower.getEnergyStored() == 0
                    && bench.progress() == 39 && bench.result() == ProcessingBatch.TickResult.NEEDS_HEAT
                    && !bench.selectMode(Mode.CARBON_PRESS), "624 FE cannot finish the fortieth step or change the running program");
            var saved = bench.saveWithFullMetadata();
            bench.load(saved);
            var fresh = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, bench.getBlockPos(), Direction.NORTH);
            h.assertTrue(!oldPower.canReceive() && oldSlots.getStackInSlot(0).isEmpty() && fresh != null && fresh.canReceive()
                    && fresh.getEnergyStored() == 0 && bench.progress() == 39 && bench.mode() == Mode.CATHODE_FORM
                    && ItemStack.matches(plateSnapshot, bench.items().getStackInSlot(0)) && !bench.quarantined(),
                    "Reload keeps the one plate and all 39 paid steps, and invalidates the old ports");
        }

        void finish() {
            h.assertTrue(committed && paid == 40 && bench.energyStorage().getEnergyStored() == 32
                    && engine.chemicalHeatMilliJoules() == 29 * 66_124_800L && engine.progress() == 0
                    && engine.shaftWorkMilliJoules() == 116 * 140_000L && fuel.totalMicrograms() == 407_936_896_000L,
                    "60 direct strokes and 56 electric strokes, no thirtieth heat or additional payment");
            use(BENCH, ItemStack.EMPTY, false);
            var cathode = take(s -> s.is(EngineeringComponentContent.IRON_CATHODE.get()));
            h.assertTrue(cathode.getCount() == 1 && mass(cathode).equals(mass(plateSnapshot)), "Recover the one complete iron electrode");
            use(BENCH, ItemStack.EMPTY, false);
            h.assertTrue(player.getInventory().isEmpty() && bench.energyStorage().getEnergyStored() == 32,
                    "No second harvest and no energy spent on collection");
            for (int i = 0; i < ComponentWorkstationBlockEntity.SLOTS; i++) {
                h.assertTrue(bench.items().getStackInSlot(i).isEmpty(), "No hidden electrode stock in slot " + i);
            }
            var core = craft(WetElectrolysisContent.CELL_CORE.get(), pipes.split(1), anode, pipes.split(1),
                    ItemStack.EMPTY, diaphragm, ItemStack.EMPTY, ItemStack.EMPTY, cathode, ItemStack.EMPTY);
            h.assertTrue(mass(core).equals(WetElectrolysisContent.CORE_BOM) && spare.getCount() == 1
                    && rawParts.equals(mass(core).plus(mass(spare)).plus(benchBill)),
                    "The manufactured cathode enters the cell core. The core, station and spare plate account for every part");
            players.close();
            h.succeed();
        }
    }
}
