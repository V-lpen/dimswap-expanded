package me.badpa.dimswap.neoforge;

import me.badpa.dimswap.DimSwap;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

@Mod(DimSwap.MODID)
public final class DimSwapNeoForge {
    public DimSwapNeoForge(IEventBus modBus, ModContainer container) {
        DimSwap.init(new NeoForgePlatform(container));
        NeoForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onCommands(RegisterCommandsEvent event) {
        DimSwap.registerCommands(event.getDispatcher());
    }

    @SubscribeEvent
    public void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) DimSwap.onPlayerChangedDimension(p, event.getFrom(), event.getTo());
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) DimSwap.onPlayerRespawn(p);
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) DimSwap.onPlayerJoin(p);
    }

    @SubscribeEvent
    public void onClone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer old && event.getEntity() instanceof ServerPlayer now) {
            DimSwap.onPlayerCopy(old, now, event.isWasDeath());
        }
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        DimSwap.onServerStarting(event.getServer());
    }

    @SubscribeEvent
    public void onServerStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        DimSwap.onServerStarted(event.getServer());
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Pre event) {
        DimSwap.onServerTick(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        DimSwap.onServerStopping(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        DimSwap.onServerStopped(event.getServer());
    }
}
