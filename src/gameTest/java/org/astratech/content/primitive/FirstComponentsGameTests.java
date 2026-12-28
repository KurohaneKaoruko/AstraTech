package org.astratech.content.primitive;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;

/** Metalworking handoff, followed by actual steam, distillation, ceramics and crystal tooling. */
@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class FirstComponentsGameTests {
    private FirstComponentsGameTests() { }

    @GameTest(template = "empty", batch = "survival_first_components", timeoutTicks = BootstrapStock.TIMEOUT)
    public static void oneCoalThroughDistillationFilterAndCrystalFixture(GameTestHelper h) {
        var players = new GameTestPlayers(h);
        try {
            var r = new FirstComponentShop(h, players);
            FirstComponentShop.schedule(r);
            r.start();
        } catch (RuntimeException | Error failure) { players.close(); throw failure; }
    }
}
