package org.astratech.content.primitive;

import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Forge syncs raw file bytes at login; those can differ from a restart-latched running server rule. */
public final class PrimitiveStartNetwork {
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath("astratech", "primitive_start"),
            () -> VERSION, VERSION::equals, VERSION::equals);

    private PrimitiveStartNetwork() { }

    public static void register() {
        CHANNEL.registerMessage(0, Rule.class, (rule, buffer) -> buffer.writeBoolean(rule.enabled()),
                buffer -> new Rule(buffer.readBoolean()), (rule, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> PrimitiveStartConfig.acceptServerRule(rule.enabled()));
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Rule(PrimitiveStartConfig.enabled()));
        }
    }

    private record Rule(boolean enabled) { }
}
