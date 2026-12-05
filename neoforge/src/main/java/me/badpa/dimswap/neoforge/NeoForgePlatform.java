package me.badpa.dimswap.neoforge;

import me.badpa.dimswap.compat.SlotCompat;
import me.badpa.dimswap.config.Config;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;

public final class NeoForgePlatform implements Platform {
    private final ModContainer container;
    private final boolean curios = ModList.get().isLoaded("curios");

    private final boolean accessories = ModList.get().isLoaded("accessories");

    // Curios and Accessories each keep their own slots, so both are saved when both are installed.
    private final List<SlotCompat> slotCompats = List.of(new SlotCompat() {
        public String tagKey() { return "Curios"; }
        public boolean enabled(Config.SaveFlags f) { return curios && f.curios; }
        @Nullable public Tag save(ServerPlayer p) { return CuriosCompat.save(p); }
        public void load(ServerPlayer p, Tag t) { CuriosCompat.load(p, t); }
        public void clear(ServerPlayer p) { CuriosCompat.clear(p); }
        @Override public int pendingChanges(ServerPlayer p) { return CuriosCompat.pendingChanges(p); }
        @Override public void settle(ServerPlayer p) { CuriosCompat.settle(p); }
    }, new SlotCompat() {
        public String tagKey() { return "Accessories"; }
        public boolean enabled(Config.SaveFlags f) { return accessories && f.accessories; }
        @Nullable public Tag save(ServerPlayer p) { return AccessoriesCompat.save(p); }
        public void load(ServerPlayer p, Tag t) { AccessoriesCompat.load(p, t); }
        public void clear(ServerPlayer p) { AccessoriesCompat.clear(p); }
    });

    NeoForgePlatform(ModContainer container) {
        this.container = container;
    }

    @Override public Path configDir() { return FMLPaths.CONFIGDIR.get(); }

    @Override public boolean isModLoaded(String modId) { return ModList.get().isLoaded(modId); }

    @Override public String modVersion() { return container.getModInfo().getVersion().toString(); }

    @Override public String loaderName() { return "neoforge"; }

    @Override public CompoundTag persistentData(ServerPlayer player) { return player.getPersistentData(); }

    /** NeoForge saves {@code Entity#getPersistentData()} under this top-level tag. */
    @Override public String persistentDataKey() { return "NeoForgeData"; }

    @Override public List<SlotCompat> slotCompats() { return slotCompats; }

    @Override public void fireLevelLoad(MinecraftServer server, ServerLevel level) {
        NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
    }

    @Override public void levelsChanged(MinecraftServer server) { server.markWorldsDirty(); }

    @Override public void fireLevelUnload(MinecraftServer server, ServerLevel level) {
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
    }

    @Override
    public boolean canSend(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<?> type) {
        return player.connection.hasChannel(type);
    }

    @Override
    public void send(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload);
    }
}
