package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steampower.*;
import org.astratech.content.steel.*;
import org.astratech.content.tinbronze.*;
import org.astratech.integration.MetalFormRecipes;
import org.astratech.material.*;
import org.astratech.registry.MaterialBlocks;
import org.astratech.registry.ModContent;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class Alpha31ConservationGameTests {
    private static final BlockPos FRONT = new BlockPos(3, 2, 1);
    private static MaterialLedger read(ItemStack stack) { return MaterialStackPacking.readCanonicalStack(stack); }
    private static MaterialLedger outputs(List<ItemStack> output) {
        var total = MaterialLedger.EMPTY;
        for (var stack : output) total = total.plus(read(stack));
        return total;
    }

    @GameTest(template = "empty")
    public static void everyCastingFormRetainsItsExactHeelAndRejectsSidecars(GameTestHelper h) {
        for (var block : List.of(Items.COPPER_BLOCK, Items.IRON_BLOCK, Items.GOLD_BLOCK)) {
            var original = new ItemStack(block);
            var source = read(original);
            for (int form = 0; form < 3; form++) {
                var plan = MetalCastingProcess.prepare(original, ItemStack.EMPTY, form);
                if (form == 1 && block == Items.COPPER_BLOCK) {
                    h.assertTrue(plan == null, "No invented vanilla copper nugget");
                    continue;
                }
                h.assertTrue(plan != null && plan.definition().input().equals(source)
                        && outputs(plan.products()).equals(source), "Every casting bed must preserve its exact metal lot");
                for (var product : plan.products()) h.assertTrue(product.getCount() <= product.getMaxStackSize(), "Legal output stacks");
            }
            var packet = ImpurityMaterials.create(source);
            packet.setHoverName(net.minecraft.network.chat.Component.literal("named"));
            var before = packet.save(new CompoundTag());
            h.assertTrue(MetalCastingProcess.prepare(packet, ItemStack.EMPTY, 0) == null
                    && MetalCastingProcess.combine(ItemStack.EMPTY, packet).isEmpty()
                    && packet.save(new CompoundTag()).equals(before), "Never strip an unrecognised packet sidecar");
        }
        var iron = new ItemStack(Items.IRON_INGOT);
        var nuggets = MetalCastingProcess.prepare(iron, ItemStack.EMPTY, 1);
        h.assertTrue(nuggets != null && nuggets.products().get(0).getCount() == 64
                && read(nuggets.products().get(1)).totalMicrograms() == 11_417_300_000L,
                "The first 64 of 180 shots retain the other 116 in the heel");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void copperReductionKeepsAllCopperAndColdConversionsStayAbsent(GameTestHelper h) {
        var manager = h.getLevel().getRecipeManager();
        MetalFormRecipes.apply(manager);
        MetalFormRecipes.apply(manager);
        for (var id : MetalFormRecipes.DISABLED) h.assertTrue(manager.byKey(id).isEmpty(), "Cold conversion absent " + id);
        var recipe = (org.astratech.content.kiln.KilnRecipe) manager.byKey(new net.minecraft.resources.ResourceLocation("astratech:copper_reduction")).orElseThrow();
        h.assertTrue(recipe.acceptsMaterials(new ItemStack(Items.RAW_COPPER, 4), new ItemStack(Items.CHARCOAL))
                && read(recipe.result()).totalMicrograms() == 4_032_000_000_000L,
                "Changing mould dimensions must never change the copper content of ore");
        var cast = MetalCastingProcess.prepare(recipe.result(), ItemStack.EMPTY, 0);
        h.assertTrue(cast != null && cast.products().get(0).getCount() == 64
                && outputs(cast.products()).equals(read(recipe.result())), "Real copper consumer keeps the over-stack remainder");
        h.succeed();
    }

    private static void shell(GameTestHelper h, boolean steel) {
        for (int y = -1; y <= 1; y++) for (int depth = 0; depth < 3; depth++) for (int right = -1; right <= 1; right++) {
            var at = FRONT.offset(right, y, depth);
            if (at.equals(FRONT)) continue;
            var block = right == 0 && depth == 1 && y == 0 ? Blocks.AIR
                    : right == 0 && depth == 1 && y == 1 ? ChemistryContent.LIME_KILN_GAS_HOOD.get() : ModContent.KILN_BRICKS.get();
            h.setBlock(at, block.defaultBlockState());
        }
        h.setBlock(FRONT, steel ? SteelContent.STEEL_RETORT.get().defaultBlockState().setValue(SteelRetortBlock.FACING, Direction.NORTH)
                : TinBronzeContent.METALLURGICAL_RETORT.get().defaultBlockState().setValue(MetallurgicalRetortBlock.FACING, Direction.NORTH));
    }

    @GameTest(template = "empty", timeoutTicks = 500)
    public static void retortPaysHeatAndRetainsProgressThroughBrokenLiningAndReload(GameTestHelper h) {
        shell(h, false);
        var retort = (MetallurgicalRetortBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(FRONT));
        var source = new ItemStack(Items.IRON_INGOT);
        h.assertTrue(retort.selectCastingForm(1) && retort.items().insertItem(0, source, true).isEmpty()
                && retort.items().getStackInSlot(0).isEmpty() && retort.items().insertItem(0, source, false).isEmpty(), "Simulated coalescing is read-only");
        h.runAfterDelay(4, () -> {
            h.assertTrue(retort.progress() == 0 && retort.items().getStackInSlot(2).isEmpty(), "No free heat");
            retort.energyStorage().receiveEnergy(512, false);
            h.runAfterDelay(10, () -> {
                int progress = retort.progress();
                int energy = retort.energyStorage().getEnergyStored();
                h.setBlock(FRONT.east(), Blocks.AIR);
                h.runAfterDelay(4, () -> {
                    h.assertTrue(retort.progress() == progress && retort.energyStorage().getEnergyStored() == energy,
                            "Lining failure pauses paid work and energy");
                    var saved = retort.saveWithFullMetadata();
                    var next = (MetallurgicalRetortBlockEntity) BlockEntity.loadStatic(retort.getBlockPos(), retort.getBlockState(), saved);
                    h.getLevel().removeBlockEntity(retort.getBlockPos());
                    h.getLevel().setBlockEntity(next);
                    h.assertTrue(!next.quarantined() && next.castingForm() == 1 && next.progress() == progress,
                            "Reload restores selected bed and actual progress");
                    h.setBlock(FRONT.east(), ModContent.KILN_BRICKS.get());
                    finishRetort(h, next, read(source));
                });
            });
        });
    }

    private static void finishRetort(GameTestHelper h, MetallurgicalRetortBlockEntity retort, MaterialLedger source) {
        retort.energyStorage().receiveEnergy(512, false);
        retort.processTick();
        if (retort.items().getStackInSlot(2).isEmpty()) { h.runAfterDelay(1, () -> finishRetort(h, retort, source)); return; }
        var actual = MaterialLedger.EMPTY;
        for (int slot = 2; slot < MetallurgicalRetortBlockEntity.SLOTS; slot++) {
            var product = retort.items().extractItem(slot, 64, false);
            if (!product.isEmpty()) actual = actual.plus(read(product));
        }
        h.assertTrue(actual.equals(source) && retort.items().getStackInSlot(0).isEmpty(), "Paid real machine output reconstructs the entire input");
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 1900)
    public static void sevenHeatCampaignOutputs445LegalIngotsAndEveryCoproduct(GameTestHelper h) {
        shell(h, true);
        var retort = (SteelRetortBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(FRONT));
        try (var players = new GameTestPlayers(h)) {
            var player = players.create();
            player.setPos(retort.getBlockPos().getCenter());
            var selector = new ItemStack(Items.STRING);
            player.setItemInHand(InteractionHand.MAIN_HAND, selector);
            retort.interact(player, selector);
        }
        var ore = new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get(), 7);
        var fuel = new ItemStack(Items.CHARCOAL, 7);
        h.assertTrue(retort.campaignMode() && retort.items().insertItem(0, ore, false).isEmpty()
                && retort.items().insertItem(1, fuel, false).isEmpty(), "Real campaign admission");
        finishSteel(h, retort, read(ore).plus(read(fuel)), 0);
    }

    private static void finishSteel(GameTestHelper h, SteelRetortBlockEntity retort, MaterialLedger source, int paid) {
        int received = retort.energyStorage().receiveEnergy(64, false);
        retort.processTick();
        int totalPaid = paid + received;
        if (retort.items().getStackInSlot(2).isEmpty()) { h.runAfterDelay(1, () -> finishSteel(h, retort, source, totalPaid)); return; }
        var actual = MaterialLedger.EMPTY;
        int ingots = 0;
        for (int slot = 2; slot < SteelRetortBlockEntity.SLOTS; slot++) {
            var product = retort.items().getStackInSlot(slot);
            if (product.isEmpty()) continue;
            h.assertTrue(product.getCount() <= product.getMaxStackSize(), "All ingots are in legal stacks");
            if (product.is(SteelContent.STEEL_INGOT.get())) ingots += product.getCount();
            actual = actual.plus(read(product));
        }
        h.assertTrue(ingots == 445 && read(retort.items().getStackInSlot(5)).totalMicrograms() == 4_475_806_000L
                && actual.elementalComposition().equals(source.elementalComposition())
                && totalPaid - retort.energyStorage().getEnergyStored() == 115_200, "18 real heats, 445 ingots, five complete coproducts");
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 50)
    public static void steamNeedsTheBoilerAndCondenserAndLosesNoPaidChargeWhenBroken(GameTestHelper h) {
        h.setBlock(FRONT, LowPressureSteamEngineContent.ENGINE.get().defaultBlockState().setValue(SteamEngineBlock.FACING, Direction.NORTH));
        var engine = (SteamEngineBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(FRONT));
        engine.items().insertItem(0, new ItemStack(Items.CHARCOAL), false);
        engine.items().insertItem(1, ImpurityMaterials.create(MaterialLedger.of(MaterialDefinitions.lot(MaterialCatalog.WATER, 7_200_000L), 7_200_000L)), false);
        h.runAfterDelay(3, () -> {
            h.assertTrue(engine.progress() == 0 && !engine.operational(), "An isolated controller cannot run");
            h.setBlock(FRONT.south().below(), ModContent.KILN_BRICKS.get());
            h.setBlock(FRONT.south(2).below(), ModContent.KILN_BRICKS.get());
            h.setBlock(FRONT.south(), MaterialBlocks.STEEL_STRUCTURE_BLOCK.get());
            h.setBlock(FRONT.south().above(), ModContent.KILN_BRICKS.get());
            h.setBlock(FRONT.south(2), Blocks.CAULDRON);
            h.setBlock(FRONT.south(2).above(), Blocks.AIR);
            h.runAfterDelay(23, () -> {
                h.assertTrue(engine.storedWork() == 4 && engine.structure().formed(), "The real assembled engine heats one finite charge");
                var water = engine.internalWaterLedger();
                var energy = engine.chemicalHeatMilliJoules();
                h.setBlock(FRONT.south(2), Blocks.AIR);
                engine.commitWorkOutput(1);
                h.assertTrue(engine.availableWork() == 0 && engine.storedWork() == 4 && engine.chemicalHeatMilliJoules() == energy
                        && engine.internalWaterLedger().equals(water), "Broken condenser denies shaft output while retaining water and paid heat");
                h.setBlock(FRONT.south(2), Blocks.CAULDRON);
                engine.commitWorkOutput(1);
                h.assertTrue(engine.storedWork() == 3 && engine.internalWaterLedger().equals(water), "Repair resumes the same charge");
                h.succeed();
            });
        });
    }
}
