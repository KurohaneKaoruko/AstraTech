package org.astratech.gametest;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraftforge.common.world.ForgeBiomeModifiers;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.astratech.content.geology.EvaporiteLensConfiguration;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.geology.GeologyOreSourceBatch;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class HaliteEvaporiteGameTests {
    private static final long SEED = 0x48414C495445L;
    private static final ResourceLocation SOURCE_ID = id("halite_evaporite_lens");
    private static final List<ResourceKey<Biome>> ARID_BIOMES = List.of(
            Biomes.DESERT, Biomes.BADLANDS, Biomes.ERODED_BADLANDS, Biomes.WOODED_BADLANDS);

    private HaliteEvaporiteGameTests() {
    }

    @GameTest(template = "empty")
    public static void haliteRegistriesTagsAndBiomeModifierAreConnected(GameTestHelper helper) {
        GeologyOreSourceBatch.WorldgenSource source = GeologyMaterials.haliteOreSourceBatch().worldgenSource().orElseThrow();
        ConfiguredFeature<?, ?> configured = configured(helper);
        EvaporiteLensConfiguration config = configuration(helper);
        var registries = helper.getLevel().registryAccess();
        var placedHolder = registries.registryOrThrow(Registries.PLACED_FEATURE)
                .getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, SOURCE_ID));
        var placed = placedHolder.value();
        helper.assertTrue(source.configuredFeatureId().equals(SOURCE_ID) && source.placedFeatureId().equals(SOURCE_ID)
                        && configured.feature() == GeologyContent.EVAPORITE_LENS_FEATURE.get()
                        && placed.feature().value() == configured,
                "The loaded placed/configured registries must use the dedicated evaporite implementation");
        helper.assertTrue(config.oreState().is(GeologyContent.HALITE_ORE.get())
                        && config.hostTag().equals(source.hostTagId()) && config.contactTag().equals(source.contactTagId())
                        && source.minimumY() == 16 && source.maximumY() == 48 && source.rarityDenominator() == 16,
                "Loaded halite configuration and source metadata must keep the reviewed game calibration");
        helper.assertTrue(config.radiusX() == 5 && config.radiusZ() == 4 && config.layers() == 3
                        && config.thickness() == 2 && config.layerGap() == 2 && config.drift() == 1 && config.cover() == 2,
                "The loaded source must retain three finite, buried and separately spaced lenses");

        List<Block> sedimentaryContacts = List.of(Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.TERRACOTTA,
                Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA,
                Blocks.BROWN_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA);
        helper.assertTrue(Blocks.STONE.defaultBlockState().is(config.hostTagKey())
                        && !Blocks.STONE.defaultBlockState().is(config.contactTagKey()),
                "Stone can host a lens but cannot supply the required sedimentary stratum by itself");
        for (Block block : sedimentaryContacts) {
            helper.assertTrue(block.defaultBlockState().is(config.hostTagKey())
                            && block.defaultBlockState().is(config.contactTagKey()),
                    "Explicit vanilla sedimentary host/contact must be present in both loaded tags: "
                            + BuiltInRegistries.BLOCK.getKey(block));
        }
        helper.assertTrue(!Blocks.GRANITE.defaultBlockState().is(config.hostTagKey())
                        && !Blocks.BEDROCK.defaultBlockState().is(config.hostTagKey()),
                "Unreviewed igneous rock and bedrock must not enter the halite host whitelist");

        var biomeRegistry = registries.registryOrThrow(Registries.BIOME);
        TagKey<Biome> biomeTag = TagKey.create(Registries.BIOME, source.biomeTagId());
        var modifier = registries.registryOrThrow(ForgeRegistries.Keys.BIOME_MODIFIERS).getOptional(SOURCE_ID).orElseThrow();
        helper.assertTrue(modifier instanceof ForgeBiomeModifiers.AddFeaturesBiomeModifier,
                "The actual loaded Forge registry must contain the halite add-features biome modifier");
        var addFeatures = (ForgeBiomeModifiers.AddFeaturesBiomeModifier) modifier;
        helper.assertTrue(addFeatures.features().contains(placedHolder)
                        && addFeatures.step() == GenerationStep.Decoration.UNDERGROUND_ORES,
                "The loaded biome modifier must connect this placed feature at underground_ores");
        for (ResourceKey<Biome> biomeKey : ARID_BIOMES) {
            Holder<Biome> biome = biomeRegistry.getHolderOrThrow(biomeKey);
            helper.assertTrue(biome.is(biomeTag) && addFeatures.biomes().contains(biome),
                    "Every explicit arid biome must be present in the loaded tag and modifier: " + biomeKey.location());
            var features = biome.value().getGenerationSettings().features();
            int step = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
            helper.assertTrue(features.size() > step && features.get(step).contains(placedHolder),
                    "Biome modification must actually install the feature into generation settings: " + biomeKey.location());
        }
        helper.assertTrue(biomeRegistry.getTag(biomeTag).orElseThrow().size() == ARID_BIOMES.size()
                        && !biomeRegistry.getHolderOrThrow(Biomes.PLAINS).is(biomeTag)
                        && !biomeRegistry.getHolderOrThrow(Biomes.PLAINS).value().getGenerationSettings().hasFeature(placed),
                "The loaded halite biome connection must be limited to its explicit desert/badlands whitelist");

        Map<String, JsonObject> modifiers = new HashMap<>();
        for (PlacementModifier placement : placed.placement()) {
            JsonObject json = PlacementModifier.CODEC.encodeStart(JsonOps.INSTANCE, placement).result().orElseThrow().getAsJsonObject();
            modifiers.put(json.get("type").getAsString(), json);
        }
        helper.assertTrue(modifiers.size() == 4 && modifiers.containsKey("minecraft:in_square")
                        && modifiers.containsKey("minecraft:biome")
                        && modifiers.get("minecraft:rarity_filter").get("chance").getAsInt() == source.rarityDenominator(),
                "Actual decoded placement modifiers must retain rarity, in-square sampling and the biome filter");
        JsonObject height = modifiers.get("minecraft:height_range").getAsJsonObject("height");
        helper.assertTrue(height.get("type").getAsString().equals("minecraft:trapezoid")
                        && height.getAsJsonObject("min_inclusive").get("absolute").getAsInt() == source.minimumY()
                        && height.getAsJsonObject("max_inclusive").get("absolute").getAsInt() == source.maximumY(),
                "Actual decoded height placement must match the source's absolute origin-Y calibration");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void evaporiteCodecBoundsGeometryAndRejectsUnsafeStates(GameTestHelper helper) {
        JsonObject valid = EvaporiteLensConfiguration.CODEC.encodeStart(JsonOps.INSTANCE, configuration(helper))
                .result().orElseThrow().getAsJsonObject();
        Map<String, int[]> ranges = Map.of(
                "radius_x", new int[] {2, 6}, "radius_z", new int[] {2, 6}, "layers", new int[] {2, 4},
                "thickness", new int[] {1, 2}, "layer_gap", new int[] {1, 3}, "drift", new int[] {0, 1},
                "cover", new int[] {1, 3});
        for (var entry : ranges.entrySet()) {
            for (int boundary : entry.getValue()) {
                JsonObject atBoundary = valid.deepCopy();
                atBoundary.addProperty(entry.getKey(), boundary);
                helper.assertTrue(!codecRejects(atBoundary), "Codec must accept the declared boundary of " + entry.getKey());
            }
            for (int outside : new int[] {entry.getValue()[0] - 1, entry.getValue()[1] + 1}) {
                JsonObject malformed = valid.deepCopy();
                malformed.addProperty(entry.getKey(), outside);
                helper.assertTrue(codecRejects(malformed), "Codec must reject " + entry.getKey() + "=" + outside);
            }
        }
        for (String unsafe : List.of("minecraft:air", "minecraft:water", "minecraft:lava", "minecraft:chest",
                "minecraft:bedrock", "minecraft:torch")) {
            JsonObject malformed = valid.deepCopy();
            JsonObject state = new JsonObject();
            state.addProperty("Name", unsafe);
            malformed.add("ore_state", state);
            helper.assertTrue(codecRejects(malformed), "Codec must reject unsafe replacement states: " + unsafe);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void realLensesKeepHostInterbedsRepeatAndRejectUnburiedOrProtectedCells(GameTestHelper helper) {
        ConfiguredFeature<?, ?> feature = configured(helper);
        EvaporiteLensConfiguration config = configuration(helper);
        // One elevated, restored fixture avoids all neighboring 7x5x7 tests and their clearing envelopes.
        try (StoneFixture fixture = new StoneFixture(helper, config)) {
            fixture.fill(Blocks.STONE.defaultBlockState(), true);
            helper.assertTrue(place(feature, fixture.level, fixture.origin), "A buried stone body with sedimentary contact must generate");
            Set<BlockPos> first = fixture.oreOffsets();
            assertSeparatedHorizontalLenses(helper, fixture, first, config);
            assertGeneratedDrop(helper, fixture, first.iterator().next());

            fixture.fill(Blocks.STONE.defaultBlockState(), true);
            helper.assertTrue(place(feature, fixture.level, fixture.origin) && fixture.oreOffsets().equals(first),
                    "The same real feature, seed, origin and host body must reproduce exactly the same ore positions");

            fixture.fill(Blocks.STONE.defaultBlockState(), false);
            assertRejectedWithoutWrites(helper, feature, fixture, "Stone without a related sedimentary contact");
            fixture.level.setBlock(fixture.origin.below(), Blocks.TERRACOTTA.defaultBlockState(), 2);
            assertRejectedWithoutWrites(helper, feature, fixture, "One isolated contact cell instead of a sedimentary stratum");
            fixture.fill(Blocks.GRANITE.defaultBlockState(), true);
            assertRejectedWithoutWrites(helper, feature, fixture, "An igneous/non-host body");

            fixture.fill(Blocks.STONE.defaultBlockState(), true);
            int roofY = fixture.origin.getY() + config.maximumYOffset();
            for (int x = fixture.minimum.getX(); x <= fixture.maximum.getX(); x++) {
                for (int z = fixture.minimum.getZ(); z <= fixture.maximum.getZ(); z++) {
                    fixture.level.setBlock(new BlockPos(x, roofY, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
            assertRejectedWithoutWrites(helper, feature, fixture, "A package whose required cover opens to air");

            List<BlockState> protectedStates = List.of(Blocks.AIR.defaultBlockState(), Blocks.WATER.defaultBlockState(),
                    Blocks.LAVA.defaultBlockState(), Blocks.CHEST.defaultBlockState(), Blocks.GOLD_BLOCK.defaultBlockState(),
                    Blocks.BEDROCK.defaultBlockState(), Blocks.OAK_SLAB.defaultBlockState()
                            .setValue(BlockStateProperties.WATERLOGGED, true));
            for (BlockState protectedState : protectedStates) {
                fixture.fill(Blocks.STONE.defaultBlockState(), true);
                fixture.level.setBlock(fixture.origin, protectedState, 2);
                ChestBlockEntity chest = fixture.level.getBlockEntity(fixture.origin) instanceof ChestBlockEntity container ? container : null;
                helper.assertTrue(!protectedState.is(Blocks.CHEST) || chest != null,
                        "The chest protection fixture must contain a real loaded block entity");
                if (chest != null) {
                    chest.setItem(0, new ItemStack(Items.DIAMOND, 3));
                }
                assertRejectedWithoutWrites(helper, feature, fixture, "Protected cell " + protectedState);
                if (chest != null) {
                    helper.assertTrue(fixture.level.getBlockEntity(fixture.origin) == chest
                                    && chest.getItem(0).is(Items.DIAMOND) && chest.getItem(0).getCount() == 3,
                            "Rejected placement must preserve the actual chest block entity and its contents");
                    chest.clearContent();
                }
            }

            fixture.fill(Blocks.STONE.defaultBlockState(), true);
            BlockPos edge = new BlockPos(fixture.minimum.getX(), fixture.origin.getY(), fixture.minimum.getZ());
            helper.assertTrue(place(feature, fixture.level, edge) && !fixture.oreOffsets().isEmpty(),
                    "An origin at a chunk corner must still place a complete inward-shifted lens package");
            for (BlockPos offset : fixture.oreOffsets()) {
                BlockPos position = fixture.origin.offset(offset);
                helper.assertTrue((position.getX() >> 4) == (fixture.origin.getX() >> 4)
                                && (position.getZ() >> 4) == (fixture.origin.getZ() >> 4),
                        "Every observed replacement must remain inside the attempted chunk");
            }
            Map<BlockPos, BlockState> beforeHeightRejection = fixture.snapshot();
            helper.assertTrue(!place(feature, fixture.level, fixture.origin.atY(fixture.level.getMinBuildHeight()))
                            && !place(feature, fixture.level, fixture.origin.atY(fixture.level.getMaxBuildHeight() - 1))
                            && beforeHeightRejection.equals(fixture.snapshot()),
                    "Build-height bounds must reject the entire package without changing the existing fixture");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unloadedHaliteAttemptDoesNotLoadChunks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos remote = new BlockPos(1_000_008, 32, 1_000_008);
        helper.assertTrue(!level.hasChunkAt(remote), "Remote halite probe must begin outside loaded chunks");
        int before = level.getChunkSource().getLoadedChunksCount();
        helper.assertTrue(!place(configured(helper), level, remote), "An unloaded origin must reject feature placement");
        helper.assertTrue(!level.hasChunkAt(remote) && level.getChunkSource().getLoadedChunksCount() == before,
                "The real evaporite feature must not synchronously load a chunk to scan or place ore");
        helper.succeed();
    }

    private static void assertSeparatedHorizontalLenses(GameTestHelper helper, StoneFixture fixture,
                                                        Set<BlockPos> ore, EvaporiteLensConfiguration config) {
        helper.assertTrue(!ore.isEmpty(), "The actual feature must produce ore before geometry is examined");
        Map<Integer, Set<BlockPos>> horizons = new HashMap<>();
        for (BlockPos offset : ore) {
            horizons.computeIfAbsent(offset.getY(), ignored -> new HashSet<>()).add(offset);
        }
        List<Integer> heights = horizons.keySet().stream().sorted().toList();
        int bands = 1;
        int minimumX = ore.stream().mapToInt(BlockPos::getX).min().orElseThrow();
        int maximumX = ore.stream().mapToInt(BlockPos::getX).max().orElseThrow();
        int minimumZ = ore.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
        int maximumZ = ore.stream().mapToInt(BlockPos::getZ).max().orElseThrow();
        helper.assertTrue(maximumX - minimumX >= 4 && maximumZ - minimumZ >= 4,
                "Observed ore beds must extend horizontally across multiple columns");
        int bandStart = heights.get(0);
        for (int index = 1; index < heights.size(); index++) {
            int previous = heights.get(index - 1);
            int current = heights.get(index);
            if (current - previous <= 1) {
                continue;
            }
            helper.assertTrue(previous - bandStart + 1 <= config.thickness() + 2 * config.drift()
                            && current - previous - 1 >= config.layerGap(),
                    "Observed finite near-horizontal bands must have bounded relief and complete intervening horizons");
            for (int y = previous + 1; y < current; y++) {
                for (int x = minimumX; x <= maximumX; x++) {
                    for (int z = minimumZ; z <= maximumZ; z++) {
                        helper.assertTrue(fixture.level.getBlockState(fixture.origin.offset(x, y, z)).is(config.hostTagKey()),
                                "Every observed separating horizon must remain original host across the whole lens footprint");
                    }
                }
            }
            bands++;
            bandStart = current;
        }
        helper.assertTrue(bands == config.layers() && bands >= 2
                        && heights.get(heights.size() - 1) - bandStart + 1 <= config.thickness() + 2 * config.drift(),
                "The real generated package must contain every declared nonempty near-horizontal lens");
        for (int y = 0; y <= heights.get(heights.size() - 1); y++) {
            BlockPos corner = fixture.origin.offset(config.radiusX(), y, config.radiusZ());
            helper.assertTrue(fixture.level.getBlockState(corner).is(Blocks.STONE),
                    "Elliptical falloff must leave bounding-box corners as original host");
        }
    }

    private static void assertGeneratedDrop(GameTestHelper helper, StoneFixture fixture, BlockPos oreOffset) {
        BlockPos position = fixture.origin.offset(oreOffset);
        List<ItemStack> drops = Block.getDrops(fixture.level.getBlockState(position), fixture.level, position, null,
                null, new ItemStack(Items.DIAMOND_PICKAXE));
        helper.assertTrue(drops.size() == 1 && drops.get(0).is(GeologyContent.HALITE_ORE_ITEM.get())
                        && drops.get(0).getCount() == 1
                        && BuiltInRegistries.ITEM.getKey(drops.get(0).getItem()).equals(id("halite_ore")),
                "A real generated mineral block must use the existing one-item halite loot table");
        ItemStack drop = drops.get(0);
        GeologyOreSourceBatch batch = GeologyMaterials.haliteOreSourceBatch();
        MaterialLedger children = MaterialLedger.of(Map.of(
                MaterialLot.fixed(GeologyMaterials.HALITE), 1_728_000_000_000L,
                MaterialLot.fixed(GeologyMaterials.GYPSUM), 432_000_000_000L));
        helper.assertTrue(GeologyMaterials.ledger(drop).orElseThrow().equals(batch.materialLedger(1))
                        && GeologyMaterials.ledger(drop).orElseThrow().totalMicrograms() == 2_160_000_000_000L
                        && GeologyMaterials.constituents(drop).orElseThrow().equals(children)
                        && MaterialProfiles.require(drop).totalMicrograms() == 2_160_000_000_000L,
                "Generated/drop material identity and the 2160 kg 80:20 halite/gypsum ledger must remain exact");
    }

    private static void assertRejectedWithoutWrites(GameTestHelper helper, ConfiguredFeature<?, ?> feature,
                                                     StoneFixture fixture, String reason) {
        Map<BlockPos, BlockState> before = fixture.snapshot();
        helper.assertTrue(!place(feature, fixture.level, fixture.origin), reason + " must reject the real feature");
        helper.assertTrue(fixture.snapshot().equals(before), reason + " must leave every fixture block unchanged");
    }

    private static boolean place(ConfiguredFeature<?, ?> feature, ServerLevel level, BlockPos origin) {
        return feature.place(level, level.getChunkSource().getGenerator(), RandomSource.create(SEED), origin);
    }

    private static ConfiguredFeature<?, ?> configured(GameTestHelper helper) {
        return helper.getLevel().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getOptional(SOURCE_ID).orElseThrow();
    }

    private static EvaporiteLensConfiguration configuration(GameTestHelper helper) {
        return (EvaporiteLensConfiguration) configured(helper).config();
    }

    private static boolean codecRejects(JsonObject json) {
        try {
            return EvaporiteLensConfiguration.CODEC.parse(JsonOps.INSTANCE, json).error().isPresent();
        } catch (RuntimeException exception) {
            return true;
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }

    private static final class StoneFixture implements AutoCloseable {
        private final ServerLevel level;
        private final BlockPos origin;
        private final BlockPos minimum;
        private final BlockPos maximum;
        private final Map<BlockPos, BlockState> original;

        private StoneFixture(GameTestHelper helper, EvaporiteLensConfiguration config) {
            level = helper.getLevel();
            BlockPos elevated = helper.absolutePos(new BlockPos(3, 48, 3));
            int chunkX = elevated.getX() >> 4;
            int chunkZ = elevated.getZ() >> 4;
            origin = new BlockPos((chunkX << 4) + 8, elevated.getY(), (chunkZ << 4) + 8);
            minimum = new BlockPos(chunkX << 4, origin.getY() + config.minimumYOffset(), chunkZ << 4);
            maximum = new BlockPos((chunkX << 4) + 15, origin.getY() + config.maximumYOffset(), (chunkZ << 4) + 15);
            int ordinaryEnvelopeTop = helper.absolutePos(new BlockPos(0, 24, 0)).getY();
            helper.assertTrue(level.hasChunk(chunkX, chunkZ) && minimum.getY() > ordinaryEnvelopeTop
                            && maximum.getY() < level.getMaxBuildHeight(),
                    "The elevated fixture must stay in a loaded test chunk above every ordinary test/clearing envelope");
            for (BlockPos position : BlockPos.betweenClosed(minimum, maximum)) {
                helper.assertTrue(level.getBlockEntity(position) == null,
                        "Temporary halite fixture must never replace any pre-existing block entity");
            }
            original = snapshot();
        }

        private void fill(BlockState body, boolean sedimentaryContact) {
            for (BlockPos position : BlockPos.betweenClosed(minimum, maximum)) {
                BlockState state = sedimentaryContact && position.getY() == origin.getY() - 1
                        ? Blocks.TERRACOTTA.defaultBlockState() : body;
                level.setBlock(position, state, 2);
            }
        }

        private Map<BlockPos, BlockState> snapshot() {
            Map<BlockPos, BlockState> states = new LinkedHashMap<>();
            for (BlockPos position : BlockPos.betweenClosed(minimum, maximum)) {
                states.put(position.immutable(), level.getBlockState(position));
            }
            return states;
        }

        private Set<BlockPos> oreOffsets() {
            Set<BlockPos> ore = new HashSet<>();
            for (BlockPos position : BlockPos.betweenClosed(minimum, maximum)) {
                if (level.getBlockState(position).is(GeologyContent.HALITE_ORE.get())) {
                    ore.add(position.subtract(origin));
                }
            }
            return ore;
        }

        @Override
        public void close() {
            original.forEach((position, state) -> {
                if (level.getBlockEntity(position) instanceof ChestBlockEntity chest) {
                    chest.clearContent();
                }
                level.setBlock(position, state, 2);
            });
        }
    }
}
