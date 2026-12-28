package org.astratech.gametest;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.platform.forge.recipe.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.AstraTech;
import org.astratech.content.electrochemistry.ElectrochemistryMachineContent;
import org.astratech.content.electrochemistry.ElectrochemistryProcess.Stage;
import org.astratech.content.electrochemistry.ElectrochemistryPrototypeMaterials;
import org.astratech.content.electrochemistry.WetElectrolysisContent;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Audit the complete registered bill and the real recipe match for every chemical column. */
@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ElectrochemistryPrototypeGateGameTests {
    private ElectrochemistryPrototypeGateGameTests() { }

    @GameTest(template = "empty")
    public static void completeComponentBillsMatchEverySurvivalStation(GameTestHelper helper) {
        for (Stage stage : Stage.values()) {
            MaterialComposition source = new MaterialComposition(Map.of());
            for (var component : ElectrochemistryPrototypeMaterials.components(stage).entrySet()) {
                ResourceLocation id = ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, component.getKey());
                helper.assertTrue(BuiltInRegistries.ITEM.containsKey(id), "Every billed prototype component actually exists: " + id);
                ItemStack actual = new ItemStack(BuiltInRegistries.ITEM.get(id), component.getValue());
                source = source.plus(MaterialProfiles.require(actual).times(actual.getCount()));
            }
            ItemStack station = new ItemStack(ElectrochemistryMachineContent.item(stage));
            helper.assertTrue(source.equals(ElectrochemistryPrototypeMaterials.bill(stage))
                            && source.equals(MaterialProfiles.require(station))
                            && MaterialProfiles.refiningLedger(station).isEmpty(),
                    "A prototype body contains its complete real component bill and has no refining identity: " + stage);
            var assemblies = helper.getLevel().getRecipeManager().getRecipes().stream()
                    .filter(recipe -> recipe.getResultItem(helper.getLevel().registryAccess()).is(station.getItem())).toList();
            helper.assertTrue(assemblies.size() == 1 && assemblies.get(0).getId().equals(
                                ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, ElectrochemistryPrototypeMaterials.itemPath(stage))),
                        "Each reviewed station has exactly its complete component assembly: " + stage);
        }
        MaterialComposition core = MaterialComposition.ZERO;
        for (var component : Map.of("baked_carbon_anode", 1, "iron_cathode", 1,
                "ceramic_diaphragm", 1, "ceramic_gas_path", 2).entrySet()) {
            ItemStack item = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(
                    AstraTech.MOD_ID, component.getKey())));
            core = core.plus(MaterialProfiles.require(item).times(component.getValue()));
        }
        ItemStack actualCore = WetElectrolysisContent.CELL_CORE.toStack();
        helper.assertTrue(core.equals(MaterialProfiles.require(actualCore)) && core.totalMicrograms() == 2_319_684_000_000L
                        && MaterialProfiles.refiningLedger(actualCore).isEmpty(),
                "The intermediate core preserves all five real parts without becoming a refinable material");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void registeredAssemblyShapesSelectTheIntendedMachineUnambiguously(GameTestHelper helper) {
        Map<Character, String> components = Map.ofEntries(Map.entry('P', "astratech:iron_plate"),
                Map.entry('W', "astratech:copper_wire"), Map.entry('B', "astratech:kiln_bricks"),
                Map.entry('R', "astratech:copper_rod"), Map.entry('I', "minecraft:iron_ingot"),
                Map.entry('V', "astratech:ceramic_vessel_prototype"), Map.entry('A', "astratech:baked_carbon_anode"),
                Map.entry('D', "astratech:ceramic_diaphragm"), Map.entry('G', "astratech:ceramic_gas_path"),
                Map.entry('C', "astratech:iron_cathode"), Map.entry('E', "astratech:diaphragm_cell_core"),
                Map.entry('S', "astratech:controlled_absorber_core"), Map.entry('K', "astratech:glass_cooler"));
        Map<String, List<String>> patterns = new java.util.LinkedHashMap<>(Map.of(
                "component_workstation", List.of("PPP", "WBW", "PBB"),
                "steel_forging_furnace", List.of("PWP", "PWP", "BBB"),
                "uranium_separation_bench", List.of("P R", "PIR"),
                "gravity_separation_bench", List.of("P P", "RIR"),
                "brine_preparation_station", List.of("PWP", "PVP", " W "),
                "diaphragm_cell_core", List.of("GAG", " D ", " C "),
                "diaphragm_electrolyzer", List.of("PWP", "PVP", "WE "),
                "hydrogen_chlorine_absorber", List.of("PWP", "PVP", "WS ")));
        patterns.put("calcite_acid_reactor", List.of("PGP", "PVP", "W W"));
        patterns.put("cell_liquor_carbonator", List.of("W W", "PVP", "PGP"));
        patterns.put("chemical_collector", List.of("PDP", "PVP", "W W"));
        patterns.put("condenser", List.of("PKP", "PVP", "W W"));
        patterns.put("chemical_manifold", List.of("GKG", "P P"));
        patterns.put("filter_housing", List.of("PDP", " V "));
        for (var assembly : patterns.entrySet()) {
            List<ItemStack> grid = new ArrayList<>();
            for (String row : assembly.getValue()) {
                for (char symbol : row.toCharArray()) {
                    grid.add(symbol == ' ' ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(
                            ResourceLocation.parse(components.get(symbol)))));
                }
            }
            CraftingInput input = CraftingInput.of(3, assembly.getValue().size(), grid);
            var matches = helper.getLevel().getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
                    .filter(recipe -> recipe.matches(input, helper.getLevel())).toList();
            ResourceLocation expected = ResourceLocation.fromNamespaceAndPath(AstraTech.MOD_ID, assembly.getKey());
            if (assembly.getKey().equals("chemical_manifold") || assembly.getKey().equals("filter_housing")) {
                ItemStack head = new ItemStack(BuiltInRegistries.ITEM.get(expected));
                MaterialComposition billed = grid.stream().filter(s -> !s.isEmpty()).map(MaterialProfiles::require)
                        .reduce(MaterialComposition.ZERO, MaterialComposition::plus);
                helper.assertTrue(!MaterialProfiles.isUnprofiledPrototype(head) && MaterialProfiles.require(head).equals(billed)
                        && MaterialProfiles.refiningLedger(head).isEmpty(), "A working head retains the entire real bill");
            }
            helper.assertTrue(matches.size() == 1
                            && BuiltInRegistries.ITEM.getKey(matches.get(0)
                                    .assemble(input, helper.getLevel().registryAccess()).getItem()).equals(expected),
                    "The actual loaded crafting manager selects only the intended machine: " + expected + "; matches="
                            + matches.stream().map(recipe -> recipe.getId().toString()).toList());
        }
        helper.succeed();
    }
}
