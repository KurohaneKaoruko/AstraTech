package org.astratech.content.element;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Element identity and available standard material form. Composition and mass belong to the material layer. */
public record Element(int atomicNumber, String symbol, String englishName, String chineseName,
                      ElementPhase phase, ElementOccurrence occurrence, int displayColor,
                      ElementAppearance appearance, ElementForm form) {
    public Element {
        Objects.requireNonNull(symbol);
        Objects.requireNonNull(englishName);
        Objects.requireNonNull(chineseName);
        Objects.requireNonNull(phase);
        Objects.requireNonNull(occurrence);
        Objects.requireNonNull(appearance);
        Objects.requireNonNull(form);
        if (atomicNumber < 1 || atomicNumber > 118 || !symbol.matches("[A-Z][a-z]?")) {
            throw new IllegalArgumentException("Invalid atomic identity: " + atomicNumber + " / " + symbol);
        }
        if (!englishName.matches("[A-Z][a-z]+") || chineseName.isBlank()
                || displayColor < 0 || displayColor > 0xFFFFFF) {
            throw new IllegalArgumentException("Invalid element metadata: " + englishName);
        }
        if (form != ElementForm.REFERENCE && phase != ElementPhase.SOLID) {
            throw new IllegalArgumentException("Interoperable material units must be solid: " + englishName);
        }
    }

    public String materialId() {
        return englishName.toLowerCase(Locale.ROOT);
    }

    /** Historical item ID kept only for recovery of stacks already present in older saves. */
    public String legacyItemId() {
        return materialId() + "_sample";
    }

    public int protonCount() {
        return atomicNumber;
    }

    /** Electron count for the neutral atom; ions have a different count. */
    public int neutralElectronCount() {
        return atomicNumber;
    }

    /** Principal-shell populations; neutron count intentionally remains isotope-specific. */
    public List<Integer> electronShells() {
        return ElementElectronShells.forAtomicNumber(atomicNumber);
    }

    /** These units deliberately retain the vanilla ingot as the canonical ordinary material. */
    public Optional<String> canonicalProviderId() {
        return form == ElementForm.INGOT_UNIT
                ? Optional.of("minecraft:" + materialId() + "_ingot") : Optional.empty();
    }

    /** Includes bismuth: its natural isotope is very long lived, but is not stable. */
    public boolean hasNoStableIsotopes() {
        return atomicNumber == 43 || atomicNumber == 61 || atomicNumber >= 83;
    }

    /** A qualitative notice; this catalogue deliberately does not invent an isotope or half-life. */
    public boolean isShortLivedResearchElement() {
        return atomicNumber == 85 || atomicNumber == 87 || atomicNumber >= 99;
    }
}
