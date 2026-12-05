package me.badpa.dimswap.fabric;

import me.badpa.dimswap.compat.SlotCompat;
import me.badpa.dimswap.platform.Platform;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.nio.file.Path;
import java.util.List;

public final class FabricPlatform implements Platform {
    @Override public Path configDir() { return FabricLoader.getInstance().getConfigDir(); }

    @Override public boolean isModLoaded(String modId) { return FabricLoader.getInstance().isModLoaded(modId); }

    @Override public String modVersion() {
        return FabricLoader.getInstance().getModContainer("dimswap")
                .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    @Override public String loaderName() { return "fabric"; }

    /** No 26.3 build of Trinkets / Accessories yet. */
    @Override public List<SlotCompat> slotCompats() { return List.of(); }

    @Override public void fireLevelLoad(MinecraftServer server, ServerLevel level) {
        ServerLevelEvents.LOAD.invoker().onLevelLoad(server, level);
    }

    @Override public void fireLevelUnload(MinecraftServer server, ServerLevel level) {
        ServerLevelEvents.UNLOAD.invoker().onLevelUnload(server, level);
    }

    @Override
    public boolean canSend(net.minecraft.server.level.ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<?> type) {
        return net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(player, type);
    }

    @Override
    public void send(net.minecraft.server.level.ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, payload);
    }
}
