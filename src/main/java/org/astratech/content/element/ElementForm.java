package org.astratech.content.element;

/** Explicit interoperability units. An elemental identity alone never implies a form or amount. */
public enum ElementForm {
    REFERENCE(1),
    INGOT_UNIT(64),
    GENERAL_SILICON(64);

    private final int maxStackSize;

    ElementForm(int maxStackSize) {
        this.maxStackSize = maxStackSize;
    }

    public int maxStackSize() {
        return maxStackSize;
    }
}
