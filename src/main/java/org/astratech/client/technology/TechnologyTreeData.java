package org.astratech.client.technology;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/** Loads the generated, player-facing capability DAG. There is deliberately no Java node catalogue. */
public final class TechnologyTreeData {
    public static final ResourceLocation RESOURCE = ResourceLocation.fromNamespaceAndPath(
            "astratech", "technology/nodes.json");

    private final List<TechnologyNode> nodes;
    private final Map<String, TechnologyNode> nodesById;
    private final Map<String, TechnologyStructure> structuresById;
    private final List<String> branches;
    private final List<String> eras;
    private final String scope;
    private final String dependencySemantics;
    private final String loadError;

    private TechnologyTreeData(List<TechnologyNode> nodes, List<TechnologyStructure> structures,
                               String scope, String dependencySemantics,
                               List<String> eraOrder, String loadError) {
        this.nodes = List.copyOf(nodes);
        Map<String, TechnologyNode> index = new LinkedHashMap<>();
        LinkedHashSet<String> branchIds = new LinkedHashSet<>();
        LinkedHashSet<String> eraIds = new LinkedHashSet<>(eraOrder);
        for (TechnologyNode node : nodes) {
            index.putIfAbsent(node.id(), node);
            branchIds.add(node.branch());
            eraIds.add(node.stage());
        }
        nodesById = Collections.unmodifiableMap(index);
        Map<String, TechnologyStructure> structureIndex = new LinkedHashMap<>();
        for (TechnologyStructure structure : structures) {
            structureIndex.putIfAbsent(structure.id(), structure);
        }
        structuresById = Collections.unmodifiableMap(structureIndex);
        branches = List.copyOf(branchIds);
        eras = List.copyOf(eraIds);
        this.scope = scope;
        this.dependencySemantics = dependencySemantics;
        this.loadError = loadError;
    }

    public static TechnologyTreeData load(ResourceManager resourceManager) {
        Optional<Resource> resource = resourceManager.getResource(RESOURCE);
        if (resource.isEmpty()) {
            return unavailable("missing");
        }

        try (Reader reader = new InputStreamReader(resource.get().open(), StandardCharsets.UTF_8)) {
            JsonElement rootElement = JsonParser.parseReader(reader);
            if (!rootElement.isJsonObject()) {
                return unavailable("invalid");
            }

            JsonObject root = rootElement.getAsJsonObject();
            JsonArray nodeArray = array(root, "nodes");
            List<TechnologyNode> nodes = new ArrayList<>(nodeArray.size());
            boolean english = Minecraft.getInstance().getLanguageManager().getSelected().startsWith("en_");
            boolean primitive = org.astratech.content.primitive.PrimitiveStartConfig.enabled();
            for (JsonElement element : nodeArray) {
                if (element.isJsonObject()) {
                    JsonObject object = element.getAsJsonObject();
                    if (!primitive && object.has("primitiveOnly") && object.get("primitiveOnly").getAsBoolean()) continue;
                    if (primitive && object.has("primitiveStart") && object.get("primitiveStart").isJsonObject()) {
                        var opening = object.getAsJsonObject("primitiveStart");
                        for (String key : List.of("inputs", "outputs", "equipment", "notes", "recipes", "en", "requiresAll", "requiresAny")) {
                            if (opening.has(key)) object.add(key, opening.get(key));
                        }
                    }
                    TechnologyNode node = parseNode(object, english);
                    if (!node.id().equals("unknown")) {
                        nodes.add(node);
                    }
                }
            }
            if (nodes.isEmpty()) {
                return unavailable("empty");
            }
            return new TechnologyTreeData(nodes, structures(root), string(root, "scope", ""),
                    string(root, "dependencySemantics", ""), strings(root, root.has("chapterOrder") ? "chapterOrder" : "eraOrder"), "");
        } catch (IOException | RuntimeException exception) {
            return unavailable("invalid");
        }
    }

