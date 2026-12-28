package org.astratech.gametest;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.configurations.BlockStateConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraftforge.common.world.ForgeBiomeModifiers;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.astratech.content.geology.ContactVeinConfiguration;
import org.astratech.content.geology.GeologyOreBlockItem;
import org.astratech.content.geology.ores.MineralDeposits;

/** Check the registered placements, actual biome gates and starter-tool loot in either start mode. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class FieldProspectingGameTests {
    private FieldProspectingGameTests() { }

    @GameTest(template = "empty")
    public static void starterOresMatchBiomesContactsAndTools(GameTestHelper h) {
        check(h, "cuprite", "stone_mining_hammer", 32, 94, 27, "oxidized",
                List.of(Blocks.STONE, Blocks.GRANITE, Blocks.TERRACOTTA, Blocks.SANDSTONE, Blocks.RED_SANDSTONE), null);
        check(h, "native_copper", "stone_mining_hammer", -28, 55, 42, "vein",
                List.of(Blocks.STONE, Blocks.DEEPSLATE, Blocks.ANDESITE), null);
        check(h, "cassiterite", "copper_mining_hammer", -16, 64, 32, null, List.of(Blocks.GRANITE), Blocks.STONE);
        check(h, "hematite", "bronze_mining_pick", -48, 48, 24, null, List.of(Blocks.STONE, Blocks.DEEPSLATE), Blocks.GRANITE);
        System.out.println("FIELD_PROSPECTING_PASS deposits=4 tools=4 contacts=2");
        h.succeed();
    }

    private static void check(GameTestHelper h, String ore, String tool, int low, int high, int rarity,
                              String environment, List<Block> hosts, Block contact) {
        var level = h.getLevel();
        var access = level.registryAccess();
        var key = id(contact == null ? "lode/" + ore : ore + "_granite_contact_vein");
        var configured = access.registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(key).orElseThrow();
        var placed = access.registryOrThrow(Registries.PLACED_FEATURE).getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, key));
        var modifier = (ForgeBiomeModifiers.AddFeaturesBiomeModifier) access.registryOrThrow(ForgeRegistries.Keys.BIOME_MODIFIERS)
                .getOptional(key).orElseThrow();
        var filters = placed.value().placement();
        h.assertTrue(modifier.step() == GenerationStep.Decoration.UNDERGROUND_ORES && modifier.features().contains(placed)
                && placed.value().feature().value() == configured && filters.size() == 4
                && filters.get(0).type() == PlacementModifierType.RARITY_FILTER
                && filters.get(1).type() == PlacementModifierType.IN_SQUARE
                && filters.get(2).type() == PlacementModifierType.HEIGHT_RANGE
                && filters.get(3).type() == PlacementModifierType.BIOME_FILTER, "Unexpected placement gates: " + key);
        try (var reader = level.getServer().getResourceManager().openAsReader(id("worldgen/placed_feature/" + key.getPath() + ".json"))) {
            var gates = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("placement");
            var height = gates.get(2).getAsJsonObject().getAsJsonObject("height");
            h.assertTrue(gates.get(0).getAsJsonObject().get("chance").getAsInt() == rarity
                    && height.get("type").getAsString().equals("minecraft:trapezoid")
                    && height.getAsJsonObject("min_inclusive").get("absolute").getAsInt() == low
                    && height.getAsJsonObject("max_inclusive").get("absolute").getAsInt() == high,
                    "Mismatched rarity or search heights: " + key);
        } catch (IOException error) {
            throw new IllegalStateException("Missing loaded placement " + key, error);
        }

        var biomes = access.registryOrThrow(Registries.BIOME);
        h.assertTrue(biomes.getHolderOrThrow(Biomes.MEADOW).is(BiomeTags.IS_MOUNTAIN)
                && biomes.getHolderOrThrow(Biomes.CHERRY_GROVE).is(BiomeTags.IS_MOUNTAIN)
                && !biomes.getHolderOrThrow(Biomes.PLAINS).is(BiomeTags.IS_MOUNTAIN), "Check field examples");
        for (var biome : biomes.holders().toList()) {
            if (!biome.key().location().getNamespace().equals("minecraft")) continue;
            boolean eligible = contact == null ? biome.is(BiomeTags.IS_OVERWORLD)
                    : biome.is(BiomeTags.IS_MOUNTAIN) || biome.is(Biomes.STONY_SHORE)
                    || ore.equals("hematite") && (biome.is(Biomes.PLAINS) || biome.is(Biomes.FOREST));
            h.assertTrue(modifier.biomes().contains(biome) == eligible
                    && biome.value().getGenerationSettings().hasFeature(placed.value()) == eligible,
                    "Wrong field biome: " + key + " at " + biome.key());
        }
        var oreId = id(ore + "_ore");
        var block = BuiltInRegistries.BLOCK.getOptional(oreId).orElseThrow();
        var pick = new ItemStack(BuiltInRegistries.ITEM.getOptional(id(tool)).orElseThrow());
        var state = block.defaultBlockState();
        var drop = Block.getDrops(state, level, h.absolutePos(new BlockPos(3, 2, 3)), null, null, pick);
        h.assertTrue(pick.isCorrectToolForDrops(state) && drop.size() == 1
                && ItemStack.matches(new ItemStack(block), drop.get(0)), "Check field tool and loot: " + oreId);
        TagKey<Block> hostTag;
        if (contact == null) {
            var deposit = MineralDeposits.deposits().stream().filter(d -> d.key().equals(ore)).findFirst().orElseThrow();
            h.assertTrue(configured.config() instanceof BlockStateConfiguration config && config.state.is(block)
                    && deposit.environment().equals(environment) && deposit.minY() == low && deposit.maxY() == high,
                    "Wrong lode environment or height: " + key);
            hostTag = TagKey.create(Registries.BLOCK, id("host/" + environment));
        } else {
            var config = (ContactVeinConfiguration) configured.config();
            var source = ((GeologyOreBlockItem) drop.get(0).getItem()).sourceBatch().worldgenSource().orElseThrow();
            h.assertTrue(config.oreState().is(block) && config.searchRadius() == 4
                    && config.minYOffset() == -2 && config.maxYOffset() == 2
                    && source.configuredFeatureId().equals(key) && source.placedFeatureId().equals(key)
                    && source.hostTagId().equals(config.hostTag()) && source.contactTagId().equals(config.contactTag())
                    && source.biomeTagId().equals(id(ore + "_biomes")) && source.rarityDenominator() == rarity
                    && source.minimumY() == low && source.maximumY() == high, "Mismatched contact source: " + key);
            hostTag = config.hostTagKey();
            checkRocks(h, config.contactTagKey(), List.of(contact));
        }
        checkRocks(h, hostTag, hosts);
    }

    private static void checkRocks(GameTestHelper h, TagKey<Block> tag, List<Block> expected) {
        for (var rock : BuiltInRegistries.BLOCK) {
            if (!BuiltInRegistries.BLOCK.getKey(rock).getNamespace().equals("minecraft")) continue;
            h.assertTrue(rock.defaultBlockState().is(tag) == expected.contains(rock), "Unexpected host/contact: " + tag + " " + rock);
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("astratech", path);
    }
}
