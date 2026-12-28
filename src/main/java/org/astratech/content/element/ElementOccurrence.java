package org.astratech.content.element;

/** Broad terrestrial occurrence, never a promise of a world-generated ore or survival recipe. */
public enum ElementOccurrence {
    NATURAL("natural"),
    NATURAL_TRACE("natural_trace"),
    MAINLY_SYNTHETIC("mainly_synthetic"),
    SYNTHETIC("synthetic");

    private final String id;

    ElementOccurrence(String id) {
        this.id = id;
    }

    public String translationKey() {
        return "tooltip.astratech.element.occurrence." + id;
    }
}
