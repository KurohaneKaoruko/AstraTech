package org.astratech.content.geology;


import org.astratech.material.MaterialStackData;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialNames;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMatterComponent;

/**
 * Read-only field-prospecting result for a fixed-grade geological sample.
 *
 * <p>The result intentionally reports only information already declared by the
 * source batch. It never estimates a deposit from an item name, a tag, or a
 * block position, and it never changes the sample stack. A future field tool or
 * manual can consume this contract without creating a second material ledger.</p>
 */
public final class GeologyProspectingDiagnostics {
    public enum Status {
        EMPTY_INPUT,
        UNSUPPORTED_ITEM,
        CORRUPT_LEDGER,
        KNOWN_SOURCE
    }

    /** Immutable evidence that can be displayed by a prospecting screen or tutorial. */
    public record Report(
            Status status,
            Optional<ResourceLocation> itemId,
            Optional<ResourceLocation> sourceId,
            Optional<MaterialIdentity> targetMineral,
            Optional<MaterialIdentity> gangue,
            int sampleCount,
            int gradeBasisPoints,
            long totalMicrograms,
            long targetMineralMicrograms,
            long gangueMicrograms,
            Optional<GeologyOreSourceBatch.WorldgenSource> worldgenSource) {

        public Report {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(sourceId, "sourceId");
            Objects.requireNonNull(targetMineral, "targetMineral");
            Objects.requireNonNull(gangue, "gangue");
            Objects.requireNonNull(worldgenSource, "worldgenSource");
            if (sampleCount < 0 || gradeBasisPoints < 0 || gradeBasisPoints > 10_000 || totalMicrograms < 0
                    || targetMineralMicrograms < 0 || gangueMicrograms < 0) {
                throw new IllegalArgumentException("Prospecting measurements cannot be negative");
            }
            if (Math.addExact(targetMineralMicrograms, gangueMicrograms) != totalMicrograms) {
                throw new IllegalArgumentException("Prospecting child masses must balance the source mass");
            }
            if (status == Status.KNOWN_SOURCE) {
                if (sampleCount <= 0 || itemId.isEmpty() || sourceId.isEmpty()
                        || targetMineral.isEmpty() || gangue.isEmpty()
                        || gradeBasisPoints <= 0 || totalMicrograms <= 0) {
                    throw new IllegalArgumentException("A known source requires complete positive evidence");
                }
            } else if (sampleCount != 0 || gradeBasisPoints != 0 || totalMicrograms != 0
                    || targetMineralMicrograms != 0 || gangueMicrograms != 0
                    || sourceId.isPresent() || targetMineral.isPresent() || gangue.isPresent()
                    || worldgenSource.isPresent()) {
                throw new IllegalArgumentException("An unusable prospecting result cannot expose source quantities");
            }
        }

        public boolean usable() {
            return status == Status.KNOWN_SOURCE;
        }

        /** Stable text for logs and diagnostics; callers may translate the fields separately. */
        public String summary() {
            if (!usable()) {
                return "status=" + status + "; item=" + itemId.map(ResourceLocation::toString).orElse("none");
            }
            String worldgen = worldgenSource.map(source -> "; y=" + source.minimumY() + ".." + source.maximumY()
                    + "; rarity=1/" + source.rarityDenominator()).orElse("; worldgen=unreviewed");
            return "status=KNOWN_SOURCE; source=" + sourceId.orElseThrow()
                    + "; samples=" + sampleCount
                    + "; grade_bp=" + gradeBasisPoints
                    + "; target_ug=" + targetMineralMicrograms
                    + "; gangue_ug=" + gangueMicrograms + worldgen;
        }
    }

    private GeologyProspectingDiagnostics() {
    }

