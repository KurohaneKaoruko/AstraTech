package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import com.mojang.logging.LogUtils;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.standardization.StandardizationBlockEntity;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;
import org.astratech.material.StandardMaterials;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MekanismMaterialInteropGameTests {
    // Explicit item and recipe IDs verified against Mekanism 1.21.1-10.7.19.85.
    private static final List<DustCase> CASES = List.of(
            new DustCase("mekanism:dust_iron", "minecraft:iron_ingot", 873L, new BlockPos(1, 2, 3),
                    "mekanism:processing/iron/ingot/from_dust_smelting", "mekanism:dirty_dust_iron"),
            new DustCase("mekanism:dust_copper", "minecraft:copper_ingot", 1_008L, new BlockPos(3, 2, 3),
                    "mekanism:processing/copper/ingot/from_dust_smelting", "mekanism:clump_iron"),
            new DustCase("mekanism:dust_gold", "minecraft:gold_ingot", 2_160L, new BlockPos(5, 2, 3),
                    "mekanism:processing/gold/ingot/from_dust_smelting", "mekanism:shard_iron"));

    private MekanismMaterialInteropGameTests() {
    }

    @GameTest(template = "empty")
    public static void loadedMekanismDustStandardizesToExactVanillaIngotLedgersAndRejectsUnprofiledForms(GameTestHelper helper) {
        if (!requireMekanismOrSkip(helper, "dust_standardization")) {
            return;
        }
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            ServerPlayer player = players.create();
            for (DustCase test : CASES) {
                assertDustStandardization(helper, player, test);
            }
        }
        LogUtils.getLogger().info("ASTRATECH_MEKANISM_MATERIAL_INTEROP_PASS: dust_standardization - loaded iron/copper/gold dust produced 873/1008/2160 kg with exact vanilla ingot ledgers; dirty_dust_iron/clump_iron/shard_iron rejected");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedMekanismDustSmeltingAssemblesOneEqualLedgerVanillaIngotWithoutChangingInput(GameTestHelper helper) {
        if (!requireMekanismOrSkip(helper, "dust_smelting")) {
            return;
        }
        for (DustCase test : CASES) {
            ItemStack dust = registeredStack(test.dustId());
            ItemStack ingot = registeredStack(test.ingotId());
            MaterialLedger expected = vanillaIngotLedger(helper, test, ingot);
            ResourceLocation recipeId = ResourceLocation.parse(test.recipeId());
            var holder = helper.getLevel().getRecipeManager().getAllRecipesFor(RecipeType.SMELTING).stream()
                    .filter(candidate -> candidate.getId().equals(recipeId))
                    .findFirst().orElseThrow(() -> new IllegalStateException("Missing loaded smelting recipe: " + recipeId));
            var recipe = holder;
            helper.assertTrue(recipe.getType() == RecipeType.SMELTING
                            && ResourceLocation.parse("minecraft:smelting").equals(
                            BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer())),
                    "The actual Mekanism dust route must use vanilla smelting: " + recipeId);
            helper.assertTrue(ledger(dust).equals(expected),
                    "One registered dust must carry the complete vanilla ingot ledger before smelting: " + test.dustId());

            ItemStack before = dust.copy();
            SingleRecipeInput input = new SingleRecipeInput(dust);
            helper.assertTrue(recipe.matches(input, helper.getLevel()),
                    "The loaded smelting recipe must match one actual registered dust: " + recipeId);
            helper.assertTrue(ItemStack.matches(before, dust) && ItemStack.matches(before, input.item()),
                    "Smelting matches must preserve the exact input count and components: " + recipeId);
            ItemStack result = recipe.assemble(input, helper.getLevel().registryAccess());
            helper.assertTrue(ItemStack.matches(ingot, result),
                    "Actual smelting assembly must return exactly one corresponding vanilla ingot: " + recipeId);
            helper.assertTrue(ItemStack.matches(before, dust) && ItemStack.matches(before, input.item())
                            && ledger(dust).equals(expected) && ledger(result).equals(expected),
                    "Assembly must preserve its input and the complete material lot ledger, including mass: " + recipeId);
        }
        LogUtils.getLogger().info("ASTRATECH_MEKANISM_MATERIAL_INTEROP_PASS: dust_smelting - three loaded vanilla SMELTING recipes matched and assembled 1:1 vanilla ingots with exact lot ledgers and unchanged dust inputs");
        helper.succeed();
    }

    private static void assertDustStandardization(GameTestHelper helper, ServerPlayer player, DustCase test) {
        BlockPos pos = test.bench();
        helper.setBlock(pos.north(2).below(), Blocks.STONE);
        helper.setBlock(pos, StandardizationContent.STANDARDIZATION_MACHINE.get());
        StandardizationBlockEntity machine = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
        helper.assertTrue(machine != null, "The standardizer must be a live block entity: " + test.dustId());
        IItemHandler inventory = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, machine.getBlockPos(), Direction.UP);
        helper.assertTrue(inventory != null && inventory == machine.automationInventory()
                        && inventory.getSlots() == StandardizationBlockEntity.INPUT_SLOTS + 36,
                "The live machine capability must expose the actual input and 36 output slots");
        assertInventoryEmpty(helper, inventory);
        assertUnprofiledItemRejected(helper, inventory, test.unprofiledItemId());

        ItemStack dust = registeredStack(test.dustId());
        ItemStack ingot = registeredStack(test.ingotId());
        MaterialLedger expected = vanillaIngotLedger(helper, test, ingot);
        helper.assertTrue(MaterialProfiles.require(dust).equals(MaterialProfiles.require(ingot))
                        && MaterialProfiles.lot(dust).equals(MaterialProfiles.lot(ingot))
                        && ledger(dust).equals(expected),
                "The actual registered dust must have the same explicit profile and canonical lot as its vanilla ingot: " + test.dustId());
        helper.assertTrue(inventory.isItemValid(0, dust)
                        && inventory.insertItem(0, dust.copy(), false).isEmpty()
                        && ItemStack.matches(dust, inventory.getStackInSlot(0)),
                "Exactly one registered dust must enter the actual automation input: " + test.dustId());
        helper.assertTrue(inventory.extractItem(0, 64, false).isEmpty()
                        && ItemStack.matches(dust, inventory.getStackInSlot(0)),
                "Automation must retain the single reserved feed until the real player operates the machine");

        BlockPos absolute = machine.getBlockPos();
        player.setPos(absolute.getX() + 0.5, absolute.getY(), absolute.getZ() - 1.5);
        helper.assertTrue(player.serverLevel() == helper.getLevel() && player.isAlive() && !player.isSpectator(),
                "The operator must be a live real server player in the machine's level");
        machine.operate(player);
        helper.assertTrue(machine.status() == StandardizationBlockEntity.Status.READY,
                "One operation on its own machine must standardize the dust without a cooldown conflict: " + test.dustId());
        for (int slot = 0; slot < StandardizationBlockEntity.INPUT_SLOTS; slot++) {
            helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(),
                    "The single dust input must be consumed exactly once: " + test.dustId() + ", slot " + slot);
        }
        assertAndCollectKilograms(helper, inventory, expected, MaterialProfiles.lot(ingot).orElseThrow(), test);
    }

    private static void assertUnprofiledItemRejected(GameTestHelper helper, IItemHandler inventory, String itemId) {
        ItemStack rejected = registeredStack(itemId).copyWithCount(3);
        helper.assertTrue(rejected.getCount() <= rejected.getMaxStackSize()
                        && MaterialProfiles.find(rejected).isEmpty() && MaterialProfiles.lot(rejected).isEmpty()
                        && MaterialProfiles.identity(rejected).isEmpty() && MaterialProfiles.refiningLedger(rejected).isEmpty()
                        && !MaterialProfiles.isRefiningAllowed(rejected),
                "The registered non-allowlisted Mekanism form must remain unprofiled and untrusted: " + itemId);
        for (int slot = 0; slot < StandardizationBlockEntity.INPUT_SLOTS; slot++) {
            helper.assertTrue(!inventory.isItemValid(slot, rejected),
                    "Every actual standardizer input slot must reject the unprofiled item: " + itemId);
            ItemStack simulated = inventory.insertItem(slot, rejected.copy(), true);
            ItemStack returned = inventory.insertItem(slot, rejected.copy(), false);
            helper.assertTrue(ItemStack.matches(rejected, simulated) && ItemStack.matches(rejected, returned)
                            && inventory.getStackInSlot(slot).isEmpty(),
                    "Simulated and real automation insertion must return all three rejected items unchanged: " + itemId);
        }
        assertInventoryEmpty(helper, inventory);
    }

    private static void assertAndCollectKilograms(GameTestHelper helper, IItemHandler inventory,
                                                  MaterialLedger expected, MaterialLot expectedLot, DustCase test) {
        long kilograms = 0;
        MaterialLedger collected = MaterialLedger.EMPTY;
        for (int slot = StandardizationBlockEntity.INPUT_SLOTS; slot < inventory.getSlots(); slot++) {
            ItemStack stored = inventory.getStackInSlot(slot).copy();
            if (stored.isEmpty()) {
                continue;
            }
            helper.assertTrue(stored.getCount() <= stored.getMaxStackSize()
                            && stored.getCount() <= inventory.getSlotLimit(slot)
                            && StandardMaterials.isKilogramItem(stored.getItem())
                            && MaterialStackData.has(stored, MaterialComponents.STANDARD_MATTER)
                            && StandardMaterials.requireLot(stored).equals(expectedLot),
                    "Every physical output must be a legal kilogram stack carrying the exact vanilla ingot lot: " + test.dustId());
            ItemStack extracted = inventory.extractItem(slot, 64, false);
            helper.assertTrue(ItemStack.matches(stored, extracted) && inventory.getStackInSlot(slot).isEmpty(),
                    "Automation must extract every output item with its exact components and count: slot " + slot);
            kilograms = Math.addExact(kilograms, extracted.getCount());
            collected = collected.plus(ledger(extracted));
        }
        helper.assertTrue(kilograms == test.kilograms() && collected.equals(expected),
                "Actual collected outputs must contain " + test.kilograms()
                        + " kilogram items and reconstruct the complete vanilla ingot ledger: " + test.dustId());
        assertInventoryEmpty(helper, inventory);
    }

    private static MaterialLedger vanillaIngotLedger(GameTestHelper helper, DustCase test, ItemStack ingot) {
        // Read the calibrated vanilla item; do not use a packing preview to construct expected products.
        MaterialLedger expected = ledger(ingot);
        helper.assertTrue(ingot.getCount() == 1 && expected.amountsMicrograms().size() == 1
                        && expected.totalMicrograms() == Math.multiplyExact(test.kilograms(), StandardMaterials.KILOGRAM_MICROGRAMS),
                "The actual vanilla ingot must retain its independently calibrated kilogram mass: " + test.ingotId());
        return expected;
    }

    private static MaterialLedger ledger(ItemStack stack) {
        return MaterialProfiles.refiningLedger(stack).orElseThrow(() -> new IllegalStateException(
                "Actual stack has no complete refining ledger: " + stack));
    }

    private static void assertInventoryEmpty(GameTestHelper helper, IItemHandler inventory) {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            helper.assertTrue(inventory.getStackInSlot(slot).isEmpty(), "Standardizer slot must be empty: " + slot);
        }
    }

    private static ItemStack registeredStack(String itemId) {
        ResourceLocation id = ResourceLocation.parse(itemId);
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id)
                .orElseThrow(() -> new IllegalStateException("Missing actual registered interop item: " + id)));
    }

    private static boolean requireMekanismOrSkip(GameTestHelper helper, String test) {
        if (ModList.get().isLoaded("mekanism")) {
            return true;
        }
        LogUtils.getLogger().info("ASTRATECH_MEKANISM_MATERIAL_INTEROP_SKIP: {} - Mekanism is absent; loaded Mekanism material compatibility not evaluated", test);
        helper.succeed();
        return false;
    }

    private record DustCase(String dustId, String ingotId, long kilograms, BlockPos bench,
                            String recipeId, String unprofiledItemId) {
    }
}
