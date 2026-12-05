package me.badpa.dimswap.fabric;

import me.badpa.dimswap.DimSwap;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

public final class DimSwapFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        DimSwap.init(new FabricPlatform());

        // In-game editor payloads; clients without DimSwap simply don't have them.
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay().register(
                me.badpa.dimswap.editor.EditorPacket.S2C, me.badpa.dimswap.editor.EditorPacket.S2C_CODEC);
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.serverboundPlay().register(
                me.badpa.dimswap.editor.EditorPacket.C2S, me.badpa.dimswap.editor.EditorPacket.C2S_CODEC);
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(
                me.badpa.dimswap.editor.EditorPacket.C2S, (payload, context) ->
                        me.badpa.dimswap.editor.EditorSessions.receive(context.player(), payload));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                me.badpa.dimswap.editor.EditorSessions.forget(handler.getPlayer()));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, env) ->
                DimSwap.registerCommands(dispatcher));

        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) ->
                DimSwap.onPlayerChangedDimension(player, origin.dimension(), destination.dimension()));

        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
                DimSwap.onPlayerRespawn(newPlayer));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                DimSwap.onPlayerJoin(handler.getPlayer()));

        ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) ->
                DimSwap.onPlayerCopy(oldPlayer, newPlayer, !alive));

        ServerLifecycleEvents.SERVER_STARTING.register(DimSwap::onServerStarting);
        ServerLifecycleEvents.SERVER_STARTED.register(DimSwap::onServerStarted);
        ServerTickEvents.START_SERVER_TICK.register(DimSwap::onServerTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(DimSwap::onServerStopping);
        ServerLifecycleEvents.SERVER_STOPPED.register(DimSwap::onServerStopped);
    }
}