    /** Inspects a stack without mutating it or accepting a name/tag as a source contract. */
    public static Report inspect(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return unusable(Status.EMPTY_INPUT, Optional.empty());
        }

        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!(stack.getItem() instanceof GeologyOreBlockItem oreItem)) {
            return unusable(Status.UNSUPPORTED_ITEM, Optional.of(itemId));
        }

        try {
            GeologyOreSourceBatch source = oreItem.sourceBatch();
            int count = stack.getCount();
            MaterialLedger parent = oreItem.materialLedger(stack);
            MaterialLedger children = oreItem.constituents(stack);
            if (!MaterialStackData.hasOnly(stack, MaterialComponents.STANDARD_MATTER)
                    || MaterialProfiles.lot(stack).filter(source.oreLot()::equals).isEmpty()
                    || !parent.equals(source.materialLedger(count))
                    || !children.equals(source.childLedger(count))
                    || !MaterialProfiles.require(stack).times(count).equals(children.elementalComposition())) {
                return unusable(Status.CORRUPT_LEDGER, Optional.of(itemId));
            }
            return known(itemId, source, count);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            // A partially edited component or stale source is evidence of an invalid sample,
            // never permission to infer a new composition.
            return unusable(Status.CORRUPT_LEDGER, Optional.of(itemId));
        }
    }

    /** Displays field evidence on the existing ore item, with no new tool or sample consumption. */
    public static void appendTooltip(ItemStack stack, List<Component> tooltip, boolean advanced) {
        Report report = inspect(stack);
        if (!report.usable()) {
            if (report.status() == Status.CORRUPT_LEDGER) {
                tooltip.add(Component.translatableWithFallback("tooltip.astratech.geology.invalid_sample",
                        "Invalid geological sample; material ledger does not match its source.")
                        .withStyle(ChatFormatting.RED));
            }
            return;
        }

        String grade = BigDecimal.valueOf(report.gradeBasisPoints(), 2).stripTrailingZeros().toPlainString();
        tooltip.add(Component.translatableWithFallback("tooltip.astratech.geology.grade",
                "%s: %s%% of the fixed source mass", MaterialNames.material(report.targetMineral().orElseThrow()), grade)
                .withStyle(ChatFormatting.DARK_GREEN));
        report.worldgenSource().ifPresent(source -> {
            tooltip.add(Component.translatableWithFallback("tooltip.astratech.geology.height",
                    "World generation: Y %s to %s; new chunks only", source.minimumY(), source.maximumY())
                    .withStyle(ChatFormatting.GRAY));
            if (advanced) {
                tooltip.add(Component.translatableWithFallback("tooltip.astratech.geology.host_contact",
                        "Host #%s; contact #%s", source.hostTagId().toString(), source.contactTagId().toString())
                        .withStyle(ChatFormatting.DARK_GRAY));
                tooltip.add(Component.translatableWithFallback("tooltip.astratech.geology.biome_attempt",
                        "Biomes #%s; placement attempt 1/%s (not a discovery guarantee)",
                        source.biomeTagId().toString(), source.rarityDenominator()).withStyle(ChatFormatting.DARK_GRAY));
            }
        });
    }

    /** Builds a report from a registered source for callers that inspect a prospecting sample count. */
    public static Report inspect(GeologyOreSourceBatch source, int sampleCount) {
        Objects.requireNonNull(source, "source");
        if (sampleCount <= 0) {
            throw new IllegalArgumentException("A source report needs at least one sample");
        }
        return known(source.itemId(), source, sampleCount);
    }

    private static Report known(ResourceLocation itemId, GeologyOreSourceBatch source, int sampleCount) {
        long total = Math.multiplyExact(source.itemMassMicrograms(), sampleCount);
        long target = Math.multiplyExact(source.targetMineralMicrograms(), sampleCount);
        long gangue = Math.multiplyExact(source.gangueMicrograms(), sampleCount);
        return new Report(Status.KNOWN_SOURCE, Optional.of(itemId), Optional.of(source.oreLot().identity().materialId()),
                Optional.of(source.targetMineral()), Optional.of(source.gangue()), sampleCount,
                source.gradeBasisPoints(), total, target, gangue, source.worldgenSource());
    }

    private static Report unusable(Status status, Optional<ResourceLocation> itemId) {
        return new Report(status, itemId, Optional.empty(), Optional.empty(), Optional.empty(),
                0, 0, 0, 0, 0, Optional.empty());
    }
}
