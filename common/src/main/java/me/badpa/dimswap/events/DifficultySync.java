package me.badpa.dimswap.events;

import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Tells clients the difficulty of the level they are in (for the F3 / options display). */
public final class DifficultySync {
    private DifficultySync() {}

    public static void sync(ServerPlayer player) {
        boolean locked = player.level().getServer().getWorldData().isDifficultyLocked();
        player.connection.send(new ClientboundChangeDifficultyPacket(player.level().getDifficulty(), locked));
    }

    public static void syncAll(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) sync(p);
    }
}
