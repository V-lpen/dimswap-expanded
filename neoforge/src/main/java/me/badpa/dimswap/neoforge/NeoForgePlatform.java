package me.badpa.dimswap.neoforge;

import me.badpa.dimswap.compat.SlotCompat;
import me.badpa.dimswap.platform.Platform;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.nio.file.Path;
import java.util.List;

public final class NeoForgePlatform implements Platform {
    private final ModContainer container;
    NeoForgePlatform(ModContainer container) {
        this.container = container;
    }

    @Override public Path configDir() { return FMLPaths.CONFIGDIR.get(); }

    @Override public boolean isModLoaded(String modId) { return ModList.get().isLoaded(modId); }

    @Override public String modVersion() { return container.getModInfo().getVersion().toString(); }

    @Override public String loaderName() { return "neoforge"; }

    /** No 26.3 build of Curios yet. */
    @Override public List<SlotCompat> slotCompats() { return List.of(); }

    @Override public void fireLevelLoad(MinecraftServer server, ServerLevel level) {
        NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
    }

    @Override public void fireLevelUnload(MinecraftServer server, ServerLevel level) {
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
    }
}
