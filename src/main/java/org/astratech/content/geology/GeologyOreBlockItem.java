package org.astratech.content.geology;


import org.astratech.material.MaterialStackData;
import java.util.Objects;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMatterComponent;

/** Fixed-grade ore BlockItem; its default lot remains queryable from both the item and its stack component. */
public final class GeologyOreBlockItem extends BlockItem {
    private final GeologyOreSourceBatch sourceBatch;
    private final MaterialLot lot;

    public GeologyOreBlockItem(Block block, GeologyOreSourceBatch sourceBatch) {
        super(block, propertiesWithLot(sourceBatch));
        this.sourceBatch = Objects.requireNonNull(sourceBatch, "sourceBatch");
        this.lot = sourceBatch.oreLot();
        if (lot.constituents().amountsMicrograms().isEmpty()) {
            throw new IllegalArgumentException("A geological ore item must carry a fixed mixture lot");
        }
    }

    public GeologyOreSourceBatch sourceBatch() {
        return sourceBatch;
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        GeologyProspectingDiagnostics.appendTooltip(stack, tooltip, flag.isAdvanced());
    }

    public MaterialLot materialLot() {
        return lot;
    }

    public MaterialLedger materialLedger(ItemStack stack) {
        requireThisStack(stack);
        return sourceBatch.materialLedger(stack.getCount());
    }

    public MaterialLedger constituents(ItemStack stack) {
        requireThisStack(stack);
        return sourceBatch.childLedger(stack.getCount());
    }

    private static Item.Properties propertiesWithLot(GeologyOreSourceBatch sourceBatch) {
        Objects.requireNonNull(sourceBatch, "sourceBatch");
        // Forge 1.20.1 has no item-component properties. The fixed lot is held by
        // this registered item and verified through MaterialProfiles' explicit ID allowlist.
        return new Item.Properties();
    }

    private MaterialLot requireThisStack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getItem() != this) {
            throw new IllegalArgumentException("Ore ledger requested for a different or empty item stack");
        }
        if (MaterialProfiles.lot(stack).filter(lot::equals).isEmpty()) {
            throw new IllegalArgumentException("Ore stack has a missing or altered fixed-grade material lot");
        }
        return lot;
    }
}
