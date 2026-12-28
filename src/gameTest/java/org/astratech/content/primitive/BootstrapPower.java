package org.astratech.content.primitive;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.steampower.SteamEngineProcess;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** No new ingots, fuel, fixtures or tools enter at the transition from pottery to steam power. */
class BootstrapPower extends BootstrapStock {
    final Item frame = SteelForgingContent.FORGED_STEEL_FRAME.get(), brick = ModContent.KILN_BRICKS.get().asItem();
    final Item pressItem = FormingContent.MANUAL_FORMING_PRESS.get().asItem();
    final Item shaft = NativePowerContent.NATIVE_SHAFT.get().asItem();
    final Item engineItem = LowPressureSteamEngineContent.ENGINE_ITEM.get();
    final Item generatorItem = NativePowerContent.MECHANICAL_GENERATOR.get().asItem();
    final Item purifierItem = MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get().asItem();
    final Item ironPlate = EngineeringItems.IRON_PLATE.get(), copperPlate = EngineeringItems.COPPER_PLATE.get();
    final Item rod = EngineeringItems.COPPER_ROD.get(), wire = EngineeringItems.COPPER_WIRE.get();
    private final Item iron = Items.IRON_INGOT, copper = Items.COPPER_INGOT;
    private FormingBlockEntity press;
    private FormingMenu menu;
    private MaterialComposition formingInput;
    private int handStrokes;
    private NativePowerBlockEntity generator;
    private WaterPurificationBlockEntity purifier;
    private IEnergyStorage oldInput;
    private NaturalWaterBatch draw;
    private MaterialLedger input, fuel, water, recovered = MaterialLedger.EMPTY;
    MaterialLedger boilerWater;
    SteamEngineBlockEntity engine;

    BootstrapPower(GameTestHelper h, GameTestPlayers players) { super(h, players); }

    final void powerAndWater() {
        after(4, () -> {
            phase("manual press");
            table(pressItem, iron, copper, iron, iron, copper, iron, brick, brick, brick);
            place(PRESS, pressItem);
            press = (FormingBlockEntity) h.getLevel().getBlockEntity(pos(PRESS));
            require(press.facing() == Direction.SOUTH, "Orient the press for a direct mechanical input");
            checkpoint("placed forming press", true);
        });
        manual("iron_plate", iron, 20, ironPlate, 2);
        manual("copper_plate", copper, 20, copperPlate, 2);
        manual("copper_rod", copper, 10, rod, 4);
        after(5, () -> {
            phase("steam assembly");
            table(shaft, null, rod, null, iron, rod, iron, null, rod, null);
            table(engineItem, frame, ironPlate, frame, copperPlate, ironPlate, copperPlate, brick, shaft, brick);
            place(ENGINE, engineItem);
            engine = (SteamEngineBlockEntity) h.getLevel().getBlockEntity(pos(ENGINE));
            require(engine.facing() == press.facing() && engine.getBlockPos().relative(engine.facing()).equals(press.getBlockPos())
                    && engine.chemicalHeatMilliJoules() == 0 && handStrokes == 50, "Engine front must touch press rear directly");
            exact(shaft, 0);
            exact(rod, 1);
            exact(iron, 4);
            exact(copper, 3);
            exact(brick, 4);
            checkpoint("steam assembly", true);
        });
        manual("copper_wire", rod, 10, wire, 2);
        manual("copper_rod", copper, 10, rod, 4);
        after(5, () -> {
            phase("direct drive");
            loadPress("copper_plate", copper);
            player.closeContainer();
            var actualFuel = take(Items.CHARCOAL);
            var actualWater = take(s -> ImpurityMaterials.contents(s).filter(boilerWater::equals).isPresent(), 1, "recovered mud water");
            fuel = MaterialProfiles.refiningLedger(actualFuel).orElseThrow();
            water = ImpurityMaterials.requireContents(actualWater);
            require(fuel.totalMicrograms() == 408_000_000_000L && water.totalMicrograms() == 306_000_000_000L,
                    "First boiler feed must come from one whole charcoal and one mud water lot");
            input = fuel.plus(water);
            spend(ENGINE, actualFuel);
            spend(ENGINE, actualWater);
            checkHeat(0);
        });
        for (int i = 1; i <= 5; i++) {
            int n = i;
            after(44, () -> {
                phase("direct heat " + n);
                require(press.progress() == (4 * n) % 20 && press.energyStorage().getEnergyStored() == 0,
                        "Four mechanical strokes per charge, got " + press.progress());
                recoverHeat(n, false);
            });
        }
        after(5, () -> {
            openPress();
            extract(copperPlate, 2);
            table(purifierItem, iron, brick, iron, copperPlate, wire, copperPlate, rod, brick, rod);
            exact(rod, 2);
            exact(wire, 1);
            require(handStrokes == 70, "No hand strokes on the steam-powered plates");
            checkpoint("purifier made from steam plates", true);
        });
        manual("copper_plate", copper, 20, copperPlate, 2);
        manual("copper_wire", rod, 10, wire, 2);
        after(6, () -> {
            phase("replace press with generator");
            table(generatorItem, copperPlate, wire, copperPlate, wire, iron, wire, brick, iron, brick);
            exact(rod, 1);
            exact(wire, 0);
            exact(iron, 0);
            exact(copper, 0);
            exact(brick, 0);
            require(handStrokes == 100, "Total manual forming strokes");
            oldInput = energy(PRESS, null);
            checkpoint("generator crafted", true);
        });
        dismantle(PRESS, PrimitiveStartContent.BRONZE_PICK.get(), pressItem);
        after(4, this::connect);
        after(24, this::supply);
        for (int i = 1; i <= 9; i++) {
            int n = i;
            after(44, () -> {
                phase("generating heat " + n);
                checkPower(n);
                recoverHeat(5 + n, true);
            });
        }
        after(44, this::distillate);
    }

