package org.astratech.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import org.astratech.content.geology.NaturalFeedstockProcessing;
import org.astratech.content.geology.ores.MineralDeposits;
import org.astratech.content.geology.ores.MineralProcesses;
import org.astratech.content.impurityseparator.ImpuritySeparatorBlock;
import org.astratech.content.impurityseparator.ImpuritySeparatorBlockEntity;
import org.astratech.content.impurityseparator.ImpuritySeparatorContent;
import org.astratech.content.mineralprocessing.JawCrusherBlockEntity;
import org.astratech.content.mineralprocessing.MineralProcessingContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.silicon.SiliconReductionProcess;
import org.astratech.material.ImpurityMaterials;
import org.astratech.material.MaterialCatalog;
import org.astratech.material.MaterialDefinitions;
import org.astratech.material.MaterialLedger;
import org.astratech.material.MaterialLot;
import org.astratech.material.MaterialProfiles;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class NaturalFeedstockGameTests {
    private static final BlockPos CRUSHER = new BlockPos(3, 2, 6);
    private static final BlockPos SEPARATOR = new BlockPos(10, 2, 3);

    @GameTest(template = "empty")
    public static void explicitNaturalAssaysPreserveExistingCalibrationsAndDoNotCreateRawItems(GameTestHelper h) {
        h.assertTrue(NaturalFeedstockProcessing.feedstocks().size() == 5, "Five reviewed natural feedstocks including feldspathic granite");
        Map<String, Long> masses = Map.of("dirt", 1_500_000_000_000L, "gravel", 2_000_000_000_000L,
                "coarse_dirt", 1_750_000_000_000L, "mud", 1_806_000_000_000L, "granite", 2_632_000_000_000L);
        for (var source : NaturalFeedstockProcessing.feedstocks()) {
            var raw = new ItemStack(BuiltInRegistries.ITEM.get(source.item()));
            h.assertTrue(source.massMicrograms() == masses.get(source.item().getPath())
                    && read(raw).equals(MaterialLedger.of(source.lot(), source.massMicrograms())), "Source assay mismatch " + source.item());
            h.assertTrue(!BuiltInRegistries.ITEM.containsKey(id("batch_" + source.lot().identity().materialId().getPath())),
                    "Data-only source must not register a duplicate raw-material item");
            var named = raw.copy();
            TestStackData.setCustomName(named, Component.literal("Assayed"));
            h.assertTrue(MineralProcessingContent.findRecipe(named).isEmpty(), "Named input must not lose its NBT");
            var before = raw.save(new net.minecraft.nbt.CompoundTag());
            var recipe = MineralProcessingContent.findRecipe(raw).orElseThrow();
            var products = recipe.products();
            h.assertTrue(products.size() == 1 && read(products.get(0)).equals(source.contents()), "Crushing must liberate actual child lots");
            products.get(0).shrink(1);
            h.assertTrue(!recipe.products().get(0).isEmpty() && before.equals(raw.save(new net.minecraft.nbt.CompoundTag())),
                    "Recipe previews must be defensive and leave source unchanged");
        }
        for (var item : List.of(Items.BEDROCK, Items.ROOTED_DIRT, Items.PACKED_MUD, Items.STONE, Items.SAND, Items.IRON_HELMET)) {
            h.assertTrue(MineralProcessingContent.findRecipe(new ItemStack(item)).isEmpty(), "Unreviewed source or finished good accepted " + item);
        }
        h.assertTrue(MaterialProfiles.IRON_INGOT_MICROGRAMS == 17_716_500_000L
                && MaterialProfiles.COPPER_INGOT_MICROGRAMS == 20_160_000_000L
                && MaterialProfiles.GOLD_INGOT_MICROGRAMS == 43_470_000_000L
                && MaterialProfiles.identity(new ItemStack(Items.CLAY)).isEmpty(), "Old metal and structural-only anchors changed");
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 120)
    public static void realCrusherAndSeparatorRecoverAllFiveNaturalBatches(GameTestHelper h) {
        var crusher = JawCrusherModuleGameTests.buildCrusher(h, CRUSHER, Direction.SOUTH);
        var separator = separator(h);
        var sources = NaturalFeedstockProcessing.feedstocks();
        for (int index = 0; index < sources.size(); index++) {
            var source = sources.get(index);
            h.runAfterDelay(index * 21 + 1, () -> {
                var raw = new ItemStack(BuiltInRegistries.ITEM.get(source.item()));
                insert(h, crusher.automationInventory(), raw);
                crusher.applyExternalWorkBudget(48);
                crusher.applyExternalWorkBudget(1);
                h.assertTrue(crusher.automationInventory().getStackInSlot(0).isEmpty(), "One operation consumes exactly one source");
                var mixed = crusher.automationInventory().extractItem(1, 1, false);
                h.assertTrue(read(mixed).equals(source.contents()), "Crushed source lost a mineral or its water");
                insert(h, separator.automationInventory(), mixed);
                separator.applyExternalWorkBudget(1);
                h.assertTrue(separator.status() == ImpuritySeparatorBlockEntity.Status.READY, "Natural batch did not separate");
                MaterialLedger recovered = combined(drain(separator.automationInventory()));
                h.assertTrue(recovered.equals(source.contents())
                        && recovered.elementalComposition().equals(read(raw.copyWithCount(1)).elementalComposition()), "Source lots changed in separation");
            });
        }
        h.runAfterDelay(sources.size() * 21 + 4, h::succeed);
    }

    @GameTest(template = "empty")
    public static void recoveredMineralsReachExistingSiliconCeramicIronAndLimeConsumers(GameTestHelper h) {
        var dirt = NaturalFeedstockProcessing.feedstocks().stream().filter(s -> s.item().getPath().equals("dirt")).findFirst().orElseThrow();
        var quartz = packet(dirt.contents(), MaterialCatalog.QUARTZ);
        var silicon = SiliconReductionProcess.prepare(quartz, new ItemStack(Items.CHARCOAL));
        h.assertTrue(silicon != null && combined(silicon.products()).elementalComposition()
                .equals(silicon.definition().input().elementalComposition()), "Recovered quartz cannot supply the existing silicon furnace");
        var kaolinite = packet(dirt.contents(), MineralDeposits.phase("kaolinite"));
        var fired = MineralProcesses.react(kaolinite, ItemStack.EMPTY);
        h.assertTrue(fired != null && read(fired.products().get(0)).amountsMicrograms().keySet().stream()
                .allMatch(lot -> lot.identity().equals(MineralDeposits.phase("metakaolin"))), "Clay mineral did not calcine");
        h.assertTrue(combined(fired.products()).elementalComposition().equals(read(kaolinite).elementalComposition()), "Calcination lost structural water");
        var sintered = MineralProcesses.react(fired.products().get(0), ItemStack.EMPTY);
        h.assertTrue(sintered != null && read(sintered.products().get(0)).amountsMicrograms().keySet().stream()
                .allMatch(lot -> lot.identity().equals(MineralDeposits.phase("mullite"))), "No existing ceramic consumer");
        var oxide = packet(dirt.contents(), MaterialCatalog.IRON_OXIDE);
        var iron = org.astratech.content.steel.SteelProcess.prepare(oxide, new ItemStack(Items.CHARCOAL));
        h.assertTrue(iron != null && combined(iron.products()).elementalComposition()
                .equals(iron.definition().input().elementalComposition()), "Iron oxide cannot enter the steel retort");
        var gravel = NaturalFeedstockProcessing.feedstocks().stream().filter(s -> s.item().getPath().equals("gravel")).findFirst().orElseThrow();
        var carbonate = packet(gravel.contents(), MaterialCatalog.CALCIUM_CARBONATE);
        var lime = org.astratech.content.chemistry.CalciteLimeReaction.batch(read(carbonate));
        h.assertTrue(lime.products().stream().reduce(MaterialLedger.EMPTY, MaterialLedger::plus).elementalComposition()
                .equals(read(carbonate).elementalComposition()), "Recovered calcite cannot enter the existing lime kiln");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void loadedVanillaCoarseDirtRecipeConservesTheDerivedSourceAssay(GameTestHelper h) {
        var recipe = h.getLevel().getRecipeManager().byKey(ResourceLocation.withDefaultNamespace("coarse_dirt")).orElseThrow();
        var result = recipe.getResultItem(h.getLevel().registryAccess());
        h.assertTrue(result.is(Items.COARSE_DIRT) && result.getCount() == 4, "Actual vanilla recipe output changed");
        int dirt = 0, gravel = 0;
        for (var ingredient : recipe.getIngredients()) {
            if (ingredient.test(new ItemStack(Items.DIRT))) dirt++;
            else if (ingredient.test(new ItemStack(Items.GRAVEL))) gravel++;
            else h.assertTrue(ingredient.isEmpty(), "Unexpected ingredient in coarse dirt recipe");
        }
        var inputs = read(new ItemStack(Items.DIRT, dirt)).plus(read(new ItemStack(Items.GRAVEL, gravel)));
        h.assertTrue(dirt == 2 && gravel == 2 && inputs.elementalComposition().equals(read(result).elementalComposition()),
                "Coarse dirt must derive from the actual two-dirt/two-gravel recipe without creating material");
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void paidNaturalCrushingSurvivesReloadAndBlockedOutputWithoutDoubleSpending(GameTestHelper h) {
        var crusher = JawCrusherModuleGameTests.buildCrusher(h, CRUSHER, Direction.SOUTH);
        insert(h, crusher.automationInventory(), new ItemStack(Items.MUD));
        h.assertTrue(crusher.energyStorage().receiveEnergy(1000, true) == 1000
                && crusher.energyStorage().getEnergyStored() == 0, "Simulated power changed stored FE");
        crusher.energyStorage().receiveEnergy(1000, false);
        h.runAfterDelay(12, () -> {
            int paid = crusher.progress();
            int remaining = crusher.energyStorage().getEnergyStored();
            h.assertTrue(paid > 0 && remaining == 1000 - 20 * paid, "Paid crushing never began");
            var saved = crusher.saveWithoutMetadata();
            crusher.loadCustomOnly(saved, h.getLevel().registryAccess());
            h.assertTrue(crusher.progress() == paid && crusher.energyStorage().getEnergyStored() == remaining, "Reload lost paid work");
            for (int slot = 1; slot < crusher.menuInventory().getSlots(); slot++) {
                crusher.menuInventory().setStackInSlot(slot, new ItemStack(Items.BEDROCK, 64));
            }
            JawCrusherBlockEntity.tick(h.getLevel(), crusher.getBlockPos(), crusher.getBlockState(), crusher);
            h.assertTrue(crusher.progress() == paid && crusher.energyStorage().getEnergyStored() == remaining, "Same tick duplicated power/work");
        });
        h.runAfterDelay(25, () -> {
            h.assertTrue(crusher.progress() > 0 && crusher.progress() < 25
                    && crusher.energyStorage().getEnergyStored() == 1000 - 20 * crusher.progress(), "Blocked outputs spent FE or erased progress");
            for (int slot = 1; slot < crusher.menuInventory().getSlots(); slot++) crusher.menuInventory().setStackInSlot(slot, ItemStack.EMPTY);
        });
        h.runAfterDelay(85, () -> {
            var products = drain(crusher.automationInventory());
            var mud = NaturalFeedstockProcessing.feedstocks().stream().filter(s -> s.item().getPath().equals("mud")).findFirst().orElseThrow();
            h.assertTrue(crusher.automationInventory().getStackInSlot(0).isEmpty() && crusher.progress() == 0
                    && crusher.energyStorage().getEnergyStored() == 20 && combined(products).equals(mud.contents()), "Completed batch did not consume exactly 980 FE once");
            var old = crusher.automationInventory();
            var oldEnergy = crusher.energyStorage();
            h.setBlock(CRUSHER, Blocks.AIR);
            var next = new ItemStack(Items.MUD);
            h.assertTrue(ItemStack.matches(next, old.insertItem(0, next.copy(), false)) && !old.isItemValid(0, next),
                    "Dismantled source accepted a new batch");
            h.assertTrue(!oldEnergy.canReceive() && oldEnergy.receiveEnergy(500, true) == 0
                    && oldEnergy.receiveEnergy(500, false) == 0, "Dismantled source accepted energy");
            h.succeed();
        });
    }

    private static ImpuritySeparatorBlockEntity separator(GameTestHelper h) {
        h.setBlock(SEPARATOR.below().south(), Blocks.BARREL);
        h.setBlock(SEPARATOR.south(), Blocks.OAK_FENCE);
        h.setBlock(SEPARATOR.below().south(2), Blocks.CAULDRON);
        h.setBlock(SEPARATOR.below().south(2).west(), Blocks.BARREL);
        h.setBlock(SEPARATOR.below().south(2).east(), Blocks.BARREL);
        h.setBlock(SEPARATOR.below().south(3), Blocks.OAK_SLAB);
        h.setBlock(SEPARATOR, ImpuritySeparatorContent.IMPURITY_SEPARATOR.get().defaultBlockState()
                .setValue(ImpuritySeparatorBlock.FACING, Direction.NORTH));
        ImpuritySeparatorBlockEntity machine = TestStackData.getBlockEntity(h, SEPARATOR);
        h.assertTrue(machine.inspect().formed(), "Separator fixture incomplete");
        return machine;
    }

    private static ItemStack packet(MaterialLedger contents, org.astratech.material.MaterialIdentity identity) {
        var lot = contents.amountsMicrograms().keySet().stream().filter(key -> key.identity().equals(identity)).findFirst().orElseThrow();
        return ImpurityMaterials.create(MaterialLedger.of(lot, contents.amountsMicrograms().get(lot)));
    }

    private static void insert(GameTestHelper h, IItemHandler inventory, ItemStack input) {
        h.assertTrue(inventory.insertItem(0, input.copy(), true).isEmpty() && inventory.getStackInSlot(0).isEmpty(), "Simulation changed input");
        h.assertTrue(inventory.insertItem(0, input.copy(), false).isEmpty(), "Valid feed refused");
    }

    private static List<ItemStack> drain(IItemHandler inventory) {
        var output = new ArrayList<ItemStack>();
        for (int slot = 1; slot < inventory.getSlots(); slot++) {
            var stack = inventory.extractItem(slot, 64, false);
            if (!stack.isEmpty()) output.add(stack);
        }
        return output;
    }

    private static MaterialLedger combined(List<ItemStack> stacks) {
        return stacks.stream().map(NaturalFeedstockGameTests::read).reduce(MaterialLedger.EMPTY, MaterialLedger::plus);
    }
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("astratech", path); }
}
