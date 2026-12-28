package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.nbt.CompoundTag;
import org.astratech.content.kiln.AtmosphereLedger;
import org.astratech.content.kiln.KilnRecipe;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.astratech.content.kiln.KilnBlock;
import org.astratech.content.kiln.KilnBlockEntity;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class KilnGameTests {
    private static final BlockPos CENTER = new BlockPos(3, 2, 3);

    private KilnGameTests() {
    }

    @GameTest(template = "empty")
    public static void structureSupportsAllDirections(GameTestHelper helper) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            KilnBlockEntity kiln = build(helper, direction);
            helper.assertTrue(kiln.isFormed(), "Kiln must form facing " + direction);
            helper.setBlock(CENTER.offset(1, -1, 1), Blocks.AIR);
            helper.assertTrue(!kiln.isFormed(), "Missing floor must invalidate kiln");
            helper.setBlock(CENTER.offset(1, -1, 1), ModContent.KILN_BRICKS.get());
            helper.setBlock(CENTER.above(), Blocks.STONE);
            helper.assertTrue(!kiln.isFormed(), "Blocked top opening must invalidate kiln");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 500)
    public static void batchConservesInputsAndProducesCopper(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper, Direction.NORTH);
        KilnRecipe recipe = copperRecipe(helper);
        MaterialComposition before = material(new ItemStack(Items.RAW_COPPER, 4))
                .plus(material(new ItemStack(Items.CHARCOAL)));
        feed(kiln, 4, 1);
        helper.runAfterDelay(430, () -> {
            assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 0);
            assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 0);
            assertCopperBatch(helper, kiln);
            assertStack(helper, kiln, KilnBlockEntity.RESIDUE, ModContent.COPPER_SLAG.get(), 1);
            MaterialComposition products = material(kiln.automationInventory().getStackInSlot(KilnBlockEntity.OUTPUT))
                    .plus(material(kiln.automationInventory().getStackInSlot(KilnBlockEntity.RESIDUE)))
                    .plus(recipe.emissions());
            helper.assertTrue(before.equals(products), "Every element, including ash and gas, must balance exactly");
            helper.assertTrue(before.totalMicrograms() == 5_808_000_000_000L,
                    "The calibrated cubic-metre basis must produce a 5808 kg batch");
            MaterialComposition atmospheric = AtmosphereLedger.get(helper.getLevel()).emitted();
            recipe.emissions().elements().forEach((element, mass) -> helper.assertTrue(
                    atmospheric.elements().getOrDefault(element, 0L) >= mass,
                    "Vented " + element + " must remain in the world's atmosphere account"));
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void insufficientFeedDoesNotBurnCharcoal(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper, Direction.NORTH);
        feed(kiln, 3, 1);
        helper.runAfterDelay(45, () -> {
            assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 3);
            assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 1);
            helper.assertTrue(kiln.progress() == 0, "Incomplete batch must remain idle");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void automationRejectsCoalAndProtectsInputs(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper, Direction.NORTH);
        IItemHandler inventory = kiln.automationInventory();
        helper.assertTrue(inventory.insertItem(1, new ItemStack(Items.COAL), false).getCount() == 1,
                "Mineral coal is outside the first recipe's reductant tag");
        helper.assertTrue(inventory.insertItem(2, new ItemStack(Items.COPPER_INGOT), false).getCount() == 1,
                "Automation cannot insert into output");
        feed(kiln, 4, 1);
        helper.assertTrue(inventory.extractItem(0, 64, false).isEmpty(), "Hoppers cannot steal active feed");
        helper.assertTrue(inventory.extractItem(1, 64, false).isEmpty(), "Hoppers cannot steal reductant");
        ((ItemStackHandler) inventory).setStackInSlot(2, new ItemStack(Items.COPPER_INGOT, 64));
        helper.runAfterDelay(45, () -> {
            assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 1);
            helper.assertTrue(kiln.progress() == 0, "Full output must not consume fuel or start a batch");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 550)
    public static void brokenStructureAbortsWithoutFreeOutput(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper, Direction.NORTH);
        feed(kiln, 4, 1);
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(kiln.progress() > 0, "Batch must be active before damage");
            helper.setBlock(CENTER.offset(1, -1, 1), Blocks.AIR);
        });
        helper.runAfterDelay(90, () -> {
            helper.assertTrue(kiln.progress() == 0, "Broken structure must cancel progress");
            assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 4);
            assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 1);
            assertStack(helper, kiln, KilnBlockEntity.OUTPUT, Items.COPPER_INGOT, 0);
            helper.setBlock(CENTER.offset(1, -1, 1), ModContent.KILN_BRICKS.get());
        });
        helper.runAfterDelay(490, () -> {
            assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 0);
            assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 0);
            assertCopperBatch(helper, kiln);
            assertStack(helper, kiln, KilnBlockEntity.RESIDUE, ModContent.COPPER_SLAG.get(), 1);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 550)
    public static void savedBatchResumesWithoutSecondFuelPayment(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper, Direction.NORTH);
        feed(kiln, 4, 1);
        BlockPos controller = CENTER.north();
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(kiln.progress() > 0, "Save must happen during an active batch");
            var level = helper.getLevel();
            var data = kiln.saveWithFullMetadata();
            BlockEntity restored = BlockEntity.loadStatic(helper.absolutePos(controller), kiln.getBlockState(),
                    data);
            helper.assertTrue(restored instanceof KilnBlockEntity, "Block entity must deserialize");
            level.removeBlockEntity(helper.absolutePos(controller));
            level.setBlockEntity(restored);
        });
        helper.runAfterDelay(490, () -> {
            KilnBlockEntity restored = org.astratech.gametest.TestStackData.getBlockEntity(helper, controller);
            assertStack(helper, restored, KilnBlockEntity.INPUT, Items.RAW_COPPER, 0);
            assertStack(helper, restored, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 0);
            assertCopperBatch(helper, restored);
            assertStack(helper, restored, KilnBlockEntity.RESIDUE, ModContent.COPPER_SLAG.get(), 1);
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void fullSlagOutputPausesWithoutConsumingInputs(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper, Direction.NORTH);
        feed(kiln, 4, 1);
        ((ItemStackHandler) kiln.automationInventory()).setStackInSlot(KilnBlockEntity.RESIDUE,
                ModContent.COPPER_SLAG.toStack(64));
        helper.runAfterDelay(45, () -> {
            assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 4);
            assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 1);
            helper.assertTrue(kiln.progress() == 0, "Residue capacity is required before work starts");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void alteredFeedCompositionCannotCreateCopper(GameTestHelper helper) {
        KilnBlockEntity kiln = build(helper, Direction.NORTH);
        ItemStack wrongFeed = new ItemStack(Items.RAW_COPPER, 4);
        MaterialStackData.set(wrongFeed, MaterialComponents.COMPOSITION, new MaterialComposition(java.util.Map.of("silicon", 1L)));
        kiln.automationInventory().insertItem(KilnBlockEntity.INPUT, wrongFeed, false);
        kiln.automationInventory().insertItem(KilnBlockEntity.REDUCTANT, new ItemStack(Items.CHARCOAL), false);
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(kiln.progress() == 0, "An item tag alone cannot bypass elemental conservation");
            assertStack(helper, kiln, KilnBlockEntity.INPUT, Items.RAW_COPPER, 4);
            assertStack(helper, kiln, KilnBlockEntity.REDUCTANT, Items.CHARCOAL, 1);
            assertStack(helper, kiln, KilnBlockEntity.OUTPUT, Items.COPPER_INGOT, 0);
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void atmosphereAccountPersistsIndependentlyOfMachine(GameTestHelper helper) {
        MaterialComposition gas = copperRecipe(helper).emissions();
        AtmosphereLedger ledger = new AtmosphereLedger();
        ledger.record(gas);
        CompoundTag saved = ledger.save(new CompoundTag());
        AtmosphereLedger restored = AtmosphereLedger.load(saved);
        helper.assertTrue(restored.emitted().equals(gas), "Vented gas must survive save/load without a machine");
        helper.assertTrue(saved.getCompound("Emitted").contains("carbon"), "Atmosphere save must retain elemental identities");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void packRecipeBoundaryMatchesLoadedEnvironment(GameTestHelper helper) {
        boolean pack = ModList.get().isLoaded("kubejs");
        for (String source : new String[]{"raw_copper", "copper_ore", "deepslate_copper_ore"}) {
            for (String process : new String[]{"smelting", "blasting"}) {
                var id = ResourceLocation.withDefaultNamespace("copper_ingot_from_" + process + "_" + source);
                boolean exists = helper.getLevel().getRecipeManager().byKey(id).isPresent();
                helper.assertTrue(exists != pack, "Vanilla recipe boundary is wrong: " + id);
            }
        }
        helper.succeed();
    }

    private static KilnBlockEntity build(GameTestHelper helper, Direction facing) {
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    helper.setBlock(CENTER.offset(x, y, z), y >= 0 && x == 0 && z == 0
                            ? Blocks.AIR : ModContent.KILN_BRICKS.get());
                }
            }
        }
        BlockPos controller = CENTER.relative(facing);
        helper.setBlock(controller, ModContent.REDUCTION_KILN.get().defaultBlockState().setValue(KilnBlock.FACING, facing));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, controller);
    }

    private static void feed(KilnBlockEntity kiln, int copper, int charcoal) {
        kiln.automationInventory().insertItem(KilnBlockEntity.INPUT, new ItemStack(Items.RAW_COPPER, copper), false);
        kiln.automationInventory().insertItem(KilnBlockEntity.REDUCTANT, new ItemStack(Items.CHARCOAL, charcoal), false);
    }

    private static KilnRecipe copperRecipe(GameTestHelper helper) {
        return (KilnRecipe) helper.getLevel().getRecipeManager()
                .byKey(ResourceLocation.parse("astratech:copper_reduction")).orElseThrow();
    }

    private static MaterialComposition material(ItemStack stack) {
        return MaterialProfiles.find(stack).orElseThrow().times(stack.getCount());
    }

    private static void assertCopperBatch(GameTestHelper helper, KilnBlockEntity kiln) {
        var actual = kiln.automationInventory().getStackInSlot(KilnBlockEntity.OUTPUT);
        var ledger = org.astratech.material.ImpurityMaterials.requireContents(actual);
        helper.assertTrue(actual.getCount() == 1 && ledger.totalMicrograms() == 4_032_000_000_000L
                        && ledger.elementalComposition().equals(new MaterialComposition(java.util.Map.of("copper", 4_032_000_000_000L))),
                "The real copper batch preserves all 4032 kg for later mould casting");
    }

    private static void assertStack(GameTestHelper helper, KilnBlockEntity kiln, int slot,
                                    net.minecraft.world.item.Item item, int count) {
        ItemStack actual = kiln.automationInventory().getStackInSlot(slot);
        helper.assertTrue(actual.getCount() == count && (count == 0 || actual.is(item)),
                "Unexpected stack in slot " + slot + ": " + actual + " (expected " + count + ")");
    }
}