    private void openPress() {
        click(PRESS);
        require(player.containerMenu instanceof FormingMenu, "Open the actual player-facing forming menu");
        menu = (FormingMenu) player.containerMenu;
        require(menu.press() == press && menu.stillValid(player) && menu.getCarried().isEmpty(), "Live forming menu");
    }

    private void loadPress(String mode, Item source) {
        openPress();
        var recipes = menu.recipes();
        for (int i = 0; i < recipes.size(); i++) {
            if (!recipes.get(i).id().toString().equals("astratech:forming/" + mode)) continue;
            require(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + i), "Select " + mode);
            var stock = take(source);
            formingInput = mass(stock);
            menu.setCarried(stock);
            menu.clicked(FormingBlockEntity.INPUT, 0, ClickType.PICKUP, player);
            require(menu.getCarried().isEmpty() && menu.status() == FormingMenu.READY && press.progress() == 0,
                    "Load one actual part for " + mode);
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
            loadPress(mode, source);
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

    private void connect() {
        require(press.isRemoved() && oldInput != null && oldInput.receiveEnergy(20, false) == 0, "Removed press rejects stale FE calls");
        exact(pressItem, 1);
        place(PRESS, generatorItem);
        generator = (NativePowerBlockEntity) h.getLevel().getBlockEntity(pos(PRESS));
        var out = energy(PRESS, Direction.SOUTH);
        require(generator.facing() == engine.facing() && out != null && out.canExtract() && !out.canReceive()
                && energy(PRESS, Direction.NORTH) == null && generator.receiveWork(1, Direction.NORTH, true) == 0,
                "Unloaded generator rejects work");
        place(PURIFIER, purifierItem);
        purifier = (WaterPurificationBlockEntity) h.getLevel().getBlockEntity(pos(PURIFIER));
        var inlet = energy(PURIFIER, Direction.NORTH);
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
        spend(PURIFIER, raw);
        checkPower(0);
    }

    private void supply() {
        checkPower(0);
        checkHeat(5);
        spend(ENGINE, take(s -> ImpurityMaterials.contents(s).filter(fuel::equals).isPresent(), 1, "five-charge fuel tail"));
        spend(ENGINE, take(s -> ImpurityMaterials.contents(s).filter(water::equals).isPresent(), 1, "five-charge water tail"));
        require(boiler(SteamEngineBlockEntity.FUEL).equals(fuel) && boiler(SteamEngineBlockEntity.WATER).equals(water),
                "Load both real feed tails without fresh coal or water");
    }

    private MaterialLedger boiler(int slot) { return HearthCopper.read(engine.items().getStackInSlot(slot)); }

    private void checkHeat(int n) {
        long heat = engine.chemicalHeatMilliJoules(), useful = engine.shaftWorkMilliJoules(), loss = engine.rejectedHeatMilliJoules();
        require(!engine.quarantined() && engine.progress() == 0 && engine.storedWork() == 0
                && engine.internalWaterLedger().equals(MaterialLedger.EMPTY) && heat == 66_124_800L * n
                && useful == 560_000L * n && loss == 65_564_800L * n && heat == useful + loss
                && engine.importedAirLedger().equals(SteamEngineProcess.importedAirPerCharge().times(n)),
                "Unpaid heat or lost work after steam charge " + n + ", heat=" + heat + " shaft=" + useful + " loss=" + loss);
    }

    private MaterialLedger.Partition loop;
    private void recoverHeat(int n, boolean electric) {
        checkHeat(n);
        if (n == 6) loop = water.partition(7_200_000L);
        var dose = electric ? loop : water.partition(7_200_000L);
        fuel = fuel.partition(2_176_000L).remainder();
        water = dose.remainder();
        var flue = boiler(SteamEngineBlockEntity.FLUE);
        var ash = boiler(SteamEngineBlockEntity.ASH);
        require(boiler(SteamEngineBlockEntity.FUEL).equals(fuel) && boiler(SteamEngineBlockEntity.WATER).equals(water)
                && boiler(SteamEngineBlockEntity.CONDENSATE).equals(dose.portion())
                && flue.totalMicrograms() == 25_088_000L && ash.totalMicrograms() == 160_000L, "Paid fuel, water, flue and ash for heat " + n);
        var outputs = flue.plus(ash);
        if (electric) {
            water = water.plus(dose.portion());
            tool(ENGINE, Items.LEVER, 0);
            tool(ENGINE, Items.LEVER, 0);
            require(boiler(SteamEngineBlockEntity.WATER).equals(water) && engine.items().getStackInSlot(SteamEngineBlockEntity.CONDENSATE).isEmpty()
                    && boiler(SteamEngineBlockEntity.FLUE).equals(flue) && boiler(SteamEngineBlockEntity.ASH).equals(ash),
                    "Two valve interactions return the original dose once");
        } else outputs = outputs.plus(dose.portion());
        boolean stop = n == 5 || n == 14;
        var actual = collect(ENGINE, stop);
        var expected = stop ? outputs.plus(fuel).plus(water) : outputs;
        require(packets(actual).equals(expected) && actual.stream().anyMatch(SteamEngineProcess::isFlue)
                && actual.stream().anyMatch(SteamEngineProcess::isAsh)
                && actual.stream().anyMatch(SteamEngineProcess::isCondensate) == !electric,
                "Retain exactly the expected lots after heat " + n);
        for (int i = stop ? 0 : SteamEngineBlockEntity.FLUE; i < SteamEngineBlockEntity.SLOTS; i++) {
            require(engine.items().getStackInSlot(i).isEmpty(), "No second harvest at port " + i);
        }
        atmosphere(SteamEngineProcess.importedAirPerCharge());
        recovered = recovered.plus(outputs);
        require(input.plus(engine.importedAirLedger()).elementalComposition().equals(recovered.plus(fuel).plus(water).elementalComposition()),
                "Steam charge balance including every emission and feed remainder");
        if (stop) LOG.info("BOOTSTRAP steam_heats={} work={} fuel_left_ug={} water_left_ug={} heat_mJ={} shaft_mJ={} loss_mJ={}",
                n, n * 4, fuel.totalMicrograms(), water.totalMicrograms(), engine.chemicalHeatMilliJoules(),
                engine.shaftWorkMilliJoules(), engine.rejectedHeatMilliJoules());
    }

    private MaterialLedger packets(List<ItemStack> actual) {
        var lots = MaterialLedger.EMPTY;
        for (var stack : actual) lots = lots.plus(ImpurityMaterials.requireContents(stack).times(stack.getCount()));
        return lots;
    }

    private void checkPower(int n) {
        checkHeat(5 + n);
        int paid = Math.min(20, 48 * n / 20);
        var inlet = energy(PURIFIER, Direction.NORTH);
        int stored = inlet.getEnergyStored();
        long generated = (engine.shaftWorkMilliJoules() - 2_800_000L) / 140_000L * 12;
        require(generator.operational() && !purifier.quarantined() && generator.storedWork() == 0 && generator.storedEnergy() == 0
                && generated == 48L * n && generated == 20L * paid + stored && inlet.extractEnergy(32, false) == 0
                && inlet.getEnergyStored() == stored, "Payment from mechanical generation only, heat=" + n + " FE stored=" + stored);
        if (n == 9) {
            require(purifier.progress() == 0 && purifier.inputMillibuckets() == 0 && stored == 32, "432 FE pays 400 FE and leaves 32 FE");
            return;
        }
        require(purifier.progress() == paid && purifier.inputMillibuckets() == 1_000 && purifier.inputLedger().equals(draw.inputLedger()),
                "Retain the spring lot through payment step " + paid);
        var ports = purifier.itemHandler();
        require(ports.extractItem(WaterPurificationBlockEntity.INPUT, 1, false).isEmpty(), "Cannot extract a paid batch");
        for (int i = WaterPurificationBlockEntity.DISTILLATE; i < ports.getSlots(); i++) {
            require(ports.getStackInSlot(i).isEmpty(), "No partial product in slot " + i);
        }
        if (n == 8) require(paid == 19 && stored == 4, "384 FE must still be short");
    }

    private void distillate() {
        phase("powered distillation");
        checkPower(9);
        require(fuel.totalMicrograms() == 407_969_536_000L && water.totalMicrograms() == 305_964_000_000L
                && engine.importedAirLedger().totalMicrograms() == 323_008_000L, "Five direct and nine electric heats, no fifteenth payment");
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
        require(packets(collect(PURIFIER, true)).equals(products) && collect(PURIFIER, true).isEmpty()
                && collect(ENGINE, true).isEmpty() && purifier.energyStorage().getEnergyStored() == 32, "Single paid harvest");
        LOG.info("BOOTSTRAP tick={} hand_strokes={} steam_strokes=20 generated_FE=432 consumed_FE=400 retained_FE=32 "
                + "spring_mB=1000 distillate_mB=999 water_ug={} salt_ug={} cake_ug={} residual_water_ug={}",
                h.getTick(), handStrokes, distillate.totalMicrograms(), salt.totalMicrograms(), cake.totalMicrograms(), residual.totalMicrograms());
    }
}
