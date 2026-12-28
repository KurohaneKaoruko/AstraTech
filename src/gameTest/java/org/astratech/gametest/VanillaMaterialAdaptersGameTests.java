package org.astratech.gametest;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.VanillaMaterialAdapters;
import org.astratech.material.VanillaMineralAdapters;
import org.astratech.material.VanillaTimberAdapters;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class VanillaMaterialAdaptersGameTests {
    private static final List<String> SPECIES = List.of("oak", "spruce", "birch", "jungle",
            "acacia", "dark_oak", "mangrove", "cherry");

    private VanillaMaterialAdaptersGameTests() {
    }

    @GameTest(template = "empty")
    public static void adaptersContainOnlyReviewedBasicFeedstocks(GameTestHelper helper) {
        Set<String> expected = new HashSet<>(Set.of("quartz", "quartz_block", "amethyst_shard",
                "amethyst_block", "sugar", "diamond", "diamond_block", "ice", "brick", "bricks",
                "terracotta", "glass", "sandstone", "red_sandstone", "stone", "smooth_stone", "stick"));
        for (String species : SPECIES) {
            expected.add(species + "_log");
            expected.add("stripped_" + species + "_log");
            expected.add(species + "_planks");
        }
        Set<String> actual = new HashSet<>();
        for (var group : List.of(VanillaMaterialAdapters.profiles(), VanillaTimberAdapters.profiles(),
                VanillaMineralAdapters.profiles())) {
            for (var profile : group) {
                helper.assertTrue(actual.add(profile.itemId().getPath()), "Duplicate feedstock: " + profile.itemId());
                ItemStack stack = stack(profile.itemId().getPath());
                helper.assertTrue(MaterialProfiles.require(stack).equals(profile.composition())
                                && profile.composition().totalMicrograms() == profile.massMicrograms()
                                && !profile.basis().isBlank() && MaterialProfiles.identity(stack).isEmpty()
                                && MaterialProfiles.purpose(stack) == MaterialProfiles.ProfilePurpose.STRUCTURAL_ONLY
                                && !MaterialProfiles.isRefiningAllowed(stack),
                        "Each basic adapter must retain its explicit structural ledger: " + profile.itemId());
            }
        }
        helper.assertTrue(actual.equals(expected) && actual.size() == 41,
                "Adapters must stay limited to the 41 reviewed raw materials and basic intermediates");
        for (String path : List.of("iron_helmet", "golden_chestplate", "diamond_pickaxe", "bucket", "shears",
                "minecart", "hopper", "spyglass", "oak_boat", "oak_door", "chest", "crafting_table",
                "oak_stairs", "stone_brick_wall", "quartz_stairs", "tinted_glass", "flower_pot")) {
            helper.assertTrue(MaterialProfiles.find(stack(path)).isEmpty(),
                    "Manufactured goods must remain outside the basic material adapter: " + path);
        }
        helper.assertTrue(ledger("sugar").equals(new MaterialComposition(Map.of(
                        "carbon", 144_000_000L, "hydrogen", 22_000_000L, "oxygen", 176_000_000L)))
                        && ledger("diamond").equals(new MaterialComposition(Map.of("carbon", 12_000_000L)))
                        && ledger("ice").equals(new MaterialComposition(Map.of(
                        "hydrogen", 101_888_888_889L, "oxygen", 815_111_111_111L)))
                        && ledger("quartz_block").totalMicrograms() == 2_650_000_000_000L,
                "The retained basic material calibrations must remain unchanged");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedBasicMaterialRecipesConserveEveryElement(GameTestHelper helper) {
        route(helper, "quartz_block", 1, Map.of("quartz", 4));
        route(helper, "amethyst_block", 1, Map.of("amethyst_shard", 4));
        route(helper, "diamond_block", 1, Map.of("diamond", 9));
        route(helper, "diamond", 9, Map.of("diamond_block", 1));
        route(helper, "brick", 1, Map.of("clay_ball", 1));
        route(helper, "bricks", 1, Map.of("brick", 4));
        route(helper, "terracotta", 1, Map.of("clay", 1));
        route(helper, "glass", 1, Map.of("sand", 1));
        route(helper, "glass", 1, Map.of("red_sand", 1));
        route(helper, "sandstone", 1, Map.of("sand", 4));
        route(helper, "red_sandstone", 1, Map.of("red_sand", 4));
        route(helper, "stone", 1, Map.of("cobblestone", 1));
        route(helper, "smooth_stone", 1, Map.of("stone", 1));
        for (String species : SPECIES) {
            route(helper, species + "_planks", 4, Map.of(species + "_log", 1));
            route(helper, species + "_planks", 4, Map.of("stripped_" + species + "_log", 1));
            route(helper, "stick", 4, Map.of(species + "_planks", 2));
            helper.assertTrue(ledger(species + "_log").equals(ledger("oak_log"))
                            && ledger(species + "_log").totalMicrograms() == 700_000_000_000L,
                    "Interchangeable timber uses the declared common gameplay proxy: " + species);
        }
        helper.succeed();
    }

    /** Checks an actual loaded recipe with explicitly selected, calibrated ingredient alternatives. */
    private static void route(GameTestHelper helper, String path, int count, Map<String, Integer> inputs) {
        var recipe = helper.getLevel().getRecipeManager().byKey(id(path)).orElseThrow();
        ItemStack result = recipe.getResultItem(helper.getLevel().registryAccess());
        helper.assertTrue(BuiltInRegistries.ITEM.getKey(result.getItem()).equals(id(path)) && result.getCount() == count,
                "Loaded basic recipe must have the reviewed output: " + path);
        Map<String, Integer> remaining = new HashMap<>(inputs);
        MaterialComposition consumed = MaterialComposition.ZERO;
        for (var ingredient : recipe.getIngredients()) {
            if (ingredient.isEmpty()) continue;
            String match = remaining.keySet().stream().filter(input -> remaining.get(input) > 0)
                    .filter(input -> ingredient.test(stack(input))).findFirst().orElseThrow(
                            () -> new AssertionError("Unexpected ingredient in basic recipe: " + path));
            remaining.compute(match, (key, value) -> value - 1);
            consumed = consumed.plus(ledger(match));
        }
        helper.assertTrue(remaining.values().stream().allMatch(value -> value == 0)
                        && consumed.equals(MaterialProfiles.require(result).times(count)),
                "Loaded basic recipe must conserve every element: " + path);
    }

    private static MaterialComposition ledger(String path) {
        return MaterialProfiles.require(stack(path));
    }

    private static ItemStack stack(String path) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id(path)).orElseThrow());
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.withDefaultNamespace(path);
    }
}
