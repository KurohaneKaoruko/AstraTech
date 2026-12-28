package org.astratech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.AstraTech;
import org.astratech.content.chemistry.ChemistryContent;
import org.astratech.content.processing.MaterialStackPacking;
import org.astratech.content.steel.SteelContent;
import org.astratech.content.steel.SteelRetortBlock;
import org.astratech.content.steel.SteelRetortBlockEntity;
import org.astratech.content.tinbronze.MetallurgicalRetortBlock;
import org.astratech.content.tinbronze.MetallurgicalRetortBlockEntity;
import org.astratech.content.tinbronze.TinBronzeContent;
import org.astratech.material.MaterialLedger;
import org.astratech.registry.ModContent;

@GameTestHolder(AstraTech.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RetortFeedContinuityGameTests {
    private static final BlockPos POS = new BlockPos(3, 2, 3);

    @GameTest(template = "empty", timeoutTicks = 450)
    public static void steelStackedCarburization(GameTestHelper helper) {
        stacked(helper, new ItemStack(Items.IRON_INGOT));
    }

    @GameTest(template = "empty", timeoutTicks = 450)
    public static void steelStackedReduction(GameTestHelper helper) {
        stacked(helper, new ItemStack(SteelContent.HEMATITE_ORE_ITEM.get()));
    }

    private static void stacked(GameTestHelper helper, ItemStack feed) {
        SteelRetortBlockEntity retort = (SteelRetortBlockEntity) build(helper, true);
        var items = retort.items();
        ItemStack carbon = new ItemStack(Items.CHARCOAL);
        helper.assertTrue(items.insertItem(0, feed.copyWithCount(3), false).isEmpty()
                && items.insertItem(1, carbon.copyWithCount(4), false).isEmpty(), "Stacked feeds enter both slots");
        for (int charge = 0; charge < 16; charge++) {
            helper.assertTrue(retort.energyStorage().receiveEnergy(400, false) == 400, "One paid batch");
        }
        retort.processTick();
        retort.processTick();
        helper.assertTrue(retort.progress() == 1 && retort.energyStorage().getEnergyStored() == 6384,
                "A stacked input reserves the actual inventory, pays once and consumes nothing yet");
        helper.runAfterDelay(75, () -> {
            helper.assertTrue(retort.progress() >= 74 && items.insertItem(0, feed.copy(), false).isEmpty()
                    && items.insertItem(1, carbon.copy(), false).isEmpty(), "Top-ups preserve the active unit");
        });
        helper.runAfterDelay(410, () -> {
            helper.assertTrue(retort.progress() == 0 && retort.energyStorage().getEnergyStored() == 0
                    && ItemStack.matches(items.getStackInSlot(0), feed.copyWithCount(3))
                    && ItemStack.matches(items.getStackInSlot(1), carbon.copyWithCount(4)),
                    "6400 FE must consume one unit from each slot, not both stacks");
            MaterialLedger expected = MaterialStackPacking.readCanonicalStack(feed).plus(MaterialStackPacking.readCanonicalStack(carbon));
            MaterialLedger produced = MaterialLedger.EMPTY;
            for (int slot = 2; slot < items.getSlots(); slot++) {
                var stack = items.getStackInSlot(slot);
                if (!stack.isEmpty()) produced = produced.plus(MaterialStackPacking.readCanonicalStack(stack));
            }
            helper.assertTrue(expected.totalMicrograms() == produced.totalMicrograms()
                    && expected.elementalComposition().equals(produced.elementalComposition()), "Conserve every output stream");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void oldSteelFeedAndSnapshot(GameTestHelper helper) { legacy(helper, true); }

    @GameTest(template = "empty")
    public static void oldBronzeFeedAndSnapshot(GameTestHelper helper) { legacy(helper, false); }

    private static void legacy(GameTestHelper helper, boolean steel) {
        BlockEntity machine = build(helper, steel);
        String key = steel ? "SteelState" : "RetortState";
        String oldId = steel ? "astratech:iron_sample" : "astratech:copper_sample";
        var items = steel ? ((SteelRetortBlockEntity) machine).items() : ((MetallurgicalRetortBlockEntity) machine).items();
        var energy = steel ? ((SteelRetortBlockEntity) machine).energyStorage() : ((MetallurgicalRetortBlockEntity) machine).energyStorage();
        helper.assertTrue(items.insertItem(0, new ItemStack(steel ? Items.IRON_INGOT : Items.COPPER_INGOT), false).isEmpty()
                && items.insertItem(1, new ItemStack(steel ? Items.CHARCOAL : TinBronzeContent.TIN_INGOT.get()), false).isEmpty()
                && energy.receiveEnergy(32, false) == 32, "Two strokes funded");
        tick(machine);
        CompoundTag current = machine.saveWithFullMetadata();
        CompoundTag historical = current.copy();
        CompoundTag payload = historical.getCompound(key);
        CompoundTag snapshot = payload.getCompound("Batch").getCompound("InputSnapshot");
        helper.assertTrue(payload.getInt("Energy") == 16 && payload.getCompound("Batch").getInt("Progress") == 1,
                "Test starts from an actual paid stroke");
        payload.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).getCompound(0).putString("id", oldId);
        snapshot.putString("Feed", "1 " + oldId + "{}");
        CompoundTag untouched = historical.copy();
        BlockEntity restored = load(helper, historical);
        helper.assertTrue(historical.equals(untouched) && restored.saveWithFullMetadata().getCompound(key).equals(current.getCompound(key)),
                "Only historical IDs are normalized; input NBT and the entire paid contract are preserved");
        if (steel) {
            tick(restored);
            helper.assertTrue(restored.saveWithFullMetadata().getCompound(key).equals(current.getCompound(key)),
                    "The legacy feed migration cannot buy a second steel heat step in one world tick");
            long now = helper.getLevel().getGameTime();
            helper.runAfterDelay(1, () -> {
                helper.assertTrue(helper.getLevel().getGameTime() > now, "Resume only on a later world tick");
                checkContinuation(helper, true, key, oldId, current, historical, restored);
            });
        } else checkContinuation(helper, false, key, oldId, current, historical, restored);
    }

    private static void checkContinuation(GameTestHelper helper, boolean steel, String key, String oldId,
                                          CompoundTag current, CompoundTag historical, BlockEntity restored) {
        tick(restored);
        CompoundTag continued = restored.saveWithFullMetadata().getCompound(key);
        helper.assertTrue(continued.getInt("Energy") == 0 && continued.getCompound("Batch").getInt("Progress") == 2,
                "Resume from the paid stroke exactly once");
        for (String change : new String[]{"Feed", "Mode", "Recipe", "Definition", "Reagent"}) {
            CompoundTag altered = historical.copy();
            CompoundTag batch = altered.getCompound(key).getCompound("Batch");
            CompoundTag input = batch.getCompound("InputSnapshot");
            switch (change) {
                case "Feed" -> input.putString("Feed", "2 " + oldId + "{}");
                case "Mode" -> input.putString("Mode", "REDUCTION");
                case "Recipe" -> batch.putString("Recipe", "astratech:other");
                case "Definition" -> batch.getCompound("Definition").putInt("Duration", 399);
                case "Reagent" -> input.putString(steel ? "Carbon" : "Reagent", "1 minecraft:stone{}");
            }
            BlockEntity rejected = load(helper, altered);
            tick(rejected);
            CompoundTag invalid = rejected.saveWithFullMetadata().getCompound(key);
            helper.assertTrue(invalid.getCompound("Batch").isEmpty() && invalid.getInt("Energy") == 16
                    && invalid.getCompound("Inventory").equals(current.getCompound(key).getCompound("Inventory")),
                    "Changed " + change + " must cancel work without spending, refunding or consuming inventory");
        }
        if (steel) {
            // A previous release saved a four-key payload. It must still restore a paid batch.
            CompoundTag legacy = historical.copy();
            legacy.getCompound(key).remove("LastProcessTick");
            BlockEntity migrated = load(helper, legacy);
            CompoundTag expected = current.getCompound(key).copy();
            expected.putLong("LastProcessTick", Long.MIN_VALUE);
            helper.assertTrue(migrated.saveWithFullMetadata().getCompound(key).equals(expected)
                            && !legacy.getCompound(key).contains("LastProcessTick"),
                    "Legacy steel jobs without a tick keep the exact normalized feed, payment, and remaining energy");
            tick(migrated);
            CompoundTag resumed = migrated.saveWithFullMetadata().getCompound(key);
            helper.assertTrue(resumed.getInt("Energy") == 0 && resumed.getCompound("Batch").getInt("Progress") == 2,
                    "A legacy steel job with no clock can still make its second paid stroke");
            CompoundTag damaged = historical.copy();
            damaged.getCompound(key).getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND).getCompound(0).putInt("Unknown", 7);
            var rejected = (SteelRetortBlockEntity) load(helper, damaged);
            helper.assertTrue(rejected.quarantined() && rejected.saveWithFullMetadata().getCompound(key).equals(damaged.getCompound(key)),
                    "A valid alias must not hide unknown inventory fields or mutate quarantined data");
        }
        helper.succeed();
    }

    private static void tick(BlockEntity machine) {
        if (machine instanceof SteelRetortBlockEntity steel) steel.processTick();
        else ((MetallurgicalRetortBlockEntity) machine).processTick();
    }

    private static BlockEntity load(GameTestHelper helper, CompoundTag saved) {
        var level = helper.getLevel();
        BlockPos pos = helper.absolutePos(POS);
        BlockEntity restored = BlockEntity.loadStatic(pos, level.getBlockState(pos), saved);
        helper.assertTrue(restored != null, "Retort decodes");
        level.removeBlockEntity(pos);
        level.setBlockEntity(restored);
        return restored;
    }

    private static BlockEntity build(GameTestHelper helper, boolean steel) {
        for (int height = -1; height <= 1; height++) {
            for (int depth = 0; depth <= 2; depth++) {
                for (int right = -1; right <= 1; right++) {
                    var block = height == 0 && right == 0 && depth == 1 ? Blocks.AIR
                            : height == 1 && right == 0 && depth == 1 ? ChemistryContent.LIME_KILN_GAS_HOOD.get()
                            : ModContent.KILN_BRICKS.get();
                    helper.setBlock(POS.offset(right, height, depth), block.defaultBlockState());
                }
            }
        }
        helper.setBlock(POS, steel ? SteelContent.STEEL_RETORT.get().defaultBlockState().setValue(SteelRetortBlock.FACING, Direction.NORTH)
                : TinBronzeContent.METALLURGICAL_RETORT.get().defaultBlockState().setValue(MetallurgicalRetortBlock.FACING, Direction.NORTH));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, POS);
    }
}
