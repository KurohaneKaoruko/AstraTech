package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialParticleCountComponent;
import org.astratech.material.StandardMaterials;
import org.astratech.material.StandardMatterComponent;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class Ae2DynamicMaterialInteropGameTests {
    private Ae2DynamicMaterialInteropGameTests() {
    }

    @GameTestGenerator
    public static List<TestFunction> ae2InterfaceTests() {
        if (!ModList.get().isLoaded("ae2")) {
            LogUtils.getLogger().info("ASTRATECH_AE2_DYNAMIC_INTEROP_SKIP: concurrent_g_kg_keys, sampled_lots_legacy_notes_impurity - AE2 is absent; no compatibility tests were registered or passed");
            return List.of();
        }
        return List.of(
                interfaceTest("ae2InterfaceRoundTripsConcurrentGramAndKilogramMaterialKeys",
                        Ae2DynamicMaterialInteropGameTests::ae2InterfaceRoundTripsConcurrentGramAndKilogramMaterialKeys),
                interfaceTest("ae2InterfaceSeparatesSampledLotsLegacyParticleNotesAndImpurityPackets",
                        Ae2DynamicMaterialInteropGameTests::ae2InterfaceSeparatesSampledLotsLegacyParticleNotesAndImpurityPackets));
    }

    private static TestFunction interfaceTest(String name, Consumer<GameTestHelper> checks) {
        return new TestFunction("defaultBatch", name.toLowerCase(Locale.ROOT), "astratech:empty",
                100, 0L, true, checks);
    }

    private static void ae2InterfaceRoundTripsConcurrentGramAndKilogramMaterialKeys(GameTestHelper helper) {
        withInterface(helper, handler -> {
            var iron = MaterialDefinitions.pureElement("iron");
            ItemStack ironGrams = StandardMaterials.gram(iron).copyWithCount(7);
            ItemStack ironKilograms = StandardMaterials.kilogram(iron).copyWithCount(3);
            for (ItemStack stack : List.of(ironGrams, ironKilograms)) {
                long unitMass = StandardMaterials.isGramItem(stack.getItem())
                        ? StandardMaterials.GRAM_MICROGRAMS : StandardMaterials.KILOGRAM_MICROGRAMS;
                helper.assertTrue(ledger(stack).totalMicrograms() == Math.multiplyExact(unitMass, stack.getCount())
                                && StandardMaterials.requireIdentity(stack).equals(iron)
                                && MaterialStackData.has(stack, MaterialComponents.STANDARD_PARTICLE_COUNT),
                        "The current element factories must produce exact g/kg units with their optional particle notes");
            }

            ItemStack calciteGrams = legacyUnit(MaterialDefinitions.standardUnitLot(MaterialCatalog.CALCIUM_CARBONATE,
                    StandardMaterials.GRAM_MICROGRAMS), false).copyWithCount(5);
            ItemStack calciteKilograms = legacyUnit(MaterialDefinitions.standardUnitLot(MaterialCatalog.CALCIUM_CARBONATE,
                    StandardMaterials.KILOGRAM_MICROGRAMS), true).copyWithCount(2);
            roundTripGroup(helper, handler, List.of(ironGrams, ironKilograms,
                    packetForLegacyBatch(helper, calciteGrams), packetForLegacyBatch(helper, calciteKilograms),
                    calciteGrams, calciteKilograms));

            ItemStack liningGrams = legacyUnit(MaterialDefinitions.standardUnitLot(MaterialCatalog.LINING_MIX,
                    StandardMaterials.GRAM_MICROGRAMS), false).copyWithCount(4);
            ItemStack liningKilograms = legacyUnit(MaterialDefinitions.standardUnitLot(MaterialCatalog.LINING_MIX,
                    StandardMaterials.KILOGRAM_MICROGRAMS), true).copyWithCount(6);
            roundTripGroup(helper, handler, List.of(
                    packetForLegacyBatch(helper, liningGrams), packetForLegacyBatch(helper, liningKilograms),
                    liningGrams, liningKilograms));
            LogUtils.getLogger().info("ASTRATECH_AE2_DYNAMIC_INTEROP_PASS: concurrent_g_kg_keys - current iron units, complete compound/mixture packets and manually constructed legacy g/kg payloads retained distinct keys, exact quantities and lot ledgers in the loaded AE2 Interface item buffer");
        });
    }

    private static void ae2InterfaceSeparatesSampledLotsLegacyParticleNotesAndImpurityPackets(GameTestHelper helper) {
        withInterface(helper, handler -> {
            ItemStack iron = StandardMaterials.gram(MaterialDefinitions.pureElement("iron"));
            ItemStack calcite = legacyUnit(MaterialDefinitions.standardUnitLot(MaterialCatalog.CALCIUM_CARBONATE,
                    StandardMaterials.KILOGRAM_MICROGRAMS), true);
            // Persisted optional compound annotations remain readable, without calling a new compound-unit factory.
            MaterialStackData.set(calcite, MaterialComponents.STANDARD_PARTICLE_COUNT, new MaterialParticleCountComponent(
                    MaterialDefinitions.standardUnitParticleCount(MaterialCatalog.CALCIUM_CARBONATE,
                            StandardMaterials.KILOGRAM_MICROGRAMS).orElseThrow()));
            ItemStack legacyIron = withoutParticleNote(helper, iron);
            ItemStack legacyCalcite = withoutParticleNote(helper, calcite);

            // Saved sampled-mixture units are compatibility fixtures; current batches use complete packets.
            ItemStack sampleA = legacyUnit(sampledWaterLot(900_000L, 100_000L), false);
            ItemStack sampleB = legacyUnit(sampledWaterLot(800_000L, 200_000L), false);
            helper.assertTrue(sampleA.is(sampleB.getItem())
                            && StandardMaterials.requireIdentity(sampleA).equals(StandardMaterials.requireIdentity(sampleB))
                            && !StandardMaterials.requireLot(sampleA).equals(StandardMaterials.requireLot(sampleB))
                            && !TestStackData.sameItemSameData(sampleA, sampleB)
                            && ledger(sampleA).totalMicrograms() == StandardMaterials.GRAM_MICROGRAMS
                            && ledger(sampleB).totalMicrograms() == StandardMaterials.GRAM_MICROGRAMS,
                    "Two saved 1 g samples of the same item and natural-water identity must retain different actual lots");

            MaterialLedger packetContents = new MaterialLedger(Map.of(
                    MaterialLot.fixed(MaterialDefinitions.pureElement("iron")), 250_000L,
                    MaterialDefinitions.lot(MaterialCatalog.CALCIUM_CARBONATE, 750_000L), 750_000L));
            ItemStack packet = ImpurityMaterials.create(packetContents);
            helper.assertTrue(packet.getCount() == 1 && packet.getMaxStackSize() == 1
                            && packetContents.amountsMicrograms().size() == 2
                            && packetContents.totalMicrograms() == StandardMaterials.GRAM_MICROGRAMS
                            && ImpurityMaterials.requireContents(packet).equals(packetContents)
                            && ledger(packet).equals(packetContents),
                    "The real nonstackable impurity packet must carry exactly 1 g in two complete material lots");

            roundTripGroup(helper, handler, List.of(
                    iron.copyWithCount(6), legacyIron.copyWithCount(2),
                    calcite.copyWithCount(3), legacyCalcite.copyWithCount(1),
                    sampleA.copyWithCount(4), sampleB.copyWithCount(2),
                    packetForLegacyBatch(helper, sampleA.copyWithCount(4)),
                    packetForLegacyBatch(helper, sampleB.copyWithCount(2))));
            roundTripGroup(helper, handler, List.of(iron.copyWithCount(6), legacyIron.copyWithCount(2), packet));
            LogUtils.getLogger().info("ASTRATECH_AE2_DYNAMIC_INTEROP_PASS: sampled_lots_legacy_notes_impurity - current sampled packets, distinct saved sample lots, present/absent optional particle notes and the exact two-lot 1 g packet retained their complete keys and ledgers in the loaded AE2 Interface item buffer");
        });
    }

    /** Saved payload fixture deliberately bypassing factories that now reject compound and mixture units. */
    private static ItemStack legacyUnit(MaterialLot lot, boolean kilogram) {
        ItemStack legacy = new ItemStack(kilogram ? ModContent.MATERIAL_KILOGRAM.get() : ModContent.MATERIAL_GRAM.get());
        MaterialStackData.set(legacy, MaterialComponents.STANDARD_MATTER, new StandardMatterComponent(lot));
        return legacy;
    }

    private static ItemStack packetForLegacyBatch(GameTestHelper helper, ItemStack legacy) {
        MaterialLedger source = ledger(legacy);
        List<ItemStack> packed = StandardMaterials.pack(StandardMaterials.requireLot(legacy), source.totalMicrograms());
        helper.assertTrue(packed.size() == 1, "A current non-element batch must be retained in one complete packet");
        ItemStack packet = packed.get(0);
        helper.assertTrue(ImpurityMaterials.isImpurity(packet.getItem()) && packet.getCount() == 1
                        && packet.getMaxStackSize() == 1
                        && !MaterialStackData.has(packet, MaterialComponents.STANDARD_MATTER)
                        && !MaterialStackData.has(packet, MaterialComponents.STANDARD_PARTICLE_COUNT)
                        && ImpurityMaterials.requireContents(packet).equals(source) && ledger(packet).equals(source)
                        && !TestStackData.sameItemSameData(packet, legacy),
                "A current packet and saved units for the same mass must retain the exact same lot ledger under distinct keys");
        return packet;
    }

    private static ItemStack withoutParticleNote(GameTestHelper helper, ItemStack annotated) {
        helper.assertTrue(MaterialStackData.has(annotated, MaterialComponents.STANDARD_PARTICLE_COUNT),
                "The current element or explicit saved compound fixture must start with a real particle annotation");
        ItemStack legacy = annotated.copy();
        MaterialStackData.remove(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT);
        helper.assertTrue(!MaterialStackData.has(legacy, MaterialComponents.STANDARD_PARTICLE_COUNT)
                        && legacy.is(annotated.getItem())
                        && StandardMaterials.requireLot(legacy).equals(StandardMaterials.requireLot(annotated))
                        && ledger(legacy).equals(ledger(annotated))
                        && !TestStackData.sameItemSameData(annotated, legacy),
                "Removing the optional annotation models an old stack with the same material identity, lot and mass");
        return legacy;
    }

    private static MaterialLot sampledWaterLot(long waterMicrograms, long calciteMicrograms) {
        return MaterialLot.mixture(MaterialCatalog.NATURAL_WATER, new MaterialLedger(Map.of(
                MaterialDefinitions.lot(MaterialCatalog.WATER, waterMicrograms), waterMicrograms,
                MaterialDefinitions.lot(MaterialCatalog.CALCIUM_CARBONATE, calciteMicrograms), calciteMicrograms)));
    }

    private static void withInterface(GameTestHelper helper, Consumer<IItemHandler> checks) {
        ResourceLocation id = ResourceLocation.parse("ae2:interface");
        var block = BuiltInRegistries.BLOCK.getOptional(id)
                .orElseThrow(() -> new IllegalStateException("Loaded AE2 is missing its actual Interface block: " + id));
        helper.assertTrue(!block.defaultBlockState().isAir(), "The actual registered AE2 Interface must be a block");
        BlockPos pos = new BlockPos(3, 1, 3);
        helper.setBlock(pos, block);
        helper.runAfterDelay(5, () -> {
            IItemHandler handler = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(pos), Direction.UP);
            helper.assertTrue(handler != null && handler.getSlots() > 0,
                    "The loaded AE2 Interface must expose its real item buffer through the standard block capability");
            assertBufferEmpty(helper, handler);
            checks.accept(handler);
            helper.succeed();
        });
    }

    private static void roundTripGroup(GameTestHelper helper, IItemHandler handler, List<ItemStack> offered) {
        helper.assertTrue(offered.size() < 9 && handler.getSlots() >= offered.size(),
                "Each concurrent group must fit within the actual Interface's limited buffer slots");
        List<ItemStack> expected = offered.stream().map(ItemStack::copy).toList();
        for (int index = 0; index < expected.size(); index++) {
            ItemStack source = expected.get(index);
            helper.assertTrue(!source.isEmpty() && source.getCount() > 0 && source.getCount() <= source.getMaxStackSize(),
                    "Every offered stack must have a legal count: key " + index);
            ledger(source);
            helper.assertTrue(keyIndex(expected.subList(0, index), source) == -1,
                    "Concurrent fixtures must represent distinct item/component keys: key " + index);
        }
        assertBufferEmpty(helper, handler);

        // Keep earlier keys in the live buffer while each subsequent key is simulated and then inserted.
        List<ItemStack> inserted = new ArrayList<>();
        for (ItemStack source : expected) {
            List<ItemStack> before = snapshot(handler);
            helper.assertTrue(insertAll(handler, source, true).isEmpty(), "Simulated insertion must accept the complete stack");
            assertSnapshot(helper, handler, before, "Simulated insertion must leave every buffered key unchanged");
            helper.assertTrue(insertAll(handler, source, false).isEmpty(), "Actual insertion must accept the complete stack");
            inserted.add(source);
            assertContents(helper, inserted, snapshot(handler), "actual insertion");
        }
        assertContents(helper, expected, snapshot(handler), "all keys stored concurrently");

        List<ItemStack> beforeExtraction = snapshot(handler);
        List<ItemStack> simulated = new ArrayList<>();
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stored = beforeExtraction.get(slot);
            ItemStack first = stored.isEmpty() ? ItemStack.EMPTY : stored.copyWithCount(1);
            helper.assertTrue(ItemStack.matches(first, handler.extractItem(slot, 1, true)),
                    "Simulated partial extraction must return one unchanged item or an empty slot: " + slot);
            assertSnapshot(helper, handler, beforeExtraction, "Simulated partial extraction must not change the buffer");
            ItemStack extracted = handler.extractItem(slot, 64, true);
            helper.assertTrue(ItemStack.matches(stored, extracted),
                    "Simulated full extraction must return the exact stored count and components: slot " + slot);
            simulated.add(extracted.copy());
            assertSnapshot(helper, handler, beforeExtraction, "Simulated full extraction must not change the buffer");
        }
        assertContents(helper, expected, simulated, "simulated extraction");

        List<ItemStack> recovered = new ArrayList<>();
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stored = beforeExtraction.get(slot);
            ItemStack first = handler.extractItem(slot, 1, false);
            helper.assertTrue(ItemStack.matches(stored.isEmpty() ? ItemStack.EMPTY : stored.copyWithCount(1), first),
                    "Actual partial extraction must retain the complete key: slot " + slot);
            recovered.add(first.copy());
            ItemStack remaining = stored.getCount() <= 1 ? ItemStack.EMPTY : stored.copyWithCount(stored.getCount() - 1);
            ItemStack rest = handler.extractItem(slot, 64, false);
            helper.assertTrue(ItemStack.matches(remaining, rest),
                    "Actual full extraction must return exactly the remaining count and components: slot " + slot);
            recovered.add(rest.copy());
        }
        assertContents(helper, expected, recovered, "actual extraction");
        assertBufferEmpty(helper, handler);
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            helper.assertTrue(handler.extractItem(slot, 64, true).isEmpty()
                            && handler.extractItem(slot, 64, false).isEmpty(),
                    "A second extraction from the drained buffer must be empty: slot " + slot);
        }
        assertBufferEmpty(helper, handler);
    }

    private static void assertContents(GameTestHelper helper, List<ItemStack> expected,
                                       List<ItemStack> actual, String phase) {
        int[] counts = new int[expected.size()];
        MaterialLedger recovered = MaterialLedger.EMPTY;
        for (ItemStack stack : actual) {
            if (stack.isEmpty()) {
                continue;
            }
            int key = keyIndex(expected, stack);
            helper.assertTrue(key >= 0, phase + " produced an unknown or changed item/component key: " + stack);
            ItemStack source = expected.get(key);
            helper.assertTrue(stack.getCount() > 0 && stack.getCount() <= stack.getMaxStackSize(),
                    phase + " produced an illegal stack count: key " + key);
            helper.assertTrue(Objects.equals(MaterialStackData.get(source, MaterialComponents.STANDARD_PARTICLE_COUNT),
                            MaterialStackData.get(stack, MaterialComponents.STANDARD_PARTICLE_COUNT))
                            && ledger(stack).equals(ledger(source.copyWithCount(stack.getCount()))),
                    phase + " changed the optional particle count or complete per-key lot ledger: key " + key);
            counts[key] = Math.addExact(counts[key], stack.getCount());
            recovered = recovered.plus(ledger(stack));
        }
        MaterialLedger expectedLedger = MaterialLedger.EMPTY;
        for (int key = 0; key < expected.size(); key++) {
            helper.assertTrue(counts[key] == expected.get(key).getCount(),
                    phase + " lost, merged or duplicated items for an exact item/component key: " + key);
            expectedLedger = expectedLedger.plus(ledger(expected.get(key)));
        }
        helper.assertTrue(recovered.equals(expectedLedger), phase + " must preserve the complete MaterialLedger, including nested lots");
    }

    private static int keyIndex(List<ItemStack> keys, ItemStack stack) {
        for (int index = 0; index < keys.size(); index++) {
            if (TestStackData.sameItemSameData(keys.get(index), stack)) {
                return index;
            }
        }
        return -1;
    }

    private static MaterialLedger ledger(ItemStack stack) {
        return MaterialStackPacking.readCanonicalStack(stack);
    }

    private static ItemStack insertAll(IItemHandler handler, ItemStack offered, boolean simulate) {
        ItemStack remaining = offered.copy();
        for (int slot = 0; slot < handler.getSlots() && !remaining.isEmpty(); slot++) {
            remaining = handler.insertItem(slot, remaining, simulate);
        }
        return remaining;
    }

    private static List<ItemStack> snapshot(IItemHandler handler) {
        List<ItemStack> stacks = new ArrayList<>(handler.getSlots());
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            stacks.add(handler.getStackInSlot(slot).copy());
        }
        return List.copyOf(stacks);
    }

    private static void assertSnapshot(GameTestHelper helper, IItemHandler handler,
                                        List<ItemStack> expected, String message) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            helper.assertTrue(ItemStack.matches(expected.get(slot), handler.getStackInSlot(slot)), message + ": slot " + slot);
        }
    }

    private static void assertBufferEmpty(GameTestHelper helper, IItemHandler handler) {
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            helper.assertTrue(handler.getStackInSlot(slot).isEmpty(), "AE2 Interface item buffer must be empty: slot " + slot);
        }
    }
}
