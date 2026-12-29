package org.astratech.material;

import java.math.BigDecimal;
import net.minecraft.network.chat.contents.TranslatableContents;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.element.LegacyElementItem;
import org.astratech.content.electrochemistry.GasBatchPackets;
import org.astratech.content.electrochemistry.ThermalWaterPackets;
import org.astratech.content.electrochemistry.WetGasBatchPackets;

/** Uses common-side text APIs only; safe to load on a dedicated server and with a null player. */
public final class MaterialTooltips {
    private static final Set<String> MATERIAL_TAGS = Set.of("ingots", "nuggets", "dusts", "ores",
            "raw_materials", "storage_blocks", "gems", "plates", "rods", "wires", "silicon",
            "stones", "sands", "gravels", "bricks", "coal", "charcoals");
    private static java.util.function.BooleanSupplier detailsKey = () -> false;

    private MaterialTooltips() { }

    public static void setDetailsKey(java.util.function.BooleanSupplier key) {
        detailsKey = java.util.Objects.requireNonNull(key);
    }

    public static void onItemTooltip(ItemTooltipEvent event) {
        append(event.getItemStack(), event.getToolTip(), detailsKey.getAsBoolean());
    }

    public static void append(ItemStack stack, List<Component> tooltip) {
        append(stack, tooltip, false);
    }

