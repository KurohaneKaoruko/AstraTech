package org.astratech.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.waterpurification.NaturalWaterBatch;
import org.astratech.content.waterpurification.NaturalWaterProfiles;
import org.astratech.content.waterpurification.NaturalWaterTank;
import org.astratech.content.waterpurification.WaterBatchPackets;
import org.astratech.content.waterpurification.WaterBatchTankBlockEntity;
import org.astratech.registry.MaterialBlocks;

/** Transactions for existing exact-batch tanks; no generic fluid or bucket equivalence is implied. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class NaturalWaterTransferValveGameTests {
    private static final BlockPos SOURCE = new BlockPos(2, 2, 2);
    private static final BlockPos DESTINATION = SOURCE.east();

    private NaturalWaterTransferValveGameTests() {
    }

    @GameTest(template = "empty")
    public static void unevenTransferRetainsEveryConstituentAndSimulatesWithoutWrites(GameTestHelper helper) {
        for (int variant = 0; variant < 3; variant++) {
            NaturalWaterTank source = new NaturalWaterTank();
            NaturalWaterTank destination = new NaturalWaterTank();
            NaturalWaterBatch original = NaturalWaterProfiles.sampleVariant(variant, 1_017);
            source.fill(original, false);
            var sourceBefore = source.save();
            var destinationBefore = destination.save();
            for (int repeat = 0; repeat < 3; repeat++) {
                NaturalWaterBatch preview = source.transferTo(destination, 2, true);
                helper.assertTrue(preview != null && preview.inputMillibuckets() == 2
                                && source.save().equals(sourceBefore) && destination.save().equals(destinationBefore),
                        "Simulation splits the actual sample without debit, credit or sample refresh");
            }
            NaturalWaterBatch moved = source.transferTo(destination, 2, false);
            helper.assertTrue(moved != null && source.millibuckets() == 1_015 && destination.millibuckets() == 2
                            && source.batches().get(0).sourceLot().constituents()
                            .plus(destination.batches().get(0).sourceLot().constituents())
                            .equals(original.sourceLot().constituents()),
                    "An unequal transfer preserves every exact child lot across both inventories");
            helper.assertTrue(destination.transferTo(source, 2, false) != null
                            && source.batches().equals(java.util.List.of(original)) && destination.millibuckets() == 0,
                    "Returning the actual portion reconstructs the original sample without rounding");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void blockedTransferPreservesBothSidesAndNoOpsRejectSelfOrEmptySource(GameTestHelper helper) {
        NaturalWaterTank source = new NaturalWaterTank();
        NaturalWaterTank destination = new NaturalWaterTank();
        source.fill(NaturalWaterProfiles.sampleVariant(0, 1_000), false);
        destination.fill(NaturalWaterProfiles.sampleVariant(1, 15_999), false);
        var sourceBefore = source.save();
        var destinationBefore = destination.save();
        helper.assertTrue(source.transferTo(destination, 1_000, false) == null
                        && source.save().equals(sourceBefore) && destination.save().equals(destinationBefore),
                "Insufficient destination capacity cannot debit a partial or complete source batch");
        helper.assertTrue(source.transferTo(source, 1, false) == null
                        && source.transferTo(destination, 0, false) == null
                        && new NaturalWaterTank().transferTo(source, 1, false) == null
                        && source.save().equals(sourceBefore) && destination.save().equals(destinationBefore),
                "Self transfer, invalid amount and empty source cannot change either inventory");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void adjacentRealTanksTransferPersistAndRejectStaleOrQuarantinedEndpoints(GameTestHelper helper) {
        WaterBatchTankBlockEntity source = tank(helper, SOURCE);
        WaterBatchTankBlockEntity destination = tank(helper, DESTINATION);
        BlockPos unloaded = source.getBlockPos().offset(1_048_576, 0, -1_048_576);
        helper.assertTrue(!helper.getLevel().hasChunkAt(unloaded), "The remote endpoint starts unloaded");
        WaterBatchTankBlockEntity remote = new WaterBatchTankBlockEntity(unloaded, source.getBlockState());
        remote.setLevel(helper.getLevel());
        int loadedBefore = helper.getLevel().getChunkSource().getLoadedChunksCount();
        helper.assertTrue(!destination.pullFromTank(remote, false)
                        && !helper.getLevel().hasChunkAt(unloaded)
                        && helper.getLevel().getChunkSource().getLoadedChunksCount() == loadedBefore,
                "Rejecting an unloaded remote reference must not load or generate its chunk");
        NaturalWaterBatch first = NaturalWaterProfiles.sampleVariant(0, 1_017);
        NaturalWaterBatch second = NaturalWaterProfiles.sampleVariant(2, 500);
        helper.assertTrue(source.itemHandler().insertItem(0, WaterBatchPackets.create(first), false).isEmpty()
                        && source.itemHandler().insertItem(0, WaterBatchPackets.create(second), false).isEmpty(),
                "Actual tank inputs hold two distinct provenance-bearing samples");
        CompoundTag beforeSource = source.saveWithFullMetadata();
        CompoundTag beforeDestination = destination.saveWithFullMetadata();
        helper.assertTrue(destination.pullFromTank(source, true)
                        && source.saveWithFullMetadata().equals(beforeSource)
                        && destination.saveWithFullMetadata().equals(beforeDestination),
                "The real endpoint simulation changes neither persisted envelope");
        helper.assertTrue(destination.pullFromTank(source, false)
                        && source.storedMillibuckets() == 517 && destination.storedMillibuckets() == 1_000,
                "The real adjacent endpoint commits one bounded batch");
        helper.assertTrue(source.batches().size() == 2 && source.batches().get(1).equals(second),
                "A transfer preserves the next distinct sample and only splits the head sample");
        CompoundTag committed = destination.saveWithFullMetadata();
        destination.loadCustomOnly(committed, helper.getLevel().registryAccess());
        destination.loadCustomOnly(committed, helper.getLevel().registryAccess());
        helper.assertTrue(destination.storedMillibuckets() == 1_000 && destination.batches().get(0).equals(
                        NaturalWaterProfiles.split(first, 1_000).portion()),
                "Repeated load restores the credited batch once with the original provenance");
        CompoundTag invalid = source.saveWithFullMetadata();
        invalid.getCompound("WaterState").putInt("Version", 700);
        source.loadCustomOnly(invalid, helper.getLevel().registryAccess());
        helper.assertTrue(source.quarantined() && !destination.pullFromTank(source, false)
                        && destination.storedMillibuckets() == 1_000,
                "A quarantined source cannot release guessed water");
        helper.getLevel().removeBlockEntity(source.getBlockPos());
        helper.assertTrue(!destination.pullFromTank(source, false) && !destination.pullFromTank(destination, false),
                "A stale endpoint and self endpoint cannot transfer a saved inventory twice");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sneakingEmptyHandPullsFromAdjacentRealTank(GameTestHelper helper) {
        WaterBatchTankBlockEntity source = tank(helper, SOURCE);
        WaterBatchTankBlockEntity destination = tank(helper, DESTINATION);
        NaturalWaterBatch batch = NaturalWaterProfiles.sampleVariant(1, 1_000);
        source.itemHandler().insertItem(0, WaterBatchPackets.create(batch), false);
        try (GameTestPlayers players = new GameTestPlayers(helper)) {
            var player = players.create();
            BlockPos pos = destination.getBlockPos();
            player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 2.0);
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            destination.getBlockState().use(helper.getLevel(), player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        }
        helper.assertTrue(source.storedMillibuckets() == 0 && destination.batches().equals(java.util.List.of(batch)),
                "The existing tank's player interaction moves the same physical batch without a new prototype item");
        helper.succeed();
    }

    private static WaterBatchTankBlockEntity tank(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos.below(), Blocks.STONE);
        helper.setBlock(pos, MaterialBlocks.FLUID_TANK.get());
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }
}
