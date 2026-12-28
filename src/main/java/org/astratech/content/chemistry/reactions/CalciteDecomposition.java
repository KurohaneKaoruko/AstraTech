package org.astratech.content.chemistry.reactions;

import java.util.List;
import org.astratech.content.chemistry.CalciteLimeKilnMaterials;
import org.astratech.content.chemistry.StoichiometricTerm;

/** Callable calcite decomposition definition: CaCO3 -> CaO + CO2. */
public final class CalciteDecomposition {
    public static final MolarMassProvider MOLAR_MASSES = MolarMassProvider.registeredCompounds();
    public static final ChemicalReactionDefinition REACTION = new ChemicalReactionDefinition(
            List.of(new StoichiometricTerm(CalciteLimeKilnMaterials.CALCIUM_CARBONATE, 1L)),
            List.of(new StoichiometricTerm(CalciteLimeKilnMaterials.CALCIUM_OXIDE, 1L)),
            List.of(new StoichiometricTerm(CalciteLimeKilnMaterials.CARBON_DIOXIDE, 1L)));

    static {
        REACTION.requireBalanced(MOLAR_MASSES);
    }

    private CalciteDecomposition() {
    }

    /** Returns exact reactant, product, and CO2 byproduct ledgers for a whole-number batch. */
    public static ReactionBatch batch(long reactionUnits) {
        return REACTION.batch(reactionUnits, MOLAR_MASSES);
    }
}
