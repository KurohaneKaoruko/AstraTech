package org.astratech.gametest;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraftforge.common.world.ForgeBiomeModifiers;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import org.astratech.content.geology.ContactVeinConfiguration;
import org.astratech.content.geology.GeologyContent;
import org.astratech.content.element.ElementItems;
import org.astratech.content.geology.GeologyOreBlockItem;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.mineralprocessing.MineralProcessingRecipe;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.uraniumfuel.UraniumFuelContent;
import org.astratech.content.uraniumfuel.UraniumFuelMaterials;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialProfiles;

/** Survival-source boundary, exact ore assay, and conserved first preparation stage. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class UraniumFuelSourceGameTests {
    private UraniumFuelSourceGameTests() { }

    @GameTest(template = "empty")
    public static void uraniumOreHasNaturalSourceAndConservedMechanicalPreparation(GameTestHelper helper) {
        UraniumFuelMaterials.registerProfiles();
        ItemStack ore = new ItemStack(UraniumFuelContent.URANINITE_ORE_ITEM.get());
        helper.assertTrue(ore.getItem() instanceof GeologyOreBlockItem,
                "The uranium-bearing feed must be a mineable geological source block, not an element sample");

        var source = UraniumFuelMaterials.source();
        helper.assertTrue(source.worldgenSource().isPresent()
                        && source.worldgenSource().orElseThrow().configuredFeatureId()
                                .equals(UraniumFuelMaterials.id("uraninite_granite_contact_vein")),
                "The mined source must point to its declared natural vein feature");
        helper.assertTrue(source.gradeBasisPoints() == 100
                        && source.itemMassMicrograms() == UraniumFuelMaterials.ORE_MICROGRAMS
                        && source.targetMineral().equals(MaterialCatalog.URANIUM_DIOXIDE)
                        && source.targetMineralMicrograms() == UraniumFuelMaterials.URANIUM_DIOXIDE_MICROGRAMS
                        && source.gangue().equals(MaterialCatalog.QUARTZ)
                        && source.gangueMicrograms() == UraniumFuelMaterials.QUARTZ_GANGUE_MICROGRAMS,
                "The declared 1 wt% UO2 and 99 wt% quartz assay must account for all ore mass");
        helper.assertTrue(MaterialProfiles.identity(ore).orElseThrow().equals(UraniumFuelMaterials.ORE)
                        && MaterialProfiles.lot(ore).orElseThrow().equals(source.oreLot())
                        && UraniumFuelMaterials.constituents(ore).totalMicrograms()
                                == UraniumFuelMaterials.ORE_MICROGRAMS,
                "The dropped ore item must carry the exact fixed source lot");

        helper.assertTrue(MaterialDefinitions.composition(MaterialCatalog.URANIUM_DIOXIDE, 270_028_910L)
                        .elements().equals(Map.of("uranium", 238_028_910L, "oxygen", 32_000_000L)),
                "Uraninite feed chemistry must use the ideal UO2 elemental mass basis without isotope assumptions");

        MineralProcessingRecipe recipe = MineralProcessingContent.findRecipe(ore).orElseThrow();
        ItemStack crushed = recipe.products().get(0);
        helper.assertTrue(recipe.id().equals(UraniumFuelMaterials.id("uraninite_ore_jaw_crushing"))
                        && recipe.products().size() == 1
                        && ImpurityMaterials.requireContents(crushed).equals(UraniumFuelMaterials.crushedLedger()),
                "Jaw crushing must emit one packet containing the complete crushed ore batch");
        MaterialProcessAudit.requireConserved(recipe.definition().input(), recipe.definition().outputs(),
                recipe.definition().rule());
        helper.assertTrue(recipe.definition().input().elementalComposition()
                        .equals(recipe.definition().outputs().get(0).elementalComposition()),
                "Mechanical crushing must retain every uranium, oxygen, silicon, and gangue constituent");

        ItemStack legacyRecovery = new ItemStack(ElementItems.legacyItem(92).get());
        helper.assertTrue(MineralProcessingContent.findRecipe(legacyRecovery).isEmpty(),
                "A save-recovery uranium ID must never act as a survival mine or recipe input");
        helper.assertTrue(source.oreLot().identity().kind() == MaterialKind.MIXTURE,
                "The natural ore identity must remain distinct from purified uranium material");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void uraniumOreFeatureIsLoadedIntoItsDeclaredNaturalBiomeRoute(GameTestHelper helper) {
        var source = UraniumFuelMaterials.source().worldgenSource().orElseThrow();
        var registries = helper.getLevel().registryAccess();
        var configured = registries.registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getOptional(source.configuredFeatureId()).orElseThrow();
        var placedHolder = registries.registryOrThrow(Registries.PLACED_FEATURE)
                .getHolderOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, source.placedFeatureId()));
        var config = (ContactVeinConfiguration) configured.config();
        helper.assertTrue(configured.feature() == GeologyContent.CONTACT_VEIN_FEATURE.get()
                        && placedHolder.value().feature().value() == configured
                        && config.oreState().is(UraniumFuelContent.URANINITE_ORE.get())
                        && config.hostTagKey().location().equals(source.hostTagId())
                        && config.contactTagKey().location().equals(source.contactTagId()),
                "Loaded features must place this registered ore at the declared granite contact");
        helper.assertTrue(Blocks.GRANITE.defaultBlockState().is(config.hostTagKey())
                        && Blocks.STONE.defaultBlockState().is(config.contactTagKey()),
                "The uraninite feature must require both its granite host and a separate stone contact");

        var modifier = registries.registryOrThrow(ForgeRegistries.Keys.BIOME_MODIFIERS)
                .getOptional(source.placedFeatureId()).orElseThrow();
        helper.assertTrue(modifier instanceof ForgeBiomeModifiers.AddFeaturesBiomeModifier,
                "The loaded biome modifier must add the ore feature");
        var addFeatures = (ForgeBiomeModifiers.AddFeaturesBiomeModifier) modifier;
        var biomeRegistry = registries.registryOrThrow(Registries.BIOME);
        TagKey<Biome> biomeTag = TagKey.create(Registries.BIOME, source.biomeTagId());
        var biomes = biomeRegistry.getTag(biomeTag).orElseThrow().stream().toList();
        helper.assertTrue(!biomes.isEmpty() && addFeatures.features().contains(placedHolder)
                        && addFeatures.step() == GenerationStep.Decoration.UNDERGROUND_ORES,
                "The ore vein must be reachable through loaded mountain biome generation");
        for (var biome : biomes) {
            var features = biome.value().getGenerationSettings().features();
            int oreStep = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
            helper.assertTrue(addFeatures.biomes().contains(biome) && features.size() > oreStep
                            && features.get(oreStep).contains(placedHolder),
                    "Each tagged source biome must actually receive the underground ore feature");
        }
        helper.succeed();
    }
}
