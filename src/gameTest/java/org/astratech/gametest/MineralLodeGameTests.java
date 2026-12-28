package org.astratech.gametest;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraftforge.common.world.ForgeBiomeModifiers;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.geology.ores.*;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.*;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MineralLodeGameTests {
    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath("astratech", name); }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger combined(List<ItemStack> products) {
        return products.stream().map(MineralLodeGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
    }
    private static ItemStack packet(String key, long mass) { return ImpurityMaterials.create(MineralDeposits.amount(key, mass)); }
    private static MineralDeposits.Deposit ore(String key) {
        return MineralDeposits.deposits().stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow();
    }

    @GameTest(template = "empty")
    public static void loadedDepositsKeepGradeThroughMiningCrushingAndSeparation(GameTestHelper h) {
        var world = h.getLevel();
        var access = world.registryAccess();
        var rocks = MineralDeposits.deposits();
        h.assertTrue(rocks.size() >= 96, "Missing lodes");
        int count = 0;
        for (var rock : rocks) {
            var key = id("lode/" + rock.key());
            var configured = access.registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(key).orElseThrow();
            var placed = access.registryOrThrow(Registries.PLACED_FEATURE).getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, key));
            var modifier = (ForgeBiomeModifiers.AddFeaturesBiomeModifier) access.registryOrThrow(ForgeRegistries.Keys.BIOME_MODIFIERS)
                    .getOptional(key).orElseThrow();
            h.assertTrue(modifier.features().contains(placed) && modifier.step() == GenerationStep.Decoration.UNDERGROUND_ORES
                    && modifier.biomes().size() > 0 && placed.value().feature().value() == configured
                    && modifier.biomes().stream().allMatch(b -> b.value().getGenerationSettings().hasFeature(placed.value())), "Unlinked " + key);
            var state = BuiltInRegistries.BLOCK.get(id(rock.block())).defaultBlockState();
            var pick = new ItemStack(Items.STONE_PICKAXE);
            var drop = Block.getDrops(state, world, h.absolutePos(new BlockPos(2, 2, 2)), null, null, pick);
            h.assertTrue(pick.isCorrectToolForDrops(state) && drop.size() == 1 && ItemStack.matches(rock.stack(), drop.get(0)), "Drop " + key);
            var raw = drop.get(0);
            var crusher = MineralProcessingContent.findRecipe(raw).orElseThrow();
            var shattered = crusher.products().get(0);
            h.assertTrue(crusher.products().size() == 1 && MineralProcesses.sort(raw) == null
                    && MineralProcesses.react(shattered, ItemStack.EMPTY) == null, "Missing stage " + key);
            var plan = MineralProcesses.sort(shattered);
            h.assertTrue(plan != null && plan.products().size() == 2, "No separation " + key);
            var concentrate = read(plan.products().get(0));
            var planProducts = plan.products();
            var tails = read(planProducts.get(planProducts.size() - 1)).amountsMicrograms().keySet().iterator().next();
            h.assertTrue(tails.identity().equals(MineralDeposits.TAILINGS) && tails.constituents().amountsMicrograms().size() == 2
                    && concentrate.plus(tails.constituents()).equals(rock.minerals())
                    && read(raw).elementalComposition().equals(combined(plan.products()).elementalComposition()), "Lost tailings " + key);
            var corrupted = shattered.copy();
            TestStackData.setCustomName(corrupted, Component.literal("test"));
            h.assertTrue(MineralProcesses.sort(corrupted) == null, "Accepted altered batch " + key);
            count++;
        }
        System.out.println("LODE_DROP_PASS deposits=" + count);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void richOreKeepsItsExactRatioAndRefusesAlteredGangue(GameTestHelper h) {
        var rock = ore("malachite");
        var target = MineralDeposits.amount(rock.material(), 119_880_000_000L);
        var gangue = MineralDeposits.amount(rock.gangue(), 720_000_000_000L);
        var children = target.plus(gangue);
        var lot = MaterialLot.mixture(rock.crushed(), children);
        var rich = ImpurityMaterials.create(MaterialLedger.of(lot, children.totalMicrograms()));
        var plan = MineralProcesses.sort(rich);
        h.assertTrue(plan != null && plan.products().size() == 2, "Three tenths of a malachite deposit must be sortable");
        var recovered = read(plan.products().get(0));
        var planProducts = plan.products();
        var tail = read(planProducts.get(planProducts.size() - 1)).amountsMicrograms().keySet().iterator().next();
        h.assertTrue(recovered.equals(MineralDeposits.amount("malachite", 107_892_000_000L))
                && recovered.plus(tail.constituents()).equals(children), "Rich feed lost ore or gangue");
        var altered = children.plus(MineralDeposits.amount(rock.gangue(), 100_000_000L));
        var invalid = MaterialLedger.of(MaterialLot.mixture(rock.crushed(), altered), altered.totalMicrograms());
        h.assertTrue(MineralProcesses.sort(ImpurityMaterials.create(invalid)) == null, "Accepted an incorrect gangue ratio");
        System.out.println("MINERAL_RICH_PASS units=3 parts=10 recovered_ug=" + recovered.totalMicrograms());
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void configuredLodesRequireTheirRealHostsAndProduceMineableBlocks(GameTestHelper h) {
        var world = h.getLevel();
        var corner = h.absolutePos(new BlockPos(2, 0, 2));
        int count = 0;
        for (var rock : MineralDeposits.deposits()) {
            var configured = world.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .getOptional(id("lode/" + rock.key())).orElseThrow();
            int y = Math.min(rock.maxY(), Math.max(rock.minY(), 82));
            var origin = new BlockPos((corner.getX() & ~15) + 8, y, (corner.getZ() & ~15) + 8);
            var host = switch (rock.environment()) {
                case "placer" -> Blocks.GRAVEL;
                case "mafic", "banded" -> Blocks.DEEPSLATE;
                case "granite", "laterite" -> Blocks.GRANITE;
                case "fumarole" -> Blocks.BASALT;
                case "carbonate" -> Blocks.CALCITE;
                default -> Blocks.STONE;
            };
            var old = world.getBlockState(origin);
            int envelopeTop = h.absolutePos(new BlockPos(0, 24, 0)).getY();
            h.assertTrue(origin.getY() > envelopeTop + 5 && old.isAir(), "Elevated placement fixture not clear " + origin);
            try {
                world.setBlock(origin, Blocks.BEDROCK.defaultBlockState(), 2);
                h.assertTrue(!configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), origin), "Replaced bedrock");
                world.setBlock(origin, host.defaultBlockState(), 2);
                h.assertTrue(configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), origin)
                        && world.getBlockState(origin).is(BuiltInRegistries.BLOCK.get(id(rock.block()))), "Failed placement " + rock.key());
                h.assertTrue(!configured.place(world, world.getChunkSource().getGenerator(), RandomSource.create(12), origin), "Regenerated into ore");
                count++;
            } finally { world.setBlock(origin, old, 2); }
        }
        System.out.println("LODE_FEATURE_PASS placed=" + count);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void reactionProductsRequireReactantsAndAccountForEveryElement(GameTestHelper h) {
        int count = 0;
        for (var reaction : MineralProcesses.reactions()) {
            String reagent = reaction.reagent();
            var feed = packet(reaction.feed(), reaction.inputs().get(reaction.feed()) * 7);
            var extra = reagent.isEmpty() ? ItemStack.EMPTY : packet(reagent, reaction.inputs().get(reagent) * 3);
            int selected = MineralProcesses.options(feed).indexOf(reaction);
            h.assertTrue(selected >= 0, "Unlisted process route " + reaction.feed());
            if (!reagent.isEmpty()) h.assertTrue(MineralProcesses.react(feed, ItemStack.EMPTY, selected) == null, "Missing reagent " + reaction.feed());
            h.assertTrue(MineralProcesses.react(feed, new ItemStack(Items.DIRT), selected) == null, "Converted dirt");
            var plan = MineralProcesses.react(feed, extra, selected);
            h.assertTrue(plan != null && plan.ticks() == reaction.ticks(), "Unreachable charge " + reaction.feed());
            var expectedId = selected == 0 ? id("mineral/" + reaction.feed())
                    : id("mineral/" + reaction.feed() + "/" + reaction.method() + "/" + reaction.outputs().keySet().iterator().next());
            h.assertTrue(plan.definition().id().equals(expectedId), "Unstable process identity " + reaction.feed());
            var original = extra.isEmpty() ? read(feed) : read(feed).plus(read(extra));
            var result = combined(plan.products());
            h.assertTrue(result.elementalComposition().equals(original.elementalComposition()), "Lost mass " + reaction.feed());
            if (!reagent.isEmpty()) h.assertTrue(result.amountsMicrograms().getOrDefault(MaterialLot.fixed(MineralDeposits.phase(reaction.feed())), 0L)
                    == reaction.inputs().get(reaction.feed()) * 4, "Incorrect reagent-limited carryover " + reaction.feed());
            for (var product : plan.products()) h.assertTrue(ItemStack.matches(product,
                    ItemStack.of(product.save(new net.minecraft.nbt.CompoundTag()))), "Failed product codec " + reaction.feed());
            count++;
        }
        long sylviteDose = MineralProcesses.reactions().stream().filter(route -> route.feed().equals("sylvite"))
                .mapToLong(route -> route.inputs().get(route.feed())).max().orElseThrow();
        var sylvite = packet("sylvite", sylviteDose * 7);
        var routes = MineralProcesses.options(sylvite);
        h.assertTrue(routes.size() == 2, "Sylvite needs distinct sulfate and sodium-distillation routes");
        var sulfateRoute = routes.stream().filter(route -> route.method().equals("sulfate")).findFirst().orElseThrow();
        var sodiumRoute = routes.stream().filter(route -> route.method().equals("sodium_distillation")).findFirst().orElseThrow();
        int sulfateMode = routes.indexOf(sulfateRoute), sodiumMode = routes.indexOf(sodiumRoute);
        var sulfatePlan = MineralProcesses.react(sylvite,
                packet("sulfuric_acid", sulfateRoute.inputs().get("sulfuric_acid") * 3), sulfateMode);
        var sodium = packet("sodium", sodiumRoute.inputs().get("sodium") * 3);
        var sodiumPlan = MineralProcesses.react(sylvite, sodium, sodiumMode);
        h.assertTrue(sulfatePlan != null && sodiumPlan != null
                && !sulfatePlan.definition().id().equals(sodiumPlan.definition().id())
                && combined(sulfatePlan.products()).elementalComposition().equals(read(sylvite)
                    .plus(read(packet("sulfuric_acid", sulfateRoute.inputs().get("sulfuric_acid") * 3))).elementalComposition())
                && combined(sodiumPlan.products()).elementalComposition().equals(read(sylvite).plus(read(sodium)).elementalComposition()),
                "Selectable sylvite routes must be separately identified and conserve all material");
        var charcoal = new ItemStack(Items.CHARCOAL);
        var copper = MineralProcesses.react(packet("copper_oxide", 160_000_000L), charcoal);
        h.assertTrue(read(copper.products().get(0)).equals(MineralDeposits.amount("copper", 128_000_000L))
                && copper.products().size() == 4 && read(copper.products().get(1)).totalMicrograms() == 56_000_000L,
                "Copper reduction must recover copper, gas, charcoal ash and surplus carbon");
        System.out.println("MINERAL_REACTIONS_PASS count=" + count);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void springDistillateSupportsSulfideRoastingAndKeepsResidualWater(GameTestHelper h) {
        var water = org.astratech.content.waterpurification.NaturalWaterProfiles.sampleVariant(1, 1000)
                .planDistillation(org.astratech.content.waterpurification.NaturalWaterProfiles.PRODUCT_MAPPING).pureWater();
        var cell = MineralProcesses.react(ImpurityMaterials.create(water), ItemStack.EMPTY);
        h.assertTrue(cell != null && cell.products().size() == 3
                && combined(cell.products()).elementalComposition().equals(water.elementalComposition()), "Spring distillate not conserved");
        var oxygen = cell.products().get(1);
        var mineral = ore("sphalerite");
        var broken = MineralProcessingContent.findRecipe(mineral.stack()).orElseThrow().products().get(0);
        var concentrate = MineralProcesses.sort(broken).products().get(0);
        var roast = MineralProcesses.react(concentrate, oxygen);
        h.assertTrue(roast != null && roast.products().size() == 3 && combined(roast.products()).elementalComposition()
                .equals(read(concentrate).plus(read(oxygen)).elementalComposition()), "Roast gas, zinc oxide or leftover feed missing");
        var metal = MineralProcesses.react(roast.products().get(0), new ItemStack(Items.CHARCOAL));
        h.assertTrue(metal != null && read(metal.products().get(0)).amountsMicrograms().containsKey(
                MaterialLot.fixed(MaterialDefinitions.pureElement("zinc"))), "Missing zinc condensate");
        System.out.println("MINERAL_ZINC_PASS oxygen_ug=" + read(oxygen).totalMicrograms() + " zinc_ug="
                + read(metal.products().get(0)).totalMicrograms());
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void polluciteRetainsSodiumAndAllSixLeachProducts(GameTestHelper h) {
        var rock = ore("pollucite");
        var crushed = MineralProcessingContent.findRecipe(rock.stack()).orElseThrow().products().get(0);
        var sorted = MineralProcesses.sort(crushed);
        var concentrate = sorted.products().get(0);
        var route = MineralProcesses.options(concentrate).get(0);
        var acid = packet("hydrogen_chloride", route.inputs().get("hydrogen_chloride") * 80);
        var plan = MineralProcesses.react(concentrate, acid);
        h.assertTrue(plan != null && route.outputs().keySet().equals(Set.of("caesium_chloride", "sodium_chloride",
                "rubidium_chloride", "aluminium_chloride", "silicon_dioxide", "water")), "Incomplete pollucite leach");
        h.assertTrue(read(rock.stack()).elementalComposition().elements().get("sodium") > 0
                && read(rock.stack()).elementalComposition().equals(combined(sorted.products()).elementalComposition())
                && read(concentrate).plus(read(acid)).elementalComposition().equals(combined(plan.products()).elementalComposition()),
                "Pollucite sodium, reagent, water or tailings were lost");
        long before = read(concentrate).elementalComposition().elements().get("rubidium");
        long recovered = combined(plan.products()).elementalComposition().elements().get("rubidium");
        h.assertTrue(before == recovered && plan.products().size() <= 8, "Pollucite output exceeds the actual furnace slots");
        System.out.println("POLLUCITE_LEACH_PASS products=6 sodium=true rubidium_ug=" + recovered);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void extractedPhasesCanBeProcessedUsingMineralProducts(GameTestHelper h) {
        var supply = new HashMap<String, ItemStack>();
        for (var rock : MineralDeposits.deposits()) {
            var broken = MineralProcessingContent.findRecipe(rock.stack()).orElseThrow().products().get(0);
            var output = MineralProcesses.sort(broken).products().get(0);
            supply.put(rock.material(), output);
            if (MineralDeposits.phase(rock.material()).kind() == MaterialKind.COMPOUND) {
                h.assertTrue(MineralProcesses.reactions().stream().anyMatch(r -> r.feed().equals(rock.material())),
                        "Unprocessed compound " + rock.key());
            }
        }
        supply.put("calcium_carbonate", new ItemStack(Items.CALCITE));
        supply.put("silicon", StandardMaterials.kilogram(MaterialDefinitions.pureElement("silicon")));
        var todo = new ArrayList<>(MineralProcesses.reactions());
        int last;
        do {
            last = todo.size();
            var it = todo.iterator();
            while (it.hasNext()) {
                var r = it.next();
                var feed = supply.get(r.feed());
                var extra = r.reagent().isEmpty() ? ItemStack.EMPTY : supply.get(r.reagent());
                if (feed == null || extra == null) continue;
                int selected = MineralProcesses.options(feed).indexOf(r);
                h.assertTrue(selected >= 0, "Route disappeared from its feed options " + r.feed());
                var plan = MineralProcesses.react(feed, extra, selected);
                if (plan == null) continue;
                var before = extra.isEmpty() ? read(feed) : read(feed).plus(read(extra));
                h.assertTrue(combined(plan.products()).elementalComposition().equals(before.elementalComposition()), "Unbalanced " + r.feed());
                int index = 0;
                for (String key : r.outputs().keySet()) {
                    var product = plan.products().get(index++);
                    h.assertTrue(read(product).amountsMicrograms().containsKey(MaterialLot.fixed(MineralDeposits.phase(key))), "Missing " + key);
                    supply.merge(key, product, (a, b) -> read(a).totalMicrograms() >= read(b).totalMicrograms() ? a : b);
                }
                it.remove();
            }
        } while (todo.size() < last);
        h.assertTrue(todo.isEmpty(), "Inaccessible reactions " + todo.stream().map(MineralProcesses.Reaction::feed).toList());
        for (var key : List.of("titanium", "zirconium", "tungsten", "lithium_carbonate", "hydrogen_fluoride", "beryllium",
                "potassium_sulfate", "phosphoric_acid", "neodymium", "boron", "sulfuric_acid")) {
            h.assertTrue(supply.containsKey(key), "No industrial source " + key);
        }
        System.out.println("MINERAL_SUPPLY_PASS phases=" + supply.size() + " reactions=" + MineralProcesses.reactions().size());
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void optionalFeedsRequireExactRegisteredItemAndComponents(GameTestHelper h) {
        var items = MineralImports.items();
        var crusher = JawCrusherModuleGameTests.buildCrusher(h, new BlockPos(3, 2, 6), Direction.SOUTH);
        for (var item : items) {
            var feed = new ItemStack(item);
            var example = MineralProcessingContent.findRecipe(feed).orElseThrow();
            var bad = feed.copy();
            TestStackData.setCustomName(bad, Component.literal("Quartz"));
            h.assertTrue(MineralProcessingContent.findRecipe(bad).isEmpty() && !crusher.acceptsInput(bad), "Stateful external stack");
            h.assertTrue(crusher.automationInventory().insertItem(0, feed.copy(), false).isEmpty(), "External ore did not enter crusher");
            crusher.applyExternalWorkBudget(48);
            crusher.applyExternalWorkBudget(1);
            List<ItemStack> actual = new ArrayList<>();
            for (int slot = 1; slot < crusher.automationInventory().getSlots(); slot++) {
                var result = crusher.automationInventory().extractItem(slot, 64, false);
                if (!result.isEmpty()) actual.add(result);
            }
            h.assertTrue(crusher.automationInventory().getStackInSlot(0).isEmpty() && !actual.isEmpty()
                    && combined(actual).equals(combined(example.products()))
                    && read(feed).elementalComposition().equals(combined(actual).elementalComposition()), "Bad external yield " + item);
            var first = read(actual.get(0)).amountsMicrograms().keySet().iterator().next().identity();
            var rock = MineralDeposits.deposits().stream().filter(d -> d.crushed().equals(first)).findFirst();
            if (rock.isPresent()) {
                var sorted = MineralProcesses.sort(actual.get(0));
                h.assertTrue(sorted != null && combined(sorted.products()).elementalComposition().equals(read(feed).elementalComposition()),
                        "External ore cannot be separated " + item);
            }
            System.out.println("MINERAL_FEED " + BuiltInRegistries.ITEM.getKey(item) + " ug=" + read(feed).totalMicrograms()
                    + " product=" + first.materialId());
        }
        h.assertTrue(MineralProcessingContent.findRecipe(new ItemStack(Items.BEDROCK)).isEmpty(), "Unknown material accepted");
        System.out.println("MINERAL_IMPORTS_PASS loaded=" + items.size());
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 550)
    public static void commonTagsAcceptNewNamespacesAndRejectConflictingPhases(GameTestHelper h) {
        var a = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("tag_test_a:ore")));
        var b = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("tag_test_b:ore")));
        var first = MineralProcessingContent.findRecipe(a).orElseThrow();
        var second = MineralProcessingContent.findRecipe(b).orElseThrow();
        h.assertTrue(combined(first.products()).equals(combined(second.products()))
                && read(a).elementalComposition().equals(ore("malachite").minerals().elementalComposition()),
                "Common mineral tags must preserve identical assays across unknown mod namespaces");
        var conflict = BuiltInRegistries.ITEM.get(ResourceLocation.parse("tag_test_a:conflict"));
        h.assertTrue(MineralImports.ambiguousItems().contains(conflict)
                && MineralProcessingContent.findRecipe(new ItemStack(conflict)).isEmpty(), "Conflicting mineral tags must be refused");
        var untagged = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("tag_test_a:untagged_malachite")));
        h.assertTrue(MineralProcessingContent.findRecipe(untagged).isEmpty(), "Item names must not create tag membership");
        var powder = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("tag_test_a:iron_powder")));
        h.assertTrue(read(powder).equals(read(new ItemStack(Items.IRON_INGOT))), "Common metal powder must reuse the existing ingot ledger");
        var rich = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("tag_test_a:rich")));
        var crushed = MineralProcessingContent.findRecipe(rich).orElseThrow().products().get(0);
        h.assertTrue(MineralProcesses.sort(crushed) != null && read(rich).totalMicrograms() == 839_880_000_000L,
                "Common rich ore must retain its three-tenths source batch");
        System.out.println("COMMON_MINERAL_TAGS_PASS namespaces=2 conflicting=true untagged=false iron_ug=" + read(powder).totalMicrograms());
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 550)
    public static void malachiteSurvivesReloadAndPaidSeparationAndCalcination(GameTestHelper h) {
        var benchPos = new BlockPos(3, 2, 2);
        var furnacePos = new BlockPos(3, 2, 6);
        h.setBlock(benchPos, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        h.setBlock(benchPos.east(), MineralProcessingContent.FINE_CHUTE.get());
        h.setBlock(benchPos.west(), MineralProcessingContent.COARSE_CHUTE.get());
        h.setBlock(benchPos.above(), MineralProcessingContent.SIZING_SCREEN.get());
        h.setBlock(benchPos.north(), Blocks.IRON_BLOCK);
        for (BlockPos pos : BlockPos.betweenClosed(furnacePos.offset(-1, 0, -2), furnacePos.offset(1, 2, 0))) {
            h.setBlock(pos, ModContent.KILN_BRICKS.get());
        }
        h.setBlock(furnacePos, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        h.setBlock(furnacePos.north().above(), Blocks.AIR);
        h.setBlock(furnacePos.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        var bench = (MineralPlantEntity) org.astratech.gametest.TestStackData.getBlockEntity(h, benchPos);
        var furnace = (MineralPlantEntity) org.astratech.gametest.TestStackData.getBlockEntity(h, furnacePos);
        h.assertTrue(bench.inspect().formed() && furnace.inspect().formed(), "Assembly mismatch");
        var raw = ore("malachite").stack();
        var broken = MineralProcessingContent.findRecipe(raw).orElseThrow().products().get(0);
        h.assertTrue(bench.items().insertItem(0, broken, true).isEmpty() && bench.items().getStackInSlot(0).isEmpty()
                && bench.items().insertItem(0, broken, false).isEmpty() && !furnace.items().insertItem(0, raw, false).isEmpty(), "Invalid input handling");
        h.assertTrue(bench.power().receiveEnergy(2000, true) == 2000 && bench.power().getEnergyStored() == 0
                && bench.power().receiveEnergy(2000, false) == 2000, "Simulation spent FE");
        h.runAfterDelay(30, () -> {
            int paid = bench.progress();
            var access = h.getLevel().registryAccess();
            var state = bench.saveWithoutMetadata();
            bench.loadCustomOnly(state, access);
            h.assertTrue(paid > 0 && bench.progress() == paid && bench.power().getEnergyStored() == 2000 - 16 * paid
                    && !bench.selectNextProcess() && bench.progress() == paid && bench.selectedProcess() == 0,
                    "Lost paid progress or changed the process during an active batch");
        });
        h.runAfterDelay(135, () -> {
            var product = bench.items().extractItem(1, 1, false);
            var tails = bench.items().extractItem(2, 1, false);
            h.assertTrue(!product.isEmpty() && !tails.isEmpty() && bench.power().getEnergyStored() == 80
                    && read(product).totalMicrograms() == 359_640_000_000L, "Bad 90% malachite recovery");
            h.assertTrue(furnace.items().insertItem(0, product, false).isEmpty(), "Could not feed oxide precursor");
            furnace.power().receiveEnergy(2000, false);
        });
        for (int i = 0; i < 3; i++) h.runAfterDelay(140 + i * 8, () -> furnace.power().receiveEnergy(2000, false));
        h.runAfterDelay(355, () -> {
            h.assertTrue(furnace.power().getEnergyStored() == 1600 && furnace.items().getStackInSlot(0).isEmpty(), "Wrong calcination cost");
            var result = List.of(furnace.items().extractItem(2, 1, false), furnace.items().extractItem(3, 1, false), furnace.items().extractItem(4, 1, false));
            h.assertTrue(read(result.get(0)).equals(MineralDeposits.amount("copper_oxide", 259_200_000_000L))
                    && read(result.get(1)).equals(MineralDeposits.amount("carbon_dioxide", 71_280_000_000L))
                    && read(result.get(2)).equals(MineralDeposits.amount("water", 29_160_000_000L)), "Calcination gas or water lost");
            System.out.println("MINERAL_MACHINE_PASS malachite_ug=359640000000 oxide_ug=259200000000 CO2_ug=71280000000 water_ug=29160000000 FE=8320");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 170)
    public static void separatorBlocksAtomicallyAndRetiresBothCapabilities(GameTestHelper h) {
        var pos = new BlockPos(3, 2, 3);
        var level = h.getLevel();
        var absolute = h.absolutePos(pos);
        h.setBlock(pos, MaterialBlocks.RESIDUE_SORTING_BENCH.get().defaultBlockState().setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        h.setBlock(pos.east(), MineralProcessingContent.FINE_CHUTE.get());
        h.setBlock(pos.west(), MineralProcessingContent.COARSE_CHUTE.get());
        h.setBlock(pos.above(), MineralProcessingContent.SIZING_SCREEN.get());
        h.setBlock(pos.north(), Blocks.IRON_BLOCK);
        var plant = (MineralPlantEntity) org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
        var oldPower = plant.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ENERGY, Direction.SOUTH)
                .orElseThrow(() -> new IllegalStateException("Missing separator energy capability"));
        var oldItems = plant.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER, Direction.DOWN)
                .orElseThrow(() -> new IllegalStateException("Missing separator item capability"));
        var input = MineralProcessingContent.findRecipe(ore("magnetite").stack()).orElseThrow().products().get(0);
        var expected = MineralProcesses.sort(input).products();
        var slots = new net.minecraftforge.items.ItemStackHandler(9);
        var filler = new ItemStack(Items.COBBLESTONE);
        filler.setCount(filler.getMaxStackSize());
        for (int i = 1; i <= 8; i++) slots.setStackInSlot(i, filler.copy());
        var saved = plant.saveWithoutMetadata();
        saved.put("Inventory", slots.serializeNBT());
        plant.loadCustomOnly(saved, level.registryAccess());
        h.assertTrue(!oldPower.canReceive() && oldPower.receiveEnergy(100, false) == 0
                && oldItems.getStackInSlot(1).isEmpty() && oldItems.extractItem(1, 64, false).isEmpty()
                && ItemStack.matches(input, oldItems.insertItem(0, input.copy(), false)), "Retire old handles before resuming the sorter");
        var power = plant.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ENERGY, Direction.SOUTH)
                .orElseThrow(() -> new IllegalStateException("Missing renewed separator energy capability"));
        var items = plant.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER, Direction.DOWN)
                .orElseThrow(() -> new IllegalStateException("Missing renewed separator item capability"));
        for (int i = 1; i <= 8; i++) h.assertTrue(ItemStack.matches(filler, items.getStackInSlot(i)), "Unfilled slot " + i);
        System.out.println("MINERAL_FULL_SLOT count=" + filler.getCount());
        h.assertTrue(items.insertItem(0, input.copy(), false).isEmpty() && items.extractItem(0, 1, false).isEmpty()
                && power.receiveEnergy(2600, false) == 2000 && power.receiveEnergy(1, false) == 0, "Escaped input or receive limit");
        h.runAfterDelay(5, () -> {
            h.assertTrue(plant.progress() == 0 && power.getEnergyStored() == 2000, "Full outputs charged");
            h.assertTrue(ItemStack.matches(filler, items.extractItem(1, filler.getCount(), false)), "First slot not cleared");
        });
        h.runAfterDelay(10, () -> {
            h.assertTrue(plant.progress() == 0 && power.getEnergyStored() == 2000 && ItemStack.matches(input, items.getStackInSlot(0)),
                    "Ignored tailings capacity");
            h.assertTrue(ItemStack.matches(filler, items.extractItem(2, filler.getCount(), false)), "Second slot not cleared");
            // The block already used this server tick to preflight the blocked inventory.
            for (int i = 0; i < 3; i++) MineralPlantEntity.tick(level, absolute, plant.getBlockState(), plant);
            h.assertTrue(plant.progress() == 0 && power.getEnergyStored() == 2000, "Retried a blocked tick");
        });
        h.runAfterDelay(11, () -> {
            h.assertTrue(plant.progress() == 1 && power.getEnergyStored() == 1984,
                    "First paid tick missing, progress=" + plant.progress() + " FE=" + power.getEnergyStored() + " formed=" + plant.inspect().formed());
            for (int i = 0; i < 3; i++) MineralPlantEntity.tick(level, absolute, plant.getBlockState(), plant);
            h.assertTrue(plant.progress() == 1 && power.getEnergyStored() == 1984, "Repeated work on same tick");
        });
        h.runAfterDelay(118, () -> {
            h.assertTrue(items.getStackInSlot(0).isEmpty() && power.getEnergyStored() == 400 && ItemStack.matches(expected.get(0), items.getStackInSlot(1))
                    && ItemStack.matches(expected.get(expected.size() - 1), items.getStackInSlot(2)), "Output batch or power changed");
            h.setBlock(pos, Blocks.AIR);
            var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(absolute).inflate(.6)).stream().map(e -> e.getItem()).toList();
            for (var product : expected) h.assertTrue(drops.stream().filter(s -> ItemStack.matches(product, s)).count() == 1, "Dropped twice");
            h.assertTrue(!power.canReceive() && power.receiveEnergy(25, false) == 0 && items.extractItem(1, 1, false).isEmpty()
                    && ItemStack.matches(input, items.insertItem(0, input.copy(), false)), "Retired controller still active");
            System.out.println("MINERAL_BLOCKED_PASS slots=8 magnetite_FE=1600 stale=false");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 650)
    public static void selectedFurnaceRouteKeepsPaidWorkThroughReloadAndRequiresItsOwnReagent(GameTestHelper h) {
        var pos = new BlockPos(3, 2, 4);
        for (BlockPos part : BlockPos.betweenClosed(pos.offset(-1, 0, -2), pos.offset(1, 2, 0))) {
            h.setBlock(part, ModContent.KILN_BRICKS.get());
        }
        h.setBlock(pos, MaterialBlocks.MALACHITE_CALCINER_CONTROLLER.get().defaultBlockState()
                .setValue(MineralPlantBlock.FACING, Direction.SOUTH));
        h.setBlock(pos.north().above(), Blocks.AIR);
        h.setBlock(pos.north().above(2), ChemistryContent.LIME_KILN_GAS_HOOD.get());
        var furnace = (MineralPlantEntity) org.astratech.gametest.TestStackData.getBlockEntity(h, pos);
        var route = MineralProcesses.reactions().stream().filter(r -> r.feed().equals("sylvite")
                && r.method().equals("sodium_distillation")).findFirst().orElseThrow();
        var feed = packet("sylvite", route.inputs().get("sylvite") * 7);
        var reagent = packet("sodium", route.inputs().get("sodium") * 3);
        h.assertTrue(furnace.inspect().formed() && furnace.items().insertItem(0, feed, false).isEmpty()
                && furnace.selectNextProcess() && furnace.selectedProcess() == 1,
                "The idle furnace must select the alternate sylvite route");
        h.assertTrue(!furnace.items().insertItem(1, packet("sulfuric_acid", 980_000_000L), true).isEmpty()
                && furnace.items().getStackInSlot(1).isEmpty()
                && furnace.items().insertItem(1, reagent, false).isEmpty(),
                "Only the selected route's actual reagent may enter; simulation leaves slots unchanged");
        var expected = MineralProcesses.react(feed, reagent, 1);
        h.assertTrue(expected != null, "The selected route needs a complete conserved batch");
        for (int i = 0; i < 10; i++) h.runAfterDelay(i + 1, () -> furnace.power().receiveEnergy(2000, false));
        h.runAfterDelay(30, () -> {
            int paid = furnace.progress();
            int energy = furnace.power().getEnergyStored();
            var state = furnace.saveWithoutMetadata();
            h.assertTrue(paid > 0 && energy == 20_000 - paid * 32 && !furnace.selectNextProcess(),
                    "An active route may not change or lose paid work");
            furnace.loadCustomOnly(state, h.getLevel().registryAccess());
            h.assertTrue(furnace.progress() == paid && furnace.selectedProcess() == 1
                    && furnace.power().getEnergyStored() == energy && !furnace.selectNextProcess(),
                    "Reload must restore the selected route, energy and exact paid reservation");
        });
        h.runAfterDelay(610, () -> {
            List<ItemStack> actual = new ArrayList<>();
            for (int slot = 2; slot < furnace.items().getSlots(); slot++) {
                var product = furnace.items().extractItem(slot, 1, false);
                if (!product.isEmpty()) actual.add(product);
            }
            h.assertTrue(furnace.progress() == 0 && furnace.items().getStackInSlot(0).isEmpty()
                    && furnace.items().getStackInSlot(1).isEmpty()
                    && furnace.power().getEnergyStored() == 20_000 - route.ticks() * 32
                    && actual.size() == expected.products().size()
                    && combined(actual).equals(combined(expected.products())),
                    "The selected route must commit once and return all feed, reagent and product tails");
            h.succeed();
        });
    }
}
