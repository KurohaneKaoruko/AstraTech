package org.astratech.gametest;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class LegacyCopperFormingProgressGameTests {
    private static final BlockPos PRESS = new BlockPos(3, 1, 3);
    private static final String SAMPLE = "astratech:copper_sample";
    private static final String INGOT = "minecraft:copper_ingot";

    private LegacyCopperFormingProgressGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void legacySampleFinishesCopperPlatesFor400Fe(GameTestHelper helper) {
        resume(helper, SAMPLE, "copper_plate", 400, EngineeringItems.COPPER_PLATE.toStack(2));
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void vanillaIngotFinishesLegacyCopperPlatesFor400Fe(GameTestHelper helper) {
        resume(helper, INGOT, "copper_plate", 400, EngineeringItems.COPPER_PLATE.toStack(2));
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void legacySampleFinishesCopperRodsFor200Fe(GameTestHelper helper) {
        resume(helper, SAMPLE, "copper_rod", 200, EngineeringItems.COPPER_ROD.toStack(4));
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void vanillaIngotFinishesLegacyCopperRodsFor200Fe(GameTestHelper helper) {
        resume(helper, INGOT, "copper_rod", 200, EngineeringItems.COPPER_ROD.toStack(4));
    }

    private static void resume(GameTestHelper helper, String feed, String shape, int totalFe, ItemStack product) {
        withPaidSave(helper, feed, shape, totalFe, saved -> {
            int paid = saved.getInt("Progress");
            int remaining = totalFe - paid * 20;
            FormingBlockEntity press = reloadAndValidate(helper, saved);
            helper.assertTrue(press.progress() == paid && press.energyStorage().getEnergyStored() == remaining,
                    feed + " must retain every paid stroke and its FE balance after recipe validation");
            assertPendingInventory(helper, press, feed);
            CompoundTag rewritten = press.saveWithFullMetadata();
            ListTag candidates = inputs(rewritten.getCompound("ActiveDefinition"));
            helper.assertTrue(candidates.size() == 1 && INGOT.equals(rewritten.getCompound("ActiveInput").getString("id"))
                            && candidates.getCompound(0).equals(rewritten.getCompound("ActiveInput"))
                            && INGOT.equals(rewritten.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).getCompound(0).getString("id")),
                    "The migrated press must persist one canonical copper ingot alternative and no legacy stack IDs");
            helper.runAfterDelay(88, () -> {
                helper.assertTrue(press.operational() && press.progress() == 0
                                && press.energyStorage().getEnergyStored() == 0
                                && press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                                && ItemStack.matches(product, press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT)),
                        feed + " must finish exactly one " + shape + " batch for a total of " + totalFe + " FE");
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty")
    public static void singleVanillaAlternativeSurvivesCopperTagMigration(GameTestHelper helper) {
        withPaidSave(helper, INGOT, "copper_plate", 400, saved -> {
            inputs(saved.getCompound("ActiveDefinition")).remove(0);
            FormingBlockEntity press = reloadAndValidate(helper, saved);
            helper.assertTrue(press.progress() == saved.getInt("Progress")
                    && press.energyStorage().getEnergyStored() == saved.getLong("StoredFE"), "Lost paid copper strokes");
            assertPendingInventory(helper, press, INGOT);
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void onlyTheExactHistoricalCopperAlternativesCanCarryWork(GameTestHelper helper) {
        withPaidSave(helper, INGOT, "copper_plate", 400, saved -> {
            reject(helper, saved, "missing vanilla ingot", definition -> inputs(definition).remove(1));
            reject(helper, saved, "duplicate sample", definition -> inputs(definition).getCompound(1).putString("id", SAMPLE));
            reject(helper, saved, "duplicate ingot", definition -> inputs(definition).getCompound(0).putString("id", INGOT));
            reject(helper, saved, "unrelated alternative", definition ->
                    inputs(definition).getCompound(0).putString("id", "astratech:iron_sample"));
            reject(helper, saved, "extra alternative", definition ->
                    inputs(definition).add(TestStackData.save(new ItemStack(Items.GOLD_INGOT))));
            reject(helper, saved, "changed sample count", definition -> inputs(definition).getCompound(0).putByte("Count", (byte) 2));
            reject(helper, saved, "changed sample components", definition -> {
                CompoundTag components = new CompoundTag();
                components.putInt("RepairCost", 1);
                inputs(definition).getCompound(0).put("tag", components);
            });
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void historicalCopperPairCannotMaskRecipeChanges(GameTestHelper helper) {
        withPaidSave(helper, SAMPLE, "copper_plate", 400, saved -> {
            reject(helper, saved, "changed ingredient", definition -> {
                definition.putString("ingredient", "{\"item\":\"" + INGOT + "\"}");
            });
            reject(helper, saved, "changed result", definition -> definition.getCompound("result").putByte("Count", (byte) 3));
            reject(helper, saved, "changed strokes", definition -> definition.putInt("strokes", 21));
            reject(helper, saved, "changed input count", definition -> definition.putInt("input_count", 2));
            helper.succeed();
        });
    }

    private static void reject(GameTestHelper helper, CompoundTag original, String reason, Consumer<CompoundTag> change) {
        CompoundTag changed = original.copy();
        change.accept(changed.getCompound("ActiveDefinition"));
        helper.assertTrue(!changed.equals(original), "Fixture must change the saved definition: " + reason);
        FormingBlockEntity press = reloadAndValidate(helper, changed);
        helper.assertTrue(press.progress() == 0 && press.energyStorage().getEnergyStored() == original.getLong("StoredFE"),
                reason + " must cancel work without a refund or another charge");
        assertPendingInventory(helper, press, reason);
    }

    private static void withPaidSave(GameTestHelper helper, String feed, String shape, int totalFe,
                                     Consumer<CompoundTag> check) {
        helper.setBlock(PRESS, FormingContent.MANUAL_FORMING_PRESS.get());
        FormingBlockEntity press = org.astratech.gametest.TestStackData.getBlockEntity(helper, PRESS);
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT,
                new ItemStack(Items.COPPER_INGOT), false).isEmpty(), "The press must accept one copper ingot");
        Player player = helper.makeMockPlayer();
        BlockPos pos = press.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
        FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        ResourceLocation recipe = ResourceLocation.fromNamespaceAndPath("astratech", "forming/" + shape);
        var recipes = menu.recipes();
        int index = 0;
        while (index < recipes.size() && !recipes.get(index).id().equals(recipe)) {
            index++;
        }
        helper.assertTrue(index < recipes.size() && menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index)
                        && recipe.equals(press.selectedRecipeId()), "Select the real recipe: " + recipe);
        helper.assertTrue(press.energyStorage().receiveEnergy(totalFe, false) == totalFe,
                "Supply exactly one batch of FE before the save");
        helper.runAfterDelay(9, () -> {
            CompoundTag saved = press.saveWithFullMetadata();
            int paid = press.progress();
            helper.assertTrue(paid > 0 && paid * 20 < totalFe && saved.getInt("Progress") == paid
                            && saved.getLong("StoredFE") == totalFe - paid * 20
                            && recipe.toString().equals(saved.getString("ActiveRecipe")),
                    "The actual press must save a partially paid batch at 20 FE per stroke");
            assertPendingInventory(helper, press, shape);
            ListTag inventory = saved.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
            CompoundTag active = saved.getCompound("ActiveInput");
            ListTag alternatives = inputs(saved.getCompound("ActiveDefinition"));
            helper.assertTrue(inventory.size() == 1 && inventory.getCompound(0).getInt("Slot") == FormingBlockEntity.INPUT
                            && INGOT.equals(inventory.getCompound(0).getString("id")) && INGOT.equals(active.getString("id"))
                            && alternatives.size() == 1 && alternatives.getCompound(0).equals(active),
                    "The current recipe must resolve to the single unmodified vanilla copper ingot");
            CompoundTag sample = active.copy();
            saved.getCompound("ActiveDefinition").putString("ingredient", "{\"tag\":\"c:ingots/copper\"}");
            sample.putString("id", SAMPLE);
            alternatives.add(0, sample);
            inventory.getCompound(0).putString("id", feed);
            active.putString("id", feed);
            check.accept(saved);
        });
    }

    private static ListTag inputs(CompoundTag definition) {
        return definition.getList("ResolvedInputs", Tag.TAG_COMPOUND);
    }

    private static FormingBlockEntity reloadAndValidate(GameTestHelper helper, CompoundTag saved) {
        var level = helper.getLevel();
        BlockPos pos = helper.absolutePos(PRESS);
        var state = level.getBlockState(pos);
        BlockEntity loaded = BlockEntity.loadStatic(pos, state, saved);
        helper.assertTrue(loaded instanceof FormingBlockEntity, "The saved press must deserialize");
        FormingBlockEntity restored = (FormingBlockEntity) loaded;
        level.removeBlockEntity(pos);
        level.setBlockEntity(restored);
        helper.assertTrue(restored.operational(), "Validate the replacement press in the world");
        FormingBlockEntity.validateTick(level, pos, state, restored);
        return restored;
    }

    private static void assertPendingInventory(GameTestHelper helper, FormingBlockEntity press, String context) {
        helper.assertTrue(ItemStack.matches(new ItemStack(Items.COPPER_INGOT),
                        press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT))
                        && press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                context + " must leave the whole input untouched and the output empty");
    }
}
