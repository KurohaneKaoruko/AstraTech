package org.astratech.content.processing;

import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialKind;

/** Immutable multi-output material contract shared by machine-specific recipes. */
public record MaterialProcessDefinition(ResourceLocation id, MaterialLedger input,
                                        List<MaterialLedger> outputs, MaterialProcessAudit.Rule rule,
                                        int durationTicks) {
    public MaterialProcessDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(input, "input");
        outputs = List.copyOf(outputs);
        Objects.requireNonNull(rule, "rule");
        if (outputs.isEmpty() || durationTicks < 1 || durationTicks > 72000) {
            throw new IllegalArgumentException("A process definition needs outputs and a duration in 1..72000 ticks");
        }
        MaterialProcessAudit.requireConserved(input, outputs, rule);
    }

    /**
     * Builds an exact fixed batch from integer mole coefficients for explicitly registered compounds.
     * Core formulaBasisMicrograms is the reviewed micrograms-per-mole basis used by its compound catalog.
     * Mixtures, elements, unknown compounds, noninteger extents, and overflow are rejected without rounding.
     */
    public static MaterialProcessDefinition fromMolarRatios(ResourceLocation id,
                                                            Map<MaterialIdentity, Long> inputMoles,
                                                            List<Map<MaterialIdentity, Long>> outputMoles,
                                                            MaterialProcessAudit.Rule rule, int durationTicks) {
        MaterialLedger input = ledgerFromMoles(inputMoles);
        List<MaterialLedger> outputs = outputMoles.stream().map(MaterialProcessDefinition::ledgerFromMoles).toList();
        return new MaterialProcessDefinition(id, input, outputs, rule, durationTicks);
    }

    public static MaterialLedger ledgerFromMoles(Map<MaterialIdentity, Long> moles) {
        if (moles == null || moles.isEmpty()) {
            throw new IllegalArgumentException("A stoichiometric side needs at least one compound");
        }
        java.util.TreeMap<MaterialLot, Long> lots = new java.util.TreeMap<>(
                java.util.Comparator.comparing(MaterialLot::stableKey));
        for (Map.Entry<MaterialIdentity, Long> entry : moles.entrySet()) {
            MaterialIdentity identity = entry.getKey();
            Long coefficient = entry.getValue();
            if (identity == null || coefficient == null || coefficient <= 0 || identity.kind() != MaterialKind.COMPOUND) {
                throw new IllegalArgumentException("Molar process ratios require positive integer moles of known compounds");
            }
            long microgramsPerMole = MaterialDefinitions.formulaBasisMicrograms(identity).orElseThrow(() ->
                    new IllegalArgumentException("Core has no exact molar basis for " + identity.key()));
            long amountMicrograms = Math.multiplyExact(microgramsPerMole, coefficient);
            lots.merge(MaterialLot.fixed(identity), amountMicrograms, Math::addExact);
        }
        return MaterialLedger.of(lots);
    }

    /** Deterministic persisted fingerprint; a datapack definition change invalidates unpaid progress. */
    public CompoundTag fingerprint() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", id.toString());
        tag.putString("Rule", rule.name());
        tag.putInt("Duration", durationTicks);
        tag.putString("Input", ledgerKey(input));
        tag.putInt("OutputCount", outputs.size());
        for (int index = 0; index < outputs.size(); index++) {
            tag.putString("Output" + index, ledgerKey(outputs.get(index)));
        }
        return tag;
    }

    private static String ledgerKey(MaterialLedger ledger) {
        StringBuilder key = new StringBuilder();
        ledger.amountsMicrograms().forEach((lot, amount) -> key.append(lot.stableKey()).append('=').append(amount).append(';'));
        return key.toString();
    }
}
