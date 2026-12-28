package org.astratech.content.orbital;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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
import org.astratech.content.precision.PrecisionStation;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconContent;
import org.astratech.content.silicon.SiliconFurnaceBlock;
import org.astratech.content.silicon.SiliconFurnaceBlockEntity;
import org.astratech.content.standardization.ProcessScaleBlock;
import org.astratech.content.standardization.ProcessScaleEntity;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.gametest.GameTestPlayers;
import org.astratech.gametest.TestStackData;
import org.astratech.material.MassAuditableRecipe;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.MaterialStackData;
import org.astratech.material.StandardMaterials;
import org.astratech.platform.forge.recipe.CraftingInput;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

/** Finite campaign. No creative examples or direct orbital deployment. Buildings, tools, prepared engineering
 * parts and external FE are fixtures. The existing orbital_supply test covers placement and mining. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class OrbitalCampaignGameTests {
    private static final String BATCH = "orbital_campaign";
    private static final int N = 12;
    private static final long G = 1_000_000L, KG = 1000 * G;
    private static final BlockPos PROCESS = new BlockPos(3, 2, 6), SILICON = new BlockPos(3, 2, 3);
    private static final BlockPos PACKER = new BlockPos(1, 2, 4), SCALE = new BlockPos(1, 2, 2);
    private static final BlockPos PAD = new BlockPos(3, 2, 2), FILTER = PAD.north(), TOWER = PAD.south();
    private static final BlockPos PULLER = FILTER.north(), ALIGNER = FILTER.west(), BENCH = FILTER.east();
    // A corner of the pad provides support without an unmetered push to the launcher or bench.
    private static final BlockPos ANTENNA = TOWER.east();
    private static final Map<String, List<String>> STAGES = Map.of(
            "crystal", List.of("float_zone", "directional_growth", "wire_saw", "lapping"),
            "mask", List.of("glass_lap", "mask_rule", "mask_clean"),
            "print", List.of("titania_film", "mask_align", "uv_expose", "copper_develop", "carrier_release"),
            "mirror", List.of("mirror_polish", "reflector_coat", "loop_seal"),
            "integrate", List.of("tracker_align", "heat_engine_fit", "downlink_wire", "vacuum_cycle"),
            "launch", List.of("payload_check", "pad_link", "orbit_transfer", "array_deploy"));
    private static Campaign running;
    private OrbitalCampaignGameTests() { }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 51000)
    public static void fiveOresToTwelveFlightsWithOneControllerAndOneTrackingMirror(GameTestHelper h) {
        h.assertTrue(running == null && OrbitalLedger.supported(h.getLevel()), "An isolated overworld campaign");
        var run = new Campaign(h);
        running = run;
        try {
            run.start();
            h.startSequence().thenExecuteFor(50990, run::tick);
        } catch (RuntimeException | Error failure) {
            run.close();
            throw failure;
        }
    }

    @AfterBatch(batch = BATCH)
    public static void restoreOnTimeout(ServerLevel level) {
        if (running != null && running.world == level) running.close();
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
    private static boolean same(ItemStack left, ItemStack right) {
        return ItemStack.matches(left, right) && left.save(new CompoundTag()).equals(right.save(new CompoundTag()));
    }
    private static CompoundTag proof(PrecisionMachineEntity controller) {
        return controller.saveWithoutMetadata().getCompound(PrecisionMachineEntity.KEY);
    }
    private static int paid(int step) {
        return 8*Math.min(step,40) + 24*Math.max(0,Math.min(step,200)-40) + 16*Math.max(0,step-200);
    }
    private static String digest(ItemStack stack) {
        try {
            byte[] raw = stack.save(new CompoundTag()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(raw));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static final class Campaign {
        final GameTestHelper h;
        final ServerLevel world;
        final Map<String,ItemStack> stock = new LinkedHashMap<>();
        final Map<UUID,CompoundTag> deployed = new LinkedHashMap<>();
        final Set<UUID> guided = new LinkedHashSet<>();
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final OrbitalLedger original;
        final CompoundTag baseline;
        final boolean dirty;
        OrbitalLedger ledger;
        MaterialComposition source = MaterialComposition.ZERO;
        Ports jaw, sorter, furnace, plant, puller, aligner, bench, pad;
        PrecisionMachineEntity controller;
        RectennaEntity station;
        UUID order;
        CompoundTag expectedPayload;
        ItemStack fixture, originalMask, bath, ground;
        Runnable step;
        long last;
        int tick, jobs, external, recycled, generated, guidance, launchFE, assemblies;
        int doses, reloads, blocked, underpaid, receipts, balanceCount, activeStep, lastLanding;
        int startedScale, mirrorMoves, guidanceTicks, stationFull;
        ProcessScaleEntity scale;
        UUID target;
        boolean resumed, closed;

        Campaign(GameTestHelper helper) {
            h = helper;
            world = helper.getLevel();
            original = OrbitalLedger.get(world);
            baseline = original.save(new CompoundTag()).copy();
            dirty = original.isDirty();
        }

        void check(boolean condition, String message) {
            if (!condition) h.assertTrue(false, "Campaign tick=" + tick + " jobs=" + jobs + " " + message);
        }
        void put(String key, ItemStack value) {
            check(value != null && !value.isEmpty() && value.getCount() <= value.getMaxStackSize()
                    && stock.putIfAbsent(key, value) == null, "Duplicate or empty stock credit " + key);
        }
        ItemStack pop(String key) {
            ItemStack item = stock.remove(key);
            check(item != null && !item.isEmpty(), "Missing physical lot " + key);
            return item;
        }
        ItemStack one(String key) {
            var all = pop(key);
            var result = all.split(1);
            if (!all.isEmpty()) put(key, all);
            return result;
        }
        void initial(String name, ItemStack stack) {
            source = source.plus(bulk(stack));
            put(name, stack);
        }
        void expect(String name, MaterialLedger lot) {
            check(stock.containsKey(name) && read(stock.get(name)).equals(lot), "Unexpected lot for " + name);
        }
        void assertBalance(String point) {
            var total = MaterialComposition.ZERO;
            var seen = Collections.newSetFromMap(new IdentityHashMap<ItemStack,Boolean>());
            for (var stack : stock.values()) {
                check(!stack.isEmpty() && seen.add(stack), "One entry per physical stack");
                total = total.plus(bulk(stack));
            }
            check(deployed.size() == ledger.count(), "World manifest cardinality at " + point);
            for (var pair : deployed.entrySet()) {
                var physical = ledger.satellite(pair.getKey());
                check(pair.getValue().equals(physical.save(new CompoundTag())) && ledger.matches(pair.getKey(),physical),
                        "Replaced flight " + pair.getKey());
                total = total.plus(OrbitalFabrication.requireSatellite(physical));
            }
            check(total.equals(source) && total.totalMicrograms() == source.totalMicrograms(),
                    point + " lost or created matter " + total + " / " + source);
            ++balanceCount;
        }

        // Each engineering stock is a finite supply after forming and firing. No mirror or payload is prebuilt.
        void loadStock() {
            initial("quartz", new ItemStack(GeologyContent.QUARTZ_ORE_ITEM.get()));
            expect("quartz", GeologyMaterials.quartzOreSourceBatch().materialLedger(1));
            for (String name : List.of("chalcanthite", "rutile", "magnesite", "native_silver")) {
                var ore = deposit(name);
                initial(name, ore.stack());
                expect(name, enclose(ore.ore(), ore.minerals()));
            }
            initial("charcoal", new ItemStack(Items.CHARCOAL));
            initial("glass", new ItemStack(Items.GLASS,14));
            initial("copper", new ItemStack(Items.COPPER_INGOT));
            initial("iron", new ItemStack(Items.IRON_INGOT,48));
            initial("frame", new ItemStack(SteelForgingContent.FORGED_STEEL_FRAME.get(),37));
            initial("brick", new ItemStack(ModContent.KILN_BRICKS.get(),48));
            initial("copper_rod", new ItemStack(EngineeringItems.COPPER_ROD.get(),36));
            initial("copper_plate", new ItemStack(EngineeringItems.COPPER_PLATE.get(),48));
            initial("copper_wire", new ItemStack(EngineeringItems.COPPER_WIRE.get(),48));
            initial("gold_wire", new ItemStack(EngineeringItems.GOLD_WIRE.get(),12));
            initial("iron_plate", new ItemStack(EngineeringItems.IRON_PLATE.get(),24));
            initial("iron_rod", new ItemStack(EngineeringItems.IRON_ROD.get(),2));
            initial("diaphragm", new ItemStack(EngineeringComponentContent.FIRED_DIAPHRAGM.get()));
            assertBalance("incoming");
            assemble("empty_carrier", "carrier", PrecisionContent.EMPTY_CARRIER.get(), "iron_rod", "diaphragm", "iron_rod");
            fixture = stock.get("carrier").copy();
            for (int i=0; i<=13; ++i) assemble("silica_glass_blank", "blank"+i, EngineeringComponentContent.GLASS_BLANK.get(), "glass");
            for (int i=1; i<=N; ++i) {
                assemble("native_shaft", "shaft", NativePowerContent.NATIVE_SHAFT.get(),
                        "","copper_rod","", "iron","copper_rod","iron", "","copper_rod","");
                assemble("low_pressure_steam_engine", "engine"+i, LowPressureSteamEngineContent.ENGINE_ITEM.get(),
                        "frame","iron_plate","frame", "copper_plate","iron_plate","copper_plate", "brick","shaft","brick");
                assemble("mechanical_generator", "generator"+i, NativePowerContent.MECHANICAL_GENERATOR.get(),
                        "copper_plate","copper_wire","copper_plate", "copper_wire","iron","copper_wire", "brick","iron","brick");
            }
            check(assemblies == 51 && stock.get("frame").getCount()==13 && stock.get("copper_wire").getCount()==12,
                    "All twelve drives and the remaining mirror stocks");
            assertBalance("workshop");
            System.out.println("CAMPAIGN_START ores=5 charcoal=1 crafts="+assemblies+" source_ug="+source.totalMicrograms());
        }
        void assemble(String name, String target, ItemLike product, String... costs) {
            var formula = (CraftingRecipe) world.getRecipeManager().byKey(id(name)).orElseThrow();
            var cells = new ArrayList<ItemStack>();
            var contents = MaterialComposition.ZERO;
            for (String cost : costs) {
                var item = cost.isEmpty() ? ItemStack.EMPTY : one(cost);
                cells.add(item);
                if (!item.isEmpty()) contents = contents.plus(bulk(item));
            }
            while (cells.size() < 9) cells.add(ItemStack.EMPTY);
            var grid = CraftingInput.of(3,3,cells);
            check(formula instanceof MassAuditableRecipe && formula.matches(grid,world)
                    && formula.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty), "Live pattern " + name);
            var made = formula.assemble(grid,world.registryAccess());
            check(same(made,new ItemStack(product)) && bulk(made).equals(contents), "Exact assembly " + name);
            for (int i=0; i<9; ++i) grid.removeItem(i,1);
            check(grid.isEmpty() && !formula.matches(grid,world), "Consume each ingredient once");
            put(target,made);
            ++assemblies;
        }


        private void use(ServerPlayer player, BlockPos pos) {
            var hit = new BlockHitResult(pos.getCenter().add(-.5, 0, 0), Direction.WEST, pos, false);
            h.assertTrue(player.gameMode.useItemOn(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit)
                    .consumesAction(), "Physical scale interaction at " + pos);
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

        void start() {
            world.getDataStorage().set(OrbitalLedger.DATA_NAME, new OrbitalLedger());
            ledger = OrbitalLedger.get(world);
            check(ledger.count() == 0 && ledger.capacity(world) == 0 && ledger.swarm().pending() == 0, "Clean orbit");
            loadStock();
            buildCrusher();
            jaw = new Ports(PROCESS,1);
            var ores = List.of("chalcanthite","rutile","magnesite","native_silver");
            long[] yields = {110_500*G,79_068_330_000L,1_517_499*G,1_941_627_600L};
            queue.add(() -> crush("quartz"));
            for (var ore : ores) queue.add(() -> crush(ore));
            queue.add(this::prepareSorter);
            for (int i=0; i<ores.size(); ++i) {
                var ore = deposit(ores.get(i));
                long actual = yields[i];
                queue.add(() -> separate(ore,actual));
            }
            queue.add(this::reduceSilicon);
            queue.add(this::packAndWeigh);
            queue.add(this::dehydrate);
            queue.add(this::calcine);
            queue.add(this::magnesium);
            queue.add(this::titanium);
            queue.add(this::precisionLine);
            queue.add(this::mask);
            for (int i=1; i<=N; ++i) {
                int n = i;
                queue.add(() -> crystal(n));
                queue.add(() -> print(n));
            }
            for (int i=1; i<=N+1; ++i) {
                int n = i;
                queue.add(() -> mirror(n));
            }
            queue.add(this::splitWater);
            for (int i=1; i<=N; ++i) {
                int n = i;
                queue.add(() -> integrate(n));
                queue.add(() -> launch(n));
            }
            queue.add(this::commission);
            last = world.getGameTime();
        }

        void tick() {
            if (closed || world.getGameTime() == last) return;
            try {
                check(world.getGameTime() == ++last, "Skipped server tick");
                ++tick;
                if (step != null) step.run();
                while (!closed && step == null) {
                    check(!queue.isEmpty(),"Missing campaign phase");
                    queue.removeFirst().run();
                }
            } catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }

        void crush(String name) {
            jaw.insert(0,pop(name));
            jaw.run("jaw_"+name,() -> {
                if (name.equals("quartz")) {
                    jaw.collect(1,name,mass("silicon_dioxide",2120*KG));
                    jaw.collect(2,"carbonate",mass("calcium_carbonate",530*KG));
                } else {
                    var ore = deposit(name);
                    jaw.collect(1,name,enclose(ore.crushed(),ore.minerals()));
                }
                jaw.empty();
                assertBalance(name+"_jaw");
            },49,20);
        }

        void prepareSorter() {
            jaw.empty();
            for (var p : BlockPos.betweenClosed(PROCESS.offset(-2,-1,-4),PROCESS.offset(2,2,0))) h.setBlock(p,Blocks.AIR);
            h.setBlock(PROCESS, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState()
                    .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
            h.setBlock(PROCESS.east(), MineralProcessingContent.FINE_CHUTE.get());
            h.setBlock(PROCESS.west(), MineralProcessingContent.COARSE_CHUTE.get());
            h.setBlock(PROCESS.above(), MineralProcessingContent.SIZING_SCREEN.get());
            h.setBlock(PROCESS.north(), Blocks.IRON_BLOCK);
            MineralPlantEntity bench = TestStackData.getBlockEntity(h, PROCESS);
            h.assertTrue(bench.inspect().formed(), "Form the powered sorting bench");
            sorter = new Ports(PROCESS,1);
        }

        void separate(MineralDeposits.Deposit ore,long actual) {
            String name = ore.key();
            sorter.insert(0,pop(name));
            sorter.run("sort_"+name,() -> {
                var loss = mass(ore.material(),ore.targetMass()-actual).plus(mass(ore.gangue(),ore.gangueMass()));
                sorter.collect(1,name,mass(ore.material(),actual));
                sorter.collect(2,"tail_"+name,enclose(MineralDeposits.TAILINGS,loss));
                check(read(stock.get(name)).plus(loss).equals(ore.minerals()),"Separation "+name);
                sorter.empty();
                assertBalance(name+"_sorting");
            },ore.method().equals("gravity") ? 80 : 120,16);
        }

        void reduceSilicon() {
            buildSiliconFurnace();
            furnace = new Ports(SILICON,2);
            var quartz = read(stock.get("quartz"));
            furnace.insert(0,pop("quartz"));
            furnace.insert(1,pop("charcoal"));
            furnace.run("silicon",() -> {
                furnace.collect(2,"silicon",mass("silicon",441*KG));
                furnace.collect(3,"co",mass("carbon_monoxide",882*KG));
                furnace.collect(4,"quartz_tail",quartz.partition(945*KG).remainder());
                furnace.collect(5,"silica",mass("silicon_dioxide",30*KG));
                furnace.empty();
                assertBalance("silicon");
            },400,32);
        }

        void packAndWeigh() {
            h.setBlock(PACKER,StandardizationContent.STANDARDIZATION_MACHINE.get());
            StandardizationBlockEntity packer = TestStackData.getBlockEntity(h,PACKER);
            var inlet = items(PACKER,Direction.UP);
            var outlet = items(PACKER,Direction.DOWN);
            offer(inlet,0,pop("silicon"));
            var side = packer.facing().getOpposite();
            var before = packer.saveWithoutMetadata();
            check(packer.receiveWork(1,side,true) == 1 && before.equals(packer.saveWithoutMetadata())
                    && packer.receiveWork(1,side,false) == 1 && packer.receiveWork(1,side,true) == 0,"One standardization stroke");
            int count = 0;
            for (int i=0; i<7; ++i) {
                var kg = extract(outlet,9+i,i==6 ? 57 : 64);
                check(StandardMaterials.isKilogramItem(kg.getItem()) && read(kg).equals(mass("silicon",kg.getCount()*KG)),
                        "Actual standard silicon "+i);
                count += kg.getCount();
                put("kg"+i,kg);
            }
            for (int i=0; i<outlet.getSlots(); ++i) check(outlet.getStackInSlot(i).isEmpty(),"Packing remainder "+i);
            check(count == 441,"All 441 kg");
            assertBalance("packing");
            h.setBlock(SCALE.below(), Blocks.STONE);
            h.setBlock(SCALE, MaterialBlocks.PROCESS_SCALE.get().defaultBlockState().setValue(ProcessScaleBlock.FACING, Direction.WEST));
            h.setBlock(SCALE.above(), MaterialBlocks.PORTIONING_UNIT.get());
            scale = TestStackData.getBlockEntity(h, SCALE);
            try (var group = new GameTestPlayers(h)) {
                var operator = group.create();
                operator.setPos(scale.getBlockPos().getCenter().add(-1.5,-.5,0));
                var feed = one("kg6");
                var sample = feed.copy();
                operator.setItemInHand(InteractionHand.MAIN_HAND, feed);
                use(operator,scale.getBlockPos().above());
                check(same(sample,operator.getMainHandItem())
                        && scale.saveWithoutMetadata().getCompound("ProcessScale").getString("Program").equals("SILICON"),"Sample program");
                use(operator,scale.getBlockPos());
                check(operator.getMainHandItem().isEmpty() && scale.signal()==15,"Load the selected kilogram");
            }
            startedScale = tick;
            step = this::weigh;
            weigh();
        }

        void weigh() {
            var inlet = items(SCALE,Direction.WEST);
            var outlet = items(SCALE,Direction.DOWN);
            boolean due = (tick-startedScale)%4==0;
            check(scale.receiveWork(1,Direction.EAST,true) == (due?1:0) && outlet.getStackInSlot(1).isEmpty()
                    && read(inlet.getStackInSlot(0)).equals(mass("silicon",KG-28*G*doses)),"Scale interval, dose "+doses);
            if (!due) return;
            check(scale.receiveWork(1,Direction.EAST,false)==1,"Scale stroke");
            String key = "dose"+(++doses);
            put(key,extract(outlet,1,1));
            expect(key,mass("silicon",28*G));
            check(scale.receiveWork(1,Direction.EAST,false)==0 && inlet.getStackInSlot(2).isEmpty(),"No duplicate dose");
            if (doses < 22) return;
            try (var group = new GameTestPlayers(h)) {
                var operator = group.create();
                operator.setPos(scale.getBlockPos().getCenter().add(-1.5,-.5,0));
                operator.setShiftKeyDown(true);
                var rest = inlet.getStackInSlot(0).copy();
                use(operator,scale.getBlockPos());
                int slot = operator.getInventory().findSlotMatchingItem(rest);
                check(slot>=0 && same(rest,operator.getInventory().getItem(slot)) && inlet.getStackInSlot(0).isEmpty(),"Remove all unspent silicon");
                put("reductant",operator.getInventory().removeItemNoUpdate(slot));
                expect("reductant",mass("silicon",384*G));
            }
            assertBalance("metering");
            System.out.println("CAMPAIGN_SCALE tick="+tick+" packs=441 retained_kg=440 strokes="+doses+" dose_ug=28000000 remainder_ug=384000000");
            step=null;
        }

        void dehydrate() {
            sorter.empty();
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
            plant = new Ports(PROCESS,2);
            plant.insert(0,pop("chalcanthite"));
            plant.run("dehydrate",() -> {
                plant.require(2,mass("copper_sulfate",70_720*G));
                plant.require(3,mass("water",39_780*G));
            },200,32);
        }

        void calcine() {
            plant.insert(0,pop("magnesite"));
            plant.run("calcine",() -> {
                plant.collect(4,"oxide",mass("magnesium_oxide",725_499*G));
                plant.require(5,mass("carbon_dioxide",792*KG));
            },240,32);
        }

        void magnesium() {
            plant.insert(0,pop("oxide"));
            plant.insert(1,pop("reductant"));
            plant.run("magnesium",() -> {
                plant.collect(4,"mg",mass("magnesium",631_943_000L));
                plant.require(6,mass("silicon_dioxide",780*G));
                plant.require(7,mass("silicon",20*G));
                plant.require(8,mass("magnesium_oxide",724_451_057_000L));
            },480,32);
        }

        void titanium() {
            var wrong = stock.get("dose13");
            plant.insert(0,pop("rutile"));
            check(same(plant.in.insertItem(1,wrong.copy(),true),wrong) && same(plant.in.insertItem(1,wrong.copy(),false),wrong)
                    && plant.in.getStackInSlot(1).isEmpty(),"Do not consume a second silicon charge in place of magnesium");
            plant.insert(1,pop("mg"));
            // Exactly two output slots are free. The three real products must all fit before work begins.
            plant.send(512);
            var prior = plant.snapshot();
            step = () -> {
                MineralPlantEntity kiln = TestStackData.getBlockEntity(h,PROCESS);
                check(plant.power.getEnergyStored()==512 && kiln.progress()==0 && prior.equals(plant.snapshot()),
                        "Blocked titanium changed an input, a retained product or the prepaid buffer");
                if (++blocked==2) plant.reload();
                if (blocked<3) return;
                plant.collect(2,"sulfate",mass("copper_sulfate",70_720*G));
                System.out.println("CAMPAIGN_BLOCK tick="+tick+" withheld=3 slots=2 needed=3 stored_FE=512");
                step=null;
                plant.run("titanium",() -> {
                    for (int slot=2; slot<10; ++slot) check(!plant.out.getStackInSlot(slot).isEmpty(),"Full furnace at commit");
                    plant.reload();
                    plant.collect(2,"ti",mass("titanium",622_271_000L));
                    plant.collect(3,"water",mass("water",39_780*G));
                    plant.collect(4,"oxide_return",mass("magnesium_oxide",1_047_943_000L));
                    plant.collect(5,"co2",mass("carbon_dioxide",792*KG));
                    plant.collect(6,"silicate_tail",mass("silicon_dioxide",780*G));
                    plant.collect(7,"si_tail",mass("silicon",20*G));
                    plant.collect(8,"oxide_tail",mass("magnesium_oxide",724_451_057_000L));
                    plant.collect(9,"rutile",mass("rutile",78_030_059_000L));
                    check(read(stock.get("oxide_return")).plus(read(stock.get("oxide_tail")))
                            .equals(mass("magnesium_oxide",725_499*G)),"Both magnesium-oxide returns close");
                    plant.empty();
                    assertBalance("metals");
                    System.out.println("CAMPAIGN_METALS tick="+tick+" extent=13 mg_ug=631943000 ti_ug=622271000 oxide_ug=725499000000 full=8");
                },560,32);
            };
        }

        Ports place(BlockPos pos, PrecisionMachineBlock block, Direction facing, PrecisionStation type) {
            h.setBlock(pos,block.defaultBlockState().setValue(PrecisionMachineBlock.FACING,facing));
            check(type.inspect(world,h.absolutePos(pos),facing)==PrecisionStation.Fault.READY,"Shared structure "+type);
            return new Ports(pos,6);
        }
        void precisionLine() {
            furnace.empty();
            for (var p : BlockPos.betweenClosed(PAD.offset(-1,-1,-1),PAD.offset(1,1,1))) h.setBlock(p, Blocks.AIR);
            for (var p : BlockPos.betweenClosed(PAD.offset(-1,-1,-1),PAD.offset(1,-1,1))) h.setBlock(p,MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            for (int i=0; i<3; ++i) h.setBlock(TOWER.above(i),MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            h.setBlock(PULLER.below(),MaterialBlocks.HIGH_STRENGTH_STRUCTURE_BLOCK.get());
            h.setBlock(FILTER,MaterialBlocks.FILTER_HOUSING.get());
            puller = place(PULLER,PrecisionContent.CRYSTAL_PULLER.get(),Direction.NORTH,PrecisionStation.CRYSTAL);
            aligner = place(ALIGNER,PrecisionContent.CONTACT_ALIGNER.get(),Direction.WEST,PrecisionStation.ALIGNER);
            bench = place(BENCH,OrbitalContent.ORBITAL_WORKBENCH.get(),Direction.EAST,PrecisionStation.ASSEMBLY);
            pad = place(PAD,OrbitalContent.LAUNCH_CONTROLLER.get(),Direction.NORTH,PrecisionStation.LAUNCH);
            controller = TestStackData.getBlockEntity(h,PAD);
        }

        void mask() {
            var glass = read(stock.get("blank0")).partition(120*G);
            var copper = read(stock.get("copper")).partition(40*G);
            var water = stock.get("water").copy();
            aligner.insert(0,pop("blank0"));
            aligner.insert(1,pop("copper"));
            aligner.insert(4,pop("water"));
            aligner.run("mask",() -> {
                var mask = aligner.take(6);
                check(OpticsProcess.maskLedger(mask).equals(glass.portion().plus(copper.portion())),"Prepared mask");
                put("mask",mask);
                originalMask = mask.copy();
                aligner.collect(7,"cathode",copper.remainder());
                aligner.collect(8,"glass_tail",glass.remainder());
                aligner.collect(9,"water",read(water));
                check(same(water,stock.get("water")),"The rinse returns intact");
                aligner.empty();
                assertBalance("mask");
            },100,16,120,24,40,8);
        }

        void crystal(int n) {
            var rinse = read(stock.get("water")).partition(18*G);
            check(same(fixture,stock.get("carrier")),"Reusing the original carrier");
            puller.insert(0,pop("dose"+n));
            puller.insert(1,pop("water"));
            puller.insert(2,pop("carrier"));
            puller.run("crystal",() -> {
                var mounted = puller.take(6);
                var slice = CrystalProcess.requireSubstrate(mounted);
                check(slice.equals(mass("silicon",20*G)) && bulk(mounted).equals(bulk(fixture).plus(slice.elementalComposition())),
                        "A single 20 g wafer on its measured carrier");
                put("mounted",mounted);
                puller.collect(7,"cut"+n,mass("silicon",4*G));
                puller.collect(8,"slurry"+n,mass("silicon",4*G).plus(rinse.portion()));
                puller.collect(9,"water",rinse.remainder());
                puller.empty();
                assertBalance("crystal"+n);
            },160,32,200,32,100,32,80,32);
        }

        void print(int n) {
            var film = read(stock.get("rutile")).partition(79_867);
            var fingers = read(stock.get("cathode")).partition(64_000);
            var salt = n==1 ? read(stock.get("sulfate")).partition(8*G) : null;
            var solvent = n==1 ? read(stock.get("water")).partition(72*G) : null;
            var substrate = CrystalProcess.requireSubstrate(stock.get("mounted"));
            aligner.insert(0,pop("mounted"));
            aligner.insert(1,pop("mask"));
            aligner.insert(2,pop("rutile"));
            aligner.insert(3,pop(n==1 ? "sulfate" : "bath"));
            if (n==1) aligner.insert(4,pop("water"));
            else check(aligner.in.getStackInSlot(4).isEmpty() && same(bath,aligner.in.getStackInSlot(3)),"Closed electrolyte circuit");
            aligner.insert(5,pop("cathode"));
            aligner.run("print",() -> {
                var array = aligner.take(6);
                var coating = OpticsProcess.arrayLedger(array);
                check(OpticsProcess.isArray(array) && coating.equals(substrate.plus(film.portion()).plus(fingers.portion()))
                        && coating.totalMicrograms()==20_143_867L,"Array "+n);
                put("array"+n,array);
                put("carrier",aligner.take(7));
                put("mask",aligner.take(8));
                check(same(fixture,stock.get("carrier")) && same(originalMask,stock.get("mask")),"Recover both tools "+n);
                put("bath",aligner.take(9));
                aligner.collect(10,"rutile",film.remainder());
                aligner.collect(11,"cathode",fingers.remainder());
                if (n==1) {
                    expect("bath",salt.portion().plus(solvent.portion()));
                    bath = stock.get("bath").copy();
                    aligner.collect(12,"sulfate_tail",salt.remainder());
                    aligner.collect(13,"water",solvent.remainder());
                } else check(same(bath,stock.get("bath")),"No new electrolyte or water debit "+n);
                aligner.empty();
                assertBalance("print"+n);
                System.out.println("CAMPAIGN_ARRAY n="+n+" film_tail_ug="+film.remainder().totalMicrograms()
                        +" water_ug="+read(stock.get("water")).totalMicrograms()+" carrier="+digest(stock.get("carrier"))
                        +" mask="+digest(stock.get("mask"))+" bath="+digest(stock.get("bath"))+" array="+digest(array));
            },120,24,40,12,80,32,160,20,40,12);
        }

        void mirror(int n) {
            var silver = read(stock.get("native_silver")).partition(107_868_200L);
            var ti = read(stock.get("ti")).partition(47_867_000L);
            var water = read(stock.get("water")).partition(720*G);
            var frame = one("frame");
            var expected = read(stock.get("blank"+n)).plus(read(frame)).plus(silver.portion()).plus(ti.portion()).plus(water.portion());
            bench.insert(0,pop("blank"+n));
            bench.insert(1,pop("native_silver"));
            bench.insert(2,pop("ti"));
            bench.insert(3,pop("water"));
            bench.insert(4,frame);
            bench.run("mirror",() -> {
                var dish = bench.take(6);
                check(OrbitalFabrication.requireDish(dish).equals(expected) && expected.totalMicrograms()==2_495_875_735_200L,
                        "Mirror assembly "+n);
                put("mirror"+n,dish);
                bench.collect(7,"native_silver",silver.remainder());
                if (n<=N) bench.collect(8,"ti",ti.remainder());
                else check(ti.remainder().equals(MaterialLedger.EMPTY),"All titanium committed to the thirteen mirrors");
                bench.collect(n<=N?9:8,"water",water.remainder());
                bench.empty();
                assertBalance("mirror"+n);
                System.out.println("CAMPAIGN_DISH n="+n+" silver_ug="+silver.remainder().totalMicrograms()
                        +" titanium_ug="+ti.remainder().totalMicrograms()+" water_ug="+water.remainder().totalMicrograms()+" dish="+digest(dish));
            },240,24,160,32,160,20);
        }

        void splitWater() {
            var water = ThermalWaterPackets.requireColdWater(stock.get("water"));
            check(water.totalMicrograms()==30_132*G && water.amountsMicrograms().size()==1,"One residual coolant packet");
            plant.insert(0,pop("water"));
            plant.run("split",() -> {
                plant.collect(2,"hydrogen",mass("hydrogen",3348*G));
                plant.collect(3,"oxygen",mass("oxygen",26784*G));
                check(water.elementalComposition().equals(bulk(stock.get("hydrogen")).plus(bulk(stock.get("oxygen")))),
                        "837 electrolytic units");
                plant.empty();
                assertBalance("split");
            },320,32);
        }

        void integrate(int n) {
            var dish = pop("mirror"+n);
            var array = pop("array"+n);
            var mirror = MaterialStackData.customData(dish).get("Mirror").copy();
            var pattern = MaterialStackData.customData(array).copy();
            var parts = List.of(dish,array,pop("engine"+n),pop("generator"+n),one("gold_wire"),one("copper_wire"));
            var payload = MaterialComposition.ZERO;
            for (int i=0;i<parts.size();++i) {
                payload = payload.plus(bulk(parts.get(i)));
                bench.insert(i,parts.get(i));
            }
            var expected = payload;
            bench.run("integrate",() -> {
                var satellite = bench.take(6);
                check(OrbitalFabrication.requireSatellite(satellite).equals(expected) && expected.totalMicrograms()==22_188_895_879_067L
                        && mirror.equals(MaterialStackData.customData(satellite).get("Mirror"))
                        && pattern.equals(MaterialStackData.customData(satellite).getCompound("Tracker")),"Complete measured payload "+n);
                put("satellite",satellite);
                bench.empty();
                assertBalance("assembly"+n);
            },120,32,200,32,200,32,280,32);
        }

        void launch(int n) {
            check(controller==world.getBlockEntity(h.absolutePos(PAD)) && ledger.count()==n-1
                    && !proof(controller).contains("Flight"),"Same vacant controller, no outstanding payout "+n);
            var payload = pop("satellite");
            expectedPayload = payload.save(new CompoundTag()).copy();
            order=null;
            var hydrogen = read(stock.get("hydrogen")).partition(96*G);
            var oxygen = read(stock.get("oxygen")).partition(768*G);
            pad.insert(0,payload);
            pad.insert(1,pop("hydrogen"));
            pad.insert(2,pop("oxygen"));
            pad.run("launch",() -> {
                var data = proof(controller);
                var physical = ledger.satellite(order);
                check(data.getUUID("Flight").equals(order) && data.getCompound("Receipt").getUUID("Order").equals(order)
                        && ledger.count()==n && ledger.matches(order,physical) && physical.save(new CompoundTag()).equals(expectedPayload)
                        && deployed.putIfAbsent(order,expectedPayload)==null,"Unique ticket and actual payload "+n);
                reloadOrbit();
                pad.reload();
                var held = pad.snapshot();
                step = () -> {
                    check(held.equals(pad.snapshot()) && ledger.count()==n && ledger.matches(order,physical)
                            && controller.comparator()==15 && controller.progress()==0 && pad.power.getEnergyStored()==0,
                            "No duplicate commitment while all receipts wait "+n);
                    var recovered = pad.take(6);
                    var water = ThermalWaterPackets.requireColdWater(recovered);
                    var unit = new MaterialLot(MaterialCatalog.WATER,mass("hydrogen",4*G).plus(mass("oxygen",32*G)));
                    check(water.equals(MaterialLedger.of(unit,864*G)) && water.elementalComposition()
                            .equals(hydrogen.portion().plus(oxygen.portion()).elementalComposition()),"Exact propellant water "+n);
                    put("water"+n,recovered);
                    pad.collect(7,"hydrogen",hydrogen.remainder());
                    pad.reload();
                    check(controller.comparator()==15 && proof(controller).getUUID("Flight").equals(order),"Oxygen still owed "+n);
                    pad.collect(8,"oxygen",oxygen.remainder());
                    check(controller.comparator()==0 && !proof(controller).contains("Flight") && !proof(controller).contains("Receipt"),
                            "Release only after all three returns "+n);
                    pad.empty();
                    ++receipts;
                    assertBalance("launch"+n);
                    check(external==643_300+(n-1)*51_200 && launchFE==25_600*n,"Cumulative external energy "+n);
                    System.out.println("CAMPAIGN_FLIGHT n="+n+" tick="+tick+" order="+order+" payload="+digest(physical)
                            +" water_ug="+water.totalMicrograms()+" hydrogen_ug="+hydrogen.remainder().totalMicrograms()
                            +" oxygen_ug="+oxygen.remainder().totalMicrograms()+" outside_FE="+external);
                    step=null;
                };
            },200,32,200,32,200,32,200,32);
        }

        void reserved(int elapsed) {
            check(deployed.size()==ledger.count() && ledger.swarm().free()==deployed.size()
                    && ledger.delivered(world)==0,"No early deployment or power draw");
            if (elapsed!=1 && elapsed!=400 && elapsed!=800 && elapsed!=801) return;
            if (elapsed==1) order = proof(controller).getUUID("Flight");
            check(!deployed.containsKey(order) && proof(controller).getUUID("Flight").equals(order)
                    && proof(controller).getCompound("Work").getUUID("Order").equals(order)
                    && pad.in.getStackInSlot(0).save(new CompoundTag()).equals(expectedPayload),"Unchanged launch order "+elapsed);
            if (elapsed==800) {
                check(controller.progress()==799 && controller.paid()==25_568 && controller.status()==PrecisionMachineEntity.Status.POWER
                        && pad.power.getEnergyStored()==31,"Stop one FE short");
                ++underpaid;
                System.out.println("CAMPAIGN_HOLD n="+(deployed.size()+1)+" tick="+tick+" order="+order+" paid=25568 buffer=31");
            }
            pad.reload();
            reloadOrbit();
            check(proof(controller).getUUID("Flight").equals(order),"Reload cannot change an issued ticket");
        }

        void reloadOrbit() {
            var previous = ledger;
            int delivered = ledger.delivered(world);
            var prior = ledger.save(new CompoundTag());
            var copy = OrbitalLedger.load(prior.copy());
            check(!copy.quarantined() && copy.save(new CompoundTag()).equals(prior),"Canonical orbital account");
            world.getDataStorage().set(OrbitalLedger.DATA_NAME,copy);
            ledger = OrbitalLedger.get(world);
            check(!previous.canGuide(world) && ledger.canGuide(world) && ledger.delivered(world)==delivered
                    && ledger.save(new CompoundTag()).equals(prior),"World reload cannot refresh a grant or reuse the detached account");
            ++reloads;
        }

        void commission() {
            check(ledger.count()==N && ledger.swarm().free()==N && ledger.delivered(world)==0
                    && h.getBlockState(ANTENNA).isAir() && h.getBlockState(ANTENNA.below()).is(MaterialBlocks.STEEL_STRUCTURE_BLOCK.get()),
                    "One spare corner, twelve paid flights");
            for (var p : List.of(puller,aligner,bench,pad,plant)) p.empty();
            h.setBlock(ANTENNA,OrbitalContent.RECTENNA.get());
            station = TestStackData.getBlockEntity(h,ANTENNA);
            check(OrbitalLedger.openSky(world,station.getBlockPos()) && station.storedEnergy()==0,"Clear sky and empty station");
            ground = stock.get("mirror13").copy();
            bind(false);
            step=this::guide;
        }
        IEnergyStorage outlet() {
            return TestStackData.capability(world,ForgeCapabilities.ENERGY,station.getBlockPos(),Direction.WEST);
        }
        void bind(boolean resume) {
            int index = guided.size()-(resume?1:0);
            var plane = DysonSwarm.Plane.values()[index%3];
            var mirror = pop("mirror13");
            var previous = ledger.save(new CompoundTag());
            try (var group = new GameTestPlayers(h)) {
                var person = group.create();
                person.setPos(station.getBlockPos().getCenter().add(0,1.5,0));
                person.setItemInHand(InteractionHand.MAIN_HAND,mirror);
                check(station.selectPlane(person,plane) && station.mount(mirror,true) && same(ground,mirror)
                        && station.trackingMirror().isEmpty() && previous.equals(ledger.save(new CompoundTag())),"Dry run "+plane);
                check(station.installTracking(person,InteractionHand.MAIN_HAND) && person.getMainHandItem().isEmpty()
                        && station.plane()==plane && same(station.trackingMirror(),ground)
                        && !station.selectPlane(person,plane.next()),"Install original mirror and lock the track");
            }
            var flight = station.saveWithoutMetadata().getCompound(RectennaEntity.DATA_KEY).getUUID("Target");
            check(flight.equals(new ArrayList<>(deployed.keySet()).get(index)) && (resume ? flight.equals(target) : guided.add(flight)),
                    "Only the next available order or the original paused order may bind");
            target=flight;
            activeStep=resume?100:0;
            var view = ledger.swarm();
            check(view.complete()==index && view.pending()==1 && view.free()==N-index-1 && station.guidanceSteps()==activeStep
                    && station.guidancePaid()==paid(activeStep),"One active reservation");
            ++mirrorMoves;
        }
        void unmount() {
            var mirror = station.unmount();
            check(same(ground,mirror) && station.unmount().isEmpty() && station.trackingMirror().isEmpty()
                    && station.guidanceSteps()==-1,"One original tracking mirror");
            put("mirror13",mirror);
        }
        void reloadStation() {
            reloadOrbit();
            var saved = station.saveWithoutMetadata();
            var old = outlet();
            station.load(saved.copy());
            RectennaEntity.serverTick(world,station.getBlockPos(),station.getBlockState(),station);
            check(!station.quarantined() && !old.canExtract() && old.extractEnergy(256,false)==0
                    && station.saveWithoutMetadata().equals(saved) && ledger.delivered(world)==station.receivedThisTick(),
                    "No duplicate grant or movement on same-tick station re-entry");
            ++reloads;
        }
        void account() {
            int received = station.receivedThisTick();
            check(!station.quarantined() && station.sentThisTick()==0 && received>=0 && received<=256
                    && ledger.delivered(world)==received && received<=ledger.capacity(world),"Only one active receiver");
            generated+=received;
            guidance+=station.guidanceThisTick();
            check(generated==station.storedEnergy()+guidance+recycled,"Downlink energy ledger");
        }
        void guide() {
            account();
            int after=station.guidanceSteps();
            check(after==activeStep+1 && station.guidancePaid()==paid(after) && station.guidanceThisTick()==paid(after)-paid(activeStep)
                    && guidance==(guided.size()-1)*4_800+paid(after),"One paid step per server tick for "+target+" at "+activeStep);
            activeStep=after;
            ++guidanceTicks;
            if (after==40 || after==200 || after==240) reloadStation();
            if (!resumed && after==100) {
                unmount();
                step=() -> {
                    account();
                    check(station.guidanceThisTick()==0 && ledger.swarm().equatorSteps()==100 && guidance==paid(100),
                            "Unhooking pauses without a refund or extra charge");
                    bind(true);
                    resumed=true;
                    System.out.println("CAMPAIGN_RESUME order="+target+" tick="+tick+" steps=100 paid="+guidance);
                    step=this::guide;
                };
                return;
            }
            if (after!=240) return;
            int n=guided.size();
            var view=ledger.swarm();
            check(view.pending()==0 && view.complete()==n && view.free()==N-n && view.equator()==(n+2)/3
                    && view.inclined()==(n+1)/3 && view.polar()==n/3 && view.sets()==n/3 && view.layers()==n/N,
                    "The same ground mirror serves three alternating planes");
            System.out.println("CAMPAIGN_GUIDE n="+n+" tick="+tick+" order="+target+" plane="+station.plane().id()
                    +" steps="+after+" guidance_FE="+guidance+" generated_FE="+generated+" stored_FE="+station.storedEnergy()
                    +" ground="+digest(station.trackingMirror()));
            unmount();
            assertBalance("guide"+n);
            if (n<N) {
                bind(false);
                return;
            }
            check(view.stage()==DysonSwarm.Stage.SPHERE && view.dayFE()==1344 && view.nightFE()==896
                    && !station.mount(stock.get("mirror13"),false) && same(ground,stock.get("mirror13")),"One complete layer, no thirteenth flight");
            lastLanding=tick;
            step=this::verifyPower;
        }
        void verifyPower() {
            account();
            int clear = Math.floorMod(world.getDayTime(),24_000L)<12_000L ? 1344 : 896;
            int expected = clear/(world.isThundering()?4:world.isRaining()?2:1);
            check(ledger.capacity(world)==expected && guidance==57_600 && station.guidanceThisTick()==0
                    && station.storedEnergy()==30_000,"Actual next-tick output under current weather and full station");
            if (tick==lastLanding+1) return;
            check(ledger.delivered(world)==0 && station.receivedThisTick()==0,"A full station stops drawing");
            if (++stationFull<3) return;
            var port = outlet();
            check(!port.canReceive() && port.receiveEnergy(1,false)==0 && port.extractEnergy(512,true)==256
                    && port.extractEnergy(128,true)==128 && pad.power.receiveEnergy(128,true)==128
                    && station.storedEnergy()==30_000 && pad.power.getEnergyStored()==0,"Downlink dry run and cap");
            recycled=port.extractEnergy(128,false);
            check(recycled==128 && pad.power.receiveEnergy(recycled,false)==128 && pad.power.getEnergyStored()==128
                    && station.sentThisTick()==128 && generated==station.storedEnergy()+guidance+recycled,"Recover 128 FE for a future launch");
            reloadStation();
            pad.reload();
            check(pad.power.getEnergyStored()==recycled && !proof(controller).contains("Flight")
                    && generated==station.storedEnergy()+guidance+recycled,"Reload retains the paid downlink");
            finish(expected);
        }

        void finish(int capacity) {
            check(queue.isEmpty() && jobs==77 && external==1_206_500 && launchFE==307_200 && guidance==57_600 && recycled==128
                    && receipts==N && underpaid==N && blocked==3 && resumed && doses==22 && mirrorMoves==13 && assemblies==51
                    && guidanceTicks==2880 && generated==87_600 && stationFull==3 && guided.equals(deployed.keySet()),"Campaign totals");
            var rows = ledger.save(new CompoundTag()).getCompound("Guidance").getList("Orders",Tag.TAG_COMPOUND);
            var ordered = new ArrayList<>(deployed.keySet());
            check(rows.size()==N && ledger.swarm().free()==0 && ledger.swarm().pending()==0,"Twelve commissioned spacecraft");
            for (int i=0;i<N;++i) {
                var row=rows.getCompound(i);
                check(row.getInt("Steps")==240 && row.getInt("Paid")==4800 && row.getUUID("Flight").equals(ordered.get(i))
                        && row.getString("Plane").equals(DysonSwarm.Plane.values()[i%3].id()),"Final saved order "+i);
            }
            expect("hydrogen",mass("hydrogen",2196*G));
            expect("oxygen",mass("oxygen",17568*G));
            expect("native_silver",mass("silver",539_341_000L));
            check(read(stock.get("rutile")).totalMicrograms()==78_029_100_596L,"Final film stock");
            var returns = MaterialLedger.EMPTY;
            for (int i=1;i<=N;++i) returns=returns.plus(ThermalWaterPackets.requireColdWater(stock.get("water"+i)));
            check(returns.totalMicrograms()==10_368*G && returns.amountsMicrograms().size()==1,"All twelve actual water packets");
            assertBalance("complete");
            for (var entry : stock.entrySet()) {
                var item=entry.getValue();
                System.out.println("CAMPAIGN_LOT key="+entry.getKey()+" count="+item.getCount()+" ug="+bulk(item).totalMicrograms()
                        +" snbt="+digest(item));
            }
            int remainingFE=station.storedEnergy();
            check(remainingFE==29_872 && remainingFE+guidance+recycled==generated,"Final pre-teardown receiver balance");
            close();
            check(OrbitalLedger.get(world)==original && original.isDirty()==dirty && baseline.equals(original.save(new CompoundTag()))
                    && !ledger.canGuide(world),"Restored original orbital state and dirty flag");
            System.out.println("CAMPAIGN_PASS ticks="+tick+" jobs="+jobs+" balances="+balanceCount+" reloads="+reloads+" lots="+stock.size()
                    +" source_ug="+source.totalMicrograms()+" outside_FE="+external+" launch_FE="+launchFE+" guidance_FE="+guidance
                    +" generated_FE="+generated+" delivered_FE="+recycled+" remaining_FE="+remainingFE+" flights="+deployed.size()
                    +" mirror_moves="+mirrorMoves+" layers=1 capacity="+capacity+" water_ug="+returns.totalMicrograms()+" restored=true");
            h.succeed();
        }
        void close() {
            if (closed) return;
            closed=true;
            try {
                if (station!=null) station.unmount();
                if (h.getBlockState(ANTENNA).is(OrbitalContent.RECTENNA.get())) h.setBlock(ANTENNA,Blocks.AIR);
                if (h.getBlockState(PAD).is(OrbitalContent.LAUNCH_CONTROLLER.get())) h.setBlock(PAD,Blocks.AIR);
            } finally {
                world.getDataStorage().set(OrbitalLedger.DATA_NAME,original);
                running=null;
            }
        }

        void offer(IItemHandler port,int slot,ItemStack item) {
            check(!item.isEmpty() && item.getCount()==1 && port.getStackInSlot(slot).isEmpty()
                    && port.insertItem(slot,item.copy(),true).isEmpty() && port.getStackInSlot(slot).isEmpty()
                    && port.insertItem(slot,item.copy(),false).isEmpty() && same(item,port.getStackInSlot(slot)),
                    "Transfer the actual stack into slot "+slot+" / "+item);
            item.shrink(1);
        }
        ItemStack extract(IItemHandler port,int slot,int count) {
            var expected=port.getStackInSlot(slot).copy();
            check(!expected.isEmpty() && expected.getCount()==count && same(expected,port.extractItem(slot,count,true))
                    && same(expected,port.getStackInSlot(slot)),"Simulated extraction "+slot+" / "+expected);
            var item=port.extractItem(slot,count,false);
            check(same(item,expected) && port.getStackInSlot(slot).isEmpty() && port.extractItem(slot,count,false).isEmpty(),
                    "One physical withdrawal "+slot);
            return item;
        }

        /** One job in flight across the campaign. The real block entities tick and debit their own buffers. */
        final class Ports {
            final BlockPos pos;
            final int first;
            IItemHandler in,out;
            IEnergyStorage power;
            String name;
            int[] schedule;
            int start,duration,total,supplied;
            Runnable done;
            List<ItemStack> before;

            Ports(BlockPos location,int firstOutput) {
                pos=location;
                first=firstOutput;
                connect();
                empty();
            }
            void connect() {
                in=items(pos,Direction.UP);
                out=items(pos,Direction.DOWN);
                power=TestStackData.capability(world,ForgeCapabilities.ENERGY,h.absolutePos(pos),Direction.EAST);
                check(in!=null && out!=null && power!=null && power.canReceive(),"Active capabilities on "+pos);
            }
            void insert(int slot,ItemStack stack) { offer(in,slot,stack); }
            ItemStack take(int slot) { return extract(out,slot,1); }
            void require(int slot,MaterialLedger expected) {
                var actual=out.getStackInSlot(slot);
                check(actual.getCount()==1 && read(actual).equals(expected),"Unexpected output on "+pos+" slot="+slot+" / "+actual);
            }
            void collect(int slot,String key,MaterialLedger expected) {
                require(slot,expected);
                put(key,take(slot));
                expect(key,expected);
            }
            void empty() {
                check(name==null && power.getEnergyStored()==0,"No unused FE on "+pos);
                for (var port : List.of(in,out)) for (int i=0;i<port.getSlots();++i)
                    check(port.getStackInSlot(i).isEmpty(),"Unclaimed stock on "+pos+" slot="+i);
            }
            List<ItemStack> capture() {
                var all=new ArrayList<ItemStack>();
                for (int i=0;i<out.getSlots();++i) all.add((i<first?in:out).getStackInSlot(i).copy());
                return all;
            }
            CompoundTag snapshot() {
                var tag=new CompoundTag();
                var all=capture();
                for (int i=0;i<all.size();++i) if (!all.get(i).isEmpty()) tag.put("s"+i,all.get(i).save(new CompoundTag()));
                return tag;
            }
            void reload() {
                var oldItems=in;
                var oldOut=out;
                var oldPower=power;
                int stored=power.getEnergyStored();
                var entity=world.getBlockEntity(h.absolutePos(pos));
                var prior=entity.saveWithoutMetadata();
                entity.load(prior.copy());
                if (entity instanceof MineralPlantEntity kiln) {
                    MineralPlantEntity.tick(world,kiln.getBlockPos(),kiln.getBlockState(),kiln);
                } else if (entity instanceof PrecisionMachineEntity machine) {
                    machine.processTick();
                    check(!machine.quarantined() && oldItems.getSlotLimit(0)==0,"Precision port generation");
                } else throw new IllegalStateException("Unsupported reload");
                for (int slot=first;slot<oldOut.getSlots();slot++) check(oldOut.extractItem(slot,1,false).isEmpty(),"Stale output "+slot);
                check(!oldPower.canReceive() && oldPower.receiveEnergy(32,false)==0 && oldItems.getStackInSlot(0).isEmpty()
                        && entity.saveWithoutMetadata().equals(prior),"Reload cannot work or pay twice at "+pos);
                connect();
                check(power.getEnergyStored()==stored,"Prepaid energy survives reload");
                ++reloads;
            }
            void send(int amount) {
                int prior=power.getEnergyStored();
                check(amount>0 && power.receiveEnergy(amount,true)==amount && power.getEnergyStored()==prior
                        && power.receiveEnergy(amount,false)==amount && power.getEnergyStored()==prior+amount,"Meter "+amount+" FE on "+pos);
                external+=amount;
                if (this==pad) launchFE+=amount;
            }
            void run(String label,Runnable callback,int... phases) {
                check(step==null && name==null && phases.length>0 && phases.length%2==0,"Single active job "+label);
                name=label;
                done=callback;
                schedule=phases;
                start=tick;
                duration=total=0;
                for (int i=0;i<phases.length;i+=2) {
                    duration+=phases[i];
                    total+=phases[i]*phases[i+1];
                }
                before=capture();
                supplied=power.getEnergyStored();
                check(supplied==(label.equals("titanium")?512:0),"No unaccounted reserve on "+pos);
                step=this::observe;
                pay();
            }
            void pay() {
                int cap=total-(this==pad && tick-start<duration?1:0);
                if (supplied==cap) return;
                int amount=Math.min(512,cap-supplied);
                send(amount);
                supplied+=amount;
            }
            void observe() {
                int elapsed=tick-start;
                int progress=elapsed-(this==pad && elapsed>=duration?1:0);
                var entity=world.getBlockEntity(h.absolutePos(pos));
                boolean extra=entity instanceof PrecisionMachineEntity || entity instanceof SiliconFurnaceBlockEntity;
                boolean commit=progress==duration+(extra?1:0);
                int measured=entity instanceof PrecisionMachineEntity machine?machine.progress()
                        :entity instanceof MineralPlantEntity kiln?kiln.progress()
                        :entity instanceof JawCrusherBlockEntity mill?mill.progress()
                        :entity instanceof SiliconFurnaceBlockEntity smelter?smelter.progress():-1;
                int charge=0, remaining=Math.min(progress,duration);
                for (int i=0;i<schedule.length;i+=2) {
                    int count=Math.min(schedule[i],remaining);
                    charge+=count*schedule[i+1];
                    remaining-=count;
                }
                check(measured==(commit?0:progress) && supplied>=charge && power.getEnergyStored()==supplied-charge,
                        name+" progress="+measured+" expected="+progress+" supplied="+supplied+" charge="+charge+" stored="+power.getEnergyStored());
                if (entity instanceof PrecisionMachineEntity machine) {
                    check(commit?machine.comparator()==15 && machine.status()==PrecisionMachineEntity.Status.COLLECT
                            :machine.locked() && machine.paid()==charge && machine.duration()==duration,"Physical precision plan "+name);
                    if (!commit) {
                        int local=Math.min(progress,duration-1), phase=0;
                        while (local>=schedule[phase]) { local-=schedule[phase]; phase+=2; }
                        var current=machine.step();
                        check(current.id().equals(STAGES.get(name).get(phase/2)) && current.ticks()==schedule[phase]
                                && current.fePerTick()==schedule[phase+1],"Incorrect precision stage on "+pos);
                    }
                }
                if (!commit) {
                    for (int i=0;i<before.size();++i) {
                        var actual=(i<first?in:out).getStackInSlot(i);
                        check(ItemStack.matches(before.get(i),actual),"Changed input or output before commitment "+name+" slot="+i);
                    }
                    if (this==pad) reserved(elapsed);
                    if ((this==plant || this==aligner || this==puller || this==bench) && elapsed==duration/2) reload();
                    pay();
                    return;
                }
                for (int i=0;i<first;++i) check(in.getStackInSlot(i).isEmpty(),"Unconsumed "+name+" slot="+i);
                check(supplied==total && power.getEnergyStored()==0 && !out.getStackInSlot(first).isEmpty(),"Fully paid "+name);
                ++jobs;
                System.out.println("CAMPAIGN_JOB n="+jobs+" name="+name+" start="+start+" end="+tick+" duration="+duration
                        +" stages="+schedule.length/2+" paid="+charge+" remaining="+power.getEnergyStored());
                name=null;
                before=null;
                step=null;
                var callback=done;
                done=null;
                callback.run();
            }
        }
    }
}
