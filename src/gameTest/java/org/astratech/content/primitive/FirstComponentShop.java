package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import org.astratech.content.electrochemistry.engineering.ComponentWorkstationBlockEntity;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentProcess.Mode;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Both routes run the same first-components actions and assertions. */
class FirstComponentShop extends BootstrapPower {
    static void schedule(FirstComponentShop r) {
        r.basicStock();
        r.line(9);
        r.makeFuelAndWater();
        r.powerAndWater(); // Five direct heats, nine electric heats and one real 1000 mB spring draw.
        r.addMaterials();
        r.line(3);
        r.buildWorkstation();
        r.generate();
        r.components();
        r.after(5, r::verify);
    }

    static final BlockPos PRESS_AGAIN = new BlockPos(4, 2, 5), WATER_AGAIN = new BlockPos(2, 2, 5);
    static final BlockPos FILTER = new BlockPos(5, 2, 4);
    static final int HEATS = 447, PAYMENT = 21_440;
    final Item pick = PrimitiveStartContent.BRONZE_PICK.get(), flakes = PrimitiveStartContent.STONE_FLAKES.get();
    final Item drill = PrimitiveStartContent.FIRE_DRILL.get(), hearth = PrimitiveStartContent.HEARTH_ITEM.get();
    final Item pot = PrimitiveStartContent.CLAY_RETORT.get(), tube = PrimitiveStartContent.CLAY_TUYERE.get();
    final Item mix = ModContent.LINING_MIX.get(), fired = ModContent.FIRED_LINING.get();
    final Item ironRod = EngineeringItems.IRON_ROD.get();
    final Item workstation = EngineeringComponentContent.COMPONENT_WORKSTATION.get().asItem();
    final Item greenD = EngineeringComponentContent.GREEN_DIAPHRAGM.get(), greenV = EngineeringComponentContent.GREEN_VESSEL.get();
    final Item firedD = EngineeringComponentContent.FIRED_DIAPHRAGM.get(), firedV = EngineeringComponentContent.FIRED_VESSEL.get();
    final Item checkedD = EngineeringComponentContent.CERAMIC_DIAPHRAGM.get(), checkedV = EngineeringComponentContent.CERAMIC_VESSEL.get();
    final Item filter = MaterialBlocks.FILTER_HOUSING.get().asItem(), carrier = PrecisionContent.EMPTY_CARRIER.get();
    FormingMenu pressMenu;
    MaterialComposition charge;
    ComponentWorkstationBlockEntity station;
    WaterPurificationBlockEntity clean;
    NativePowerBlockEntity dynamo;
    MaterialLedger sandDose, fuel, feedWater, preheat, distilled, initialFlue, initialAsh;
    MaterialLedger flue = MaterialLedger.EMPTY, ash = MaterialLedger.EMPTY;
    int handSteps, paid;

    FirstComponentShop(GameTestHelper h, GameTestPlayers players) { super(h, players); }

    private void supply(Item item, int n) {
        var actual = new ItemStack(item, n);
        credit(actual);
        keep(actual);
    }

