package org.astratech.content.orbital;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import org.astratech.AstraTech;
import org.astratech.content.geology.ores.MineralPlantEntity;
import org.astratech.content.kiln.KilnStructure;
import org.astratech.content.mineralprocessing.JawCrusherStructure;
import org.astratech.content.precision.PrecisionMachineEntity;
import org.astratech.content.precision.PrecisionStation;
import org.astratech.content.primitive.PrimitiveStartConfig;
import org.astratech.content.primitive.PrimitiveStartContent;
import org.astratech.content.silicon.SiliconFurnaceStructure;
import org.astratech.content.steampower.CompoundSteamStructure;
import org.astratech.content.steampower.SteamEngineBlockEntity;
import org.astratech.content.tinbronze.MetallurgicalRetortStructure;
import org.astratech.gametest.GameTestPlayers;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Assemble the published K-guide cells, then ask the real controllers to accept, reject and resume. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class TechnologyBlueprintGameTests {
    private static final String TREE = "/assets/astratech/technology/nodes.json";
    private static final String BATCH = "astratech_technology_blueprints";
    private static final Set<String> HEARTHS = Set.of("pottery_hearth", "clay_bloomery");
    private static final Set<String> EXPECTED = Set.of("pottery_hearth", "clay_bloomery", "reduction_kiln",
            "jaw_crusher", "residue_sorting_bench", "mineral_furnace", "mineral_furnace_bend", "metallurgical_retort",
            "silicon_furnace", "crystal_puller", "contact_aligner", "orbital_workbench", "launch_controller",
            "rectenna", "wafer_line", "satellite_line", "steam_stack", "compound_steam");

    private TechnologyBlueprintGameTests() { }
    private record Catalogue(List<Plan> structures, List<Entry> nodes) { }
    private record Entry(String id, List<String> structures) { }
    private record Plan(String id, List<List<String>> layers, Map<String, String> mapping) { }

    /** Assets live in the mod resource root. Server datapack lookup would search data/ instead. */
    private static Map<String, Plan> read(GameTestHelper h) {
        var stream = AstraTech.class.getResourceAsStream(TREE);
        if (stream == null) throw new AssertionError("Missing generated guide " + TREE);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            var book = new Gson().fromJson(reader, Catalogue.class);
            var plans = new LinkedHashMap<String, Plan>();
            for (Plan plan : book.structures()) {
                h.assertTrue(plans.putIfAbsent(plan.id(), plan) == null, "Repeated blueprint " + plan.id());
            }
            h.assertTrue(plans.keySet().equals(EXPECTED), "Review the guide's blueprint coverage " + plans.keySet());
            var linked = new java.util.HashSet<String>();
            for (Entry entry : book.nodes()) if (entry.structures() != null) {
                h.assertTrue(plans.keySet().containsAll(entry.structures()), "Broken blueprint link in " + entry.id());
                linked.addAll(entry.structures());
            }
            h.assertTrue(linked.equals(plans.keySet()), "Blueprint must be linked from a technology node");
            return plans;
        } catch (IOException error) {
            throw new AssertionError("Could not read " + TREE, error);
        }
    }

    private static <T extends Comparable<T>> BlockState apply(BlockState state, Property<T> property, String value, Rotation turn) {
        if (property == null) throw new AssertionError("Unknown block property on " + state);
        T parsed = property.getValue(value).orElseThrow(() -> new AssertionError("Invalid " + property + "=" + value));
        if (parsed instanceof Direction facing) parsed = property.getValue(turn.rotate(facing).getName()).orElseThrow();
        return state.setValue(property, parsed);
    }

    private static BlockState decode(String encoded, Rotation turn) {
        String[] parts = encoded.split("\\[", 2);
        var id = ResourceLocation.tryParse(parts[0]);
        if (id == null) throw new AssertionError("Invalid block " + encoded);
        var block = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow(() -> new AssertionError("Unknown block " + id));
        var state = block.defaultBlockState();
        if (parts.length == 2) {
            if (!parts[1].endsWith("]")) throw new AssertionError("Invalid block properties " + encoded);
            for (String field : parts[1].substring(0, parts[1].length() - 1).split(",")) {
                var pair = field.split("=", 2);
                state = apply(state, block.getStateDefinition().getProperty(pair[0]), pair[1], turn);
            }
        }
        return state;
    }

    /** Each diagram is read bottom to top, rear row to front, in controller-local coordinates. */
    private static final class Build implements AutoCloseable {
        final GameTestHelper h;
        final ServerLevel level;
        final String id;
        final Direction front;
        final Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        final Map<BlockPos, Character> symbols = new LinkedHashMap<>();

        Build(GameTestHelper h, Plan plan, Rotation turn, BlockPos center) {
            this.h = h;
            level = h.getLevel();
            id = plan.id();
            front = turn.rotate(Direction.NORTH);
            var legend = new LinkedHashMap<Character, BlockState>();
            plan.mapping().forEach((key, value) -> {
                h.assertTrue(key.length() == 1 && key.charAt(0) != ' ', "Bad legend key in " + id);
                legend.put(key.charAt(0), decode(value, turn));
            });
            int height = plan.layers().size();
            int depth = plan.layers().get(0).size(), width = plan.layers().get(0).get(0).length();
            h.assertTrue(height <= (id.equals("compound_steam") ? 6 : 4) && depth <= 5 && width <= 5, "Diagram outside test pad " + id);
            for (int y = 0; y < height; y++) {
                List<String> rows = plan.layers().get(y);
                h.assertTrue(rows.size() == depth, "Inconsistent layer depth in " + id);
                for (int row = 0; row < depth; row++) {
                    String line = rows.get(row);
                    h.assertTrue(line.length() == width, "Inconsistent row width in " + id);
                    for (int x = 0; x < width; x++) {
                        char mark = line.charAt(x);
                        if (mark == ' ') continue;
                        h.assertTrue(legend.containsKey(mark), "Unmapped symbol '" + mark + "' in " + id);
                        BlockPos pos = center.above(y).relative(front.getClockWise(), x - width / 2)
                                .relative(front.getOpposite(), depth / 2 - row);
                        symbols.put(pos, mark);
                        before.put(pos, level.getBlockState(pos));
                    }
                }
            }
            h.assertTrue(legend.keySet().equals(Set.copyOf(symbols.values())), "Unused legend in " + id);
            symbols.forEach((pos, mark) -> level.setBlock(pos, legend.get(mark), Block.UPDATE_CLIENTS));
        }
        @Override public void close() { before.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_CLIENTS)); }
        BlockPos one(char mark) {
            var cells = symbols.entrySet().stream().filter(e -> e.getValue() == mark).toList();
            h.assertTrue(cells.size() == 1, "Expected one " + mark + " in " + id);
            return cells.get(0).getKey();
        }
        void controller(BlockPos pos, String name) {
            var state = level.getBlockState(pos);
            h.assertTrue(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("astratech:" + name),
                    "Wrong controller for " + id + " at " + pos);
            var facing = name.equals("mechanical_generator") ? BlockStateProperties.FACING : BlockStateProperties.HORIZONTAL_FACING;
            if (!HEARTHS.contains(id)) h.assertTrue(state.getValue(facing) == front,
                    "Wrong controller orientation in " + id + " at " + pos);
        }
        void check(BlockPos pos, boolean expected) {
            boolean valid = switch (id) {
                case "steam_stack" -> ((SteamEngineBlockEntity) level.getBlockEntity(pos)).exhaustHood();
                case "compound_steam" -> CompoundSteamStructure.inspect(level, pos, front) == CompoundSteamStructure.Condition.READY;
                case "jaw_crusher" -> JawCrusherStructure.inspect(level, pos, front).formed();
                case "reduction_kiln" -> KilnStructure.inspect(level, pos, front).formed();
                case "metallurgical_retort" -> MetallurgicalRetortStructure.inspect(level, pos, front).formed();
                case "silicon_furnace" -> SiliconFurnaceStructure.inspect(level, pos, front).formed();
                case "residue_sorting_bench", "mineral_furnace", "mineral_furnace_bend" ->
                        ((MineralPlantEntity) level.getBlockEntity(pos)).inspect().formed();
                case "rectenna" -> {
                    var receiver = (RectennaEntity) level.getBlockEntity(pos);
                    var message = (TranslatableContents) receiver.diagnosis().getContents();
                    yield Set.of("message.astratech.rectenna.ready", "message.astratech.rectenna.empty")
                            .contains(message.getKey());
                }
                default -> {
                    var machine = (PrecisionMachineEntity) level.getBlockEntity(pos);
                    yield machine.station().inspect(level, pos, front) == PrecisionStation.Fault.READY;
                }
            };
            h.assertTrue(valid == expected, id + " " + front + " at " + pos + (expected ? " failed to form" : " ignored a fault"));
        }
        void fault(BlockPos pos, BlockPos cell, BlockState replacement) {
            var previous = level.getBlockState(cell);
            h.assertTrue(symbols.containsKey(cell) && !previous.equals(replacement), "Missing explicit cell " + id + " " + cell);
            level.setBlock(cell, replacement, Block.UPDATE_CLIENTS);
            check(pos, false);
            level.setBlock(cell, previous, Block.UPDATE_CLIENTS);
            check(pos, true);
        }
        void validateStation(char symbol, String name, boolean output) {
            BlockPos pos = one(symbol);
            controller(pos, name);
            check(pos, true);
            if (output) {
                var hopper = level.getBlockState(pos.relative(front));
                h.assertTrue(hopper.is(Blocks.HOPPER) && hopper.getValue(HopperBlock.FACING) == front
                        && hopper.getValue(HopperBlock.ENABLED) && level.getBlockState(pos.relative(front, 2)).is(Blocks.BARREL),
                        "Hopper must take output into the barrel at " + id + " " + symbol + " " + front);
            }
            switch (id) {
                case "jaw_crusher" -> {
                    fault(pos, pos.below(), Blocks.AIR.defaultBlockState());
                    var left = one('L');
                    fault(pos, left, level.getBlockState(left).setValue(BlockStateProperties.HORIZONTAL_FACING, front));
                    fault(pos, pos.relative(front.getOpposite(), 2), Blocks.GLASS.defaultBlockState());
                }
                case "residue_sorting_bench" -> fault(pos, pos.above(), Blocks.AIR.defaultBlockState());
                case "reduction_kiln", "metallurgical_retort", "silicon_furnace", "mineral_furnace", "mineral_furnace_bend" -> {
                    var core = pos.relative(front.getOpposite());
                    if (id.startsWith("mineral_furnace")) core = core.above();
                    fault(pos, core, Blocks.GLASS.defaultBlockState());
                    if (id.equals("reduction_kiln")) fault(pos, core.above(), Blocks.GLASS.defaultBlockState());
                    else fault(pos, one('H'), Blocks.AIR.defaultBlockState());
                }
                default -> {
                    fault(pos, pos.below(), Blocks.AIR.defaultBlockState());
                    fault(pos, pos.above(), Blocks.GLASS.defaultBlockState());
                }
            }
        }
        void validateSteam(boolean compound) {
            BlockPos engine = one('0');
            controller(engine, "low_pressure_steam_engine");
            controller(one('G'), "mechanical_generator");
            h.assertTrue(one('G').equals(engine.relative(front)), "Generator must face away from the output shaft");
            check(engine, true);
            var entity = (SteamEngineBlockEntity) level.getBlockEntity(engine);
            h.assertTrue(!entity.compoundEnabled() && entity.exhaustHood(), "Blueprint must not engage the valve by itself");
            fault(engine, engine.above(), Blocks.GLASS.defaultBlockState());
            fault(engine, engine.above().relative(front), Blocks.AIR.defaultBlockState());
            fault(engine, one('H'), Blocks.AIR.defaultBlockState());
            fault(engine, one('H').above(), Blocks.GLASS.defaultBlockState());
            if (!compound) {
                h.assertTrue(entity.compoundCondition() != CompoundSteamStructure.Condition.READY,
                        "A single ring should only allow single-cylinder operation");
                return;
            }
            var hopper = level.getBlockState(one('P'));
            h.assertTrue(one('P').equals(engine.below()) && hopper.is(Blocks.HOPPER)
                            && hopper.getValue(HopperBlock.FACING) == front.getOpposite()
                            && hopper.getValue(HopperBlock.ENABLED) && one('C').equals(engine.below().relative(front.getOpposite()))
                            && level.getBlockState(one('C')).is(Blocks.CHEST), "Exhaust must be routed into the rear chest");
            fault(engine, engine.above(2), Blocks.GLASS.defaultBlockState());
            for (Direction d : Direction.Plane.HORIZONTAL) {
                fault(engine, engine.above(2).relative(d), Blocks.AIR.defaultBlockState());
            }
            for (Direction side : List.of(front.getClockWise(), front.getCounterClockWise())) {
                fault(engine, engine.relative(side).below(), Blocks.AIR.defaultBlockState());
                fault(engine, engine.relative(side), Blocks.AIR.defaultBlockState());
                fault(engine, engine.relative(side, 2), Blocks.AIR.defaultBlockState());
                fault(engine, engine.relative(side, 2).above(), Blocks.GLASS.defaultBlockState());
            }
        }
        void validate() {
            switch (id) {
                case "steam_stack" -> validateSteam(false);
                case "compound_steam" -> validateSteam(true);
                case "wafer_line" -> {
                    validateStation('C', "crystal_puller", true);
                    validateStation('0', "contact_aligner", true);
                    h.assertTrue(one('C').relative(front.getClockWise()).equals(one('0')), "No lateral carrier handoff");
                }
                case "satellite_line" -> {
                    validateStation('D', "orbital_workbench", true);
                    validateStation('M', "orbital_workbench", false);
                    validateStation('0', "launch_controller", true);
                    h.assertTrue(one('D').relative(front.getClockWise()).equals(one('M'))
                            && one('M').relative(front.getClockWise()).equals(one('0'))
                            && level.isEmptyBlock(one('M').relative(front)), "No equipment handoff or front FE connection");
                }
                case "jaw_crusher" -> validateStation('0', "hand_jaw_crusher", false);
                case "mineral_furnace", "mineral_furnace_bend" -> validateStation('0', "malachite_calciner_controller", false);
                case "silicon_furnace" -> validateStation('0', "silicon_reduction_furnace", false);
                default -> validateStation('0', id, false);
            }
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void publishedBlueprintsFormAndRecoverAfterDamageAtEveryHeading(GameTestHelper h) {
        BlockPos center = h.absolutePos(new BlockPos(3, 1, 3));
        for (var plan : read(h).values()) if (!HEARTHS.contains(plan.id())) {
            for (var turn : Rotation.values()) {
                // The optional exhaust hopper occupies the bottom row of the six-layer drawing.
                BlockPos floor = plan.id().equals("compound_steam") ? center.below() : center;
                try (Build build = new Build(h, plan, turn, floor)) { build.validate(); }
            }
        }
        h.succeed();
    }

    // Primitive blocks have no separate public structure inspection. Exercise the actual heat admission instead.
    private static void use(Build b, Player player, ItemStack held, boolean paid) {
        var pos = b.one('0');
        player.setPos(pos.getCenter().add(0, 0, -1.5));
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        int count = held.getCount();
        var hit = new BlockHitResult(pos.getCenter(), Direction.NORTH, pos, false);
        var result = b.level.getBlockState(pos).use(b.level, player, InteractionHand.MAIN_HAND, hit);
        b.h.assertTrue(result.consumesAction() == PrimitiveStartConfig.enabled()
                        && held.getCount() == count - (paid ? 1 : 0), "Incorrect intake on " + b.id + " with " + held);
    }

    private static void heat(GameTestHelper h, Build pottery, Build bloomery, boolean accepted) {
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            use(pottery, player, new ItemStack(Items.OAK_LOG), accepted);
            use(bloomery, player, new ItemStack(Items.CHARCOAL), accepted);
        }
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 270)
    public static void publishedHearthsReallyGateFuelOnFireAndVentOrRejectDisabledIntake(GameTestHelper h) {
        var plans = read(h);
        var level = h.getLevel();
        var pottery = new Build(h, plans.get("pottery_hearth"), Rotation.NONE, h.absolutePos(new BlockPos(2, 1, 3)));
        var bloomery = new Build(h, plans.get("clay_bloomery"), Rotation.NONE, h.absolutePos(new BlockPos(4, 1, 3)));
        var both = List.of(pottery, bloomery);
        for (var machine : both) {
            var pos = machine.one('0');
            machine.controller(pos, machine.id);
            h.assertTrue(machine.one('F').equals(pos.below()) && machine.one('.').equals(pos.above())
                    && level.getBlockState(pos.below()).is(Blocks.CAMPFIRE)
                    && level.getBlockState(pos.below()).getValue(CampfireBlock.LIT)
                    && level.isEmptyBlock(pos.above()), "Missing lit campfire or clear work surface in " + machine.id);
            level.setBlock(pos.above(2), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS); // Rain shelter
        }
        boolean enabled = PrimitiveStartConfig.enabled();
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            use(pottery, player, new ItemStack(Items.MUD), enabled);
            use(bloomery, player, new ItemStack(Items.IRON_INGOT), enabled);
        }
        if (!enabled) {
            h.assertTrue(level.getBlockEntity(pottery.one('0')).saveWithoutMetadata().getString("Hearth").equals("EMPTY")
                    && level.getBlockEntity(bloomery.one('0')).saveWithoutMetadata().getString("Stage").equals("EMPTY"),
                    "The disabled opening must leave the machines empty");
            h.succeed();
            return;
        }
        h.runAtTickTime(3, () -> {
            try (var players = new GameTestPlayers(h)) {
                var player = players.create();
                use(pottery, player, ItemStack.EMPTY, false);
                use(bloomery, player, new ItemStack(PrimitiveStartContent.CLAY_RETORT.get()), true);
            }
        });
        h.runAtTickTime(213, () -> {
            h.assertTrue(level.getBlockEntity(pottery.one('0')).saveWithoutMetadata().getString("Hearth").equals("DRY_POT")
                    && level.getBlockEntity(bloomery.one('0')).saveWithoutMetadata().getString("Stage").equals("PACKED"),
                    "Both displayed hearths must have real unpaid charges");
            for (var b : both) level.setBlock(b.one('.'), Blocks.GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
            heat(h, pottery, bloomery, false);
        });
        h.runAtTickTime(215, () -> {
            for (var b : both) {
                level.setBlock(b.one('.'), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                var fire = b.one('F');
                level.setBlock(fire, level.getBlockState(fire).setValue(CampfireBlock.LIT, false), Block.UPDATE_CLIENTS);
            }
            heat(h, pottery, bloomery, false);
        });
        h.runAtTickTime(217, () -> {
            for (var b : both) {
                var fire = b.one('F');
                level.setBlock(fire, level.getBlockState(fire).setValue(CampfireBlock.LIT, true), Block.UPDATE_CLIENTS);
            }
            heat(h, pottery, bloomery, true);
            h.assertTrue(level.getBlockEntity(pottery.one('0')).saveWithoutMetadata().getString("Hearth").equals("FIRE_POT")
                    && level.getBlockEntity(bloomery.one('0')).saveWithoutMetadata().getString("Stage").equals("CARBURIZE"),
                    "The repaired builds must start firing and carburizing");
            h.succeed();
        });
    }
}
