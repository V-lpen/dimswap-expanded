package me.badpa.dimswap.platform;

import me.badpa.dimswap.compat.SlotCompat;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.nio.file.Path;
import java.util.List;

/**
 * Everything the shared code needs from the mod loader. Each loader module implements
 * this and installs it with {@link #set} from its entrypoint, before anything else runs.
 */
public interface Platform {
    Path configDir();

    boolean isModLoaded(String modId);

    String modVersion();

    /** "fabric" or "neoforge". */
    String loaderName();

    /** Accessory-slot integrations available on this loader (inactive ones may be listed). */
    List<SlotCompat> slotCompats();

    /** Tell other mods that a level DimSwap created at runtime has loaded / is about to unload. */
    void fireLevelLoad(MinecraftServer server, ServerLevel level);

    void fireLevelUnload(MinecraftServer server, ServerLevel level);

    /** Called after DimSwap adds or removes a level in the server's level map (NeoForge caches the tick list). */
    default void levelsChanged(MinecraftServer server) {}

    /** Does this player's client accept payloads of this type (i.e. has DimSwap installed)? */
    boolean canSend(net.minecraft.server.level.ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<?> type);

    void send(net.minecraft.server.level.ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload);

    // ── holder ───────────────────────────────────────────────────────────────

    final class Holder {
        private static Platform instance;

        private Holder() {}
    }

    static void set(Platform p) {
        Holder.instance = p;
    }

    static Platform get() {
        Platform p = Holder.instance;
        if (p == null) throw new IllegalStateException("DimSwap platform not initialised yet");
        return p;
    }
}