    void basicStock() {
        after(1, () -> {
            phase("finite metalworking stock");
            supply(Items.IRON_INGOT, 11);
            supply(Items.COPPER_INGOT, 7);
            supply(frame, 2);
            var oldPick = new ItemStack(pick);
            oldPick.setDamageValue(28);
            credit(oldPick);
            keep(oldPick);
            supply(flakes, 2);
            supply(Items.OAK_LOG, 9); // Table, campfire, two fired clay tools and one retort charge.
            supply(Items.STICK, 7);
            supply(Items.COBBLESTONE, 1);
            supply(Items.CLAY_BALL, 20);
            supply(Items.SAND, 9);
            supply(Items.MUD, 2);
            hand(Items.OAK_PLANKS, 4, Items.OAK_LOG);
            var b = Items.OAK_PLANKS;
            hand(Items.CRAFTING_TABLE, 1, b, b, b, b);
            place(TABLE, Items.CRAFTING_TABLE);
            hand(Items.LEVER, 1, Items.STICK, null, Items.COBBLESTONE);
            hand(drill, 1, Items.STICK, null, null, Items.STICK);
            hand(hearth, 1, flakes, flakes);
            table(Items.CAMPFIRE, null, Items.STICK, null, Items.STICK, null, Items.STICK,
                    Items.OAK_LOG, Items.OAK_LOG, Items.OAK_LOG);
            place(FIRE, Items.CAMPFIRE);
            require(!h.getBlockState(FIRE).getValue(CampfireBlock.LIT), "Light the survival campfire by hand");
            hold(take(drill));
            lookAtFire();
            click(FIRE);
            require(player.isUsingItem(), "Hold the fire drill");
        });
        after(111, () -> {
            require(h.getBlockState(FIRE).getValue(CampfireBlock.LIT) && !player.isUsingItem(), "Actual ignition");
            unload();
            wear(drill, 1);
            checkpoint("finite stock and fire", true);
        });
    }

    void line(int count) {
        for (int i = 1; i <= count; i++) {
            int batch = i;
            after(4, () -> {
                phase("campfire linings " + batch);
                hand(mix, 4, Items.CLAY_BALL, Items.CLAY_BALL, Items.SAND);
            });
            for (int j = 0; j < 4; j++) after(4, () -> spend(FIRE, take(mix)));
            after(214, () -> {
                pickup(FIRE, fired, 4, 2.5);
                unload();
                hand(brick, 1, fired, fired, fired, fired);
                exact(brick, batch);
                exact(fired, 0);
                checkpoint("campfire lining " + batch, batch == count);
            });
        }
    }

    void makeFuelAndWater() {
        after(4, () -> place(WORK, hearth));
        for (int j = 0; j < 2; j++) {
            boolean nozzle = j == 1;
            after(4, () -> {
                phase(nozzle ? "fire the tuyere" : "fire the retort");
                var mud = take(Items.MUD);
                var plan = HearthMaterials.dry(mud).orElseThrow();
                boilerWater = plan.water();
                sandDose = plan.sand().divideExact(21);
                spend(WORK, mud);
            });
            after(4, () -> {
                if (nozzle) tool(WORK, Items.STICK, 0);
                else require(collect(WORK, false).isEmpty(), "Shape retort");
            });
            after(204, () -> {
                spend(WORK, take(Items.OAK_LOG));
                atmosphere(HearthMaterials.oxygen());
            });
            after(364, () -> {
                var out = collect(WORK, false);
                require(out.stream().anyMatch(s -> s.is(nozzle ? tube : pot))
                        && out.stream().anyMatch(s -> HearthCopper.read(s).equals(boilerWater))
                        && out.stream().anyMatch(s -> HearthCopper.read(s).equals(sandDose.times(21))), "Real pottery water and temper");
                checkpoint("fired pottery", false);
            });
        }
        after(4, () -> { phase("one charcoal"); spend(WORK, take(pot)); });
        after(4, () -> spend(WORK, sand()));
        after(4, () -> {
            spend(WORK, take(Items.OAK_LOG, 3));
            atmosphere(HearthMaterials.oxygen());
        });
        for (int i = 0; i < 4; i++) after(i == 0 ? 4 : 64, () -> tool(WORK, tube, 0));
        after(64, () -> {
            require(collect(WORK, false).stream().anyMatch(HearthCopper::fuel), "Recover the retort charcoal");
            exact(Items.OAK_LOG, 0);
            exact(Items.CHARCOAL, 1);
            exact(pot, 1);
            exact(tube, 1);
            require(lots(HearthMaterials::sand).equals(sandDose.times(41)) && waterLots(306_000_000_000L).equals(boilerWater.times(2)),
                    "Keep both original water lots and 41 cuts of temper");
            checkpoint("one retort charge", true);
        });
        dismantle(WORK, pick, hearth);
        after(4, () -> wear(pick, 29));
    }

