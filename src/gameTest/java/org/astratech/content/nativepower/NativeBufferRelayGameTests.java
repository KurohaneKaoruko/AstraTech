package org.astratech.content.nativepower;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Real existing buffers and redstone sources; no substitute machine or invented sensor precision. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class NativeBufferRelayGameTests {
    private static final BlockPos SOURCE = new BlockPos(2, 2, 2);
    private static final BlockPos LOAD = SOURCE.east();

    private NativeBufferRelayGameTests() { }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void playerRedstoneInterlockControlsActualBufferedFe(GameTestHelper helper) {
        NativePowerBlockEntity source = place(helper, SOURCE);
        NativePowerBlockEntity load = place(helper, LOAD);
        Player player = player(helper, source);
        player.setShiftKeyDown(true);
        var result = NativePowerContent.POWER_BUFFER.get().useWithoutItem(source.getBlockState(),
                helper.getLevel(), source.getBlockPos(), player,
                new BlockHitResult(source.getBlockPos().getCenter(), Direction.UP, source.getBlockPos(), false));
        helper.assertTrue(result == InteractionResult.CONSUME && source.redstoneRelayEnabled()
                        && !source.relayAllowsOutput(),
                "Actual sneak empty-hand interaction enables the existing buffer interlock, initially OPEN");
        IEnergyStorage input = capability(helper, SOURCE, Direction.WEST);
        IEnergyStorage output = capability(helper, SOURCE, Direction.EAST);
        helper.assertTrue(input.receiveEnergy(256, false) == 256,
                "An OPEN relay still receives and retains paid FE");
        CompoundTag before = source.saveWithFullMetadata();
        helper.assertTrue(output.extractEnergy(256, true) == 0 && output.extractEnergy(256, false) == 0
                        && before.equals(source.saveWithFullMetadata()),
                "Both simulated and actual capability extraction honor OPEN without changing any saved field");
        helper.setBlock(SOURCE.above(), Blocks.REDSTONE_BLOCK);
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(source.relayAllowsOutput() && source.storedEnergy() == 0 && load.storedEnergy() == 256,
                    "A real redstone source closes after debounce and transfers exactly the funded FE");
            helper.setBlock(SOURCE.above(), Blocks.AIR);
        });
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(!source.relayAllowsOutput() && input.receiveEnergy(256, false) == 256,
                    "Two low-signal ticks OPEN the relay while permitting the next paid charge");
        });
        helper.runAfterDelay(10, () -> {
            helper.assertTrue(source.storedEnergy() == 256 && load.storedEnergy() == 256,
                    "An unpowered interlock blocks automatic push without deleting or creating FE");
            helper.setBlock(SOURCE.above(), Blocks.REDSTONE_BLOCK);
        });
        helper.runAfterDelay(14, () -> {
            helper.assertTrue(source.storedEnergy() == 0 && load.storedEnergy() == 512,
                    "Reclosing releases the reserved second charge exactly once");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 20)
    public static void modePersistsButPermissionResetsOnLoadAndUnload(GameTestHelper helper) {
        NativePowerBlockEntity source = place(helper, SOURCE);
        Player player = player(helper, source);
        player.setShiftKeyDown(true);
        helper.assertTrue(source.toggleRedstoneRelay(player), "The actual nearby player may select relay mode");
        helper.setBlock(SOURCE.above(), Blocks.REDSTONE_BLOCK);
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(source.relayAllowsOutput(), "The real loaded source has closed the relay");
            IEnergyStorage input = capability(helper, SOURCE, Direction.WEST);
            IEnergyStorage staleOutput = capability(helper, SOURCE, Direction.EAST);
            helper.assertTrue(input.receiveEnergy(256, false) == 256, "The saved buffer owns 256 real FE");
            CompoundTag saved = source.saveWithFullMetadata();
            source.onChunkUnloaded();
            helper.assertTrue(!source.relayAllowsOutput() && staleOutput.extractEnergy(1, false) == 0,
                    "The unload callback immediately revokes live permission, including held capability references");
            NativePowerBlockEntity loaded = restore(helper, source, saved);
            helper.assertTrue(loaded.redstoneRelayEnabled() && !loaded.relayAllowsOutput()
                            && loaded.storedEnergy() == 256 && staleOutput.extractEnergy(256, false) == 0,
                    "Save/load retains mode and paid energy but requires fresh samples and rejects the detached old BE");
            helper.assertTrue(capability(helper, SOURCE, Direction.EAST).extractEnergy(256, true) == 0,
                    "The restored output is OPEN before the first fresh high sample");
            loaded.discardStoredPower();
            helper.assertTrue(loaded.storedEnergy() == 0 && !loaded.relayAllowsOutput(),
                    "Removal discards energy and live permission rather than copying either into ordinary block loot");
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void comparatorReadsRealFeAndLegacyModeStillWorks(GameTestHelper helper) {
        NativePowerBlockEntity source = place(helper, SOURCE);
        CompoundTag legacy = source.saveWithFullMetadata();
        legacy.remove("BufferRelay");
        source = restore(helper, source, legacy);
        IEnergyStorage input = capability(helper, SOURCE, Direction.WEST);
        IEnergyStorage output = capability(helper, SOURCE, Direction.EAST);
        helper.assertTrue(!source.redstoneRelayEnabled() && source.relayAllowsOutput(),
                "Existing buffers and absent relay save fields retain their original unrestricted behavior");
        var block = NativePowerContent.POWER_BUFFER.get();
        helper.assertTrue(block.hasAnalogOutputSignal(source.getBlockState())
                        && block.getAnalogOutputSignal(source.getBlockState(), helper.getLevel(), source.getBlockPos()) == 0,
                "An empty buffer is a real vanilla comparator source with signal zero");
        helper.assertTrue(input.receiveEnergy(256, false) == 256
                        && block.getAnalogOutputSignal(source.getBlockState(), helper.getLevel(), source.getBlockPos()) == 1,
                "A small real charge produces comparator signal one by vanilla fullness convention");
        helper.assertTrue(output.extractEnergy(256, false) == 256 && source.storedEnergy() == 0,
                "Legacy extraction transfers the same FE and pays the existing shared per-tick budget");
        helper.assertTrue(block.getAnalogOutputSignal(source.getBlockState(), helper.getLevel(), source.getBlockPos()) == 0,
                "After actual extraction the comparator reads the updated empty store");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void modeChangeChecksActualPlayerAndPreservesThePhysicalBuffer(GameTestHelper helper) {
        NativePowerBlockEntity source = place(helper, SOURCE);
        IEnergyStorage input = capability(helper, SOURCE, Direction.WEST);
        IEnergyStorage output = capability(helper, SOURCE, Direction.EAST);
        input.receiveEnergy(256, false);
        Player player = player(helper, source);
        helper.assertTrue(!source.toggleRedstoneRelay(player) && !source.redstoneRelayEnabled(),
                "An ordinary status click cannot change the existing buffer's selected mode");
        player.setShiftKeyDown(true);
        player.setPos(source.getBlockPos().getX() + 20, source.getBlockPos().getY(), source.getBlockPos().getZ());
        helper.assertTrue(!source.toggleRedstoneRelay(player), "A distant player cannot select relay mode");
        player = player(helper, source);
        player.setShiftKeyDown(true);
        helper.assertTrue(source.toggleRedstoneRelay(player) && !source.relayAllowsOutput()
                        && source.storedEnergy() == 256 && output.extractEnergy(256, false) == 0,
                "Entering relay mode revokes output without changing paid FE or the calibrated physical assembly");
        helper.assertTrue(source.toggleRedstoneRelay(player) && !source.redstoneRelayEnabled()
                        && output.extractEnergy(256, false) == 256 && source.storedEnergy() == 0,
                "Returning to the legacy mode clears live state and releases only the already funded reserve");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void malformedRelayDataQuarantinesTheActualBuffer(GameTestHelper helper) {
        NativePowerBlockEntity source = place(helper, SOURCE);
        CompoundTag saved = source.saveWithFullMetadata();
        CompoundTag badRelay = new CompoundTag();
        badRelay.putInt("Version", 1);
        badRelay.putByte("Enabled", (byte) 2);
        saved.put("BufferRelay", badRelay);
        NativePowerBlockEntity loaded = restore(helper, source, saved);
        helper.assertTrue(loaded.hasInvalidSavedData() && !loaded.operational()
                        && capability(helper, SOURCE, Direction.EAST).extractEnergy(1, false) == 0,
                "Malformed relay settings fail closed in the existing quarantine instead of enabling output");
        helper.assertTrue(loaded.saveWithFullMetadata()
                        .getCompound("NativePowerQuarantine").equals(saved),
                "Quarantine preserves the full original save rather than silently repairing or deleting it");
        helper.succeed();
    }

    private static NativePowerBlockEntity place(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, NativePowerContent.POWER_BUFFER.get().defaultBlockState()
                .setValue(NativePowerBlock.FACING, Direction.EAST));
        return org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
    }

    private static Player player(GameTestHelper helper, NativePowerBlockEntity source) {
        Player player = helper.makeMockPlayer();
        player.setPos(source.getBlockPos().getX() + 0.5, source.getBlockPos().getY() + 1,
                source.getBlockPos().getZ() + 0.5);
        return player;
    }

    private static IEnergyStorage capability(GameTestHelper helper, BlockPos pos, Direction side) {
        return org.astratech.gametest.TestStackData.capability(helper.getLevel(), ForgeCapabilities.ENERGY, helper.absolutePos(pos), side);
    }

    private static NativePowerBlockEntity restore(GameTestHelper helper, NativePowerBlockEntity source, CompoundTag saved) {
        BlockEntity loaded = BlockEntity.loadStatic(source.getBlockPos(), source.getBlockState(), saved);
        helper.assertTrue(loaded instanceof NativePowerBlockEntity, "The real registered buffer BE deserializes");
        helper.getLevel().removeBlockEntity(source.getBlockPos());
        helper.getLevel().setBlockEntity(loaded);
        return (NativePowerBlockEntity) loaded;
    }
}
