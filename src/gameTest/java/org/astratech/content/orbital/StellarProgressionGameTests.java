package org.astratech.content.orbital;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.AstraTech;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class StellarProgressionGameTests {
    private StellarProgressionGameTests() { }

    @GameTest(template = "empty", batch = "stellar_progression")
    public static void moreSatellitesOnlyExpandTheLocalGrid(GameTestHelper h) {
        for (int sets : new int[] {4, 5, 8, 32, 4_096}) {
            var fleet = new DysonSwarm.Snapshot(sets * 3, sets, sets, sets, -1, -1, -1);
            h.assertTrue(fleet.stage() == DysonSwarm.Stage.GRID && fleet.grids() == sets / 4
                            && fleet.dayFE() == sets * 336 && fleet.nightFE() == sets * 176 + sets / 4 * 192,
                    "Extra collectors must only expand orbital power at " + sets + " sets");
        }
        var uneven = new DysonSwarm.Snapshot(12, 5, 4, 3, -1, -1, -1);
        h.assertTrue(uneven.stage() == DysonSwarm.Stage.SWARM && uneven.grids() == 0 && uneven.nightFE() == 608,
                "The grid needs four complete relay sets, regardless of launch count");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "stellar_progression")
    public static void stellarAssemblyRequiresDeliveredInterstellarCargo(GameTestHelper h) throws IOException {
        Map<String, JsonObject> nodes = new HashMap<>();
        var data = read("technology/nodes.json");
        for (var element : data.getAsJsonArray("nodes")) {
            JsonObject node = element.getAsJsonObject();
            var id = node.get("id").getAsString();
            h.assertTrue(nodes.put(id, node) == null, "Duplicate guide entry " + id);
        }
        requireInputs(h, nodes, "orbital_grid", "orbital_relay");
        requireInputs(h, nodes, "multiplanet_production", "planetary_access");
        requireInputs(h, nodes, "stargate_routes", "planetary_access");
        requireInputs(h, nodes, "interstellar_logistics", "multiplanet_production", "stargate_routes");
        requireInputs(h, nodes, "stellar_orbit_delivery", "interstellar_logistics");
        requireInputs(h, nodes, "dyson_swarm", "orbital_grid", "stellar_orbit_delivery");
        requireInputs(h, nodes, "dyson_sphere", "dyson_swarm", "interstellar_logistics", "stellar_orbit_delivery");
        for (String id : Set.of("dyson_swarm", "dyson_sphere")) {
            var node = nodes.get(id);
            h.assertTrue(node.get("status").getAsString().equals("planned") && !node.has("recipes")
                    && !node.has("structures"), "Stellar construction must not advertise a local recipe");
        }
        for (String locale : Set.of("zh_cn", "en_us")) {
            var lang = read("lang/" + locale + ".json");
            for (var stage : DysonSwarm.Stage.values()) {
                String label = lang.get("dyson.astratech.stage." + stage.id()).getAsString();
                h.assertTrue(!label.isBlank() && !label.contains("戴森") && !label.contains("Dyson"),
                        "Local collectors cannot award stellar construction in " + locale);
            }
        }
        System.out.println("ASTRATECH_STELLAR_ROUTE_PASS planets+gates -> freight -> delivery -> swarm -> sphere");
        h.succeed();
    }

    private static void requireInputs(GameTestHelper h, Map<String, JsonObject> nodes, String id, String... ids) {
        Set<String> required = new HashSet<>();
        for (var element : nodes.get(id).getAsJsonArray("requiresAll")) required.add(element.getAsString());
        for (var input : ids) {
            h.assertTrue(nodes.containsKey(input) && required.contains(input), id + " must require " + input);
        }
    }

    private static JsonObject read(String file) throws IOException {
        try (var stream = AstraTech.class.getResourceAsStream("/assets/astratech/" + file)) {
            if (stream == null) throw new IOException("Missing resource " + file);
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }
}
