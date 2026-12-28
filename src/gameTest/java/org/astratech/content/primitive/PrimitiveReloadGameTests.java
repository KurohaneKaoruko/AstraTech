package org.astratech.content.primitive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("astratech")
@PrefixGameTestTemplate(false)
public final class PrimitiveReloadGameTests {
    private PrimitiveReloadGameTests() { }

    @GameTest(template = "empty", batch = "primitive_reload", timeoutTicks = 600)
    public static void actualDatapackReloadRetainsTheRunningRuleDespiteAnEditedServerFile(GameTestHelper h) throws IOException {
        var server = h.getLevel().getServer();
        Path world = server.getWorldPath(LevelResource.ROOT).toRealPath();
        String expected = System.getProperty("astratech.testRuntime");
        h.assertTrue(server instanceof net.minecraft.gametest.framework.GameTestServer && expected != null,
                "The configuration test requires a dedicated GameTest runtime");
        Path runtime = Path.of(expected).toRealPath();
        Path config = world.resolve("serverconfig").resolve(PrimitiveStartConfig.FILE_NAME);
        h.assertTrue(runtime.equals(Path.of("").toRealPath()) && runtime.resolve("world").equals(world)
                        && runtime.getParent().getFileName().toString().equals("gametest")
                        && config.equals(config.toRealPath()),
                "The config fixture must be inside the disposable test world");
        String original = Files.readString(config);
        boolean running = PrimitiveStartConfig.enabled();
        Files.writeString(config, "[primitiveStart]\nenabled = " + !running + "\n");
        PrimitiveStartConfig.acceptServerRule(!running);
        h.assertTrue(PrimitiveStartConfig.enabled() == running, "A client rule packet cannot mutate a running authoritative server");
        server.reloadResources(server.getPackRepository().getSelectedIds()).whenComplete((ignored, problem) -> server.execute(() -> h.runAfterDelay(1, () -> {
            try {
                if (problem != null) throw new IllegalStateException("Real datapack reload failed", problem);
                var manager = server.getRecipeManager();
                long primitive = manager.getRecipes().stream().filter(PrimitiveCraftingRecipe.class::isInstance).count();
                h.assertTrue(PrimitiveStartConfig.serverActive() && PrimitiveStartConfig.enabled() == running
                                && primitive == (running ? 10 : 0),
                        "A complete reload reselects primitive recipes with the latched rule, not edited TOML bytes");
                h.assertTrue(manager.byKey(new ResourceLocation("minecraft:campfire")).isPresent() != running,
                        "A complete reload restores or removes the vanilla campfire consistently");
                for (String id : new String[] {"minecraft:iron_ingot_from_smelting_raw_iron",
                        "minecraft:copper_ingot_from_smelting_raw_copper", "astratech:copper_reduction"}) {
                    h.assertTrue(manager.byKey(new ResourceLocation(id)).isPresent(), "The reload retains unrelated industry: " + id);
                }
                h.succeed();
            } finally {
                try { Files.writeString(config, original); }
                catch (IOException restoreFailure) { throw new IllegalStateException("Cannot restore the isolated config fixture", restoreFailure); }
            }
        })));
    }
}
