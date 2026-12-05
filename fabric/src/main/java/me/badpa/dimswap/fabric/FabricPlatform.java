package me.badpa.dimswap.fabric;

import me.badpa.dimswap.compat.SlotCompat;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.fabric.compat.AccessoriesCompat;
import me.badpa.dimswap.fabric.compat.TrinketsCompat;

import me.badpa.dimswap.platform.Platform;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;

public final class FabricPlatform implements Platform {
    public static final String DATA_KEY = "dimswap:data";

    private final boolean accessories = FabricLoader.getInstance().isModLoaded("accessories");
    // Accessories serves the Trinkets API from its own slots; handling both would double-handle them.
    private final boolean trinkets = FabricLoader.getInstance().isModLoaded("trinkets") && !accessories;

    private final List<SlotCompat> slotCompats = List.of(
            new SlotCompat() {
                public String tagKey() { return "Trinkets"; }
                public boolean enabled(Config.SaveFlags f) { return trinkets && f.trinkets; }
                @Nullable public Tag save(ServerPlayer p) { return TrinketsCompat.save(p); }
                public void load(ServerPlayer p, Tag t) { TrinketsCompat.load(p, t); }
                public void clear(ServerPlayer p) { TrinketsCompat.clear(p); }
            },
            new SlotCompat() {
                public String tagKey() { return "Accessories"; }
                public boolean enabled(Config.SaveFlags f) { return accessories && f.accessories; }
                @Nullable public Tag save(ServerPlayer p) { return AccessoriesCompat.save(p); }
                public void load(ServerPlayer p, Tag t) { AccessoriesCompat.load(p, t); }
                public void clear(ServerPlayer p) { AccessoriesCompat.clear(p); }
            });

    @Override public Path configDir() { return FabricLoader.getInstance().getConfigDir(); }

    @Override public boolean isModLoaded(String modId) { return FabricLoader.getInstance().isModLoaded(modId); }

    @Override public String modVersion() {
        return FabricLoader.getInstance().getModContainer("dimswap")
                .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    @Override public String loaderName() { return "fabric"; }

    @Override public CompoundTag persistentData(ServerPlayer player) {
        return ((PlayerDataHolder) player).dimswap$getPersistentData();
    }

    @Override public String persistentDataKey() { return DATA_KEY; }

    @Override public List<SlotCompat> slotCompats() { return slotCompats; }

    @Override public void fireLevelLoad(MinecraftServer server, ServerLevel level) {
        ServerWorldEvents.LOAD.invoker().onWorldLoad(server, level);
    }

    @Override public void fireLevelUnload(MinecraftServer server, ServerLevel level) {
        ServerWorldEvents.UNLOAD.invoker().onWorldUnload(server, level);
    }

    @Override
    public boolean canSend(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<?> type) {
        return net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(player, type);
    }

    @Override
    public void send(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, payload);
    }
}
