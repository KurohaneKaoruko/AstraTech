package org.astratech.client.technology;

import java.util.List;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** A player-facing layer diagram copied from the verified machine structure contract. */
public record TechnologyStructure(String id, String name, String nameEn,
                                  List<List<String>> layers, Map<String, String> mapping) {
    public TechnologyStructure {
        id = valueOr(id, "unknown");
        name = valueOr(name, id);
        nameEn = valueOr(nameEn, name);
        layers = layers.stream().map(List::copyOf).toList();
        mapping = Collections.unmodifiableMap(new LinkedHashMap<>(mapping));
        if (layers.isEmpty() || layers.stream().anyMatch(List::isEmpty)) {
            throw new IllegalArgumentException("A technology structure must contain nonempty layers: " + id);
        }
        int width = layers.get(0).get(0).length();
        if (width == 0 || layers.stream().flatMap(List::stream).anyMatch(row -> row.length() != width)) {
            throw new IllegalArgumentException("Technology structure layers must be rectangular: " + id);
        }
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
