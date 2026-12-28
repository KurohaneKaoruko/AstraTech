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

/** Optional diagnostic selection applied after registration and before GameTestServer creates its batches. */
@EventBusSubscriber(modid = "astratech")
public final class TinBronzeValidationSelection {
    private TinBronzeValidationSelection() { }

    @SubscribeEvent
    public static void select(ServerAboutToStartEvent event) {
        if (!Boolean.getBoolean("astratech.tinBronzeTestsOnly") || !(event.getServer() instanceof GameTestServer)) return;
        Set<String> selected = new HashSet<>();
        for (Class<?> type : List.of(TinBeneficiationGameTests.class, TinBeneficiationRecipeGameTests.class,
                TinSourceGameTests.class, TinBronzeThermalGameTests.class, MetallurgicalRetortMenuGameTests.class,
                BronzeDriveGameTests.class, JawCrusherModuleGameTests.class, TinBronzeChainGameTests.class)) {
            for (var method : type.getDeclaredMethods()) if (method.isAnnotationPresent(GameTest.class)) {
                selected.add(method.getName().toLowerCase(Locale.ROOT));
            }
        }
        try {
            var field = GameTestServer.class.getDeclaredField("testFunctions");
            if (!field.trySetAccessible()) throw new IllegalStateException("Cannot apply focused test selection");
            @SuppressWarnings("unchecked") var functions = (List<TestFunction>) field.get(event.getServer());
            functions.removeIf(test -> !selected.contains(test.getTestName().toLowerCase(Locale.ROOT)));
            if (functions.size() != selected.size()) throw new IllegalStateException("Focused run is missing registered tests");
            com.mojang.logging.LogUtils.getLogger().info("ASTRATECH_TIN_BRONZE_SELECTION: {} required tests; full regression is a separate run", functions.size());
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot select tin/bronze tests", failure); }
    }
}
