package org.astratech.platform.forge.registry;

import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.astratech.AstraTech;

/** In-memory reads of the earlier NBT schema. Never rewrites save files or invents missing lots. */
@EventBusSubscriber(modid = AstraTech.MOD_ID)
public final class LegacyPayloads {
    private static final String OLD = "infinitetech:";
    private static final String NEW = AstraTech.MOD_ID + ":";
    private static final Set<String> OLD_KEYS = Set.of(OLD + "composition", OLD + "standard_matter",
            OLD + "standard_particle_count", OLD + "impurity_contents", OLD + "contained_material",
            OLD + "custom_data", "InfiniteTechKnappingStrokes", "InfiniteTechSingleBlank", "InfiniteTechKnappingBatch");
    private static final Set<String> PRIVATE = Set.of("display", "CustomName", "Lore", "ForgeCaps", "ForgeData",
            "pages", "author", "title", "PublicBukkitValues");

    private LegacyPayloads() { }

    /** Forge only asks for a default when the new setting has not yet been supplied. */
    public static boolean openingDefault() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return true;
        var root = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        var previous = root.resolve("serverconfig").resolve("infinitetech-primitive-start-server.toml");
        if (!java.nio.file.Files.isRegularFile(previous)) return true;
        try (var reader = java.nio.file.Files.newBufferedReader(previous)) {
            var config = new com.electronwill.nightconfig.toml.TomlParser().parse(reader);
            return config.getOrElse("primitiveStart.enabled", true);
        } catch (java.io.IOException | RuntimeException invalid) {
            throw new IllegalStateException("Cannot inherit primitive opening rule from " + previous, invalid);
        }
    }

    private static void requireAbsent(ServerLevel level, String name) {
        var root = level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        var dir = net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(), root);
        if (java.nio.file.Files.exists(dir.resolve("data").resolve(name + ".dat"))) {
            throw new IllegalStateException("Cannot read existing ledger " + name);
        }
    }

    private static String id(String value) {
        if (value.startsWith(OLD)) return NEW + value.substring(OLD.length());
        if (value.contains("|" + OLD)) return value.replace("|" + OLD, "|" + NEW);
        if (OLD_KEYS.contains(value)) return value.replace("InfiniteTech", "AstraTech");
        return value;
    }

    /** Copy-on-write. No detaching, editing text, or re-encoding a current stack on simulated access. */
    private static Tag convert(Tag raw) {
        if (raw instanceof StringTag text) {
            String value = text.getAsString();
            String translated = id(value);
            return translated.equals(value) ? raw : StringTag.valueOf(translated);
        }
        if (raw instanceof ListTag list) {
            ListTag out = null;
            for (int i = 0; i < list.size(); ++i) {
                var before = list.get(i);
                var after = convert(before);
                if (before != after) {
                    if (out == null) out = list.copy();
                    out.set(i, after);
                }
            }
            return out == null ? raw : out;
        }
        if (!(raw instanceof CompoundTag tag)) return raw;
        CompoundTag out = null;
        for (String key : tag.getAllKeys()) {
            if (PRIVATE.contains(key)) continue;
            String name = id(key);
            if (!name.equals(key) && tag.contains(name)) throw new IllegalArgumentException("Conflicting saved field " + name);
            Tag before = tag.get(key);
            Tag after = convert(before);
            if (before != after || !name.equals(key)) {
                if (out == null) out = tag.copy();
                out.remove(key);
                out.put(name, after);
            }
        }
        if ("InfiniteTech".equals(tag.getString("author")) && tag.contains("pages", Tag.TAG_LIST)) {
            var pages = tag.getList("pages", Tag.TAG_STRING);
            for (int i = 0; i < pages.size(); i++) {
                String page = pages.getString(i);
                if (!page.contains("\"translate\":\"book.infinitetech.")) continue;
                if (out == null) out = tag.copy();
                out.getList("pages", Tag.TAG_STRING).set(i, StringTag.valueOf(page.replace("\"book.infinitetech.", "\"book.astratech.")));
                out.putString("author", "AstraTech");
                if (tag.getString("title").startsWith("无限科技 · ")) out.putString("title", "终抵群星" + tag.getString("title").substring(4));
            }
        }
        return out == null ? raw : out;
    }

    public static CompoundTag read(CompoundTag tag) {
        return (CompoundTag) convert(tag);
    }

    public static CompoundTag stackTag(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) return null;
        for (var key : tag.getAllKeys()) if (OLD_KEYS.contains(key)) return read(tag);
        if (tag.getString("patchouli:book").equals(OLD + "guide") || tag.getString("author").equals("InfiniteTech")) return read(tag);
        return tag;
    }

    public static void upgrade(ItemStack stack) {
        if (stack.isEmpty()) return;
        CompoundTag normalized = stackTag(stack);
        if (normalized != stack.getTag()) stack.setTag(normalized);
    }

    public static void knapping(CompoundTag tag) {
        if (!tag.contains("InfiniteTechKnappingStrokes")) return;
        CompoundTag current = read(tag);
        if (current != tag) {
            for (String name : OLD_KEYS) tag.remove(name);
            tag.merge(current);
        }
    }

    private static void inventory(Container inventory) {
        for (int i = 0; i < inventory.getContainerSize(); ++i) upgrade(inventory.getItem(i));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void join(PlayerEvent.PlayerLoggedInEvent event) {
        var player = event.getEntity();
        if (player.level().isClientSide) return;
        CompoundTag data = player.getPersistentData();
        String previous = OLD + "primitive_start_tip_seen";
        String current = NEW + "primitive_start_tip_seen";
        if (data.contains(previous) && !data.contains(current)) {
            data.put(current, data.get(previous).copy());
            data.remove(previous);
        }
        inventory(player.getInventory());
        inventory(player.getEnderChestInventory());
    }

    @SubscribeEvent
    public static void open(PlayerContainerEvent.Open event) {
        if (!event.getEntity().level().isClientSide) for (var slot : event.getContainer().slots) upgrade(slot.getItem());
    }

    @SubscribeEvent
    public static void item(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide) return;
        if (event.getEntity() instanceof ItemEntity item) upgrade(item.getItem());
    }

    /** The current ledger wins on all subsequent loads. Never merge two independent flight histories. */
    public static <T extends SavedData> T ledger(ServerLevel level, Function<CompoundTag, T> load, Supplier<T> empty, String name) {
        if (!name.startsWith(AstraTech.MOD_ID + "_")) throw new IllegalArgumentException(name);
        var storage = level.getDataStorage();
        T value = storage.get(load, name);
        if (value != null) return value;
        requireAbsent(level, name);
        String previous = "infinitetech" + name.substring(AstraTech.MOD_ID.length());
        T legacy = storage.get(raw -> load.apply(read(raw)), previous);
        if (legacy == null) requireAbsent(level, previous);
        // A separate object prevents a later setDirty() from also writing into the old cache slot.
        T adopted = legacy == null ? empty.get() : load.apply(legacy.save(new CompoundTag()));
        storage.set(name, adopted);
        if (legacy != null) adopted.setDirty();
        return adopted;
    }
}
