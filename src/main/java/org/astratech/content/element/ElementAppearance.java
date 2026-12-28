package org.astratech.content.element;

/** Art direction only. Colours are approximate pixels, not measured spectra or CPK atom colours. */
public enum ElementAppearance {
    METALLIC("metallic"),
    GRAPHITE("graphite"),
    RED_PHOSPHORUS("red_phosphorus"),
    SOLID("solid"),
    COLOURLESS_GAS("colourless_gas"),
    COLOURED_GAS("coloured_gas"),
    LIQUID("liquid"),
    PROTOTYPE("prototype");

    private final String id;

    ElementAppearance(String id) {
        this.id = id;
    }

    public String translationKey() {
        return "tooltip.astratech.element.appearance." + id;
    }
}
