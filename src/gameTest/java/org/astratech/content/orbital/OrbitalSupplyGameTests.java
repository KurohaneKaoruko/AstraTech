package org.astratech.content.orbital;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.engineering.EngineeringComponentContent;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralPlantBlock;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.mineralprocessing.CrusherJawBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlock;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.JawCrusherStructure;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.precision.CrystalProcess;
import org.astratech.content.precision.OpticsProcess;
import org.astratech.content.precision.PrecisionContent;
import org.astratech.content.precision.PrecisionMachineBlock;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.standardization.ProcessScaleBlock;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpurification.MineralSpringBlockEntity;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterPurificationBlockEntity;
import org.astratech.content.waterpurification.WaterPurificationContent;
import org.astratech.content.waterpurification.WaterPurificationMaterials;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** One paid production line. Host blocks, fixed plant, basic ingots, structural stock and incoming FE are fixtures. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OrbitalSupplyGameTests {
    private static final String BATCH = "orbital_supply";
    private static final int END = 5035;
    private static final long G = 1_000_000L, KG = 1_000 * G;
    private static final BlockPos PROCESS = new BlockPos(3, 2, 6);
    private static final BlockPos SILICON = new BlockPos(3, 2, 3);
    private static final BlockPos SCALE = new BlockPos(1, 2, 3);
    private static final BlockPos GLASS = new BlockPos(1, 2, 1);
    private static final BlockPos SPRING = new BlockPos(6, 2, 1);
    private static final BlockPos PURIFIER = new BlockPos(6, 2, 3);
    private static final BlockPos PULLER = new BlockPos(1, 2, 4);
    private static final BlockPos ALIGNER = new BlockPos(5, 2, 4);
    private static final BlockPos BENCH = new BlockPos(6, 2, 4), PAD = new BlockPos(3, 2, 2), ANTENNA = new BlockPos(6, 2, 6);
    private static Line inFlight;
    private static final Map<String, List<String>> STAGES = Map.of(
            "crystal", List.of("float_zone", "directional_growth", "wire_saw", "lapping"),
            "mask", List.of("glass_lap", "mask_rule", "mask_clean"),
            "print", List.of("titania_film", "mask_align", "uv_expose", "copper_develop", "carrier_release"),
            "mirror", List.of("mirror_polish", "reflector_coat", "loop_seal"),
            "integrate", List.of("tracker_align", "heat_engine_fit", "downlink_wire", "vacuum_cycle"),
            "launch", List.of("payload_check", "pad_link", "orbit_transfer", "array_deploy"));

    private OrbitalSupplyGameTests() { }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 5110)
    public static void fiveOresToFirstFlightAndElectrolyseItsWater(GameTestHelper h) {
        h.assertTrue(inFlight == null && OrbitalLedger.supported(h.getLevel()), "Require an isolated overworld test");
        var line = new Line(h);
        inFlight = line;
        try {
            line.start();
            long start = h.getLevel().getGameTime();
            h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getLevel().getGameTime() > start, "First world tick"))
                    .thenExecuteFor(END, line::tick).thenExecute(line::finish).thenSucceed();
        } catch (RuntimeException | Error e) {
            line.close();
            throw e;
        }
    }

    @AfterBatch(batch = BATCH)
    public static void releaseTestWorld(ServerLevel level) {
        if (inFlight != null && inFlight.world == level) inFlight.close();
    }

    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger mass(String phase, long ug) { return MineralDeposits.amount(phase, ug); }
    private static MaterialLedger enclose(MaterialIdentity species, MaterialLedger sample) {
        return MaterialLedger.of(MaterialLot.mixture(species, sample), sample.totalMicrograms());
    }
    private static MineralDeposits.Deposit deposit(String name) {
        return MineralDeposits.deposits().stream().filter(d -> d.key().equals(name)).findFirst().orElseThrow();
    }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
    private static MaterialComposition bulk(ItemStack stack) { return MaterialProfiles.require(stack).times(stack.getCount()); }
    private record Form(String name, Item from, Item to, int strokes, int quantity) { }
    private record Dose(ItemStack unit, ItemStack rest) { }

    private static final class Line {
        final GameTestHelper h;
        final ServerLevel world;
        final List<Ports> machines = new ArrayList<>();
        final List<ItemStack> kept = new ArrayList<>();
        final Map<Item, ItemStack> bins = new LinkedHashMap<>();
        final MineralDeposits.Deposit blue = deposit("chalcanthite"), rutileOre = deposit("rutile"),
                mag = deposit("magnesite"), argent = deposit("native_silver");
        final List<Form> forms = List.of(
                new Form("iron_rod", Items.IRON_INGOT, EngineeringItems.IRON_ROD.get(), 10, 4),
                new Form("iron_plate", Items.IRON_INGOT, EngineeringItems.IRON_PLATE.get(), 20, 2),
                new Form("copper_plate", Items.COPPER_INGOT, EngineeringItems.COPPER_PLATE.get(), 20, 2),
                new Form("copper_plate", Items.COPPER_INGOT, EngineeringItems.COPPER_PLATE.get(), 20, 2),
                new Form("copper_rod", Items.COPPER_INGOT, EngineeringItems.COPPER_ROD.get(), 10, 4),
                new Form("copper_rod", Items.COPPER_INGOT, EngineeringItems.COPPER_ROD.get(), 10, 4),
                new Form("copper_wire", EngineeringItems.COPPER_ROD.get(), EngineeringItems.COPPER_WIRE.get(), 10, 2),
                new Form("copper_wire", EngineeringItems.COPPER_ROD.get(), EngineeringItems.COPPER_WIRE.get(), 10, 2),
                new Form("gold_rod", Items.GOLD_INGOT, EngineeringItems.GOLD_ROD.get(), 10, 4),
                new Form("gold_wire", EngineeringItems.GOLD_ROD.get(), EngineeringItems.GOLD_WIRE.get(), 10, 2));
        GameTestPlayers smith;
        ServerPlayer player;
        FormingMenu menu;
        FormingBlockEntity press;
        MaterialComposition source = MaterialComposition.ZERO, formedInput, payload;
        ItemStack quartz, chalcanthite, rutile, magnesite, silver, charcoal, sand, carrier, mask, cathode,
                waferSi, vacuumSi, silicaStock, sulfate, liquor, rinse, electrolyte, hydrogen, oxygen, magnesium, titanium,
                array, mirrorBlank, dish, satellite, returnWater, emptyCopy, maskCopy, payloadCopy;
        MaterialLedger quartzLot, springLot, distillate, distillationWaste, cutWater, glassLot, copperLot, oxideLot,
                sulfateLot, liquorLot, anodeLot, siliconLot, mgDose, plating, reflector, coolant, returnLot;
        CompoundTag pattern, originalData;
        Tag mirrorData;
        OrbitalLedger original, active;
        boolean originalDirty;
        int time, external, recovered, strokes, formIndex, formProgress, crafts, doses, jobs;
        long lastTick, measuredArray;
        Ports crusher, sorter, still, silicon, plant, puller, aligner, bench, pad;
        Line(GameTestHelper helper) { h = helper; world = h.getLevel(); }

        void start() {
            try (var group = new GameTestPlayers(h)) {
                var miner = group.create();
                var pick = new ItemStack(Items.STONE_PICKAXE);
                miner.setItemInHand(InteractionHand.MAIN_HAND, pick);
                quartz = mine(miner, "quartz_granite_contact_vein", Blocks.GRANITE);
                chalcanthite = mine(miner, "lode/chalcanthite", Blocks.SANDSTONE);
                rutile = mine(miner, "lode/rutile", Blocks.CLAY);
                magnesite = mine(miner, "lode/magnesite", Blocks.CALCITE);
                silver = mine(miner, "lode/native_silver", Blocks.STONE);
                h.assertTrue(pick.getDamageValue() == 5 && quartz.is(GeologyContent.QUARTZ_ORE_ITEM.get())
                        && read(quartz).equals(GeologyMaterials.quartzOreSourceBatch().materialLedger(1)), "Harvest five configured ores");
            }
            source = read(quartz).elementalComposition();
            acceptDrop(blue, chalcanthite);
            acceptDrop(rutileOre, rutile);
            acceptDrop(mag, magnesite);
            acceptDrop(argent, silver);
            charcoal = new ItemStack(Items.CHARCOAL);
            sand = new ItemStack(Items.SAND, 2);
            source = source.plus(read(charcoal).elementalComposition()).plus(bulk(sand));
            importStock(Items.IRON_INGOT, 6);
            importStock(Items.COPPER_INGOT, 5);
            importStock(Items.GOLD_INGOT, 1);
            importStock(SteelForgingContent.FORGED_STEEL_FRAME.get(), 3);
            importStock(ModContent.KILN_BRICKS.get(), 4);
            importStock(EngineeringComponentContent.FIRED_DIAPHRAGM.get(), 1);
            h.setBlock(GLASS.below(), Blocks.STONE);
            h.setBlock(GLASS, Blocks.FURNACE);
            feedFurnace(Direction.UP, sand);
            feedFurnace(Direction.NORTH, new ItemStack(Items.STICK, 4));
            h.setBlock(SPRING.below(), Blocks.STONE);
            h.setBlock(SPRING, WaterPurificationContent.MINERAL_SPRING.get());
            h.setBlock(PURIFIER.below(), Blocks.STONE);
            h.setBlock(PURIFIER, MaterialBlocks.WATER_PURIFICATION_CONTROLLER.get());
            still = new Ports(PURIFIER);
            var spring = items(SPRING, Direction.UP);
            var preview = spring.extractItem(0, 1, true);
            var raw = spring.extractItem(0, 1, false);
            var sample = WaterBatchPackets.require(raw);
            springLot = sample.inputLedger();
            var plan = sample.planDistillation(NaturalWaterProfiles.PRODUCT_MAPPING);
            distillate = plan.pureWater();
            distillationWaste = plan.residual();
            MineralSpringBlockEntity sourceBlock = TestStackData.getBlockEntity(h, SPRING);
            h.assertTrue(ItemStack.matches(preview, raw) && sample.inputMillibuckets() == 1000
                    && sourceBlock.remainingMillibuckets() == 63000 && distillate.totalMicrograms() == 997_211_790L,
                    "Draw one actual spring packet once");
            source = source.plus(springLot.elementalComposition());
            still.insert(0, raw);
            buildCrusher();
            crusher = new Ports(PROCESS);
            crusher.insert(0, quartz);
            h.setBlock(BENCH.below(), Blocks.STONE);
            h.setBlock(BENCH, FormingContent.MANUAL_FORMING_PRESS.get());
            h.setBlock(BENCH.south().below(), Blocks.STONE);
            smith = new GameTestPlayers(h);
            player = smith.create();
            var feet = h.absolutePos(BENCH.south());
            player.teleportTo(world, feet.getX()+.5, feet.getY(), feet.getZ()+.5, 180, 0);
            press = TestStackData.getBlockEntity(h, BENCH);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            use(player, press.getBlockPos());
            h.assertTrue(player.containerMenu instanceof FormingMenu, "Live survival forming menu");
            menu = (FormingMenu) player.containerMenu;
            System.out.println("ORBITAL_SUPPLY_START ores=5 spring_ug=" + springLot.totalMicrograms() + " source_ug=" + source.totalMicrograms());
        }

        private void acceptDrop(MineralDeposits.Deposit ore, ItemStack stack) {
            h.assertTrue(ItemStack.matches(stack, ore.stack()) && read(stack).equals(enclose(ore.ore(), ore.minerals())),
                    "Measured drop for " + ore.key());
            source = source.plus(read(stack).elementalComposition());
        }

        private void feedFurnace(Direction side, ItemStack stock) {
            var in = items(GLASS, side);
            h.assertTrue(in.getStackInSlot(0).isEmpty() && in.insertItem(0, stock.copy(), true).isEmpty()
                    && in.getStackInSlot(0).isEmpty() && in.insertItem(0, stock.copy(), false).isEmpty()
                    && ItemStack.matches(stock, in.getStackInSlot(0)), "Feed the vanilla furnace through " + side);
            stock.shrink(stock.getCount());
        }

        private void importStock(ItemLike item, int count) {
            var stack = new ItemStack(item, count);
            source = source.plus(bulk(stack));
            store(stack);
        }

        private void store(ItemStack stack) {
            h.assertTrue(!stack.isEmpty(), "No empty stock credit");
            var old = bins.get(stack.getItem());
            if (old == null || old.isEmpty()) bins.put(stack.getItem(), stack);
            else {
                h.assertTrue(ItemStack.isSameItemSameTags(old, stack) && old.getCount()+stack.getCount() <= old.getMaxStackSize(),
                        "Do not merge different assemblies");
                old.grow(stack.getCount());
                stack.shrink(stack.getCount());
            }
        }

        private ItemStack spend(ItemLike item) {
            if (item.asItem() == Items.AIR) return ItemStack.EMPTY;
            var stack = bins.getOrDefault(item.asItem(), ItemStack.EMPTY);
            h.assertTrue(!stack.isEmpty(), "Missing physical component " + item);
            return stack.split(1);
        }

        private void stroke() {
            var form = forms.get(formIndex);
            h.assertTrue(menu.stillValid(player) && menu.press() == press && menu.getCarried().isEmpty()
                    && player.getOffhandItem().isEmpty() && menu.strokeMultiplier() == 1, "One operator, one stroke");
            if (formProgress == 0) {
                var recipes = menu.recipes();
                int choice = -1;
                for (int i=0; i<recipes.size(); i++) if (recipes.get(i).id().equals(id("forming/" + form.name()))) choice = i;
                h.assertTrue(choice >= 0 && menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE+choice), "Select " + form.name());
                var stack = spend(form.from());
                formedInput = bulk(stack);
                menu.setCarried(stack);
                menu.clicked(FormingBlockEntity.INPUT, 0, ClickType.PICKUP, player);
                h.assertTrue(menu.getCarried().isEmpty() && menu.status() == FormingMenu.READY && press.progress() == 0,
                        "Load one " + form.from());
            }
            formProgress++;
            h.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                    && !menu.clickMenuButton(player, FormingMenu.APPLY_STROKE)
                    && press.progress() == formProgress % form.strokes() && press.energyStorage().getEnergyStored() == 0,
                    "Reject a repeated manual stroke on " + form.name() + " at " + time);
            strokes++;
            if (formProgress < form.strokes()) return;
            menu.clicked(FormingBlockEntity.OUTPUT, 0, ClickType.PICKUP, player);
            var made = menu.getCarried();
            menu.setCarried(ItemStack.EMPTY);
            h.assertTrue(made.is(form.to()) && made.getCount() == form.quantity() && bulk(made).equals(formedInput)
                    && !menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem(), "Actual " + form.name() + " output");
            store(made);
            formProgress = 0;
            if (++formIndex == forms.size()) {
                player.closeContainer();
                releaseSmith();
                h.assertTrue(strokes == 130 && time == 650, "Account for all forming work");
                h.setBlock(BENCH, Blocks.AIR);
            }
        }

        private ItemStack assemble(String name, ItemLike output, ItemLike... components) {
            var recipe = (CraftingRecipe) h.getLevel().getRecipeManager().byKey(id(name)).orElseThrow();
            List<ItemStack> cells = new ArrayList<>(9);
            var total = MaterialComposition.ZERO;
            for (ItemLike component : components) {
                var part = spend(component);
                cells.add(part);
                if (!part.isEmpty()) total = total.plus(MaterialProfiles.require(part));
            }
            while (cells.size() < 9) cells.add(ItemStack.EMPTY);
            var grid = CraftingInput.of(3, 3, cells);
            for (int i=0; i<grid.getContainerSize(); ++i) {
                if (grid.getItem(i).isEmpty()) continue;
                var consumed = grid.removeItem(i, 1);
                h.assertTrue(!recipe.matches(grid, world), "Require each input for " + name);
                grid.setItem(i, consumed);
            }
            h.assertTrue(recipe instanceof MassAuditableRecipe && recipe.matches(grid, h.getLevel())
                    && recipe.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty), "Loaded assembly pattern for " + name);
            var built = recipe.assemble(grid, h.getLevel().registryAccess());
            h.assertTrue(ItemStack.matches(built, new ItemStack(output)) && MaterialProfiles.require(built).equals(total),
                    "Exactly one calibrated assembly for " + name);
            for (int i = 0; i < grid.getContainerSize(); ++i) grid.removeItem(i, 1);
            h.assertTrue(grid.isEmpty() && !recipe.matches(grid, h.getLevel()), "Spend every component once for " + name);
            ++crafts;
            return built;
        }

        private void driveTrain() {
            var rod = EngineeringItems.COPPER_ROD.get();
            var plate = EngineeringItems.COPPER_PLATE.get();
            var iron = EngineeringItems.IRON_PLATE.get();
            var wire = EngineeringItems.COPPER_WIRE.get();
            var frame = SteelForgingContent.FORGED_STEEL_FRAME.get();
            var brick = ModContent.KILN_BRICKS.get();
            var shaft = NativePowerContent.NATIVE_SHAFT.get();
            var ingot = Items.IRON_INGOT;
            store(assemble("native_shaft", shaft, Items.AIR,rod,Items.AIR, ingot,rod,ingot, Items.AIR,rod,Items.AIR));
            store(assemble("low_pressure_steam_engine", LowPressureSteamEngineContent.ENGINE_ITEM.get(),
                    frame,iron,frame, plate,iron,plate, brick,shaft,brick));
            store(assemble("mechanical_generator", NativePowerContent.MECHANICAL_GENERATOR.get(),
                    plate,wire,plate, wire,ingot,wire, brick,ingot,brick));
            carrier = assemble("empty_carrier", PrecisionContent.EMPTY_CARRIER.get(), EngineeringItems.IRON_ROD.get(),
                    EngineeringComponentContent.FIRED_DIAPHRAGM.get(), EngineeringItems.IRON_ROD.get());
            emptyCopy = carrier.copy();
        }

        void tick() {
            boolean ok = false;
            try {
                long now = world.getGameTime();
                h.assertTrue(time == 0 || now == lastTick + 1, "Uninterrupted server clock");
                lastTick = now;
                time++;
                for (var machine : machines) machine.check();
                if (time <= 650 && time % 5 == 0) stroke();
                switch (time) {
                    case 1 -> { crusher.fund("jaw_quartz", 49, 20); still.fund("purify", 20, 20); }
                    case 56 -> {
                        quartz = crusher.take(1, mass("silicon_dioxide", 2120*KG));
                        quartzLot = read(quartz);
                        kept.add(crusher.take(2, mass("calcium_carbonate", 530*KG)));
                        crusher.empty();
                        crusher.insert(0, chalcanthite);
                        crusher.fund("jaw_chalcanthite", 49, 20);
                    }
                    case 90 -> distill();
                    case 111 -> chalcanthite = crush(blue, rutileOre, rutile);
                    case 166 -> rutile = crush(rutileOre, mag, magnesite);
                    case 221 -> magnesite = crush(mag, argent, silver);
                    case 276 -> reduceAndSort();
                    case 401 -> chalcanthite = separate(blue, 110_500*G, rutileOre, rutile);
                    case 430 -> glass();
                    case 486 -> rutile = separate(rutileOre, 79_068_330_000L, mag, magnesite);
                    case 611 -> magnesite = separate(mag, 1_517_499*G, argent, silver);
                    case 665 -> driveTrain();
                    case 680 -> collectSilicon();
                    case 688 -> {
                        var portion = measure(silicaStock, "SILICON", 28*G);
                        vacuumSi = portion.unit();
                        kept.add(portion.rest());
                    }
                    case 696 -> dehydrate();
                    case 900 -> precisionAndCalcination();
                    case 1145 -> reduceMagnesium();
                    case 1170 -> collectMask();
                    case 1450 -> expose();
                    case 1630 -> splitWater();
                    case 1900 -> printAndMeter();
                    case 1960 -> recoverTitanium();
                    case 2530 -> fabricateMirror();
                    case 3100 -> integrate();
                    case 3910 -> launch();
                    case 4710 -> payLastUnit();
                    case 4711 -> reserved(800, 0);
                    case 4712 -> collectFlight();
                    case 4713 -> powerAndRecycle();
                    case 5032 -> lastSplit();
                    case 5033 -> collectRecycle();
                    case END -> finalBalance();
                }
                if (active != null && time < 4712) h.assertTrue(active.count() == 0 && active.capacity(world) == 0 && !active.isDirty(),
                        "No payload or power before the atomic commit");
                for (var machine : machines) machine.pay();
                ok = true;
            } finally {
                if (!ok || time == END) close();
            }
        }

        private void distill() {
            rinse = still.take(1, distillate);
            var residue = MaterialLedger.EMPTY;
            for (int slot=2; slot<=4; slot++) {
                var wanted = slot == 2 ? WaterPurificationMaterials.HALITE
                        : slot == 3 ? WaterPurificationMaterials.CALCITE : WaterPurificationMaterials.WATER;
                var expected = MaterialLedger.EMPTY;
                for (var entry : distillationWaste.amountsMicrograms().entrySet()) {
                    if (entry.getKey().identity().equals(wanted)) expected = expected.plus(MaterialLedger.of(entry.getKey(), entry.getValue()));
                }
                var packet = still.take(slot, expected);
                residue = residue.plus(read(packet));
                kept.add(packet);
            }
            h.assertTrue(residue.equals(distillationWaste)
                    && distillate.plus(residue).elementalComposition().equals(springLot.elementalComposition()),
                    "Keep every spring salt, calcite and water remainder");
            still.empty();
        }

        private ItemStack crush(MineralDeposits.Deposit rock, MineralDeposits.Deposit next, ItemStack ore) {
            var result = crusher.take(1, enclose(rock.crushed(), rock.minerals()));
            crusher.empty();
            crusher.insert(0, ore);
            crusher.fund("jaw_" + next.key(), 49, 20);
            return result;
        }

        private void reduceAndSort() {
            silver = crusher.take(1, enclose(argent.crushed(), argent.minerals()));
            crusher.empty();
            h.setBlock(PROCESS, Blocks.AIR);
            buildSiliconFurnace();
            silicon = new Ports(SILICON);
            silicon.insert(0, quartz);
            silicon.insert(1, charcoal);
            silicon.fund("silicon", 400, 32);
            h.setBlock(PROCESS, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(PROCESS.east(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(PROCESS.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(PROCESS.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(PROCESS.north(), Blocks.IRON_BLOCK);
            MineralPlantEntity bench = TestStackData.getBlockEntity(h, PROCESS);
            h.assertTrue(bench.inspect().formed(), "Form the powered sorting bench");
            sorter = new Ports(PROCESS);
            sorter.insert(0, chalcanthite);
            sorter.fund("sort_chalcanthite", 120, 16);
        }

        private ItemStack separate(MineralDeposits.Deposit rock, long expected, MineralDeposits.Deposit next, ItemStack ore) {
            var result = sorter.take(1, mass(rock.material(), expected));
            var lost = mass(rock.material(), rock.targetMass()-expected).plus(mass(rock.gangue(), rock.gangueMass()));
            kept.add(sorter.take(2, enclose(MineralDeposits.TAILINGS, lost)));
            h.assertTrue(read(result).plus(lost).equals(rock.minerals()), "All gangue and losses for " + rock.key());
            sorter.empty();
            if (next != null) {
                sorter.insert(0, ore);
                sorter.fund("sort_" + next.key(), next.method().equals("gravity") ? 80 : 120, 16);
            }
            return result;
        }

        private void glass() {
            var furnace = items(GLASS, Direction.DOWN);
            var preview = furnace.extractItem(0, 2, true);
            var panes = furnace.extractItem(0, 2, false);
            h.assertTrue(ItemStack.matches(preview, panes) && panes.is(Items.GLASS) && panes.getCount() == 2
                    && items(GLASS, Direction.UP).getStackInSlot(0).isEmpty()
                    && items(GLASS, Direction.NORTH).getStackInSlot(0).isEmpty() && furnace.extractItem(0, 1, false).isEmpty(),
                    "Spend exactly two sand and four sticks to fire both glass blanks");
            for (int i=0; i<2; ++i) {
                store(panes.split(1));
                var blank = assemble("silica_glass_blank", EngineeringComponentContent.GLASS_BLANK.get(), Items.GLASS);
                h.assertTrue(read(blank).totalMicrograms() == 1620*KG, "Keep the glass mass");
                if (i==0) store(blank); else mirrorBlank = blank;
            }
        }

        private void collectSilicon() {
            var batch = silicon.take(2, mass("silicon", 441*KG));
            kept.add(silicon.take(3, mass("carbon_monoxide", 882*KG)));
            kept.add(silicon.take(4, quartzLot.partition(945*KG).remainder()));
            kept.add(silicon.take(5, mass("silicon_dioxide", 30*KG)));
            silicon.empty();
            h.setBlock(SCALE.below(), Blocks.STONE);
            h.setBlock(SCALE, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.WEST));
            h.setBlock(SCALE.above(), MaterialBlocks.PORTIONING_UNIT.get());
            var split = measure(batch, "SILICON", 28*G);
            waferSi = split.unit();
            silicaStock = split.rest();
        }

        private Dose measure(ItemStack feed, String program, long amount) {
            var initial = read(feed);
            var key = initial.amountsMicrograms().keySet().iterator().next();
            long left = initial.totalMicrograms() - amount;
            var split = amount % key.basisMicrograms() == 0
                    ? new MaterialLedger.Partition(MaterialLedger.of(key, amount), MaterialLedger.of(key, left))
                    : initial.partition(amount);
            ProcessScaleEntity scale = TestStackData.getBlockEntity(h, SCALE);
            var inlet = items(SCALE, Direction.WEST);
            var down = items(SCALE, Direction.DOWN);
            try (var group = new GameTestPlayers(h)) {
                var operator = group.create();
                operator.setPos(scale.getBlockPos().getCenter().add(-1.5, -.5, 0));
                var originalFeed = feed.copy();
                operator.setItemInHand(InteractionHand.MAIN_HAND, feed);
                use(operator, scale.getBlockPos().above());
                h.assertTrue(ItemStack.matches(originalFeed, operator.getMainHandItem())
                        && program.equals(scale.saveWithoutMetadata().getCompound("ProcessScale").getString("Program")),
                        "Use the actual sample for " + program);
                use(operator, scale.getBlockPos());
                h.assertTrue(operator.getMainHandItem().isEmpty() && scale.signal() == 15 && down.extractItem(1,1,true).isEmpty(),
                        "Load the whole sample, no free slice");
                use(operator, scale.getBlockPos());
                var dose = down.extractItem(1, 1, false);
                var rest = inlet.getStackInSlot(0).copy();
                h.assertTrue(read(dose).equals(split.portion()) && read(rest).equals(split.remainder())
                        && read(dose).plus(read(rest)).elementalComposition().equals(initial.elementalComposition())
                        && down.extractItem(1,1,false).isEmpty() && scale.receiveWork(1, Direction.EAST, true) == 0,
                        "Exactly one stroke and the complementary lot for " + program);
                operator.setShiftKeyDown(true);
                use(operator, scale.getBlockPos());
                int slot = operator.getInventory().findSlotMatchingItem(rest);
                h.assertTrue(slot >= 0 && ItemStack.matches(rest, operator.getInventory().getItem(slot))
                        && inlet.getStackInSlot(0).isEmpty(), "Return all unspent " + program);
                ++doses;
                return new Dose(dose, operator.getInventory().removeItemNoUpdate(slot));
            }
        }

        private void dehydrate() {
            silver = separate(argent, 1_941_627_600L, null, ItemStack.EMPTY);
            h.setBlock(PROCESS, Blocks.AIR);
            var cavity = PROCESS.north().above();
            for (var p : BlockPos.betweenClosed(cavity.offset(-1, -1, -1), cavity.offset(1, 1, 1))) {
                h.setBlock(p, p.equals(cavity) ? Blocks.AIR : ModContent.KILN_BRICKS.get());
            }
            h.setBlock(cavity.above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(PROCESS, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            MineralPlantEntity furnace = TestStackData.getBlockEntity(h, PROCESS);
            h.assertTrue(furnace.inspect().formed(), "Form a sealed 3x3x3 mineral chamber");
            plant = new Ports(PROCESS);
            plant.insert(0, chalcanthite);
            plant.fund("dehydrate", 200, 32);
        }

        private void precisionAndCalcination() {
            sulfate = plant.take(2, mass("copper_sulfate", 70_720*G));
            liquor = plant.take(3, mass("water", 39_780*G));
            plant.empty();
            sulfateLot = read(sulfate);
            liquorLot = read(liquor);
            var glass = spend(EngineeringComponentContent.GLASS_BLANK.get());
            var copper = spend(Items.COPPER_INGOT);
            glassLot = read(glass);
            copperLot = read(copper);
            oxideLot = read(rutile);
            h.assertTrue(external == 30_900 && strokes == 130 && crafts == 6, "Physical supply and manufacturing cost");
            balance(MaterialProfiles.require(carrier), waferSi, vacuumSi, silver, rutile, magnesite, liquor, sulfate, glass,
                    copper, mirrorBlank, rinse);
            plant.insert(0, magnesite);
            plant.fund("calcine", 240, 32);
            puller = station(PULLER, PrecisionContent.CRYSTAL_PULLER.get(), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            aligner = station(ALIGNER, PrecisionContent.CONTACT_ALIGNER.get(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            puller.insert(0, waferSi);
            puller.insert(1, rinse);
            puller.insert(2, carrier);
            puller.fund("crystal", 160,32, 200,32, 100,32, 80,32);
            aligner.insert(0, glass);
            aligner.insert(1, copper);
            aligner.insert(4, liquor);
            aligner.fund("mask", 100,16, 120,24, 40,8);
        }

        private void reduceMagnesium() {
            var oxide = plant.take(2, mass("magnesium_oxide", 725_499*G));
            kept.add(plant.take(3, mass("carbon_dioxide", 792*KG)));
            plant.empty();
            var measured = measure(oxide, "MAGNESIUM_OXIDE", 80_611_000L);
            kept.add(measured.rest());
            mgDose = read(measured.unit());
            plant.insert(0, measured.unit());
            plant.insert(1, vacuumSi);
            plant.fund("magnesium", 480, 32);
        }

        private void collectMask() {
            var window = glassLot.partition(120*G);
            var frame = copperLot.partition(40*G);
            mask = aligner.take(6);
            maskCopy = mask.copy();
            h.assertTrue(OpticsProcess.maskLedger(mask).equals(window.portion().plus(frame.portion())), "Real glass and copper mask");
            cathode = aligner.take(7, frame.remainder());
            anodeLot = read(cathode);
            kept.add(aligner.take(8, window.remainder()));
            liquor = aligner.take(9, liquorLot);
            aligner.empty();
        }

        private void expose() {
            var loaded = puller.take(6);
            siliconLot = CrystalProcess.requireSubstrate(loaded);
            var coolantCut = distillate.partition(18*G);
            h.assertTrue(siliconLot.equals(mass("silicon",20*G))
                    && MaterialProfiles.require(loaded).equals(MaterialProfiles.require(emptyCopy).plus(siliconLot.elementalComposition())),
                    "Mount the actual 20 g slice");
            kept.add(puller.take(7, mass("silicon",4*G)));
            kept.add(puller.take(8, mass("silicon",4*G).plus(coolantCut.portion())));
            cutWater = coolantCut.remainder();
            electrolyte = puller.take(9, cutWater);
            puller.empty();
            aligner.insert(0, loaded);
            aligner.insert(1, mask);
            aligner.insert(2, rutile);
            aligner.insert(3, sulfate);
            aligner.insert(4, liquor);
            aligner.insert(5, cathode);
            aligner.fund("print", 120,24, 40,12, 80,32, 160,20, 40,12);
        }

        private void splitWater() {
            magnesium = plant.take(2, mass("magnesium", 48_611_000L));
            kept.add(plant.take(3, mass("silicon_dioxide", 60*G)));
            plant.empty();
            h.assertTrue(cutWater.totalMicrograms() == 979_211_790L, "Only the spring remainder goes to fuel");
            plant.insert(0, electrolyte);
            plant.fund("split", 320,32);
        }

        private void printAndMeter() {
            var film = oxideLot.partition(79_867);
            var contacts = anodeLot.partition(64_000);
            var salt = sulfateLot.partition(8*G);
            var solvent = liquorLot.partition(72*G);
            array = aligner.take(6);
            carrier = aligner.take(7);
            mask = aligner.take(8);
            var deposit = OpticsProcess.arrayLedger(array);
            h.assertTrue(OpticsProcess.isArray(array) && deposit.equals(siliconLot.plus(film.portion()).plus(contacts.portion()))
                    && deposit.totalMicrograms() == 20_143_867L && ItemStack.matches(emptyCopy, carrier) && ItemStack.matches(maskCopy, mask),
                    "Print one array and recover both tools");
            measuredArray = deposit.totalMicrograms();
            pattern = MaterialStackData.customData(array).copy();
            kept.add(aligner.take(9, salt.portion().plus(solvent.portion())));
            var rest = aligner.take(10, film.remainder());
            kept.add(aligner.take(11, contacts.remainder()));
            kept.add(aligner.take(12, salt.remainder()));
            liquor = aligner.take(13, solvent.remainder());
            aligner.empty();
            var dose = measure(rest, "RUTILE", 79_867_000L);
            rutile = dose.unit();
            kept.add(dose.rest());
            h.assertTrue(read(dose.rest()).totalMicrograms() == 78_988_383_133L, "Real post-lithography rutile complement");
        }

        private void recoverTitanium() {
            hydrogen = plant.take(2, mass("hydrogen",108*G));
            oxygen = plant.take(3, mass("oxygen",864*G));
            var left = plant.take(4, cutWater.partition(972*G).remainder());
            h.assertTrue(read(left).totalMicrograms() == 7_211_790L && external == 95_860, "Only 27 electrolytic units");
            kept.add(left);
            plant.empty();
            plant.insert(0, rutile);
            plant.insert(1, magnesium);
            plant.fund("titanium", 560,32);
        }

        private void fabricateMirror() {
            titanium = plant.take(2, mass("titanium",47_867_000L));
            kept.add(plant.take(3, mgDose));
            plant.empty();
            var frame = spend(SteelForgingContent.FORGED_STEEL_FRAME.get());
            plating = read(silver);
            coolant = read(liquor);
            reflector = read(mirrorBlank).plus(read(frame)).plus(plating.partition(107_868_200L).portion())
                    .plus(read(titanium)).plus(coolant.partition(720*G).portion());
            h.assertTrue(external == 113_780 && doses == 4, "All mining, silicon, optical and fuel jobs paid");
            balance(tools().plus(OpticsProcess.arrayLedger(array).elementalComposition()),
                    mirrorBlank, frame, silver, titanium, liquor, hydrogen, oxygen);
            bench = station(BENCH, OrbitalContent.ORBITAL_WORKBENCH.get(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            bench.insert(0, mirrorBlank);
            bench.insert(1, silver);
            bench.insert(2, titanium);
            bench.insert(3, liquor);
            bench.insert(4, frame);
            bench.fund("mirror", 240,24, 160,32, 160,20);
        }

        private void integrate() {
            dish = bench.take(6);
            h.assertTrue(OrbitalFabrication.requireDish(dish).equals(reflector) && reflector.totalMicrograms() == 2_495_875_735_200L
                    && external == 127_860, "Seal the optic and all coolant");
            mirrorData = MaterialStackData.customData(dish).get("Mirror").copy();
            kept.add(bench.take(7, plating.partition(107_868_200L).remainder()));
            kept.add(bench.take(8, coolant.partition(720*G).remainder()));
            bench.empty();
            payload = reflector.elementalComposition().plus(OpticsProcess.arrayLedger(array).elementalComposition());
            bench.insert(0, dish);
            bench.insert(1, array);
            var parts = List.of(spend(LowPressureSteamEngineContent.ENGINE_ITEM.get()), spend(NativePowerContent.MECHANICAL_GENERATOR.get()),
                    spend(EngineeringItems.GOLD_WIRE.get()), spend(EngineeringItems.COPPER_WIRE.get()));
            for (int i=0; i<parts.size(); ++i) {
                var stock = parts.get(i);
                payload = payload.plus(MaterialProfiles.require(stock));
                bench.insert(i+2, stock);
            }
            bench.fund("integrate", 120,32, 200,32, 200,32, 280,32);
        }


        private void launch() {
            satellite = bench.take(6);
            bench.empty();
            h.assertTrue(external == 153_460 && OrbitalFabrication.requireSatellite(satellite).equals(payload)
                    && payload.totalMicrograms() == 22_188_895_879_067L
                    && mirrorData.equals(MaterialStackData.customData(satellite).get("Mirror"))
                    && MaterialStackData.customData(satellite).getCompound("Tracker").equals(pattern),
                    "Use the complete measured satellite and the exact patterned array");
            balance(payload.plus(tools()), hydrogen, oxygen);
            // Isolate before placing the pad so even an accidentally early commit cannot touch the world ledger.
            original = OrbitalLedger.get(world);
            originalDirty = original.isDirty();
            originalData = original.save(new CompoundTag()).copy();
            world.getDataStorage().set(OrbitalLedger.DATA_NAME, new OrbitalLedger());
            active = OrbitalLedger.get(world);
            h.assertTrue(active.stage() == OrbitalLedger.Stage.NONE && active.count() == 0 && active.capacity(world) == 0,
                    "Start with a separate empty orbit");
            // Remove only the unloaded furnace fixture after its payment, receipts and all stocks have been verified.
            for (var p : BlockPos.betweenClosed(PAD.offset(-1, -1, -1), PAD.offset(1, 1, 1))) h.setBlock(p, Blocks.AIR);
            for (var p : BlockPos.betweenClosed(PAD.offset(-1, -1, -1), PAD.offset(1, -1, 1))) {
                h.setBlock(p, MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            }
            for (int up = 0; up < 3; ++up) h.setBlock(PAD.south().above(up), MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            h.setBlock(PAD, OrbitalContent.LAUNCH_CONTROLLER.get().defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
            h.assertTrue(OrbitalLedger.openSky(world, h.absolutePos(PAD)), "Exposed pad in the overworld");
            pad = new Ports(PAD);
            payloadCopy = satellite.copy();
            pad.insert(0, satellite);
            pad.insert(1, hydrogen);
            pad.insert(2, oxygen);
            pad.fund("launch", 200,32, 200,32, 200,32, 200,32);
        }

        private void reserved(int ticks, int buffer) {
            PrecisionMachineEntity machine = TestStackData.getBlockEntity(h, PAD);
            h.assertTrue(machine.locked() && machine.program().equals("launch") && machine.progress() == ticks
                    && machine.paid() == 32 * ticks && machine.duration() == 800 && pad.power.getEnergyStored() == buffer
                    && ItemStack.matches(payloadCopy, pad.in.getStackInSlot(0))
                    && read(pad.in.getStackInSlot(1)).equals(mass("hydrogen", 108 * G))
                    && read(pad.in.getStackInSlot(2)).equals(mass("oxygen", 864 * G)),
                    "Hold the three original packets through paid tick " + ticks + ", actual=" + machine.progress()
                            + ", paid=" + machine.paid() + ", status=" + machine.status() + ", fault=" + machine.fault());
            for (int i = 6; i < pad.out.getSlots(); ++i) {
                h.assertTrue(pad.out.getStackInSlot(i).isEmpty() && pad.out.extractItem(i, 1, false).isEmpty(), "No early pad returns");
            }
        }

        private void payLastUnit() {
            reserved(799, 31);
            PrecisionMachineEntity machine = TestStackData.getBlockEntity(h, PAD);
            h.assertTrue(external == 179_059 && machine.status() == PrecisionMachineEntity.Status.POWER
                    && inFlight == this && active == OrbitalLedger.get(world), "Withhold exactly one FE before the last stage completes");
            pad.releaseFinalFE();
        }

        private void collectFlight() {
            PrecisionMachineEntity machine = TestStackData.getBlockEntity(h, PAD);
            h.assertTrue(machine.comparator() == 15 && machine.status() == PrecisionMachineEntity.Status.COLLECT
                    && active.count() == 1 && active.stage() == OrbitalLedger.Stage.SINGLE,
                    "Only the controller commit installs the first orbital collector");
            var data = active.save(new CompoundTag());
            var orders = data.getList("Flights", Tag.TAG_COMPOUND);
            h.assertTrue(orders.size() == 1 && orders.getCompound(0).hasUUID("Order"), "Exactly one persisted controller order");
            var id = orders.getCompound(0).getUUID("Order");
            var saved = OrbitalLedger.load(data);
            var orbiting = saved.satellite(id);
            h.assertTrue(!saved.quarantined() && saved.matches(id, payloadCopy) && active.matches(id, payloadCopy)
                    && ItemStack.matches(orbiting, payloadCopy) && !saved.deploy(id, orbiting, false) && saved.count() == 1,
                    "Preserve the exact paid payload across serialization, reject a second deployment");
            returnWater = pad.take(6);
            returnLot = ThermalWaterPackets.requireColdWater(returnWater);
            var gas = mass("hydrogen",4*G).plus(mass("oxygen",32*G));
            var actualUnit = new MaterialLot(org.astratech.material.MaterialCatalog.WATER, gas);
            h.assertTrue(returnLot.equals(MaterialLedger.of(actualUnit,864*G)) && external == 179_060,
                    "All 24 actual water units returned by the launcher");
            kept.add(pad.take(7, mass("hydrogen",12*G)));
            kept.add(pad.take(8, mass("oxygen",96*G)));
            pad.empty();
            balance(OrbitalFabrication.requireSatellite(orbiting).plus(tools()), returnWater);
            h.setBlock(ANTENNA.below(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(ANTENNA, OrbitalContent.RECTENNA.get());
            h.assertTrue(OrbitalLedger.openSky(world, h.absolutePos(ANTENNA)) && active.delivered(world) == 0,
                    "No receiver has spent this site's first downlink");
        }

        private void powerAndRecycle() {
            var pos = h.absolutePos(ANTENNA);
            RectennaEntity station = TestStackData.getBlockEntity(h, ANTENNA);
            IEnergyStorage outlet = TestStackData.capability(world, ForgeCapabilities.ENERGY, pos, Direction.EAST);
            int expected = OrbitalPower.rate(world.getDayTime(), world.isRaining(), world.isThundering());
            h.assertTrue(active.capacity(world) == expected && active.delivered(world) == expected && expected > 0
                    && station.receivedThisTick() == expected && station.storedEnergy() == expected && station.sentThisTick() == 0
                    && outlet.extractEnergy(256, true) == expected && outlet.getEnergyStored() == expected
                    && plant.power.receiveEnergy(expected, true) == expected && plant.power.getEnergyStored() == 0,
                    "The exposed antenna must receive exactly one weather-adjusted share");
            recovered = outlet.extractEnergy(expected, false);
            h.assertTrue(recovered == expected && plant.power.receiveEnergy(recovered, false) == recovered
                    && plant.power.getEnergyStored() == expected && station.storedEnergy() == 0 && station.sentThisTick() == recovered,
                    "Feed the mineral furnace from the orbiting tracker's first transmission");
            h.assertTrue(outlet.extractEnergy(256, false) == 0 && active.delivered(world) == recovered && active.count() == 1,
                    "Do not duplicate the first transfer");
            h.setBlock(ANTENNA, Blocks.AIR);
            h.assertTrue(outlet.extractEnergy(256, false) == 0, "No current from the retired receiver");
            plant.insert(0, returnWater);
            h.assertTrue(read(plant.in.getStackInSlot(0)).equals(returnLot), "Use the original 864 g packet without repacking");
            plant.fund("recycle", 320,32);
        }

        private void lastSplit() {
            MineralPlantEntity furnace = TestStackData.getBlockEntity(h, PROCESS);
            h.assertTrue(furnace.progress() == 319 && plant.power.getEnergyStored() == 32
                    && read(plant.in.getStackInSlot(0)).equals(returnLot)
                    && plant.out.extractItem(2,1,false).isEmpty() && plant.out.extractItem(3,1,false).isEmpty(),
                    "A 319/320 water job still owns the sealed launch return");
        }

        private void collectRecycle() {
            var h2 = plant.take(2, mass("hydrogen",96*G));
            var o2 = plant.take(3, mass("oxygen",768*G));
            plant.empty();
            h.assertTrue(read(h2).plus(read(o2)).elementalComposition().equals(returnLot.elementalComposition()),
                    "The exact flight return yields one further flight charge");
            kept.add(h2);
            kept.add(o2);
        }

        private MaterialComposition tools() {
            h.assertTrue(ItemStack.matches(maskCopy, mask) && ItemStack.matches(emptyCopy, carrier), "Physical mask and carrier returned");
            return MaterialProfiles.require(carrier).plus(OpticsProcess.maskLedger(mask).elementalComposition());
        }

        private void balance(MaterialComposition stock, ItemStack... feeds) {
            var actual = stock;
            for (var part : feeds) actual = actual.plus(read(part).elementalComposition());
            for (var part : kept) actual = actual.plus(read(part).elementalComposition());
            for (var part : bins.values()) if (!part.isEmpty()) actual = actual.plus(bulk(part));
            h.assertTrue(source.equals(actual) && source.totalMicrograms() == actual.totalMicrograms(),
                    "All lots, elements and mass at tick " + time + ": " + source + " / " + actual);
            System.out.println("ORBITAL_SUPPLY_BALANCE tick=" + time + " total_ug=" + actual.totalMicrograms()
                    + " retained=" + kept.size() + " paid=" + (external+recovered));
        }

        private void finalBalance() {
            plant.empty();
            pad.empty();
            var data = active.save(new CompoundTag());
            var flights = data.getList("Flights", Tag.TAG_COMPOUND);
            h.assertTrue(flights.size() == 1 && active.count() == 1 && !active.quarantined(), "Only one paid launch");
            var orbiting = active.satellite(flights.getCompound(0).getUUID("Order"));
            h.assertTrue(ItemStack.matches(orbiting, payloadCopy) && kept.size() == 30 && jobs == 23
                    && bins.values().stream().filter(x -> !x.isEmpty()).count() == 4
                    && bins.get(EngineeringItems.IRON_ROD.get()).getCount() == 2
                    && bins.get(EngineeringItems.COPPER_ROD.get()).getCount() == 3
                    && bins.get(EngineeringItems.GOLD_ROD.get()).getCount() == 3
                    && bins.get(EngineeringItems.GOLD_WIRE.get()).getCount() == 1
                    && external + recovered == 189_300 && recovered > 0 && machines.stream().allMatch(port -> port.label == null),
                    "Close all 23 jobs, parts and 30 retained material packets");
            balance(OrbitalFabrication.requireSatellite(orbiting).plus(tools()));
            for (int i=0; i<kept.size(); ++i) {
                var packet = kept.get(i);
                var contents = read(packet);
                String digest;
                try {
                    var bytes = packet.save(new CompoundTag()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
                } catch (java.security.NoSuchAlgorithmException unavailable) {
                    throw new IllegalStateException(unavailable);
                }
                System.out.println("ORBITAL_SUPPLY_LOT index=" + i + " ug=" + contents.totalMicrograms()
                        + " roots=" + contents.amountsMicrograms().size() + " snbt_sha256=" + digest);
            }
        }

        private void releaseSmith() {
            if (smith != null) {
                var owner = smith;
                smith = null;
                owner.close();
            }
        }

        private void close() {
            if (inFlight != this) return;
            try {
                releaseSmith();
                if (h.getBlockState(ANTENNA).is(OrbitalContent.RECTENNA.get())) h.setBlock(ANTENNA, Blocks.AIR);
                if (h.getBlockState(PAD).is(OrbitalContent.LAUNCH_CONTROLLER.get())) h.setBlock(PAD, Blocks.AIR);
            } finally {
                if (original != null) world.getDataStorage().set(OrbitalLedger.DATA_NAME, original);
                inFlight = null;
            }
        }

        void finish() {
            h.assertTrue(time == END && inFlight == null && smith == null && OrbitalLedger.get(world) == original
                    && originalDirty == original.isDirty() && originalData.equals(original.save(new CompoundTag())) && active.capacity(world) == 0,
                    "Restore the unaltered original ledger");
            System.out.println("ORBITAL_SUPPLY_PASS ores=5 spring_mB=1000 sand=2 sticks=4 strokes=" + strokes
                    + " assemblies=" + crafts + " doses=" + doses + " jobs=" + jobs + " retained=" + kept.size()
                    + " array_ug=" + measuredArray
                    + " dish_ug=" + reflector.totalMicrograms() + " satellite_ug=" + payload.totalMicrograms()
                    + " return_ug=" + returnLot.totalMicrograms() + " next_H_ug=96000000 next_O_ug=768000000"
                    + " total_ug=" + source.totalMicrograms() + " outside_FE=" + external + " downlink_FE=" + recovered
                    + " paid_FE=" + (external+recovered) + " launches=" + active.count() + " ticks=" + time + " restored=true");
        }

        private Ports station(BlockPos pos, PrecisionMachineBlock block, Block base) {
            h.setBlock(pos.below(), base);
            h.setBlock(pos.above(), Blocks.AIR);
            h.setBlock(pos.south().above(), Blocks.AIR);
            h.setBlock(pos.south(), MaterialBlocks.FILTER_HOUSING.get());
            h.setBlock(pos, block.defaultBlockState().setValue(PrecisionMachineBlock.FACING, Direction.NORTH));
            return new Ports(pos);
        }

        private void use(ServerPlayer player, BlockPos pos) {
            var hit = new BlockHitResult(pos.getCenter().add(-.5, 0, 0), Direction.WEST, pos, false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                    .consumesAction(), "Physical scale interaction at " + pos);
        }

        private ItemStack mine(ServerPlayer player, String key, Block host) {
            var world = h.getLevel();
            var center = h.absolutePos(new BlockPos(3, 0, 3));
            boolean surface = host == Blocks.CLAY;
            BlockPos p = new BlockPos((center.getX() & ~15) + 8, surface ? 82 : 48, (center.getZ() & ~15) + 8);
            var old = world.getBlockState(p);
            var top = world.getBlockState(p.above());
            h.assertTrue(world.dimension() == Level.OVERWORLD && old.isAir() && top.isAir() && p.getY() > center.getY() + 12,
                    "Require an empty overworld fixture above this isolated test");
            var configured = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(id(key)).orElseThrow();
            try {
                world.setBlock(p, host.defaultBlockState(), 2);
                if (host == Blocks.GRANITE) world.setBlock(p.above(), Blocks.STONE.defaultBlockState(), 2);
                if (surface) h.assertTrue(world.getHeight(Heightmap.Types.OCEAN_FLOOR, p.getX(), p.getZ()) == p.getY() + 1,
                        "Rutile is a surface placer in clay");
                h.assertTrue(configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), surface ? p.below(16) : p),
                        "Generate a registered " + key + " occurrence on its declared host");
                var state = world.getBlockState(p);
                var area = new AABB(p);
                player.setPos(p.getCenter().add(0, -.5, 1.5));
                h.assertTrue(world.getEntitiesOfClass(ItemEntity.class, area).isEmpty() && player.getMainHandItem().isCorrectToolForDrops(state)
                        && player.gameMode.destroyBlock(p) && world.getBlockState(p).isAir(), "Survival pick must harvest " + key);
                var drops = world.getEntitiesOfClass(ItemEntity.class, area);
                h.assertTrue(drops.size() == 1 && drops.get(0).getItem().getCount() == 1 && drops.get(0).getItem().is(state.getBlock().asItem()),
                        "One whole ore block from " + key);
                var ore = drops.get(0).getItem().copy();
                drops.get(0).discard();
                return ore;
            } finally {
                world.setBlock(p, old, 2);
                if (host == Blocks.GRANITE) world.setBlock(p.above(), top, 2);
            }
        }
        private void buildCrusher() {
            // Build all three layers independently of the runtime structure scanner, from back to front.
            String[][] layers = {{"FFFFF", "F...F", "FJ.JF", "F.S.F", "FfCcF"},
                    {"FFFFF", "FF.FF", "F.D.F", "F...F", "F...F"}, {".....", ".FhF.", ".....", ".....", "....."}};
            for (int back = 0; back < 5; back++) for (int right = -2; right <= 2; right++) {
                BlockPos p = PROCESS.west(right).north(back);
                h.setBlock(p.below(), Blocks.COBBLESTONE);
                for (int up = 0; up < layers.length; up++) {
                    var state = switch (layers[up][4 - back].charAt(right + 2)) {
                        case 'F' -> MineralProcessingContent.CRUSHER_FRAME.get().defaultBlockState();
                        case 'J' -> MineralProcessingContent.CRUSHER_JAW.get().defaultBlockState()
                                .setValue(CrusherJawBlock.FACING, right < 0 ? Direction.WEST : Direction.EAST);
                        case 'S' -> MineralProcessingContent.SIZING_SCREEN.get().defaultBlockState();
                        case 'D' -> MineralProcessingContent.CRUSHER_DRIVE.get().defaultBlockState();
                        case 'h' -> MineralProcessingContent.FEED_HOPPER.get().defaultBlockState();
                        case 'f' -> MineralProcessingContent.FINE_CHUTE.get().defaultBlockState();
                        case 'c' -> MineralProcessingContent.COARSE_CHUTE.get().defaultBlockState();
                        case 'C' -> MineralProcessingContent.HAND_JAW_CRUSHER.get().defaultBlockState().setValue(JawCrusherBlock.FACING, Direction.SOUTH);
                        case '.' -> Blocks.AIR.defaultBlockState();
                        default -> throw new IllegalArgumentException("Unexpected jaw component");
                    };
                    h.setBlock(p.above(up), state);
                }
            }
            h.assertTrue(JawCrusherStructure.inspect(h.getLevel(), h.absolutePos(PROCESS), Direction.SOUTH).formed(), "Assemble the complete jaw mill");
        }

        private void buildSiliconFurnace() {
            BlockPos hot = SILICON.north();
            for (var p : BlockPos.betweenClosed(hot.offset(-1, -1, -1), hot.offset(1, 1, 1))) {
                h.setBlock(p, p.equals(hot) ? Blocks.AIR : MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            }
            h.setBlock(hot.above(), ChemistryContent.LIME_KILN_GAS_HOOD.get());
            h.setBlock(SILICON, SiliconContent.FURNACE.get().defaultBlockState().setValue(SiliconFurnaceBlock.FACING, Direction.SOUTH));
            SiliconFurnaceBlockEntity furnace = TestStackData.getBlockEntity(h, SILICON);
            h.assertTrue(furnace.inspection().formed(), "Use a separate rated silicon chamber and its real gas hood");
        }

        private IItemHandler items(BlockPos p, Direction side) {
            return TestStackData.capability(world, ForgeCapabilities.ITEM_HANDLER, h.absolutePos(p), side);
        }

        private final class Ports {
            final BlockPos pos;
            final IItemHandler in, out;
            final IEnergyStorage power;
            int[] phases;
            int started, duration, total, budget, supplied;
            String label;

            Ports(BlockPos p) {
                pos = p;
                in = items(p, Direction.UP);
                out = items(p, Direction.DOWN);
                power = TestStackData.capability(world, ForgeCapabilities.ENERGY, h.absolutePos(p), Direction.EAST);
                h.assertTrue(in != null && out != null && power != null, "Published ports on " + p);
                machines.add(this);
            }

            void fund(String name, int... steps) {
                h.assertTrue(label == null && steps.length > 0 && steps.length % 2 == 0, "One funded job per port");
                label = name;
                phases = steps;
                started = time;
                duration = total = 0;
                for (int i=0; i<steps.length; i+=2) {
                    duration += steps[i];
                    total += steps[i]*steps[i+1];
                }
                supplied = power.getEnergyStored();
                h.assertTrue(supplied == (label.equals("recycle") ? recovered : 0), "Only the return charge starts with orbital energy");
                budget = total - (name.equals("launch") ? 1 : 0);
            }

            void releaseFinalFE() {
                h.assertTrue("launch".equals(label) && supplied == total-1 && budget == supplied, "Exactly one FE withheld");
                budget++;
            }

            void pay() {
                if (label == null || supplied == budget) return;
                int amount = Math.min(budget-supplied, pos.equals(PURIFIER) ? 200 : 512);
                int before = power.getEnergyStored();
                h.assertTrue(amount > 0 && power.receiveEnergy(amount, true) == amount && power.getEnergyStored() == before
                        && power.receiveEnergy(amount, false) == amount && power.getEnergyStored() == before + amount,
                        "Meter " + label + " at tick " + time);
                supplied += amount;
                external += amount;
            }

            void check() {
                if (label == null) return;
                int observed = time-started;
                int progress = observed;
                if (label.equals("purify")) progress = (observed+3)/4;
                if (label.equals("launch") && observed >= duration) --progress;
                var be = world.getBlockEntity(h.absolutePos(pos));
                boolean extraCommit = be instanceof PrecisionMachineEntity || be instanceof SiliconFurnaceBlockEntity;
                boolean commit = progress == duration+(extraCommit ? 1 : 0);
                int charged = 0, remaining = Math.min(duration,progress);
                for (int i=0; i<phases.length; i+=2) {
                    int steps = Math.min(remaining,phases[i]);
                    charged += steps*phases[i+1];
                    remaining -= steps;
                }
                h.assertTrue(supplied >= charged && power.getEnergyStored() == supplied-charged,
                        label + " tick=" + time + " paid=" + charged + " fed=" + supplied + " stored=" + power.getEnergyStored());
                int actual = be instanceof PrecisionMachineEntity machine ? machine.progress()
                        : be instanceof MineralPlantEntity kiln ? kiln.progress()
                        : be instanceof SiliconFurnaceBlockEntity furnace ? furnace.progress()
                        : be instanceof JawCrusherBlockEntity mill ? mill.progress()
                        : be instanceof WaterPurificationBlockEntity water ? water.progress() : -1;
                h.assertTrue(actual == (commit ? 0 : progress), label + " physical work " + actual + "/" + progress + " at " + time);
                if (be instanceof PrecisionMachineEntity machine) {
                    h.assertTrue(commit ? machine.comparator() == 15 && machine.status() == PrecisionMachineEntity.Status.COLLECT
                            : machine.locked() && machine.duration() == duration && machine.paid() == charged,
                            label + " station state at " + time + " / " + machine.status() + " / " + machine.fault());
                    if (!commit) {
                        int target = Math.min(progress, duration-1), phase = 0;
                        while (target >= phases[phase]) { target -= phases[phase]; phase += 2; }
                        var step = machine.step();
                        h.assertTrue(step.id().equals(STAGES.get(label).get(phase/2)) && step.ticks() == phases[phase]
                                && step.fePerTick() == phases[phase+1], "Expected precision stage at " + time + " / " + label);
                    }
                }
                int firstOutput = be instanceof PrecisionMachineEntity ? 6 : be instanceof SiliconFurnaceBlockEntity
                        || this == plant ? 2 : 1;
                if (!commit) {
                    for (int slot=firstOutput; slot<out.getSlots(); slot++) h.assertTrue(out.getStackInSlot(slot).isEmpty(),
                            "No early output for " + label + " / " + slot);
                    return;
                }
                h.assertTrue(supplied == total && power.getEnergyStored() == 0 && !out.getStackInSlot(firstOutput).isEmpty(),
                        "Paid output on " + label);
                jobs++;
                System.out.println("ORBITAL_SUPPLY_JOB name=" + label + " start=" + started + " end=" + time + " steps=" + duration
                        + " stages=" + phases.length/2 + " paid=" + charged + " remaining=" + power.getEnergyStored());
                label = null;
            }

            void insert(int slot, ItemStack stack) {
                h.assertTrue(!stack.isEmpty() && stack.getCount() == 1 && in.insertItem(slot, stack.copy(), true).isEmpty()
                        && in.getStackInSlot(slot).isEmpty() && in.insertItem(slot, stack.copy(), false).isEmpty()
                        && ItemStack.matches(in.getStackInSlot(slot), stack), "Transfer one actual lot into " + pos + " / " + slot);
                stack.shrink(1);
            }

            ItemStack take(int slot, MaterialLedger expected) {
                ItemStack result = take(slot);
                h.assertTrue(read(result).equals(expected), "Unexpected lot on " + pos + " / " + slot + ": " + read(result) + " vs " + expected);
                return result;
            }

            ItemStack take(int slot) {
                var preview = out.extractItem(slot, 1, true);
                h.assertTrue(!preview.isEmpty() && ItemStack.matches(preview, out.getStackInSlot(slot)),
                        "Preview one result on " + pos + " / " + slot + " at tick " + time + ", FE=" + power.getEnergyStored());
                var result = out.extractItem(slot, 1, false);
                h.assertTrue(ItemStack.matches(preview, result) && out.getStackInSlot(slot).isEmpty()
                        && out.extractItem(slot, 1, false).isEmpty(), "Only one result on " + pos + " / " + slot);
                return result;
            }

            void empty() {
                h.assertTrue(label == null && power.getEnergyStored() == 0, "All supplied FE spent on " + pos);
                for (var port : List.of(in, out)) for (int i = 0; i < port.getSlots(); ++i) {
                    h.assertTrue(port.getStackInSlot(i).isEmpty(), "Unclaimed inputs or outputs on " + pos + " / " + i);
                }
            }
        }
    }
}
