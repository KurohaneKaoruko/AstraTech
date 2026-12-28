package org.astratech.content.chemistry.reactions;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.astratech.material.MaterialLedger;

/** Exact integer-microgram input, product, and byproduct ledgers for a whole-number reaction extent. */
public record ReactionBatch(long reactionUnits, MaterialLedger reactants,
                            List<MaterialLedger> products, List<MaterialLedger> byproducts) {
    public ReactionBatch {
        if (reactionUnits <= 0) {
            throw new IllegalArgumentException("A reaction batch needs a positive whole number of extents");
        }
        Objects.requireNonNull(reactants, "reactants");
        products = List.copyOf(products);
        byproducts = List.copyOf(byproducts);
        products.forEach(product -> Objects.requireNonNull(product, "product ledger"));
        byproducts.forEach(byproduct -> Objects.requireNonNull(byproduct, "byproduct ledger"));
        if (reactants.amountsMicrograms().isEmpty() || (products.isEmpty() && byproducts.isEmpty())) {
            throw new IllegalArgumentException("A reaction batch needs reactants and at least one output ledger");
        }
        requireElementallyBalanced(reactants, outputLedger(products, byproducts));
    }

    /** All product and byproduct ledgers in their declared equation order. */
    public List<MaterialLedger> allOutputLedgers() {
        List<MaterialLedger> outputs = new ArrayList<>(products.size() + byproducts.size());
        outputs.addAll(products);
        outputs.addAll(byproducts);
        return List.copyOf(outputs);
    }

    /** Combined output ledger, retaining every material identity and quantity. */
    public MaterialLedger outputLedger() {
        return outputLedger(products, byproducts);
    }

    private static MaterialLedger outputLedger(List<MaterialLedger> products, List<MaterialLedger> byproducts) {
        MaterialLedger outputs = MaterialLedger.EMPTY;
        for (MaterialLedger product : products) {
            outputs = outputs.plus(product);
        }
        for (MaterialLedger byproduct : byproducts) {
            outputs = outputs.plus(byproduct);
        }
        return outputs;
    }

    private static void requireElementallyBalanced(MaterialLedger input, MaterialLedger output) {
        var inputComposition = input.elementalComposition();
        var outputComposition = output.elementalComposition();
        if (!inputComposition.equals(outputComposition)) {
            throw new IllegalArgumentException("Unbalanced chemical equation: reactants="
                    + inputComposition.elements() + ", products and byproducts="
                    + outputComposition.elements());
        }
    }
}
