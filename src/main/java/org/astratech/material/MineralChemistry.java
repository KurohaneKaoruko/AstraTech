package org.astratech.material;

import java.util.Map;

/** Fixed mineral endmembers on the same game-mass scale as the chemistry module. */
public record MineralChemistry(String formula, Map<String, Long> atoms, Map<String, Long> masses) {
    public void register(String name) {
        if (!atoms.keySet().equals(masses.keySet())) throw new IllegalArgumentException(name);
        var id = MaterialDefinitions.identity(name, MaterialKind.COMPOUND, "standard");
        var composition = new MaterialComposition(masses);
        String object = name.equals("sulfur_dioxide") ? "molecule" : "formula_unit";
        MaterialDefinitions.registerCompound(new MaterialFormulaBasis(id, formula, object,
                composition.totalMicrograms(), composition, atoms));
    }
}
