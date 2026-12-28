package org.astratech.client.technology;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Stable dependency layers. A later prerequisite always places its consumer in a later column. */
public final class TechnologyGraphLayout {
    public record Cell(int column, int row) { }
    public record Result(Map<String, Cell> cells, int columns, int rows) {
        public Result { cells = Map.copyOf(cells); }
    }

    private TechnologyGraphLayout() { }

    public static Result arrange(List<TechnologyNode> nodes) {
        Map<String, TechnologyNode> index = new LinkedHashMap<>();
        for (var node : nodes) {
            if (index.putIfAbsent(node.id(), node) != null) throw new IllegalArgumentException("Duplicate technology " + node.id());
        }
        Map<String, Integer> depths = new HashMap<>();
        for (var node : nodes) depth(node, index, depths, new HashSet<>());
        int columns = depths.values().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1;
        Map<String, Cell> cells = new LinkedHashMap<>();
        int rows = 0;
        for (int column = 0; column < columns; column++) {
            List<TechnologyNode> layer = new ArrayList<>();
            for (var node : nodes) if (depths.get(node.id()) == column) layer.add(node);
            // Prefer the predecessor's lane, then preserve source ordering on ties.
            layer.sort(java.util.Comparator.comparingDouble(node -> parents(node).stream().filter(cells::containsKey)
                    .mapToInt(id -> cells.get(id).row()).average().orElse(0)));
            for (int row = 0; row < layer.size(); row++) cells.put(layer.get(row).id(), new Cell(column, row));
            rows = Math.max(rows, layer.size());
        }
        return new Result(cells, columns, rows);
    }

    public static List<String> parents(TechnologyNode node) {
        List<String> parents = new ArrayList<>(node.requiresAll());
        node.requiresAny().forEach(parents::addAll);
        return List.copyOf(parents);
    }

    private static int depth(TechnologyNode node, Map<String, TechnologyNode> index,
                             Map<String, Integer> depths, Set<String> path) {
        Integer known = depths.get(node.id());
        if (known != null) return known;
        if (!path.add(node.id())) throw new IllegalArgumentException("Cyclic technology dependency " + node.id());
        int result = 0;
        for (String parent : parents(node)) if (index.containsKey(parent)) {
            result = Math.max(result, depth(index.get(parent), index, depths, path) + 1);
        }
        path.remove(node.id());
        depths.put(node.id(), result);
        return result;
    }
}
