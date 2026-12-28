package org.astratech.gametest;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.server.ServerAboutToStartEvent;

/** Focused early iron/steel route regression, distinct from the full suite. */
@EventBusSubscriber(modid = "astratech")
public final class SteelValidationSelection {
    private SteelValidationSelection() { }

    @SubscribeEvent
    public static void select(ServerAboutToStartEvent event) {
        if (!Boolean.getBoolean("astratech.steelTestsOnly")
                || !(event.getServer() instanceof GameTestServer)) return;
        Set<String> selected = new HashSet<>();
        for (var method : SteelProcessingGameTests.class.getDeclaredMethods()) {
            if (method.isAnnotationPresent(GameTest.class)) {
                selected.add(method.getName().toLowerCase(Locale.ROOT));
            }
        }
        try {
            var field = GameTestServer.class.getDeclaredField("testFunctions");
            if (!field.trySetAccessible()) throw new IllegalStateException("Cannot apply steel test selection");
            @SuppressWarnings("unchecked") var tests = (java.util.List<TestFunction>) field.get(event.getServer());
            tests.removeIf(test -> !selected.contains(test.getTestName().toLowerCase(Locale.ROOT)));
            if (tests.size() != selected.size()) throw new IllegalStateException("Steel run is missing registered tests");
            com.mojang.logging.LogUtils.getLogger().info(
                    "ASTRATECH_STEEL_SELECTION: {} required tests; full regression is a separate run", tests.size());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot select steel tests", failure);
        }
    }
}
