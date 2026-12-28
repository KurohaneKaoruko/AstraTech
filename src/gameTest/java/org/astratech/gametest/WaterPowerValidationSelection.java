package org.astratech.gametest;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.server.ServerAboutToStartEvent;

/** Focused water-source/purifier and power-chain regression, distinct from the full suite. */
@EventBusSubscriber(modid = "astratech")
public final class WaterPowerValidationSelection {
    private WaterPowerValidationSelection() { }

    @SubscribeEvent
    public static void select(ServerAboutToStartEvent event) {
        if (!Boolean.getBoolean("astratech.waterPowerTestsOnly") || !(event.getServer() instanceof GameTestServer)) return;
        Set<String> selected = new HashSet<>();
        for (Class<?> type : List.of(WaterWheelGameTests.class, WaterWheelAdversarialGameTests.class,
                WaterPowerPurifierIntegrationGameTests.class,
                WaterPurificationBatchGameTests.class, WaterPurificationMachineGameTests.class,
                WaterPowerNotesGameTests.class, MechanicalSourceContractGameTests.class,
                NativePowerMachineGameTests.class, BronzeDriveGameTests.class,
                VanillaMaterialAdaptersGameTests.class, MassGameTests.class)) {
            for (var method : type.getDeclaredMethods()) if (method.isAnnotationPresent(GameTest.class)) {
                selected.add(method.getName().toLowerCase(Locale.ROOT));
            }
        }
        try {
            var field = GameTestServer.class.getDeclaredField("testFunctions");
            if (!field.trySetAccessible()) throw new IllegalStateException("Cannot apply water-power test selection");
            @SuppressWarnings("unchecked") var tests = (List<TestFunction>) field.get(event.getServer());
            tests.removeIf(test -> !selected.contains(test.getTestName().toLowerCase(Locale.ROOT)));
            if (tests.size() != selected.size()) throw new IllegalStateException("Water-power run is missing registered tests");
            com.mojang.logging.LogUtils.getLogger().info(
                    "ASTRATECH_WATER_POWER_SELECTION: {} required tests; full regression is a separate run", tests.size());
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot select water-power tests", failure); }
    }
}
