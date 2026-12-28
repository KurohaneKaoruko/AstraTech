package org.astratech.gametest;


import org.astratech.material.MaterialStackData;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import org.astratech.platform.forge.recipe.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.forming.FormingRecipe;
import org.astratech.material.MaterialComponents;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class FormingGameTests {
    private static final BlockPos PRESS = new BlockPos(3, 1, 3);

    private FormingGameTests() {
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void waitingNeverWorksAndAllPlayersShareThePressStrokeLimit(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        feed(helper, press, new ItemStack(Items.COPPER_INGOT));
        Player player = operator(helper, press);
        FormingMenu menu = (FormingMenu) player.containerMenu;
        select(helper, player, "copper_plate");
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(press.progress() == 0, "A loaded press must never advance while nobody applies force");
            helper.assertTrue(press.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                    "Waiting cannot produce a free batch");
            helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "The first manual stroke must succeed");
            helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "Duplicate packets cannot add work");
            Player second = operator(helper, press);
            helper.assertTrue(!((FormingMenu) second.containerMenu).clickMenuButton(second, FormingMenu.APPLY_STROKE),
                    "A second player shares the press cooldown and cannot multiply its rate");
            player.containerMenu = player.inventoryMenu;
            FormingMenu reopened = open(player, press);
            helper.assertTrue(!reopened.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "Reopening the menu cannot reset the press server cooldown");
            helper.assertTrue(press.progress() == 1, "Only the first validated request may add work");
            assertStack(helper, press, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 1);
        });
        helper.runAfterDelay(29, () -> {
            helper.assertTrue(((FormingMenu) player.containerMenu).clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "A new stroke is accepted after the server interval");
            helper.assertTrue(press.progress() == 2, "Only explicit manual actions add progress");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void threeShapesCommitWholeBatchesWithExactElementalMass(GameTestHelper helper) {
        String[] names = {"copper_plate", "copper_rod", "copper_wire"};
        Item[] inputs = {Items.COPPER_INGOT, Items.COPPER_INGOT, part("copper_rod")};
        int[] amounts = {2, 4, 2};
        int[] required = {20, 10, 10};
        FormingBlockEntity[] presses = new FormingBlockEntity[3];
        Player[] players = new Player[3];
        MaterialComposition[] before = new MaterialComposition[3];
        for (int index = 0; index < 3; index++) {
            presses[index] = build(helper, new BlockPos(1 + index * 2, 1, 3));
            feed(helper, presses[index], new ItemStack(inputs[index]));
            players[index] = operator(helper, presses[index]);
            select(helper, players[index], names[index]);
            before[index] = MaterialProfiles.require(new ItemStack(inputs[index]));
        }
        for (int stroke = 0; stroke < 20; stroke++) {
            int expectedProgress = stroke + 1;
            helper.runAfterDelay(1 + stroke * FormingBlockEntity.STROKE_INTERVAL, () -> {
                for (int index = 0; index < 3; index++) {
                    if (expectedProgress > required[index]) {
                        continue;
                    }
                    helper.assertTrue(((FormingMenu) players[index].containerMenu)
                                    .clickMenuButton(players[index], FormingMenu.APPLY_STROKE),
                            "Each scheduled manual stroke must be accepted for " + names[index]);
                    if (expectedProgress < required[index]) {
                        assertStack(helper, presses[index], FormingBlockEntity.INPUT, inputs[index], 1);
                        helper.assertTrue(presses[index].automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                                "An unfinished batch must neither consume its input nor materialize output");
                    }
                }
            });
        }
        helper.runAfterDelay(82, () -> {
            for (int index = 0; index < 3; index++) {
                assertStack(helper, presses[index], FormingBlockEntity.INPUT, inputs[index], 0);
                assertStack(helper, presses[index], FormingBlockEntity.OUTPUT, part(names[index]), amounts[index]);
                ItemStack output = presses[index].automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT);
                helper.assertTrue(before[index].equals(MaterialProfiles.require(output).times(output.getCount())),
                        "Each shape must conserve every elemental microgram including its result count");
                helper.assertTrue(presses[index].progress() == 0, "A committed batch clears its work");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void fullOrDifferentComponentOutputDoesNotChargeWorkOrConsumeInput(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        feed(helper, press, new ItemStack(Items.COPPER_INGOT));
        Player player = operator(helper, press);
        select(helper, player, "copper_plate");
        FormingMenu menu = (FormingMenu) player.containerMenu;
        menu.getSlot(FormingBlockEntity.OUTPUT).set(new ItemStack(part("copper_plate"), 64));
        helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "A full output cannot accept work");
        ItemStack named = new ItemStack(part("copper_plate"));
        TestStackData.setCustomName(named, Component.literal("A different stack"));
        menu.getSlot(FormingBlockEntity.OUTPUT).set(named);
        helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                "A result cannot merge into a product with different components");
        helper.assertTrue(press.progress() == 0, "Neither blocked request may charge manual work");
        assertStack(helper, press, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 1);
        menu.getSlot(FormingBlockEntity.OUTPUT).set(ItemStack.EMPTY);
        helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                "Rejected requests must not spend the press stroke cooldown");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void saveRestoresWorkButChangingShapeOrInputCancelsIt(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        feed(helper, press, new ItemStack(Items.COPPER_INGOT, 2));
        Player player = operator(helper, press);
        select(helper, player, "copper_plate");
        helper.assertTrue(((FormingMenu) player.containerMenu).clickMenuButton(player, FormingMenu.APPLY_STROKE),
                "The batch must contain manual work before save");
        CompoundTag saved = press.saveWithFullMetadata();
        BlockEntity loaded = BlockEntity.loadStatic(helper.absolutePos(PRESS), press.getBlockState(), saved);
        helper.assertTrue(loaded instanceof FormingBlockEntity, "The registered press must deserialize");
        FormingBlockEntity restored = (FormingBlockEntity) loaded;
        helper.getLevel().removeBlockEntity(helper.absolutePos(PRESS));
        helper.getLevel().setBlockEntity(restored);
        FormingMenu menu = open(player, restored);
        FormingBlockEntity.validateTick(helper.getLevel(), helper.absolutePos(PRESS), restored.getBlockState(), restored);
        helper.assertTrue(restored.progress() == 1 && restored.selectedRecipeId().equals(id("copper_plate")),
                "Save/load must retain the selected recipe and valid unpaid work");
        helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                "Restoring the block entity cannot reset its shared cooldown in the same server tick");
        select(helper, player, "copper_rod");
        helper.assertTrue(restored.progress() == 0, "Changing shapes must never transfer free work");
        select(helper, player, "copper_plate");
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "Work may restart on the original shape");
            ItemStack altered = menu.getSlot(FormingBlockEntity.INPUT).getItem();
            MaterialStackData.set(altered, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("copper", 1L)));
            FormingBlockEntity.validateTick(helper.getLevel(), helper.absolutePos(PRESS), restored.getBlockState(), restored);
            helper.assertTrue(restored.progress() == 0, "An in-place component mutation invalidates the saved input snapshot");
            helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "Altered material cannot create product");
            assertStack(helper, restored, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 2);
            helper.assertTrue(restored.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                    "Cancellation must retain input without a refund or product");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void unknownAlteredAndArbitraryComponentsFailClosed(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        FormingRecipe recipe = (FormingRecipe) helper.getLevel().getRecipeManager().byKey(id("copper_plate"))
                .orElseThrow();
        long ingot = MaterialProfiles.COPPER_INGOT_MICROGRAMS;
        List<MaterialComposition> changes = List.of(MaterialComposition.ZERO,
                new MaterialComposition(Map.of("copper", 1L)),
                new MaterialComposition(Map.of("copper", ingot + 1)),
                new MaterialComposition(Map.of("silicon", ingot)),
                new MaterialComposition(Map.of("copper", ingot)));
        for (MaterialComposition composition : changes) {
            ItemStack changed = new ItemStack(Items.COPPER_INGOT);
            MaterialStackData.set(changed, MaterialComponents.COMPOSITION, composition);
            helper.assertTrue(!recipe.matches(new SingleRecipeInput(changed), helper.getLevel()),
                    "Composition overrides, including equal-mass overrides, are outside the default forming contract");
            helper.assertTrue(recipe.assemble(new SingleRecipeInput(changed), helper.getLevel().registryAccess()).isEmpty(),
                    "Assemble must not return output for an invalid component stack");
            helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, changed, false).getCount() == 1,
                    "Automation cannot insert modified forming input");
        }
        ItemStack named = new ItemStack(Items.COPPER_INGOT);
        TestStackData.setCustomName(named, Component.literal("Do not silently discard this component"));
        helper.assertTrue(!recipe.acceptsMaterials(named), "Unaccounted non-material components cannot be stripped away");
        FormingRecipe unknown = new FormingRecipe(Ingredient.of(Items.BEDROCK), 1, new ItemStack(part("copper_plate"), 2), 10);
        helper.assertTrue(!unknown.acceptsMaterials(new ItemStack(Items.BEDROCK)), "An unknown input is never zero-cost material");
        boolean rejected = false;
        try {
            unknown.audit(helper.getLevel().registryAccess());
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        helper.assertTrue(rejected, "The global audit interface must reject an unmodelled forming ingredient");
        recipe.audit(helper.getLevel().registryAccess());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void identicalTopupsPreserveWorkButLosingTheBatchCancelsIt(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        feed(helper, press, new ItemStack(Items.COPPER_INGOT, 2));
        Player player = operator(helper, press);
        select(helper, player, "copper_plate");
        FormingMenu menu = (FormingMenu) player.containerMenu;
        helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "A batch must contain manual work");
        feed(helper, press, new ItemStack(Items.COPPER_INGOT, 3));
        helper.assertTrue(press.progress() == 1, "Appending identical default-component input must preserve work");
        menu.getSlot(FormingBlockEntity.INPUT).remove(4);
        helper.assertTrue(press.progress() == 1, "The same input identity and a sufficient batch remain valid");
        menu.getSlot(FormingBlockEntity.INPUT).remove(1);
        helper.assertTrue(press.progress() == 0, "Losing the last required input cancels the batch");
        feed(helper, press, new ItemStack(Items.COPPER_INGOT));
        helper.assertTrue(press.progress() == 0, "Putting material back cannot recover cancelled work");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void savedRecipeDefinitionMustMatchEveryLoadedRecipeField(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        feed(helper, press, new ItemStack(Items.COPPER_INGOT));
        Player player = operator(helper, press);
        select(helper, player, "copper_plate");
        helper.assertTrue(((FormingMenu) player.containerMenu).clickMenuButton(player, FormingMenu.APPLY_STROKE),
                "A batch must contain saved manual work");
        CompoundTag saved = press.saveWithFullMetadata();
        // The same actual ingot would satisfy both of these ingredients; identity-only checking is insufficient.
        CompoundTag differentIngredient = new CompoundTag();
        differentIngredient.putString("item", "minecraft:copper_ingot");
        saved.getCompound("ActiveDefinition").put("ingredient", differentIngredient);
        BlockEntity loaded = BlockEntity.loadStatic(helper.absolutePos(PRESS), press.getBlockState(), saved);
        helper.assertTrue(loaded instanceof FormingBlockEntity, "A saved press must deserialize");
        FormingBlockEntity restored = (FormingBlockEntity) loaded;
        IItemHandler previous = press.automationInventory();
        helper.getLevel().removeBlockEntity(press.getBlockPos());
        helper.getLevel().setBlockEntity(restored);
        helper.assertTrue(restored.operational() && restored.progress() == 1 && !press.operational(),
                "Validate the saved stroke on the replacement press in the world");
        helper.assertTrue(previous.getStackInSlot(FormingBlockEntity.INPUT).isEmpty()
                        && !previous.insertItem(FormingBlockEntity.INPUT, new ItemStack(Items.COPPER_INGOT), false).isEmpty(),
                "The displaced press cannot expose or accept a second copy of the batch");
        FormingBlockEntity.validateTick(helper.getLevel(), restored.getBlockPos(), restored.getBlockState(), restored);
        helper.assertTrue(restored.progress() == 0, "A changed ingredient definition cannot inherit old work");
        assertStack(helper, restored, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 1);
        helper.assertTrue(restored.automationInventory().getStackInSlot(FormingBlockEntity.OUTPUT).isEmpty(),
                "Invalidating the old recipe snapshot must not consume or create materials");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void offhandCrankIsRecheckedPerStrokeAndNeverConsumed(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        feed(helper, press, new ItemStack(Items.COPPER_INGOT, 2));
        Player player = operator(helper, press);
        select(helper, player, "copper_plate");
        FormingMenu menu = (FormingMenu) player.containerMenu;
        ItemStack crank = new ItemStack(part("forming_crank"));
        ItemStack original = crank.copy();
        player.setItemSlot(EquipmentSlot.OFFHAND, crank);
        helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "A crank-assisted stroke must be accepted");
        helper.assertTrue(press.progress() == 2, "A valid actual offhand crank doubles one manual stroke");
        helper.runAfterDelay(4, () -> {
            ItemStack altered = crank.copy();
            MaterialStackData.set(altered, MaterialComponents.COMPOSITION, new MaterialComposition(Map.of("copper", 1L)));
            player.setItemSlot(EquipmentSlot.OFFHAND, altered);
            helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "An invalid tool still permits ordinary manual work");
            helper.assertTrue(press.progress() == 3, "Tampering with the offhand composition immediately removes the multiplier");
            helper.assertTrue(ItemStack.matches(altered, player.getOffhandItem()), "Ordinary work must not consume the invalid tool");
            player.setItemSlot(EquipmentSlot.OFFHAND, crank);
        });
        for (int request = 1; request <= 9; request++) {
            helper.runAfterDelay(4 + request * FormingBlockEntity.STROKE_INTERVAL, () ->
                    helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "Restoring a valid offhand crank takes effect on the next request"));
        }
        helper.runAfterDelay(44, () -> {
            assertStack(helper, press, FormingBlockEntity.INPUT, Items.COPPER_INGOT, 1);
            assertStack(helper, press, FormingBlockEntity.OUTPUT, part("copper_plate"), 2);
            helper.assertTrue(press.progress() == 0, "The last double stroke cannot carry excess work into the next batch");
            helper.assertTrue(ItemStack.matches(original, player.getOffhandItem()), "A completed batch cannot consume or alter the crank");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void capabilitiesProtectInputWhileMenuAllowsWithdrawalAndValidatesPlayer(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        for (Direction side : Direction.values()) {
            IItemHandler capability = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ITEM_HANDLER, helper.absolutePos(PRESS), side);
            helper.assertTrue(capability != null, "Every face must expose the standard item capability");
            helper.assertTrue(!capability.isItemValid(FormingBlockEntity.OUTPUT, new ItemStack(part("copper_plate"))),
                    "The product slot is extraction-only on " + side);
            helper.assertTrue(capability.insertItem(FormingBlockEntity.OUTPUT, new ItemStack(part("copper_plate")), false).getCount() == 1,
                    "Automation cannot insert into the product slot");
        }
        feed(helper, press, new ItemStack(Items.COPPER_INGOT));
        helper.assertTrue(press.automationInventory().extractItem(FormingBlockEntity.INPUT, 64, false).isEmpty(),
                "Automation cannot extract the unpaid input");
        Player player = operator(helper, press);
        select(helper, player, "copper_plate");
        FormingMenu menu = (FormingMenu) player.containerMenu;
        helper.assertTrue(menu.getSlot(FormingBlockEntity.INPUT).remove(1).is(Items.COPPER_INGOT),
                "The GUI must allow its owner to take back input");
        feed(helper, press, new ItemStack(Items.COPPER_INGOT));
        helper.assertTrue(!menu.clickMenuButton(player, -1) && !menu.clickMenuButton(player, 9999),
                "Unknown button IDs must be rejected");
        player.setPos(player.getX() + 20, player.getY(), player.getZ());
        helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "A distant player cannot apply force");
        player.setPos(helper.absolutePos(PRESS).getX() + 0.5, helper.absolutePos(PRESS).getY() + 1,
                helper.absolutePos(PRESS).getZ() + 0.5);
        player.containerMenu = player.inventoryMenu;
        helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "A closed menu cannot perform remote work");
        helper.assertTrue(press.progress() == 0, "Rejected interaction requests must not add work");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void breakingDropsMachineAndActualInventoryExactlyOnce(GameTestHelper helper) {
        FormingBlockEntity press = build(helper, PRESS);
        feed(helper, press, new ItemStack(Items.COPPER_INGOT, 3));
        Player player = operator(helper, press);
        FormingMenu menu = (FormingMenu) player.containerMenu;
        select(helper, player, "copper_plate");
        menu.getSlot(FormingBlockEntity.OUTPUT).set(new ItemStack(part("copper_plate"), 2));
        helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "The broken machine must have unpaid work");
        helper.getLevel().destroyBlock(helper.absolutePos(PRESS), true);
        List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class,
                new AABB(helper.absolutePos(PRESS)).inflate(2));
        helper.assertTrue(count(drops, Items.COPPER_INGOT) == 3, "Breaking drops only the three actual input ingots");
        helper.assertTrue(count(drops, part("copper_plate")) == 2, "Breaking drops the actual product stack once");
        helper.assertTrue(count(drops, FormingContent.MANUAL_FORMING_PRESS.asItem()) == 1, "The controller itself drops once");
        helper.assertTrue(!menu.clickMenuButton(player, FormingMenu.APPLY_STROKE), "A broken controller cannot accept stale menu packets");
        helper.succeed();
    }

    private static FormingBlockEntity build(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, FormingContent.MANUAL_FORMING_PRESS.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static Player operator(GameTestHelper helper, FormingBlockEntity press) {
        Player player = helper.makeMockPlayer();
        BlockPos pos = press.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
        open(player, press);
        return player;
    }

    private static FormingMenu open(Player player, FormingBlockEntity press) {
        FormingMenu menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
        player.containerMenu = menu;
        return menu;
    }

    private static void select(GameTestHelper helper, Player player, String recipe) {
        FormingMenu menu = (FormingMenu) player.containerMenu;
        var recipes = menu.recipes();
        int selected = -1;
        for (int index = 0; index < recipes.size(); index++) {
            if (recipes.get(index).id().equals(id(recipe))) {
                selected = index;
                break;
            }
        }
        helper.assertTrue(selected >= 0, "The expected forming recipe must be loaded: " + recipe);
        helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + selected), "Selecting a loaded recipe must succeed");
    }

    private static void feed(GameTestHelper helper, FormingBlockEntity press, ItemStack stack) {
        helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, stack, false).isEmpty(),
                "A modelled forming input must insert completely");
    }

    private static ResourceLocation id(String recipe) {
        return ResourceLocation.fromNamespaceAndPath("astratech", "forming/" + recipe);
    }

    private static Item part(String name) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("astratech", name));
    }

    private static int count(List<ItemEntity> drops, Item item) {
        return drops.stream().map(ItemEntity::getItem).filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static void assertStack(GameTestHelper helper, FormingBlockEntity press, int slot, Item item, int count) {
        ItemStack actual = press.automationInventory().getStackInSlot(slot);
        helper.assertTrue(count == 0 ? actual.isEmpty() : actual.is(item) && actual.getCount() == count,
                "Unexpected forming stack in slot " + slot + ": " + actual + " (expected " + count + ")");
    }
}
