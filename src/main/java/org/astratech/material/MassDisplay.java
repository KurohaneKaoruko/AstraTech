package org.astratech.material;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import net.minecraft.network.chat.Component;

/** Formatting only. All calculations and stored quantities stay in integer micrograms. */
public final class MassDisplay {
    private static final MathContext SHORT = new MathContext(6, RoundingMode.HALF_UP);
    private static final String[] KEYS = {"micrograms", "milligrams", "grams", "kilograms", "tonnes"};
    private static final String[] SYMBOLS = {"µg", "mg", "g", "kg", "t"};

    private MassDisplay() { }

    private static int unit(long amount) {
        int unit = 0;
        while (amount >= 1_000 && unit < KEYS.length - 1) {
            unit++;
            amount /= 1_000;
        }
        return unit;
    }

    public static Component compact(long micrograms) { return format(micrograms, false); }
    public static Component exact(long micrograms) { return format(micrograms, true); }

    public static String exactText(long micrograms) {
        int unit = unit(micrograms);
        return BigDecimal.valueOf(micrograms, unit * 3).stripTrailingZeros().toPlainString() + " " + SYMBOLS[unit];
    }

    public static Component format(long micrograms, boolean precise) {
        int unit = unit(micrograms);
        BigDecimal amount = BigDecimal.valueOf(micrograms, unit * 3).stripTrailingZeros();
        BigDecimal shown = precise || amount.scale() <= 0 ? amount : amount.round(SHORT).stripTrailingZeros();
        boolean rounded = amount.compareTo(shown) != 0;
        if (unit < KEYS.length - 1 && shown.compareTo(BigDecimal.valueOf(1_000)) >= 0) {
            unit++;
            shown = shown.movePointLeft(3).stripTrailingZeros();
        }
        Component quantity = Component.translatable("tooltip.astratech.mass." + KEYS[unit], shown.toPlainString());
        return rounded ? Component.translatable("tooltip.astratech.mass.approximate", quantity) : quantity;
    }
}
