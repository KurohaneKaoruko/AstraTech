package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.engineering.EngineeringItems;
import org.astratech.content.forming.FormingBlockEntity;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.forming.FormingMenu;
import org.astratech.content.forming.FormingRecipe;
import org.astratech.material.MaterialComposition;
import org.astratech.material.MaterialProfiles;

/** Loaded recipes and real server menus; no replacement forming or transaction implementation. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MetalFormingChainGameTests {
    private MetalFormingChainGameTests() {
    }

    @GameTest(template = "empty")
    public static void everyLoadedFormAndRecoveryAuditsItsExactElementalProfile(GameTestHelper helper) {
        assertProfile(helper, Items.IRON_INGOT, "iron", 873_000_000_000L);
        assertProfile(helper, EngineeringItems.IRON_PLATE.get(), "iron", 436_500_000_000L);
        assertProfile(helper, EngineeringItems.IRON_ROD.get(), "iron", 218_250_000_000L);
        assertProfile(helper, EngineeringItems.IRON_WIRE.get(), "iron", 109_125_000_000L);
        assertProfile(helper, Items.GOLD_INGOT, "gold", 2_160_000_000_000L);
        assertProfile(helper, EngineeringItems.GOLD_PLATE.get(), "gold", 1_080_000_000_000L);
        assertProfile(helper, EngineeringItems.GOLD_ROD.get(), "gold", 540_000_000_000L);
        assertProfile(helper, EngineeringItems.GOLD_WIRE.get(), "gold", 270_000_000_000L);
        List<Case> cases = new ArrayList<>(formingCases());
        cases.addAll(recoveryCases());
        for (Case expected : cases) {
            FormingRecipe recipe = loadedRecipe(helper, expected.name());
            helper.assertTrue(recipe.getType() == FormingContent.FORMING_RECIPE.get()
                            && recipe.getSerializer() == FormingContent.FORMING_SERIALIZER.get(),
                    "The loaded definition must use the existing cold forming type and serializer: " + expected.name());
            ItemStack[] alternatives = recipe.ingredient().getItems();
            helper.assertTrue(alternatives.length == 1 && alternatives[0].is(expected.input())
                            && TestStackData.isPlain(alternatives[0]),
                    "The recipe must name its exact metal and shape without tag substitutions: " + expected.name());
            helper.assertTrue(recipe.inputCount() == expected.inputCount() && recipe.strokes() == expected.strokes()
                            && ItemStack.matches(recipe.result(), new ItemStack(expected.output(), expected.outputCount())),
                    "Loaded batch size, product and work must match the declared process: " + expected.name());
            recipe.audit(helper.getLevel().registryAccess());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 360)
    public static void actualIngotsBecomeExtractablePartsAndRecoverThroughAllSixRoutes(GameTestHelper helper) {
        List<Chain> chains = new ArrayList<>();
        for (String metal : List.of("iron", "gold")) {
            for (String shape : List.of("plate", "rod", "wire")) {
                Fixture fixture = new Fixture(helper, chains.size());
                Item ingot = metal.equals("iron") ? Items.IRON_INGOT : Items.GOLD_INGOT;
                Chain chain = new Chain(fixture, metal, shape, ingot, MaterialProfiles.require(new ItemStack(ingot)));
                chains.add(chain);
                fixture.feed(new ItemStack(ingot));
                fixture.select(metal + (shape.equals("plate") ? "_plate" : "_rod"));
            }
        }
        for (Chain chain : chains) {
            Fixture fixture = chain.fixture();
            boolean plate = chain.shape().equals("plate");
            boolean wire = chain.shape().equals("wire");
            scheduleStrokes(helper, fixture, 1, plate ? 20 : 10);
            helper.runAfterDelay(81, () -> {
                fixture.assertStack(FormingBlockEntity.INPUT, chain.ingot(), 0);
                ItemStack produced = fixture.take(part(chain.metal() + (plate ? "_plate" : "_rod")), plate ? 2 : 4);
                fixture.select(chain.metal() + "_" + chain.shape() + (wire ? "" : "_ingot_recovery"));
                fixture.feed(produced);
            });
            scheduleStrokes(helper, fixture, 85, wire ? 40 : 20);
            if (wire) {
                helper.runAfterDelay(245, () -> {
                    fixture.assertStack(FormingBlockEntity.INPUT, part(chain.metal() + "_rod"), 0);
                    ItemStack drawn = fixture.take(part(chain.metal() + "_wire"), 8);
                    fixture.select(chain.metal() + "_wire_ingot_recovery");
                    fixture.feed(drawn);
                });
                scheduleStrokes(helper, fixture, 249, 20);
            }
        }
        helper.runAfterDelay(329, () -> {
            for (Chain chain : chains) {
                Fixture fixture = chain.fixture();
                fixture.assertStack(FormingBlockEntity.INPUT, chain.ingot(), 0);
                ItemStack recovered = fixture.take(chain.ingot(), 1);
                helper.assertTrue(MaterialProfiles.require(recovered).equals(chain.initial()),
                        "The recovered physical ingot retains the initial elemental vector: " + chain.metal() + "_" + chain.shape());
                helper.assertTrue(fixture.press.progress() == 0 && fixture.energy().getEnergyStored() == 0,
                        "A wholly manual closed loop leaves no stored work or FE");
            }
        });
        helper.runAfterDelay(337, () -> {
            for (Chain chain : chains) {
                chain.fixture().assertStack(FormingBlockEntity.OUTPUT, chain.ingot(), 0);
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 30)
    public static void fullPartOutputsKeepActualInputPartialWorkAndEveryFe(GameTestHelper helper) {
        List<Case> cases = formingCases();
        List<Fixture> fixtures = new ArrayList<>();
        for (Case process : cases) {
            Fixture fixture = new Fixture(helper, fixtures.size());
            fixtures.add(fixture);
            fixture.feed(new ItemStack(process.input(), process.inputCount()));
            fixture.select(process.name());
            fixture.stroke();
            fixture.menu.getSlot(FormingBlockEntity.OUTPUT).set(new ItemStack(process.output(), 64));
            helper.assertTrue(fixture.energy().receiveEnergy(200, false) == 200,
                    "The blocked press receives real FE through its registered capability");
        }
        helper.runAfterDelay(12, () -> {
            for (int index = 0; index < fixtures.size(); index++) {
                Fixture fixture = fixtures.get(index);
                Case process = cases.get(index);
                helper.assertTrue(!fixture.menu.clickMenuButton(fixture.player, FormingMenu.APPLY_STROKE)
                                && fixture.menu.status() == FormingMenu.OUTPUT_FULL,
                        "A full product slot rejects a manual request after the cooldown: " + process.name());
                helper.assertTrue(fixture.press.progress() == 1 && fixture.energy().getEnergyStored() == 200,
                        "Blocked manual and powered work retain the earlier stroke and all FE: " + process.name());
                fixture.assertStack(FormingBlockEntity.INPUT, process.input(), process.inputCount());
                fixture.assertStack(FormingBlockEntity.OUTPUT, process.output(), 64);
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void recoveryNeedsWholeBatchesAndBlockedRecoveryKeepsFeAndRemainders(GameTestHelper helper) {
        List<Case> cases = recoveryCases();
        List<Fixture> fixtures = new ArrayList<>();
        for (Case process : cases) {
            Fixture fixture = new Fixture(helper, fixtures.size());
            fixtures.add(fixture);
            fixture.feed(new ItemStack(process.input(), process.inputCount() - 1));
            fixture.select(process.name());
            helper.assertTrue(!fixture.menu.clickMenuButton(fixture.player, FormingMenu.APPLY_STROKE)
                            && fixture.menu.status() == FormingMenu.INSUFFICIENT_INPUT,
                    "A partial recovery batch is insertable but cannot receive work: " + process.name());
            helper.assertTrue(fixture.energy().receiveEnergy(600, false) == 600,
                    "The actual recovery press holds FE while waiting for a complete batch");
        }
        helper.runAfterDelay(12, () -> {
            for (int index = 0; index < fixtures.size(); index++) {
                Fixture fixture = fixtures.get(index);
                Case process = cases.get(index);
                helper.assertTrue(fixture.press.progress() == 0 && fixture.energy().getEnergyStored() == 600,
                        "An incomplete recovery batch spends no FE or work: " + process.name());
                fixture.assertStack(FormingBlockEntity.INPUT, process.input(), process.inputCount() - 1);
                fixture.assertStack(FormingBlockEntity.OUTPUT, process.output(), 0);
                fixture.menu.getSlot(FormingBlockEntity.OUTPUT).set(new ItemStack(process.output(), 64));
                fixture.feed(new ItemStack(process.input(), 2));
                helper.assertTrue(!fixture.menu.clickMenuButton(fixture.player, FormingMenu.APPLY_STROKE),
                        "A complete recovery batch still cannot work into a full ingot slot");
            }
        });
        helper.runAfterDelay(24, () -> {
            for (int index = 0; index < fixtures.size(); index++) {
                Fixture fixture = fixtures.get(index);
                Case process = cases.get(index);
                helper.assertTrue(fixture.press.progress() == 0 && fixture.energy().getEnergyStored() == 600,
                        "Blocked recovery neither consumes its complete batch nor charges FE: " + process.name());
                fixture.assertStack(FormingBlockEntity.INPUT, process.input(), process.inputCount() + 1);
                fixture.assertStack(FormingBlockEntity.OUTPUT, process.output(), 64);
                fixture.menu.getSlot(FormingBlockEntity.OUTPUT).set(ItemStack.EMPTY);
            }
        });
        helper.runAfterDelay(110, () -> {
            for (int index = 0; index < fixtures.size(); index++) {
                Fixture fixture = fixtures.get(index);
                Case process = cases.get(index);
                fixture.assertStack(FormingBlockEntity.INPUT, process.input(), 1);
                ItemStack recovered = fixture.take(process.output(), 1);
                MaterialComposition products = MaterialProfiles.require(recovered)
                        .plus(MaterialProfiles.require(fixture.press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT)));
                helper.assertTrue(products.equals(MaterialProfiles.require(new ItemStack(process.input())).times(process.inputCount() + 1)),
                        "Recovery preserves the actual ingot and the extra physical part: " + process.name());
                helper.assertTrue(fixture.press.progress() == 0 && fixture.energy().getEnergyStored() == 200
                                && fixture.menu.status() == FormingMenu.INSUFFICIENT_INPUT,
                        "Only twenty accepted powered strokes cost 400 FE; the leftover part cannot start another batch");
            }
        });
        helper.runAfterDelay(122, () -> {
            for (int index = 0; index < fixtures.size(); index++) {
                Fixture fixture = fixtures.get(index);
                fixture.assertStack(FormingBlockEntity.INPUT, cases.get(index).input(), 1);
                fixture.assertStack(FormingBlockEntity.OUTPUT, cases.get(index).output(), 0);
                helper.assertTrue(fixture.press.progress() == 0 && fixture.energy().getEnergyStored() == 200,
                        "An incomplete remainder cannot consume more FE after the ingot is extracted");
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void everyForwardShapeRetainsPaidWorkAndFeAcrossSaveLoad(GameTestHelper helper) {
        verifySaveLoad(helper, formingCases());
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void everyRecoveryRetainsItsMultiPartBatchWorkAndFeAcrossSaveLoad(GameTestHelper helper) {
        verifySaveLoad(helper, recoveryCases());
    }

    private static void verifySaveLoad(GameTestHelper helper, List<Case> cases) {
        List<Fixture> fixtures = new ArrayList<>();
        for (Case process : cases) {
            Fixture fixture = new Fixture(helper, fixtures.size());
            fixtures.add(fixture);
            fixture.feed(new ItemStack(process.input(), process.inputCount()));
            fixture.select(process.name());
            helper.assertTrue(fixture.energy().receiveEnergy(1_000, false) == 1_000,
                    "The save/load fixture receives exactly 1,000 real FE");
        }
        helper.runAfterDelay(9, () -> {
            for (int index = 0; index < fixtures.size(); index++) {
                Fixture fixture = fixtures.get(index);
                Case process = cases.get(index);
                int progress = fixture.press.progress();
                int energy = fixture.energy().getEnergyStored();
                helper.assertTrue(progress > 0 && progress < process.strokes()
                                && energy == 1_000 - progress * FormingBlockEntity.FE_PER_POWERED_STROKE,
                        "The saved press contains real paid work and no finished batch: " + process.name());
                fixture.restore();
                helper.assertTrue(fixture.press.progress() == progress && fixture.energy().getEnergyStored() == energy
                                && id(process.name()).equals(fixture.press.selectedRecipeId()),
                        "NBT reload retains selected recipe, accepted work and remaining FE: " + process.name());
                fixture.assertStack(FormingBlockEntity.INPUT, process.input(), process.inputCount());
                fixture.assertStack(FormingBlockEntity.OUTPUT, process.output(), 0);
            }
        });
        helper.runAfterDelay(106, () -> {
            for (int index = 0; index < fixtures.size(); index++) {
                Fixture fixture = fixtures.get(index);
                Case process = cases.get(index);
                fixture.assertStack(FormingBlockEntity.INPUT, process.input(), 0);
                fixture.assertStack(FormingBlockEntity.OUTPUT, process.output(), process.outputCount());
                int remainingFe = 1_000 - process.strokes() * FormingBlockEntity.FE_PER_POWERED_STROKE;
                helper.assertTrue(fixture.press.progress() == 0 && fixture.energy().getEnergyStored() == remainingFe,
                        "Resumed work commits once for the original full-batch FE cost: " + process.name());
                fixture.restore();
                fixture.assertStack(FormingBlockEntity.INPUT, process.input(), 0);
                fixture.take(process.output(), process.outputCount());
                helper.assertTrue(fixture.press.progress() == 0 && fixture.energy().getEnergyStored() == remainingFe,
                        "Reloading the completed batch neither replays output nor changes its FE balance");
            }
        });
        helper.runAfterDelay(118, () -> {
            for (int index = 0; index < fixtures.size(); index++) {
                Fixture fixture = fixtures.get(index);
                Case process = cases.get(index);
                fixture.assertStack(FormingBlockEntity.OUTPUT, process.output(), 0);
                helper.assertTrue(fixture.energy().getEnergyStored()
                                == 1_000 - process.strokes() * FormingBlockEntity.FE_PER_POWERED_STROKE,
                        "An extracted restored product cannot be regenerated from old work");
            }
            helper.succeed();
        });
    }

    private static List<Case> formingCases() {
        return List.of(
                new Case("iron_plate", Items.IRON_INGOT, 1, EngineeringItems.IRON_PLATE.get(), 2, 20),
                new Case("iron_rod", Items.IRON_INGOT, 1, EngineeringItems.IRON_ROD.get(), 4, 10),
                new Case("iron_wire", EngineeringItems.IRON_ROD.get(), 1, EngineeringItems.IRON_WIRE.get(), 2, 10),
                new Case("gold_plate", Items.GOLD_INGOT, 1, EngineeringItems.GOLD_PLATE.get(), 2, 20),
                new Case("gold_rod", Items.GOLD_INGOT, 1, EngineeringItems.GOLD_ROD.get(), 4, 10),
                new Case("gold_wire", EngineeringItems.GOLD_ROD.get(), 1, EngineeringItems.GOLD_WIRE.get(), 2, 10));
    }

    private static List<Case> recoveryCases() {
        return List.of(
                new Case("iron_plate_ingot_recovery", EngineeringItems.IRON_PLATE.get(), 2, Items.IRON_INGOT, 1, 20),
                new Case("iron_rod_ingot_recovery", EngineeringItems.IRON_ROD.get(), 4, Items.IRON_INGOT, 1, 20),
                new Case("iron_wire_ingot_recovery", EngineeringItems.IRON_WIRE.get(), 8, Items.IRON_INGOT, 1, 20),
                new Case("gold_plate_ingot_recovery", EngineeringItems.GOLD_PLATE.get(), 2, Items.GOLD_INGOT, 1, 20),
                new Case("gold_rod_ingot_recovery", EngineeringItems.GOLD_ROD.get(), 4, Items.GOLD_INGOT, 1, 20),
                new Case("gold_wire_ingot_recovery", EngineeringItems.GOLD_WIRE.get(), 8, Items.GOLD_INGOT, 1, 20));
    }

    private static FormingRecipe loadedRecipe(GameTestHelper helper, String name) {
        var holder = helper.getLevel().getRecipeManager().byKey(id(name)).orElseThrow();
        helper.assertTrue(holder instanceof FormingRecipe, "Expected a loaded FormingRecipe: " + name);
        return (FormingRecipe) holder;
    }

    private static void assertProfile(GameTestHelper helper, Item item, String element, long micrograms) {
        helper.assertTrue(MaterialProfiles.require(new ItemStack(item)).equals(new MaterialComposition(Map.of(element, micrograms))),
                "The explicit pure-metal profile must retain its calibrated elemental vector: " + item);
    }

    private static void scheduleStrokes(GameTestHelper helper, Fixture fixture, int firstTick, int count) {
        for (int stroke = 0; stroke < count; stroke++) {
            helper.runAfterDelay(firstTick + stroke * FormingBlockEntity.STROKE_INTERVAL, fixture::stroke);
        }
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("astratech", "forming/" + name);
    }

    private static Item part(String name) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("astratech", name));
    }

    private record Case(String name, Item input, int inputCount, Item output, int outputCount, int strokes) {
    }

    private record Chain(Fixture fixture, String metal, String shape, Item ingot, MaterialComposition initial) {
    }

    /** Fixtures only prepare inventory, route actual menu buttons and replace real saved block entities. */
    private static final class Fixture {
        private final GameTestHelper helper;
        private final Player player;
        private FormingBlockEntity press;
        private FormingMenu menu;

        private Fixture(GameTestHelper helper, int index) {
            this.helper = helper;
            BlockPos relative = new BlockPos(1 + index % 3 * 2, 1, 2 + index / 3 * 2);
            helper.setBlock(relative, FormingContent.MANUAL_FORMING_PRESS.get());
            press = org.astratech.gametest.TestStackData.getBlockEntity(helper, relative);
            player = helper.makeMockPlayer();
            BlockPos pos = press.getBlockPos();
            player.setPos(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
            open();
        }

        private void open() {
            menu = (FormingMenu) press.createMenu(1, player.getInventory(), player);
            player.containerMenu = menu;
        }

        private void select(String name) {
            var recipes = menu.recipes();
            for (int index = 0; index < recipes.size(); index++) {
                if (recipes.get(index).id().equals(id(name))) {
                    helper.assertTrue(menu.clickMenuButton(player, FormingMenu.SELECT_RECIPE_BASE + index),
                            "The server menu must select the loaded recipe: " + name);
                    return;
                }
            }
            helper.fail("Missing loaded forming recipe: " + name);
        }

        private void feed(ItemStack stack) {
            helper.assertTrue(press.automationInventory().insertItem(FormingBlockEntity.INPUT, stack, false).isEmpty(),
                    "The press must accept the actual default-component feed stack");
        }

        private void stroke() {
            ItemStack before = press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT).copy();
            helper.assertTrue(menu.clickMenuButton(player, FormingMenu.APPLY_STROKE),
                    "The actual server menu must accept each scheduled manual stroke");
            if (press.progress() > 0) {
                helper.assertTrue(ItemStack.matches(before, press.automationInventory().getStackInSlot(FormingBlockEntity.INPUT)),
                        "Unfinished manual work must retain the physical input stack");
            }
        }

        private ItemStack take(Item item, int count) {
            ItemStack actual = press.automationInventory().extractItem(FormingBlockEntity.OUTPUT, 64, false);
            helper.assertTrue(ItemStack.matches(actual, new ItemStack(item, count)),
                    "The public output handler must return the complete physical batch: " + actual);
            assertStack(FormingBlockEntity.OUTPUT, item, 0);
            return actual;
        }

        private IEnergyStorage energy() {
            IEnergyStorage capability = org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, press.getBlockPos(), Direction.UP);
            helper.assertTrue(capability != null, "The press must expose its registered NeoForge FE capability");
            return capability;
        }

        private void restore() {
            CompoundTag saved = press.saveWithFullMetadata();
            BlockEntity loaded = BlockEntity.loadStatic(press.getBlockPos(), press.getBlockState(), saved);
            helper.assertTrue(loaded instanceof FormingBlockEntity, "The saved registered press must deserialize");
            helper.getLevel().removeBlockEntity(press.getBlockPos());
            press = (FormingBlockEntity) loaded;
            helper.getLevel().setBlockEntity(press);
            open();
            FormingBlockEntity.validateTick(helper.getLevel(), press.getBlockPos(), press.getBlockState(), press);
        }

        private void assertStack(int slot, Item item, int count) {
            ItemStack actual = press.automationInventory().getStackInSlot(slot);
            helper.assertTrue(count == 0 ? actual.isEmpty() : ItemStack.matches(actual, new ItemStack(item, count)),
                    "Unexpected actual press inventory in slot " + slot + ": " + actual + "; expected count " + count);
        }
    }
}
