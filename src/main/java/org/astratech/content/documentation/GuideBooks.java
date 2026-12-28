package org.astratech.content.documentation;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Optional Patchouli integration using Forge 1.20.1's ItemStack NBT format. */
public final class GuideBooks {
    public static final ResourceLocation BOOK = ResourceLocation.fromNamespaceAndPath("astratech", "guide");
    private static final ResourceLocation ITEM = ResourceLocation.fromNamespaceAndPath("patchouli", "guide_book");
    private static final String PATCHOULI_BOOK = "patchouli:book";

    private GuideBooks() { }

    public static boolean hasPatchouli() {
        return BuiltInRegistries.ITEM.containsKey(ITEM);
    }

    public static boolean isHandbook(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.WRITTEN_BOOK) || !stack.hasTag()) return false;
        CompoundTag tag = stack.getTag();
        if (!tag.getString("author").replace(" ", "").equals("AstraTech")) return false;
        ListTag pages = tag.getList("pages", Tag.TAG_STRING);
        for (int index = 0; index < pages.size(); index++) {
            String raw = pages.getString(index);
            Component page = Component.Serializer.fromJson(raw);
            if (page != null && page.getContents() instanceof TranslatableContents text
                    && text.getKey().startsWith("book.astratech.")) return true;
        }
        return false;
    }

    public static ItemStack forReader(ItemStack original) {
        if (!hasPatchouli() || !isHandbook(original)) return original;
        ItemStack reader = new ItemStack(BuiltInRegistries.ITEM.get(ITEM), original.getCount());
        if (original.hasTag()) reader.setTag(original.getTag().copy());
        reader.getOrCreateTag().putString(PATCHOULI_BOOK, BOOK.toString());
        return reader;
    }

    public static boolean isCurrentReader(ItemStack stack) {
        if (!stack.hasTag() || !BOOK.toString().equals(stack.getTag().getString(PATCHOULI_BOOK))) return false;
        return hasPatchouli() ? stack.is(BuiltInRegistries.ITEM.get(ITEM)) : isHandbook(stack);
    }
}
