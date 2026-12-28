package org.astratech.material;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.astratech.registry.ModContent;

/** Variable-mass solids and sealed batches. Only old save entries use the universal wrapper. */
public final class ImpurityMaterials {
    public static final ResourceLocation ITEM_ID = ResourceLocation.parse("astratech:impurity");

    private ImpurityMaterials() {
    }

    /** Only the ledger payload may differ from the default packet; unrelated data must remain on its source stack. */
    public static Optional<MaterialLedger> contents(ItemStack stack) {
        return contents(stack, MaterialForms.Seal.ORDINARY);
    }

    private static Optional<MaterialLedger> contents(ItemStack stack, MaterialForms.Seal seal) {
        if (stack.isEmpty() || !isImpurity(stack.getItem())
                || MaterialStackData.has(stack, MaterialComponents.COMPOSITION)
                || MaterialStackData.has(stack, MaterialComponents.STANDARD_MATTER)
                || !MaterialStackData.hasOnly(stack, MaterialComponents.IMPURITY_CONTENTS)) {
            return Optional.empty();
        }
        MaterialLedger contents = MaterialStackData.get(stack, MaterialComponents.IMPURITY_CONTENTS);
        if (contents == null && MaterialStackData.has(stack, MaterialComponents.IMPURITY_CONTENTS)) {
            return Optional.empty();
        }
        if (!stack.is(ModContent.IMPURITY.get()) && (contents == null || stack.getItem() != MaterialForms.carrier(contents, seal))) {
            return Optional.empty();
        }
        return Optional.of(contents == null ? MaterialLedger.EMPTY : contents);
    }

    /** Called by the producer-specific parser after checking the seal header. No other patches may remain. */
    public static MaterialLedger sealedContents(ItemStack stack, MaterialForms.Seal seal) {
        if (seal == MaterialForms.Seal.ORDINARY || !MaterialStackData.hasCustomData(stack)) {
            throw new IllegalArgumentException("Expected a sealed process vessel");
        }
        ItemStack payload = stack.copy();
        MaterialStackData.setCustomData(payload, null);
        return contents(payload, seal).orElseThrow(() -> new IllegalArgumentException("Incorrect vessel or contents"));
    }

    public static MaterialLedger requireContents(ItemStack stack) {
        return contents(stack).orElseThrow(() -> new IllegalArgumentException(
                "Unknown or invalid impurity packet: " + (stack.isEmpty()
                        ? "empty stack" : BuiltInRegistries.ITEM.getKey(stack.getItem()) + " " + stack.getTag())));
    }

    public static ItemStack create(MaterialLedger contents) {
        return create(contents, MaterialForms.Seal.ORDINARY);
    }

    public static ItemStack create(MaterialLedger contents, MaterialForms.Seal seal) {
        if (contents == null) {
            throw new IllegalArgumentException("Impurity contents cannot be null");
        }
        Item carrier = MaterialForms.carrier(contents, seal);
        if (carrier == null) throw new IllegalArgumentException("Invalid phase or species for vessel");
        ItemStack packet = new ItemStack(carrier);
        if (!contents.amountsMicrograms().isEmpty()) {
            MaterialStackData.set(packet, MaterialComponents.IMPURITY_CONTENTS, contents);
        }
        return packet;
    }

    /** Combines at least two packet items, counting stack quantities and preserving complete material lots. */
    public static MaterialLedger mergeContents(Collection<ItemStack> packets) {
        if (packets == null) {
            throw new IllegalArgumentException("Impurity packets cannot be null");
        }
        MaterialLedger result = MaterialLedger.EMPTY;
        int itemCount = 0;
        for (ItemStack packet : packets) {
            if (packet.isEmpty()) {
                continue;
            }
            itemCount = Math.addExact(itemCount, packet.getCount());
            result = result.plus(requireContents(packet).times(packet.getCount()));
        }
        if (itemCount < 2 || result.amountsMicrograms().isEmpty()) {
            throw new IllegalArgumentException("Impurity merging requires at least two packets and nonempty contents");
        }
        return result;
    }

    /** Per-packet elemental ledger; this accounting packet has no modeled wrapper tare. */
    static Optional<MaterialComposition> unitComposition(ItemStack stack) {
        Optional<MaterialLedger> ledger = contents(stack);
        if (ledger.isEmpty()) {
            return Optional.empty();
        }
        try {
            MaterialLedger contents = ledger.orElseThrow();
            return contents.amountsMicrograms().isEmpty()
                    ? Optional.empty() : Optional.of(contents.elementalComposition());
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    public static ItemStack emptyPacket() {
        return create(MaterialLedger.EMPTY);
    }

    /**
     * Only the legacy packet has a separate empty wrapper.
     * If any quantity cannot be represented exactly, throws before returning a partial result.
     */
    public static List<ItemStack> separate(ItemStack packet) {
        MaterialLedger contents = requireContents(packet);
        if (contents.amountsMicrograms().isEmpty()) {
            throw new IllegalArgumentException("Cannot separate an empty packet");
        }
        List<ItemStack> separated = new ArrayList<>();
        for (var entry : contents.amountsMicrograms().entrySet()) {
            separated.addAll(StandardMaterials.pack(entry.getKey(), entry.getValue()));
        }
        if (packet.is(ModContent.IMPURITY.get())) separated.add(emptyPacket());
        return List.copyOf(separated);
    }

    public static boolean isImpurity(Item item) {
        return item instanceof MaterialForms.BatchItem || ITEM_ID.equals(BuiltInRegistries.ITEM.getKey(item));
    }
}
