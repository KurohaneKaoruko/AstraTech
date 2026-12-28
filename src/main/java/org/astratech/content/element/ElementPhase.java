package org.astratech.content.element;

/** Reference conditions: 20 degrees Celsius and 101.325 kPa; not a dynamic world simulation. */
public enum ElementPhase {
    SOLID("solid"),
    LIQUID("liquid"),
    GAS("gas"),
    PREDICTED_SOLID("predicted_solid"),
    UNKNOWN("unknown");

    private final String id;

    ElementPhase(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public String translationKey() {
        return "tooltip.astratech.element.phase." + id;
    }

    public boolean hasMeasuredBulkPhase() {
        return this == SOLID || this == LIQUID || this == GAS;
    }
}
