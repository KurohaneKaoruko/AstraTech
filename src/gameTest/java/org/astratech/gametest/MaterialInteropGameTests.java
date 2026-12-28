package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.element.Element;
import org.astratech.content.element.ElementCatalog;
import org.astratech.content.kiln.KilnBlockEntity;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MaterialInteropGameTests {
    private MaterialInteropGameTests() {
    }

    @GameTest(template = "empty")
    public static void commonMaterialTagsPreserveForms(GameTestHelper helper) {
        for (String metal : List.of("copper", "iron", "gold")) {
            helper.assertTrue(material(metal).is(tag("c:ingots/" + metal)), "Missing common ingot tag: " + metal);
            helper.assertTrue(!material(metal).is(tag("c:dusts/" + metal)), "Vanilla ingots must not masquerade as dust");
        }
        helper.assertTrue(!material("silicon").is(tag("c:silicon")), "Standard silicon grams do not create a standalone silicon item tag");
        helper.assertTrue(!material("silicon").is(tag("c:ingots/copper")), "Different elements must stay separate");
        helper.assertTrue(!material("hydrogen").is(tag("c:ingots")), "Standard hydrogen grams are not metal ingots");
        helper.assertTrue(!material("mercury").is(tag("c:ingots")), "Standard mercury grams are not metal ingots");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void kilnExposesStandardAutomationCapability(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 1, 3);
        helper.setBlock(pos, ModContent.REDUCTION_KILN.get());
        for (Direction side : Direction.values()) {
            IItemHandler handler = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), side);
            helper.assertTrue(handler != null, "Machine must expose standard inventory on " + side);
            helper.assertTrue(handler.isItemValid(KilnBlockEntity.INPUT, new ItemStack(Items.RAW_COPPER)),
                    "Tagged copper feed must be accepted");
            helper.assertTrue(!handler.isItemValid(KilnBlockEntity.INPUT, material("copper")),
                    "Refined copper must not be smelted as ore");
            helper.assertTrue(!handler.isItemValid(KilnBlockEntity.OUTPUT, material("copper")),
                    "External logistics must not write into the result slot");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void ae2SiliconInscriberAcceptsSharedSilicon(GameTestHelper helper) {
        if (!requireAe2OrSkip(helper, "silicon_inscriber")) {
            return;
        }
        var recipe = helper.getLevel().getRecipeManager().byKey(ResourceLocation.parse("ae2:inscriber/silicon_print"))
                .orElseThrow(() -> new IllegalStateException("AE2 silicon inscriber recipe is missing"));
        helper.assertTrue(recipe.getIngredients().stream().anyMatch(i -> i.test(registeredStack("ae2:silicon"))),
                "The actual AE2 recipe must accept its registered silicon item");
        helper.assertTrue(recipe.getIngredients().stream().noneMatch(i -> i.test(material("copper"))),
                "Copper must not bypass the silicon input");
        LogUtils.getLogger().info("ASTRATECH_AE2_INTEROP_PASS: loaded AE2 silicon inscriber accepts ordinary silicon");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void ae2InterfaceRoundTripsAllElementStandardGramLots(GameTestHelper helper) {
        if (!requireAe2OrSkip(helper, "118_element_interface_roundtrips")) {
            return;
        }
        withInterface(helper, handler -> {
            helper.assertTrue(ElementCatalog.all().size() == 118, "AE2 transfer test must cover all 118 elements");
            int transferred = 0;
            for (Element element : ElementCatalog.all()) {
                ItemStack offered = StandardMaterials.gram(MaterialDefinitions.pureElement(element.materialId()));
                offered.setCount(Math.min(3, offered.getMaxStackSize()));
                roundTrip(helper, handler, offered);
                transferred++;
            }
            helper.assertTrue(transferred == 118, "Every catalogue identity must reach AE2 using the shared gram item");
            LogUtils.getLogger().info("ASTRATECH_AE2_INTEROP_PASS: all 118 standard gram identities round-tripped through a loaded AE2 Interface");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void ae2InterfacePreservesExplicitCompositionAndSeparatesStorageKeys(GameTestHelper helper) {
        if (!requireAe2OrSkip(helper, "explicit_composition_interface_roundtrip")) {
            return;
        }
        withInterface(helper, handler -> {
            ItemStack normal = material("copper");
            ItemStack modified = normal.copyWithCount(Math.min(2, normal.getMaxStackSize()));
            MaterialComposition override = new MaterialComposition(Map.of("copper", 700_000_000L, "tin", 300_000_000L));
            helper.assertTrue(!MaterialProfiles.require(normal).equals(override), "Override must differ from the default copper profile");
            MaterialStackData.set(modified, MaterialComponents.COMPOSITION, override);
            helper.assertTrue(MaterialProfiles.require(modified).equals(override), "Test stack must resolve its explicit component");
            roundTrip(helper, handler, modified);

            // Two simultaneous stacks of the same item must retain separate component-bearing keys.
            ItemStack oneModified = modified.copyWithCount(1);
            helper.assertTrue(insertAll(handler, normal, false).isEmpty(), "Default material must enter the AE2 buffer");
            helper.assertTrue(insertAll(handler, oneModified, false).isEmpty(), "Overridden material must enter the same buffer");
            int ordinaryCount = 0;
            int modifiedCount = 0;
            int occupied = 0;
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack stored = handler.getStackInSlot(slot);
                if (!stored.isEmpty()) {
                    occupied++;
                }
                ItemStack extracted = handler.extractItem(slot, 64, false);
                if (extracted.isEmpty()) {
                    continue;
                }
                if (TestStackData.sameItemSameData(normal, extracted)) {
                    ordinaryCount += extracted.getCount();
                } else {
                    helper.assertTrue(TestStackData.sameItemSameData(oneModified, extracted)
                                    && override.equals(MaterialStackData.get(extracted, MaterialComponents.COMPOSITION))
                                    && MaterialProfiles.require(extracted).equals(override),
                            "AE2 lost, replaced or merged the explicit astratech:composition component");
                    modifiedCount += extracted.getCount();
                }
            }
            helper.assertTrue(occupied >= 2 && ordinaryCount == 1 && modifiedCount == 1,
                    "Different compositions of the same item must not merge or duplicate");
            assertBufferEmpty(helper, handler);
            LogUtils.getLogger().info("ASTRATECH_AE2_INTEROP_PASS: explicit composition survives Interface storage and remains distinct from the default material");
        });
    }

    private static void withInterface(GameTestHelper helper, Consumer<IItemHandler> checks) {
        BlockPos pos = new BlockPos(3, 1, 3);
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:interface"));
        helper.assertTrue(!block.defaultBlockState().isAir(), "AE2 interface must exist");
        helper.setBlock(pos, block);
        helper.runAfterDelay(5, () -> {
            IItemHandler handler = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), Direction.UP);
            helper.assertTrue(handler != null, "AE2 interface must expose its item buffer");
            helper.assertTrue(handler.getSlots() > 0, "AE2 Interface must expose real storage slots");
            assertBufferEmpty(helper, handler);
            checks.accept(handler);
            helper.succeed();
        });
    }

    private static void roundTrip(GameTestHelper helper, IItemHandler handler, ItemStack offered) {
        helper.assertTrue(offered.getCount() > 0 && offered.getCount() <= offered.getMaxStackSize(),
                "AE2 must be tested with a legal source stack: " + offered);
        assertBufferEmpty(helper, handler);
        MaterialComposition expected = MaterialProfiles.require(offered);
        MaterialComposition explicit = MaterialStackData.get(offered, MaterialComponents.COMPOSITION);
        helper.assertTrue(insertAll(handler, offered, true).isEmpty(), "AE2 simulated insertion rejected " + offered);
        assertBufferEmpty(helper, handler);
        ItemStack remaining = insertAll(handler, offered, false);
        helper.assertTrue(remaining.isEmpty(), "AE2 rejected material " + offered);
        int storedCount = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stored = handler.getStackInSlot(slot);
            if (!stored.isEmpty()) {
                helper.assertTrue(stored.getCount() <= stored.getMaxStackSize()
                                && TestStackData.sameItemSameData(offered, stored)
                                && Objects.equals(explicit, MaterialStackData.get(stored, MaterialComponents.COMPOSITION)),
                        "AE2 buffer changed components or stored an illegal stack");
                storedCount += stored.getCount();
            }
        }
        helper.assertTrue(storedCount == offered.getCount(), "AE2 buffer count differs before extraction");
        int recovered = 0;
        MaterialComposition recoveredMass = MaterialComposition.ZERO;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack extracted = handler.extractItem(slot, 64, false);
            if (!extracted.isEmpty()) {
                helper.assertTrue(TestStackData.sameItemSameData(offered, extracted),
                        "AE2 changed material identity/components");
                helper.assertTrue(Objects.equals(explicit, MaterialStackData.get(extracted, MaterialComponents.COMPOSITION))
                                && expected.equals(MaterialProfiles.require(extracted)),
                        "AE2 extraction changed explicit/default material composition");
                recovered += extracted.getCount();
                recoveredMass = recoveredMass.plus(MaterialProfiles.require(extracted).times(extracted.getCount()));
            }
        }
        helper.assertTrue(recovered == offered.getCount(), "AE2 transfer lost or duplicated material");
        helper.assertTrue(recoveredMass.equals(expected.times(offered.getCount())), "AE2 transfer changed elemental mass");
        assertBufferEmpty(helper, handler);
    }

    private static ItemStack insertAll(IItemHandler handler, ItemStack offered, boolean simulate) {
        ItemStack remaining = offered.copy();
        for (int slot = 0; slot < handler.getSlots() && !remaining.isEmpty(); slot++) {
            remaining = handler.insertItem(slot, remaining, simulate);
        }
        return remaining;
    }

    private static void assertBufferEmpty(GameTestHelper helper, IItemHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            helper.assertTrue(handler.getStackInSlot(slot).isEmpty(), "AE2 buffer must be empty before/after each transfer");
        }
    }

    private static boolean requireAe2OrSkip(GameTestHelper helper, String test) {
        if (ModList.get().isLoaded("ae2")) {
            return true;
        }
        helper.assertTrue(!ModList.get().isLoaded("kubejs"), "The pack integration run must actually load AE2");
        LogUtils.getLogger().info("ASTRATECH_AE2_INTEROP_SKIP: {} — AE2 is absent; standalone startup is not evidence of AE2 compatibility", test);
        helper.succeed();
        return false;
    }

    private static ItemStack material(String element) {
        return switch (element) {
            case "iron" -> new ItemStack(Items.IRON_INGOT);
            case "copper" -> new ItemStack(Items.COPPER_INGOT);
            case "gold" -> new ItemStack(Items.GOLD_INGOT);
            default -> StandardMaterials.gram(MaterialDefinitions.pureElement(element));
        };
    }

    private static ItemStack registeredStack(String itemId) {
        ResourceLocation id = ResourceLocation.parse(itemId);
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id)
                .orElseThrow(() -> new IllegalStateException("Missing element item: " + id)));
    }

    private static TagKey<Item> tag(String id) {
        return TagKey.create(Registries.ITEM, ResourceLocation.parse(id));
    }
}
