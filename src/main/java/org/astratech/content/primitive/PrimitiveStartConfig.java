package org.astratech.content.primitive;

import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;

/** One restart-latched server rule, also supplied to remote clients by Forge's SERVER config sync. */
public final class PrimitiveStartConfig {
    public static final String FILE_NAME = "astratech-primitive-start-server.toml";
    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue ENABLED;
    private static volatile boolean enabled = true;
    private static volatile boolean serverActive;

    static {
        var builder = new ForgeConfigSpec.Builder();
        builder.push("primitiveStart");
        ENABLED = builder.comment("Enable the primitive opening in AstraTech. Applies to all survival worlds; creative is exempt.",
                        "Disable when another mod supplies the opening progression. Existing items and machines are retained.",
                        "Restart the world/server after changing this setting. Pack presets belong in defaultconfigs/.")
                .worldRestart().define("enabled", org.astratech.platform.forge.registry.LegacyPayloads::openingDefault);
        builder.pop();
        SPEC = builder.build();
    }

    private PrimitiveStartConfig() { }

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, SPEC, FILE_NAME);
    }

    public static boolean enabled() { return enabled; }
    public static boolean serverActive() { return serverActive; }

    static void acceptServerRule(boolean value) {
        if (!serverActive) enabled = value;
    }

    public static boolean appliesTo(Player player) {
        return enabled && !player.isCreative() && !player.isSpectator();
    }

    public static void onLoading(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == SPEC && !serverActive) enabled = ENABLED.get();
    }

    public static void onUnloading(ModConfigEvent.Unloading event) {
        if (event.getConfig().getSpec() == SPEC && !serverActive) enabled = true;
    }

    static void beginServer() {
        enabled = ENABLED.get();
        serverActive = true;
    }

    static void endServer() {
        serverActive = false;
        enabled = true;
    }
}
