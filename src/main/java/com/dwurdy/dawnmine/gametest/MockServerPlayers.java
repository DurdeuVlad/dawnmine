package com.dwurdy.dawnmine.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * GameTest mock {@link ServerPlayer} support: an anonymous creative player on
 * an embedded connection, placed through the real login path. Whatever the
 * server or other mods send to it lands on the embedded channel and is dropped.
 */
public final class MockServerPlayers {
    private MockServerPlayers() { }

    /** Mirrors {@link GameTestHelper#makeMockServerPlayerInLevel()}. */
    public static ServerPlayer inLevel(GameTestHelper helper) {
        return inLevel(helper, helper.getLevel());
    }

    /** Same mock bound to an arbitrary level (e.g. the mine dimension). */
    public static ServerPlayer inLevel(GameTestHelper helper, ServerLevel level) {
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), "test-mock-player")) {
            @Override
            public boolean isSpectator() {
                return false;
            }

            @Override
            public boolean isCreative() {
                return true;
            }
        };
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player);
        return player;
    }
}
