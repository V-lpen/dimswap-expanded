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
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod(DimSwap.MODID)
public final class DimSwapNeoForge {
    public DimSwapNeoForge(IEventBus modBus, ModContainer container) {
        DimSwap.init(new NeoForgePlatform(container));
        NeoForge.EVENT_BUS.register(this);
        modBus.addListener(DimSwapNeoForge::registerPayloads);
        if (net.neoforged.fml.loading.FMLEnvironment.getDist().isClient()) DimSwapNeoForgeClient.init();
    }

    /** In-game editor payloads, optional both ways so DimSwap is never needed to join. */
    private static void registerPayloads(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1").optional();
        // Explicit lambdas: the client class is only loaded when a packet actually arrives on a client.
        r.playToClient(me.badpa.dimswap.editor.EditorPacket.S2C, me.badpa.dimswap.editor.EditorPacket.S2C_CODEC,
                (payload, ctx) -> DimSwapNeoForgeClient.receive(payload));
        r.playToServer(me.badpa.dimswap.editor.EditorPacket.C2S, me.badpa.dimswap.editor.EditorPacket.C2S_CODEC,
                (payload, ctx) -> me.badpa.dimswap.editor.EditorSessions.receive((ServerPlayer) ctx.player(), payload));
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) me.badpa.dimswap.editor.EditorSessions.forget(p);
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