    /** The event already contains block/item usage notes. Keep their first action and all warnings. */
    public static void append(ItemStack stack, List<Component> tooltip, boolean detailed) {
        if (stack.isEmpty()) return;
        org.astratech.content.geology.ores.MineralDeposits.hint(stack, tooltip);
        org.astratech.content.geology.NaturalFeedstockProcessing.hint(stack, tooltip);
        org.astratech.content.batteries.LeadAcidManufacturing.hint(stack, tooltip);
        if (BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals("astratech:carbonated_lime_mortar")) {
            tooltip.add(Component.translatable("block.astratech.carbonated_lime_mortar.help"));
        }
        boolean more = !detailed && collapseInstructions(tooltip);
        boolean readings = appendReadings(stack, tooltip, detailed);
        if (!detailed && (more || readings)) {
            tooltip.add(Component.translatable("tooltip.astratech.mass.shift_hint").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static boolean collapseInstructions(List<Component> lines) {
        boolean first = true;
        boolean hidden = false;
        var iterator = lines.iterator();
        while (iterator.hasNext()) {
            if (!(iterator.next().getContents() instanceof TranslatableContents text)) continue;
            String key = text.getKey();
            // Never remove names, lore, durability, progress or other mods' lines.
            if (!(key.startsWith("tooltip.astratech.") || key.startsWith("mineral.astratech.")
                    || key.startsWith("dyson.astratech.hint") || key.equals("message.astratech.water.no_fluid_bridge")
                    || (key.startsWith("block.astratech.") && key.endsWith(".help")))) continue;
            if (key.contains(".invalid") || key.contains(".legacy_recovery") || key.endsWith(".rehouse")) continue;
            if (first) {
                first = false;
                continue;
            }
            iterator.remove();
            hidden = true;
        }
        return hidden;
    }

    private static boolean appendReadings(ItemStack stack, List<Component> tooltip, boolean detailed) {
        if (stack.getItem() instanceof LegacyElementItem || MaterialProfiles.isFunctionalEquipment(stack)) return false;
        if (WetGasBatchPackets.isPacket(stack) && appendWetGas(stack, tooltip, detailed)) return true;
        if (ImpurityMaterials.isImpurity(stack.getItem()) && MaterialStackData.hasCustomData(stack)) {
            var result = org.astratech.content.waterpurification.WaterBatchReadout.append(stack, tooltip, detailed);
            if (result != org.astratech.content.waterpurification.WaterBatchReadout.Result.OTHER) {
                return result == org.astratech.content.waterpurification.WaterBatchReadout.Result.VALID;
            }
            if (appendProcessPacket(stack, tooltip)) return false;
        }
        var profile = MaterialProfiles.find(stack);
        if (profile.isEmpty()) {
            if (MaterialProfiles.isUnprofiledPrototype(stack)) {
                tooltip.add(Component.translatable("tooltip.astratech.prototype.creative_only").withStyle(ChatFormatting.GOLD));
            }
            if (isRelevantMaterial(stack)) {
                tooltip.add(Component.translatable("tooltip.astratech.mass.unknown").withStyle(ChatFormatting.DARK_GRAY));
            }
            return false;
        }
        if (!isMaterialItem(stack)) return false;
        MaterialComposition composition = profile.orElseThrow();
        long unit = composition.totalMicrograms();
        if (detailed || stack.getCount() == 1) {
            tooltip.add(Component.translatable("tooltip.astratech.mass.unit", MassDisplay.format(unit, detailed))
                    .withStyle(ChatFormatting.AQUA));
        }
        if (stack.getCount() > 1) {
            try {
                long total = Math.multiplyExact(unit, stack.getCount());
                tooltip.add(Component.translatable("tooltip.astratech.mass.total", MassDisplay.format(total, detailed))
                        .withStyle(ChatFormatting.AQUA));
            } catch (ArithmeticException overflow) {
                tooltip.add(Component.translatable("tooltip.astratech.mass.overflow").withStyle(ChatFormatting.RED));
                return true;
            }
        }
        if (detailed) {
            appendVanillaMetalProperties(stack, composition, tooltip);
            appendMaterialForms(stack, unit, tooltip);
            appendElementBreakdown(stack, tooltip);
        }
        return true;
    }

    private static boolean appendProcessPacket(ItemStack stack, List<Component> tooltip) {
        try {
            if (ThermalWaterPackets.isPacket(stack)) {
                var batch = ThermalWaterPackets.require(stack);
                tooltip.add(Component.translatable("tooltip.astratech.column.warm_water",
                        MassDisplay.exact(batch.sourceLedger().totalMicrograms()),
                        BigDecimal.valueOf(batch.outputTemperatureMilliKelvin() - 273_150L, 3).toPlainString())
                        .withStyle(ChatFormatting.AQUA));
                return true;
            }
            var batch = GasBatchPackets.require(stack);
            tooltip.add(Component.translatable("tooltip.astratech.column.gas", batch.species().formula(),
                    MassDisplay.exact(batch.massMicrograms())).withStyle(ChatFormatting.LIGHT_PURPLE));
            return true;
        } catch (IllegalArgumentException | ArithmeticException | IllegalStateException invalid) {
            return false;
        }
    }

    private static boolean appendWetGas(ItemStack stack, List<Component> tooltip, boolean detailed) {
        final WetGasBatchPackets.Batch batch;
        try {
            batch = WetGasBatchPackets.require(stack);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return false;
        }
        if (!detailed) {
            tooltip.add(Component.translatable("tooltip.astratech.wet_electrolysis.summary",
                    batch.species().formula(), MassDisplay.compact(batch.ledger().totalMicrograms()))
                    .withStyle(ChatFormatting.AQUA));
            return true;
        }
        tooltip.add(Component.translatable("tooltip.astratech.wet_electrolysis.gas",
                batch.species().formula(), MassDisplay.exact(batch.gasMicrograms())).withStyle(ChatFormatting.LIGHT_PURPLE));
        tooltip.add(Component.translatable("tooltip.astratech.wet_electrolysis.water",
                MassDisplay.exact(batch.waterMicrograms())).withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.astratech.mass.unit", MassDisplay.exact(batch.ledger().totalMicrograms()))
                .withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.astratech.wet_electrolysis.wet_state").withStyle(ChatFormatting.GRAY));
        return true;
    }

    private static void appendVanillaMetalProperties(ItemStack stack, MaterialComposition composition,
                                                     List<Component> tooltip) {
        if (MaterialStackData.has(stack, MaterialComponents.COMPOSITION) || MaterialStackData.has(stack, MaterialComponents.STANDARD_MATTER)
                || MaterialStackData.has(stack, MaterialComponents.IMPURITY_CONTENTS)) {
            return;
        }
        MaterialPhysicalProperties.vanillaMetal(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                .filter(properties -> properties.unitMassMicrograms() == composition.totalMicrograms())
                .ifPresent(properties -> {
                    tooltip.add(Component.translatable("tooltip.astratech.physical.volume",
                                    MaterialPhysicalProperties.formatVolume(properties.unitMassMicrograms(),
                                            properties.densityKgPerCubicMeter()))
                            .withStyle(ChatFormatting.GRAY));
                    tooltip.add(Component.translatable("tooltip.astratech.physical.density",
                                    properties.densityKgPerCubicMeter(), properties.condition().temperatureCelsius(),
                                    properties.condition().pressureKilopascal())
                            .withStyle(ChatFormatting.GRAY));
                });
    }

    private static boolean isMaterialItem(ItemStack stack) {
        return MaterialProfiles.purpose(stack) == MaterialProfiles.ProfilePurpose.TRUSTED_MATERIAL
                || MaterialProfiles.isDynamicMaterialContainer(stack)
                || MaterialStackData.has(stack, MaterialComponents.COMPOSITION)
                || isRelevantMaterial(stack);
    }

    private static void appendMaterialForms(ItemStack stack, long unitMass, List<Component> tooltip) {
        var batch = ImpurityMaterials.contents(stack);
        if (batch.isPresent() && !batch.orElseThrow().amountsMicrograms().isEmpty()) {
            appendLedgerForms(batch.orElseThrow(), unitMass, tooltip);
            return;
        }
        MaterialProfiles.lot(stack).ifPresent(lot ->
                appendLotForms(lot, BigDecimal.ONE, BigDecimal.ONE, tooltip, 0));
    }

    private static void appendLedgerForms(MaterialLedger ledger, long totalMass, List<Component> tooltip) {
        BigDecimal total = BigDecimal.valueOf(totalMass);
        ledger.amountsMicrograms().forEach((lot, amount) ->
                appendLotForms(lot, BigDecimal.valueOf(amount), total, tooltip, 0));
    }

    private static void appendLotForms(MaterialLot lot, BigDecimal numerator, BigDecimal denominator,
                                       List<Component> tooltip, int depth) {
        if (depth > MaterialDefinitions.MAX_LOT_DEPTH) return;
        if (!lot.constituents().amountsMicrograms().isEmpty()) {
            // Constituents describe one batch basis, not the mass held by the parent.
            // Multiply exact fractions along the path and round only at the terminal form.
            BigDecimal childDenominator = denominator.multiply(BigDecimal.valueOf(lot.basisMicrograms()));
            lot.constituents().amountsMicrograms().forEach((child, childMass) ->
                    appendLotForms(child, numerator.multiply(BigDecimal.valueOf(childMass)),
                            childDenominator, tooltip, depth + 1));
            return;
        }
        String form = MaterialDefinitions.formulaBasis(lot.identity()).map(MaterialFormulaBasis::formula)
                .orElseGet(() -> ElementCatalog.all().stream()
                        .filter(element -> element.materialId().equals(lot.identity().materialId().getPath()))
                        .map(Element::symbol).findFirst().orElseGet(() -> MaterialNames.material(lot.identity()).getString()));
        tooltip.add(Component.translatable("tooltip.astratech.material.form_share", form,
                        formatPercent(numerator, denominator))
                .withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private static String formatPercent(BigDecimal numerator, BigDecimal denominator) {
        if (numerator.signum() <= 0 || denominator.signum() <= 0) return "0%";
        BigDecimal percent = numerator.movePointRight(2).divide(denominator, 2, RoundingMode.HALF_UP);
        if (percent.signum() == 0) return "<0.01%";
        if (percent.compareTo(BigDecimal.valueOf(100)) == 0 && numerator.compareTo(denominator) < 0) {
            return ">99.99%";
        }
        return percent.stripTrailingZeros().toPlainString() + "%";
    }

    /** Adds the exact element ledger to client tooltips only while Shift is held. */
    public static void appendElementBreakdown(ItemStack stack, List<Component> tooltip) {
        if (stack.isEmpty() || !isMaterialItem(stack)) return;
        MaterialProfiles.find(stack).ifPresent(composition -> {
            try {
                MaterialComposition total = composition.times(stack.getCount());
                for (Element element : ElementCatalog.all()) {
                    Long mass = total.elements().get(element.materialId());
                    if (mass != null) {
                        tooltip.add(Component.translatable("tooltip.astratech.mass.element",
                                Component.translatable("element.astratech." + element.materialId()),
                                element.symbol(), MassDisplay.exact(mass)).withStyle(ChatFormatting.GRAY));
                    }
                }
            } catch (ArithmeticException exception) {
                tooltip.add(Component.translatable("tooltip.astratech.mass.overflow").withStyle(ChatFormatting.RED));
            }
        });
    }

    private static boolean isRelevantMaterial(ItemStack stack) {
        if (MaterialStackData.has(stack, MaterialComponents.COMPOSITION)) {
            return true;
        }
        return stack.getTags().anyMatch(tag -> {
            if (!tag.location().getNamespace().equals("c")) {
                return false;
            }
            String path = tag.location().getPath();
            int separator = path.indexOf('/');
            return MATERIAL_TAGS.contains(separator < 0 ? path : path.substring(0, separator));
        });
    }
}
