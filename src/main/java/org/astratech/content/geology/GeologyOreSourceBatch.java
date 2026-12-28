package org.astratech.content.geology;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.astratech.material.MaterialIdentity;
import org.astratech.material.MaterialKind;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;

/** One fixed-grade geological source and the exact ore lot emitted by its block drops. */
public record GeologyOreSourceBatch(
        ResourceLocation blockId,
        ResourceLocation itemId,
        MaterialLot oreLot,
        long itemMassMicrograms,
        MaterialIdentity targetMineral,
        long targetMineralMicrograms,
        MaterialIdentity gangue,
        long gangueMicrograms,
        Optional<WorldgenSource> worldgenSource) {

    public GeologyOreSourceBatch {
        Objects.requireNonNull(blockId, "blockId");
        Objects.requireNonNull(itemId, "itemId");
        Objects.requireNonNull(oreLot, "oreLot");
        Objects.requireNonNull(targetMineral, "targetMineral");
        Objects.requireNonNull(gangue, "gangue");
        Objects.requireNonNull(worldgenSource, "worldgenSource");

        if (!blockId.getNamespace().equals("astratech")
                || !itemId.getNamespace().equals("astratech")
                || !blockId.getPath().equals(itemId.getPath())) {
            throw new IllegalArgumentException("A geological ore block and its item must share a AstraTech ID");
        }
        if (oreLot.identity().kind() != MaterialKind.MIXTURE) {
            throw new IllegalArgumentException("A run-of-mine source needs a mixture identity");
        }
        if (!oreLot.identity().materialId().equals(blockId)) {
            throw new IllegalArgumentException("Ore block ID and run-of-mine material identity must match");
        }
        if (targetMineral.equals(gangue)) {
            throw new IllegalArgumentException("Target mineral and gangue must retain distinct material identities");
        }
        if (itemMassMicrograms <= 0 || targetMineralMicrograms <= 0 || gangueMicrograms <= 0
                || Math.addExact(targetMineralMicrograms, gangueMicrograms) != itemMassMicrograms) {
            throw new IllegalArgumentException("Ore, target-mineral, and gangue masses must balance exactly");
        }
        if (Math.multiplyExact(targetMineralMicrograms, 10_000L) % itemMassMicrograms != 0) {
            throw new IllegalArgumentException("Ore grade must be an exact integer number of basis points");
        }

        MaterialLedger expectedChildren = MaterialLedger.of(Map.of(
                MaterialLot.fixed(targetMineral), targetMineralMicrograms,
                MaterialLot.fixed(gangue), gangueMicrograms));
        if (!oreLot.constituents().equals(expectedChildren)
                || oreLot.constituents().totalMicrograms() != itemMassMicrograms) {
            throw new IllegalArgumentException("The ore lot child ledger must match its declared source batch");
        }
    }

    public int gradeBasisPoints() {
        return Math.toIntExact(Math.multiplyExact(targetMineralMicrograms, 10_000L) / itemMassMicrograms);
    }

    /** Parent run-of-mine identity ledger for a dropped stack. */
    public MaterialLedger materialLedger(int itemCount) {
        if (itemCount <= 0) {
            throw new IllegalArgumentException("Ore item count must be positive");
        }
        return MaterialLedger.of(oreLot, Math.multiplyExact(itemMassMicrograms, itemCount));
    }

    /** Target mineral and gangue child lots for a dropped stack. */
    public MaterialLedger childLedger(int itemCount) {
        if (itemCount <= 0) {
            throw new IllegalArgumentException("Ore item count must be positive");
        }
        return oreLot.constituents().times(itemCount);
    }

    /** Datapack worldgen entry that may emit this fixed-grade ore lot. */
    public record WorldgenSource(
            ResourceLocation configuredFeatureId,
            ResourceLocation placedFeatureId,
            ResourceLocation biomeTagId,
            ResourceLocation hostTagId,
            ResourceLocation contactTagId,
            int minimumY,
            int maximumY,
            int rarityDenominator) {
        public WorldgenSource {
            Objects.requireNonNull(configuredFeatureId, "configuredFeatureId");
            Objects.requireNonNull(placedFeatureId, "placedFeatureId");
            Objects.requireNonNull(biomeTagId, "biomeTagId");
            Objects.requireNonNull(hostTagId, "hostTagId");
            Objects.requireNonNull(contactTagId, "contactTagId");
            if (minimumY > maximumY || rarityDenominator <= 0) {
                throw new IllegalArgumentException("Invalid geological worldgen range or rarity");
            }
        }
    }
}