    private boolean pure(ItemStack stack, long ug) {
        return ImpurityMaterials.contents(stack).filter(x -> x.totalMicrograms() == ug
                && x.amountsMicrograms().keySet().stream().allMatch(k -> k.identity().equals(MaterialCatalog.WATER))).isPresent();
    }
    private MaterialLedger waterLots(long ug) { return lots(s -> pure(s, ug)); }
    private ItemStack packet(MaterialLedger ledger) {
        return take(s -> ImpurityMaterials.contents(s).filter(ledger::equals).isPresent(), 1, "measured " + ledger.totalMicrograms());
    }

    void addMaterials() {
        after(4, () -> {
            phase("paid distillation handoff");
            checkpoint("A23 distillation", true);
            wear(pick, 30);
            exact(Items.IRON_INGOT, 0);
            exact(Items.COPPER_INGOT, 0);
            exact(Items.CLAY_BALL, 2);
            exact(Items.LEVER, 1);
            exact(rod, 1);
            exact(pressItem, 1);
            exact(brick, 0);
            exact(Items.CHARCOAL, 0);
            fuel = lots(s -> ImpurityMaterials.contents(s).filter(x -> x.totalMicrograms() == 407_969_536_000L).isPresent());
            feedWater = waterLots(305_964_000_000L);
            distilled = waterLots(997_211_790L);
            require(fuel.totalMicrograms() == 407_969_536_000L && feedWater.totalMicrograms() == 305_964_000_000L
                    && distilled.totalMicrograms() == 997_211_790L && waterLots(306_000_000_000L).equals(boilerWater),
                    "Use only recovered fuel and water, preserve the second mud lot");
            preheat = fuel.plus(feedWater);
            initialFlue = recoveredFlue();
            initialAsh = recoveredAsh();
            supply(Items.IRON_INGOT, 4);
        });
        for (int i = 0; i < 3; i++) mine(Blocks.CLAY, null, Items.CLAY_BALL, 4);
        for (int i = 0; i < 7; i++) mine(Blocks.SAND, null, Items.SAND, 1);
    }


