package org.astratech.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.GameType;

/**
 * Owns real server players through Forge's embedded connection path.
 * Use on the server thread in a try-with-resources scope; close before marking the test successful.
 * Normal login, datapack sync and logout events still run. No client packet handling is simulated.
 */
public final class GameTestPlayers implements AutoCloseable {
    private final GameTestHelper helper;
    private final List<Connection> connections = new ArrayList<>();
    private boolean closed;

    public GameTestPlayers(GameTestHelper helper) {
        this.helper = helper;
    }

    public ServerPlayer create() {
        if (closed) {
            throw new IllegalStateException("GameTest player scope is closed");
        }
        var server = helper.getLevel().getServer();
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        connections.add(connection);

        UUID uuid = UUID.randomUUID();
        GameProfile profile = new GameProfile(uuid, "rt_" + uuid.toString().substring(0, 8));
        ServerPlayer player = new ServerPlayer(server, helper.getLevel(), profile);
        server.getPlayerList().placeNewPlayer(connection, player);
        if (player.serverLevel() != helper.getLevel()) {
            BlockPos origin = helper.absolutePos(BlockPos.ZERO);
            player.teleportTo(helper.getLevel(), origin.getX() + 0.5, origin.getY() + 1.0, origin.getZ() + 0.5, 0, 0);
        }
        player.setGameMode(GameType.SURVIVAL);
        channel.checkException();
        helper.assertTrue(server.getPlayerList().getPlayer(uuid) == player && helper.getLevel().players().contains(player),
                "Test player must be registered in both PlayerList and the test ServerLevel");
        return player;
    }

    @Override
    public void close() {
        closed = true;
        Throwable failure = null;
        for (int index = connections.size() - 1; index >= 0; index--) {
            try {
                disconnect(connections.get(index));
            } catch (RuntimeException | Error problem) {
                if (failure == null) {
                    failure = problem;
                } else {
                    failure.addSuppressed(problem);
                }
            }
        }
        connections.clear();
        if (failure instanceof RuntimeException problem) {
            throw problem;
        }
        if (failure instanceof Error problem) {
            throw problem;
        }
    }

    private void disconnect(Connection connection) {
        ServerPlayer player = connection.getPacketListener() instanceof ServerGamePacketListenerImpl listener ? listener.player : null;
        try {
            if (player != null && player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
        } finally {
            try {
                connection.disconnect(Component.literal("GameTest player finished"));
                // The ordinary listener removes the player, advancement listeners and text filter.
                // This also handles a login that failed after its listener was installed.
                connection.handleDisconnection();
            } finally {
                ((EmbeddedChannel) connection.channel()).finishAndReleaseAll();
            }
        }
        if (player != null) {
            helper.assertTrue(player.serverLevel().getServer().getPlayerList().getPlayer(player.getUUID()) != player
                            && !player.serverLevel().players().contains(player),
                    "Test player logout must remove both PlayerList and ServerLevel membership");
        }
    }
}
