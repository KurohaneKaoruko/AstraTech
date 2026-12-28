package org.astratech.gametest;

import com.mojang.serialization.JsonOps;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.geology.ContactVeinConfiguration;
import org.astratech.content.tinbeneficiation.TinBeneficiationContent;
import org.astratech.content.tinbeneficiation.TinBeneficiationMaterials;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class TinSourceGameTests {
    private static final ResourceLocation ID = TinBeneficiationMaterials.id("cassiterite_granite_contact_vein");
    private TinSourceGameTests() { }

    @GameTest(template = "empty")
    public static void actualBiomeAndPlacementRegistriesKeepTheFiniteTinSourceContract(GameTestHelper helper) {
        var access = helper.getLevel().registryAccess();
        var placed = access.registryOrThrow(Registries.PLACED_FEATURE).getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, ID));
        var config = (ContactVeinConfiguration) configured(helper).config();
        helper.assertTrue(placed.value().feature().value() == configured(helper)
                        && config.length() == 12 && config.thickness() == 1 && config.drift() == 1
                        && config.searchRadius() == 4 && config.minYOffset() == -2 && config.maxYOffset() == 2
                        && config.oreState().is(TinBeneficiationContent.CASSITERITE_ORE.get())
                        && Blocks.GRANITE.defaultBlockState().is(config.hostTagKey())
                        && !Blocks.STONE.defaultBlockState().is(config.hostTagKey())
                        && Blocks.STONE.defaultBlockState().is(config.contactTagKey()),
                "The actual source is a 12-step, at most 36-candidate granite/stone contact vein");
        var biomes = access.registryOrThrow(Registries.BIOME);
        var mountains = TagKey.create(Registries.BIOME, TinBeneficiationMaterials.id("cassiterite_biomes"));
        for (var key : java.util.List.of(Biomes.STONY_PEAKS, Biomes.STONY_SHORE)) {
            var biome = biomes.getHolderOrThrow(key);
            helper.assertTrue(biome.is(mountains) && biome.value().getGenerationSettings().features()
                            .get(GenerationStep.Decoration.UNDERGROUND_ORES.ordinal()).contains(placed),
                    "The loaded biome generation settings actually include tin in " + key.location());
        }
        helper.assertTrue(!biomes.getHolderOrThrow(Biomes.PLAINS).is(mountains)
                        && !biomes.getHolderOrThrow(Biomes.NETHER_WASTES).value().getGenerationSettings().hasFeature(placed.value()),
                "Plains and the Nether do not receive the tin source");
        Map<String, com.google.gson.JsonObject> placements = new HashMap<>();
        for (var modifier : placed.value().placement()) {
            var json = PlacementModifier.CODEC.encodeStart(JsonOps.INSTANCE, modifier).result().orElseThrow().getAsJsonObject();
            placements.put(json.get("type").getAsString(), json);
        }
        var height = placements.get("minecraft:height_range").getAsJsonObject("height");
        helper.assertTrue(placements.size() == 4 && placements.containsKey("minecraft:biome")
                        && placements.get("minecraft:rarity_filter").get("chance").getAsInt() == 32
                        && height.getAsJsonObject("min_inclusive").get("absolute").getAsInt() == -16
                        && height.getAsJsonObject("max_inclusive").get("absolute").getAsInt() == 64,
                "Actual placement filters retain rarity 1/32, biome filtering and Y=-16..64");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void seededContactPlacementIsBoundedAndMiningNeverMultipliesTheOreBatch(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(3, 86, 3));
        Map<BlockPos, BlockState> original = new HashMap<>();
        for (BlockPos cell : BlockPos.betweenClosed(origin.offset(-13, -5, -13), origin.offset(13, 5, 13))) {
            helper.assertTrue(level.getBlockEntity(cell) == null, "The elevated disposable fixture preserves existing block entities");
            original.put(cell.immutable(), level.getBlockState(cell));
        }
        try {
            Set<BlockPos> first = null;
            for (int pass = 0; pass < 4; pass++) {
                for (BlockPos cell : original.keySet()) {
                    Block block = pass == 2 ? Blocks.DIORITE : pass == 3 ? Blocks.GRANITE
                            : cell.getY() < origin.getY() ? Blocks.STONE : Blocks.GRANITE;
                    level.setBlock(cell, block.defaultBlockState(), 2);
                }
                boolean placed = configured(helper).place(level, level.getChunkSource().getGenerator(), RandomSource.create(5918741), origin);
                Set<BlockPos> ore = new HashSet<>();
                for (BlockPos cell : original.keySet()) if (level.getBlockState(cell).is(TinBeneficiationContent.CASSITERITE_ORE.get())) ore.add(cell);
                if (pass >= 2) helper.assertTrue(!placed && ore.isEmpty(), "Wrong host or missing stone contact cannot generate tin");
                else {
                    helper.assertTrue(placed && !ore.isEmpty() && ore.size() <= 36
                                    && ore.stream().allMatch(cell -> cell.getY() == origin.getY()),
                            "The real seeded feature places a finite ribbon only on the granite side of the contact");
                    if (first == null) first = Set.copyOf(ore);
                    else helper.assertTrue(first.equals(ore), "A fixed host and seed reproduce the same finite vein");
                }
            }
            BlockPos pos = origin;
            level.setBlock(pos, TinBeneficiationContent.CASSITERITE_ORE.get().defaultBlockState(), 2);
            ItemStack ordinary = new ItemStack(Items.DIAMOND_PICKAXE);
            ItemStack fortune = ordinary.copy();
            fortune.enchant(Enchantments.BLOCK_FORTUNE, 3);
            ItemStack silk = ordinary.copy();
            silk.enchant(Enchantments.SILK_TOUCH, 1);
            for (ItemStack tool : java.util.List.of(ordinary, fortune, silk)) {
                var drops = Block.getDrops(level.getBlockState(pos), level, pos, null, null, tool);
                helper.assertTrue(tool.isCorrectToolForDrops(level.getBlockState(pos)) && drops.size() == 1
                                && drops.get(0).is(TinBeneficiationContent.CASSITERITE_ORE_ITEM.get())
                                && drops.get(0).getCount() == 1
                                && MaterialProfiles.require(drops.get(0)).totalMicrograms() == 3_014_200_000_000L,
                        "Normal, Fortune III and Silk Touch each recover one unchanged 3014.2 kg ore batch");
            }
        } finally { original.forEach((cell, state) -> level.setBlock(cell, state, 2)); }
        helper.succeed();
    }

    private static ConfiguredFeature<?, ?> configured(GameTestHelper helper) {
        return helper.getLevel().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(ID).orElseThrow();
    }
}
