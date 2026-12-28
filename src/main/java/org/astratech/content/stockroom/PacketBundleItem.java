package org.astratech.content.stockroom;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.Level;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialDisplay;
import org.astratech.material.MaterialForms;
import org.astratech.material.MaterialLedger;

/** A single stack stores the original one-packet payload, never a sampled or merged feed. */
public final class PacketBundleItem extends Item {
    public static final int CAPACITY = 64;

    PacketBundleItem() { super(new Properties().stacksTo(1)); }

    public static final class Contents {
        private final ItemStack packet;
        private final MaterialLedger unit;
        private final int units;
        private final MaterialLedger total;

        private Contents(ItemStack packet, MaterialLedger unit, int units) {
            if (units < 1 || units > CAPACITY) throw new IllegalArgumentException("Invalid packet count");
            this.packet = packet.copy();
            this.unit = unit;
            this.units = units;
            this.total = units == 1 ? unit : unit.times(units);
            if (total.totalMicrograms() != Math.multiplyExact(unit.totalMicrograms(), units)
                    || !total.amountsMicrograms().keySet().equals(unit.amountsMicrograms().keySet())
                    || !total.elementalComposition().equals(unit.elementalComposition().times(units))) {
                throw new IllegalArgumentException("Packet lots changed in storage");
            }
        }

        public ItemStack packet() { return packet.copy(); }
        public MaterialLedger unit() { return unit; }
        public int units() { return units; }
        public MaterialLedger total() { return total; }

        boolean samePacket(Contents other) {
            return unit.equals(other.unit) && ItemStack.matches(packet, other.packet)
                    && saved(packet).equals(saved(other.packet));
        }

        Contents withUnits(int count) { return new Contents(packet, unit, count); }

        ItemStack stack() {
            if (units == 1) return packet();
            var stack = new ItemStack(StockroomContent.PACKET_BUNDLE.get());
            CompoundTag tag = stack.getOrCreateTag();
            tag.put("Packet", saved(packet));
            tag.putInt("Units", units);
            tag.putLong("TotalMicrograms", total.totalMicrograms());
            return stack;
        }
    }

    private static CompoundTag saved(ItemStack stack) { return stack.save(new CompoundTag()); }

    private static boolean single(ItemStack stack) {
        return !stack.isEmpty() && stack.getCount() == 1 && stack.getMaxStackSize() == 1
                && !stack.hasCraftingRemainingItem() && stack.getCraftingRemainingItem().isEmpty();
    }

    /** Round-trip the entire canonical stack, including nested ledger fields and any serialized capabilities. */
    private static Optional<Contents> loose(ItemStack stack) {
        if (!(stack.getItem() instanceof MaterialForms.BatchItem) || !single(stack)) return Optional.empty();
        var unit = ImpurityMaterials.contents(stack).orElse(null);
        if (unit == null || unit.amountsMicrograms().isEmpty()) return Optional.empty();
        var canonical = ImpurityMaterials.create(unit);
        if (!ItemStack.matches(stack, canonical) || !saved(canonical).equals(saved(stack))) return Optional.empty();
        return Optional.of(new Contents(stack, unit, 1));
    }

    static Optional<Contents> read(ItemStack stack) {
        if (stack.getItem() instanceof PacketBundleItem) return contents(stack);
        try {
            return loose(stack);
        } catch (RuntimeException invalid) {
            return Optional.empty();
        }
    }

    public static Optional<Contents> contents(ItemStack stack) {
        if (!(stack.getItem() instanceof PacketBundleItem) || !single(stack)) return Optional.empty();
        try {
            var tag = stack.getTag();
            if (tag == null || !tag.contains("Units", Tag.TAG_INT) || !tag.contains("TotalMicrograms", Tag.TAG_LONG)
                    || !tag.contains("Packet", Tag.TAG_COMPOUND)) return Optional.empty();
            int units = tag.getInt("Units");
            if (units < 2 || units > CAPACITY) return Optional.empty();
            var raw = tag.getCompound("Packet");
            var id = ResourceLocation.tryParse(raw.getString("id"));
            // Never invoke arbitrary item deserializers or recurse into another bundle.
            if (id == null || !(BuiltInRegistries.ITEM.get(id) instanceof MaterialForms.BatchItem carrier)
                    || !raw.contains("Count", Tag.TAG_BYTE) || raw.getByte("Count") != 1
                    || !raw.contains("tag", Tag.TAG_COMPOUND)) return Optional.empty();
            var packet = new ItemStack(carrier);
            packet.setTag(raw.getCompound("tag").copy());
            if (!raw.equals(saved(packet))) return Optional.empty();
            var source = loose(packet).orElse(null);
            if (source == null) return Optional.empty();
            var contents = source.withUnits(units);
            if (!saved(contents.stack()).equals(saved(stack))) return Optional.empty();
            return Optional.of(contents);
        } catch (RuntimeException invalid) {
            return Optional.empty();
        }
    }

    /** A real, filled example for the existing materials tab. */
    public static ItemStack example() {
        return loose(MaterialDisplay.processExamples().get(1)).orElseThrow().withUnits(4).stack();
    }

    @Override
    public Component getName(ItemStack stack) {
        return contents(stack).<Component>map(c -> Component.translatable("item.astratech.packet_bundle.filled",
                c.packet().getHoverName(), c.units())).orElseGet(() -> super.getName(stack));
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flags) {
        contents(stack).ifPresent(c -> {
            String grams = BigDecimal.valueOf(c.unit().totalMicrograms(), 6).stripTrailingZeros().toPlainString();
            lines.add(Component.translatable("tooltip.astratech.packet_bundle.unit", grams).withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("tooltip.astratech.packet_bundle.unpack").withStyle(ChatFormatting.YELLOW));
            if (c.units() < CAPACITY) lines.add(Component.translatable("tooltip.astratech.packet_bundle.combine", CAPACITY)
                    .withStyle(ChatFormatting.GRAY));
        });
    }

    @Override public boolean isBookEnchantable(ItemStack stack, ItemStack book) { return false; }
    @Override public boolean canApplyAtEnchantingTable(ItemStack stack, Enchantment enchantment) { return false; }
}