    private static TechnologyNode parseNode(JsonObject object, boolean english) {
        String id = string(object, "id", "");
        String name = firstString(object, id, "name", "Name", "名称");
        String era = string(object, "chapter", string(object, "era", "unknown"));
        // TechnologyNode's existing display-group slot carries the source chapter or era. It is never an unlock gate.
        String englishName = string(object, "name_en", name);
        JsonObject details = english && object.has("en") && object.get("en").isJsonObject() ? object.getAsJsonObject("en") : object;
        return new TechnologyNode(id, english ? englishName : name, englishName,
                string(object, "branch", "unknown"), era,
                string(object, "status", "planned"), string(object, "designState", ""),
                strings(object, "requiresAll"), stringGroups(object, "requiresAny"),
                strings(details, "inputs"), strings(details, "outputs"), strings(details, "equipment"),
                string(details, "notes", ""), strings(object, "recipes"), strings(object, "structures"));
    }

    private static List<TechnologyStructure> structures(JsonObject root) {
        List<TechnologyStructure> structures = new ArrayList<>();
        for (JsonElement element : array(root, "structures")) {
            if (!element.isJsonObject()) continue;
            JsonObject object = element.getAsJsonObject();
            List<List<String>> layers = new ArrayList<>();
            for (JsonElement layer : array(object, "layers")) {
                List<String> rows = new ArrayList<>();
                if (layer.isJsonArray()) {
                    for (JsonElement row : layer.getAsJsonArray()) {
                        if (row.isJsonPrimitive() && row.getAsJsonPrimitive().isString()) rows.add(row.getAsString());
                    }
                }
                if (!rows.isEmpty()) layers.add(List.copyOf(rows));
            }
            JsonObject mappingObject = object.has("mapping") && object.get("mapping").isJsonObject()
                    ? object.getAsJsonObject("mapping") : new JsonObject();
            Map<String, String> mapping = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : mappingObject.entrySet()) {
                JsonElement value = entry.getValue();
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                    mapping.put(entry.getKey(), value.getAsString());
                }
            }
            try {
                structures.add(new TechnologyStructure(string(object, "id", "unknown"),
                        string(object, "name", ""), string(object, "name_en", ""), layers, mapping));
            } catch (IllegalArgumentException ignored) {
                // An invalid optional schematic does not prevent the rest of the tree from loading.
            }
        }
        return List.copyOf(structures);
    }

    private static TechnologyTreeData unavailable(String reason) {
        return new TechnologyTreeData(List.of(), List.of(), "", "", List.of(), reason);
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? element.getAsString() : fallback;
    }

    private static String firstString(JsonObject object, String fallback, String... keys) {
        for (String key : keys) {
            String value = string(object, key, "");
            if (!value.isBlank()) {
                return value;
            }
        }
        return fallback;
    }

    private static List<String> strings(JsonObject object, String key) {
        List<String> values = new ArrayList<>();
        for (JsonElement element : array(object, key)) {
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                values.add(element.getAsString());
            }
        }
        return List.copyOf(values);
    }

    private static List<List<String>> stringGroups(JsonObject object, String key) {
        List<List<String>> groups = new ArrayList<>();
        for (JsonElement group : array(object, key)) {
            if (group.isJsonArray()) {
                List<String> values = new ArrayList<>();
                for (JsonElement element : group.getAsJsonArray()) {
                    if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                        values.add(element.getAsString());
                    }
                }
                groups.add(List.copyOf(values));
            }
        }
        return List.copyOf(groups);
    }

    public List<TechnologyNode> nodes() {
        return nodes;
    }

    public Optional<TechnologyNode> node(String id) {
        return Optional.ofNullable(nodesById.get(id));
    }

    public Map<String, TechnologyNode> nodesById() {
        return nodesById;
    }

    public Map<String, TechnologyStructure> structuresById() {
        return structuresById;
    }

    public List<String> branches() {
        return branches;
    }

    public List<String> eras() {
        return eras;
    }

    public String scope() {
        return scope;
    }

    public String dependencySemantics() {
        return dependencySemantics;
    }

    public String loadError() {
        return loadError;
    }

    public boolean isAvailable() {
        return !nodes.isEmpty();
    }
}