    void form(String id, Item source, int strokes, Item product, int n) {
        after(5, () -> {
            phase("reinstalled press " + id);
            click(PRESS_AGAIN);
            require(player.containerMenu instanceof FormingMenu, "Open reinstalled press");
            pressMenu = (FormingMenu) player.containerMenu;
            require(pressMenu.stillValid(player) && pressMenu.getCarried().isEmpty(), "Live forming menu");
            var recipes = pressMenu.recipes();
            int recipe = -1;
            for (int i = 0; i < recipes.size(); i++) {
                if (recipes.get(i).id().toString().equals("astratech:forming/" + id)) recipe = i;
            }
            require(recipe >= 0 && pressMenu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + recipe), id);
            var stock = take(source);
            charge = mass(stock);
            pressMenu.setCarried(stock);
            pressMenu.clicked(FormingBlockEntity.INPUT, 0, ClickType.PICKUP, player);
            require(pressMenu.getCarried().isEmpty() && pressMenu.status() == FormingMenu.READY, "Charge the press");
        });
        for (int j = 1; j <= strokes; j++) {
            int step = j;
            after(5, () -> {
                require(pressMenu.strokeMultiplier() == 1 && pressMenu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                        && pressMenu.press().progress() == step % strokes, "Hand stroke " + step);
                handSteps++;
                if (step != strokes) return;
                pressMenu.clicked(FormingBlockEntity.OUTPUT, 0, ClickType.PICKUP, player);
                var part = pressMenu.getCarried();
                pressMenu.setCarried(ItemStack.EMPTY);
                require(part.is(product) && part.getCount() == n && mass(part).equals(charge)
                        && !pressMenu.getSlot(FormingBlockEntity.INPUT).hasItem() && !pressMenu.getSlot(FormingBlockEntity.OUTPUT).hasItem()
                        && pressMenu.press().energyStorage().getEnergyStored() == 0, "Unpowered closed forming batch");
                player.closeContainer();
                keep(part);
            });
        }
    }

    void buildWorkstation() {
        after(4, () -> place(PRESS_AGAIN, pressItem));
        for (int j = 0; j < 3; j++) form("iron_plate", Items.IRON_INGOT, 20, ironPlate, 2);
        form("iron_rod", Items.IRON_INGOT, 10, ironRod, 4);
        form("copper_wire", rod, 10, wire, 2);
        after(4, () -> {
            phase("first component workstation");
            require(handSteps == 80, "Eighty additional hand strokes");
            table(workstation, ironPlate, ironPlate, ironPlate, wire, brick, wire, ironPlate, brick, brick);
            exact(workstation, 1);
            exact(ironPlate, 2);
            exact(rod, 0);
            exact(wire, 0);
            exact(brick, 0);
            for (int j = 0; j < 4; j++) hand(mix, 4, Items.CLAY_BALL, Items.CLAY_BALL, Items.SAND);
            exact(mix, 16);
            checkpoint("assembled workstation", true);
        });
        dismantle(PURIFIER, pick, purifierItem);
        after(5, () -> {
            phase("move purifier and connect workstation");
            wear(pick, 31);
            place(WATER_AGAIN, purifierItem);
            clean = TestStackData.getBlockEntity(h, WATER_AGAIN);
            place(PURIFIER, workstation);
            station = TestStackData.getBlockEntity(h, PURIFIER);
            dynamo = TestStackData.getBlockEntity(h, PRESS);
            var power = TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, pos(PURIFIER), Direction.NORTH);
            require(power != null && power.canReceive() && !power.canExtract() && power.getEnergyStored() == 0
                    && engine.getBlockPos().relative(engine.facing()).equals(dynamo.getBlockPos())
                    && dynamo.getBlockPos().relative(dynamo.facing()).equals(station.getBlockPos())
                    && station.getBlockPos().south().equals(clean.getBlockPos()), "Only the workstation faces the live generator");
            quietPower(0);
            checkpoint("relocated 32 FE purifier", true);
        });
        foodBreak();
    }

    private void quietPower(int n) {
        int total = n + 14;
        long chemical = engine.chemicalHeatMilliJoules();
        long shaft = engine.shaftWorkMilliJoules();
        long waste = engine.rejectedHeatMilliJoules();
        require(!engine.quarantined() && !engine.autoReturn() && !engine.compoundEnabled() && engine.progress() == 0
                && engine.storedWork() == 0 && engine.internalWaterLedger().equals(MaterialLedger.EMPTY)
                && chemical == total * 66_124_800L && shaft == total * 560_000L && waste == total * 65_564_800L
                && chemical == shaft + waste && engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(total)),
                "No lost or unpaid heat at boiler cycle " + total);
        var retained = clean.energyStorage();
        int stored = station.energyStorage().getEnergyStored();
        long produced = (shaft - 2_800_000L) / 140_000L * 12;
        require(!clean.quarantined() && retained.extractEnergy(32, false) == 0 && retained.getEnergyStored() == 32
                && !station.quarantined() && dynamo.operational() && dynamo.storedEnergy() == 0 && dynamo.storedWork() == 0
                && produced == (9L + n) * 48 && stored == n * 48 - paid && produced == 400L + retained.getEnergyStored() + stored + paid,
                "Generator, purifier and component FE mismatch at cycle " + total + ", charged=" + paid + " stored=" + stored);
    }

    private MaterialLedger boilerLot(int slot) { return HearthCopper.read(engine.items().getStackInSlot(slot)); }

    void generate() {
        after(4, () -> {
            phase("supply the two retained steam lots");
            spend(ENGINE, packet(fuel));
            spend(ENGINE, packet(feedWater));
            require(boilerLot(SteamEngineBlockEntity.FUEL).equals(fuel) && boilerLot(SteamEngineBlockEntity.WATER).equals(feedWater),
                    "Original fuel tail and loop water reached the boiler");
        });
        for (int i = 1; i <= HEATS; i++) {
            int n = i;
            after(44, () -> {
                phase("additional single-cylinder heat " + n);
                quietPower(n);
                var gas = boilerLot(SteamEngineBlockEntity.FLUE);
                var solid = boilerLot(SteamEngineBlockEntity.ASH);
                var dose = boilerLot(SteamEngineBlockEntity.CONDENSATE);
                fuel = fuel.partition(2_176_000L).remainder();
                require(gas.totalMicrograms() == 25_088_000L && solid.totalMicrograms() == 160_000L
                        && dose.totalMicrograms() == 7_200_000L && boilerLot(SteamEngineBlockEntity.FUEL).equals(fuel)
                        && boilerLot(SteamEngineBlockEntity.WATER).plus(dose).equals(feedWater), "Metered combustion and condensation " + n);
                tool(ENGINE, Items.LEVER, 0);
                require(boilerLot(SteamEngineBlockEntity.WATER).equals(feedWater)
                        && engine.items().getStackInSlot(SteamEngineBlockEntity.CONDENSATE).isEmpty(), "Actual complete valve return");
                var removed = collect(ENGINE, n == HEATS);
                var out = MaterialLedger.EMPTY;
                for (var stack : removed) out = out.plus(ImpurityMaterials.requireContents(stack).times(stack.getCount()));
                var expected = gas.plus(solid);
                if (n == HEATS) expected = expected.plus(fuel).plus(feedWater);
                require(out.equals(expected) && removed.stream().anyMatch(SteamEngineProcess::isFlue)
                        && removed.stream().anyMatch(SteamEngineProcess::isAsh), "Collect all smoke and ash exactly once");
                atmosphere(SteamEngineProcess.importedAirPerCharge());
                flue = flue.plus(gas);
                ash = ash.plus(solid);
                require(preheat.plus(SteamEngineProcess.importedAirPerCharge().times(n)).elementalComposition()
                        .equals(fuel.plus(feedWater).plus(flue).plus(ash).elementalComposition()), "Whole steam circuit " + n);
                if (n % 100 == 0 || n == HEATS) LOG.info("FIRST_COMPONENTS heat={} retained_FE={} fuel_ug={} ash_ug={} flue_ug={}",
                        n, station.energyStorage().getEnergyStored(), fuel.totalMicrograms(), ash.totalMicrograms(), flue.totalMicrograms());
            });
        }
        after(4, () -> {
            quietPower(HEATS);
            require(collect(ENGINE, true).isEmpty() && waterLots(305_964_000_000L).equals(feedWater)
                    && fuel.totalMicrograms() == 406_996_864_000L && HEATS * 48 - PAYMENT == 16,
                    "Recovered exact water and fuel, no unrequested additional heat");
            checkpoint("metered steam supply", true);
        });
    }


    private MaterialLedger batchWater;
    private MaterialComposition batchInput;
    private void run(Mode mode, Item input, int count, long waterUg, Item expected, int yield, long extraUg) {
        after(4, () -> {
            phase("component " + mode);
            quietPower(HEATS);
            for (int j = 0; j < Mode.values().length && station.mode() != mode; j++) {
                var next = station.mode().next();
                require(collect(PURIFIER, true).isEmpty() && station.mode() == next, "Select program by sneaking with an empty hand");
            }
            require(station.mode() == mode && station.progress() == 0, "Idle program " + mode);
            var stock = take(input, count);
            batchWater = waterUg == 0 ? MaterialLedger.EMPTY : waterLots(waterUg);
            require(batchWater.totalMicrograms() == waterUg, "Single measured water lot for " + mode);
            batchInput = EngineeringComponentProcess.read(stock).plus(batchWater).elementalComposition();
            if (mode == Mode.DIAPHRAGM_FLOW) {
                var small = packet(distilled);
                require(EngineeringComponentProcess.prepare(mode, stock, ItemStack.EMPTY, small, h.getLevel().registryAccess()) == null
                        && ImpurityMaterials.requireContents(small).equals(distilled), "A single 997.211790 g distillate is short of a 1 kg flow check");
                keep(small);
            }
            spend(PURIFIER, stock);
            if (waterUg > 0) spend(PURIFIER, packet(batchWater));
            require(station.items().getStackInSlot(0).getCount() == count && station.items().getStackInSlot(1).isEmpty()
                    && (station.items().getStackInSlot(2).isEmpty() == (waterUg == 0)), "Actual workstation input slots");
        });
        after(mode.ticks, () -> {
            paid += mode.ticks * 16;
            quietPower(HEATS);
            require(station.progress() == mode.ticks && station.items().getStackInSlot(0).getCount() == count
                    && station.items().getStackInSlot(3).isEmpty(), "Pay the last tick before committing " + mode);
        });
        after(2, () -> {
            quietPower(HEATS);
            var outputs = collect(PURIFIER, false);
            require(station.progress() == 0 && outputs.size() == (extraUg > 0 ? 2 : 1)
                    && outputs.stream().filter(s -> s.is(expected)).mapToInt(ItemStack::getCount).sum() == yield,
                    "Collect the exact registered outputs for " + mode);
            var produced = MaterialComposition.ZERO;
            for (var s : outputs) produced = produced.plus(EngineeringComponentProcess.read(s).elementalComposition());
            require(batchInput.equals(produced), "Matter conserved across " + mode);
            if (extraUg > 0) {
                var packet = outputs.stream().filter(s -> pure(s, extraUg)).findFirst().orElseThrow();
                var actual = ImpurityMaterials.requireContents(packet);
                if (waterUg > extraUg) require(actual.equals(batchWater.partition(waterUg - extraUg).remainder()),
                        "Recover the original forming-water remainder");
                if (waterUg == extraUg) require(actual.equals(batchWater), "Return all inspected water unaltered");
            }
            for (int s = 0; s < station.items().getSlots(); s++) require(station.items().getStackInSlot(s).isEmpty(), "Uncollected port " + s);
            checkpoint(mode.name(), false);
        });
    }

    void components() {
        run(Mode.LINING_FIRE, mix, 8, 0, fired, 8, 0);
        after(4, () -> {
            table(brick, fired, fired, null, fired, fired);
            table(brick, fired, fired, null, fired, fired);
            exact(brick, 2);
            exact(mix, 8);
        });
        run(Mode.DIAPHRAGM_PRESS, mix, 1, 306_000_000_000L, greenD, 1, 288_000_000_000L);
        run(Mode.DIAPHRAGM_FIRE, greenD, 1, 0, firedD, 1, 18_000_000_000L);
        run(Mode.DIAPHRAGM_FLOW, firedD, 1, 18_000_000_000L, checkedD, 1, 18_000_000_000L);
        run(Mode.VESSEL_PRESS, mix, 4, 288_000_000_000L, greenV, 1, 216_000_000_000L);
        run(Mode.VESSEL_FIRE, greenV, 1, 0, firedV, 1, 72_000_000_000L);
        run(Mode.VESSEL_WATER, firedV, 1, 72_000_000_000L, checkedV, 1, 72_000_000_000L);
        after(4, () -> {
            phase("pressure-tested filter parts");
            table(filter, ironPlate, checkedD, ironPlate, null, checkedV);
            exact(checkedD, 0);
            exact(checkedV, 0);
            place(FILTER, filter);
            require(h.getBlockState(FILTER.above()).isAir(), "Unobstructed filter vent");
            checkpoint("first installed filter", true);
        });
        run(Mode.DIAPHRAGM_PRESS, mix, 1, 18_000_000_000L, greenD, 1, 0);
        run(Mode.DIAPHRAGM_FIRE, greenD, 1, 0, firedD, 1, 18_000_000_000L);
        after(4, () -> {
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

    private MaterialLedger recoveredFlue() { return lots(s -> SteamEngineProcess.isFlue(s.copyWithCount(1))); }
    private MaterialLedger recoveredAsh() { return lots(s -> SteamEngineProcess.isAsh(s.copyWithCount(1))); }

    void verify() {
        phase("final mass and power closure");
        quietPower(HEATS);
        require(paid == PAYMENT && station.energyStorage().getEnergyStored() == 16 && clean.energyStorage().getEnergyStored() == 32,
                "Exactly 21440 FE paid by ceramics with both local surpluses intact");
        require(recoveredFlue().equals(initialFlue.plus(flue)) && recoveredAsh().equals(initialAsh.plus(ash))
                && flue.totalMicrograms() == HEATS * 25_088_000L && ash.totalMicrograms() == HEATS * 160_000L,
                "Every new exhaust and ash lot is still in storage");
        var water = waterLots(216_000_000_000L).plus(waterLots(72_000_000_000L)).plus(waterLots(18_000_000_000L));
        require(water.totalMicrograms() == 306_000_000_000L && water.elementalComposition().equals(boilerWater.elementalComposition())
                && waterLots(305_964_000_000L).equals(feedWater) && waterLots(997_211_790L).equals(distilled)
                && waterLots(7_200_000L).totalMicrograms() == 36_000_000L, "Ceramic water, boiler water, steam condensate and rinse");
        MineralSpringBlockEntity source = TestStackData.getBlockEntity(h, SPRING);
        require(source.remainingMillibuckets() == 63_000 && lots(HearthMaterials::sand).equals(sandDose.times(41)), "One draw, one mixed-sand cut");
        sourceCount(Items.IRON_INGOT, 15);
        sourceCount(Items.COPPER_INGOT, 7);
        sourceCount(frame, 2);
        sourceCount(pick, 1);
        sourceCount(flakes, 2);
        sourceCount(Items.OAK_LOG, 9);
        sourceCount(Items.STICK, 7);
        sourceCount(Items.COBBLESTONE, 1);
        sourceCount(Items.CLAY_BALL, 32);
        sourceCount(Items.MUD, 2);
        sourceCount(Items.SAND, 16);
        for (var item : List.of(Items.CHARCOAL, Items.IRON_INGOT, Items.COPPER_INGOT, Items.OAK_LOG, Items.MUD, Items.CLAY_BALL,
                Items.SAND, frame, ironPlate, copperPlate, rod, wire, fired, greenD, greenV, firedD, firedV, checkedD, checkedV,
                workstation, filter, pressItem, engineItem, generatorItem, purifierItem)) exact(item, 0);
        exact(Items.LEVER, 1);
        exact(Items.STICK, 1);
        exact(hearth, 1);
        exact(pot, 1);
        exact(tube, 1);
        exact(ironRod, 2);
        exact(brick, 2);
        exact(mix, 2);
        exact(carrier, 1);
        wear(pick, 31);
        wear(drill, 1);
        LOG.info("FIRST_COMPONENTS paid={} generated_FE={} purifier_FE=32 workstation_FE=16 total_heats={} "
                + "filter=1 carrier=1 brick_blocks=2 clay_pieces_left=2 ceramic_water_ug={} fuel_ug={} additional_flue_ug={} additional_ash_ug={}",
                paid, (9 + HEATS) * 48, 14 + HEATS, water.totalMicrograms(), fuel.totalMicrograms(), flue.totalMicrograms(), ash.totalMicrograms());
        verified();
    }

    void verified() {
        finish(HearthMaterials.oxygen().times(3).plus(engine.importedAirLedger()));
    }
}
