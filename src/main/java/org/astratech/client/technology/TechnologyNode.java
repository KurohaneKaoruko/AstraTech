package org.astratech.client.technology;

import java.util.List;

/** A single capability entry read from the generated technology tree resource. */
public record TechnologyNode(
        String id,
        String name,
        String nameEn,
        String branch,
        String stage,
        String status,
        String designState,
        List<String> requiresAll,
        List<List<String>> requiresAny,
        List<String> inputs,
        List<String> outputs,
        List<String> equipment,
        String notes,
        List<String> recipeIds,
        List<String> structureIds) {

    public TechnologyNode(String id, String name, String nameEn, String branch, String stage,
                          String status, String designState, List<String> requiresAll,
                          List<List<String>> requiresAny, List<String> inputs,
                          List<String> outputs, List<String> equipment, String notes) {
        this(id, name, nameEn, branch, stage, status, designState, requiresAll,
                requiresAny, inputs, outputs, equipment, notes, List.of(), List.of());
    }

    public TechnologyNode {
        id = valueOr(id, "unknown");
        name = valueOr(name, id);
        nameEn = valueOr(nameEn, "");
        branch = valueOr(branch, "unknown");
        stage = valueOr(stage, "unknown");
        status = valueOr(status, "planned");
        designState = valueOr(designState, "");
        requiresAll = List.copyOf(requiresAll);
        requiresAny = requiresAny.stream().map(List::copyOf).toList();
        inputs = List.copyOf(inputs);
        outputs = List.copyOf(outputs);
        equipment = List.copyOf(equipment);
        notes = valueOr(notes, "");
        recipeIds = List.copyOf(recipeIds);
        structureIds = List.copyOf(structureIds);
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
