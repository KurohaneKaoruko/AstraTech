package org.astratech.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.content.forming.FormingContent;
import org.astratech.content.nativepower.MechanicalWorkReceiver;
import org.astratech.content.nativepower.MechanicalWorkSource;
import org.astratech.content.nativepower.NativePowerBlock;
import org.astratech.content.nativepower.NativePowerBlockEntity;
import org.astratech.content.nativepower.NativePowerContent;
import org.astratech.content.nativepower.NativePowerNetwork;
import org.astratech.content.standardization.StandardizationContent;
import org.astratech.content.steampower.LowPressureSteamEngineContent;
import org.astratech.content.steel.SteelForgingContent;
import org.astratech.content.waterpower.WaterPowerContent;
import org.astratech.content.waterpurification.MechanicalWaterPumpContent;
import org.astratech.content.windpower.WindPowerContent;
import org.astratech.registry.MaterialBlocks;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class MechanicalSourceContractGameTests {
    private MechanicalSourceContractGameTests() { }

    @GameTest(template = "empty")
    public static void mechanicalEndpointAccessorsDispatchToEveryInstalledImplementationWithoutMutatingNbt(GameTestHelper helper) {
        var blocks = List.of(NativePowerContent.HAND_DRIVE.get(), WaterPowerContent.WATER_WHEEL.get(),
                WindPowerContent.WIND_TURBINE.get(), LowPressureSteamEngineContent.ENGINE.get(),
                FormingContent.MANUAL_FORMING_PRESS.get(), MechanicalWaterPumpContent.PUMP.get(),
                SteelForgingContent.FURNACE.get(), StandardizationContent.STANDARDIZATION_MACHINE.get(),
                MaterialBlocks.PROCESS_SCALE.get());
        for (int index = 0; index < blocks.size(); index++) {
            BlockPos relative = new BlockPos(1 + index % 3, 2, 1 + index / 3);
            helper.setBlock(relative, blocks.get(index).defaultBlockState());
            var entity = helper.getBlockEntity(relative);
            var before = entity.saveWithFullMetadata();
            if (index < 4) {
                MechanicalWorkSource source = (MechanicalWorkSource) entity;
                helper.assertTrue(source.mechanicalLevel() == helper.getLevel()
                                && source.mechanicalPosition().equals(helper.absolutePos(relative)),
                        "Every source dispatches its world and position through the mechanical interface");
            } else {
                MechanicalWorkReceiver receiver = (MechanicalWorkReceiver) entity;
                helper.assertTrue(receiver.mechanicalLevel() == helper.getLevel()
                                && receiver.mechanicalPosition().equals(helper.absolutePos(relative)),
                        "Every receiver dispatches its world and position through the mechanical interface");
            }
            helper.assertTrue(before.equals(entity.saveWithFullMetadata()), "Endpoint queries must not change paid work or material NBT");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void publicSourceCommitRejectsNegativeAndUnfundedWorkWithoutChangingSavedState(GameTestHelper helper) {
        var blocks = List.of(NativePowerContent.HAND_DRIVE.get(), NativePowerContent.ELECTRIC_MOTOR.get(),
                NativePowerContent.NATIVE_SHAFT.get(), NativePowerContent.MECHANICAL_GENERATOR.get());
        for (int i = 0; i < blocks.size(); i++) {
            BlockPos pos = new BlockPos(i + 1, 2, 2);
            helper.setBlock(pos, blocks.get(i).defaultBlockState().setValue(NativePowerBlock.FACING, Direction.NORTH));
            NativePowerBlockEntity source = org.astratech.gametest.TestStackData.getBlockEntity(helper, pos);
            var before = source.saveWithFullMetadata();
            for (int invalid : new int[] {-1, Integer.MIN_VALUE, 0, 5, Integer.MAX_VALUE}) source.commitWorkOutput(invalid);
            if (i != 2) source.commitWorkOutput(1);
            helper.assertTrue(before.equals(source.saveWithFullMetadata()),
                    "The public interface rejects negative, unfunded, excessive or non-source commits without changing NBT");
        }
        helper.assertTrue(NativePowerNetwork.offer((NativePowerBlockEntity) null, 1, false).accepted() == 0,
                "The retained native-source overload fails closed for an absent source");
        helper.succeed();
    }
}
