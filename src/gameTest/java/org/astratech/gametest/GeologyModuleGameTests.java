package org.astratech.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.geology.ContactVeinConfiguration;
import org.astratech.content.geology.EvaporiteLensConfiguration;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.geology.GeologyMaterials;
import org.astratech.content.geology.GeologyOreBlockItem;
import org.astratech.content.geology.GeologyOreSourceBatch;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class GeologyModuleGameTests {
    private static final int RUN_OF_MINE_GRADE_BASIS_POINTS = 8_000;
    private static final int GANGUE_GRADE_BASIS_POINTS = 2_000;
    private static final String CONFIGURED_FEATURE_ROOT = "worldgen/configured_feature/";
    private static final String PLACED_FEATURE_ROOT = "worldgen/placed_feature/";

    private GeologyModuleGameTests() {
    }

    @GameTest(template = "empty")
    public static void registeredOreItemsKeepCalibratedMassIdentityAndEightyTwentyLedgers(GameTestHelper helper) {
        List<OreContract> ores = List.of(
                new OreContract("quartz_ore", GeologyMaterials.quartzOreSourceBatch(), GeologyMaterials.QUARTZ_ORE,
                        GeologyMaterials.QUARTZ, GeologyMaterials.CALCITE, 2_650_000_000_000L),
                new OreContract("halite_ore", GeologyMaterials.haliteOreSourceBatch(), GeologyMaterials.HALITE_ORE,
                        GeologyMaterials.HALITE, GeologyMaterials.GYPSUM, 2_160_000_000_000L));

        for (OreContract contract : ores) {
            ResourceLocation itemId = id("astratech:" + contract.path());
            Item registeredItem = BuiltInRegistries.ITEM.getOptional(itemId)
                    .orElseThrow(() -> new IllegalStateException("Missing registered geology item: " + itemId));
            helper.assertTrue(registeredItem instanceof GeologyOreBlockItem,
                    "Registered geology item must use its fixed-grade BlockItem: " + itemId);

            GeologyOreBlockItem oreItem = (GeologyOreBlockItem) registeredItem;
            GeologyOreSourceBatch batch = oreItem.sourceBatch();
            ItemStack oneOre = new ItemStack(registeredItem, 1);
            long expectedTargetMass = Math.multiplyExact(contract.expectedItemMassMicrograms(),
                    RUN_OF_MINE_GRADE_BASIS_POINTS) / 10_000L;
            long expectedGangueMass = Math.multiplyExact(contract.expectedItemMassMicrograms(),
                    GANGUE_GRADE_BASIS_POINTS) / 10_000L;

            helper.assertTrue(batch.equals(contract.sourceBatch()), "Registered item must expose its geology source batch: " + itemId);
            helper.assertTrue(batch.blockId().equals(BuiltInRegistries.BLOCK.getKey(oreItem.getBlock()))
                            && batch.itemId().equals(BuiltInRegistries.ITEM.getKey(registeredItem)),
                    "Source batch block/item IDs must match the registered objects: " + itemId);
            helper.assertTrue(batch.oreLot().identity().equals(contract.oreIdentity())
                            && batch.oreLot().identity().kind() == MaterialKind.MIXTURE
                            && batch.oreLot().identity().grade().equals("run_of_mine"),
                    "Ore lot must keep its registered run-of-mine mixture identity: " + itemId);
            helper.assertTrue(MaterialProfiles.identity(oneOre).orElseThrow().equals(contract.oreIdentity())
                            && MaterialProfiles.lot(oneOre).orElseThrow().equals(batch.oreLot()),
                    "Registered item identity/profile must resolve to the source batch lot: " + itemId);
            helper.assertTrue(MaterialProfiles.require(oneOre).totalMicrograms() == contract.expectedItemMassMicrograms()
                            && batch.itemMassMicrograms() == contract.expectedItemMassMicrograms(),
                    "One registered ore item must have its calibrated total mass: " + itemId);

            MaterialLedger expectedChildren = MaterialLedger.of(Map.of(
                    MaterialLot.fixed(contract.targetMineral()), expectedTargetMass,
                    MaterialLot.fixed(contract.gangue()), expectedGangueMass));
            helper.assertTrue(batch.gradeBasisPoints() == RUN_OF_MINE_GRADE_BASIS_POINTS
                            && batch.targetMineral().equals(contract.targetMineral())
                            && batch.gangue().equals(contract.gangue())
                            && batch.targetMineralMicrograms() == expectedTargetMass
                            && batch.gangueMicrograms() == expectedGangueMass
                            && Math.addExact(batch.targetMineralMicrograms(), batch.gangueMicrograms())
                                    == contract.expectedItemMassMicrograms(),
                    "Source batch must balance the calibrated 80/20 target and gangue masses: " + itemId);
            helper.assertTrue(batch.oreLot().constituents().equals(expectedChildren)
                            && GeologyMaterials.constituents(oneOre).orElseThrow().equals(expectedChildren),
                    "One ore item must expose the exact target-mineral/gangue child ledger: " + itemId);
            helper.assertTrue(GeologyMaterials.ledger(oneOre).orElseThrow()
                            .equals(batch.materialLedger(1))
                            && GeologyMaterials.ledger(oneOre).orElseThrow().totalMicrograms()
                                    == contract.expectedItemMassMicrograms(),
                    "One ore item must expose the matching run-of-mine parent ledger: " + itemId);
            helper.assertTrue(MaterialProfiles.require(oneOre).equals(expectedChildren.elementalComposition()),
                    "Registered material profile must agree with the batch's mineral/gangue ledger: " + itemId);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void geologyWorldgenMetadataMatchesLoadedDatapackAndTags(GameTestHelper helper) {
        GeologyOreSourceBatch quartz = GeologyMaterials.quartzOreSourceBatch();
        GeologyOreSourceBatch halite = GeologyMaterials.haliteOreSourceBatch();

        helper.assertTrue(quartz.worldgenSource().isPresent(), "Quartz source must declare its reviewed worldgen metadata");
        helper.assertTrue(halite.worldgenSource().isPresent(), "Halite source must declare its buried evaporite-lens metadata");

        assertWorldgenContract(helper, quartz);
        assertWorldgenContract(helper, halite);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void contactVeinCodecAcceptsItsRangesAndRejectsOutOfRangeValues(GameTestHelper helper) {
        List<ResourceLocation> featureIds = List.of(
                GeologyMaterials.quartzOreSourceBatch().worldgenSource().orElseThrow().configuredFeatureId(),
                id("astratech:calcite_geode_rim_contact_vein"));
        for (ResourceLocation featureId : featureIds) {
            JsonObject configured = readJson(helper, featureResource(CONFIGURED_FEATURE_ROOT, featureId));
            JsonObject config = configured.getAsJsonObject("config");
            helper.assertTrue(ContactVeinConfiguration.CODEC.parse(JsonOps.INSTANCE, config).result().isPresent(),
                    "Loaded configured-feature config must satisfy ContactVeinConfiguration.CODEC: "
                            + featureId);

            List<InvalidConfigValue> invalidValues = List.of(
                    new InvalidConfigValue("search_radius", 0), new InvalidConfigValue("search_radius", 9),
                    new InvalidConfigValue("min_y_offset", -65), new InvalidConfigValue("min_y_offset", 65),
                    new InvalidConfigValue("max_y_offset", -65), new InvalidConfigValue("max_y_offset", 65),
                    new InvalidConfigValue("length", 3), new InvalidConfigValue("length", 49),
                    new InvalidConfigValue("thickness", -1), new InvalidConfigValue("thickness", 3),
                    new InvalidConfigValue("drift", -1), new InvalidConfigValue("drift", 3));
            for (InvalidConfigValue invalid : invalidValues) {
                JsonObject malformed = config.deepCopy();
                malformed.addProperty(invalid.field(), invalid.value());
                helper.assertTrue(codecRejects(malformed), "Codec must reject out-of-range " + invalid.field()
                                + "=" + invalid.value() + " for " + featureId);
            }
        }
        helper.succeed();
    }

    private static void assertWorldgenContract(GameTestHelper helper, GeologyOreSourceBatch batch) {
        GeologyOreSourceBatch.WorldgenSource source = batch.worldgenSource().orElseThrow();
        Item item = BuiltInRegistries.ITEM.getOptional(batch.itemId())
                .orElseThrow(() -> new IllegalStateException("Missing registered ore item: " + batch.itemId()));
        helper.assertTrue(item instanceof GeologyOreBlockItem,
                "Worldgen source must refer to a registered geology ore item: " + batch.itemId());

        JsonObject configured = readJson(helper, featureResource(CONFIGURED_FEATURE_ROOT, source.configuredFeatureId()));
        ResourceLocation featureTypeId = id(configured.get("type").getAsString());
        Feature<?> registeredFeature = BuiltInRegistries.FEATURE.getOptional(featureTypeId)
                .orElseThrow(() -> new IllegalStateException("Missing registered feature type: " + featureTypeId));
        boolean evaporite = batch.blockId().equals(GeologyMaterials.haliteOreSourceBatch().blockId());
        helper.assertTrue(registeredFeature == (evaporite ? GeologyContent.EVAPORITE_LENS_FEATURE.get()
                        : GeologyContent.CONTACT_VEIN_FEATURE.get()),
                "Configured feature must use its source's registered geological implementation: " + featureTypeId);
        var loadedConfigured = helper.getLevel().registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getOptional(source.configuredFeatureId()).orElseThrow();
        var loadedPlaced = helper.getLevel().registryAccess().registryOrThrow(Registries.PLACED_FEATURE)
                .getOptional(source.placedFeatureId()).orElseThrow();
        helper.assertTrue(loadedConfigured.feature() == registeredFeature && loadedPlaced.feature().value() == loadedConfigured,
                "Loaded configured/placed registries must resolve the actual source feature: " + source.configuredFeatureId());

        BlockState oreState;
        TagKey<Block> hostTag;
        TagKey<Block> contactTag;
        if (evaporite) {
            EvaporiteLensConfiguration config = EvaporiteLensConfiguration.CODEC
                    .parse(JsonOps.INSTANCE, configured.getAsJsonObject("config")).result().orElseThrow();
            oreState = config.oreState();
            hostTag = config.hostTagKey();
            contactTag = config.contactTagKey();
        } else {
            ContactVeinConfiguration config = ContactVeinConfiguration.CODEC
                    .parse(JsonOps.INSTANCE, configured.getAsJsonObject("config")).result().orElseThrow();
            oreState = config.oreState();
            hostTag = config.hostTagKey();
            contactTag = config.contactTagKey();
        }
        helper.assertTrue(BuiltInRegistries.BLOCK.getKey(oreState.getBlock()).equals(batch.blockId()),
                "Configured feature ore state must match its source-batch block: " + batch.blockId());
        helper.assertTrue(hostTag.location().equals(source.hostTagId())
                        && contactTag.location().equals(source.contactTagId()),
                "Configured feature host/contact tags must match source metadata: " + batch.blockId());
        assertLoadedBlockTag(helper, hostTag);
        assertLoadedBlockTag(helper, contactTag);

        JsonObject placed = readJson(helper, featureResource(PLACED_FEATURE_ROOT, source.placedFeatureId()));
        helper.assertTrue(id(placed.get("feature").getAsString()).equals(source.configuredFeatureId()),
                "Placed feature must point to its source batch's configured feature: " + source.placedFeatureId());
        JsonArray placements = placed.getAsJsonArray("placement");
        JsonObject rarity = placementOfType(placements, "minecraft:rarity_filter");
        helper.assertTrue(rarity.get("chance").getAsInt() == source.rarityDenominator()
                        && source.rarityDenominator() > 0,
                "Placed feature rarity must match the source metadata denominator: " + source.placedFeatureId());
        JsonObject heightRange = placementOfType(placements, "minecraft:height_range").getAsJsonObject("height");
        helper.assertTrue(heightRange.get("type").getAsString().equals("minecraft:trapezoid")
                        && absoluteHeight(heightRange, "min_inclusive") == source.minimumY()
                        && absoluteHeight(heightRange, "max_inclusive") == source.maximumY()
                        && source.minimumY() <= source.maximumY(),
                "Placed feature absolute Y range must match the source metadata: " + source.placedFeatureId());

        JsonObject biomeModifier = readJson(helper, featureResource("forge/biome_modifier/", source.placedFeatureId()));
        helper.assertTrue(biomeModifier.get("features").getAsString().equals(source.placedFeatureId().toString())
                        && biomeModifier.get("biomes").getAsString().equals("#" + source.biomeTagId())
                        && biomeModifier.get("step").getAsString().equals("underground_ores"),
                "Biome modifier must connect the source's placed feature and biome tag: " + source.placedFeatureId());
        assertNonemptyTagResource(helper, tagResource(source.biomeTagId(), "worldgen/biome"));
    }

    private static void assertLoadedBlockTag(GameTestHelper helper, TagKey<Block> tag) {
        JsonObject tagJson = readJson(helper, tagResource(tag.location(), "blocks"));
        JsonArray values = tagJson.getAsJsonArray("values");
        helper.assertTrue(!tagJson.get("replace").getAsBoolean() && !values.isEmpty(),
                "Geology block tag must be additive and nonempty: " + tag.location());
        int directValues = 0;
        for (JsonElement value : values) {
            String entry = value.getAsString();
            if (entry.startsWith("#")) {
                continue;
            }
            ResourceLocation blockId = id(entry);
            Block block = BuiltInRegistries.BLOCK.getOptional(blockId)
                    .orElseThrow(() -> new IllegalStateException("Unknown block in geology tag " + tag.location()
                            + ": " + blockId));
            helper.assertTrue(block.defaultBlockState().is(tag),
                    "Datapack tag member must be present in the loaded block tag " + tag.location() + ": " + blockId);
            directValues++;
        }
        helper.assertTrue(directValues > 0, "Geology block tag must include a direct registered block: " + tag.location());
    }

    private static void assertNonemptyTagResource(GameTestHelper helper, ResourceLocation resourceId) {
        JsonObject tag = readJson(helper, resourceId);
        helper.assertTrue(!tag.get("replace").getAsBoolean()
                        && tag.has("values") && tag.getAsJsonArray("values").size() > 0,
                "Biome tag resource must be additive and nonempty: " + resourceId);
    }

    private static JsonObject placementOfType(JsonArray placements, String expectedType) {
        for (JsonElement placement : placements) {
            JsonObject object = placement.getAsJsonObject();
            if (object.get("type").getAsString().equals(expectedType)) {
                return object;
            }
        }
        throw new IllegalStateException("Missing placement modifier: " + expectedType);
    }

    private static int absoluteHeight(JsonObject heightRange, String bound) {
        return heightRange.getAsJsonObject(bound).get("absolute").getAsInt();
    }

    private static boolean codecRejects(JsonObject config) {
        try {
            return ContactVeinConfiguration.CODEC.parse(JsonOps.INSTANCE, config).error().isPresent();
        } catch (RuntimeException exception) {
            return true;
        }
    }

    private static JsonObject readJson(GameTestHelper helper, ResourceLocation resourceId) {
        Resource resource = helper.getLevel().getServer().getResourceManager().getResource(resourceId)
                .orElseThrow(() -> new IllegalStateException("Missing loaded datapack resource: " + resourceId));
        try (Reader reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
            JsonElement element = JsonParser.parseReader(reader);
            if (!element.isJsonObject()) {
                throw new IllegalStateException("Expected a JSON object in datapack resource: " + resourceId);
            }
            return element.getAsJsonObject();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read datapack resource: " + resourceId, exception);
        }
    }

    private static ResourceLocation featureResource(String root, ResourceLocation featureId) {
        return ResourceLocation.fromNamespaceAndPath(featureId.getNamespace(), root + featureId.getPath() + ".json");
    }

    private static ResourceLocation tagResource(ResourceLocation tagId, String tagType) {
        return ResourceLocation.fromNamespaceAndPath(tagId.getNamespace(), "tags/" + tagType + "/"
                + tagId.getPath() + ".json");
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    private record OreContract(String path, GeologyOreSourceBatch sourceBatch, MaterialIdentity oreIdentity,
                               MaterialIdentity targetMineral, MaterialIdentity gangue,
                               long expectedItemMassMicrograms) {
    }

    private record InvalidConfigValue(String field, int value) {
    }
}
