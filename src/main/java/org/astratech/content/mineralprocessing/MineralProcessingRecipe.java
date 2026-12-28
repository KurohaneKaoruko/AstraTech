package org.astratech.content.mineralprocessing;

import java.util.List;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.astratech.content.processing.MaterialProcessAudit;
import org.astratech.content.processing.MaterialProcessDefinition;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialProfiles;

/** Runtime binding for one explicit, core-identified feed batch and its already-formed canonical product stacks. */
public final class MineralProcessingRecipe {
    private final ResourceLocation id;
    private final MaterialProcessDefinition definition;
    private final ItemStack feedExample;
    private final List<ItemStack> products;

    /** Validate the new assay before the entire reload is published to the profile resolver. */
    public static MineralProcessingRecipe imported(ResourceLocation id, ItemStack feed, MaterialLedger input,
                                                    List<MaterialLedger> outputs) {
        var definition = new MaterialProcessDefinition(id, input, outputs, MaterialProcessAudit.Rule.EXPLICIT_TRANSFORMATION,
                JawCrusherBlockEntity.STROKES_PER_BATCH);
        return new MineralProcessingRecipe(id, definition, feed,
                outputs.stream().map(org.astratech.material.ImpurityMaterials::create).toList(), input);
    }

    public MineralProcessingRecipe(ResourceLocation id, MaterialProcessDefinition definition,
                                   ItemStack feedExample, List<ItemStack> products) {
        this(id, definition, feedExample, products, null);
    }

    private MineralProcessingRecipe(ResourceLocation id, MaterialProcessDefinition definition,
                                    ItemStack feedExample, List<ItemStack> products, MaterialLedger pendingAssay) {
        this.id = Objects.requireNonNull(id, "id");
        this.definition = Objects.requireNonNull(definition, "definition");
        if (!id.equals(definition.id()) || feedExample == null || feedExample.isEmpty()
                || products == null || products.isEmpty()
                || products.stream().anyMatch(product -> product == null || product.isEmpty())) {
            throw new IllegalArgumentException("A mineral process needs one matching definition, feed and products");
        }
        if (pendingAssay == null && MaterialProfiles.refiningLot(feedExample).isEmpty()) {
            throw new IllegalArgumentException("Feed has no explicit refining allowlist/profile: " + feedExample);
        }
        this.feedExample = feedExample.copyWithCount(1);
        this.products = products.stream().map(ItemStack::copy).toList();
        MaterialLedger actualFeed = pendingAssay == null ? MaterialStackPacking.readCanonicalStack(this.feedExample) : pendingAssay;
        if (!actualFeed.equals(definition.input())) {
            throw new IllegalArgumentException("Feed stack does not equal the process input ledger: " + id);
        }
        List<MaterialLedger> actualProducts = this.products.stream()
                .map(MaterialStackPacking::readCanonicalStack).toList();
        if (!actualProducts.equals(definition.outputs())) {
            throw new IllegalArgumentException("Product stacks do not match the declared output ledgers: " + id);
        }
        MaterialProcessAudit.requireConserved(definition.input(), actualProducts, definition.rule());
    }

    public ResourceLocation id() {
        return id;
    }

    public MaterialProcessDefinition definition() {
        return definition;
    }

    public ItemStack feedExample() {
        return feedExample.copy();
    }

    public List<ItemStack> products() {
        return products.stream().map(ItemStack::copy).toList();
    }

    public boolean matches(ItemStack feed) {
        if (feed == null || feed.isEmpty() || !feed.is(feedExample.getItem()) || MaterialProfiles.refiningLot(feed).isEmpty()) {
            return false;
        }
        try {
            // Rebind both stacks to the current item defaults (TFC adjusts stack limits after reload).
            ItemStack unit = feed.copyWithCount(1);
            return ItemStack.isSameItemSameTags(unit, feedExample())
                    && MaterialStackPacking.readCanonicalStack(unit).equals(definition.input());
        } catch (IllegalArgumentException | ArithmeticException invalidMaterial) {
            return false;
        }
    }
}
