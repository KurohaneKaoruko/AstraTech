package org.astratech.material;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/** Exact typed material payload storage for the pre-data-component ItemStack format. */
public final class MaterialStackData {
    private static final String CUSTOM_DATA = "astratech:custom_data";

    private MaterialStackData() {
    }

    public static <T> boolean has(ItemStack stack, MaterialComponentKey<T> key) {
        CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
        return tag != null && tag.contains(key.name());
    }

    public static <T> T get(ItemStack stack, MaterialComponentKey<T> key) {
        CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
        if (tag == null || !tag.contains(key.name())) {
            return null;
        }
        return key.codec().parse(NbtOps.INSTANCE, tag.get(key.name())).result().orElse(null);
    }

    public static <T> void set(ItemStack stack, MaterialComponentKey<T> key, T value) {
        org.astratech.platform.forge.registry.LegacyPayloads.upgrade(stack);
        if (value == null) {
            remove(stack, key);
            return;
        }
        Tag encoded = key.codec().encodeStart(NbtOps.INSTANCE, value).result()
                .orElseThrow(() -> new IllegalArgumentException("Unable to encode material stack value " + key.name()));
        stack.getOrCreateTag().put(key.name(), encoded);
    }

    public static <T> void remove(ItemStack stack, MaterialComponentKey<T> key) {
        org.astratech.platform.forge.registry.LegacyPayloads.upgrade(stack);
        CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
        if (tag == null) {
            return;
        }
        tag.remove(key.name());
        clearIfEmpty(stack, tag);
    }

    public static boolean hasCustomData(ItemStack stack) {
        CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
        return tag != null && tag.contains(CUSTOM_DATA, 10);
    }

    public static CompoundTag customData(ItemStack stack) {
        CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
        return tag == null || !tag.contains(CUSTOM_DATA, 10) ? null : tag.getCompound(CUSTOM_DATA).copy();
    }

    public static void setCustomData(ItemStack stack, CompoundTag data) {
        org.astratech.platform.forge.registry.LegacyPayloads.upgrade(stack);
        if (data == null) {
            CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
            if (tag != null) {
                tag.remove(CUSTOM_DATA);
                clearIfEmpty(stack, tag);
            }
        } else {
            stack.getOrCreateTag().put(CUSTOM_DATA, data.copy());
        }
    }

    public static int materialEntryCount(ItemStack stack) {
        CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
        if (tag == null) {
            return 0;
        }
        int count = 0;
        for (String name : new String[]{"astratech:composition", "astratech:standard_matter",
                "astratech:standard_particle_count", "astratech:impurity_contents",
                "astratech:contained_material"}) {
            if (tag.contains(name)) {
                count++;
            }
        }
        return count;
    }

    public static boolean hasOnly(ItemStack stack, MaterialComponentKey<?>... allowed) {
        CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
        if (tag == null) {
            return true;
        }
        for (String name : tag.getAllKeys()) {
            boolean known = false;
            for (MaterialComponentKey<?> key : allowed) {
                if (key.name().equals(name)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                return false;
            }
        }
        return true;
    }

    public static String describe(ItemStack stack) {
        CompoundTag tag = org.astratech.platform.forge.registry.LegacyPayloads.stackTag(stack);
        return tag == null ? "{}" : tag.toString();
    }

    private static void clearIfEmpty(ItemStack stack, CompoundTag tag) {
        if (tag.isEmpty()) {
            stack.setTag(null);
        }
    }
}
