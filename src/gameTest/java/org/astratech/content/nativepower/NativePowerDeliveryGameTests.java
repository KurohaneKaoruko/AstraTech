package org.astratech.content.nativepower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.TestStackData;

/** Real Forge receivers execute callbacks from inside the installed machine's actual delivery path. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class NativePowerDeliveryGameTests {
    private static final BlockPos SOURCE = new BlockPos(2, 2, 2);
    private static final BlockPos LOAD = SOURCE.east();

    private NativePowerDeliveryGameTests() { }

    @GameTest(template = "empty")
    public static void previewCannotSpendTheSameBufferTwice(GameTestHelper h) {
        NativePowerBlockEntity source = buffer(h, 256);
        IEnergyStorage front = port(h, Direction.EAST);
        IEnergyStorage common = port(h, null);
        Sink sink = sink(h);
        sink.limit = 73;
        sink.preview = () -> {
            h.assertTrue(front.extractEnergy(256, true) == 0 && common.extractEnergy(256, false) == 0,
                    "Neither preview nor unsided pull can spend an outgoing offer during the receiver callback");
            tick(h, source);
        };
        tick(h, source);
        tick(h, source);
        h.assertTrue(sink.previews == 1 && sink.commits == 1 && sink.stored == 73 && source.storedEnergy() == 183
                        && ledger(source).getInt("SentFE") == 73,
                "The only delivery was 73 FE and its exact 183 FE change survives a repeated ticker call");
        NativePowerBlockEntity restored = reload(h, source);
        h.assertTrue(!restored.hasInvalidSavedData() && front.extractEnergy(256, false) == 0
                        && port(h, null).extractEnergy(256, false) == 183 && ledger(restored).getInt("SentFE") == 256,
                "One real reload preserves valid shared accounting and allows exactly the remaining 183 FE");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void replacingBufferDuringPreviewRevokesItsOffer(GameTestHelper h) {
        NativePowerBlockEntity source = buffer(h, 191);
        IEnergyStorage old = port(h, null);
        Sink sink = sink(h);
        NativePowerBlockEntity[] restored = {null};
        sink.preview = () -> restored[0] = reload(h, source);
        tick(h, source);
        h.assertTrue(restored[0] != null && !source.operational() && old.getEnergyStored() == 0
                        && old.extractEnergy(191, false) == 0 && old.receiveEnergy(1, false) == 0,
                "The original unsided reference is inert immediately after replacing the actual source");
        tick(h, restored[0]);
        h.assertTrue(sink.previews == 1 && sink.commits == 0 && restored[0].storedEnergy() == 191
                        && ledger(restored[0]).getInt("SentFE") == 0 && port(h, Direction.EAST).extractEnergy(191, false) == 191,
                "The discarded quote cannot be replayed in the same tick and only the restored source owns the 191 FE");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void inPlaceReloadAndRotationRetireCapturedPorts(GameTestHelper h) {
        NativePowerBlockEntity source = buffer(h, 122);
        IEnergyStorage input = port(h, Direction.WEST);
        IEnergyStorage output = port(h, Direction.EAST);
        IEnergyStorage common = port(h, null);
        Sink sink = sink(h);
        sink.preview = () -> source.load(source.saveWithFullMetadata());
        tick(h, source);
        h.assertTrue(sink.previews == 1 && sink.commits == 0 && source.storedEnergy() == 122
                        && !input.canReceive() && input.receiveEnergy(1, false) == 0 && !output.canExtract()
                        && output.extractEnergy(122, false) == 0 && common.getEnergyStored() == 0,
                "An in-place load invalidates the pending offer and every old direction including the unsided view");
        IEnergyStorage freshInput = port(h, Direction.WEST);
        IEnergyStorage freshOutput = port(h, Direction.EAST);
        h.assertTrue(freshInput.receiveEnergy(2, false) == 2 && freshOutput.extractEnergy(1, true) == 1,
                "Reacquired Forge capabilities work before rotation");
        h.getLevel().setBlock(source.getBlockPos(), source.getBlockState().setValue(NativePowerBlock.FACING, Direction.WEST),
                Block.UPDATE_CLIENTS);
        h.assertTrue(source.facing() == Direction.WEST && freshInput.receiveEnergy(1, false) == 0
                        && freshOutput.extractEnergy(1, false) == 0 && port(h, Direction.EAST).receiveEnergy(1, false) == 1
                        && port(h, Direction.WEST).extractEnergy(125, false) == 125 && source.storedEnergy() == 0,
                "Rotating the same body revokes old leases and exposes the correct new 125 FE output");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void detachedSinkAndDismantledSourceCannotCommit(GameTestHelper h) {
        NativePowerBlockEntity source = buffer(h, 128);
        Sink detached = sink(h);
        detached.preview = () -> h.setBlock(LOAD, Blocks.AIR);
        tick(h, source);
        h.assertTrue(detached.previews == 1 && detached.commits == 0 && source.storedEnergy() == 128
                        && ledger(source).getInt("SentFE") == 0,
                "Removing the target from its own Forge preview leaves the 128 FE and output budget untouched");
        h.setBlock(SOURCE, Blocks.AIR);
        NativePowerBlockEntity second = buffer(h, 64);
        IEnergyStorage retained = port(h, Direction.EAST);
        Sink live = sink(h);
        live.preview = () -> h.setBlock(SOURCE, Blocks.AIR);
        tick(h, second);
        h.assertTrue(live.previews == 1 && live.commits == 0 && !second.operational() && second.storedEnergy() == 0
                        && retained.extractEnergy(64, false) == 0 && ledger(second).getInt("SentFE") == 0,
                "Dismantling discards the reserve under the empty-body policy without crediting a detached offer");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void relayOpeningInsidePreviewKeepsAllPaidEnergy(GameTestHelper h) {
        NativePowerBlockEntity source = buffer(h, 83);
        Player player = h.makeMockPlayer();
        player.setPos(source.getBlockPos().getX() + 0.5, source.getBlockPos().getY() + 1,
                source.getBlockPos().getZ() + 0.5);
        player.setShiftKeyDown(true);
        Sink sink = sink(h);
        sink.preview = () -> h.assertTrue(source.toggleRedstoneRelay(player), "A nearby operator opens the relay");
        tick(h, source);
        h.assertTrue(sink.previews == 1 && sink.commits == 0 && !source.relayAllowsOutput()
                        && source.storedEnergy() == 83 && ledger(source).getInt("SentFE") == 0,
                "The original unrestricted quote cannot override the new open interlock");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void partialCommitReloadSettlesOnlyTheAcceptedBufferCharge(GameTestHelper h) {
        NativePowerBlockEntity source = buffer(h, 216);
        Sink sink = sink(h);
        sink.limit = 91;
        NativePowerBlockEntity[] restored = {null};
        sink.commit = () -> {
            h.assertTrue(source.storedEnergy() == 0 && ledger(source).getInt("SentFE") == 216,
                    "The actual commit cannot save a second spendable copy of the 216 FE offer");
            restored[0] = reload(h, source);
            h.assertTrue(port(h, null).receiveEnergy(1, false) == 0,
                    "Restoring the in-flight debit does not open a second input before settlement");
        };
        tick(h, source);
        h.assertTrue(restored[0] != null && sink.commits == 1 && sink.stored == 91 && restored[0].storedEnergy() == 125
                        && ledger(restored[0]).getInt("SentFE") == 91 && !ledger(restored[0]).contains("Delivery"),
                "Only the reloaded owner of this exact debit receives 125 FE change and a clean final save");
        NativePowerBlockEntity clean = reload(h, restored[0]);
        tick(h, clean);
        h.assertTrue(sink.commits == 1 && port(h, Direction.WEST).receiveEnergy(256, false) == 40
                        && port(h, null).extractEnergy(256, false) == 165 && clean.storedEnergy() == 0
                        && ledger(clean).getInt("SentFE") == 256,
                "A second reload preserves both remaining same-tick allowances without replaying the push");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void generatorPreviewCannotConvertWorkFromDetachedSource(GameTestHelper h) {
        NativePowerBlockEntity source = place(h, NativePowerContent.MECHANICAL_GENERATOR.get());
        Sink sink = sink(h);
        h.assertTrue(source.receiveWork(2, Direction.WEST, false) == 2, "Two actual mechanical units fund the generator");
        NativePowerBlockEntity[] restored = {null};
        sink.preview = () -> restored[0] = reload(h, source);
        tick(h, source);
        h.assertTrue(restored[0] != null && sink.commits == 0 && restored[0].storedWork() == 2
                        && restored[0].storedEnergy() == 0 && ledger(restored[0]).getInt("ConvertedWork") == 0,
                "A generator replaced during its conversion preview cannot send any of the 24 FE");
        sink.preview = () -> { };
        h.runAfterDelay(2, () -> {
            h.assertTrue(sink.stored == 24 && sink.commits == 2 && restored[0].storedWork() == 0
                            && restored[0].storedEnergy() == 0,
                    "Only the reloaded generator can spend the two previously accepted units on a later world tick");
            h.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void rejectedAndPartialConversionSettleWorkAndRetainedFe(GameTestHelper h) {
        NativePowerBlockEntity source = place(h, NativePowerContent.MECHANICAL_GENERATOR.get());
        Sink sink = sink(h);
        h.assertTrue(source.receiveWork(1, Direction.WEST, false) == 1, "One mechanical unit is stored before delivery");
        sink.limit = 0;
        tick(h, source);
        h.assertTrue(sink.commits == 1 && sink.stored == 0 && source.storedWork() == 1 && source.storedEnergy() == 0
                        && ledger(source).getInt("ConvertedWork") == 0 && ledger(source).getInt("SentFE") == 0,
                "A zero actual acceptance refunds work, never FE or a second allowance");
        sink.limit = 5;
        NativePowerBlockEntity[] restored = {null};
        sink.commit = () -> {
            restored[0] = reload(h, source);
            sink.commit = () -> { };
            sink.previewLimit = 0;
        };
        h.runAfterDelay(2, () -> {
            h.assertTrue(restored[0] != null && sink.stored == 5 && restored[0].storedWork() == 0
                            && restored[0].storedEnergy() == 7 && ledger(restored[0]).getInt("ConvertedWork") == 1
                            && ledger(restored[0]).getInt("SentFE") == 5,
                    "A partial reload inside the actual conversion spends exactly one unit and retains seven paid FE");
            h.assertTrue(port(h, Direction.EAST).extractEnergy(12, false) == 7 && restored[0].storedEnergy() == 0,
                    "The paid remainder is ordinary extractable FE and never converts twice");
            h.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void generatorMeterUsesOnlySettledOutputAndReturnsToZero(GameTestHelper h) {
        NativePowerBlockEntity source = place(h, NativePowerContent.MECHANICAL_GENERATOR.get());
        var block = NativePowerContent.MECHANICAL_GENERATOR.get();
        Sink sink = sink(h);
        sink.limit = 5;
        h.assertTrue(block.hasAnalogOutputSignal(source.getBlockState()) && source.receiveWork(1, Direction.WEST, true) == 1
                        && source.recentOutputFE() == 0 && source.comparatorSignal() == 0, "A preview cannot light the meter");
        h.assertTrue(source.receiveWork(1, Direction.WEST, false) == 1, "One shaft stroke is accepted");
        sink.commit = () -> h.assertTrue(source.recentOutputFE() == 0, "A pending debit is not delivered power");
        tick(h, source);
        IEnergyStorage port = port(h, Direction.EAST);
        h.assertTrue(sink.stored == 5 && source.recentOutputFE() == 5 && source.comparatorSignal() == 2
                        && port.extractEnergy(7, true) == 7 && source.recentOutputFE() == 5,
                "A five FE acceptance deflects the meter by two, simulated change cannot increase it");
        h.assertTrue(port.extractEnergy(7, false) == 7 && source.recentOutputFE() == 12
                        && block.getAnalogOutputSignal(source.getBlockState(), h.getLevel(), source.getBlockPos()) == 4,
                "External pulls of the seven FE balance and internal pushes share a single reading");
        h.runAfterDelay(7, () -> h.assertTrue(source.comparatorSignal() == 4, "A short load pulse is still readable"));
        h.runAfterDelay(11, () -> {
            h.assertTrue(source.recentOutputFE() == 0 && source.comparatorSignal() == 0, "The load indication expires");
            sink.limit = 12;
            sink.commit = () -> { };
            h.assertTrue(source.receiveWork(4, Direction.WEST, false) == 4, "The next four strokes have real demand");
        });
        h.runAfterDelay(13, () -> {
            h.assertTrue(source.recentOutputFE() == 48 && source.comparatorSignal() == 15 && sink.stored == 53,
                    "Four real acceptances in one tick give full signal without counting the previous charge");
            h.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void queryingStatusCannotReenterTheDeliveryPath(GameTestHelper h) {
        NativePowerBlockEntity source = buffer(h, 128);
        IEnergyStorage port = port(h, Direction.EAST);
        Sink sink = sink(h);
        sink.preview = () -> {
            h.assertTrue(port.extractEnergy(80, false) == 0 && source.status() == NativePowerNetwork.Status.THROUGHPUT,
                    "Receiver callbacks cannot spend the inspected charge or recurse into their own preview");
            tick(h, source);
        };
        h.assertTrue(source.status() == NativePowerNetwork.Status.READY && sink.previews == 1 && sink.commits == 0
                        && source.storedEnergy() == 128 && ledger(source).getInt("SentFE") == 0,
                "Inspecting the live buffer is a single read-only operation");
        tick(h, source);
        h.assertTrue(sink.stored == 128 && source.storedEnergy() == 0 && sink.commits == 1,
                "The actual transfer is still allowed after inspection");
        h.succeed();
    }

    private static NativePowerBlockEntity buffer(GameTestHelper h, int amount) {
        NativePowerBlockEntity machine = place(h, NativePowerContent.POWER_BUFFER.get());
        h.assertTrue(port(h, Direction.WEST).receiveEnergy(amount, false) == amount, "The real input funds the reserve");
        return machine;
    }

    private static NativePowerBlockEntity place(GameTestHelper h, Block block) {
        h.setBlock(SOURCE, block.defaultBlockState().setValue(NativePowerBlock.FACING, Direction.EAST));
        return TestStackData.getBlockEntity(h, SOURCE);
    }

    private static IEnergyStorage port(GameTestHelper h, Direction side) {
        return TestStackData.capability(h.getLevel(), ForgeCapabilities.ENERGY, h.absolutePos(SOURCE), side);
    }

    private static NativePowerBlockEntity reload(GameTestHelper h, NativePowerBlockEntity source) {
        BlockEntity next = BlockEntity.loadStatic(source.getBlockPos(), source.getBlockState(), source.saveWithFullMetadata());
        h.assertTrue(next instanceof NativePowerBlockEntity, "The registered source deserializes");
        h.getLevel().removeBlockEntity(source.getBlockPos());
        h.getLevel().setBlockEntity(next);
        NativePowerBlockEntity restored = (NativePowerBlockEntity) next;
        h.assertTrue(restored.operational() && !restored.hasInvalidSavedData(), "The restored reserve remains valid");
        return restored;
    }

    private static CompoundTag ledger(NativePowerBlockEntity machine) {
        return machine.saveWithFullMetadata().getCompound("NativePower");
    }

    private static void tick(GameTestHelper h, NativePowerBlockEntity machine) {
        NativePowerBlockEntity.serverTick(h.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
    }

    private static Sink sink(GameTestHelper h) {
        Sink sink = new Sink();
        TestStackData.setEnergyCapability(h.getLevel(), h.absolutePos(LOAD), sink);
        return sink;
    }

    private static final class Sink implements IEnergyStorage {
        private int previews;
        private int commits;
        private int stored;
        private int limit = 8192;
        private int previewLimit = 8192;
        private Runnable preview = () -> { };
        private Runnable commit = () -> { };

        @Override public int receiveEnergy(int request, boolean simulate) {
            int amount = Math.min(request, Math.min(getMaxEnergyStored() - stored, simulate ? previewLimit : limit));
            if (simulate) {
                previews++;
                preview.run();
            } else {
                commits++;
                stored += amount;
                commit.run();
            }
            return amount;
        }

        @Override public int extractEnergy(int maximum, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return stored; }
        @Override public int getMaxEnergyStored() { return 8192; }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return true; }
    }
}
