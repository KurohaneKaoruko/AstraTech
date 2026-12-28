package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.Map;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LegacyMetalStackGameTests {
    private LegacyMetalStackGameTests() {
    }

    @GameTest(template = "empty")
    public static void legacyIronSampleResavesAsVanillaIngot(GameTestHelper helper) {
        checkMetal(helper, "astratech:iron_sample", Items.IRON_INGOT, "minecraft:iron_ingot");
    }

    @GameTest(template = "empty")
    public static void legacyCopperSampleResavesAsVanillaIngot(GameTestHelper helper) {
        checkMetal(helper, "astratech:copper_sample", Items.COPPER_INGOT, "minecraft:copper_ingot");
    }

    @GameTest(template = "empty")
    public static void legacyGoldSampleResavesAsVanillaIngot(GameTestHelper helper) {
        checkMetal(helper, "astratech:gold_sample", Items.GOLD_INGOT, "minecraft:gold_ingot");
    }

    private static void checkMetal(GameTestHelper helper, String legacyId, Item ingot, String canonicalId) {
        checkRoundTrip(helper, legacyId, new ItemStack(ingot, 7), canonicalId);

        ItemStack marked = new ItemStack(ingot, 23);
        TestStackData.setCustomName(marked, Component.literal("Archive #23"));
        CompoundTag marker = new CompoundTag();
        marker.putLong("batch", 4_294_967_297L);
        MaterialStackData.setCustomData(marked, marker);
        MaterialStackData.set(marked, MaterialComponents.COMPOSITION,
                new MaterialComposition(Map.of("copper", 4_500_000_001L, "tin", 123_457L)));
        checkRoundTrip(helper, legacyId, marked, canonicalId);
        helper.succeed();
    }

    private static void checkRoundTrip(GameTestHelper helper, String legacyId, ItemStack expected, String canonicalId) {
        var registries = helper.getLevel().registryAccess();
        var ops = net.minecraft.resources.RegistryOps.create(NbtOps.INSTANCE, registries);
        CompoundTag legacy = TestStackData.save(expected);
        legacy.putString("id", legacyId);
        String fixture = legacyId + " x" + expected.getCount();

        ItemStack loaded = ItemStack.CODEC.parse(ops, legacy).result().orElseThrow();
        helper.assertTrue(ItemStack.matches(expected, loaded),
                fixture + " must decode to the exact vanilla ingot, count and components");

        CompoundTag saved = (CompoundTag) ItemStack.CODEC.encodeStart(ops, loaded).result().orElseThrow();
        helper.assertTrue(canonicalId.equals(saved.getString("id")),
                fixture + " must resave as " + canonicalId + ", got " + saved.getString("id"));
        helper.assertTrue(saved.getInt("Count") == expected.getCount()
                        && saved.getCompound("tag").equals(legacy.getCompound("tag")),
                fixture + " must retain its count and component payload on disk");
        ItemStack reloaded = TestStackData.load(saved);
        helper.assertTrue(ItemStack.matches(expected, reloaded),
                fixture + " must reload without changing the item, count or components");
    }
}
