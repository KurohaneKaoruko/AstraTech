package org.astratech.content.primitive;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.astratech.gametest.GameTestPlayers;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class RiverStartGameTests {
    private RiverStartGameTests() { }

    @GameTest(template = "empty", batch = "survival_river_workshop", timeoutTicks = BootstrapStock.TIMEOUT)
    public static void fromBareHandsViaGlassAndRiverTinToHydraulicCeramics(GameTestHelper h) {
        var players = new GameTestPlayers(h);
        try {
            var route = new Route(h, players);
            route.gatherAndLight();
            route.fireLinings();
            route.potteryAndCharcoal();
            route.copperTinAndBronze();
            route.ironAndSteel();
            route.directDrive();
            route.purification();
            route.ceramics();
            route.after(4, route::verify);
            route.start();
        } catch (RuntimeException | Error failure) { players.close(); throw failure; }
    }

    private static final class Route extends RiverStartRoute {
        Route(GameTestHelper h, GameTestPlayers players) { super(h, players); }
    }
}
