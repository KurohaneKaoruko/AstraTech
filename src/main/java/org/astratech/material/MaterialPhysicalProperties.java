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

    // Nominal solid-density game calibrations, keyed to the 20 °C / 101.325 kPa reference.
    // These constants do not provide a temperature-dependent equation of state.
    public static final long COPPER_GAME_DENSITY_KG_PER_CUBIC_METER = 8_960L;
    public static final long IRON_GAME_DENSITY_KG_PER_CUBIC_METER = 7_874L;
    public static final long GOLD_GAME_DENSITY_KG_PER_CUBIC_METER = 19_320L;

    // 250 × 100 × 90 mm ingot, 25 × 25 × 20 mm shot. 1 kg/m³ = 1 µg/mm³.
    public static final long COPPER_BLOCK_MICROGRAMS = Form.BLOCK.mass(COPPER_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long IRON_BLOCK_MICROGRAMS = Form.BLOCK.mass(IRON_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long GOLD_BLOCK_MICROGRAMS = Form.BLOCK.mass(GOLD_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long COPPER_INGOT_MICROGRAMS = Form.INGOT.mass(COPPER_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long IRON_INGOT_MICROGRAMS = Form.INGOT.mass(IRON_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long GOLD_INGOT_MICROGRAMS = Form.INGOT.mass(GOLD_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long COPPER_NUGGET_EQUIVALENT_MICROGRAMS = Form.NUGGET.mass(COPPER_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long IRON_NUGGET_MICROGRAMS = Form.NUGGET.mass(IRON_GAME_DENSITY_KG_PER_CUBIC_METER);
    public static final long GOLD_NUGGET_MICROGRAMS = Form.NUGGET.mass(GOLD_GAME_DENSITY_KG_PER_CUBIC_METER);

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
        long unitMass = item.form().mass(density);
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
        String unit = "tooltip.astratech.physical.cubic_meters";
        if (exact.compareTo(BigDecimal.ONE) < 0) {
            boolean small = exact.compareTo(BigDecimal.valueOf(1, 3)) < 0;
            exact = exact.movePointRight(small ? 6 : 3);
            unit = small ? "tooltip.astratech.physical.cubic_centimetres" : "tooltip.astratech.physical.litres";
        }
        BigDecimal displayed = exact.round(VOLUME_DISPLAY_PRECISION).stripTrailingZeros();
        Component quantity = Component.translatable(unit,
                displayed.toPlainString());
        return exact.compareTo(displayed) == 0 ? quantity
                : Component.translatable("tooltip.astratech.mass.approximate", quantity);
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    public enum Form {
        BLOCK(1_000_000_000L),
        INGOT(2_250_000L),
        NUGGET(12_500L);

        private final long cubicMillimetres;
        Form(long cubicMillimetres) { this.cubicMillimetres = cubicMillimetres; }
        public long mass(long density) { return Math.multiplyExact(cubicMillimetres, density); }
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
