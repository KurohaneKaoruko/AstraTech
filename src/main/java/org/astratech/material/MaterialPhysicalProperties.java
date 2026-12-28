package org.astratech.material;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Central game-scale mass and condition-keyed density constants for physical material items. */
public final class MaterialPhysicalProperties {
    public static final long MICROGRAMS_PER_KILOGRAM = 1_000_000_000L;
    public static final ReferenceCondition STANDARD_REFERENCE = new ReferenceCondition(293_150, 101_325);

    /*
     * Game calibrations are deliberately separate from measured reference densities in the research notes.
     * Keep metal recipe/mass balancing here so item profiles, physical tooltips and process recipes share
     * one source of truth. Density rows are keyed by both temperature and pressure; missing states are unknown.
     */
    public static final long COPPER_GAME_DENSITY_KG_PER_CUBIC_METER = 9_072L;
    public static final long IRON_GAME_DENSITY_KG_PER_CUBIC_METER = 7_857L;
    public static final long GOLD_GAME_DENSITY_KG_PER_CUBIC_METER = 19_440L;

    public static final long COPPER_BLOCK_MICROGRAMS = massForCubicMeter(COPPER_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long IRON_BLOCK_MICROGRAMS = massForCubicMeter(IRON_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long GOLD_BLOCK_MICROGRAMS = massForCubicMeter(GOLD_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long COPPER_INGOT_MICROGRAMS = COPPER_BLOCK_MICROGRAMS / 9;
    public static final long IRON_INGOT_MICROGRAMS = IRON_BLOCK_MICROGRAMS / 9;
    public static final long GOLD_INGOT_MICROGRAMS = GOLD_BLOCK_MICROGRAMS / 9;
    public static final long COPPER_NUGGET_EQUIVALENT_MICROGRAMS = COPPER_BLOCK_MICROGRAMS / 81;
    public static final long IRON_NUGGET_MICROGRAMS = IRON_BLOCK_MICROGRAMS / 81;
    public static final long GOLD_NUGGET_MICROGRAMS = GOLD_BLOCK_MICROGRAMS / 81;

    private static final MathContext VOLUME_DISPLAY_PRECISION = new MathContext(6, RoundingMode.HALF_UP);
    private static final Map<ReferenceCondition, Map<String, Long>> DENSITIES_KG_PER_CUBIC_METER = Map.of(
            STANDARD_REFERENCE, Map.of(
                    "copper", COPPER_GAME_DENSITY_KG_PER_CUBIC_METER,
                    "iron", IRON_GAME_DENSITY_KG_PER_CUBIC_METER,
                    "gold", GOLD_GAME_DENSITY_KG_PER_CUBIC_METER));
    private static final Map<ResourceLocation, ItemForm> VANILLA_METAL_ITEMS = Map.of(
            id("minecraft:copper_block"), new ItemForm("copper", Form.BLOCK),
            id("minecraft:copper_ingot"), new ItemForm("copper", Form.INGOT),
            id("minecraft:iron_block"), new ItemForm("iron", Form.BLOCK),
            id("minecraft:iron_ingot"), new ItemForm("iron", Form.INGOT),
            id("minecraft:iron_nugget"), new ItemForm("iron", Form.NUGGET),
            id("minecraft:gold_block"), new ItemForm("gold", Form.BLOCK),
            id("minecraft:gold_ingot"), new ItemForm("gold", Form.INGOT),
            id("minecraft:gold_nugget"), new ItemForm("gold", Form.NUGGET));

    private MaterialPhysicalProperties() {
    }

    public static Optional<MetalItem> vanillaMetal(ResourceLocation itemId) {
        ItemForm item = VANILLA_METAL_ITEMS.get(itemId);
        if (item == null) {
            return Optional.empty();
        }
        Long density = densityKgPerCubicMeter(item.materialId(), STANDARD_REFERENCE).orElse(null);
        if (density == null) {
            return Optional.empty();
        }
        long blockMass = massForCubicMeter(density);
        long denominator = item.form() == Form.BLOCK ? 1 : item.form() == Form.INGOT ? 9 : 81;
        long unitMass = blockMass / denominator;
        if (blockMass % denominator != 0) {
            throw new IllegalStateException("Metal calibration cannot be divided into vanilla forms: " + item.materialId());
        }
        return Optional.of(new MetalItem(item.materialId(), item.form(), unitMass, density, STANDARD_REFERENCE));
    }

    /** Returns only a density explicitly registered for this exact reference state; no interpolation is implied. */
    public static Optional<Long> densityKgPerCubicMeter(String materialId, ReferenceCondition condition) {
        return Optional.ofNullable(DENSITIES_KG_PER_CUBIC_METER.getOrDefault(condition, Map.of()).get(materialId));
    }

    public static Component formatVolume(long massMicrograms, long densityKgPerCubicMeter) {
        if (massMicrograms <= 0 || densityKgPerCubicMeter <= 0) {
            throw new IllegalArgumentException("Volume needs positive mass and density");
        }
        BigDecimal exact = BigDecimal.valueOf(massMicrograms).divide(
                BigDecimal.valueOf(densityKgPerCubicMeter).multiply(BigDecimal.valueOf(MICROGRAMS_PER_KILOGRAM)),
                MathContext.DECIMAL128);
        BigDecimal displayed = exact.round(VOLUME_DISPLAY_PRECISION).stripTrailingZeros();
        Component quantity = Component.translatable("tooltip.astratech.physical.cubic_meters",
                displayed.toPlainString());
        return exact.compareTo(displayed) == 0 ? quantity
                : Component.translatable("tooltip.astratech.mass.approximate", quantity);
    }

    private static long massForCubicMeter(long densityKgPerCubicMeter) {
        return Math.multiplyExact(densityKgPerCubicMeter, MICROGRAMS_PER_KILOGRAM);
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    public enum Form {
        BLOCK,
        INGOT,
        NUGGET
    }

    public record ReferenceCondition(int temperatureMilliKelvin, int pressurePascal) {
        public ReferenceCondition {
            if (temperatureMilliKelvin <= 0 || pressurePascal <= 0) {
                throw new IllegalArgumentException("A material reference condition needs positive temperature and pressure");
            }
        }

        public String temperatureCelsius() {
            return BigDecimal.valueOf((long) temperatureMilliKelvin - 273_150L, 3)
                    .stripTrailingZeros().toPlainString();
        }

        public String pressureKilopascal() {
            return BigDecimal.valueOf(pressurePascal, 3).stripTrailingZeros().toPlainString();
        }
    }

    public record MetalItem(String materialId, Form form, long unitMassMicrograms,
                            long densityKgPerCubicMeter, ReferenceCondition condition) {
        public MetalItem {
            if (materialId == null || form == null || unitMassMicrograms <= 0
                    || densityKgPerCubicMeter <= 0 || condition == null) {
                throw new IllegalArgumentException("Invalid vanilla metal physical profile");
            }
        }
    }

    private record ItemForm(String materialId, Form form) {
    }
}
